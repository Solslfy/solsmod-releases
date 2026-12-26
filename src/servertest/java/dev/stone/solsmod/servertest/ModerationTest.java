package dev.stone.solsmod.servertest;

import static dev.stone.solsmod.servertest.CommandNamesTest.does;
import static dev.stone.solsmod.servertest.CommandNamesTest.says;
import static dev.stone.solsmod.servertest.ServerTests.check;

import dev.stone.solsmod.sub.Freeze;
import dev.stone.solsmod.sub.SubServers;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/** Moderation, and that a rank only gives what the Owner turned on for it. */
final class ModerationTest {
    private static final String UNKNOWN = "Unknown or incomplete command";
    private static final List<String> ALL = List.of("kick ModPlain", "ban ModPlain", "tempban ModPlain 1d", "unban ModPlain", "pardon ModPlain", "mute ModPlain",
        "unmute ModPlain", "warn ModPlain x", "unwarn ModPlain", "freeze ModPlain", "unfreeze ModPlain", "invsee ModPlain", "history ModPlain", "staffchat x", "sc x", "tp ModPlain");

    static void register(Map<String, ServerTests.Test> tests) {
        add(tests, "moderation: a rank only gives what's turned on", t -> {
            TestClient mod = t.join("ModStaff");
            TestClient plain = t.join("ModPlain");
            t.safe(mod);
            t.safe(plain);
            t.command("solsmod-rank create mod red");
            t.command("solsmod-rank ModStaff mod");
            for (String command : ALL) {
                says(mod, command, UNKNOWN);
            }
            // each permission gives its own commands and no other's
            Map<String, List<String>> gives = Map.of("kick", List.of("kick"), "ban", List.of("ban", "tempban", "unban", "pardon"), "mute", List.of("mute", "unmute"),
                "warn", List.of("warn", "unwarn"), "freeze", List.of("freeze", "unfreeze"), "invsee", List.of("invsee"), "teleport", List.of("tp", "teleport"));
            for (var perm : gives.entrySet()) {
                t.command("solsmod-rank edit mod perm " + perm.getKey() + " on");
                boolean staff = !perm.getKey().equals("teleport");
                t.waitFor(perm.getKey() + " to be suggested", () -> perm.getValue().stream().allMatch(mod::knowsCommand));
                for (var other : gives.entrySet()) {
                    check(other.getKey().equals(perm.getKey()) || other.getValue().stream().noneMatch(mod::knowsCommand), perm.getKey() + " also gives " + other.getKey());
                }
                for (String command : List.of("history", "staffchat", "sc")) {
                    check(mod.knowsCommand(command) == staff, perm.getKey() + (staff ? " doesn't give /" : " gives /") + command);
                }
                check(gives.values().stream().flatMap(List::stream).noneMatch(plain::knowsCommand), "a player with no rank got " + perm.getKey());
                t.command("solsmod-rank edit mod perm " + perm.getKey() + " off");
                t.waitFor(perm.getKey() + " to be gone", () -> perm.getValue().stream().noneMatch(mod::knowsCommand));
            }

            // all of it at once, in the menu
            t.command("op ModPlain");
            says(plain, "solsmod-rank perms mod", ""); // until there's an Owner, ops are
            t.waitFor("the permissions menu", () -> t.player(plain).containerMenu.getSlot(0).getItem().is(Items.LEATHER_BOOTS)
                || t.player(plain).containerMenu.getSlot(0).getItem().is(Items.ENDER_PEARL));
            t.waitFor("their game to have it open", () -> plain.menu() != 0);
            plain.clickMenu(18);
            t.waitFor("all moderation", () -> mod.knowsCommand("ban") && mod.knowsCommand("invsee") && mod.knowsCommand("tp"));
            plain.clickMenu(1);
            t.waitFor("one of them to go off again", () -> !mod.knowsCommand("kick") && mod.knowsCommand("ban"));
            plain.clickMenu(1);
            t.waitFor("it to come back", () -> mod.knowsCommand("kick"));
            // whoever loses the right to change ranks can't click on
            t.command("deop ModPlain");
            plain.clickMenu(18);
            t.waitFor("the menu to close", () -> plain.menu() == 0);
            check(mod.knowsCommand("ban"), "someone who isn't an op any more took the permissions away");
            says(mod, "solsmod-rank perms mod", UNKNOWN);

            // /tp is only for themselves, to players
            t.command("tp ModPlain 40.5 101 40.5");
            t.onServer(() -> t.player(plain).level().setBlockAndUpdate(new BlockPos(40, 100, 40), Blocks.STONE.defaultBlockState()));
            does(t, mod, "tp ModPlain", () -> t.player(mod).position().distanceTo(t.player(plain).position()) < 1);
            says(mod, "tp 0 100 0", "Incorrect argument for command");
            says(mod, "tp ModPlain ModStaff", "Incorrect argument for command");
            says(mod, "tp @a", "Selector not allowed");
            // the rest of what an op can do isn't theirs
            for (String command : List.of("give ModStaff diamond", "op ModStaff", "ban-ip 1.2.3.4", "solsmod-rank ModStaff owner", "execute as ModPlain run say x")) {
                says(mod, command, UNKNOWN);
            }
            // someone else can't use their rank for them, and the other way round
            t.onServer(() -> t.server.getCommands().performPrefixedCommand(t.player(mod).createCommandSourceStack()
                .withSource(net.minecraft.commands.CommandSource.NULL), "warn ModPlain a sign"));
            says(mod, "history ModPlain", "ModPlain: no warnings");
        });

        add(tests, "moderation: staff chat toggle", t -> {
            TestClient mod = t.join("ModStaff");
            TestClient plain = t.join("ModPlain");
            TestClient op = t.join("ModOp");
            rank(t, mod);
            t.command("op ModOp");
            says(plain, "sc", UNKNOWN);
            says(mod, "sc", "Staff chat on");
            mod.say("private first");
            t.waitFor("ranked staff message", () -> op.wasTold("[Staff] [MOD] ModStaff: private first"));
            says(mod, "staffchat one shot", "ModStaff: one shot");
            mod.say("private again");
            t.waitFor("still in staff chat", () -> op.wasTold("[Staff] [MOD] ModStaff: private again"));
            t.command("mute ModStaff 10m");
            mod.say("private muted");
            t.waitFor("mute in staff mode", () -> mod.wasTold("Not sent: you're muted"));
            t.command("unmute ModStaff");
            says(mod, "staffchat", "Staff chat off");
            mod.say("public again");
            t.waitFor("public chat", () -> plain.wasTold("public again"));
            says(mod, "staffchat", "Staff chat on");
            t.command("solsmod-rank ModStaff none");
            mod.say("private after demotion");
            t.waitFor("staff access lost", () -> mod.wasTold("no longer have staff access"));
            check(!op.wasTold("private muted"), "muted player could still send");
            check(!op.wasTold("private after demotion"), "demoted player could still send");
            // a disguised op: whoever may know who they are sees the real rank, the others only what everyone sees
            rank(t, mod);
            says(op, "disguise ModMask", "You now show as ModMask");
            says(op, "sc", "Staff chat on");
            op.say("private masked");
            t.waitFor("the disguise", () -> mod.wasTold("[Staff] ModMask: private masked") && op.wasTold("[Staff] [OP] ModOp: private masked"));
            check(!mod.wasTold("ModOp: private masked"), "the staff chat gave a disguise away");
            t.command("undisguise ModOp");
            t.leave(op);
            TestClient back = t.join("ModOp");
            back.say("public after reconnect");
            t.waitFor("session reset", () -> plain.wasTold("public after reconnect"));
            check(!plain.wasTold("private") && !plain.wasTold("one shot"), "staff chat leaked");
        });

        add(tests, "moderation: who it can be done to", t -> {
            TestClient mod = t.join("ModStaff");
            TestClient other = t.join("ModStaff2");
            TestClient op = t.join("ModOp");
            TestClient owner = t.join("ModOwner");
            t.safe(mod);
            rank(t, mod);
            t.command("solsmod-rank create helper aqua");
            t.command("solsmod-rank edit helper perm mute on");
            t.command("solsmod-rank ModStaff2 helper");
            t.command("op ModOp");
            t.command("solsmod-rank ModOwner owner");
            for (String command : List.of("kick", "ban", "mute", "freeze", "invsee")) {
                says(mod, command + " ModStaff", "You can't do that to yourself");
                says(mod, command + " ModOp", "You can't do that to an op");
                says(mod, command + " ModOwner", "You can't do that to the Owner");
                says(op, command + " ModOwner", "You can't do that to the Owner");
                says(mod, command + " ModStaff2", "You can't do that to staff whose rank is as high as yours"); // both layer 10
            }
            says(mod, "warn ModOwner x", "You can't do that to the Owner");
            says(op, "execute as ModOwner run mute ModOwner", "You can't do that to the Owner");
            t.command("solsmod-rank edit mod layer 15");
            says(other, "mute ModStaff", "You can't do that to staff whose rank is as high as yours");
            says(mod, "mute ModStaff2 1h", "Muted ModStaff2 for 1h");
            // they can't undo it themselves, and it stops the staff chat too
            says(other, "unmute ModStaff2", "You can't do that to yourself");
            says(other, "staffchat hi", "Not sent: you're muted for ");
            says(op, "unmute ModStaff2", "Unmuted ModStaff2");
            // the Owner can do it to an op, and a rank that's only looks is nobody's boss
            says(owner, "mute ModOp 5m", "Muted ModOp for 5m");
            says(op, "say hello all", "Not sent: you're muted");
            says(op, "execute run say hello all", "Not sent: you're muted");
            says(owner, "unmute ModOp", "Unmuted ModOp");
            t.command("solsmod-rank create vip gold");
            t.command("solsmod-rank edit vip layer 90");
            t.command("solsmod-rank ModStaff2 vip");
            says(mod, "warn ModStaff2 be nice", "ModStaff2 has 1 warning now");
            check(other.wasTold("Staff warned you: be nice"), "they weren't told about the warning");

            // staff see it, everyone else doesn't, and a vanished op isn't given away
            t.waitFor("the staff to hear it", () -> op.wasTold("[Staff] ModStaff warned ModStaff2: be nice") && owner.wasTold("[Staff] ModStaff warned ModStaff2: be nice"));
            check(!other.wasTold("[Staff]") || other.chat().stream().noneMatch(m -> m.getString().contains("warned ModStaff2")), "someone who isn't staff was told");
            says(op, "vanish", "You're vanished");
            does(t, op, "warn ModStaff2 again", () -> mod.wasTold("[Staff] Staff warned ModStaff2: again"));
            says(mod, "history ModStaff2", "warned by Staff: again");
            says(op, "staffchat psst", "1 staff didn't get that: you're vanished");
            t.waitFor("the Owner to get it", () -> owner.wasTold("[Staff] [OP] ModOp: psst"));
            check(!mod.wasTold("psst"), "the staff chat gave a vanished op away");
            // an account's UUID is public, and finds them too (the ones only for players never take one, like in the game itself)
            says(mod, "tp " + op.uuid(), "No entity was found");
            for (String command : List.of("kick ", "freeze ", "invsee ")) {
                says(mod, command + op.uuid(), "Only players may be affected by this command");
            }
            does(t, owner, "freeze ModOp quiet", () -> op.wasTold("You're frozen: quiet"));
            does(t, owner, "unfreeze ModOp", () -> op.wasTold("You can move again"));
            check(mod.chat().stream().noneMatch(m -> m.getString().contains("froze ModOp")), "staff were told a vanished op is here");
            says(op, "vanish", "Everyone can see you again");
            says(mod, "history ModStaff2", "warned by Staff: again"); // not the name now that they're back
            does(t, mod, "sc hello staff", () -> op.wasTold("[Staff] [MOD] ModStaff: hello staff") && mod.wasTold("[Staff] [MOD] ModStaff: hello staff"));
            check(!other.wasTold("hello staff"), "someone who isn't staff reads the staff chat");
            says(mod, "unwarn ModStaff2", "Took back ModStaff2's last warning (again). They have 1 now");
            says(mod, "unwarn ModStaff2", "They have 0 now");
            says(mod, "unwarn ModStaff2", "ModStaff2 has no warnings");

            // a disguise: staff mean who they see, whoever can look up the name is told to
            says(op, "disguise ModStaff2 ModMask", "ModStaff2 now shows as ModMask");
            says(op, "mute ModMask", "ModMask is somebody's disguise");
            says(mod, "mute ModMask 10m", "Muted ModMask for 10m");
            t.waitFor("the right one to be muted", () -> other.wasTold("You were muted for 10m"));
            check(!mod.wasTold("ModStaff2 for 10m"), "staff who can't know were told who it is");
            check(suggests(t, mod, "unmute ").equals(List.of("ModMask")), "the suggestions say who it is: " + suggests(t, mod, "unmute "));
            check(suggests(t, op, "unmute ").equals(List.of("ModStaff2")), "an op isn't told the real name: " + suggests(t, op, "unmute "));
            says(mod, "unmute ModMask", "Unmuted ModMask");
            says(mod, "ban ModMask", "Banned ModMask");
            t.waitFor("them to be gone", () -> t.player(other) == null);
            says(mod, "unban ModMask", "Unbanned ModMask");
            // the same when somebody who isn't here is really called that: it's for the one staff see
            t.leave(t.join("ModReal"));
            TestClient masked = t.join("ModStaff2");
            says(op, "disguise ModStaff2 ModReal", "ModStaff2 now shows as ModReal");
            says(mod, "mute ModReal 10m", "Muted ModReal for 10m");
            t.waitFor("the one with that disguise to be muted", () -> masked.wasTold("You were muted for 10m"));
            says(mod, "unmute ModReal", "Unmuted ModReal");
            t.waitFor("them to hear it", () -> masked.wasTold("You can talk again"));
            // an op gets the account that's really called that, and hears that it isn't who they see
            says(op, "history ModReal", "The ModReal online is somebody's disguise");
            t.leave(masked);
            says(owner, "disguise ModStorm", "You now show as ModStorm");
            says(mod, "kick ModStorm", "You can't do that to ModStorm");
            says(op, "kick ModOwner", "You can't do that to the Owner");
            t.command("undisguise ModOwner");
            t.leave(other);
            t.join("ModStaff2");
            t.command("undisguise ModStaff2");
        });

        add(tests, "moderation: bans and kicks", t -> {
            TestClient mod = t.join("ModStaff");
            TestClient plain = t.join("ModPlain");
            rank(t, mod);
            says(mod, "kick ModPlain be nice", "Kicked ModPlain: be nice");
            t.waitFor("the kick", () -> "You were kicked: be nice".equals(plain.disconnected()));
            says(mod, "kick ModPlain", "No player was found");
            t.waitFor("them to be gone", () -> t.player(plain) == null);

            TestClient back = t.join("ModPlain");
            says(mod, "ban ModPlain 7 griefing", "How long? Use a time like");
            says(mod, "ban ModPlain 99y griefing", "That's too long");
            says(mod, "tempban ModPlain griefing", "How long?");
            check(back.disconnected() == null, "a typo banned them");
            says(mod, "ban ModPlain 7d griefing", "Banned ModPlain for 7d: griefing");
            t.waitFor("the ban", () -> "You're banned from this server for 7d: griefing".equals(back.disconnected()));
            check(refused(t, "ModPlain").contains("griefing"), "someone who's banned got in");
            says(mod, "history modplain", "ModPlain: banned for ");
            says(mod, "history ModPlain", "kicked by ModStaff: be nice");
            // again changes it, offline works, and a name that's a time isn't one
            says(mod, "ban ModPlain", "Banned ModPlain");
            says(mod, "history ModPlain", "ModPlain: banned, no warnings");
            t.command("ban ModPlain 1s");
            ServerTests.sleep(1500);
            TestClient after = t.join("ModPlain"); // it ran out
            t.leave(after);
            says(mod, "unban ModPlain", "ModPlain isn't banned from the server");
            says(mod, "ban ModNever", "Banned ModNever");
            check(refused(t, "ModNever").contains("banned"), "banned before they ever joined, and they got in");
            says(mod, "pardon ModNever", "Unbanned ModNever");
            // a selector still works for the console, and skips who it can't be done to
            TestClient again = t.join("ModPlain");
            t.command("solsmod-rank ModStaff owner");
            t.command("op ModPlain");
            says(again, "kick @a everyone out", "You can't do that to the Owner (ModStaff)");
            check(mod.disconnected() == null, "an op kicked the Owner");
            t.command("deop ModPlain");
            t.command("kick @a bye");
            t.waitFor("everyone to be kicked", () -> "You were kicked: bye".equals(mod.disconnected()) && "You were kicked: bye".equals(again.disconnected()));
        });

        add(tests, "moderation: mutes and warnings", t -> {
            TestClient mod = t.join("ModStaff");
            TestClient plain = t.join("ModPlain");
            rank(t, mod);
            says(mod, "mute ModPlain spam", "Muted ModPlain: spam");
            t.waitFor("them to hear it", () -> plain.wasTold("You were muted: spam"));
            plain.say("chat message one");
            t.waitFor("the reason", () -> plain.wasTold("Not sent: you're muted: spam"));
            for (String command : List.of("msg ModStaff psst", "tell ModStaff psst", "w ModStaff psst", "me psst")) {
                says(plain, command, "Not sent: you're muted");
            }
            ServerTests.sleep(300);
            check(!mod.wasTold("chat message one") && !mod.wasTold("psst"), "a muted player was heard");
            // everything else still works, and it lasts through rejoining and a restart
            says(plain, "list", "of a max of");
            restart(t);
            t.leave(plain);
            TestClient back = t.join("ModPlain");
            t.waitFor("the reminder", () -> back.wasTold("You're muted: spam"));
            says(back, "me psst", "Not sent: you're muted");
            says(mod, "unmute ModPlain", "Unmuted ModPlain");
            back.say("chat message two");
            t.waitFor("them to be heard again", () -> mod.wasTold("chat message two"));
            says(mod, "unmute ModPlain", "ModPlain isn't muted");
            says(mod, "mute ModPlain 2s", "Muted ModPlain for 2s");
            says(back, "me psst", "Not sent: you're muted for");
            t.waitFor("it to run out", () -> back.chat().stream().filter(m -> m.getString().equals("You can talk again")).count() == 2);
            back.say("chat message three");
            t.waitFor("them to be heard after it ran out", () -> mod.wasTold("chat message three"));
            // warned while they're away: they see it when they're back, once
            says(mod, "warn ModPlain", UNKNOWN_ARGUMENT);
            t.leave(back);
            says(mod, "warn ModPlain first", "ModPlain has 1 warning now");
            says(mod, "warn ModPlain second", "ModPlain has 2 warnings now");
            TestClient warned = t.join("ModPlain");
            t.waitFor("both warnings", () -> warned.wasTold("Staff warned you: first") && warned.wasTold("Staff warned you: second"));
            t.leave(warned);
            TestClient told = t.join("ModPlain");
            ServerTests.sleep(300);
            check(!told.wasTold("Staff warned you"), "they were told about the same warning twice");
            for (int i = 0; i < 9; i++) {
                t.command("warn ModPlain more " + i);
            }
            says(mod, "history ModPlain", "Page 1 of 2: /history ModPlain 2 for older");
            says(mod, "history ModPlain 2", "muted by ModStaff: spam");
        });

        for (boolean sub : new boolean[] {false, true}) {
            add(tests, "moderation: frozen players stay where they are" + (sub ? ", in a sub server" : ""), t -> frozen(t, sub));
        }

        add(tests, "moderation: /invsee shows what they have and gives nothing", t -> {
            TestClient mod = t.join("ModStaff");
            TestClient plain = t.join("ModPlain");
            rank(t, mod);
            t.onServer(() -> {
                ServerPlayer p = t.player(plain);
                p.getInventory().clearContent();
                p.getInventory().setItem(0, new ItemStack(Items.DIAMOND, 7));
                p.getInventory().setItem(9, new ItemStack(Items.EMERALD, 3));
                p.setItemSlot(net.minecraft.world.entity.EquipmentSlot.HEAD, new ItemStack(Items.IRON_HELMET));
                p.getEnderChestInventory().setItem(4, new ItemStack(Items.NETHER_STAR));
                t.player(mod).getInventory().clearContent();
            });
            does(t, mod, "invsee ModPlain", () -> at(t, mod, 27).is(Items.DIAMOND) && at(t, mod, 0).is(Items.EMERALD) && at(t, mod, 36).is(Items.IRON_HELMET));
            t.waitFor("their game to have it open", () -> mod.menu() != 0);
            for (int button : new int[] {0, 1}) {
                mod.clickMenu(27, button);
                mod.clickMenu(54 + 3, button); // putting it down in their own inventory
            }
            ServerTests.sleep(500);
            t.onServer(() -> {
                check(t.player(plain).getInventory().getItem(0).getCount() == 7, "looking took something");
                check(t.player(mod).getInventory().isEmpty() && t.player(mod).containerMenu.getCarried().isEmpty(), "looking gave them something");
                t.player(plain).getInventory().setItem(0, new ItemStack(Items.DIRT)); // it's live
            });
            t.waitFor("the change to show", () -> at(t, mod, 27).is(Items.DIRT));
            mod.clickMenu(45);
            t.waitFor("the ender chest", () -> at(t, mod, 4).is(Items.NETHER_STAR) && at(t, mod, 27).isEmpty());
            t.command("solsmod-rank edit mod perm invsee off");
            t.waitFor("it to close without the permission", () -> mod.menu() == 0);
            t.command("solsmod-rank edit mod perm invsee on");
            does(t, mod, "invsee ModPlain enderchest", () -> at(t, mod, 4).is(Items.NETHER_STAR));
            t.leave(plain);
            t.waitFor("it to close when they leave", () -> mod.menu() == 0);
        });
    }

