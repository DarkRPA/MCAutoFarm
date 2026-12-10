package dev.eryos.saoautofarm.combat;

import dev.eryos.saoautofarm.catalog.EntityKind;
import dev.eryos.saoautofarm.catalog.ToolKind;
import dev.eryos.saoautofarm.config.ModConfig;
import dev.eryos.saoautofarm.control.Actions;
import dev.eryos.saoautofarm.control.InputController;
import dev.eryos.saoautofarm.detect.EntityScanner;
import dev.eryos.saoautofarm.detect.TrackedEntity;
import dev.eryos.saoautofarm.drops.DropLearner;
import dev.eryos.saoautofarm.path.PathExecutor;
import dev.eryos.saoautofarm.util.Items2;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/**
 * Combate automático con las skills de la espada:
 * equipar arma -> clic derecho (modo combate) -> teclas del hotbar lanzan skills; ataque básico de relleno.
 * Por debajo de {@link ModConfig#retreatHealthRatio} huye y espera a {@link ModConfig#resumeHealthRatio}.
 */
public final class CombatController {
	public enum Phase {IDLE, ENGAGE, RETREAT, RECOVER}

	private final ModConfig cfg;
	private final PathExecutor path;
	private final InputController input;
	private final EntityScanner scanner;
	private final DropLearner learner;

	private Phase phase = Phase.IDLE;
	private TrackedEntity target;
	private Vec3 threatPos;
	private long lastDamageTick, lastSeenTargetTick, tick;
	private long lastCastTick = -1000;
	private final CombatModeTracker combatMode = new CombatModeTracker();
	/** Distancia al objetivo a la que se activa el modo combate (antes se camina sin él). */
	private static final double COMBAT_MODE_DISTANCE = 7;
	private final long[] slotReadyAt = new long[9];
	private int nextSkill;
	/** true si el último engage vino de un ataque recibido (defensa) y no del farmeo. */
	private boolean defensive;
	private String status = "";

	public CombatController(ModConfig cfg, PathExecutor path, InputController input, EntityScanner scanner, DropLearner learner) {
		this.cfg = cfg;
		this.path = path;
		this.input = input;
		this.scanner = scanner;
		this.learner = learner;
	}

	public boolean active() {
		return phase != Phase.IDLE;
	}

	public Phase phase() {
		return phase;
	}

	public TrackedEntity target() {
		return target;
	}

	public boolean defensive() {
		return defensive;
	}

	public String status() {
		return status;
	}

	/** Atacar un objetivo concreto (farmeo de mobs). */
	public void engage(TrackedEntity t, boolean defensive) {
		if (t == null) return;
		if (phase == Phase.RETREAT || phase == Phase.RECOVER) return;
		target = t;
		threatPos = t.pos;
		lastSeenTargetTick = tick;
		this.defensive = defensive;
		phase = Phase.ENGAGE;
		path.stop();
	}

	/** El jugador ha recibido daño. */
	public void onDamaged(Minecraft mc, Entity cause) {
		lastDamageTick = tick;
		TrackedEntity t = scanner.byHitbox(cause);
		if (t == null && cause != null && cause != mc.player) {
			t = scanner.nearest(cause.position(), EntityKind.MOB, 4);
		}
		if (t == null) t = scanner.nearest(mc.player.position(), EntityKind.MOB, 8);
		if (t != null) threatPos = t.pos;
		else if (cause != null) threatPos = cause.position();

		switch (phase) {
			case IDLE -> {
				if (t != null) engage(t, true);
			}
			case ENGAGE -> {
				// si nos pega otro mob mientras peleamos con un objetivo lejano, cambiar al agresor
				if (t != null && target != null && t != target && target.distanceTo(mc.player.position()) > cfg.reach + 2) {
					target = t;
				}
			}
			case RECOVER -> startRetreat(mc); // nos han alcanzado: seguir huyendo
			default -> {
			}
		}
	}

	public void stop(Minecraft mc) {
		phase = Phase.IDLE;
		target = null;
		path.stop();
		input.reset();
	}

	public void tick(Minecraft mc, long gameTick) {
		tick = gameTick;
		if (phase == Phase.IDLE || mc.player == null) return;
		float hp = Actions.healthRatio(mc);

		if (phase == Phase.ENGAGE && hp < cfg.retreatHealthRatio) {
			startRetreat(mc);
		}

		switch (phase) {
			case ENGAGE -> tickEngage(mc, hp);
			case RETREAT -> {
				status = "Huyendo (" + Math.round(hp * 100) + "%)";
				exitCombatMode(mc);
				path.tick(mc);
				if (path.status() == PathExecutor.Status.ARRIVED || path.status() == PathExecutor.Status.FAILED) {
					path.stop();
					phase = Phase.RECOVER;
				}
			}
			case RECOVER -> {
				status = "Recuperando vida " + Math.round(hp * 100) + "%";
				input.reset();
				exitCombatMode(mc);
				if (hp >= cfg.resumeHealthRatio - 1e-3) {
					status = "";
					phase = Phase.IDLE;
					target = null;
				}
			}
			default -> {
			}
		}
	}

