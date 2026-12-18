package dev.stone.solsmod.mixin;

import dev.stone.solsmod.sub.Ranks;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The rank in front of the name in the tab list, and the tab list sorted from highest rank to lowest. */
@Mixin(ServerPlayer.class)
public abstract class RankNameMixin {
    @Inject(method = "getTabListDisplayName", at = @At("RETURN"), cancellable = true)
    private void solsmod$rankTab(CallbackInfoReturnable<Component> cir) {
        ServerPlayer p = (ServerPlayer) (Object) this;
        String disguise = dev.stone.solsmod.sub.Disguise.nameOf(p);
        if (disguise != null && !dev.stone.solsmod.sub.Disguise.keepsRank(p)) {
            cir.setReturnValue(Component.literal(disguise));
            return;
        }
        Component base = disguise != null ? Component.literal(disguise)
            : cir.getReturnValue() != null ? cir.getReturnValue() : Component.literal(p.getGameProfile().name());
        Component ranked = Ranks.decorate(p, base);
        if (ranked != null) {
            cir.setReturnValue(ranked);
        } else if (disguise != null) {
            cir.setReturnValue(base);
        }
    }

    @Inject(method = "getTabListOrder", at = @At("RETURN"), cancellable = true)
    private void solsmod$rankOrder(CallbackInfoReturnable<Integer> cir) {
        cir.setReturnValue(cir.getReturnValueI() + Ranks.tabOrder((ServerPlayer) (Object) this) * 1000);
    }
}
