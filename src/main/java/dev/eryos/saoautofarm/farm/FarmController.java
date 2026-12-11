package dev.eryos.saoautofarm.farm;

import dev.eryos.saoautofarm.catalog.EntityKind;
import dev.eryos.saoautofarm.combat.CombatController;
import dev.eryos.saoautofarm.config.ModConfig;
import dev.eryos.saoautofarm.detect.EntityScanner;
import dev.eryos.saoautofarm.detect.TrackedEntity;
import dev.eryos.saoautofarm.farm.plan.Plan;
import dev.eryos.saoautofarm.farm.plan.PlanContext;
import dev.eryos.saoautofarm.farm.plan.ResourcePlan;
import dev.eryos.saoautofarm.farm.plan.SourcePriorities;
import dev.eryos.saoautofarm.path.PathExecutor;
import dev.eryos.saoautofarm.zones.Zone;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;

import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Máquina de estados del farmeo: VIAJAR al spot del plan -> FARMEAR: matar (módulo de combate) o recolectar
 * (recolector) lo que haya en el spot. En cuanto no queda nada se pasa al siguiente spot sin esperar; el camino a
 * ese siguiente spot se precalcula mientras se farmea. Al viajar, si ya se ve un objetivo del spot se empieza a
 * farmear sin ir antes al centro. El combate defensivo tiene prioridad y al terminar se continúa donde se dejó.
 */
public final class FarmController {
	public enum State {IDLE, TRAVEL, FARM, GOTO}

	private final ModConfig cfg;
	private final EntityScanner scanner;
	private final PathExecutor path;
	private final CombatController combat;
	private final Harvester harvester;

	private Plan plan;
	/** Puntuación de cada nivel de prioridad: mayor que cualquier distancia más la penalización de jefe. */
	private static final double PRIORITY_LEVEL_SCORE = 100_000;
	/** Penalización de los jefes: se eligen sólo si no hay otro objetivo de su misma prioridad. */
	private static final double BOSS_PENALTY_SCORE = 1000;
	private State state = State.IDLE;
	private String zoneId;
	private long tick, lastTargetTick;
	private static final double ARRIVE_RADIUS = 4;
	/** Segundos que se evita un mob cuya pelea se prevé perder. */
	private static final int AVOIDED_FIGHT_SECONDS = 30;
	/** Cada cuántos ticks se revisa el precálculo del camino al siguiente spot. */
	private static final int PREFETCH_INTERVAL_TICKS = 20;
	private TrackedEntity depletionCheck;
	private String depletionFingerprint;
	private long depletionCheckTick;
	private final Map<String, Long> blacklist = new HashMap<>();
	private final HarvestSpawnWatch harvestSpawns = new HarvestSpawnWatch();
	private Vec3 gotoTarget;
	private String status = "";

	public FarmController(ModConfig cfg, EntityScanner scanner, PathExecutor path, CombatController combat, Harvester harvester) {
		this.cfg = cfg;
		this.scanner = scanner;
		this.path = path;
		this.combat = combat;
		this.harvester = harvester;
	}

	public boolean active() {
		return state != State.IDLE;
	}

	public State state() {
		return state;
	}

	public Plan plan() {
		return plan;
	}

	public String zoneId() {
		return zoneId;
	}

	public String status() {
		return status;
	}

	public void start(Plan p, PlanContext ctx, Minecraft mc) {
		stop(mc);
		plan = p;
		if (p instanceof ResourcePlan rp) rp.captureBaseline(ctx);
		state = State.TRAVEL;
		zoneId = null;
		lastTargetTick = tick;
		say(mc, "Plan iniciado: " + p.describe());
	}

	/** Sólo desplazarse a un punto (sin farmear). */
	public void goTo(Vec3 target, Minecraft mc) {
		stop(mc);
		gotoTarget = target;
		state = State.GOTO;
		path.goTo(target, 2);
	}

