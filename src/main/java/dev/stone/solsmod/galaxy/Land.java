package dev.stone.solsmod.galaxy;

import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;

/**
 * A kind of land on a planet. Every planet has the one of its type in the middle, mountains and four others around it
 * (`PlanetType.lands`). Changing one changes the planets of galaxies that already exist.
 */
enum Land {
    PLAINS("plains", Biomes.PLAINS, "grass_block", "grass_block", "dirt", 0, 2, 3, 30, Cave.BARE,
        kinds(Growth.OAK, Growth.BIG_OAK, Growth.BUSH), "short_grass", "short_grass", "short_grass", "tall_grass", "dandelion", "poppy", "oxeye_daisy", "cornflower"),
    MEADOW("meadow", Biomes.MEADOW, "grass_block", "grass_block", "dirt", 3, 4, 2, 45, Cave.BARE,
        kinds(Growth.BIG_OAK, Growth.BIRCH, Growth.AZALEA), "short_grass", "short_grass", "wildflowers", "wildflowers", "azure_bluet", "allium", "cornflower", "dandelion", "tall_grass"),
    FLOWERS("flower fields", Biomes.FLOWER_FOREST, "grass_block", "grass_block", "dirt", 1, 3, 4, 55, Cave.LUSH,
        kinds(Growth.OAK, Growth.BIRCH, Growth.AZALEA), "short_grass", "red_tulip", "orange_tulip", "pink_tulip", "white_tulip", "allium", "lily_of_the_valley", "rose_bush", "lilac", "peony", "sunflower"),
    WOODS("woods", Biomes.FOREST, "grass_block", "podzol", "dirt", 1, 3, 15, 24, Cave.BARE,
        kinds(Growth.OAK, Growth.BIRCH, Growth.BIRCH, Growth.BIG_OAK, Growth.LOG), "short_grass", "short_grass", "leaf_litter", "bush", "lily_of_the_valley", "poppy"),
    BIRCHES("birch grove", Biomes.BIRCH_FOREST, "grass_block", "grass_block", "dirt", 2, 3, 14, 26, Cave.BARE,
        kinds(Growth.BIRCH, Growth.TALL_BIRCH, Growth.TALL_BIRCH), "short_grass", "wildflowers", "leaf_litter", "lily_of_the_valley", "bush"),
    DARK_WOODS("dark woods", Biomes.DARK_FOREST, "grass_block", "podzol", "dirt", 0, 3, 15, 22, Cave.SHROOMS,
        kinds(Growth.DARK_OAK, Growth.DARK_OAK, Growth.DARK_OAK, Growth.OAK, Growth.RED_SHROOM, Growth.BROWN_SHROOM, Growth.LOG), "short_grass", "leaf_litter", "leaf_litter", "fern", "rose_bush"),
    PINES("pine forest", Biomes.TAIGA, "podzol", "grass_block", "dirt", 2, 4, 14, 26, Cave.BARE,
        kinds(Growth.SPRUCE, Growth.SPRUCE, Growth.TALL_SPRUCE, Growth.LOG), "fern", "fern", "large_fern", "short_grass", "sweet_berry_bush"),
    GIANT_PINES("giant pines", Biomes.OLD_GROWTH_PINE_TAIGA, "podzol", "coarse_dirt", "dirt", 3, 4, 10, 30, Cave.LUSH,
        kinds(Growth.GIANT_SPRUCE, Growth.GIANT_SPRUCE, Growth.SPRUCE, Growth.MOSSY_BOULDER), "fern", "large_fern", "brown_mushroom", "red_mushroom", "sweet_berry_bush"),
    SNOW("snowfields", Biomes.SNOWY_PLAINS, "grass_block", "snow_block", "dirt", 1, 3, 4, 0, Cave.FROZEN, kinds(Growth.SPRUCE, Growth.SPRUCE, Growth.BOULDER)),
    SNOWY_PINES("snowy forest", Biomes.SNOWY_TAIGA, "grass_block", "podzol", "dirt", 3, 4, 14, 0, Cave.FROZEN, kinds(Growth.SPRUCE, Growth.TALL_SPRUCE)),
    ICE_SPIKES("ice spikes", Biomes.ICE_SPIKES, "snow_block", "packed_ice", "snow_block", 0, 3, 7, 0, Cave.FROZEN, kinds(Growth.ICE_SPIKE)),
    PEAKS("mountains", Biomes.WINDSWEPT_HILLS, "grass_block", "gravel", "stone", 6, 24, 4, 10, Cave.DRIPSTONE,
        kinds(Growth.SPRUCE, Growth.SPRUCE, Growth.OAK, Growth.BOULDER), "short_grass", "fern", "bush"),
    CRAGS("rocky mountains", Biomes.WINDSWEPT_SAVANNA, "coarse_dirt", "granite", "granite", 6, 22, 3, 14, Cave.DRIPSTONE,
        kinds(Growth.ACACIA, Growth.BUSH, Growth.BOULDER), "short_dry_grass", "short_dry_grass", "tall_dry_grass"),
    DUNES("dunes", Biomes.DESERT, "sand", "sand", "sandstone", 1, 6, 8, 4, Cave.DRIPSTONE,
        kinds(Growth.CACTUS, Growth.CACTUS, Growth.ACACIA), "dead_bush", "short_dry_grass", "tall_dry_grass"),
    OASIS("oasis", Biomes.SPARSE_JUNGLE, "grass_block", "sand", "dirt", -1, 1, 10, 40, Cave.LUSH,
        kinds(Growth.PALM, Growth.PALM, Growth.BUSH), "short_grass", "tall_grass", "fern", "bush", "blue_orchid"),
    MESA("badlands", Biomes.BADLANDS, "red_sand", "terracotta", "terracotta", 3, 14, 4, 5, Cave.DRIPSTONE,
        kinds(Growth.CACTUS, Growth.CACTUS, Growth.HOODOO), "dead_bush", "short_dry_grass"),
    SAVANNA("savanna", Biomes.SAVANNA, "grass_block", "coarse_dirt", "dirt", 1, 2, 5, 42, Cave.BARE,
        kinds(Growth.ACACIA, Growth.ACACIA, Growth.BUSH), "short_grass", "short_grass", "tall_grass"),
    JUNGLE("jungle", Biomes.JUNGLE, "grass_block", "moss_block", "dirt", 2, 5, 18, 38, Cave.LUSH,
        kinds(Growth.JUNGLE, Growth.JUNGLE, Growth.TALL_JUNGLE, Growth.BUSH), "fern", "large_fern", "short_grass", "short_grass", "tall_grass", "melon"),
    BAMBOO("bamboo thicket", Biomes.BAMBOO_JUNGLE, "podzol", "grass_block", "dirt", 2, 4, 60, 24, Cave.LUSH,
        kinds(Growth.BAMBOO, Growth.BAMBOO, Growth.BAMBOO, Growth.BAMBOO, Growth.BAMBOO, Growth.BAMBOO, Growth.BUSH), "fern", "short_grass"),
    SWAMP("swamp", Biomes.SWAMP, "grass_block", "mud", "dirt", -4, 1, 7, 32, Cave.LUSH,
        kinds(Growth.SWAMP_OAK, Growth.SWAMP_OAK, Growth.SWAMP_OAK, Growth.BROWN_SHROOM), "short_grass", "short_grass", "firefly_bush", "blue_orchid", "tall_grass"),
    CHERRIES("cherry grove", Biomes.CHERRY_GROVE, "grass_block", "grass_block", "dirt", 3, 3, 7, 40, Cave.BARE,
        kinds(Growth.CHERRY), "pink_petals", "pink_petals", "short_grass"),
    SHROOMS("mushroom land", Biomes.MUSHROOM_FIELDS, "mycelium", "mycelium", "dirt", 1, 4, 7, 10, Cave.SHROOMS,
        kinds(Growth.RED_SHROOM, Growth.BROWN_SHROOM), "red_mushroom", "brown_mushroom"),

