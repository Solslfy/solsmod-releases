package dev.stone.solsmod.mixin;

import net.minecraft.server.level.ServerEntity;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.hurtingprojectile.WitherSkull;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin({ServerEntity.class})
public abstract class ServerEntityMixin {
    @Shadow
    @Final
    private Entity entity;

    @Inject(
        method = {"sendChanges"},
        at = {@At("HEAD")},
        cancellable = true
    )
    private void solsmod$noResyncForWitherShots(CallbackInfo ci) {
        if (this.entity instanceof WitherSkull skull && skull.isNoGravity()) {
            ci.cancel();
        }
    }
}
