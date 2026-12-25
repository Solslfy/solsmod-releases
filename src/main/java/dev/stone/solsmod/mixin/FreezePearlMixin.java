package dev.stone.solsmod.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.stone.solsmod.sub.Freeze;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownEnderpearl;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** A pearl thrown before someone was frozen (or waiting in a stasis chamber) breaks without taking them along. */
@Mixin(ThrownEnderpearl.class)
public abstract class FreezePearlMixin {
    @ModifyReturnValue(method = "isAllowedToTeleportOwner", at = @At("RETURN"))
    private static boolean solsmod$frozen(boolean allowed, Entity owner, Level level) {
        return allowed && !(owner instanceof ServerPlayer p && Freeze.is(p));
    }
}
