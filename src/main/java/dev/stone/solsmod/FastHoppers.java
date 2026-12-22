package dev.stone.solsmod;

import com.zack858.orbitalstrikewemmbu.OrbitalStrikeWemmbuMod;
import dev.stone.solsmod.sorter.SorterHopperBlock;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.Container;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ComparatorBlock;
import net.minecraft.world.level.block.DispenserBlock;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

/**
 * "Smart" fast hoppers: hoppers move items every tick (8x vanilla) for plain item transport, but any hopper that is
 * part of redstone keeps vanilla speed, so dropper/hopper loops, comparator clocks and sorters work like vanilla.
 * A hopper counts as redstone when a dropper, dispenser, crafter or comparator touches it, a comparator reads it
 * through one solid block, or it passes items to a hopper that passes them straight back (a hopper clock).
 * <p>
 * The hopper below one that a comparator reads leaves the items to it (see {@link #leaveItems}), so each one stays long
 * enough for the comparator to see it.
 * <p>
 * With hopper-blink on, a hopper in an item line that a comparator reads (anything but a clock) turns its comparator
 * off for a moment after each item it passes on, so every item is a new pulse instead of one long signal while more
 * items come in.
 */
public final class FastHoppers {
    public static boolean isFast(Level level, BlockPos pos) {
        if (level == null || pos == null || !OrbitalStrikeWemmbuMod.getConfig().isFastHoppers()) {
            return false;
        }
        return !touchesMachine(level, pos) && !nearComparator(level, pos) && !loopsBack(level, pos);
    }

    /** Whether the hopper at pos should blink its comparator after passing an item on (see the class comment). */
    public static boolean blinksForComparator(Level level, BlockPos pos) {
        return OrbitalStrikeWemmbuMod.getConfig().isHopperBlink() && readInLine(level, pos);
    }

    /** Whether fast hoppers are on and a comparator reads the hopper at pos, which is in an item line (not a clock). */
    private static boolean readInLine(Level level, BlockPos pos) {
        return level != null && pos != null && OrbitalStrikeWemmbuMod.getConfig().isFastHoppers() && nearComparator(level, pos) && !loopsBack(level, pos);
    }

    /**
     * Whether the hopper at pos must not pull items out of the hopper above it: a comparator reads that one and
     * it passes its items down by itself, one at a time. A fast hopper would empty it before the comparator sees anything.
     */
    public static boolean leaveItems(Level level, BlockPos pos) {
        BlockPos above = pos.above();
        BlockState state = level.getBlockState(above);
        if (!(state.getBlock() instanceof HopperBlock) || !state.getValue(HopperBlock.ENABLED)) {
            return false; // a locked hopper passes nothing on, so pulling from it stays vanilla
        }
        // a sorter hopper that points sideways also sends what isn't on its list down
        boolean passesDown = state.getValue(HopperBlock.FACING) == Direction.DOWN || state.getBlock() instanceof SorterHopperBlock;
        return passesDown && level.getBlockEntity(above) instanceof Container c && !c.isEmpty() && readInLine(level, above);
    }

    /** Whether the hopper at pos passes items to a hopper, dropper or other machine that points straight back at it. */
    private static boolean loopsBack(Level level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        if (!state.hasProperty(HopperBlock.FACING)) {
            return false;
        }
        Direction out = state.getValue(HopperBlock.FACING);
        return pointsAt(level, pos.relative(out), out.getOpposite())
            || state.getBlock() instanceof SorterHopperBlock && pointsAt(level, pos.below(), Direction.UP);
    }

    private static boolean pointsAt(Level level, BlockPos pos, Direction back) {
        if (!level.isLoaded(pos)) {
            return false;
        }
        BlockState s = level.getBlockState(pos);
        if (s.getBlock() instanceof HopperBlock) {
            return s.getValue(HopperBlock.FACING) == back;
        }
        return s.getBlock() instanceof DispenserBlock && s.getValue(DispenserBlock.FACING) == back
            || s.is(Blocks.CRAFTER) && s.getValue(BlockStateProperties.ORIENTATION).front() == back;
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
