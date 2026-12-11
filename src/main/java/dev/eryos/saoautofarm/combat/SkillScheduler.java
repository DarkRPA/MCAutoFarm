package dev.eryos.saoautofarm.combat;

/**
 * Decide cuándo pulsar cada tecla de skill (lógica pura, sin Minecraft, para poder testearla).
 * <p>
 * SAOWorld muestra las recargas en un HUD propio y no envía recargas de items, así que la recarga real de cada tecla
 * se aprende observando si cada pulsación lanza la skill (el lanzamiento se confirma desde fuera con
 * {@link #onCastConfirmed}, p.ej. al aparecer el efecto visual de la skill):
 * <ul>
 *   <li>Una pulsación confirmada a un intervalo I desde el lanzamiento anterior demuestra que la recarga es &le; I
 *   (cota superior).</li>
 *   <li>Una pulsación sin confirmar a un intervalo I demuestra que la recarga es &gt; I (cota inferior); se reintenta
 *   enseguida ({@code retryTicks}) en lugar de esperar otra recarga entera.</li>
 *   <li>Entre ambas cotas se prueba el punto medio (búsqueda binaria). Cuando están a menos de {@code retryTicks}
 *   se pulsa justo en la cota superior: la skill se usa en cuanto está disponible.</li>
 * </ul>
 * Las teclas de las que nunca se ha confirmado un lanzamiento se suponen lanzadas y se repiten cada
 * {@code defaultCooldownTicks} (o la recarga configurada a mano para esa tecla).
 */
public final class SkillScheduler {
	public static final int KEY_COUNT = 9;
	public static final int NO_KEY = -1;
	private static final long NEVER = Long.MIN_VALUE / 4;
	/** Cota superior desconocida. */
	private static final int UNKNOWN = Integer.MAX_VALUE;

	/** Parámetros del planificador. */
	public record Settings(int minPressGapTicks, int retryTicks, int defaultCooldownTicks, int[] configuredCooldownTicks) {
		/** Recarga configurada a mano para la tecla (0 = aprender). */
		int configuredCooldown(int key) {
			return configuredCooldownTicks != null && key < configuredCooldownTicks.length ? configuredCooldownTicks[key] : 0;
		}
	}

	/** Estado de aprendizaje de una tecla. */
	private static final class KeyState {
		long nextPressTick = NEVER;
		long pendingPressTick = NEVER;
		long lastCastTick = NEVER;
		/** Mayor intervalo desde el último lanzamiento al que una pulsación fue rechazada (la recarga es mayor). */
		int cooldownLowerBound;
		/** Menor intervalo al que una pulsación se confirmó (la recarga es menor o igual). */
		int cooldownUpperBound = UNKNOWN;
		/** ¿Se ha confirmado alguna vez un lanzamiento de esta tecla? Si no, no se puede aprender nada. */
		boolean confirmable;
		int casts;
		int rejections;
	}

	private final Settings settings;
	private final KeyState[] keys = new KeyState[KEY_COUNT];
	private long lastPressTick = NEVER;

	public SkillScheduler(Settings settings) {
		this.settings = settings;
		reset();
	}

	/** Olvida todo lo aprendido (p.ej. al cambiar de arma, que cambia las skills). */
	public void reset() {
		for (int key = 0; key < KEY_COUNT; key++) keys[key] = new KeyState();
		lastPressTick = NEVER;
	}

	/**
	 * Tecla que conviene pulsar ahora: entre las disponibles, la que lleva más tiempo esperando.
	 * @param tick Tick actual
	 * @param castable Qué teclas se pueden pulsar ahora (no es el arma, no está bloqueada...)
	 * @return Tecla (0-8) o {@link #NO_KEY}
	 */
	public int chooseKey(long tick, boolean[] castable) {
		if (tick - lastPressTick < settings.minPressGapTicks()) return NO_KEY;
		int chosen = NO_KEY;
		long chosenReadyTick = Long.MAX_VALUE;
		for (int key = 0; key < KEY_COUNT; key++) {
			KeyState state = keys[key];
			if (!castable[key] || state.pendingPressTick != NEVER || tick < state.nextPressTick) continue;
			if (state.nextPressTick < chosenReadyTick) {
				chosenReadyTick = state.nextPressTick;
				chosen = key;
			}
		}
		return chosen;
	}

	/**
	 * Registra la pulsación de una tecla.
	 * @param key Tecla pulsada
	 * @param tick Tick actual
	 */
	public void onPressed(int key, long tick) {
		KeyState state = keys[key];
		lastPressTick = tick;
		if (settings.configuredCooldown(key) > 0 || !state.confirmable) {
			// sin forma de confirmar: se supone lanzada (si más tarde llega la confirmación, se aprovecha)
			state.pendingPressTick = tick;
			state.lastCastTick = tick;
			state.nextPressTick = tick + plannedCooldown(key);
			return;
		}
		state.pendingPressTick = tick;
		state.nextPressTick = Long.MAX_VALUE; // se decide al confirmar o al caducar la confirmación
	}

	/** ¿Hay alguna pulsación esperando confirmación? */
	public boolean hasPendingPress() {
		for (KeyState state : keys) if (state.pendingPressTick != NEVER) return true;
		return false;
	}

