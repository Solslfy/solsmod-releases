package dev.stone.solsmod.mixin;

import dev.stone.solsmod.sub.SubServers;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ServerExplosion;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Explosions don't break blocks inside a sub server's spawn protection. */
@Mixin(ServerExplosion.class)
public abstract class SpawnProtectExplosionMixin {
    @Shadow
    @Final
    private ServerLevel level;

    @Inject(method = "calculateExplodedPositions", at = @At("RETURN"), cancellable = true)
    private void solsmod$spawnProtect(CallbackInfoReturnable<List<BlockPos>> cir) {
        List<BlockPos> all = cir.getReturnValue();
        if (all.stream().anyMatch(p -> SubServers.spawnProtected(this.level, p))) {
            cir.setReturnValue(new java.util.ArrayList<>(all.stream().filter(p -> !SubServers.spawnProtected(this.level, p)).toList()));
        }
    }
}
