package dev.stone.solsmod.pearl;

import it.unimi.dsi.fastutil.longs.Long2ByteOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2DoubleOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2LongOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Direction.Axis;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

public final class NpcPath {
    private static final int MAX_NODES = 1500;
    public static final int NODES_PER_TICK = 5000;
    public static int nodesLeft = 5000;
    public static boolean lastExhausted;
    private static final int MAX_RANGE = 80;
    private static int searchCap;
    private static final Direction[] FLAT = new Direction[]{Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST};
    private static final Long2ByteOpenHashMap CACHE = new Long2ByteOpenHashMap();
    private static boolean caching;
    private static final byte PASS = 1;
    private static final byte FLOOR = 2;
    private static final byte WATER = 4;
    private static final byte KNOWN = 8;

    public static List<NpcPath.Node> find(Level level, BlockPos start, BlockPos goal) {
        return find(level, start, goal, 0);
    }

    public static List<NpcPath.Node> find(Level level, BlockPos start, BlockPos goal, int dig) {
        return find(level, start, goal, dig, true);
    }

    public static List<NpcPath.Node> findNear(Level level, BlockPos start, BlockPos goal, int maxNodes) {
        searchCap = maxNodes;

        List var4;
        try {
            var4 = find(level, start, goal, 0, false);
        } finally {
            searchCap = 0;
        }

        return var4;
    }

    public static List<NpcPath.Node> find(Level level, BlockPos start, BlockPos goal, int dig, boolean canPlace) {
        if (tickCache) { // NpcBrain's tick already caches block info for every search this tick
            return search(level, start, goal, dig, canPlace);
        }
        CACHE.clear();
        caching = true;

        List var5;
        try {
            var5 = search(level, start, goal, dig, canPlace);
        } finally {
            caching = false;
            CACHE.clear();
        }

        return var5;
    }

    // ---- performance: shared block info for a whole NPC tick + direct chunk access ----
    private static boolean tickCache;
    private static Level chunkLevel;
    private static long chunkKey = Long.MIN_VALUE;
    private static net.minecraft.world.level.chunk.LevelChunk chunk;
    private static final it.unimi.dsi.fastutil.objects.Reference2ByteOpenHashMap<BlockState> DANGER = new it.unimi.dsi.fastutil.objects.Reference2ByteOpenHashMap<>();
    private static final BlockState UNLOADED = Blocks.BARRIER.defaultBlockState();

    /**
     * Called by NpcBrain at the start of each level tick: every path search and block check during the tick shares
     * one block-info cache (many NPCs path through the same blocks), cleared again at the end of the tick.
     */
    public static void beginTick() {
        CACHE.clear();
        DANGER.clear();
        chunkLevel = null;
        chunk = null;
        chunkKey = Long.MIN_VALUE;
        tickCache = true;
    }

    public static void endTick() {
        tickCache = false;
        CACHE.clear();
        chunkLevel = null;
        chunk = null;
    }

    /** An NPC changed this block: forget what the cache knew about it (and the block above, whose floor it is). */
    public static void changed(BlockPos p) {
        CACHE.remove(p.asLong());
        CACHE.remove(p.above().asLong());
    }

    /**
     * Block lookup that skips the chunk-cache lookup on every call (it remembers the last chunk) and never loads or
     * generates a chunk: blocks in chunks that aren't loaded count as solid walls.
     */
    private static BlockState bs(Level level, BlockPos p) {
        if (!(level instanceof net.minecraft.server.level.ServerLevel sl) || !sl.getServer().isSameThread()) {
            return level.getBlockState(p);
        }
        if (level.isOutsideBuildHeight(p)) {
            return Blocks.VOID_AIR.defaultBlockState();
        }
        int cx = p.getX() >> 4;
        int cz = p.getZ() >> 4;
        long key = ((long) cx & 0xFFFFFFFFL) | ((long) cz << 32);
        if (level != chunkLevel || key != chunkKey) {
            chunkLevel = level;
            chunkKey = key;
            chunk = sl.getChunkSource().getChunkNow(cx, cz);
        }
        return chunk == null ? UNLOADED : chunk.getBlockState(p);
    }

    private static net.minecraft.world.level.material.FluidState fs(Level level, BlockPos p) {
        return bs(level, p).getFluidState();
    }

