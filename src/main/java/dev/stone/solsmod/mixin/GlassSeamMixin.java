package dev.stone.solsmod.mixin;

import dev.stone.solsmod.glass.ImmovableGlass;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.HalfTransparentBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin({HalfTransparentBlock.class})
public abstract class GlassSeamMixin {
    @Inject(
        method = {"skipRendering"},
        at = {@At("HEAD")},
        cancellable = true
    )
    private void solsmod$seamless(BlockState state, BlockState adjacent, Direction dir, CallbackInfoReturnable<Boolean> cir) {
        if (ImmovableGlass.TWIN.get(adjacent.getBlock()) == state.getBlock()) {
            cir.setReturnValue(true);
        }
    }
}
