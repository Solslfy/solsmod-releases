package dev.stone.solsmod.servertest;

import static dev.stone.solsmod.servertest.ServerTests.check;

import com.stone.wirelessredstone.WirelessRedstone;
import dev.stone.eventdetector.DetectorMode;
import dev.stone.eventdetector.EventDetectorBlock;
import dev.stone.eventdetector.EventDetectorMod;
import dev.stone.solsmod.SolsMod;
import dev.stone.solsmod.copycat.CopycatPanelBlock;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/** What Solsmod's blocks look like for players without the mod, with and without the resource pack, and getting the pack after saying no. */
final class StandInLookTest {
    static void register(Map<String, ServerTests.Test> tests) {
        tests.put("no mod: blocks look like themselves without the resource pack", t -> {
            TestClient c = t.join("Plain", false);
            Map<String, BlockPos> at = place(t, c);
            try {
                plain(t, c, at, "after placing them");
                TestClient later = t.join("Plain2", false);
                t.safe(later);
                plain(t, later, at, "for someone who joined later");
                // the picture changes with the block, and its signal changes nothing
                BlockPos detector = at.get("none");
                set(t, c, detector, EventDetectorMod.EVENT_DETECTOR.defaultBlockState().setValue(EventDetectorBlock.MODE, DetectorMode.TOTEM));
                eventually(t, "the picture to change to a totem", () -> picture(c, detector, Items.TOTEM_OF_UNDYING));
                set(t, c, detector, EventDetectorMod.EVENT_DETECTOR.defaultBlockState());
                eventually(t, "the picture to go away", () -> c.itemDisplays(detector).isEmpty() ? null : c.itemDisplays(detector).toString());
                BlockPos sorter = at.get("sorter north");
                set(t, c, sorter, SolsMod.SORTER_HOPPER.defaultBlockState());
                eventually(t, "the sorter to point down", () -> spouts(c, sorter, Direction.DOWN));
            } finally {
                clear(t, c, at);
            }
        });
        tests.put("no mod: blocks look like themselves with the resource pack", t -> {
            TestClient c = t.join("Packed");
            Map<String, BlockPos> at = place(t, c);
            try {
                packed(t, c, at, "with the pack");
                check(!c.wasTold("textures are off"), "someone with the pack is told to turn it on");
            } finally {
                clear(t, c, at);
            }
        });
        tests.put("no mod: saying no to the resource pack isn't forever", t -> {
            TestClient c = t.join("SaidNo", false);
            Map<String, BlockPos> at = place(t, c);
            try {
                check(c.packQuestions.size() == 1 && !c.packQuestions.getFirst().required(), "joining should ask once and let them say no: " + c.packQuestions);
                check(c.packQuestions.getFirst().prompt().orElseThrow().getString().contains("the way they really look"), "the question is " + c.packQuestions.getFirst().prompt());
                eventually(t, "being told the textures are off", () -> c.wasTold("textures are off") ? null : c.chat().toString());
                plain(t, c, at, "before turning the textures on");
                c.command("solsmod-textures");
                eventually(t, "the question", () -> c.packQuestions.size() == 2 && c.packQuestions.getLast().required() ? null : c.packQuestions.toString());
                packed(t, c, at, "after turning the textures on");
                c.chat().clear();
                c.command("solsmod-textures");
                eventually(t, "being told it's on already", () -> c.wasTold("Your game has") ? null : c.chat().toString());
                check(c.packQuestions.size() == 2, "they're asked again with the textures on");
            } finally {
                clear(t, c, at);
            }
        });
    }

