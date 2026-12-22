package dev.stone.solsmod.mixin;

import dev.stone.solsmod.pearl.PearlDrop;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.Projectile;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** A drop's pearls fly past everything alive, so ones still coming don't stop on those already landed. */
@Mixin({Projectile.class})
public abstract class PearlDropPassMixin {
    @Inject(method = "canHitEntity", at = @At("HEAD"), cancellable = true)
    private void solsmod$pearlDropPass(Entity entity, CallbackInfoReturnable<Boolean> cir) {
        if (((Projectile)(Object)this).entityTags().contains(PearlDrop.PEARL_TAG)) {
            cir.setReturnValue(false);
        }
    }
}