	public void stop(Minecraft mc) {
		plan = null;
		state = State.IDLE;
		zoneId = null;
		status = "";
		harvester.cancel();
		path.stop();
		path.clearPrefetch();
	}

	public void tick(Minecraft mc, long gameTick, PlanContext ctx) {
		tick = gameTick;
		if (state == State.IDLE || mc.player == null) return;
		if (mc.player.isDeadOrDying()) { // pantalla de muerte: esperar a reaparecer y seguir con el plan
			harvester.cancel();
			path.stop();
			status = "Muerto, esperando a reaparecer";
			return;
		}
		if (combat.active()) {
			harvester.cancel();
			status = "";
			return; // el combate manda; al acabar seguimos con el mismo plan/zona
		}

		if (state == State.GOTO) {
			path.tick(mc);
			status = "Viajando a " + Math.round(gotoTarget.x) + ", " + Math.round(gotoTarget.z);
			if (path.status() == PathExecutor.Status.ARRIVED) {
				say(mc, "Destino alcanzado.");
				stop(mc);
			} else if (path.status() == PathExecutor.Status.FAILED) {
				say(mc, "No se encuentra camino al destino.");
				stop(mc);
			}
			return;
		}

		long now = System.currentTimeMillis();
		plan.tick(now, ctx);
		if (plan.isComplete(ctx)) {
			say(mc, "¡Plan completado! " + plan.progress(ctx));
			stop(mc);
			return;
		}
		String zid = plan.currentZoneId(ctx);
		if (zid == null || ctx.zone(zid) == null) {
			say(mc, plan instanceof ResourcePlan
					? "No hay zonas conocidas con datos de drops para los items pendientes en esta dimensión."
					: "La zona del plan no existe en esta dimensión.");
			stop(mc);
			return;
		}
		Zone zone = ctx.zone(zid);
		if (!zid.equals(zoneId)) {
			zoneId = zid;
			state = State.TRAVEL;
			harvester.cancel();
			path.stop();
		}

		learnDepletedLook(ctx);

		if (state == State.TRAVEL) {
			Vec3 me = mc.player.position();
			boolean targetInSight = pickTarget(mc, zone, plan.targetModels(ctx), ctx) != null;
			if (zone.distanceTo(me.x, me.z) <= ARRIVE_RADIUS || targetInSight) {
				state = State.FARM;
				lastTargetTick = tick;
				plan.onZoneStarted(now);
				path.stop();
			} else {
				path.goTo(spotPos(zone), ARRIVE_RADIUS);
				path.tick(mc);
				status = "Viajando a " + zone.name + " (" + Math.round(zone.distanceTo(me.x, me.z)) + " m)";
				if (path.status() == PathExecutor.Status.ARRIVED) {
					state = State.FARM;
					lastTargetTick = tick;
					plan.onZoneStarted(now);
				} else if (path.status() == PathExecutor.Status.FAILED) {
					say(mc, "No se puede llegar a " + zone.name + ", siguiente.");
					path.stop();
					plan.onZoneExhausted(now, ctx);
				}
			}
			return;
		}

		// FARM
		if (engageHarvestSpawn(mc)) return;
		if (harvester.target() != null) {
			TrackedEntity harvesting = harvester.target();
			harvestSpawns.recordHarvest(harvesting.pos.x, harvesting.box().minY, harvesting.pos.z, tick);
			Harvester.Result r = harvester.tick(mc, tick);
			status = harvester.status();
			if (r == Harvester.Result.RUNNING) return;
			if (r == Harvester.Result.HARVESTED && harvester.lastHarvested() != null) {
				TrackedEntity h = harvester.lastHarvested();
				blacklist.put(h.key, tick + 20L * cfg.resourceRespawnSeconds);
				depletionCheck = h;
				depletionFingerprint = harvester.startFingerprint();
				depletionCheckTick = tick + 30;
			} else if (r == Harvester.Result.FAILED) {
				// no se consiguió nada: no insistir con este objetivo durante un rato
				TrackedEntity f = harvester.lastTarget();
				if (f != null) blacklist.put(f.key, tick + 20L * 60);
			}
			lastTargetTick = tick;
		}

		prefetchNextSpot(mc, ctx);

		TrackedEntity t = pickTarget(mc, zone, plan.targetModels(ctx), ctx);
		if (t != null) {
			lastTargetTick = tick;
			if (t.entry.kind() == EntityKind.MOB) {
				if (!combat.wouldWin(mc, t)) {
					// pelea que se prevé perder (p.ej. varios mobs juntos): no empezarla
					combat.ignoreFor(t, AVOIDED_FIGHT_SECONDS);
					say(mc, "Se evita " + t.entry.name() + ": la pelea es demasiado arriesgada ahora.");
					return;
				}
				combat.engage(t, false);
			} else {
				harvester.start(t, tick);
			}
			return;
		}

		if (tick - lastTargetTick >= cfg.zoneExhaustedSeconds * 20L) {
			plan.onZoneExhausted(now, ctx);
			lastTargetTick = tick;
			String next = plan.currentZoneId(ctx);
			if (next != null && !next.equals(zoneId)) {
				status = "Spot agotado, siguiente";
				return; // el próximo tick cambia de spot y usa el camino precalculado
			}
		}
		// único spot disponible: quedarse en él hasta que reaparezcan objetivos
		status = "Esperando objetivos en " + zone.name + " " + plan.progress(ctx);
		returnToSpot(mc, zone);
	}

