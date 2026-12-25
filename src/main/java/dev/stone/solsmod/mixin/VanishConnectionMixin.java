package dev.stone.solsmod.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.stone.solsmod.sub.Vanish;
import net.minecraft.network.chat.ChatType;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.PlayerChatMessage;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.server.players.PlayerList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerGamePacketListenerImpl.class)
public abstract class VanishConnectionMixin {
    @Shadow
    public ServerPlayer player;

    @Shadow
    public abstract void sendDisguisedChatMessage(Component content, ChatType.Bound chatType);

    /** They already "left" when they vanished. */
    @WrapOperation(method = "removePlayerFromWorld", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/server/players/PlayerList;broadcastSystemMessage(Lnet/minecraft/network/chat/Component;Z)V"))
    private void solsmod$leaveQuietly(PlayerList list, Component left, boolean overlay, Operation<Void> original) {
        if (!Vanish.is(this.player)) {
            original.call(list, left, overlay);
        }
    }

    /** A game refuses a chat message from someone who isn't in its tab list, so a vanished player's /msg goes as plain text. */
    @Inject(method = "sendPlayerChatMessage", at = @At("HEAD"), cancellable = true)
    private void solsmod$fromVanished(PlayerChatMessage message, ChatType.Bound chatType, CallbackInfo ci) {
        ServerPlayer from = this.player.level().getServer().getPlayerList().getPlayer(message.sender());
        if (from != this.player && Vanish.is(from)) {
            ci.cancel();
            this.sendDisguisedChatMessage(message.decoratedContent(), chatType);
        }
    }
}
