package dev.eryos.saoautofarm;

import dev.eryos.saoautofarm.combat.PursuitDetector;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PursuitDetectorTest {
	/** Valores por defecto de la configuración. */
	private static final PursuitDetector.Settings SETTINGS = new PursuitDetector.Settings(0.03, 0.8, 3);
	private static final int SAMPLE_TICKS = 10;
	private static final int STALE_TICKS = 40;

	@Test
	void mobRunningStraightAtThePlayerIsPursuing() {
		PursuitDetector detector = new PursuitDetector();
		for (int sample = 0; sample <= 3; sample++) {
			detector.sample(20 - sample * 2.0, 0, 0, 0, sample * SAMPLE_TICKS, SETTINGS);
		}
		assertTrue(detector.isPursuing(3 * SAMPLE_TICKS, STALE_TICKS, SETTINGS));
	}

	@Test
	void patrolPassingSidewaysIsNotPursuing() {
		// ruta recta que pasa a 6 bloques del jugador: la distancia baja, pero el rumbo no apunta a él
		PursuitDetector detector = new PursuitDetector();
		for (int sample = 0; sample <= 4; sample++) {
			detector.sample(-8 + sample * 2.0, 6, 0, 0, sample * SAMPLE_TICKS, SETTINGS);
		}
		assertFalse(detector.isPursuing(4 * SAMPLE_TICKS, STALE_TICKS, SETTINGS));
	}

	@Test
	void patrolHeadingBrieflyTowardsThePlayerThenTurningIsNotPursuing() {
		PursuitDetector detector = new PursuitDetector();
		detector.sample(20, 0, 0, 0, 0, SETTINGS);
		detector.sample(18, 0, 0, 0, 10, SETTINGS); // un tramo de la ruta va hacia el jugador
		detector.sample(16, 0, 0, 0, 20, SETTINGS);
		detector.sample(16, 2, 0, 0, 30, SETTINGS); // la ruta gira
		detector.sample(16, 4, 0, 0, 40, SETTINGS);
		assertFalse(detector.isPursuing(40, STALE_TICKS, SETTINGS));
	}

	@Test
	void playerWalkingTowardsAStillMobIsNotPursuit() {
		PursuitDetector detector = new PursuitDetector();
		for (int sample = 0; sample <= 4; sample++) {
			detector.sample(20, 0, sample * 3.0, 0, sample * SAMPLE_TICKS, SETTINGS);
		}
		assertFalse(detector.isPursuing(4 * SAMPLE_TICKS, STALE_TICKS, SETTINGS));
	}

	@Test
	void pursuerTurnsToFollowAPlayerWhoMovesSideways() {
		PursuitDetector detector = new PursuitDetector();
		double mobX = 20, mobZ = 0, playerZ = 0;
		for (int sample = 0; sample <= 4; sample++) {
			detector.sample(mobX, mobZ, 0, playerZ, sample * SAMPLE_TICKS, SETTINGS);
			// el jugador se aparta por Z; el mob corrige el rumbo hacia su posición
			playerZ += 3;
			double towardsX = -mobX, towardsZ = playerZ - mobZ, length = Math.hypot(towardsX, towardsZ);
			mobX += towardsX / length * 2.5;
			mobZ += towardsZ / length * 2.5;
		}
		assertTrue(detector.isPursuing(4 * SAMPLE_TICKS, STALE_TICKS, SETTINGS));
	}
}
