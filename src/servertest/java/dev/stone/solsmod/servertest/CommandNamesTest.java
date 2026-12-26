package dev.stone.solsmod.servertest;

import static dev.stone.solsmod.servertest.ServerTests.check;

import dev.stone.solsmod.pearl.NpcCrowd;
import dev.stone.solsmod.pearl.NpcInventory;
import dev.stone.solsmod.sub.SubServers;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.decoration.Mannequin;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.CommandBlockEntity;

/** Names typed in commands: a disguised player's shown name, and Pearl Drop NPCs, work like a player's own name. */
final class CommandNamesTest {
    static void register(Map<String, ServerTests.Test> tests) {
        tests.put("command names: disguised players", t -> {
            TestClient op = t.join("NamesOp");
            TestClient hidden = t.join("RealName");
            t.command("op NamesOp");
            t.command("op RealName");
            t.safe(op);
            t.safe(hidden);
            says(hidden, "disguise Thunder", "You now show as Thunder");

            does(t, op, "gamemode survival Thunder", () -> t.player(hidden).gameMode() == GameType.SURVIVAL);
            does(t, op, "gamemode creative thunder", () -> t.player(hidden).gameMode() == GameType.CREATIVE);
            does(t, op, "gamemode adventure RealName", () -> t.player(hidden).gameMode() == GameType.ADVENTURE);
            does(t, op, "give Thunder diamond 3", () -> t.player(hidden).getInventory().countItem(Items.DIAMOND) == 3);
            does(t, op, "effect give Thunder speed 60", () -> t.player(hidden).hasEffect(MobEffects.SPEED));
            does(t, op, "tp Thunder ~3 ~ ~", () -> t.player(hidden).distanceTo(t.player(op)) > 2.5F);
            does(t, op, "tp NamesOp Thunder", () -> t.player(hidden).distanceTo(t.player(op)) < 0.5F);
            does(t, op, "msg Thunder psst", () -> hidden.wasTold("psst"));

            // teleport requests go by the shown name too, and never say the real one
            says(op, "tpa Thunder", "Asked Thunder if you can come");
            t.waitFor("the request", () -> hidden.wasTold("NamesOp wants to teleport to you"));
            says(hidden, "tpdeny NamesOp", "Denied NamesOp's request");
            t.waitFor("the answer", () -> op.wasTold("Thunder said no to teleporting"));
            says(hidden, "tpahere NamesOp", "Asked NamesOp to come to you");
            t.waitFor("the request", () -> op.wasTold("Thunder wants you to teleport to them"));
            says(op, "tpdeny Thunder", "Denied Thunder's request");

            // a rank stays with the account, so it isn't given to whoever is really called that
            says(op, "solsmod-rank Thunder builder", "Thunder is somebody's disguise");

            says(op, "op Thunder", "Thunder is somebody's disguise");
            // however it's typed or looked up, it's named as it's shown
            says(op, "solsmod-rank thunder builder", "Thunder is somebody's disguise");
            says(op, "op thunder", "Thunder is somebody's disguise");
            says(op, "ban Thunder", "Thunder is somebody's disguise");
            says(op, "ban thunder", "Thunder is somebody's disguise");

            // changed their disguise after asking: the button still works
            says(hidden, "tpahere NamesOp", "Asked NamesOp to come to you");
            says(hidden, "disguise Lightning", "You now show as Lightning");
            says(op, "tpdeny Thunder", "Denied Lightning's request");
            says(hidden, "disguise Thunder", "You now show as Thunder");

            // players who may not know who it is don't find out by trying real names
            TestClient plain = t.join("PlainOne");
            t.safe(plain);
            says(plain, "msg RealName hi", "No player was found");
            says(plain, "tpa RealName", "RealName isn't online");
            says(plain, "tpa Thunder", "Asked Thunder if you can come");
            does(t, plain, "msg Thunder boo", () -> hidden.wasTold("boo"));
            t.leave(plain);

            // a command block's command for someone who's offline doesn't go to a player disguised as them
            t.onServer(() -> {
                ServerLevel level = t.player(op).level();
                BlockPos pos = t.player(op).blockPosition().above(20);
                for (String command : List.of("give Thunder gold_ingot", "give RealName iron_ingot")) {
                    level.setBlockAndUpdate(pos, Blocks.COMMAND_BLOCK.defaultBlockState());
                    var block = ((CommandBlockEntity) level.getBlockEntity(pos)).getCommandBlock();
                    block.setCommand(command);
                    block.performCommand(level);
                    level.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
                }
            });
            check(t.fromServer(() -> t.player(hidden).getInventory().countItem(Items.GOLD_INGOT)) == 0, "the disguised one got what a command block gave Thunder");
            check(t.fromServer(() -> t.player(hidden).getInventory().countItem(Items.IRON_INGOT)) == 1, "a command block couldn't give to the real name");

            // the player it really belongs to comes first
            TestClient real = t.join("Thunder");
            t.command("give Thunder emerald 1");
            t.waitFor("the real Thunder's emerald", () -> t.player(real).getInventory().countItem(Items.EMERALD) == 1);
            check(t.fromServer(() -> t.player(hidden).getInventory().countItem(Items.EMERALD)) == 0, "the disguised one got the real one's item");
            t.leave(real);
            // now there's a real one who plays here: ops can still rank them while someone wears their name
            says(op, "solsmod-rank Thunder builder", "Thunder is now builder");
            says(op, "solsmod-rank Thunder none", "Thunder is now unranked");

            says(hidden, "undisguise", "You show as yourself again");
            says(op, "gamemode survival Thunder", "No player was found");
            t.command("deop NamesOp");
            t.command("deop RealName");
        });

        tests.put("command names: NPCs", t -> {
            TestClient op = t.join("NpcOp");
            t.command("op NpcOp");
            t.safe(op);
            ServerLevel here = t.fromServer(() -> t.player(op).level());
            Mannequin bob = npc(t, here, op, "Bob", 2, "solsmod_npc");

            does(t, op, "give Bob diamond_sword", () -> bob.getMainHandItem().is(Items.DIAMOND_SWORD));
            says(op, "give bob cobblestone 100", "Gave 100 [Cobblestone] to Bob");
            check(t.fromServer(() -> NpcInventory.count(bob, Items.COBBLESTONE)) == 100, "Bob didn't get 100 cobblestone");
            says(op, "give Bob cobblestone 6401", "Can't give more than 6400");
            does(t, op, "item replace entity Bob armor.head with iron_helmet", () -> bob.getItemBySlot(EquipmentSlot.HEAD).is(Items.IRON_HELMET));
            does(t, op, "effect give Bob speed 60", () -> bob.hasEffect(MobEffects.SPEED));
            does(t, op, "enchant Bob sharpness 2", () -> bob.getMainHandItem().isEnchanted());
            does(t, op, "tp Bob ~4 ~ ~", () -> bob.distanceTo(t.player(op)) > 3.0F);
            does(t, op, "tp Bob NpcOp", () -> bob.distanceTo(t.player(op)) < 1.0F);
            does(t, op, "execute as Bob run give @s stick 2", () -> NpcInventory.count(bob, Items.STICK) == 2);

            says(op, "clear Bob cobblestone 0", "Found 100 matching item(s) on player Bob");
            check(t.fromServer(() -> NpcInventory.count(bob, Items.COBBLESTONE)) == 100, "counting took them");
            says(op, "clear Bob cobblestone 70", "Removed 70 item(s) from player Bob");
            check(t.fromServer(() -> NpcInventory.count(bob, Items.COBBLESTONE)) == 30, "it should have 30 left");
            does(t, op, "clear Bob", () -> bob.getMainHandItem().isEmpty() && bob.getItemBySlot(EquipmentSlot.HEAD).isEmpty()
                && NpcInventory.of(bob).stream().allMatch(s -> s.isEmpty()));
            says(op, "clear Bob", "No items were found on player Bob");

            // what doesn't fit falls at its feet
            t.command("give Bob dirt 2368"); // 37 stacks
            t.waitFor("the dirt that didn't fit", () -> !here.getEntitiesOfClass(ItemEntity.class, bob.getBoundingBox().inflate(3), e -> e.getItem().is(Items.DIRT)).isEmpty());
            t.command("kill @e[type=item]");

            says(op, "gamemode survival Bob", "Bob is an NPC, and this command only works on real players");
            says(op, "gamemode survival Nobody", "No player was found");
            says(op, "give Nobody stick", "No player was found");
            does(t, op, "give NpcOp stick 5", () -> t.player(op).getInventory().countItem(Items.STICK) == 5);
            does(t, op, "clear NpcOp stick", () -> t.player(op).getInventory().countItem(Items.STICK) == 0);

            // two with one name: a command for one takes the nearest, others all of them
            Mannequin far = npc(t, here, op, "Bob", 6, "solsmod_npc");
            does(t, op, "damage Bob 1", () -> bob.getHealth() < bob.getMaxHealth());
            check(t.fromServer(() -> far.getHealth() == far.getMaxHealth()), "the Bob further away was hit");
            says(op, "give Bob stick", "Gave 1 [Stick] to 2 players");
            does(t, op, "kill Bob", () -> !bob.isAlive() && !far.isAlive());

            // spaces and long names
            Mannequin spaced = npc(t, here, op, "Big Bad Bob The Second", 2, "solsmod_npc");
            does(t, op, "kill \"Big Bad Bob The \"", () -> !spaced.isAlive());

            // join NPCs aren't in it, and neither are NPCs in another sub server (the console finds those)
            Mannequin join = npc(t, here, op, "Joiner", 2, "solsmod_sub_npc");
            says(op, "kill Joiner", "No entity was found");
            check(t.fromServer(join::isAlive), "a join NPC was killed");
            t.onServer(join::discard);
            t.command("solsmod-sub create namestest flat");
            t.waitFor("the sub server", () -> SubServers.names().contains("namestest"));
            t.command("execute in solsmod:sub_namestest run forceload add 0 0");
            ServerLevel sub = t.fromServer(() -> {
                for (ServerLevel l : t.server.getAllLevels()) {
                    if (l.dimension().identifier().toString().equals("solsmod:sub_namestest")) {
                        return l;
                    }
                }
                return null;
            });
            t.waitFor("its chunk", () -> sub.isPositionEntityTicking(new BlockPos(2, 100, 2)));
            Mannequin away = t.fromServer(() -> make(sub, 2, 100, 2, "Faraway", "solsmod_npc"));
            says(op, "kill Faraway", "No entity was found");
            check(t.fromServer(away::isAlive), "an NPC in another sub server was killed");
            t.command("kill Faraway");
            t.waitFor("the console to kill it", () -> !away.isAlive());

            // only ops
            TestClient plain = t.join("NotAnOp");
            t.safe(plain);
            Mannequin last = npc(t, here, op, "Last", 2, "solsmod_npc");
            plain.command("kill Last");
            plain.command("give Last stick");
            ServerTests.sleep(1000);
            check(plain.disconnected() == null, "the player who isn't an op was kicked");
            check(t.fromServer(() -> last.isAlive() && NpcInventory.count(last, Items.STICK) == 0), "someone who isn't an op used a command on an NPC");
            t.command("deop NpcOp");
            t.onServer(last::discard);
        });

        tests.put("command names: an NPC resting in a crowd", t -> {
            TestClient op = t.join("CrowdOp");
            t.command("op CrowdOp");
            t.safe(op);
            ServerLevel here = t.fromServer(() -> t.player(op).level());
            List<Mannequin> crowd = t.fromServer(() -> {
                List<Mannequin> all = new ArrayList<>();
                for (int i = 0; i < NpcCrowd.SMALL + 20; i++) {
                    Mannequin m = make(here, t.player(op).getX() + 2 + i % 25 * 0.5, t.player(op).getY(), t.player(op).getZ() + i / 25 * 0.5, "Crowd" + i, "solsmod_npc");
                    m.setNoGravity(false);
                    all.add(m);
                }
                return all;
            });
            Mannequin one = crowd.get(7);
            NpcCrowd.Member member = (NpcCrowd.Member) one;
            t.waitFor("it to rest", member::solsmod$resting);
            does(t, op, "give Crowd7 iron_sword", () -> one.getMainHandItem().is(Items.IRON_SWORD));
            t.waitFor("it to rest again", member::solsmod$resting);
            op.command("enchant Crowd7 sharpness 1"); // changes the sword without telling the NPC
            t.waitFor("it to get up", () -> one.getMainHandItem().isEnchanted() && !member.solsmod$resting());
            // only looking for it (any player can type /msg) leaves it alone
            t.waitFor("it to rest once more", member::solsmod$resting);
            says(op, "msg Crowd7 hi", "Crowd7 is an NPC");
            check(t.fromServer(member::solsmod$resting), "a message got it up");
            does(t, op, "kill Crowd7", () -> !one.isAlive());
            check(t.fromServer(() -> crowd.stream().filter(Mannequin::isAlive).count()) == NpcCrowd.SMALL + 19, "others died too");
            t.onServer(() -> crowd.forEach(Mannequin::discard));
            t.command("deop CrowdOp");
        });
    }

