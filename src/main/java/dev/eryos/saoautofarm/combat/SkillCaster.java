package dev.eryos.saoautofarm.combat;

import dev.eryos.saoautofarm.config.ModConfig;
import dev.eryos.saoautofarm.control.Actions;
import dev.eryos.saoautofarm.debug.ServerFeedbackLog;
import dev.eryos.saoautofarm.util.Items2;
import net.minecraft.client.Minecraft;
import net.minecraft.world.item.ItemStack;

/**
 * Lanza las skills de SAOWorld. En modo combate, pulsar la tecla 1-9 lanza la skill de esa tecla y el servidor
 * mantiene la espada seleccionada (el hotbar no muestra iconos de skills). Pulsar la tecla equivale a seleccionar
 * ese slot: el cliente envía el cambio de slot y el servidor lo usa para lanzar la skill.
 * <p>
 * Recargas: si el servidor usa las recargas de items de vanilla (sombreado en el hotbar) se respetan; además cada
 * tecla espera su recarga aprendida de los paquetes de recarga o, si no hay, {@link ModConfig#skillDefaultCooldownTicks}.
 * <p>
 * Nota: una tecla cuyo slot ya está seleccionado no envía nada al servidor (como en vanilla), así que la skill de la
 * tecla del arma no se puede lanzar.
 */
public final class SkillCaster {
	/** Ticks para comprobar si el servidor ha devuelto la selección a la espada; si no, se devuelve a mano. */
	private static final int RESTORE_CHECK_TICKS = 3;
	/** Ventana tras lanzar una skill en la que un paquete de recarga se atribuye a esa tecla. */
	private static final int COOLDOWN_ATTRIBUTION_TICKS = 10;

	private final ModConfig cfg;
	private final long[] slotReadyAt = new long[9];
	/** Recarga aprendida por tecla (ticks); 0 = desconocida. */
	private final int[] learnedCooldown = new int[9];
	private int nextSkillIndex;
	private long lastCastTick = -1000;
	private int lastCastSlot = -1;
	private int slotToRestore = -1;
	private long restoreCheckTick;
	private int casts;

	public SkillCaster(ModConfig cfg) {
		this.cfg = cfg;
	}

	/**
	 * Intenta lanzar la siguiente skill disponible (en orden rotatorio).
	 * @param mc Cliente
	 * @param tick Tick actual del bot
	 * @return true si se ha pulsado una tecla de skill
	 */
	public boolean tryCast(Minecraft mc, long tick) {
		if (!cfg.useSkills || slotToRestore >= 0 || tick - lastCastTick < cfg.skillCastIntervalTicks) return false;
		int selected = mc.player.getInventory().getSelectedSlot();
		int[] slots = cfg.skillSlots;
		for (int i = 0; i < slots.length; i++) {
			int slot = slots[(nextSkillIndex + i) % slots.length];
			if (!canCast(mc, slot, selected, tick)) continue;
			pressSkillKey(mc, slot, selected, tick);
			nextSkillIndex = (nextSkillIndex + i + 1) % slots.length;
			return true;
		}
		return false;
	}

	private boolean canCast(Minecraft mc, int slot, int selected, long tick) {
		if (slot < 0 || slot > 8 || slot == selected || tick < slotReadyAt[slot]) return false;
		ItemStack stack = mc.player.getInventory().getItem(slot);
		if (!stack.isEmpty() && mc.player.getCooldowns().isOnCooldown(stack)) return false; // recarga visible en el hotbar
		String key = Items2.key(stack);
		return key == null || !key.endsWith("_lock"); // icono de skill bloqueada (si el servidor los muestra)
	}

	private void pressSkillKey(Minecraft mc, int slot, int selected, long tick) {
		Actions.selectSlot(mc, slot);
		int cooldown = learnedCooldown[slot] > 0 ? learnedCooldown[slot] : cfg.skillDefaultCooldownTicks;
		slotReadyAt[slot] = tick + cooldown;
		lastCastTick = tick;
		lastCastSlot = slot;
		slotToRestore = selected;
		restoreCheckTick = tick + RESTORE_CHECK_TICKS;
		casts++;
		ServerFeedbackLog.add("skill", "tecla " + (slot + 1) + " pulsada (recarga prevista " + cooldown + " ticks)");
	}

	/**
	 * Cada tick: si el servidor no ha devuelto la selección al arma tras pulsar la tecla, se devuelve a mano.
	 * @param tick Tick actual del bot
	 */
	public void tick(Minecraft mc, long tick) {
		if (slotToRestore < 0 || tick < restoreCheckTick || mc.player == null) return;
		int selected = mc.player.getInventory().getSelectedSlot();
		if (selected != slotToRestore) {
			ServerFeedbackLog.add("skill", "el servidor no devolvió el slot " + (slotToRestore + 1) + "; se selecciona a mano");
			Actions.selectSlot(mc, slotToRestore);
		}
		slotToRestore = -1;
	}

	/**
	 * Paquete de recarga recibido: si llega justo después de pulsar una tecla, se aprende como su recarga.
	 * @param durationTicks Duración de la recarga
	 * @param tick Tick actual del bot
	 */
	public void onCooldownPacket(int durationTicks, long tick) {
		if (lastCastSlot < 0 || durationTicks <= 0 || tick - lastCastTick > COOLDOWN_ATTRIBUTION_TICKS) return;
		learnedCooldown[lastCastSlot] = durationTicks;
		slotReadyAt[lastCastSlot] = lastCastTick + durationTicks;
	}

	/** Recargas aprendidas por tecla, para el dump. */
	public String describe() {
		StringBuilder text = new StringBuilder("skillsLanzadas=" + casts + " recargasAprendidas=[");
		for (int slot = 0; slot < 9; slot++) {
			if (slot > 0) text.append(", ");
			text.append(slot + 1).append(':').append(learnedCooldown[slot] > 0 ? learnedCooldown[slot] + "t" : "?");
		}
		return text.append(']').toString();
	}
}