	private void startRetreat(Minecraft mc) {
		phase = Phase.RETREAT;
		Vec3 me = mc.player.position();
		Vec3 from = threatPos != null ? threatPos : (target != null ? target.pos : me);
		Vec3 dir = me.subtract(from);
		dir = new Vec3(dir.x, 0, dir.z);
		if (dir.lengthSqr() < 0.01) dir = new Vec3(mc.player.getLookAngle().x, 0, mc.player.getLookAngle().z).scale(-1);
		dir = dir.normalize();
		Vec3 flee = me.add(dir.scale(cfg.retreatDistance));
		path.goTo(flee, 3);
	}

	private void tickEngage(Minecraft mc, float hp) {
		if (target == null || !target.alive()) {
			// ¿alguien más nos sigue atacando?
			TrackedEntity other = (tick - lastDamageTick < 40) ? scanner.nearest(mc.player.position(), EntityKind.MOB, 6) : null;
			if (other != null) {
				target = other;
			} else {
				finish();
				return;
			}
		}
		Vec3 me = mc.player.position();
		double dist = target.distanceTo(me);
		if (dist < 24) lastSeenTargetTick = tick;
		if (defensive && tick - lastDamageTick > cfg.threatTimeoutSeconds * 20L && tick - lastSeenTargetTick > 60) {
			finish();
			return;
		}
		status = "Combate: " + target.entry.name() + (target.health() >= 0 ? " " + Math.round(target.health() * 100) + "%" : "")
				+ " | vida " + Math.round(hp * 100) + "%";

		if (dist > cfg.reach) {
			// acercarse andando; el modo combate se activa ya cerca (con el arma en la mano)
			if (dist < COMBAT_MODE_DISTANCE) prepareCombatMode(mc);
			path.goTo(target.pos, cfg.reach - 0.6);
			path.tick(mc); // el ejecutor orienta la cámara hacia el camino
			if (path.status() == PathExecutor.Status.FAILED) {
				// inaccesible: si somos atacados seguimos esperando cerca, si no abandonar
				path.stop();
				if (!defensive) finish();
			}
			return;
		}
		path.stop();
		input.reset();
		float err = InputController.lookAt(mc, target.aimPoint(), 40f);
		if (!prepareCombatMode(mc)) return;
		if (err > 12f) return;

		if (tick - lastCastTick >= cfg.skillCastIntervalTicks && castSkill(mc)) {
			lastCastTick = tick;
			learner.onHit(target, tick);
			return;
		}
		if (cfg.basicAttack && mc.player.getAttackStrengthScale(0.5f) >= 0.95f) {
			Entity under = Actions.crosshairEntity(mc);
			// hitbox seleccionable: sólo si está bajo la mira. Si no (ancla de ModelEngine), basta con apuntar al modelo.
			boolean ok = target.pickableHitbox() ? under == target.hitbox : under == null || scanner.byHitbox(under) == target;
			if (ok) {
				Actions.clickAttack(mc);
				learner.onHit(target, tick);
			}
		}
	}

	private boolean castSkill(Minecraft mc) {
		int[] slots = cfg.skillSlots;
		for (int i = 0; i < slots.length; i++) {
			int s = slots[(nextSkill + i) % slots.length];
			if (s < 0 || s > 8 || tick < slotReadyAt[s]) continue;
			if (!Actions.isUsableSkill(mc, s)) continue;
			Actions.selectSlot(mc, s);
			slotReadyAt[s] = tick + cfg.skillDefaultCooldownTicks;
			nextSkill = (nextSkill + i + 1) % slots.length;
			return true;
		}
		return false;
	}

	/**
	 * Equipa el arma y activa el modo combate con un único clic derecho.
	 * @return true cuando ya se puede pelear (modo activo y tiempo de espera del servidor cumplido)
	 */
	private boolean prepareCombatMode(Minecraft mc) {
		if (combatMode.isOn(mc)) return combatMode.settled(tick);
		int weapon = Items2.hotbarSlot(mc.player, ToolKind.SWORD.itemModelPrefix);
		if (weapon < 0) {
			status = "¡No hay arma (armes:*) en el hotbar!";
			return true; // pelear con lo que haya
		}
		if (mc.player.getInventory().getSelectedSlot() != weapon) {
			Actions.selectSlot(mc, weapon);
			return false;
		}
		combatMode.turnOn(mc, tick);
		return false;
	}

	/** ¿Está activo el modo combate? */
	public boolean inCombatMode(Minecraft mc) {
		return combatMode.isOn(mc);
	}

	/** Sale del modo combate (clic derecho otra vez), sólo si lo está. */
	public void exitCombatMode(Minecraft mc) {
		combatMode.turnOff(mc, tick);
	}

	/** El jugador ha cambiado de modo a mano: no suponer nada. */
	public void forgetCombatMode() {
		combatMode.forget();
	}

	private void finish() {
		phase = Phase.IDLE;
		target = null;
		status = "";
		path.stop();
		input.reset();
	}
}
