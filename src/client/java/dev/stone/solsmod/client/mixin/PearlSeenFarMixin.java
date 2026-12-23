package dev.stone.solsmod.client.mixin;

import net.minecraft.world.entity.projectile.ThrowableProjectile;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownEnderpearl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Pearls are drawn up to 160 blocks away, not 64: a pearl drop starts higher and farther off than that. */
@Mixin(ThrowableProjectile.class)
public abstract class PearlSeenFarMixin {
    @Inject(method = "shouldRenderAtSqrDistance", at = @At("RETURN"), cancellable = true)
    private void solsmod$pearlsFromFar(double distSq, CallbackInfoReturnable<Boolean> cir) {
        // (the first ticks of one thrown by the player themself stay hidden, as in the game)
        if (!cir.getReturnValueZ() && distSq >= 64.0 * 64.0 && distSq < 160.0 * 160.0 && (Object) this instanceof ThrownEnderpearl) {
            cir.setReturnValue(true);
        }
    }
}
