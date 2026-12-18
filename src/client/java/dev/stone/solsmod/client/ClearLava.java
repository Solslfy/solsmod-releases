package dev.stone.solsmod.client;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.stone.solsmod.ClearLavaSync;
import java.nio.file.Files;
import java.nio.file.Path;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;

/**
 * Client setting: the lava you're under is clear (no orange fog, no fire view). On by default.
 * /solsmod-clearlava [on|off]. It only works while the server allows it (an op's clear-lava setting).
 */
public final class ClearLava {
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("solsmod-client.json");
    public static boolean enabled = true;
    public static volatile boolean serverAllows = false;

    public static boolean active() {
        return enabled && serverAllows;
    }

    public static void register() {
        try {
            JsonObject o = JsonParser.parseString(Files.readString(FILE)).getAsJsonObject();
            enabled = !o.has("clear_lava") || o.get("clear_lava").getAsBoolean();
        } catch (Exception ignored) {
        }
        ClientPlayNetworking.registerGlobalReceiver(ClearLavaSync.Payload.TYPE, (payload, ctx) -> serverAllows = payload.allowed());
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> serverAllows = false);
        ClientCommandRegistrationCallback.EVENT.register((d, ctx) -> d.register(ClientCommands.literal("solsmod-clearlava")
            .executes(c -> set(c.getSource(), !enabled))
            .then(ClientCommands.literal("on").executes(c -> set(c.getSource(), true)))
            .then(ClientCommands.literal("off").executes(c -> set(c.getSource(), false)))));
    }

    private static int set(FabricClientCommandSource source, boolean on) {
        enabled = on;
        try {
            JsonObject o = Files.exists(FILE) ? JsonParser.parseString(Files.readString(FILE)).getAsJsonObject() : new JsonObject();
            o.addProperty("clear_lava", on);
            Files.writeString(FILE, o.toString());
        } catch (Exception ignored) {
        }
        String text;
        if (!on) {
            text = "Lava you're under is orange again";
        } else if (!serverAllows) {
            text = "Lava you're under can be clear, but this server has it off, so it stays orange here";
        } else {
            text = "Lava you're under is clear now";
        }
        source.sendFeedback(Component.literal(text).withStyle(ChatFormatting.GREEN));
        return 1;
    }

    private ClearLava() {
    }
}
