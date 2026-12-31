package dev.stone.solsmod.galaxy;

import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoorHingeSide;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.block.state.properties.SlabType;

/**
 * An alien village in the middle of their planet: a square with a market, a hall, houses, a monument and watchtowers, all
 * worked out from the planet's seed like the rest of it (`LandShape`). Changing it changes the planets of galaxies that already exist.
 */
final class Village {
    /** Nothing of the village is further out than this: no lake, tree or cave gets in its way. */
    static final int WIDE = 40;
    /** The square people land on. */
    static final int SQUARE = 10;

    enum Kind { HALL, HOUSE, STALL, MONUMENT, TOWER, GARDEN }

    enum Role {
        /** Buys what their people need. */
        GROWER,
        /** Sells ore and what's made of it. */
        MINER,
        /** Sells what only their people have. */
        KEEPER,
        ELDER, FOLK, GUARD;

        boolean trades() {
            return this == GROWER || this == MINER || this == KEEPER;
        }
    }

    /** Where someone lives: the block they stand in, from the planet's middle, and where they look. */
    record Spot(Role role, BlockPos at, float yaw) {
    }

    /** A building: its middle, how far its flat ground reaches, and which side its door is on. */
    private record Site(Kind kind, int x, int z, int flat, Direction out) {
    }

    final People people;
    final List<Spot> spots = new ArrayList<>();
    /** Everything they built (also the square and the paths): breaking that makes them angry. */
    final LongOpenHashSet built = new LongOpenHashSet();
    /** The chest in the hall with what they own, from the planet's middle. */
    BlockPos treasure;
    private final List<Site> sites = new ArrayList<>();
    private final LongLinkedOpenHashSet paths = new LongLinkedOpenHashSet();
    private final RandomSource random;
    private final boolean mirrored;
    private final int turns;
    private int[] heights;
    private LandShape land;

    Village(People people, long seed) {
        this.people = people;
        this.random = RandomSource.create(seed ^ 0x51A7E11L);
        this.mirrored = this.random.nextBoolean();
        this.turns = this.random.nextInt(4);
        this.site(Kind.HALL, 0, -22, 9);
        int[][] houses = {{19, -12}, {23, 4}, {15, 19}, {-19, -12}, {-23, 4}, {-15, 19}};
        for (int[] h : houses) {
            this.site(Kind.HOUSE, h[0] + this.random.nextInt(3) - 1, h[1] + this.random.nextInt(3) - 1, 6);
        }
        this.site(Kind.MONUMENT, 0, 15, 4);
        this.site(Kind.GARDEN, 0, 27, 4);
        this.site(Kind.TOWER, 27, -25, 3);
        this.site(Kind.TOWER, -29, 20, 3);
        this.site(Kind.STALL, 7, -2, 0);
        this.site(Kind.STALL, -7, -2, 0);
        this.site(Kind.STALL, 6, 6, 0);
        this.walk();
    }

    /** From the square to every door. */
    private void walk() {
        for (Site s : this.sites) {
            if (s.kind == Kind.STALL || s.kind == Kind.GARDEN) {
                continue;
            }
            int doorX = s.x + s.out.getStepX() * (s.kind == Kind.HALL ? 7 : 4);
            int doorZ = s.z + s.out.getStepZ() * (s.kind == Kind.HALL ? 7 : 4);
            int steps = (int) Math.ceil(Math.hypot(doorX, doorZ)) * 2;
            for (int i = 0; i <= steps; i++) {
                double x = doorX * (double) i / steps;
                double z = doorZ * (double) i / steps;
                double half = s.kind == Kind.HALL ? 1.5 : 1.0;
                for (int dx = -2; dx <= 2; dx++) {
                    for (int dz = -2; dz <= 2; dz++) {
                        int px = (int) Math.round(x) + dx;
                        int pz = (int) Math.round(z) + dz;
                        if (Math.hypot(px - x, pz - z) <= half && Math.hypot(px, pz) > SQUARE + 0.4) {
                            this.paths.add(BlockPos.asLong(px, 0, pz));
                        }
                    }
                }
            }
        }
    }

    private void site(Kind kind, int x, int z, int flat) {
        x = this.mirrored ? -x : x;
        for (int i = 0; i < this.turns; i++) {
            int was = x;
            x = -z;
            z = was;
        }
        // its door is on the side of the square
        Direction out = Math.abs(x) > Math.abs(z) ? x > 0 ? Direction.WEST : Direction.EAST : z > 0 ? Direction.NORTH : Direction.SOUTH;
        this.sites.add(new Site(kind, x, z, flat, out));
    }

    // ------------------------------------------------------------------ the ground it stands on

    /** How high the ground gets here: flat under the square and every building, and as the land was (`raw`) around them. */
    interface Raw {
        double at(int x, int z);
    }

    void settle(Raw raw) {
        int middle = (int) Math.round(raw.at(0, 0));
        this.heights = new int[this.sites.size()];
        for (int i = 0; i < this.heights.length; i++) {
            Site s = this.sites.get(i);
            this.heights[i] = s.kind == Kind.STALL ? middle : Math.clamp(Math.round(raw.at(s.x, s.z)), middle - 3, middle + 3);
        }
    }

    double level(int x, int z, double raw) {
        if (Math.hypot(x, z) > WIDE + 4) {
            return raw;
        }
        double most = 0;
        double all = 0;
        double sum = 0;
        for (int i = -1; i < this.sites.size(); i++) {
            Site s = i < 0 ? null : this.sites.get(i);
            if (s != null && s.kind == Kind.STALL) {
                continue;
            }
            double out = s == null ? Math.hypot(x, z) - SQUARE : Math.max(Math.hypot(x - s.x, z - s.z) - s.flat * 1.15, Math.max(Math.abs(x - s.x), Math.abs(z - s.z)) - s.flat);
            double w = 1 - Math.clamp((out - 1) / 5, 0.0, 1.0);
            if (w >= 1) {
                return s == null ? this.heights[this.sites.size() - 1] : this.heights[i];
            }
            w *= w;
            most = Math.max(most, w);
            all += w;
            sum += w * (s == null ? this.heights[this.sites.size() - 1] : this.heights[i]);
        }
        return all == 0 ? raw : Mth.lerp(most, raw, sum / all);
    }

