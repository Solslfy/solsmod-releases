package dev.stone.solsmod.galaxy;

import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.npc.villager.VillagerType;

/** The peoples who live on planets of their own (`Planet.aliens`). Changing their lands or blocks changes the planets of galaxies that already exist. */
enum People {
    SPORRI("Sporri", "mushroom folk", ChatFormatting.DARK_AQUA, "warped_fungus", VillagerType.JUNGLE, 0.8F, "warped",
        new String[] {"packed_mud", "packed_mud", "mud_bricks"}, "dark_prismarine", "shroomlight", "stripped_warped_hyphae", new String[] {"purple_wool", "cyan_wool"}, "moss_block",
        "mushroom_stew", "pumpkin_pie", 0x40F0C0, "golden_apple", 3, new String[] {"Mossa", "Tibb", "Oluru", "Spindle", "Hob", "Puff", "Lumi", "Dapple", "Morel", "Fenn"},
        Land.SPORE_VALE, Land.SPORE_PEAKS, Land.SPORE_WOODS, Land.SPORE_MARSH, Land.SPORE_WOODS, Land.SPORE_MARSH),
    IRIDI("Iridi", "crystal people", ChatFormatting.LIGHT_PURPLE, "amethyst_cluster", VillagerType.SWAMP, 1.12F, "pale_oak",
        new String[] {"polished_diorite", "calcite", "smooth_quartz"}, "purpur_block", "pearlescent_froglight", "purpur_pillar", new String[] {"magenta_wool", "white_wool"}, "calcite",
        "honey_bottle", "cake", 0xD070FF, "amethyst_shard", 24, new String[] {"Asha", "Veyl", "Ixia", "Quarr", "Lys", "Oriel", "Sere", "Tamsin", "Zeph", "Prisma"},
        Land.CRYSTAL_MEADOW, Land.CRYSTAL_PEAKS, Land.CRYSTAL_GROVE, Land.CRYSTAL_FIELDS, Land.CRYSTAL_GROVE, Land.CRYSTAL_FIELDS),
    CINDARI("Cindari", "ember smiths", ChatFormatting.GOLD, "blaze_powder", VillagerType.SAVANNA, 1, "mangrove",
        new String[] {"polished_blackstone_bricks", "polished_blackstone_bricks", "cracked_polished_blackstone_bricks"}, "waxed_cut_copper", "ochre_froglight", "polished_blackstone_bricks",
        new String[] {"red_wool", "orange_wool"}, "red_sand",
        "baked_potato", "cooked_porkchop", 0xFF9030, "netherite_scrap", 2, new String[] {"Korr", "Ashen", "Brasa", "Vulk", "Ember", "Tarn", "Soot", "Magda", "Flint", "Orro"},
        Land.EMBER_PLAIN, Land.EMBER_PEAKS, Land.EMBER_WOODS, Land.EMBER_BADLANDS, Land.EMBER_WOODS, Land.EMBER_BADLANDS);

    /** What the people are called, and in two words what they are. */
    final String title;
    final String kind;
    final ChatFormatting color;
    /** A vanilla item on their heads: everyone sees it, with or without Solsmod. */
    final String hat;
    final ResourceKey<VillagerType> clothes;
    final float scale;
    // what their village is made of (`Village`)
    final String wood;
    final String[] path;
    final String trim;
    final String light;
    final String post;
    final String[] cloth;
    /** What's around their lakes. */
    final String beach;
    final String food;
    /** The gift they like best. */
    final String loves;
    /** The colour of their guards' shots. */
    final int shots;
    /** What's in the chest in their hall next to emeralds, gold and diamonds. */
    final String treasure;
    final int treasures;
    final String[] names;
    private final Land[] lands;

    People(String title, String kind, ChatFormatting color, String hat, ResourceKey<VillagerType> clothes, float scale, String wood, String[] path, String trim, String light, String post,
           String[] cloth, String beach, String food, String loves, int shots, String treasure, int treasures, String[] names, Land... lands) {
        this.title = title;
        this.kind = kind;
        this.color = color;
        this.hat = hat;
        this.clothes = clothes;
        this.scale = scale;
        this.wood = wood;
        this.path = path;
        this.trim = trim;
        this.light = light;
        this.post = post;
        this.cloth = cloth;
        this.beach = beach;
        this.food = food;
        this.loves = loves;
        this.shots = shots;
        this.treasure = treasure;
        this.treasures = treasures;
        this.names = names;
        this.lands = lands;
    }

    /** Six, like every planet has: where the village is, the mountains, and four around it. */
    List<Land> lands(long seed) {
        Land a = this.lands[2];
        Land b = this.lands[3];
        return RandomSource.create(seed ^ 0x1A4D5L).nextBoolean() ? List.of(this.lands[0], this.lands[1], a, b, a, b) : List.of(this.lands[0], this.lands[1], b, a, b, a);
    }

    /** What they sit on. */
    String stairs() {
        return this == IRIDI ? "purpur" : this == SPORRI ? "warped" : "polished_blackstone";
    }

    static People byName(String name) {
        for (People p : values()) {
            if (p.name().equalsIgnoreCase(name)) {
                return p;
            }
        }
        return null;
    }
}
