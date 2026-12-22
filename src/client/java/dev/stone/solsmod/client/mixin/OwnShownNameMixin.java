package dev.stone.solsmod.client.mixin;

import com.mojang.authlib.GameProfile;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Your own player has the name the server lists you under, so when you're disguised your game sees the disguise name
 * (and its rank tag, which goes by that name) like everyone else does: above your own head, and in anything that reads
 * it from your player, like a Flashback recording. Normally that's just your own name.
 */
@Mixin(Player.class)
public abstract class OwnShownNameMixin {
    @Inject(method = "getGameProfile", at = @At("RETURN"), cancellable = true)
    private void solsmod$shownProfile(CallbackInfoReturnable<GameProfile> cir) {
        GameProfile shown = this.solsmod$listed();
        if (shown != null) {
            cir.setReturnValue(shown);
        }
    }

    @Inject(method = "getName", at = @At("RETURN"), cancellable = true)
    private void solsmod$shownName(CallbackInfoReturnable<Component> cir) {
        GameProfile shown = this.solsmod$listed();
        if (shown != null) {
            cir.setReturnValue(Component.literal(shown.name()));
        }
    }

    @Inject(method = "getPlainTextName", at = @At("RETURN"), cancellable = true)
    private void solsmod$shownPlainName(CallbackInfoReturnable<String> cir) {
        GameProfile shown = this.solsmod$listed();
        if (shown != null) {
            cir.setReturnValue(shown.name());
        }
    }

    /** The profile the server lists you under, or null when this isn't your own player or you're not listed (yet). */
    @Unique
    private GameProfile solsmod$listed() {
        // no connection yet while the player is still being made
        if (!((Object) this instanceof LocalPlayer me) || me.connection == null) {
            return null;
        }
        PlayerInfo info = me.connection.getPlayerInfo(me.getUUID());
        return info == null ? null : info.getProfile();
    }
}
