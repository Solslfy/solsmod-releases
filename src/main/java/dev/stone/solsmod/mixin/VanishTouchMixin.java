package dev.stone.solsmod.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.stone.solsmod.sub.Vanish;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.arrow.ThrownTrident;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Vanished players pick nothing up (others would see it fly off to nobody), and only they see their hits. */
@Mixin(Player.class)
public abstract class VanishTouchMixin {
    @Inject(method = "touch", at = @At("HEAD"), cancellable = true)
    private void solsmod$leaveIt(Entity entity, CallbackInfo ci) {
        // but their own Loyalty trident comes back to their hand: left, it would hang there for all to see
        if (Vanish.is((Player) (Object) this)
            && !(entity instanceof ThrownTrident trident && trident.isNoPhysics() && trident.getOwner() == (Object) this)) {
            ci.cancel();
        }
    }

    /** The hearts and the sweep of their hits. */
    @WrapOperation(method = {"damageStatsAndHearts", "doSweepAttack"}, at = @At(value = "INVOKE",
        target = "Lnet/minecraft/server/level/ServerLevel;sendParticles(Lnet/minecraft/core/particles/ParticleOptions;DDDIDDDD)I"))
    private int solsmod$unseenHits(ServerLevel level, ParticleOptions type, double x, double y, double z, int count, double dx, double dy, double dz, double speed,
        Operation<Integer> original) {
        return Vanish.particles((Player) (Object) this, type, x, y, z, count, dx, dy, dz, speed) ? 0 : original.call(level, type, x, y, z, count, dx, dy, dz, speed);
    }
}
