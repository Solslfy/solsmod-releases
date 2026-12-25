package dev.stone.solsmod.servertest;

import static dev.stone.solsmod.servertest.CommandNamesTest.says;
import static dev.stone.solsmod.servertest.ServerTests.check;

import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import com.stone.wirelessredstone.FrequencyData;
import com.stone.wirelessredstone.WirelessRedstone;
import com.stone.wirelessredstone.WirelessRedstoneBlock;
import com.stone.wirelessredstone.WirelessRedstoneBlockEntity;
import com.stone.wirelessredstone.network.ConfigurePayload;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Blocks;

/** /wireless: which blocks a player is shown, in which colour, and that it follows what changes. */
final class WirelessViewTest {
    private static final int GREEN = 0x55FF55;
    private static final int RED = 0xFF5555;

    static void register(Map<String, ServerTests.Test> tests) {
        tests.put("wireless view: green transmitters, red receivers", t -> {
            TestClient op = t.join("WirelessOp");
            TestClient plain = t.join("WirelessNot");
            t.command("op WirelessOp");
            t.safe(op);
            t.safe(plain);
            says(plain, "wireless 1234", "Unknown or incomplete command");
            check(!plain.knowsCommand("wireless"), "/wireless is suggested to someone who can't use it");

            BlockPos sender = t.fromServer(() -> t.player(op).blockPosition().offset(3, 4, 0));
            BlockPos first = sender.east(2);
            BlockPos second = sender.east(4);
            BlockPos other = sender.east(6);
            BlockPos blank = sender.east(8);
            BlockPos far = sender.offset(5000, 0, 0);
            try {
                says(op, "wireless 1234", "No wireless redstone uses frequency 1234");
                says(op, "wireless off", "No wireless redstone is being shown");
                says(op, "wireless 0", "must not be less than 1");
                says(op, "wireless 10000", "must not be more than 9999");
                place(t, op, sender, false, 1234);
                place(t, op, first, true, 1234);
                place(t, op, second, true, 1234);
                place(t, op, other, false, 77);
                place(t, op, blank, false, 0);

                says(op, "wireless 1234", "Frequency 1234: 1 transmitter, 2 receivers");
                check(op.wasTold(sender.getX() + " " + sender.getY() + " " + sender.getZ() + " transmitter, "), "the list doesn't say where it is: " + op.chat());
                shown(t, op, sender, GREEN, "1234\nTransmitter");
                shown(t, op, first, RED, "1234\nReceiver");
                shown(t, op, second, RED, "1234\nReceiver");
                check(op.glows().size() == 3, "it shows " + op.glows());
                check(plain.glows().isEmpty(), "someone else sees it too");

                // it follows every change
                ServerTests.sleep(1000);
                int id = op.glow(sender);
                op.send(new ConfigurePayload(first, 3, 0));
                shown(t, op, first, GREEN, "1234\nTransmitter");
                op.send(new ConfigurePayload(first, 0, 77));
                hidden(t, op, first);
                t.onServer(() -> t.player(op).level().setBlockAndUpdate(second, Blocks.AIR.defaultBlockState()));
                hidden(t, op, second);
                place(t, op, second, true, 1234);
                shown(t, op, second, RED, "1234\nReceiver");
                check(op.glow(sender) == id, "a block that didn't change was drawn again");

                says(op, "wireless all", "Wireless redstone in this world: 3 transmitters, 1 receiver");
                shown(t, op, other, GREEN, "77\nTransmitter");
                shown(t, op, first, GREEN, "77\nTransmitter");
                check(op.glows().size() == 4, "all shows " + op.glows());
                says(op, "wireless off", "Wireless redstone hidden");
                t.waitFor("everything to be hidden", () -> op.glows().isEmpty() && op.texts().isEmpty());

                // just /wireless: the one in front of them, and again to hide it
                t.command("setblock " + blank.getX() + " " + blank.getY() + " " + blank.getZ() + " air");
                look(t, op, other);
                says(op, "wireless", "Frequency 77: 2 transmitters, 0 receivers");
                shown(t, op, other, GREEN, "77\nTransmitter");
                op.chat().clear();
                says(op, "wireless", "Wireless redstone hidden");
                t.waitFor("it to be hidden", () -> op.glows().isEmpty());
                place(t, op, blank, false, 0);
                look(t, op, blank);
                says(op, "wireless", "This block has no frequency yet");
                op.look(0, -90);
                ServerTests.sleep(300);
                op.chat().clear();
                says(op, "wireless", "Wireless redstone in this world: 3 transmitters, 1 receiver");
                op.command("wireless off");

                // too far away to be loaded: in the list, by what it was last
                GlobalPos there = t.fromServer(() -> GlobalPos.of(t.player(op).level().dimension(), far));
                t.onServer(() -> FrequencyData.get(t.server).track(there, 4321));
                says(op, "wireless 4321", "0 transmitters, 0 receivers, 1 too far away to tell");
                t.onServer(() -> FrequencyData.get(t.server).setReceiver(there, true));
                op.chat().clear();
                says(op, "wireless 4321", "Frequency 4321: 0 transmitters, 1 receiver");
                check(op.glows().isEmpty(), "a block that isn't loaded is drawn");
                t.onServer(() -> FrequencyData.get(t.server).untrack(there));

                // a dozen near ones don't push a far one off the list
                List<BlockPos> row = java.util.stream.IntStream.range(0, 12).mapToObj(i -> sender.offset(i, 0, 3)).toList();
                row.forEach(pos -> place(t, op, pos, true, 555));
                t.onServer(() -> {
                    FrequencyData.get(t.server).track(there, 555);
                    FrequencyData.get(t.server).setReceiver(there, false);
                });
                op.chat().clear();
                says(op, "wireless 555", "Frequency 555: 1 transmitter, 12 receivers");
                check(op.wasTold("and 2 more, further away") && op.wasTold("Not outlined, too far away:\n " + far.getX() + " " + far.getY() + " " + far.getZ() + " transmitter, "),
                    "the far one can't be found: " + op.chat());
                t.onServer(() -> {
                    FrequencyData.get(t.server).untrack(there);
                    row.forEach(pos -> t.player(op).level().setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState()));
                });
                t.waitFor("them to be hidden", () -> op.glows().isEmpty());

                // another world, back, and dying
                says(op, "wireless 1234", "Frequency 1234: 1 transmitter, 1 receiver");
                shown(t, op, sender, GREEN, "1234\nTransmitter");
                t.command("solsmod-sub create wirelesssub void");
                op.command("solsmod-sub join wirelesssub");
                t.waitFor("the sub server", () -> t.player(op).level().dimension().identifier().getPath().equals("sub_wirelesssub"));
                ServerTests.sleep(1500);
                check(op.glows().isEmpty(), "the lobby's blocks are shown in a sub server: " + op.glows());
                op.chat().clear();
                says(op, "wireless 1234", "Other worlds: 2 in overworld");
                op.command("lobby");
                t.waitFor("the lobby", () -> t.player(op).level() == t.server.overworld());
                shown(t, op, sender, GREEN, "1234\nTransmitter");
                shown(t, op, second, RED, "1234\nReceiver");
                t.command("kill WirelessOp");
                t.waitFor("them to die", () -> t.player(op).isDeadOrDying());
                op.respawn();
                t.waitFor("them to respawn", () -> !t.player(op).isDeadOrDying());
                shown(t, op, sender, GREEN, "1234\nTransmitter");

                t.command("deop WirelessOp");
                t.waitFor("it to be hidden without op", () -> op.glows().isEmpty() && op.texts().isEmpty());
            } finally {
                t.command("deop WirelessOp");
                t.onServer(() -> List.of(sender, first, second, other, blank).forEach(p -> t.server.overworld().setBlockAndUpdate(p, Blocks.AIR.defaultBlockState())));
            }
        });
        tests.put("wireless view: what a restart reads back", t -> t.onServer(() -> {
            FrequencyData data = new FrequencyData();
            GlobalPos in = GlobalPos.of(t.server.overworld().dimension(), new BlockPos(1, 2, 3));
            GlobalPos out = GlobalPos.of(t.server.overworld().dimension(), new BlockPos(4, 5, 6));
            data.track(in, 5);
            data.setReceiver(in, true);
            data.track(out, 5);
            data.setReceiver(out, false);
            JsonObject saved = FrequencyData.CODEC.encodeStart(JsonOps.INSTANCE, data).getOrThrow().getAsJsonObject();
            FrequencyData back = FrequencyData.CODEC.parse(JsonOps.INSTANCE, saved).getOrThrow();
            check(Boolean.TRUE.equals(back.isReceiver(in)) && Boolean.FALSE.equals(back.isReceiver(out)), "it lost which are receivers: " + saved);
            back.track(in, 6);
            check(Boolean.TRUE.equals(back.isReceiver(in)), "a new frequency made it forget it's a receiver");
            back.untrack(in);
            check(back.isReceiver(in) == null, "a removed block is remembered");
            // a server from before 1.97.0
            saved.remove("receivers");
            saved.remove("transmitters");
            FrequencyData old = FrequencyData.CODEC.parse(JsonOps.INSTANCE, saved).getOrThrow();
            check(old.isTracked(in, 5) && old.isReceiver(in) == null, "it can't read what an older version saved");
        }));
    }

    private static void place(ServerTests t, TestClient c, BlockPos pos, boolean receiver, int frequency) {
        t.onServer(() -> {
            ServerLevel level = t.player(c).level();
            level.setBlockAndUpdate(pos, WirelessRedstone.WIRELESS_BLOCK.defaultBlockState().setValue(WirelessRedstoneBlock.RECEIVER, receiver));
            ((WirelessRedstoneBlockEntity) level.getBlockEntity(pos)).setFrequency(frequency);
        });
    }

    /** Stands on top of it, looking down at it. */
    private static void look(ServerTests t, TestClient c, BlockPos at) {
        t.command("tp " + c.name + " " + (at.getX() + 0.5) + " " + (at.getY() + 1) + " " + (at.getZ() + 0.5) + " 0 90");
        t.waitFor("them to look at it", () -> t.player(c).blockPosition().equals(at.above()) && t.player(c).getXRot() > 89);
    }

    private static void shown(ServerTests t, TestClient c, BlockPos at, int color, String text) {
        t.waitFor(at + " to be shown in " + Integer.toHexString(color) + " as " + text, () ->
            Integer.valueOf(color).equals(c.glows().get(at)) && text.equals(c.texts().get(at)));
    }

    private static void hidden(ServerTests t, TestClient c, BlockPos at) {
        t.waitFor(at + " to be hidden", () -> !c.glows().containsKey(at) && !c.texts().containsKey(at));
    }

    private WirelessViewTest() {
    }
}
