package dev.eryos.saoautofarm;

import dev.eryos.saoautofarm.path.AStarPathfinder;
import dev.eryos.saoautofarm.path.BlockGrid;
import dev.eryos.saoautofarm.path.Node;
import dev.eryos.saoautofarm.path.Path;
import dev.eryos.saoautofarm.path.PathSmoothing;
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

	@Test
	void weightedSearchStillFindsLongPathsAroundWalls() {
		TestGrid g = new TestGrid();
		for (int z = -20; z <= 20; z++) g.wall(30, 1, z);
		Path p = new AStarPathfinder(g, 40_000, 1.6).find(new Node(0, 1, 0), new Node(55, 1, 0), 1);
		assertTrue(p.complete());
		assertTrue(p.last().x() >= 54);
	}

	@Test
	void smoothingTurnsStaircaseIntoOneStraightLine() {
		TestGrid g = new TestGrid();
		// camino en escalera (zigzag de 45º/90º) sobre suelo abierto
		java.util.List<Node> stairs = java.util.List.of(new Node(0, 1, 0), new Node(1, 1, 0), new Node(1, 1, 1),
				new Node(2, 1, 1), new Node(2, 1, 2), new Node(3, 1, 2), new Node(3, 1, 3));
		assertEquals(java.util.List.of(new Node(0, 1, 0), new Node(3, 1, 3)), PathSmoothing.simplify(g, stairs));
	}

	@Test
	void smoothingKeepsStraightLinesOverOneBlockSteps() {
		TestGrid g = new TestGrid();
		for (int x = 5; x <= 20; x++) for (int z = -3; z <= 3; z++) g.wall(x, 1, z); // meseta de 1 bloque
		Path p = new AStarPathfinder(g, 40_000, 1.6).find(new Node(0, 1, 0), new Node(15, 2, 0), 0.5);
		java.util.List<Node> simplified = PathSmoothing.simplify(g, p.nodes());
		assertTrue(simplified.size() <= 3, "subida de un escalón en línea recta: " + simplified);
	}

	@Test
	void smoothingDoesNotCutThroughWalls() {
		TestGrid g = new TestGrid();
		for (int z = -1; z <= 5; z++) {
			g.wall(3, 1, z);
			g.wall(3, 2, z);
		}
		Path p = new AStarPathfinder(g, 40_000, 1.6).find(new Node(0, 1, 2), new Node(6, 1, 2), 0.5);
		java.util.List<Node> simplified = PathSmoothing.simplify(g, p.nodes());
		for (int i = 1; i < simplified.size(); i++) {
			Node a = simplified.get(i - 1), b = simplified.get(i);
			assertTrue(PathSmoothing.lineWalkable(g, a.x() + 0.5, a.z() + 0.5, a.y(), b.x() + 0.5, b.z() + 0.5, b.y()));
		}
		assertTrue(simplified.size() >= 3, "tiene que rodear la pared: " + simplified);
		assertFalse(PathSmoothing.lineWalkable(g, 0.5, 2.5, 1, 6.5, 2.5, 1));
	}

	@Test
	void smoothingAvoidsCliffEdges() {
		TestGrid g = new TestGrid();
		g.lava.add(TestGrid.k(3, 0, 0)); // hueco con lava en el camino recto
		assertFalse(PathSmoothing.lineWalkable(g, 0.5, 0.5, 1, 6.5, 0.5, 1));
	}
}