	/**
	 * Se ha visto el efecto de una skill: se atribuye a la pulsación pendiente cuya llegada prevista (pulsación +
	 * latencia) está más cerca del momento del efecto.
	 * @param tick Tick en que se ha visto el efecto
	 * @param expectedDelayTicks Retraso previsto entre pulsar y ver el efecto (ida y vuelta al servidor)
	 * @return Tecla confirmada o {@link #NO_KEY} si no había ninguna pendiente
	 */
	public int onCastConfirmed(long tick, int expectedDelayTicks) {
		int confirmed = NO_KEY;
		long bestError = Long.MAX_VALUE;
		for (int key = 0; key < KEY_COUNT; key++) {
			long pressTick = keys[key].pendingPressTick;
			if (pressTick == NEVER || pressTick > tick) continue;
			long error = Math.abs(tick - (pressTick + expectedDelayTicks));
			if (error < bestError) {
				bestError = error;
				confirmed = key;
			}
		}
		if (confirmed != NO_KEY) confirm(confirmed);
		return confirmed;
	}

	private void confirm(int key) {
		KeyState state = keys[key];
		long pressTick = state.pendingPressTick;
		boolean wasAssumedCast = !state.confirmable || settings.configuredCooldown(key) > 0;
		if (!wasAssumedCast && state.lastCastTick != NEVER) {
			int interval = (int) (pressTick - state.lastCastTick);
			state.cooldownUpperBound = Math.min(state.cooldownUpperBound, interval);
			// cotas incoherentes (latencia variable o un rechazo por otra causa): se reabre la búsqueda por debajo
			if (state.cooldownLowerBound >= state.cooldownUpperBound) state.cooldownLowerBound = 0;
		}
		state.confirmable = true;
		state.casts++;
		state.lastCastTick = pressTick;
		state.pendingPressTick = NEVER;
		state.nextPressTick = pressTick + plannedCooldown(key);
	}

	/**
	 * Cierra las pulsaciones cuyo plazo de confirmación ha pasado sin ver el efecto: la skill no se lanzó (seguía en
	 * recarga u otra skill estaba en curso) y se reintenta pronto.
	 * @param tick Tick actual
	 * @param confirmationWindowTicks Plazo desde la pulsación para ver el efecto
	 */
	public void expirePendingPresses(long tick, int confirmationWindowTicks) {
		for (int key = 0; key < KEY_COUNT; key++) {
			KeyState state = keys[key];
			if (state.pendingPressTick == NEVER || tick - state.pendingPressTick < confirmationWindowTicks) continue;
			long pressTick = state.pendingPressTick;
			state.pendingPressTick = NEVER;
			if (!state.confirmable || settings.configuredCooldown(key) > 0) continue; // ya se supuso lanzada
			state.rejections++;
			if (state.lastCastTick != NEVER) {
				int interval = (int) (pressTick - state.lastCastTick);
				state.cooldownLowerBound = Math.max(state.cooldownLowerBound, interval);
				if (state.cooldownUpperBound != UNKNOWN && state.cooldownLowerBound >= state.cooldownUpperBound) {
					state.cooldownLowerBound = Math.max(0, state.cooldownUpperBound - settings.retryTicks());
				}
			}
			long planned = state.lastCastTick == NEVER ? tick : state.lastCastTick + plannedCooldown(key);
			state.nextPressTick = Math.max(planned, pressTick + settings.retryTicks());
		}
	}

	/**
	 * Intervalo tras un lanzamiento al que se volverá a pulsar la tecla: la recarga configurada, la por defecto
	 * mientras no se pueda aprender, o el siguiente punto de la búsqueda binaria entre las cotas aprendidas.
	 */
	int plannedCooldown(int key) {
		int configured = settings.configuredCooldown(key);
		if (configured > 0) return configured;
		KeyState state = keys[key];
		if (!state.confirmable) return settings.defaultCooldownTicks();
		int lower = state.cooldownLowerBound, upper = state.cooldownUpperBound;
		if (upper == UNKNOWN) {
			// sin cota superior: se prueba la recarga por defecto y, si ya se pasó de ella, un poco más cada vez
			return lower < settings.defaultCooldownTicks() ? settings.defaultCooldownTicks() : lower + Math.max(settings.retryTicks(), lower / 4);
		}
		if (upper - lower <= settings.retryTicks()) return upper;
		return lower + (upper - lower + 1) / 2;
	}

	/** Recarga aprendida de la tecla en ticks (cota superior), o -1 si aún no se conoce. */
	public int learnedCooldown(int key) {
		int upper = keys[key].cooldownUpperBound;
		return upper == UNKNOWN ? -1 : upper;
	}

	/** Texto con el estado de cada tecla (para el dump y la depuración). */
	public String describe() {
		StringBuilder text = new StringBuilder();
		for (int key = 0; key < KEY_COUNT; key++) {
			KeyState state = keys[key];
			if (state.casts == 0 && state.rejections == 0 && state.lastCastTick == NEVER) continue;
			if (!text.isEmpty()) text.append(", ");
			text.append(key + 1).append(':');
			if (settings.configuredCooldown(key) > 0) text.append("fija ").append(settings.configuredCooldown(key)).append('t');
			else if (!state.confirmable) text.append("sin confirmar (").append(settings.defaultCooldownTicks()).append("t)");
			else text.append(describeBounds(state));
			text.append(" lanzadas ").append(state.casts).append(" rechazadas ").append(state.rejections);
		}
		return text.isEmpty() ? "sin pulsaciones" : text.toString();
	}

	private static String describeBounds(KeyState state) {
		String upper = state.cooldownUpperBound == UNKNOWN ? "?" : String.valueOf(state.cooldownUpperBound);
		return "recarga " + state.cooldownLowerBound + "-" + upper + "t";
	}
}
