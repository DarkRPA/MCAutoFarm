package dev.eryos.saoautofarm.zones;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/**
 * Construye spots automáticos: los avistamientos se agrupan en una cuadrícula fija (mobs y recursos por separado).
 * Cada celda con avistamientos es un spot situado en su centroide. El id depende sólo de la celda: es estable.
 */
public final class ZoneBuilder {
	private ZoneBuilder() {
	}

	public static List<Zone> build(String dimension, List<Sighting> sightings, int cellSize, int minSightings,
								   Function<String, String> displayName) {
		Map<String, List<Sighting>> cells = new LinkedHashMap<>();
		for (Sighting s : sightings) {
			int cx = Math.floorDiv((int) Math.floor(s.x()), cellSize);
			int cz = Math.floorDiv((int) Math.floor(s.z()), cellSize);
			cells.computeIfAbsent(s.kind() + ":" + cx + "," + cz, k -> new ArrayList<>()).add(s);
		}
		List<Zone> zones = new ArrayList<>();
		for (Map.Entry<String, List<Sighting>> e : cells.entrySet()) {
			List<Sighting> pts = e.getValue();
			if (pts.size() < Math.max(1, minSightings)) continue;
			Zone z = new Zone();
			z.dimension = dimension;
			z.kind = pts.getFirst().kind();
			z.manual = false;
			z.id = "auto:" + e.getKey().toLowerCase();
			double x = 0, y = 0, zz = 0;
			Map<String, Integer> counts = new LinkedHashMap<>();
			for (Sighting s : pts) {
				x += s.x();
				y += s.y();
				zz += s.z();
				counts.merge(s.model(), 1, Integer::sum);
			}
			z.x = x / pts.size();
			z.centerY = y / pts.size();
			z.z = zz / pts.size();
			double r = 0;
			for (Sighting s : pts) r = Math.max(r, Math.hypot(s.x() - z.x, s.z() - z.z));
			z.radius = Math.max(8, r + 4);
			counts.entrySet().stream().sorted(Map.Entry.<String, Integer>comparingByValue().reversed())
					.forEachOrdered(c -> z.models.put(c.getKey(), c.getValue()));
			String dom = z.dominantModel();
			z.name = displayName.apply(dom) + (z.models.size() > 1 ? " +" + (z.models.size() - 1) : "")
					+ " (" + Math.round(z.x) + ", " + Math.round(z.z) + ")";
			zones.add(z);
		}
		zones.sort(Comparator.comparing(zn -> zn.name));
		return zones;
	}
}
