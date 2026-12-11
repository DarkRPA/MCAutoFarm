package dev.eryos.saoautofarm.farm.plan;

import java.util.Set;

public interface Plan {
	String describe();

	/** Zona objetivo actual, o null si no hay ninguna utilizable. */
	String currentZoneId(PlanContext ctx);

	/**
	 * Spot al que se iría si el actual se agotase ahora, sin cambiar el estado del plan. Sirve para precalcular el
	 * camino mientras se farmea. null si no se sabe o es el mismo.
	 */
	default String peekNextZoneId(PlanContext ctx) {
		return null;
	}

	/** La zona actual se ha quedado sin objetivos. */
	void onZoneExhausted(long nowMs, PlanContext ctx);

	/** Se llama al llegar a la zona (empieza el contador de tiempo). */
	default void onZoneStarted(long nowMs) {
	}

	default void tick(long nowMs, PlanContext ctx) {
	}

	default boolean isComplete(PlanContext ctx) {
		return false;
	}

	/** Modelos a priorizar dentro de la zona, o null para todos los farmeables. */
	default Set<String> targetModels(PlanContext ctx) {
		return null;
	}

	/**
	 * Prioridad del modelo como objetivo ({@link SourcePriorities#HIGHEST} = primero): el farmeo elige siempre entre
	 * los objetivos de mejor prioridad a la vista y, entre ellos, el más cercano.
	 * @param ctx Contexto
	 * @param model Modelo del objetivo
	 */
	default int targetPriority(PlanContext ctx, String model) {
		return SourcePriorities.DEFAULT;
	}

	/** Texto de progreso para el HUD. */
	default String progress(PlanContext ctx) {
		return "";
	}
}
