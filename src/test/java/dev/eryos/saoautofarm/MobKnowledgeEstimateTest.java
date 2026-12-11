package dev.eryos.saoautofarm;

import dev.eryos.saoautofarm.combat.FightEstimator;
import dev.eryos.saoautofarm.combat.MobKnowledge;
import dev.eryos.saoautofarm.combat.MobProfile;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MobKnowledgeEstimateTest {
	/** Perfiles del dump 11-12 13:04. */
	private static MobKnowledge dumpKnowledge() {
		MobKnowledge knowledge = MobKnowledge.inMemory();
		MobProfile deer = knowledge.profile("cerf_noel");
		deer.ticksToKill = 39;
		deer.kills = 22;
		MobProfile elf = knowledge.profile("lutin_givre");
		elf.ticksToKill = 46;
		elf.kills = 49;
		MobProfile snowman = knowledge.profile("bonhomme_corrompu");
		snowman.damagePerHit = 4.2;
		snowman.attackIntervalTicks = 24;
		snowman.attackRange = 7.7;
		snowman.hitsReceived = 8;
		return knowledge;
	}

	@Test
	void neverKilledMobAssumesTheTypicalKillTime() {
		MobKnowledge knowledge = dumpKnowledge();
		assertEquals(42.5, knowledge.profileForEstimate("bonhomme_corrompu").ticksToKill, 1e-9);
		assertEquals(100, knowledge.profile("bonhomme_corrompu").ticksToKill, 1e-9, "lo aprendido no se toca");
		assertEquals(39, knowledge.profileForEstimate("cerf_noel").ticksToKill, 1e-9);
	}

	@Test
	void hardHittingUnknownMobIsNoLongerAvoidedForever() {
		MobKnowledge knowledge = dumpKnowledge();
		FightEstimator.Threat pessimistic = new FightEstimator.Threat("bonhomme_corrompu",
				knowledge.profile("bonhomme_corrompu"), 3, true, 0);
		FightEstimator.Threat assumed = new FightEstimator.Threat("bonhomme_corrompu",
				knowledge.profileForEstimate("bonhomme_corrompu"), 3, true, 0);
		// vida 20, reserva 25 %, factor de seguridad 1,3 (valores por defecto)
		assertTrue(FightEstimator.estimate(List.of(pessimistic), 20, 20, 0.25, 1.3).shouldFlee(), "antes: siempre se evitaba");
		assertFalse(FightEstimator.estimate(List.of(assumed), 20, 20, 0.25, 1.3).shouldFlee());
	}
}