	/**
	 * Si al recolectar ha aparecido un mob invocado (p. ej. sapin_maudit al talar un abeto), se deja de recolectar y
	 * se le ataca. Tiene prioridad sobre el plan y no se evita aunque la estimación de pelea sea mala: el combate
	 * sigue huyendo si la vida baja de la reserva.
	 * @return true si se ha empezado a pelear con él
	 */
	private boolean engageHarvestSpawn(Minecraft mc) {
		if (cfg.harvestSpawnRadius <= 0) return false;
		long windowTicks = cfg.harvestSpawnWindowSeconds * 20L;
		harvestSpawns.forgetOlderThan(tick, windowTicks);
		Set<String> knownSpawnModels = new HashSet<>(Arrays.asList(cfg.harvestSpawnMobs));
		Vec3 me = mc.player.position();
		for (TrackedEntity mob : scanner.all()) {
			if (mob.isRealMob()) harvestSpawns.noteModelSeen(mob.model(), mob.firstSeenTick);
		}
		for (TrackedEntity mob : scanner.all()) {
			if (!mob.isRealMob() || !mob.alive() || combat.isIgnored(mob)) continue;
			boolean spawned = harvestSpawns.isHarvestSpawn(mob.model(), mob.pos.x, mob.box().minY, mob.pos.z,
					mob.firstSeenTick, mob.distanceTo(me), knownSpawnModels, cfg.harvestSpawnRadius, windowTicks);
			if (!spawned) continue;
			harvester.cancel();
			say(mc, mob.entry.name() + " ha aparecido al recolectar: lo mato antes de seguir.");
			combat.engage(mob, false);
			return true;
		}
		return false;
	}

	/** Mientras se farmea, calcula en segundo plano el camino al spot al que se irá después. */
	private void prefetchNextSpot(Minecraft mc, PlanContext ctx) {
		if (tick % PREFETCH_INTERVAL_TICKS != 0) return;
		String nextId = plan.peekNextZoneId(ctx);
		Zone next = nextId == null || nextId.equals(zoneId) ? null : ctx.zone(nextId);
		if (next != null) path.prefetch(mc, spotPos(next), ARRIVE_RADIUS);
	}