    private static List<NpcPath.Node> search(Level level, BlockPos start, BlockPos goal, int dig, boolean canPlace) {
        // long-keyed maps: much cheaper than HashMap<BlockPos, ...> for thousands of nodes
        Long2DoubleOpenHashMap g = new Long2DoubleOpenHashMap();
        g.defaultReturnValue(Double.NaN);
        Long2LongOpenHashMap from = new Long2LongOpenHashMap();
        it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<NpcPath.Move> how = new it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap<>();
        PriorityQueue<NpcPath.Open> open = new PriorityQueue<>((a, b) -> Double.compare(a.f, b.f));
        g.put(start.asLong(), 0.0);
        open.add(new NpcPath.Open(start, h(start, goal)));
        BlockPos best = start;
        double bestH = h(start, goal);
        int expanded = 0;
        int limit = Math.min(searchCap > 0 ? searchCap : 1500, Math.max(100, nodesLeft));

        while (!open.isEmpty() && expanded < limit) {
            NpcPath.Open cur = open.poll();
            BlockPos p = cur.pos;
            double gp = g.get(p.asLong());
            if (!(cur.f > gp + h(p, goal) + 1.0E-6)) {
                expanded++;
                double hp = h(p, goal);
                if (hp < bestH) {
                    bestH = hp;
                    best = p;
                }

                if (Math.abs(p.getX() - goal.getX()) + Math.abs(p.getZ() - goal.getZ()) <= 1 && Math.abs(p.getY() - goal.getY()) <= 1) {
                    best = p;
                    break;
                }

                NpcPath.Move came = how.get(p.asLong());
                boolean placedFloor = came == NpcPath.Move.PILLAR || came == NpcPath.Move.BRIDGE;
                List<NpcPath.Step> steps = (List<NpcPath.Step>)(placedFloor && dig > 0 ? new ArrayList<>() : neighbors(level, p));
                if (dig > 0) {
                    steps.addAll(digSteps(level, p, goal, dig, placedFloor, canPlace));
                    if (placedFloor) {
                        for (Direction d : FLAT) {
                            BlockPos q = p.relative(d);
                            if (standable(level, q)) {
                                steps.add(new NpcPath.Step(q, NpcPath.Move.WALK, 1.0));
                            }
                        }
                    }
                }

                for (NpcPath.Step st : steps) {
                    BlockPos q = st.pos;
                    if (Math.abs(q.getX() - start.getX()) <= 80 && Math.abs(q.getZ() - start.getZ()) <= 80) {
                        double ng = gp + st.cost;
                        long qk = q.asLong();
                        double old = g.get(qk);
                        if (Double.isNaN(old) || ng < old - 1.0E-6) {
                            g.put(qk, ng);
                            from.put(qk, p.asLong());
                            how.put(qk, st.move);
                            open.add(new NpcPath.Open(q, ng + h(q, goal)));
                        }
                    }
                }
            }
        }

        nodesLeft -= expanded;
        lastExhausted = open.isEmpty() && Math.abs(best.getX() - goal.getX()) + Math.abs(best.getZ() - goal.getZ()) > 1;
        List<NpcPath.Node> path = new ArrayList<>();

        long startKey = start.asLong();
        for (long pk = best.asLong(); pk != startKey && from.containsKey(pk) && path.size() < 100000; pk = from.get(pk)) {
            path.add(new NpcPath.Node(BlockPos.of(pk), how.get(pk)));
        }

        Collections.reverse(path);
        return smooth(level, start, path);
    }

    private static List<NpcPath.Node> smooth(Level level, BlockPos start, List<NpcPath.Node> path) {
        if (path.size() < 3) {
            return path;
        } else {
            List<NpcPath.Node> out = new ArrayList<>();
            BlockPos from = start;
            int i = 0;

            while (i < path.size()) {
                int far = i;

                for (int j = i; j < path.size() && j < i + 12; far = j++) {
                    NpcPath.Node n = path.get(j);
                    if (n.move() != NpcPath.Move.WALK || n.pos().getY() != from.getY() || !straight(level, from, n.pos())) {
                        break;
                    }
                }

                NpcPath.Node keep = path.get(far);
                out.add(keep);
                from = keep.pos();
                i = far + 1;
            }

            return out;
        }
    }

