package dev.stone.solsmod.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.stone.solsmod.sub.Vanish;
import net.minecraft.world.level.BaseSpawner;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Monster spawners don't start for vanished players. */
@Mixin(BaseSpawner.class)
public abstract class VanishSpawnerMixin {
    @WrapOperation(method = "isNearPlayer", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/Level;hasNearbyAlivePlayer(DDDD)Z"))
    private boolean solsmod$seenPlayer(Level level, double x, double y, double z, double range, Operation<Boolean> original) {
        return original.call(level, x, y, z, range)
            && (level.players().stream().noneMatch(Vanish::is) || level.getNearestPlayer(x, y, z, range, p -> !p.isSpectator() && p.isAlive() && !Vanish.is(p)) != null);
    }
}
