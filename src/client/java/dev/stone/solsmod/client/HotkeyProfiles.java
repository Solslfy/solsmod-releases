package dev.stone.solsmod.client;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.reflect.TypeToken;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import dev.stone.solsmod.SolsMod;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.ChatFormatting;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.network.chat.Component;

public final class HotkeyProfiles {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("solsmod-hotkeys.json");

    public static void register() {
        ClientCommandRegistrationCallback.EVENT
            .register(
                (dispatcher, access) -> dispatcher.register(
                    (LiteralArgumentBuilder)((LiteralArgumentBuilder)((LiteralArgumentBuilder)((LiteralArgumentBuilder)((LiteralArgumentBuilder)ClientCommands.literal(
                                            "hotkeys"
                                        )
                                        .executes(ctx -> list((FabricClientCommandSource)ctx.getSource())))
                                    .then(ClientCommands.literal("list").executes(ctx -> list((FabricClientCommandSource)ctx.getSource()))))
                                .then(ClientCommands.literal("save").then(ClientCommands.argument("name", StringArgumentType.word()).suggests((ctx, b) -> {
                                    load().keySet().forEach(b::suggest);
                                    return b.buildFuture();
                                }).executes(HotkeyProfiles::save))))
                            .then(ClientCommands.literal("load").then(ClientCommands.argument("name", StringArgumentType.word()).suggests((ctx, b) -> {
                                load().keySet().forEach(b::suggest);
                                return b.buildFuture();
                            }).executes(HotkeyProfiles::apply))))
                        .then(ClientCommands.literal("delete").then(ClientCommands.argument("name", StringArgumentType.word()).suggests((ctx, b) -> {
                            load().keySet().forEach(b::suggest);
                            return b.buildFuture();
                        }).executes(HotkeyProfiles::delete)))
                )
            );
    }

    private static int save(CommandContext<FabricClientCommandSource> ctx) {
        String name = StringArgumentType.getString(ctx, "name");
        Map<String, String> keys = new LinkedHashMap<>();

        for (KeyMapping k : Minecraft.getInstance().options.keyMappings) {
            keys.put(k.getName(), k.saveString());
        }

        Map<String, Map<String, String>> all = load();
        boolean existed = all.containsKey(name);
        all.put(name, keys);
        write(all);
        ((FabricClientCommandSource)ctx.getSource())
            .sendFeedback(
                Component.literal((existed ? "Updated" : "Saved") + " hotkey profile '" + name + "' (" + keys.size() + " keys)")
                    .withStyle(ChatFormatting.GREEN)
            );
        return 1;
    }

    private static int apply(CommandContext<FabricClientCommandSource> ctx) {
        String name = StringArgumentType.getString(ctx, "name");
        Map<String, String> keys = load().get(name);
        if (keys == null) {
            ((FabricClientCommandSource)ctx.getSource()).sendError(Component.literal("No hotkey profile named '" + name + "'. Use /hotkeys list"));
            return 0;
        } else {
            Options options = Minecraft.getInstance().options;
            int changed = 0;

            for (KeyMapping k : options.keyMappings) {
                String saved = keys.get(k.getName());
                if (saved != null && !saved.equals(k.saveString())) {
                    k.setKey(InputConstants.getKey(saved));
                    changed++;
                }
            }

            KeyMapping.resetMapping();
            options.save();
            ((FabricClientCommandSource)ctx.getSource())
                .sendFeedback(
                    Component.literal("Loaded hotkey profile '" + name + "' (" + changed + (changed == 1 ? " key" : " keys") + " changed)")
                        .withStyle(ChatFormatting.GREEN)
                );
            return 1;
        }
    }

    private static int delete(CommandContext<FabricClientCommandSource> ctx) {
        String name = StringArgumentType.getString(ctx, "name");
        Map<String, Map<String, String>> all = load();
        if (all.remove(name) == null) {
            ((FabricClientCommandSource)ctx.getSource()).sendError(Component.literal("No hotkey profile named '" + name + "'"));
            return 0;
        } else {
            write(all);
            ((FabricClientCommandSource)ctx.getSource())
                .sendFeedback(Component.literal("Deleted hotkey profile '" + name + "'").withStyle(ChatFormatting.YELLOW));
            return 1;
        }
    }

    private static int list(FabricClientCommandSource source) {
        Map<String, Map<String, String>> all = load();
        if (all.isEmpty()) {
            source.sendFeedback(
                Component.literal("No hotkey profiles yet. Set your keys in Controls, then /hotkeys save <name>").withStyle(ChatFormatting.GRAY)
            );
        } else {
            source.sendFeedback(
                Component.literal("Hotkey profiles: " + String.join(", ", all.keySet()) + "  (/hotkeys load <name>)").withStyle(ChatFormatting.AQUA)
            );
        }

        return all.size();
    }

    private static Map<String, Map<String, String>> load() {
        try {
            if (Files.exists(FILE)) {
                Map<String, Map<String, String>> m = GSON.fromJson(Files.readString(FILE), (new TypeToken<TreeMap<String, Map<String, String>>>() {}).getType());
                if (m != null) {
                    return m;
                }
            }
        } catch (Exception var1) {
            SolsMod.LOGGER.warn("Couldn't read {}: {}", FILE, var1.toString());
        }

        return new TreeMap<>();
    }

    private static void write(Map<String, Map<String, String>> all) {
        try {
            Files.writeString(FILE, GSON.toJson(all));
        } catch (Exception var2) {
            SolsMod.LOGGER.warn("Couldn't save {}: {}", FILE, var2.toString());
        }
    }

    private HotkeyProfiles() {
    }
}
