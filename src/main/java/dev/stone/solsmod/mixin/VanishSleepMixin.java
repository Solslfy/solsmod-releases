package dev.stone.solsmod.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.stone.solsmod.sub.Vanish;
import java.util.List;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.SleepStatus;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** The night doesn't wait for vanished players, and "1/2 players sleeping" doesn't count them. */
@Mixin(SleepStatus.class)
public abstract class VanishSleepMixin {
    @WrapOperation(method = "update", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerPlayer;isSpectator()Z"))
    private boolean solsmod$notCounted(ServerPlayer p, Operation<Boolean> original, List<ServerPlayer> players) {
        return original.call(p) || Vanish.is(p) && !Vanish.seen(players).isEmpty(); // on their own they can still sleep
    }
}
