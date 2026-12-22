package dev.stone.solsmod.sub;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.zack858.orbitalstrikewemmbu.OrbitalStrikeConfig;
import com.zack858.orbitalstrikewemmbu.OrbitalStrikeWemmbuMod;
import dev.stone.solsmod.SolsMod;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.storage.LevelResource;

/**
 * Solsmod settings (/solsmod-setting) per sub server. A sub server can have its own copy (made with
 * /solsmod-sub settings <name> own, or brought along by an imported world); the rest use the server's settings.
 * Which settings apply follows what the game is working on: a sub server's worlds while they tick, and a player's
 * actions (and commands) while that player is in the sub server.
 */
public final class SubSettings {
    private static final Map<String, OrbitalStrikeConfig> OWN = new HashMap<>();
    private static String context;
    private static MinecraftServer server;

    /** Carried from where a delayed action was started (an orbital strike's timer, say) to where it runs. */
    public static final ThreadLocal<String> CARRY = new ThreadLocal<>();

    /** The settings for what's being worked on right now, or null for the server's own. */
    public static OrbitalStrikeConfig current() {
        // only the server thread works inside a sub server; anything else (web requests, timers) uses the server's
        if (context == null || server == null || !server.isSameThread()) {
            return null;
        }
        return OWN.get(context);
    }

    /** The settings a sub server uses: its own, or the server's. */
    static OrbitalStrikeConfig of(String sub) {
        String before = context;
        context = sub;
        try {
            return OrbitalStrikeWemmbuMod.getConfig();
        } finally {
            context = before;
        }
    }

    /** Which sub server's settings apply right now (null = the server's), for handing on to a delayed action. */
    public static String currentGroup() {
        return server != null && server.isSameThread() ? context : null;
    }

    /** Runs `r` with a sub server's settings, then puts back what was there. */
    public static Runnable within(String group, Runnable r) {
        return () -> {
            String before = context;
            context = group;
            try {
                r.run();
            } finally {
                context = before;
            }
        };
    }

    /** Settings for the group this level belongs to from now on (null = the server's). Returns the one before. */
    public static String enter(ServerLevel level) {
        String before = context;
        context = level == null ? null : SubServers.groupOf(level);
        return before;
    }

    public static void restore(String before) {
        context = before;
    }

    /** The sub server whose own settings apply right now, or null for the server's. */
    public static String ownSettingsHere() {
        return current() != null ? context : null;
    }

    public static boolean hasOwn(String sub) {
        return OWN.containsKey(sub);
    }

    static Path file(MinecraftServer s, String sub) {
        return s.getWorldPath(LevelResource.ROOT).resolve("solsmod").resolve("subservers").resolve("settings").resolve(sub + ".json");
    }

    public static void register() {
        ServerLifecycleEvents.SERVER_STARTED.register(s -> {
            server = s;
            OWN.clear();
            // every sub server settings file there is (the sub servers themselves may not be loaded yet at this point)
            Path dir = file(s, "x").getParent();
            if (Files.isDirectory(dir)) {
                try (var files = Files.list(dir)) {
                    for (Path f : files.toList()) {
                        String n = f.getFileName().toString();
                        if (n.endsWith(".json") && n.matches("[a-z0-9_]{1,32}\\.json")) {
                            load(n.substring(0, n.length() - 5));
                        }
                    }
                } catch (Exception e) {
                    SolsMod.LOGGER.warn("[sub settings] Couldn't read sub server settings: {}", e.toString());
                }
            }
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(s -> {
            OWN.clear();
            context = null;
        });
        ServerTickEvents.START_SERVER_TICK.register(s -> context = null);
        ServerTickEvents.START_LEVEL_TICK.register(level -> context = SubServers.groupOf(level));
        ServerTickEvents.END_LEVEL_TICK.register(level -> context = null);
    }

    private static void load(String name) {
        OrbitalStrikeConfig c = new OrbitalStrikeConfig(file(server, name));
        c.load();
        OWN.put(name, c);
    }

    /** Gives a sub server its own settings, starting from `json` (an imported world's) or a copy of the server's. */
    static void makeOwn(String name, JsonObject json) {
        try {
            Path f = file(server, name);
            Files.createDirectories(f.getParent());
            if (json == null) {
                json = JsonParser.parseString(Files.readString(net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir().resolve("carpetfix.json"))).getAsJsonObject();
            }
            json = json.deepCopy();
            for (String k : json.keySet().toArray(String[]::new)) {
                if (k.startsWith("assistant")) {
                    json.remove(k); // the assistant and its key stay in the server's own settings only
                }
            }
            Files.writeString(f, json.toString());
            load(name);
            OWN.get(name).save();
        } catch (Exception e) {
            SolsMod.LOGGER.warn("[sub settings] Couldn't give {} its own settings: {}", name, e.toString());
            // fall back to a copy made from the server's settings in memory
            OrbitalStrikeConfig c = new OrbitalStrikeConfig(file(server, name));
            c.load();
            OWN.put(name, c);
            c.save();
        }
    }

    /** Gives `to` the same Solsmod settings as `from`: its own copy if `from` has one, else the server's. */
    static void copy(String from, String to) {
        if (!hasOwn(from)) {
            removeOwn(to);
            return;
        }
        try {
            makeOwn(to, JsonParser.parseString(Files.readString(file(server, from))).getAsJsonObject());
        } catch (Exception e) {
            SolsMod.LOGGER.warn("[sub settings] Couldn't copy {}'s settings to {}: {}", from, to, e.toString());
        }
    }

    static void removeOwn(String name) {
        OWN.remove(name);
        try {
            Files.deleteIfExists(file(server, name));
        } catch (Exception ignored) {
        }
    }

    private SubSettings() {
    }
}
