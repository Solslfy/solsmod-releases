package dev.stone.solsmod.mixin;

import dev.stone.solsmod.pearl.PearlDrop;
import java.util.function.Predicate;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.ProjectileUtil;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** A drop's pearls fly through leaves (the spots are picked under the trees), the same as its planning assumes. */
@Mixin({ProjectileUtil.class})
public abstract class PearlDropLeavesMixin {
    @Inject(method = "getHitResultOnMoveVector(Lnet/minecraft/world/entity/Entity;Ljava/util/function/Predicate;)Lnet/minecraft/world/phys/HitResult;", at = @At("HEAD"), cancellable = true)
    private static void solsmod$pearlDropLeaves(Entity entity, Predicate<Entity> canHit, CallbackInfoReturnable<HitResult> cir) {
        if (entity.entityTags().contains(PearlDrop.PEARL_TAG)) {
            Vec3 from = entity.position();
            cir.setReturnValue(PearlDrop.clip(entity.level(), from, from.add(entity.getDeltaMovement())));
        }
    }
}
