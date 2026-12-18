package dev.stone.solsmod;

import com.zack858.orbitalstrikewemmbu.OrbitalStrikeWemmbuMod;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ComparatorBlock;
import net.minecraft.world.level.block.state.BlockState;

/**
 * "Smart" fast hoppers: hoppers move items every tick (8x vanilla) for plain item transport, but any hopper that is
 * part of redstone keeps vanilla speed, so dropper/hopper loops, comparator clocks and sorters work like vanilla.
 * A hopper counts as redstone when a dropper, dispenser, crafter or comparator touches it, or a comparator reads it
 * through one solid block.
 */
public final class FastHoppers {
    public static boolean isFast(Level level, BlockPos pos) {
        if (level == null || pos == null || !OrbitalStrikeWemmbuMod.getConfig().isFastHoppers()) {
            return false;
        }
        return !partOfRedstone(level, pos);
    }

    private static boolean partOfRedstone(Level level, BlockPos pos) {
        for (Direction d : Direction.values()) {
            BlockPos n = pos.relative(d);
            if (!level.isLoaded(n)) {
                continue;
            }
            BlockState s = level.getBlockState(n);
            if (s.is(Blocks.DROPPER) || s.is(Blocks.DISPENSER) || s.is(Blocks.CRAFTER) || s.getBlock() instanceof ComparatorBlock) {
                return true;
            }
            // a comparator reading the hopper through a solid block
            if (d.getAxis().isHorizontal() && s.isRedstoneConductor(level, n)) {
                BlockPos far = n.relative(d);
                if (level.isLoaded(far)) {
                    BlockState f = level.getBlockState(far);
                    // a comparator reads the block its front faces, so it points back toward the hopper
                    if (f.getBlock() instanceof ComparatorBlock && f.getValue(ComparatorBlock.FACING) == d.getOpposite()) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private FastHoppers() {
    }
}