	/**
	 * Aprende el aspecto "agotado" del último recurso recolectado (1,5 s después, cuando el modelo ya cambió). Se
	 * hace aunque ya se esté viajando al siguiente spot.
	 */
	private void learnDepletedLook(PlanContext ctx) {
		if (depletionCheck == null || tick < depletionCheckTick) return;
		TrackedEntity t = depletionCheck;
		depletionCheck = null;
		if (t.alive() && !t.fingerprint.isEmpty() && !t.fingerprint.equals(depletionFingerprint)) {
			ctx.drops().markDepleted(t.model(), t.fingerprint);
			blacklist.remove(t.key); // ya lo reconoceremos por su aspecto cuando vuelva a crecer
		}
	}

	private static Vec3 spotPos(Zone zone) {
		return new Vec3(zone.x, zone.centerY, zone.z);
	}

	/** Sin objetivos: volver al punto del spot y esperar a que aparezcan. */
	private void returnToSpot(Minecraft mc, Zone zone) {
		Vec3 me = mc.player.position();
		if (zone.distanceTo(me.x, me.z) <= ARRIVE_RADIUS) {
			path.stop();
			return;
		}
		path.goTo(spotPos(zone), ARRIVE_RADIUS);
		path.tick(mc);
		if (path.status() != PathExecutor.Status.MOVING) path.stop();
	}

	private TrackedEntity pickTarget(Minecraft mc, Zone zone, Set<String> preferred, PlanContext ctx) {
		removeExpiredBlacklist();
		Vec3 me = mc.player.position();
		TrackedEntity best = null;
		double bestScore = Double.MAX_VALUE;
		for (TrackedEntity t : scanner.all()) {
			if (!t.farmable() || !t.alive() || blacklist.containsKey(t.key)) continue; // NPC o mob de decorado
			if (combat.isIgnored(t)) continue; // mob inalcanzable
			if (ctx.drops().isDepleted(t.model(), t.fingerprint)) continue; // árbol talado, mineral vacío...
			// un spot manual sin avistamientos acepta cualquier mob/recurso
			if (!zone.models.containsKey(t.model()) && !(zone.manual && zone.models.isEmpty())) continue;
			if (preferred != null && !preferred.isEmpty() && !preferred.contains(t.model())) continue;
			// recursos: los del spot (no se mueven). Mobs: también los de ese tipo que estén cerca del jugador, porque
			// se desplazan y reaparecen en otros sitios; el spot sólo indica dónde suelen estar.
			boolean inSpot = zone.distanceTo(t.pos.x, t.pos.z) <= zone.radius + cfg.farmRadius;
			boolean huntable = t.entry.kind() == EntityKind.MOB && t.distanceTo(me) <= cfg.mobHuntRadius;
			if (!inSpot && !huntable) continue;
			// la prioridad configurada manda: un objetivo de peor prioridad sólo si no queda ninguno de mejor
			int priority = plan == null ? SourcePriorities.DEFAULT : plan.targetPriority(ctx, t.model());
			double travelCost = TravelCostEstimate.estimate(me.x, me.y, me.z, t.pos.x, targetFeetY(t), t.pos.z,
					cfg.targetClimbWeight, cfg.targetDescentWeight);
			double score = priority * PRIORITY_LEVEL_SCORE + travelCost;
			if (t.entry.isBoss()) score += BOSS_PENALTY_SCORE; // los jefes sólo si no hay otra cosa de su prioridad
			if (score < bestScore) {
				bestScore = score;
				best = t;
			}
		}
		return best;
	}

	/**
	 * Altura de los pies del objetivo: la base de su caja (hitbox o huesos). {@code pos} es el ancla del modelo, que
	 * puede estar más de un bloque por encima y haría parecer que el mob está más alto.
	 */
	private static double targetFeetY(TrackedEntity target) {
		return target.box().minY;
	}

	private void removeExpiredBlacklist() {
		java.util.Iterator<Map.Entry<String, Long>> entries = blacklist.entrySet().iterator();
		while (entries.hasNext()) {
			if (entries.next().getValue() < tick) entries.remove();
		}
	}

	private static void say(Minecraft mc, String msg) {
		if (mc.player != null) mc.player.sendSystemMessage(Component.literal("§b[AutoFarm]§r " + msg));
	}
}