    private static Mannequin npc(ServerTests t, ServerLevel level, TestClient near, String name, double away, String tag) {
        return t.fromServer(() -> make(level, t.player(near).getX() + away, t.player(near).getY(), t.player(near).getZ(), name, tag));
    }

    private static Mannequin make(ServerLevel level, double x, double y, double z, String name, String tag) {
        Mannequin m = new Mannequin(EntityTypes.MANNEQUIN, level);
        m.snapTo(x, y, z, 0.0F, 0.0F);
        m.setCustomName(Component.literal(name));
        m.setNoGravity(true);
        m.addTag(tag);
        level.addFreshEntity(m);
        return m;
    }

    static void does(ServerTests t, TestClient c, String command, BooleanSupplier done) {
        c.command(command);
        long until = System.currentTimeMillis() + 10000;
        while (!t.fromServer(done::getAsBoolean)) {
            check(System.currentTimeMillis() < until, "/" + command + " did nothing, last told: " + last(c));
            ServerTests.sleep(50);
        }
    }

    /** Types a command and waits for an answer with this in it. */
    static void says(TestClient c, String command, String answer) {
        int before = c.chat().size();
        c.command(command);
        long until = System.currentTimeMillis() + 10000;
        while (c.chat().stream().skip(before).noneMatch(m -> m.getString().contains(answer))) {
            check(System.currentTimeMillis() < until, "/" + command + " should answer \"" + answer + "\", last told: " + last(c));
            ServerTests.sleep(50);
        }
    }

    private static String last(TestClient c) {
        var chat = c.chat();
        return chat.isEmpty() ? "nothing" : chat.get(chat.size() - 1).getString();
    }

    private CommandNamesTest() {
    }
}
