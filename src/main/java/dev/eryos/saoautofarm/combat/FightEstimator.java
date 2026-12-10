package dev.eryos.saoautofarm.combat;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Estima si el jugador puede ganar una pelea sin bajar de la vida de reserva.
 * <p>
 * Simula que el jugador mata a los mobs uno detrás de otro: primero el objetivo actual y después el resto por orden
 * de llegada. Cada mob hace daño desde que llega a su rango de ataque hasta que muere. Los que aún se están
 * acercando cuentan a partir de su llegada estimada (distancia / velocidad). El daño total se multiplica por un
 * factor de seguridad, porque la prioridad es no morir.
 */
public final class FightEstimator {
	/** Tiempo mínimo que se supone que aún queda para matar al objetivo actual (fracción del total). */
	private static final double MIN_REMAINING_KILL_FRACTION = 0.25;

	private FightEstimator() {
	}

	/**
	 * Un mob que participa (o va a participar) en la pelea.
	 * @param model Modelo del mob
	 * @param profile Lo aprendido de ese tipo de mob
	 * @param distance Distancia actual al jugador
	 * @param currentTarget true si es el mob con el que se está peleando
	 * @param engagedTicks Ticks que se lleva peleando con él (sólo objetivo actual)
	 */
	public record Threat(String model, MobProfile profile, double distance, boolean currentTarget, double engagedTicks) {
		/** Ticks hasta que llega a su rango de ataque (0 si ya está). */
		double arrivalTicks() {
			double gap = distance - profile.attackRange;
			return gap <= 0 ? 0 : gap / Math.max(0.02, profile.moveSpeed);
		}

		/** Ticks que se estima que faltan para matarlo. */
		double remainingKillTicks() {
			if (!currentTarget) return profile.ticksToKill;
			return Math.max(profile.ticksToKill * MIN_REMAINING_KILL_FRACTION, profile.ticksToKill - engagedTicks);
		}
	}

	/**
	 * Resultado de la estimación.
	 * @param expectedDamage Daño total previsto (ya con el factor de seguridad)
	 * @param predictedHealth Vida prevista al terminar la pelea
	 * @param reserveHealth Vida por debajo de la que no se quiere bajar
	 * @param shouldFlee true si la vida prevista queda por debajo de la reserva
	 * @param threats Número de mobs tenidos en cuenta
	 * @param fightTicks Duración estimada de la pelea
	 */
	public record Estimate(double expectedDamage, double predictedHealth, double reserveHealth, boolean shouldFlee,
						   int threats, double fightTicks) {
	}

	/**
	 * @param threats Mobs relevantes
	 * @param health Vida actual
	 * @param maxHealth Vida máxima
	 * @param reserveRatio Fracción de la vida máxima que se quiere conservar siempre
	 * @param safetyFactor Multiplicador del daño previsto (&gt; 1 = más prudente)
	 */
	public static Estimate estimate(List<Threat> threats, double health, double maxHealth, double reserveRatio,
									double safetyFactor) {
		List<Threat> order = new ArrayList<>(threats);
		order.sort(new TargetFirstThenByArrival());

		double clock = 0;
		double damage = 0;
		for (Threat threat : order) {
			double arrival = threat.arrivalTicks();
			double start = Math.max(clock, arrival);
			double death = start + threat.remainingKillTicks();
			damage += threat.profile().damagePerTick() * Math.max(0, death - arrival);
			clock = death;
		}
		double expectedDamage = damage * safetyFactor;
		double reserve = maxHealth * reserveRatio;
		double predicted = health - expectedDamage;
		return new Estimate(expectedDamage, predicted, reserve, predicted < reserve, order.size(), clock);
	}

	/** El objetivo actual primero; después, el que antes llegue. */
	private static final class TargetFirstThenByArrival implements Comparator<Threat> {
		@Override
		public int compare(Threat a, Threat b) {
			if (a.currentTarget() != b.currentTarget()) return a.currentTarget() ? -1 : 1;
			return Double.compare(a.arrivalTicks(), b.arrivalTicks());
		}
	}
}
