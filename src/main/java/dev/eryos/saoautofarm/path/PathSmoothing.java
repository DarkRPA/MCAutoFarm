package dev.eryos.saoautofarm.path;

import java.util.ArrayList;
import java.util.List;

/**
 * Convierte el camino bloque a bloque del A* en tramos rectos lo más largos posible (prioriza líneas rectas aunque
 * el recorrido sea algo más largo). Un tramo es válido si se puede recorrer en línea recta sin chocar con paredes,
 * subiendo como mucho un salto cada vez (medido con la altura real del suelo: nieve por capas, losas...) y bajando
 * como mucho {@link #MAX_STEP_DOWN}. Lógica pura sobre
 * {@link BlockGrid} para poder testearla.
 */
public final class PathSmoothing {
	/** Separación entre muestras al comprobar una línea recta (bloques). */
	private static final double SAMPLE_STEP = 0.25;
	/** Medio ancho del jugador (algo más para no rozar esquinas): se comprueban también los bordes de la línea. */
	private static final double HALF_WIDTH = 0.45;
	/** Longitud máxima de un tramo recto (nodos del camino original). */
	private static final int MAX_SEGMENT_NODES = 40;
	private static final int MAX_STEP_DOWN = 2;
	/** Margen bajo la altura de un punto de paso con el que se da por alcanzado (en mitad de un salto hacia él). */
	private static final double WAYPOINT_BELOW_TOLERANCE = 0.45;
	/** Columnas llanas mínimas entre dos subidas dentro de un mismo tramo recto. */
	private static final int MIN_COLUMNS_BETWEEN_RISES = 2;
	private static final int NO_GROUND = Integer.MIN_VALUE;

	private PathSmoothing() {
	}

	/**
	 * Simplifica un camino a sus puntos de giro: desde cada punto se salta al nodo más lejano alcanzable en línea recta.
	 * @param grid Vista del mundo
	 * @param nodes Camino bloque a bloque
	 * @return Puntos de paso (incluye siempre el primero y el último)
	 */
	public static List<Node> simplify(BlockGrid grid, List<Node> nodes) {
		if (nodes.size() <= 2) return nodes;
		List<Node> waypoints = new ArrayList<>();
		waypoints.add(nodes.getFirst());
		int current = 0;
		while (current < nodes.size() - 1) {
			int next = furthestReachable(grid, nodes, current);
			waypoints.add(nodes.get(next));
			current = next;
		}
		return waypoints;
	}

	private static int furthestReachable(BlockGrid grid, List<Node> nodes, int from) {
		Node start = nodes.get(from);
		boolean swimming = grid.water(start.x(), start.y(), start.z());
		int last = Math.min(nodes.size() - 1, from + MAX_SEGMENT_NODES);
		for (int candidate = last; candidate > from + 1; candidate--) {
			Node end = nodes.get(candidate);
			if (swimming || grid.water(end.x(), end.y(), end.z())) continue; // en el agua, nodo a nodo
			if (lineWalkable(grid, start.x() + 0.5, start.z() + 0.5, start.y(), end.x() + 0.5, end.z() + 0.5, end.y())) {
				return candidate;
			}
		}
		return from + 1;
	}

	/**
	 * Busca el punto de paso más lejano (a partir de {@code fromIndex}) al que se puede ir en línea recta desde la
	 * posición actual del jugador.
	 * @return Índice del punto al que apuntar (como mínimo {@code fromIndex})
	 */
	public static int furthestDirectNode(BlockGrid grid, double x, double z, int feetY, List<Node> nodes, int fromIndex,
										 int maxLookahead) {
		int lastIndex = Math.min(nodes.size() - 1, fromIndex + maxLookahead);
		for (int i = lastIndex; i > fromIndex; i--) {
			Node candidate = nodes.get(i);
			if (lineWalkable(grid, x, z, feetY, candidate.x() + 0.5, candidate.z() + 0.5, candidate.y())) return i;
		}
		return fromIndex;
	}

