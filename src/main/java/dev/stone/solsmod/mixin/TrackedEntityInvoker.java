package dev.stone.solsmod.mixin;

import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(targets = "net.minecraft.server.level.ChunkMap$TrackedEntity")
public interface TrackedEntityInvoker {
    @Invoker("removePlayer")
    void solsmod$removePlayer(ServerPlayer player);

    @Invoker("updatePlayer")
    void solsmod$updatePlayer(ServerPlayer player);
}
