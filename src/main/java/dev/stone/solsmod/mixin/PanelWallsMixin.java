package dev.stone.solsmod.mixin;

import dev.stone.solsmod.copycat.PanelWalls;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.phys.AABB;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Players without Solsmod (and what they steer) are put back when they go through a copycat panel. */
@Mixin(ServerGamePacketListenerImpl.class)
public class PanelWallsMixin {
    @Inject(method = "isEntityCollidingWithAnythingNew", at = @At("HEAD"), cancellable = true)
    private void solsmod$panelWalls(LevelReader level, Entity entity, AABB before, double x, double y, double z, CallbackInfoReturnable<Boolean> cir) {
        if (PanelWalls.crosses(level, entity, before, entity.getBoundingBox().move(x - entity.getX(), y - entity.getY(), z - entity.getZ()))) {
            cir.setReturnValue(true);
        }
    }
}
