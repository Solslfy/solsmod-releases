package dev.stone.eventdetector.mixin;

import dev.stone.eventdetector.DetectorEvents;
import dev.stone.eventdetector.DetectorMode;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin({LivingEntity.class})
public abstract class LivingEntityMixin {
    @Unique
    private ItemStack eventdetector$totem;

    @Inject(
        method = {"checkTotemDeathProtection"},
        at = {@At("HEAD")}
    )
    private void eventdetector$findTotem(DamageSource source, CallbackInfoReturnable<Boolean> cir) {
        this.eventdetector$totem = null;
        LivingEntity self = (LivingEntity)(Object)this;
        if (self.level() instanceof ServerLevel) {
            for (InteractionHand hand : InteractionHand.values()) {
                ItemStack stack = self.getItemInHand(hand);
                if (stack.has(DataComponents.DEATH_PROTECTION)) {
                    if (DetectorEvents.isLinked(stack)) {
                        this.eventdetector$totem = stack.copy();
                    }

                    return;
                }
            }
        }
    }

    @Inject(
        method = {"checkTotemDeathProtection"},
        at = {@At("RETURN")}
    )
    private void eventdetector$totemPopped(DamageSource source, CallbackInfoReturnable<Boolean> cir) {
        ItemStack totem = this.eventdetector$totem;
        this.eventdetector$totem = null;
        if (totem != null && cir.getReturnValueZ() && ((LivingEntity)(Object)this).level() instanceof ServerLevel level) {
            DetectorEvents.fire(level.getServer(), totem, DetectorMode.TOTEM, level);
        }
    }
}