    private static final String UNKNOWN_ARGUMENT = "Say what the warning is for";

    private static void frozen(ServerTests t, boolean sub) {
        TestClient mod = t.join("ModStaff");
        TestClient plain = t.join("ModPlain");
        rank(t, mod);
        t.safe(mod);
        if (sub) {
            t.command("solsmod-sub create modsub void");
            for (TestClient c : List.of(mod, plain)) {
                t.onServer(() -> SubServers.join(t.player(c), "modsub"));
            }
        }
        BlockPos floor = new BlockPos(200, 150, 200);
        t.onServer(() -> {
            for (BlockPos p : BlockPos.betweenClosed(floor.offset(-3, 0, -3), floor.offset(3, 0, 3))) {
                t.player(plain).level().setBlockAndUpdate(p, Blocks.STONE.defaultBlockState());
            }
            t.player(plain).setGameMode(net.minecraft.world.level.GameType.SURVIVAL);
            t.player(plain).getInventory().clearContent();
            t.player(plain).getInventory().setItem(0, new ItemStack(Items.STONE, 5));
        });
        String in = t.fromServer(() -> "execute in " + t.player(plain).level().dimension().identifier() + " run ");
        Vec3 spot = Vec3.atBottomCenterOf(floor.above());
        t.command(in + "tp ModPlain " + spot.x + " " + spot.y + " " + spot.z);
        t.waitFor("them to be there", () -> plain.position().distanceTo(spot) < 0.1);
        ServerTests.sleep(500);
        check(plain.walk(spot.add(1, 0, 0)) && plain.walk(spot), "they couldn't walk before");

        says(mod, "freeze ModPlain x-ray", "Froze ModPlain: x-ray");
        t.waitFor("them to hear it", () -> plain.wasTold("You're frozen: x-ray"));
        says(mod, "freeze ModPlain", "ModPlain is already frozen");
        t.waitFor("their own game to stop walking", () -> t.player(plain).getAttributeValue(Attributes.MOVEMENT_SPEED) == 0);
        stays(t, plain, spot, "right after");
        // nothing they do with items, blocks or commands works
        plain.dig(floor.east(), Direction.UP);
        plain.selectSlot(0);
        plain.useOn(floor.west(), true);
        plain.pressDrop(true);
        plain.dropFromInventory();
        for (String command : List.of("spawn", "back", "lobby", "tpa ModStaff", "home")) {
            says(plain, command, "You're frozen: you can only chat");
        }
        // a pearl from before doesn't take them along
        t.onServer(() -> {
            ServerPlayer p = t.player(plain);
            var pearl = new net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownEnderpearl(p.level(), p, new ItemStack(Items.ENDER_PEARL));
            pearl.setPos(spot.add(2, 3, 2));
            pearl.setDeltaMovement(0, -0.5, 0);
            p.level().addFreshEntity(pearl);
        });
        ServerTests.sleep(1500);
        t.onServer(() -> {
            check(t.player(plain).position().distanceTo(spot) < 0.1, "a pearl got them out");
            check(t.player(plain).getInventory().getItem(0).getCount() == 5, "they dropped or placed something");
            check(t.player(plain).level().getBlockState(floor.west().above()).isAir(), "they placed a block");
            check(t.player(plain).level().getBlockState(floor.east()).is(Blocks.STONE), "they broke a block");
            t.player(plain).hurtServer(t.player(plain).level(), t.player(plain).damageSources().playerAttack(t.player(mod)), 5);
            check(t.player(plain).getHealth() == t.player(plain).getMaxHealth(), "someone hurt them");
        });
        t.waitFor("their game to get its item back", () -> plain.held().getCount() == 5);
        does(t, plain, "msg ModStaff why", () -> mod.wasTold("why"));
        plain.say("still talking");
        t.waitFor("their chat", () -> mod.wasTold("still talking"));

        // rejoining and a restart don't free them
        restart(t);
        t.leave(plain);
        t.waitFor("the staff to hear they left", () -> mod.wasTold("[Staff] ModPlain left while frozen"));
        TestClient back = t.join("ModPlain");
        t.waitFor("the reminder", () -> back.wasTold("You're still frozen"));
        ServerTests.sleep(1000);
        t.command(in + "tp ModPlain " + spot.x + " " + spot.y + " " + spot.z);
        t.waitFor("staff to be able to move them", () -> back.position().distanceTo(spot) < 0.1);
        ServerTests.sleep(500);
        stays(t, back, spot, "after rejoining");
        // nor does dying
        t.command("kill ModPlain");
        t.waitFor("them to die", () -> t.player(back).isDeadOrDying());
        back.respawn();
        t.waitFor("them to respawn", () -> !t.player(back).isDeadOrDying() && t.player(back).getAttributeValue(Attributes.MOVEMENT_SPEED) == 0);
        t.command(in + "tp ModPlain " + spot.x + " " + (spot.y + 3) + " " + spot.z);
        t.waitFor("them to be in the air", () -> back.position().distanceTo(spot.add(0, 3, 0)) < 0.1);
        ServerTests.sleep(500);
        check(back.walk(spot) && t.fromServer(() -> t.player(back).position()).distanceTo(spot) < 0.1, "a frozen player can't fall");

        // a packet no real game sends doesn't stop the server
        back.useWrongly();
        int then = t.fromServer(t.server::getTickCount);
        t.waitFor("the server to go on", () -> t.server.getTickCount() > then + 5);
        TestClient free = back;
        says(mod, "unfreeze ModPlain", "Unfroze ModPlain");
        t.waitFor("their speed", () -> t.player(free).getAttributeValue(Attributes.MOVEMENT_SPEED) > 0);
        check(free.walk(spot.add(1, 0, 0)), "they can't walk after /unfreeze");
        t.onServer(() -> check(!Freeze.is(t.player(free)), "still frozen"));
        says(mod, "unfreeze ModPlain", "ModPlain isn't frozen");

        if (sub) {
            // /tp to them from the lobby, unless the sub server is closed to them
            t.onServer(() -> SubServers.join(t.player(free), "modsub"));
            does(t, mod, "lobby", () -> t.player(mod).level() != t.player(free).level());
            t.command("solsmod-sub lock modsub join rank op");
            says(mod, "tp ModPlain", "modsub is OP+ only");
            t.command("solsmod-sub lock modsub join clear");
            does(t, mod, "tp ModPlain", () -> t.player(mod).level() == t.player(free).level());
            t.command("solsmod-sub delete modsub");
        }
    }

