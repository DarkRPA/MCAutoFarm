package dev.eryos.saoautofarm.farm.plan;

import dev.eryos.saoautofarm.zones.Zone;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Modo 1: farmear indefinidamente los tipos de mob/recurso de un spot. Empieza por el spot elegido y, cuando se
 * agota, rota entre los spots donde aparecen esos mismos tipos (el más cercano primero) en vez de esperar respawns.
 */
public final class InfinitePlan implements Plan {
	private final String startZone;
	private final String zoneName;
	private final Set<String> models;
	private final SpotRotation rotation = new SpotRotation();
	private final long maxMsPerSpot;
	private long spotStart = -1;

	public InfinitePlan(Zone start, double minutesPerSpot) {
		this.startZone = start.id;
		this.zoneName = start.name;
		this.models = Set.copyOf(start.models.keySet());
		this.maxMsPerSpot = (long) (minutesPerSpot * 60_000);
		rotation.setCurrent(start.id);
	}

	@Override
	public String describe() {
		return "Infinito: " + zoneName;
	}

	/** Spots donde aparece alguno de los tipos de mob/recurso del spot inicial (incluido el propio spot). */
	public List<Zone> candidates(PlanContext ctx) {
		List<Zone> spots = new ArrayList<>();
		for (Zone spot : ctx.zones()) {
			if (spot.id.equals(startZone) || containsAnyModel(spot)) spots.add(spot);
		}
		return spots;
	}

	private boolean containsAnyModel(Zone spot) {
		for (String model : spot.models.keySet()) {
			if (models.contains(model)) return true;
		}
		return false;
	}

	@Override
	public String currentZoneId(PlanContext ctx) {
		String before = rotation.current();
		String id = rotation.pick(candidates(ctx), ctx);
		if (id != null && !id.equals(before)) spotStart = -1;
		return id;
	}

	@Override
	public String peekNextZoneId(PlanContext ctx) {
		return rotation.peekNext(candidates(ctx), ctx);
	}

	@Override
	public void onZoneStarted(long nowMs) {
		if (spotStart < 0) spotStart = nowMs;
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
		return models.isEmpty() ? null : models;
	}
}
