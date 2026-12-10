package dev.eryos.saoautofarm.path;

import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/**
 * BlockGrid sobre el ClientLevel (con caché por búsqueda). Los bloques de más de un bloque de alto (vallas, muros,
 * puertas de valla) no se pueden saltar: no se puede estar encima y bloquean también el bloque de arriba.
 */
public final class WorldGrid implements BlockGrid {
	private static final Set<Block> DANGER = Set.of(Blocks.LAVA, Blocks.FIRE, Blocks.SOUL_FIRE, Blocks.CACTUS,
			Blocks.MAGMA_BLOCK, Blocks.CAMPFIRE, Blocks.SOUL_CAMPFIRE, Blocks.SWEET_BERRY_BUSH, Blocks.POWDER_SNOW,
			Blocks.COBWEB, Blocks.LAVA_CAULDRON);

	private final ClientLevel level;
	private final BlockPos.MutableBlockPos mut = new BlockPos.MutableBlockPos();
	private final Map<Long, Byte> cache = new HashMap<>();
	private final Map<Long, Double> collisionTops = new HashMap<>();
	/** Bloques donde el jugador se ha atascado: se tratan como obstáculos. */
	private final Set<Long> blocked;
	/** Puntos a evitar (mobs al huir): pasar cerca de ellos cuesta más. */
	private final java.util.List<net.minecraft.world.phys.Vec3> avoidPoints;
	private final double avoidRadius;
	/** Coste extra por bloque de cercanía a un punto a evitar. */
	private static final double AVOID_COST_PER_BLOCK = 1.5;

	private static final byte SOLID = 1, PASSABLE = 2, DANGEROUS = 4, WATER = 8, TALL = 16;

	public WorldGrid(ClientLevel level) {
		this(level, Set.of());
	}

	/**
	 * @param level Mundo del cliente
	 * @param blocked Posiciones ({@link BlockPos#asLong}) a tratar como obstáculo; se copia el conjunto
	 */
	public WorldGrid(ClientLevel level, Set<Long> blocked) {
		this(level, blocked, java.util.List.of(), 0);
	}

	/**
	 * @param level Mundo del cliente
	 * @param blocked Posiciones a tratar como obstáculo
	 * @param avoidPoints Puntos a rodear (se copia la lista)
	 * @param avoidRadius Radio alrededor de cada punto en el que pasar es más caro
	 */
	public WorldGrid(ClientLevel level, Set<Long> blocked, java.util.List<net.minecraft.world.phys.Vec3> avoidPoints, double avoidRadius) {
		this.level = level;
		this.blocked = Set.copyOf(blocked);
		this.avoidPoints = java.util.List.copyOf(avoidPoints);
		this.avoidRadius = avoidRadius;
	}

	@Override
	public double extraCost(int x, int y, int z) {
		double cost = 0;
		for (net.minecraft.world.phys.Vec3 point : avoidPoints) {
			double distance = Math.hypot(x + 0.5 - point.x, z + 0.5 - point.z);
			if (distance < avoidRadius) cost += (avoidRadius - distance) * AVOID_COST_PER_BLOCK;
		}
		return cost;
	}

	private byte flags(int x, int y, int z) {
		long k = BlockPos.asLong(x, y, z);
		Byte f = cache.get(k);
		if (f != null) return f;
		mut.set(x, y, z);
		BlockState st = level.getBlockState(mut);
		byte r = 0;
		var shape = st.getCollisionShape(level, mut);
		boolean collides = !shape.isEmpty();
		double top = collides ? shape.max(net.minecraft.core.Direction.Axis.Y) : 0.0;
		collisionTops.put(k, top);
		if (top > 1.0) r |= TALL; // valla, muro...
		boolean danger = DANGER.contains(st.getBlock()) || st.getFluidState().is(FluidTags.LAVA);
		if (collides) r |= SOLID;
		if (danger) r |= DANGEROUS;
		if (st.getFluidState().is(FluidTags.WATER)) r |= WATER;
		if (!collides && !danger) r |= PASSABLE;
		cache.put(k, r);
		return r;
	}

	@Override
	public boolean solid(int x, int y, int z) {
		byte f = flags(x, y, z);
		return (f & SOLID) != 0 && (f & DANGEROUS) == 0 && (f & TALL) == 0;
	}

	@Override
	public boolean passable(int x, int y, int z) {
		if ((flags(x, y, z) & PASSABLE) == 0) return false;
		if ((flags(x, y - 1, z) & TALL) != 0) return false; // la valla de abajo sobresale a este bloque
		return !blocked.contains(BlockPos.asLong(x, y, z));
	}

	@Override
	public boolean dangerous(int x, int y, int z) {
		return (flags(x, y, z) & DANGEROUS) != 0;
	}

	@Override
	public boolean water(int x, int y, int z) {
		return (flags(x, y, z) & WATER) != 0;
	}

	@Override
	public double collisionTop(int x, int y, int z) {
		flags(x, y, z);
		return collisionTops.get(BlockPos.asLong(x, y, z));
	}

	@Override
	public boolean loaded(int x, int z) {
		return level.hasChunk(x >> 4, z >> 4);
	}
}
