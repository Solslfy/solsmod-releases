package dev.stone.solsmod.servertest;

import static dev.stone.solsmod.servertest.ServerTests.check;

import com.zack858.orbitalstrikewemmbu.OrbitalStrikeWemmbuMod;
import dev.stone.solsmod.SolsMod;
import dev.stone.solsmod.sorter.SorterHopperBlockEntity;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ComparatorBlock;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.ComparatorBlockEntity;
import net.minecraft.world.level.block.state.BlockState;

/** fast-hoppers with hopper-blink: a comparator reading a hopper in an item line gives one pulse for every item. */
final class HopperBlinkTest {
    private static final int ITEMS = 10;
    private static final String SUB = "hoppertest";
    private static final List<Pulses> WATCHED = new ArrayList<>();

    /** Counts how often a comparator turns on. */
    private static final class Pulses {
        final String what;
        final int expected;
        final ServerLevel level;
        final BlockPos comparator;
        boolean on;
        int count;

        Pulses(String what, int expected, ServerLevel level, BlockPos comparator) {
            this.what = what;
            this.expected = expected;
            this.level = level;
            this.comparator = comparator;
        }

        void look() {
            boolean now = this.level.getBlockState(this.comparator).getValue(ComparatorBlock.POWERED);
            if (now && !this.on) {
                this.count++;
            }
            this.on = now;
        }
    }

    private record Chest(String what, ServerLevel level, BlockPos pos) {
    }

    static void register(Map<String, ServerTests.Test> tests) {
        ServerTickEvents.END_SERVER_TICK.register(s -> WATCHED.forEach(Pulses::look));
        tests.put("hopper blink: a pulse for every item", t -> {
            t.command("solsmod-sub create " + SUB + " flat");
            t.waitFor("the sub server", () -> sub(t) != null);
            List<Chest> ends = new ArrayList<>();
            t.onServer(() -> {
                OrbitalStrikeWemmbuMod.mainConfig().setFastHoppers(true);
                OrbitalStrikeWemmbuMod.mainConfig().setHopperBlink(true);
                for (ServerLevel level : List.of(t.server.overworld(), sub(t))) {
                    for (int x = 0; x < 6; x++) {
                        level.setChunkForced(x, 0, true);
                    }
                }
            });
            t.waitFor("the chunks", () -> t.server.overworld().isPositionEntityTicking(new BlockPos(90, 110, 8)) && sub(t).isPositionEntityTicking(new BlockPos(90, 110, 8)));
            t.onServer(() -> {
                build(t.server.overworld(), "", ends);
                build(sub(t), " in a sub server", ends);
            });
            pass(t, ends);
        });

        tests.put("hopper blink: one long signal when it's off", t -> {
            List<Chest> ends = new ArrayList<>();
            t.onServer(() -> {
                ServerLevel level = t.server.overworld();
                for (int x = 0; x < 6; x++) {
                    level.setChunkForced(x, 0, true);
                }
                OrbitalStrikeWemmbuMod.mainConfig().setFastHoppers(true);
                OrbitalStrikeWemmbuMod.mainConfig().setHopperBlink(false);
                BlockPos h = new BlockPos(8, 130, 8);
                hopper(level, h, Blocks.HOPPER, Direction.DOWN);
                read(level, h, "hopper above a fast hopper", 1);
                hopper(level, h.below(), Blocks.HOPPER, Direction.DOWN);
                ends.add(chest(level, h.below(2), "hopper above a fast hopper"));
                fill(level, h.above());
            });
            try {
                pass(t, ends);
            } finally {
                t.onServer(() -> OrbitalStrikeWemmbuMod.mainConfig().setHopperBlink(true));
            }
        });

        tests.put("hopper blink: a restart in the middle of a blink", t -> {
            for (Block hopper : List.of(Blocks.HOPPER, SolsMod.SORTER_HOPPER)) {
                BlockPos h = new BlockPos(8, 120, 8);
                t.onServer(() -> {
                    ServerLevel level = t.server.overworld();
                    level.setChunkForced(0, 0, true);
                    hopper(level, h, hopper, Direction.DOWN);
                    read(level, h, null, 0);
                    ((Container) level.getBlockEntity(h)).setItem(0, new ItemStack(Items.DIAMOND, ITEMS));
                });
                t.waitFor("the comparator to turn on", () -> on(t, h));
                t.onServer(() -> {
                    // how the world is saved during a blink: the comparator off, the hopper with items in it
                    ServerLevel level = t.server.overworld();
                    BlockState off = level.getBlockState(h.south()).setValue(ComparatorBlock.POWERED, false);
                    level.setBlock(h.south(), off, Block.UPDATE_CLIENTS);
                    ((ComparatorBlockEntity) level.getBlockEntity(h.south())).setOutputSignal(0);
                    var saved = level.getBlockEntity(h).saveWithFullMetadata(level.registryAccess());
                    level.removeBlockEntity(h);
                    level.setBlockEntity(BlockEntity.loadStatic(h, level.getBlockState(h), saved, level.registryAccess()));
                });
                t.waitFor("the comparator to turn back on", () -> on(t, h));
            }
        });
    }

