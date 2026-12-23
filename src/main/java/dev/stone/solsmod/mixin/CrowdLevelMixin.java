package dev.stone.solsmod.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.stone.solsmod.pearl.NpcCrowd;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.entity.EntityTickList;
import net.minecraft.world.level.entity.PersistentEntitySectionManager;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Skips a crowd's resting NPCs, wakes the ones a changed block is about, and saves a crowd bit by bit, see NpcCrowd. */
@Mixin(ServerLevel.class)
public abstract class CrowdLevelMixin implements NpcCrowd.World {
    @Shadow
    @Final
    private EntityTickList entityTickList;

    @Override
    public EntityTickList solsmod$ticking() {
        return this.entityTickList;
    }

    @Inject(method = "tickNonPassenger", at = @At("HEAD"), cancellable = true)
    private void solsmod$crowdRests(Entity entity, CallbackInfo ci) {
        if (NpcCrowd.rests((ServerLevel) (Object) this, entity)) {
            ci.cancel();
        }
    }

    @Inject(method = "sendBlockUpdated", at = @At("HEAD"))
    private void solsmod$crowdWakes(BlockPos pos, BlockState old, BlockState current, int flags, CallbackInfo ci) {
        NpcCrowd.blockChanged((ServerLevel) (Object) this, pos, old, current);
    }

    @WrapOperation(
        method = "save",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/world/level/entity/PersistentEntitySectionManager;autoSave()V")
    )
    private void solsmod$saveCrowdSlowly(PersistentEntitySectionManager<Entity> entities, Operation<Void> original) {
        if (!NpcCrowd.saveSlowly((ServerLevel) (Object) this, (NpcCrowd.Saver) entities)) {
            original.call(entities);
        }
    }
}
