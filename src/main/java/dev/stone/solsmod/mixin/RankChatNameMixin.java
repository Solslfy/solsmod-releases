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
            String disguise = dev.stone.solsmod.sub.Disguise.nameOf(p);
            if (disguise != null && !dev.stone.solsmod.sub.Disguise.keepsRank(p)) {
                // chat, join/leave and death messages show the disguise name, plain like a player with no rank
                cir.setReturnValue(Component.literal(disguise));
                return;
            }
            // the plain name: the rank team's own "[RANK] " prefix (for the tag above the head) mustn't show twice
            Component ranked = Ranks.decorate(p, Component.literal(disguise != null ? disguise : p.getGameProfile().name()));
            if (ranked != null) {
                cir.setReturnValue(ranked);
            } else if (disguise != null) {
                cir.setReturnValue(Component.literal(disguise));
            }
        }
    }
}
