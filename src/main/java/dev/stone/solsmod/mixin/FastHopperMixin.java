package dev.stone.solsmod.mixin;

import com.zack858.orbitalstrikewemmbu.OrbitalStrikeWemmbuMod;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

@Mixin({HopperBlockEntity.class})
public abstract class FastHopperMixin {
    @ModifyVariable(
        method = {"setCooldown"},
        at = {@At("HEAD")},
        argsOnly = true
    )
    private int solsmod$fast(int cooldown) {
        return cooldown > 0 && OrbitalStrikeWemmbuMod.getConfig().isFastHoppers() ? 1 : cooldown;
    }
}
