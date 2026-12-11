package dev.eryos.saoautofarm.farm;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Reconoce los mobs que aparecen al recolectar (lógica pura, testeable): p. ej. talar un abeto de Navidad a veces
 * invoca un {@code sapin_maudit} (dump 11-12 17:40). Esos mobs tienen prioridad sobre seguir recolectando.
 * <p>
 * Un mob cuenta como invocado si su modelo está en la lista configurada y está cerca del jugador, o si apareció
 * (primer avistamiento) junto al recurso después de empezar a recolectarlo y su tipo no se había visto antes en la
 * sesión. Lo segundo evita confundir con invocaciones a los mobs habituales de la zona que pasan o reaparecen cerca
 * del árbol (dump 11-12 17:45: el bot acabó matando ciervos {@code cerf_noel} mientras talaba).
 */
public final class HarvestSpawnWatch {
	/** Recurso recolectado: lugar, cuándo se empezó y cuándo se golpeó por última vez. */
	private record HarvestSpot(double x, double y, double z, long startTick, long lastTick) {
	}

	/** Diferencia de altura máxima entre el recurso y el mob invocado (los modelos grandes tienen el ancla alta). */
	private static final double MAX_VERTICAL_DISTANCE = 12;

	private final List<HarvestSpot> recentHarvests = new ArrayList<>();
	/** Primer tick en que se vio cada tipo de mob en la sesión. */
	private final Map<String, Long> modelFirstSeenTick = new HashMap<>();

	/** Anota que se ha visto un mob de este tipo (llamar con todos los mobs visibles antes de comprobar). */
	public void noteModelSeen(String model, long tick) {
		modelFirstSeenTick.putIfAbsent(model, tick);
	}

	/**
	 * Anota que se está recolectando un recurso en esa posición (llamar cada tick mientras se recolecta). Si ya hay
	 * una anotación en el mismo sitio sólo se actualiza su momento.
	 */
	public void recordHarvest(double x, double y, double z, long tick) {
		for (int index = 0; index < recentHarvests.size(); index++) {
			HarvestSpot spot = recentHarvests.get(index);
			if (Math.abs(spot.x() - x) < 0.5 && Math.abs(spot.z() - z) < 0.5) {
				recentHarvests.set(index, new HarvestSpot(x, y, z, spot.startTick(), tick));
				return;
			}
		}
		recentHarvests.add(new HarvestSpot(x, y, z, tick, tick));
	}

	/** Olvida las recolecciones más antiguas que la ventana. */
	public void forgetOlderThan(long tick, long windowTicks) {
		Iterator<HarvestSpot> spots = recentHarvests.iterator();
		while (spots.hasNext()) {
			if (tick - spots.next().lastTick() > windowTicks) spots.remove();
		}
	}

	/**
	 * @param model Modelo del mob
	 * @param mobX X del mob
	 * @param mobY Y de los pies del mob
	 * @param mobZ Z del mob
	 * @param firstSeenTick Primer tick en que se vio al mob
	 * @param distanceToPlayer Distancia del mob al jugador
	 * @param knownSpawnModels Modelos que se sabe que aparecen al recolectar
	 * @param radius Distancia máxima al recurso recolectado (o al jugador para los modelos conocidos)
	 * @param windowTicks Ticks tras recolectar en que un mob nuevo cuenta como invocado
	 * @return true si el mob es una invocación por recolectar y hay que matarlo antes de seguir
	 */
	public boolean isHarvestSpawn(String model, double mobX, double mobY, double mobZ, long firstSeenTick,
								  double distanceToPlayer, Set<String> knownSpawnModels, double radius,
								  long windowTicks) {
		if (knownSpawnModels.contains(model) && distanceToPlayer <= radius) return true;
		for (HarvestSpot spot : recentHarvests) {
			Long modelFirstSeen = modelFirstSeenTick.get(model);
			boolean typeSeenBeforeHarvesting = modelFirstSeen != null && modelFirstSeen < spot.startTick();
			if (typeSeenBeforeHarvesting) continue; // mob habitual de la zona, no una invocación
			boolean appearedAfterHarvesting = firstSeenTick >= spot.startTick()
					&& firstSeenTick <= spot.lastTick() + windowTicks;
			boolean nextToTheResource = Math.hypot(spot.x() - mobX, spot.z() - mobZ) <= radius
					&& Math.abs(spot.y() - mobY) <= MAX_VERTICAL_DISTANCE;
			if (appearedAfterHarvesting && nextToTheResource) return true;
		}
		return false;
	}
}
