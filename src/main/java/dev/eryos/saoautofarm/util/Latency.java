package dev.eryos.saoautofarm.util;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.multiplayer.PlayerInfo;

/** Latencia con el servidor. */
public final class Latency {
	private static final int MILLIS_PER_TICK = 50;

	private Latency() {
	}

	/**
	 * Latencia de ida y vuelta (la que muestra la lista de jugadores) redondeada a ticks.
	 * @param mc Cliente
	 * @return Ticks de ida y vuelta (0 si no se conoce)
	 */
	public static int roundTripTicks(Minecraft mc) {
		ClientPacketListener connection = mc.getConnection();
		if (connection == null || mc.player == null) return 0;
		PlayerInfo info = connection.getPlayerInfo(mc.player.getUUID());
		return info == null ? 0 : Math.round(Math.max(0, info.getLatency()) / (float) MILLIS_PER_TICK);
	}
}