    /** Walks off, jumps and goes far in one step, like a changed game that doesn't care it's frozen. */
    private static void stays(ServerTests t, TestClient c, Vec3 spot, String when) {
        for (Vec3 to : List.of(new Vec3(2, 0, 0), new Vec3(0, 1.2, 0), new Vec3(0, 0, -8))) {
            c.walk(spot.add(to));
            t.waitFor("their game to be put back " + when, () -> c.position().distanceTo(spot) < 0.1);
            Vec3 is = t.fromServer(() -> t.player(c).position());
            check(is.distanceTo(spot) < 0.1, "a frozen player got from " + spot + " to " + is + " " + when);
        }
    }

    /** What the game offers after this, like in the chat box. */
    private static List<String> suggests(ServerTests t, TestClient c, String typed) {
        return t.fromServer(() -> {
            var commands = t.server.getCommands().getDispatcher();
            return commands.getCompletionSuggestions(commands.parse(typed, t.player(c).createCommandSourceStack())).join()
                .getList().stream().map(com.mojang.brigadier.suggestion.Suggestion::getText).toList();
        });
    }

    private static ItemStack at(ServerTests t, TestClient viewer, int slot) {
        var menu = t.player(viewer).containerMenu;
        return menu.slots.size() < 54 ? ItemStack.EMPTY : menu.getSlot(slot).getItem();
    }

