package dev.stone.solsmod.mixin;

import java.util.Map;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin({LivingEntity.class})
public interface LivingEquipmentAccessor {
    @Accessor("lastEquipmentItems")
    Map<EquipmentSlot, ItemStack> solsmod$lastEquipment();
}
