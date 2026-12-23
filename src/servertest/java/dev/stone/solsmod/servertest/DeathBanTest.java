package dev.stone.solsmod.servertest;

import static dev.stone.solsmod.servertest.ServerTests.check;
import static dev.stone.solsmod.servertest.ServerTests.sleep;

import com.zack858.orbitalstrikewemmbu.OrbitalStrikeWemmbuMod;
import dev.stone.solsmod.sub.SubServers;
import java.util.Map;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.server.TickTask;

/** A death ban in a sub server follows that sub server's own settings, however the player dies. */
final class DeathBanTest {
    private static final String SUB = "bantest";
    private static final String DIM = "solsmod:sub_" + SUB;

    static void register(Map<String, ServerTests.Test> tests) {
        tests.put("joining a sub server right after logging in doesn't pull you back to the lobby", t -> {
            createSub(t);
            // before the server gets to move someone who just logged in to the lobby's spawn
            ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
                if (handler.getPlayer().getGameProfile().name().equals("EarlyJoin")) {
                    server.schedule(new TickTask(0, () -> SubServers.join(handler.getPlayer(), SUB)));
                }
            });
            TestClient c = t.join("EarlyJoin");
            t.waitFor("EarlyJoin to be in the sub server", () -> where(t, c).equals(DIM));
            sleep(2000);
            check(t.fromServer(() -> where(t, c)).equals(DIM), "EarlyJoin was pulled out of the sub server they joined");
        });
        tests.put("deathban set from sub server settings, for one or all", DeathBanTest::subSettings);
        tests.put("deathban kick only in a sub server, dying in the void", t -> kickOnly(t, "BanVoid", "execute in " + DIM + " run tp BanVoid 0 -300 0"));
        tests.put("deathban kick only in a sub server, killed from the console", t -> kickOnly(t, "BanKill", "kill BanKill"));
        tests.put("deathban changed to kick only lets banned players back in", t -> {
            TestClient c = joined(t, "BanOld");
            setting(t, c, "deathban-duration permanent", "-1");
            t.command("kill BanOld");
            respawnInLobby(t, c);
            check(!t.fromServer(() -> SubServers.join(t.player(c), SUB)), "a permanent death ban should keep BanOld out");

            TestClient op = joined(t, "BanOp");
            setting(t, op, "deathban-duration kick", "-2");
            check(t.fromServer(() -> SubServers.join(t.player(c), SUB)), "BanOld is still banned after the setting became kick only");
        });
    }

    private static void subSettings(ServerTests t) {
        createSub(t);
        t.command("solsmod-sub create banshared flat");
        t.waitFor("the second sub server", () -> SubServers.names().contains("banshared"));
        t.command("solsmod-sub settings banshared shared");
        t.command("solsmod-sub settings " + SUB + " own");

        t.command("solsmod-sub settings all deathban 2h");
        check(t.fromServer(() -> OrbitalStrikeWemmbuMod.mainConfig().isDeathBanEnabled() && OrbitalStrikeWemmbuMod.mainConfig().getBanDuration().equals("2h")), "all didn't change the server's death ban");
        check(saved(t, SUB, "ban_duration").equals("2h") && saved(t, SUB, "death_ban_enabled").equals("true"), "all didn't change a sub server's own death ban");
        check(!hasFile(t, "banshared"), "all gave a shared sub server its own settings");

        t.command("solsmod-sub settings banshared deathban kick");
        check(saved(t, "banshared", "ban_duration").equals("-2"), "one sub server's death ban didn't change");
        check(t.fromServer(() -> OrbitalStrikeWemmbuMod.mainConfig().getBanDuration().equals("2h")) && saved(t, SUB, "ban_duration").equals("2h"), "changing one sub server changed others");

        t.command("solsmod-sub settings all deathban 0m");
        t.command("solsmod-sub settings all deathban 9999999999d");
        t.command("solsmod-sub settings all deathban soon");
        check(saved(t, SUB, "ban_duration").equals("2h"), "a length that isn't one was saved");

        t.command("solsmod-sub settings all deathban off");
        check(saved(t, SUB, "death_ban_enabled").equals("false") && saved(t, SUB, "ban_duration").equals("2h"), "off didn't turn it off and keep the length");
        check(saved(t, "banshared", "death_ban_enabled").equals("false"), "off didn't reach every sub server");

        t.command("solsmod-sub settings banshared shared");
    }

    private static java.nio.file.Path file(ServerTests t, String sub) {
        return t.server.getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT).resolve("solsmod/subservers/settings/" + sub + ".json");
    }

    private static boolean hasFile(ServerTests t, String sub) {
        return java.nio.file.Files.exists(file(t, sub));
    }

    private static String saved(ServerTests t, String sub, String key) {
        try {
            return com.google.gson.JsonParser.parseString(java.nio.file.Files.readString(file(t, sub))).getAsJsonObject().get(key).getAsString();
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    private static void kickOnly(ServerTests t, String name, String death) {
        TestClient c = joined(t, name);
        setting(t, c, "deathban-duration kick", "-2");
        t.command(death);
        respawnInLobby(t, c);
        check(t.fromServer(() -> SubServers.join(t.player(c), SUB)), name + " can't join again, but the sub server is set to kick only");
    }

    private static void createSub(ServerTests t) {
        if (!t.fromServer(() -> SubServers.names().contains(SUB))) {
            t.command("solsmod-sub create " + SUB + " flat");
            t.waitFor("the sub server", () -> SubServers.names().contains(SUB));
            t.command("solsmod-sub settings " + SUB + " own");
        }
    }

    /** An op in the sub server, which has its own settings; the server's own say permanent. */
    private static TestClient joined(ServerTests t, String name) {
        createSub(t);
        t.onServer(() -> {
            OrbitalStrikeWemmbuMod.mainConfig().setDeathBanEnabled(true);
            OrbitalStrikeWemmbuMod.mainConfig().setBanDuration("-1");
        });
        TestClient c = t.join(name);
        t.command("op " + name);
        t.onServer(() -> SubServers.join(t.player(c), SUB));
        t.waitFor(name + " to be in the sub server", () -> where(t, c).equals(DIM));
        sleep(1000);
        c.command("solsmod-setting deathban true");
        return c;
    }

    private static void setting(ServerTests t, TestClient c, String setting, String saved) {
        c.command("solsmod-setting " + setting);
        var file = t.server.getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT).resolve("solsmod/subservers/settings/" + SUB + ".json");
        t.waitFor(setting + " to be saved", () -> {
            try {
                return com.google.gson.JsonParser.parseString(java.nio.file.Files.readString(file)).getAsJsonObject().get("ban_duration").getAsString().equals(saved);
            } catch (java.io.IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
        });
    }

    private static void respawnInLobby(ServerTests t, TestClient c) {
        t.waitFor(c.name + " to die", () -> t.player(c).isDeadOrDying());
        c.respawn();
        t.waitFor(c.name + " to respawn", () -> t.player(c) != null && t.player(c).isAlive());
        String at = t.fromServer(() -> where(t, c));
        check(at.equals("minecraft:overworld"), c.name + " should be in the lobby but is in " + at);
        sleep(500);
    }

    private static String where(ServerTests t, TestClient c) {
        return t.player(c).level().dimension().identifier().toString();
    }

    private DeathBanTest() {
    }
}
