package dev.eryos.saoautofarm.debug;

import dev.eryos.saoautofarm.path.AStarPathfinder;
import dev.eryos.saoautofarm.path.BlockGrid;
import dev.eryos.saoautofarm.path.Node;
import dev.eryos.saoautofarm.path.Path;
import dev.eryos.saoautofarm.path.PathExecutor;
import dev.eryos.saoautofarm.path.SearchMonitor;
import dev.eryos.saoautofarm.path.WorldGrid;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.gizmos.GizmoStyle;
import net.minecraft.gizmos.Gizmos;
import net.minecraft.gizmos.TextGizmo;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.Locale;

/**
 * Dibuja en el mundo, en tiempo real, el camino del bot ({@code /saf verpath}): el camino que sigue (tramos rectos y
 * nodos del A*), los saltos previstos, el destino, el punto hacia el que gira, los bloques marcados como obstáculo y
 * la búsqueda que se está calculando (nodos explorados y mejor camino parcial). Usa los "gizmos" de depuración de
 * vanilla, que se recogen cada tick y se dibujan hasta el siguiente.
 */
public final class PathVisualizer {
	private static final int COLOR_PASSED_SEGMENT = 0xFF808080;
	private static final int COLOR_NEXT_SEGMENT = 0xFFFFEE33;
	private static final int COLOR_PATH_SEGMENT = 0xFF33FF66;
	private static final int COLOR_RAW_NODE = 0xFF33CCFF;
	private static final int COLOR_JUMP_NODE = 0xFFFF9900;
	private static final int COLOR_GOAL = 0xFFFF3333;
	private static final int COLOR_STEER_POINT = 0xFFFF33FF;
	private static final int COLOR_BLOCKED = 0xFFFF0000;
	private static final int COLOR_SEARCH_FRONTIER = 0xFFFF8800;
	private static final int COLOR_SEARCH_BEST = 0xFFFFAA00;
	private static final int COLOR_PREFETCH = 0xFF6688FF;
	private static final float PATH_LINE_WIDTH = 3f;
	private static final float THIN_LINE_WIDTH = 2f;
	private static final float NODE_POINT_SIZE = 4f;
	/** Sólo se dibujan nodos a esta distancia del jugador (para no saturar el dibujo). */
	private static final double MAX_DRAW_DISTANCE = 96;
	/** Altura de las líneas sobre el suelo (para que no queden enterradas). */
	private static final double LINE_HEIGHT_ABOVE_FLOOR = 0.15;

	private static boolean enabled;

	private PathVisualizer() {
	}

	public static boolean enabled() {
		return enabled;
	}

	/**
	 * Activa o desactiva la visualización.
	 * @return Nuevo estado
	 */
	public static boolean toggle() {
		enabled = !enabled;
		return enabled;
	}

	/**
	 * Emite los gizmos de este tick (llamar al final de cada tick del cliente).
	 * @param mc Cliente
	 * @param executor Ejecutor de caminos del bot
	 */
	public static void tick(Minecraft mc, PathExecutor executor) {
		if (!enabled || mc.player == null || mc.level == null) return;
		WorldGrid grid = new WorldGrid(mc.level, executor.blockedPositions());
		Vec3 playerPosition = mc.player.position();
		try (Gizmos.TemporaryCollection collection = mc.collectPerTickGizmos()) {
			drawFollowedPath(grid, playerPosition, executor);
			drawGoal(executor);
			drawSteerPoint(mc, executor);
			drawBlockedPositions(executor);
			drawSearch(grid, playerPosition, executor.currentSearch(), executor.isCalculating(), true);
			drawSearch(grid, playerPosition, executor.prefetchSearch(), false, false);
		}
	}

	// ------------------------------------------------------------------ camino seguido

	private static void drawFollowedPath(BlockGrid grid, Vec3 playerPosition, PathExecutor executor) {
		Path path = executor.path() != null ? executor.path() : executor.lastDebugPath();
		if (path == null || path.isEmpty()) return;
		boolean following = executor.path() != null;
		List<Node> waypoints = path.nodes();
		int currentIndex = following ? executor.waypointIndex() : waypoints.size();
		for (int i = 1; i < waypoints.size(); i++) {
			int color = segmentColor(i, currentIndex);
			Gizmos.line(nodePoint(grid, waypoints.get(i - 1)), nodePoint(grid, waypoints.get(i)), color, PATH_LINE_WIDTH)
					.setAlwaysOnTop();
		}
		for (int i = 0; i < waypoints.size(); i++) {
			Node waypoint = waypoints.get(i);
			if (!withinDrawDistance(waypoint, playerPosition)) continue;
			Gizmos.billboardText(String.valueOf(i), nodePoint(grid, waypoint).add(0, 0.6, 0),
					TextGizmo.Style.forColorAndCentered(segmentColor(Math.max(1, i), currentIndex)).withScale(0.4f));
		}
		drawRawNodes(grid, playerPosition, path.rawNodes());
	}

	/** Color de un tramo: gris si ya se ha recorrido, amarillo el que se está recorriendo, verde el resto. */
	private static int segmentColor(int segmentEndIndex, int currentIndex) {
		if (segmentEndIndex < currentIndex) return COLOR_PASSED_SEGMENT;
		if (segmentEndIndex == currentIndex) return COLOR_NEXT_SEGMENT;
		return COLOR_PATH_SEGMENT;
	}

