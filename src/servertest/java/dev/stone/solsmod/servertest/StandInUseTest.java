package dev.stone.solsmod.servertest;

import static dev.stone.solsmod.servertest.ServerTests.check;
import static dev.stone.solsmod.servertest.ServerTests.sleep;

import com.stone.wirelessredstone.WirelessRedstone;
import com.stone.wirelessredstone.WirelessRedstoneBlock;
import com.stone.wirelessredstone.WirelessRedstoneBlockEntity;
import dev.stone.eventdetector.DetectorMode;
import dev.stone.eventdetector.EventDetectorBlock;
import dev.stone.eventdetector.EventDetectorMod;
import dev.stone.solsmod.SolsMod;
import dev.stone.solsmod.SolsPolymer;
import dev.stone.solsmod.sensor.BlockSensorBlock;
import dev.stone.solsmod.sensor.BlockSensorBlockEntity;
import dev.stone.solsmod.sorter.SorterHopperBlockEntity;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.StringTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.PlainTextContents;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/** Players without Solsmod can use everything: set blocks up in a chest menu, and read what items are called. */
final class StandInUseTest {
    static void register(Map<String, ServerTests.Test> tests) {
        tests.put("no mod: items and screens have names without the resource pack", t -> {
            TestClient c = t.join("Names", false);
            List<String> wrong = new ArrayList<>();
            for (Item item : BuiltInRegistries.ITEM) {
                Identifier id = BuiltInRegistries.ITEM.getKey(item);
                if (!SolsPolymer.isOurs(id)) {
                    continue;
                }
                hold(t, c, new ItemStack(item));
                Component name = c.held().get(DataComponents.ITEM_NAME);
                if (!readable(name)) {
                    wrong.add(id + " is called " + name);
                }
            }
            check(wrong.isEmpty(), "" + wrong);
            t.onServer(() -> {
                check(readable(new SorterHopperBlockEntity(BlockPos.ZERO, SolsMod.SORTER_HOPPER.defaultBlockState()).getDisplayName()), "the sorter's screen has no readable title");
                check(readable(new dev.stone.solsmod.autodropper.AutoDropperBlockEntity(BlockPos.ZERO, SolsMod.AUTO_DROPPER.defaultBlockState()).getDisplayName()), "the auto dropper's screen has no readable title");
            });
        });

        tests.put("no mod: a wireless block's settings", t -> {
            TestClient c = survivor(t, "Wireless");
            BlockPos pos = put(t, c, WirelessRedstone.WIRELESS_BLOCK.defaultBlockState());
            Supplier<Integer> frequency = () -> be(t, c, pos, WirelessRedstoneBlockEntity.class).getFrequency();
            hold(t, c, new ItemStack(Items.COBBLESTONE, 5));
            open(t, c, pos, true);
            check(c.held().getCount() == 5, "the player sees " + c.held() + " instead of the 5 cobblestone they still have");
            check(c.menuName(4).equals("No frequency set") && c.menuName(16).equals("Mode: Transmitter"), "it says " + c.menuName(4) + ", " + c.menuName(16));
            c.clickMenu(12);
            t.waitFor("a frequency", () -> frequency.get() > 0);
            int unique = frequency.get();
            seen(c, 4, "Frequency: " + unique);
            c.clickMenu(16);
            t.waitFor("it to be a receiver", () -> t.player(c).level().getBlockState(pos).getValue(WirelessRedstoneBlock.RECEIVER));
            seen(c, 16, "Mode: Receiver");
            typed(t, c, "1234");
            seen(c, 4, "Frequency: 1234");
            for (String bad : List.of("0", "12345", "abc", "", "-3")) {
                typed(t, c, bad);
                seen(c, 4, "Frequency: 1234");
            }
            check(frequency.get() == 1234, "typing nonsense changed it to " + frequency.get());
            c.clickMenu(30); // their own inventory: nothing happens and nothing moves
            c.clickMenu(22);
            t.waitFor("the menu to close", () -> t.player(c).containerMenu == t.player(c).inventoryMenu);
            // the text box doesn't bring the menu back in another world, or far away
            open(t, c, pos, true);
            int menu = c.menu();
            c.clickMenu(10);
            t.waitFor("the text box", () -> c.menu() != 0 && c.menu() != menu);
            BlockPos back = t.fromServer(() -> t.player(c).blockPosition());
            t.command("tp Wireless " + (back.getX() + 40) + " " + (back.getY() + 5) + " " + back.getZ());
            c.type("77");
            sleep(200);
            c.clickMenu(2);
            sleep(500);
            check(frequency.get() == 1234, "they changed it from far away to " + frequency.get());
            check(t.fromServer(() -> t.player(c).containerMenu == t.player(c).inventoryMenu), "the menu came back far away");
            t.command("tp Wireless " + back.getX() + ".5 " + back.getY() + " " + back.getZ() + ".5");
            sleep(500);
            // it closes when the block is gone
            open(t, c, pos, true);
            set(t, c, pos, Blocks.AIR.defaultBlockState());
            t.waitFor("the menu to close with the block gone", () -> t.player(c).containerMenu == t.player(c).inventoryMenu);
        });

        tests.put("no mod: clicking a block with a block in hand doesn't use it up", t -> {
            TestClient c = survivor(t, "Clicks");
            set(t, c, t.fromServer(() -> t.player(c).blockPosition().offset(1, 0, 0)), Blocks.STONE.defaultBlockState());
            BlockPos pos = put(t, c, SolsMod.PULSE_CONVERTER.defaultBlockState());
            hold(t, c, new ItemStack(Items.COBBLESTONE, 5));
            c.useOn(pos, true);
            t.waitFor("the button to change", () -> t.player(c).level().getBlockState(pos).getValue(dev.stone.solsmod.pulse.PulseConverterBlock.WOOD));
            sleep(500);
            check(c.held().getCount() == 5, "the player sees " + c.held() + " instead of the 5 cobblestone they still have");
        });

        tests.put("no mod: a wireless block in a protected lobby stays as it is", t -> {
            boolean was = t.fromServer(dev.stone.solsmod.sub.SubServers::lobbyMode);
            TestClient c = survivor(t, "WirelessGuest");
            BlockPos pos = put(t, c, WirelessRedstone.WIRELESS_BLOCK.defaultBlockState());
            BlockPos sensor = put(t, c, SolsMod.BLOCK_SENSOR.defaultBlockState(), 2);
            try {
                open(t, c, pos, false);
                t.command("solsmod-sub lobby on"); // while it's open
                c.clickMenu(12);
                c.clickMenu(16);
                sleep(500);
                check(be(t, c, pos, WirelessRedstoneBlockEntity.class).getFrequency() == 0, "they changed the frequency");
                check(!t.fromServer(() -> t.player(c).level().getBlockState(pos).getValue(WirelessRedstoneBlock.RECEIVER)), "they changed the mode");
                t.onServer(() -> t.player(c).closeContainer());
                for (BlockPos p : List.of(pos, sensor)) {
                    c.useOn(p, false);
                    sleep(500);
                    check(t.fromServer(() -> t.player(c).containerMenu == t.player(c).inventoryMenu), "it opens for someone who can't build there");
                }
            } finally {
                t.command("solsmod-sub lobby " + (was ? "on" : "off"));
            }
        });

        tests.put("no mod: a block sensor's settings", t -> {
            TestClient c = survivor(t, "Sensor");
            BlockPos pos = put(t, c, SolsMod.BLOCK_SENSOR.defaultBlockState().setValue(BlockSensorBlock.FACING, Direction.NORTH));
            Supplier<BlockSensorBlockEntity> be = () -> be(t, c, pos, BlockSensorBlockEntity.class);
            hold(t, c, new ItemStack(Items.DIAMOND_BLOCK, 3));
            int held = 27 + 27 + c.slot(); // the menu's 3 rows, then their inventory, then the hotbar
            open(t, c, pos, true);
            seen(c, 0, "Watches: North");
            c.clickMenu(4);
            seen(c, 4, "Watches: Up");
            check(t.fromServer(() -> t.player(c).level().getBlockState(pos).getValue(BlockSensorBlock.FACING)) == Direction.UP, "it doesn't watch up");
            seen(c, 18, "Detects any block");
            c.clickMenu(held);
            seen(c, 9, "Block of Diamond");
            seen(c, 18, "Detects only the blocks on the list");
            c.clickMenu(held); // twice doesn't take it off again
            sleep(300);
            check(be.get().blocks().equals(List.of(Blocks.DIAMOND_BLOCK)), "the list is " + be.get().blocks());
            check(c.held().getCount() == 3 && c.held().is(Items.DIAMOND_BLOCK), "adding it cost them the item: " + c.held());
            c.clickMenu(18);
            seen(c, 18, "Detects blocks that aren't on the list");
            c.clickMenu(24);
            seen(c, 24, "Locked: pistons can't move it");
            c.clickMenu(9);
            seen(c, 13, "The list is empty");
            check(be.get().blocks().isEmpty(), "it's still on the list");
            // something that isn't a block
            t.onServer(() -> t.player(c).closeContainer());
            hold(t, c, new ItemStack(Items.STICK));
            open(t, c, pos, false);
            c.clickMenu(held);
            sleep(300);
            check(be.get().blocks().isEmpty(), "a stick is on the list: " + be.get().blocks());
        });

        tests.put("no mod: an event detector's settings, only for ops", t -> {
            TestClient c = survivor(t, "Detects");
            BlockPos pos = put(t, c, EventDetectorMod.EVENT_DETECTOR.defaultBlockState().setValue(EventDetectorBlock.MODE, DetectorMode.TOTEM));
            Supplier<DetectorMode> mode = () -> t.fromServer(() -> t.player(c).level().getBlockState(pos).getValue(EventDetectorBlock.MODE));
            hold(t, c, ItemStack.EMPTY);
            c.useOn(pos, false);
            sleep(500);
            check(t.fromServer(() -> t.player(c).containerMenu == t.player(c).inventoryMenu), "it opens for someone who isn't an op");
            t.command("op Detects");
            try {
                open(t, c, pos, false);
                seen(c, 12, "Now: Totem of Undying");
                c.clickMenu(10);
                seen(c, 10, "Now: None");
                check(mode.get() == DetectorMode.NONE, "it's still " + mode.get());
                t.command("deop Detects"); // while it's open
                c.clickMenu(14);
                sleep(300);
                check(mode.get() == DetectorMode.NONE, "someone who isn't an op any more changed it to " + mode.get());
                t.command("op Detects");
                t.onServer(() -> t.player(c).closeContainer());
                // a block in the hand is placed, like against any other block
                hold(t, c, new ItemStack(Items.COBBLESTONE, 5));
                c.useOn(pos, true);
                t.waitFor("the block to be placed", () -> t.player(c).level().getBlockState(pos.above()).is(Blocks.COBBLESTONE));
                set(t, c, pos.above(), Blocks.AIR.defaultBlockState());
            } finally {
                t.command("deop Detects");
            }
        });

        tests.put("no mod: what counts for a sorter, and one with a name", t -> {
            TestClient c = survivor(t, "Sorts");
            BlockPos pos = put(t, c, SolsMod.SORTER_HOPPER.defaultBlockState());
            t.onServer(() -> be(t, c, pos, SorterHopperBlockEntity.class).applyComponentsFromItemStack(named(SolsMod.SORTER_HOPPER_ITEM, "Trash")));
            hold(t, c, new ItemStack(Items.EMERALD, 2));
            open(t, c, pos, false);
            seen(c, 8, "Sorting list");
            c.clickMenu(8);
            seen(c, 18, "Item type: counts");
            seen(c, 20, "Name: ignored");
            c.clickMenu(20);
            seen(c, 20, "Name: counts");
            c.clickMenu(18);
            seen(c, 18, "Item type: ignored");
            check(be(t, c, pos, SorterHopperBlockEntity.class).match() == (SorterHopperBlockEntity.IGNORE_ITEM | 2), "it matches " + be(t, c, pos, SorterHopperBlockEntity.class).match());
            c.clickMenu(36 + 27 + c.slot());
            seen(c, 0, "Emerald");
            c.clickMenu(30);
            seen(c, 0, "");
            // the lobby gets protected while it's open
            boolean was = t.fromServer(dev.stone.solsmod.sub.SubServers::lobbyMode);
            try {
                t.command("solsmod-sub lobby on");
                int match = be(t, c, pos, SorterHopperBlockEntity.class).match();
                c.clickMenu(20);
                c.clickMenu(36 + 27 + c.slot());
                sleep(500);
                check(be(t, c, pos, SorterHopperBlockEntity.class).match() == match, "someone who can't build there changed what counts");
                check(be(t, c, pos, SorterHopperBlockEntity.class).filter().isEmpty(), "someone who can't build there changed the list");
            } finally {
                t.command("solsmod-sub lobby " + (was ? "on" : "off"));
            }
        });

        tests.put("other versions: only a game with exactly the same blocks gets the real ones", t -> {
            Map<Identifier, StringTag> same = Map.of(SolsPolymer.CLIENT_MARK, StringTag.valueOf(SolsPolymer.version()),
                SolsPolymer.CLIENT_FINGERPRINT, StringTag.valueOf(SolsPolymer.fingerprint()), SolsPolymer.CLIENT_NUMBERS, StringTag.valueOf(SolsPolymer.numbers()));
            check(SolsPolymer.sharesOurs(same::get), "the same version doesn't");
            check(!SolsPolymer.sharesOurs(id -> null), "a game (or server) without Solsmod does");
            StringTag other = StringTag.valueOf("0.0.1");
            check(SolsPolymer.sharesOurs(id -> id.equals(SolsPolymer.CLIENT_MARK) ? other : same.get(id)), "another version with the same blocks doesn't");
            check(SolsPolymer.sharesOurs(id -> id.equals(SolsPolymer.CLIENT_NUMBERS) ? null : same.get(id)), "a game from before 1.99.2 doesn't");
            check(!SolsPolymer.sharesOurs(id -> id.equals(SolsPolymer.CLIENT_NUMBERS) ? same.get(id) : id.equals(SolsPolymer.CLIENT_MARK) ? other : null), "another version with other blocks does");
            check(!SolsPolymer.sharesOurs(id -> id.equals(SolsPolymer.CLIENT_NUMBERS) ? other : same.get(id)), "a game where another mod moved them does");
        });
    }

