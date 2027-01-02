package dev.stone.solsmod.client;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.debug.DebugScreenEntries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/**
 * Client setting: a smaller F3 screen (75% size) that only shows FPS, TPS and your position and facing.
 * The graphs are drawn smaller too. On by default. /solsmod-f3 [on|off].
 * Lines pinned to show outside F3 (F3 + F6) are left alone: this only changes the open F3 screen.
 */
public final class CompactF3 {
    private static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("solsmod-client.json");
    public static final float SCALE = 0.75f;
    /** The F3 entries compact mode keeps. */
    private static final Set<Identifier> KEEP = Set.of(DebugScreenEntries.FPS, DebugScreenEntries.TPS, DebugScreenEntries.PLAYER_POSITION);

    public static boolean enabled = true;
    private static boolean tipShown = false;
    /** True only while the F3 screen is being drawn small (guiWidth/guiHeight are reported bigger then). */
    public static boolean drawingSmall = false;

    /** Compact mode applies right now: it's on and the F3 screen is open. */
    public static boolean active() {
        Minecraft mc = Minecraft.getInstance();
        return enabled && mc != null && mc.debugEntries != null && mc.debugEntries.isOverlayVisible();
    }

    public static Collection<Identifier> filter(Collection<Identifier> shown) {
        if (!active()) return shown;
        List<Identifier> out = new ArrayList<>(KEEP.size());
        for (Identifier id : shown) if (KEEP.contains(id)) out.add(id);
        return out;
    }

    /** Screen size as seen while drawing small, so right and bottom edges still line up. */
    public static int scaled(int size) {
        return drawingSmall ? (int) Math.ceil(size / SCALE) : size;
    }

    public static void register() {
        try {
            JsonObject o = JsonParser.parseString(Files.readString(FILE)).getAsJsonObject();
            enabled = !o.has("compact_f3") || o.get("compact_f3").getAsBoolean();
            tipShown = o.has("compact_f3_tip") && o.get("compact_f3_tip").getAsBoolean();
        } catch (Exception ignored) {
        }
        ClientCommandRegistrationCallback.EVENT.register((d, ctx) -> d.register(ClientCommands.literal("solsmod-f3")
            .executes(c -> status(c.getSource()))
            .then(ClientCommands.literal("on").executes(c -> set(c.getSource(), true)))
            .then(ClientCommands.literal("off").executes(c -> set(c.getSource(), false)))));
        // The first time someone opens F3 with compact on, tell them once how to get the full one back.
        ClientTickEvents.END_CLIENT_TICK.register(mc -> {
            if (!tipShown && mc.player != null && active()) {
                tipShown = true;
                save("compact_f3_tip", true);
                mc.player.sendSystemMessage(Component.literal("Solsmod shows a smaller F3. For the full one: ").withStyle(ChatFormatting.GREEN)
                    .append(Component.literal("/solsmod-f3 off").withStyle(ChatFormatting.GOLD)));
            }
        });
    }

    private static int status(FabricClientCommandSource source) {
        source.sendFeedback(Component.literal(enabled
                ? "Compact F3 is on: smaller, with only FPS, TPS and your position. "
                : "Compact F3 is off: F3 is the full size. ").withStyle(ChatFormatting.GREEN)
            .append(Component.literal(enabled ? "/solsmod-f3 off" : "/solsmod-f3 on").withStyle(ChatFormatting.GOLD)));
        return 1;
    }

    private static int set(FabricClientCommandSource source, boolean on) {
        enabled = on;
        save("compact_f3", on);
        source.sendFeedback(Component.literal(on
            ? "Compact F3 is on: smaller, with only FPS, TPS and your position"
            : "Compact F3 is off: F3 is the full size again").withStyle(ChatFormatting.GREEN));
        return 1;
    }

    private static void save(String key, boolean value) {
        try {
            JsonObject o = Files.exists(FILE) ? JsonParser.parseString(Files.readString(FILE)).getAsJsonObject() : new JsonObject();
            o.addProperty(key, value);
            Files.writeString(FILE, o.toString());
        } catch (Exception ignored) {
        }
    }
}
