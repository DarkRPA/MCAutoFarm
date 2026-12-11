package dev.eryos.saoautofarm;

import dev.eryos.saoautofarm.path.AStarPathfinder;
import dev.eryos.saoautofarm.path.Node;
import dev.eryos.saoautofarm.path.Path;
import dev.eryos.saoautofarm.path.PathSmoothing;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Nieve por capas: escalones que se suben andando, saltos de un bloque + nieve y subidas imposibles.
 * Suelo de la rejilla de pruebas en y = 0 (pies en y = 1).
 */
class SnowPathfindingTest {

	/** Muro alto en x = 5 con un único hueco en z = 0 por el que hay que pasar. */
	private static PathfinderTest.TestGrid gridWithGapAtX5() {
		PathfinderTest.TestGrid grid = new PathfinderTest.TestGrid();
		for (int z = -63; z <= 63; z++) {
			if (z == 0) continue;
			for (int y = 1; y <= 4; y++) grid.wall(5, y, z);
		}
		return grid;
	}

	@Test
	void groundedNodeIsTheBlockAboveTheSnow() {
		assertEquals(64, AStarPathfinder.groundedNodeY(64.0), "bloque completo");
		assertEquals(64, AStarPathfinder.groundedNodeY(63.9999999), "imprecisión de coma flotante");
		assertEquals(65, AStarPathfinder.groundedNodeY(64.125), "2 capas de nieve");
		assertEquals(65, AStarPathfinder.groundedNodeY(64.375), "4 capas de nieve (antes daba 64: dentro de la nieve)");
		assertEquals(65, AStarPathfinder.groundedNodeY(64.5), "losa");
		assertEquals(65, AStarPathfinder.groundedNodeY(64.875), "8 capas de nieve");
	}

	@Test
	void blockPlusTwoSnowLayersIsJumpable() {
		PathfinderTest.TestGrid grid = gridWithGapAtX5();
		// en el hueco: un bloque con 2 capas de nieve encima (suelo a 2,125: subida de 1,125)
		grid.wall(5, 1, 0);
		grid.snow(5, 2, 0, 2);
		Path path = new AStarPathfinder(grid, 20_000, 1.6).find(new Node(0, 1, 0), new Node(10, 1, 0), 0.5);
		assertTrue(path.complete(), "1 bloque + 2 capas se salta");
		assertTrue(path.nodes().contains(new Node(5, 3, 0)), "pasa por encima de la nieve");
	}

	@Test
	void blockPlusThreeSnowLayersIsNotJumpable() {
		PathfinderTest.TestGrid grid = gridWithGapAtX5();
		// 1 bloque + 3 capas: subida de 1,25 → imposible, y no hay otro paso
		grid.wall(5, 1, 0);
		grid.snow(5, 2, 0, 3);
		Path path = new AStarPathfinder(grid, 20_000, 1.6).find(new Node(0, 1, 0), new Node(10, 1, 0), 0.5);
		assertFalse(path.complete(), "no se intenta un salto imposible");
	}

	@Test
	void impossibleSnowStepIsWalkedAround() {
		PathfinderTest.TestGrid grid = new PathfinderTest.TestGrid();
		// franja de 1 bloque + 4 capas de nieve en x = 5 salvo en z = 6, donde sólo hay 2 capas sobre el bloque
		for (int z = -63; z <= 63; z++) {
			grid.wall(5, 1, z);
			grid.snow(5, 2, z, z == 6 ? 2 : 4);
		}
		Path path = new AStarPathfinder(grid, 50_000, 1.6).find(new Node(0, 1, 0), new Node(10, 1, 0), 0.5);
		assertTrue(path.complete());
		assertTrue(path.nodes().contains(new Node(5, 3, 6)), "rodea hasta el punto que sí se puede saltar");
	}

	@Test
	void thinSnowIsWalkedUpWithoutHeadroomForAJump() {
		PathfinderTest.TestGrid grid = new PathfinderTest.TestGrid();
		// techo a 3 bloques en el origen: no se puede saltar, pero 3 capas de nieve (0,25) se suben andando
		for (int x = 0; x <= 2; x++) grid.wall(x, 3, 0);
		grid.snow(3, 1, 0, 3);
		for (int z = -1; z <= 1; z += 2) for (int x = 0; x <= 4; x++) for (int y = 1; y <= 4; y++) grid.wall(x, y, z);
		Path path = new AStarPathfinder(grid, 20_000, 1.6).find(new Node(0, 1, 0), new Node(4, 1, 0), 0.5);
		assertTrue(path.complete(), "las capas finas no exigen saltar");
	}

	@Test
	void snowWithVaryingLayersIsOneStraightSegment() {
		PathfinderTest.TestGrid grid = new PathfinderTest.TestGrid();
		// columnas alternas con 3 capas de nieve y sin nieve: cada una cambia de nivel de nodo pero sólo sube 0,25
		for (int x = 1; x <= 12; x += 2) for (int z = -2; z <= 2; z++) grid.snow(x, 1, z, 3);
		assertTrue(PathSmoothing.lineWalkable(grid, 0.5, 0.5, 1, 12.5, 0.5, 1), "escalones de nieve se recorren en recto");
	}

