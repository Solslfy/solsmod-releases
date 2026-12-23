package dev.stone.solsmod.galaxy;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.levelgen.synth.SimplexNoise;

/**
 * Every block of a new planet, worked out from its seed alone: the same planet always comes out the same, whichever
 * chunk is made first and on whichever thread. Positions are relative to the planet's middle.
 */
final class PlanetShape {
    /** Ore veins per planet, about how many blocks each has, and how far out they sit (0 = middle, 1 = surface). This is all there'll ever be. */
    private record Ore(String id, int veins, int size, double from, double to) {
    }

    private static final Ore[] ORES = {
        new Ore("coal", 70, 13, 0.45, 0.97), new Ore("copper", 45, 12, 0.35, 0.95), new Ore("iron", 90, 9, 0.25, 0.95),
        new Ore("redstone", 45, 8, 0.2, 0.6), new Ore("gold", 26, 7, 0.2, 0.65), new Ore("lapis", 14, 7, 0.2, 0.7),
        new Ore("diamond", 13, 5, 0.17, 0.42), new Ore("emerald", 6, 2, 0.17, 0.5)
    };
    private static final int EDGE = 4;

    private final int radius;
    private final int size;
    private final short[] tops;
    private final Map<BlockPos, BlockState> extras = new HashMap<>();
    private final Map<BlockPos, String> ores = new HashMap<>();
    private final SimplexNoise caveA;
    private final SimplexNoise caveB;
    private final SimplexNoise patches;
    private final BlockState ground;
    private final BlockState under;
    private final int pondX;
    private final int pondZ;
    private final int pondY;
    private static final int POND = 7;

    PlanetShape(Planet planet) {
        this.radius = planet.radius;
        this.size = this.radius * 2 + 1;
        this.tops = new short[this.size * this.size];
        this.ground = PlanetType.block(planet.type.ground);
        this.under = PlanetType.block(planet.type.under);
        RandomSource random = RandomSource.create(planet.seed);
        SimplexNoise hills = new SimplexNoise(random);
        this.caveA = new SimplexNoise(random);
        this.caveB = new SimplexNoise(random);
        this.patches = new SimplexNoise(random);
        for (int x = -this.radius; x <= this.radius; x++) {
            for (int z = -this.radius; z <= this.radius; z++) {
                double half = this.half(x, z);
                double edge = half / this.radius; // no hills at the rim, or they'd stick out into space
                double hill = (hills.getValue(x / 26.0, z / 26.0) * 5 + hills.getValue(x / 9.0, z / 9.0) * 1.5) * edge;
                this.tops[this.index(x, z)] = (short) (half < 0 ? Short.MIN_VALUE : Math.round(half * 0.6 + Math.min(hill, half * 0.4)));
            }
        }
        double angle = random.nextDouble() * Math.PI * 2;
        this.pondX = (int) Math.round(Math.cos(angle) * this.radius * 0.45);
        this.pondZ = (int) Math.round(Math.sin(angle) * this.radius * 0.45);
        this.pondY = this.dig(random);
        this.veins(random);
        this.plants(planet.type, random);
    }

    private int index(int x, int z) {
        return (x + this.radius) * this.size + z + this.radius;
    }

    /** Half the planet's height at this column, negative outside of it. */
    private double half(int x, int z) {
        double left = (this.radius + 0.5) * (this.radius + 0.5) - x * x - z * z;
        return left < 0 ? -1 : Math.sqrt(left);
    }

    private boolean inside(int x, int z) {
        return Math.abs(x) <= this.radius && Math.abs(z) <= this.radius && this.half(x, z) >= 0;
    }

    /** The ground's height here in the world, or Integer.MIN_VALUE next to the planet. */
    int top(int x, int z) {
        return this.inside(x, z) ? Planet.CENTER_Y + this.tops[this.index(x, z)] : Integer.MIN_VALUE;
    }

    /** The pond's water height (as low as the lowest ground around it, so it never runs out), relative to the middle. */
    private int dig(RandomSource random) {
        int water = Integer.MAX_VALUE;
        for (int x = -POND - 1; x <= POND + 1; x++) {
            for (int z = -POND - 1; z <= POND + 1; z++) {
                if (x * x + z * z <= (POND + 1.5) * (POND + 1.5)) {
                    water = Math.min(water, this.tops[this.index(this.pondX + x, this.pondZ + z)]);
                }
            }
        }
        for (int x = -POND; x <= POND; x++) {
            for (int z = -POND; z <= POND; z++) {
                double d = Math.sqrt(x * x + z * z);
                if (d > POND) {
                    continue;
                }
                int i = this.index(this.pondX + x, this.pondZ + z);
                if (d > POND - 1.5) {
                    this.tops[i] = (short) water; // the bank
                    this.extras.put(new BlockPos(this.pondX + x, water, this.pondZ + z), Blocks.SAND.defaultBlockState());
                    if (random.nextInt(4) == 0 && d > POND - 1.5 && this.waterNextTo(x, z)) {
                        for (int y = 1; y <= 2 + random.nextInt(2); y++) {
                            this.extras.put(new BlockPos(this.pondX + x, water + y, this.pondZ + z), Blocks.SUGAR_CANE.defaultBlockState());
                        }
                    }
                    continue;
                }
                int depth = d < 3 ? 3 : 2;
                this.tops[i] = (short) (water - depth);
                this.extras.put(new BlockPos(this.pondX + x, water - depth, this.pondZ + z),
                    random.nextInt(3) == 0 ? Blocks.CLAY.defaultBlockState() : Blocks.SAND.defaultBlockState());
                for (int y = 0; y < depth; y++) {
                    this.extras.put(new BlockPos(this.pondX + x, water - y, this.pondZ + z), Blocks.WATER.defaultBlockState());
                }
            }
        }
        return water;
    }

