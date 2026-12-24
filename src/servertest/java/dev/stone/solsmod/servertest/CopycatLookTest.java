package dev.stone.solsmod.servertest;

import static dev.stone.solsmod.servertest.ServerTests.check;

import dev.stone.solsmod.SolsMod;
import dev.stone.solsmod.copycat.CopycatTrapdoorBlockEntity;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Copycat stairs and trapdoors for players on another version (or without Solsmod): the copied block, never oak (or anything else) under it. */
final class CopycatLookTest {
    /** How far in front of the oak the copied block has to be. Closer than this they flicker through each other. */
    private static final double IN_FRONT = 0.008;

    static void register(Map<String, ServerTests.Test> tests) {
        // stone bricks and quartz blocks have their own stairs, obsidian doesn't, and bamboo stairs are made of bamboo planks
        for (Block copied : List.of(Blocks.STONE_BRICKS, Blocks.QUARTZ_BLOCK, Blocks.OBSIDIAN, Blocks.BAMBOO_BLOCK, Blocks.GLASS)) {
            tests.put("copycat: the stand-in never shows through " + copied.getName().getString(), t -> covers(t, copied.defaultBlockState(), true));
        }
        tests.put("copycat: the stand-in never shows through Obsidian without the resource pack", t -> covers(t, Blocks.OBSIDIAN.defaultBlockState(), false));
        tests.put("copycat: one that copies nothing isn't oak", t -> covers(t, null, true));
        tests.put("copycat: one that copies nothing isn't oak without the resource pack", t -> covers(t, null, false));
    }

    /** @param copied what they all copy, null for nothing */
    private static void covers(ServerTests t, BlockState copied, boolean pack) {
        TestClient c = t.join("Copycat", pack);
        t.safe(c);
        ServerLevel level = t.fromServer(() -> t.player(c).level());
        BlockPos start = t.fromServer(() -> t.player(c).blockPosition().offset(-8, 6, -8));
        Map<BlockPos, BlockState> placed = new LinkedHashMap<>();
        t.onServer(() -> {
            for (Block block : List.of(SolsMod.COPYCAT_STAIRS, SolsMod.COPYCAT_TRAPDOOR)) {
                for (BlockState state : block.getStateDefinition().getPossibleStates()) {
                    int i = placed.size();
                    BlockPos pos = start.offset(i % 9 * 2, i / 81 * 2, i / 9 % 9 * 2);
                    placed.put(pos, state);
                    level.setBlock(pos, state, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
                    ((CopycatTrapdoorBlockEntity)level.getBlockEntity(pos)).setCopied(copied);
                }
            }
        });
        try {
            looksRight(t, c, placed, copied, "after placing them");
            // like clicking one: the server sends the block again
            t.onServer(() -> placed.forEach((pos, state) -> level.sendBlockUpdated(pos, state, state, Block.UPDATE_ALL)));
            looksRight(t, c, placed, copied, "after the server sent them again");
            // someone who gets them with the chunk instead of as a change
            TestClient later = t.join("Copycat2", pack);
            t.safe(later);
            looksRight(t, later, placed, copied, "for someone who joined later");
            // the material changes and nothing else
            BlockState other = copied == null ? Blocks.OBSIDIAN.defaultBlockState() : null;
            t.onServer(() -> placed.keySet().forEach(pos -> ((CopycatTrapdoorBlockEntity)level.getBlockEntity(pos)).setCopied(other)));
            looksRight(t, c, placed, other, "after what they copy changed");
        } finally {
            t.onServer(() -> placed.keySet().forEach(pos -> level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS)));
        }
    }

    private static void looksRight(ServerTests t, TestClient c, Map<BlockPos, BlockState> placed, BlockState copies, String when) {
        BlockState copied = copies == null ? Blocks.POLISHED_DEEPSLATE.defaultBlockState() : copies;
        Block stairs = copies == null ? Blocks.POLISHED_DEEPSLATE_STAIRS : copied.is(Blocks.STONE_BRICKS) ? Blocks.STONE_BRICK_STAIRS : copied.is(Blocks.QUARTZ_BLOCK) ? Blocks.QUARTZ_STAIRS : null;
        // first the server's turn to send what changed, then however long it takes to arrive: the chunk of someone who just joined can be late
        int sent = t.fromServer(t.server::getTickCount) + 30;
        t.waitFor("the server to send the copycats", () -> t.server.getTickCount() > sent);
        long until = System.currentTimeMillis() + 20000;
        List<String> wrong = wrong(c, placed, copied, stairs);
        while (!wrong.isEmpty() && System.currentTimeMillis() < until) {
            ServerTests.sleep(250);
            wrong = wrong(c, placed, copied, stairs);
        }
        check(wrong.isEmpty(), wrong.size() + " of " + placed.size() + " show the stand-in " + when + ", like " + (wrong.isEmpty() ? "" : wrong.getFirst()));
    }

