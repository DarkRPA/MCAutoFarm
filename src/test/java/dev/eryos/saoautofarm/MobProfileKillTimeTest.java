package dev.eryos.saoautofarm;

import dev.eryos.saoautofarm.combat.MobProfile;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MobProfileKillTimeTest {
	@Test
	void oneVeryLongFightDoesNotRuinTheLearnedKillTime() {
		MobProfile deer = new MobProfile();
		for (int kill = 0; kill < 5; kill++) deer.recordKill(40);
		deer.recordKill(3000); // pelea interrumpida o sin skills
		// limitada a 2 × 40 = 80 → 40 + (80 − 40) × 0,3
		assertEquals(52, deer.ticksToKill, 1e-9);
	}

	@Test
	void slowerFightsStillRaiseTheEstimateGradually() {
		MobProfile deer = new MobProfile();
		for (int kill = 0; kill < 3; kill++) deer.recordKill(40);
		for (int kill = 0; kill < 10; kill++) deer.recordKill(120);
		assertTrue(deer.ticksToKill > 110, "si de verdad tarda más, se acaba aprendiendo");
	}
}
