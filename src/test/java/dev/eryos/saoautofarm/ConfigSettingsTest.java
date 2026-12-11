package dev.eryos.saoautofarm;

import dev.eryos.saoautofarm.config.ConfigSettings;
import dev.eryos.saoautofarm.config.ModConfig;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConfigSettingsTest {
	private static ConfigSettings.Entry entry(String name) {
		for (ConfigSettings.Entry entry : ConfigSettings.entries()) if (entry.name().equals(name)) return entry;
		throw new AssertionError("ajuste no encontrado: " + name);
	}

	@Test
	void everyEditableSettingRoundTripsItsDefaultValue() {
		ModConfig defaults = new ModConfig();
		List<ConfigSettings.Entry> entries = ConfigSettings.entries();
		assertFalse(entries.isEmpty());
		for (ConfigSettings.Entry entry : entries) {
			String text = ConfigSettings.format(defaults, entry);
			assertNull(ConfigSettings.validate(entry, text), entry.name() + " = " + text);
		}
	}

	@Test
	void internalFieldsAreNotEditable() {
		for (ConfigSettings.Entry entry : ConfigSettings.entries()) assertFalse(entry.name().equals("configVersion"));
	}

	@Test
	void numbersAreParsedAndLimited() {
		ModConfig config = new ModConfig();
		ConfigSettings.apply(config, entry("retreatHealthRatio"), "0,4");
		assertEquals(0.4, config.retreatHealthRatio, 1e-9);
		assertNotNull(ConfigSettings.validate(entry("retreatHealthRatio"), "1.5"), "fuera de rango");
		assertNotNull(ConfigSettings.validate(entry("scanIntervalTicks"), "diez"));
		boolean rejected = false;
		try {
			ConfigSettings.apply(config, entry("reach"), "99");
		} catch (IllegalArgumentException expected) {
			rejected = true;
		}
		assertTrue(rejected, "fuera de rango");
		assertEquals(2.8, config.reach, 1e-9, "un valor no válido no cambia el campo");
	}

	@Test
	void listsBooleansAndText() {
		ModConfig config = new ModConfig();
		ConfigSettings.apply(config, entry("skillSlots"), "1, 2,3");
		assertArrayEquals(new int[]{1, 2, 3}, config.skillSlots);
		assertNotNull(ConfigSettings.validate(entry("skillSlots"), "1, 9"), "slot fuera de 0-8");
		assertNotNull(ConfigSettings.validate(entry("skillCooldownTicks"), "0, 0"), "deben ser 9");
		ConfigSettings.apply(config, entry("healItemPrefixes"), "a:b, c:d");
		assertArrayEquals(new String[]{"a:b", "c:d"}, config.healItemPrefixes);
		ConfigSettings.apply(config, entry("preventiveRetreat"), "false");
		assertFalse(config.preventiveRetreat);
		assertTrue(ConfigSettings.format(config, entry("minutesPerSpot")).equals("10"));
	}
}
