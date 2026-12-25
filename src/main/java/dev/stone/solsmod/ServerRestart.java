package dev.stone.solsmod;

import com.mojang.brigadier.arguments.StringArgumentType;
import java.lang.ProcessBuilder.Redirect;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import net.fabricmc.api.EnvType;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.permissions.Permissions;

/**
 * /solsmod-restart [seconds] (dedicated servers): counts down in chat, saves, stops and starts the server again.
 * On a hosting panel (Pterodactyl and similar) it stops with a "crashed" exit code so the panel starts it again; on
 * your own computer it starts the same java command again (a new window on Windows) once the old one has closed.
 * Also restarts by itself when a Solsmod update has been downloaded: right away if nobody is on, else after a
 * 5 minute countdown.
 */
public final class ServerRestart {
    private static final int[] WARN_AT = {300, 240, 180, 120, 60, 30, 15, 10, 5, 4, 3, 2, 1};
    private static String reason = "";
    private static int startSeconds;
    private static boolean forUpdate;
    private static boolean exitAsCrash;
    private static String announcedUpdate;
    /** Restart by itself when a Solsmod update has downloaded (/solsmod-restart auto on|off, saved in config/solsmod-restart.json). */
    private static boolean autoUpdateRestart = true;
    private static final java.nio.file.Path SETTINGS = FabricLoader.getInstance().getConfigDir().resolve("solsmod-restart.json");
    /** Run right before the server stops for a restart (backups). */
    public static final java.util.List<java.util.function.Consumer<MinecraftServer>> BEFORE_RESTART = new java.util.ArrayList<>();

