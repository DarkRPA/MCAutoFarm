package dev.eryos.saoautofarm.farm.plan;

import dev.eryos.saoautofarm.zones.Zone;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Modo 3: conseguir N unidades de cada item. Las zonas candidatas se ordenan por tasa esperada (según los drops
 * aprendidos) y se recorren una a una; al agotarse o pasar X minutos se pasa a la siguiente.
 */
public final class ResourcePlan implements Plan {
	private final Map<String, Integer> wanted;       // item -> cantidad a conseguir
	private final Map<String, Integer> baseline = new LinkedHashMap<>(); // inventario al empezar
	private final Map<String, String> names;
	private final long maxMsPerSpot;
	private final SpotRotation rotation = new SpotRotation();
	private String rotationItem;
	private long spotStart = -1;

	public ResourcePlan(Map<String, Integer> wanted, Map<String, String> names, double minutesPerSpot) {
		this.wanted = new LinkedHashMap<>(wanted);
		this.names = names;
		this.maxMsPerSpot = (long) (minutesPerSpot * 60_000);
	}

	public void captureBaseline(PlanContext ctx) {
		for (String item : wanted.keySet()) baseline.put(item, ctx.inventoryCount(item));
	}

	public int obtained(String item, PlanContext ctx) {
		return Math.max(0, ctx.inventoryCount(item) - baseline.getOrDefault(item, 0));
	}

	/** Primer item que aún no se ha completado. */
	public String pendingItem(PlanContext ctx) {
		for (Map.Entry<String, Integer> e : wanted.entrySet()) {
			if (obtained(e.getKey(), ctx) < e.getValue()) return e.getKey();
		}
		return null;
	}

	@Override
	public boolean isComplete(PlanContext ctx) {
		return pendingItem(ctx) == null;
	}

	/**
	 * Spots donde conseguir el item: primero los que tienen datos aprendidos (por tasa esperada), después los que
	 * contienen alguna fuente estimada por el catálogo (por nº de avistamientos de esas fuentes).
	 */
	public List<Zone> candidates(PlanContext ctx, String item) {
		List<Zone> learned = new ArrayList<>();
		for (Zone spot : ctx.zones()) {
			if (ctx.drops().expectedRate(spot.models, item) > 0) learned.add(spot);
		}
		learned.sort(new ByExpectedRate(ctx, item));

		Set<String> sources = ctx.expectedSources(item);
		List<Zone> estimated = new ArrayList<>();
		for (Zone spot : ctx.zones()) {
			if (!learned.contains(spot) && sourceSightings(spot, sources) > 0) estimated.add(spot);
		}
		estimated.sort(new BySourceSightings(sources));
		learned.addAll(estimated);
		return learned;
	}

	/** Avistamientos en el spot de los modelos que son fuente del item. */
	private static int sourceSightings(Zone spot, Set<String> sources) {
		int total = 0;
		for (Map.Entry<String, Integer> modelCount : spot.models.entrySet()) {
			if (sources.contains(modelCount.getKey())) total += modelCount.getValue();
		}
		return total;
	}

	/** Ordena spots por tasa esperada del item, de mayor a menor. */
	private static final class ByExpectedRate implements Comparator<Zone> {
		private final PlanContext ctx;
		private final String item;

		ByExpectedRate(PlanContext ctx, String item) {
			this.ctx = ctx;
			this.item = item;
		}

		@Override
		public int compare(Zone a, Zone b) {
			return Double.compare(ctx.drops().expectedRate(b.models, item), ctx.drops().expectedRate(a.models, item));
		}
	}

	/** Ordena spots por avistamientos de las fuentes estimadas, de mayor a menor. */
	private static final class BySourceSightings implements Comparator<Zone> {
		private final Set<String> sources;

		BySourceSightings(Set<String> sources) {
			this.sources = sources;
		}

		@Override
		public int compare(Zone a, Zone b) {
			return Integer.compare(sourceSightings(b, sources), sourceSightings(a, sources));
		}
	}

	@Override
	public String currentZoneId(PlanContext ctx) {
		String item = pendingItem(ctx);
		if (item == null) return null;
		if (!item.equals(rotationItem)) { // nuevo item pendiente: nueva rotación
			rotationItem = item;
			rotation.reset();
		}
		String before = rotation.current();
		String id = rotation.pick(candidates(ctx, item), ctx);
		if (id != null && !id.equals(before)) spotStart = -1;
		return id;
	}

	@Override
	public void onZoneStarted(long nowMs) {
		if (spotStart < 0) spotStart = nowMs;
	}

	@Override
	public String peekNextZoneId(PlanContext ctx) {
		String item = pendingItem(ctx);
		if (item == null || !item.equals(rotationItem)) return null;
		return rotation.peekNext(candidates(ctx, item), ctx);
	}

	@Override
	public void onZoneExhausted(long nowMs, PlanContext ctx) {
		rotation.exhausted();
		spotStart = -1;
	}

	@Override
	public void tick(long nowMs, PlanContext ctx) {
		if (spotStart >= 0 && nowMs - spotStart >= maxMsPerSpot) onZoneExhausted(nowMs, ctx);
	}

	@Override
	public Set<String> targetModels(PlanContext ctx) {
		String item = pendingItem(ctx);
		if (item == null) return null;
		Set<String> s = new HashSet<>(ctx.drops().modelsDropping(item));
		s.addAll(ctx.expectedSources(item));
		return s;
	}

	/** Prioridad que el jugador ha dado a esta fuente para el item que se está farmeando ahora. */
	@Override
	public int targetPriority(PlanContext ctx, String model) {
		String item = pendingItem(ctx);
		return item == null ? SourcePriorities.DEFAULT : ctx.sourcePriority(item, model);
	}

	@Override
	public String describe() {
		return "Recursos: " + wanted.size() + " items";
	}

	@Override
	public String progress(PlanContext ctx) {
		StringBuilder sb = new StringBuilder();
		wanted.forEach((k, v) -> {
			if (!sb.isEmpty()) sb.append(", ");
			sb.append(names.getOrDefault(k, k)).append(' ').append(obtained(k, ctx)).append('/').append(v);
		});
		return sb.toString();
	}

	public Map<String, Integer> wanted() {
		return wanted;
	}
}