    /** Text that a game without our language file can show. */
    private static boolean readable(Component text) {
        return text != null && switch (text.getContents()) {
            case PlainTextContents plain -> !plain.text().isBlank();
            case TranslatableContents tr -> tr.getFallback() != null || tr.getKey().startsWith("block.minecraft.") || tr.getKey().startsWith("item.minecraft.");
            default -> false;
        };
    }

    private static ItemStack named(Item item, String name) {
        ItemStack stack = new ItemStack(item);
        stack.set(DataComponents.CUSTOM_NAME, Component.literal(name));
        return stack;
    }

    /** Joins without the mod or the pack, outside a protected lobby, and can lose items. */
    private static TestClient survivor(ServerTests t, String name) {
        TestClient c = t.join(name, false);
        t.command("solsmod-sub lobby off");
        t.command("gamemode survival " + name);
        return c;
    }

    private static BlockPos put(ServerTests t, TestClient c, BlockState state) {
        return put(t, c, state, 1);
    }

    /** Next to them, with nothing on top of it. */
    private static BlockPos put(ServerTests t, TestClient c, BlockState state, int away) {
        BlockPos pos = t.fromServer(() -> t.player(c).blockPosition().offset(away, 1, 0));
        set(t, c, pos.above(), Blocks.AIR.defaultBlockState());
        set(t, c, pos, state);
        return pos;
    }