    /** Waits until every item had time to pass, then checks the pulses and that everything arrived. */
    private static void pass(ServerTests t, List<Chest> ends) {
        int start = t.fromServer(t.server::getTickCount);
        t.waitFor("the items to pass", () -> t.server.getTickCount() > start + 200);
        t.onServer(() -> {
            List<String> wrong = new ArrayList<>();
            for (Pulses p : WATCHED) {
                if (p.count != p.expected) {
                    wrong.add(p.what + ": " + p.count + " pulses, not " + p.expected);
                }
            }
            for (Chest c : ends) {
                int n = ((Container) c.level.getBlockEntity(c.pos)).countItem(Items.DIAMOND);
                if (n != ITEMS) {
                    wrong.add(c.what + ": " + n + " items arrived, not " + ITEMS);
                }
            }
            WATCHED.clear();
            check(wrong.isEmpty(), String.join("; ", wrong));
        });
    }

    private static boolean on(ServerTests t, BlockPos hopper) {
        return t.server.overworld().getBlockState(hopper.south()).getValue(ComparatorBlock.POWERED);
    }

    private static ServerLevel sub(ServerTests t) {
        for (ServerLevel l : t.server.getAllLevels()) {
            if (l.dimension().identifier().toString().equals("solsmod:sub_" + SUB)) {
                return l;
            }
        }
        return null;
    }

