package dev.stone.solsmod.sub;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import dev.stone.solsmod.ServerRestart;
import dev.stone.solsmod.SolsMod;
import dev.stone.solsmod.pearl.PearlDrop;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.LevelResource;

/**
 * World backups for the lobby (main overworld, nether and end) and each sub server (its overworld, nether and end).
 * /solsmod-backup <lobby|name|all> makes one; /solsmod-backup auto <hours|off> makes them on a schedule;
 * /solsmod-backup onrestart on|off backs everything up before a restart. Restoring puts the files back while the
 * server is starting (the worlds can't be swapped while they're loaded), so it restarts the server.
 * Files: world/solsmod/backups/<lobby|name>/<date>.zip, keeping the newest 25 of each.
 */
public final class Backups {
    public static final int KEEP = 25;
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss");
    private static int autoHours;
    private static long lastAuto;
    private static boolean onRestart = true;
    private static volatile boolean running;

    public static void register() {
        ServerLifecycleEvents.SERVER_STARTING.register(Backups::applyPendingRestores);
        ServerLifecycleEvents.SERVER_STARTED.register(Backups::loadSettings);
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (autoHours > 0 && server.getTickCount() % 1200 == 0 && !running
                && System.currentTimeMillis() - lastAuto >= autoHours * 3600_000L) {
                lastAuto = System.currentTimeMillis();
                saveSettings(server);
                backup(server, targets(server, "all"), null, false);
            }
        });
        ServerRestart.BEFORE_RESTART.add(server -> {
            if (onRestart) {
                backup(server, targets(server, "all"), null, true);
            }
        });
        CommandRegistrationCallback.EVENT.register((d, ctx, env) -> d.register(Commands.literal("solsmod-backup")
            .requires(s -> s.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER))
            .executes(Backups::status)
            .then(Commands.literal("auto")
                .then(Commands.literal("off").executes(c -> setAuto(c, 0)))
                .then(Commands.argument("hours", IntegerArgumentType.integer(1, 168)).executes(c -> setAuto(c, IntegerArgumentType.getInteger(c, "hours")))))
            .then(Commands.literal("onrestart")
                .then(Commands.literal("on").executes(c -> setOnRestart(c, true)))
                .then(Commands.literal("off").executes(c -> setOnRestart(c, false))))
            .then(Commands.literal("list").then(Commands.argument("world", StringArgumentType.word()).suggests(WORLDS).executes(Backups::list)))
            .then(Commands.literal("restore").then(Commands.argument("world", StringArgumentType.word()).suggests(WORLDS)
                .then(Commands.argument("backup", StringArgumentType.greedyString()).suggests(BACKUPS).executes(Backups::restore))))
            .then(Commands.argument("world", StringArgumentType.word()).suggests(WORLDS_ALL).executes(c -> {
                String w = StringArgumentType.getString(c, "world");
                List<String> t = targets(c.getSource().getServer(), w);
                if (t.isEmpty()) {
                    c.getSource().sendFailure(Component.literal("There's no sub server called " + w));
                    return 0;
                }
                if (running) {
                    c.getSource().sendFailure(Component.literal("A backup is already being made"));
                    return 0;
                }
                backup(c.getSource().getServer(), t, c.getSource(), false);
                return 1;
            }))));
    }

    // ------------------------------------------------------------------ what gets backed up

    private static final SuggestionProvider<CommandSourceStack> WORLDS = (c, b) -> {
        List<String> all = new ArrayList<>(List.of("lobby"));
        all.addAll(SubServers.names());
        return SharedSuggestionProvider.suggest(all, b);
    };
    private static final SuggestionProvider<CommandSourceStack> WORLDS_ALL = (c, b) -> {
        List<String> all = new ArrayList<>(List.of("all", "lobby"));
        all.addAll(SubServers.names());
        return SharedSuggestionProvider.suggest(all, b);
    };
    private static final SuggestionProvider<CommandSourceStack> BACKUPS = (c, b) ->
        SharedSuggestionProvider.suggest(files(c.getSource().getServer(), StringArgumentType.getString(c, "world")).stream()
            .map(p -> p.getFileName().toString().replace(".zip", "")).toList(), b);

    /** "lobby", a sub server's name, or everything for "all". Empty if there's no such sub server. */
    static List<String> targets(MinecraftServer server, String w) {
        if (w.equals("all")) {
            List<String> t = new ArrayList<>(List.of("lobby"));
            t.addAll(SubServers.names());
            return t;
        }
        if (w.equals("lobby") || SubServers.names().contains(w)) {
            return List.of(w);
        }
        return List.of();
    }

    /** The folders (and their name inside the zip) that make up a world. */
    private static List<Path> folders(MinecraftServer server, String world) {
        Path root = server.getWorldPath(LevelResource.ROOT).resolve("dimensions");
        if (world.equals("lobby")) {
            Path mc = root.resolve("minecraft");
            return List.of(mc.resolve("overworld"), mc.resolve("the_nether"), mc.resolve("the_end"));
        }
        return List.of(SubServers.dimensionDir(server, world, ""), SubServers.dimensionDir(server, world, "_nether"),
            SubServers.dimensionDir(server, world, "_end"));
    }

    private static List<ServerLevel> levels(MinecraftServer server, String world) {
        List<ServerLevel> out = new ArrayList<>();
        for (ServerLevel l : server.getAllLevels()) {
            String g = SubServers.groupOf(l);
            if (world.equals("lobby") ? g.equals(SubServers.LOBBY) && l.dimension().identifier().getNamespace().equals("minecraft") : g.equals(world)) {
                out.add(l);
            }
        }
        return out;
    }

    static Path dir(MinecraftServer server, String world) {
        return server.getWorldPath(LevelResource.ROOT).resolve("solsmod").resolve("backups").resolve(world);
    }

    static List<Path> files(MinecraftServer server, String world) {
        Path d = dir(server, world);
        if (!Files.isDirectory(d)) {
            return List.of();
        }
        try (Stream<Path> s = Files.list(d)) {
            return s.filter(p -> p.getFileName().toString().endsWith(".zip")).sorted(Comparator.comparing(Path::getFileName).reversed()).toList();
        } catch (IOException e) {
            return List.of();
        }
    }

    // ------------------------------------------------------------------ making backups

    /**
     * Saves the worlds, pauses their saving, zips them (in the background unless `now`), then turns saving back on.
     * `now` is for right before a restart, when the server is about to stop anyway.
     */
    static void backup(MinecraftServer server, List<String> worlds, CommandSourceStack who, boolean now) {
        running = true;
        server.saveEverything(true, true, true);
        List<ServerLevel> paused = new ArrayList<>();
        for (String w : worlds) {
            for (ServerLevel l : levels(server, w)) {
                if (!l.noSave) {
                    l.noSave = true;
                    paused.add(l);
                }
            }
        }
        String stamp = LocalDateTime.now().format(STAMP);
        if (who != null) {
            who.sendSuccess(() -> Component.literal("Backing up " + String.join(", ", worlds) + "...").withStyle(ChatFormatting.GRAY), true);
        }
        Runnable work = () -> {
            List<String> done = new ArrayList<>();
            List<String> failed = new ArrayList<>();
            for (String w : worlds) {
                try {
                    zip(server, w, stamp);
                    prune(server, w);
                    done.add(w);
                } catch (Exception e) {
                    SolsMod.LOGGER.warn("[backup] Couldn't back up {}: {}", w, e.toString());
                    failed.add(w);
                }
            }
            Runnable finish = () -> {
                for (ServerLevel l : paused) {
                    l.noSave = false;
                }
                running = false;
                SolsMod.LOGGER.info("[backup] Backed up {} ({})", String.join(", ", done), stamp);
                if (who != null) {
                    if (!done.isEmpty()) {
                        who.sendSuccess(() -> Component.literal("Backed up " + String.join(", ", done) + " (" + stamp + ")").withStyle(ChatFormatting.GREEN), true);
                    }
                    if (!failed.isEmpty()) {
                        who.sendFailure(Component.literal("Couldn't back up " + String.join(", ", failed) + ", see the server log"));
                    }
                }
            };
            if (now) {
                finish.run();
            } else {
                server.execute(finish);
            }
        };
        if (now) {
            work.run();
        } else {
            Thread t = new Thread(work, "Solsmod backup");
            t.setDaemon(true);
            t.start();
        }
    }

    private static void zip(MinecraftServer server, String world, String stamp) throws IOException {
        Path d = dir(server, world);
        Files.createDirectories(d);
        Path tmp = d.resolve(stamp + ".zip.part");
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(tmp))) {
            JsonObject info = new JsonObject();
            info.addProperty("world", world);
            info.addProperty("made", stamp);
            zip.putNextEntry(new ZipEntry("solsmod-backup.json"));
            zip.write(info.toString().getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
            String[] names = {"overworld", "nether", "end"};
            List<Path> fs = folders(server, world);
            for (int i = 0; i < fs.size(); i++) {
                Path f = fs.get(i);
                if (!Files.isDirectory(f)) {
                    continue;
                }
                String prefix = names[i];
                List<Path> all;
                try (Stream<Path> s = Files.walk(f)) {
                    all = s.filter(Files::isRegularFile).toList();
                }
                for (Path file : all) {
                    String rel = f.relativize(file).toString().replace('\\', '/');
                    if (rel.endsWith("session.lock")) {
                        continue;
                    }
                    zip.putNextEntry(new ZipEntry(prefix + "/" + rel));
                    try {
                        Files.copy(file, zip);
                    } catch (IOException e) {
                        SolsMod.LOGGER.warn("[backup] Skipped {}: {}", file, e.toString());
                    }
                    zip.closeEntry();
                }
            }
        }
        Files.move(tmp, d.resolve(stamp + ".zip"), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
    }

    private static void prune(MinecraftServer server, String world) throws IOException {
        List<Path> all = files(server, world);
        for (int i = KEEP; i < all.size(); i++) {
            Files.deleteIfExists(all.get(i));
        }
    }

    // ------------------------------------------------------------------ restoring

    private static Path pendingFile(MinecraftServer server) {
        return server.getWorldPath(LevelResource.ROOT).resolve("solsmod").resolve("backups").resolve("restore-on-start.json");
    }

    private static int restore(CommandContext<CommandSourceStack> c) {
        MinecraftServer server = c.getSource().getServer();
        String world = StringArgumentType.getString(c, "world");
        String name = StringArgumentType.getString(c, "backup").trim();
        Path zip = dir(server, world).resolve(name.endsWith(".zip") ? name : name + ".zip");
        if (targets(server, world).size() != 1 || !Files.isRegularFile(zip) || !zip.normalize().startsWith(dir(server, world).normalize())) {
            c.getSource().sendFailure(Component.literal("No backup " + name + " for " + world + ". See /solsmod-backup list " + world));
            return 0;
        }
        JsonObject pending = new JsonObject();
        pending.addProperty("world", world);
        pending.addProperty("file", zip.getFileName().toString());
        try {
            Files.createDirectories(pendingFile(server).getParent());
            Files.writeString(pendingFile(server), pending.toString());
        } catch (IOException e) {
            c.getSource().sendFailure(Component.literal("Couldn't set up the restore: " + e.getMessage()));
            return 0;
        }
        if (server.isDedicatedServer()) {
            c.getSource().sendSuccess(() -> Component.literal("Restoring " + world + " to " + name + ": the server restarts to put the files back")
                .withStyle(ChatFormatting.YELLOW), true);
            ServerRestart.startCountdown(server, 10, "to restore " + world + " from a backup", false);
        } else {
            c.getSource().sendSuccess(() -> Component.literal("Restoring " + world + " to " + name + " next time this world opens. Save and quit, then open it again.")
                .withStyle(ChatFormatting.YELLOW), true);
        }
        return 1;
    }

    /** While the server starts (before the worlds load): put a chosen backup back. */
    private static void applyPendingRestores(MinecraftServer server) {
        Path pf = pendingFile(server);
        if (!Files.isRegularFile(pf)) {
            return;
        }
        try {
            JsonObject p = JsonParser.parseString(Files.readString(pf)).getAsJsonObject();
            Files.delete(pf);
            String world = p.get("world").getAsString();
            Path zip = dir(server, world).resolve(p.get("file").getAsString());
            if (!world.equals("lobby") && !world.matches("[a-z0-9_]{1,32}")) {
                return;
            }
            List<Path> fs = folders(server, world);
            // keep what's there now, just in case
            Path old = dir(server, world).resolve("replaced-" + LocalDateTime.now().format(STAMP));
            for (Path f : fs) {
                if (Files.isDirectory(f)) {
                    Files.createDirectories(old);
                    Files.move(f, old.resolve(f.getFileName()));
                }
            }
            PearlDrop.restored(server, world.equals("lobby")
                ? Set.of(Level.OVERWORLD.identifier(), Level.NETHER.identifier(), Level.END.identifier())
                : Set.of(Identifier.fromNamespaceAndPath("solsmod", "sub_" + world), Identifier.fromNamespaceAndPath("solsmod", "sub_" + world + "_nether"),
                    Identifier.fromNamespaceAndPath("solsmod", "sub_" + world + "_end")));
            try (ZipInputStream in = new ZipInputStream(Files.newInputStream(zip))) {
                ZipEntry e;
                while ((e = in.getNextEntry()) != null) {
                    String n = e.getName();
                    int slash = n.indexOf('/');
                    if (e.isDirectory() || slash < 0) {
                        continue;
                    }
                    int idx = List.of("overworld", "nether", "end").indexOf(n.substring(0, slash));
                    if (idx < 0) {
                        continue;
                    }
                    Path base = fs.get(idx).normalize();
                    Path out = base.resolve(n.substring(slash + 1)).normalize();
                    if (!out.startsWith(base)) {
                        continue; // zip slip
                    }
                    Files.createDirectories(out.getParent());
                    try (OutputStream o = Files.newOutputStream(out)) {
                        in.transferTo(o);
                    }
                }
            }
            SolsMod.LOGGER.info("[backup] Restored {} from {} (the old files are in {})", world, zip.getFileName(), old);
        } catch (Exception e) {
            SolsMod.LOGGER.error("[backup] Restore failed", e);
        }
    }

    // ------------------------------------------------------------------ settings

    private static int status(CommandContext<CommandSourceStack> c) {
        MinecraftServer server = c.getSource().getServer();
        StringBuilder sb = new StringBuilder("Backups: automatic " + (autoHours > 0 ? "every " + autoHours + "h" : "off")
            + ", before restarts " + (onRestart ? "on" : "off") + ", keeping " + KEEP + " each");
        for (String w : targets(server, "all")) {
            List<Path> f = files(server, w);
            sb.append("\n ").append(w).append(": ").append(f.size()).append(f.isEmpty() ? "" : ", newest " + f.get(0).getFileName().toString().replace(".zip", ""));
        }
        c.getSource().sendSuccess(() -> Component.literal(sb.toString()).withStyle(ChatFormatting.GRAY), false);
        return 1;
    }

    private static int list(CommandContext<CommandSourceStack> c) {
        String w = StringArgumentType.getString(c, "world");
        List<Path> f = files(c.getSource().getServer(), w);
        if (f.isEmpty()) {
            c.getSource().sendFailure(Component.literal("No backups of " + w + " yet"));
            return 0;
        }
        StringBuilder sb = new StringBuilder("Backups of " + w + " (newest first):");
        for (Path p : f) {
            long mb = 0;
            try {
                mb = Files.size(p) / 1_000_000;
            } catch (IOException ignored) {
            }
            sb.append("\n ").append(p.getFileName().toString().replace(".zip", "")).append(" (").append(mb).append(" MB)");
        }
        c.getSource().sendSuccess(() -> Component.literal(sb.toString()).withStyle(ChatFormatting.GRAY), false);
        return 1;
    }

    private static int setAuto(CommandContext<CommandSourceStack> c, int hours) {
        autoHours = hours;
        lastAuto = System.currentTimeMillis();
        saveSettings(c.getSource().getServer());
        c.getSource().sendSuccess(() -> Component.literal(hours > 0 ? "Backing up the lobby and every sub server every " + hours + "h" : "Automatic backups off")
            .withStyle(ChatFormatting.GREEN), true);
        return 1;
    }

    private static int setOnRestart(CommandContext<CommandSourceStack> c, boolean on) {
        onRestart = on;
        saveSettings(c.getSource().getServer());
        c.getSource().sendSuccess(() -> Component.literal("Backups before restarts: " + (on ? "on" : "off")).withStyle(ChatFormatting.GREEN), true);
        return 1;
    }

    private static Path settingsFile(MinecraftServer server) {
        return server.getWorldPath(LevelResource.ROOT).resolve("solsmod").resolve("backups").resolve("settings.json");
    }

    private static void loadSettings(MinecraftServer server) {
        autoHours = 0;
        lastAuto = System.currentTimeMillis();
        onRestart = true;
        running = false;
        try {
            JsonObject o = JsonParser.parseString(Files.readString(settingsFile(server))).getAsJsonObject();
            autoHours = o.has("auto_hours") ? o.get("auto_hours").getAsInt() : 0;
            lastAuto = o.has("last_auto") ? o.get("last_auto").getAsLong() : lastAuto;
            onRestart = !o.has("on_restart") || o.get("on_restart").getAsBoolean();
        } catch (Exception ignored) {
        }
    }

    private static void saveSettings(MinecraftServer server) {
        JsonObject o = new JsonObject();
        o.addProperty("auto_hours", autoHours);
        o.addProperty("last_auto", lastAuto);
        o.addProperty("on_restart", onRestart);
        try {
            Files.createDirectories(settingsFile(server).getParent());
            Files.writeString(settingsFile(server), o.toString());
        } catch (IOException e) {
            SolsMod.LOGGER.warn("[backup] Couldn't save backup settings: {}", e.toString());
        }
    }

    private Backups() {
    }
}
