package com.zack858.orbitalstrikewemmbu;

import java.util.Map;
import java.util.Map.Entry;
import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

public class OrbitalStrikeRecipes {
    public static void register() {
        OrbitalStrikeWemmbuMod.LOGGER.info("Orbital Strike recipes initialized");
    }

    public static boolean hasNukeMaterials(ServerPlayer player) {
        OrbitalStrikeConfig config = OrbitalStrikeWemmbuMod.getConfig();
        Map<Item, Integer> ingredients = config.getNukeIngredients();

        for (Entry<Item, Integer> entry : ingredients.entrySet()) {
            int required = entry.getValue();
            int count = countItem(player, entry.getKey());
            if (count < required) {
                return false;
            }
        }

        return true;
    }

    public static boolean hasStabMaterials(ServerPlayer player) {
        OrbitalStrikeConfig config = OrbitalStrikeWemmbuMod.getConfig();
        Map<Item, Integer> ingredients = config.getStabIngredients();

        for (Entry<Item, Integer> entry : ingredients.entrySet()) {
            int required = entry.getValue();
            int count = countItem(player, entry.getKey());
            if (count < required) {
                return false;
            }
        }

        return true;
    }

    public static boolean hasWitherStabMaterials(ServerPlayer player) {
        for (Entry<Item, Integer> entry : OrbitalStrikeWemmbuMod.getConfig().getWitherStabIngredients().entrySet()) {
            if (countItem(player, entry.getKey()) < entry.getValue()) {
                return false;
            }
        }

        return true;
    }

    public static void consumeWitherStabMaterials(ServerPlayer player) {
        for (Entry<Item, Integer> entry : OrbitalStrikeWemmbuMod.getConfig().getWitherStabIngredients().entrySet()) {
            removeItems(player, entry.getKey(), entry.getValue());
        }
    }

    public static boolean hasWitherNukeMaterials(ServerPlayer player) {
        for (Entry<Item, Integer> entry : OrbitalStrikeWemmbuMod.getConfig().getWitherNukeIngredients().entrySet()) {
            if (countItem(player, entry.getKey()) < entry.getValue()) {
                return false;
            }
        }

        return true;
    }

    public static void consumeWitherNukeMaterials(ServerPlayer player) {
        for (Entry<Item, Integer> entry : OrbitalStrikeWemmbuMod.getConfig().getWitherNukeIngredients().entrySet()) {
            removeItems(player, entry.getKey(), entry.getValue());
        }
    }

    public static void consumeNukeMaterials(ServerPlayer player) {
        OrbitalStrikeConfig config = OrbitalStrikeWemmbuMod.getConfig();
        Map<Item, Integer> ingredients = config.getNukeIngredients();

        for (Entry<Item, Integer> entry : ingredients.entrySet()) {
            removeItems(player, entry.getKey(), entry.getValue());
        }
    }

    public static void consumeStabMaterials(ServerPlayer player) {
        OrbitalStrikeConfig config = OrbitalStrikeWemmbuMod.getConfig();
        Map<Item, Integer> ingredients = config.getStabIngredients();

        for (Entry<Item, Integer> entry : ingredients.entrySet()) {
            removeItems(player, entry.getKey(), entry.getValue());
        }
    }

    private static int countItem(ServerPlayer player, Item item) {
        int count = 0;

        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            ItemStack stack = player.getInventory().getItem(i);
            if (stack.is(item)) {
                count += stack.getCount();
            }
        }