	/**
	 * Índice del punto de paso al que dirigirse tras comprobar si el jugador ha alcanzado o sobrepasado alguno de los
	 * próximos (no sólo el actual: al ir en línea recta hacia puntos lejanos puede no pasar cerca de los intermedios).
	 * @param x Posición X del jugador
	 * @param y Posición Y del jugador
	 * @param z Posición Z del jugador
	 * @param waypoints Puntos de paso
	 * @param index Índice actual
	 * @param window Cuántos puntos por delante se comprueban
	 * @param reachedRadius Distancia a la que un punto se da por alcanzado
	 * @return Nuevo índice (igual o mayor que el actual)
	 */
	public static int nextWaypointIndex(double x, double y, double z, List<Node> waypoints, int index, int window,
										double reachedRadius) {
		return nextWaypointIndex(null, x, y, z, waypoints, index, window, reachedRadius);
	}

	/**
	 * Igual que {@link #nextWaypointIndex(double, double, double, List, int, int, double)} pero midiendo la altura de
	 * cada punto de paso desde su suelo real (sobre 2 capas de nieve los pies quedan casi un bloque por debajo del
	 * nivel del nodo).
	 * @param grid Vista del mundo para la altura del suelo, o null para usar el nivel del nodo
	 */
	public static int nextWaypointIndex(BlockGrid grid, double x, double y, double z, List<Node> waypoints, int index,
										int window, double reachedRadius) {
		int last = Math.min(waypoints.size() - 1, index + window);
		for (int i = last; i >= index; i--) {
			Node target = waypoints.get(i);
			double distance = Math.hypot(target.x() + 0.5 - x, target.z() + 0.5 - z);
			double targetFloor = grid == null ? target.y() : AStarPathfinder.floorY(grid, target.x(), target.y(), target.z());
			// en escaleras los puntos están muy juntos en horizontal: sólo cuentan los que están a nuestra altura
			if (!atWaypointHeight(y, targetFloor)) continue;
			boolean reached = distance < reachedRadius;
			boolean passed = i > 0 && distance < 4 && passedSegmentEnd(x, z, waypoints.get(i - 1), target);
			if (reached || passed) return i + 1;
		}
		return index;
	}

	/**
	 * ¿El jugador está a la altura del punto de paso? Un punto más alto sólo se alcanza al subir a él (pies como
	 * mucho {@link #WAYPOINT_BELOW_TOLERANCE} por debajo de su suelo); bajando se admite ir hasta 1,5 bloques por
	 * encima.
	 * @param targetFloor Altura del suelo del punto de paso
	 */
	private static boolean atWaypointHeight(double y, double targetFloor) {
		return y > targetFloor - WAYPOINT_BELOW_TOLERANCE && y < targetFloor + 1.5;
	}

	/** ¿La proyección del punto sobre el tramo (desde, hasta) está ya más allá de su final? */
	private static boolean passedSegmentEnd(double x, double z, Node from, Node to) {
		double sx = to.x() - from.x(), sz = to.z() - from.z();
		double lengthSquared = sx * sx + sz * sz;
		if (lengthSquared < 1e-6) return true;
		double px = x - (from.x() + 0.5), pz = z - (from.z() + 0.5);
		return (px * sx + pz * sz) / lengthSquared >= 1.0;
	}

