package dev.stone.solsmod.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.stone.solsmod.pearl.NpcCrowd;
import net.minecraft.server.level.ServerChunkCache;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Mob spawning counts the mobs there are each tick: with a crowd of NPCs it's only shown the mobs. */
@Mixin(ServerChunkCache.class)
public abstract class CrowdSpawnMixin {
    @WrapOperation(
        method = "tickChunks(Lnet/minecraft/util/profiling/ProfilerFiller;J)V",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/server/level/ServerLevel;getAllEntities()Ljava/lang/Iterable;")
    )
    private Iterable<Entity> solsmod$onlyMobs(ServerLevel level, Operation<Iterable<Entity>> original) {
        return NpcCrowd.on() ? NpcCrowd.mobs(level) : original.call(level);
    }
}
