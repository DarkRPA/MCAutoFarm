package dev.eryos.saoautofarm.combat;

import dev.eryos.saoautofarm.catalog.CatalogEntry;
import dev.eryos.saoautofarm.catalog.EntityCatalog;
import dev.eryos.saoautofarm.catalog.EntityKind;
import dev.eryos.saoautofarm.config.ModConfig;
import dev.eryos.saoautofarm.debug.BetterHudSkillBar;
import dev.eryos.saoautofarm.debug.ServerFeedbackLog;
import dev.eryos.saoautofarm.detect.EntityScanner;
import dev.eryos.saoautofarm.util.Items2;
import dev.eryos.saoautofarm.util.Latency;
import net.minecraft.client.Minecraft;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;

/**
 * Lanza las skills de SAOWorld. En modo combate, pulsar la tecla 1-9 lanza la skill de esa tecla y el servidor
 * mantiene la espada seleccionada; el servidor muestra las recargas en su propio HUD (no hay recargas de items).
 * <ul>
 *   <li>Pulsar la tecla = enviar el cambio de slot al servidor. Se envía el paquete directamente, SIN cambiar la
 *   selección en el cliente: cambiar el item en la mano reinicia la carga del ataque básico del cliente y, durante
 *   los ticks hasta que el servidor devolvía la espada, se atacaba con el item equivocado.</li>
 *   <li>Si el servidor no devuelve la selección a la espada, se le reenvía el slot del arma.</li>
 *   <li>Cuándo pulsar cada tecla lo decide {@link SkillScheduler}. Un lanzamiento se confirma al aparecer junto al
 *   jugador un modelo de ModelEngine de efecto (los efectos de las skills, p.ej. {@code crazy_cutting}, son
 *   modelos que el catálogo clasifica como IGNORE) o la recarga del arma que inicia el servidor al lanzarla
 *   ({@link WeaponCooldownGate}); así se aprende la recarga real de cada
 *   tecla y una pulsación rechazada se reintenta enseguida.</li>
 * </ul>
 * Nota: la tecla cuyo slot está seleccionado (el arma) no lanza nada (como en vanilla).
 */
public final class SkillCaster {
	/** Distancia al jugador a la que un efecto nuevo cuenta como lanzamiento propio. */
	private static final double EFFECT_MAX_DISTANCE = 10;
	/** Ticks extra (procesado del servidor) sobre la latencia de ida y vuelta para esperar el eco o el efecto. */
	private static final int SERVER_PROCESSING_TICKS = 2;
	private static final int MIN_CONFIRMATION_WINDOW_TICKS = 8;
	private static final int MAX_CONFIRMATION_WINDOW_TICKS = 40;

	private final ModConfig cfg;
	private final EntityCatalog catalog;
	private final SkillScheduler scheduler;
	private final WeaponCooldownGate weaponCooldown;
	private String weaponKey;

	/** Slot del arma que hay que reenviar si el servidor no devuelve la selección tras pulsar una tecla. */
	private int weaponSlotToRestore = -1;
	private long restoreCheckTick;
	/** Mayor id de entidad ya examinada al buscar efectos de skills (los ids crecen con cada entidad nueva). */
	private int effectBaselineEntityId;
	private int casts, confirmations, restores;
	/**
	 * Pulsaciones seguidas a las que el servidor no ha respondido devolviendo el arma. En modo combate siempre la
	 * devuelve; si deja de hacerlo, el servidor ha salido del modo combate (las teclas sólo cambian de item).
	 */
	private int consecutiveUnansweredPresses;
	private static final long NEVER = Long.MIN_VALUE / 4;
	/** Plazo tras pulsar una tecla en el que no se repite: la capa de recarga del HUD tarda hasta ~14 ticks. */
	private static final int HUD_CONFIRMATION_TICKS = 20;
	/** Una tecla que pasa a recarga en el HUD se atribuye a su pulsación si ésta fue hace a lo sumo esto. */
	private static final int HUD_CAST_ATTRIBUTION_TICKS = 40;
	private long lastPressTick = NEVER;
	private final long[] lastPressTickByKey = newNeverArray();
	/** Pulsación que lanzó la skill de cada tecla (según el HUD), para medir su recarga. */
	private final long[] hudCastTick = newNeverArray();
	/** Última recarga medida en el HUD por tecla (0 = sin medir). */
	private final int[] hudCooldownTicks = new int[SkillScheduler.KEY_COUNT];
	private final BetterHudSkillBar.SlotState[] lastHudStates = newAbsentArray();

