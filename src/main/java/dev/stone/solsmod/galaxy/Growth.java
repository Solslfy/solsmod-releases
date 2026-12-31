package dev.stone.solsmod.galaxy;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.PipeBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BambooLeaves;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

/** What stands on a planet's land: trees, giant mushrooms, boulders. Changing one changes the planets of galaxies that already exist. */
enum Growth {
    OAK(4, 2), BIG_OAK(7, 4), BUSH(3, 1), AZALEA(5, 2), BIRCH(4, 2), TALL_BIRCH(4, 2), SPRUCE(4, 3), TALL_SPRUCE(4, 3), GIANT_SPRUCE(7, 4),
    DARK_OAK(6, 4), ACACIA(6, 5), JUNGLE(5, 3), TALL_JUNGLE(9, 5), PALM(6, 5), SWAMP_OAK(6, 4), CHERRY(8, 5), BAMBOO(1, 0),
    RED_SHROOM(6, 2), BROWN_SHROOM(7, 3), CACTUS(4, 0), HOODOO(6, 2), ICE_SPIKE(6, 3), BOULDER(6, 2), MOSSY_BOULDER(7, 2), LOG(6, 5),
    // on the aliens' planets
    GLOWCAP(9, 5), SMALL_GLOWCAP(5, 3), SPORE_TREE(5, 3), CRYSTAL(6, 3), PRISM_TREE(6, 4), EMBER_TREE(7, 4), BASALT(5, 2);

    private static final String[] BANDS = {"terracotta", "orange_terracotta", "orange_terracotta", "terracotta", "yellow_terracotta", "terracotta",
        "red_terracotta", "red_terracotta", "terracotta", "white_terracotta", "light_gray_terracotta", "terracotta", "brown_terracotta", "orange_terracotta"};

    /** How far it stays from the next one, and how far it reaches from its middle at most. */
    final int apart;
    final int wide;

    Growth(int apart, int wide) {
        this.apart = apart;
        this.wide = wide;
    }

    /** The badlands' stripes at this height. */
    static BlockState band(int y) {
        return PlanetType.block(BANDS[Math.floorMod(y, BANDS.length)]);
    }

    /** Is it a tree, boulder or spike that reaches down to the ground on a slope? */
    boolean rooted() {
        return this != LOG && this != CACTUS && this != BAMBOO;
    }