	@Test
	void sameLevelSnowStepThatNeedsAJumpRequiresHeadroom() {
		PathfinderTest.TestGrid grid = new PathfinderTest.TestGrid();
		// mismo nivel de nodo (2) pero de 2 capas (suelo 1,125) a 8 capas (suelo 1,875): sube 0,75 → salto
		grid.snow(0, 1, 0, 2);
		grid.snow(1, 1, 0, 8);
		Node low = new Node(0, 2, 0), high = new Node(1, 2, 0);
		assertTrue(AStarPathfinder.requiresJump(grid, low, high));
		assertFalse(AStarPathfinder.requiresJump(grid, high, low), "bajar no exige saltar");
		grid.wall(0, 4, 0); // techo justo encima de la cabeza en el origen
		for (int z = -1; z <= 1; z += 2) for (int x = -1; x <= 2; x++) for (int y = 1; y <= 4; y++) grid.wall(x, y, z);
		Path path = new AStarPathfinder(grid, 5_000, 1.6).find(low, high, 0.3);
		assertTrue(path.complete(), "se llega dando un rodeo");
		assertTrue(path.nodes().size() > 2, "sin espacio para saltar no se sube directamente");
	}

	@Test
	void waypointOnSnowIsReachedMeasuringFromItsRealFloor() {
		PathfinderTest.TestGrid grid = new PathfinderTest.TestGrid();
		grid.snow(3, 1, 0, 2); // nodo (3,2,0) con el suelo a 1,125
		List<Node> waypoints = List.of(new Node(0, 1, 0), new Node(3, 2, 0), new Node(9, 1, 0));
		// el jugador está de pie sobre la nieve: pies a 1,125, casi un bloque por debajo del nivel del nodo
		assertEquals(1, PathSmoothing.nextWaypointIndex(3.4, 1.125, 0.5, waypoints, 1, 3, 1.5), "midiendo por el nodo no se alcanzaba");
		assertEquals(2, PathSmoothing.nextWaypointIndex(grid, 3.4, 1.125, 0.5, waypoints, 1, 3, 1.5));
	}

	@Test
	void entityOnALedgeIsOnlyReachedAtItsHeight() {
		// pathdebug 11-12 12:57: mob en un saliente a y=70,7 y el bot al pie a y=68. Con ±3 niveles el A* y el
		// ejecutor daban el destino por alcanzado desde abajo y el combate lo volvía a pedir cada tick.
		PathfinderTest.TestGrid grid = new PathfinderTest.TestGrid();
		for (int z = -63; z <= 63; z++) {
			for (int x = 3; x <= 20; x++) {
				int height = Math.min(3, x - 2); // escalones de 1 bloque: x=3 → +1, x=4 → +2, x≥5 → +3
				for (int y = 1; y <= height; y++) grid.wall(x, y, z);
			}
		}
		Node goal = new Node(6, 4, 0); // mob sobre el saliente (+3)
		AStarPathfinder lenient = new AStarPathfinder(grid, 20_000, 1.6);
		Path fromBelow = lenient.find(new Node(0, 1, 0), goal, 4.0, 6.5, 0.5);
		assertTrue(fromBelow.last().y() < 3, "con ±3 niveles basta quedarse abajo");

		AStarPathfinder strict = new AStarPathfinder(grid, 20_000, 1.6);
		strict.setGoalMaxLevelDifference(1);
		Path toTheLedge = strict.find(new Node(0, 1, 0), goal, 4.0, 6.5, 0.5);
		assertTrue(toTheLedge.complete());
		assertTrue(toTheLedge.last().y() >= 3, "sube los escalones hasta la altura del mob");
	}

	@Test
	void ledgeWithOnlyALongDropIsEscapedOnlyInEscapeMode() {
		// pathdebug 11-12 16:01: el jugador en un hueco de una cornisa; a un lado un muro de 2 bloques, al otro una
		// caída de 7 bloques hasta el suelo del destino
		PathfinderTest.TestGrid grid = new PathfinderTest.TestGrid();
		for (int z = -63; z <= 63; z++) {
			for (int y = 1; y <= 7; y++) grid.wall(0, y, z); // columna de la cornisa (suelo del jugador a y=8)
			for (int y = 1; y <= 9; y++) grid.wall(-1, y, z); // muro de 2 bloques por encima del jugador
		}
		Node start = new Node(0, 8, 0);
		Node goal = new Node(8, 1, 0);
		AStarPathfinder normal = new AStarPathfinder(grid, 20_000, 1.6);
		assertFalse(normal.find(start, goal, 1.0, 8.5, 0.5).complete(), "sin caídas con daño no hay salida");

		AStarPathfinder escape = new AStarPathfinder(grid, 20_000, 1.6);
		escape.setMaxDrop(12);
		Path down = escape.find(start, goal, 1.0, 8.5, 0.5);
		assertTrue(down.complete(), "en modo escape salta abajo");
		assertEquals(1, down.nodes().get(1).y(), "un único salto de 7 bloques");
	}

	@Test
	void escapeModeStillPrefersAHarmlessRoute() {
		// misma caída, pero con una escalera de bloques a 6 bloques: mejor rodear que perder vida
		PathfinderTest.TestGrid grid = new PathfinderTest.TestGrid();
		for (int z = -20; z <= 20; z++) for (int y = 1; y <= 7; y++) grid.wall(0, y, z);
		for (int step = 1; step <= 7; step++) for (int y = 1; y <= 7 - step; y++) grid.wall(step, y, 6);
		AStarPathfinder escape = new AStarPathfinder(grid, 50_000, 1.0);
		escape.setMaxDrop(12);
		Path route = escape.find(new Node(0, 8, 0), new Node(8, 1, 0), 1.0, 8.5, 0.5);
		assertTrue(route.complete());
		for (int index = 1; index < route.nodes().size(); index++) {
			int fall = route.nodes().get(index - 1).y() - route.nodes().get(index).y();
			assertTrue(fall <= AStarPathfinder.MAX_DROP, "ninguna caída con daño: " + route.nodes());
		}
	}
}