	/**
	 * @param weaponCooldown Recarga global del arma: no se pulsa ninguna skill mientras dura (el servidor la ignoraría)
	 */
	public SkillCaster(ModConfig cfg, EntityCatalog catalog, WeaponCooldownGate weaponCooldown) {
		this.cfg = cfg;
		this.catalog = catalog;
		this.weaponCooldown = weaponCooldown;
		this.scheduler = new SkillScheduler(new SkillScheduler.Settings(cfg.skillCastIntervalTicks, cfg.skillRetryTicks,
				cfg.skillDefaultCooldownTicks, cfg.skillCooldownTicks));
	}

	/**
	 * Pulsa la tecla de skill que toca, si alguna está lista.
	 * @param mc Cliente
	 * @param tick Tick actual del bot
	 * @return true si se ha pulsado una tecla de skill
	 */
	public boolean tryCast(Minecraft mc, long tick) {
		if (!cfg.useSkills || mc.getConnection() == null || !weaponCooldown.ready(tick)) return false;
		forgetLearningIfWeaponChanged(mc);
		int selected = mc.player.getInventory().getSelectedSlot();
		BetterHudSkillBar.SlotState[] hud = BetterHudSkillBar.slotStates(BetterHudSkillBar.read(mc));
		boolean hudVisible = BetterHudSkillBar.visible(hud);
		boolean[] castable = castableKeys(mc, selected, hud, hudVisible);
		// con el popup de BetterHud visible se sabe qué skills están listas; si no, se estiman con el planificador
		int key = hudVisible ? chooseReadyKeyFromHud(tick, castable) : scheduler.chooseKey(tick, castable);
		if (key == SkillScheduler.NO_KEY) return false;
		pressSkillKey(mc, key, selected, tick, !hudVisible);
		return true;
	}

	/**
	 * Tecla lista según el HUD: de las que se pueden pulsar, la que lleva más tiempo sin pulsarse. No se repite una
	 * tecla hasta {@link #HUD_CONFIRMATION_TICKS} después de pulsarla: la capa de recarga tarda en aparecer.
	 */
	private int chooseReadyKeyFromHud(long tick, boolean[] castable) {
		if (tick - lastPressTick < cfg.skillCastIntervalTicks) return SkillScheduler.NO_KEY;
		int chosen = SkillScheduler.NO_KEY;
		for (int key = 0; key < SkillScheduler.KEY_COUNT; key++) {
			if (!castable[key] || tick - lastPressTickByKey[key] < HUD_CONFIRMATION_TICKS) continue;
			if (chosen == SkillScheduler.NO_KEY || lastPressTickByKey[key] < lastPressTickByKey[chosen]) chosen = key;
		}
		return chosen;
	}

	/**
	 * Teclas que se pueden pulsar: las configuradas, salvo la del arma, las bloqueadas y las que muestran recarga. Si
	 * el popup de skills de BetterHud está visible, sólo las teclas que muestra (SAOWorld: 2-5 con la espada; pulsar
	 * 6-9 no hacía nada y gastaba la mitad de los huecos).
	 */
	private boolean[] castableKeys(Minecraft mc, int selected, BetterHudSkillBar.SlotState[] hud, boolean hudVisible) {
		boolean[] castable = new boolean[SkillScheduler.KEY_COUNT];
		for (int slot : cfg.skillSlots) {
			if (slot < 0 || slot >= SkillScheduler.KEY_COUNT || slot == selected) continue;
			if (hudVisible && hud[slot] != BetterHudSkillBar.SlotState.READY) continue; // sin skill o en recarga
			ItemStack stack = mc.player.getInventory().getItem(slot);
			if (!stack.isEmpty() && mc.player.getCooldowns().isOnCooldown(stack)) continue; // recarga vanilla visible
			String key = Items2.key(stack);
			castable[slot] = key == null || !key.endsWith("_lock"); // icono de skill bloqueada (si el servidor los muestra)
		}
		return castable;
	}

	/** Cada arma tiene sus skills: al cambiarla se olvidan las recargas aprendidas. */
	private void forgetLearningIfWeaponChanged(Minecraft mc) {
		String currentWeapon = Items2.key(mc.player.getMainHandItem());
		if (currentWeapon == null || currentWeapon.equals(weaponKey)) return;
		if (weaponKey != null) ServerFeedbackLog.add("skill", "arma cambiada a " + currentWeapon + ": recargas olvidadas");
		weaponKey = currentWeapon;
		scheduler.reset();
	}