	/** Nodos bloque a bloque del A*; los que exigen saltar se marcan con un cubo naranja. */
	private static void drawRawNodes(BlockGrid grid, Vec3 playerPosition, List<Node> rawNodes) {
		for (int i = 0; i < rawNodes.size(); i++) {
			Node node = rawNodes.get(i);
			if (!withinDrawDistance(node, playerPosition)) continue;
			Vec3 point = nodePoint(grid, node);
			Gizmos.point(point, COLOR_RAW_NODE, NODE_POINT_SIZE).setAlwaysOnTop();
			if (i > 0 && AStarPathfinder.requiresJump(grid, rawNodes.get(i - 1), node)) {
				double rise = AStarPathfinder.rise(grid, rawNodes.get(i - 1), node);
				Gizmos.cuboid(new AABB(point.x - 0.2, point.y, point.z - 0.2, point.x + 0.2, point.y + 0.4, point.z + 0.2),
						GizmoStyle.stroke(COLOR_JUMP_NODE, THIN_LINE_WIDTH)).setAlwaysOnTop();
				Gizmos.billboardText(String.format(Locale.ROOT, "salto %+.2f", rise), point.add(0, 0.9, 0),
						TextGizmo.Style.forColorAndCentered(COLOR_JUMP_NODE).withScale(0.35f));
			}
		}
	}

	// ------------------------------------------------------------------ destino, dirección y obstáculos

	private static void drawGoal(PathExecutor executor) {
		Vec3 goal = executor.goal() != null ? executor.goal() : executor.lastDebugGoal();
		if (goal == null) return;
		float radius = (float) Math.max(0.3, executor.goalRadius());
		Gizmos.circle(goal.add(0, 0.1, 0), radius, GizmoStyle.stroke(COLOR_GOAL, THIN_LINE_WIDTH)).setAlwaysOnTop();
		Gizmos.cuboid(BlockPos.containing(goal), GizmoStyle.stroke(COLOR_GOAL, THIN_LINE_WIDTH)).setAlwaysOnTop();
		Gizmos.billboardText("destino", goal.add(0, 1.6, 0), TextGizmo.Style.forColorAndCentered(COLOR_GOAL).withScale(0.5f));
	}

	private static void drawSteerPoint(Minecraft mc, PathExecutor executor) {
		double[] steerPoint = executor.lastSteerPoint();
		if (steerPoint == null || executor.path() == null) return;
		Vec3 feet = mc.player.position().add(0, 0.1, 0);
		Vec3 target = new Vec3(steerPoint[0], feet.y, steerPoint[1]);
		Gizmos.arrow(feet, target, COLOR_STEER_POINT, THIN_LINE_WIDTH).setAlwaysOnTop();
	}

	private static void drawBlockedPositions(PathExecutor executor) {
		for (Long packed : executor.blockedPositions()) {
			Gizmos.cuboid(BlockPos.of(packed), GizmoStyle.stroke(COLOR_BLOCKED, THIN_LINE_WIDTH)).setAlwaysOnTop();
		}
	}

	// ------------------------------------------------------------------ búsqueda en curso

	/**
	 * Dibuja una búsqueda: si se está calculando, la frontera (nodos explorados recientes) y el mejor camino parcial;
	 * si es un precálculo terminado, su camino en azul.
	 */
	private static void drawSearch(BlockGrid grid, Vec3 playerPosition, SearchMonitor monitor, boolean calculating,
								   boolean immediate) {
		if (monitor == null) return;
		SearchMonitor.Snapshot snapshot = monitor.snapshot();
		if (immediate && !calculating) return; // terminada: ya se dibuja como camino seguido
		int bestColor = immediate ? COLOR_SEARCH_BEST : COLOR_PREFETCH;
		List<Node> best = snapshot.bestPartialPath();
		for (int i = 1; i < best.size(); i++) {
			Gizmos.line(nodePoint(grid, best.get(i - 1)), nodePoint(grid, best.get(i)), bestColor, THIN_LINE_WIDTH)
					.setAlwaysOnTop();
		}
		if (!snapshot.finished()) {
			for (Node node : snapshot.recentlyExpanded()) {
				if (withinDrawDistance(node, playerPosition)) {
					Gizmos.point(nodePoint(grid, node), COLOR_SEARCH_FRONTIER, NODE_POINT_SIZE * 0.6f);
				}
			}
		}
		String label = (immediate ? "calculando" : "precálculo") + ": " + snapshot.expandedNodes() + " nodos, "
				+ snapshot.elapsedMs() + " ms" + (snapshot.finished() ? " (terminado)" : "");
		Node anchor = best.isEmpty() ? snapshot.start() : best.getLast();
		Gizmos.billboardText(label, nodePoint(grid, anchor).add(0, 1.2, 0),
				TextGizmo.Style.forColorAndCentered(bestColor).withScale(0.45f));
	}

	// ------------------------------------------------------------------ utilidades

	/** Punto de dibujo de un nodo: centro del bloque, un poco por encima del suelo real (nieve, losas...). */
	private static Vec3 nodePoint(BlockGrid grid, Node node) {
		double floor = AStarPathfinder.floorY(grid, node.x(), node.y(), node.z());
		return new Vec3(node.x() + 0.5, floor + LINE_HEIGHT_ABOVE_FLOOR, node.z() + 0.5);
	}

	private static boolean withinDrawDistance(Node node, Vec3 playerPosition) {
		double dx = node.x() + 0.5 - playerPosition.x, dz = node.z() + 0.5 - playerPosition.z;
		return dx * dx + dz * dz <= MAX_DRAW_DISTANCE * MAX_DRAW_DISTANCE;
	}
}
