package dev.stone.solsmod.galaxy;

import it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoorHingeSide;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.levelgen.synth.SimplexNoise;

/**
 * A big planet: gently rolling land on top, a round belly of rock below, most of its ore close under the grass and a
 * little house to start in. Everything is made for the biggest size there is, and a smaller planet shows less of it. So
 * a planet that was made bigger (before 1.93.1) only got new land around and below what was there.
 */
final class IslandShape extends PlanetShape {
    /** Ore veins on the biggest planet, about how many blocks each has, and how deep below the ground they are. This is all there'll ever be. */
    private record Ore(String id, String block, String deep, int veins, int size, int from, int to) {
        Ore(String id, int veins, int size, int from, int to) {
            this(id, id + "_ore", "deepslate_" + id + "_ore", veins, size, from, to);
        }
    }

    private static final Ore[] ORES = {
        new Ore("coal", 420, 12, 4, 24), new Ore("copper", 340, 11, 4, 24), new Ore("iron", 1280, 10, 4, 28),
        new Ore("redstone", 320, 8, 6, 32), new Ore("gold", 440, 7, 6, 32), new Ore("lapis", 120, 7, 6, 32),
        new Ore("quartz", "nether_quartz_ore", "nether_quartz_ore", 460, 8, 6, 34),
        new Ore("diamond", 240, 5, 9, 38), new Ore("emerald", 100, 3, 9, 34),
        new Ore("debris", "ancient_debris", "ancient_debris", 90, 3, 16, 46)
    };
    private static final int MAX = Planet.RADII[Planet.RADII.length - 1];
    private static final int WIDE = MAX * 2 + 1;
    private static final int POND = 8;
    /** Deeper than this below the ground it's deepslate. */
    private static final int DEEP = 28;
    /** How far below the planet's middle its hot core sits. */
    private static final int CORE = 12;
    /** On an upgraded old planet: so many blocks until the new land is as high as elsewhere. */
    private static final int SLOPE = 40;

    private final int radius;
    /** The small planet this one was before it was upgraded, which stays as it is, or null. */
    private final BallShape old;
    private final int oldRadius;
    private final short[] tops = new short[WIDE * WIDE];
    private final Long2ObjectOpenHashMap<BlockState> extras = new Long2ObjectOpenHashMap<>();
    private final Long2ByteOpenHashMap ores = new Long2ByteOpenHashMap();
    private final Map<BlockPos, CompoundTag> chests = new HashMap<>();
    private final SimplexNoise caveA;
    private final SimplexNoise caveB;
    private final SimplexNoise patches;
    private final BlockState ground;
    private final BlockState under;
    private final int pondX;
    private final int pondZ;
    private final int pondY;
    private final int houseX;
    private final int houseY;

    IslandShape(Planet planet, int radius, int oldRadius) {
        this.radius = radius;
        this.oldRadius = oldRadius;
        this.old = oldRadius > 0 ? new BallShape(planet, oldRadius) : null;
        this.ground = PlanetType.block(planet.type.ground);
        this.under = PlanetType.block(planet.type.under);
        this.ores.defaultReturnValue((byte) -1);
        RandomSource random = RandomSource.create(planet.seed ^ 0x5D1A9E7L);
        SimplexNoise hills = new SimplexNoise(random);
        this.caveA = new SimplexNoise(random);
        this.caveB = new SimplexNoise(random);
        this.patches = new SimplexNoise(random);
        this.houseX = this.old == null ? 13 : oldRadius + 13; // a few steps from where people land, or on the first new land
        this.houseY = (int) Math.round(this.height(hills, this.houseX - 6, 0));
        for (int x = -MAX; x <= MAX; x++) {
            for (int z = -MAX; z <= MAX; z++) {
                int was = this.old == null ? Integer.MIN_VALUE : this.old.top(x, z);
                int fromHouse = Math.max(Math.abs(x - this.houseX), Math.abs(z));
                double h = Mth.lerp(Math.clamp((fromHouse - 5) / 6.0, 0.0, 1.0), this.houseY, this.height(hills, x, z));
                this.tops[index(x, z)] = (short) (was != Integer.MIN_VALUE ? was - Planet.CENTER_Y : Math.round(h));
            }
        }
        double angle = Math.toRadians(75 + random.nextDouble() * 210); // never on the house's side
        this.pondX = (int) Math.round(Math.cos(angle) * 33);
        this.pondZ = (int) Math.round(Math.sin(angle) * 33);
        this.pondY = this.old == null ? this.dig(random) : 0; // the old planet has its own
        this.veins(random);
        this.plants(planet.type, random);
        if (planet.house == 0) {
            this.house(planet.type);
        } else {
            this.cottage(planet.type);
        }
    }

