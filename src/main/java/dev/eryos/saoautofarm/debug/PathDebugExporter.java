package dev.eryos.saoautofarm.debug;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import dev.eryos.saoautofarm.path.AStarPathfinder;
import dev.eryos.saoautofarm.path.Node;
import dev.eryos.saoautofarm.path.Path;
import dev.eryos.saoautofarm.path.PathExecutor;
import dev.eryos.saoautofarm.path.WorldGrid;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Exporta a JSON una "foto" para depurar atascos del pathfinding:
 * <ul>
 *   <li>estado del movimiento (destino, fallos, bloques marcados como obstáculo e historial de eventos);</li>
 *   <li>el último camino (puntos de paso y nodos bloque a bloque del A*);</li>
 *   <li>una proyección 3D de los bloques de la zona (paleta + índices) con la información que ve el pathfinder;</li>
 *   <li>un mapa cenital en texto para leerlo a simple vista.</li>
 * </ul>
 */
public final class PathDebugExporter {
	/** Margen alrededor del jugador, el destino y el camino (bloques). */
	private static final int HORIZONTAL_PADDING = 6;
	private static final int MAX_HORIZONTAL_SIZE = 128;
	private static final int MAX_VERTICAL_SIZE = 40;
	/** Distancia vertical máxima (desde los pies del jugador) en la que se busca suelo para el mapa de texto. */
	private static final int MAP_HEIGHT_SEARCH = 6;
	private static final String MAP_LEGEND = "Norte arriba (Z-), X crece hacia la derecha. Suelo respecto a los pies del jugador: "
			+ "'.'=mismo nivel, '1'-'6'=más alto, 'a'-'f'=más bajo, '#'=sin suelo transitable, '~'=agua, '!'=peligro. "
			+ "Encima: '@'=jugador, 'G'=destino, 'W'=punto de paso, 'o'=nodo A*, 'X'=bloque marcado como obstáculo.";

	private PathDebugExporter() {
	}

	/**
	 * Genera el JSON y lo guarda.
	 * @param mc Cliente
	 * @param executor Ejecutor de caminos del bot
	 * @param directory Carpeta de salida
	 * @return Fichero escrito
	 */
	public static java.nio.file.Path export(Minecraft mc, PathExecutor executor, java.nio.file.Path directory) throws IOException {
		LocalPlayer player = mc.player;
		ClientLevel level = mc.level;
		WorldGrid grid = new WorldGrid(level, executor.blockedPositions());
		Path path = executor.lastDebugPath();
		Vec3 goal = executor.lastDebugGoal();
		int feetY = (int) Math.floor(player.getY() + 0.5);

		Region region = computeRegion(player, goal, path);
		JsonObject root = new JsonObject();
		root.addProperty("generado", LocalDateTime.now().toString());
		root.addProperty("dimension", level.dimension().identifier().toString());
		root.add("jugador", describePlayer(player, feetY));
		root.add("movimiento", describeMovement(executor, goal));
		root.add("camino", describePath(path));
		root.add("region", region.toJson());
		addBlockProjection(root, level, grid, region);
		root.addProperty("leyendaMapa", MAP_LEGEND);
		root.add("mapa", textMap(grid, region, player, feetY, goal, path, executor.blockedPositions()));

		Files.createDirectories(directory);
		String name = "pathdebug-" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")) + ".json";
		java.nio.file.Path file = directory.resolve(name);
		Gson gson = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
		Files.writeString(file, gson.toJson(root), StandardCharsets.UTF_8);
		return file;
	}

	// ------------------------------------------------------------------ secciones

	private static JsonObject describePlayer(LocalPlayer player, int feetY) {
		JsonObject json = new JsonObject();
		json.add("pos", vector(player.position()));
		json.addProperty("nivelPies", feetY);
		json.addProperty("yaw", round(player.getYRot()));
		json.addProperty("pitch", round(player.getXRot()));
		json.addProperty("enSuelo", player.onGround());
		json.addProperty("enAgua", player.isInWater());
		json.addProperty("colisionHorizontal", player.horizontalCollision);
		return json;
	}

	private static JsonObject describeMovement(PathExecutor executor, Vec3 goal) {
		JsonObject json = new JsonObject();
		json.addProperty("estado", executor.status().name());
		if (goal != null) json.add("destino", vector(goal));
		json.addProperty("indicePuntoActual", executor.waypointIndex());
		json.addProperty("fallos", executor.failures());
		JsonArray blocked = new JsonArray();
		for (long packed : executor.blockedPositions()) blocked.add(blockPos(BlockPos.of(packed)));
		json.add("bloquesMarcadosObstaculo", blocked);
		JsonArray events = new JsonArray();
		for (String event : executor.debugEvents()) events.add(event);
		json.add("eventos", events);
		return json;
	}

