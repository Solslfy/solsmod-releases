package dev.stone.solsmod.mixin;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Saves one player's file right away, instead of at the next autosave. */
@Mixin(PlayerList.class)
public interface PlayerListInvoker {
    @Invoker("save")
    void solsmod$save(ServerPlayer player);
}
