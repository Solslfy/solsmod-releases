package dev.stone.solsmod.client.mixin;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.PlayerInfo;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.scores.PlayerTeam;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Your own name tag uses the name the server lists you under, so when you're disguised you see the disguise name above
 * your own head too (others already do). Normally that's just your own name.
 */
@Mixin(EntityRenderer.class)
public class OwnDisguiseNameMixin {
    @Inject(method = "getNameTag", at = @At("RETURN"), cancellable = true)
    private void solsmod$ownDisguise(Entity entity, CallbackInfoReturnable<Component> cir) {
        Minecraft mc = Minecraft.getInstance();
        if (entity != mc.player || mc.getConnection() == null) {
            return;
        }
        PlayerInfo info = mc.getConnection().getPlayerInfo(entity.getUUID());
        if (info == null) {
            return;
        }
        String listed = info.getProfile().name();
        if (listed == null || listed.equals(mc.player.getGameProfile().name())) {
            return;
        }
        PlayerTeam team = mc.level == null ? null : mc.level.getScoreboard().getPlayersTeam(listed);
        cir.setReturnValue(PlayerTeam.formatNameForTeam(team, Component.literal(listed)));
    }
}
