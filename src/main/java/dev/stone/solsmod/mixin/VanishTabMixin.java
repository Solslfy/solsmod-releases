package dev.stone.solsmod.mixin;

import dev.stone.solsmod.sub.Vanish;
import net.minecraft.network.protocol.Packet;
import net.minecraft.server.network.ServerCommonPacketListenerImpl;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Everything that updates the tab list goes through here (joining, ping, game mode, ranks, skins): vanished players are left out. */
@Mixin(ServerCommonPacketListenerImpl.class)
public abstract class VanishTabMixin {
    @ModifyVariable(method = "send(Lnet/minecraft/network/protocol/Packet;Lio/netty/channel/ChannelFutureListener;)V", at = @At("HEAD"), argsOnly = true)
    private Packet<?> solsmod$withoutVanished(Packet<?> packet) {
        return (Object) this instanceof ServerGamePacketListenerImpl game ? Vanish.filter(packet, game.player) : packet;
    }
}
