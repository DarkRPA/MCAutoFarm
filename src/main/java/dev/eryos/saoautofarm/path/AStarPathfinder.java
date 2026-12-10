package dev.eryos.saoautofarm.path;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;

/**
 * A* sobre bloques: andar (8 direcciones), subir 1 bloque saltando, caer hasta {@link #MAX_DROP} bloques y nadar.
 * Usa una heurística ponderada (A* "voraz"): con peso &gt; 1 expande muchos menos nodos a cambio de caminos algo
 * más largos que el óptimo, que el ejecutor luego suaviza. Se puede cancelar interrumpiendo el hilo.
 */
public final class AStarPathfinder {
	public static final int MAX_DROP = 3;
	/** Subida máxima con un salto (el salto de vanilla alcanza ~1,25; se deja margen). */
	public static final double MAX_JUMP_RISE = 1.15;
	/** Subida que se hace andando sin saltar (escalón automático de vanilla: 0,6). */
	public static final double MAX_STEP_RISE = 0.6;
	private static final int[][] DIRS = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {1, -1}, {-1, 1}, {-1, -1}};

	/** Coste extra por cambiar de dirección: favorece tramos rectos aunque sean algo más largos. */
	private static final double TURN_PENALTY = 0.35;
	/** Cada cuántas expansiones se comprueba si el cálculo se ha cancelado. */
	private static final int INTERRUPT_CHECK_INTERVAL = 512;

	private final BlockGrid grid;
	private final int maxNodes;
	private final double heuristicWeight;

	public AStarPathfinder(BlockGrid grid, int maxNodes) {
		this(grid, maxNodes, 1.1);
	}

	/**
	 * @param grid Vista del mundo
	 * @param maxNodes Máximo de nodos a expandir antes de devolver un camino parcial
	 * @param heuristicWeight Peso de la heurística (1 = A* óptimo; 1.5-2 = mucho más rápido)
	 */
	public AStarPathfinder(BlockGrid grid, int maxNodes, double heuristicWeight) {
		this.grid = grid;
		this.maxNodes = maxNodes;
		this.heuristicWeight = heuristicWeight;
	}

	/** Ordena la cola abierta por coste estimado total. */
	private static final class ByEstimatedCost implements java.util.Comparator<Rec> {
		@Override
		public int compare(Rec a, Rec b) {
			return Double.compare(a.f, b.f);
		}
	}

	private static final class Rec {
		final Node node;
		Rec parent;
		double g, f;
		int dirX, dirZ;
		boolean closed;

		Rec(Node node) {
			this.node = node;
		}
	}

	public boolean standable(int x, int y, int z) {
		return standable(grid, x, y, z);
	}

	/**
	 * Altura absoluta del suelo bajo los pies en el nodo (tiene en cuenta losas, caminos de tierra, etc.).
	 * En el agua se considera la propia altura del nodo.
	 */
	public static double floorY(BlockGrid grid, int x, int y, int z) {
		if (!grid.solid(x, y - 1, z)) return y;
		return (y - 1) + grid.collisionTop(x, y - 1, z);
	}

	/** ¿Se puede pasar del nodo a al nodo b subiendo como mucho un salto? */
	public static boolean riseReachable(BlockGrid grid, Node a, Node b) {
		return floorY(grid, b.x(), b.y(), b.z()) - floorY(grid, a.x(), a.y(), a.z()) <= MAX_JUMP_RISE;
	}

	/** ¿Cabe el jugador de pie (2 bloques libres) con suelo sólido o agua debajo? */
	public static boolean standable(BlockGrid grid, int x, int y, int z) {
		if (!grid.passable(x, y, z) || !grid.passable(x, y + 1, z)) return false;
		return grid.solid(x, y - 1, z) || grid.water(x, y, z) || grid.water(x, y - 1, z);
	}

	/**
	 * @param goalRadius distancia horizontal al objetivo que se considera "llegado".
	 */
	public Path find(Node start, Node goal, double goalRadius) {
		return find(start, goal, goalRadius, goal.x() + 0.5, goal.z() + 0.5);
	}

	/**
	 * @param goal Nodo destino (para la heurística y la altura)
	 * @param goalRadius Distancia horizontal al destino exacto que se considera "llegado"
	 * @param goalX X exacta del destino: la llegada se mide desde el centro del nodo, igual que la mide el ejecutor
	 * @param goalZ Z exacta del destino
	 */
	public Path find(Node start, Node goal, double goalRadius, double goalX, double goalZ) {
		start = snapToGround(start);
		Map<Long, Rec> recs = new HashMap<>();
		PriorityQueue<Rec> open = new PriorityQueue<>(new ByEstimatedCost());
		Rec s = new Rec(start);
		s.g = 0;
		s.f = h(start, goal);
		recs.put(start.key(), s);
		open.add(s);
		Rec best = s;
		double bestH = s.f;
		int expanded = 0;

		while (!open.isEmpty() && expanded < maxNodes) {
			Rec cur = open.poll();
			if (cur.closed) continue;
			cur.closed = true;
			expanded++;
			if (expanded % INTERRUPT_CHECK_INTERVAL == 0 && Thread.currentThread().isInterrupted()) break;
			Node n = cur.node;
			double hd = h(n, goal);
			if (hd < bestH) {
				bestH = hd;
				best = cur;
			}
			if (Math.hypot(n.x() + 0.5 - goalX, n.z() + 0.5 - goalZ) <= goalRadius && Math.abs(n.y() - goal.y()) <= 3) {
				return new Path(rebuild(cur), true);
			}
			if (!grid.loaded(n.x(), n.z())) continue;
			for (Node nb : neighbours(n)) {
				int dirX = Integer.signum(nb.x() - n.x()), dirZ = Integer.signum(nb.z() - n.z());
				boolean turns = cur.parent != null && (dirX != cur.dirX || dirZ != cur.dirZ);
				double cost = cur.g + moveCost(n, nb) + (turns ? TURN_PENALTY : 0);
				Rec r = recs.get(nb.key());
				if (r == null) {
					r = new Rec(nb);
					recs.put(nb.key(), r);
				}
				if (r.closed || (r.parent != null && cost >= r.g) || r == s) continue;
				r.parent = cur;
				r.dirX = dirX;
				r.dirZ = dirZ;
				r.g = cost;
				r.f = cost + h(nb, goal);
				open.add(r);
			}
		}
		return new Path(best == s ? List.of() : rebuild(best), false);
	}

	private Node snapToGround(Node n) {
		for (int dy = 0; dy <= 4; dy++) {
			if (standable(n.x(), n.y() - dy, n.z())) return new Node(n.x(), n.y() - dy, n.z());
		}
		return n;
	}

	private double h(Node a, Node b) {
		return a.dist(b) * heuristicWeight;
	}

	private double moveCost(Node a, Node b) {
		double c = (a.x() != b.x() && a.z() != b.z()) ? 1.414 : 1.0;
		if (b.y() > a.y()) c += 0.6;
		if (b.y() < a.y()) c += 0.2 * (a.y() - b.y());
		if (grid.water(b.x(), b.y(), b.z())) c += 2.0;
		c += grid.extraCost(b.x(), b.y(), b.z());
		return c;
	}

	List<Node> neighbours(Node n) {
		List<Node> out = new ArrayList<>(8);
		boolean swimming = grid.water(n.x(), n.y(), n.z());
		for (int[] d : DIRS) {
			int nx = n.x() + d[0], nz = n.z() + d[1];
			boolean diagonal = d[0] != 0 && d[1] != 0;
			if (diagonal && !(clear(n.x() + d[0], n.y(), n.z()) && clear(n.x(), n.y(), n.z() + d[1]))) continue;

			if (standable(nx, n.y(), nz)) {
				Node same = new Node(nx, n.y(), nz);
				if (riseReachable(grid, n, same)) out.add(same);
				continue;
			}
			// subir 1 (salto): hace falta espacio sobre la cabeza en el origen y que la subida real quepa en un salto
			if (!diagonal && grid.passable(n.x(), n.y() + 2, n.z()) && standable(nx, n.y() + 1, nz)) {
				Node up = new Node(nx, n.y() + 1, nz);
				if (riseReachable(grid, n, up)) out.add(up);
				continue;
			}
			// caer
			if (clear(nx, n.y(), nz)) {
				for (int drop = 1; drop <= MAX_DROP; drop++) {
					int y = n.y() - drop;
					if (grid.dangerous(nx, y, nz)) break;
					if (standable(nx, y, nz)) {
						out.add(new Node(nx, y, nz));
						break;
					}
					if (!grid.passable(nx, y, nz)) break;
				}
			}
		}
		if (swimming && grid.passable(n.x(), n.y() + 2, n.z()) && standable(n.x(), n.y() + 1, n.z())) {
			out.add(new Node(n.x(), n.y() + 1, n.z()));
		}
		return out;
	}

	private boolean clear(int x, int y, int z) {
		return grid.passable(x, y, z) && grid.passable(x, y + 1, z);
	}

	private static List<Node> rebuild(Rec r) {
		List<Node> l = new ArrayList<>();
		for (Rec c = r; c != null; c = c.parent) l.add(c.node);
		Collections.reverse(l);
		return l;
	}
}