    private boolean waterNextTo(int x, int z) {
        double in = POND - 1.5;
        return Math.hypot(x + 1, z) <= in || Math.hypot(x - 1, z) <= in || Math.hypot(x, z + 1) <= in || Math.hypot(x, z - 1) <= in;
    }

    private void veins(RandomSource random) {
        for (Ore ore : ORES) {
            for (int v = 0; v < ore.veins(); v++) {
                // evenly spread through the shell between from and to
                double a = Math.pow(ore.from(), 3);
                double b = Math.pow(ore.to(), 3);
                double r = Math.cbrt(a + (b - a) * random.nextDouble()) * this.radius;
                double up = random.nextDouble() * 2 - 1;
                double turn = random.nextDouble() * Math.PI * 2;
                double flat = Math.sqrt(1 - up * up);
                double x = Math.cos(turn) * flat * r;
                double y = up * r;
                double z = Math.sin(turn) * flat * r;
                if (y > 0) {
                    y *= 0.6; // the top half is flatter than a ball
                }
                for (int i = 0; i < ore.size(); i++) {
                    this.ores.putIfAbsent(new BlockPos((int) Math.round(x), (int) Math.round(y), (int) Math.round(z)), ore.id());
                    x += random.nextInt(3) - 1;
                    y += random.nextInt(3) - 1;
                    z += random.nextInt(3) - 1;
                }
            }
        }
    }

    private void plants(PlanetType type, RandomSource random) {
        BlockState log = PlanetType.block(type.wood + "_log");
        BlockState leaves = PlanetType.block(type.wood + "_leaves");
        Map<BlockPos, BlockState> grown = new LinkedHashMap<>();
        int placed = 0;
        for (int tries = 0; tries < type.trees * 12 && placed < type.trees; tries++) {
            int x = random.nextInt(this.size) - this.radius;
            int z = random.nextInt(this.size) - this.radius;
            double d = Math.hypot(x, z);
            if (d < 6 || d > this.radius * 0.82 || Math.hypot(x - this.pondX, z - this.pondZ) < POND + 2 || this.crowded(grown, x, z)) {
                continue;
            }
            placed++;
            this.tree(type, log, leaves, grown, new BlockPos(x, this.tops[this.index(x, z)] + 1, z), random);
        }
        grown.forEach(this.extras::putIfAbsent);
        BlockState plant = PlanetType.block(type.plant);
        BlockState extra = PlanetType.block(type.extra);
        for (int x = -this.radius; x <= this.radius; x++) {
            for (int z = -this.radius; z <= this.radius; z++) {
                if (!this.inside(x, z) || Math.hypot(x, z) > this.radius * 0.93 || Math.hypot(x, z) < 3 || Math.hypot(x - this.pondX, z - this.pondZ) < POND + 1) {
                    continue;
                }
                BlockPos at = new BlockPos(x, this.tops[this.index(x, z)] + 1, z);
                if (type == PlanetType.ICE) {
                    continue; // nothing grows on snow
                }
                int roll = random.nextInt(100);
                if (roll < (type == PlanetType.DESERT ? 2 : 16)) {
                    this.extras.putIfAbsent(at, plant);
                } else if (roll == 99 && (type != PlanetType.DESERT || this.roomForCactus(at))) {
                    this.extras.putIfAbsent(at, extra);
                }
            }
        }
    }

    private boolean roomForCactus(BlockPos at) {
        for (var side : net.minecraft.core.Direction.Plane.HORIZONTAL) {
            BlockPos next = at.relative(side);
            if (this.extras.containsKey(next) || !this.inside(next.getX(), next.getZ()) || this.tops[this.index(next.getX(), next.getZ())] >= at.getY()) {
                return false;
            }
        }
        return true;
    }

