package dev.eryos.saoautofarm.combat;

import net.minecraft.world.entity.player.Player;

/**
 * Momento óptimo del ataque básico. En vanilla el daño de un golpe depende de la carga del ataque (s = ticks desde
 * el último golpe / ticks de recarga): daño × (0,2 + 0,8 × s²); con s &gt; 0,9 se mantienen el crítico y el barrido.
 * Los ticks son enteros y la recarga suele ser fraccionaria (p.ej. 12,5 ticks con velocidad 1,6), así que a veces
 * rinde más golpear un tick antes de la carga completa. Se elige el tick que maximiza el daño por tick sin perder el
 * crítico.
 */
public final class AttackTiming {
	/** Carga mínima (exclusiva) para que el golpe pueda ser crítico y de barrido. */
	private static final double CRITICAL_CHARGE = 0.9;
	private static final double BASE_DAMAGE_FACTOR = 0.2;
	private static final double CHARGED_DAMAGE_FACTOR = 0.8;

	private AttackTiming() {
	}

	/**
	 * Ticks de carga con los que conviene golpear.
	 * @param attackDelayTicks Ticks de recarga del ataque (20 / velocidad de ataque)
	 * @return Ticks desde el último golpe con los que el daño por tick es máximo
	 */
	public static int bestChargeTicks(double attackDelayTicks) {
		if (attackDelayTicks <= 1) return 1;
		int firstCandidate = (int) Math.floor(attackDelayTicks * CRITICAL_CHARGE) + 1;
		int fullCharge = (int) Math.ceil(attackDelayTicks);
		int best = fullCharge;
		double bestDamagePerTick = damageFactor(fullCharge / attackDelayTicks) / fullCharge;
		for (int ticks = firstCandidate; ticks < fullCharge; ticks++) {
			double damagePerTick = damageFactor(ticks / attackDelayTicks) / ticks;
			if (damagePerTick > bestDamagePerTick) {
				bestDamagePerTick = damagePerTick;
				best = ticks;
			}
		}
		return best;
	}

	/** Multiplicador de daño de vanilla para una carga dada. */
	static double damageFactor(double charge) {
		double clamped = Math.min(1.0, Math.max(0.0, charge));
		return BASE_DAMAGE_FACTOR + CHARGED_DAMAGE_FACTOR * clamped * clamped;
	}

	/**
	 * ¿Es el momento de golpear? El contador de carga de vanilla no es público: se deduce de la carga actual.
	 * @param player Jugador local
	 * @return true si la carga ha llegado al punto óptimo
	 */
	public static boolean ready(Player player) {
		float charge = player.getAttackStrengthScale(0f);
		if (charge >= 1f) return true;
		double delay = player.getCurrentItemAttackStrengthDelay();
		long chargedTicks = Math.round(charge * delay);
		return chargedTicks >= bestChargeTicks(delay);
	}
}