    private static boolean straight(Level level, BlockPos a, BlockPos b) {
        double dx = b.getX() - a.getX();
        double dz = b.getZ() - a.getZ();
        double len = Math.sqrt(dx * dx + dz * dz);
        int steps = (int)Math.ceil(len / 0.4);

        for (int k = 1; k <= steps; k++) {
            double f = (double)k / steps;

            for (double off = -0.3; off <= 0.31; off += 0.6) {
                double px = a.getX() + 0.5 + dx * f + -dz / Math.max(len, 0.001) * off;
                double pz = a.getZ() + 0.5 + dz * f + dx / Math.max(len, 0.001) * off;
                BlockPos c = BlockPos.containing(px, a.getY(), pz);
                if (!standable(level, c) || water(level, c)) {
                    return false;
                }
            }
        }

        return true;
    }

    private static double h(BlockPos a, BlockPos b) {
        double dx = a.getX() - b.getX();
        double dy = a.getY() - b.getY();
        double dz = a.getZ() - b.getZ();
        return Math.sqrt(dx * dx + dy * dy * 1.5 + dz * dz);
    }

    private static List<NpcPath.Step> neighbors(Level level, BlockPos p) {
        List<NpcPath.Step> out = new ArrayList<>(12);
        boolean inWater = water(level, p);
        boolean onClimb = climbable(level, p);
        boolean grounded = solidFloor(level, p) || onClimb;

        for (Direction d : FLAT) {
            BlockPos q = p.relative(d);
            if (standable(level, q)) {
                out.add(new NpcPath.Step(q, !inWater && !water(level, q) ? NpcPath.Move.WALK : NpcPath.Move.SWIM, water(level, q) ? 1.3 : 1.0));
            } else if (passable(level, q) && passable(level, q.above())) {
                for (int k = 1; k <= 3; k++) {
                    BlockPos down = q.below(k);
                    if (!passable(level, down)) {
                        break;
                    }

                    if (standable(level, down)) {
                        out.add(new NpcPath.Step(down, NpcPath.Move.DROP, 1.0 + k * 0.4));
                        break;
                    }
                }

                if (grounded && !inWater && passable(level, p.above(2)) && passable(level, q.above(2))) {
                    BlockPos gap = q;

                    for (int len = 2; len <= 3; len++) {
                        BlockPos land = p.relative(d, len);
                        if (!passable(level, gap) || !passable(level, gap.above()) || !passable(level, gap.above(2)) || !safeBelow(level, gap, 3)) {
                            break;
                        }

                        if (standable(level, land) && passable(level, land.above(2))) {
                            out.add(new NpcPath.Step(land, NpcPath.Move.JUMP_GAP, len + 2.0));
                            break;
                        }

                        if (standable(level, land.below()) && passable(level, land.above())) {
                            out.add(new NpcPath.Step(land.below(), NpcPath.Move.JUMP_GAP, len + 2.0));
                            break;
                        }

                        gap = land;
                    }
                }
            }

            BlockPos up = q.above();
            if (grounded && !standable(level, q) && standable(level, up) && passable(level, p.above(2))) {
                out.add(new NpcPath.Step(up, NpcPath.Move.STEP_UP, 1.6));
            }
        }

        for (int i = 0; i < 4; i++) {
            Direction a = FLAT[i < 2 ? 0 : 1];
            Direction b = FLAT[i % 2 == 0 ? 2 : 3];
            BlockPos qx = p.relative(a).relative(b);
            if (standable(level, qx)
                && passable(level, p.relative(a))
                && passable(level, p.relative(a).above())
                && passable(level, p.relative(b))
                && passable(level, p.relative(b).above())) {
                out.add(new NpcPath.Step(qx, water(level, qx) ? NpcPath.Move.SWIM : NpcPath.Move.WALK, water(level, qx) ? 2.8 : 1.42));
            }
        }

        if (onClimb) {
            BlockPos up = p.above();
            if ((climbable(level, up) || standable(level, up)) && passable(level, up.above())) {
                out.add(new NpcPath.Step(up, NpcPath.Move.CLIMB, 1.2));
            }
        }

        BlockPos below = p.below();
        if (climbable(level, below) && passable(level, below)) {
            out.add(new NpcPath.Step(below, NpcPath.Move.CLIMB, 1.2));
        }

        if (inWater) {
            BlockPos up = p.above();
            if ((water(level, up) || standable(level, up)) && passable(level, up.above())) {
                out.add(new NpcPath.Step(up, NpcPath.Move.SWIM, 1.5));
            }

            if (water(level, below) && passable(level, below)) {
                out.add(new NpcPath.Step(below, NpcPath.Move.SWIM, 1.5));
            }
        }

        return out;
    }

