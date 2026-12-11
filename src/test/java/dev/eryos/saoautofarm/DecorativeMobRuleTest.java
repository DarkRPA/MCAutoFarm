package dev.eryos.saoautofarm;

import dev.eryos.saoautofarm.detect.DecorativeMobRule;
import dev.eryos.saoautofarm.detect.DecorativeMobRule.NpcPosition;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DecorativeMobRuleTest {
	private static final double RADIUS = 8;
	/** NPC del dump 11-12 16:40 (mannequin junto al trineo con renos). */
	private static final List<NpcPosition> SLEIGH_NPC = List.of(new NpcPosition(14994.5, 60.4, 20.6));

	@Test
	void reindeerPullingTheNpcSleighAreDecorative() {
		assertTrue(DecorativeMobRule.isNextToAnNpc(14993.7, 60.1, 17.5, SLEIGH_NPC, RADIUS));
		assertTrue(DecorativeMobRule.isNextToAnNpc(14995.7, 60.5, 19.6, SLEIGH_NPC, RADIUS));
	}

	@Test
	void mobAwayFromNpcsIsReal() {
		assertFalse(DecorativeMobRule.isNextToAnNpc(14970, 60, 20, SLEIGH_NPC, RADIUS));
		assertFalse(DecorativeMobRule.isNextToAnNpc(14994, 60, 20, List.of(), RADIUS));
	}

	@Test
	void mobOnAnotherLevelIsNotPartOfTheScene() {
		assertFalse(DecorativeMobRule.isNextToAnNpc(14994, 70, 20, SLEIGH_NPC, RADIUS));
	}

	@Test
	void zeroRadiusDisablesTheRule() {
		assertFalse(DecorativeMobRule.isNextToAnNpc(14994.5, 60.4, 20.6, SLEIGH_NPC, 0));
	}
}
