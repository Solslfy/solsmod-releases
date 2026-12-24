package dev.stone.solsmod.mixin;

import dev.stone.solsmod.agent.CodeAgent;
import net.minecraft.network.protocol.common.ServerboundCustomClickActionPacket;
import net.minecraft.server.network.ServerCommonPacketListenerImpl;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The buttons of the code agent's windows and chat messages. The game itself does nothing with these clicks. */
@Mixin(ServerCommonPacketListenerImpl.class)
public class CodeAgentClickMixin {
    @Inject(
        method = "handleCustomClickAction",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/server/MinecraftServer;handleCustomClickAction(Lnet/minecraft/resources/Identifier;Ljava/util/Optional;)V"),
        cancellable = true
    )
    private void solsmod$codeAgent(ServerboundCustomClickActionPacket packet, CallbackInfo ci) {
        if (packet.id().equals(CodeAgent.CLICK) && (Object)this instanceof ServerGamePacketListenerImpl game) {
            CodeAgent.clicked(game.player, packet.payload().orElse(null));
            ci.cancel();
        }
    }
}
