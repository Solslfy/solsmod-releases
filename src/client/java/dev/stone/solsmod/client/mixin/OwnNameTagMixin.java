package dev.stone.solsmod.client.mixin;

import dev.stone.solsmod.client.OwnNameTag;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** With the setting on, your own name tag shows when the camera is behind or in front of you (F5). */
@Mixin(LivingEntityRenderer.class)
public class OwnNameTagMixin {
    @Inject(method = "shouldShowName(Lnet/minecraft/world/entity/LivingEntity;D)Z", at = @At("RETURN"), cancellable = true)
    private void solsmod$ownName(LivingEntity entity, double distSq, CallbackInfoReturnable<Boolean> cir) {
        if (cir.getReturnValueZ() || !OwnNameTag.enabled) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (entity == mc.player && mc.getCameraEntity() == mc.player && !mc.options.getCameraType().isFirstPerson()
            && !mc.gui.hud.isHidden() && !entity.isInvisible() && !entity.isVehicle()) {
            cir.setReturnValue(true);
        }
    }
}