    private static void set(ServerTests t, TestClient c, BlockPos pos, BlockState state) {
        t.onServer(() -> t.player(c).level().setBlockAndUpdate(pos, state));
    }

    private static <T> T be(ServerTests t, TestClient c, BlockPos pos, Class<T> type) {
        return t.fromServer(() -> type.cast(t.player(c).level().getBlockEntity(pos)));
    }

    private static void hold(ServerTests t, TestClient c, ItemStack stack) {
        t.onServer(() -> t.player(c).getInventory().setItem(c.slot(), stack.copy()));
        Item shown = t.fromServer(() -> eu.pb4.polymer.core.api.item.PolymerItemUtils.getPolymerItemStack(stack, t.player(c).connection.getPacketContext(), t.server.registryAccess()).getItem());
        t.waitFor("the item to show up", () -> stack.isEmpty() ? c.held().isEmpty() : c.held().is(shown)
            && (!SolsPolymer.isOurs(BuiltInRegistries.ITEM.getKey(stack.getItem())) || String.valueOf(c.held().get(DataComponents.ITEM_NAME)).contains(stack.getItem().getDescriptionId())));
    }

    private static void open(ServerTests t, TestClient c, BlockPos pos, boolean holdsBlock) {
        int before = c.menu();
        c.useOn(pos, holdsBlock);
        t.waitFor("a menu to open", () -> c.menu() != 0 && c.menu() != before && t.player(c).containerMenu.containerId == c.menu());
        sleep(300);
    }

    /** Types a frequency: the button opens an anvil screen, and its result brings the menu back. */
    private static void typed(ServerTests t, TestClient c, String text) {
        int menu = c.menu();
        c.clickMenu(10);
        t.waitFor("the text box", () -> c.menu() != 0 && c.menu() != menu);
        int box = c.menu();
        c.type(text);
        sleep(200);
        c.clickMenu(2);
        t.waitFor("the menu to come back", () -> c.menu() != 0 && c.menu() != box);
        sleep(200);
    }

    private static void seen(TestClient c, int slot, String name) {
        for (long until = System.currentTimeMillis() + 10000; !c.menuName(slot).equals(name) && System.currentTimeMillis() < until; ) {
            sleep(50);
        }
        check(c.menuName(slot).equals(name), "slot " + slot + " says \"" + c.menuName(slot) + "\" instead of \"" + name + "\"");
    }

    private StandInUseTest() {
    }
}