    private static int index(int x, int z) {
        return (x + MAX) * WIDE + z + MAX;
    }

    /** How high the land is on average this far from the middle: a little lower towards the rim. */
    private static double dome(double d) {
        return 26 - 20 * (d / MAX) * (d / MAX);
    }

    private double height(SimplexNoise hills, int x, int z) {
        double d = Math.hypot(x, z);
        double h = dome(d) + hills.getValue(x / 34.0, z / 34.0) * 5 + hills.getValue(x / 11.0, z / 11.0) * 1.2;
        if (this.old == null) {
            return h;
        }
        double t = Math.clamp((d - this.oldRadius) / SLOPE, 0.0, 1.0); // the old planet's rim is much lower
        return Mth.lerp(t * t * (3 - 2 * t), 1, h);
    }

    private boolean inside(int x, int z) {
        return x * x + z * z <= (this.radius + 0.5) * (this.radius + 0.5);
    }

    private int topOf(int x, int z) {
        return this.tops[index(x, z)];
    }

    /** The planet's lowest block in this column, relative to the middle. The bigger the planet, the lower, everywhere. */
    private int bottom(int x, int z) {
        double half = Math.sqrt(Math.max(0, (this.radius + 0.5) * (this.radius + 0.5) - x * x - z * z));
        int b = Math.min((int) Math.round(dome(this.radius) - 5 - half * 0.8), this.topOf(x, z) - 4);
        return this.old == null ? b : Math.min(b, this.old.bottom(x, z));
    }

    @Override
    int top(int x, int z) {
        return this.inside(x, z) ? Planet.CENTER_Y + this.topOf(x, z) : Integer.MIN_VALUE;
    }

    @Override
    boolean covers(int x, int worldY, int z) {
        int y = worldY - Planet.CENTER_Y;
        return this.inside(x, z) && y <= this.topOf(x, z) && y >= this.bottom(x, z) || this.extras.containsKey(BlockPos.asLong(x, y, z))
            || this.old != null && this.old.covers(x, worldY, z);
    }

    // ------------------------------------------------------------------ making it

    /** The pond: as low as the lowest ground around it, so it never runs out. */
    private int dig(RandomSource random) {
        int water = Integer.MAX_VALUE;
        for (int x = -POND - 1; x <= POND + 1; x++) {
            for (int z = -POND - 1; z <= POND + 1; z++) {
                if (x * x + z * z <= (POND + 1.5) * (POND + 1.5)) {
                    water = Math.min(water, this.topOf(this.pondX + x, this.pondZ + z));
                }
            }
        }
        double in = POND - 2;
        for (int x = -POND; x <= POND; x++) {
            for (int z = -POND; z <= POND; z++) {
                double d = Math.hypot(x, z);
                if (d > POND) {
                    continue;
                }
                int wx = this.pondX + x;
                int wz = this.pondZ + z;
                if (d > in) {
                    this.tops[index(wx, wz)] = (short) water; // the bank
                    this.put(wx, water, wz, Blocks.SAND.defaultBlockState());
                    this.put(wx, water - 1, wz, Blocks.SAND.defaultBlockState());
                    this.put(wx, water - 2, wz, Blocks.SANDSTONE.defaultBlockState());
                    boolean wet = Math.hypot(x + 1, z) <= in || Math.hypot(x - 1, z) <= in || Math.hypot(x, z + 1) <= in || Math.hypot(x, z - 1) <= in;
                    if (random.nextInt(4) == 0 && wet) {
                        for (int y = 1 + random.nextInt(2) + 1; y > 0; y--) {
                            this.put(wx, water + y, wz, Blocks.SUGAR_CANE.defaultBlockState());
                        }
                    }
                    continue;
                }
                int depth = d < 3.5 ? 3 : 2;
                this.tops[index(wx, wz)] = (short) (water - depth);
                this.put(wx, water - depth, wz, random.nextInt(3) == 0 ? Blocks.CLAY.defaultBlockState() : Blocks.SAND.defaultBlockState());
                this.put(wx, water - depth - 1, wz, Blocks.SANDSTONE.defaultBlockState());
                for (int y = 0; y < depth; y++) {
                    this.put(wx, water - y, wz, Blocks.WATER.defaultBlockState());
                }
            }
        }
        return water;
    }

