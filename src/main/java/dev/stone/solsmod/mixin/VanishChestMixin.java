package dev.stone.solsmod.mixin;

import dev.stone.solsmod.sub.Vanish;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.ContainerOpenersCounter;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** A chest or barrel stays shut when a vanished player looks into it. */
@Mixin(ContainerOpenersCounter.class)
public abstract class VanishChestMixin {
    @Inject(method = "incrementOpeners", at = @At("HEAD"), cancellable = true)
    private void solsmod$staysShut(LivingEntity by, Level level, BlockPos pos, BlockState state, double range, CallbackInfo ci) {
        if (Vanish.is(by)) {
            ci.cancel();
        }
    }

    @Inject(method = "decrementOpeners", at = @At("HEAD"), cancellable = true)
    private void solsmod$wasShut(LivingEntity by, Level level, BlockPos pos, BlockState state, CallbackInfo ci) {
        if (Vanish.is(by)) {
            ci.cancel();
        }
    }

    @Inject(method = "hasContainerOpen", at = @At("HEAD"), cancellable = true)
    private void solsmod$notCounted(Entity by, BlockPos pos, CallbackInfoReturnable<Boolean> cir) {
        if (Vanish.is(by)) {
            cir.setReturnValue(false);
        }
    }
}