    public static void register() {
        if (FabricLoader.getInstance().getEnvironmentType() != EnvType.SERVER) {
            return;
        }
        try {
            var o = com.google.gson.JsonParser.parseString(java.nio.file.Files.readString(SETTINGS)).getAsJsonObject();
            autoUpdateRestart = !o.has("auto_update_restart") || o.get("auto_update_restart").getAsBoolean();
            dailyAt = o.has("daily_at") && !o.get("daily_at").getAsString().isEmpty() ? java.time.LocalTime.parse(o.get("daily_at").getAsString()) : null;
            lastDaily = o.has("last_daily") ? o.get("last_daily").getAsString() : "";
        } catch (Exception ignored) {
        }
        // /restart [time]: the short way (5m, 30s, 1h; 5 minutes if you leave it out)
        CommandRegistrationCallback.EVENT.register((d, ctx, env) -> d.register(Commands.literal("restart")
            .requires(s -> s.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER))
            .executes(c -> schedule(c.getSource(), 300))
            .then(Commands.literal("now").executes(c -> schedule(c.getSource(), 0)))
            .then(Commands.literal("cancel").executes(c -> c.getSource().getServer().getCommands().getDispatcher().execute("solsmod-restart cancel", c.getSource())))
            .then(Commands.argument("time", StringArgumentType.word()).suggests((c, b) -> net.minecraft.commands.SharedSuggestionProvider.suggest(java.util.List.of("30s", "1m", "5m", "10m", "1h"), b))
                .executes(c -> {
                    int secs = parseTime(StringArgumentType.getString(c, "time"));
                    if (secs < 0) {
                        c.getSource().sendFailure(Component.literal("Use a time like 30s, 5m, 1h or 1h30m"));
                        return 0;
                    }
                    return schedule(c.getSource(), secs);
                }))));
        CommandRegistrationCallback.EVENT.register((d, ctx, env) -> d.register(Commands.literal("solsmod-restart")
            .requires(s -> s.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER))
            .executes(c -> schedule(c.getSource(), 10))
            .then(Commands.literal("now").executes(c -> schedule(c.getSource(), 0)))
            .then(Commands.literal("daily")
                .executes(c -> daily(c.getSource(), null))
                .then(Commands.argument("time", StringArgumentType.greedyString()).suggests((c, b) -> net.minecraft.commands.SharedSuggestionProvider.suggest(java.util.List.of("04:00", "off"), b))
                    .executes(c -> daily(c.getSource(), StringArgumentType.getString(c, "time")))))
            .then(Commands.literal("auto")
                .executes(c -> auto(c.getSource(), null))
                .then(Commands.literal("on").executes(c -> auto(c.getSource(), true)))
                .then(Commands.literal("off").executes(c -> auto(c.getSource(), false))))
            .then(Commands.literal("cancel").executes(c -> {
                if (restartAtMs < 0) {
                    c.getSource().sendFailure(Component.literal("No restart is coming up"));
                    return 0;
                }
                stop();
                c.getSource().getServer().getPlayerList().broadcastSystemMessage(
                    Component.literal("Server restart cancelled").withStyle(ChatFormatting.GREEN), false);
                return 1;
            }))
            .then(Commands.argument("seconds", com.mojang.brigadier.arguments.IntegerArgumentType.integer(0, 3600))
                .executes(c -> schedule(c.getSource(), com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(c, "seconds"))))));

        // the countdown runs on real time from a timer, so lag (and the paused, empty server) can't make it end early or stall
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            resume(server);
            var timer = java.util.concurrent.Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "Solsmod restart countdown");
                t.setDaemon(true);
                return t;
            });
            TIMER = timer;
            timer.scheduleAtFixedRate(() -> server.execute(() -> second(server)), 250, 250, java.util.concurrent.TimeUnit.MILLISECONDS);
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            if (TIMER != null) {
                TIMER.shutdownNow();
                TIMER = null;
            }
            if (bar != null) {
                bar.removeAllPlayers();
                bar = null;
            }
        });
        // a player with a newer Solsmod joined: this server is behind, so update (then the update restart countdown runs)
        net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            var tag = eu.pb4.polymer.networking.api.server.PolymerServerNetworking.getMetadata(handler, SolsPolymer.CLIENT_MARK, net.minecraft.nbt.StringTag.TYPE);
            String theirs = tag == null ? null : tag.value();
            String mine = AutoUpdater.currentVersion();
            if (theirs != null && mine != null && AutoUpdater.pendingVersion == null && AutoUpdater.compare(theirs, mine) > 0) {
                SolsMod.LOGGER.info("[restart] {} has Solsmod {} (this server has {}), checking for the update", handler.getPlayer().getName().getString(), theirs, mine);
                AutoUpdater.checkSoon();
                if (!SolsPolymer.hasSolsmodClient(handler)) {
                    server.execute(() -> handler.getPlayer().sendSystemMessage(Component.literal("This server still has Solsmod " + mine + " and your game has " + theirs
                        + ", so Solsmod blocks show their plain look for now. The server looks for its update by itself.").withStyle(ChatFormatting.GOLD)));
                }
            } else if (theirs != null && mine != null && AutoUpdater.compare(theirs, mine) < 0 && !SolsPolymer.hasSolsmodClient(handler)) {
                // their game is behind: tell them why Solsmod blocks look plain
                server.execute(() -> handler.getPlayer().sendSystemMessage(Component.literal("This server has Solsmod " + mine + " and your game has " + theirs
                    + ", so Solsmod blocks show their plain look until you update. Your game downloads the update by itself: restart the game once it says it's ready.")
                    .withStyle(ChatFormatting.GOLD)));
            }
        });
        net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            var tag = eu.pb4.polymer.networking.api.server.PolymerServerNetworking.getMetadata(handler, SolsPolymer.CLIENT_MARK, net.minecraft.nbt.StringTag.TYPE);
            if (tag != null && tag.value().equals(SolsPolymer.version()) && SolsPolymer.seesStandIns(handler.getPlayer())) {
                server.execute(() -> handler.getPlayer().sendSystemMessage(Component.literal("Solsmod blocks show their plain look because one of your other mods adds blocks or items that this server doesn't have.")
                    .withStyle(ChatFormatting.GOLD)));
            }
        });
        // an update can finish downloading while the server is paused (nobody on, no ticks): restart from here then
        ServerLifecycleEvents.SERVER_STARTED.register(server -> AutoUpdater.onReady = () -> server.execute(() -> {
            String ready = AutoUpdater.pendingVersion;
            if (autoUpdateRestart && ready != null && !ready.equals(announcedUpdate) && restartAtMs < 0 && server.getPlayerList().getPlayerCount() == 0) {
                announcedUpdate = ready;
                forUpdate = true;
                SolsMod.LOGGER.info("[restart] Nobody is on: restarting now to install Solsmod {}", ready);
                restart(server);
            }
        }));
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            if (exitAsCrash) {
                // hosting panels start a server again when it stops with an error code
                Thread t = new Thread(() -> System.exit(1), "Solsmod restart exit");
                t.start();
            }
        });
    }

    private static void tellOps(MinecraftServer server, String text) {
        SolsMod.LOGGER.info("[restart] {}", text);
        for (var p : server.getPlayerList().getPlayers()) {
            if (server.getPlayerList().isOp(p.nameAndId())) {
                p.sendSystemMessage(Component.literal(text).withStyle(ChatFormatting.GOLD));
            }
        }
    }

    /** A restart every day at this time (the server's clock), with a 5 minute countdown before it. Null = off. */
    private static java.time.LocalTime dailyAt;
    private static String lastDaily = "";

    private static void saveSettings() {
        com.google.gson.JsonObject o = new com.google.gson.JsonObject();
        o.addProperty("auto_update_restart", autoUpdateRestart);
        o.addProperty("daily_at", dailyAt == null ? "" : dailyAt.toString());
        o.addProperty("last_daily", lastDaily);
        try {
            java.nio.file.Files.writeString(SETTINGS, o.toString());
        } catch (Exception ignored) {
        }
    }

    private static int daily(CommandSourceStack source, String time) {
        if (time != null) {
            if (time.equalsIgnoreCase("off")) {
                dailyAt = null;
            } else {
                try {
                    dailyAt = java.time.LocalTime.parse(time.length() == 4 ? "0" + time : time);
                } catch (Exception e) {
                    source.sendFailure(Component.literal("Use a 24-hour time like 04:00 or 23:30, or off"));
                    return 0;
                }
                // don't fire for today if that time already went by
                lastDaily = java.time.LocalTime.now().isAfter(dailyAt) ? java.time.LocalDate.now().toString() : "";
            }
            saveSettings();
        }
        String text = dailyAt == null ? "No daily restart" : "Daily restart at " + dailyAt + " (server time, now " + java.time.LocalTime.now().withNano(0).withSecond(0)
            + "), with a 5 minute countdown before it";
        source.sendSuccess(() -> Component.literal(text).withStyle(ChatFormatting.GREEN), time != null);
        return 1;
    }

    /** "5m", "30s", "1h", "1h30m" or a plain number of seconds. -1 if it doesn't make sense. */
    static int parseTime(String t) {
        t = t.trim().toLowerCase(java.util.Locale.ROOT);
        if (t.matches("\\d+")) {
            return Integer.parseInt(t);
        }
        var m = java.util.regex.Pattern.compile("(\\d+)([hms])").matcher(t);
        int total = 0;
        int end = 0;
        while (m.find()) {
            if (m.start() != end) {
                return -1;
            }
            end = m.end();
            int n = Integer.parseInt(m.group(1));
            total += switch (m.group(2)) {
                case "h" -> n * 3600;
                case "m" -> n * 60;
                default -> n;
            };
        }
        return end == t.length() && end > 0 && total <= 86400 ? total : -1;
    }

    private static int auto(CommandSourceStack source, Boolean on) {
        if (on != null) {
            autoUpdateRestart = on;
            saveSettings();
        }
        boolean now = autoUpdateRestart;
        source.sendSuccess(() -> Component.literal(now
            ? "Auto restart is on: when a Solsmod update downloads, the server restarts by itself (right away if nobody's on, else after a 5 minute countdown)"
            : "Auto restart is off: updates install the next time you restart or stop the server").withStyle(ChatFormatting.GREEN), on != null);
        return 1;
    }

    private static int schedule(CommandSourceStack source, int seconds) {
        if (restartAtMs >= 0) {
            // only one countdown at a time
            source.sendFailure(Component.literal("A restart is already coming up in " + when(secondsLeft()) + reason + ". /solsmod-restart cancel first to change it."));
            return 0;
        }
        forUpdate = false;
        start(source.getServer(), seconds, "");
        source.sendSuccess(() -> Component.literal(seconds == 0 ? "Restarting now" : "Restarting in " + when(seconds) + " (/solsmod-restart cancel to stop it)")
            .withStyle(ChatFormatting.GRAY), true);
        return 1;
    }

    /** Starts a restart countdown from other features (restoring a backup). False if one is already coming up. */
    public static boolean startCountdown(MinecraftServer server, int seconds, String why, boolean update) {
        if (restartAtMs >= 0) {
            return false;
        }
        forUpdate = update;
        start(server, seconds, why);
        return true;
    }

    private static long restartAtMs = -1;
    private static long totalMs;
    private static final java.util.Set<Integer> WARNED = new java.util.HashSet<>();
    private static net.minecraft.server.level.ServerBossEvent bar;
    private static java.util.concurrent.ScheduledExecutorService TIMER;
    private static final java.nio.file.Path COUNTDOWN = FabricLoader.getInstance().getConfigDir().resolve("solsmod-restart-countdown.json");
    private static long lastSaved;

    private static String when(long seconds) {
        if (seconds >= 60) {
            long m = seconds / 60;
            long sec = seconds % 60;
            return m + " minute" + (m == 1 ? "" : "s") + (sec == 0 ? "" : " " + sec + "s");
        }
        return seconds + " second" + (seconds == 1 ? "" : "s");
    }

    private static long secondsLeft() {
        return Math.max(0, (restartAtMs - System.currentTimeMillis() + 999) / 1000);
    }

    /** Is a restart coming up in this many seconds or less? */
    public static boolean isWithin(int seconds) {
        return restartAtMs >= 0 && secondsLeft() <= seconds;
    }

    private static void start(MinecraftServer server, int seconds, String why) {
        reason = why.isEmpty() ? "" : " (" + why + ")";
        startSeconds = seconds;
        totalMs = Math.max(1, seconds) * 1000L;
        restartAtMs = System.currentTimeMillis() + seconds * 1000L;
        WARNED.clear();
        for (int w : WARN_AT) {
            if (w >= seconds) {
                WARNED.add(w);
            }
        }
        if (seconds > 0) {
            server.getPlayerList().broadcastSystemMessage(
                Component.literal("Server restarting in " + when(seconds) + reason).withStyle(ChatFormatting.YELLOW), false);
        }
        save();
        second(server);
    }

    private static void stop() {
        restartAtMs = -1;
        if (bar != null) {
            bar.removeAllPlayers();
            bar = null;
        }
        try {
            java.nio.file.Files.deleteIfExists(COUNTDOWN);
        } catch (Exception ignored) {
        }
    }

    /** Runs 4 times a second on the server thread (even while it's paused). */
    private static void second(MinecraftServer server) {
        // an update finished downloading: restart to install it
        String ready = AutoUpdater.pendingVersion;
        if (ready != null && !ready.equals(announcedUpdate) && restartAtMs < 0) {
            announcedUpdate = ready;
            if (!autoUpdateRestart) {
                tellOps(server, "Solsmod " + ready + " has downloaded. It installs the next time the server restarts or stops (/solsmod-restart).");
            } else {
                boolean empty = server.getPlayerList().getPlayerCount() == 0;
                forUpdate = true;
                start(server, empty ? 5 : 300, "to install Solsmod " + ready);
            }
        }
        if (dailyAt != null && restartAtMs < 0) {
            java.time.LocalDate today = java.time.LocalDate.now();
            java.time.LocalTime now = java.time.LocalTime.now();
            java.time.LocalTime from = dailyAt.minusMinutes(5);
            boolean inWindow = from.isBefore(dailyAt) ? !now.isBefore(from) && now.isBefore(dailyAt.plusMinutes(1))
                : !now.isBefore(from) || now.isBefore(dailyAt.plusMinutes(1)); // around midnight
            if (inWindow && !today.toString().equals(lastDaily)) {
                lastDaily = today.toString();
                saveSettings();
                long secs = java.time.Duration.between(now, dailyAt).getSeconds();
                if (secs < 0) {
                    secs += 86400;
                }
                if (secs > 360) {
                    secs = 0;
                }
                forUpdate = false;
                start(server, (int) Math.max(1, secs), "daily restart");
            }
        }
        if (restartAtMs < 0) {
            return;
        }
        long left = secondsLeft();
        // chat warnings: 5, 4, 3, 2, 1 minutes, then 30, 15, 10, 5, 4, 3, 2, 1 seconds
        int due = -1;
        for (int w : WARN_AT) {
            if (left <= w && WARNED.add(w)) {
                due = due < 0 ? w : Math.min(due, w);
            }
        }
        if (due > 0 && left > 0) {
            server.getPlayerList().broadcastSystemMessage(
                Component.literal("Server restarting in " + when(left) + reason).withStyle(ChatFormatting.YELLOW), false);
        }
        // the bar at the top
        if (bar == null) {
            bar = new net.minecraft.server.level.ServerBossEvent(java.util.UUID.randomUUID(), Component.empty(),
                net.minecraft.world.BossEvent.BossBarColor.RED, net.minecraft.world.BossEvent.BossBarOverlay.PROGRESS);
        }
        bar.setName(Component.literal("Server restarting in " + when(left) + reason));
        bar.setProgress(Math.max(0.0F, Math.min(1.0F, (restartAtMs - System.currentTimeMillis()) / (float) totalMs)));
        for (var p : server.getPlayerList().getPlayers()) {
            if (!bar.getPlayers().contains(p)) {
                bar.addPlayer(p);
            }
        }
        if (System.currentTimeMillis() - lastSaved > 2000) {
            save();
        }
        if (System.currentTimeMillis() >= restartAtMs) {
            stop();
            restart(server);
        }
    }

    /** Keeps the countdown on disk, so it carries on if the server crashes or stops before it's done. */
    private static void save() {
        lastSaved = System.currentTimeMillis();
        if (restartAtMs < 0) {
            return;
        }
        com.google.gson.JsonObject o = new com.google.gson.JsonObject();
        o.addProperty("seconds_left", secondsLeft());
        o.addProperty("total_seconds", totalMs / 1000);
        o.addProperty("reason", reason);
        o.addProperty("for_update", forUpdate);
        o.addProperty("update_version", forUpdate ? String.valueOf(AutoUpdater.pendingVersion) : "");
        try {
            java.nio.file.Files.writeString(COUNTDOWN, o.toString());
        } catch (Exception ignored) {
        }
    }

    /** After a crash or stop in the middle of a countdown: pick it up where it left off. */
    private static void resume(MinecraftServer server) {
        if (restartAtMs >= 0 || !java.nio.file.Files.isRegularFile(COUNTDOWN)) {
            return;
        }
        try {
            var o = com.google.gson.JsonParser.parseString(java.nio.file.Files.readString(COUNTDOWN)).getAsJsonObject();
            java.nio.file.Files.deleteIfExists(COUNTDOWN);
            boolean update = o.get("for_update").getAsBoolean();
            String v = o.get("update_version").getAsString();
            String mine = AutoUpdater.currentVersion();
            if (update && mine != null && !v.isEmpty() && !v.equals("null") && AutoUpdater.compare(mine, v) >= 0) {
                SolsMod.LOGGER.info("[restart] Solsmod {} got installed while the server was down, so the update restart isn't needed", v);
                announcedUpdate = AutoUpdater.pendingVersion;
                return;
            }
            int left = (int) Math.max(30, o.get("seconds_left").getAsLong());
            String r = o.get("reason").getAsString();
            forUpdate = update;
            SolsMod.LOGGER.info("[restart] Picking up the restart countdown that was running: {}s left", left);
            start(server, left, r.startsWith(" (") && r.endsWith(")") ? r.substring(2, r.length() - 1) : r);
            totalMs = Math.max(totalMs, o.get("total_seconds").getAsLong() * 1000L);
        } catch (Exception e) {
            SolsMod.LOGGER.warn("[restart] Couldn't read the saved countdown: {}", e.toString());
        }
    }

    /** Running inside a hosting panel's container (where the panel, not us, starts the server)? */
    static boolean inPanel() {
        return System.getenv("P_SERVER_UUID") != null || System.getenv("P_SERVER_LOCATION") != null
            || Path.of(System.getProperty("user.dir")).toAbsolutePath().toString().equals("/home/container")
            || Files.exists(Path.of("/.dockerenv"));
    }

    private static void restart(MinecraftServer server) {
        server.getPlayerList().broadcastSystemMessage(Component.literal("Server restarting now, join again in a minute").withStyle(ChatFormatting.RED), false);
        for (var hook : BEFORE_RESTART) {
            try {
                hook.accept(server);
            } catch (Exception e) {
                SolsMod.LOGGER.warn("[restart] {}", e.toString());
            }
        }
        boolean relaunched = false;
        if (!inPanel()) {
            try {
                relaunched = relaunch();
            } catch (Exception e) {
                SolsMod.LOGGER.warn("[restart] Couldn't start the server again by itself: {}", e.toString());
            }
        }
        exitAsCrash = !relaunched;
        SolsMod.LOGGER.info("[restart] Restarting ({})", relaunched ? "starting a new server process" : "exiting with code 1 for the host to restart it");
        server.halt(false);
    }

    /** Starts this exact server command again after this process has exited. */
    private static boolean relaunch() throws Exception {
        long pid = ProcessHandle.current().pid();
        String workDir = System.getProperty("user.dir");
        if (System.getProperty("os.name", "").toLowerCase().contains("win")) {
            String script = String.join("\n",
                "$p = " + pid,
                "$cl = (Get-CimInstance Win32_Process -Filter \"ProcessId=$p\").CommandLine",
                "Wait-Process -Id $p -ErrorAction SilentlyContinue",
                "Start-Sleep -Seconds 2",
                "if ($cl) {",
                "  if ($cl.StartsWith('\"')) { $e = $cl.IndexOf('\"', 1); $exe = $cl.Substring(1, $e - 1); $rest = $cl.Substring($e + 1).TrimStart() }",
                "  else { $e = $cl.IndexOf(' '); $exe = $cl.Substring(0, $e); $rest = $cl.Substring($e + 1) }",
                "  Start-Process -FilePath $exe -ArgumentList $rest -WorkingDirectory '" + workDir.replace("'", "''") + "'",
                "}");
            String encoded = Base64.getEncoder().encodeToString(script.getBytes(StandardCharsets.UTF_16LE));
            new ProcessBuilder("cmd.exe", "/c", "start", "\"\"", "/min", "powershell.exe", "-NoProfile", "-ExecutionPolicy", "Bypass",
                "-WindowStyle", "Hidden", "-EncodedCommand", encoded).start();
            return true;
        }
        Path cmdline = Path.of("/proc/self/cmdline");
        if (!Files.isReadable(cmdline)) {
            return false;
        }
        StringBuilder cmd = new StringBuilder();
        for (String a : new String(Files.readAllBytes(cmdline), StandardCharsets.UTF_8).split("\u0000")) {
            cmd.append("'").append(a.replace("'", "'\\''")).append("' ");
        }
        String log = Path.of(workDir, "logs", "restarted-console.log").toString().replace("'", "'\\''");
        String script = "while kill -0 " + pid + " 2>/dev/null; do sleep 0.3; done; sleep 2; cd '" + workDir.replace("'", "'\\''")
            + "' && exec " + cmd + " >> '" + log + "' 2>&1 < /dev/null";
        new ProcessBuilder("setsid", "sh", "-c", script).redirectOutput(Redirect.DISCARD).redirectError(Redirect.DISCARD).start();
        return true;
    }

    private ServerRestart() {
    }
}
