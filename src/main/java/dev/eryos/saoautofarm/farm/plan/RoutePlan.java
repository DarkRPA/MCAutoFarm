package dev.eryos.saoautofarm.farm.plan;

import java.util.List;

/** Modo 2: ruta de spots en bucle; se pasa al siguiente cuando el spot se agota o pasan X minutos. */
public final class RoutePlan implements Plan {
	private final List<String> zoneIds;
	private final long maxMsPerSpot;
	private int index;
	private long spotStart = -1;

	public RoutePlan(List<String> zoneIds, double minutesPerSpot) {
		if (zoneIds.isEmpty()) throw new IllegalArgumentException("ruta vacía");
		this.zoneIds = List.copyOf(zoneIds);
		this.maxMsPerSpot = (long) (minutesPerSpot * 60_000);
	}

	@Override
	public String describe() {
		return "Ruta (" + zoneIds.size() + " spots, " + maxMsPerSpot / 60_000.0 + " min)";
	}

	@Override
	public String currentZoneId(PlanContext ctx) {
		for (int i = 0; i < zoneIds.size(); i++) {
			String id = zoneIds.get((index + i) % zoneIds.size());
			if (ctx.zone(id) != null) {
				index = (index + i) % zoneIds.size();
				return id;
			}
		}
		return null;
	}

	@Override
	public String peekNextZoneId(PlanContext ctx) {
		for (int i = 1; i < zoneIds.size(); i++) {
			String id = zoneIds.get((index + i) % zoneIds.size());
			if (ctx.zone(id) != null) return id;
		}
		return null;
	}

	@Override
	public void onZoneStarted(long nowMs) {
		if (spotStart < 0) spotStart = nowMs;
	}

	@Override
	public void onZoneExhausted(long nowMs, PlanContext ctx) {
		advance();
	}

	@Override
	public void tick(long nowMs, PlanContext ctx) {
		if (spotStart >= 0 && nowMs - spotStart >= maxMsPerSpot) advance();
	}

	private void advance() {
		index = (index + 1) % zoneIds.size();
		spotStart = -1;
	}

	public int index() {
		return index;
	}

	@Override
	public String progress(PlanContext ctx) {
		return "spot " + (index + 1) + "/" + zoneIds.size();
	}
}
