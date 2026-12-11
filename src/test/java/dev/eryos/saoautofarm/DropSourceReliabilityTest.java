package dev.eryos.saoautofarm;

import dev.eryos.saoautofarm.drops.DropStats;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DropSourceReliabilityTest {
	private static final String FIR_WOOD = "noel:ressources/bois_sapin_noel";

	@Test
	void anecdoticalDropWithManyKillsIsNoise() {
		// dump 11-12 17:53: cerf_noel con madera de abeto 1 vez en 113 muertes
		assertFalse(DropStats.isReliableSource(1, 113));
		assertTrue(DropStats.isReliableSource(17, 18));
		assertTrue(DropStats.isReliableSource(1, 5), "con pocas muertes aún no se puede descartar");
	}

	@Test
	void reindeerIsNotAFirWoodSource() {
		DropStats stats = new DropStats();
		for (int kill = 0; kill < 112; kill++) stats.record("cerf_noel", Map.of(), Map.of());
		stats.record("cerf_noel", Map.of(FIR_WOOD, 1), Map.of());
		for (int harvest = 0; harvest < 18; harvest++) stats.record("sapin_noel", Map.of(FIR_WOOD, 1), Map.of());
		assertEquals(List.of("sapin_noel"), stats.modelsDropping(FIR_WOOD));
	}
}
