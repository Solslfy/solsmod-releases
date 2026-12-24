package dev.stone.solsmod.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.stone.solsmod.sub.Vanish;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Experience orbs don't fly to vanished players, who don't pick them up. */
@Mixin(ExperienceOrb.class)
public abstract class VanishOrbMixin {
    @WrapOperation(method = "followNearbyPlayer", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/level/Level;getNearestPlayer(Lnet/minecraft/world/entity/Entity;D)Lnet/minecraft/world/entity/player/Player;"))
    private Player solsmod$nearestSeen(Level level, Entity orb, double range, Operation<Player> original) {
        Player nearest = original.call(level, orb, range);
        return !Vanish.is(nearest) ? nearest
            : level.getNearestPlayer(orb.getX(), orb.getY(), orb.getZ(), range, p -> !p.isSpectator() && !Vanish.is(p));
    }

    @WrapOperation(method = "followNearbyPlayer", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/player/Player;isSpectator()Z"))
    private boolean solsmod$letGo(Player p, Operation<Boolean> original) {
        return original.call(p) || Vanish.is(p);
    }
}
