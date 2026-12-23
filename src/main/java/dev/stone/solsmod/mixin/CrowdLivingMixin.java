package dev.stone.solsmod.mixin;

import dev.stone.solsmod.pearl.NpcCrowd;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Damage, gear, effects and a changed look get a resting NPC up, see NpcCrowd. */
@Mixin(LivingEntity.class)
public abstract class CrowdLivingMixin {
    @Inject(method = "hurtServer", at = @At("HEAD"))
    private void solsmod$hit(ServerLevel level, DamageSource source, float damage, CallbackInfoReturnable<Boolean> cir) {
        if (this instanceof NpcCrowd.Member npc) {
            npc.solsmod$happened();
        }
    }

    @Inject(method = "setItemSlot", at = @At("HEAD"))
    private void solsmod$gear(EquipmentSlot slot, ItemStack stack, CallbackInfo ci) {
        if (this instanceof NpcCrowd.Member npc) {
            npc.solsmod$happened();
        }
    }

    @Inject(method = "onEffectAdded", at = @At("HEAD"))
    private void solsmod$effect(MobEffectInstance effect, Entity source, CallbackInfo ci) {
        if (this instanceof NpcCrowd.Member npc) {
            npc.solsmod$happened();
        }
    }

    @Inject(method = "onSyncedDataUpdated(Lnet/minecraft/network/syncher/EntityDataAccessor;)V", at = @At("HEAD"))
    private void solsmod$look(EntityDataAccessor<?> data, CallbackInfo ci) {
        if (this instanceof NpcCrowd.Member npc) {
            npc.solsmod$happened();
        }
    }
}
