package dev.stone.solsmod.mixin;

import dev.stone.solsmod.pearl.PearlDrop;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownEnderpearl;
import net.minecraft.world.phys.HitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin({ThrownEnderpearl.class})
public abstract class PearlDropHitMixin {
    @Inject(method = "tick", at = @At("HEAD"))
    private void solsmod$pearlDropSteer(CallbackInfo ci) {
        ThrownEnderpearl self = (ThrownEnderpearl)(Object)this;
        if (!self.level().isClientSide() && self.entityTags().contains("solsmod_pearl_drop")) {
            PearlDrop.steer(self);
        }
    }

    @Inject(
        method = {"onHit"},
        at = {@At("HEAD")},
        cancellable = true
    )
    private void solsmod$pearlDropHit(HitResult hit, CallbackInfo ci) {
        ThrownEnderpearl self = (ThrownEnderpearl)(Object)this;
        if (self.entityTags().contains("solsmod_pearl_drop")) {
            ci.cancel();
            if (!self.level().isClientSide()) {
                PearlDrop.land(self, hit);
            }
        }
    }
}
