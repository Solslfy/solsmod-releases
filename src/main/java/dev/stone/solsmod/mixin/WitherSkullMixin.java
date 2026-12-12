package dev.stone.solsmod.mixin;

import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.hurtingprojectile.WitherSkull;
import net.minecraft.world.level.Explosion;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin({Entity.class})
public abstract class WitherSkullMixin {
    @Inject(
        method = {"ignoreExplosion"},
        at = {@At("HEAD")},
        cancellable = true
    )
    private void solsmod$witherShotsIgnoreKnockback(Explosion explosion, CallbackInfoReturnable<Boolean> cir) {
        if ((Object)this instanceof WitherSkull skull && skull.isNoGravity()) {
            cir.setReturnValue(true);
        }
    }
}
