package dev.eryos.saoautofarm;

import dev.eryos.saoautofarm.combat.NoDamageDetector;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NoDamageDetectorTest {
	private static final int LIMIT = 2;
	private static final float UNKNOWN_HEALTH = -1;
	private static final String NORMAL_TINT = "|";
	private static final String HURT_TINT = "red|";
	private static final long GRACE = 160;
	private static final long OLD_MOB = 10_000;

	@Test
	void targetWithReadableHealthThatNeverDropsIsAbandonedAfterTwoAttacks() {
		NoDamageDetector detector = new NoDamageDetector();
		detector.observe("npc", 1.0f, NORMAL_TINT);
		detector.onAttack(100, OLD_MOB, GRACE);
		detector.onAttack(110, OLD_MOB, GRACE);
		detector.observe("npc", 1.0f, NORMAL_TINT);
		assertFalse(detector.shouldGiveUp(LIMIT, 115), "se espera a que llegue la señal de daño");
		assertTrue(detector.shouldGiveUp(LIMIT, 110 + NoDamageDetector.SIGNAL_GRACE_TICKS));
	}

	@Test
	void healthDropKeepsTheTarget() {
		NoDamageDetector detector = new NoDamageDetector();
		detector.observe("mob", 1.0f, NORMAL_TINT);
		detector.onAttack(100, OLD_MOB, GRACE);
		detector.observe("mob", 0.8f, NORMAL_TINT);
		detector.onAttack(110, OLD_MOB, GRACE);
		assertFalse(detector.shouldGiveUp(LIMIT, 200));
	}

	@Test
	void unknownHealthIsOnlyJudgedOnceTheHurtTintHasBeenSeen() {
		NoDamageDetector detector = new NoDamageDetector();
		detector.observe("decorado", UNKNOWN_HEALTH, NORMAL_TINT);
		detector.onAttack(100, OLD_MOB, GRACE);
		detector.onAttack(110, OLD_MOB, GRACE);
		assertFalse(detector.shouldGiveUp(LIMIT, 200), "sin señal fiable nunca se abandona un mob real");

		// un mob real muestra el tinte de daño: la señal queda confirmada
		detector.observe("mob", UNKNOWN_HEALTH, NORMAL_TINT);
		detector.onAttack(300, OLD_MOB, GRACE);
		detector.observe("mob", UNKNOWN_HEALTH, HURT_TINT);
		assertFalse(detector.shouldGiveUp(LIMIT, 400));

		detector.observe("decorado2", UNKNOWN_HEALTH, NORMAL_TINT);
		detector.onAttack(500, OLD_MOB, GRACE);
		detector.onAttack(510, OLD_MOB, GRACE);
		detector.observe("decorado2", UNKNOWN_HEALTH, NORMAL_TINT);
		assertTrue(detector.shouldGiveUp(LIMIT, 600));
	}

	@Test
	void zeroLimitDisablesTheRule() {
		NoDamageDetector detector = new NoDamageDetector();
		detector.observe("npc", 1.0f, NORMAL_TINT);
		detector.onAttack(100, OLD_MOB, GRACE);
		detector.onAttack(110, OLD_MOB, GRACE);
		assertFalse(detector.shouldGiveUp(0, 500));
	}

	@Test
	void attacksDuringTheSpawnAnimationDoNotCount() {
		// el sapin_maudit no recibe daño mientras hace su animación de aparición
		NoDamageDetector detector = new NoDamageDetector();
		detector.observe("sapin_maudit", 1.0f, NORMAL_TINT);
		detector.onAttack(100, 20, GRACE);
		detector.onAttack(110, 30, GRACE);
		assertFalse(detector.shouldGiveUp(LIMIT, 500));
	}
}
