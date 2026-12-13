package dev.stone.solsmod.client;

import dev.stone.solsmod.AutoUpdater;
import java.nio.file.Path;
import java.util.List;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.world.level.storage.LevelResource;

/**
 * Solsmod updates while you play: checks the moment you join a world (and every few minutes after), and when a new
 * version is downloaded shows "[Update now]" in chat. Clicking it (or /solsmod-update) saves, restarts Minecraft on
 * the new version and drops you straight back into the same world or server.
 */
public final class UpdateNotice {
    private static String announced;

    public static void register() {
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> {
            announced = null;
            if (AutoUpdater.pendingVersion != null) {
                client.execute(() -> announce(client)); // already downloaded at launch
            }
            AutoUpdater.checkSoon().thenRun(() -> client.execute(() -> announce(client)));
        });
        // an update that finishes downloading mid-game shows up right away too
        AutoUpdater.onReady = () -> Minecraft.getInstance().execute(() -> announce(Minecraft.getInstance()));
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, ctx) -> dispatcher.register(
            ClientCommands.literal("solsmod-update").executes(c -> {
                updateNow(c.getSource().getClient());
                return 1;
            })
        ));
    }

    private static void announce(Minecraft client) {
        String next = AutoUpdater.pendingVersion;
        if (client.player == null || next == null || next.equals(announced)) {
            return;
        }
        announced = next;
        MutableComponent msg = Component.literal("Solsmod " + next + " is ready (you have " + AutoUpdater.currentVersion() + "). ")
            .withStyle(ChatFormatting.LIGHT_PURPLE);
        if (AutoUpdater.canRestart()) {
            msg.append(Component.literal("[Update now]").withStyle(s -> s.withColor(ChatFormatting.GREEN).withBold(true)
                .withClickEvent(new ClickEvent.RunCommand("/solsmod-update"))
                .withHoverEvent(new HoverEvent.ShowText(Component.literal(
                    "Saves, restarts Minecraft on Solsmod " + next + " and puts you back in this world. Takes about as long as opening the game.")))));
            msg.append(Component.literal(" or it installs when you close the game.").withStyle(ChatFormatting.GRAY));
        } else {
            msg.append(Component.literal("It installs when you close the game.").withStyle(ChatFormatting.GRAY));
        }
        client.player.sendSystemMessage(msg);
    }

    private static void updateNow(Minecraft client) {
        if (AutoUpdater.pendingVersion == null) {
            say(client, Component.literal("Solsmod " + AutoUpdater.currentVersion() + " is up to date. Checking again...").withStyle(ChatFormatting.GRAY));
            AutoUpdater.checkSoon().thenRun(() -> client.execute(() -> {
                if (AutoUpdater.pendingVersion == null) {
                    say(client, Component.literal("No newer version yet.").withStyle(ChatFormatting.GRAY));
                } else {
                    announced = null;
                    announce(client);
                }
            }));
            return;
        }
        // where to put you back after the restart
        List<String> back = List.of();
        IntegratedServer sp = client.getSingleplayerServer();
        if (sp != null) {
            Path root = sp.getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize();
            back = List.of("--quickPlaySingleplayer", root.getFileName().toString());
        } else if (client.getCurrentServer() != null) {
            back = List.of("--quickPlayMultiplayer", client.getCurrentServer().ip);
        }
        if (!AutoUpdater.restartNow(back)) {
            say(client, Component.literal("Couldn't restart by itself here. Close and reopen Minecraft to update.").withStyle(ChatFormatting.RED));
            return;
        }
        say(client, Component.literal("Updating Solsmod: saving and restarting...").withStyle(ChatFormatting.GREEN));
        client.execute(() -> {
            if (client.level != null) {
                client.disconnectWithSavingScreen(); // saves the world like "Save and Quit"
            }
            client.stop();
        });
    }

    private static void say(Minecraft client, Component c) {
        if (client.player != null) {
            client.player.sendSystemMessage(c);
        }
    }

    private UpdateNotice() {
    }
}
