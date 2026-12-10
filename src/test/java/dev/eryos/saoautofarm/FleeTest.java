package dev.eryos.saoautofarm;

import dev.eryos.saoautofarm.combat.FleePlanner;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class FleeTest {
	private static final Vec3 ME = new Vec3(0.5, 1, 0.5);

	@Test
	void fleesAwayFromSingleThreat() {
		Vec3 threat = new Vec3(5, 1, 0.5); // al este
		Vec3 p = FleePlanner.choose(new PathfinderTest.TestGrid(), ME, 1, List.of(threat), threat, null, 12);
		assertNotNull(p);
		assertTrue(p.x < -8, "debe huir hacia el oeste: " + p);
	}

	@Test
	void avoidsAreaFullOfMobs() {
		Vec3 threat = new Vec3(4, 1, 0.5);   // agresor al este
		// al oeste (la huida "natural") hay un grupo de mobs: mejor huir hacia norte/sur
		List<Vec3> mobs = List.of(threat, new Vec3(-12, 1, 0), new Vec3(-12, 1, 3), new Vec3(-10, 1, -3));
		Vec3 p = FleePlanner.choose(new PathfinderTest.TestGrid(), ME, 1, mobs, threat, null, 12);
		assertNotNull(p);
		assertTrue(Math.abs(p.z - ME.z) > 6, "no debe meterse en el grupo del oeste: " + p);
	}

	@Test
	void neverCrossesNearestMob() {
		// mob muy cerca al oeste y agresor al este: el oeste queda descartado aunque se aleje del agresor
		Vec3 threat = new Vec3(6, 1, 0.5);
		Vec3 nearMob = new Vec3(-3, 1, 0.5);
		Vec3 p = FleePlanner.choose(new PathfinderTest.TestGrid(), ME, 1, List.of(threat, nearMob), threat, null, 12);
		assertNotNull(p);
		assertTrue(Math.abs(p.z - ME.z) > 6, "debe salir hacia un lado: " + p);
	}

	@Test
	void skipsDirectionsWithoutGround() {
		PathfinderTest.TestGrid g = new PathfinderTest.TestGrid();
		for (int x = -30; x <= 30; x++) for (int z = -30; z <= -2; z++) g.lava.add(PathfinderTest.TestGrid.k(x, 0, z));
		Vec3 threat = new Vec3(0.5, 1, 6); // al sur: lo natural sería huir al norte, donde hay lava
		Vec3 p = FleePlanner.choose(g, ME, 1, List.of(threat), threat, null, 12);
		assertNotNull(p);
		assertTrue(p.z > -2, "no puede elegir un punto sobre lava: " + p);
	}
}
