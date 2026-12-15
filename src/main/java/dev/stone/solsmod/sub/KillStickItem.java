package dev.stone.solsmod.sub;

import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;

/**
 * The Kill Stick: its own item (never minecraft:stick, so no stick recipes, tags or fuel), drawn with the vanilla
 * stick picture and carrying a real Curse of Vanishing (it disappears when the holder dies).
 */
public class KillStickItem extends Item {
    public KillStickItem(Properties properties) {
        super(properties);
    }

    /** A kill stick with its curse. */
    public static ItemStack make(Item item, HolderLookup.Provider lookup) {
        ItemStack stack = new ItemStack(item);
        curse(stack, lookup);
        return stack;
    }

    static void curse(ItemStack stack, HolderLookup.Provider lookup) {
        var vanishing = lookup.lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.VANISHING_CURSE);
        if (EnchantmentHelper.getItemEnchantmentLevel(vanishing, stack) <= 0) {
            stack.enchant(vanishing, 1);
        }
    }

    // a stick that got here some other way (old copies, /give) gets its curse the moment it's in an inventory
    @Override
    public void inventoryTick(ItemStack stack, ServerLevel level, Entity owner, EquipmentSlot slot) {
        curse(stack, level.registryAccess());
    }
}
