package dev.eryos.saoautofarm.debug;

import dev.eryos.saoautofarm.Bot;
import dev.eryos.saoautofarm.control.InputController;
import dev.eryos.saoautofarm.path.AStarPathfinder;
import dev.eryos.saoautofarm.path.Node;
import dev.eryos.saoautofarm.path.Path;
import dev.eryos.saoautofarm.path.PathExecutor;
import dev.eryos.saoautofarm.path.SearchMonitor;
import dev.eryos.saoautofarm.path.WorldGrid;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Panel de depuración del movimiento en pantalla (con {@code /saf verpath} activo): estado del ejecutor, destino,
 * punto de paso, cálculo en curso, nivel de los pies y suelo real, decisión de movimiento, teclas pulsadas y último
 * evento. Se dibuja a la derecha de la pantalla para no tapar la línea de estado del bot.
 */
public final class PathDebugHud {
	private static final int PANEL_BACKGROUND = 0xA0000000;
	private static final int TITLE_COLOR = 0xFF55FFFF;
	private static final int TEXT_COLOR = 0xFFFFFFFF;
	private static final int LINE_HEIGHT = 10;
	private static final int MARGIN = 4;

	private PathDebugHud() {
	}

	public static void render(GuiGraphicsExtractor graphics, DeltaTracker delta) {
		Minecraft mc = Minecraft.getInstance();
		if (!PathVisualizer.enabled() || mc.player == null || mc.level == null) return;
		Bot bot = Bot.get();
		List<String> lines = describe(mc, bot.path, bot.input);

		int width = 0;
		for (String line : lines) width = Math.max(width, mc.font.width(line));
		int panelWidth = width + 2 * MARGIN;
		int left = graphics.guiWidth() - panelWidth - 2;
		int top = 2;
		int panelHeight = (lines.size() + 1) * LINE_HEIGHT + 2 * MARGIN;
		graphics.fill(left, top, left + panelWidth, top + panelHeight, PANEL_BACKGROUND);
		graphics.text(mc.font, "Depuración de camino (/saf verpath)", left + MARGIN, top + MARGIN, TITLE_COLOR);
		for (int i = 0; i < lines.size(); i++) {
			graphics.text(mc.font, lines.get(i), left + MARGIN, top + MARGIN + (i + 1) * LINE_HEIGHT, TEXT_COLOR);
		}
	}

	/** Líneas de texto del panel. */
	private static List<String> describe(Minecraft mc, PathExecutor executor, InputController input) {
		LocalPlayer player = mc.player;
		List<String> lines = new ArrayList<>();
		lines.add("Estado: " + executor.status() + "  fallos " + executor.failures() + "  atasco " + executor.stuckTicks() + " ticks");

		Vec3 goal = executor.goal();
		if (goal != null) {
			double distance = Math.hypot(goal.x - player.getX(), goal.z - player.getZ());
			lines.add(String.format(Locale.ROOT, "Destino: %.1f, %.1f, %.1f  (radio %.1f, a %.1f m)", goal.x, goal.y, goal.z,
					executor.goalRadius(), distance));
		} else {
			lines.add("Destino: -");
		}

		Path path = executor.path();
		if (path != null) {
			lines.add("Punto de paso: " + executor.waypointIndex() + "/" + path.nodes().size() + "  nodos A* "
					+ path.rawNodes().size() + "  completo " + (path.complete() ? "sí" : "no (parcial)"));
		} else {
			lines.add("Punto de paso: sin camino");
		}
		lines.add("Cálculo: " + describeSearch(executor.currentSearch(), executor.isCalculating()));
		lines.add("Precálculo: " + describeSearch(executor.prefetchSearch(), false));

		WorldGrid grid = new WorldGrid(mc.level, executor.blockedPositions());
		Node feet = PathExecutor.playerNode(player);
		double floor = AStarPathfinder.floorY(grid, feet.x(), feet.y(), feet.z());
		lines.add(String.format(Locale.ROOT, "Pies: y %.3f  nodo %d  suelo %.3f  %s", player.getY(), feet.y(), floor,
				player.onGround() ? "en el suelo" : "en el aire"));
		lines.add("Movimiento: " + executor.movementDecision());
		lines.add("Teclas: " + describeKeys(input));

		List<String> events = executor.debugEvents();
		if (!events.isEmpty()) lines.add("Último evento: " + events.getLast());
		return lines;
	}

	private static String describeSearch(SearchMonitor monitor, boolean calculating) {
		if (monitor == null) return "-";
		SearchMonitor.Snapshot snapshot = monitor.snapshot();
		String state = calculating || !snapshot.finished() ? "en curso" : "terminado";
		return state + ", " + snapshot.expandedNodes() + " nodos, " + snapshot.elapsedMs() + " ms";
	}

	private static String describeKeys(InputController input) {
		StringBuilder keys = new StringBuilder();
		if (input.forward) keys.append("avanzar ");
		if (input.back) keys.append("atrás ");
		if (input.left) keys.append("izquierda ");
		if (input.right) keys.append("derecha ");
		if (input.jump) keys.append("saltar ");
		if (input.sprint) keys.append("correr ");
		if (input.sneak) keys.append("agacharse ");
		return keys.isEmpty() ? "ninguna" : keys.toString().trim();
	}
}
