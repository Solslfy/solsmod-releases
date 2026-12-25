package dev.stone.solsmod.sub;

import com.zack858.orbitalstrikewemmbu.ProximityMessages;
import dev.stone.solsmod.SolsMod;
import dev.stone.solsmod.mixin.ChunkMapAccessor;
import dev.stone.solsmod.mixin.PlayerInfoPacketAccessor;
import dev.stone.solsmod.mixin.TrackedEntityInvoker;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.message.v1.ServerMessageEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoRemovePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundSoundEntityPacket;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.LevelResource;

/**
 * /vanish (ops, the Owner and ranks with the vanish permission): nobody sees you, in the world, the tab list, /list,
 * the locator bar or the server list, and it looks like you left. Nobody hears you, mobs and pressure plates don't
 * notice you, nothing hurts you and you pick nothing up. Lasts through rejoining and restarts until /vanish again.
 * Who's vanished: /vanish list. What the game does about it is in the Vanish mixins.
 */
public final class Vanish {
    /** Vanished players, online or not. Packets are sent from other threads too. */
    private static final Set<UUID> VANISHED = ConcurrentHashMap.newKeySet();
    private static MinecraftServer server;
    /** The vanished player whose death or advancement is being handled: only they are told about it. */
    private static ServerPlayer quiet;

    public static boolean is(Entity e) {
        return !VANISHED.isEmpty() && e instanceof ServerPlayer && VANISHED.contains(e.getUUID());
    }

    private static boolean is(UUID id) {
        return !VANISHED.isEmpty() && VANISHED.contains(id);
    }

    /** True when whoever typed this command may not know that this player is online. */
    public static boolean hiddenFrom(CommandSourceStack source, Entity e) {
        return is(e) && e != source.getPlayer() && !allowed(source);
    }

    /** The players everyone may know about. */
    public static List<ServerPlayer> seen(List<ServerPlayer> players) {
        return VANISHED.isEmpty() ? players : players.stream().filter(p -> !is(p)).toList();
    }

    public static List<UUID> seenIds(List<UUID> players) {
        return VANISHED.isEmpty() ? players : players.stream().filter(id -> !is(id)).toList();
    }

