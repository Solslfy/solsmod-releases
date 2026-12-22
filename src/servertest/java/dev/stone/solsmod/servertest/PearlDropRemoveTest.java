package dev.stone.solsmod.servertest;

import static dev.stone.solsmod.servertest.ServerTests.check;
import static dev.stone.solsmod.servertest.ServerTests.sleep;

import com.zack858.orbitalstrikewemmbu.OrbitalStrikeWemmbuMod;
import dev.stone.solsmod.SolsMod;
import dev.stone.solsmod.pearl.PearlDropBlockEntity;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;

/** Clicking a Pearl Drop: a totem adds NPCs, red concrete removes them. */
final class PearlDropRemoveTest {
    private static final String SUB = "removetest";
    private static final String DIM = "solsmod:sub_" + SUB;
    private static final BlockPos BLOCK = new BlockPos(2, 100, 0);

    static void register(Map<String, ServerTests.Test> tests) {
        tests.put("pearl drop: red concrete removes NPCs", t -> {
            t.command("solsmod-sub create " + SUB + " flat");
            t.waitFor("the sub server", () -> subs().contains(SUB));
            TestClient c = t.join("PearlOp");
            t.command("op PearlOp");
            t.onServer(() -> dev.stone.solsmod.sub.SubServers.join(t.player(c), SUB));
            t.command("gamemode survival PearlOp");
            t.command("execute in " + DIM + " run forceload add -6 -6 6 6");
            t.command("execute in " + DIM + " run fill -6 99 -6 6 99 6 minecraft:stone");
            t.command("execute in " + DIM + " run tp PearlOp 0.5 100 0.5");
            t.waitFor("the player to arrive", () -> t.player(c).level().dimension().identifier().toString().equals(DIM) && t.player(c).getY() >= 99.9);
            sleep(1000);
            t.onServer(() -> {
                OrbitalStrikeWemmbuMod.mainConfig().setPearlDropNpcsPerClick(2);
                t.player(c).level().setBlockAndUpdate(BLOCK, SolsMod.PEARL_DROP.defaultBlockState());
            });

            click(t, c, Items.TOTEM_OF_UNDYING, "Bob", 2);
            click(t, c, Items.TOTEM_OF_UNDYING, null, 4);
            click(t, c, Items.TOTEM_OF_UNDYING, null, 6);
            click(t, c, Items.CONCRETE.red(), "bob", 4);
            click(t, c, Items.CONCRETE.red(), "bob", 4); // none left with that name
            t.onServer(() -> OrbitalStrikeWemmbuMod.mainConfig().setPearlDropNpcsPerClick(3));
            click(t, c, Items.CONCRETE.red(), null, 1);
            t.command("deop PearlOp");
            click(t, c, Items.CONCRETE.red(), null, 1); // ops only
            t.command("op PearlOp");
            click(t, c, Items.CONCRETE.red(), null, 0);
            click(t, c, Items.CONCRETE.red(), null, 0);
        });
    }

    private static java.util.Collection<String> subs() {
        return dev.stone.solsmod.sub.SubServers.names();
    }

    private static void click(ServerTests t, TestClient c, Item item, String name, int linked) {
        t.onServer(() -> {
            ItemStack stack = new ItemStack(item);
            if (name != null) {
                stack.set(DataComponents.CUSTOM_NAME, Component.literal(name));
            }
            t.player(c).getInventory().setItem(c.slot(), stack);
        });
        t.waitFor("the item to show up", () -> c.held().is(item) && java.util.Objects.equals(name,
            c.held().get(DataComponents.CUSTOM_NAME) == null ? null : c.held().get(DataComponents.CUSTOM_NAME).getString()));
        c.useOn(BLOCK, item == Items.CONCRETE.red());
        String what = "clicking with " + item + (name == null ? "" : " named " + name);
        t.waitFor(what + " to leave " + linked + " linked", () -> t.player(c).level().getBlockEntity(BLOCK) instanceof PearlDropBlockEntity be && be.linkedCount() == linked);
        sleep(1000); // and it stays like that, also when nothing should change
        t.onServer(() -> {
            var level = t.player(c).level();
            int now = level.getBlockEntity(BLOCK) instanceof PearlDropBlockEntity be ? be.linkedCount() : -1;
            check(now == linked, what + " should leave " + linked + " linked but left " + now);
            check(level.getBlockState(BLOCK.above()).is(Blocks.AIR), what + " placed a block");
            check(t.player(c).getInventory().getItem(c.slot()).is(item), what + " used the item up");
        });
        check(c.held().is(item), what + ": the player doesn't see the item in their hand anymore");
    }

    private PearlDropRemoveTest() {
    }
}
