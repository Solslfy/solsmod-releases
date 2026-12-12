package dev.stone.solsmod.mixin;

import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin({Player.class})
public class AttributeSwapMixin {
    @Inject(
        method = {"attack"},
        at = {@At("HEAD")}
    )
    private void solsmod$attributeSwap(Entity target, CallbackInfo ci) {
        if ((Object)this instanceof ServerPlayer sp && target.isAttackable()) {
            ItemStack now = sp.getMainHandItem();
            ItemStack applied = ((LivingEquipmentAccessor)sp).solsmod$lastEquipment().getOrDefault(EquipmentSlot.MAINHAND, ItemStack.EMPTY);
            if (!ItemStack.isSameItemSameComponents(now, applied)) {
                Component stats = (Component)(applied.isEmpty() ? Component.literal("your fist") : applied.getHoverName());
                Component enchants = (Component)(now.isEmpty() ? Component.literal("your fist") : now.getHoverName());
                sp.sendOverlayMessage(
                    Component.literal("Attribute swap! ")
                        .withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD)
                        .append(Component.literal("stats from ").withStyle(ChatFormatting.GRAY))
                        .append(stats.copy().withStyle(ChatFormatting.AQUA))
                        .append(Component.literal(", enchants from ").withStyle(ChatFormatting.GRAY))
                        .append(enchants.copy().withStyle(ChatFormatting.LIGHT_PURPLE))
                );
                sp.level().playSound(null, sp.getX(), sp.getY(), sp.getZ(), SoundEvents.EXPERIENCE_ORB_PICKUP, SoundSource.PLAYERS, 0.4F, 1.8F);
            }
        }
    }
}
