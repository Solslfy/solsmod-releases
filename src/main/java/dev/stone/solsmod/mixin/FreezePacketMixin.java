package dev.stone.solsmod.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.stone.solsmod.sub.Freeze;
import net.minecraft.network.PacketListener;
import net.minecraft.network.protocol.Packet;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** What a frozen player's game sends does nothing, except looking around and talking. Errors in here end their connection, like the game's own. */
@Mixin(targets = "net.minecraft.network.PacketProcessor$ListenerAndPacket")
public class FreezePacketMixin {
    @WrapOperation(method = "handle", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/network/protocol/Packet;handle(Lnet/minecraft/network/PacketListener;)V"))
    private void solsmod$frozen(Packet<?> packet, PacketListener listener, Operation<Void> handle) {
        if (!Freeze.stops(listener, packet)) {
            handle.call(packet, listener);
        }
    }
}