    /** All its blocks, when it stands with its middle on `at`, the first block above the ground. */
    Map<BlockPos, BlockState> grow(BlockPos at, RandomSource random) {
        Shape s = new Shape(at, random);
        switch (this) {
            case OAK -> s.round("oak", 4 + random.nextInt(3));
            case BIRCH -> s.round("birch", 5 + random.nextInt(3));
            case TALL_BIRCH -> s.round("birch", 8 + random.nextInt(4));
            case AZALEA -> {
                s.trunk("oak", 3 + random.nextInt(2));
                s.ball(0, s.top, 0, 2.6, 1.7);
                s.leaves("azalea", "flowering_azalea");
            }
            case BUSH -> {
                s.trunk("oak", 1);
                s.ball(0, 1, 0, 1.5, 1.2);
                s.leaves("oak", "oak");
            }
            case BIG_OAK -> {
                s.trunk("oak", 7 + random.nextInt(3));
                s.ball(0, s.top, 0, 2.8, 2.2);
                for (Direction side : Direction.Plane.HORIZONTAL) {
                    int y = s.top - 1 - random.nextInt(3);
                    s.branch("oak", side, y, 2);
                    s.ball(side.getStepX() * 2, y + 1, side.getStepZ() * 2, 2.2, 1.6);
                }
                s.leaves("oak", "oak");
            }
            case SPRUCE, TALL_SPRUCE -> {
                int height = this == SPRUCE ? 6 + random.nextInt(4) : 10 + random.nextInt(5);
                s.trunk("spruce", height);
                s.cone(height, 2, this == SPRUCE ? 2.6 : 3.2);
                s.leaves("spruce", "spruce");
            }
            case GIANT_SPRUCE -> {
                int height = 14 + random.nextInt(5);
                s.thick("spruce", height);
                for (int x = 0; x <= 1; x++) {
                    for (int z = 0; z <= 1; z++) {
                        s.coneAt(x, z, height, height / 2 - 2, 3.2);
                    }
                }
                s.leaves("spruce", "spruce");
            }
            case DARK_OAK -> {
                int height = 6 + random.nextInt(3);
                s.thick("dark_oak", height);
                s.ball(0.5, height, 0.5, 4.3, 1.8);
                s.leaves("dark_oak", "dark_oak");
            }
            case ACACIA -> {
                Direction lean = Direction.Plane.HORIZONTAL.getRandomDirection(random);
                int height = 3 + random.nextInt(2);
                s.trunk("acacia", height);
                int x = 0;
                int z = 0;
                for (int i = 0; i < 2; i++) {
                    x += lean.getStepX();
                    z += lean.getStepZ();
                    s.log("acacia", x, height + i, z);
                }
                s.disc(x, height + 1, z, 3.2);
                s.disc(x, height + 2, z, 1.6);
                if (random.nextBoolean()) {
                    s.branch("acacia", lean.getOpposite(), height - 1, 2);
                    s.disc(-x, height, -z, 2.2);
                }
                s.leaves("acacia", "acacia");
            }
            case JUNGLE -> {
                s.trunk("jungle", 8 + random.nextInt(4));
                s.ball(0, s.top, 0, 3, 1.8);
                s.leaves("jungle", "jungle");
                s.vines(0.18, 0.12);
            }
            case TALL_JUNGLE -> {
                int height = 15 + random.nextInt(4);
                s.thick("jungle", height);
                s.ball(0.5, height, 0.5, 4.6, 2);
                Direction side = Direction.Plane.HORIZONTAL.getRandomDirection(random);
                s.branch("jungle", side, height - 6, 3);
                s.ball(side.getStepX() * 3, height - 5, side.getStepZ() * 3, 2.2, 1.4);
                s.leaves("jungle", "jungle");
                s.vines(0.2, 0.12);
            }
            case PALM -> {
                Direction lean = Direction.Plane.HORIZONTAL.getRandomDirection(random);
                int height = 6 + random.nextInt(3);
                int x = 0;
                int z = 0;
                for (int y = 0; y < height; y++) {
                    if (y == height - 4 || y == height - 2) {
                        x += lean.getStepX();
                        z += lean.getStepZ();
                        s.log("jungle", x, y - 1, z);
                    }
                    s.log("jungle", x, y, z);
                }
                s.leaf(x, height, z);
                for (Direction side : Direction.Plane.HORIZONTAL) {
                    Direction next = side.getClockWise();
                    for (int i = 1; i <= 3; i++) {
                        s.leaf(x + side.getStepX() * i, height - (i == 3 ? 1 : 0), z + side.getStepZ() * i);
                    }
                    s.leaf(x + side.getStepX() * 2, height - 1, z + side.getStepZ() * 2);
                    s.leaf(x + side.getStepX() + next.getStepX(), height, z + side.getStepZ() + next.getStepZ());
                    s.leaf(x + side.getStepX() + next.getStepX(), height - 1, z + side.getStepZ() + next.getStepZ());
                }
                s.leaves("jungle", "jungle");
            }
            case SWAMP_OAK -> {
                s.trunk("oak", 5 + random.nextInt(3));
                s.ball(0, s.top, 0, 3.4, 1.6);
                s.leaves("oak", "oak");
                s.vines(0, 0.35);
            }
            case CHERRY -> {
                s.trunk("cherry", 5 + random.nextInt(2));
                Direction side = Direction.Plane.HORIZONTAL.getRandomDirection(random);
                for (Direction d : new Direction[] {side, side.getOpposite()}) {
                    int y = s.top - 1 - random.nextInt(2);
                    s.branch("cherry", d, y, 3);
                    s.log("cherry", d.getStepX() * 3, y + 1, d.getStepZ() * 3);
                    s.ball(d.getStepX() * 2.5, y + 2.4, d.getStepZ() * 2.5, 3, 2);
                }
                s.ball(0, s.top + 1, 0, 3.4, 2.2);
                s.leaves("cherry", "cherry");
            }
            case BAMBOO -> {
                int height = 6 + random.nextInt(8);
                for (int y = 0; y < height; y++) {
                    BambooLeaves leaves = y >= height - 2 ? BambooLeaves.LARGE : y == height - 3 ? BambooLeaves.SMALL : BambooLeaves.NONE;
                    s.put(0, y, 0, Blocks.BAMBOO.defaultBlockState().setValue(BlockStateProperties.BAMBOO_LEAVES, leaves).setValue(BlockStateProperties.AGE_1, 1)
                        .setValue(BlockStateProperties.STAGE, y == height - 1 ? 1 : 0)); // 1: it doesn't grow any more
                }
            }
            case RED_SHROOM -> {
                int height = 4 + random.nextInt(3);
                s.stem(height);
                for (int x = -2; x <= 2; x++) {
                    for (int z = -2; z <= 2; z++) {
                        boolean edge = Math.abs(x) == 2 || Math.abs(z) == 2;
                        boolean corner = Math.abs(x) == 2 && Math.abs(z) == 2;
                        if (!edge) {
                            s.put(x, height, z, PlanetType.block("red_mushroom_block"));
                        } else if (!corner) {
                            for (int y = 1; y <= 3; y++) {
                                s.put(x, height - y, z, PlanetType.block("red_mushroom_block"));
                            }
                        }
                    }
                }
            }
            case BROWN_SHROOM -> {
                int height = 4 + random.nextInt(3);
                s.stem(height);
                for (int x = -3; x <= 3; x++) {
                    for (int z = -3; z <= 3; z++) {
                        if (Math.abs(x) + Math.abs(z) < 6) {
                            s.put(x, height, z, PlanetType.block("brown_mushroom_block"));
                        }
                    }
                }
            }
            case CACTUS -> {
                int height = 1 + random.nextInt(3);
                for (int y = 0; y < height; y++) {
                    s.put(0, y, 0, Blocks.CACTUS.defaultBlockState());
                }
                if (random.nextInt(4) == 0) {
                    s.put(0, height, 0, PlanetType.block("cactus_flower"));
                }
            }
            case HOODOO -> {
                int height = 5 + random.nextInt(6);
                for (int y = 0; y < height; y++) {
                    double r = y > height - 3 ? 1.9 : y < 2 ? 1.6 : 1.1;
                    s.round(y, r, band(at.getY() + y));
                }
            }
            case ICE_SPIKE -> {
                int height = 7 + random.nextInt(10);
                double wide = 1.6 + height / 12.0;
                for (int y = 0; y < height; y++) {
                    s.round(y, wide * (1 - (double) y / height), random.nextInt(12) == 0 ? Blocks.BLUE_ICE.defaultBlockState() : Blocks.PACKED_ICE.defaultBlockState());
                }
            }
            case BOULDER, MOSSY_BOULDER -> {
                double r = 1.3 + random.nextDouble();
                for (int x = -2; x <= 2; x++) {
                    for (int y = 0; y <= 2; y++) {
                        for (int z = -2; z <= 2; z++) {
                            if (x * x + y * y * 1.4 + z * z <= r * r + random.nextDouble() * 0.8) {
                                String id = this == MOSSY_BOULDER ? random.nextInt(3) == 0 ? "cobblestone" : "mossy_cobblestone" : random.nextInt(3) == 0 ? "andesite" : "stone";
                                s.put(x, y, z, PlanetType.block(id));
                            }
                        }
                    }
                }
            }
            case GLOWCAP -> {
                // a wide cap in rings with lights under its rim
                int height = 8 + random.nextInt(5);
                s.stem(height);
                for (Direction side : Direction.Plane.HORIZONTAL) {
                    s.put(side.getStepX(), 0, side.getStepZ(), Blocks.MUSHROOM_STEM.defaultBlockState());
                }
                s.cap(height, 4.4, 3, "warped_wart_block", "shroomlight");
            }
            case SMALL_GLOWCAP -> {
                int height = 3 + random.nextInt(3);
                s.stem(height);
                s.cap(height, 2.3, 2, random.nextInt(3) == 0 ? "purple_wool" : "warped_wart_block", "shroomlight");
            }
            case SPORE_TREE -> {
                // plates on a crooked stem, like a bracket fungus
                int height = 6 + random.nextInt(4);
                for (int y = 0; y < height; y++) {
                    s.put(0, y, 0, PlanetType.block("warped_stem"));
                }
                for (int y = height, i = 0; y > 2; y -= 2 + random.nextInt(2), i++) {
                    Direction side = Direction.Plane.HORIZONTAL.getRandomDirection(random);
                    double r = i == 0 ? 2.3 : 1.7;
                    int off = i == 0 ? 0 : 1;
                    for (int x = -3; x <= 3; x++) {
                        for (int z = -3; z <= 3; z++) {
                            if (x * x + z * z <= r * r + 0.3 && !(x + side.getStepX() * off == 0 && z + side.getStepZ() * off == 0 && y < height)) {
                                s.put(x + side.getStepX() * off, y, z + side.getStepZ() * off, PlanetType.block(random.nextInt(7) == 0 ? "shroomlight" : "cyan_wool"));
                            }
                        }
                    }
                }
            }
            case CRYSTAL -> {
                // a leaning spire with a smaller one at its foot
                Direction lean = Direction.Plane.HORIZONTAL.getRandomDirection(random);
                Direction other = lean.getOpposite();
                int height = 5 + random.nextInt(7);
                s.spire(0, 0, lean, height, 1.5);
                s.spire(other.getStepX() * 2, other.getStepZ() * 2, other, 2 + height / 3, 0.9);
            }
            case PRISM_TREE -> {
                s.trunk("pale_oak", 5 + random.nextInt(4));
                s.ball(0, s.top, 0, 2.7, 2.3);
                Direction side = Direction.Plane.HORIZONTAL.getRandomDirection(random);
                s.branch("pale_oak", side, s.top - 2, 2);
                s.ball(side.getStepX() * 2, s.top - 1, side.getStepZ() * 2, 2, 1.4);
                s.leaves("oak", "cherry");
            }
            case EMBER_TREE -> {
                // a flame: narrow at the bottom, wide in the middle, a point on top
                int height = 5 + random.nextInt(3);
                s.trunk("mangrove", height);
                Direction side = Direction.Plane.HORIZONTAL.getRandomDirection(random);
                s.branch("mangrove", side, height - 2, 2);
                s.ball(side.getStepX() * 2, height - 1, side.getStepZ() * 2, 1.9, 1.3);
                s.ball(0, height, 0, 2.6, 1.9);
                s.ball(0, height + 2, 0, 1.4, 1.6);
                s.leaf(0, height + 4, 0);
                s.leaves("oak", "mangrove");
            }
            case BASALT -> {
                for (int x = -1; x <= 1; x++) {
                    for (int z = -1; z <= 1; z++) {
                        int height = (x == 0 && z == 0 ? 4 : Math.abs(x) + Math.abs(z) == 2 ? 0 : 1) + random.nextInt(4);
                        for (int y = 0; y < height; y++) {
                            s.put(x, y, z, y == 0 && random.nextInt(3) == 0 ? Blocks.MAGMA_BLOCK.defaultBlockState() : Blocks.BASALT.defaultBlockState());
                        }
                    }
                }
            }
            case LOG -> {
                Direction along = Direction.Plane.HORIZONTAL.getRandomDirection(random);
                int length = 3 + random.nextInt(3);
                BlockState log = PlanetType.block(random.nextBoolean() ? "oak_log" : "spruce_log").setValue(BlockStateProperties.AXIS, along.getAxis());
                for (int i = 0; i < length; i++) {
                    s.put(along.getStepX() * i, 0, along.getStepZ() * i, log);
                    if (random.nextInt(3) == 0) {
                        s.put(along.getStepX() * i, 1, along.getStepZ() * i, Blocks.MOSS_CARPET.defaultBlockState());
                    }
                }
            }
        }
        return s.blocks;
    }