	private static JsonObject describePath(Path path) {
		JsonObject json = new JsonObject();
		if (path == null) {
			json.addProperty("disponible", false);
			return json;
		}
		json.addProperty("disponible", true);
		json.addProperty("completo", path.complete());
		json.add("puntosDePaso", nodes(path.nodes()));
		json.add("nodosAStar", nodes(path.rawNodes()));
		return json;
	}

	/**
	 * Proyección 3D: "paleta" con cada estado de bloque distinto (y lo que el pathfinder deduce de él) y "bloques"
	 * como índices de la paleta en orden [y][z] (fila de texto "i,i,i" por x) relativo al origen de la región.
	 * También, por celda, si el jugador cabe de pie ("depie": cadenas de '0'/'1' en el mismo orden).
	 */
	private static void addBlockProjection(JsonObject root, ClientLevel level, WorldGrid grid, Region region) {
		Map<BlockState, Integer> paletteIndex = new LinkedHashMap<>();
		JsonArray palette = new JsonArray();
		JsonArray layers = new JsonArray();
		JsonArray standableLayers = new JsonArray();
		BlockPos.MutableBlockPos cursor = new BlockPos.MutableBlockPos();

		for (int y = region.minY; y <= region.maxY; y++) {
			JsonArray rows = new JsonArray();
			JsonArray standableRows = new JsonArray();
			for (int z = region.minZ; z <= region.maxZ; z++) {
				StringBuilder row = new StringBuilder();
				StringBuilder standableRow = new StringBuilder();
				for (int x = region.minX; x <= region.maxX; x++) {
					cursor.set(x, y, z);
					BlockState state = level.getBlockState(cursor);
					Integer id = paletteIndex.get(state);
					if (id == null) {
						id = paletteIndex.size();
						paletteIndex.put(state, id);
						palette.add(describeState(level, grid, state, cursor));
					}
					if (x > region.minX) row.append(',');
					row.append(id);
					standableRow.append(AStarPathfinder.standable(grid, x, y, z) ? '1' : '0');
				}
				rows.add(row.toString());
				standableRows.add(standableRow.toString());
			}
			layers.add(rows);
			standableLayers.add(standableRows);
		}
		root.add("paleta", palette);
		root.addProperty("ordenBloques", "bloques[y - region.minY][z - region.minZ] es una fila \"i,i,i...\"; el elemento "
				+ "(x - region.minX) es el índice de paleta");
		root.add("bloques", layers);
		root.addProperty("ordenDePie", "depie[y - region.minY][z - region.minZ].charAt(x - region.minX) = '1' si el jugador cabe de pie con los pies en ese bloque");
		root.add("depie", standableLayers);
	}

	private static JsonObject describeState(ClientLevel level, WorldGrid grid, BlockState state, BlockPos pos) {
		JsonObject json = new JsonObject();
		json.addProperty("bloque", state.toString());
		VoxelShape shape = state.getCollisionShape(level, pos);
		json.addProperty("colision", !shape.isEmpty());
		json.addProperty("alturaColision", shape.isEmpty() ? 0.0 : round(shape.max(Direction.Axis.Y)));
		json.addProperty("peligroso", grid.dangerous(pos.getX(), pos.getY(), pos.getZ()));
		json.addProperty("agua", grid.water(pos.getX(), pos.getY(), pos.getZ()));
		return json;
	}

	/** Mapa cenital: una cadena por fila Z con el suelo transitable más cercano a los pies del jugador. */
	private static JsonArray textMap(WorldGrid grid, Region region, LocalPlayer player, int feetY, Vec3 goal, Path path,
									 Set<Long> blocked) {
		Map<Long, Character> overlay = new LinkedHashMap<>();
		if (path != null) {
			for (Node n : path.rawNodes()) overlay.put(columnKey(n.x(), n.z()), 'o');
			for (Node n : path.nodes()) overlay.put(columnKey(n.x(), n.z()), 'W');
		}
		for (long packed : blocked) {
			BlockPos pos = BlockPos.of(packed);
			overlay.put(columnKey(pos.getX(), pos.getZ()), 'X');
		}
		if (goal != null) overlay.put(columnKey((int) Math.floor(goal.x), (int) Math.floor(goal.z)), 'G');
		overlay.put(columnKey(player.getBlockX(), player.getBlockZ()), '@');

		JsonArray rows = new JsonArray();
		for (int z = region.minZ; z <= region.maxZ; z++) {
			StringBuilder row = new StringBuilder();
			for (int x = region.minX; x <= region.maxX; x++) {
				Character mark = overlay.get(columnKey(x, z));
				row.append(mark != null ? mark : groundChar(grid, x, z, feetY));
			}
			rows.add(String.format(Locale.ROOT, "z=%6d %s", z, row));
		}
		return rows;
	}

