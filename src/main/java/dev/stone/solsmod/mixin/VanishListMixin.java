package dev.stone.solsmod.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.stone.solsmod.sub.Vanish;
import java.util.List;
import net.minecraft.server.commands.ListPlayersCommand;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** /list leaves vanished players out, for the console too: a bot may post it. /vanish list says who's vanished. */
@Mixin(ListPlayersCommand.class)
public abstract class VanishListMixin {
    @WrapOperation(method = "format", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/players/PlayerList;getPlayers()Ljava/util/List;"))
    private static List<ServerPlayer> solsmod$seen(PlayerList list, Operation<List<ServerPlayer>> original) {
        return Vanish.seen(original.call(list));
    }
}