    /** The blocks of one of them while it's made, all relative to where it stands. */
    private static final class Shape {
        final Map<BlockPos, BlockState> blocks = new LinkedHashMap<>();
        private final Set<BlockPos> crown = new java.util.LinkedHashSet<>();
        private final BlockPos at;
        private final RandomSource random;
        int top;

        Shape(BlockPos at, RandomSource random) {
            this.at = at;
            this.random = random;
        }

        void put(int x, int y, int z, BlockState s) {
            this.blocks.put(this.at.offset(x, y, z), s);
        }

        void log(String wood, int x, int y, int z) {
            this.put(x, y, z, PlanetType.block(wood + "_log"));
        }

        void trunk(String wood, int height) {
            for (int y = 0; y < height; y++) {
                this.log(wood, 0, y, 0);
            }
            this.top = height;
        }

        /** A trunk two blocks wide. */
        void thick(String wood, int height) {
            for (int y = 0; y < height; y++) {
                for (int i = 0; i < 4; i++) {
                    this.log(wood, i & 1, y, i >> 1);
                }
            }
            this.top = height;
        }

        void stem(int height) {
            for (int y = 0; y < height; y++) {
                this.put(0, y, 0, Blocks.MUSHROOM_STEM.defaultBlockState());
            }
        }

        void branch(String wood, Direction side, int y, int length) {
            BlockState log = PlanetType.block(wood + "_log").setValue(BlockStateProperties.AXIS, side.getAxis());
            for (int i = 1; i <= length; i++) {
                this.put(side.getStepX() * i, y, side.getStepZ() * i, log);
            }
        }

