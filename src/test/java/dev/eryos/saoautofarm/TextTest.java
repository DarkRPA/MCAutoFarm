package dev.eryos.saoautofarm;

import dev.eryos.saoautofarm.util.Text;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class TextTest {
	@Test
	void cleansServerNames() {
		// nombres reales del /saf dump: glifos privados + versalitas
		assertEquals("Madera de roble", Text.clean("􏼔􏼓ᴍᴀᴅᴇʀᴀ ᴅᴇ ʀᴏʙʟᴇ􏼔"));
		assertEquals("Filete de cadera de ciervo", Text.clean("ғɪʟᴇᴛᴇ ᴅᴇ ᴄᴀᴅᴇʀᴀ ᴅᴇ ᴄɪᴇʀᴠᴏ"));
		assertEquals("Tijeras simples", Text.clean("ᴛɪᴊᴇʀᴀs sɪᴍᴘʟᴇs"));
	}
}
