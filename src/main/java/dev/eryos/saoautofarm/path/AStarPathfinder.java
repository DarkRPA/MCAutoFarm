package dev.eryos.saoautofarm.path;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;

/**
 * A* sobre bloques: andar (8 direcciones), subir 1 bloque saltando, caer hasta {@link #MAX_DROP} bloques y nadar.
 * Las subidas se deciden con la altura real del suelo ({@link #floorY}), no con el nivel del nodo: la nieve por capas,
 * las losas o los caminos de tierra hacen que entre dos nodos haya escalones que se suben andando (&le;
 * {@link #MAX_STEP_RISE}), saltando (&le; {@link #MAX_JUMP_RISE}, p.ej. un bloque + 2 capas de nieve) o que son
 * imposibles (un bloque + 3 capas de nieve o más) y obligan a buscar otra ruta.
 * Usa una heurística ponderada (A* "voraz"): con peso &gt; 1 expande muchos menos nodos a cambio de caminos algo
 * más largos que el óptimo, que el ejecutor luego suaviza. Se puede cancelar interrumpiendo el hilo.
 */
public final class AStarPathfinder {
	public static final int MAX_DROP = 3;
	/**
	 * Coste extra por cada bloque de caída por encima de {@link #MAX_DROP} (cada uno quita un punto de vida): mucho
	 * mayor que cualquier rodeo razonable, para que sólo se elija si no hay otra salida.
	 */
	public static final double FALL_DAMAGE_COST_PER_BLOCK = 25;
	/** Subida máxima con un salto (el salto de vanilla alcanza ~1,25; se deja margen). */
	public static final double MAX_JUMP_RISE = 1.15;
	/** Subida que se hace andando sin saltar (escalón automático de vanilla: 0,6). */
	public static final double MAX_STEP_RISE = 0.6;
	/** Diferencia de nivel con el destino que se da por llegada si no se indica otra. */
	public static final int DEFAULT_GOAL_MAX_LEVEL_DIFFERENCE = 3;
	/** Resultado de {@link #standableLevelAbove} cuando no hay nivel válido. */
	public static final int NO_LEVEL = Integer.MIN_VALUE;
	/** Coste extra de un movimiento que exige saltar. */
	private static final double JUMP_COST = 0.6;
	/** Margen para decidir sobre qué bloque se apoyan los pies (imprecisión de coma flotante). */
	private static final double FEET_EPSILON = 0.01;
	private static final int[][] DIRS = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {1, -1}, {-1, 1}, {-1, -1}};

	/** Coste extra por cambiar de dirección: favorece tramos rectos aunque sean algo más largos. */
	private static final double TURN_PENALTY = 0.35;
	/** Cada cuántas expansiones se comprueba si el cálculo se ha cancelado. */
	private static final int INTERRUPT_CHECK_INTERVAL = 512;
	/** Cada cuántas expansiones se publica el mejor camino parcial al monitor de depuración. */
	private static final int MONITOR_PUBLISH_INTERVAL = 128;

	private final BlockGrid grid;
	private final int maxNodes;
	private final double heuristicWeight;
	/** Observador de la búsqueda en curso (para dibujarla en vivo), o null. */
	private SearchMonitor monitor;
	/** Diferencia de nivel máxima con el destino para darlo por alcanzado (la misma que usa el ejecutor). */
	private int goalMaxLevelDifference = DEFAULT_GOAL_MAX_LEVEL_DIFFERENCE;
	/** Caída máxima admitida (bloques). Por encima de {@link #MAX_DROP} hace daño: sólo en modo escape. */
	private int maxDrop = MAX_DROP;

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
		return rise(grid, a, b) <= MAX_JUMP_RISE;
	}

	/** Diferencia de altura real del suelo entre dos nodos (positiva al subir). */
	public static double rise(BlockGrid grid, Node from, Node to) {
		return floorY(grid, to.x(), to.y(), to.z()) - floorY(grid, from.x(), from.y(), from.z());
	}

	/** ¿Pasar del nodo a al b exige saltar (el escalón es más alto que lo que se sube andando)? */
	public static boolean requiresJump(BlockGrid grid, Node from, Node to) {
		return rise(grid, from, to) > MAX_STEP_RISE;
	}

	/**
	 * Nivel del nodo (Y del bloque que ocupan los pies) de un jugador apoyado en el suelo. Los pies están sobre la
	 * parte superior de la colisión del bloque de debajo: con 2-4 capas de nieve, una alfombra o una losa los pies
	 * quedan dentro del bloque de la nieve/losa, pero el nodo es el bloque de encima. Redondear (y + 0,5) colocaba al
	 * jugador dentro de la nieve cuando ésta medía menos de media altura.
	 * @param feetY Altura de los pies
	 * @return Y del nodo
	 */
	public static int groundedNodeY(double feetY) {
		return (int) Math.floor(feetY - FEET_EPSILON) + 1;
	}

	/**
	 * Primer nivel por encima de {@code fromY} (uno o dos más arriba) en el que se puede estar de pie en la columna.
	 * Dos niveles más arriba aparece cuando el bloque de delante tiene nieve encima: el nodo queda sobre la nieve.
	 * Si se puede subir hay que comprobarlo después con la altura real del suelo ({@link #rise}).
	 * @return Nivel encontrado o {@link #NO_LEVEL}
	 */
	public static int standableLevelAbove(BlockGrid grid, int x, int fromY, int z) {
		if (standable(grid, x, fromY + 1, z)) return fromY + 1;
		if (grid.solid(x, fromY, z) && standable(grid, x, fromY + 2, z)) return fromY + 2;
		return NO_LEVEL;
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
		try {
			Path result = search(start, goal, goalRadius, goalX, goalZ);
			if (monitor != null) monitor.publishBestPartialPath(result.nodes());
			return result;
		} finally {
			if (monitor != null) monitor.markFinished();
		}
	}

	/**
	 * Activa la publicación del progreso de la búsqueda (nodos explorados y mejor camino parcial).
	 * @param monitor Monitor que recibe el progreso, o null para desactivarlo
	 */
	public void setMonitor(SearchMonitor monitor) {
		this.monitor = monitor;
	}

	/**
	 * Cuántos niveles por encima o por debajo del destino cuentan como llegada.
	 * @param levels Diferencia máxima de nivel (1 para entidades a las que hay que alcanzar)
	 */
	public void setGoalMaxLevelDifference(int levels) {
		this.goalMaxLevelDifference = levels;
	}

	/**
	 * Caída máxima admitida. Con más de {@link #MAX_DROP} se aceptan caídas con daño (modo escape: el jugador está
	 * en una cornisa o un hueco del que sólo se sale saltando abajo).
	 * @param blocks Bloques de caída
	 */
	public void setMaxDrop(int blocks) {
		this.maxDrop = Math.max(MAX_DROP, blocks);
	}

	private Path search(Node start, Node goal, double goalRadius, double goalX, double goalZ) {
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
			if (monitor != null) {
				monitor.onExpanded(n);
				if (expanded % MONITOR_PUBLISH_INTERVAL == 0) monitor.publishBestPartialPath(rebuild(best));
			}
			if (Math.hypot(n.x() + 0.5 - goalX, n.z() + 0.5 - goalZ) <= goalRadius && Math.abs(n.y() - goal.y()) <= goalMaxLevelDifference) {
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
		// pies dentro de un bloque con colisión baja (nieve, alfombra): el nodo es el de encima
		if (!standable(n.x(), n.y(), n.z()) && standable(n.x(), n.y() + 1, n.z())) return new Node(n.x(), n.y() + 1, n.z());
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
		if (requiresJump(grid, a, b)) c += JUMP_COST;
		int fall = a.y() - b.y();
		if (fall > 0) c += 0.2 * fall;
		if (fall > MAX_DROP) c += FALL_DAMAGE_COST_PER_BLOCK * (fall - MAX_DROP);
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
				// mismo nivel de nodo, pero el suelo puede ser más alto (p.ej. de 2 a 8 capas de nieve)
				if (climbable(n, same)) out.add(same);
				continue;
			}
			// subir: un bloque (saltando), unas capas de nieve / una losa (andando) o un bloque con nieve encima, cuyo
			// nodo está dos niveles más arriba aunque la subida real sea sólo algo más de un bloque
			int upperLevel = standableLevelAbove(grid, nx, n.y(), nz);
			if (upperLevel != NO_LEVEL) {
				Node up = new Node(nx, upperLevel, nz);
				if (!diagonal && climbable(n, up)) out.add(up);
				continue;
			}
			// caer
			if (clear(nx, n.y(), nz)) {
				for (int drop = 1; drop <= maxDrop; drop++) {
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

	/**
	 * ¿Se puede pasar de un nodo a otro vecino según la altura real del suelo? Hasta {@link #MAX_STEP_RISE} se sube
	 * andando; hasta {@link #MAX_JUMP_RISE} saltando, para lo que hace falta espacio libre sobre la cabeza en el
	 * origen; más alto es imposible (hay que buscar otra ruta).
	 */
	private boolean climbable(Node from, Node to) {
		double rise = rise(grid, from, to);
		if (rise > MAX_JUMP_RISE) return false;
		if (rise <= MAX_STEP_RISE) return true;
		return grid.passable(from.x(), from.y() + 2, from.z());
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