        /** An ordinary tree with a round crown. */
        void round(String wood, int height) {
            this.trunk(wood, height);
            this.disc(0, height - 2, 0, 2.3);
            this.disc(0, height - 1, 0, 2.5);
            this.disc(0, height, 0, 1.6);
            this.disc(0, height + 1, 0, 1.1);
            this.leaves(wood, wood);
        }

        /** Something round and solid at this height. */
        void round(int y, double r, BlockState s) {
            for (int x = -3; x <= 3; x++) {
                for (int z = -3; z <= 3; z++) {
                    if (x * x + z * z <= r * r + 0.2) {
                        this.put(x, y, z, s);
                    }
                }
            }
        }

        /** A giant mushroom's cap: `high` rings that get smaller to the top, hollow below, with some lights in its rim. */
        void cap(int y, double wide, int high, String id, String light) {
            for (int up = 0; up < high; up++) {
                double r = wide * Math.sqrt(1 - (double) up * up / (high * high));
                for (int x = -5; x <= 5; x++) {
                    for (int z = -5; z <= 5; z++) {
                        double d = Math.sqrt(x * x + z * z);
                        double above = wide * Math.sqrt(Math.max(0, 1 - (up + 1.0) * (up + 1) / (high * high)));
                        if (d <= r + 0.2 && (d > above - 1.2 || up == high - 1)) {
                            this.put(x, y + up, z, PlanetType.block(up == 0 && this.random.nextInt(4) == 0 || this.random.nextInt(14) == 0 ? light : id));
                        }
                    }
                }
            }
            this.put(0, y, 0, Blocks.MUSHROOM_STEM.defaultBlockState());
        }

