package dev.eryos.saoautofarm;

import dev.eryos.saoautofarm.drops.DropStats;
import dev.eryos.saoautofarm.farm.plan.PlanContext;
import dev.eryos.saoautofarm.farm.plan.ResourcePlan;
import dev.eryos.saoautofarm.farm.plan.SourcePriorities;
import dev.eryos.saoautofarm.zones.Zone;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SourcePrioritiesTest {
	private static final String ITEM = "noel:ressources/eclat_givre";

	@Test
	void unconfiguredSourcesShareTheHighestPriority() {
		SourcePriorities priorities = SourcePriorities.inMemory();
		assertEquals(SourcePriorities.HIGHEST, priorities.priority(ITEM, "lutin_givre"));
	}

	@Test
	void priorityIsClampedAndSortsTheSources() {
		SourcePriorities priorities = SourcePriorities.inMemory();
		priorities.lower(ITEM, "bonhomme_corrompu");
		priorities.lower(ITEM, "bonhomme_corrompu");
		priorities.lower(ITEM, "cerf_noel");
		priorities.raise(ITEM, "lutin_givre"); // ya es la más alta
		for (int press = 0; press < 20; press++) priorities.lower(ITEM, "sapin_noel");
		assertEquals(1, priorities.priority(ITEM, "lutin_givre"));
		assertEquals(SourcePriorities.LOWEST, priorities.priority(ITEM, "sapin_noel"));
		assertEquals(List.of("lutin_givre", "cerf_noel", "bonhomme_corrompu", "sapin_noel"),
				priorities.sortedSources(ITEM, Set.of("sapin_noel", "bonhomme_corrompu", "cerf_noel", "lutin_givre")));
	}

	@Test
	void prioritiesAreSavedPerServer(@TempDir Path directory) {
		Path file = directory.resolve("priorities.json");
		SourcePriorities.load(file).set(ITEM, "bonhomme_corrompu", 3);
		assertEquals(3, SourcePriorities.load(file).priority(ITEM, "bonhomme_corrompu"));
		assertEquals(1, SourcePriorities.load(file).priority("otro:item", "bonhomme_corrompu"), "por item");
	}

	@Test
	void resourcePlanUsesThePriorityOfThePendingItem() {
		SourcePriorities priorities = SourcePriorities.inMemory();
		priorities.set(ITEM, "bonhomme_corrompu", 3);
		ResourcePlan plan = new ResourcePlan(Map.of(ITEM, 10), Map.of(), 5);
		PlanContext context = new PriorityContext(priorities);
		assertEquals(3, plan.targetPriority(context, "bonhomme_corrompu"));
		assertEquals(1, plan.targetPriority(context, "lutin_givre"));
	}

	/** Contexto mínimo: inventario vacío y las prioridades dadas. */
	private static final class PriorityContext implements PlanContext {
		private final SourcePriorities priorities;
		private final DropStats drops = new DropStats();

		PriorityContext(SourcePriorities priorities) {
			this.priorities = priorities;
		}

		@Override
		public int inventoryCount(String itemKey) {
			return 0;
		}

		@Override
		public DropStats drops() {
			return drops;
		}

		@Override
		public List<Zone> zones() {
			return List.of();
		}

		@Override
		public int sourcePriority(String itemKey, String model) {
			return priorities.priority(itemKey, model);
		}
	}
}
