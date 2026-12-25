package dev.stone.solsmod.mixin;

import dev.stone.solsmod.pearl.NpcBrain;
import net.minecraft.world.Difficulty;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.Mannequin;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** On Peaceful the game makes every hit by a mob do nothing to players. NPCs that hunt players (npc-behavior chungie) hit there too. */
@Mixin(DamageSource.class)
public abstract class NpcPeacefulDamageMixin {
    @Shadow
    public abstract Entity getEntity();

    @Inject(method = "scalesWithDifficulty", at = @At("HEAD"), cancellable = true)
    private void solsmod$npcsHitOnPeaceful(CallbackInfoReturnable<Boolean> cir) {
        if (this.getEntity() instanceof Mannequin npc && !npc.level().isClientSide() && NpcBrain.huntingHit() && npc.level().getDifficulty() == Difficulty.PEACEFUL) {
            cir.setReturnValue(false);
        }
    }
}
