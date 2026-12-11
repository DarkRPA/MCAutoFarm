package dev.eryos.saoautofarm.combat;

/**
 * Recarga global del arma de SAOWorld (lógica pura, testeable). Cada golpe básico o skill lanzada hace que el servidor
 * envíe una recarga del grupo del arma ({@code saoworld:weapon_attack}, 6 ticks con la espada larga) y, al acabar, otra
 * de 0 ticks. Mientras dura, el servidor ignora cualquier acción: pulsar una skill o golpear entonces se pierde.
 * <ul>
 *   <li>Tras cada acción se espera la respuesta del servidor (latencia + margen) antes de la siguiente: así se sabe a
 *   qué acción corresponde cada recarga y no se lanzan acciones a ciegas dentro de la recarga.</li>
 *   <li>La recarga se da por terminada en el momento en que una acción enviada AHORA llegaría al servidor justo al
 *   acabar: llegada del paquete + duración − latencia (+1 tick de margen). Esperar al paquete de 0 ticks costaría
 *   una latencia entera por acción.</li>
 *   <li>Mientras el servidor no haya enviado nunca esta recarga (otro servidor u otra arma) la puerta está abierta.</li>
 * </ul>
 */
public final class WeaponCooldownGate {
	/** Acción del jugador que provoca la recarga del arma. */
	public enum Action {NONE, BASIC_ATTACK, SKILL}

	/** Ticks de margen sobre la latencia para esperar la respuesta del servidor a una acción. */
	private static final int RESPONSE_MARGIN_TICKS = 2;
	/** Tick de margen al dar por terminada la recarga (variación de la latencia). */
	private static final int READY_SAFETY_TICKS = 1;
	private static final long NEVER = Long.MIN_VALUE / 4;

	private long readyTick = NEVER;
	private long awaitingResponseUntil = NEVER;
	private Action lastAction = Action.NONE;
	private boolean serverCooldownSeen;
	private int lastDurationTicks;

	/** ¿El servidor usa esta recarga? Si no, la puerta no limita nada. */
	public boolean serverCooldownSeen() {
		return serverCooldownSeen;
	}

	/**
	 * ¿Se puede actuar (golpear o pulsar una skill) ahora?
	 * @param tick Tick actual
	 */
	public boolean ready(long tick) {
		if (!serverCooldownSeen) return true;
		return tick >= readyTick && tick > awaitingResponseUntil;
	}

	/**
	 * Registra una acción enviada al servidor.
	 * @param action Tipo de acción
	 * @param tick Tick actual
	 * @param roundTripTicks Latencia de ida y vuelta en ticks
	 */
	public void onAction(Action action, long tick, int roundTripTicks) {
		lastAction = action;
		awaitingResponseUntil = tick + roundTripTicks + RESPONSE_MARGIN_TICKS;
	}

	/**
	 * Ha llegado una recarga del arma con duración &gt; 0.
	 * @param tick Tick de llegada
	 * @param durationTicks Duración de la recarga
	 * @param roundTripTicks Latencia de ida y vuelta en ticks
	 * @return Acción que la ha provocado (la última enviada, si aún se esperaba su respuesta) o NONE
	 */
	public Action onCooldownStarted(long tick, int durationTicks, int roundTripTicks) {
		serverCooldownSeen = true;
		lastDurationTicks = durationTicks;
		readyTick = Math.max(tick + 1, tick + durationTicks - roundTripTicks + READY_SAFETY_TICKS);
		Action cause = tick <= awaitingResponseUntil ? lastAction : Action.NONE;
		awaitingResponseUntil = NEVER;
		lastAction = Action.NONE;
		return cause;
	}

	/** Texto para el dump. */
	public String describe() {
		return serverCooldownSeen ? "recargaArma=" + lastDurationTicks + " ticks" : "recargaArma=no recibida";
	}
}
