package dev.stone.solsmod.mixin;

import dev.stone.solsmod.copycat.PanelPass;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.DispenserBlock;
import net.minecraft.world.level.block.DropperBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Marks what dispensers and droppers shoot out, so it can fly through copycat panels. */
@Mixin({DispenserBlock.class, DropperBlock.class})
public class PanelPassDispenserMixin {
    @Inject(method = "dispenseFrom", at = @At("HEAD"))
    private void solsmod$start(ServerLevel level, BlockState state, BlockPos pos, CallbackInfo ci) {
        PanelPass.dispensing++;
    }

    @Inject(method = "dispenseFrom", at = @At("RETURN"))
    private void solsmod$end(ServerLevel level, BlockState state, BlockPos pos, CallbackInfo ci) {
        PanelPass.dispensing = Math.max(0, PanelPass.dispensing - 1);
    }
}
