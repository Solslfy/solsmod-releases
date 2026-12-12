package dev.stone.solsmod.mixin;

import dev.stone.solsmod.ItemPassMemory;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin({HopperBlock.class})
public abstract class HopperSignalMixin {
    @Inject(
        method = {"getAnalogOutputSignal"},
        at = {@At("RETURN")},
        cancellable = true
    )
    private void solsmod$hold(BlockState state, Level level, BlockPos pos, Direction dir, CallbackInfoReturnable<Integer> cir) {
        int v = ItemPassMemory.signal(level, (Integer)cir.getReturnValue(), level.getBlockEntity(pos));
        if (v != (Integer)cir.getReturnValue()) {
            cir.setReturnValue(v);
        }
    }
}
