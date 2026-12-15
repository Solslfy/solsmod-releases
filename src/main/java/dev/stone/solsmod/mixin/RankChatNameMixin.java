package dev.stone.solsmod.mixin;

import dev.stone.solsmod.sub.Ranks;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The rank in front of the name in chat ("<Owner Stone> hi"). */
@Mixin(Player.class)
public abstract class RankChatNameMixin {
    @Inject(method = "getDisplayName", at = @At("RETURN"), cancellable = true)
    private void solsmod$rankName(CallbackInfoReturnable<Component> cir) {
        if ((Object) this instanceof ServerPlayer p) {
            Component ranked = Ranks.decorate(p, cir.getReturnValue());
            if (ranked != null) {
                cir.setReturnValue(ranked);
            }
        }
    }
}
