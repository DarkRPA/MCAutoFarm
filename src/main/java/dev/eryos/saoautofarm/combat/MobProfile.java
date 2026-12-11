package dev.eryos.saoautofarm.combat;

/**
 * Lo aprendido de un tipo de mob peleando contra él. Mientras no hay datos se usan valores prudentes pero que
 * permiten pelear con un mob desconocido (para poder aprender); con varios a la vez la estimación ya aconseja huir.
 */
public final class MobProfile {
	/** Peso de cada observación nueva en las medias móviles. */
	private static final double LEARNING_RATE = 0.3;
	/** Muertes medidas a partir de las cuales se limitan las medidas anómalas del tiempo para matar. */
	private static final int MIN_KILLS_TO_LIMIT_OUTLIERS = 3;
	/** Máximo que una medida puede superar al tiempo aprendido (multiplicador). */
	private static final double MAX_KILL_TIME_GROWTH = 2.0;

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

	/**
	 * Registra cuánto se ha tardado en matar uno. Con varias muertes ya medidas, una medida anómala (pelea
	 * interrumpida, sin skills...) se limita a {@link #MAX_KILL_TIME_GROWTH} veces lo aprendido: una sola pelea larga
	 * disparó cerf_noel de 39 a 706 ticks y la estimación pasó a evitar peleas contra un único ciervo.
	 * @param ticks Ticks desde el primer golpe hasta su muerte
	 */
	public void recordKill(double ticks) {
		double observed = kills >= MIN_KILLS_TO_LIMIT_OUTLIERS ? Math.min(ticks, ticksToKill * MAX_KILL_TIME_GROWTH) : ticks;
		ticksToKill = kills == 0 ? observed : blend(ticksToKill, observed);
		kills++;
	}

	private static double blend(double current, double observed) {
		return current + (observed - current) * LEARNING_RATE;
	}
}
