package dev.stone.solsmod.client;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.file.Files;
import java.nio.file.Path;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;

/** Client setting: show your own name tag in third person (F5). /solsmod-ownname [on|off]. Off by default. */
public final class OwnNameTag {
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("solsmod-client.json");
    public static boolean enabled;

    public static void register() {
        try {
            JsonObject o = JsonParser.parseString(Files.readString(FILE)).getAsJsonObject();
            enabled = o.has("own_name_tag") && o.get("own_name_tag").getAsBoolean();
        } catch (Exception ignored) {
        }
        ClientCommandRegistrationCallback.EVENT.register((d, ctx) -> d.register(ClientCommands.literal("solsmod-ownname")
            .executes(c -> set(c.getSource(), !enabled))
            .then(ClientCommands.literal("on").executes(c -> set(c.getSource(), true)))
            .then(ClientCommands.literal("off").executes(c -> set(c.getSource(), false)))));
    }

    private static int set(net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource source, boolean on) {
        enabled = on;
        try {
            JsonObject o = Files.exists(FILE) ? JsonParser.parseString(Files.readString(FILE)).getAsJsonObject() : new JsonObject();
            o.addProperty("own_name_tag", on);
            Files.writeString(FILE, o.toString());
        } catch (Exception ignored) {
        }
        source.sendFeedback(Component.literal(on ? "Your own name tag now shows in third person (F5)" : "Your own name tag is hidden again")
            .withStyle(ChatFormatting.GREEN));
        return 1;
    }

    private OwnNameTag() {
    }
}
