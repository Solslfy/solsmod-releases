package dev.stone.solsmod.galaxy;

import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

/**
 * Every block of a new planet, worked out from its seed and size alone: the same planet always comes out the same,
 * whichever chunk is made first and on whichever thread. x and z are relative to the planet's middle, y is the height
 * in the world.
 */
abstract class PlanetShape {
    /** The ground's height here in the world, or Integer.MIN_VALUE next to the planet. */
    abstract int top(int x, int z);

    /** The block here, or null for nothing (also in the planet's caves). */
    abstract BlockState at(int x, int worldY, int z);

    /** Is this spot the planet's, also when it's a cave? What's growing never touches it: people dig and build there. */
    abstract boolean covers(int x, int worldY, int z);

    /** What's in the chests of this column's block, or null for most blocks. */
    CompoundTag inside(BlockPos relative) {
        return null;
    }

    /** How many blocks of each ore the planet has. */
    abstract Map<String, Integer> oreCount();

    /** One tree, standing on the ground below `at`. Changing it changes the planets of galaxies that already exist. */
    static void tree(PlanetType type, BlockState log, BlockState leaves, Map<BlockPos, BlockState> grown, BlockPos at, RandomSource random) {
        boolean tall = type.wood.equals("spruce");
        int height = tall ? 6 + random.nextInt(3) : 4 + random.nextInt(3);
        for (int y = height + 1; y >= (tall ? 2 : height - 2); y--) {
            // spruces: a cone in rings; the rest: a round crown
            int down = height + 1 - y;
            int wide = tall ? down == 0 ? 0 : 1 + down % 2 + (down > 4 ? 1 : 0) : down < 2 ? 1 : 2;
            for (int x = -wide; x <= wide; x++) {
                for (int z = -wide; z <= wide; z++) {
                    if (Math.abs(x) == wide && Math.abs(z) == wide && (wide > 0 && (tall || random.nextBoolean()))) {
                        continue;
                    }
                    int fromLog = Math.abs(x) + Math.abs(z) + Math.max(0, y - height + 1);
                    grown.putIfAbsent(at.offset(x, y, z), leaves.setValue(BlockStateProperties.DISTANCE, Math.clamp(fromLog, 1, 6)));
                }
            }
        }
        for (int y = 0; y < height; y++) {
            grown.put(at.above(y), log);
        }
    }

    /** What's left at this spot once the planet has been destroyed: mostly nothing, with some burnt rock drifting around. */
    static BlockState debris(long seed, int x, int y, int z) {
        // clumps of 3 blocks, so it looks like rubble and not like dust
        long h = seed ^ Math.floorDiv(x, 3) * 341873128712L ^ Math.floorDiv(y, 3) * 132897987541L ^ Math.floorDiv(z, 3) * 42317861L;
        h = (h ^ h >>> 30) * 0xBF58476D1CE4E5B9L;
        h = (h ^ h >>> 27) * 0x94D049BB133111EBL;
        h ^= h >>> 31;
        int roll = (int) Math.floorMod(h, 1000L);
        if (roll >= 14 || Math.floorMod(x * 7 + y * 13 + z * 3, 5) == 0) {
            return null;
        }
        return roll < 3 ? Blocks.MAGMA_BLOCK.defaultBlockState() : roll < 8 ? Blocks.BLACKSTONE.defaultBlockState() : Blocks.COBBLED_DEEPSLATE.defaultBlockState();
    }
}
