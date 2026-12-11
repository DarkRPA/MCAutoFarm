package dev.eryos.saoautofarm.combat;

/**
 * Lo aprendido de un tipo de mob peleando contra él. Mientras no hay datos se usan valores prudentes pero que
 * permiten pelear con un mob desconocido (para poder aprender); con varios a la vez la estimación ya aconseja huir.
 */
public final class MobProfile {
	/** Peso de cada observación nueva en las medias móviles. */
	private static final double LEARNING_RATE = 0.3;

	/** Daño medio por golpe recibido (puntos de vida). */
	public double damagePerHit = 2.0;
	/** Ticks medios entre dos golpes del mismo mob. */
	public double attackIntervalTicks = 30;
	/** Distancia máxima a la que nos ha golpeado (bloques). */
	public double attackRange = 2.5;
	/** Velocidad de movimiento (bloques/tick) cuando se desplaza. */
	public double moveSpeed = 0.2;
	/** Ticks que tarda el jugador en matarlo desde el primer golpe. */
	public double ticksToKill = 100;

	public int hitsReceived;
	public int intervalsMeasured;
	public int speedSamples;
	public int kills;

	/** Daño por tick que hace este mob mientras está en rango. */
	public double damagePerTick() {
		return damagePerHit / Math.max(5, attackIntervalTicks);
	}

	public void recordHit(double damage, double distance) {
		damagePerHit = hitsReceived == 0 ? damage : blend(damagePerHit, damage);
		// el alcance es un máximo (con margen), pero sin dejar que un dato raro lo dispare
		attackRange = Math.max(attackRange * 0.98, Math.min(distance + 0.3, 8));
		hitsReceived++;
	}

	public void recordAttackInterval(double ticks) {
		attackIntervalTicks = intervalsMeasured == 0 ? ticks : blend(attackIntervalTicks, ticks);
		intervalsMeasured++;
	}

	public void recordSpeed(double blocksPerTick) {
		moveSpeed = speedSamples == 0 ? blocksPerTick : Math.max(blend(moveSpeed, blocksPerTick), moveSpeed * 0.95);
		speedSamples++;
	}

	/**
	 * Copia del perfil con otro tiempo para matarlo (para estimar con un valor supuesto sin tocar lo aprendido).
	 * @param assumedTicksToKill Ticks supuestos para matarlo
	 */
	public MobProfile withTicksToKill(double assumedTicksToKill) {
		MobProfile copy = new MobProfile();
		copy.damagePerHit = damagePerHit;
		copy.attackIntervalTicks = attackIntervalTicks;
		copy.attackRange = attackRange;
		copy.moveSpeed = moveSpeed;
		copy.ticksToKill = assumedTicksToKill;
		copy.hitsReceived = hitsReceived;
		copy.intervalsMeasured = intervalsMeasured;
		copy.speedSamples = speedSamples;
		copy.kills = kills;
		return copy;
	}

	public void recordKill(double ticks) {
		ticksToKill = kills == 0 ? ticks : blend(ticksToKill, ticks);
		kills++;
	}

	private static double blend(double current, double observed) {
		return current + (observed - current) * LEARNING_RATE;
	}
}