        /** A crystal that leans over a little and ends in a point. */
        void spire(int x, int z, Direction lean, int height, double wide) {
            for (int y = 0; y < height; y++) {
                double r = wide * (1 - (double) y / height);
                int off = y / 4;
                for (int dx = -2; dx <= 2; dx++) {
                    for (int dz = -2; dz <= 2; dz++) {
                        if (dx * dx + dz * dz <= r * r + 0.15) {
                            int roll = this.random.nextInt(10);
                            this.put(x + dx + lean.getStepX() * off, y, z + dz + lean.getStepZ() * off,
                                PlanetType.block(y > height * 2 / 3 ? "purple_stained_glass" : roll < 5 ? "amethyst_block" : roll < 8 ? "purpur_block" : "magenta_stained_glass"));
                        }
                    }
                }
            }
        }

        void leaf(int x, int y, int z) {
            this.crown.add(this.at.offset(x, y, z));
        }

        void disc(int cx, int y, int cz, double r) {
            for (int x = -4; x <= 4; x++) {
                for (int z = -4; z <= 4; z++) {
                    double d = Math.sqrt(x * x + z * z);
                    if (d <= r - 0.6 || d <= r && this.random.nextInt(5) > 0) {
                        this.leaf(cx + x, y, cz + z);
                    }
                }
            }
        }