    private static boolean allowed(CommandSourceStack s) {
        return s.getPlayer() == null ? s.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER) : Ranks.has(s.getPlayer(), Ranks.Perm.VANISH);
    }

    public static void register() {
        ServerLifecycleEvents.SERVER_STARTING.register(s -> {
            server = s;
            load();
        });
        CommandRegistrationCallback.EVENT.register((d, ctx, env) -> d.register(Commands.literal("vanish")
            .requires(Vanish::allowed)
            .executes(c -> {
                ServerPlayer p = c.getSource().getPlayerOrException();
                if (is(p)) {
                    show(p);
                    tell(p, "Everyone can see you again");
                } else {
                    hide(p);
                    tell(p, "You're vanished: nobody can see or hear you, and it looks like you left. Mobs ignore you, nothing hurts you and "
                        + "you don't pick things up. /vanish again to come back.");
                }
                return 1;
            })
            .then(Commands.literal("list").executes(c -> {
                List<String> names = c.getSource().getServer().getPlayerList().getPlayers().stream().filter(Vanish::is)
                    .map(p -> p.getGameProfile().name()).toList();
                c.getSource().sendSuccess(() -> Component.literal(names.isEmpty() ? "Nobody online is vanished" : "Vanished players: " + String.join(", ", names))
                    .withStyle(ChatFormatting.GRAY), false);
                return names.size();
            }))));
        ServerPlayConnectionEvents.JOIN.register((handler, sender, s) -> {
            if (is(handler.getPlayer())) {
                handler.getPlayer().blocksBuilding = false;
                tell(handler.getPlayer(), "You're still vanished, so nobody saw you join. /vanish to come back.");
            }
        });
        ServerPlayerEvents.AFTER_RESPAWN.register((before, p, alive) -> p.blocksBuilding = !is(p));
        ServerTickEvents.END_SERVER_TICK.register(s -> {
            if (!VANISHED.isEmpty() && s.getTickCount() % 20 == 0) {
                for (ServerPlayer p : List.copyOf(s.getPlayerList().getPlayers())) {
                    if (is(p) && !Ranks.has(p, Ranks.Perm.VANISH)) {
                        show(p);
                        tell(p, "You can't use /vanish any more, so everyone can see you again");
                    }
                }
            }
        });
        // typing in chat would give them away (/msg still works: that's only for who they send it to)
        ServerMessageEvents.ALLOW_CHAT_MESSAGE.register((message, p, type) -> mayTalk(p));
        ServerMessageEvents.ALLOW_COMMAND_MESSAGE.register((message, source, type) -> source.getPlayer() == null || mayTalk(source.getPlayer()));
    }

    public static boolean mayTalk(ServerPlayer p) {
        if (!is(p)) {
            return true;
        }
        p.sendSystemMessage(Component.literal("Not sent: you're vanished, and that would give you away. /vanish to come back, or use /msg.")
            .withStyle(ChatFormatting.RED));
        return false;
    }

    private static void tell(ServerPlayer p, String text) {
        p.sendSystemMessage(Component.literal(text).withStyle(ChatFormatting.GREEN));
    }

    private static void hide(ServerPlayer p) {
        p.closeContainer(); // an open chest counts who's looking into it, and vanished players don't count
        VANISHED.add(p.getUUID());
        save();
        p.blocksBuilding = false;
        track(p);
        for (ServerPlayer other : server.getPlayerList().getPlayers()) {
            if (other != p) {
                other.connection.send(new ClientboundPlayerInfoRemovePacket(List.of(p.getUUID())));
            }
        }
        changed(p, "multiplayer.player.left");
    }

    private static void show(ServerPlayer p) {
        p.closeContainer();
        VANISHED.remove(p.getUUID());
        save();
        p.blocksBuilding = true;
        // the tab list first: a game doesn't show a player it has no entry for
        server.getPlayerList().broadcastAll(ClientboundPlayerInfoUpdatePacket.createPlayerInitializing(List.of(p)));
        track(p);
        changed(p, "multiplayer.player.joined");
    }

    /** Shows or hides them in the world for everyone near them. */
    private static void track(ServerPlayer p) {
        if (((ChunkMapAccessor) p.level().getChunkSource().chunkMap).solsmod$getEntityMap().get(p.getId()) instanceof TrackedEntityInvoker t) {
            p.level().players().forEach(t::solsmod$updatePlayer);
        }
    }

    private static void changed(ServerPlayer p, String message) {
        Ranks.forceRefresh(p);
        p.level().getWaypointManager().remakeConnections(p);
        p.level().updateSleepingPlayerList();
        server.invalidateStatus();
        Component text = Component.translatable(message, p.getDisplayName()).withStyle(ChatFormatting.YELLOW);
        server.getPlayerList().broadcastSystemMessage(text, other -> other == p ? null : text, false);
        ProximityMessages.tellNearby(p, message);
    }

    // ------------------------------------------------------------------ for the mixins

    /** Tab list news without the vanished players, for everyone but themselves. */
    public static Packet<?> filter(Packet<?> packet, ServerPlayer to) {
        if (VANISHED.isEmpty() || !(packet instanceof ClientboundPlayerInfoUpdatePacket info)
            || info.entries().stream().noneMatch(e -> is(e.profileId()) && !e.profileId().equals(to.getUUID()))) {
            return packet;
        }
        ClientboundPlayerInfoUpdatePacket less = new ClientboundPlayerInfoUpdatePacket(info.actions(), List.<ServerPlayer>of());
        ((PlayerInfoPacketAccessor) less).solsmod$setEntries(
            info.entries().stream().filter(e -> !is(e.profileId()) || e.profileId().equals(to.getUUID())).toList());
        return less;
    }

    /**
     * The vanished player who makes this sound (or block effect), or null: one that's made for everyone but them, that
     * comes from them, or that's exactly where they are (from their feet to their head, or the block they're in).
     */
    public static ServerPlayer madeBy(Player except, double x, double y, double z, ResourceKey<Level> level, Packet<?> packet) {
        if (VANISHED.isEmpty()) {
            return null;
        }
        if (is(except)) {
            return (ServerPlayer) except;
        }
        for (UUID id : VANISHED) {
            ServerPlayer p = server.getPlayerList().getPlayer(id);
            if (p != null && p.level().dimension() == level
                && (packet instanceof ClientboundSoundEntityPacket s ? s.getId() == p.getId() : at(p, x, y, z, packet))) {
                return p;
            }
        }
        return null;
    }

    private static boolean at(ServerPlayer p, double x, double y, double z, Packet<?> packet) {
        // a block's own sound (a note block's) can be at the very spot of someone standing in its middle: theirs are player sounds
        if (packet instanceof ClientboundSoundPacket s && s.getSource() != SoundSource.PLAYERS) {
            return false;
        }
        if (p.getX() == x && p.getZ() == z) {
            return y >= p.getY() && y <= p.getY() + p.getBbHeight();
        }
        BlockPos in = p.blockPosition();
        return packet instanceof ClientboundSoundPacket && x == in.getX() + 0.5 && y == in.getY() + 0.5 && z == in.getZ() + 0.5;
    }

    /** Shows particles a vanished player makes to only them. False when whoever makes them isn't vanished. */
    public static boolean particles(Entity by, ParticleOptions type, double x, double y, double z, int count, double dx, double dy, double dz, double speed) {
        if (!is(by)) {
            return false;
        }
        ServerPlayer p = (ServerPlayer) by;
        p.level().sendParticles(p, type, false, false, x, y, z, count, dx, dy, dz, speed);
        return true;
    }

    /** Runs this; what it tells everyone, only a vanished player is told. */
    public static void quietly(ServerPlayer p, Runnable run) {
        ServerPlayer before = quiet;
        quiet = is(p) ? p : before;
        try {
            run.run();
        } finally {
            quiet = before;
        }
    }

    public static ServerPlayer quiet() {
        return quiet;
    }

    // ------------------------------------------------------------------ saving

    private static Path file() {
        return server.getWorldPath(LevelResource.ROOT).resolve("solsmod").resolve("vanished.dat");
    }

    private static void load() {
        VANISHED.clear();
        if (!Files.exists(file())) {
            return;
        }
        try {
            for (String id : NbtIo.readCompressed(file(), NbtAccounter.unlimitedHeap()).keySet()) {
                VANISHED.add(UUID.fromString(id));
            }
        } catch (IOException | IllegalArgumentException e) {
            SolsMod.LOGGER.error("Couldn't read who's vanished", e);
        }
    }

    private static void save() {
        CompoundTag t = new CompoundTag();
        VANISHED.forEach(id -> t.putBoolean(id.toString(), true));
        try {
            Files.createDirectories(file().getParent());
            NbtIo.writeCompressed(t, file());
        } catch (IOException e) {
            SolsMod.LOGGER.error("Couldn't save who's vanished", e);
        }
    }

    private Vanish() {
    }
}
