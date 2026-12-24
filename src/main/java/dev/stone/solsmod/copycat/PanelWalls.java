package dev.stone.solsmod.copycat;

import dev.stone.solsmod.SolsPolymer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import org.jspecify.annotations.Nullable;

/**
 * Panels that players without Solsmod can see but whose game lets them walk through: no vanilla block has a thin solid
 * wall and anything else, or a ceiling as thin as a panel. The server doesn't let them cross those.
 */
public final class PanelWalls {
    /** Touching a panel isn't crossing it. The game allows itself the same. */
    private static final double TOUCHING = 1.0E-5;

    /** The player without Solsmod whose game moves this entity (themselves, or what they ride and steer), if there is one. */
    @Nullable
    static ServerPlayer mover(@Nullable Entity entity) {
        return entity != null && (entity instanceof ServerPlayer ? entity : entity.getControllingPassenger()) instanceof ServerPlayer player
            && SolsPolymer.seesStandIns(player) ? player : null;
    }

    /** Is this side of the panel something the vanilla stand-in isn't solid for? */
    public static boolean open(BlockState state, Direction side) {
        return CopycatPanelBlock.has(state, side) && side != Direction.DOWN
            && !(CopycatPanelBlock.has(state, Direction.UP) && CopycatPanelBlock.has(state, Direction.DOWN))
            && (side == Direction.UP || CopycatPanelBlock.count(state) > 1);
    }

    /** Would going from one place to the other take this entity through a panel it can't be stopped by on the player's screen? */
    public static boolean crosses(LevelReader level, Entity entity, AABB from, AABB to) {
        if (mover(entity) == null) {
            return false;
        }
        AABB before = from.deflate(TOUCHING);
        AABB after = to.deflate(TOUCHING);
        for (BlockPos pos : BlockPos.betweenClosed(before.minmax(after))) {
            // never load a chunk for this
            BlockGetter chunk = level.getChunkForCollisions(pos.getX() >> 4, pos.getZ() >> 4);
            BlockState state = chunk == null ? null : chunk.getBlockState(pos);
            if (state != null && state.getBlock() instanceof CopycatPanelBlock) {
                for (Direction side : Direction.values()) {
                    if (open(state, side) && crosses(before.move(-pos.getX(), -pos.getY(), -pos.getZ()), after.move(-pos.getX(), -pos.getY(), -pos.getZ()), side)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /** The same for one side of the block at 0, 0, 0. */
    private static boolean crosses(AABB before, AABB after, Direction side) {
        if (before.minY >= 1.0) {
            // coming down on top of it: put back up there they'd only fall again, over and over, and never get off it
            return false;
        }
        Direction.Axis axis = side.getAxis();
        double wall = side.getAxisDirection() == Direction.AxisDirection.POSITIVE ? 1.0 : 0.0;
        if (in(before, axis, wall) && beside(before, axis)) {
            return false; // already in it (it was placed there): let them out
        }
        if (in(after, axis, wall)) {
            return beside(after, axis);
        }
        boolean up = before.max(axis) <= wall && after.min(axis) >= wall;
        if (!up && !(before.min(axis) >= wall && after.max(axis) <= wall)) {
            return false;
        }
        // so fast that it's past it already: where was it while it went through?
        double moved = after.min(axis) - before.min(axis);
        double in = (wall - (up ? before.max(axis) : before.min(axis))) / moved;
        double out = (wall - (up ? before.min(axis) : before.max(axis))) / moved;
        return beside(at(before, after, in).minmax(at(before, after, out)), axis);
    }

    private static boolean in(AABB box, Direction.Axis axis, double wall) {
        return box.min(axis) < wall && box.max(axis) > wall;
    }

    /** Is the box in line with the block, looking along this axis? */
    private static boolean beside(AABB box, Direction.Axis axis) {
        for (Direction.Axis other : Direction.Axis.values()) {
            if (other != axis && (box.max(other) <= 0.0 || box.min(other) >= 1.0)) {
                return false;
            }
        }
        return true;
    }

    private static AABB at(AABB before, AABB after, double part) {
        return before.move((after.minX - before.minX) * part, (after.minY - before.minY) * part, (after.minZ - before.minZ) * part);
    }

    private PanelWalls() {
    }
}
