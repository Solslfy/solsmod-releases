package dev.stone.solsmod;

import com.zack858.orbitalstrikewemmbu.OrbitalStrikeWemmbuMod;
import net.minecraft.core.BlockPos;
import net.minecraft.world.Container;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

public interface ItemPassMemory {
    int HOLD = 8;
    int BLINK = 4;

    long solsmod$lastHad();

    void solsmod$setLastHad(long var1);

    /** When the blink ends, or -1. Starts at 0, so a comparator that was off for a blink when the server stopped looks again. */
    long solsmod$blinkUntil();

    void solsmod$setBlinkUntil(long var1);

    private static boolean blinkOn() {
        return OrbitalStrikeWemmbuMod.getConfig().isHopperBlink();
    }

    static void tick(Level level, BlockPos pos, BlockState state, Container c, ItemPassMemory mem) {
        long now = level.getGameTime();
        if (mem.solsmod$blinkUntil() >= 0L && now >= mem.solsmod$blinkUntil()) {
            mem.solsmod$setBlinkUntil(-1L);
            level.updateNeighbourForOutputSignal(pos, state.getBlock());
        }

        if (!c.isEmpty()) {
            long last = mem.solsmod$lastHad();
            if (blinkOn()
                && FastHoppers.isFast(level, pos)
                && last >= 0L
                && now - last > 1L
                && now - last < 8L
                && mem.solsmod$blinkUntil() < 0L) {
                mem.solsmod$setBlinkUntil(now + 4L);
                mem.solsmod$setLastHad(now + 4L);
                level.updateNeighbourForOutputSignal(pos, state.getBlock());
                return;
            }

            if (last <= now) {
                mem.solsmod$setLastHad(now);
            }
        } else if (mem.solsmod$lastHad() >= 0L && now - mem.solsmod$lastHad() >= 8L) {
            mem.solsmod$setLastHad(-1L);
            level.updateNeighbourForOutputSignal(pos, state.getBlock());
        }
    }

    /**
     * After a hopper passed an item on: if it blinks for its comparator, the comparator reads 0 for {@link #BLINK}
     * ticks, so each item that goes through is its own pulse. Also when that was its last item: the next one often
     * comes in within the same tick, before the comparator has seen the hopper empty.
     */
    static void afterPush(Level level, BlockPos pos, ItemPassMemory mem) {
        if (FastHoppers.blinksForComparator(level, pos)) {
            mem.solsmod$setBlinkUntil(level.getGameTime() + BLINK);
            level.updateNeighbourForOutputSignal(pos, level.getBlockState(pos).getBlock());
        }
    }

    static void afterMove(Level level, Container c, ItemPassMemory mem) {
        if (!c.isEmpty() && mem.solsmod$lastHad() <= level.getGameTime()) {
            mem.solsmod$setLastHad(level.getGameTime());
        }
    }

    /**
     * For blocks that pass items straight through by design (the Auto Dropper fires an item the moment it gets one):
     * a comparator reads 1 for a moment after each item, whatever is around it, since the item is usually gone before
     * the comparator looks.
     */
    static int signalAlways(Level level, int real, Object be) {
        return real == 0
                && be instanceof ItemPassMemory mem
                && mem.solsmod$lastHad() >= 0L
                && level.getGameTime() - mem.solsmod$lastHad() < 8L
                && level.getGameTime() - mem.solsmod$lastHad() > -8L
            ? 1
            : real;
    }

    static int signal(Level level, int real, Object be) {
        if (be instanceof ItemPassMemory m
            && m.solsmod$blinkUntil() >= 0L
            && level.getGameTime() < m.solsmod$blinkUntil()
            && be instanceof net.minecraft.world.level.block.entity.BlockEntity b
            && (FastHoppers.isFast(level, b.getBlockPos()) || FastHoppers.blinksForComparator(level, b.getBlockPos()))) {
            return 0;
        } else {
            return real == 0
                    && be instanceof ItemPassMemory mem
                    && mem.solsmod$lastHad() >= 0L
                    && level.getGameTime() - mem.solsmod$lastHad() < 8L
                    && level.getGameTime() - mem.solsmod$lastHad() > -8L
                    && be instanceof net.minecraft.world.level.block.entity.BlockEntity b2 && FastHoppers.isFast(level, b2.getBlockPos())
                ? 1
                : real;
        }
    }
}
