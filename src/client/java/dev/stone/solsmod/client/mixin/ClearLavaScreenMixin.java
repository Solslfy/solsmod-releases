package dev.stone.solsmod.client.mixin;

import dev.stone.solsmod.client.ClearLava;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.ScreenEffectRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** With clear lava on, standing in lava doesn't draw the fire view over the screen (lava sets you on fire). */
@Mixin(ScreenEffectRenderer.class)
public class ClearLavaScreenMixin {
    @Redirect(method = "submit", at = @At(value = "INVOKE", target = "Lnet/minecraft/client/player/LocalPlayer;isOnFire()Z"))
    private boolean solsmod$noFireViewInLava(LocalPlayer player) {
        return player.isOnFire() && !(ClearLava.active() && player.isInLava());
    }
}
