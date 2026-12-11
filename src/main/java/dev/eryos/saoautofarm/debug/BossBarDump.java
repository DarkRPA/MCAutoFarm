package dev.eryos.saoautofarm.debug;

import dev.eryos.saoautofarm.mixin.BossHealthOverlayAccessor;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.LerpingBossEvent;

/**
 * Describe las barras de jefe visibles para el dump. BetterHud (el HUD propio de SAOWorld, donde se ven las recargas
 * de las skills) dibuja con glifos de fuentes del paquete de recursos: se vuelcan los códigos de los caracteres que
 * no son texto normal para poder identificar qué glifo corresponde a cada estado.
 */
public final class BossBarDump {
	private static final int FIRST_NON_ASCII = 0x80;

	private BossBarDump() {
	}

	/**
	 * @param mc Cliente
	 * @return Una línea por barra: progreso, texto y códigos de los glifos
	 */
	public static String describe(Minecraft mc) {
		BossHealthOverlayAccessor overlay = (BossHealthOverlayAccessor) mc.gui.hud.getBossOverlay();
		StringBuilder out = new StringBuilder();
		for (LerpingBossEvent bar : overlay.saf$getEvents().values()) {
			String text = bar.getName().getString();
			out.append("barra progreso=").append(Math.round(bar.getProgress() * 100)).append("% texto=").append(text)
					.append(" glifos=").append(glyphCodes(text)).append('\n');
			out.append("  componente=").append(bar.getName()).append('\n');
		}
		return out.isEmpty() ? "sin barras de jefe\n" : out.toString();
	}

	/** Códigos hexadecimales de los caracteres no ASCII (los glifos de las fuentes del paquete). */
	private static String glyphCodes(String text) {
		StringBuilder codes = new StringBuilder();
		int index = 0;
		while (index < text.length()) {
			int codePoint = text.codePointAt(index);
			if (codePoint >= FIRST_NON_ASCII) {
				if (!codes.isEmpty()) codes.append(' ');
				codes.append(Integer.toHexString(codePoint));
			}
			index += Character.charCount(codePoint);
		}
		return codes.isEmpty() ? "-" : codes.toString();
	}
}
