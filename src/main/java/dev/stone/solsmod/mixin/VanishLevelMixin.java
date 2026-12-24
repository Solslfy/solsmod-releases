package dev.stone.solsmod.mixin;

import dev.stone.solsmod.sub.Vanish;
import net.minecraft.core.Holder;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.gameevent.GameEvent;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Sculk sensors and wardens don't hear vanished players, and nobody sees the cracks in a block they're breaking. */
@Mixin(ServerLevel.class)
public abstract class VanishLevelMixin {
    @Inject(method = "gameEvent", at = @At("HEAD"), cancellable = true)
    private void solsmod$noVibration(Holder<GameEvent> event, Vec3 at, GameEvent.Context context, CallbackInfo ci) {
        if (Vanish.is(context.sourceEntity())) {
            ci.cancel();
        }
    }

    @Inject(method = "destroyBlockProgress", at = @At("HEAD"), cancellable = true)
    private void solsmod$noCracks(int by, BlockPos pos, int progress, CallbackInfo ci) {
        if (Vanish.is(((ServerLevel) (Object) this).getEntity(by))) {
            ci.cancel();
        }
    }
}
