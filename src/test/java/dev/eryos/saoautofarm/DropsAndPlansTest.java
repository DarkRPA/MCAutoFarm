package dev.eryos.saoautofarm;

import dev.eryos.saoautofarm.drops.DropStats;
import dev.eryos.saoautofarm.farm.plan.PlanContext;
import dev.eryos.saoautofarm.farm.plan.ResourcePlan;
import dev.eryos.saoautofarm.farm.plan.RoutePlan;
import dev.eryos.saoautofarm.zones.Zone;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class DropsAndPlansTest {
	static Zone zone(String id, String model, int n, double x, double z0) {
		Zone z = zone(id, model, n);
		z.x = x;
		z.z = z0;
		return z;
	}

	static Zone zone(String id, String model, int n) {
		Zone z = new Zone();
		z.id = id;
		z.name = id;
		z.models.put(model, n);
		return z;
	}

	static final class Ctx implements PlanContext {
		final DropStats stats = new DropStats();
		final Map<String, Integer> inv = new HashMap<>();
		List<Zone> zones = List.of();
		Map<String, java.util.Set<String>> sources = new HashMap<>();
		double[] pos;

		@Override
		public double[] playerPos() {
			return pos;
		}

		@Override
		public java.util.Set<String> expectedSources(String item) {
			return sources.getOrDefault(item, java.util.Set.of());
		}

		public int inventoryCount(String k) {
			return inv.getOrDefault(k, 0);
		}

		public DropStats drops() {
			return stats;
		}

		public List<Zone> zones() {
			return zones;
		}
	}

	@Test
	void probabilities() {
		DropStats d = new DropStats();
		for (int i = 0; i < 4; i++) d.record("loup", i % 2 == 0 ? Map.of("croc", 2) : Map.of(), null);
		DropStats.DropInfo info = d.drops("loup").getFirst();
		assertEquals(0.5, info.probability(), 1e-9);
		assertEquals(2.0, info.avgQuantity(), 1e-9);
		assertEquals(1.0, d.expectedRate(Map.of("loup", 3), "croc"), 1e-9);
	}

	@Test
	void routeAdvancesOnTimeoutAndExhaustion() {
		Ctx ctx = new Ctx();
		ctx.zones = List.of(zone("a", "loup", 3), zone("b", "loup", 3));
		RoutePlan r = new RoutePlan(List.of("a", "b"), 1);
		assertEquals("a", r.currentZoneId(ctx));
		r.onZoneStarted(0);
		r.tick(30_000, ctx);
		assertEquals("a", r.currentZoneId(ctx));
		r.tick(61_000, ctx);
		assertEquals("b", r.currentZoneId(ctx));
		r.onZoneExhausted(62_000, ctx);
		assertEquals("a", r.currentZoneId(ctx));
	}

	@Test
	void resourcePlanPicksBestZoneAndCompletes() {
		Ctx ctx = new Ctx();
		ctx.stats.record("loup", Map.of("croc", 1), null);
		ctx.stats.record("sanglier", Map.of("croc", 1), null);
		ctx.stats.record("sanglier", Map.of(), null);
		ctx.zones = List.of(zone("boars", "sanglier", 5), zone("wolves", "loup", 5));
		ResourcePlan p = new ResourcePlan(Map.of("croc", 3), Map.of(), 5);
		p.captureBaseline(ctx);
		assertEquals("wolves", p.currentZoneId(ctx));
		p.onZoneExhausted(0, ctx);
		assertEquals("boars", p.currentZoneId(ctx));
		assertFalse(p.isComplete(ctx));
		ctx.inv.put("croc", 3);
		assertTrue(p.isComplete(ctx));
		assertNull(p.currentZoneId(ctx));
	}

	@Test
	void resourcePlanUsesCatalogEstimateWithoutLearnedData() {
		Ctx ctx = new Ctx();
		ctx.zones = List.of(zone("oaks", "arbre_chene", 4), zone("boars", "sanglier", 9));
		ctx.sources.put("saoworld:ressources/bois_chene", java.util.Set.of("arbre_chene"));
		ResourcePlan p = new ResourcePlan(Map.of("saoworld:ressources/bois_chene", 10), Map.of(), 5);
		p.captureBaseline(ctx);
		assertEquals("oaks", p.currentZoneId(ctx));
		assertTrue(p.targetModels(ctx).contains("arbre_chene"));
	}

	@Test
	void learnedSpotsComeBeforeEstimated() {
		Ctx ctx = new Ctx();
		ctx.zones = List.of(zone("est", "arbre_chene", 50), zone("learned", "arbre_bouleau", 1));
		ctx.sources.put("bois", java.util.Set.of("arbre_chene"));
		ctx.stats.record("arbre_bouleau", Map.of("bois", 1), null);
		ResourcePlan p = new ResourcePlan(Map.of("bois", 1), Map.of(), 5);
		assertEquals(List.of("learned", "est"), p.candidates(ctx, "bois").stream().map(z -> z.id).toList());
	}

	@Test
	void depletedFingerprints() {
		DropStats d = new DropStats();
		d.markDepleted("arbre_chene", "arbre_chene/bone87");
		assertTrue(d.isDepleted("arbre_chene", "arbre_chene/bone87"));
		assertFalse(d.isDepleted("arbre_chene", "arbre_chene/bone86,arbre_chene/bone87"));
	}

	@Test
	void resourcePlanRotatesNearestFirst() {
		Ctx ctx = new Ctx();
		ctx.pos = new double[]{0, 0};
		ctx.zones = List.of(zone("far", "arbre_chene", 9, 500, 0), zone("near", "arbre_chene", 1, 50, 0),
				zone("mid", "arbre_chene", 3, 200, 0));
		ctx.sources.put("bois", java.util.Set.of("arbre_chene"));
		ResourcePlan p = new ResourcePlan(Map.of("bois", 99), Map.of(), 5);
		p.captureBaseline(ctx);
		assertEquals("near", p.currentZoneId(ctx));
		ctx.pos = new double[]{50, 0};
		p.onZoneExhausted(0, ctx);
		assertEquals("mid", p.currentZoneId(ctx));
		ctx.pos = new double[]{200, 0};
		p.onZoneExhausted(0, ctx);
		assertEquals("far", p.currentZoneId(ctx));
		ctx.pos = new double[]{500, 0};
		p.onZoneExhausted(0, ctx);
		assertEquals("mid", p.currentZoneId(ctx), "nueva vuelta: el más cercano sin repetir el último");
	}

	@Test
	void infinitePlanRotatesAmongSameTypes() {
		Ctx ctx = new Ctx();
		ctx.pos = new double[]{0, 0};
		Zone start = zone("a", "sanglier", 3, 0, 0);
		ctx.zones = List.of(start, zone("b", "sanglier", 2, 100, 0), zone("c", "loup", 5, 10, 0));
		dev.eryos.saoautofarm.farm.plan.InfinitePlan p = new dev.eryos.saoautofarm.farm.plan.InfinitePlan(start, 10);
		assertEquals("a", p.currentZoneId(ctx));
		p.onZoneExhausted(0, ctx);
		assertEquals("b", p.currentZoneId(ctx), "salta el spot de lobos aunque esté más cerca");
		assertEquals(java.util.Set.of("sanglier"), p.targetModels(ctx));
	}

	@Test
	void peekNextDoesNotChangeRotation() {
		Ctx ctx = new Ctx();
		ctx.pos = new double[]{0, 0};
		Zone start = zone("a", "arbre_chene", 3, 0, 0);
		ctx.zones = List.of(start, zone("b", "arbre_chene", 2, 100, 0), zone("c", "arbre_chene", 5, 40, 0));
		dev.eryos.saoautofarm.farm.plan.InfinitePlan p = new dev.eryos.saoautofarm.farm.plan.InfinitePlan(start, 10);
		assertEquals("a", p.currentZoneId(ctx));
		assertEquals("c", p.peekNextZoneId(ctx));
		assertEquals("c", p.peekNextZoneId(ctx));
		assertEquals("a", p.currentZoneId(ctx), "consultar el siguiente no agota el actual");
		p.onZoneExhausted(0, ctx);
		assertEquals("c", p.currentZoneId(ctx), "el precálculo coincide con el spot elegido después");
	}
}
