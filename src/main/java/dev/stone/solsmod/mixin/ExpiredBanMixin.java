package dev.stone.solsmod.mixin;

import java.net.SocketAddress;
import net.minecraft.network.chat.Component;
import net.minecraft.server.players.NameAndId;
import net.minecraft.server.players.PlayerList;
import net.minecraft.server.players.UserBanList;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * The first join after a timed ban (or death ban) ran out failed with an "Internal server error": the game still counted
 * them as banned, and then found no ban to tell them about. Looking the ban up first clears one that ran out.
 */
@Mixin(PlayerList.class)
public abstract class ExpiredBanMixin {
    @Shadow
    @Final
    private UserBanList bans;

    @Inject(method = "canPlayerLogin", at = @At("HEAD"))
    private void solsmod$ranOut(SocketAddress address, NameAndId who, CallbackInfoReturnable<Component> cir) {
        this.bans.get(who);
    }
}
