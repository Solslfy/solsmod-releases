package dev.stone.solsmod.galaxy;

import it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.PipeBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.levelgen.synth.SimplexNoise;

/**
 * A planet since 1.100.0: its type's own land in the middle with the starter house, and mountains and four other lands
 * around it, each with its own ground, trees, plants, animals and caves. There are lakes, and crystal geodes in the rock.
 */
final class LandShape extends HomeShape {
    /** How far the middles of the outer lands are from the planet's middle, and how much of a head start the inner one has. */
    private static final int RING = 58;
    private static final int HEAD_START = 14;
    /** How many blocks of shore a lake has: the land comes down to the water there. */
    private static final int SHORE = 7;
    /** Deeper than this below the ground it's deepslate. */
    private static final int DEEP = 28;
    /** How far below the planet's middle its hot core sits. */
    private static final int CORE = 12;
    /** Caves start this deep, so nobody falls into one. */
    private static final int CAVES = 5;

    private record Lake(int x, int z, int r) {
    }

    private record Stands(int x, int z, int apart) {
    }

    /** On the planet of an alien people there's a village instead of the starter house. */
    final Village village;
    private final int radius;
    private final int wide;
    private final List<Land> lands;
    private final int[] siteX = new int[6];
    private final int[] siteZ = new int[6];
    private final short[] tops;
    /** Which of the lands each column is, what its top block is, and up to which height it can have caves. */
    private final byte[] where;
    private final BlockState[] skin;
    private final short[] caves;
    private final List<Lake> lakes = new ArrayList<>();
    private final Long2ByteOpenHashMap ores = new Long2ByteOpenHashMap();
    private final SimplexNoise hills;
    private final SimplexNoise bend;
    private final SimplexNoise caveA;
    private final SimplexNoise caveB;
    private final SimplexNoise patches;
    private final BlockState[] under;

    LandShape(Planet planet, int radius) {
        this.radius = radius;
        this.wide = radius * 2 + 1;
        this.village = planet.aliens == null ? null : new Village(planet.aliens, planet.seed);
        this.lands = planet.aliens == null ? planet.type.lands(planet.seed) : planet.aliens.lands(planet.seed);
        this.under = this.lands.stream().map(l -> PlanetType.block(l.under)).toArray(BlockState[]::new);
        this.tops = new short[this.wide * this.wide];
        this.where = new byte[this.wide * this.wide];
        this.skin = new BlockState[this.wide * this.wide];
        this.caves = new short[this.wide * this.wide];
        Arrays.fill(this.caves, Short.MAX_VALUE);
        this.ground = PlanetType.block(planet.type.ground);
        this.ores.defaultReturnValue((byte) -1);
        RandomSource random = RandomSource.create(planet.seed ^ 0x7A3B5D1L);
        this.hills = new SimplexNoise(random);
        this.bend = new SimplexNoise(random);
        this.caveA = new SimplexNoise(random);
        this.caveB = new SimplexNoise(random);
        this.patches = new SimplexNoise(random);
        double turn = random.nextDouble() * Math.PI * 2;
        for (int i = 1; i < 6; i++) {
            double angle = turn + (i + random.nextDouble() * 0.36 - 0.18) * Math.PI * 2 / 5;
            this.siteX[i] = (int) Math.round(Math.cos(angle) * RING);
            this.siteZ[i] = (int) Math.round(Math.sin(angle) * RING);
        }
        this.houseX = 13; // a few steps from where people land
        this.heights();
        this.water(random);
        this.surface();
        if (this.village != null) {
            this.village.pave(this);
        }
        this.geodes(random);
        this.veins(random);
        this.grow(random);
        this.plants(random);
        this.cutVines();
        if (this.village != null) {
            this.village.build();
        } else {
            this.cottage(planet.type);
        }
    }

    private int index(int x, int z) {
        return (x + this.radius) * this.wide + z + this.radius;
    }

    private boolean inside(int x, int z) {
        return x * x + z * z <= (this.radius + 0.5) * (this.radius + 0.5);
    }

    @Override
    int topOf(int x, int z) {
        return this.tops[this.index(x, z)];
    }

    /** The land here. Beyond the rim it's the one that's closest, for the sky above and around the planet. */
    Land land(int x, int z) {
        double d = Math.hypot(x, z);
        if (d > this.radius) {
            x = (int) (x * this.radius / d);
            z = (int) (z * this.radius / d);
        }
        return this.lands.get(this.where[this.index(x, z)]);
    }

    @Override
    int top(int x, int z) {
        return this.inside(x, z) ? Planet.CENTER_Y + this.topOf(x, z) : Integer.MIN_VALUE;
    }

    /** The planet's lowest block in this column, relative to the middle: a round belly, a bit ragged. */
    private int bottom(int x, int z) {
        double half = Math.sqrt(Math.max(0, (this.radius + 0.5) * (this.radius + 0.5) - x * x - z * z));
        return Math.min((int) Math.round(dome(this.radius) - 5 - half * 0.8 + this.bend.getValue(x / 8.0, z / 8.0) * 3), this.topOf(x, z) - 4);
    }

