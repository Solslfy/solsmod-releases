package dev.stone.solsmod.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.stone.solsmod.sub.Vanish;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.TamableAnimal;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Pets stay where they are while their owner is vanished, instead of crowding around nobody. */
@Mixin(TamableAnimal.class)
public abstract class VanishPetMixin {
    @WrapOperation(method = "unableToMoveToOwner", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/LivingEntity;isSpectator()Z"))
    private boolean solsmod$stay(LivingEntity owner, Operation<Boolean> original) {
        return original.call(owner) || Vanish.is(owner);
    }
}
