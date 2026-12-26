package dev.stone.solsmod.galaxy;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Biomes;
import net.minecraft.world.level.block.state.BlockState;

/** What a planet looks like. Every type has wood, water, food and the same amount of ore, so nobody starts worse off. */
enum PlanetType {
    TERRA("Terran", Biomes.PLAINS, "grass_block", "dirt", "oak", 14, "short_grass", "dandelion",
        Land.PLAINS, Land.PEAKS, Land.FLOWERS, Land.WOODS, Land.BIRCHES, Land.DARK_WOODS, Land.SWAMP, Land.MEADOW, Land.CHERRIES),
    FOREST("Forest", Biomes.FOREST, "grass_block", "dirt", "birch", 26, "short_grass", "poppy",
        Land.WOODS, Land.PEAKS, Land.DARK_WOODS, Land.BIRCHES, Land.FLOWERS, Land.SWAMP, Land.PINES, Land.SHROOMS, Land.PLAINS),
    TAIGA("Taiga", Biomes.TAIGA, "podzol", "dirt", "spruce", 22, "fern", "sweet_berry_bush",
        Land.PINES, Land.PEAKS, Land.GIANT_PINES, Land.SNOWY_PINES, Land.SNOW, Land.BIRCHES, Land.MEADOW, Land.SWAMP),
    ICE("Ice", Biomes.SNOWY_PLAINS, "snow_block", "dirt", "spruce", 14, "short_grass", "short_grass",
        Land.SNOW, Land.PEAKS, Land.ICE_SPIKES, Land.SNOWY_PINES, Land.PINES, Land.GIANT_PINES, Land.MEADOW),
    DESERT("Desert", Biomes.DESERT, "sand", "sandstone", "acacia", 10, "dead_bush", "cactus",
        Land.DUNES, Land.CRAGS, Land.OASIS, Land.MESA, Land.SAVANNA, Land.PLAINS, Land.FLOWERS),
    SAVANNA("Savanna", Biomes.SAVANNA, "grass_block", "coarse_dirt", "acacia", 14, "short_grass", "short_grass",
        Land.SAVANNA, Land.CRAGS, Land.OASIS, Land.DUNES, Land.MESA, Land.JUNGLE, Land.PLAINS),
    JUNGLE("Jungle", Biomes.JUNGLE, "grass_block", "dirt", "jungle", 30, "fern", "melon",
        Land.JUNGLE, Land.PEAKS, Land.BAMBOO, Land.SWAMP, Land.OASIS, Land.FLOWERS, Land.SHROOMS, Land.DARK_WOODS),
    BLOSSOM("Blossom", Biomes.CHERRY_GROVE, "grass_block", "dirt", "cherry", 18, "short_grass", "pink_petals",
        Land.CHERRIES, Land.PEAKS, Land.MEADOW, Land.BAMBOO, Land.BIRCHES, Land.FLOWERS, Land.PINES, Land.PLAINS);

    final String title;
    final ResourceKey<Biome> biome;
    final String ground;
    final String under;
    final String wood;
    final int trees;
    final String plant;
    final String extra;
    /** Its own land, its mountains, and the lands it can have next to those. Changing them changes the planets of galaxies that already exist. */
    private final Land[] lands;

    PlanetType(String title, ResourceKey<Biome> biome, String ground, String under, String wood, int trees, String plant, String extra, Land... lands) {
        this.title = title;
        this.biome = biome;
        this.ground = ground;
        this.under = under;
        this.wood = wood;
        this.trees = trees;
        this.plant = plant;
        this.extra = extra;
        this.lands = lands;
    }

    /** The lands of the planet with this seed: its type's own one in the middle, its mountains, and four others, all different. */
    List<Land> lands(long seed) {
        List<Land> others = new ArrayList<>(List.of(this.lands).subList(2, this.lands.length));
        RandomSource random = RandomSource.create(seed ^ 0x1A4D5L);
        List<Land> out = new ArrayList<>(List.of(this.lands[0], this.lands[1]));
        for (int i = 0; i < 4; i++) {
            out.add(others.remove(random.nextInt(others.size())));
        }
        return out;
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
