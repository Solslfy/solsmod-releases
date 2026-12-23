package dev.stone.solsmod.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import com.llamalad7.mixinextras.sugar.Local;
import dev.stone.solsmod.pearl.PearlDrop;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** A drop's pearls are sent to players up to 10 chunks away, not 4: whoever throws from farther off saw none of them. */
@Mixin(ChunkMap.class)
public abstract class PearlDropSeenMixin {
    @WrapOperation(method = "addEntity", at = @At(value = "INVOKE", target = "Lnet/minecraft/world/entity/EntityType;clientTrackingRange()I"))
    private int solsmod$seenFrom(EntityType<?> type, Operation<Integer> original, @Local(argsOnly = true) Entity entity) {
        int chunks = original.call(type);
        return entity.entityTags().contains(PearlDrop.PEARL_TAG) ? Math.max(chunks, 10) : chunks;
    }
}
