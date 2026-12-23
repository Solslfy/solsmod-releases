package dev.stone.solsmod.mixin;

import dev.stone.solsmod.galaxy.GalaxyEvents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Sneaking in a flying spaceship doesn't drop you into space: land first. */
@Mixin(Player.class)
public abstract class ShipSeatMixin {
    @Inject(method = "wantsToStopRiding", at = @At("HEAD"), cancellable = true)
    private void solsmod$stayAboard(CallbackInfoReturnable<Boolean> cir) {
        if ((Object) this instanceof ServerPlayer p && p.isShiftKeyDown() && GalaxyEvents.staysAboard(p)) {
            cir.setReturnValue(false);
        }
    }
}
