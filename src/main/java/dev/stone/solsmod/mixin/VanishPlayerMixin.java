package dev.stone.solsmod.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.stone.solsmod.sub.Vanish;
import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Vanished players: others aren't sent them, only they hear that they died, and their own tab list says they're vanished. */
@Mixin(ServerPlayer.class)
public abstract class VanishPlayerMixin {
    @Inject(method = "broadcastToPlayer", at = @At("HEAD"), cancellable = true)
    private void solsmod$unseen(ServerPlayer to, CallbackInfoReturnable<Boolean> cir) {
        if (Vanish.is((ServerPlayer) (Object) this)) {
            cir.setReturnValue(false);
        }
    }

    @WrapMethod(method = "die")
    private void solsmod$dieQuietly(DamageSource source, Operation<Void> original) {
        Vanish.quietly((ServerPlayer) (Object) this, () -> original.call(source));
    }

    @WrapMethod(method = "getTabListDisplayName")
    private Component solsmod$vanishedInTab(Operation<Component> original) {
        Component name = original.call();
        ServerPlayer p = (ServerPlayer) (Object) this;
        return !Vanish.is(p) ? name : Component.empty().append(name != null ? name : Component.literal(p.getGameProfile().name()))
            .append(Component.literal(" (vanished)").withStyle(ChatFormatting.GRAY));
    }

    /** The dust of landing with a wind charge. */
    @WrapOperation(method = "checkFallDamage", at = @At(value = "INVOKE",
        target = "Lnet/minecraft/server/level/ServerLevel;sendParticles(Lnet/minecraft/core/particles/ParticleOptions;DDDIDDDD)I"))
    private int solsmod$noDust(ServerLevel level, ParticleOptions type, double x, double y, double z, int count, double dx, double dy, double dz, double speed,
        Operation<Integer> original) {
        return Vanish.particles((ServerPlayer) (Object) this, type, x, y, z, count, dx, dy, dz, speed) ? 0 : original.call(level, type, x, y, z, count, dx, dy, dz, speed);
    }
}
