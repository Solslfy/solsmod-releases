package dev.stone.solsmod.mixin;

import dev.stone.solsmod.sub.Freeze;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Books and signs a player had open when they were frozen: these are filtered first, so they don't come by FreezePacketMixin. */
@Mixin(ServerGamePacketListenerImpl.class)
public abstract class FreezeTextMixin {
    @Shadow
    public ServerPlayer player;

    @Inject(method = {"signBook", "updateBookContents", "updateSignText"}, at = @At("HEAD"), cancellable = true)
    private void solsmod$frozen(CallbackInfo ci) {
        if (Freeze.is(this.player)) {
            ci.cancel();
            this.player.inventoryMenu.sendAllDataToRemote();
        }
    }
}
