package dev.eryos.saoautofarm.zones;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Spot de farmeo: un punto del mapa donde aparecen ciertos mobs/recursos. El bot se queda en el spot y ataca/recolecta
 * lo que aparezca a su alrededor. Los automáticos salen de los avistamientos; los manuales los crea el usuario.
 */
public final class Zone {
	public String id;
	public String name;
	public String dimension;
	public boolean manual;
	/** MOB, RESOURCE o MIXED (manuales). */
	public String kind;
	public double x, z, centerY;
	/** Radio que cubren los avistamientos del spot (o el elegido por el usuario). */
	public double radius;
	/** modelo -> nº de avistamientos (celdas distintas) en el spot. */
	public Map<String, Integer> models = new LinkedHashMap<>();
	/** Sólo para migrar zonas manuales antiguas (polígonos). */
	public List<Geo.P> polygon;

	public Geo.P center() {
		return new Geo.P(x, z);
	}

	public double distanceTo(double px, double pz) {
		return Math.hypot(px - x, pz - z);
	}

	public boolean contains(double px, double pz) {
		return distanceTo(px, pz) <= radius;
	}

	public String dominantModel() {
		return models.entrySet().stream().max(Map.Entry.comparingByValue()).map(Map.Entry::getKey).orElse("?");
	}

	public int total() {
		return models.values().stream().mapToInt(Integer::intValue).sum();
	}

	/** Convierte una zona manual antigua (polígono) en spot. */
	void migrateLegacy() {
		if (polygon == null || polygon.isEmpty()) return;
		if (radius <= 0) {
			Geo.P c = Geo.centroid(polygon);
			x = c.x();
			z = c.z();
			double r = 0;
			for (Geo.P p : polygon) r = Math.max(r, Math.hypot(p.x() - x, p.z() - z));
			radius = Math.max(8, r);
		}
		polygon = null;
	}
}
