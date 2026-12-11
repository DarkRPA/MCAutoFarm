package dev.eryos.saoautofarm.combat;

import dev.eryos.saoautofarm.catalog.EntityKind;
import dev.eryos.saoautofarm.config.ModConfig;
import dev.eryos.saoautofarm.detect.EntityScanner;
import dev.eryos.saoautofarm.detect.TrackedEntity;
import net.minecraft.client.Minecraft;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * Observa a los mobs cercanos para aprender sus perfiles ({@link MobProfile}) y evaluar el peligro:
 * <ul>
 *   <li>velocidad de movimiento y si se están acercando al jugador;</li>
 *   <li>daño por golpe (la bajada de vida que sigue a un evento de daño), alcance y cadencia de ataque;</li>
 *   <li>tiempo que tarda el jugador en matar a cada tipo de mob.</li>
 * </ul>
 */
public final class ThreatAssessor {
	/** Radio en el que un mob puede formar parte de la pelea. */
	private static final double RELEVANT_RADIUS = 24;
	/** Cada cuántos ticks se mide si un mob persigue al jugador ({@link PursuitDetector}). */
	private static final int APPROACH_SAMPLE_TICKS = 10;
	/** Si no se ha vuelto a medir en este tiempo, el dato de acercamiento ya no vale. */
	private static final int APPROACH_STALE_TICKS = 40;
	/** La bajada de vida se atribuye al último agresor si llega a lo sumo estos ticks después del evento de daño. */
	private static final int DAMAGE_ATTRIBUTION_TICKS = 10;
	/** Dos golpes del mismo mob separados por más que esto no cuentan como cadencia. */
	private static final int MAX_ATTACK_INTERVAL_TICKS = 120;
	/** Un mob que nos ha golpeado (tiene nuestro agro) cuenta como amenaza durante este tiempo desde su último golpe. */
	private static final int AGGRO_MEMORY_TICKS = 20 * 30;

	private final MobKnowledge knowledge;
	private final Map<TrackedEntity, Motion> motions = new HashMap<>();

	private TrackedEntity pendingAttacker;
	private double pendingAttackerDistance;
	private long pendingDamageTick;
	private float lastHealth = -1;

	/** Seguimiento del movimiento de un mob concreto. */
	private static final class Motion {
		Vec3 lastPos;
		long lastPosTick;
		final PursuitDetector pursuit = new PursuitDetector();
		long lastPursuitSampleTick = -100000;
		long lastHitTick = -100000;
	}

	private final ModConfig cfg;

	/**
	 * @param knowledge Perfiles aprendidos de los mobs
	 * @param cfg Configuración (umbrales de persecución, leídos en cada medida para que los cambios se apliquen ya)
	 */
	public ThreatAssessor(MobKnowledge knowledge, ModConfig cfg) {
		this.knowledge = knowledge;
		this.cfg = cfg;
	}

	private PursuitDetector.Settings pursuitSettings() {
		return new PursuitDetector.Settings(cfg.pursuitMinSpeed, cfg.pursuitMinAlignment, cfg.pursuitRequiredSamples);
	}

	public MobKnowledge knowledge() {
		return knowledge;
	}

	// ------------------------------------------------------------------ observación

	public void tick(Minecraft mc, EntityScanner scanner, long tick) {
		Vec3 me = mc.player.position();
		for (TrackedEntity mob : scanner.all()) {
			if (mob.entry.kind() != EntityKind.MOB || !mob.alive() || mob.distanceTo(me) > RELEVANT_RADIUS + 16) continue;
			Motion motion = motions.get(mob);
			if (motion == null) {
				motion = new Motion();
				motions.put(mob, motion);
			}
			observeMovement(mob, motion, me, tick);
		}
		removeGoneMobs();
		attributeDamage(mc, tick);
	}

	private void observeMovement(TrackedEntity mob, Motion motion, Vec3 me, long tick) {
		if (motion.lastPos == null || !motion.lastPos.equals(mob.pos)) {
			if (motion.lastPos != null) {
				long elapsed = tick - motion.lastPosTick;
				double speed = horizontalDistance(motion.lastPos, mob.pos) / Math.max(1, elapsed);
				if (elapsed <= 40 && speed > 0.02 && speed < 1.5) {
					knowledge.profile(mob.model()).recordSpeed(speed);
					knowledge.markDirty();
				}
			}
			motion.lastPos = mob.pos;
			motion.lastPosTick = tick;
		}
		if (tick - motion.lastPursuitSampleTick >= APPROACH_SAMPLE_TICKS) {
			motion.pursuit.sample(mob.pos.x, mob.pos.z, me.x, me.z, tick, pursuitSettings());
			motion.lastPursuitSampleTick = tick;
		}
	}

	private void removeGoneMobs() {
		Iterator<Map.Entry<TrackedEntity, Motion>> entries = motions.entrySet().iterator();
		while (entries.hasNext()) {
			if (!entries.next().getKey().alive()) entries.remove();
		}
	}

