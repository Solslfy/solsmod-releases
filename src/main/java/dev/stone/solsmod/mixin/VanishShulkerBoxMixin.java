package dev.stone.solsmod.mixin;

import dev.stone.solsmod.sub.Vanish;
import net.minecraft.world.entity.ContainerUser;
import net.minecraft.world.level.block.entity.ShulkerBoxBlockEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** So does a shulker box. */
@Mixin(ShulkerBoxBlockEntity.class)
public abstract class VanishShulkerBoxMixin {
    @Inject(method = {"startOpen", "stopOpen"}, at = @At("HEAD"), cancellable = true)
    private void solsmod$staysShut(ContainerUser by, CallbackInfo ci) {
        if (Vanish.is(by.getLivingEntity())) {
            ci.cancel();
        }
    }
}
