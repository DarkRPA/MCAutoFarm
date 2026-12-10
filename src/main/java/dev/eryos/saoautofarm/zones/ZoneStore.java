package dev.eryos.saoautofarm.zones;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import dev.eryos.saoautofarm.config.ModConfig;
import dev.eryos.saoautofarm.drops.DropStats;

import java.io.Reader;
import java.io.Writer;
import java.lang.reflect.Type;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * Persistencia por servidor: avistamientos y zonas manuales por dimensión, y estadísticas de drops.
 * Ficheros en config/saoautofarm/&lt;servidor&gt;/.
 */
public final class ZoneStore {
	private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
	private static final Type SIGHTINGS_T = new TypeToken<Map<String, Map<String, Sighting>>>() {}.getType();
	private static final Type ZONES_T = new TypeToken<List<Zone>>() {}.getType();

	private final Path dir;
	private final ModConfig cfg;
	private final Function<String, String> displayName;
	private Map<String, Map<String, Sighting>> sightings = new HashMap<>();
	private List<Zone> manual = new ArrayList<>();
	private DropStats drops = new DropStats();

	private final Map<String, List<Zone>> autoCache = new HashMap<>();
	private final Map<String, Boolean> dirty = new HashMap<>();
	private final Map<String, Long> lastBuild = new HashMap<>();
	private boolean forced;
	private boolean unsaved;
	private int version;

	public ZoneStore(Path dir, ModConfig cfg, Function<String, String> displayName) {
		this.dir = dir;
		this.cfg = cfg;
		this.displayName = displayName;
		load();
	}

	// ------------------------------------------------------------------ avistamientos

	/** Registra una entidad vista. Se deduplica por celda para que la densidad represente el área cubierta. */
	public void sight(String dim, String model, String kind, double x, double y, double z, long now) {
		int c = Math.max(1, cfg.sightingCell);
		String id = model + "@" + Math.floorDiv((int) Math.floor(x), c) + "," + Math.floorDiv((int) Math.floor(z), c)
				+ "," + Math.floorDiv((int) Math.floor(y), 8);
		Map<String, Sighting> m = sightings.computeIfAbsent(dim, k -> new LinkedHashMap<>());
		Sighting prev = m.get(id);
		if (prev == null) {
			m.put(id, new Sighting(id, model, kind, x, y, z, now));
			dirty.put(dim, true);
			unsaved = true;
		} else if (now - prev.lastSeen() > 60_000) {
			m.put(id, new Sighting(id, model, kind, prev.x(), prev.y(), prev.z(), now));
			unsaved = true;
		}
	}

	public int sightingCount(String dim) {
		return sightings.getOrDefault(dim, Map.of()).size();
	}

	public void clearSightings(String dim, String model) {
		Map<String, Sighting> m = sightings.get(dim);
		if (m == null) return;
		if (model == null) m.clear();
		else m.values().removeIf(s -> s.model().equals(model));
		dirty.put(dim, true);
		forced = true;
		unsaved = true;
	}

	// ------------------------------------------------------------------ zonas

	/** Zonas (automáticas + manuales) de una dimensión. */
	public List<Zone> zones(String dim) {
		long nowMs = System.currentTimeMillis();
		boolean due = nowMs - lastBuild.getOrDefault(dim, 0L) > 5_000 || forced;
		if (!autoCache.containsKey(dim) || (dirty.getOrDefault(dim, true) && due)) {
			lastBuild.put(dim, nowMs);
			forced = false;
			List<Sighting> pts = new ArrayList<>(sightings.getOrDefault(dim, Map.of()).values());
			List<Zone> auto = ZoneBuilder.build(dim, pts, cfg.spotCellSize, cfg.spotMinSightings, displayName);
			for (Zone z : manual) {
				if (!z.dimension.equals(dim)) continue;
				Map<String, Integer> counts = new LinkedHashMap<>();
				for (Sighting s : pts) {
					if (z.contains(s.x(), s.z())) counts.merge(s.model(), 1, Integer::sum);
				}
				z.models.clear();
				counts.entrySet().stream().sorted(Map.Entry.<String, Integer>comparingByValue().reversed())
						.forEachOrdered(e -> z.models.put(e.getKey(), e.getValue()));
			}
			autoCache.put(dim, auto);
			dirty.put(dim, false);
			version++;
		}
		List<Zone> all = new ArrayList<>(manual.stream().filter(z -> z.dimension.equals(dim)).toList());
		all.addAll(autoCache.get(dim));
		return all;
	}

	/** Cambia cada vez que se recalculan las zonas (para refrescar el mapa). */
	public int version() {
		return version;
	}

	public Zone addManual(String dim, String name, double x, double y, double z0, double radius) {
		Zone z = new Zone();
		z.id = "manual:" + System.currentTimeMillis();
		z.name = name;
		z.dimension = dim;
		z.manual = true;
		z.kind = "MIXED";
		z.x = x;
		z.z = z0;
		z.centerY = y;
		z.radius = radius;
		manual.add(z);
		dirty.put(dim, true);
		forced = true;
		unsaved = true;
		return z;
	}

	public boolean renameManual(String id, String name) {
		for (Zone z : manual) {
			if (z.id.equals(id)) {
				z.name = name;
				forced = true;
				dirty.replaceAll((k, v) -> true);
				unsaved = true;
				return true;
			}
		}
		return false;
	}

	public boolean removeManual(String id) {
		boolean r = manual.removeIf(z -> z.id.equals(id));
		if (r) {
			dirty.replaceAll((k, v) -> true);
			forced = true;
			unsaved = true;
		}
		return r;
	}

	public DropStats drops() {
		return drops;
	}

	public void markDirty() {
		unsaved = true;
	}

	// ------------------------------------------------------------------ IO

	private void load() {
		sightings = read(dir.resolve("sightings.json"), SIGHTINGS_T, new HashMap<>());
		manual = read(dir.resolve("manual_zones.json"), ZONES_T, new ArrayList<>());
		manual.forEach(Zone::migrateLegacy);
		drops = read(dir.resolve("drops.json"), DropStats.class, new DropStats());
	}

	private static <T> T read(Path p, Type t, T def) {
		if (!Files.isRegularFile(p)) return def;
		try (Reader r = Files.newBufferedReader(p)) {
			T v = GSON.fromJson(r, t);
			return v != null ? v : def;
		} catch (Exception e) {
			return def;
		}
	}

	public void saveIfNeeded() {
		if (!unsaved) return;
		unsaved = false;
		try {
			Files.createDirectories(dir);
			write(dir.resolve("sightings.json"), sightings);
			write(dir.resolve("manual_zones.json"), manual);
			write(dir.resolve("drops.json"), drops);
		} catch (Exception ignored) {
		}
	}

	private static void write(Path p, Object o) throws java.io.IOException {
		Path tmp = p.resolveSibling(p.getFileName() + ".tmp");
		try (Writer w = Files.newBufferedWriter(tmp)) {
			GSON.toJson(o, w);
		}
		Files.move(tmp, p, java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE);
	}
}
