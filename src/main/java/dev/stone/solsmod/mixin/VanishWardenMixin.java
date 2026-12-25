package dev.stone.solsmod.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.stone.solsmod.sub.Vanish;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.monster.warden.Warden;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Wardens have their own check for who they can be angry at. */
@Mixin(Warden.class)
public abstract class VanishWardenMixin {
    @ModifyReturnValue(method = "canTargetEntity", at = @At("RETURN"))
    private boolean solsmod$notThem(boolean can, Entity entity) {
        return can && !Vanish.is(entity);
    }
}
