package dev.stone.solsmod.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.stone.solsmod.sub.Vanish;
import java.util.List;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.ServerInterface;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.rcon.thread.QueryThreadGs4;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;

/** Neither does the query port, when it's on. */
@Mixin(QueryThreadGs4.class)
public abstract class VanishQueryMixin {
    @WrapOperation(method = "*", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/ServerInterface;getPlayerCount()I"))
    private int solsmod$count(ServerInterface server, Operation<Integer> original) {
        return server instanceof MinecraftServer s ? solsmod$seen(s).size() : original.call(server);
    }

    @WrapOperation(method = "*", at = @At(value = "INVOKE", target = "Lnet/minecraft/server/ServerInterface;getPlayerNames()[Ljava/lang/String;"))
    private String[] solsmod$names(ServerInterface server, Operation<String[]> original) {
        return server instanceof MinecraftServer s ? solsmod$seen(s).stream().map(p -> p.getGameProfile().name()).toArray(String[]::new) : original.call(server);
    }

    @Unique
    private static List<ServerPlayer> solsmod$seen(MinecraftServer s) {
        return Vanish.seen(s.getPlayerList().getPlayers());
    }
}
