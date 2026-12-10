package dev.eryos.saoautofarm.path;

import java.util.List;

/**
 * Suavizado del camino al vuelo: en vez de ir de casilla en casilla (giros de 45º/90º), el jugador apunta al nodo
 * más lejano al que puede llegar en línea recta. Lógica pura sobre {@link BlockGrid} para poder testearla.
 */
public final class PathSmoothing {
	/** Separación entre muestras al comprobar una línea recta (bloques). */
	private static final double SAMPLE_STEP = 0.3;
	/** Medio ancho del jugador: se comprueban también los dos bordes de la línea. */
	private static final double HALF_WIDTH = 0.3;

	private PathSmoothing() {
	}

	/**
	 * Busca el nodo más lejano (a partir de {@code fromIndex}) al que se puede ir en línea recta desde la posición
	 * actual sin cambiar de altura ni pisar huecos.
	 * @param grid Vista del mundo
	 * @param x Posición X actual del jugador
	 * @param z Posición Z actual del jugador
	 * @param nodes Nodos del camino
	 * @param fromIndex Nodo siguiente al que se dirige el jugador
	 * @param maxLookahead Cuántos nodos por delante se miran como máximo
	 * @return Índice del nodo al que apuntar (como mínimo {@code fromIndex})
	 */
	public static int furthestDirectNode(BlockGrid grid, double x, double z, List<Node> nodes, int fromIndex, int maxLookahead) {
		int lastIndex = Math.min(nodes.size() - 1, fromIndex + maxLookahead);
		int levelY = nodes.get(fromIndex).y();
		int best = fromIndex;
		for (int i = fromIndex + 1; i <= lastIndex; i++) {
			Node candidate = nodes.get(i);
			if (candidate.y() != levelY) break; // los cambios de altura se hacen nodo a nodo
			if (!straightLineWalkable(grid, x, z, candidate.x() + 0.5, candidate.z() + 0.5, levelY)) break;
			best = i;
		}
		return best;
	}

	/** ¿Se puede caminar en línea recta entre dos puntos a la altura dada (incluyendo el ancho del jugador)? */
	public static boolean straightLineWalkable(BlockGrid grid, double x1, double z1, double x2, double z2, int y) {
		double dx = x2 - x1, dz = z2 - z1;
		double length = Math.sqrt(dx * dx + dz * dz);
		if (length < 1e-6) return true;
		double sideX = -dz / length * HALF_WIDTH, sideZ = dx / length * HALF_WIDTH;
		int samples = (int) Math.ceil(length / SAMPLE_STEP);
		for (int i = 0; i <= samples; i++) {
			double t = (double) i / samples;
			double px = x1 + dx * t, pz = z1 + dz * t;
			if (!walkableAt(grid, px, pz, y)) return false;
			if (!walkableAt(grid, px + sideX, pz + sideZ, y)) return false;
			if (!walkableAt(grid, px - sideX, pz - sideZ, y)) return false;
		}
		return true;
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
			int bx = (int) Math.floor(x1 + dx * t), bz = (int) Math.floor(z1 + dz * t);
			if (!grid.passable(bx, y + 2, bz)) return false;
		}
		return true;
	}

	private static boolean walkableAt(BlockGrid grid, double x, double z, int y) {
		return AStarPathfinder.standable(grid, (int) Math.floor(x), y, (int) Math.floor(z));
	}
}
