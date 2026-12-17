package dev.stone.solsmod.mixin;

import dev.stone.solsmod.sub.SubSettings;
import net.minecraft.network.PacketListener;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** While the game handles something a player sent (clicks, item use, commands), use the settings of the sub server they're in. */
@Mixin(targets = "net.minecraft.network.PacketProcessor$ListenerAndPacket")
public class SubSettingsPacketMixin {
    @Shadow
    @Final
    private PacketListener listener;

    @Unique
    private String solsmod$before;

    @Inject(method = "handle", at = @At("HEAD"))
    private void solsmod$enter(CallbackInfo ci) {
        if (this.listener instanceof ServerGamePacketListenerImpl game) {
            this.solsmod$before = SubSettings.enter(game.player.level());
        }
    }

    @Inject(method = "handle", at = @At("RETURN"))
    private void solsmod$leave(CallbackInfo ci) {
        if (this.listener instanceof ServerGamePacketListenerImpl) {
            SubSettings.restore(this.solsmod$before);
        }
    }
}
