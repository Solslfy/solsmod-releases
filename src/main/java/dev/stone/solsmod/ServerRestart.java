package dev.stone.solsmod;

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
    private static long restartAtTick = -1;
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
            autoUpdateRestart = !java.nio.file.Files.readString(SETTINGS).replace(" ", "").contains("\"auto_update_restart\":false");
        } catch (Exception ignored) {
        }
        CommandRegistrationCallback.EVENT.register((d, ctx, env) -> d.register(Commands.literal("solsmod-restart")
            .requires(s -> s.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER))
            .executes(c -> schedule(c.getSource(), 10))
            .then(Commands.literal("now").executes(c -> schedule(c.getSource(), 0)))
            .then(Commands.literal("auto")
                .executes(c -> auto(c.getSource(), null))
                .then(Commands.literal("on").executes(c -> auto(c.getSource(), true)))
                .then(Commands.literal("off").executes(c -> auto(c.getSource(), false))))
            .then(Commands.literal("cancel").executes(c -> {
                if (restartAtTick < 0) {
                    c.getSource().sendFailure(Component.literal("No restart is coming up"));
                    return 0;
                }
                restartAtTick = -1;
                c.getSource().getServer().getPlayerList().broadcastSystemMessage(
                    Component.literal("Server restart cancelled").withStyle(ChatFormatting.GREEN), false);
                return 1;
            }))
            .then(Commands.argument("seconds", com.mojang.brigadier.arguments.IntegerArgumentType.integer(0, 3600))
                .executes(c -> schedule(c.getSource(), com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(c, "seconds"))))));

        ServerTickEvents.END_SERVER_TICK.register(server -> {
            int tick = server.getTickCount();
            // an update finished downloading: restart to install it
            String ready = AutoUpdater.pendingVersion;
            if (ready != null && !ready.equals(announcedUpdate) && tick % 20 == 0 && restartAtTick < 0) {
                announcedUpdate = ready;
                if (!autoUpdateRestart) {
                    tellOps(server, "Solsmod " + ready + " has downloaded. It installs the next time the server restarts or stops (/solsmod-restart).");
                    return;
                }
                boolean empty = server.getPlayerList().getPlayerCount() == 0;
                forUpdate = true;
                start(server, empty ? 5 : 300, "to install Solsmod " + ready);
            }
            if (restartAtTick < 0) {
                return;
            }
            long left = (restartAtTick - tick + 19) / 20;
            if ((restartAtTick - tick) % 20 == 0) {
                for (int w : WARN_AT) {
                    if (left == w && w != startSeconds) {
                        String when = w >= 60 ? (w / 60) + " minute" + (w >= 120 ? "s" : "") : w + " second" + (w == 1 ? "" : "s");
                        server.getPlayerList().broadcastSystemMessage(
                            Component.literal("Server restarting in " + when + reason).withStyle(ChatFormatting.YELLOW), false);
                    }
                }
            }
            if (tick >= restartAtTick) {
                restartAtTick = -1;
                restart(server);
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
            } else if (theirs != null && mine != null && AutoUpdater.compare(theirs, mine) < 0 && !SolsPolymer.hasSolsmodClient(handler)) {
                // their game is behind: tell them why Solsmod blocks look plain
                server.execute(() -> handler.getPlayer().sendSystemMessage(Component.literal("This server has Solsmod " + mine + " and your game has " + theirs
                    + ", so Solsmod blocks show their plain look (copycats look like oak) until you update. Your game downloads the update by itself: restart the game once it says it's ready.")
                    .withStyle(ChatFormatting.GOLD)));
            }
        });
        // an update can finish downloading while the server is paused (nobody on, no ticks): restart from here then
        ServerLifecycleEvents.SERVER_STARTED.register(server -> AutoUpdater.onReady = () -> server.execute(() -> {
            String ready = AutoUpdater.pendingVersion;
            if (autoUpdateRestart && ready != null && !ready.equals(announcedUpdate) && restartAtTick < 0 && server.getPlayerList().getPlayerCount() == 0) {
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

    private static int auto(CommandSourceStack source, Boolean on) {
        if (on != null) {
            autoUpdateRestart = on;
            try {
                java.nio.file.Files.writeString(SETTINGS, "{\"auto_update_restart\":" + on + "}");
            } catch (Exception ignored) {
            }
        }
        boolean now = autoUpdateRestart;
        source.sendSuccess(() -> Component.literal(now
            ? "Auto restart is on: when a Solsmod update downloads, the server restarts by itself (right away if nobody's on, else after a 5 minute countdown)"
            : "Auto restart is off: updates install the next time you restart or stop the server").withStyle(ChatFormatting.GREEN), on != null);
        return 1;
    }

    private static int schedule(CommandSourceStack source, int seconds) {
        forUpdate = false;
        start(source.getServer(), seconds, "");
        source.sendSuccess(() -> Component.literal(seconds == 0 ? "Restarting now" : "Restarting in " + seconds + "s (/solsmod-restart cancel to stop it)")
            .withStyle(ChatFormatting.GRAY), true);
        return 1;
    }

    /** Starts a restart countdown from other features (restoring a backup). */
    public static void startCountdown(MinecraftServer server, int seconds, String why, boolean update) {
        forUpdate = update;
        start(server, seconds, why);
    }

    private static void start(MinecraftServer server, int seconds, String why) {
        reason = why.isEmpty() ? "" : " (" + why + ")";
        restartAtTick = server.getTickCount() + Math.max(1, seconds * 20L);
        startSeconds = seconds;
        if (seconds > 0) {
            String when = seconds >= 60 && seconds % 60 == 0 ? (seconds / 60) + " minute" + (seconds >= 120 ? "s" : "") : seconds + " second" + (seconds == 1 ? "" : "s");
            server.getPlayerList().broadcastSystemMessage(
                Component.literal("Server restarting in " + when + reason).withStyle(ChatFormatting.YELLOW), false);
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
