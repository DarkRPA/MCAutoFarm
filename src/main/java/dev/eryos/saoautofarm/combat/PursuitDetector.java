package dev.eryos.saoautofarm.combat;

/**
 * Decide si un mob persigue al jugador (lógica pura, testeable). Antes bastaba con que la distancia bajase en una
 * medida, así que un mob que seguía su ruta de patrulla y pasaba un momento hacia el jugador (o el propio jugador
 * acercándose al huir) contaba como "se acerca" y la huida no terminaba nunca. Ahora una medida sólo cuenta como
 * persecución si:
 * <ul>
 *   <li>el mob se ha movido de verdad (se mide SU desplazamiento, no el cambio de distancia, que incluye el
 *   movimiento del jugador);</li>
 *   <li>ese desplazamiento apunta al jugador: la parte del movimiento dirigida hacia su posición actual es al menos
 *   {@code minAlignment} del total (un mob que pasa de refilón no cuenta);</li>
 *   <li>se repite en {@code requiredSamples} medidas seguidas: un perseguidor corrige el rumbo hacia el jugador
 *   cada vez; una patrulla sigue su ruta y deja de cumplirlo en cuanto la ruta gira.</li>
 * </ul>
 */
public final class PursuitDetector {
	/**
	 * Umbrales de la detección.
	 * @param minSpeed Velocidad mínima hacia el jugador (bloques/tick) para contar la medida
	 * @param minAlignment Fracción mínima del desplazamiento dirigida hacia el jugador (0-1; 1 = recto hacia él)
	 * @param requiredSamples Medidas seguidas de persecución necesarias
	 */
	public record Settings(double minSpeed, double minAlignment, int requiredSamples) {
	}

	private boolean hasSample;
	private double lastX;
	private double lastZ;
	private long lastTick;
	private int consecutivePursuitSamples;
	private long lastPursuitTick = Long.MIN_VALUE / 4;

	/**
	 * Registra una medida (llamar cada pocos ticks).
	 * @param mobX X actual del mob
	 * @param mobZ Z actual del mob
	 * @param playerX X actual del jugador
	 * @param playerZ Z actual del jugador
	 * @param tick Tick actual
	 * @param settings Umbrales
	 */
	public void sample(double mobX, double mobZ, double playerX, double playerZ, long tick, Settings settings) {
		if (hasSample && tick > lastTick) {
			boolean pursuing = isPursuitStep(mobX, mobZ, playerX, playerZ, tick - lastTick, settings);
			consecutivePursuitSamples = pursuing ? consecutivePursuitSamples + 1 : 0;
			if (pursuing) lastPursuitTick = tick;
		}
		hasSample = true;
		lastX = mobX;
		lastZ = mobZ;
		lastTick = tick;
	}

	/** ¿El paso desde la medida anterior va hacia el jugador, lo bastante rápido y lo bastante dirigido? */
	private boolean isPursuitStep(double mobX, double mobZ, double playerX, double playerZ, long elapsed, Settings settings) {
		double moveX = mobX - lastX;
		double moveZ = mobZ - lastZ;
		double moved = Math.hypot(moveX, moveZ);
		double toPlayerX = playerX - lastX;
		double toPlayerZ = playerZ - lastZ;
		double toPlayer = Math.hypot(toPlayerX, toPlayerZ);
		if (moved <= 0 || toPlayer <= 0) return false;
		double towardsPlayer = (moveX * toPlayerX + moveZ * toPlayerZ) / toPlayer;
		double alignment = towardsPlayer / moved;
		return alignment >= settings.minAlignment() && towardsPlayer / elapsed >= settings.minSpeed();
	}

	/**
	 * @param tick Tick actual
	 * @param staleTicks Tiempo tras la última medida de persecución en el que el dato sigue valiendo
	 * @param settings Umbrales
	 * @return true si persigue al jugador
	 */
	public boolean isPursuing(long tick, int staleTicks, Settings settings) {
		return consecutivePursuitSamples >= settings.requiredSamples() && tick - lastPursuitTick <= staleTicks;
	}

	/** Medidas seguidas de persecución (para depuración). */
	public int consecutivePursuitSamples() {
		return consecutivePursuitSamples;
	}
}