	private static char groundChar(WorldGrid grid, int x, int z, int feetY) {
		for (int distance = 0; distance <= MAP_HEIGHT_SEARCH; distance++) {
			int[] candidates = distance == 0 ? new int[]{feetY} : new int[]{feetY + distance, feetY - distance};
			for (int y : candidates) {
				if (grid.dangerous(x, y, z) || grid.dangerous(x, y - 1, z)) return '!';
				if (!AStarPathfinder.standable(grid, x, y, z)) continue;
				if (grid.water(x, y, z)) return '~';
				int difference = y - feetY;
				if (difference == 0) return '.';
				return difference > 0 ? (char) ('0' + difference) : (char) ('a' - 1 - difference);
			}
		}
		return '#';
	}

	// ------------------------------------------------------------------ región

	private record Region(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
		JsonObject toJson() {
			JsonObject json = new JsonObject();
			json.addProperty("minX", minX);
			json.addProperty("minY", minY);
			json.addProperty("minZ", minZ);
			json.addProperty("tamX", maxX - minX + 1);
			json.addProperty("tamY", maxY - minY + 1);
			json.addProperty("tamZ", maxZ - minZ + 1);
			return json;
		}
	}

	/** Caja que contiene al jugador, el destino y el camino (con margen), limitada en tamaño alrededor del jugador. */
	private static Region computeRegion(LocalPlayer player, Vec3 goal, Path path) {
		List<int[]> points = new ArrayList<>();
		points.add(new int[]{player.getBlockX(), (int) Math.floor(player.getY()), player.getBlockZ()});
		if (goal != null) points.add(new int[]{(int) Math.floor(goal.x), (int) Math.floor(goal.y), (int) Math.floor(goal.z)});
		if (path != null) {
			for (Node n : path.rawNodes()) points.add(new int[]{n.x(), n.y(), n.z()});
		}
		int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE;
		int maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
		for (int[] p : points) {
			minX = Math.min(minX, p[0]);
			minY = Math.min(minY, p[1]);
			minZ = Math.min(minZ, p[2]);
			maxX = Math.max(maxX, p[0]);
			maxY = Math.max(maxY, p[1]);
			maxZ = Math.max(maxZ, p[2]);
		}
		int half = MAX_HORIZONTAL_SIZE / 2;
		int px = player.getBlockX(), pz = player.getBlockZ(), py = (int) Math.floor(player.getY());
		minX = Math.max(minX - HORIZONTAL_PADDING, px - half);
		maxX = Math.min(maxX + HORIZONTAL_PADDING, px + half - 1);
		minZ = Math.max(minZ - HORIZONTAL_PADDING, pz - half);
		maxZ = Math.min(maxZ + HORIZONTAL_PADDING, pz + half - 1);
		minY = Math.max(minY - 3, py - MAX_VERTICAL_SIZE / 2);
		maxY = Math.min(maxY + 4, py + MAX_VERTICAL_SIZE / 2 - 1);
		return new Region(minX, minY, minZ, maxX, maxY, maxZ);
	}

	// ------------------------------------------------------------------ utilidades

	private static JsonArray nodes(List<Node> nodes) {
		JsonArray array = new JsonArray();
		for (Node n : nodes) {
			JsonArray xyz = new JsonArray();
			xyz.add(n.x());
			xyz.add(n.y());
			xyz.add(n.z());
			array.add(xyz);
		}
		return array;
	}

	private static JsonArray vector(Vec3 v) {
		JsonArray array = new JsonArray();
		array.add(round(v.x));
		array.add(round(v.y));
		array.add(round(v.z));
		return array;
	}

	private static JsonArray blockPos(BlockPos pos) {
		JsonArray array = new JsonArray();
		array.add(pos.getX());
		array.add(pos.getY());
		array.add(pos.getZ());
		return array;
	}

	private static long columnKey(int x, int z) {
		return ((long) x << 32) ^ (z & 0xFFFFFFFFL);
	}

	private static double round(double v) {
		return Math.round(v * 100) / 100.0;
	}
}