    @Override
    boolean covers(int x, int worldY, int z) {
        int y = worldY - Planet.CENTER_Y;
        return this.inside(x, z) && y <= this.topOf(x, z) && y >= this.bottom(x, z) || this.extras.containsKey(BlockPos.asLong(x, y, z));
    }

    // ------------------------------------------------------------------ making it

    /** How high the land is on average this far from the middle: a little lower towards the rim. */
    private static double dome(double d) {
        return 26 - 20 * (d / 100) * (d / 100);
    }

    /** Which land every column is and how high it is. Where two lands meet, one goes over into the other. */
    private void heights() {
        double[] far = new double[6];
        double[] raw = new double[this.tops.length];
        for (int x = -this.radius; x <= this.radius; x++) {
            for (int z = -this.radius; z <= this.radius; z++) {
                double wx = x + this.bend.getValue(x / 21.0, z / 21.0) * 7 + this.bend.getValue(x / 5.0, z / 5.0);
                double wz = z + this.bend.getValue(z / 21.0 + 50, x / 21.0) * 7 + this.bend.getValue(z / 5.0 + 50, x / 5.0);
                int closest = 0;
                for (int i = 0; i < 6; i++) {
                    far[i] = Math.hypot(wx - this.siteX[i], wz - this.siteZ[i]) - (i == 0 ? HEAD_START : 0);
                    closest = far[i] < far[closest] ? i : closest;
                }
                double all = 0;
                double h = 0;
                for (int i = 0; i < 6; i++) {
                    double weight = Math.exp((far[closest] - far[i]) / 4);
                    if (weight > 0.01) {
                        all += weight;
                        h += weight * this.relief(this.lands.get(i), x, z);
                    }
                }
                this.where[this.index(x, z)] = (byte) closest;
                raw[this.index(x, z)] = dome(Math.hypot(x, z)) + h / all;
            }
        }
        if (this.village != null) {
            this.village.settle((x, z) -> raw[this.index(x, z)]);
            for (int x = -this.radius; x <= this.radius; x++) {
                for (int z = -this.radius; z <= this.radius; z++) {
                    this.tops[this.index(x, z)] = (short) Math.round(this.village.level(x, z, raw[this.index(x, z)]));
                }
            }
            return;
        }
        this.houseY = (int) Math.round(raw[this.index(this.houseX - 6, 0)]);
        for (int x = -this.radius; x <= this.radius; x++) {
            for (int z = -this.radius; z <= this.radius; z++) {
                double fromHouse = Math.max(Math.abs(x - this.houseX), Math.abs(z));
                this.tops[this.index(x, z)] = (short) Math.round(Mth.lerp(Math.clamp((fromHouse - 5) / 6, 0.0, 1.0), this.houseY, raw[this.index(x, z)]));
            }
        }
    }

    /** How much higher than the planet's average this land is here. */
    private double relief(Land land, int x, int z) {
        double small = this.hills.getValue(x / 11.0, z / 11.0);
        return land.rise + switch (land) {
            case PEAKS, CRAGS, SPORE_PEAKS, CRYSTAL_PEAKS, EMBER_PEAKS -> {
                double ridge = 1 - Math.abs(this.hills.getValue(x / 30.0, z / 30.0));
                double rim = Math.clamp((this.radius - Math.hypot(x, z)) / 14, 0.35, 1.0);
                yield (ridge * ridge * land.hills - 4 + small * 2.5) * rim;
            }
            case MESA, EMBER_BADLANDS -> {
                double n = this.hills.getValue(x / 26.0, z / 26.0);
                yield (Math.clamp((n + 0.15) * 7, 0.0, 1.0) + Math.clamp((n - 0.3) * 7, 0.0, 1.0)) * land.hills / 2 + small * 0.6;
            }
            case DUNES -> (1 - Math.abs(this.hills.getValue(x / 24.0, z / 13.0))) * land.hills - 3 + small * 0.4;
            default -> this.hills.getValue(x / 34.0, z / 34.0) * land.hills + small * Math.min(1.2, land.hills * 0.4);
        };
    }

    // ------------------------------------------------------------------ water

    /** A lake close to where people start, one somewhere else, and the pools of the swamp and the oasis. */
    private void water(RandomSource random) {
        if (this.village != null) {
            this.lake(random, 7 + random.nextInt(3), 30, this.radius, true, null);
        } else {
            this.lake(random, 9 + random.nextInt(2), 28, 46, false, null);
        }
        this.lake(random, 7 + random.nextInt(3), 40, this.radius, true, null);
        for (Land land : this.lands) {
            for (int i = 0; i < (land == Land.SWAMP ? 5 : land == Land.SPORE_MARSH ? 3 : land == Land.OASIS ? 1 : 0); i++) {
                this.lake(random, land == Land.OASIS ? 7 : 3 + random.nextInt(3), 0, this.radius, true, land);
            }
        }
    }