    private static Map<String, BlockPos> place(ServerTests t, TestClient c) {
        t.safe(c);
        BlockPos start = t.fromServer(() -> t.player(c).blockPosition().offset(-4, 6, -4));
        Map<String, BlockState> blocks = new LinkedHashMap<>();
        BlockState detector = EventDetectorMod.EVENT_DETECTOR.defaultBlockState();
        for (DetectorMode mode : DetectorMode.values()) {
            blocks.put(mode.getSerializedName(), detector.setValue(EventDetectorBlock.MODE, mode).setValue(EventDetectorBlock.POWERED, mode == DetectorMode.GOAT_HORN));
        }
        blocks.put("wireless", WirelessRedstone.WIRELESS_BLOCK.defaultBlockState());
        blocks.put("pearl", SolsMod.PEARL_DROP.defaultBlockState());
        blocks.put("guardian", SolsMod.ELDER_GUARDIAN_BLOCK.defaultBlockState().setValue(BlockStateProperties.POWERED, false));
        blocks.put("guardian on", SolsMod.ELDER_GUARDIAN_BLOCK.defaultBlockState().setValue(BlockStateProperties.POWERED, true));
        for (Direction d : HopperBlock.FACING.getPossibleValues()) {
            blocks.put("sorter " + d.getName(), SolsMod.SORTER_HOPPER.defaultBlockState().setValue(HopperBlock.FACING, d));
        }
        blocks.put("sensor", SolsMod.BLOCK_SENSOR.defaultBlockState());
        for (Direction d : Direction.Plane.HORIZONTAL) {
            blocks.put("converter " + d.getName(), SolsMod.PULSE_CONVERTER.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, d));
            blocks.put("shortener " + d.getName(), SolsMod.PULSE_SHORTENER.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, d)
                .setValue(dev.stone.solsmod.pulse.PulseShortenerBlock.LENGTH, 4));
        }
        blocks.put("panel", SolsMod.COPYCAT_PANEL.defaultBlockState().setValue(CopycatPanelBlock.SIDE.get(Direction.DOWN), false).setValue(CopycatPanelBlock.SIDE.get(Direction.NORTH), true));
        Map<String, BlockPos> at = new LinkedHashMap<>();
        blocks.forEach((name, state) -> {
            BlockPos pos = start.offset(at.size() % 4 * 3, 0, at.size() / 4 * 3);
            at.put(name, pos);
            set(t, c, pos, state);
        });
        return at;
    }

    private static void set(ServerTests t, TestClient c, BlockPos pos, BlockState state) {
        t.onServer(() -> {
            ServerLevel level = t.player(c).level();
            level.setBlock(pos, state, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        });
    }

    private static void clear(ServerTests t, TestClient c, Map<String, BlockPos> at) {
        at.values().forEach(pos -> set(t, c, pos, Blocks.AIR.defaultBlockState()));
    }

    /** Waits until this finds nothing wrong (it says what is, or null). */
    private static void eventually(ServerTests t, String what, Supplier<String> wrong) {
        String now = wrong.get();
        for (long until = System.currentTimeMillis() + 20000; now != null && System.currentTimeMillis() < until; now = wrong.get()) {
            ServerTests.sleep(100);
        }
        check(now == null, "waited for " + what + ": " + now);
    }

    private static void plain(ServerTests t, TestClient c, Map<String, BlockPos> at, String when) {
        // whoever joins gets the blocks in their chunk, which the test client doesn't read: only what's drawn over them
        for (var e : at.entrySet()) {
            BlockPos pos = e.getValue();
            eventually(t, e.getKey() + " " + when, () -> {
                BlockState shown = c.block(pos);
                String is = shown == null ? null : BuiltInRegistries.BLOCK.getKey(shown.getBlock()).getPath();
                return switch (e.getKey()) {
                    case "none" -> !is(is, "cyan_terracotta") || !c.itemDisplays(pos).isEmpty() ? is + c.itemDisplays(pos) : null;
                    case "totem" -> !is(is, "white_concrete") ? is : picture(c, pos, Items.TOTEM_OF_UNDYING);
                    case "goat_horn" -> !is(is, "white_concrete") ? is : picture(c, pos, Items.GOAT_HORN);
                    case "fishing_rod" -> !is(is, "white_concrete") ? is : picture(c, pos, Items.FISHING_ROD);
                    case "pearl" -> !is(is, "white_concrete") ? is : picture(c, pos, Items.ENDER_PEARL);
                    case "wireless" -> !is(is, "white_concrete") ? is : squares(c, pos, Map.of("redstone_block", 12 / 16.0));
                    case "guardian" -> !is(is, "dark_prismarine") ? is : squares(c, pos, Map.of("clay", 6 / 16.0, "brown_terracotta", 2 / 16.0));
                    case "guardian on" -> !is(is, "dark_prismarine") ? is : squares(c, pos, Map.of("snow_block", 6 / 16.0, "orange_concrete", 2 / 16.0));
                    case "panel" -> panel(c, pos, 3);
                    case "sensor" -> !is(is, "observer") ? is : squares(c, pos, Map.of("red_stained_glass", 1.0));
                    case String s when s.startsWith("converter ") -> !is(is, "repeater") ? is : bar(c, pos, "stone", Direction.byName(s.substring(10)), 3);
                    case String s when s.startsWith("shortener ") -> !is(is, "repeater") ? is : bar(c, pos, "polished_blackstone", Direction.byName(s.substring(10)), 1);
                    default -> !is(is, "hopper") ? is : spouts(c, pos, Direction.byName(e.getKey().substring(7)));
                };
            });
        }
    }

    private static boolean is(String shown, String wanted) {
        return shown == null || shown.equals(wanted);
    }

    /** The item is in front of all six sides, turned to the outside. */
    private static String picture(TestClient c, BlockPos pos, Item item) {
        Set<Direction> sides = new HashSet<>();
        for (var d : c.itemDisplays(pos)) {
            Vec3 from = d.pos().subtract(Vec3.atCenterOf(pos));
            Direction side = Direction.getApproximateNearest(from);
            Vector3f front = d.turn().transform(new Vector3f(0, 0, -1)); // an item display's front is north
            if (!d.item().is(item) || Math.abs(from.length() - 0.504) > 0.002 || front.distance(side.getUnitVec3f()) > 0.01F || d.viewRange() < 2.5F) {
                return d.toString();
            }
            sides.add(side);
        }
        return sides.size() == 6 && c.itemDisplays(pos).size() == 6 ? null : "it's on " + sides;
    }

    /** These blocks are in front of all six sides, so wide, and flat against them. */
    private static String squares(TestClient c, BlockPos pos, Map<String, Double> wide) {
        Set<String> seen = new HashSet<>();
        for (var d : c.displaysAround(pos)) {
            Vec3 from = d.pos().subtract(Vec3.atCenterOf(pos));
            String block = BuiltInRegistries.BLOCK.getKey(d.block().getBlock()).getPath();
            if (!wide.containsKey(block) || Math.abs(d.scale().x() - wide.get(block)) > 0.001 || from.length() < 0.503 || from.length() > 0.51 || d.scale().z() > 0.01F || d.viewRange() < 2.5F) {
                return d.toString();
            }
            Direction side = Direction.getApproximateNearest(from);
            Vector3f middle = d.turn().transform(new Vector3f(d.scale()).mul(0.5F)).add(d.move());
            if (middle.length() > 0.001 || Math.abs(d.turn().transform(new Vector3f(0, 0, 1)).dot(side.getUnitVec3f())) < 0.99) {
                return d + " isn't flat in the middle of the " + side + " side";
            }
            seen.add(block + Direction.getApproximateNearest(from));
        }
        return seen.size() == 6 * wide.size() ? null : "there's only " + seen;
    }

    /** One display, as thick as the block under it that these players can see. */
    private static String panel(TestClient c, BlockPos pos, double pixels) {
        var all = c.displays(pos);
        return all.size() == 1 && Math.abs(all.getFirst().scale().z() - pixels / 16 - 0.02) < 0.001 ? null : all.toString();
    }

    /** With the pack: the real look of a panel that copies nothing, and no display of another block. */
    private static String emptyPanel(TestClient c, BlockPos pos, double pixels) {
        var all = c.itemDisplays(pos);
        return c.displays(pos).isEmpty() && all.size() == 1 && Math.abs(all.getFirst().scale().z() - pixels / 16 - 0.02) < 0.001
            && "solsmod:copycat/empty".equals(String.valueOf(all.getFirst().item().get(DataComponents.ITEM_MODEL))) ? null : all + " and " + c.displays(pos);
    }

    /** One block on top of a repeater, so many pixels from its middle to the side where the repeater's other torch is. */
    private static String bar(TestClient c, BlockPos pos, String block, Direction facing, double pixels) {
        var all = c.displays(pos);
        if (all.size() != 1) {
            return "it has " + all;
        }
        var d = all.getFirst();
        Vector3f middle = d.turn().transform(new Vector3f(d.scale()).mul(0.5F)).add(d.move()).mul(16);
        // the torch that doesn't move is on the side the signal comes out, which is where it faces away from
        boolean right = Math.abs(middle.x() - facing.getStepX() * pixels) < 0.01 && Math.abs(middle.z() - facing.getStepZ() * pixels) < 0.01 && middle.y() < 0;
        return right && BuiltInRegistries.BLOCK.getKey(d.block().getBlock()).getPath().equals(block) ? null : d + " is at " + middle;
    }

    /** A green spout to where it faces, and a red one down unless that's where it faces. */
    private static String spouts(TestClient c, BlockPos pos, Direction facing) {
        var all = c.displays(pos);
        if (all.size() != (facing == Direction.DOWN ? 1 : 2)) {
            return "it has " + all;
        }
        for (var d : all) {
            boolean green = BuiltInRegistries.BLOCK.getKey(d.block().getBlock()).getPath().equals("green_concrete");
            Vector3f middle = new Vector3f(d.scale()).mul(0.5F).add(d.move());
            Vector3f want = !green ? new Vector3f(0, -5.5F, 0) : facing == Direction.DOWN ? new Vector3f(0, -6, 0) : new Vector3f(facing.getStepX() * 6, -2, facing.getStepZ() * 6);
            if (middle.mul(16).distance(want) > 0.01F || d.viewRange() < 2.5F) {
                return d + " is at " + middle + " instead of " + want;
            }
        }
        return null;
    }

    private static void packed(ServerTests t, TestClient c, Map<String, BlockPos> at, String when) {
        for (var e : at.entrySet()) {
            BlockPos pos = e.getValue();
            boolean sorter = e.getKey().startsWith("sorter ");
            eventually(t, e.getKey() + " " + when, () -> {
                if (e.getKey().equals("panel")) {
                    return emptyPanel(c, pos, CopycatPanelBlock.T);
                }
                if (!c.displaysAround(pos).isEmpty()) {
                    return "it still has what's for players without the pack: " + c.displaysAround(pos);
                }
                if (!sorter) {
                    return c.itemDisplays(pos).isEmpty() ? null : c.itemDisplays(pos).toString();
                }
                Direction facing = Direction.byName(e.getKey().substring(7));
                if (c.itemDisplays(pos).size() != 1) {
                    return "it has " + c.itemDisplays(pos);
                }
                var d = c.itemDisplays(pos).getFirst();
                String model = String.valueOf(d.item().get(DataComponents.ITEM_MODEL));
                // the model's spout is on its north side, and the game turns an item display around
                Vector3f spout = d.turn().transform(new Vector3f(0, 0, 1));
                boolean right = facing == Direction.DOWN ? model.equals("solsmod:sorter_hopper_block")
                    : model.equals("solsmod:sorter_hopper_block_side") && spout.distance(facing.getUnitVec3f()) < 0.01F;
                return right && d.viewRange() > 2.5F ? null : d.toString();
            });
        }
    }

    private StandInLookTest() {
    }
}
