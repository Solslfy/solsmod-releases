package com.stone.wirelessredstone;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import eu.pb4.polymer.virtualentity.api.ElementHolder;
import eu.pb4.polymer.virtualentity.api.attachment.ManualAttachment;
import eu.pb4.polymer.virtualentity.api.elements.BlockDisplayElement;
import eu.pb4.polymer.virtualentity.api.elements.DisplayElement;
import eu.pb4.polymer.virtualentity.api.elements.TextDisplayElement;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.event.v1.ServerEntityLevelChangeEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.util.Brightness;
import net.minecraft.world.entity.Display;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector3f;

/**
 * /wireless (ops): shows where the wireless redstone blocks of a frequency (or all of them) are, through walls, with the
 * frequency above each: transmitters green, receivers red. Only the player who turned it on sees it (virtual entities
 * sent just to them, so there's nothing to save or clean up), and it follows every change until it's turned off.
 */
final class WirelessView {
    /** What a view shows instead of one frequency. */
    private static final int ALL = 0;
    private static final int LOOK_RANGE = 32;
    private static final int REFRESH_TICKS = 10;
    /** Only the nearest ones are drawn, and only this far away (sideways). */
    private static final int MAX_DRAWN = 500;
    private static final int DRAW_RANGE = 256;
    private static final int MAX_LISTED = 10;
    private static final Map<UUID, View> VIEWS = new HashMap<>();

    private static final class View {
        final int frequency;
        ServerLevel level;
        ElementHolder holder;
        final Map<Found, List<DisplayElement>> drawn = new HashMap<>();

        View(int frequency) {
            this.frequency = frequency;
        }

        void clear() {
            if (this.holder != null) {
                this.holder.destroy();
                this.holder = null;
            }
            this.drawn.clear();
            this.level = null;
        }
    }

    /** A wireless block. Receiver is null when nobody has been near it since the server started keeping track of that. */
    private record Found(BlockPos pos, int frequency, Boolean receiver, boolean loaded) {
        private ChatFormatting color() {
            return this.receiver == null ? ChatFormatting.GRAY : this.receiver ? ChatFormatting.RED : ChatFormatting.GREEN;
        }

        private String mode() {
            return this.receiver == null ? "too far away to tell which" : this.receiver ? "receiver" : "transmitter";
        }
    }

