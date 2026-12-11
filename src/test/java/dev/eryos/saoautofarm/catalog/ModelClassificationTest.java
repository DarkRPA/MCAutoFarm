package dev.eryos.saoautofarm.catalog;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

class ModelClassificationTest {
	@Test
	void christmasFirIsAnAxeResourceNotDecoration() {
		// dump 11-12 17:32: el servidor responde "Cosecha de invierno" al talarlo
		PackCatalogBuilder.Classification fir = PackCatalogBuilder.classify("sapin_noel");
		assertEquals("RESOURCE", fir.type());
		assertEquals("AXE", fir.tool());
		assertEquals("wood", fir.category());
	}

	@Test
	void cursedFirIsStillABoss() {
		assertEquals("MOB", PackCatalogBuilder.classify("sapin_maudit").type());
	}
}
