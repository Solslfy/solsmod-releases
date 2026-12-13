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
        HopperBlockEntity self = (HopperBlockEntity) (Object) this;
        // fast only for plain item transport; hoppers that are part of redstone keep vanilla timing
        return cooldown > 0 && dev.stone.solsmod.FastHoppers.isFast(self.getLevel(), self.getBlockPos()) ? 1 : cooldown;
    }
}