	/**
	 * @param learnWithScheduler true si la tecla la ha elegido el planificador (sin HUD): hay que confirmar y aprender
	 */
	private void pressSkillKey(Minecraft mc, int key, int weaponSlot, long tick, boolean learnWithScheduler) {
		effectBaselineEntityId = highestEntityId(mc);
		mc.getConnection().send(new ServerboundSetCarriedItemPacket(key));
		if (learnWithScheduler) scheduler.onPressed(key, tick);
		lastPressTick = tick;
		lastPressTickByKey[key] = tick;
		weaponCooldown.onAction(WeaponCooldownGate.Action.SKILL, tick, Latency.roundTripTicks(mc));
		weaponSlotToRestore = weaponSlot;
		restoreCheckTick = tick + Latency.roundTripTicks(mc) + SERVER_PROCESSING_TICKS;
		casts++;
		ServerFeedbackLog.add("skill", "tecla " + (key + 1) + " pulsada");
	}

	/**
	 * Cada tick: reenvía el slot del arma si el servidor no lo devolvió, busca efectos de las skills pulsadas y da
	 * por rechazadas las pulsaciones sin efecto tras el plazo.
	 * @param tick Tick actual del bot
	 */
	public void tick(Minecraft mc, long tick) {
		if (mc.player == null || mc.getConnection() == null) return;
		if (weaponSlotToRestore >= 0 && tick >= restoreCheckTick) {
			ServerFeedbackLog.add("skill", "el servidor no devolvió el arma; se reenvía el slot " + (weaponSlotToRestore + 1));
			mc.getConnection().send(new ServerboundSetCarriedItemPacket(weaponSlotToRestore));
			weaponSlotToRestore = -1;
			restores++;
			consecutiveUnansweredPresses++;
		}
		watchHudCooldowns(mc, tick);
		if (!scheduler.hasPendingPress()) return;
		detectSkillEffects(mc, tick);
		scheduler.expirePendingPresses(tick, confirmationWindowTicks(mc));
	}

	/**
	 * Sigue las capas de recarga del HUD: una tecla pulsada hace poco que pasa a recarga se ha lanzado; cuando la
	 * recarga termina se registra cuánto ha durado.
	 */
	private void watchHudCooldowns(Minecraft mc, long tick) {
		BetterHudSkillBar.SlotState[] hud = BetterHudSkillBar.slotStates(BetterHudSkillBar.read(mc));
		if (!BetterHudSkillBar.visible(hud)) return; // fuera de modo combate el popup no está: no es un cambio
		for (int key = 0; key < SkillScheduler.KEY_COUNT; key++) {
			BetterHudSkillBar.SlotState previous = lastHudStates[key];
			lastHudStates[key] = hud[key];
			if (previous != BetterHudSkillBar.SlotState.COOLDOWN && hud[key] == BetterHudSkillBar.SlotState.COOLDOWN) {
				if (tick - lastPressTickByKey[key] > HUD_CAST_ATTRIBUTION_TICKS) continue;
				hudCastTick[key] = lastPressTickByKey[key];
				confirmations++;
				ServerFeedbackLog.add("skill", "tecla " + (key + 1) + " lanzada (recarga en el HUD)");
			} else if (previous == BetterHudSkillBar.SlotState.COOLDOWN && hud[key] == BetterHudSkillBar.SlotState.READY
					&& hudCastTick[key] != NEVER) {
				hudCooldownTicks[key] = (int) (tick - hudCastTick[key]);
				hudCastTick[key] = NEVER;
				ServerFeedbackLog.add("skill", "tecla " + (key + 1) + " lista: recarga ≈ " + hudCooldownTicks[key] + " ticks");
			}
		}
	}

	/**
	 * El servidor ha fijado el slot seleccionado (tras pulsar una tecla de skill devuelve la espada): ya no hace
	 * falta reenviarlo.
	 * @param slot Slot fijado por el servidor
	 */
	public void onServerSelectedSlot(int slot) {
		if (slot != weaponSlotToRestore) return;
		weaponSlotToRestore = -1;
		consecutiveUnansweredPresses = 0;
	}

	/** Pulsaciones de skill seguidas sin que el servidor devolviera el arma (señal de que no está en modo combate). */
	public int consecutiveUnansweredPresses() {
		return consecutiveUnansweredPresses;
	}

