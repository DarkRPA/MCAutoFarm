package dev.eryos.saoautofarm;

import dev.eryos.saoautofarm.farm.HarvestSpawnWatch;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HarvestSpawnWatchTest {
	private static final double RADIUS = 10;
	private static final long WINDOW = 400;
	private static final Set<String> NONE_KNOWN = Set.of();

	@Test
	void cursedFirAppearingNextToTheFirBeingCutIsASpawn() {
		// dump 11-12 17:40: talando el abeto en 14966,60,71 aparece un sapin_maudit en 14969,59,69
		HarvestSpawnWatch watch = new HarvestSpawnWatch();
		watch.recordHarvest(14966.5, 60, 71.5, 5700);
		assertTrue(watch.isHarvestSpawn("sapin_maudit", 14969, 59.6, 69.3, 5730, 10.3, NONE_KNOWN, RADIUS, WINDOW));
	}

	@Test
	void mobThatWasAlreadyThereOrIsFarAwayIsNotASpawn() {
		HarvestSpawnWatch watch = new HarvestSpawnWatch();
		watch.recordHarvest(14966.5, 60, 71.5, 5700);
		assertFalse(watch.isHarvestSpawn("lutin_givre", 14969, 60, 69, 1000, 5, NONE_KNOWN, RADIUS, WINDOW),
				"ya estaba antes de talar");
		assertFalse(watch.isHarvestSpawn("lutin_givre", 15001, 60, 76, 5730, 38, NONE_KNOWN, RADIUS, WINDOW),
				"aparece lejos del árbol");
	}

	@Test
	void roamingMobTypeIsNeverASpawnEvenIfItRespawnsNextToTheTree() {
		// dump 11-12 17:45: los ciervos rondan la zona; uno que reaparece junto al árbol no es una invocación
		HarvestSpawnWatch watch = new HarvestSpawnWatch();
		watch.noteModelSeen("cerf_noel", 1000);
		watch.recordHarvest(14963.5, 62, 133.5, 2000);
		watch.recordHarvest(14963.5, 62, 133.5, 2300);
		assertFalse(watch.isHarvestSpawn("cerf_noel", 14960, 62, 135, 2100, 4, NONE_KNOWN, RADIUS, WINDOW));
	}

	@Test
	void mobFirstSeenBeforeTheHarvestStartedIsNotASpawn() {
		HarvestSpawnWatch watch = new HarvestSpawnWatch();
		watch.recordHarvest(0, 60, 0, 2000);
		watch.recordHarvest(0, 60, 0, 2200);
		assertFalse(watch.isHarvestSpawn("mob_raro", 2, 60, 2, 1900, 3, NONE_KNOWN, RADIUS, WINDOW));
	}

	@Test
	void knownSpawnModelIsAlwaysASpawnWhenClose() {
		HarvestSpawnWatch watch = new HarvestSpawnWatch();
		Set<String> known = Set.of("sapin_maudit");
		assertTrue(watch.isHarvestSpawn("sapin_maudit", 0, 60, 0, 1, 8, known, RADIUS, WINDOW));
		assertFalse(watch.isHarvestSpawn("sapin_maudit", 0, 60, 0, 1, 30, known, RADIUS, WINDOW));
	}

	@Test
	void oldHarvestsAreForgotten() {
		HarvestSpawnWatch watch = new HarvestSpawnWatch();
		watch.recordHarvest(0, 60, 0, 100);
		watch.forgetOlderThan(100 + WINDOW + 1, WINDOW);
		assertFalse(watch.isHarvestSpawn("sapin_maudit", 2, 60, 2, 150, 3, NONE_KNOWN, RADIUS, WINDOW));
	}
}
