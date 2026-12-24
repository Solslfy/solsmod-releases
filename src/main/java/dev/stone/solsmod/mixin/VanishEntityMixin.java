package dev.stone.solsmod.mixin;

import dev.stone.solsmod.sub.Vanish;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Arrows fly through vanished players, and pressure plates, tripwires and redstone ore don't notice them. */
@Mixin(Entity.class)
public abstract class VanishEntityMixin {
    @Inject(method = "canBeHitByProjectile", at = @At("HEAD"), cancellable = true)
    private void solsmod$notHit(CallbackInfoReturnable<Boolean> cir) {
        if (Vanish.is((Entity) (Object) this)) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method = {"isIgnoringBlockTriggers", "isSteppingCarefully"}, at = @At("HEAD"), cancellable = true)
    private void solsmod$notFelt(CallbackInfoReturnable<Boolean> cir) {
        if (Vanish.is((Entity) (Object) this)) {
            cir.setReturnValue(true);
        }
    }
}