    public static boolean breakable(Level level, BlockPos p, int dig) {
        return NpcBuild.isBuildBlock(p) ? false : breakableAny(level, p, dig);
    }

    public static boolean breakableAny(Level level, BlockPos p, int dig) {
        BlockState s = bs(level, p);
        if (!s.isAir() && fs(level, p).isEmpty()) {
            float hardness = s.getDestroySpeed(level, p);
            if (hardness < 0.0F || hardness > 50.0F || s.hasBlockEntity()) {
                return false;
            } else {
                return dig >= 2
                    ? true
                    : s.is(BlockTags.BASE_STONE_OVERWORLD)
                        || s.is(BlockTags.BASE_STONE_NETHER)
                        || s.is(BlockTags.DIRT)
                        || s.is(BlockTags.SAND)
                        || s.is(Blocks.GRAVEL)
                        || BuiltInRegistries.BLOCK.getKey(s.getBlock()).getPath().endsWith("_ore")
                        || s.is(Blocks.ANCIENT_DEBRIS)
                        || s.is(BlockTags.LEAVES)
                        || s.is(BlockTags.SNOW)
                        || s.is(Blocks.CLAY)
                        || s.is(Blocks.TERRACOTTA)
                        || s.is(BlockTags.TERRACOTTA)
                        || s.is(Blocks.SANDSTONE)
                        || s.is(Blocks.RED_SANDSTONE)
                        || s.is(Blocks.ICE)
                        || s.is(Blocks.PACKED_ICE)
                        || s.is(Blocks.CALCITE)
                        || s.is(Blocks.TUFF)
                        || s.is(Blocks.DRIPSTONE_BLOCK)
                        || s.is(Blocks.SMOOTH_BASALT)
                        || s.is(Blocks.SOUL_SAND)
                        || s.is(Blocks.SOUL_SOIL)
                        || s.is(Blocks.END_STONE)
                        || s.is(Blocks.MOSS_BLOCK)
                        || s.is(Blocks.MUD);
            }
        } else {
            return false;
        }
    }

    private static boolean dangerousNear(Level level, BlockPos p) {
        for (Direction d : Direction.values()) {
            if (fs(level, p.relative(d)).is(FluidTags.LAVA) || fs(level, p.above().relative(d)).is(FluidTags.LAVA)) {
                return true;
            }
        }

        return false;
    }

    private static boolean clearable(Level level, BlockPos p, int dig) {
        return passable(level, p) || breakable(level, p, dig);
    }

    private static int digCost(Level level, BlockPos p) {
        return passable(level, p) ? 0 : 3 + (int)Math.min(8.0F, bs(level, p).getDestroySpeed(level, p) * 2.0F);
    }

    private static boolean floorOrPlaceable(Level level, BlockPos feet) {
        BlockPos b = feet.below();
        return !bs(level, b).getCollisionShape(level, b).isEmpty() || bs(level, b).canBeReplaced();
    }

