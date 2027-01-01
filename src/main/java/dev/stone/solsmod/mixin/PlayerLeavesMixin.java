package dev.stone.solsmod.mixin;

import dev.stone.solsmod.PlayerLeaves;
import net.minecraft.network.Connection;
import net.minecraft.network.PacketListener;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The server's own end of a connection: called once for each, by the server itself. */
@Mixin(Connection.class)
public abstract class PlayerLeavesMixin {
    @Shadow
    private volatile PacketListener packetListener;

    @Inject(method = "handleDisconnection", at = @At(value = "INVOKE", target = "Lnet/minecraft/network/PacketListener;onDisconnect(Lnet/minecraft/network/DisconnectionDetails;)V"))
    private void solsmod$leaves(CallbackInfo ci) {
        if (this.packetListener instanceof ServerGamePacketListenerImpl handler) {
            PlayerLeaves.EVENT.invoker().leaves(handler, handler.player.level().getServer());
        }
    }
}
