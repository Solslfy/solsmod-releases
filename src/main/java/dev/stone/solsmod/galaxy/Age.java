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
    NUCLEAR("Nuclear Age", Items.DYE.pick(net.minecraft.world.item.DyeColor.LIME), "Uranium, reactors, the first power armor and a nuclear missile",
        new Cost("iron_ingot", 56), new Cost("copper_ingot", 40), new Cost("redstone", 32), new Cost("gold_ingot", 8), new Cost("diamond", 2)),
    SPACE("Space Age", Items.FIREWORK_ROCKET, "A rocket, your own space station, and ships to other planets",
        new Cost("iron_ingot", 64), new Cost("copper_ingot", 48), new Cost("redstone", 48), new Cost("gold_ingot", 16), new Cost("diamond", 3)),
    GALACTIC("Galactic Age", Items.NETHER_STAR, "Faster ships, plasma guns, invasions, Vanguard armor and the Planet Cracker",
        new Cost("iron_ingot", 96), new Cost("redstone", 64), new Cost("gold_ingot", 32), new Cost("lapis_lazuli", 16), new Cost("diamond", 8)),
    QUANTUM("Quantum Age", Items.AMETHYST_SHARD, "Warp Drives, the Railgun, and a drill that empties a planet",
        new Cost("iron_ingot", 128), new Cost("redstone", 96), new Cost("gold_ingot", 48), new Cost("quartz", 48), new Cost("diamond", 12)),
    STELLAR("Stellar Age", Items.BEACON, "Battlecruisers, and a generator that shields your planet for good",
        new Cost("iron_ingot", 192), new Cost("copper_ingot", 128), new Cost("gold_ingot", 64), new Cost("quartz", 96), new Cost("emerald", 8), new Cost("diamond", 16)),
    INFINITY("Infinity Age", Items.HEART_OF_THE_SEA, "Titan Power Armor, and a forge that makes ore out of nothing",
        new Cost("iron_ingot", 256), new Cost("gold_ingot", 96), new Cost("quartz", 128), new Cost("diamond", 24), new Cost("netherite_scrap", 12)),
    EMPIRE("Empire Age", Items.GOLDEN_HELMET, "Rule other worlds: soldiers of your own, vassals and a Citadel",
        new Cost("iron_ingot", 256), new Cost("gold_ingot", 96), new Cost("diamond", 24), new Cost("emerald", 16), new Cost("netherite_scrap", 8));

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

    /** The ages there were while they were saved by their number (up to 1.100.3), in that order. Never change it. */
    private static final List<Age> NUMBERED = List.of(BASIC, INDUSTRIAL, MILITARY, SPACE, GALACTIC, QUANTUM, STELLAR, INFINITY);

    /** The number an older Solsmod knows this age by (for a new one: the last age before it that had one). */
    int number() {
        Age a = this;
        while (!NUMBERED.contains(a)) {
            a = of(a.ordinal() - 1);
        }
        return NUMBERED.indexOf(a);
    }

    /** What was saved: the name since ages can come in between others, else its number from before. */
    static Age saved(String name, int number) {
        for (Age a : values()) {
            if (a.name().equals(name)) {
                return a;
            }
        }
        return NUMBERED.get(Math.clamp(number, 0, NUMBERED.size() - 1));
    }

    /** What the workshop builds in this age. */
    List<Gear> gear() {
        return java.util.Arrays.stream(Gear.values()).filter(g -> g.age == this).toList();
    }
}