    private void put(int x, int y, int z, BlockState s) {
        this.extras.put(BlockPos.asLong(x, y, z), s);
    }

    private void veins(RandomSource random) {
        for (byte n = 0; n < ORES.length; n++) {
            Ore ore = ORES[n];
            for (int v = 0; v < ore.veins(); v++) {
                double d = Math.sqrt(random.nextDouble()) * MAX;
                double turn = random.nextDouble() * Math.PI * 2;
                int x = (int) Math.round(Math.cos(turn) * d);
                int z = (int) Math.round(Math.sin(turn) * d);
                int y = (Math.hypot(x, z) > MAX ? 0 : this.topOf(x, z)) - ore.from() - random.nextInt(ore.to() - ore.from() + 1);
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

    private boolean atHouse(int x, int z, int around) {
        return Math.max(Math.abs(x - this.houseX), Math.abs(z)) <= around;
    }

    private boolean atPond(int x, int z, int around) {
        return this.old == null && Math.hypot(x - this.pondX, z - this.pondZ) < POND + around;
    }

    private void plants(PlanetType type, RandomSource random) {
        BlockState log = PlanetType.block(type.wood + "_log");
        BlockState leaves = PlanetType.block(type.wood + "_leaves");
        Map<BlockPos, BlockState> grown = new HashMap<>();
        int trees = type.trees * 8;
        for (int tries = 0, placed = 0; tries < trees * 12 && placed < trees; tries++) {
            int x = random.nextInt(WIDE) - MAX;
            int z = random.nextInt(WIDE) - MAX;
            double d = Math.hypot(x, z);
            if (d < 6 || onRim(d) || d < this.oldRadius + 4 || this.atHouse(x, z, 8) || this.atPond(x, z, 2) || this.crowded(grown, x, z)) {
                continue;
            }
            placed++;
            Map<BlockPos, BlockState> one = new LinkedHashMap<>();
            tree(type, log, leaves, one, new BlockPos(x, this.topOf(x, z) + 1, z), random);
            one.forEach(grown::putIfAbsent);
            if (d <= this.radius - 3) {
                one.forEach((pos, s) -> this.extras.merge(pos.asLong(), s, (a, b) -> a == log ? a : b == log ? b : a));
            }
        }
        BlockState plant = PlanetType.block(type.plant);
        BlockState extra = PlanetType.block(type.extra);
        for (int x = -MAX; x <= MAX; x++) {
            for (int z = -MAX; z <= MAX; z++) {
                int roll = random.nextInt(100); // also where nothing grows, so a bigger planet has the same ones here
                double d = Math.hypot(x, z);
                if (d > this.radius - 1 || d < 3 || this.old != null && d < this.oldRadius + 2 || this.atHouse(x, z, 5) || this.atPond(x, z, 1) || type == PlanetType.ICE) {
                    continue;
                }
                int y = this.topOf(x, z) + 1;
                if (roll < (type == PlanetType.DESERT ? 2 : 16)) {
                    this.extras.putIfAbsent(BlockPos.asLong(x, y, z), plant);
                } else if (roll == 99 && (type != PlanetType.DESERT || this.roomForCactus(x, y, z))) {
                    this.extras.putIfAbsent(BlockPos.asLong(x, y, z), extra);
                }
            }
        }
    }

    /** Too close to where a planet of any size ends for a tree: it would only come once people may have built there. */
    private static boolean onRim(double d) {
        for (int r : Planet.RADII) {
            if (d > r - 3 && d <= r + 0.5) {
                return true;
            }
        }
        return d > MAX;
    }

    private boolean roomForCactus(int x, int y, int z) {
        for (Direction side : Direction.Plane.HORIZONTAL) {
            int nx = x + side.getStepX();
            int nz = z + side.getStepZ();
            if (this.extras.containsKey(BlockPos.asLong(nx, y, nz)) || !this.inside(nx, nz) || this.topOf(nx, nz) >= y) {
                return false;
            }
        }
        return true;
    }

    private boolean crowded(Map<BlockPos, BlockState> grown, int x, int z) {
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                int top = Math.max(Math.abs(x + dx), Math.abs(z + dz)) <= MAX ? this.topOf(x + dx, z + dz) : 0;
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

    /** The plain house of before 1.97.1, which planets that already had one keep. */
    private void house(PlanetType type) {
        BlockState planks = PlanetType.block(type.wood + "_planks");
        BlockState log = PlanetType.block(type.wood + "_log");
        BlockState stairs = PlanetType.block(type.wood + "_stairs");
        BlockState pane = PlanetType.block("glass_pane");
        int f = this.houseY;
        for (int x = -3; x <= 3; x++) {
            for (int z = -3; z <= 3; z++) {
                boolean corner = Math.abs(x) == 3 && Math.abs(z) == 3;
                boolean wall = Math.abs(x) == 3 || Math.abs(z) == 3;
                this.home(x, f, z, corner ? log : planks);
                for (int y = 1; wall && y <= 3; y++) {
                    this.home(x, f + y, z, corner ? log : planks);
                }
                if (Math.abs(x) == 3) {
                    for (int y = 4; y <= 6 - Math.abs(z); y++) {
                        this.home(x, f + y, z, planks); // the gable
                    }
                }
            }
        }
        for (int x = -4; x <= 4; x++) {
            for (int i = 0; i < 4; i++) {
                this.home(x, f + 3 + i, i - 4, stairs.setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.SOUTH));
                this.home(x, f + 3 + i, 4 - i, stairs.setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH));
            }
            this.home(x, f + 7, 0, planks);
        }
        for (int i = -1; i <= 1; i++) {
            BlockState along = pane.setValue(BlockStateProperties.EAST, true).setValue(BlockStateProperties.WEST, true);
            this.home(i, f + 2, -3, along);
            this.home(i, f + 2, 3, along);
            this.home(3, f + 2, i, pane.setValue(BlockStateProperties.NORTH, true).setValue(BlockStateProperties.SOUTH, true));
        }
        BlockState door = PlanetType.block(type.wood + "_door").setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.EAST).setValue(BlockStateProperties.DOOR_HINGE, DoorHingeSide.LEFT);
        this.home(-3, f + 1, 0, door.setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.LOWER));
        this.home(-3, f + 2, 0, door.setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.UPPER));
        BlockState torch = Blocks.WALL_TORCH.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.WEST);
        this.home(-4, f + 2, -1, torch);
        this.home(-4, f + 2, 1, torch);
        this.home(0, f + 6, 0, Blocks.LANTERN.defaultBlockState().setValue(BlockStateProperties.HANGING, true));
        BlockState bed = PlanetType.block("red_bed").setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.EAST);
        this.home(1, f + 1, -2, bed.setValue(BlockStateProperties.BED_PART, BedPart.FOOT));
        this.home(2, f + 1, -2, bed.setValue(BlockStateProperties.BED_PART, BedPart.HEAD));
        this.home(2, f + 1, 0, Blocks.CRAFTING_TABLE.defaultBlockState());
        this.home(2, f + 1, 1, Blocks.FURNACE.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.WEST));
        this.home(2, f + 1, 2, Blocks.CHEST.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.WEST));
        this.fill(f, type);
    }

    /** What a cottage is built of: its walls, the beams in its corners, its roof (stairs, slab and full block) and the stone under it. */
    private record Style(String wall, String beam, String roof, String ridge, String stone) {
        static Style of(PlanetType type) {
            return switch (type) {
                case TERRA -> new Style("oak_planks", "stripped_oak_log", "dark_oak", "dark_oak_planks", "cobblestone");
                case FOREST -> new Style("birch_planks", "dark_oak_log", "dark_oak", "dark_oak_planks", "stone_bricks");
                case TAIGA -> new Style("spruce_planks", "spruce_log", "deepslate_tile", "deepslate_tiles", "cobblestone");
                case ICE -> new Style("spruce_planks", "stripped_spruce_log", "dark_prismarine", "dark_prismarine", "stone_bricks");
                case DESERT -> new Style("smooth_sandstone", "stripped_acacia_log", "acacia", "acacia_planks", "cut_sandstone");
                case SAVANNA -> new Style("acacia_planks", "acacia_log", "spruce", "spruce_planks", "cobblestone");
                case JUNGLE -> new Style("jungle_planks", "stripped_jungle_log", "mangrove", "mangrove_planks", "mossy_cobblestone");
                case BLOSSOM -> new Style("white_terracotta", "cherry_log", "cherry", "cherry_planks", "stone_bricks");
            };
        }
    }

    /**
     * A cottage with a porch, a chimney that smokes and a path to where people land. Inside: a bed, a furnace, a workbench and
     * a chest. Nothing gets updated when a planet is made, so panes are told here what they join.
     */
    private void cottage(PlanetType type) {
        Style style = Style.of(type);
        BlockState wall = PlanetType.block(style.wall);
        BlockState beam = PlanetType.block(style.beam);
        BlockState stone = PlanetType.block(style.stone);
        BlockState floor = PlanetType.block(type.wood + "_planks");
        BlockState stairs = PlanetType.block(style.roof + "_stairs");
        BlockState slab = PlanetType.block(style.roof + "_slab");
        BlockState ridge = PlanetType.block(style.ridge);
        BlockState fence = PlanetType.block(type.wood + "_fence");
        BlockState hedge = PlanetType.block(type.wood + "_leaves").setValue(BlockStateProperties.PERSISTENT, true);
        BlockState shutter = PlanetType.block(type.wood + "_trapdoor").setValue(BlockStateProperties.OPEN, true);
        BlockState pane = PlanetType.block("glass_pane");
        BlockState front = pane.setValue(BlockStateProperties.NORTH, true).setValue(BlockStateProperties.SOUTH, true);
        BlockState side = pane.setValue(BlockStateProperties.EAST, true).setValue(BlockStateProperties.WEST, true);
        int f = this.houseY;

        // the floor on a stone footing, then the walls with a beam in every corner
        for (int x = -3; x <= 3; x++) {
            for (int z = -3; z <= 3; z++) {
                boolean outer = Math.abs(x) == 3 || Math.abs(z) == 3;
                boolean corner = Math.abs(x) == 3 && Math.abs(z) == 3;
                this.home(x, f, z, outer ? stone : floor);
                for (int y = 1; outer && y <= 4; y++) {
                    this.home(x, f + y, z, corner ? beam : y == 1 ? stone : wall);
                }
                if (Math.abs(x) == 3) {
                    for (int y = 5; y <= 7 - Math.abs(z); y++) {
                        this.home(x, f + y, z, wall); // the gable
                    }
                }
            }
        }
        // the roof, over the walls by one block all round
        for (int x = -4; x <= 4; x++) {
            for (int i = 0; i < 4; i++) {
                this.home(x, f + 4 + i, i - 4, stairs.setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.SOUTH));
                this.home(x, f + 4 + i, 4 - i, stairs.setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH));
            }
            this.home(x, f + 8, 0, ridge);
        }
        // windows: three wide and two high with shutters and a hedge on both sides, small ones front and back and one up in the front gable
        for (int z : new int[] {-3, 3}) {
            Direction out = z < 0 ? Direction.NORTH : Direction.SOUTH;
            for (int x = -1; x <= 1; x++) {
                this.home(x, f + 2, z, side);
                this.home(x, f + 3, z, side);
                this.home(x, f, z + out.getStepZ(), this.ground);
                this.home(x, f + 1, z + out.getStepZ(), hedge);
            }
            for (int x : new int[] {-2, 2}) {
                this.home(x, f + 2, z + out.getStepZ(), shutter.setValue(BlockStateProperties.HORIZONTAL_FACING, out));
                this.home(x, f + 3, z + out.getStepZ(), shutter.setValue(BlockStateProperties.HORIZONTAL_FACING, out));
            }
        }
        for (int x : new int[] {-3, 3}) {
            this.home(x, f + 2, -2, front);
            this.home(x, f + 2, 2, front);
        }
        this.home(-3, f + 6, 0, front); // only in the front gable: the chimney is against the back one
        // the porch
        for (int z = -2; z <= 2; z++) {
            for (int x = -5; x <= -4; x++) {
                this.home(x, f, z, floor);
                this.home(x, f + 3, z, slab);
            }
        }
        for (int z : new int[] {-2, 2}) {
            this.home(-5, f + 1, z, fence);
            this.home(-5, f + 2, z, fence);
            this.home(-4, f + 2, z, Blocks.LANTERN.defaultBlockState().setValue(BlockStateProperties.HANGING, true));
        }
        // the chimney at the back, wider at the bottom, with a fire on top for the smoke
        for (int y = 1; y <= 9; y++) {
            this.home(4, f + y, 0, stone);
        }
        for (int z = -1; z <= 1; z++) {
            this.home(4, f, z, stone);
            this.home(4, f + 1, z, stone);
        }
        this.home(4, f + 10, 0, Blocks.CAMPFIRE.defaultBlockState());

        BlockState door = PlanetType.block(type.wood + "_door").setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.EAST).setValue(BlockStateProperties.DOOR_HINGE, DoorHingeSide.LEFT);
        this.home(-3, f + 1, 0, door.setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.LOWER));
        this.home(-3, f + 2, 0, door.setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.UPPER));
        BlockState torch = Blocks.WALL_TORCH.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.WEST);
        this.home(-4, f + 2, -1, torch);
        this.home(-4, f + 2, 1, torch);

        // inside: a beam with a lantern under it, a rug, the bed, and along the back what they work with
        for (int z = -2; z <= 2; z++) {
            this.home(0, f + 4, z, beam.setValue(BlockStateProperties.AXIS, Direction.Axis.Z));
        }
        this.home(0, f + 3, 0, Blocks.LANTERN.defaultBlockState().setValue(BlockStateProperties.HANGING, true));
        BlockState rug = PlanetType.block("red_carpet");
        for (int x = -2; x <= 0; x++) {
            for (int z = -1; z <= 0; z++) {
                this.home(x, f + 1, z, rug);
            }
        }
        BlockState bed = PlanetType.block("red_bed").setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.EAST);
        this.home(1, f + 1, -2, bed.setValue(BlockStateProperties.BED_PART, BedPart.FOOT));
        this.home(2, f + 1, -2, bed.setValue(BlockStateProperties.BED_PART, BedPart.HEAD));
        this.home(2, f + 1, 0, Blocks.FURNACE.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.WEST));
        this.home(2, f + 1, 1, Blocks.CRAFTING_TABLE.defaultBlockState());
        this.home(2, f + 1, 2, Blocks.CHEST.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.WEST));
        this.home(-2, f + 1, 2, Blocks.BOOKSHELF.defaultBlockState());
        this.home(-2, f + 2, 2, Blocks.POTTED_POPPY.defaultBlockState());
        this.fill(f, type);

        // the path to where people land, following the ground
        BlockState path = PlanetType.block(type == PlanetType.DESERT ? "smooth_sandstone" : "dirt_path");
        for (int x = this.houseX - 6; x >= this.houseX - 10; x--) {
            int top = this.topOf(x, 0);
            this.extras.remove(BlockPos.asLong(x, top + 1, 0)); // grass or a flower that grew there
            this.put(x, top, 0, path);
        }
    }

    /** The starter things in the chest. */
    private void fill(int f, PlanetType type) {
        CompoundTag chest = new CompoundTag();
        chest.putString("id", "minecraft:chest");
        chest.put("Items", items("bread", 16, "apple", 8, "carrot", 6, "potato", 6, type.wood + "_sapling", 6, "bone_meal", 16, "torch", 32, "bucket", 1, "sand", 32, "leather", 8, "stone_sword", 1));
        this.chests.put(new BlockPos(this.houseX + 2, f + 1, 2), chest);
    }

    private void home(int x, int y, int z, BlockState s) {
        this.put(this.houseX + x, y, z, s);
    }

    private static ListTag items(Object... idsAndCounts) {
        ListTag list = new ListTag();
        for (int i = 0; i < idsAndCounts.length; i += 2) {
            CompoundTag t = new CompoundTag();
            t.putByte("Slot", (byte) (i / 2));
            t.putString("id", "minecraft:" + idsAndCounts[i]);
            t.putInt("count", (Integer) idsAndCounts[i + 1]);
            list.add(t);
        }
        return list;
    }

    @Override
    CompoundTag inside(BlockPos relative) {
        CompoundTag t = this.chests.get(relative);
        return t == null ? null : t.copy();
    }

    // ------------------------------------------------------------------ what's where

    /** Is this rock an ore could be in? */
    static boolean rock(BlockState s) {
        return s != null && (s.is(Blocks.STONE) || s.is(Blocks.DEEPSLATE) || s.is(Blocks.ANDESITE));
    }

    @Override
    BlockState at(int x, int worldY, int z) {
        int y = worldY - Planet.CENTER_Y;
        long key = BlockPos.asLong(x, y, z);
        byte n = this.ores.get(key);
        if (this.old != null && this.old.covers(x, worldY, z)) {
            BlockState was = this.old.at(x, worldY, z);
            return n >= 0 && rock(was) ? PlanetType.block(was.is(Blocks.DEEPSLATE) ? ORES[n].deep() : ORES[n].block()) : was;
        }
        BlockState extra = this.extras.get(key);
        if (extra != null) {
            return extra;
        }
        if (!this.inside(x, z)) {
            return null;
        }
        int top = this.topOf(x, z);
        int bottom = this.bottom(x, z);
        if (y > top || y < bottom) {
            return null;
        }
        double core = this.old != null ? Double.MAX_VALUE : Math.sqrt(x * x + (y + CORE) * (y + CORE) + z * z);
        if (core < 4.5) {
            return Blocks.LAVA.defaultBlockState();
        } else if (core < 6) {
            return Blocks.OBSIDIAN.defaultBlockState();
        } else if (core < 7.5) {
            return (x + y + z & 1) == 0 ? Blocks.MAGMA_BLOCK.defaultBlockState() : Blocks.BLACKSTONE.defaultBlockState();
        }
        int depth = top - y;
        if (depth == 0) {
            return this.ground;
        }
        if (depth <= 3) {
            return this.under;
        }
        boolean open = depth > 5 && core > 10 && y - bottom > 4 && !(y > this.pondY - 8 && this.atPond(x, z, 2)) && !(depth < 10 && this.atHouse(x, z, 7));
        if (open && this.cave(x, y, z)) {
            return null;
        }
        if (n >= 0) {
            return PlanetType.block(depth > DEEP ? ORES[n].deep() : ORES[n].block());
        }
        if (depth > DEEP) {
            return Blocks.DEEPSLATE.defaultBlockState();
        }
        double patch = this.patches.getValue(x / 11.0, y / 11.0, z / 11.0);
        return patch > 0.72 ? Blocks.GRAVEL.defaultBlockState() : patch < -0.72 ? Blocks.ANDESITE.defaultBlockState() : Blocks.STONE.defaultBlockState();
    }

    private boolean cave(int x, int y, int z) {
        return Math.abs(this.caveA.getValue(x / 22.0, y / 14.0, z / 22.0)) < 0.13 && Math.abs(this.caveB.getValue(x / 22.0, y / 14.0, z / 22.0)) < 0.13;
    }

    @Override
    Map<String, Integer> oreCount() {
        Map<String, Integer> out = new HashMap<>();
        this.ores.long2ByteEntrySet().forEach(e -> {
            BlockPos pos = BlockPos.of(e.getLongKey());
            BlockState s = this.at(pos.getX(), pos.getY() + Planet.CENTER_Y, pos.getZ());
            Ore ore = ORES[e.getByteValue()];
            if (s != null && (s.is(block(ore.block())) || s.is(block(ore.deep())))) {
                out.merge(ore.id(), 1, Integer::sum);
            }
        });
        if (this.old != null) {
            this.old.oreCount().forEach((id, count) -> out.merge(id, count, Integer::sum));
        }
        return out;
    }

    private static Block block(String id) {
        return PlanetType.block(id).getBlock();
    }
}
