package dev.eryos.saoautofarm;

import dev.eryos.saoautofarm.path.AStarPathfinder;
import dev.eryos.saoautofarm.path.BlockGrid;
import dev.eryos.saoautofarm.path.Node;
import dev.eryos.saoautofarm.path.Path;
import dev.eryos.saoautofarm.path.PathSmoothing;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class PathfinderTest {
	/** Suelo plano en y=0 (pies en y=1) con bloques sólidos extra. */
	static final class TestGrid implements BlockGrid {
		final Set<Long> solids = new HashSet<>();
		final Set<Long> lava = new HashSet<>();
		final Set<Long> slabs = new HashSet<>();
		/** Altura de colisión de bloques parciales (capas de nieve). */
		final java.util.Map<Long, Double> partialHeights = new java.util.HashMap<>();

		@Override
		public double collisionTop(int x, int y, int z) {
			Double partial = partialHeights.get(k(x, y, z));
			if (partial != null) return partial;
			return slabs.contains(k(x, y, z)) ? 0.5 : 1.0;
		}

		/**
		 * Capas de nieve en el bloque (como vanilla: colisión de (capas - 1) × 2/16; una sola capa no tiene colisión).
		 */
		void snow(int x, int y, int z, int layers) {
			if (layers <= 1) return;
			solids.add(k(x, y, z));
			partialHeights.put(k(x, y, z), (layers - 1) * 0.125);
		}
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

	@Test
	void cannotJumpFromSlabToBlockOneLevelUp() {
		TestGrid g = new TestGrid();
		g.wall(2, 1, 0);
		g.slabs.add(TestGrid.k(2, 1, 0)); // losa: suelo a 1,5
		g.wall(3, 1, 0);
		g.wall(3, 2, 0);                   // bloque: suelo a 3,0
		Node onSlab = new Node(2, 2, 0), onBlock = new Node(3, 3, 0);
		assertFalse(AStarPathfinder.riseReachable(g, onSlab, onBlock), "1,5 bloques no se pueden saltar");
		assertTrue(AStarPathfinder.riseReachable(g, new Node(1, 1, 0), onSlab), "subir a una losa sí");
		assertFalse(PathSmoothing.lineWalkable(g, 2.5, 0.5, 2, 3.5, 0.5, 3));
	}

	@Test
	void neverPlansTwoBlockClimbs() {
		TestGrid g = new TestGrid();
		for (int z = -10; z <= 10; z++) {
			g.wall(5, 1, z);
			g.wall(5, 2, z); // pared de 2 bloques
		}
		for (int z = -10; z <= 10; z++) for (int x = 6; x <= 12; x++) {
			g.wall(x, 1, z);
			g.wall(x, 2, z); // meseta a +2
		}
		Path p = new AStarPathfinder(g, 20_000, 1.6).find(new Node(0, 1, 0), new Node(9, 3, 0), 0.5);
		assertFalse(p.complete(), "no hay forma de subir 2 bloques");
		java.util.List<Node> simplified = PathSmoothing.simplify(g, p.nodes());
		for (int i = 1; i < simplified.size(); i++) {
			assertTrue(simplified.get(i).y() - simplified.get(i - 1).y() <= 1);
		}
	}

	@Test
	void waypointIndexAdvancesWhenIntermediatePointsAreSkipped() {
		// caso real de /saf pathdebug: jugador sobre el punto 6 con el índice congelado en 5 (40 bloques atrás)
		java.util.List<Node> waypoints = java.util.List.of(new Node(705, 61, 39), new Node(742, 61, 38),
				new Node(782, 61, 38), new Node(822, 57, 38), new Node(831, 55, 35), new Node(831, 50, -5),
				new Node(823, 50, -45), new Node(820, 50, -66), new Node(807, 48, -106));
		int next = PathSmoothing.nextWaypointIndex(823.83, 51.18, -44.77, waypoints, 5, 4, 1.5);
		assertEquals(7, next, "el punto 6 está alcanzado: el siguiente es el 7");
		assertEquals(5, PathSmoothing.nextWaypointIndex(831.5, 53, 20, waypoints, 5, 4, 1.5), "a mitad de tramo no avanza");
	}

	@Test
	void goalReachedIsMeasuredFromNodeCenterToExactGoal() {
		// caso real: el A* daba por llegado un nodo a 3,5 bloques reales de un destino con radio 4 - 0,7
		TestGrid g = new TestGrid();
		double goalX = 791.0 - 780, goalZ = -62.0 + 70; // destino exacto trasladado a la rejilla de prueba
		Path p = new AStarPathfinder(g, 10_000, 1.6).find(new Node(15, 1, 9), new Node(11, 1, 8), 3.3, goalX, goalZ);
		assertTrue(p.complete());
		Node last = p.last();
		assertTrue(Math.hypot(last.x() + 0.5 - goalX, last.z() + 0.5 - goalZ) <= 3.3, "el último nodo está dentro del radio real");
	}

	@Test
	void steepStaircaseIsNotOneStraightSegment() {
		TestGrid g = new TestGrid();
		// escalera: cada bloque hacia +x sube 1 (columna x tiene suelo hasta y = x)
		for (int x = 1; x <= 4; x++) for (int y = 1; y <= x; y++) for (int z = -2; z <= 2; z++) g.wall(x, y, z);
		assertFalse(PathSmoothing.lineWalkable(g, 0.5, 0.5, 1, 4.5, 0.5, 5), "4 escalones seguidos no van en un tramo");
		assertTrue(PathSmoothing.lineWalkable(g, 0.5, 0.5, 1, 1.5, 0.5, 2), "un escalón sí");
	}

	@Test
	void stairWaypointsAboveThePlayerAreNotSkipped() {
		// caso real (pathdebug 21:04): al pie de una escalera el índice saltaba al punto 6, 4 bloques más arriba,
		// porque el tramo 4→5 "ya se había pasado" en horizontal; el bot iba recto contra una pared de 2.
		List<Node> stairs = List.of(new Node(828, 51, -199), new Node(827, 52, -199), new Node(827, 53, -200),
				new Node(826, 54, -200), new Node(826, 55, -201), new Node(827, 55, -201), new Node(827, 56, -202));
		int next = PathSmoothing.nextWaypointIndex(828.3, 51.0, -198.7, stairs, 1, 7, 1.5);
		assertEquals(1, next, "el siguiente punto sigue siendo el primer escalón");
		assertEquals(2, PathSmoothing.nextWaypointIndex(827.5, 52.0, -198.6, stairs, 1, 7, 1.5), "subido al escalón");
	}
}
