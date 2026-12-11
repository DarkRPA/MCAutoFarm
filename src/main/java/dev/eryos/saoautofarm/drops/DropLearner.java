package dev.eryos.saoautofarm.drops;

import dev.eryos.saoautofarm.catalog.EntityKind;
import dev.eryos.saoautofarm.detect.TrackedEntity;
import dev.eryos.saoautofarm.util.Items2;
import net.minecraft.world.entity.player.Player;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/**
 * Aprende los drops observando el inventario:
 * <ul>
 *   <li>Mobs: cuando desaparece uno que el jugador ha golpeado, se compara el inventario del momento del último
 *   golpe con el de unos segundos después. No se usa el inventario del momento en que desaparece: ModelEngine
 *   mantiene el modelo durante la animación de muerte y el drop ya se ha recogido para entonces.</li>
 *   <li>Recursos: el modelo no tiene por qué desaparecer (un árbol talado queda como tocón), así que cuenta como
 *   una recolección cualquier ganancia de inventario poco después de golpear el recurso.</li>
 * </ul>
 */
public final class DropLearner {
	private static final int ENGAGE_MEMORY_TICKS = 20 * 15;
	/** Tras desaparecer el mob se siguen contando ganancias este tiempo (drops en el suelo que se recogen). */
	private static final int MOB_WINDOW_TICKS = 20 * 6;
	/** Ganancia hasta 3 s después del último golpe a un recurso. */
	private static final int RESOURCE_HIT_TICKS = 20 * 3;
	/** La ventana de un recurso se cierra 2 s después de la última ganancia. */
	private static final int RESOURCE_QUIET_TICKS = 20 * 2;

	private final DropStats stats;
	private final Runnable onChange;
	/** entidades golpeadas recientemente -> tick del último golpe */
	private final Map<TrackedEntity, Long> engaged = new HashMap<>();
	/** entidades golpeadas recientemente -> inventario en el momento del último golpe (antes de su drop) */
	private final Map<TrackedEntity, Map<String, Integer>> inventoryAtLastHit = new HashMap<>();
	private Map<String, Integer> lastInventory = Map.of();

	private String windowModel;
	private boolean windowResource;
	private Map<String, Integer> windowBaseline;
	private long windowEnd;
	/** Tick desde el que cuenta la ventana abierta (último golpe al mob o primer golpe al recurso). */
	private long windowStartTick;
	private long lastResourceHitTick = Long.MIN_VALUE;
	private long lastMobDeathTick = Long.MIN_VALUE;

	public DropLearner(DropStats stats, Runnable onChange) {
		this.stats = stats;
		this.onChange = onChange;
	}

	public void onHit(TrackedEntity t, long tick) {
		if (t == null) return;
		if (t.entry.kind() == EntityKind.RESOURCE) lastResourceHitTick = tick;
		engaged.put(t, tick);
		inventoryAtLastHit.put(t, lastInventory);
	}

	public void tick(Player player, long tick) {
		Map<String, Integer> inv = Items2.counts(player);
		boolean gained = gainedSomething(lastInventory, inv);

		if (tick % 100 == 0 && stats.learnNames(Items2.names(player))) onChange.run();

		if (windowModel != null) {
			if (windowResource && gained) windowEnd = tick + RESOURCE_QUIET_TICKS;
			if (tick >= windowEnd) closeWindow(player, inv);
		}

		// recurso golpeado hace poco + ganancia => recolección
		if (windowModel == null && gained) {
			TrackedEntity res = null;
			long best = Long.MIN_VALUE;
			for (Map.Entry<TrackedEntity, Long> e : engaged.entrySet()) {
				if (e.getKey().entry.kind() == EntityKind.RESOURCE && tick - e.getValue() <= RESOURCE_HIT_TICKS && e.getValue() > best) {
					best = e.getValue();
					res = e.getKey();
				}
			}
			if (res != null) openWindow(res.model(), true, lastInventory, best, tick + RESOURCE_QUIET_TICKS);
		}

		Iterator<Map.Entry<TrackedEntity, Long>> it = engaged.entrySet().iterator();
		while (it.hasNext()) {
			Map.Entry<TrackedEntity, Long> e = it.next();
			TrackedEntity t = e.getKey();
			if (!t.alive()) {
				it.remove();
				if (t.entry.kind() == EntityKind.MOB) lastMobDeathTick = tick;
				Map<String, Integer> baseline = inventoryAtLastHit.remove(t);
				if (t.pos.distanceTo(player.position()) > 16 || baseline == null || baseline.isEmpty()) continue;
				if (windowModel != null && windowModel.equals(t.model())) continue; // ya se está midiendo
				if (windowModel != null) closeWindow(player, lastInventory);
				openWindow(t.model(), false, baseline, e.getValue(), tick + MOB_WINDOW_TICKS);
			} else if (tick - e.getValue() > ENGAGE_MEMORY_TICKS) {
				it.remove();
				inventoryAtLastHit.remove(t);
			}
		}
		lastInventory = inv;
	}

	/**
	 * Abre la ventana de medición de un drop.
	 * @param baseline Inventario de referencia (antes de que llegara el drop)
	 * @param startTick Tick del inventario de referencia
	 * @param end Tick en el que se cierra la ventana
	 */
	private void openWindow(String model, boolean resource, Map<String, Integer> baseline, long startTick, long end) {
		windowModel = model;
		windowStartTick = startTick;
		windowResource = resource;
		windowBaseline = baseline;
		windowEnd = end;
	}

	private static boolean gainedSomething(Map<String, Integer> before, Map<String, Integer> now) {
		if (before.isEmpty()) return false; // primer tick tras conectar
		for (Map.Entry<String, Integer> e : now.entrySet()) {
			if (e.getValue() > before.getOrDefault(e.getKey(), 0)) return true;
		}
		return false;
	}

	/**
	 * ¿Se mezclan en la ventana ganancias de otra fuente? Una ventana de mob en la que se golpeó un recurso, o una de
	 * recurso cerca de la muerte de un mob (sus drops se recogen segundos después), mezclaría los drops de ambos.
	 */
	private boolean windowMixesSources() {
		if (windowResource) return lastMobDeathTick >= windowStartTick - MOB_WINDOW_TICKS;
		return lastResourceHitTick >= windowStartTick;
	}

	private void closeWindow(Player player, Map<String, Integer> now) {
		if (windowMixesSources()) {
			// no se puede saber qué vino de cada fuente: se descarta la medición en lugar de aprender mal
			windowModel = null;
			windowBaseline = null;
			return;
		}
		Map<String, Integer> gained = new HashMap<>();
		for (Map.Entry<String, Integer> itemCount : now.entrySet()) {
			int difference = itemCount.getValue() - windowBaseline.getOrDefault(itemCount.getKey(), 0);
			if (difference > 0) gained.put(itemCount.getKey(), difference);
		}
		Map<String, String> names = Items2.names(player);
		stats.learnNames(names);
		stats.record(windowModel, gained, names);
		windowModel = null;
		windowBaseline = null;
		onChange.run();
	}
}
