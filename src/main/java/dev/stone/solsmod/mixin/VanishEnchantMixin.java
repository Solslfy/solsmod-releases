package dev.stone.solsmod.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.stone.solsmod.sub.Vanish;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.enchantment.EnchantedItemInUse;
import net.minecraft.world.item.enchantment.effects.SpawnParticlesEffect;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Only a vanished player sees the particles of their enchantments (Soul Speed). */
@Mixin(SpawnParticlesEffect.class)
public abstract class VanishEnchantMixin {
    @WrapOperation(method = "apply", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/server/level/ServerLevel;sendParticles(Lnet/minecraft/core/particles/ParticleOptions;DDDIDDDD)I"))
    private int solsmod$onlyThem(ServerLevel level, ParticleOptions type, double x, double y, double z, int count, double dx, double dy, double dz, double speed,
        Operation<Integer> original, ServerLevel in, int strength, EnchantedItemInUse item, Entity entity, Vec3 at) {
        return Vanish.particles(entity, type, x, y, z, count, dx, dy, dz, speed) ? 0 : original.call(level, type, x, y, z, count, dx, dy, dz, speed);
    }
}
