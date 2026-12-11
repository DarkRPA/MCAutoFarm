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
import dev.eryos.saoautofarm.path.WorldGrid;
import dev.eryos.saoautofarm.util.Items2;
import dev.eryos.saoautofarm.debug.ServerFeedbackLog;
import dev.eryos.saoautofarm.util.Latency;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * Combate automático con las skills de la espada:
 * equipar arma -> clic derecho (modo combate) -> teclas del hotbar lanzan skills; ataque básico de relleno.
 * <ul>
 *   <li>Por debajo de {@link ModConfig#retreatHealthRatio} huye hasta perder el agro del mob (sin daño durante
 *   {@link ModConfig#aggroLossSeconds} y el mob lejos) y después espera a recuperar vida. La huida va hacia donde hay
 *   menos mobs, sin cruzarse con el más cercano, en tramos cortos recalculados cada segundo ({@link FleePlanner}).</li>
 *   <li>Si se muere, el combate se reinicia por completo al reaparecer.</li>
 *   <li>Si persigue a un mob durante {@link ModConfig#unreachableTargetSeconds} sin golpearlo ni acercarse, lo da
 *   por inalcanzable y lo ignora un rato.</li>
 * </ul>
 */
public final class CombatController {
	public enum Phase {IDLE, ENGAGE, RETREAT, RECOVER}

	/** Distancia al objetivo a la que se activa el modo combate (antes se camina sin él). */
	private static final double COMBAT_MODE_DISTANCE = 7;
	/** Acercarse al menos esto (bloques) al objetivo cuenta como progreso en la persecución. */
	private static final double CHASE_PROGRESS_STEP = 1.0;
	/** Si el mob que nos perseguía vuelve a estar tan cerca durante la recuperación, se ha recuperado el agro. */
	private static final double AGGRO_RETURN_DISTANCE = 8;
	/** Segundos sin ganar vida para considerar que la regeneración se ha parado. */
	private static final int REGEN_STALL_SECONDS = 15;
	/** Con la regeneración parada se continúa si la vida supera este múltiplo del umbral de huida. */
	private static final double STALLED_RESUME_FACTOR = 1.6;
	/** Cada cuántos ticks se estima la pelea en curso. */
	private static final int ASSESS_INTERVAL_TICKS = 10;
	/** Golpes recibidos en {@link #CORNERED_WINDOW_TICKS} huyendo para considerar que la huida no funciona. */
	private static final int CORNERED_HITS = 3;
	private static final int CORNERED_WINDOW_TICKS = 100;
	private static final int HEAL_ITEM_COOLDOWN_TICKS = 60;
	/** Error de puntería máximo (grados) para lanzar una skill. */
	private static final float SKILL_MAX_AIM_ERROR = 20f;
	/** Al acercarse a mano al objetivo, se salta si está más alto que esto respecto a los pies y algo frena. */
	private static final double STEP_TOWARDS_JUMP_RISE = 0.4;
	/** Pulsaciones de skill seguidas sin que el servidor devuelva el arma para dar el modo combate por perdido. */
	private static final int UNANSWERED_PRESSES_FOR_LOST_COMBAT_MODE = 2;
	/** Error de puntería máximo (grados) para el golpe básico contra un modelo sin hitbox seleccionable. */
	private static final float BASIC_ATTACK_MAX_AIM_ERROR = 12f;
	/** Cada cuántos ticks se recalcula el tramo de huida (rutas cortas que se actualizan a menudo). */
	private static final int FLEE_REPLAN_TICKS = 20;
	/** Radio en el que se tienen en cuenta los mobs al elegir hacia dónde huir. */
	private static final double FLEE_MOB_SCAN_RADIUS = 48;
	/** Al huir, el pathfinder encarece pasar a menos de esta distancia de un mob. */
	private static final double FLEE_AVOID_RADIUS = 8;

	private final ModConfig cfg;
	private final PathExecutor path;
	private final InputController input;
	private final EntityScanner scanner;
	private final DropLearner learner;
	private final CombatModeTracker combatMode = new CombatModeTracker();
	private final ThreatAssessor threats;

	private Phase phase = Phase.IDLE;
	private TrackedEntity target;
	/** Mob del que se huye (para saber si sigue persiguiendo). */
	private TrackedEntity threat;
	private Vec3 threatPos;
	private long lastDamageTick = -100000, lastSeenTargetTick, tick;
	private final SkillCaster skills;
	/** Recarga global del arma del servidor: limita golpes y skills. */
	private final WeaponCooldownGate weaponCooldown = new WeaponCooldownGate();
	/** Última acción con el arma (golpe o skill), para alternarlas. */
	private WeaponCooldownGate.Action lastWeaponAction = WeaponCooldownGate.Action.NONE;
	/** true si el último engage vino de un ataque recibido (defensa) y no del farmeo. */
	private boolean defensive;
	private String status = "";

	/** Persecución: último tick con golpe o acercamiento, y mejor distancia conseguida. */
	private long lastChaseProgressTick;
	private double bestChaseDistance;
	/** Mobs inalcanzables -> tick hasta el que se ignoran. */
	private final Map<String, Long> ignoredTargets = new HashMap<>();

	private long lastFleePlanTick;
	private Vec3 fleeDirection;
	private float lastHealth;
	private long lastHealthGainTick;
	private LocalPlayer knownPlayer;

	/** Tick del primer golpe al objetivo actual (para medir cuánto se tarda en matarlo). */
	private long targetFirstHitTick = -1;
	private final NoDamageDetector noDamage = new NoDamageDetector();
	private long lastTargetHitTick = -1000;
	private long lastAssessTick = -1000;
	private FightEstimator.Estimate lastEstimate;
	/** Ticks de los golpes recibidos recientemente (para saber si la huida no está funcionando). */
	private final ArrayDeque<Long> recentHitTicks = new ArrayDeque<>();
	private long lastHealItemTick = -1000;
	private int slotToRestore = -1;
	private long restoreSlotTick;

	public CombatController(ModConfig cfg, PathExecutor path, InputController input, EntityScanner scanner, DropLearner learner,
							ThreatAssessor threats) {
		this.cfg = cfg;
		this.path = path;
		this.input = input;
		this.scanner = scanner;
		this.learner = learner;
		this.threats = threats;
		this.skills = new SkillCaster(cfg, scanner.catalog(), weaponCooldown);
	}

	public SkillCaster skills() {
		return skills;
	}

	/**
	 * Recarga de item recibida del servidor. Sólo interesa la del arma ({@link ModConfig#weaponCooldownGroup}) con
	 * duración &gt; 0 (la de 0 ticks marca el final): fija cuándo se puede volver a actuar y, si la provocó una
	 * pulsación de skill, confirma que se lanzó.
	 * @param group Grupo de recarga
	 * @param durationTicks Duración en ticks
	 */
	public void onCooldownPacket(Minecraft mc, String group, int durationTicks) {
		if (durationTicks <= 0 || !group.equals(cfg.weaponCooldownGroup)) return;
		WeaponCooldownGate.Action cause = weaponCooldown.onCooldownStarted(tick, durationTicks, Latency.roundTripTicks(mc));
		if (cause == WeaponCooldownGate.Action.SKILL) skills.onCastConfirmedByServer(mc, tick);
	}

	/** El servidor ha fijado el slot seleccionado (tras pulsar una tecla de skill devuelve el arma). */
	public void onServerSelectedSlot(int slot) {
		skills.onServerSelectedSlot(slot);
	}

	public ThreatAssessor threats() {
		return threats;
	}

	/** Última estimación de la pelea en curso (null si no se está peleando). */
	public FightEstimator.Estimate lastEstimate() {
		return lastEstimate;
	}

	/**
	 * ¿Se puede pelear con este mob (teniendo en cuenta los que hay alrededor) sin bajar de la vida de reserva?
	 * Se usa antes de empezar una pelea para no meterse en peleas perdidas.
	 */
	public boolean wouldWin(Minecraft mc, TrackedEntity candidate) {
		if (!cfg.preventiveRetreat || mc.player == null) return true;
		FightEstimator.Estimate estimate = threats.assess(mc, scanner, candidate, 0, cfg.retreatHealthRatio, cfg.fightSafetyFactor, tick);
		return !estimate.shouldFlee();
	}

	/** Ignorar un mob durante un tiempo (p.ej. pelea que no se puede ganar). */
	public void ignoreFor(TrackedEntity mob, int seconds) {
		ignoredTargets.put(mob.key, tick + seconds * 20L);
	}

	public boolean active() {
		return phase != Phase.IDLE;
	}

	public Phase phase() {
		return phase;
	}

	public String describeNoDamage() {
		return noDamage.describe();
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

	/** ¿Se debe ignorar este mob (marcado como inalcanzable hace poco)? */
	public boolean isIgnored(TrackedEntity t) {
		Long until = ignoredTargets.get(t.key);
		return until != null && until > tick;
	}

	/** Atacar un objetivo concreto (farmeo de mobs). */
	public void engage(TrackedEntity t, boolean defensive) {
		if (t == null || isIgnored(t)) return;
		if (phase == Phase.RETREAT || phase == Phase.RECOVER) return;
		if (t != target) {
			startChase();
			targetFirstHitTick = -1;
		}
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
		recentHitTicks.addLast(tick);
		TrackedEntity attacker = findAttacker(mc, cause);
		threats.onHitReceived(attacker, mc.player.position(), tick);
		if (attacker != null) {
			threat = attacker;
			threatPos = attacker.pos;
		} else if (cause != null) {
			threatPos = cause.position();
		}
		float hp = Actions.healthRatio(mc);

		switch (phase) {
			case IDLE -> {
				if (attacker != null) engage(attacker, true);
			}
			case ENGAGE -> {
				// si nos pega otro mob mientras peleamos con un objetivo lejano, cambiar al agresor
				if (attacker != null && target != null && attacker != target && target.distanceTo(mc.player.position()) > cfg.reach + 2) {
					target = attacker;
					startChase();
				}
			}
			case RECOVER -> startRetreat(mc); // la vida es lo primero: seguir huyendo
			default -> {
			}
		}
	}

	public void stop(Minecraft mc) {
		phase = Phase.IDLE;
		target = null;
		threat = null;
		path.stop();
		path.setAvoidPoints(List.of(), 0);
		input.reset();
	}

	public void tick(Minecraft mc, long gameTick) {
		tick = gameTick;
		if (mc.player == null) return;
		if (handleDeathOrRespawn(mc)) return;
		removeExpiredIgnores();
		threats.tick(mc, scanner, tick);
		skills.tick(mc, tick);
		detectLostCombatMode(mc);
		restoreSlotAfterHealing(mc);
		trimRecentHits();
		if (phase == Phase.IDLE) {
			lastEstimate = null;
			return;
		}
		float hp = Actions.healthRatio(mc);
		trackRegeneration(mc);

		if (phase == Phase.ENGAGE && hp < cfg.retreatHealthRatio) {
			say(mc, "Vida por debajo del " + Math.round(cfg.retreatHealthRatio * 100) + "%: huyendo.");
			startRetreat(mc);
		}

		switch (phase) {
			case ENGAGE -> tickEngage(mc, hp);
			case RETREAT -> tickRetreat(mc, hp);
			case RECOVER -> tickRecover(mc, hp);
			default -> {
			}
		}
	}

	// ------------------------------------------------------------------ muerte

	/**
	 * Al morir (o reaparecer, que crea un jugador nuevo) se olvida todo el combate: si no, se quedaba en modo huida
	 * o recuperación para siempre.
	 * @return true si el jugador está muerto y no hay que hacer nada más este tick
	 */
	private boolean handleDeathOrRespawn(Minecraft mc) {
		boolean respawned = knownPlayer != null && knownPlayer != mc.player;
		knownPlayer = mc.player;
		if (mc.player.isDeadOrDying() || respawned) {
			if (phase != Phase.IDLE) say(mc, "Muerte detectada: combate reiniciado.");
			stop(mc);
			combatMode.forget(); // al reaparecer no se está en modo combate
			lastDamageTick = -100000;
			return mc.player.isDeadOrDying();
		}
		return false;
	}

	// ------------------------------------------------------------------ pelea

	private void tickEngage(Minecraft mc, float hp) {
		if (target != null && !target.alive() && targetFirstHitTick >= 0 && tick - lastTargetHitTick < 100) {
			threats.recordKill(target, tick - targetFirstHitTick); // aprender cuánto se tarda en matarlo
			targetFirstHitTick = -1;
		}
		if (target == null || !target.alive()) {
			// ¿alguien más nos sigue atacando?
			TrackedEntity other = (tick - lastDamageTick < 40) ? scanner.nearest(mc.player.position(), EntityKind.MOB, 6) : null;
			if (other != null && !isIgnored(other)) {
				target = other;
				targetFirstHitTick = -1; // el tiempo para matarlo empieza en su primer golpe, no en el del anterior
				startChase();
			} else {
				finish();
				return;
			}
		}
		if (abandonTargetWithoutDamage(mc)) return;
		Vec3 me = mc.player.position();
		double dist = target.distanceTo(me);
		if (dist < 24) lastSeenTargetTick = tick;
		if (defensive && tick - lastDamageTick > cfg.threatTimeoutSeconds * 20L && tick - lastSeenTargetTick > 60) {
			finish();
			return;
		}
		if (chaseHasStalled(mc, dist)) return;
		if (preventiveRetreatNeeded(mc)) return;
		status = "Combate: " + target.entry.name() + (target.health() >= 0 ? " " + Math.round(target.health() * 100) + "%" : "")
				+ " | vida " + Math.round(hp * 100) + "%" + riskText(mc);

		if (target.reachDistance(mc.player.getEyePosition()) > cfg.reach) {
			// acercarse andando; el modo combate se activa ya cerca (con el arma en la mano)
			if (dist < COMBAT_MODE_DISTANCE) prepareCombatMode(mc);
			path.goTo(target.pos, cfg.reach - 0.6, PathExecutor.ENTITY_MAX_LEVEL_DIFFERENCE);
			path.tick(mc); // el ejecutor orienta la cámara hacia el camino
			if (path.status() == PathExecutor.Status.ARRIVED) stepTowardsTarget(mc);
			if (path.status() == PathExecutor.Status.FAILED) {
				path.stop();
				giveUpTarget(mc, "no hay camino");
			}
			return;
		}
		path.stop();
		input.reset();
		float err = InputController.lookAt(mc, target.aimPoint(), 40f);
		if (!prepareCombatMode(mc)) return;

		// golpe básico en cuanto acaba la recarga del arma del servidor (si el servidor no la usa, en el tick de carga
		// vanilla óptima) y el objetivo está bajo la mira, sin esperar a centrarlo
		boolean basicAttackPossible = cfg.basicAttack && basicAttackReady(mc) && aimedAtTarget(mc, err);
		// skills y golpes se alternan: antes la skill iba siempre primero y, con varias teclas listas a la vez,
		// ocupaba todos los huecos de la recarga del arma y no había ningún golpe básico (dump 11-12 13:04)
		boolean skillTurn = !basicAttackPossible || lastWeaponAction != WeaponCooldownGate.Action.SKILL;
		// las skills se lanzan hacia donde se mira: basta con estar encarado al objetivo
		if (skillTurn && err <= SKILL_MAX_AIM_ERROR && skills.tryCast(mc, tick)) {
			lastWeaponAction = WeaponCooldownGate.Action.SKILL;
			registerHit();
			return;
		}
		if (basicAttackPossible) basicAttack(mc);
	}

	/** Golpe básico: click de ataque y registro en la puerta de la recarga del arma. */
	private void basicAttack(Minecraft mc) {
		Actions.clickAttack(mc);
		weaponCooldown.onAction(WeaponCooldownGate.Action.BASIC_ATTACK, tick, Latency.roundTripTicks(mc));
		lastWeaponAction = WeaponCooldownGate.Action.BASIC_ATTACK;
		ServerFeedbackLog.add("golpe", "ataque básico");
		registerHit();
	}

	/**
	 * El camino da el destino por alcanzado pero el objetivo sigue fuera de alcance (p.ej. un poco más alto o justo
	 * detrás de un escalón): en vez de quedarse quieto pidiendo el mismo destino cada tick, se camina directo hacia él
	 * mirándolo, saltando si algo lo impide y el objetivo está por encima.
	 */
	private void stepTowardsTarget(Minecraft mc) {
		InputController.lookAt(mc, target.aimPoint(), 40f);
		input.forward = true;
		input.jump = mc.player.horizontalCollision && target.box().minY > mc.player.getY() + STEP_TOWARDS_JUMP_RISE;
	}

	/**
	 * ¿Toca golpear? SAOWorld limita los golpes con su propia recarga del arma (0,33 s con la espada larga, mucho menos
	 * que la carga vanilla): si el servidor la envía se usa ésa; si no, la carga vanilla óptima.
	 */
	private boolean basicAttackReady(Minecraft mc) {
		if (weaponCooldown.serverCooldownSeen()) return weaponCooldown.ready(tick);
		return AttackTiming.ready(mc.player);
	}

	/**
	 * ¿Un golpe básico ahora daría al objetivo? Con hitbox seleccionable, si está bajo la mira. Si no (ancla de
	 * ModelEngine), apuntando al modelo con poco error y sin otra entidad delante.
	 */
	private boolean aimedAtTarget(Minecraft mc, float aimError) {
		Entity under = Actions.crosshairEntity(mc);
		if (target.pickableHitbox()) return under == target.hitbox;
		return aimError <= BASIC_ATTACK_MAX_AIM_ERROR && (under == null || scanner.byHitbox(under) == target);
	}

	/**
	 * Si el objetivo no muestra daño tras varios ataques es un NPC o un mob de decorado: se marca como decorado y se
	 * busca otro objetivo.
	 * @return true si se ha abandonado el objetivo
	 */
	private boolean abandonTargetWithoutDamage(Minecraft mc) {
		noDamage.observe(target.key, target.health(), target.tintSignature());
		if (isKnownHarvestSpawn(target)) return false; // mob real conocido: su animación de aparición no es inmortalidad
		if (!noDamage.shouldGiveUp(cfg.attacksWithoutDamageLimit, tick)) return false;
		ServerFeedbackLog.add("decorado", target.model() + " no recibe daño tras " + cfg.attacksWithoutDamageLimit
				+ " ataques: se trata como NPC/decorado");
		say(mc, target.entry.name() + " no recibe daño: parece un NPC o decorado, lo dejo.");
		scanner.markDecorative(target);
		targetFirstHitTick = -1;
		noDamage.reset();
		finish();
		return true;
	}

	private boolean isKnownHarvestSpawn(TrackedEntity mob) {
		for (String model : cfg.harvestSpawnMobs) {
			if (model.equals(mob.model())) return true;
		}
		return false;
	}

	private void registerHit() {
		noDamage.onAttack(tick, tick - target.firstSeenTick, cfg.spawnGraceSeconds * 20L);
		learner.onHit(target, tick);
		lastChaseProgressTick = tick;
		lastTargetHitTick = tick;
		if (targetFirstHitTick < 0) targetFirstHitTick = tick;
	}

	/**
	 * Cada medio segundo se estima la pelea (objetivo + mobs en rango, que nos han golpeado o que se acercan). Si la
	 * vida prevista al acabar queda por debajo de la reserva, se huye ya, aunque la vida aún sea alta.
	 * @return true si se ha empezado a huir
	 */
	private boolean preventiveRetreatNeeded(Minecraft mc) {
		if (tick - lastAssessTick < ASSESS_INTERVAL_TICKS) return false;
		lastAssessTick = tick;
		double engaged = targetFirstHitTick < 0 ? 0 : tick - targetFirstHitTick;
		lastEstimate = threats.assess(mc, scanner, target, engaged, cfg.retreatHealthRatio, cfg.fightSafetyFactor, tick);
		if (!cfg.preventiveRetreat || !lastEstimate.shouldFlee()) return false;
		say(mc, String.format(java.util.Locale.ROOT, "Huida preventiva: %d mob(s), daño previsto %.0f con %.0f de vida.",
				lastEstimate.threats(), lastEstimate.expectedDamage(), mc.player.getHealth()));
		startRetreat(mc);
		return true;
	}

	private String riskText(Minecraft mc) {
		if (lastEstimate == null) return "";
		double predicted = Math.max(0, lastEstimate.predictedHealth()) / Math.max(1, mc.player.getMaxHealth());
		return " | prevista " + Math.round(predicted * 100) + "%";
	}

	private void startChase() {
		lastChaseProgressTick = tick;
		bestChaseDistance = Double.MAX_VALUE;
	}

	/**
	 * Mob inalcanzable (aparecido en un sitio imposible): si en {@link ModConfig#unreachableTargetSeconds} no se le ha
	 * golpeado ni el jugador se ha acercado, se cambia de objetivo.
	 * @return true si se ha abandonado el objetivo
	 */
	private boolean chaseHasStalled(Minecraft mc, double distance) {
		if (distance < bestChaseDistance - CHASE_PROGRESS_STEP) {
			bestChaseDistance = distance;
			lastChaseProgressTick = tick;
		}
		if (tick - lastChaseProgressTick < cfg.unreachableTargetSeconds * 20L) return false;
		giveUpTarget(mc, "sin golpes ni avance en " + cfg.unreachableTargetSeconds + " s");
		return true;
	}

	private void giveUpTarget(Minecraft mc, String reason) {
		if (target != null) {
			ignoredTargets.put(target.key, tick + cfg.unreachableIgnoreSeconds * 20L);
			say(mc, target.entry.name() + " inalcanzable (" + reason + "), cambio de objetivo.");
		}
		finish();
	}

	// ------------------------------------------------------------------ huida y recuperación

	private void startRetreat(Minecraft mc) {
		phase = Phase.RETREAT;
		target = null;
		fleeDirection = null;
		planFlee(mc, true);
	}

	/**
	 * Planifica el siguiente tramo corto de huida hacia la zona con menos mobs, sin cruzarse con el más cercano.
	 * El pathfinder además rodea a todos los mobs cercanos.
	 * @param restart true para empezar un camino nuevo; false para cambiar de destino sin dejar de correr
	 */
	private void planFlee(Minecraft mc, boolean restart) {
		lastFleePlanTick = tick;
		Vec3 me = mc.player.position();
		List<Vec3> mobs = nearbyMobPositions(me);
		path.setAvoidPoints(mobs, FLEE_AVOID_RADIUS);
		int feetY = (int) Math.floor(me.y + 0.5);
		Vec3 destination = FleePlanner.choose(new WorldGrid(mc.level), me, feetY, mobs, currentThreatPos(null),
				fleeDirection, cfg.fleeHopDistance);
		if (destination == null) {
			// sin suelo alrededor (caso raro): alejarse en línea recta del agresor
			Vec3 from = currentThreatPos(me);
			Vec3 away = new Vec3(me.x - from.x, 0, me.z - from.z);
			if (away.lengthSqr() < 0.01) away = new Vec3(-mc.player.getLookAngle().x, 0, -mc.player.getLookAngle().z);
			destination = me.add(away.normalize().scale(cfg.fleeHopDistance));
		}
		Vec3 direction = new Vec3(destination.x - me.x, 0, destination.z - me.z);
		if (direction.lengthSqr() > 1e-6) fleeDirection = direction.normalize();
		if (restart) path.goTo(destination, 2);
		else path.retarget(destination, 2);
	}

	private List<Vec3> nearbyMobPositions(Vec3 me) {
		List<Vec3> positions = new ArrayList<>();
		for (TrackedEntity t : scanner.all()) {
			if (t.isRealMob() && t.alive() && t.distanceTo(me) <= FLEE_MOB_SCAN_RADIUS) positions.add(t.pos);
		}
		return positions;
	}

	private Vec3 currentThreatPos(Vec3 fallback) {
		if (threat != null && threat.alive()) return threat.pos;
		return threatPos != null ? threatPos : fallback;
	}

	/**
	 * Huir hasta perder el agro: sin recibir daño durante {@link ModConfig#aggroLossSeconds} y con el mob lejos (o
	 * desaparecido). La ruta es una sucesión de tramos cortos que se recalculan cada segundo con la posición actual
	 * de los mobs.
	 */
	private void tickRetreat(Minecraft mc, float hp) {
		exitCombatMode(mc);
		useHealingItemIfNeeded(mc, hp);
		double threatDistance = threatDistance(mc);
		int approaching = threats.approachingAggressors(scanner, mc.player.position(), cfg.safeZoneRadius, tick).size();
		// zona segura: sin daño reciente, el agresor lejos y ningún mob con agro acercándose
		boolean aggroLost = tick - lastDamageTick > cfg.aggroLossSeconds * 20L && threatDistance > cfg.aggroSafeDistance
				&& approaching == 0;
		status = "Huyendo (" + Math.round(hp * 100) + "%)" + (threatDistance < 1000 ? " mob a " + Math.round(threatDistance) + " m" : "")
				+ (approaching > 0 ? ", " + approaching + " acercándose" : "");
		if (fleeingIsFailing(mc)) return;
		if (aggroLost) {
			path.stop();
			path.setAvoidPoints(List.of(), 0);
			phase = Phase.RECOVER;
			lastHealthGainTick = tick;
			return;
		}
		path.tick(mc);
		PathExecutor.Status moveStatus = path.status();
		if (moveStatus == PathExecutor.Status.ARRIVED || moveStatus == PathExecutor.Status.FAILED || moveStatus == PathExecutor.Status.IDLE) {
			planFlee(mc, true);
		} else if (tick - lastFleePlanTick >= FLEE_REPLAN_TICKS) {
			planFlee(mc, false);
		}
	}

	private void tickRecover(Minecraft mc, float hp) {
		input.reset();
		exitCombatMode(mc);
		useHealingItemIfNeeded(mc, hp);
		status = "Recuperando vida " + Math.round(hp * 100) + "%";
		// la zona deja de ser segura si algún mob con agro viene hacia nosotros o el agresor vuelve
		boolean threatBack = threatDistance(mc) < AGGRO_RETURN_DISTANCE;
		boolean mobApproaching = !threats.approachingAggressors(scanner, mc.player.position(), cfg.safeZoneRadius, tick).isEmpty();
		if (threatBack || mobApproaching) {
			startRetreat(mc);
			return;
		}
		boolean healed = hp >= cfg.resumeHealthRatio - 1e-3;
		// en algunos servidores la vida no se regenera sola: no esperar eternamente
		boolean regenStalled = tick - lastHealthGainTick > REGEN_STALL_SECONDS * 20L
				&& hp >= Math.min(0.95, cfg.retreatHealthRatio * STALLED_RESUME_FACTOR);
		if (healed || regenStalled) {
			status = "";
			phase = Phase.IDLE;
			target = null;
			threat = null;
		}
	}

	/**
	 * Si huyendo nos siguen golpeando a menudo (el mob es más rápido), huir no sirve: si la estimación dice que se
	 * gana la pelea contra el agresor, se planta cara; si no, se sigue huyendo.
	 * @return true si se ha pasado a pelear
	 */
	private boolean fleeingIsFailing(Minecraft mc) {
		if (recentHitTicks.size() < CORNERED_HITS || threat == null || !threat.alive()) return false;
		FightEstimator.Estimate estimate = threats.assess(mc, scanner, threat, 0, 0.05, 1.0, tick);
		if (estimate.shouldFlee()) return false;
		say(mc, "No se puede escapar de " + threat.entry.name() + ": se pelea.");
		path.setAvoidPoints(List.of(), 0);
		phase = Phase.IDLE;
		recentHitTicks.clear();
		engage(threat, true);
		return true;
	}

	private void trimRecentHits() {
		while (!recentHitTicks.isEmpty() && tick - recentHitTicks.peekFirst() > CORNERED_WINDOW_TICKS) recentHitTicks.removeFirst();
	}

	/**
	 * Con poca vida, huyendo o recuperándose, se usa un objeto de curación del hotbar (cristal curativo). Fuera del
	 * modo combate, porque en él las teclas del hotbar lanzan skills.
	 */
	private void useHealingItemIfNeeded(Minecraft mc, float hp) {
		if (!cfg.useHealingItems || hp >= cfg.healItemHealthRatio || tick - lastHealItemTick < HEAL_ITEM_COOLDOWN_TICKS) return;
		if (combatMode.isOn(mc) || !combatMode.settled(tick) || slotToRestore >= 0) return;
		int slot = -1;
		for (String prefix : cfg.healItemPrefixes) {
			slot = Items2.hotbarSlot(mc.player, prefix);
			if (slot >= 0) break;
		}
		if (slot < 0) return;
		slotToRestore = mc.player.getInventory().getSelectedSlot();
		restoreSlotTick = tick + 5;
		Actions.selectSlot(mc, slot);
		Actions.useItem(mc);
		lastHealItemTick = tick;
		say(mc, "Usando objeto de curación (vida " + Math.round(hp * 100) + "%).");
	}

	private void restoreSlotAfterHealing(Minecraft mc) {
		if (slotToRestore < 0 || tick < restoreSlotTick) return;
		Actions.selectSlot(mc, slotToRestore);
		slotToRestore = -1;
	}

	private double threatDistance(Minecraft mc) {
		if (threat == null || !threat.alive()) return Double.MAX_VALUE;
		return threat.distanceTo(mc.player.position());
	}

	private void trackRegeneration(Minecraft mc) {
		float health = mc.player.getHealth();
		if (health > lastHealth + 0.01f) lastHealthGainTick = tick;
		lastHealth = health;
	}

	private TrackedEntity findAttacker(Minecraft mc, Entity cause) {
		TrackedEntity t = scanner.byHitbox(cause);
		if (t == null && cause != null && cause != mc.player) t = scanner.nearest(cause.position(), EntityKind.MOB, 4);
		if (t == null) t = scanner.nearest(mc.player.position(), EntityKind.MOB, 8);
		return t;
	}

	private void removeExpiredIgnores() {
		Iterator<Map.Entry<String, Long>> entries = ignoredTargets.entrySet().iterator();
		while (entries.hasNext()) {
			if (entries.next().getValue() <= tick) entries.remove();
		}
	}

	// ------------------------------------------------------------------ modo combate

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

	/**
	 * En modo combate el servidor devuelve la espada tras cada pulsación de skill. Si deja de hacerlo varias veces
	 * seguidas, el servidor ha salido del modo combate por su cuenta (el bot lo seguía dando por activo y pulsaba
	 * skills que sólo cambiaban de item: dump 11-12 13:26). Se olvida lo supuesto para volver a activarlo.
	 */
	private void detectLostCombatMode(Minecraft mc) {
		if (skills.consecutiveUnansweredPresses() < UNANSWERED_PRESSES_FOR_LOST_COMBAT_MODE) return;
		skills.clearUnansweredPresses();
		if (!combatMode.isOn(mc)) return;
		combatMode.forget();
		ServerFeedbackLog.add("modoCombate", "el servidor no devuelve el arma: modo combate perdido, se reactiva");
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

	private static void say(Minecraft mc, String msg) {
		if (mc.player != null) mc.player.sendSystemMessage(net.minecraft.network.chat.Component.literal("§b[AutoFarm]§r " + msg));
	}
}
