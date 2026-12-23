package dev.stone.solsmod.mixin;

import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(LivingEntity.class)
public interface EquipmentUpdateInvoker {
    /** Applies what new gear does (armor, attack damage) and shows it to the players around, as its first tick would. */
    @Invoker("detectEquipmentUpdates")
    void solsmod$detectEquipmentUpdates();
}
