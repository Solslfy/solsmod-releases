package dev.stone.solsmod.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.stone.solsmod.pearl.NpcCrowd;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/** With a crowd of NPCs, players are only sent the nearest ones, see NpcCrowd. */
@Mixin(targets = "net.minecraft.server.level.ChunkMap$TrackedEntity")
public abstract class CrowdViewMixin {
    @Shadow
    @Final
    private Entity entity;

    @WrapOperation(method = "updatePlayer", at = @At(value = "INVOKE", target = "Ljava/lang/Math;min(II)I"))
    private int solsmod$nearestNpcs(int range, int view, Operation<Integer> original, ServerPlayer player) {
        return NpcCrowd.viewRange(this.entity, player, original.call(range, view));
    }
}