    /** The square and the paths to every door, as the ground's top block. */
    void pave(LandShape land) {
        this.land = land;
        for (int x = -SQUARE; x <= SQUARE; x++) {
            for (int z = -SQUARE; z <= SQUARE; z++) {
                double d = Math.hypot(x, z);
                if (d <= SQUARE + 0.4) {
                    boolean ring = Math.abs(d - 4) < 0.5 || d > SQUARE - 0.6;
                    boolean light = Math.abs(d - 4) < 0.5 && (x == 0 || z == 0);
                    this.ground(x, z, light ? this.people.light : ring ? this.people.trim : this.people.path[this.random.nextInt(this.people.path.length)]);
                }
            }
        }
        for (long at : this.paths) {
            this.ground(BlockPos.getX(at), BlockPos.getZ(at), this.people.path[this.random.nextInt(this.people.path.length)]);
        }
    }

    private void ground(int x, int z, String id) {
        this.land.pave(x, z, PlanetType.block(id));
        this.built.add(BlockPos.asLong(x, this.land.topOf(x, z), z));
    }

    /** Is this spot in the village's way: on the square, a path or where a building stands, or closer to it than `around`? */
    boolean keeps(int x, int z, int around) {
        if (Math.hypot(x, z) <= SQUARE + 1 + around) {
            return true;
        }
        for (Site s : this.sites) {
            if (Math.hypot(x - s.x, z - s.z) <= s.flat + 1.5 + around) {
                return true;
            }
        }
        for (int dx = -around; dx <= around; dx++) {
            for (int dz = -around; dz <= around; dz++) {
                if (this.paths.contains(BlockPos.asLong(x + dx, 0, z + dz))) {
                    return true;
                }
            }
        }
        return false;
    }

    // ------------------------------------------------------------------ building it

    /** Draws one building: right, up and forward from the middle of its floor. Forward is where its door is; blocks are given as if that's south. */
    private final class Pen {
        private final int x;
        private final int y;
        private final int z;
        private final Direction out;
        private final Direction right;
        private final Rotation turn;

        Pen(int x, int y, int z, Direction out) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.out = out;
            this.right = out.getClockWise();
            this.turn = switch (out) {
                case WEST -> Rotation.CLOCKWISE_90;
                case NORTH -> Rotation.CLOCKWISE_180;
                case EAST -> Rotation.COUNTERCLOCKWISE_90;
                default -> Rotation.NONE;
            };
        }

        BlockPos at(int right, int up, int forward) {
            return new BlockPos(this.x + this.right.getStepX() * right + this.out.getStepX() * forward, this.y + up, this.z + this.right.getStepZ() * right + this.out.getStepZ() * forward);
        }

        void put(int right, int up, int forward, BlockState s) {
            BlockPos pos = this.at(right, up, forward);
            Village.this.land.put(pos.getX(), pos.getY(), pos.getZ(), s.rotate(this.turn));
            if (!s.isAir()) {
                Village.this.built.add(pos.asLong());
            }
        }

        void put(int right, int up, int forward, String id) {
            this.put(right, up, forward, PlanetType.block(id));
        }

        void clear(int right, int up, int forward) {
            this.put(right, up, forward, Blocks.AIR.defaultBlockState());
        }

        /** On both sides. */
        void pair(int right, int up, int forward, String id) {
            this.put(right, up, forward, id);
            this.put(-right, up, forward, id);
        }

        /** Down to the ground, so nothing hangs in the air at the edge of the flat part. */
        void foot(int right, int forward, String id) {
            BlockPos pos = this.at(right, 0, forward);
            for (int down = 0; down < 4 && (down == 0 || this.y - down > Village.this.land.topOf(pos.getX(), pos.getZ())); down++) {
                this.put(right, -down, forward, id);
            }
        }