    // the lands of the aliens' planets (People), each in its own colours (data/solsmod/worldgen/biome)
    SPORE_VALE("glowcap vale", alien("spore_world"), "grass_block", "warped_nylium", "dirt", 0, 3, 7, 46, Cave.SHROOMS,
        kinds(Growth.GLOWCAP, Growth.SMALL_GLOWCAP, Growth.SMALL_GLOWCAP, Growth.SPORE_TREE), "short_grass", "short_grass", "warped_roots", "nether_sprouts", "warped_fungus", "fern"),
    SPORE_PEAKS("fungal mountains", alien("spore_world"), "warped_nylium", "mycelium", "stone", 6, 22, 5, 20, Cave.SHROOMS,
        kinds(Growth.SMALL_GLOWCAP, Growth.SPORE_TREE), "warped_roots", "nether_sprouts", "warped_fungus"),
    SPORE_WOODS("glowcap woods", alien("spore_world"), "warped_nylium", "moss_block", "dirt", 1, 4, 15, 40, Cave.LUSH,
        kinds(Growth.GLOWCAP, Growth.GLOWCAP, Growth.SMALL_GLOWCAP, Growth.SPORE_TREE), "warped_roots", "warped_roots", "nether_sprouts", "warped_fungus", "fern"),
    SPORE_MARSH("spore marsh", alien("spore_world"), "grass_block", "mud", "dirt", -3, 1, 6, 50, Cave.LUSH,
        kinds(Growth.SPORE_TREE, Growth.SMALL_GLOWCAP, Growth.BROWN_SHROOM), "short_grass", "tall_grass", "firefly_bush", "warped_roots", "fern"),
    CRYSTAL_MEADOW("crystal meadows", alien("crystal_world"), "grass_block", "grass_block", "dirt", 0, 3, 5, 48, Cave.CRYSTAL,
        kinds(Growth.PRISM_TREE, Growth.PRISM_TREE, Growth.CRYSTAL), "short_grass", "short_grass", "allium", "pink_petals", "tall_grass", "azure_bluet"),
    CRYSTAL_PEAKS("crystal mountains", alien("crystal_world"), "calcite", "grass_block", "calcite", 6, 26, 6, 8, Cave.CRYSTAL,
        kinds(Growth.CRYSTAL, Growth.CRYSTAL, Growth.PRISM_TREE), "short_grass", "allium"),
    CRYSTAL_GROVE("prism grove", alien("crystal_world"), "grass_block", "moss_block", "dirt", 2, 4, 13, 44, Cave.CRYSTAL,
        kinds(Growth.PRISM_TREE, Growth.PRISM_TREE, Growth.CHERRY, Growth.CRYSTAL), "short_grass", "pink_petals", "pink_petals", "lilac", "allium"),
    CRYSTAL_FIELDS("crystal fields", alien("crystal_world"), "calcite", "smooth_basalt", "calcite", -1, 3, 11, 0, Cave.CRYSTAL,
        kinds(Growth.CRYSTAL)),
    EMBER_PLAIN("ember plains", alien("ember_world"), "grass_block", "coarse_dirt", "terracotta", 0, 3, 6, 36, Cave.EMBER,
        kinds(Growth.EMBER_TREE, Growth.EMBER_TREE, Growth.BASALT), "short_grass", "short_grass", "short_dry_grass", "tall_dry_grass", "torchflower"),
    EMBER_PEAKS("cinder mountains", alien("ember_world"), "blackstone", "red_sand", "blackstone", 6, 24, 4, 5, Cave.EMBER,
        kinds(Growth.BASALT, Growth.BASALT, Growth.EMBER_TREE), "short_dry_grass"),
    EMBER_WOODS("flame woods", alien("ember_world"), "grass_block", "podzol", "dirt", 1, 4, 14, 38, Cave.EMBER,
        kinds(Growth.EMBER_TREE, Growth.EMBER_TREE, Growth.EMBER_TREE, Growth.BASALT), "short_grass", "fern", "leaf_litter", "torchflower", "firefly_bush"),
    EMBER_BADLANDS("ember badlands", alien("ember_world"), "red_sand", "orange_terracotta", "terracotta", 2, 10, 4, 6, Cave.EMBER,
        kinds(Growth.HOODOO, Growth.CACTUS, Growth.BASALT), "dead_bush", "short_dry_grass");

