package dev.stone.solsmod.mixin;

import dev.stone.solsmod.sub.SubServers;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.EndPortalBlock;
import net.minecraft.world.level.portal.TeleportTransition;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** End portals in a sub server go to its own end, and its exit portal goes back to that sub server. */
@Mixin(EndPortalBlock.class)
public abstract class SubEndPortalMixin {
    @Inject(method = "getPortalDestination", at = @At("HEAD"), cancellable = true)
    private void solsmod$subEndExit(ServerLevel from, Entity entity, BlockPos pos, CallbackInfoReturnable<TeleportTransition> cir) {
        TeleportTransition t = SubServers.endExit(from, entity);
        if (t != null) {
            cir.setReturnValue(t);
        }
    }

    @Redirect(method = "getPortalDestination", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/server/MinecraftServer;getLevel(Lnet/minecraft/resources/ResourceKey;)Lnet/minecraft/server/level/ServerLevel;"))
    private ServerLevel solsmod$subEnd(MinecraftServer server, ResourceKey<Level> key, ServerLevel from, Entity entity, BlockPos pos) {
        return SubServers.portalTarget(server, from, key);
    }
}
