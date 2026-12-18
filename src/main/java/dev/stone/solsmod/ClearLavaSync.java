package dev.stone.solsmod;

import com.zack858.orbitalstrikewemmbu.OrbitalStrikeWemmbuMod;
import dev.stone.solsmod.sub.SubSettings;
import io.netty.buffer.ByteBuf;
import net.fabricmc.fabric.api.entity.event.v1.ServerEntityLevelChangeEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

/**
 * Tells each player whether the server allows clear lava (the op setting clear-lava). A player's own choice
 * (/solsmod-clearlava) only works while the server allows it. Sent on join and when the player changes level
 * (sub servers have their own settings), and to everyone when an op changes it.
 */
public final class ClearLavaSync {
    public record Payload(boolean allowed) implements CustomPacketPayload {
        public static final Type<Payload> TYPE = new Type<>(Identifier.fromNamespaceAndPath("solsmod", "clear_lava"));
        public static final StreamCodec<ByteBuf, Payload> CODEC = ByteBufCodecs.BOOL.map(Payload::new, Payload::allowed);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public static void register() {
        PayloadTypeRegistry.clientboundPlay().register(Payload.TYPE, Payload.CODEC);
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> sync(handler.player));
        ServerEntityLevelChangeEvents.AFTER_PLAYER_CHANGE_LEVEL.register((player, origin, dest) -> sync(player));
    }

    public static void sync(ServerPlayer player) {
        if (ServerPlayNetworking.canSend(player, Payload.TYPE)) {
            String before = SubSettings.enter(player.level());
            boolean allowed;
            try {
                allowed = OrbitalStrikeWemmbuMod.getConfig().isClearLava();
            } finally {
                SubSettings.restore(before);
            }
            ServerPlayNetworking.send(player, new Payload(allowed));
        }
    }

    public static void syncAll(MinecraftServer server) {
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            sync(player);
        }
    }

    private ClearLavaSync() {
    }
}