    private static List<NpcPath.Step> digSteps(Level level, BlockPos p, BlockPos goal, int dig, boolean placedFloor, boolean canPlace) {
        List<NpcPath.Step> out = new ArrayList<>(8);

        for (Direction d : FLAT) {
            BlockPos q = p.relative(d);
            if (!standable(level, q) && clearable(level, q, dig) && clearable(level, q.above(), dig) && !dangerousNear(level, q)) {
                int c = digCost(level, q) + digCost(level, q.above());
                if (solidFloor(level, q)) {
                    out.add(new NpcPath.Step(q, NpcPath.Move.DIG, 1.0 + c));
                } else if (canPlace && bs(level, q.below()).canBeReplaced() && !water(level, q.below())) {
                    out.add(new NpcPath.Step(q, NpcPath.Move.BRIDGE, 5.5 + c));
                }
            }

            BlockPos up = q.above();
            if (goal.getY() > p.getY()
                && !standable(level, up)
                && clearable(level, up, dig)
                && clearable(level, up.above(), dig)
                && clearable(level, p.above(2), dig)
                && !bs(level, q).getCollisionShape(level, q).isEmpty()) {
                out.add(new NpcPath.Step(up, NpcPath.Move.DIG, 2.0 + digCost(level, up) + digCost(level, up.above()) + digCost(level, p.above(2))));
            }
        }

        BlockPos below = p.below();
        if (goal.getY() < p.getY() - 1
            && breakable(level, below, dig)
            && !bs(level, below.below()).getCollisionShape(level, below.below()).isEmpty()
            && !fs(level, below.below()).is(FluidTags.LAVA)) {
            out.add(new NpcPath.Step(below, NpcPath.Move.DIG_DOWN, 2.0 + digCost(level, below)));
        }

        if (canPlace && goal.getY() > p.getY() && (solidFloor(level, p) || placedFloor) && clearable(level, p.above(2), dig)) {
            out.add(new NpcPath.Step(p.above(), NpcPath.Move.PILLAR, 4.0 + digCost(level, p.above(2))));
        }

        return out;
    }

    public static boolean safeBelow(Level level, BlockPos p, int depth) {
        for (int k = 0; k <= depth; k++) {
            BlockPos q = p.below(k);
            if (fs(level, q).is(FluidTags.WATER)) {
                return true;
            }

            if (!passable(level, q)) {
                return !dangerous(bs(level, q)) && !fs(level, q).is(FluidTags.LAVA);
            }

            if (solidFloor(level, q)) {
                return true;
            }
        }

        return false;
    }

    public static boolean standable(Level level, BlockPos p) {
        return passable(level, p) && passable(level, p.above()) ? solidFloor(level, p) || climbable(level, p) || water(level, p) : false;
    }

    private static boolean solidFloor(Level level, BlockPos p) {
        return (info(level, p) & 2) != 0;
    }

    private static boolean solidFloorRaw(Level level, BlockPos p) {
        BlockPos b = p.below();
        BlockState s = bs(level, b);
        if (dangerous(s)) {
            return false;
        }
        net.minecraft.world.phys.shapes.VoxelShape shape = s.getCollisionShape(level, b);
        return !shape.isEmpty() && shape.max(Axis.Y) > 0.5;
    }

    private static byte info(Level level, BlockPos p) {
        long k = p.asLong();
        boolean caching = NpcPath.caching || tickCache;
        if (caching) {
            byte b = CACHE.get(k);
            if (b != 0) {
                return b;
            }
        }

        byte b = 8;
        if (passableRaw(level, p)) {
            b = (byte)(b | 1);
        }

        if (solidFloorRaw(level, p)) {
            b = (byte)(b | 2);
        }

        if (fs(level, p).is(FluidTags.WATER)) {
            b = (byte)(b | 4);
        }

        if (caching) {
            CACHE.put(k, b);
        }

        return b;
    }

    public static boolean passable(Level level, BlockPos p) {
        return (info(level, p) & 1) != 0;
    }

    private static boolean passableRaw(Level level, BlockPos p) {
        BlockState s = bs(level, p);
        if (dangerous(s) || fs(level, p).is(FluidTags.LAVA)) {
            return false;
        } else {
            return !s.is(BlockTags.WOODEN_DOORS) && !s.is(BlockTags.FENCE_GATES) ? s.getCollisionShape(level, p).isEmpty() || s.is(BlockTags.CLIMBABLE) : true;
        }
    }

    private static boolean dangerous(BlockState s) {
        byte known = DANGER.getOrDefault(s, (byte) 0);
        if (known != 0) {
            return known == 2;
        }
        boolean d = dangerousRaw(s);
        DANGER.put(s, (byte) (d ? 2 : 1));
        return d;
    }

    private static boolean dangerousRaw(BlockState s) {
        return s.is(Blocks.LAVA)
            || s.is(BlockTags.FIRE)
            || s.is(Blocks.MAGMA_BLOCK)
            || s.is(Blocks.CACTUS)
            || s.is(Blocks.SWEET_BERRY_BUSH)
            || s.is(Blocks.POWDER_SNOW)
            || s.is(BlockTags.CAMPFIRES)
            || s.is(Blocks.WITHER_ROSE)
            || s.is(Blocks.NETHER_PORTAL)
            || s.is(Blocks.END_PORTAL)
            || s.is(Blocks.END_GATEWAY);
    }