    static void register() {
        CommandRegistrationCallback.EVENT.register((d, ctx, env) -> d.register(Commands.literal("wireless")
            .requires(s -> s.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER))
            .executes(c -> toggle(c.getSource().getPlayerOrException()))
            .then(Commands.literal("all").executes(c -> show(c.getSource().getPlayerOrException(), ALL)))
            .then(Commands.literal("off").executes(c -> hide(c.getSource().getPlayerOrException())))
            .then(Commands.argument("frequency", IntegerArgumentType.integer(FrequencyData.MIN_FREQ, FrequencyData.MAX_FREQ))
                .suggests((c, b) -> SharedSuggestionProvider.suggest(
                    FrequencyData.get(c.getSource().getServer()).blocksView().keySet().stream().sorted().map(String::valueOf), b))
                .executes(c -> show(c.getSource().getPlayerOrException(), IntegerArgumentType.getInteger(c, "frequency"))))));
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (VIEWS.isEmpty() || server.getTickCount() % REFRESH_TICKS != 0) {
                return;
            }
            for (Iterator<Map.Entry<UUID, View>> it = VIEWS.entrySet().iterator(); it.hasNext();) {
                Map.Entry<UUID, View> e = it.next();
                ServerPlayer p = server.getPlayerList().getPlayer(e.getKey());
                if (p == null || !p.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER)) {
                    e.getValue().clear();
                    it.remove();
                } else {
                    draw(p, e.getValue());
                }
            }
        });
        // the game forgets everything it was shown when it changes worlds or respawns: draw it again
        ServerEntityLevelChangeEvents.AFTER_PLAYER_CHANGE_LEVEL.register((p, from, to) -> redraw(p));
        ServerPlayerEvents.AFTER_RESPAWN.register((before, p, alive) -> redraw(p));
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> forget(handler.player));
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> VIEWS.clear());
    }

    private static void redraw(ServerPlayer p) {
        View v = VIEWS.get(p.getUUID());
        if (v != null) {
            v.clear();
        }
    }

    private static boolean forget(ServerPlayer p) {
        View v = VIEWS.remove(p.getUUID());
        if (v != null) {
            v.clear();
        }
        return v != null;
    }

    // ------------------------------------------------------------------ the command

    /** Without a frequency: the one of the block they look at, else it turns off what's shown, else all of them. */
    private static int toggle(ServerPlayer p) {
        View v = VIEWS.get(p.getUUID());
        if (p.pick(LOOK_RANGE, 1.0F, false) instanceof BlockHitResult hit && hit.getType() == HitResult.Type.BLOCK
            && p.level().getBlockEntity(hit.getBlockPos()) instanceof WirelessRedstoneBlockEntity be) {
            if (!FrequencyData.isValid(be.getFrequency())) {
                return fail(p, "This block has no frequency yet. Right-click it to set one.");
            }
            if (v == null || v.frequency != be.getFrequency()) {
                return show(p, be.getFrequency());
            }
        }
        return v != null ? hide(p) : show(p, ALL);
    }

    private static int hide(ServerPlayer p) {
        if (!forget(p)) {
            return fail(p, "No wireless redstone is being shown. Use /wireless <frequency>, or /wireless all.");
        }
        p.sendSystemMessage(Component.literal("Wireless redstone hidden").withStyle(ChatFormatting.GRAY));
        return 1;
    }

    private static int fail(ServerPlayer p, String text) {
        p.sendSystemMessage(Component.literal(text).withStyle(ChatFormatting.RED));
        return 0;
    }

    private static int show(ServerPlayer p, int frequency) {
        List<Found> here = find(p, frequency);
        Map<String, Integer> elsewhere = frequency == ALL ? Map.of() : elsewhere(p, frequency);
        if (here.isEmpty() && elsewhere.isEmpty()) {
            return fail(p, frequency == ALL ? "No wireless redstone in this world has a frequency."
                : "No wireless redstone uses frequency " + frequency + ".");
        }
        forget(p);
        View v = new View(frequency);
        VIEWS.put(p.getUUID(), v);
        draw(p, v);
        p.sendSystemMessage(summary(p, frequency, here, elsewhere));
        return Math.max(1, here.size());
    }

    private static Component summary(ServerPlayer p, int frequency, List<Found> here, Map<String, Integer> elsewhere) {
        MutableComponent m = Component.literal(frequency == ALL ? "Wireless redstone in this world: " : "Frequency " + frequency + ": ")
            .withStyle(ChatFormatting.GOLD);
        long receivers = here.stream().filter(f -> Boolean.TRUE.equals(f.receiver())).count();
        long unknown = here.stream().filter(f -> f.receiver() == null).count();
        m.append(Component.literal(count(here.size() - receivers - unknown, "transmitter")).withStyle(ChatFormatting.GREEN));
        m.append(Component.literal(", ").withStyle(ChatFormatting.GRAY));
        m.append(Component.literal(count(receivers, "receiver")).withStyle(ChatFormatting.RED));
        if (unknown > 0) {
            m.append(Component.literal(", " + unknown + " too far away to tell").withStyle(ChatFormatting.GRAY));
        }
        // the ones that aren't drawn have their own list, or a full one of near blocks would leave them nowhere to be found
        Set<Found> drawn = Set.copyOf(drawable(p, here));
        list(m, p, frequency, here.stream().filter(drawn::contains).toList());
        List<Found> rest = here.stream().filter(f -> !drawn.contains(f)).toList();
        if (!rest.isEmpty()) {
            m.append(Component.literal("\nNot outlined, " + (drawn.size() == MAX_DRAWN ? "only the nearest " + MAX_DRAWN + " are" : "too far away") + ":")
                .withStyle(ChatFormatting.GRAY));
            list(m, p, frequency, rest);
        }
        if (!elsewhere.isEmpty()) {
            List<String> worlds = new ArrayList<>();
            elsewhere.forEach((world, n) -> worlds.add(n + " in " + world));
            m.append(Component.literal("\nOther worlds: " + String.join(", ", worlds)).withStyle(ChatFormatting.GRAY));
        }
        return m.append(Component.literal("\nRun /wireless off to hide them.").withStyle(ChatFormatting.GRAY));
    }

    /** Where the nearest of these are, a line each. */
    private static void list(MutableComponent m, ServerPlayer p, int frequency, List<Found> blocks) {
        for (Found f : blocks.subList(0, Math.min(MAX_LISTED, blocks.size()))) {
            BlockPos pos = f.pos();
            String at = pos.getX() + " " + pos.getY() + " " + pos.getZ();
            long away = Math.round(Math.sqrt(pos.distSqr(p.blockPosition())));
            m.append(Component.literal("\n " + at).withStyle(s -> s.withColor(f.color())
                .withClickEvent(new ClickEvent.SuggestCommand("/tp @s " + at))
                .withHoverEvent(new HoverEvent.ShowText(Component.literal("Click, then press Enter to teleport there")))));
            m.append(Component.literal(" " + f.mode() + (frequency == ALL ? " on " + f.frequency() : "") + ", " + count(away, "block") + " away")
                .withStyle(ChatFormatting.GRAY));
        }
        if (blocks.size() > MAX_LISTED) {
            m.append(Component.literal("\n and " + (blocks.size() - MAX_LISTED) + " more, further away").withStyle(ChatFormatting.GRAY));
        }
    }

    private static String count(long n, String what) {
        return n + " " + what + (n == 1 ? "" : "s");
    }

    // ------------------------------------------------------------------ finding them

    /** This frequency's blocks in the player's world, nearest first. */
    private static List<Found> find(ServerPlayer p, int frequency) {
        ServerLevel level = p.level();
        FrequencyData data = FrequencyData.get(level.getServer());
        List<Found> out = new ArrayList<>();
        data.blocksView().forEach((f, set) -> {
            if (frequency != ALL && f != frequency) {
                return;
            }
            for (GlobalPos gp : set) {
                if (gp.dimension() != level.dimension()) {
                    continue;
                }
                BlockPos pos = gp.pos();
                LevelChunk chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
                if (chunk == null) {
                    out.add(new Found(pos, f, data.isReceiver(gp), false));
                    continue;
                }
                BlockState state = chunk.getBlockState(pos);
                if (state.is(WirelessRedstone.WIRELESS_BLOCK)) {
                    out.add(new Found(pos, f, state.getValue(WirelessRedstoneBlock.RECEIVER), true));
                }
            }
        });
        out.sort(Comparator.comparingDouble(f -> f.pos().distSqr(p.blockPosition())));
        return out;
    }

    /** How many blocks of this frequency every other world has. */
    private static Map<String, Integer> elsewhere(ServerPlayer p, int frequency) {
        Map<String, Integer> out = new java.util.TreeMap<>();
        for (GlobalPos gp : FrequencyData.get(p.level().getServer()).blocksView().getOrDefault(frequency, Set.of())) {
            if (gp.dimension() != p.level().dimension()) {
                String world = gp.dimension().identifier().getPath();
                out.merge(world.startsWith("sub_") ? world.substring(4) : world, 1, Integer::sum);
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ drawing them

    /** The ones that are outlined, out of all of them (nearest first). */
    private static List<Found> drawable(ServerPlayer p, List<Found> found) {
        Vec3 at = p.position();
        return found.stream()
            .filter(f -> f.loaded() && Math.abs(f.pos().getX() - at.x) < DRAW_RANGE && Math.abs(f.pos().getZ() - at.z) < DRAW_RANGE)
            .limit(MAX_DRAWN).toList();
    }

    private static void draw(ServerPlayer p, View v) {
        if (v.level != p.level()) {
            v.clear();
            v.level = p.level();
        }
        List<Found> now = drawable(p, find(p, v.frequency));
        Set<Found> keep = Set.copyOf(now);
        v.drawn.entrySet().removeIf(e -> {
            if (keep.contains(e.getKey())) {
                return false;
            }
            e.getValue().forEach(v.holder::removeElement);
            return true;
        });
        if (now.isEmpty()) {
            return;
        }
        if (v.holder == null) {
            v.holder = new ElementHolder();
            new ManualAttachment(v.holder, v.level, () -> Vec3.ZERO);
            v.holder.startWatching(p);
        }
        for (Found f : now) {
            v.drawn.computeIfAbsent(f, x -> {
                List<DisplayElement> elements = List.of(box(x), label(x));
                elements.forEach(v.holder::addElement);
                return elements;
            });
        }
    }

    /** Coloured glass just around the block, that glows through walls. */
    private static DisplayElement box(Found f) {
        Block glass = Blocks.STAINED_GLASS.pick(f.receiver() ? DyeColor.RED : DyeColor.LIME);
        BlockDisplayElement e = new BlockDisplayElement(glass.defaultBlockState());
        float size = 1.04F;
        e.setScale(new Vector3f(size));
        e.setTranslation(new Vector3f((1 - size) / 2));
        e.setGlowColorOverride(f.receiver() ? 0xFF5555 : 0x55FF55);
        e.setGlowing(true);
        e.setOffset(Vec3.atLowerCornerOf(f.pos()));
        return look(e);
    }

    /** Its frequency and what it does (not everyone can tell red from green), always facing the player. */
    private static DisplayElement label(Found f) {
        TextDisplayElement e = new TextDisplayElement(Component.literal(f.frequency() + "\n" + (f.receiver() ? "Receiver" : "Transmitter"))
            .withStyle(f.color()));
        e.setBillboardMode(Display.BillboardConstraints.CENTER);
        e.setSeeThrough(true);
        e.setOffset(Vec3.atLowerCornerOf(f.pos()).add(0.5, 1.15, 0.5));
        return look(e);
    }

    private static DisplayElement look(DisplayElement e) {
        e.setBrightness(new Brightness(15, 15));
        e.setViewRange(4.0F); // 256 blocks
        return e;
    }

    private WirelessView() {
    }
}
