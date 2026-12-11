package dev.eryos.saoautofarm;

import dev.eryos.saoautofarm.farm.TravelCostEstimate;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TravelCostEstimateTest {
	private static final double CLIMB = 3;
	private static final double DESCENT = 1;

	@Test
	void mobOnAMountainCostsMoreThanAFartherOneOnFlatGround() {
		// mob 20 bloques más arriba y 5 en horizontal frente a otro a 25 bloques en llano
		double mountain = TravelCostEstimate.estimate(0, 64, 0, 5, 84, 0, CLIMB, DESCENT);
		double flat = TravelCostEstimate.estimate(0, 64, 0, 25, 64, 0, CLIMB, DESCENT);
		assertEquals(65, mountain, 1e-9);
		assertTrue(flat < mountain, "en línea recta el de la montaña parecía más cercano (20,6 < 25)");
	}

	@Test
	void goingDownIsCheaperThanClimbing() {
		double below = TravelCostEstimate.estimate(0, 64, 0, 10, 58, 0, CLIMB, DESCENT);
		double above = TravelCostEstimate.estimate(0, 64, 0, 10, 70, 0, CLIMB, DESCENT);
		assertEquals(16, below, 1e-9);
		assertEquals(28, above, 1e-9);
	}
}
