package dev.stone.solsmod.mixin;

import dev.stone.solsmod.sub.SubServers;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.NetherPortalBlock;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Nether portals in a sub server go to that sub server's own nether (and back). */
@Mixin(NetherPortalBlock.class)
public abstract class SubNetherPortalMixin {
    @Redirect(method = "getPortalDestination", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/server/MinecraftServer;getLevel(Lnet/minecraft/resources/ResourceKey;)Lnet/minecraft/server/level/ServerLevel;"))
    private ServerLevel solsmod$subNether(MinecraftServer server, ResourceKey<Level> key, ServerLevel from, Entity entity, BlockPos pos) {
        return SubServers.portalTarget(server, from, key);
    }
}
