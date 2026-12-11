package dev.eryos.saoautofarm.farm;

import dev.eryos.saoautofarm.catalog.ToolKind;
import dev.eryos.saoautofarm.combat.CombatController;
import dev.eryos.saoautofarm.config.ModConfig;
import dev.eryos.saoautofarm.control.Actions;
import dev.eryos.saoautofarm.control.InputController;
import dev.eryos.saoautofarm.detect.TrackedEntity;
import dev.eryos.saoautofarm.drops.DropLearner;
import dev.eryos.saoautofarm.path.PathExecutor;
import dev.eryos.saoautofarm.util.Items2;
import net.minecraft.client.Minecraft;

/** Recolecta un recurso: equipa la herramienta del tipo (pico/hacha/tijeras), se acerca y golpea. */
public final class Harvester {
	/** DONE: el objetivo desapareció. HARVESTED: se recibió el botín (el modelo puede seguir ahí, agotado). */
	public enum Result {RUNNING, DONE, HARVESTED, FAILED}

	private final ModConfig cfg;
	private final PathExecutor path;
	private final InputController input;
	private final CombatController combat;
	private final DropLearner learner;
	private TrackedEntity target;
	private long startTick, lastClick;
	private java.util.Map<String, Integer> startInventory;
	private String startFingerprint = "";
	private String status = "";

	public Harvester(ModConfig cfg, PathExecutor path, InputController input, CombatController combat, DropLearner learner) {
		this.cfg = cfg;
		this.path = path;
		this.input = input;
		this.combat = combat;
		this.learner = learner;
	}

	public TrackedEntity target() {
		return target;
	}

	private TrackedEntity lastHarvested;

	/** Último recurso recolectado con éxito y su huella visual antes de recolectarlo. */
	public TrackedEntity lastHarvested() {
		return lastHarvested;
	}

	private TrackedEntity lastTarget;

	public TrackedEntity lastTarget() {
		return lastTarget;
	}

	public String startFingerprint() {
		return startFingerprint;
	}

	public String status() {
		return status;
	}

	public void start(TrackedEntity t, long tick) {
		target = t;
		lastTarget = t;
		startTick = tick;
		lastClick = 0;
		startInventory = null;
		startFingerprint = t.fingerprint;
	}

	public void cancel() {
		target = null;
	}

	public Result tick(Minecraft mc, long tick) {
		if (target == null) return Result.DONE;
		if (!target.alive()) {
			target = null;
			return Result.DONE;
		}
		var inv = Items2.counts(mc.player);
		if (startInventory == null) startInventory = inv;
		for (var e : inv.entrySet()) {
			if (e.getValue() > startInventory.getOrDefault(e.getKey(), 0)) {
				lastHarvested = target;
				target = null;
				input.reset();
				return Result.HARVESTED;
			}
		}
		if (tick - startTick > cfg.harvestTimeoutSeconds * 20L) {
			target = null;
			return Result.FAILED;
		}
		ToolKind tool = target.entry.tool();
		status = "Recolectando " + target.entry.name();

		// las herramientas no están en el hotbar en modo combate
		if (combat.inCombatMode(mc)) {
			combat.exitCombatMode(mc);
			input.reset();
			return Result.RUNNING;
		}
		int slot = Items2.hotbarSlot(mc.player, tool.itemModelPrefix);
		if (slot < 0) {
			status = "¡Falta herramienta " + tool.itemModelPrefix + "* en el hotbar!";
			target = null;
			return Result.FAILED;
		}
		if (mc.player.getInventory().getSelectedSlot() != slot) {
			Actions.selectSlot(mc, slot);
			return Result.RUNNING;
		}

		double dist = target.distanceTo(mc.player.position());
		if (dist > cfg.reach) {
			path.goTo(target.pos, cfg.reach - 0.6, PathExecutor.ENTITY_MAX_LEVEL_DIFFERENCE);
			path.tick(mc);
			if (path.status() == PathExecutor.Status.FAILED) {
				path.stop();
				target = null;
				return Result.FAILED;
			}
			return Result.RUNNING;
		}
		path.stop();
		input.reset();
		float err = InputController.lookAt(mc, target.aimPoint(), 40f);
		if (err < 10f && tick - lastClick >= cfg.harvestClickIntervalTicks) {
			Actions.clickAttack(mc);
			learner.onHit(target, tick);
			lastClick = tick;
		}
		return Result.RUNNING;
	}
}
