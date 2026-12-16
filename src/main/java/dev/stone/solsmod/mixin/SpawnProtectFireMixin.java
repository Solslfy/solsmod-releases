package dev.stone.solsmod.mixin;

import dev.stone.solsmod.sub.SubServers;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.FireBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Fire can't burn blocks inside a sub server's spawn protection, and fire there goes out. */
@Mixin(FireBlock.class)
public abstract class SpawnProtectFireMixin {
    @Inject(method = "tick", at = @At("HEAD"), cancellable = true)
    private void solsmod$fireOut(BlockState state, ServerLevel level, BlockPos pos, RandomSource random, CallbackInfo ci) {
        if (SubServers.spawnProtected(level, pos)) {
            level.removeBlock(pos, false);
            ci.cancel();
        }
    }

    @Inject(method = "checkBurnOut", at = @At("HEAD"), cancellable = true)
    private void solsmod$noBurn(Level level, BlockPos pos, int chance, RandomSource random, int age, CallbackInfo ci) {
        if (SubServers.spawnProtected(level, pos)) {
            ci.cancel();
        }
    }
}
