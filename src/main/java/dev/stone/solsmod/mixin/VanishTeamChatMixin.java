package dev.stone.solsmod.mixin;

import dev.stone.solsmod.sub.Vanish;
import java.util.List;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.PlayerChatMessage;
import net.minecraft.server.commands.TeamMsgCommand;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.scores.PlayerTeam;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** /teammsg is chat too, but doesn't ask the chat events. */
@Mixin(TeamMsgCommand.class)
public abstract class VanishTeamChatMixin {
    @Inject(method = "sendMessage", at = @At("HEAD"), cancellable = true)
    private static void solsmod$quiet(CommandSourceStack source, Entity sender, PlayerTeam team, List<ServerPlayer> receivers, PlayerChatMessage message,
        CallbackInfo ci) {
        if (source.getPlayer() != null && !Vanish.mayTalk(source.getPlayer())) {
            ci.cancel();
        }
    }
}
