package dev.eryos.saoautofarm.combat;

import dev.eryos.saoautofarm.control.Actions;
import net.minecraft.client.Minecraft;

/**
 * Estado del modo combate de SAOWorld (clic derecho con la espada lo activa y lo desactiva).
 * <p>
 * El cliente no siempre puede verlo: si el servidor pone iconos de skills en el hotbar eso lo confirma, pero si no
 * lo hace no hay forma fiable de saberlo. Por eso el estado se recuerda a partir de los propios clics: tras
 * activarlo no se vuelve a hacer clic hasta que haya que salir (antes se repetía el clic y el modo se activaba y
 * desactivaba en bucle).
 */
public final class CombatModeTracker {
	/** Ticks mínimos entre dos clics de cambio de modo (deja tiempo al servidor). */
	private static final int TOGGLE_COOLDOWN_TICKS = 20;

	private boolean assumedOn;
	private long lastToggleTick = -1000;

	/** ¿Está activo el modo combate (confirmado por el hotbar o porque lo activamos nosotros)? */
	public boolean isOn(Minecraft mc) {
		return Actions.hotbarShowsSkills(mc) || assumedOn;
	}

	/** ¿Ha pasado suficiente tiempo desde el último cambio para que el servidor lo haya aplicado? */
	public boolean settled(long tick) {
		return tick - lastToggleTick >= TOGGLE_COOLDOWN_TICKS;
	}

	/** Clic derecho para activar. Devuelve true si se ha hecho el clic. */
	public boolean turnOn(Minecraft mc, long tick) {
		if (isOn(mc) || !settled(tick)) return false;
		Actions.useItem(mc);
		assumedOn = true;
		lastToggleTick = tick;
		return true;
	}

	/** Clic derecho para desactivar. Devuelve true si se ha hecho el clic. */
	public void turnOff(Minecraft mc, long tick) {
		if (!isOn(mc) || !settled(tick)) return;
		Actions.useItem(mc);
		assumedOn = false;
		lastToggleTick = tick;
	}

	/** El jugador ha cambiado el modo a mano o se ha desconectado: olvidar lo supuesto. */
	public void forget() {
		assumedOn = false;
	}
}
