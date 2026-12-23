package dev.stone.solsmod.servertest;

import static dev.stone.solsmod.servertest.ServerTests.check;

import dev.stone.solsmod.ServerRestart;
import dev.stone.solsmod.SolsMod;
import dev.stone.solsmod.restart.RestartDetectorBlock;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.RedstoneLampBlock;
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import net.minecraft.world.level.block.state.BlockState;

/** Restart Detector: a redstone block from 1 minute before a restart, a target block the rest of the time. */
final class RestartDetectorTest {
    private static final String SUB = "detectortest";

    static void register(Map<String, ServerTests.Test> tests) {
        tests.put("restart detector: on from 1 minute before a restart, off when it's cancelled", t -> {
            TestClient c = t.join("Detector");
            t.command("solsmod-sub create " + SUB + " flat");
            t.waitFor("the sub server", () -> sub(t) != null);
            BlockPos seen = t.fromServer(() -> t.player(c).blockPosition().above(5));
            BlockPos far = new BlockPos(8, 110, 8);
            t.onServer(() -> {
                sub(t).setChunkForced(0, 0, true);
                build(t.player(c).level(), seen);
            });
            t.waitFor("the sub server's chunk", () -> sub(t).isPositionEntityTicking(far));
            t.onServer(() -> build(sub(t), far));
            ServerLevel lobby = t.fromServer(() -> t.player(c).level());
            try {
                t.command("restart 64s");
                t.waitFor("62 seconds left", () -> ServerRestart.isWithin(62));
                check(!t.fromServer(() -> on(lobby, seen) || on(sub(t), far)), "it was on more than a minute before the restart");
                check(looks(c, seen, Blocks.TARGET), "a player doesn't see a target block but " + c.block(seen));
                t.waitFor("a minute left", () -> ServerRestart.isWithin(60));
                ServerTests.sleep(1000);
                all(t, lobby, seen, far, true, "a minute before the restart");
                check(looks(c, seen, Blocks.REDSTONE_BLOCK), "a player doesn't see a redstone block but " + c.block(seen));
            } finally {
                t.command("restart cancel");
            }
            t.waitFor("both to turn off", () -> !on(lobby, seen) && !on(sub(t), far));
            ServerTests.sleep(500);
            all(t, lobby, seen, far, false, "after the restart was cancelled");
            check(looks(c, seen, Blocks.TARGET), "a player still sees " + c.block(seen) + " after the restart was cancelled");

            // less than a minute from the start: on right away
            try {
                t.command("restart 40s");
                ServerTests.sleep(1000);
                all(t, lobby, seen, far, true, "right after /restart 40s");
            } finally {
                t.command("restart cancel");
            }
        });

        tests.put("restart detector: turns off after the restart it was on for", t -> {
            BlockPos pos = new BlockPos(1608, 110, 8);
            ServerLevel level = t.server.overworld();
            t.onServer(() -> level.setChunkForced(100, 0, true));
            t.waitFor("the chunk", () -> level.isPositionEntityTicking(pos));
            try {
                t.command("restart 50s");
                t.onServer(() -> build(level, pos));
                t.waitFor("it to turn on", () -> on(level, pos));
                // saved while it's on and loaded without a restart coming up, like the server starting again
                t.onServer(() -> level.setChunkForced(100, 0, false));
                t.waitFor("the chunk to unload", () -> level.getChunkSource().getChunkNow(100, 0) == null);
            } finally {
                t.command("restart cancel");
            }
            t.onServer(() -> {
                level.getChunk(100, 0);
                check(on(level, pos), "it wasn't saved while it was on");
                level.setChunkForced(100, 0, true);
            });
            t.waitFor("it to turn off", () -> !on(level, pos) && !lamp(level, pos));
        });

        tests.put("restart detector: works after a piston moved it, and drops itself", t -> {
            BlockPos pos = new BlockPos(8, 140, 8);
            ServerLevel level = t.server.overworld();
            t.onServer(() -> level.setChunkForced(0, 0, true));
            t.waitFor("the chunk", () -> level.isPositionEntityTicking(pos));
            t.onServer(() -> {
                level.setBlockAndUpdate(pos, SolsMod.RESTART_DETECTOR.defaultBlockState());
                level.setBlockAndUpdate(pos.west(), Blocks.PISTON.defaultBlockState().setValue(PistonBaseBlock.FACING, Direction.EAST));
                level.setBlockAndUpdate(pos.west(2), Blocks.REDSTONE_BLOCK.defaultBlockState());
            });
            t.waitFor("the piston to move it", () -> level.getBlockState(pos.east()).is(SolsMod.RESTART_DETECTOR));
            try {
                t.command("restart 40s");
                t.waitFor("it to turn on", () -> on(level, pos.east()));
            } finally {
                t.command("restart cancel");
            }
            t.waitFor("it to turn off", () -> !on(level, pos.east()));
            List<ItemStack> drops = t.fromServer(() -> Block.getDrops(level.getBlockState(pos.east()), level, pos.east(), null));
            check(drops.size() == 1 && drops.getFirst().is(SolsMod.RESTART_DETECTOR_ITEM), "it drops " + drops);
        });
    }

    /** A detector with a lamp on it. */
    private static void build(ServerLevel level, BlockPos pos) {
        level.setBlockAndUpdate(pos, SolsMod.RESTART_DETECTOR.defaultBlockState());
        level.setBlockAndUpdate(pos.above(), Blocks.REDSTONE_LAMP.defaultBlockState());
    }

    private static void all(ServerTests t, ServerLevel lobby, BlockPos seen, BlockPos far, boolean on, String when) {
        t.onServer(() -> {
            check(on(lobby, seen) == on, "the detector in the lobby is " + (on ? "off " : "on ") + when);
            check(on(sub(t), far) == on, "the detector in a sub server is " + (on ? "off " : "on ") + when);
            check(lamp(lobby, seen) == on && lamp(sub(t), far) == on, "a lamp on a detector is " + (on ? "off " : "on ") + when);
        });
    }

    private static boolean on(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        return state.is(SolsMod.RESTART_DETECTOR) && state.getValue(RestartDetectorBlock.POWERED);
    }

    private static boolean lamp(ServerLevel level, BlockPos detector) {
        return level.getBlockState(detector.above()).getValue(RedstoneLampBlock.LIT);
    }

    private static boolean looks(TestClient c, BlockPos pos, Block block) {
        return c.block(pos) != null && c.block(pos).is(block);
    }

    private static ServerLevel sub(ServerTests t) {
        for (ServerLevel l : t.server.getAllLevels()) {
            if (l.dimension().identifier().toString().equals("solsmod:sub_" + SUB)) {
                return l;
            }
        }
        return null;
    }

    private RestartDetectorTest() {
    }
}