    private static void build(ServerLevel level, String where, List<Chest> ends) {
        int x = 4;
        for (Block hopper : List.of(Blocks.HOPPER, SolsMod.SORTER_HOPPER)) {
            String kind = (hopper == Blocks.HOPPER ? "hopper" : "sorter hopper") + where;

            // chest, hopper, chest: the next item comes in the moment one leaves
            BlockPos h = new BlockPos(x, 110, 8);
            hopper(level, h, hopper, Direction.DOWN);
            read(level, h, kind + " under a chest", ITEMS);
            ends.add(chest(level, h.below(), kind + " under a chest"));
            fill(level, h.above());
            x += 6;

            // a fast hopper brings the items
            h = new BlockPos(x, 110, 8);
            hopper(level, h, hopper, Direction.DOWN);
            read(level, h, kind + " under a fast hopper", ITEMS);
            ends.add(chest(level, h.below(), kind + " under a fast hopper"));
            hopper(level, h.above(), Blocks.HOPPER, Direction.DOWN);
            fill(level, h.above(2));
            x += 6;

            // a fast hopper below takes the items out
            h = new BlockPos(x, 110, 8);
            hopper(level, h, hopper, Direction.DOWN);
            read(level, h, kind + " above a fast hopper", ITEMS);
            hopper(level, h.below(), Blocks.HOPPER, Direction.DOWN);
            ends.add(chest(level, h.below(2), kind + " above a fast hopper"));
            fill(level, h.above());
            x += 6;

            // two in a row, both read by a comparator
            h = new BlockPos(x, 110, 8);
            hopper(level, h, hopper, Direction.EAST);
            read(level, h, kind + ", first of two read ones", ITEMS);
            if (level.getBlockEntity(h) instanceof SorterHopperBlockEntity be) {
                be.add(new ItemStack(Items.DIAMOND)); // what's on the list goes sideways, the rest down
            }
            hopper(level, h.east(), hopper, Direction.DOWN);
            read(level, h.east(), kind + ", second of two read ones", ITEMS);
            ends.add(chest(level, h.east().below(), kind + ", two read ones"));
            fill(level, h.above());
            x += 6;

            // a sorter hopper that points sideways sends what isn't on its list down
            if (hopper == SolsMod.SORTER_HOPPER) {
                h = new BlockPos(x, 110, 8);
                hopper(level, h, hopper, Direction.EAST);
                read(level, h, kind + " sending down", ITEMS);
                hopper(level, h.below(), Blocks.HOPPER, Direction.DOWN);
                ends.add(chest(level, h.below(2), kind + " sending down"));
                fill(level, h.above());
                x += 6;
            }

            // into a dropper
            h = new BlockPos(x, 110, 8);
            hopper(level, h, hopper, Direction.DOWN);
            read(level, h, kind + " into a dropper", ITEMS);
            level.setBlockAndUpdate(h.below(), Blocks.DROPPER.defaultBlockState());
            ends.add(new Chest(kind + " into a dropper", level, h.below()));
            fill(level, h.above());
            x += 6;

            // locked: the hopper below still empties it, like vanilla
            h = new BlockPos(x, 110, 8);
            level.setBlockAndUpdate(h.north(), Blocks.REDSTONE_BLOCK.defaultBlockState());
            hopper(level, h, hopper, Direction.DOWN);
            read(level, h, null, 0);
            hopper(level, h.below(), Blocks.HOPPER, Direction.DOWN);
            ends.add(chest(level, h.below(2), kind + ", locked"));
            ((Container) level.getBlockEntity(h)).setItem(0, new ItemStack(Items.DIAMOND, ITEMS));
            x += 6;
        }

        // a hopper clock (two hoppers facing each other) keeps its one long signal
        BlockPos h = new BlockPos(x, 110, 8);
        hopper(level, h, Blocks.HOPPER, Direction.EAST);
        hopper(level, h.east(), Blocks.HOPPER, Direction.WEST);
        read(level, h, "hopper clock" + where, 1);
        ((Container) level.getBlockEntity(h)).setItem(0, new ItemStack(Items.DIAMOND, ITEMS));
    }

    private static void hopper(ServerLevel level, BlockPos pos, Block block, Direction facing) {
        level.setBlockAndUpdate(pos, block.defaultBlockState().setValue(HopperBlock.FACING, facing));
    }

    /** A comparator south of the hopper that reads it. */
    private static void read(ServerLevel level, BlockPos hopper, String what, int expected) {
        BlockPos pos = hopper.south();
        level.setBlockAndUpdate(pos.below(), Blocks.STONE.defaultBlockState());
        level.setBlockAndUpdate(pos, Blocks.COMPARATOR.defaultBlockState().setValue(ComparatorBlock.FACING, Direction.NORTH));
        if (what != null) {
            WATCHED.add(new Pulses(what, expected, level, pos));
        }
    }

    private static Chest chest(ServerLevel level, BlockPos pos, String what) {
        level.setBlockAndUpdate(pos, Blocks.CHEST.defaultBlockState());
        return new Chest(what, level, pos);
    }

    private static void fill(ServerLevel level, BlockPos pos) {
        chest(level, pos, null);
        ((Container) level.getBlockEntity(pos)).setItem(0, new ItemStack(Items.DIAMOND, ITEMS));
    }

    private HopperBlinkTest() {
    }
}
