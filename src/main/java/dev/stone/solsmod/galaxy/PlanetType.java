package dev.stone.solsmod.galaxy;

import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.state.BlockState;

/** What a planet looks like. Every type has wood, water, food and the same amount of ore, so nobody starts worse off. */
enum PlanetType {
    TERRA("Terran", Biomes.PLAINS, "grass_block", "dirt", "oak", 14, "short_grass", "dandelion"),
    FOREST("Forest", Biomes.FOREST, "grass_block", "dirt", "birch", 26, "short_grass", "poppy"),
    TAIGA("Taiga", Biomes.TAIGA, "podzol", "dirt", "spruce", 22, "fern", "sweet_berry_bush"),
    ICE("Ice", Biomes.SNOWY_PLAINS, "snow_block", "dirt", "spruce", 14, "short_grass", "short_grass"),
    DESERT("Desert", Biomes.DESERT, "sand", "sandstone", "acacia", 10, "dead_bush", "cactus"),
    SAVANNA("Savanna", Biomes.SAVANNA, "grass_block", "coarse_dirt", "acacia", 14, "short_grass", "short_grass"),
    JUNGLE("Jungle", Biomes.JUNGLE, "grass_block", "dirt", "jungle", 30, "fern", "melon"),
    BLOSSOM("Blossom", Biomes.CHERRY_GROVE, "grass_block", "dirt", "cherry", 18, "short_grass", "pink_petals");

    final String title;
    final ResourceKey<Biome> biome;
    final String ground;
    final String under;
    final String wood;
    final int trees;
    final String plant;
    final String extra;

    PlanetType(String title, ResourceKey<Biome> biome, String ground, String under, String wood, int trees, String plant, String extra) {
        this.title = title;
        this.biome = biome;
        this.ground = ground;
        this.under = under;
        this.wood = wood;
        this.trees = trees;
        this.plant = plant;
        this.extra = extra;
    }

    static PlanetType byName(String name) {
        for (PlanetType t : values()) {
            if (t.name().equalsIgnoreCase(name)) {
                return t;
            }
        }
        return TERRA;
    }

    /** A vanilla block by its id. */
    static BlockState block(String id) {
        Identifier key = Identifier.withDefaultNamespace(id);
        if (!BuiltInRegistries.BLOCK.containsKey(key)) {
            throw new IllegalArgumentException("No block called " + id);
        }
        return BuiltInRegistries.BLOCK.getValue(key).defaultBlockState();
    }
}
