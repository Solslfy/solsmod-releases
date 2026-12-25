package dev.stone.solsmod.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.stone.solsmod.sub.Vanish;
import java.util.Optional;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.waypoints.WaypointTransmitter;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Vanished players: mobs don't see them, they bump into nothing, nothing hurts them and they're not on the locator bar. */
@Mixin(LivingEntity.class)
public abstract class VanishLivingMixin {
    @Unique
    private boolean solsmod$vanished() {
        return Vanish.is((LivingEntity) (Object) this);
    }

    @Inject(method = {"canBeSeenByAnyone", "isPushable"}, at = @At("HEAD"), cancellable = true)
    private void solsmod$notThere(CallbackInfoReturnable<Boolean> cir) {
        if (this.solsmod$vanished()) {
            cir.setReturnValue(false);
        }
    }

    @Inject(method = "pushEntities", at = @At("HEAD"), cancellable = true)
    private void solsmod$pushNobody(CallbackInfo ci) {
        if (this.solsmod$vanished()) {
            ci.cancel();
        }
    }

    @Inject(method = "isInvulnerableTo", at = @At("HEAD"), cancellable = true)
    private void solsmod$unhurt(ServerLevel level, DamageSource source, CallbackInfoReturnable<Boolean> cir) {
        if (this.solsmod$vanished() && !source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) {
            cir.setReturnValue(true);
        }
    }

    @Inject(method = "makeWaypointConnectionWith", at = @At("HEAD"), cancellable = true)
    private void solsmod$notOnLocatorBar(ServerPlayer to, CallbackInfoReturnable<Optional<WaypointTransmitter.Connection>> cir) {
        if (this.solsmod$vanished()) {
            cir.setReturnValue(Optional.empty());
        }
    }

    /** The dust of landing from high up. */
    @WrapOperation(method = "checkFallDamage", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/server/level/ServerLevel;sendParticles(Lnet/minecraft/core/particles/ParticleOptions;DDDIDDDD)I"))
    private int solsmod$noDust(ServerLevel level, ParticleOptions type, double x, double y, double z, int count, double dx, double dy, double dz, double speed,
        Operation<Integer> original) {
        return Vanish.particles((LivingEntity) (Object) this, type, x, y, z, count, dx, dy, dz, speed) ? 0 : original.call(level, type, x, y, z, count, dx, dy, dz, speed);
    }
}
