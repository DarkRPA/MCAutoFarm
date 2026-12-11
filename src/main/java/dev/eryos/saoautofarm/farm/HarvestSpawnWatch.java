package dev.eryos.saoautofarm.farm;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Set;

/**
 * Reconoce los mobs que aparecen al recolectar (lógica pura, testeable): p. ej. talar un abeto de Navidad a veces
 * invoca un {@code sapin_maudit} (dump 11-12 17:40). Esos mobs tienen prioridad sobre seguir recolectando.
 * <p>
 * Un mob cuenta como invocado si su modelo está en la lista configurada y está cerca del jugador, o si apareció
 * (primer avistamiento) poco después de recolectar y junto al recurso recolectado.
 */
public final class HarvestSpawnWatch {
	/** Lugar y momento en que se recolectó por última vez un recurso. */
	private record HarvestSpot(double x, double y, double z, long tick) {
	}

	/** Diferencia de altura máxima entre el recurso y el mob invocado (los modelos grandes tienen el ancla alta). */
	private static final double MAX_VERTICAL_DISTANCE = 12;

	private final List<HarvestSpot> recentHarvests = new ArrayList<>();

	/**
	 * Anota que se está recolectando un recurso en esa posición (llamar cada tick mientras se recolecta). Si ya hay
	 * una anotación en el mismo sitio sólo se actualiza su momento.
	 */
	public void recordHarvest(double x, double y, double z, long tick) {
		for (int index = 0; index < recentHarvests.size(); index++) {
			HarvestSpot spot = recentHarvests.get(index);
			if (Math.abs(spot.x() - x) < 0.5 && Math.abs(spot.z() - z) < 0.5) {
				recentHarvests.set(index, new HarvestSpot(x, y, z, tick));
				return;
			}
		}
		recentHarvests.add(new HarvestSpot(x, y, z, tick));
	}

	/** Olvida las recolecciones más antiguas que la ventana. */
	public void forgetOlderThan(long tick, long windowTicks) {
		Iterator<HarvestSpot> spots = recentHarvests.iterator();
		while (spots.hasNext()) {
			if (tick - spots.next().tick() > windowTicks) spots.remove();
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
			boolean appearedAfterHarvesting = firstSeenTick >= spot.tick() - windowTicks
					&& firstSeenTick <= spot.tick() + windowTicks;
			boolean nextToTheResource = Math.hypot(spot.x() - mobX, spot.z() - mobZ) <= radius
					&& Math.abs(spot.y() - mobY) <= MAX_VERTICAL_DISTANCE;
			if (appearedAfterHarvesting && nextToTheResource) return true;
		}
		return false;
	}
}
