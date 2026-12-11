package dev.eryos.saoautofarm;

import dev.eryos.saoautofarm.combat.WeaponCooldownGate;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WeaponCooldownGateTest {
	/** Latencia del dump real: la recarga llega 3 ticks después de pulsar. */
	private static final int ROUND_TRIP = 3;

	@Test
	void openUntilTheServerUsesTheCooldown() {
		WeaponCooldownGate gate = new WeaponCooldownGate();
		gate.onAction(WeaponCooldownGate.Action.BASIC_ATTACK, 0, ROUND_TRIP);
		assertTrue(gate.ready(1), "otro servidor sin recarga del arma: no limita");
	}

	@Test
	void skillPressIsConfirmedByTheWeaponCooldownAndNextActionWaitsForIt() {
		WeaponCooldownGate gate = new WeaponCooldownGate();
		gate.onCooldownStarted(-100, 6, ROUND_TRIP); // el servidor ya ha usado la recarga antes
		// dump: t1795 tecla pulsada, t1798 recarga de 6 ticks
		gate.onAction(WeaponCooldownGate.Action.SKILL, 1795, ROUND_TRIP);
		assertFalse(gate.ready(1797), "esperando la respuesta del servidor (antes se pulsaba otra skill a los 4 ticks)");
		assertEquals(WeaponCooldownGate.Action.SKILL, gate.onCooldownStarted(1798, 6, ROUND_TRIP));
		assertFalse(gate.ready(1800), "recarga en curso");
		// lista cuando una acción enviada llegaría al servidor justo al acabar: 1798 + 6 − 3 + 1
		assertTrue(gate.ready(1802));
	}

	@Test
	void cooldownFromABasicAttackIsNotTakenAsASkill() {
		WeaponCooldownGate gate = new WeaponCooldownGate();
		gate.onAction(WeaponCooldownGate.Action.BASIC_ATTACK, 10, ROUND_TRIP);
		assertEquals(WeaponCooldownGate.Action.BASIC_ATTACK, gate.onCooldownStarted(13, 6, ROUND_TRIP));
	}

	@Test
	void unansweredActionReleasesTheGateAfterTheResponseWindow() {
		WeaponCooldownGate gate = new WeaponCooldownGate();
		gate.onCooldownStarted(0, 6, ROUND_TRIP);
		gate.onAction(WeaponCooldownGate.Action.SKILL, 20, ROUND_TRIP); // rechazada: no llega recarga
		assertFalse(gate.ready(25));
		assertTrue(gate.ready(26));
		assertEquals(WeaponCooldownGate.Action.NONE, gate.onCooldownStarted(40, 6, ROUND_TRIP), "llegada tardía: sin causa");
	}
}