	/**
	 * ¿Se puede caminar en línea recta entre dos puntos siguiendo el relieve? Recorre la línea y en cada columna
	 * busca el suelo cerca de la altura actual: misma altura, un escalón arriba (con espacio para saltar) o hasta
	 * {@link #MAX_STEP_DOWN} abajo. Los bordes del cuerpo del jugador no pueden tocar paredes ni precipicios.
	 * @param y1 Altura de los pies al inicio
	 * @param y2 Altura de los pies esperada al final
	 */
	public static boolean lineWalkable(BlockGrid grid, double x1, double z1, int y1, double x2, double z2, int y2) {
		double dx = x2 - x1, dz = z2 - z1;
		double length = Math.sqrt(dx * dx + dz * dz);
		if (length < 1e-6) return Math.abs(y1 - y2) <= 1;
		double sideX = -dz / length * HALF_WIDTH, sideZ = dx / length * HALF_WIDTH;
		int samples = (int) Math.ceil(length / SAMPLE_STEP);

		int y = y1;
		int columnX = floor(x1), columnZ = floor(z1);
		int columnsSinceRise = MIN_COLUMNS_BETWEEN_RISES;
		for (int i = 1; i <= samples; i++) {
			double t = (double) i / samples;
			double px = x1 + dx * t, pz = z1 + dz * t;
			int bx = floor(px), bz = floor(pz);
			if (bx != columnX || bz != columnZ) {
				int ground = groundNear(grid, bx, y, bz);
				if (ground == NO_GROUND) return false;
				double rise = AStarPathfinder.floorY(grid, bx, ground, bz) - AStarPathfinder.floorY(grid, columnX, y, columnZ);
				if (rise > AStarPathfinder.MAX_JUMP_RISE) return false; // p.ej. de losa a bloque (1,5) o bloque + 3 capas de nieve
				// los escalones bajos (capas de nieve, losas) se suben andando; sólo los saltos cuentan como subida
				boolean jump = rise > AStarPathfinder.MAX_STEP_RISE;
				if (jump && !grid.passable(columnX, y + 2, columnZ)) return false; // sin espacio para saltar
				// saltos seguidos (escalera empinada): se suben nodo a nodo, no en un tramo recto
				if (jump) {
					if (columnsSinceRise < MIN_COLUMNS_BETWEEN_RISES) return false;
					columnsSinceRise = 0;
				} else {
					columnsSinceRise++;
				}
				// cambio de columna en diagonal exacta: las dos columnas laterales también deben ser transitables
				if (bx != columnX && bz != columnZ
						&& (groundNear(grid, bx, y, columnZ) == NO_GROUND || groundNear(grid, columnX, y, bz) == NO_GROUND)) {
					return false;
				}
				y = ground;
				columnX = bx;
				columnZ = bz;
			}
			if (!bodyEdgeFits(grid, px + sideX, pz + sideZ, y) || !bodyEdgeFits(grid, px - sideX, pz - sideZ, y)) return false;
		}
		return Math.abs(y - y2) <= 1;
	}

	/**
	 * ¿Hay espacio libre para la cabeza al saltar a lo largo de la línea (bloque y+2 libre)?
	 * Se usa para decidir si se puede correr saltando sin golpearse con el techo.
	 */
	public static boolean headroomForJump(BlockGrid grid, double x1, double z1, double x2, double z2, int y) {
		double dx = x2 - x1, dz = z2 - z1;
		double length = Math.sqrt(dx * dx + dz * dz);
		int samples = Math.max(1, (int) Math.ceil(length / SAMPLE_STEP));
		for (int i = 0; i <= samples; i++) {
			double t = (double) i / samples;
			int bx = floor(x1 + dx * t), bz = floor(z1 + dz * t);
			if (!grid.passable(bx, y + 2, bz)) return false;
		}
		return true;
	}

	/** ¿La línea es llana (mismo suelo en todo el tramo)? Para correr saltando sólo en llano. */
	public static boolean flatLine(BlockGrid grid, double x1, double z1, double x2, double z2, int y) {
		double dx = x2 - x1, dz = z2 - z1;
		double length = Math.sqrt(dx * dx + dz * dz);
		int samples = Math.max(1, (int) Math.ceil(length / SAMPLE_STEP));
		for (int i = 0; i <= samples; i++) {
			double t = (double) i / samples;
			if (!AStarPathfinder.standable(grid, floor(x1 + dx * t), y, floor(z1 + dz * t))) return false;
		}
		return true;
	}

	/** Altura de los pies en la columna, buscando cerca de {@code y}; {@link #NO_GROUND} si no hay suelo válido. */
	private static int groundNear(BlockGrid grid, int x, int y, int z) {
		if (AStarPathfinder.standable(grid, x, y, z)) return y;
		int upperLevel = AStarPathfinder.standableLevelAbove(grid, x, y, z);
		if (upperLevel != AStarPathfinder.NO_LEVEL) return upperLevel; // la subida real la valida quien llama
		for (int down = 1; down <= MAX_STEP_DOWN; down++) {
			if (grid.dangerous(x, y - down, z)) return NO_GROUND;
			if (AStarPathfinder.standable(grid, x, y - down, z)) return y - down;
			if (!grid.passable(x, y - down, z)) return NO_GROUND;
		}
		return NO_GROUND;
	}

	/** El borde del cuerpo debe tener suelo a ±1 bloque de la altura actual (ni pared ni precipicio). */
	private static boolean bodyEdgeFits(BlockGrid grid, double x, double z, int y) {
		int bx = floor(x), bz = floor(z);
		return AStarPathfinder.standable(grid, bx, y, bz)
				|| AStarPathfinder.standable(grid, bx, y + 1, bz)
				|| AStarPathfinder.standable(grid, bx, y - 1, bz);
	}

	private static int floor(double v) {
		return (int) Math.floor(v);
	}
}
