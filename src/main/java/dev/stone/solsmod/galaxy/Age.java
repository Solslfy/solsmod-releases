package dev.stone.solsmod.galaxy;

import java.util.List;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;

/** How far a civilization has come. Each age costs materials and unlocks its things in the workshop. */
enum Age {
    BASIC("Basic Age", Items.STONE_PICKAXE, "Dig, farm and smelt like in normal Minecraft"),
    INDUSTRIAL("Industrial Age", Items.BLAST_FURNACE, "Machines that dig and refine for you, and a buggy",
        new Cost("cobblestone", 64), new Cost("coal", 16), new Cost("iron_ingot", 16)),
    MILITARY("Military Age", Items.NETHERITE_HELMET, "Guns, explosives, combat armor, turrets and a tank",
        new Cost("iron_ingot", 40), new Cost("copper_ingot", 32), new Cost("redstone", 24)),
    SPACE("Space Age", Items.FIREWORK_ROCKET, "Spaceships: leave your planet and land on others",
        new Cost("iron_ingot", 64), new Cost("copper_ingot", 48), new Cost("redstone", 48), new Cost("gold_ingot", 16), new Cost("diamond", 3)),
    GALACTIC("Galactic Age", Items.NETHER_STAR, "Plasma guns, orbital fire, planet invasions and the Planet Cracker",
        new Cost("iron_ingot", 96), new Cost("redstone", 64), new Cost("gold_ingot", 32), new Cost("lapis_lazuli", 16), new Cost("diamond", 8)),
    QUANTUM("Quantum Age", Items.AMETHYST_SHARD, "The Railgun, and a drill that empties a planet in no time",
        new Cost("iron_ingot", 128), new Cost("redstone", 96), new Cost("gold_ingot", 48), new Cost("quartz", 48), new Cost("diamond", 12)),
    STELLAR("Stellar Age", Items.BEACON, "Battlecruisers, and a generator that shields your planet for good",
        new Cost("iron_ingot", 192), new Cost("copper_ingot", 128), new Cost("gold_ingot", 64), new Cost("quartz", 96), new Cost("emerald", 8), new Cost("diamond", 16)),
    INFINITY("Infinity Age", Items.HEART_OF_THE_SEA, "Power Armor, and a forge that makes ore out of nothing",
        new Cost("iron_ingot", 256), new Cost("gold_ingot", 96), new Cost("quartz", 128), new Cost("diamond", 24), new Cost("netherite_scrap", 12));

    final String title;
    final Item icon;
    final String about;
    final List<Cost> cost;

    Age(String title, Item icon, String about, Cost... cost) {
        this.title = title;
        this.icon = icon;
        this.about = about;
        this.cost = List.of(cost);
    }

    Age next() {
        return this.ordinal() + 1 < values().length ? values()[this.ordinal() + 1] : null;
    }

    static Age of(int number) {
        return values()[Math.clamp(number, 0, values().length - 1)];
    }
}
