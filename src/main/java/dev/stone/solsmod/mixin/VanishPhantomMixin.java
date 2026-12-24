package dev.stone.solsmod.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.stone.solsmod.sub.Vanish;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.levelgen.PhantomSpawner;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** No phantoms come for a vanished player: they'd circle above an empty spot. */
@Mixin(PhantomSpawner.class)
public abstract class VanishPhantomMixin {
    @WrapOperation(method = "tick", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerPlayer;isSpectator()Z"))
    private boolean solsmod$leftAlone(ServerPlayer p, Operation<Boolean> original) {
        return original.call(p) || Vanish.is(p);
    }
}
