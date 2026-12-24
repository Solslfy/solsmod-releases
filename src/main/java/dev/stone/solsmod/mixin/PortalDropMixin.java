package dev.stone.solsmod.mixin;

import dev.stone.solsmod.pearl.PortalDrop;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.InsideBlockEffectApplier;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.NetherPortalBlock;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** A portal drop's portals only let people out: nobody goes to the nether through them (in creative that's instant). */
@Mixin(NetherPortalBlock.class)
public abstract class PortalDropMixin {
    @Inject(method = "entityInside", at = @At("HEAD"), cancellable = true)
    private void solsmod$onlyOut(BlockState state, Level level, BlockPos pos, Entity entity, InsideBlockEffectApplier effects, boolean precise, CallbackInfo ci) {
        if (level instanceof ServerLevel server && PortalDrop.isPortal(server, pos)) {
            ci.cancel();
        }
    }
}