        return count;
    }

    private static void removeItems(ServerPlayer player, Item item, int amount) {
        int remaining = amount;

        for (int i = 0; i < player.getInventory().getContainerSize() && remaining > 0; i++) {
            ItemStack stack = player.getInventory().getItem(i);
            if (stack.is(item)) {
                int toRemove = Math.min(remaining, stack.getCount());
                stack.shrink(toRemove);
                remaining -= toRemove;
            }
        }
    }

    public static void showRecipes(ServerPlayer player) {
        OrbitalStrikeConfig config = OrbitalStrikeWemmbuMod.getConfig();
        player.sendSystemMessage(Component.literal("=== Orbital Strike Crafting Recipes ===").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD));
        player.sendSystemMessage(Component.literal(""));
        player.sendSystemMessage(Component.literal("Nuke Shot:").withStyle(ChatFormatting.RED, ChatFormatting.BOLD));
        StringBuilder nukeRecipe = new StringBuilder("  ");
        Map<Item, Integer> nukeIngredients = config.getNukeIngredients();
        int nukeCount = 0;

        for (Entry<Item, Integer> entry : nukeIngredients.entrySet()) {
            if (nukeCount > 0) {
                nukeRecipe.append(", ");
            }

            nukeRecipe.append("x").append(entry.getValue()).append(" ").append(formatItemName(entry.getKey()));
            nukeCount++;
        }

        player.sendSystemMessage(Component.literal(nukeRecipe.toString()).withStyle(ChatFormatting.GRAY));
        player.sendSystemMessage(Component.literal("  Command: /craftf nuke").withStyle(ChatFormatting.DARK_GRAY));
        player.sendSystemMessage(Component.literal(""));
        player.sendSystemMessage(Component.literal("Stab Shot:").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD));
        StringBuilder stabRecipe = new StringBuilder("  ");
        Map<Item, Integer> stabIngredients = config.getStabIngredients();
        int stabCount = 0;

        for (Entry<Item, Integer> entry : stabIngredients.entrySet()) {
            if (stabCount > 0) {
                stabRecipe.append(", ");
            }

            stabRecipe.append("x").append(entry.getValue()).append(" ").append(formatItemName(entry.getKey()));
            stabCount++;
        }

        player.sendSystemMessage(Component.literal(stabRecipe.toString()).withStyle(ChatFormatting.GRAY));
        player.sendSystemMessage(Component.literal("  Command: /craftf stab").withStyle(ChatFormatting.DARK_GRAY));
        player.sendSystemMessage(Component.literal(""));
        player.sendSystemMessage(Component.literal("Wither Nuke:").withStyle(ChatFormatting.DARK_PURPLE, ChatFormatting.BOLD));
        StringBuilder witherRecipe = new StringBuilder("  ");
        int witherCount = 0;

        for (Entry<Item, Integer> entry : config.getWitherNukeIngredients().entrySet()) {
            if (witherCount++ > 0) {
                witherRecipe.append(", ");
            }

            witherRecipe.append("x").append(entry.getValue()).append(" ").append(formatItemName(entry.getKey()));
        }

        player.sendSystemMessage(Component.literal(witherRecipe.toString()).withStyle(ChatFormatting.GRAY));
        player.sendSystemMessage(Component.literal("  Command: /craftf withernuke").withStyle(ChatFormatting.DARK_GRAY));
        player.sendSystemMessage(Component.literal(""));
        player.sendSystemMessage(Component.literal("Wither Stab:").withStyle(ChatFormatting.DARK_PURPLE, ChatFormatting.BOLD));
        StringBuilder witherStabRecipe = new StringBuilder("  ");
        int witherStabCount = 0;

        for (Entry<Item, Integer> entry : config.getWitherStabIngredients().entrySet()) {
            if (witherStabCount++ > 0) {
                witherStabRecipe.append(", ");
            }

            witherStabRecipe.append("x").append(entry.getValue()).append(" ").append(formatItemName(entry.getKey()));
        }

        player.sendSystemMessage(Component.literal(witherStabRecipe.toString()).withStyle(ChatFormatting.GRAY));
        player.sendSystemMessage(Component.literal("  Command: /craftf witherstab").withStyle(ChatFormatting.DARK_GRAY));
    }

    private static String formatItemName(Item item) {
        String itemId = BuiltInRegistries.ITEM.getKey(item).getPath();
        String name = itemId.replace("_", " ");
        String[] words = name.split(" ");
        StringBuilder formatted = new StringBuilder();

        for (String word : words) {
            if (formatted.length() > 0) {
                formatted.append(" ");
            }

            if (word.length() > 0) {
                formatted.append(Character.toUpperCase(word.charAt(0)));
                if (word.length() > 1) {
                    formatted.append(word.substring(1).toLowerCase());
                }
            }
        }

        return formatted.toString();
    }
}
