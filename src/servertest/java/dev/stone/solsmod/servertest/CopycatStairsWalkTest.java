package dev.stone.solsmod.servertest;

import static dev.stone.solsmod.servertest.ServerTests.check;

import dev.stone.solsmod.SolsMod;
import dev.stone.solsmod.copycat.CopycatTrapdoorBlockEntity;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/** Copycat stairs can be walked up like any stairs by players without Solsmod, whatever they copy. */
final class CopycatStairsWalkTest {
    static void register(Map<String, ServerTests.Test> tests) {
        for (boolean pack : List.of(true, false)) {
            tests.put("copycat stairs: walked up like stairs" + (pack ? " with the resource pack" : " without the resource pack"), t -> walk(t, pack));
        }
    }

    private static void walk(ServerTests t, boolean pack) {
        TestClient c = t.join(pack ? "StairPack" : "StairPlain", pack);
        t.safe(c);
        ServerLevel level = t.fromServer(() -> t.player(c).level());
        BlockPos start = t.fromServer(() -> t.player(c).blockPosition().offset(3, 6, 3));
        List<BlockPos> all = BlockPos.betweenClosedStream(start.offset(-1, -1, -1), start.offset(8, 4, 3)).map(BlockPos::immutable).toList();
        Block[] copies = {null, Blocks.STONE_BRICKS, Blocks.OBSIDIAN};
        try {
            for (Block copied : copies) {
                BlockState state = SolsMod.COPYCAT_STAIRS.defaultBlockState().setValue(StairBlock.FACING, Direction.EAST);
                t.onServer(() -> {
                    all.forEach(pos -> level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS));
                    level.setBlock(start.below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
                    for (int i = 0; i < 3; i++) {
                        BlockPos pos = start.offset(i + 1, i, 0);
                        level.setBlock(pos, state, Block.UPDATE_ALL);
                        if (copied != null) {
                            ((CopycatTrapdoorBlockEntity)level.getBlockEntity(pos)).setCopied(copied.defaultBlockState());
                        }
                    }
                });
                ServerTests.sleep(1500);
                Vec3 at = new Vec3(start.getX() + 0.5, start.getY(), start.getZ() + 0.5);
                t.onServer(() -> t.player(c).teleportTo(at.x, at.y, at.z));
                t.waitFor("the player to be there", () -> c.position().distanceTo(at) < 0.01);
                for (int i = 0; i < 3; i++) {
                    BlockPos pos = start.offset(i + 1, i, 0);
                    BlockState seen = c.block(pos);
                    check(seen.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO).toAabbs().equals(state.getShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO).toAabbs()),
                        "stairs copying " + copied + " have another shape: " + seen);
                    // the way the game steps up: against the edge, up half a block, on
                    for (double half : new double[]{0.0, 0.5}) {
                        Vec3 edge = new Vec3(pos.getX() + half - 0.3 - 1.0E-6, pos.getY() + half, pos.getZ() + 0.5);
                        check(c.walk(edge), "put back at the foot of step " + i + " (" + half + ") copying " + copied);
                        check(c.walk(edge.add(0, 0.5, 0)) && c.walk(edge.add(0.1, 0.5, 0)), "put back on step " + i + " (" + half + ") copying " + copied);
                    }
                }
            }
        } finally {
            t.onServer(() -> all.forEach(pos -> level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS)));
        }
    }

    private CopycatStairsWalkTest() {
    }
}
