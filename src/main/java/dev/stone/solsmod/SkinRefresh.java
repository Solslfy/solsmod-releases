package dev.stone.solsmod;

import com.mojang.authlib.GameProfile;
import java.util.EnumSet;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoRemovePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Util;

/**
 * "I just changed my skin": the server asks Mojang for the player's new skin and shows it to everyone right away,
 * without them having to rejoin.
 */
public record SkinRefresh() implements CustomPacketPayload {
    public static final Type<SkinRefresh> TYPE = new Type<>(Identifier.fromNamespaceAndPath("solsmod", "skin_refresh"));
    public static final StreamCodec<RegistryFriendlyByteBuf, SkinRefresh> CODEC = StreamCodec.unit(new SkinRefresh());

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public static void register() {
        PayloadTypeRegistry.serverboundPlay().register(TYPE, CODEC);
        ServerPlayNetworking.registerGlobalReceiver(TYPE, (p, ctx) -> refresh(ctx.server(), ctx.player(), 0));
    }

    /** Mojang can take a few seconds to hand out the new skin, so try a few times. */
    private static void refresh(MinecraftServer server, ServerPlayer player, int attempt) {
        String old = packed(player.getGameProfile());
        CompletableFuture.supplyAsync(() -> {
            try {
                Thread.sleep(attempt == 0 ? 1500 : 3000);
                var r = server.services().sessionService().fetchProfile(player.getUUID(), true);
                return r == null ? null : r.profile();
            } catch (Exception e) {
                return null;
            }
        }, Util.nonCriticalIoPool()).thenAcceptAsync(profile -> {
            if (player.hasDisconnected()) {
                return;
            }
            if (profile == null || packed(profile).equals(old)) {
                if (attempt < 4) {
                    refresh(server, player, attempt + 1);
                }
                return;
            }
            ((dev.stone.solsmod.mixin.PlayerProfileAccessor) player).solsmod$setGameProfile(
                new GameProfile(player.getUUID(), player.getGameProfile().name(), profile.properties()));
            // everyone forgets the old skin and learns the new one; other players get the player re-sent so the model updates
            server.getPlayerList().broadcastAll(new ClientboundPlayerInfoRemovePacket(List.of(player.getUUID())));
            server.getPlayerList().broadcastAll(ClientboundPlayerInfoUpdatePacket.createPlayerInitializing(List.of(player)));
            for (ServerPlayer other : server.getPlayerList().getPlayers()) {
                if (other != player && other.level() == player.level()) {
                    dev.stone.solsmod.mixin.ChunkMapAccessor map = (dev.stone.solsmod.mixin.ChunkMapAccessor) player.level().getChunkSource().chunkMap;
                    Object tracked = map.solsmod$getEntityMap().get(player.getId());
                    if (tracked instanceof dev.stone.solsmod.mixin.TrackedEntityInvoker t) {
                        t.solsmod$removePlayer(other);
                        t.solsmod$updatePlayer(other);
                    }
                }
            }
        }, server);
    }

    private static String packed(GameProfile p) {
        return p.properties().get("textures").stream().findFirst().map(t -> t.value()).orElse("");
    }
}
