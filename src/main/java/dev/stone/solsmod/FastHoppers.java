package dev.stone.solsmod;

import com.zack858.orbitalstrikewemmbu.OrbitalStrikeWemmbuMod;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ComparatorBlock;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.state.BlockState;

/**
 * "Smart" fast hoppers: hoppers move items every tick (8x vanilla) for plain item transport, but any hopper that is
 * part of redstone keeps vanilla speed, so dropper/hopper loops, comparator clocks and sorters work like vanilla.
 * A hopper counts as redstone when a dropper, dispenser, crafter or comparator touches it, or a comparator reads it
 * through one solid block.
 * <p>
 * With hopper-blink on, a hopper that is slow only because a comparator reads it, and that passes items on to a
 * fast hopper or a chest (a hopper in an item line, not a hopper clock), turns its comparator off for a moment after
 * each item it passes on, so every item is a new pulse instead of one long signal while items queue up in it.
 */
public final class FastHoppers {
    public static boolean isFast(Level level, BlockPos pos) {
        if (level == null || pos == null || !OrbitalStrikeWemmbuMod.getConfig().isFastHoppers()) {
            return false;
        }
        return !touchesMachine(level, pos) && !nearComparator(level, pos);
    }

    /** Whether the hopper at pos should blink its comparator after passing an item on (see the class comment). */
    public static boolean blinksForComparator(Level level, BlockPos pos) {
        if (level == null || pos == null) {
            return false;
        }
        var config = OrbitalStrikeWemmbuMod.getConfig();
        if (!config.isFastHoppers() || !config.isHopperBlink() || touchesMachine(level, pos) || !nearComparator(level, pos)) {
            return false;
        }
        BlockState state = level.getBlockState(pos);
        if (!state.hasProperty(HopperBlock.FACING)) {
            return false;
        }
        // passing into another slow hopper (a hopper clock, two hoppers both read by comparators) stays vanilla
        BlockPos target = pos.relative(state.getValue(HopperBlock.FACING));
        return !level.isLoaded(target) || !(level.getBlockState(target).getBlock() instanceof HopperBlock) || isFast(level, target);
    }

    private static boolean touchesMachine(Level level, BlockPos pos) {
        for (Direction d : Direction.values()) {
            BlockPos n = pos.relative(d);
            if (level.isLoaded(n)) {
                BlockState s = level.getBlockState(n);
                if (s.is(Blocks.DROPPER) || s.is(Blocks.DISPENSER) || s.is(Blocks.CRAFTER)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean nearComparator(Level level, BlockPos pos) {
        for (Direction d : Direction.values()) {
            BlockPos n = pos.relative(d);
            if (!level.isLoaded(n)) {
                continue;
            }
            BlockState s = level.getBlockState(n);
            if (s.getBlock() instanceof ComparatorBlock) {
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
