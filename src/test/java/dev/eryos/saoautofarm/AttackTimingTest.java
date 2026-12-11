package dev.eryos.saoautofarm;

import dev.eryos.saoautofarm.combat.AttackTiming;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AttackTimingTest {
	@Test
	void wholeDelayWaitsForFullCharge() {
		assertEquals(10, AttackTiming.bestChargeTicks(10.0), "velocidad 2: 10 ticks exactos");
		assertEquals(5, AttackTiming.bestChargeTicks(5.0));
	}

	@Test
	void fractionalDelayHitsOneTickEarlierWhenItGivesMoreDamagePerTick() {
		// espada (velocidad 1,6): 12,5 ticks. 12 ticks = 96 % de carga (93,7 % de daño) rinde más que esperar a 13
		assertEquals(12, AttackTiming.bestChargeTicks(12.5));
	}

	@Test
	void neverLosesTheCriticalHit() {
		for (double delay = 2; delay <= 40; delay += 0.25) {
			int ticks = AttackTiming.bestChargeTicks(delay);
			assertTrue(ticks / delay > 0.9, "carga " + ticks / delay + " con recarga " + delay);
			assertTrue(ticks <= Math.ceil(delay));
		}
	}
}
