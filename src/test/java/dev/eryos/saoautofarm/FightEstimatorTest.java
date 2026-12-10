package dev.eryos.saoautofarm;

import dev.eryos.saoautofarm.combat.FightEstimator;
import dev.eryos.saoautofarm.combat.MobProfile;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class FightEstimatorTest {
	private static MobProfile profile(double damage, double interval, double ticksToKill, double speed) {
		MobProfile p = new MobProfile();
		p.damagePerHit = damage;
		p.attackIntervalTicks = interval;
		p.ticksToKill = ticksToKill;
		p.moveSpeed = speed;
		p.attackRange = 2.5;
		return p;
	}

	@Test
	void unknownSingleMobCanBeFought() {
		var estimate = FightEstimator.estimate(List.of(new FightEstimator.Threat("x", new MobProfile(), 2, true, 0)),
				20, 20, 0.25, 1.3);
		assertFalse(estimate.shouldFlee(), "con un mob desconocido se pelea para aprender: " + estimate);
	}

	@Test
	void unknownGroupIsAvoided() {
		var estimate = FightEstimator.estimate(List.of(
				new FightEstimator.Threat("x", new MobProfile(), 2, true, 0),
				new FightEstimator.Threat("x", new MobProfile(), 2, false, 0),
				new FightEstimator.Threat("x", new MobProfile(), 3, false, 0)), 20, 20, 0.25, 1.3);
		assertTrue(estimate.shouldFlee(), "tres mobs desconocidos a la vez: huir: " + estimate);
	}

	@Test
	void fleesBeforeLowHealthWhenFightIsLost() {
		// mob fuerte: 4 de daño cada 20 ticks, se tarda 10 s en matarlo. Con 16/20 de vida (80 %) ya hay que huir.
		var estimate = FightEstimator.estimate(List.of(new FightEstimator.Threat("boss", profile(4, 20, 200, 0.2), 2, true, 0)),
				16, 20, 0.25, 1.3);
		assertTrue(estimate.shouldFlee());
		assertTrue(estimate.predictedHealth() < 5);
	}

	@Test
	void approachingMobsAddDamageFromTheirArrival() {
		MobProfile weak = profile(1, 30, 60, 0.2);
		var alone = FightEstimator.estimate(List.of(new FightEstimator.Threat("a", weak, 2, true, 0)), 20, 20, 0.25, 1.0);
		var withNear = FightEstimator.estimate(List.of(new FightEstimator.Threat("a", weak, 2, true, 0),
				new FightEstimator.Threat("b", weak, 6, false, 0)), 20, 20, 0.25, 1.0);
		var withFar = FightEstimator.estimate(List.of(new FightEstimator.Threat("a", weak, 2, true, 0),
				new FightEstimator.Threat("b", weak, 60, false, 0)), 20, 20, 0.25, 1.0);
		assertTrue(withNear.expectedDamage() > alone.expectedDamage());
		assertTrue(withNear.expectedDamage() > withFar.expectedDamage(), "el que llega antes hace más daño");
	}

	@Test
	void progressOnCurrentTargetReducesExpectedDamage() {
		MobProfile p = profile(2, 20, 200, 0.2);
		var fresh = FightEstimator.estimate(List.of(new FightEstimator.Threat("a", p, 2, true, 0)), 20, 20, 0.25, 1.0);
		var almostDead = FightEstimator.estimate(List.of(new FightEstimator.Threat("a", p, 2, true, 180)), 20, 20, 0.25, 1.0);
		assertTrue(almostDead.expectedDamage() < fresh.expectedDamage());
	}

	@Test
	void profileLearningMovesTowardsObservations() {
		MobProfile p = new MobProfile();
		p.recordHit(5, 2.0);
		assertEquals(5, p.damagePerHit, 1e-9, "el primer dato sustituye al valor por defecto");
		p.recordHit(3, 4.0);
		assertTrue(p.damagePerHit < 5 && p.damagePerHit > 3);
		assertTrue(p.attackRange >= 4.0, "el alcance recoge el máximo observado");
	}
}