	/** La vida baja poco después de un evento de daño: ese es el daño del golpe del agresor. */
	private void attributeDamage(Minecraft mc, long tick) {
		float health = mc.player.getHealth();
		if (lastHealth >= 0 && health < lastHealth - 0.01f && pendingAttacker != null
				&& tick - pendingDamageTick <= DAMAGE_ATTRIBUTION_TICKS) {
			knowledge.profile(pendingAttacker.model()).recordHit(lastHealth - health, pendingAttackerDistance);
			knowledge.markDirty();
			pendingAttacker = null;
		}
		lastHealth = health;
	}

	/** Evento de daño recibido de un mob identificado. */
	public void onHitReceived(TrackedEntity attacker, Vec3 playerPos, long tick) {
		if (attacker == null) return;
		pendingAttacker = attacker;
		pendingAttackerDistance = attacker.distanceTo(playerPos);
		pendingDamageTick = tick;
		Motion motion = motions.get(attacker);
		if (motion == null) {
			motion = new Motion();
			motions.put(attacker, motion);
		}
		long interval = tick - motion.lastHitTick;
		if (interval > 3 && interval <= MAX_ATTACK_INTERVAL_TICKS) {
			knowledge.profile(attacker.model()).recordAttackInterval(interval);
			knowledge.markDirty();
		}
		motion.lastHitTick = tick;
	}

	public void recordKill(TrackedEntity mob, long ticksToKill) {
		if (ticksToKill <= 0) return;
		knowledge.profile(mob.model()).recordKill(ticksToKill);
		knowledge.markDirty();
	}

	// ------------------------------------------------------------------ consultas

	/**
	 * ¿El mob persigue al jugador? Moverse hacia él un momento (p.ej. siguiendo su ruta de patrulla) no basta: tiene
	 * que dirigirse hacia él en varias medidas seguidas ({@link PursuitDetector}).
	 */
	public boolean isApproaching(TrackedEntity mob, long tick) {
		Motion motion = motions.get(mob);
		return motion != null && motion.pursuit.isPursuing(tick, APPROACH_STALE_TICKS, pursuitSettings());
	}

	/** ¿El mob nos ha golpeado al menos una vez (en los últimos {@link #AGGRO_MEMORY_TICKS})? Es decir, ¿tiene agro? */
	public boolean hasAggro(TrackedEntity mob, long tick) {
		Motion motion = motions.get(mob);
		return motion != null && tick - motion.lastHitTick <= AGGRO_MEMORY_TICKS;
	}

	/**
	 * Mobs con agro (nos han golpeado al menos una vez) dentro del radio que se están acercando al jugador. Los que
	 * sólo deambulan cerca no cuentan.
	 */
	public List<TrackedEntity> approachingAggressors(EntityScanner scanner, Vec3 me, double radius, long tick) {
		List<TrackedEntity> result = new ArrayList<>();
		for (TrackedEntity mob : scanner.all()) {
			if (mob.entry.kind() != EntityKind.MOB || !mob.alive() || mob.distanceTo(me) > radius) continue;
			if (hasAggro(mob, tick) && isApproaching(mob, tick)) result.add(mob);
		}
		return result;
	}

	/**
	 * Estima la pelea contra el objetivo y los mobs que ya nos han golpeado al menos una vez (los que tienen agro).
	 * Los mobs que sólo están cerca o se mueven hacia nosotros sin habernos atacado no cuentan: muchos no son
	 * agresivos y contarlos impedía pelear en zonas con varios mobs.
	 * @param target Objetivo con el que se pelea o se va a pelear (puede ser null)
	 * @param engagedTicks Ticks que se lleva peleando con el objetivo
	 */
	public FightEstimator.Estimate assess(Minecraft mc, EntityScanner scanner, TrackedEntity target, double engagedTicks,
										  double reserveRatio, double safetyFactor, long tick) {
		Vec3 me = mc.player.position();
		List<FightEstimator.Threat> threats = new ArrayList<>();
		for (TrackedEntity mob : scanner.all()) {
			if (mob.entry.kind() != EntityKind.MOB || !mob.alive()) continue;
			double distance = mob.distanceTo(me);
			if (distance > RELEVANT_RADIUS && mob != target) continue;
			if (mob != target && !hasAggro(mob, tick)) continue;
			MobProfile profile = knowledge.profileForEstimate(mob.model());
			threats.add(new FightEstimator.Threat(mob.model(), profile, distance, mob == target, mob == target ? engagedTicks : 0));
		}
		return FightEstimator.estimate(threats, mc.player.getHealth(), mc.player.getMaxHealth(), reserveRatio, safetyFactor);
	}

	private static double horizontalDistance(Vec3 a, Vec3 b) {
		return Math.hypot(a.x - b.x, a.z - b.z);
	}
}
