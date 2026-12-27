package dev.stone.solsmod.galaxy;

import com.mojang.serialization.MapCodec;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.stream.Stream;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.WorldGenRegion;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelHeightAccessor;
import net.minecraft.world.level.NaturalSpawner;
import net.minecraft.world.level.NoiseColumn;
import net.minecraft.world.level.StructureManager;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.biome.BiomeSource;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.ChunkGeneratorStructureState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.RandomState;
import net.minecraft.world.level.levelgen.RandomSupport;
import net.minecraft.world.level.levelgen.LegacyRandomSource;
import net.minecraft.world.level.levelgen.WorldgenRandom;
import net.minecraft.world.level.levelgen.blending.Blender;
import net.minecraft.world.level.levelgen.structure.StructureSet;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplateManager;
import net.minecraft.world.phys.Vec3;

/** Makes a galaxy's world: empty space, a round planet in every square that's been given to someone, and the space station in the middle. */
final class GalaxyGenerator extends ChunkGenerator {
    static final ResourceKey<Biome> SPACE = ResourceKey.create(Registries.BIOME, Identifier.fromNamespaceAndPath("solsmod", "space"));
    static final int STATION_Y = 95;
    /** How far from its middle a new planet has blocks (up to 79, so `Planet.RADIUS` can't be more), and one of the biggest size (to a chunk's middle). */
    private static final int SMALLEST = 80;
    private static final int BIGGEST = Planet.RADII[Planet.RADII.length - 1] + 16;
    /** Between these heights is everything a planet is made of. */
    static final int LOW = Planet.CENTER_Y - 100;
    static final int HIGH = Planet.CENTER_Y + 64;
    private final Galaxy galaxy;

    GalaxyGenerator(Galaxy galaxy, HolderLookup.RegistryLookup<Biome> biomes) {
        super(new Biomes(galaxy, biomes));
        this.galaxy = galaxy;
    }

    /** The biome of a planet's land up to the end of its sky, space everywhere else. */
    private static final class Biomes extends BiomeSource {
        private final Galaxy galaxy;
        private final Holder<Biome> space;
        private final java.util.Map<ResourceKey<Biome>, Holder<Biome>> all = new java.util.HashMap<>();

        Biomes(Galaxy galaxy, HolderLookup.RegistryLookup<Biome> biomes) {
            this.galaxy = galaxy;
            this.space = biomes.getOrThrow(SPACE);
            for (PlanetType t : PlanetType.values()) {
                this.all.put(t.biome, biomes.getOrThrow(t.biome));
            }
            for (Land l : Land.values()) {
                this.all.put(l.biome, biomes.getOrThrow(l.biome));
            }
        }

        @Override
        protected MapCodec<? extends BiomeSource> codec() {
            throw new UnsupportedOperationException("A galaxy's biomes are never saved");
        }

        @Override
        protected Stream<Holder<Biome>> collectPossibleBiomes() {
            return Stream.concat(Stream.of(this.space), this.all.values().stream());
        }

        @Override
        public Holder<Biome> getNoiseBiome(int quartX, int quartY, int quartZ, Climate.Sampler sampler) {
            Vec3 at = new Vec3(quartX * 4 + 2, quartY * 4 + 2, quartZ * 4 + 2);
            Planet p = this.galaxy.cellPlanet(at.x, at.z);
            return p != null && p.contains(at) ? this.all.get(p.biome(quartX * 4 + 2 - p.x(), quartZ * 4 + 2 - p.z())) : this.space;
        }
    }

    @Override
    protected MapCodec<? extends ChunkGenerator> codec() {
        return xyz.nucleoid.fantasy.util.TransientChunkGenerator.CODEC; // never saved: Solsmod makes it again on every start
    }