        void door(int right, int forward, String wood) {
            BlockState door = PlanetType.block(wood + "_door").setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH).setValue(BlockStateProperties.DOOR_HINGE, DoorHingeSide.LEFT);
            this.put(right, 1, forward, door.setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.LOWER));
            this.put(right, 2, forward, door.setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.UPPER));
        }

        void bed(int right, int forward, String color) {
            BlockState bed = PlanetType.block(color + "_bed").setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH);
            this.put(right, 1, forward, bed.setValue(BlockStateProperties.BED_PART, BedPart.FOOT));
            this.put(right, 1, forward - 1, bed.setValue(BlockStateProperties.BED_PART, BedPart.HEAD));
        }

        void chest(int right, int up, int forward, Object... things) {
            this.put(right, up, forward, Blocks.CHEST.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.SOUTH));
            Village.this.land.chest(this.at(right, up, forward), things);
        }

        /** Two seats along the wall on this side, facing the middle. */
        void bench(int right, int forward) {
            for (int i = 0; i < 2; i++) {
                this.put(right, 1, forward + i, this.stairs(Village.this.people.stairs(), right > 0 ? Direction.WEST : Direction.EAST));
            }
        }

        BlockState stairs(String id, Direction up) {
            return PlanetType.block(id + "_stairs").setValue(BlockStateProperties.HORIZONTAL_FACING, up);
        }

        BlockState slab(String id, boolean top) {
            return PlanetType.block(id + "_slab").setValue(BlockStateProperties.SLAB_TYPE, top ? SlabType.TOP : SlabType.BOTTOM);
        }

        void spot(Role role, int right, int forward, Direction looks) {
            Village.this.spots.add(new Spot(role, this.at(right, 1, forward), this.turn.rotate(looks).toYRot()));
        }
    }

    void build() {
        List<Role> market = new ArrayList<>(List.of(Role.GROWER, Role.MINER, Role.KEEPER));
        int house = 0;
        for (int i = 0; i < this.sites.size(); i++) {
            Site s = this.sites.get(i);
            Pen p = new Pen(s.x, this.heights[i], s.z, s.out);
            switch (s.kind) {
                case HALL -> {
                    switch (this.people) {
                        case SPORRI -> this.capHall(p);
                        case IRIDI -> this.crystalHall(p);
                        case CINDARI -> this.emberHall(p);
                    }
                    p.spot(Role.ELDER, 0, 10, Direction.SOUTH);
                    p.spot(Role.GUARD, 3, 9, Direction.SOUTH);
                    p.spot(Role.GUARD, -3, 9, Direction.SOUTH);
                }
                case HOUSE -> {
                    switch (this.people) {
                        case SPORRI -> this.capHouse(p, house);
                        case IRIDI -> this.crystalHouse(p);
                        case CINDARI -> this.emberHouse(p);
                    }
                    if (house++ % 2 == 0) {
                        p.spot(Role.FOLK, 1, 6, Direction.SOUTH);
                    }
                }
                case STALL -> {
                    Role role = market.remove(0);
                    this.stall(p, role);
                    p.spot(role, 0, 0, Direction.SOUTH);
                }
                case MONUMENT -> {
                    switch (this.people) {
                        case SPORRI -> this.capMonument(p);
                        case IRIDI -> this.crystalMonument(p);
                        case CINDARI -> this.emberMonument(p);
                    }
                    p.spot(Role.GUARD, 4, 2, Direction.SOUTH);
                    p.spot(Role.GUARD, -4, 2, Direction.SOUTH);
                }
                case TOWER -> {
                    switch (this.people) {
                        case SPORRI -> this.capTower(p);
                        case IRIDI -> this.crystalTower(p);
                        case CINDARI -> this.emberTower(p);
                    }
                    p.spot(Role.GUARD, 0, 4, Direction.NORTH);
                }
                case GARDEN -> this.garden(p);
            }
        }
        this.lamps();
    }

    /** What's in the houses' chests: a bit of everything they live on, never enough to be worth more than trading. */
    private void goods(Pen p, int right, int forward, int which) {
        Object[][] all = {
            {this.people.food, 6, "torch", 8, "emerald", 1}, {this.people.food, 4, "iron_ingot", 5, "string", 4},
            {this.people.food, 5, "gold_ingot", 3, "paper", 6}, {this.people.food, 8, "coal", 12, "leather", 2}};
        p.chest(right, 1, forward, all[which % all.length]);
    }

    /** The hall's: worth attacking them for. */
    private void treasure(Pen p, int right, int up, int forward) {
        this.treasure = p.at(right, up, forward);
        p.chest(right, up, forward, "emerald", 14, "diamond", 9, "gold_ingot", 26, this.people.treasure, this.people.treasures, this.people.food, 16);
    }

    private void lamps() {
        int y = this.heights[this.sites.size() - 1];
        for (int i = 0; i < 8; i++) {
            double a = Math.PI / 4 * i + Math.PI / 8;
            int x = (int) Math.round(Math.cos(a) * (SQUARE - 1));
            int z = (int) Math.round(Math.sin(a) * (SQUARE - 1));
            Pen p = new Pen(x, y, z, Direction.SOUTH);
            switch (this.people) {
                case SPORRI -> {
                    p.put(0, 1, 0, "mushroom_stem");
                    p.put(0, 2, 0, "mushroom_stem");
                    p.put(0, 3, 0, "shroomlight");
                    p.put(0, 4, 0, p.slab("warped", false));
                }
                case IRIDI -> {
                    p.put(0, 1, 0, "purpur_pillar");
                    p.put(0, 2, 0, "purpur_pillar");
                    p.put(0, 3, 0, "pearlescent_froglight");
                    p.put(0, 4, 0, Blocks.AMETHYST_CLUSTER.defaultBlockState().setValue(BlockStateProperties.FACING, Direction.UP));
                }
                case CINDARI -> {
                    p.put(0, 1, 0, "polished_blackstone_brick_wall");
                    p.put(0, 2, 0, "polished_blackstone_brick_wall");
                    p.put(0, 3, 0, "ochre_froglight");
                    p.put(0, 4, 0, p.slab("polished_blackstone_brick", false));
                }
            }
        }
    }

    /** Four posts, a roof in their colours and a counter to the square. */
    private void stall(Pen p, Role role) {
        String post = this.people.post;
        for (int side = -2; side <= 2; side += 4) {
            for (int f = -1; f <= 1; f += 2) {
                for (int y = 1; y <= 3; y++) {
                    p.put(side, y, f, post);
                }
            }
        }
        for (int r = -2; r <= 2; r++) {
            for (int f = -2; f <= 2; f++) {
                boolean edge = Math.abs(f) == 2;
                String cloth = Math.floorMod(r, 2) == 0 ? this.people.cloth[0] : this.people.cloth[1];
                if (edge) {
                    p.put(r, 4, f, p.slab(this.people.wood, false));
                } else {
                    p.put(r, 4, f, cloth);
                }
            }
        }
        // what they trade lies on the counter's ends; the middle is open, so people can walk up to them
        String[] shown = switch (role) {
            case GROWER -> new String[] {"hay_block", "composter"};
            case MINER -> new String[] {"tuff", "blast_furnace"};
            default -> new String[] {"lectern", "brewing_stand"};
        };
        p.put(1, 1, -1, "barrel");
        p.put(-1, 1, -1, "barrel");
        p.put(2, 1, 0, shown[0]);
        p.put(-2, 1, 0, shown[1]);
        p.put(0, 3, 0, Blocks.LANTERN.defaultBlockState().setValue(BlockStateProperties.HANGING, true));
    }

    private void garden(Pen p) {
        for (int r = -3; r <= 3; r++) {
            for (int f = -3; f <= 3; f++) {
                boolean edge = Math.abs(r) == 3 || Math.abs(f) == 3;
                if (edge) {
                    p.put(r, 0, f, this.people.trim);
                    if (Math.abs(r) == 3 && Math.abs(f) == 3) {
                        p.put(r, 1, f, this.people.light);
                    }
                    continue;
                }
                boolean row = Math.floorMod(r, 2) == 0;
                switch (this.people) {
                    case SPORRI -> {
                        p.put(r, 0, f, row ? "warped_nylium" : "mycelium");
                        p.put(r, 1, f, row ? "warped_fungus" : this.random.nextBoolean() ? "red_mushroom" : "brown_mushroom");
                    }
                    case IRIDI -> {
                        p.put(r, 0, f, row ? "calcite" : "moss_block");
                        p.put(r, 1, f, row ? PlanetType.block(this.random.nextInt(3) == 0 ? "large_amethyst_bud" : "amethyst_cluster").setValue(BlockStateProperties.FACING, Direction.UP)
                            : PlanetType.block(this.random.nextBoolean() ? "allium" : "flowering_azalea"));
                    }
                    case CINDARI -> {
                        p.put(r, 0, f, row ? "coarse_dirt" : "soul_soil");
                        p.put(r, 1, f, row ? "torchflower" : "crimson_roots");
                    }
                }
            }
        }
    }

    // ------------------------------------------------------------------ the Sporri live in giant mushrooms

    /** A round wall this wide with a floor in it, open where `forward` is the door. */
    private void stem(Pen p, double wide, int from, int to, String wall, String floor) {
        int reach = (int) Math.ceil(wide);
        for (int r = -reach; r <= reach; r++) {
            for (int f = -reach; f <= reach; f++) {
                double d = Math.hypot(r, f);
                if (d > wide + 0.3) {
                    continue;
                }
                boolean outer = d > wide - 0.75;
                if (from == 1) {
                    p.foot(r, f, outer ? wall : floor);
                }
                for (int y = from; y <= to; y++) {
                    if (outer) {
                        p.put(r, y, f, wall);
                    } else {
                        p.clear(r, y, f);
                    }
                }
            }
        }
    }

    /** A hollow cap, `high` rings that get smaller to the top, with lights in it. */
    private void cap(Pen p, int up, double wide, int high, String id) {
        int reach = (int) Math.ceil(wide);
        for (int y = 0; y < high; y++) {
            double round = wide * Math.sqrt(1 - (double) y * y / (high * high));
            double above = y == high - 1 ? 0 : wide * Math.sqrt(1 - (y + 1.0) * (y + 1) / (high * high));
            for (int r = -reach; r <= reach; r++) {
                for (int f = -reach; f <= reach; f++) {
                    double d = Math.hypot(r, f);
                    if (d <= round + 0.2 && d > above - 1.3) {
                        boolean spot = y > 0 && Math.floorMod(r * 5 + f * 3 + y * 7, 13) == 0;
                        p.put(r, up + y, f, spot ? "shroomlight" : id);
                    }
                }
            }
        }
    }

    private void capHouse(Pen p, int which) {
        String color = which % 3 == 1 ? "purple_wool" : "warped_wart_block";
        this.stem(p, 3.6, 1, 4, "mushroom_stem", "warped_planks");
        this.cap(p, 4, 5.6, 4, color);
        // a ring of planks holds the cap up inside, and hides that it's hollow
        for (int i = -1; i <= 1; i++) {
            p.clear(i, 3, 4);
        }
        p.door(0, 4, "warped");
        p.put(0, 3, 4, "mushroom_stem");
        p.put(0, 1, 3, Blocks.AIR.defaultBlockState());
        p.put(0, 2, 3, Blocks.AIR.defaultBlockState());
        for (int side = -1; side <= 1; side += 2) {
            p.put(side, 1, 4, "mushroom_stem");
            p.put(side, 2, 4, "mushroom_stem");
            p.put(side, 3, 4, "mushroom_stem");
            for (int i = -1; i <= 0; i++) {
                p.put(side * 4, 2, i, "cyan_stained_glass");
                p.put(side * 4, 3, i, "cyan_stained_glass");
            }
            p.put(side * 2, 1, 5, "warped_fungus");
            p.put(side * 2, 0, 5, "warped_nylium");
        }
        p.put(0, 2, -4, "cyan_stained_glass");
        p.put(0, 0, 5, this.people.trim);
        // inside
        p.bed(2, 0, "cyan");
        p.put(-1, 1, -2, "crafting_table");
        p.put(-2, 1, 0, "barrel");
        this.goods(p, 0, -2, which);
        p.put(0, 1, 0, "cyan_carpet");
        p.put(0, 1, 1, "purple_carpet");
        p.put(0, 6, 0, Blocks.SOUL_LANTERN.defaultBlockState().setValue(BlockStateProperties.HANGING, true));
    }

    private void capHall(Pen p) {
        this.stem(p, 6, 1, 8, "mushroom_stem", "warped_planks");
        this.cap(p, 8, 10, 5, "warped_wart_block");
        // a thinner stem goes on above it, with a second cap
        this.stem(p, 2.6, 12, 17, "mushroom_stem", "warped_planks");
        this.cap(p, 17, 6, 4, "purple_wool");
        for (int r = -2; r <= 2; r++) {
            for (int f = -2; f <= 2; f++) {
                p.put(r, 12, f, "warped_planks");
            }
        }
        // a gate three wide, with lights beside it
        for (int r = -1; r <= 1; r++) {
            for (int y = 1; y <= 4; y++) {
                for (int f = 5; f <= 6; f++) {
                    p.clear(r, y, f);
                }
            }
            p.put(r, 0, 6, "warped_planks");
        }
        for (int side = -1; side <= 1; side += 2) {
            for (int y = 1; y <= 5; y++) {
                p.put(side * 2, y, 6, "stripped_warped_hyphae");
            }
            p.put(side, 5, 6, "stripped_warped_hyphae");
            p.put(side * 2, 3, 7, "shroomlight");
            // tall windows
            for (int y = 3; y <= 6; y++) {
                for (int f = -1; f <= 1; f++) {
                    p.put(side * 6, y, f, "cyan_stained_glass");
                }
                p.put(side * 4, y, -4, "purple_stained_glass");
            }
            p.bench(side * 4, -1);
        }
        p.put(0, 5, 6, "shroomlight");
        this.throne(p, "warped", "purple_wool");
        for (int f = -3; f <= 5; f++) {
            p.put(0, 1, f, f == -3 ? "air" : "purple_carpet");
        }
        p.put(0, 8, 0, "shroomlight");
        p.put(0, 9, 0, "warped_planks");
        for (int r = -5; r <= 5; r++) {
            if (r != 0) {
                p.put(r, 9, 0, PlanetType.block("warped_stem").setValue(BlockStateProperties.AXIS, Direction.Axis.X));
            }
        }
    }

    private void capTower(Pen p) {
        for (int y = 0; y <= 13; y++) {
            for (int r = -1; r <= 1; r++) {
                for (int f = -1; f <= 1; f++) {
                    if (Math.abs(r) + Math.abs(f) < 2 || y < 2) {
                        if (y == 0) {
                            p.foot(r, f, "mushroom_stem");
                        } else {
                            p.put(r, y, f, "mushroom_stem");
                        }
                    }
                }
            }
        }
        for (int r = -3; r <= 3; r++) {
            for (int f = -3; f <= 3; f++) {
                if (r * r + f * f <= 11 && Math.abs(r) + Math.abs(f) >= 2) {
                    p.put(r, 9, f, p.slab("warped", true));
                }
            }
        }
        this.cap(p, 13, 4.4, 3, "warped_wart_block");
        for (int side = -1; side <= 1; side += 2) {
            p.put(side * 3, 12, 0, "shroomlight");
            p.put(0, 12, side * 3, "shroomlight");
        }
    }

    private void capMonument(Pen p) {
        // three mushrooms of different sizes in a pool
        for (int r = -3; r <= 3; r++) {
            for (int f = -3; f <= 3; f++) {
                double d = Math.hypot(r, f);
                if (d <= 3.4) {
                    p.put(r, 0, f, d > 2.5 ? this.people.trim : "water");
                    p.put(r, -1, f, "clay");
                }
            }
        }
        this.mushroom(p, 0, 0, 9, 3.4, 3, "warped_wart_block");
        this.mushroom(p, 2, 1, 5, 1.6, 2, "purple_wool");
        this.mushroom(p, -1, -2, 4, 1.6, 2, "cyan_wool");
    }

    private void mushroom(Pen p, int right, int forward, int height, double wide, int high, String id) {
        for (int y = 0; y < height; y++) {
            p.put(right, y, forward, "mushroom_stem");
        }
        BlockPos at = p.at(right, 0, forward);
        this.cap(new Pen(at.getX(), at.getY(), at.getZ(), p.out), height, wide, high, id);
        p.put(right, height, forward, "mushroom_stem");
    }

    // ------------------------------------------------------------------ the Iridi live in towers of crystal

    private static boolean eight(int r, int f, int half) {
        return Math.abs(r) <= half && Math.abs(f) <= half && Math.abs(r) + Math.abs(f) <= half + half / 2;
    }

    private static boolean rim(int r, int f, int half) {
        return eight(r, f, half) && !(eight(r + 1, f, half) && eight(r - 1, f, half) && eight(r, f + 1, half) && eight(r, f - 1, half));
    }

    private void crystalHouse(Pen p) {
        for (int r = -4; r <= 4; r++) {
            for (int f = -4; f <= 4; f++) {
                if (!eight(r, f, 4)) {
                    continue;
                }
                boolean rim = rim(r, f, 4);
                boolean corner = rim && Math.abs(r) == Math.abs(f) || rim && (Math.abs(r) == 4 && Math.abs(f) == 2 || Math.abs(f) == 4 && Math.abs(r) == 2);
                p.foot(r, f, rim ? "quartz_bricks" : "smooth_quartz");
                for (int y = 1; y <= 5; y++) {
                    boolean window = !corner && (y == 2 || y == 3 || y == 4) && Math.min(Math.abs(r), Math.abs(f)) <= 1;
                    if (rim) {
                        p.put(r, y, f, corner ? "purpur_pillar" : y == 5 ? "purpur_block" : window ? "purple_stained_glass" : y == 1 ? "quartz_bricks" : "calcite");
                    } else {
                        p.clear(r, y, f);
                    }
                }
            }
        }
        // a dome of glass with a crystal on top
        String[] dome = {"magenta_stained_glass", "purple_stained_glass", "purple_stained_glass"};
        for (int y = 6; y <= 8; y++) {
            int half = 9 - y;
            for (int r = -half; r <= half; r++) {
                for (int f = -half; f <= half; f++) {
                    if (half == 1 || eight(r, f, half) && (rim(r, f, half) || !eight(r, f, half - 1))) {
                        p.put(r, y, f, half > 1 ? dome[y - 6] : "amethyst_block");
                    }
                }
            }
        }
        for (int y = 9; y <= 11; y++) {
            p.put(0, y, 0, "amethyst_block");
        }
        p.put(0, 12, 0, Blocks.AMETHYST_CLUSTER.defaultBlockState().setValue(BlockStateProperties.FACING, Direction.UP));
        for (int side = -1; side <= 1; side += 2) {
            p.put(side, 9, 0, Blocks.AMETHYST_CLUSTER.defaultBlockState().setValue(BlockStateProperties.FACING, Direction.UP));
            p.put(0, 9, side, Blocks.AMETHYST_CLUSTER.defaultBlockState().setValue(BlockStateProperties.FACING, Direction.UP));
        }
        p.put(0, 7, 0, "sea_lantern");
        // the door
        p.door(0, 4, "pale_oak");
        for (int side = -1; side <= 1; side += 2) {
            for (int y = 1; y <= 3; y++) {
                p.put(side, y, 4, "purpur_pillar");
            }
        }
        p.put(0, 3, 4, "purpur_block");
        p.put(0, 0, 5, this.people.trim);
        // inside
        p.bed(2, 0, "magenta");
        p.put(-2, 1, -2, "bookshelf");
        p.put(-2, 2, -2, "bookshelf");
        p.put(-3, 1, 0, "chiseled_bookshelf");
        p.put(-1, 1, -3, "crafting_table");
        this.goods(p, 0, -3, this.random.nextInt(4));
        p.put(0, 1, 0, "magenta_carpet");
        p.put(0, 1, 1, "purple_carpet");
    }

    private void crystalHall(Pen p) {
        // a wide hall, a tower on it, and a spire of crystal on that
        for (int r = -7; r <= 7; r++) {
            for (int f = -7; f <= 7; f++) {
                if (!eight(r, f, 7)) {
                    continue;
                }
                boolean rim = rim(r, f, 7);
                boolean corner = rim && (Math.abs(r) == 7 && Math.abs(f) == 3 || Math.abs(f) == 7 && Math.abs(r) == 3 || Math.abs(r) == 5 && Math.abs(f) == 5);
                p.foot(r, f, rim ? "quartz_bricks" : (r + f & 1) == 0 ? "smooth_quartz" : "purpur_block");
                for (int y = 1; y <= 8; y++) {
                    if (!rim) {
                        if (y < 8) {
                            p.clear(r, y, f);
                        } else {
                            p.put(r, y, f, "quartz_bricks");
                        }
                        continue;
                    }
                    boolean window = !corner && y >= 3 && y <= 6;
                    p.put(r, y, f, corner ? "purpur_pillar" : y == 8 ? "purpur_block" : window ? (y == 6 ? "magenta_stained_glass" : "purple_stained_glass") : y == 7 ? "calcite" : "quartz_bricks");
                }
                if (corner) {
                    p.put(r, 9, f, "purpur_pillar");
                    p.put(r, 10, f, "amethyst_block");
                    p.put(r, 11, f, Blocks.AMETHYST_CLUSTER.defaultBlockState().setValue(BlockStateProperties.FACING, Direction.UP));
                }
            }
        }
        for (int y = 9; y <= 14; y++) {
            for (int r = -4; r <= 4; r++) {
                for (int f = -4; f <= 4; f++) {
                    if (rim(r, f, 4)) {
                        boolean corner = Math.abs(r) == 4 && Math.abs(f) == 2 || Math.abs(f) == 4 && Math.abs(r) == 2;
                        p.put(r, y, f, corner ? "purpur_pillar" : y == 9 || y == 14 ? "purpur_block" : "purple_stained_glass");
                    }
                }
            }
        }
        for (int y = 15; y <= 27; y++) {
            double wide = 3.4 * (1 - (y - 15) / 13.0);
            for (int r = -3; r <= 3; r++) {
                for (int f = -3; f <= 3; f++) {
                    if (Math.hypot(r, f) <= wide + 0.2) {
                        p.put(r, y, f, y > 24 ? "purple_stained_glass" : Math.hypot(r, f) < 0.5 ? "sea_lantern" : Math.floorMod(r * 3 + f * 5 + y, 5) == 0 ? "magenta_stained_glass" : "amethyst_block");
                    }
                }
            }
        }
        // the gate
        for (int r = -1; r <= 1; r++) {
            for (int y = 1; y <= 4; y++) {
                p.clear(r, y, 7);
            }
            p.put(r, 5, 7, "purpur_block");
        }
        for (int side = -1; side <= 1; side += 2) {
            for (int y = 1; y <= 5; y++) {
                p.put(side * 2, y, 7, "purpur_pillar");
            }
            p.put(side * 2, 6, 7, "pearlescent_froglight");
            p.bench(side * 4, -1);
            p.put(side * 3, 7, 0, Blocks.END_ROD.defaultBlockState().setValue(BlockStateProperties.FACING, Direction.DOWN));
            p.put(0, 7, side * 3, Blocks.END_ROD.defaultBlockState().setValue(BlockStateProperties.FACING, Direction.DOWN));
        }
        p.put(0, 8, 0, "sea_lantern");
        this.throne(p, "purpur", "magenta_wool");
        for (int f = -3; f <= 6; f++) {
            p.put(0, 1, f, f == -3 ? "air" : "magenta_carpet");
        }
    }

    private void crystalTower(Pen p) {
        for (int y = 0; y <= 16; y++) {
            double wide = y < 3 ? 1.9 : y < 10 ? 1.1 : y < 13 ? 1.5 : 1.1;
            for (int r = -2; r <= 2; r++) {
                for (int f = -2; f <= 2; f++) {
                    if (Math.hypot(r, f) > wide) {
                        continue;
                    }
                    String id = y < 3 ? "quartz_bricks" : y < 10 ? (r == 0 && f == 0 ? "purpur_pillar" : y % 3 == 0 ? "purpur_block" : "calcite") : y < 13 ? "amethyst_block" : r == 0 && f == 0 ? "pearlescent_froglight" : "purple_stained_glass";
                    if (y == 0) {
                        p.foot(r, f, id);
                    } else {
                        p.put(r, y, f, id);
                    }
                }
            }
        }
        for (int r = -3; r <= 3; r++) {
            for (int f = -3; f <= 3; f++) {
                double d = Math.hypot(r, f);
                if (d <= 3.2 && d > 1.2) {
                    p.put(r, 9, f, p.slab("purpur", true));
                }
            }
        }
        p.put(0, 17, 0, "amethyst_block");
        p.put(0, 18, 0, Blocks.AMETHYST_CLUSTER.defaultBlockState().setValue(BlockStateProperties.FACING, Direction.UP));
    }

    private void crystalMonument(Pen p) {
        // a crystal that floats over a bowl of light
        for (int r = -3; r <= 3; r++) {
            for (int f = -3; f <= 3; f++) {
                double d = Math.hypot(r, f);
                if (d <= 3.4) {
                    p.put(r, 0, f, d > 2.5 ? "purpur_block" : d < 1.2 ? "sea_lantern" : "smooth_quartz");
                    if (d > 2.5) {
                        p.put(r, 1, f, r == 0 || f == 0 ? PlanetType.block("quartz_pillar") : p.slab("quartz", false));
                    }
                }
            }
        }
        for (int y = 0; y <= 9; y++) {
            double wide = y < 4 ? 0.5 + y * 0.6 : 2.3 - (y - 4) * 0.42;
            for (int r = -2; r <= 2; r++) {
                for (int f = -2; f <= 2; f++) {
                    if (Math.hypot(r, f) <= wide + 0.1) {
                        p.put(r, 4 + y, f, r == 0 && f == 0 ? "sea_lantern" : Math.floorMod(r + f * 3 + y * 2, 4) == 0 ? "magenta_stained_glass" : y > 6 ? "purple_stained_glass" : "amethyst_block");
                    }
                }
            }
        }
        p.put(0, 13, 0, "amethyst_block");
        p.put(0, 4, 0, "amethyst_block");
    }

    // ------------------------------------------------------------------ the Cindari build with fired clay, blackstone and copper

    private void emberHouse(Pen p) {
        String wall = new String[] {"orange_terracotta", "red_terracotta", "yellow_terracotta"}[this.random.nextInt(3)];
        for (int r = -4; r <= 4; r++) {
            for (int f = -4; f <= 4; f++) {
                boolean rim = Math.abs(r) == 4 || Math.abs(f) == 4;
                boolean corner = Math.abs(r) == 4 && Math.abs(f) == 4;
                p.foot(r, f, rim ? "polished_blackstone_bricks" : "smooth_red_sandstone");
                for (int y = 1; y <= 4; y++) {
                    if (rim) {
                        p.put(r, y, f, corner || y == 1 ? "polished_blackstone_bricks" : wall);
                    } else {
                        p.clear(r, y, f);
                    }
                }
                p.put(r, 5, f, rim ? "polished_blackstone_bricks" : "cut_red_sandstone");
                if (corner) {
                    p.put(r, 6, f, "polished_blackstone_brick_wall");
                    p.put(r, 7, f, "ochre_froglight");
                } else if (rim) {
                    p.put(r, 6, f, p.slab("red_sandstone", false));
                }
            }
        }
        // a smaller room on the roof under a copper dome
        for (int y = 6; y <= 8; y++) {
            for (int r = -2; r <= 2; r++) {
                for (int f = -2; f <= 2; f++) {
                    if (Math.abs(r) == 2 || Math.abs(f) == 2) {
                        boolean corner = Math.abs(r) == 2 && Math.abs(f) == 2;
                        p.put(r, y, f, corner ? "polished_blackstone_bricks" : y == 7 && (r == 0 || f == 0) ? "orange_stained_glass" : wall);
                    }
                }
            }
        }
        for (int i = 0; i < 3; i++) {
            int half = 2 - i;
            for (int r = -half; r <= half; r++) {
                for (int f = -half; f <= half; f++) {
                    if (Math.abs(r) == half || Math.abs(f) == half) {
                        p.put(r, 9 + i, f, "waxed_cut_copper");
                    }
                }
            }
        }
        p.put(0, 12, 0, "waxed_lightning_rod");
        // windows with a grate, the door, and a fire on both sides of it
        for (int side = -1; side <= 1; side += 2) {
            for (int f = -1; f <= 1; f++) {
                p.put(side * 4, 3, f, "waxed_copper_grate");
            }
            p.put(side * 2, 3, 4, "waxed_copper_grate");
            p.put(side * 2, 3, -4, "waxed_copper_grate");
            p.put(side * 2, 0, 5, "polished_blackstone_bricks");
            p.put(side * 2, 1, 5, "polished_blackstone_bricks");
            p.put(side * 2, 2, 5, Blocks.CAMPFIRE.defaultBlockState());
        }
        p.door(0, 4, "waxed_copper");
        p.put(0, 0, 5, this.people.trim);
        // inside
        p.bed(2, 0, "orange");
        p.put(3, 1, -3, "blast_furnace");
        p.put(-3, 1, -3, "smithing_table");
        p.put(-3, 1, -2, "anvil");
        p.put(-3, 1, 1, "barrel");
        this.goods(p, 0, -3, this.random.nextInt(4));
        p.put(0, 1, 0, "orange_carpet");
        p.put(0, 1, 1, "red_carpet");
        p.put(0, 4, 0, Blocks.LANTERN.defaultBlockState().setValue(BlockStateProperties.HANGING, true));
    }

    private void emberHall(Pen p) {
        // a stepped pyramid with a fire on top
        int[] half = {8, 6, 4};
        for (int tier = 0; tier < 3; tier++) {
            int h = half[tier];
            int base = tier * 5;
            for (int r = -h; r <= h; r++) {
                for (int f = -h; f <= h; f++) {
                    boolean rim = Math.abs(r) == h || Math.abs(f) == h;
                    boolean corner = Math.abs(r) == h && Math.abs(f) == h;
                    if (tier == 0) {
                        p.foot(r, f, rim ? "polished_blackstone_bricks" : (r + f & 1) == 0 ? "smooth_red_sandstone" : "polished_blackstone");
                    }
                    for (int y = 1; y <= 5; y++) {
                        boolean pillar = corner || Math.floorMod(Math.abs(r) == h ? f : r, 4) == 0;
                        if (rim) {
                            p.put(r, base + y, f, y == 5 ? "chiseled_polished_blackstone" : pillar ? "polished_blackstone_bricks" : y == 1 ? "polished_blackstone_bricks" : y == 3 ? "orange_terracotta" : "red_terracotta");
                        } else if (y == 5) {
                            p.put(r, base + y, f, "cut_red_sandstone");
                        } else {
                            p.clear(r, base + y, f);
                        }
                    }
                    if (corner) {
                        p.put(r, base + 6, f, "waxed_chiseled_copper");
                        p.put(r, base + 7, f, "ochre_froglight");
                    }
                }
            }
        }
        for (int r = -2; r <= 2; r++) {
            for (int f = -2; f <= 2; f++) {
                boolean corner = Math.abs(r) == 2 && Math.abs(f) == 2;
                if (corner) {
                    for (int y = 16; y <= 19; y++) {
                        p.put(r, y, f, "polished_blackstone_brick_wall");
                    }
                }
                p.put(r, 20, f, "waxed_cut_copper");
                if (Math.abs(r) <= 1 && Math.abs(f) <= 1) {
                    p.put(r, 21, f, "waxed_cut_copper");
                }
            }
        }
        p.put(0, 22, 0, "waxed_chiseled_copper");
        p.put(0, 23, 0, "waxed_lightning_rod");
        p.put(0, 16, 0, "magma_block");
        p.put(0, 17, 0, Blocks.CAMPFIRE.defaultBlockState());
        // the gate, and copper lamps in the hall
        for (int r = -1; r <= 1; r++) {
            for (int y = 1; y <= 4; y++) {
                p.clear(r, y, 8);
            }
        }
        for (int side = -1; side <= 1; side += 2) {
            for (int y = 1; y <= 5; y++) {
                p.put(side * 2, y, 8, "waxed_cut_copper");
            }
            p.put(side * 3, 0, 9, "polished_blackstone_bricks");
            p.put(side * 3, 1, 9, "polished_blackstone_bricks");
            p.put(side * 3, 2, 9, Blocks.CAMPFIRE.defaultBlockState());
            for (int f = -3; f <= 3; f += 6) {
                for (int y = 1; y <= 4; y++) {
                    p.put(side * 5, y, f, y == 3 ? "ochre_froglight" : "polished_blackstone_bricks");
                }
            }
            p.bench(side * 4, -1);
        }
        this.throne(p, "polished_blackstone", "red_wool");
        for (int f = -3; f <= 7; f++) {
            p.put(0, 1, f, f == -3 ? "air" : "red_carpet");
        }
    }

    private void emberTower(Pen p) {
        for (int y = 0; y <= 13; y++) {
            int half = y < 2 ? 2 : 1;
            for (int r = -half; r <= half; r++) {
                for (int f = -half; f <= half; f++) {
                    boolean corner = Math.abs(r) == half && Math.abs(f) == half;
                    String id = corner || y < 2 ? "polished_blackstone_bricks" : r == 0 && f == 0 ? "blackstone" : y % 4 == 3 ? "orange_terracotta" : "red_terracotta";
                    if (y == 0) {
                        p.foot(r, f, id);
                    } else {
                        p.put(r, y, f, id);
                    }
                }
            }
        }
        for (int r = -2; r <= 2; r++) {
            for (int f = -2; f <= 2; f++) {
                p.put(r, 14, f, "waxed_cut_copper");
                if (Math.abs(r) == 2 && Math.abs(f) == 2) {
                    p.put(r, 15, f, "ochre_froglight");
                } else if (Math.abs(r) == 2 || Math.abs(f) == 2) {
                    p.put(r, 15, f, p.slab("polished_blackstone_brick", false));
                }
            }
        }
        p.put(0, 15, 0, "magma_block");
        p.put(0, 16, 0, Blocks.CAMPFIRE.defaultBlockState());
    }

    private void emberMonument(Pen p) {
        // a pillar of blackstone with copper bands, burning at its foot
        for (int r = -3; r <= 3; r++) {
            for (int f = -3; f <= 3; f++) {
                boolean rim = Math.abs(r) == 3 || Math.abs(f) == 3;
                p.put(r, 0, f, rim ? "polished_blackstone_bricks" : "blackstone");
                if (rim) {
                    p.put(r, 1, f, Math.abs(r) == 3 && Math.abs(f) == 3 ? PlanetType.block("waxed_chiseled_copper") : p.slab("polished_blackstone_brick", false));
                } else if (Math.abs(r) == 2 && Math.abs(f) == 2) {
                    p.put(r, 0, f, "magma_block");
                    p.put(r, 1, f, Blocks.CAMPFIRE.defaultBlockState());
                }
            }
        }
        for (int y = 1; y <= 12; y++) {
            for (int r = -1; r <= 1; r++) {
                for (int f = -1; f <= 1; f++) {
                    boolean corner = Math.abs(r) == 1 && Math.abs(f) == 1;
                    if (y <= 9 || !corner && y <= 11 || r == 0 && f == 0) {
                        p.put(r, y, f, y % 4 == 0 ? "waxed_cut_copper" : r == 0 && f == 0 && y > 11 ? "ochre_froglight" : "polished_blackstone_bricks");
                    }
                }
            }
        }
    }

    // ------------------------------------------------------------------ what every hall has

    private void throne(Pen p, String id, String cloth) {
        BlockState seat = p.stairs(id, Direction.NORTH);
        p.put(0, 1, -4, seat);
        p.put(0, 2, -5, cloth);
        p.put(0, 1, -5, cloth);
        p.put(0, 3, -5, this.people.light);
        for (int side = -1; side <= 1; side += 2) {
            p.put(side, 1, -5, cloth);
            p.put(side, 2, -5, this.people.post);
        }
        this.treasure(p, 2, 1, -4);
        p.put(-2, 1, -4, "barrel");
    }
}