    private void lake(RandomSource random, int r, int from, int to, boolean optional, Land only) {
        for (int tries = 0; tries < 300; tries++) {
            double angle = random.nextDouble() * Math.PI * 2;
            double d = from + random.nextDouble() * (to - from);
            int x = (int) Math.round(Math.cos(angle) * d);
            int z = (int) Math.round(Math.sin(angle) * d);
            int room = r + SHORE + 3;
            // not where people land, not at the house and its path, not off the planet, not into another lake
            if (d + room > this.radius || d < room || (this.village != null ? this.village.keeps(x, z, r + SHORE) : Math.max(Math.abs(x - this.houseX), Math.abs(z)) < room + 6)
                || this.lakes.stream().anyMatch(l -> Math.hypot(x - l.x, z - l.z) < l.r + r + SHORE + 2)) {
                continue;
            }
            Land land = this.land(x, z);
            if (only != null ? land != only : tries < 200 && (land.mountains() || land.snowy() || land.banded())) {
                continue;
            }
            this.dig(new Lake(x, z, r), random);
            return;
        }
        if (!optional) {
            throw new IllegalStateException("No room for a lake"); // it's tried in the inner land too, which is always wide enough
        }
    }

    /** As low as the lowest ground around it, so it never runs out. */
    private void dig(Lake lake, RandomSource random) {
        int reach = lake.r + SHORE + 3;
        int water = Integer.MAX_VALUE;
        for (int x = lake.x - reach; x <= lake.x + reach; x++) {
            for (int z = lake.z - reach; z <= lake.z + reach; z++) {
                if (this.shore(lake, x, z) <= SHORE && this.inside(x, z) && !this.atWater(x, z, 2)) {
                    water = Math.min(water, this.topOf(x, z));
                }
            }
        }
        Land land = this.land(lake.x, lake.z);
        for (int x = lake.x - reach; x <= lake.x + reach; x++) {
            for (int z = lake.z - reach; z <= lake.z + reach; z++) {
                double out = this.shore(lake, x, z);
                if (out > SHORE || !this.inside(x, z) || this.atWater(x, z, 2)) { // an earlier lake and its bank stay, or it would run out
                    continue;
                }
                int i = this.index(x, z);
                if (out > 0) {
                    double t = out / SHORE;
                    this.tops[i] = (short) Math.round(Mth.lerp(t * t * (3 - 2 * t), water, this.tops[i]));
                    if (out < 1.7) {
                        this.skin[i] = land.wet() || land == Land.JUNGLE ? null : PlanetType.block(this.village != null ? this.village.people.beach : land.snowy() ? "gravel" : "sand");
                    }
                } else {
                    int depth = 1 + (int) Math.round(Math.min(1, -out / 6) * (lake.r > 6 ? 4 : 1));
                    this.tops[i] = (short) (water - depth);
                    this.skin[i] = PlanetType.block(random.nextInt(4) == 0 ? "clay" : land.wet() ? "mud" : land.snowy() ? "gravel" : "sand");
                    for (int y = 0; y < depth; y++) {
                        boolean weed = y == depth - 1 && depth > 1 && random.nextInt(5) == 0 && !land.snowy();
                        this.put(x, water - y, z, (y == 0 && land.snowy() ? Blocks.ICE : weed ? Blocks.SEAGRASS : Blocks.WATER).defaultBlockState());
                    }
                    if ((land.wet() || land == Land.JUNGLE || land == Land.OASIS) && random.nextInt(9) == 0) {
                        this.put(x, water + 1, z, Blocks.LILY_PAD.defaultBlockState());
                    }
                }
                this.caves[i] = (short) (water - 12);
            }
        }
        this.lakes.add(lake);
    }

    /** How far from the water's edge this is: below 0 in the lake. */
    private double shore(Lake lake, int x, int z) {
        return Math.hypot(x - lake.x, z - lake.z) - lake.r + this.bend.getValue(x / 9.0, z / 9.0) * 1.8;
    }

