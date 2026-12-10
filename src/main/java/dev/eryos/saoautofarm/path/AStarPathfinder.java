package dev.eryos.saoautofarm.path;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;

/**
 * A* sobre bloques: andar (8 direcciones), subir 1 bloque saltando, caer hasta {@link #MAX_DROP} bloques y nadar.
 */
public final class AStarPathfinder {
	public static final int MAX_DROP = 3;
	private static final int[][] DIRS = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {1, -1}, {-1, 1}, {-1, -1}};

	private final BlockGrid grid;
	private final int maxNodes;

	public AStarPathfinder(BlockGrid grid, int maxNodes) {
		this.grid = grid;
		this.maxNodes = maxNodes;
	}

	private static final class Rec {
		final Node node;
		Rec parent;
		double g, f;
		boolean closed;

		Rec(Node node) {
			this.node = node;
		}
	}

	public boolean standable(int x, int y, int z) {
		if (!grid.passable(x, y, z) || !grid.passable(x, y + 1, z)) return false;
		return grid.solid(x, y - 1, z) || grid.water(x, y, z) || grid.water(x, y - 1, z);
	}

	/**
	 * @param goalRadius distancia horizontal al objetivo que se considera "llegado".
	 */
	public Path find(Node start, Node goal, double goalRadius) {
		start = snapToGround(start);
		Map<Long, Rec> recs = new HashMap<>();
		PriorityQueue<Rec> open = new PriorityQueue<>((a, b) -> Double.compare(a.f, b.f));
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
			Node n = cur.node;
			double hd = h(n, goal);
			if (hd < bestH) {
				bestH = hd;
				best = cur;
			}
			if (Math.hypot(n.x() - goal.x(), n.z() - goal.z()) <= goalRadius && Math.abs(n.y() - goal.y()) <= 3) {
				return new Path(rebuild(cur), true);
			}
			if (!grid.loaded(n.x(), n.z())) continue;
			for (Node nb : neighbours(n)) {
				double cost = cur.g + moveCost(n, nb);
				Rec r = recs.computeIfAbsent(nb.key(), k -> new Rec(nb));
				if (r.closed || (r.parent != null && cost >= r.g) || r == s) continue;
				r.parent = cur;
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

	private static double h(Node a, Node b) {
		return a.dist(b) * 1.1;
	}

	private double moveCost(Node a, Node b) {
		double c = (a.x() != b.x() && a.z() != b.z()) ? 1.414 : 1.0;
		if (b.y() > a.y()) c += 0.6;
		if (b.y() < a.y()) c += 0.2 * (a.y() - b.y());
		if (grid.water(b.x(), b.y(), b.z())) c += 2.0;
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
				out.add(new Node(nx, n.y(), nz));
				continue;
			}
			// subir 1 (salto): hace falta espacio sobre la cabeza en el origen
			if (!diagonal && grid.passable(n.x(), n.y() + 2, n.z()) && standable(nx, n.y() + 1, nz)) {
				out.add(new Node(nx, n.y() + 1, nz));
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
