package dev.eryos.saoautofarm.detect;

import java.util.List;

/**
 * Regla para reconocer mobs decorativos (lógica pura, testeable). SAOWorld usa modelos de mobs reales como
 * decorado junto a sus NPC (p. ej. renos {@code cerf_noel} tirando del trineo de un NPC navideño): no se pueden matar
 * y el bot los perseguía porque sueltan el item buscado. Un mob es decorativo si está junto a un NPC.
 */
public final class DecorativeMobRule {
	/** Diferencia de altura máxima entre el mob y el NPC para considerarlos parte de la misma escena. */
	public static final double MAX_VERTICAL_DISTANCE = 4;

	/** Posición de un NPC (entidad mannequin o modelo catalogado como NPC). */
	public record NpcPosition(double x, double y, double z) {
	}

	private DecorativeMobRule() {
	}

	/**
	 * @param mobX X del mob
	 * @param mobY Y de los pies del mob
	 * @param mobZ Z del mob
	 * @param npcs NPC cercanos
	 * @param horizontalRadius Distancia horizontal máxima al NPC; 0 o menos desactiva la regla
	 * @return true si el mob está junto a algún NPC
	 */
	public static boolean isNextToAnNpc(double mobX, double mobY, double mobZ, List<NpcPosition> npcs,
										double horizontalRadius) {
		if (horizontalRadius <= 0) return false;
		for (NpcPosition npc : npcs) {
			boolean sameLevel = Math.abs(npc.y() - mobY) <= MAX_VERTICAL_DISTANCE;
			boolean close = Math.hypot(npc.x() - mobX, npc.z() - mobZ) <= horizontalRadius;
			if (sameLevel && close) return true;
		}
		return false;
	}
}
