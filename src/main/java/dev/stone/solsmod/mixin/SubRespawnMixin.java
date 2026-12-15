package dev.stone.solsmod.mixin;

import dev.stone.solsmod.sub.SubServers;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.portal.TeleportTransition;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Respawning in a sub server: your bed there, else its own spawn (not the lobby); the lobby if death banned. */
@Mixin(ServerPlayer.class)
public abstract class SubRespawnMixin {
    @Inject(method = "findRespawnPositionAndUseSpawnBlock", at = @At("RETURN"), cancellable = true)
    private void solsmod$subRespawn(boolean consume, TeleportTransition.PostTeleportTransition post, CallbackInfoReturnable<TeleportTransition> cir) {
        TeleportTransition t = SubServers.respawnAt((ServerPlayer) (Object) this, cir.getReturnValue(), post);
        if (t != null) {
            cir.setReturnValue(t);
        }
    }
}
