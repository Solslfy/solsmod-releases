package dev.stone.solsmod.servertest;

import static dev.stone.solsmod.servertest.ServerTests.check;

import dev.stone.solsmod.SolsMod;
import dev.stone.solsmod.copycat.CopycatPanelBlock;
import dev.stone.solsmod.copycat.CopycatPanelBlockEntity;
import dev.stone.solsmod.copycat.PanelWalls;
import eu.pb4.polymer.resourcepack.api.PolymerResourcePackUtils;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.Pose;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/** Copycat panels for players without Solsmod: thin, solid and in the way of nothing else, with and without the resource pack. */
final class CopycatPanelTest {
    /** Vanilla draws vines and the walls of a moss carpet this far from the block's side, thinner than you can click them. */
    private static final double DRAWN = 0.1 / 16.0;

    static void register(Map<String, ServerTests.Test> tests) {
        tests.put("copycat panel: a carpet in its colour under one you can look through", CopycatPanelTest::carpet);
        for (boolean pack : List.of(true, false)) {
            String who = pack ? " with the resource pack" : " without the resource pack";
            tests.put("copycat panel: thin on every side" + who, t -> thin(t, pack));
            tests.put("copycat panel: walking in a panelled corner" + who, t -> walk(t, pack));
        }
    }

    /** Grey moss showed through glass and leaves. */
    private static void carpet(ServerTests t) {
        TestClient c = join(t, true);
        ServerLevel level = t.fromServer(() -> t.player(c).level());
        BlockPos pos = t.fromServer(() -> t.player(c).blockPosition().offset(2, 6, 2));
        try {
            for (var e : Map.of(Blocks.GLASS, "white_carpet", Blocks.OAK_LEAVES, "moss_carpet", Blocks.STONE_BRICKS, "pale_moss_carpet").entrySet()) {
                t.onServer(() -> {
                    level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
                    place(level, pos, panel(Direction.DOWN));
                    ((CopycatPanelBlockEntity)level.getBlockEntity(pos)).setCopied(Direction.DOWN, e.getKey().defaultBlockState());
                });
                t.waitFor("a " + e.getValue() + " under " + e.getKey(), () -> c.block(pos) != null
                    && BuiltInRegistries.BLOCK.getKey(c.block(pos).getBlock()).getPath().equals(e.getValue()));
            }
        } finally {
            t.onServer(() -> level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS));
        }
    }

    private static TestClient join(ServerTests t, boolean pack) {
        TestClient c = t.join(pack ? "PanelPack" : "PanelPlain", pack);
        t.safe(c);
        check(t.fromServer(() -> PolymerResourcePackUtils.hasMainPack(t.player(c).connection)) == pack, "the server has the pack wrong");
        return c;
    }

    static BlockState panel(Direction... sides) {
        BlockState state = SolsMod.COPYCAT_PANEL.defaultBlockState().setValue(CopycatPanelBlock.SIDE.get(Direction.DOWN), false);
        for (Direction d : sides) {
            state = state.setValue(CopycatPanelBlock.SIDE.get(d), true).setValue(CopycatPanelBlock.COPIED.get(d), true);
        }
        return state;
    }

    static void place(ServerLevel level, BlockPos pos, BlockState state) {
        level.setBlock(pos, state, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        if (level.getBlockEntity(pos) instanceof CopycatPanelBlockEntity be) {
            for (Direction d : Direction.values()) {
                if (CopycatPanelBlock.has(state, d)) {
                    be.setCopied(d, Blocks.STONE_BRICKS.defaultBlockState());
                }
            }
        }
    }

    private static void thin(ServerTests t, boolean pack) {
        TestClient c = join(t, pack);
        ServerLevel level = t.fromServer(() -> t.player(c).level());
        BlockPos start = t.fromServer(() -> t.player(c).blockPosition().offset(-8, 6, -8));
        Map<BlockPos, BlockState> placed = new LinkedHashMap<>();
        for (int sides = 1; sides < 64; sides++) {
            int bits = sides;
            placed.put(start.offset(sides % 8 * 2, 0, sides / 8 * 2),
                panel(java.util.Arrays.stream(Direction.values()).filter(d -> (bits >> d.ordinal() & 1) == 1).toArray(Direction[]::new)));
        }
        t.onServer(() -> placed.forEach((pos, state) -> place(level, pos, state)));
        try {
            t.waitFor("the panels to show", () -> placed.entrySet().stream().allMatch(e -> c.block(e.getKey()) != null
                && c.displays(e.getKey()).size() == CopycatPanelBlock.count(e.getValue())
                && c.displays(e.getKey()).stream().noneMatch(d -> d.block().isAir())));
            ServerTests.sleep(500);
            List<String> wrong = new ArrayList<>();
            placed.forEach((pos, state) -> {
                String why = wrong(c, pos, state, pack);
                if (why != null) {
                    wrong.add(state + " (seen as " + c.block(pos) + "): " + why);
                }
            });
            check(wrong.isEmpty(), wrong.size() + " of " + placed.size() + " are wrong, like " + (wrong.isEmpty() ? "" : wrong.getFirst()));
        } finally {
            t.onServer(() -> placed.keySet().forEach(pos -> level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS)));
        }
    }

    private static String wrong(TestClient c, BlockPos pos, BlockState state, boolean pack) {
        BlockState seen = c.block(pos);
        boolean floor = CopycatPanelBlock.has(state, Direction.DOWN);
        boolean ceiling = CopycatPanelBlock.has(state, Direction.UP);
        if (floor && ceiling) {
            return null; // nobody fits in there
        }
        VoxelShape solid = seen.getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
        double thick = 3.0 / 16.0;
        if (solid.toAabbs().stream().anyMatch(b -> b.intersects(new AABB(thick, thick, thick, 1 - thick, 1 - thick, 1 - thick)))) {
            return "it's solid in the middle";
        }
        for (Direction d : Direction.values()) {
            boolean has = CopycatPanelBlock.has(state, d);
            boolean solidHere = covers(solid, d);
            if (solidHere && !has) {
                return "it's solid on the " + d + " side";
            } else if (!solidHere && has && !PanelWalls.open(state, d)) {
                return "it isn't solid on the " + d + " side";
            } else if (has != covers(seen.getShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO), d)) {
                return "the " + d + " side " + (has ? "can't" : "can") + " be clicked";
            }
        }
        boolean invisible = seen.is(Blocks.IRON_TRAPDOOR) && seen.getValue(TrapDoorBlock.POWERED);
        if (invisible) {
            return !pack ? "an iron trapdoor shows that's only invisible with the pack" : null;
        }
        List<AABB> drawn = seen.is(Blocks.IRON_TRAPDOOR) ? solid.toAabbs() : new ArrayList<>(solid.toAabbs());
        if (!seen.is(Blocks.IRON_TRAPDOOR)) {
            for (Direction d : Direction.values()) {
                if (d != Direction.DOWN && covers(seen.getShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO), d)) {
                    drawn.add(new AABB(d == Direction.EAST ? 1 - DRAWN : 0, d == Direction.UP ? 1 - DRAWN : 0, d == Direction.SOUTH ? 1 - DRAWN : 0,
                        d == Direction.WEST ? DRAWN : 1, 1, d == Direction.NORTH ? DRAWN : 1));
                }
            }
        }
        String shows = CopycatLookTest.showsThrough(c, pos, drawn);
        return shows == null ? null : "the stand-in shows at " + shows;
    }

    /** Is this whole side of the block filled? */
    private static boolean covers(VoxelShape shape, Direction side) {
        Vec3 at = new Vec3(0.5, 0.5, 0.5).add(side.getUnitVec3().scale(0.499));
        double a = side.getAxis() == Direction.Axis.X ? 0 : 0.3;
        double b = side.getAxis() == Direction.Axis.Y ? 0 : 0.3;
        double c = side.getAxis() == Direction.Axis.Z ? 0 : 0.3;
        return shape.toAabbs().stream().anyMatch(box -> box.contains(at.add(a, b, c)) && box.contains(at.subtract(a, b, c)));
    }

    /** Two blocks of floor and wall panels, only the first with a real wall behind it. */
    private static void walk(ServerTests t, boolean pack) {
        TestClient c = join(t, pack);
        ServerLevel level = t.fromServer(() -> t.player(c).level());
        BlockPos corner = t.fromServer(() -> t.player(c).blockPosition().offset(3, 6, 3));
        List<BlockPos> all = BlockPos.betweenClosedStream(corner.offset(-2, -1, -2), corner.offset(3, 2, 3)).map(BlockPos::immutable).toList();
        t.onServer(() -> {
            all.forEach(pos -> level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS));
            for (int x = 0; x < 2; x++) {
                for (int y = 0; y < 2; y++) {
                    level.setBlock(corner.offset(x, y, -1), (x == 0 ? Blocks.STONE : Blocks.AIR).defaultBlockState(), Block.UPDATE_CLIENTS);
                    BlockPos pos = corner.offset(x, y, 0);
                    // the floor and the ceiling of a room two blocks high
                    place(level, pos, y == 0 ? panel(Direction.DOWN, Direction.NORTH) : panel(Direction.UP, Direction.NORTH, Direction.WEST));
                }
                level.setBlock(corner.offset(x, -1, 0), Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
            level.setBlock(corner.offset(-1, 1, 0), Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
        });
        try {
            t.waitFor("the panels to show", () -> c.block(corner) != null && c.block(corner.offset(1, 1, 0)) != null);
            double floor = corner.getY() + c.block(corner).getCollisionShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO).max(Direction.Axis.Y);
            check(floor < corner.getY() + 0.2, "you stand " + (floor - corner.getY()) + " above the floor");
            Vec3 middle = new Vec3(corner.getX() + 0.5, floor, corner.getZ() + 0.5);
            Vec3 against = new Vec3(corner.getX() + 0.5, floor, corner.getZ() + (double)(0.6F / 2.0F));
            t.onServer(() -> t.player(c).teleportTo(middle.x, middle.y, middle.z));
            t.waitFor("the player to be there", () -> c.position().distanceTo(middle) < 0.01);
            check(c.walk(against), "put back while walking up to the wall");
            check(c.walk(against.add(-0.2, 0, 0)), "put back while walking along the wall");
            check(c.walk(against), "put back while walking back along the wall");
            c.keys(new Input(false, false, false, false, false, true, false));
            t.waitFor("the player to sneak against the wall", () -> t.player(c).getPose() == Pose.CROUCHING);
            c.keys(Input.EMPTY);
            t.waitFor("the player to stand up against the wall", () -> t.player(c).getPose() == Pose.STANDING);

            // the second block has no wall behind the panel, so only the panel can stop them
            Vec3 open = new Vec3(corner.getX() + 1.6, floor, corner.getZ() + 0.5);
            t.onServer(() -> t.player(c).teleportTo(open.x, open.y, open.z));
            t.waitFor("the player to be there", () -> c.position().distanceTo(open) < 0.01);
            check(!c.walk(open.add(0, 0, -1.5)), "walked right through a wall panel");
            double z = t.fromServer(() -> t.player(c).getZ());
            check(z > corner.getZ() + 0.29, "got into the panel, to " + (z - corner.getZ()));
            check(!c.walk(c.position().add(0, 1.0, 0)), "went right through a ceiling panel");
            check(c.walk(open), "put back while walking away from the wall");
            check(!c.walk(open.add(-1.0, 0, 0)), "walked right through a wall panel at head height");
            t.onServer(() -> {
                AABB here = t.player(c).getDimensions(Pose.STANDING).makeBoundingBox(open);
                check(PanelWalls.crosses(level, t.player(c), here, here.move(0, 0, -5)), "fast enough to get through a panel in one step");
                check(!PanelWalls.crosses(level, t.player(c), here, here.move(0, 0, 5)), "can't get away from a panel");
                check(!PanelWalls.crosses(level, t.player(c), here.move(0, 0, -5), here.move(5, 0, -5)), "can't pass by a panel");
            });
            // on top of the ceiling panel, half over the edge of its wall: down is fine, never stuck in the air
            Vec3 top = new Vec3(corner.getX() + 1.6, corner.getY() + 2.0, corner.getZ() + 0.1);
            t.onServer(() -> t.player(c).teleportTo(top.x, top.y, top.z));
            t.waitFor("the player to be there", () -> c.position().distanceTo(top) < 0.01);
            check(c.walk(top.add(0, -1.5, 0)), "put back while falling onto a panel with nothing behind it");
            // on the other side the panel is flush with the wall next to it
            Vec3 outside = new Vec3(corner.getX() + 1.6, corner.getY(), corner.getZ() - (double)(0.6F / 2.0F));
            t.onServer(() -> t.player(c).teleportTo(outside.x, outside.y, outside.z - 0.5));
            t.waitFor("the player to be there", () -> c.position().distanceTo(outside) < 0.51);
            check(c.walk(outside) && c.walk(outside.add(0.8, 0, 0)) && c.walk(outside.add(0.8, 1, 0)), "put back while going along the outside of a panel");

            // a boat they steer goes where it can go on their screen too
            t.onServer(() -> {
                var boat = EntityTypes.OAK_BOAT.create(level, EntitySpawnReason.COMMAND);
                boat.setPos(middle);
                CollisionContext empty = CollisionContext.of(boat);
                BlockState state = level.getBlockState(corner);
                Vec3 surface = new Vec3(0.5, 0.5, 0.001);
                check(solidAt(state.getCollisionShape(level, corner, empty), surface), "an empty boat goes through the panel");
                t.player(c).startRiding(boat, true, false);
                check(!solidAt(state.getCollisionShape(level, corner, CollisionContext.of(boat)), surface), "a steered boat is put back at the wall");
                check(PanelWalls.crosses(level, boat, boat.getBoundingBox().move(1, 0, 0.5), boat.getBoundingBox().move(1, 0, -0.5)), "a steered boat goes through a panel");
                t.player(c).stopRiding();
                boat.discard();
            });
        } finally {
            t.onServer(() -> all.forEach(pos -> level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS)));
        }
    }

    private static boolean solidAt(VoxelShape shape, Vec3 at) {
        return shape.toAabbs().stream().anyMatch(b -> b.contains(at));
    }

    private CopycatPanelTest() {
    }
}
