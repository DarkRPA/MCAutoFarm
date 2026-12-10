package dev.eryos.saoautofarm.farm.plan;

import dev.eryos.saoautofarm.zones.Zone;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Rotación entre spots candidatos: se va al más cercano no visitado en esta vuelta; al agotarse se marca como
 * visitado y se pasa al siguiente más cercano. Cuando se han visitado todos empieza otra vuelta.
 */
public final class SpotRotation {
	private final Set<String> visitedSpotIds = new HashSet<>();
	private String currentSpotId;
	/** Último spot agotado: no se repite al empezar una vuelta nueva si hay alternativa. */
	private String lastExhaustedSpotId;

	public String current() {
		return currentSpotId;
	}

	public void setCurrent(String spotId) {
		currentSpotId = spotId;
	}

	/**
	 * Decide el spot al que ir.
	 * @param candidates Spots válidos para el plan
	 * @param ctx Contexto del plan (posición del jugador)
	 * @return El id del spot elegido o null si no hay candidatos
	 */
	public String pick(List<Zone> candidates, PlanContext ctx) {
		if (candidates.isEmpty()) {
			currentSpotId = null;
			return null;
		}
		if (currentSpotId != null && !visitedSpotIds.contains(currentSpotId) && containsSpot(candidates, currentSpotId)) {
			return currentSpotId;
		}

		List<Zone> notVisited = spotsNotVisited(candidates, visitedSpotIds);
		if (notVisited.isEmpty()) {
			// vuelta completa: empezar otra, sin repetir el último agotado si hay alternativa
			visitedSpotIds.clear();
			notVisited = spotsExcept(candidates, lastExhaustedSpotId);
			if (notVisited.isEmpty()) notVisited = candidates;
		}

		Zone nearest = nearestSpot(notVisited, ctx.playerPos());
		currentSpotId = nearest.id;
		return currentSpotId;
	}

	/**
	 * Spot que elegiría {@link #pick} si el actual se agotase ahora, sin modificar la rotación.
	 * @return El id del siguiente spot, o null si no hay otro distinto del actual
	 */
	public String peekNext(List<Zone> candidates, PlanContext ctx) {
		Set<String> visitedAfterCurrent = new HashSet<>(visitedSpotIds);
		if (currentSpotId != null) visitedAfterCurrent.add(currentSpotId);
		List<Zone> notVisited = spotsNotVisited(candidates, visitedAfterCurrent);
		if (notVisited.isEmpty()) notVisited = spotsExcept(candidates, currentSpotId);
		if (notVisited.isEmpty()) return null;
		return nearestSpot(notVisited, ctx.playerPos()).id;
	}

	/** El spot actual se ha agotado (o se acabó su tiempo). */
	public void exhausted() {
		if (currentSpotId != null) {
			visitedSpotIds.add(currentSpotId);
			lastExhaustedSpotId = currentSpotId;
		}
		currentSpotId = null;
	}

	public void reset() {
		visitedSpotIds.clear();
		currentSpotId = null;
		lastExhaustedSpotId = null;
	}

	private static boolean containsSpot(List<Zone> spots, String spotId) {
		for (Zone spot : spots) {
			if (spot.id.equals(spotId)) return true;
		}
		return false;
	}

	private static List<Zone> spotsNotVisited(List<Zone> spots, Set<String> visited) {
		List<Zone> result = new ArrayList<>();
		for (Zone spot : spots) {
			if (!visited.contains(spot.id)) result.add(spot);
		}
		return result;
	}

	private static List<Zone> spotsExcept(List<Zone> spots, String excludedSpotId) {
		List<Zone> result = new ArrayList<>();
		for (Zone spot : spots) {
			if (!spot.id.equals(excludedSpotId)) result.add(spot);
		}
		return result;
	}

	/**
	 * Spot más cercano al jugador.
	 * @param spots Lista no vacía de spots
	 * @param playerXZ Posición XZ del jugador o null si se desconoce (se devuelve el primero)
	 */
	private static Zone nearestSpot(List<Zone> spots, double[] playerXZ) {
		if (playerXZ == null) return spots.getFirst();
		Zone nearest = spots.getFirst();
		double nearestDistance = nearest.distanceTo(playerXZ[0], playerXZ[1]);
		for (Zone spot : spots) {
			double distance = spot.distanceTo(playerXZ[0], playerXZ[1]);
			if (distance < nearestDistance) {
				nearestDistance = distance;
				nearest = spot;
			}
		}
		return nearest;
	}
}