	/** Se ha corregido el modo combate: se empieza a contar de nuevo. */
	public void clearUnansweredPresses() {
		consecutiveUnansweredPresses = 0;
	}

	/**
	 * El servidor ha iniciado la recarga del arma en respuesta a la última pulsación de skill: se lanzó.
	 * (Las recargas provocadas por golpes básicos o las de 0 ticks, que marcan el final, no llegan aquí.)
	 * @param tick Tick actual del bot
	 */
	public void onCastConfirmedByServer(Minecraft mc, long tick) {
		if (!scheduler.hasPendingPress()) return;
		confirmCast(mc, tick, "recarga del arma");
	}

	/** Busca modelos de efecto nuevos junto al jugador desde la última pulsación. */
	private void detectSkillEffects(Minecraft mc, long tick) {
		String effectModel = null;
		int highestExaminedId = effectBaselineEntityId;
		for (Entity entity : mc.level.entitiesForRendering()) {
			if (!(entity instanceof Display.ItemDisplay display) || entity.getId() <= effectBaselineEntityId) continue;
			String model = EntityScanner.modelOf(display);
			if (model == null) continue; // aún sin datos (o no es de ModelEngine): se vuelve a mirar el próximo tick
			highestExaminedId = Math.max(highestExaminedId, entity.getId());
			if (isSkillEffect(model) && entity.distanceTo(mc.player) <= EFFECT_MAX_DISTANCE) effectModel = model;
		}
		effectBaselineEntityId = highestExaminedId;
		if (effectModel != null) confirmCast(mc, tick, "efecto " + effectModel);
	}

	/** Los efectos de las skills son modelos que el catálogo ignora (o modelos desconocidos). */
	private boolean isSkillEffect(String model) {
		CatalogEntry entry = catalog.get(model);
		return entry == null || entry.kind() == EntityKind.IGNORE;
	}

	private void confirmCast(Minecraft mc, long tick, String evidence) {
		int key = scheduler.onCastConfirmed(tick, Latency.roundTripTicks(mc) + SERVER_PROCESSING_TICKS);
		if (key == SkillScheduler.NO_KEY) return;
		confirmations++;
		int learned = scheduler.learnedCooldown(key);
		ServerFeedbackLog.add("skill", "tecla " + (key + 1) + " lanzada (" + evidence + ")"
				+ (learned > 0 ? ", recarga ≤ " + learned + " ticks" : ""));
	}

	/** Plazo para ver el efecto de una pulsación: dos latencias más el procesado del servidor. */
	private static int confirmationWindowTicks(Minecraft mc) {
		int window = 2 * Latency.roundTripTicks(mc) + SERVER_PROCESSING_TICKS + MIN_CONFIRMATION_WINDOW_TICKS;
		return Math.min(MAX_CONFIRMATION_WINDOW_TICKS, window);
	}

	private static int highestEntityId(Minecraft mc) {
		int highest = 0;
		for (Entity entity : mc.level.entitiesForRendering()) highest = Math.max(highest, entity.getId());
		return highest;
	}

	private static long[] newNeverArray() {
		long[] values = new long[SkillScheduler.KEY_COUNT];
		java.util.Arrays.fill(values, NEVER);
		return values;
	}

	private static BetterHudSkillBar.SlotState[] newAbsentArray() {
		BetterHudSkillBar.SlotState[] states = new BetterHudSkillBar.SlotState[SkillScheduler.KEY_COUNT];
		java.util.Arrays.fill(states, BetterHudSkillBar.SlotState.ABSENT);
		return states;
	}

	/** Recargas medidas en el HUD ("tecla=ticks"), para el dump. */
	private String describeHudCooldowns() {
		StringBuilder text = new StringBuilder();
		for (int key = 0; key < SkillScheduler.KEY_COUNT; key++) {
			if (hudCooldownTicks[key] <= 0) continue;
			if (!text.isEmpty()) text.append(", ");
			text.append(key + 1).append('=').append(hudCooldownTicks[key]).append('t');
		}
		return text.isEmpty() ? "sin medir" : text.toString();
	}

	/** Estado de las skills, para el dump. */
	public String describe() {
		return weaponCooldown.describe() + " skillsPulsadas=" + casts + " confirmadas=" + confirmations + " slotReenviado=" + restores
				+ " recargasHUD=[" + describeHudCooldowns() + "] teclas=[" + scheduler.describe() + "]";
	}
}
