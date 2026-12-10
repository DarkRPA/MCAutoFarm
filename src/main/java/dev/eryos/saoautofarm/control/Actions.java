package dev.eryos.saoautofarm.control;

import dev.eryos.saoautofarm.util.Items2;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.EntityHitResult;

/** Acciones del jugador. Se reutilizan los caminos de vanilla para que el servidor reciba los paquetes normales. */
public final class Actions {
	public static final String SKILL_PREFIX = "saoworld:skills/";

	private Actions() {
	}

	/** Clic izquierdo (como si el jugador pulsara el botón de atacar). */
	public static void clickAttack(Minecraft mc) {
		KeyMapping.click(KeyMappingHelper.getBoundKeyOf(mc.options.keyAttack));
	}

	/** Entidad bajo la mira. */
	public static Entity crosshairEntity(Minecraft mc) {
		return mc.hitResult instanceof EntityHitResult ehr ? ehr.getEntity() : null;
	}

	/** Clic derecho al aire con el item de la mano (en SAOWorld: entrar/salir del modo combate con la espada). */
	public static void useItem(Minecraft mc) {
		mc.gameMode.useItem(mc.player, InteractionHand.MAIN_HAND);
	}

	/** Igual que pulsar la tecla 1-9 del hotbar. */
	public static void selectSlot(Minecraft mc, int slot) {
		mc.player.getInventory().setSelectedSlot(slot);
	}

	/**
	 * ¿El hotbar muestra iconos de skills? Si el servidor lo hace, confirma el modo combate; si no aparecen no
	 * significa que no se esté en modo combate (ver {@code CombatModeTracker}).
	 */
	public static boolean hotbarShowsSkills(Minecraft mc) {
		for (int i = 0; i < 9; i++) {
			String k = Items2.key(mc.player.getInventory().getItem(i));
			if (k != null && k.startsWith(SKILL_PREFIX)) return true;
		}
		return false;
	}

	public static boolean isUsableSkill(Minecraft mc, int slot) {
		var st = mc.player.getInventory().getItem(slot);
		String k = Items2.key(st);
		return k != null && k.startsWith(SKILL_PREFIX) && !k.endsWith("_lock") && !mc.player.getCooldowns().isOnCooldown(st);
	}

	public static float healthRatio(Minecraft mc) {
		return mc.player.getHealth() / Math.max(1f, mc.player.getMaxHealth());
	}
}
