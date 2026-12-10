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

/** BlockGrid sobre el ClientLevel (con caché por búsqueda). */
public final class WorldGrid implements BlockGrid {
	private static final Set<Block> DANGER = Set.of(Blocks.LAVA, Blocks.FIRE, Blocks.SOUL_FIRE, Blocks.CACTUS,
			Blocks.MAGMA_BLOCK, Blocks.CAMPFIRE, Blocks.SOUL_CAMPFIRE, Blocks.SWEET_BERRY_BUSH, Blocks.POWDER_SNOW,
			Blocks.COBWEB, Blocks.LAVA_CAULDRON);

	private final ClientLevel level;
	private final BlockPos.MutableBlockPos mut = new BlockPos.MutableBlockPos();
	private final Map<Long, Byte> cache = new HashMap<>();

	private static final byte SOLID = 1, PASSABLE = 2, DANGEROUS = 4, WATER = 8;

	public WorldGrid(ClientLevel level) {
		this.level = level;
	}

	private byte flags(int x, int y, int z) {
		long k = BlockPos.asLong(x, y, z);
		Byte f = cache.get(k);
		if (f != null) return f;
		mut.set(x, y, z);
		BlockState st = level.getBlockState(mut);
		byte r = 0;
		boolean collides = !st.getCollisionShape(level, mut).isEmpty();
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
		return (flags(x, y, z) & SOLID) != 0 && (flags(x, y, z) & DANGEROUS) == 0;
	}

	@Override
	public boolean passable(int x, int y, int z) {
		return (flags(x, y, z) & PASSABLE) != 0;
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
	public boolean loaded(int x, int z) {
		return level.hasChunk(x >> 4, z >> 4);
	}
}
