package dev.eryos.saoautofarm.farm.plan;

import dev.eryos.saoautofarm.drops.DropStats;
import dev.eryos.saoautofarm.zones.Zone;

import java.util.List;

public interface PlanContext {
	int inventoryCount(String itemKey);

	DropStats drops();

	/** Zonas de la dimensión actual. */
	List<Zone> zones();

	/** Modelos que, según la estimación del catálogo, sueltan el item (para items sin datos aprendidos). */
	default java.util.Set<String> expectedSources(String itemKey) {
		return java.util.Set.of();
	}

	/**
	 * Prioridad configurada por el jugador para una fuente del item ({@link SourcePriorities#HIGHEST} = primero).
	 * @param itemKey Item que se quiere conseguir
	 * @param model Modelo de la fuente
	 */
	default int sourcePriority(String itemKey, String model) {
		return SourcePriorities.DEFAULT;
	}

	/** Posición XZ del jugador, o null si no se conoce. */
	default double[] playerPos() {
		return null;
	}

	default Zone zone(String id) {
		for (Zone z : zones()) if (z.id.equals(id)) return z;
		return null;
	}
}
