package dev.stone.solsmod.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.stone.solsmod.pearl.NpcBrain;
import dev.stone.solsmod.pearl.NpcCrowd;
import java.util.List;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.Mannequin;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Whatever pushes, moves, lights or rides a resting NPC gets it up, see NpcCrowd. */
@Mixin(Entity.class)
public abstract class CrowdEventMixin {
    @Inject(method = "setDeltaMovement(Lnet/minecraft/world/phys/Vec3;)V", at = @At("HEAD"))
    private void solsmod$pushed(Vec3 speed, CallbackInfo ci) {
        if (this instanceof NpcCrowd.Member npc && npc.solsmod$resting()) { // one that ticks sets it all the time
            npc.solsmod$happened();
        }
    }

    /** One that just landed in a crowd stands on blocks: looking for boats under it means going through everyone around. */
    @WrapOperation(
        method = "collide",
        at = @At(
            value = "INVOKE",
            target = "Lnet/minecraft/world/level/Level;getEntityCollisions(Lnet/minecraft/world/entity/Entity;Lnet/minecraft/world/phys/AABB;)Ljava/util/List;"
        )
    )
    private List<VoxelShape> solsmod$landed(Level level, Entity self, AABB area, Operation<List<VoxelShape>> original) {
        return self instanceof NpcCrowd.Member npc && NpcCrowd.on() && npc.solsmod$isNpc() && self.tickCount <= 1 ? List.of() : original.call(level, self, area);
    }

    @Inject(method = "setPosRaw", at = @At("HEAD"))
    private void solsmod$moved(double x, double y, double z, CallbackInfo ci) {
        Entity self = (Entity) (Object) this;
        if (this instanceof NpcCrowd.Member npc && (self.getX() != x || self.getY() != y || self.getZ() != z)) {
            npc.solsmod$happened();
        }
    }

    @Inject(method = "setRemainingFireTicks", at = @At("HEAD"))
    private void solsmod$lit(int ticks, CallbackInfo ci) {
        if (this instanceof NpcCrowd.Member npc && npc.solsmod$resting()) {
            npc.solsmod$happened();
        }
    }

    @Inject(method = "addPassenger", at = @At("HEAD"))
    private void solsmod$ridden(Entity passenger, CallbackInfo ci) {
        if (this instanceof NpcCrowd.Member npc) {
            npc.solsmod$happened();
        }
        if (passenger instanceof NpcCrowd.Member npc) {
            npc.solsmod$happened();
        }
    }

    /** /tp (and /npc-tp) move an NPC for good: it stays there, instead of walking back to where it lived. */
    @Inject(method = "teleportTo(Lnet/minecraft/server/level/ServerLevel;DDDLjava/util/Set;FFZ)Z", at = @At("RETURN"))
    private void solsmod$teleported(CallbackInfoReturnable<Boolean> cir) {
        if (cir.getReturnValueZ() && (Object) this instanceof Mannequin npc && ((NpcCrowd.Member) npc).solsmod$isNpc()) {
            NpcBrain.teleported(npc);
        }
    }
}
