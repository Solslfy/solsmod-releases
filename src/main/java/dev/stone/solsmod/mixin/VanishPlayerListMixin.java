package dev.stone.solsmod.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.stone.solsmod.sub.Vanish;
import java.util.function.Function;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.players.PlayerList;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Nobody is told that a vanished player joined or did something, and nobody else hears the sounds they make. */
@Mixin(PlayerList.class)
public abstract class VanishPlayerListMixin {
    @WrapOperation(method = "placeNewPlayer", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/server/players/PlayerList;broadcastSystemMessage(Lnet/minecraft/network/chat/Component;Z)V"))
    private void solsmod$joinQuietly(PlayerList list, Component joined, boolean overlay, Operation<Void> original,
        Connection connection, ServerPlayer player, CommonListenerCookie cookie) {
        if (!Vanish.is(player)) {
            original.call(list, joined, overlay);
        }
    }

    @Inject(method = "broadcastSystemMessage(Lnet/minecraft/network/chat/Component;Ljava/util/function/Function;Z)V", at = @At("HEAD"), cancellable = true)
    private void solsmod$onlyThem(Component message, Function<ServerPlayer, Component> each, boolean overlay, CallbackInfo ci) {
        ServerPlayer vanished = Vanish.quiet();
        if (vanished != null) {
            ci.cancel();
            Component text = each.apply(vanished);
            if (text != null) {
                vanished.sendSystemMessage(text, overlay);
            }
        }
    }

    /** Deaths that a /team tells only its own side, or only everyone else, about. */
    @Inject(method = {"broadcastSystemToTeam", "broadcastSystemToAllExceptTeam"}, at = @At("HEAD"), cancellable = true)
    private void solsmod$noTeam(Player player, Component message, CallbackInfo ci) {
        if (Vanish.is(player)) {
            ci.cancel();
        }
    }

    @Inject(method = "broadcast", at = @At("HEAD"), cancellable = true)
    private void solsmod$unheard(Player except, double x, double y, double z, double range, ResourceKey<Level> level, Packet<?> packet, CallbackInfo ci) {
        ServerPlayer vanished = Vanish.madeBy(except, x, y, z, level, packet);
        if (vanished != null) {
            ci.cancel();
            if (vanished != except) {
                vanished.connection.send(packet);
            }
        }
    }
}
