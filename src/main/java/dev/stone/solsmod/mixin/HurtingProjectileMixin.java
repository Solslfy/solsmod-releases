package dev.stone.solsmod.mixin;

import net.minecraft.world.entity.projectile.hurtingprojectile.AbstractHurtingProjectile;
import net.minecraft.world.entity.projectile.hurtingprojectile.WitherSkull;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin({AbstractHurtingProjectile.class})
public abstract class HurtingProjectileMixin {
    @Inject(
        method = {"applyInertia"},
        at = {@At("HEAD")},
        cancellable = true
    )
    private void solsmod$constantSpeedForWitherShots(CallbackInfo ci) {
        if ((Object)this instanceof WitherSkull skull && skull.isNoGravity()) {
            ci.cancel();
        }
    }
}
