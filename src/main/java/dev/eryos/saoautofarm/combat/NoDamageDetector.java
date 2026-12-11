package dev.eryos.saoautofarm.combat;

/**
 * Detecta objetivos que no reciben daño (lógica pura, testeable): mobs de decorado o NPC con modelo de mob. Tras
 * {@code attackLimit} ataques sin ninguna señal de daño se abandona el objetivo.
 * <p>
 * Señales de daño: la vida baja (si el cliente la conoce) o cambia el tinte de sus huesos (ModelEngine los tiñe de
 * rojo al recibir un golpe). Los mobs de ModelEngine no exponen la vida, así que la regla sólo se aplica cuando la
 * señal es fiable: el objetivo tiene vida legible o ya se ha visto el tinte de daño en algún mob de la sesión. Así,
 * si el servidor no tiñe los modelos, nunca se abandona a un mob real.
 */
public final class NoDamageDetector {
	/** Ticks que se esperan tras el último ataque para que llegue la señal de daño (latencia + animación). */
	public static final int SIGNAL_GRACE_TICKS = 20;
	private static final float HEALTH_EPSILON = 0.001f;

	private String targetKey;
	private float baselineHealth = -1;
	private String baselineTint = "";
	private int attacks;
	private long lastAttackTick;
	private boolean damageSeen;
	/** ¿Se ha visto alguna vez el tinte de daño en esta sesión? */
	private boolean tintSignalConfirmed;

	/**
	 * Observa el objetivo actual (llamar cada tick). Si es un objetivo nuevo se empieza a contar de cero.
	 * @param key Identificador del objetivo
	 * @param health Vida relativa 0-1, o negativa si no se conoce
	 * @param tint Firma del tinte de los huesos
	 */
	public void observe(String key, float health, String tint) {
		if (!key.equals(targetKey)) {
			targetKey = key;
			baselineHealth = health;
			baselineTint = tint;
			attacks = 0;
			damageSeen = false;
			return;
		}
		boolean healthDropped = health >= 0 && baselineHealth >= 0 && health < baselineHealth - HEALTH_EPSILON;
		boolean tintChanged = !tint.equals(baselineTint);
		if (tintChanged) tintSignalConfirmed = true;
		if (healthDropped || tintChanged) damageSeen = true;
	}

	/**
	 * Se ha atacado (golpe básico o skill) al objetivo observado. Los ataques durante el tiempo de gracia tras su
	 * aparición no cuentan: hay mobs con animación de aparición en la que no reciben daño (sapin_maudit).
	 * @param tick Tick actual
	 * @param targetAgeTicks Ticks desde que se vio al objetivo por primera vez
	 * @param spawnGraceTicks Ticks tras aparecer en los que los ataques no cuentan
	 */
	public void onAttack(long tick, long targetAgeTicks, long spawnGraceTicks) {
		if (targetAgeTicks < spawnGraceTicks) return;
		attacks++;
		lastAttackTick = tick;
	}

	/**
	 * @param attackLimit Ataques sin daño tras los que se abandona (0 = nunca)
	 * @return true si el objetivo no ha mostrado daño tras el límite de ataques y la señal es fiable
	 */
	public boolean shouldGiveUp(int attackLimit, long tick) {
		if (attackLimit <= 0 || targetKey == null || damageSeen || attacks < attackLimit) return false;
		if (tick - lastAttackTick < SIGNAL_GRACE_TICKS) return false;
		boolean reliableSignal = baselineHealth >= 0 || tintSignalConfirmed;
		return reliableSignal;
	}

	/** Olvida el objetivo actual (la próxima observación empieza de cero). */
	public void reset() {
		targetKey = null;
	}

	public String describe() {
		return "ataquesSinDaño=" + (damageSeen ? 0 : attacks) + " tinteDañoConfirmado=" + tintSignalConfirmed;
	}
}