    @Override
    public CompletableFuture<ChunkAccess> fillFromNoise(Blender blender, RandomState state, StructureManager structures, ChunkAccess chunk) {
        ChunkPos cp = chunk.getPos();
        int midX = cp.getMinBlockX() + 8;
        int midZ = cp.getMinBlockZ() + 8;
        int cellX = Planet.cell(midX);
        int cellZ = Planet.cell(midZ);
        int relX = cp.getMinBlockX() - cellX * Planet.CELL;
        int relZ = cp.getMinBlockZ() - cellZ * Planet.CELL;
        int out = Math.max(Math.abs(relX + 8), Math.abs(relZ + 8));
        if (out > BIGGEST) {
            return CompletableFuture.completedFuture(chunk);
        }
        Planet p = this.galaxy.cellPlanet(midX, midZ);
        boolean station = cellX == 0 && cellZ == 0;
        if (p == null && !station) {
            if (out > SMALLEST) {
                return CompletableFuture.completedFuture(chunk); // only a planet that has grown reaches this far, and growing fills it in
            }
            p = this.galaxy.spoil(cellX, cellZ); // saved as empty space from now on, so no planet can go here any more
            if (p == null) {
                return CompletableFuture.completedFuture(chunk);
            }
        }
        Heightmap floor = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.OCEAN_FLOOR_WG);
        Heightmap surface = chunk.getOrCreateHeightmapUnprimed(Heightmap.Types.WORLD_SURFACE_WG);
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        PlanetShape shape = p == null ? null : p.shape();
        boolean rubble = p != null && p.rubble(cp.x(), cp.z());
        for (int x = 0; x < 16; x++) {
            for (int z = 0; z < 16; z++) {
                for (int y = LOW; y <= HIGH; y++) {
                    BlockState s = p == null ? station(relX + x, y, relZ + z) : shape.at(relX + x, y, relZ + z);
                    if (s != null && rubble) {
                        s = PlanetShape.debris(p.seed, relX + x, y, relZ + z);
                    }
                    if (s != null) {
                        chunk.setBlockState(pos.set(cp.getMinBlockX() + x, y, cp.getMinBlockZ() + z), s);
                        floor.update(x, y, z, s);
                        surface.update(x, y, z, s);
                        if (s.hasBlockEntity()) {
                            // the furnace and chest in the starter house; "DUMMY" is vanilla's own word for an empty one
                            CompoundTag t = shape == null || rubble ? null : shape.inside(new BlockPos(relX + x, y - Planet.CENTER_Y, relZ + z));
                            if (t == null) {
                                t = new CompoundTag();
                                t.putString("id", "DUMMY");
                            }
                            t.putInt("x", pos.getX());
                            t.putInt("y", pos.getY());
                            t.putInt("z", pos.getZ());
                            chunk.setBlockEntityNbt(t);
                        }
                    }
                }
            }
        }
        return CompletableFuture.completedFuture(chunk);
    }

    /** The neutral station in the middle of the galaxy: a round deck to land and meet on. */
    private static BlockState station(int x, int y, int z) {
        double d = Math.sqrt(x * x + z * z);
        if (y == STATION_Y && d < 14.5) {
            return d > 13.2 ? PlanetType.block("sea_lantern") : (Math.floorMod(x, 6) == 0 || Math.floorMod(z, 6) == 0)
                ? PlanetType.block("gray_concrete") : PlanetType.block("light_gray_concrete");
        }
        if (y < STATION_Y && y > STATION_Y - 9 && d < 12 - (STATION_Y - y) * 1.3) {
            return y == STATION_Y - 4 ? PlanetType.block("sea_lantern") : PlanetType.block("gray_concrete");
        }
        return null;
    }

    @Override
    public void spawnOriginalMobs(WorldGenRegion region) {
        ChunkPos center = region.getCenter();
        mobs(region, this.galaxy.cellPlanet(center.getMinBlockX() + 8, center.getMinBlockZ() + 8), center);
    }

    /** The animals a new planet has in this chunk. */
    static void mobs(WorldGenLevel region, Planet p, ChunkPos center) {
        if (p == null || p.destroyed || !p.contains(new Vec3(center.getMinBlockX() + 8, Planet.CENTER_Y, center.getMinBlockZ() + 8))) {
            return;
        }
        WorldgenRandom random = new WorldgenRandom(new LegacyRandomSource(RandomSupport.generateUniqueSeed()));
        random.setDecorationSeed(region.getSeed(), center.getMinBlockX(), center.getMinBlockZ());
        NaturalSpawner.spawnMobsForChunkGeneration(region, region.registryAccess().lookupOrThrow(Registries.BIOME).getOrThrow(p.biome(center.getMinBlockX() + 8 - p.x(), center.getMinBlockZ() + 8 - p.z())), center, random);
    }

    @Override
    public void applyCarvers(WorldGenRegion region, long seed, RandomState random, BiomeManager biomes, StructureManager structures, ChunkAccess chunk) {
    }

    @Override
    public void applyBiomeDecoration(WorldGenLevel level, ChunkAccess chunk, StructureManager structures) {
    }

    @Override
    public void buildSurface(WorldGenRegion region, StructureManager structures, RandomState random, ChunkAccess chunk) {
    }

    @Override
    public void createStructures(RegistryAccess registries, ChunkGeneratorStructureState state, StructureManager structures, ChunkAccess chunk,
                                 StructureTemplateManager templates, ResourceKey<Level> dimension) {
    }

    @Override
    public void createReferences(WorldGenLevel level, StructureManager structures, ChunkAccess chunk) {
    }

    @Override
    public ChunkGeneratorStructureState createState(HolderLookup<StructureSet> sets, RandomState random, long seed) {
        return ChunkGeneratorStructureState.createForFlat(random, seed, this.biomeSource, Stream.empty());
    }

    @Override
    public int getGenDepth() {
        return 384;
    }

    @Override
    public int getSeaLevel() {
        return -64;
    }

    @Override
    public int getMinY() {
        return -64;
    }

    @Override
    public int getBaseHeight(int x, int z, Heightmap.Types type, LevelHeightAccessor level, RandomState random) {
        Planet p = this.galaxy.cellPlanet(x, z);
        int top = p == null || p.destroyed ? Integer.MIN_VALUE : p.shape().top(x - p.x(), z - p.z());
        return top == Integer.MIN_VALUE ? level.getMinY() : top + 1;
    }

    @Override
    public NoiseColumn getBaseColumn(int x, int z, LevelHeightAccessor level, RandomState random) {
        return new NoiseColumn(level.getMinY(), new BlockState[0]);
    }

    @Override
    public void addDebugScreenInfo(List<String> text, RandomState random, BlockPos pos) {
    }
}
