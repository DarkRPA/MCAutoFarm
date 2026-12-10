package dev.eryos.saoautofarm;

import dev.eryos.saoautofarm.zones.Sighting;
import dev.eryos.saoautofarm.zones.Zone;
import dev.eryos.saoautofarm.zones.ZoneBuilder;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ZonesTest {
	static Sighting s(String id, String model, String kind, double x, double z) {
		return new Sighting(id, model, kind, x, 64, z, 0);
	}

	@Test
	void spotsPerCellAndKind() {
		List<Sighting> l = new ArrayList<>();
		l.add(s("w1", "sanglier", "MOB", 10, 10));
		l.add(s("w2", "sanglier", "MOB", 40, 30));      // misma celda (48) aunque disperso
		l.add(s("t1", "trefle", "RESOURCE", 20, 20));  // misma celda pero otro tipo -> otro spot
		l.add(s("o1", "arbre_chene", "RESOURCE", 25, 5));
		l.add(s("far", "loup", "MOB", 1000, 1000));    // aislado: también es un spot
		List<Zone> zones = ZoneBuilder.build("minecraft:overworld", l, 48, 1, m -> m);
		assertEquals(3, zones.size());
		Zone res = zones.stream().filter(z -> z.kind.equals("RESOURCE")).findFirst().orElseThrow();
		assertEquals(2, res.models.size(), "varios recursos en el mismo spot");
		Zone boars = zones.stream().filter(z -> z.models.containsKey("sanglier")).findFirst().orElseThrow();
		assertEquals(25, boars.x, 1e-9);
		assertEquals(20, boars.z, 1e-9);
		assertTrue(boars.contains(10, 10) && boars.contains(40, 30), "el radio cubre todos los avistamientos");
	}

	@Test
	void idsAreStableWhenMoreSightingsArrive() {
		List<Sighting> l = new ArrayList<>(List.of(s("a", "sanglier", "MOB", 5, 5)));
		String id = ZoneBuilder.build("d", l, 48, 1, m -> m).getFirst().id;
		l.add(s("b", "sanglier", "MOB", 45, 45));
		l.add(s("c", "loup", "MOB", 30, 2));
		assertEquals(id, ZoneBuilder.build("d", l, 48, 1, m -> m).getFirst().id);
	}

	@Test
	void minSightingsFilters() {
		List<Sighting> l = List.of(s("a", "loup", "MOB", 5, 5));
		assertTrue(ZoneBuilder.build("d", l, 48, 2, m -> m).isEmpty());
	}
}