    /** What its caves look like. */
    enum Cave { BARE, LUSH, DRIPSTONE, FROZEN, SHROOMS, CRYSTAL, EMBER }

    final String title;
    final ResourceKey<Biome> biome;
    /** The ground, what's in patches between it, and what's right below both. */
    final String ground;
    final String patch;
    final String under;
    /** How much higher it is than a plain, and how hilly. */
    final int rise;
    final int hills;
    /** Trees, boulders and the like for every 1,000 blocks of ground, and how many percent of the ground has a plant. */
    final int trees;
    final int green;
    final Cave cave;
    final Growth[] kinds;
    /** One of these grows there: named more than once, it's more common. */
    final String[] plants;

    Land(String title, ResourceKey<Biome> biome, String ground, String patch, String under, int rise, int hills, int trees, int green, Cave cave, Growth[] kinds, String... plants) {
        this.title = title;
        this.biome = biome;
        this.ground = ground;
        this.patch = patch;
        this.under = under;
        this.rise = rise;
        this.hills = hills;
        this.trees = trees;
        this.green = green;
        this.cave = cave;
        this.kinds = kinds;
        this.plants = plants;
    }

    private static ResourceKey<Biome> alien(String name) {
        return ResourceKey.create(net.minecraft.core.registries.Registries.BIOME, net.minecraft.resources.Identifier.fromNamespaceAndPath("solsmod", name));
    }

    private static Growth[] kinds(Growth... all) {
        return all;
    }

    /** Snow lies on it, and its water is frozen. */
    boolean snowy() {
        return this.cave == Cave.FROZEN;
    }

    boolean mountains() {
        return this == PEAKS || this == CRAGS || this == SPORE_PEAKS || this == CRYSTAL_PEAKS || this == EMBER_PEAKS;
    }

    /** What its steep sides are made of, and what's in patches there. */
    String cliff(boolean patch) {
        return switch (this) {
            case CRAGS -> patch ? "andesite" : "granite";
            case SPORE_PEAKS -> patch ? "prismarine" : "dark_prismarine";
            case CRYSTAL_PEAKS -> patch ? "amethyst_block" : "diorite";
            case EMBER_PEAKS -> patch ? "magma_block" : "smooth_basalt";
            default -> patch ? "andesite" : "stone";
        };
    }

    /** Its lakes are muddy pools. */
    boolean wet() {
        return this == SWAMP || this == SPORE_MARSH;
    }

    /** Hills with steps, of clay in bands. */
    boolean banded() {
        return this == MESA || this == EMBER_BADLANDS;
    }

    boolean dry() {
        return this == DUNES || this == MESA || this == CRAGS;
    }
}