    private static List<String> wrong(TestClient c, Map<BlockPos, BlockState> placed, BlockState copied, Block stairs) {
        List<String> wrong = new ArrayList<>();
        placed.forEach((pos, state) -> {
            if (stairs != null && state.is(SolsMod.COPYCAT_STAIRS)) {
                // the real stairs in the world itself: nothing under them to flicker, from any distance
                if (!stairs.withPropertiesOf(state).equals(c.block(pos)) || !c.displays(pos).isEmpty()) {
                    wrong.add(state + " is " + c.block(pos) + " with " + c.displays(pos).size() + " displays");
                }
                return;
            }
            BlockState standIn = c.block(pos);
            String shows = showsThrough(c, pos, boxes(state));
            if (standIn == null || !boxes(standIn).equals(boxes(state)) || !likeIt(standIn, copied)) {
                wrong.add(state + " is " + standIn);
            } else if (c.displays(pos).stream().anyMatch(d -> !d.block().equals(copied))) {
                wrong.add(state + " shows " + c.displays(pos));
            } else if (shows != null) {
                wrong.add(state + " at " + shows);
            } else if (c.displays(pos).stream().anyMatch(d -> d.viewRange() < 2.5F)) {
                wrong.add(state + " turns into the stand-in when you're a few chunks away");
            }
        });
        return wrong;
    }

    /** A spot on the outside of the stand-in (drawn as these boxes) that no display is in front of, or null when it's all covered. */
    static String showsThrough(TestClient c, BlockPos pos, List<AABB> standIn) {
        List<AABB> shown = new ArrayList<>();
        for (TestClient.BlockDisplay d : c.displays(pos)) {
            Vec3 at = d.pos().subtract(Vec3.atLowerCornerOf(pos)).add(d.move().x(), d.move().y(), d.move().z());
            for (AABB b : boxes(d.block())) {
                shown.add(new AABB(b.minX * d.scale().x(), b.minY * d.scale().y(), b.minZ * d.scale().z(),
                    b.maxX * d.scale().x(), b.maxY * d.scale().y(), b.maxZ * d.scale().z()).move(at));
            }
        }
        for (AABB b : standIn) {
            for (Direction side : Direction.values()) {
                for (double u = 0.05; u < 1; u += 0.1) {
                    for (double v = 0.05; v < 1; v += 0.1) {
                        Vec3 p = switch (side.getAxis()) {
                            case X -> new Vec3(side == Direction.EAST ? b.maxX : b.minX, b.minY + u * b.getYsize(), b.minZ + v * b.getZsize());
                            case Y -> new Vec3(b.minX + u * b.getXsize(), side == Direction.UP ? b.maxY : b.minY, b.minZ + v * b.getZsize());
                            case Z -> new Vec3(b.minX + u * b.getXsize(), b.minY + v * b.getYsize(), side == Direction.SOUTH ? b.maxZ : b.minZ);
                        };
                        Vec3 front = p.add(side.getStepX() * IN_FRONT, side.getStepY() * IN_FRONT, side.getStepZ() * IN_FRONT);
                        if (standIn.stream().noneMatch(o -> o.contains(front)) && shown.stream().noneMatch(o -> o.contains(front))) {
                            return p + " (" + side + " side)";
                        }
                    }
                }
            }
        }
        return null;
    }

    /** Is the stand-in about as dark or light as what's copied? Never oak, which these blocks look nothing like. */
    private static boolean likeIt(BlockState standIn, BlockState copied) {
        int has = brightness(standIn);
        int want = copied.is(Blocks.GLASS) ? 255 : brightness(copied);
        return !standIn.is(Blocks.OAK_STAIRS) && !standIn.is(Blocks.OAK_TRAPDOOR) && Math.abs(has - want) < 60;
    }

    private static int brightness(BlockState state) {
        int c = state.getBlock().defaultMapColor().col;
        return ((c >> 16 & 255) + (c >> 8 & 255) + (c & 255)) / 3;
    }

    private static List<AABB> boxes(BlockState state) {
        return state.getShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO).toAabbs();
    }

    private CopycatLookTest() {
    }
}
