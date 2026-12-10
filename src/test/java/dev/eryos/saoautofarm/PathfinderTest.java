package dev.eryos.saoautofarm;

import dev.eryos.saoautofarm.path.AStarPathfinder;
import dev.eryos.saoautofarm.path.BlockGrid;
import dev.eryos.saoautofarm.path.Node;
import dev.eryos.saoautofarm.path.Path;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class PathfinderTest {
	/** Suelo plano en y=0 (pies en y=1) con bloques sólidos extra. */
	static final class TestGrid implements BlockGrid {
		final Set<Long> solids = new HashSet<>();
		final Set<Long> lava = new HashSet<>();
		int size = 64;

		static long k(int x, int y, int z) {
			return new Node(x, y, z).key();
		}

		void wall(int x, int y, int z) {
			solids.add(k(x, y, z));
		}

		@Override
		public boolean solid(int x, int y, int z) {
			return (y == 0 && !lava.contains(k(x, y, z))) || solids.contains(k(x, y, z));
		}

		@Override
		public boolean passable(int x, int y, int z) {
			return !solid(x, y, z) && !lava.contains(k(x, y, z));
		}

		@Override
		public boolean dangerous(int x, int y, int z) {
			return lava.contains(k(x, y, z));
		}

		@Override
		public boolean water(int x, int y, int z) {
			return false;
		}

		@Override
		public boolean loaded(int x, int z) {
			return Math.abs(x) < size && Math.abs(z) < size;
		}
	}

	@Test
	void straightLine() {
		TestGrid g = new TestGrid();
		Path p = new AStarPathfinder(g, 10_000).find(new Node(0, 1, 0), new Node(10, 1, 0), 0.5);
		assertTrue(p.complete());
		assertEquals(new Node(10, 1, 0), p.last());
		assertEquals(11, p.nodes().size());
	}

	@Test
	void goesAroundWall() {
		TestGrid g = new TestGrid();
		for (int z = -5; z <= 5; z++) {
			g.wall(5, 1, z);
			g.wall(5, 2, z);
			g.wall(5, 3, z); // demasiado alto para saltar
		}
		Path p = new AStarPathfinder(g, 50_000).find(new Node(0, 1, 0), new Node(10, 1, 0), 0.5);
		assertTrue(p.complete());
		assertTrue(p.nodes().stream().noneMatch(n -> n.x() == 5 && Math.abs(n.z()) <= 5));
	}

	@Test
	void jumpsOneBlockStep() {
		TestGrid g = new TestGrid();
		for (int x = 5; x <= 10; x++) for (int z = -30; z <= 30; z++) g.wall(x, 1, z);
		Path p = new AStarPathfinder(g, 10_000).find(new Node(0, 1, 0), new Node(8, 2, 0), 0.5);
		assertTrue(p.complete());
		assertEquals(2, p.last().y());
	}

	@Test
	void avoidsLava() {
		TestGrid g = new TestGrid();
		for (int z = -2; z <= 2; z++) g.lava.add(TestGrid.k(5, 0, z));
		Path p = new AStarPathfinder(g, 20_000).find(new Node(0, 1, 0), new Node(10, 1, 0), 0.5);
		assertTrue(p.complete());
		assertTrue(p.nodes().stream().noneMatch(n -> n.x() == 5 && Math.abs(n.z()) <= 2));
	}

	@Test
	void partialPathWhenUnloaded() {
		TestGrid g = new TestGrid();
		g.size = 20;
		Path p = new AStarPathfinder(g, 20_000).find(new Node(0, 1, 0), new Node(100, 1, 0), 1);
		assertFalse(p.complete());
		assertFalse(p.isEmpty());
		assertTrue(p.last().x() >= 19);
	}
}
