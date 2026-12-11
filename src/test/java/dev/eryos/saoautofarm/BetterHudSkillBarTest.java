package dev.eryos.saoautofarm;

import dev.eryos.saoautofarm.debug.BetterHudSkillBar;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;

class BetterHudSkillBarTest {
	@Test
	void numberedSkillsMapToHotbarSlotsAndTheDashIsIgnored() {
		// popup del dump 11-12 15:50
		List<BetterHudSkillBar.SkillEntry> popup = List.of(
				new BetterHudSkillBar.SkillEntry("swordsman_croissant", List.of("2"), List.of(6)),
				new BetterHudSkillBar.SkillEntry("swordsman_taille_ascendante", List.of("3"), List.of()),
				new BetterHudSkillBar.SkillEntry("swordsman_percee_azur", List.of("4"), List.of()),
				new BetterHudSkillBar.SkillEntry("swordsman_tempete_celeste", List.of("5"), List.of()),
				new BetterHudSkillBar.SkillEntry("swordsman_recul_tranchant", List.of("⇧"), List.of()));
		assertArrayEquals(new boolean[]{false, true, true, true, true, false, false, false, false},
				BetterHudSkillBar.slotsWithSkill(popup));
	}

	@Test
	void noPopupMeansNoRestriction() {
		assertArrayEquals(new boolean[9], BetterHudSkillBar.slotsWithSkill(List.of()));
	}

	@Test
	void cooldownOverlayMarksTheSlotAsOnCooldown() {
		List<BetterHudSkillBar.SkillEntry> popup = List.of(
				new BetterHudSkillBar.SkillEntry("swordsman_croissant", List.of("2"), List.of()),
				new BetterHudSkillBar.SkillEntry("swordsman_taille_ascendante", List.of("3"), List.of(6)));
		BetterHudSkillBar.SlotState[] states = BetterHudSkillBar.slotStates(popup);
		assertEquals(BetterHudSkillBar.SlotState.READY, states[1]);
		assertEquals(BetterHudSkillBar.SlotState.COOLDOWN, states[2]);
		assertEquals(BetterHudSkillBar.SlotState.ABSENT, states[5]);
	}
}