        /** A crown this wide and high, a bit ragged. */
        void ball(double cx, double cy, double cz, double wide, double high) {
            for (int x = (int) Math.floor(cx - wide); x <= cx + wide; x++) {
                for (int y = (int) Math.floor(cy - high); y <= cy + high; y++) {
                    for (int z = (int) Math.floor(cz - wide); z <= cz + wide; z++) {
                        double d = ((x - cx) * (x - cx) + (z - cz) * (z - cz)) / (wide * wide) + (y - cy) * (y - cy) / (high * high);
                        if (d <= 0.8 || d <= 1.05 && this.random.nextInt(3) > 0) {
                            this.leaf(x, y, z);
                        }
                    }
                }
            }
        }

        void cone(int height, int from, double wide) {
            this.coneAt(0, 0, height, from, wide);
        }

        /** Rings that get wider towards the bottom, like a spruce has. */
        void coneAt(int cx, int cz, int height, int from, double wide) {
            for (int y = height + 1; y >= from; y--) {
                int down = height + 1 - y;
                double r = down == 0 ? 0 : Math.min(wide, 0.9 + down * 0.28) - (down % 2 == 0 ? 0.9 : 0);
                for (int x = -4; x <= 4; x++) {
                    for (int z = -4; z <= 4; z++) {
                        if (x * x + z * z <= r * r + 0.3) {
                            this.leaf(cx + x, y, cz + z);
                        }
                    }
                }
            }
        }

        /** Makes the crown: each leaf knows how far it is from a log, and one that's too far (it would decay) isn't there. */
        void leaves(String wood, String mixed) {
            Map<BlockPos, Integer> far = new HashMap<>();
            ArrayDeque<BlockPos> next = new ArrayDeque<>();
            for (BlockPos log : this.blocks.keySet()) {
                far.put(log, 0);
                next.add(log);
            }
            while (!next.isEmpty()) {
                BlockPos pos = next.poll();
                int d = far.get(pos) + 1;
                for (Direction side : Direction.values()) {
                    BlockPos to = pos.relative(side);
                    if (d <= 6 && this.crown.contains(to) && !far.containsKey(to)) {
                        far.put(to, d);
                        next.add(to);
                    }
                }
            }
            BlockState leaves = PlanetType.block(wood + "_leaves");
            BlockState other = PlanetType.block(mixed + "_leaves");
            for (BlockPos pos : this.crown) {
                Integer d = far.get(pos);
                if (d != null && d > 0) {
                    this.blocks.put(pos, (this.random.nextInt(3) == 0 ? other : leaves).setValue(BlockStateProperties.DISTANCE, d));
                }
            }
        }

        /** Vines on some of the trunk's and the crown's sides. The ones on the crown hang down a bit. */
        void vines(double trunk, double crown) {
            for (Map.Entry<BlockPos, BlockState> e : Map.copyOf(this.blocks).entrySet().stream().sorted(Map.Entry.comparingByKey()).toList()) {
                boolean leaf = e.getValue().hasProperty(BlockStateProperties.DISTANCE);
                for (Direction side : Direction.Plane.HORIZONTAL) {
                    BlockPos pos = e.getKey().relative(side);
                    if (this.blocks.containsKey(pos) || this.random.nextDouble() >= (leaf ? crown : trunk) || !leaf && pos.getY() == this.at.getY()) {
                        continue;
                    }
                    BlockState vine = Blocks.VINE.defaultBlockState().setValue(PipeBlock.PROPERTY_BY_DIRECTION.get(side.getOpposite()), true);
                    for (int i = leaf ? 1 + this.random.nextInt(4) : 1; i > 0 && !this.blocks.containsKey(pos) && pos.getY() > this.at.getY(); i--) {
                        this.blocks.put(pos, vine);
                        pos = pos.below();
                    }
                }
            }
        }
    }
}