    /** What a restart does: it reads everything from the file again. */
    private static void restart(ServerTests t) {
        t.onServer(() -> {
            try {
                var load = Class.forName("dev.stone.solsmod.sub.ModRecords").getDeclaredMethod("load");
                load.setAccessible(true);
                load.invoke(null);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }
        });
    }

    /** Tries to join and gives why that isn't possible. */
    private static String refused(ServerTests t, String name) {
        try {
            t.leave(t.join(name));
            return "";
        } catch (AssertionError | java.util.concurrent.CompletionException e) {
            return e.getMessage();
        }
    }

    private static void rank(ServerTests t, TestClient mod) {
        t.command("solsmod-rank create mod red");
        t.command("solsmod-rank edit mod perm moderation on");
        t.command("solsmod-rank " + mod.name + " mod");
        t.waitFor("the rank", () -> mod.knowsCommand("ban"));
    }

    /** Nothing of a test stays for the next one, also when it fails. */
    private static void add(Map<String, ServerTests.Test> tests, String name, ServerTests.Test test) {
        tests.put(name, t -> {
            try {
                test.run(t);
            } finally {
                end(t);
            }
        });
    }

    private static void end(ServerTests t) {
        for (String command : List.of("solsmod-rank ModStaff none", "solsmod-rank ModOwner none", "solsmod-rank delete mod", "solsmod-rank delete helper", "solsmod-rank delete vip", "deop ModPlain", "deop ModOp")) {
            t.command(command);
        }
        t.onServer(() -> {
            t.server.getPlayerList().getBans().clear();
            try {
                var all = Class.forName("dev.stone.solsmod.sub.ModRecords").getDeclaredMethod("all");
                all.setAccessible(true);
                ((Map<?, ?>) all.invoke(null)).clear();
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }
        });
    }

    private ModerationTest() {
    }
}