    private static boolean water(Level level, BlockPos p) {
        return (info(level, p) & 4) != 0;
    }

    private static boolean climbable(Level level, BlockPos p) {
        return bs(level, p).is(BlockTags.CLIMBABLE);
    }

    private NpcPath() {
    }

    public static final class Field {
        public final Level level;
        public final BlockPos goal;
        final int radius;
        final Long2LongOpenHashMap next = new Long2LongOpenHashMap();
        final Long2ByteOpenHashMap move = new Long2ByteOpenHashMap();
        final Long2DoubleOpenHashMap dist = new Long2DoubleOpenHashMap();
        public final LongOpenHashSet done = new LongOpenHashSet();
        final PriorityQueue<double[]> open = new PriorityQueue<>(Comparator.comparingDouble(a -> a[0]));
        public long madeAt;

        public Field(Level level, BlockPos goal, int radius, long now) {
            this.level = level;
            this.goal = goal;
            this.radius = radius;
            this.madeAt = now;
            this.dist.defaultReturnValue(Double.MAX_VALUE);
            this.dist.put(goal.asLong(), 0.0);
            this.open.add(new double[]{0.0, goal.asLong()});
        }

        public boolean finished() {
            return this.open.isEmpty() || this.done.size() >= 20000;
        }

        public void grow(int n) {
            boolean shared = NpcPath.tickCache;
            if (!shared) {
                NpcPath.CACHE.clear();
            }
            NpcPath.caching = true;

            try {
                while (n-- > 0 && !this.open.isEmpty() && this.done.size() < 20000) {
                    double[] top = this.open.poll();
                    long key = (long)top[1];
                    if (this.done.add(key)) {
                        BlockPos p = BlockPos.of(key);
                        double dp = this.dist.get(key);

                        for (NpcPath.Step st : NpcPath.neighbors(this.level, p)) {
                            BlockPos q = st.pos();
                            if (Math.abs(q.getX() - this.goal.getX()) <= this.radius
                                && Math.abs(q.getZ() - this.goal.getZ()) <= this.radius
                                && Math.abs(q.getY() - this.goal.getY()) <= 24) {
                                int dy = p.getY() - q.getY();
                                NpcPath.Move back;
                                switch (st.move()) {
                                    case STEP_UP:
                                        back = NpcPath.Move.DROP;
                                        break;
                                    case DROP:
                                        if (dy >= 2) {
                                            continue;
                                        }

                                        back = NpcPath.Move.STEP_UP;
                                        break;
                                    default:
                                        back = st.move();
                                }

                                long qk = q.asLong();
                                double nd = dp + st.cost();
                                if (nd < this.dist.get(qk) && !this.done.contains(qk)) {
                                    this.dist.put(qk, nd);
                                    this.next.put(qk, key);
                                    this.move.put(qk, (byte)back.ordinal());
                                    this.open.add(new double[]{nd, qk});
                                }
                            }
                        }
                    }
                }
            } finally {
                NpcPath.caching = false;
                if (!shared) {
                    NpcPath.CACHE.clear();
                }
            }
        }

        public boolean knows(BlockPos from) {
            return from.equals(this.goal) || this.done.contains(from.asLong()) && this.next.containsKey(from.asLong());
        }

        public List<NpcPath.Node> pathFrom(BlockPos from, int max) {
            List<NpcPath.Node> out = new ArrayList<>();
            long k = from.asLong();
            NpcPath.Move[] moves = NpcPath.Move.values();

            for (int i = 0; i < max && k != this.goal.asLong() && this.next.containsKey(k); i++) {
                long nk = this.next.get(k);
                out.add(new NpcPath.Node(BlockPos.of(nk), moves[this.move.get(k)]));
                k = nk;
            }

            return out;
        }
    }

    public static enum Move {
        WALK,
        STEP_UP,
        DROP,
        JUMP_GAP,
        CLIMB,
        SWIM,
        DIG,
        DIG_DOWN,
        BRIDGE,
        PILLAR;
    }

    public record Node(BlockPos pos, NpcPath.Move move) {
    }

    private record Open(BlockPos pos, double f) {
    }

    private record Step(BlockPos pos, NpcPath.Move move, double cost) {
    }
}
