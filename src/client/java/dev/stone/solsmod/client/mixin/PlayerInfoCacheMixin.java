package dev.stone.solsmod.client.mixin;

import net.minecraft.client.multiplayer.ClientPacketListener;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** When a player's tab entry is sent again (new skin), drop the old one the player model remembered, yours included. */
@Mixin(ClientPacketListener.class)
public abstract class PlayerInfoCacheMixin {
    @Inject(method = "handlePlayerInfoUpdate", at = @At("TAIL"))
    private void solsmod$forgetOldSkin(ClientboundPlayerInfoUpdatePacket packet, CallbackInfo ci) {
        if (!packet.actions().contains(ClientboundPlayerInfoUpdatePacket.Action.ADD_PLAYER)) {
            return;
        }
        var level = net.minecraft.client.Minecraft.getInstance().level;
        if (level == null) {
            return;
        }
        for (var entry : packet.newEntries()) {
            if (level.getPlayerByUUID(entry.profileId()) instanceof AbstractClientPlayer p) {
                ((ClientPlayerInfoAccessor) p).solsmod$setPlayerInfo(null);
            }
        }
    }
}
