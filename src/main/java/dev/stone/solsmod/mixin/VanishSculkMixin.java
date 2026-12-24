package dev.stone.solsmod.mixin;

import dev.stone.solsmod.sub.Vanish;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.SculkSensorBlock;
import net.minecraft.world.level.block.SculkShriekerBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Walking over a sculk sensor or shrieker tells it directly, not with a vibration. */
@Mixin({SculkSensorBlock.class, SculkShriekerBlock.class})
public abstract class VanishSculkMixin {
    @Inject(method = "stepOn", at = @At("HEAD"), cancellable = true)
    private void solsmod$notFelt(Level level, BlockPos pos, BlockState state, Entity entity, CallbackInfo ci) {
        if (Vanish.is(entity)) {
            ci.cancel();
        }
    }
}
