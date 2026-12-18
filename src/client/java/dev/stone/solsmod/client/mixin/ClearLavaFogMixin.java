package dev.stone.solsmod.client.mixin;

import dev.stone.solsmod.client.ClearLava;
import net.minecraft.client.Camera;
import net.minecraft.client.renderer.fog.FogRenderer;
import net.minecraft.world.level.material.FogType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** With clear lava on, being under lava gives the normal air fog instead of the orange lava fog. */
@Mixin(FogRenderer.class)
public class ClearLavaFogMixin {
    @Inject(method = "getFogType", at = @At("RETURN"), cancellable = true)
    private void solsmod$clearLava(Camera camera, CallbackInfoReturnable<FogType> cir) {
        if (cir.getReturnValue() == FogType.LAVA && ClearLava.active()) {
            cir.setReturnValue(FogType.ATMOSPHERIC);
        }
    }
}