    private boolean atWater(int x, int z, double around) {
        for (Lake l : this.lakes) {
            if (this.shore(l, x, z) <= around) {
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------ the ground

    /** How steep it is here: the biggest step to a column next to it. */
    private int steep(int x, int z) {
        int most = 0;
        for (Direction side : Direction.Plane.HORIZONTAL) {
            if (this.inside(x + side.getStepX(), z + side.getStepZ())) {
                most = Math.max(most, Math.abs(this.topOf(x, z) - this.topOf(x + side.getStepX(), z + side.getStepZ())));
            }
        }
        return most;
    }

    private void surface() {
        for (int x = -this.radius; x <= this.radius; x++) {
            for (int z = -this.radius; z <= this.radius; z++) {
                int i = this.index(x, z);
                if (this.skin[i] != null || !this.inside(x, z)) {
                    continue; // a lake's bottom or beach
                }
                Land land = this.land(x, z);
                double patch = this.patches.getValue(x / 9.0, z / 9.0);
                String id = patch > 0.5 ? land.patch : land.ground;
                if (land.mountains()) {
                    int steep = this.steep(x, z);
                    if (steep > 2 || steep == 2 && patch > -0.2) {
                        id = land.cliff(patch > 0.3);
                    } else if (land == Land.PEAKS && this.tops[i] > 37 + patch * 3) {
                        id = "snow_block";
                    }
                }
                this.skin[i] = PlanetType.block(id);
            }
        }
    }

    private boolean soil(int x, int z) {
        BlockState s = this.skin[this.index(x, z)];
        return s.is(Blocks.GRASS_BLOCK) || s.is(Blocks.PODZOL) || s.is(Blocks.MYCELIUM) || s.is(Blocks.COARSE_DIRT) || s.is(Blocks.MOSS_BLOCK) || s.is(Blocks.WARPED_NYLIUM);
    }

    /** The top of the ground here from now on. */
    void pave(int x, int z, BlockState s) {
        this.skin[this.index(x, z)] = s;
    }

    private boolean sandy(int x, int z) {
        BlockState s = this.skin[this.index(x, z)];
        return s.is(Blocks.SAND) || s.is(Blocks.RED_SAND);
    }

    // ------------------------------------------------------------------ in the rock

    private void veins(RandomSource random) {
        IslandShape.Ore[] all = IslandShape.ORES;
        for (byte n = 0; n < all.length; n++) {
            IslandShape.Ore ore = all[n];
            int veins = ore.veins() * this.radius * this.radius / 10000; // that many are for a planet with a radius of 100
            for (int v = 0; v < veins; v++) {
                double d = Math.sqrt(random.nextDouble()) * this.radius;
                double turn = random.nextDouble() * Math.PI * 2;
                int x = (int) (Math.cos(turn) * d);
                int z = (int) (Math.sin(turn) * d);
                int y = this.topOf(x, z) - ore.from() - random.nextInt(ore.to() - ore.from() + 1);
                for (int i = 0; i < ore.size(); i++) {
                    this.ores.putIfAbsent(BlockPos.asLong(x, y, z), n);
                    // one step in one direction, so a vein hangs together and every block counts
                    Direction step = Direction.getRandom(random);
                    x += step.getStepX();
                    y += step.getStepY();
                    z += step.getStepZ();
                }
            }
        }
    }

    /** Two hollow balls of amethyst, closed all round. */
    private void geodes(RandomSource random) {
        for (int i = 0, tries = 0; i < 2 && tries < 100; tries++) {
            double turn = random.nextDouble() * Math.PI * 2;
            double d = 20 + random.nextDouble() * (this.radius - 45);
            int cx = (int) (Math.cos(turn) * d);
            int cz = (int) (Math.sin(turn) * d);
            int cy = this.topOf(cx, cz) - 14 - random.nextInt(8);
            if (this.atWater(cx, cz, SHORE) || this.steep(cx, cz) > 1 || this.extras.containsKey(BlockPos.asLong(cx, cy, cz))) {
                continue;
            }
            i++;
            for (int x = -6; x <= 6; x++) {
                for (int y = -6; y <= 6; y++) {
                    for (int z = -6; z <= 6; z++) {
                        double r = Math.sqrt(x * x + y * y + z * z);
                        if (r > 5.7) {
                            continue;
                        }
                        BlockState s = r > 4.8 ? Blocks.SMOOTH_BASALT.defaultBlockState() : r > 3.9 ? Blocks.CALCITE.defaultBlockState()
                            : r > 2.9 ? (random.nextInt(6) == 0 ? Blocks.BUDDING_AMETHYST : Blocks.AMETHYST_BLOCK).defaultBlockState() : this.crystal(x, y, z, random);
                        this.put(cx + x, cy + y, cz + z, s);
                    }
                }
            }
        }
    }

    /** What's in the hollow: mostly nothing, and on its walls some crystals. */
    private BlockState crystal(int x, int y, int z, RandomSource random) {
        for (Direction side : Direction.values()) {
            double wall = Math.sqrt((x + side.getStepX()) * (x + side.getStepX()) + (y + side.getStepY()) * (y + side.getStepY()) + (z + side.getStepZ()) * (z + side.getStepZ()));
            if (wall > 2.9 && random.nextInt(4) == 0) {
                return Blocks.AMETHYST_CLUSTER.defaultBlockState().setValue(BlockStateProperties.FACING, side.getOpposite());
            }
        }
        return Blocks.AIR.defaultBlockState();
    }

    // ------------------------------------------------------------------ what grows there

    private boolean atHouse(int x, int z, int around) {
        return this.village != null ? x * x + z * z <= Village.WIDE * Village.WIDE : Math.max(Math.abs(x - this.houseX), Math.abs(z)) <= around;
    }

    /** Trees, boulders and the like. */
    private void grow(RandomSource random) {
        List<Stands> stands = new ArrayList<>();
        int most = 60; // what Land.BAMBOO, the thickest, had when this was made. Fixed: another number would move the trees on every planet that exists
        int tries = (int) (Math.PI * this.radius * this.radius * most / 1000 * 1.3); // some of them find no room
        for (int i = 0; i < tries; i++) {
            int x = random.nextInt(this.wide) - this.radius;
            int z = random.nextInt(this.wide) - this.radius;
            Land land = this.land(x, z);
            Growth kind = land.kinds[random.nextInt(land.kinds.length)];
            if (random.nextInt(most) >= land.trees || Math.hypot(x, z) + kind.wide > this.radius - 1 || Math.hypot(x, z) < 6 + kind.wide
                || (this.village != null ? this.village.keeps(x, z, 1 + kind.wide)
                    : this.atHouse(x, z, 8 + kind.wide) || z >= -kind.wide - 1 && z <= kind.wide + 1 && x > 0 && x < this.houseX) || !this.fits(kind, x, z)
                || stands.stream().anyMatch(s -> Math.hypot(s.x - x, s.z - z) < (s.apart + kind.apart) / 2.0)) {
                continue;
            }
            stands.add(new Stands(x, z, kind.apart));
            BlockPos at = new BlockPos(x, this.topOf(x, z) + 1, z);
            for (Map.Entry<BlockPos, BlockState> e : kind.grow(at, random).entrySet()) {
                BlockPos pos = e.getKey();
                BlockState s = e.getValue();
                if (pos.getY() <= this.topOf(pos.getX(), pos.getZ()) || pos.getY() > GalaxyGenerator.HIGH - Planet.CENTER_Y) {
                    continue;
                }
                BlockState there = this.extras.get(pos.asLong());
                if (there == null || soft(there) && !soft(s) || there.is(Blocks.VINE) && !s.is(Blocks.VINE)) {
                    this.put(pos.getX(), pos.getY(), pos.getZ(), s);
                }
                if (kind.rooted() && pos.getY() == at.getY()) {
                    // on a slope: no trunk or boulder hangs in the air
                    for (int y = pos.getY() - 1; y > this.topOf(pos.getX(), pos.getZ()) && !soft(s); y--) {
                        this.put(pos.getX(), y, pos.getZ(), s);
                    }
                }
            }
        }
        for (long key : this.extras.keySet().toLongArray()) {
            BlockPos pos = BlockPos.of(key);
            BlockState s = this.extras.get(key);
            if (s != null && s.is(Blocks.CACTUS) && pos.getY() == this.topOf(pos.getX(), pos.getZ()) + 1 && this.tight(pos)) {
                for (BlockPos p = pos; s != null && (s.is(Blocks.CACTUS) || s.is(Blocks.CACTUS_FLOWER)); s = this.extras.get(p.asLong())) {
                    this.extras.remove(p.asLong()); // the whole plant, or its top would hang in the air
                    p = p.above();
                }
            }
        }
    }

    /** Vines with nothing to hang on: where two trees meet, what held one can be another tree's vine now. */
    private void cutVines() {
        long[] vines = this.extras.long2ObjectEntrySet().stream().filter(e -> e.getValue().is(Blocks.VINE)).mapToLong(e -> e.getLongKey()).toArray();
        // from the top down: a vine also hangs from the one above it
        for (long key : Arrays.stream(vines).boxed().sorted(java.util.Comparator.comparingInt((Long k) -> BlockPos.getY(k)).reversed().thenComparing(k -> k)).mapToLong(k -> k).toArray()) {
            BlockPos pos = BlockPos.of(key);
            BlockState vine = this.extras.get(key);
            Direction face = Direction.Plane.HORIZONTAL.stream().filter(d -> vine.getValue(PipeBlock.PROPERTY_BY_DIRECTION.get(d))).findFirst().orElseThrow();
            BlockPos on = pos.relative(face);
            BlockState there = this.extras.get(on.asLong());
            BlockState above = this.extras.get(pos.above().asLong());
            boolean held = there != null ? there.isSolidRender() || there.hasProperty(BlockStateProperties.DISTANCE)
                : this.inside(on.getX(), on.getZ()) && on.getY() <= this.topOf(on.getX(), on.getZ());
            if (!held && (above == null || !above.is(Blocks.VINE) || !above.getValue(PipeBlock.PROPERTY_BY_DIRECTION.get(face)))) {
                this.extras.remove(key);
            }
        }
    }

    /** Leaves and vines: a trunk may go through them. */
    private static boolean soft(BlockState s) {
        return s.hasProperty(BlockStateProperties.DISTANCE) || s.is(Blocks.VINE) || s.is(Blocks.MOSS_CARPET);
    }

    /** Can this stand here? */
    private boolean fits(Growth kind, int x, int z) {
        if (this.atWater(x, z, kind == Growth.PALM ? 0.8 : 2)) {
            return false;
        }
        switch (kind) {
            case CACTUS:
                return this.sandy(x, z) && this.steep(x, z) == 0;
            case BAMBOO:
                return this.soil(x, z);
            case LOG: {
                int y = this.topOf(x, z);
                for (int dx = -kind.wide; dx <= kind.wide; dx++) {
                    if (this.topOf(x + dx, z) != y || this.topOf(x, z + dx) != y) {
                        return false;
                    }
                }
                return true;
            }
            case BOULDER, MOSSY_BOULDER, ICE_SPIKE, HOODOO, CRYSTAL, BASALT:
                return this.steep(x, z) <= 2;
            default:
                return this.steep(x, z) <= 2 && (this.soil(x, z) || this.sandy(x, z) || this.skin[this.index(x, z)].is(Blocks.MUD));
        }
    }

    /** A cactus with something next to any part of it would break. */
    private boolean tight(BlockPos pos) {
        for (int y = pos.getY(); y <= pos.getY() + 3; y++) {
            BlockState part = this.extras.get(BlockPos.asLong(pos.getX(), y, pos.getZ()));
            if (part == null || !part.is(Blocks.CACTUS)) {
                break;
            }
            for (Direction side : Direction.Plane.HORIZONTAL) {
                int x = pos.getX() + side.getStepX();
                int z = pos.getZ() + side.getStepZ();
                if (this.topOf(x, z) >= y || this.extras.containsKey(BlockPos.asLong(x, y, z))) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Grass, flowers, sugar cane at the water, and snow. */
    private void plants(RandomSource random) {
        for (int x = -this.radius; x <= this.radius; x++) {
            for (int z = -this.radius; z <= this.radius; z++) {
                if (Math.hypot(x, z) > this.radius - 1) {
                    if (this.inside(x, z) && this.land(x, z).snowy()) {
                        this.snow(x, z);
                    }
                    continue;
                }
                Land land = this.land(x, z);
                int y = this.topOf(x, z) + 1;
                // the starter house's path comes here later and only clears the bottom block: nothing tall may grow
                boolean path = this.village != null ? this.village.keeps(x, z, 0) : z == 0 && x >= this.houseX - 10 && x <= this.houseX - 6;
                if (path || this.extras.containsKey(BlockPos.asLong(x, y, z)) || this.besideCactus(x, y, z)) {
                    continue;
                }
                if (land.snowy()) {
                    this.snow(x, z);
                    continue;
                }
                if (this.cane(x, y, z) && random.nextInt(5) == 0) {
                    for (int i = 1 + random.nextInt(3); i > 0; i--) {
                        this.put(x, y + i - 1, z, Blocks.SUGAR_CANE.defaultBlockState());
                    }
                    continue;
                }
                if (random.nextInt(100) >= land.green || Math.hypot(x, z) < 3 || this.village == null && this.atHouse(x, z, 5)) {
                    continue;
                }
                // flowers of one kind stand together
                double n = this.patches.getValue(x / 7.0 + 90, z / 7.0) * 0.5 + 0.5;
                int pick = random.nextInt(3) > 0 ? (int) (n * land.plants.length) : random.nextInt(land.plants.length);
                this.plant(land.plants[Math.clamp(pick, 0, land.plants.length - 1)], x, y, z, random);
            }
        }
    }

    private void plant(String id, int x, int y, int z, RandomSource random) {
        BlockState s = PlanetType.block(id);
        boolean dry = id.equals("dead_bush") || id.endsWith("_dry_grass");
        boolean shade = id.endsWith("_mushroom"); // in daylight they only stay on these two
        BlockState on = this.skin[this.index(x, z)];
        if (shade ? !on.is(Blocks.PODZOL) && !on.is(Blocks.MYCELIUM) : !this.soil(x, z) && !(dry && (this.sandy(x, z) || on.is(Blocks.TERRACOTTA)))) {
            return;
        }
        boolean nether = id.startsWith("warped_") || id.equals("nether_sprouts");
        if (on.is(Blocks.WARPED_NYLIUM) && !nether) {
            return; // only their own plants stay there
        }
        if (id.equals("melon") && random.nextInt(6) > 0) {
            return;
        }
        if (s.hasProperty(BlockStateProperties.FLOWER_AMOUNT)) {
            s = s.setValue(BlockStateProperties.FLOWER_AMOUNT, 1 + random.nextInt(4));
        } else if (s.hasProperty(BlockStateProperties.SEGMENT_AMOUNT)) {
            s = s.setValue(BlockStateProperties.SEGMENT_AMOUNT, 1 + random.nextInt(4));
        } else if (s.hasProperty(BlockStateProperties.AGE_3)) {
            s = s.setValue(BlockStateProperties.AGE_3, 2 + random.nextInt(2)); // berries to eat
        }
        if (s.hasProperty(BlockStateProperties.HORIZONTAL_FACING)) {
            s = s.setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.Plane.HORIZONTAL.getRandomDirection(random));
        }
        if (s.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)) {
            if (this.extras.containsKey(BlockPos.asLong(x, y + 1, z))) {
                return;
            }
            this.put(x, y + 1, z, s.setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.UPPER));
            s = s.setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.LOWER);
        }
        this.put(x, y, z, s);
    }

    /** Anything put next to a cactus (also a flower as tall as two blocks) would break it. */
    private boolean besideCactus(int x, int y, int z) {
        for (Direction side : Direction.Plane.HORIZONTAL) {
            for (int up = 0; up <= 1; up++) {
                BlockState next = this.extras.get(BlockPos.asLong(x + side.getStepX(), y + up, z + side.getStepZ()));
                if (next != null && next.is(Blocks.CACTUS)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Sugar cane needs water right next to the block it stands on. */
    private boolean cane(int x, int y, int z) {
        if (!this.atWater(x, z, 3) || !this.soil(x, z) && !this.sandy(x, z) || this.skin[this.index(x, z)].is(Blocks.WARPED_NYLIUM)) {
            return false;
        }
        for (Direction side : Direction.Plane.HORIZONTAL) {
            BlockState next = this.extras.get(BlockPos.asLong(x + side.getStepX(), y - 1, z + side.getStepZ()));
            if (next != null && next.is(Blocks.WATER)) {
                return true;
            }
        }
        return false;
    }

    private void snow(int x, int z) {
        int i = this.index(x, z);
        long above = BlockPos.asLong(x, this.tops[i] + 1, z);
        if (this.skin[i].hasProperty(BlockStateProperties.SNOWY) && !this.extras.containsKey(above) && !this.atHouse(x, z, 3)) {
            this.extras.put(above, Blocks.SNOW.defaultBlockState());
            this.skin[i] = this.skin[i].setValue(BlockStateProperties.SNOWY, true);
        }
    }

    // ------------------------------------------------------------------ what's where

    @Override
    BlockState at(int x, int worldY, int z) {
        int y = worldY - Planet.CENTER_Y;
        BlockState extra = this.extras.get(BlockPos.asLong(x, y, z));
        if (extra != null) {
            return extra.isAir() ? null : extra;
        }
        if (!this.inside(x, z)) {
            return null;
        }
        int i = this.index(x, z);
        int top = this.tops[i];
        int bottom = this.bottom(x, z);
        if (y > top || y < bottom) {
            return null;
        }
        double core = Math.sqrt(x * x + (y + CORE) * (y + CORE) + z * z);
        if (core < 4.5) {
            return Blocks.LAVA.defaultBlockState();
        } else if (core < 6) {
            return Blocks.OBSIDIAN.defaultBlockState();
        } else if (core < 7.5) {
            return (x + y + z & 1) == 0 ? Blocks.MAGMA_BLOCK.defaultBlockState() : Blocks.BLACKSTONE.defaultBlockState();
        }
        int depth = top - y;
        if (depth == 0) {
            return this.skin[i];
        }
        Land land = this.lands.get(this.where[i]);
        if (depth <= 3) {
            // the bottom of a lake and a beach go one deeper, then it's rock that holds them
            return land.banded() ? Growth.band(y) : depth == 1 && land == Land.DUNES ? this.skin[i] : this.under[this.where[i]];
        }
        if (this.hollow(x, y, z, i, top, bottom)) {
            return this.dressed(land.cave, x, y, z, i, top, bottom);
        }
        byte n = this.ores.get(BlockPos.asLong(x, y, z));
        if (n >= 0) {
            return PlanetType.block(depth > DEEP ? IslandShape.ORES[n].deep() : IslandShape.ORES[n].block());
        }
        if (land.cave != Land.Cave.BARE && depth > CAVES) {
            BlockState s = this.wall(land.cave, x, y, z, i, top, bottom);
            if (s != null) {
                return s;
            }
        }
        if (land.banded() && depth <= 14) {
            return Growth.band(y);
        }
        if (depth > DEEP) {
            return Blocks.DEEPSLATE.defaultBlockState();
        }
        double patch = this.patches.getValue(x / 11.0, y / 11.0, z / 11.0);
        if (patch > 0.72 && y > bottom + 1 && this.holds(x, y - 1, z, i, top, bottom)) { // or it would fall into the cave below
            return Blocks.GRAVEL.defaultBlockState();
        }
        if (patch < -0.66) {
            return switch (this.where[i] % 4) {
                case 0 -> Blocks.ANDESITE.defaultBlockState();
                case 1 -> Blocks.GRANITE.defaultBlockState();
                case 2 -> Blocks.DIORITE.defaultBlockState();
                default -> Blocks.TUFF.defaultBlockState();
            };
        }
        return Blocks.STONE.defaultBlockState();
    }

    /** Is this in a cave? */
    private boolean hollow(int x, int y, int z, int i, int top, int bottom) {
        int depth = top - y;
        if (depth <= CAVES || y - bottom <= 4 || y > this.caves[i] || depth < 10 && this.atHouse(x, z, 7)
            || x * x + (y + CORE) * (y + CORE) + z * z <= 100) {
            return false;
        }
        return Math.abs(this.caveA.getValue(x / 22.0, y / 14.0, z / 22.0)) < 0.13 && Math.abs(this.caveB.getValue(x / 22.0, y / 14.0, z / 22.0)) < 0.13;
    }

    /** Is there rock here for something to stand on or hang from? */
    private boolean holds(int x, int y, int z, int i, int top, int bottom) {
        BlockState extra = this.extras.get(BlockPos.asLong(x, y, z));
        return extra != null ? extra.isSolidRender() : !this.hollow(x, y, z, i, top, bottom);
    }

    /** What's in the open part of a cave: nothing, or something that stands or hangs there. */
    private BlockState dressed(Land.Cave cave, int x, int y, int z, int i, int top, int bottom) {
        if (cave == Land.Cave.BARE || cave == Land.Cave.FROZEN) {
            return null;
        }
        int roll = roll(x, y, z);
        if (roll >= 30) {
            return null; // before looking for the floor: most of a cave is empty
        }
        boolean floor = this.holds(x, y - 1, z, i, top, bottom);
        boolean ceiling = this.holds(x, y + 1, z, i, top, bottom);
        if (floor == ceiling) {
            return null;
        }
        return switch (cave) {
            case LUSH -> floor ? this.mossy(x, y - 1, z) ? roll < 14 ? Blocks.MOSS_CARPET.defaultBlockState() : roll < 22 ? Blocks.SHORT_GRASS.defaultBlockState() : roll < 25 ? Blocks.AZALEA.defaultBlockState() : null : null
                : roll < 9 ? Blocks.CAVE_VINES.defaultBlockState().setValue(BlockStateProperties.BERRIES, true).setValue(BlockStateProperties.AGE_25, 25) : null;
            case DRIPSTONE -> roll < 13 ? Blocks.POINTED_DRIPSTONE.defaultBlockState().setValue(BlockStateProperties.VERTICAL_DIRECTION, floor ? Direction.UP : Direction.DOWN) : null;
            case CRYSTAL -> floor && this.mossy(x, y - 1, z) && roll < 12 ? Blocks.AMETHYST_CLUSTER.defaultBlockState().setValue(BlockStateProperties.FACING, Direction.UP) : null;
            case SHROOMS -> floor && this.mossy(x, y - 1, z) && roll < 16 ? (roll < 8 ? Blocks.RED_MUSHROOM : Blocks.BROWN_MUSHROOM).defaultBlockState() : null;
            default -> null;
        };
    }

    /** The rock right below or above a cave of this kind, or null when it's like any other. */
    private BlockState wall(Land.Cave cave, int x, int y, int z, int i, int top, int bottom) {
        if (this.open(x, y + 1, z, i, top, bottom)) {
            boolean soft = this.mossy(x, y, z);
            return switch (cave) {
                case LUSH -> soft ? Blocks.MOSS_BLOCK.defaultBlockState() : null;
                case DRIPSTONE -> soft ? Blocks.DRIPSTONE_BLOCK.defaultBlockState() : null;
                case FROZEN -> soft ? Blocks.PACKED_ICE.defaultBlockState() : Blocks.SNOW_BLOCK.defaultBlockState();
                case SHROOMS -> soft ? Blocks.MYCELIUM.defaultBlockState() : null;
                case CRYSTAL -> soft ? Blocks.CALCITE.defaultBlockState() : null;
                case EMBER -> soft ? (roll(x, y, z) < 8 ? Blocks.MAGMA_BLOCK : Blocks.BLACKSTONE).defaultBlockState() : null;
                default -> null;
            };
        }
        if (cave == Land.Cave.CRYSTAL && roll(x, y, z) < 25 && this.open(x, y - 1, z, i, top, bottom)) {
            return (roll(x, y, z) < 3 ? Blocks.SEA_LANTERN : Blocks.AMETHYST_BLOCK).defaultBlockState();
        }
        if ((cave == Land.Cave.SHROOMS || cave == Land.Cave.EMBER) && roll(x, y, z) < 5 && this.open(x, y - 1, z, i, top, bottom)) {
            return Blocks.SHROOMLIGHT.defaultBlockState();
        }
        return cave == Land.Cave.FROZEN && this.mossy(x, y, z) && this.open(x, y - 1, z, i, top, bottom) ? Blocks.PACKED_ICE.defaultBlockState() : null;
    }

    private boolean open(int x, int y, int z, int i, int top, int bottom) {
        return !this.extras.containsKey(BlockPos.asLong(x, y, z)) && this.hollow(x, y, z, i, top, bottom);
    }

    /** Is this cave floor one of its kind (moss, mycelium, ice) and not bare rock or ore? */
    private boolean mossy(int x, int y, int z) {
        long key = BlockPos.asLong(x, y, z);
        return !this.ores.containsKey(key) && !this.extras.containsKey(key) && this.patches.getValue(x / 8.0 - 60, y / 8.0, z / 8.0) > -0.35;
    }

    /** A number from 0 to 99 that's always the same for this block. */
    private static int roll(int x, int y, int z) {
        long h = BlockPos.asLong(x, y, z) * 0x9E3779B97F4A7C15L;
        h = (h ^ h >>> 30) * 0xBF58476D1CE4E5B9L;
        return (int) Math.floorMod(h ^ h >>> 31, 100L);
    }

    @Override
    Map<String, Integer> oreCount() {
        Map<String, Integer> out = new HashMap<>();
        this.ores.long2ByteEntrySet().forEach(e -> {
            BlockPos pos = BlockPos.of(e.getLongKey());
            BlockState s = this.at(pos.getX(), pos.getY() + Planet.CENTER_Y, pos.getZ());
            IslandShape.Ore ore = IslandShape.ORES[e.getByteValue()];
            if (s != null && (s.is(PlanetType.block(ore.block()).getBlock()) || s.is(PlanetType.block(ore.deep()).getBlock()))) {
                out.merge(ore.id(), 1, Integer::sum);
            }
        });
        return out;
    }
}
