package dev.stone.solsmod.mixin;

import com.mojang.authlib.GameProfile;
import dev.stone.solsmod.sub.Disguise;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/** Players are sent a disguised player's disguise name (with their real skin): above the head and in the tab list. */
@Mixin(targets = "net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket$Entry")
public class DisguiseInfoMixin {
    @Redirect(method = "<init>(Lnet/minecraft/server/level/ServerPlayer;)V",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerPlayer;getGameProfile()Lcom/mojang/authlib/GameProfile;"))
    private static GameProfile solsmod$disguise(ServerPlayer p) {
        return Disguise.shownProfile(p);
    }
}