    private boolean crowded(Map<BlockPos, BlockState> grown, int x, int z) {
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                int top = this.inside(x + dx, z + dz) ? this.tops[this.index(x + dx, z + dz)] : 0;
                for (int y = -2; y <= 3; y++) {
                    BlockState s = grown.get(new BlockPos(x + dx, top + y, z + dz));
                    if (s != null && !s.hasProperty(BlockStateProperties.PERSISTENT)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private void tree(PlanetType type, BlockState log, BlockState leaves, Map<BlockPos, BlockState> grown, BlockPos at, RandomSource random) {
        boolean tall = type.wood.equals("spruce");
        int height = tall ? 6 + random.nextInt(3) : 4 + random.nextInt(3);
        for (int y = height + 1; y >= (tall ? 2 : height - 2); y--) {
            // spruces: a cone in rings; the rest: a round crown
            int down = height + 1 - y;
            int wide = tall ? down == 0 ? 0 : 1 + down % 2 + (down > 4 ? 1 : 0) : down < 2 ? 1 : 2;
            for (int x = -wide; x <= wide; x++) {
                for (int z = -wide; z <= wide; z++) {
                    if (Math.abs(x) == wide && Math.abs(z) == wide && (wide > 0 && (tall || random.nextBoolean()))) {
                        continue;
                    }
                    int fromLog = Math.abs(x) + Math.abs(z) + Math.max(0, y - height + 1);
                    grown.putIfAbsent(at.offset(x, y, z), leaves.setValue(BlockStateProperties.DISTANCE, Math.clamp(fromLog, 1, 6)));
                }
            }
        }
        for (int y = 0; y < height; y++) {
            grown.put(at.above(y), log);
        }
    }

    /** The block at these world coordinates relative to the planet's middle column (y is the real height), or null for nothing. */
    BlockState at(int x, int worldY, int z) {
        int y = worldY - Planet.CENTER_Y;
        BlockPos pos = new BlockPos(x, y, z);
        BlockState extra = this.extras.get(pos);
        if (extra != null) {
            return extra.getBlock() instanceof net.minecraft.world.level.block.DoublePlantBlock
                ? extra.setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.LOWER) : extra;
        }
        if (!this.inside(x, z)) {
            return null;
        }
        int top = this.tops[this.index(x, z)];
        int bottom = (int) -Math.round(this.half(x, z));
        if (y > top || y < bottom) {
            return null;
        }
        double r = Math.sqrt(x * x + y * y + z * z);
        if (r < 4.5) {
            return Blocks.LAVA.defaultBlockState();
        } else if (r < 6) {
            return Blocks.OBSIDIAN.defaultBlockState();
        } else if (r < 7.5) {
            return (x + y + z & 1) == 0 ? Blocks.MAGMA_BLOCK.defaultBlockState() : Blocks.BLACKSTONE.defaultBlockState();
        }
        int depth = top - y;
        if (depth == 0) {
            return this.ground;
        }
        if (depth <= 3) {
            return this.under;
        }
        if (r > 10 && y - bottom > EDGE && depth > 5 && this.pondClear(x, y, z) && this.cave(x, y, z)) {
            return null;
        }
        boolean deep = r < this.radius * 0.55;
        String ore = this.ores.get(pos);
        if (ore != null) {
            return PlanetType.block(deep ? "deepslate_" + ore + "_ore" : ore + "_ore");
        }
        if (deep) {
            return Blocks.DEEPSLATE.defaultBlockState();
        }
        double patch = this.patches.getValue(x / 11.0, y / 11.0, z / 11.0);
        return patch > 0.72 ? Blocks.GRAVEL.defaultBlockState() : patch < -0.72 ? Blocks.ANDESITE.defaultBlockState() : Blocks.STONE.defaultBlockState();
    }

    private boolean pondClear(int x, int y, int z) {
        return y < this.pondY - 8 || Math.hypot(x - this.pondX, z - this.pondZ) > POND + 2;
    }

    private boolean cave(int x, int y, int z) {
        return Math.abs(this.caveA.getValue(x / 22.0, y / 14.0, z / 22.0)) < 0.13 && Math.abs(this.caveB.getValue(x / 22.0, y / 14.0, z / 22.0)) < 0.13;
    }

    /** What's left at this spot once the planet has been destroyed: mostly nothing, with some burnt rock drifting around. */
    static BlockState debris(long seed, int x, int y, int z) {
        // clumps of 3 blocks, so it looks like rubble and not like dust
        long h = seed ^ Math.floorDiv(x, 3) * 341873128712L ^ Math.floorDiv(y, 3) * 132897987541L ^ Math.floorDiv(z, 3) * 42317861L;
        h = (h ^ h >>> 30) * 0xBF58476D1CE4E5B9L;
        h = (h ^ h >>> 27) * 0x94D049BB133111EBL;
        h ^= h >>> 31;
        int roll = (int) Math.floorMod(h, 1000L);
        if (roll >= 14 || Math.floorMod(x * 7 + y * 13 + z * 3, 5) == 0) {
            return null;
        }
        return roll < 3 ? Blocks.MAGMA_BLOCK.defaultBlockState() : roll < 8 ? Blocks.BLACKSTONE.defaultBlockState() : Blocks.COBBLED_DEEPSLATE.defaultBlockState();
    }

    /** How many blocks of each ore the planet has, for the tests. */
    Map<String, Integer> oreCount() {
        Map<String, Integer> out = new HashMap<>();
        this.ores.forEach((pos, id) -> {
            BlockState s = this.at(pos.getX(), pos.getY() + Planet.CENTER_Y, pos.getZ());
            if (s != null && net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(s.getBlock()).getPath().endsWith(id + "_ore")) {
                out.merge(id, 1, Integer::sum);
            }
        });
        return out;
    }
}
