package dev.eryos.saoautofarm.drops;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Estadísticas aprendidas de drops por modelo. Probabilidad = nº de kills en los que cayó el item / kills totales.
 * Es serializable con Gson tal cual.
 */
public final class DropStats {
	public static final class ItemStat {
		public int timesDropped;
		public long totalQuantity;
		public String displayName;
	}

	public static final class ModelStat {
		public int kills;
		public Map<String, ItemStat> items = new LinkedHashMap<>();
	}

	public record DropInfo(String itemKey, String displayName, double probability, double avgQuantity) {
		public double expectedPerKill() {
			return probability * avgQuantity;
		}
	}

	public Map<String, ModelStat> models = new LinkedHashMap<>();
	/** modelo -> huellas visuales que tiene cuando está agotado (árbol talado, mineral vacío...). */
	public Map<String, java.util.Set<String>> depleted = new LinkedHashMap<>();

	public boolean isDepleted(String model, String fingerprint) {
		java.util.Set<String> s = depleted.get(model);
		return s != null && s.contains(fingerprint);
	}

	public void markDepleted(String model, String fingerprint) {
		depleted.computeIfAbsent(model, k -> new java.util.LinkedHashSet<>()).add(fingerprint);
	}

	/** Nombre real (el que muestra el servidor) de cada item que ha pasado por el inventario. */
	public Map<String, String> itemNames = new LinkedHashMap<>();

	/** Devuelve true si se ha añadido algún nombre nuevo. */
	public boolean learnNames(Map<String, String> names) {
		boolean changed = false;
		for (Map.Entry<String, String> e : names.entrySet()) {
			if (!e.getValue().equals(itemNames.get(e.getKey()))) {
				itemNames.put(e.getKey(), e.getValue());
				changed = true;
			}
		}
		return changed;
	}

	public void record(String model, Map<String, Integer> gained, Map<String, String> names) {
		ModelStat ms = models.computeIfAbsent(model, k -> new ModelStat());
		ms.kills++;
		gained.forEach((item, qty) -> {
			if (qty <= 0) return;
			ItemStat is = ms.items.computeIfAbsent(item, k -> new ItemStat());
			is.timesDropped++;
			is.totalQuantity += qty;
			if (names != null && names.get(item) != null) is.displayName = names.get(item);
		});
	}

	/**
	 * Borra lo aprendido de los drops de un modelo (p.ej. muertes registradas sin drop por un error de medición).
	 * @return true si había datos
	 */
	public boolean forget(String model) {
		return models.remove(model) != null;
	}

	public int kills(String model) {
		ModelStat ms = models.get(model);
		return ms == null ? 0 : ms.kills;
	}

	public List<DropInfo> drops(String model) {
		ModelStat ms = models.get(model);
		List<DropInfo> out = new ArrayList<>();
		if (ms == null || ms.kills == 0) return out;
		ms.items.forEach((k, v) -> out.add(new DropInfo(k, itemNames.containsKey(k) ? itemNames.get(k)
				: v.displayName != null ? dev.eryos.saoautofarm.util.Text.clean(v.displayName) : k,
				(double) v.timesDropped / ms.kills, (double) v.totalQuantity / Math.max(1, v.timesDropped))));
		out.sort(Comparator.comparingDouble(DropInfo::probability).reversed());
		return out;
	}

	/** Tabla de drops de una zona: media de sus modelos ponderada por su abundancia. Probabilidad por kill. */
	public List<DropInfo> zoneDrops(Map<String, Integer> zoneModels) {
		Map<String, double[]> acc = new LinkedHashMap<>(); // item -> {probSum, qtySum, weight}
		Map<String, String> names = new LinkedHashMap<>();
		double totalWeight = 0;
		for (Map.Entry<String, Integer> e : zoneModels.entrySet()) {
			if (kills(e.getKey()) == 0) continue;
			double w = e.getValue();
			totalWeight += w;
			for (DropInfo d : drops(e.getKey())) {
				double[] a = acc.computeIfAbsent(d.itemKey(), k -> new double[3]);
				a[0] += d.probability() * w;
				a[1] += d.expectedPerKill() * w;
				names.put(d.itemKey(), d.displayName());
			}
		}
		List<DropInfo> out = new ArrayList<>();
		for (Map.Entry<String, double[]> e : acc.entrySet()) {
			double p = e.getValue()[0] / totalWeight;
			double exp = e.getValue()[1] / totalWeight;
			out.add(new DropInfo(e.getKey(), names.get(e.getKey()), p, p > 0 ? exp / p : 0));
		}
		out.sort(Comparator.comparingDouble(DropInfo::probability).reversed());
		return out;
	}

	/** Cantidad esperada del item por kill en la zona (para ordenar zonas en el plan por recursos). */
	public double expectedRate(Map<String, Integer> zoneModels, String itemKey) {
		return zoneDrops(zoneModels).stream().filter(d -> d.itemKey().equals(itemKey))
				.mapToDouble(DropInfo::expectedPerKill).findFirst().orElse(0);
	}

	/** Modelos que han soltado el item alguna vez. */
	public List<String> modelsDropping(String itemKey) {
		List<String> res = new ArrayList<>();
		models.forEach((m, s) -> {
			if (s.items.containsKey(itemKey)) res.add(m);
		});
		return res;
	}
}
