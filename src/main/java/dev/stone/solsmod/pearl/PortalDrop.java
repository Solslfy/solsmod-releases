package dev.stone.solsmod.pearl;

import com.zack858.orbitalstrikewemmbu.WitherCannon;
import dev.stone.solsmod.sub.SubSettings;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Direction.Axis;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.Mannequin;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.NetherPortalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Pearl Drop "portal drop" mode: instead of pearls falling from the sky, nether portals open where you aim (or around its spawn map or block) and the
 * NPCs and players shoot out of them in arcs (like the Portal Cannon's TNT carts). A swarm of them: they're spread wide
 * over the area, all facing the same way and hovering at different heights (under a roof they stand on the floor).
 * One each for up to {@link #SWARM} people, then about 1 per 3, at most {@link #MAX_PORTALS}. Nobody takes fall damage from the launch, and the portals disappear afterwards, putting back whatever
 * blocks were there. A drop of more than {@link BigDrop#FROM}, or onto spots further than {@link BigDrop#PEARL_RADIUS}
 * from their middle, falls as pearls instead. What the portals replace is written down first ({@link PortalBlocks}), so a
 * crash doesn't leave them in the world. A restart while people are still waiting brings them all out at once and takes
 * the portals away first.
 */
public final class PortalDrop {
    /** Tag on NPCs that are still flying out of a portal: their brain leaves them alone until they land. */
    public static final String FLYING = "solsmod_portal_flying";
    private static final String DEST = "solsmod_pd_dest:";
    private static final int PER_PORTAL = 3;
    /** A small drop still opens this many (or one each). */
    static final int SWARM = 12;
    /** How far apart the portals are spread, in blocks: the swarm is about this times the root of their number wide. */
    private static final double SPREAD = 5.0;
    /** Out in the open a portal hovers 1 to this many blocks up. */
    private static final int HOVER = 7;
    /** With a spawn map: how far from the aim point the portals open, and how many blocks above the ground. */
    private static final int MAP_DISTANCE = 28;
    private static final int MAP_HEIGHT = 20;
    /** In the nether portals only open on floors this far up or down from there. */
    private static final int UNDER_ROOF = 6;
    private static final int MAX_PORTALS = 100;
    private static final int MIN_FLIGHT = 18;
    /** Under a roof: how many throws are tried to find one that comes down on a floor. */
    private static final int THROWS = 16;
    /** Under a roof: how far from lava that's aimed at there's looked for ground. */
    private static final int SHORE = 32;
    /** Ticks after which a flight that hasn't come down counts as one that doesn't. */
    private static final int LONGEST = 100;
    private static final int MAX_FLIGHT = 70;
    private static final int VANISH_AFTER = 10; // ticks after the last one comes out (half a second)
    private static final int OPEN_DELAY = 40; // ticks a portal swirls after opening before the first one comes out
    private static final List<Run> RUNS = new ArrayList<>();
    /** Players launched out of a portal -> game time until which they take no fall damage. */
    private static final Map<UUID, Long> SAFE = new HashMap<>();
    /** Players still in the air after a launch: a restart or leaving puts them down, or they'd come back falling. */
    private static final Map<UUID, Flight> FLYERS = new HashMap<>();
    /** NPCs still in the air after a launch. */
    private static final List<LivingEntity> AIRBORNE = new ArrayList<>();

    public static void register() {
        ServerTickEvents.END_SERVER_TICK.register(PortalDrop::tick);
        ServerTickEvents.END_SERVER_TICK.register(PortalBlocks::tick);
        ServerLifecycleEvents.SERVER_STARTED.register(PortalBlocks::load);
        ServerLifecycleEvents.SERVER_STOPPING.register(PortalDrop::finishNow);
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> putDown(handler.player, FLYERS.remove(handler.player.getUUID())));
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            PortalBlocks.stopped();
            FLYERS.clear();
            RUNS.clear();
            SAFE.clear();
            AIRBORNE.clear();
        });
        // one that was saved in the air (a restart) still lands on its own spot
        ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> {
            if (entity instanceof Mannequin npc && npc.entityTags().contains(FLYING)) {
                AIRBORNE.add(npc);
            }
        });
        ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) -> {
            if (!source.is(DamageTypes.FALL)) {
                return true;
            }
            if (entity.entityTags().contains(FLYING)) {
                return false;
            }
            Long until = SAFE.get(entity.getUUID());
            return until == null || entity.level().getGameTime() > until;
        });
    }

    /** Sends the players, then this drop's NPCs, out of portals. */
    static void start(ServerLevel level, BlockPos aimed, List<PearlDrop.Target> players, BigDrop.Slots slots,
                      String blockTag, String owner, boolean fresh, long drop, List<Long> picked) {
        BlockPos target = PearlDrop.underRoof(level, aimed.getY() + 1) ? onGround(level, aimed) : aimed;
        int total = players.size() + slots.size();
        int n = portalsFor(total);
        RandomSource rnd = level.getRandom();
        double radius = n == 1 ? 0 : SPREAD * Math.sqrt(n);
        // spawn map: everyone flies to their picked block anyway, so the portals open farther out and higher up
        boolean far = !picked.isEmpty();
        double ring = far ? MAP_DISTANCE : 0;
        WitherCannon.keepLoaded(level, target.getX(), target.getZ(), ring + radius + 16.0, 400);
        Run run = new Run(level, blockTag, owner, fresh, drop, players, slots);

        // spots: a sunflower spiral around the aim point, at least 7 blocks apart
        List<BlockPos> spots = new ArrayList<>();
        for (int i = 0, tries = 0; spots.size() < n && tries < n * 30; tries++, i++) {
            double r = ring + (n == 1 && spots.isEmpty() ? 0 : Math.min(radius, SPREAD * Math.sqrt(i + 0.5) + rnd.nextDouble() * 3.0 - 1.5));
            double a = i * 2.399963 + rnd.nextDouble() * 0.5;
            int x = target.getX() + (int) Math.round(Math.cos(a) * r);
            int z = target.getZ() + (int) Math.round(Math.sin(a) * r);
            boolean ok = true;
            for (BlockPos o : spots) {
                if (o.distToCenterSqr(x, o.getY(), z) < 49) {
                    ok = false;
                    break;
                }
            }
            if (ok) {
                int y = PearlDrop.underRoof(level, target.getY() + 1) ? PearlDrop.openFloor(level, x, z, target.getY() + 1, UNDER_ROOF)
                    : PearlDrop.ground(level, x, z, target.getY() + 1);
                if (y == PearlDrop.NO_FLOOR) {
                    continue; // over lava or in rock: that's the roof, or another cave
                }
                // (in a cave they stay under its ceiling)
                int high = Math.min((int) PearlDrop.freeAbove(level, new Vec3(x + 0.5, y, z + 0.5), y + MAP_HEIGHT + 6.0) - 6, level.getMaxY() - 8);
                // hovering, each at its own height (under a roof whoever comes out needs the floor)
                int up = PearlDrop.underRoof(level, target.getY() + 1) ? 0 : 1 + rnd.nextInt(HOVER);
                int at = far ? Math.max(y, high - rnd.nextInt(HOVER + 4)) : Math.max(y, Math.min(y + up, high));
                spots.add(new BlockPos(x, at, z));
            }
        }
        if (spots.isEmpty()) {
            spots.add(target.above(3));
        }
        // every portal opens at once, swirls for a moment, then everyone comes out together
        // (about 2 seconds after using the rod)
        Axis facing = rnd.nextBoolean() ? Axis.X : Axis.Z;
        for (BlockPos spot : spots) {
            run.plans.add(new Plan(spot, facing, 0));
        }
        for (int i = 0; i < total; i++) {
            run.plans.get(i % run.plans.size()).queue.add(i);
        }
        run.fallback = target.above(3);
        run.middle = new BigDrop.Middle(target.getX() + 0.5, target.getZ() + 0.5, target.getY() + 1);
        if (!picked.isEmpty()) {
            // spawn map: everyone flies out of the portal to their own picked block
            List<Long> order = new ArrayList<>(picked);
            java.util.Collections.shuffle(order, new java.util.Random(total * 31L + picked.size()));
            for (int i = 0; i < total; i++) {
                long goal = onFloor(level, order.get(i % order.size()), target);
                run.dest.put(i, goal);
                // one flight time for everyone (the farthest one's), so they all land together
                BlockPos from = run.plans.get(i % run.plans.size()).spot;
                run.flight = Math.max(run.flight, flightTicks(Math.hypot(SpawnMap.x(goal) + 0.5 - from.getX(), SpawnMap.z(goal) + 0.5 - from.getZ())));
            }
        }
        dev.stone.solsmod.SolsMod.LOGGER.info("Portal drop: {} portals for {} NPCs/players", run.plans.size(), total);
        RUNS.add(run);
    }

    /** Under a roof: what's aimed at, or the ground nearest to it when that's lava, a wall or the ceiling. */
    private static BlockPos onGround(ServerLevel level, BlockPos aimed) {
        int x = aimed.getX();
        int z = aimed.getZ();
        int near = aimed.getY() + 1;
        if (PearlDrop.openFloor(level, x, z, near, UNDER_ROOF) != PearlDrop.NO_FLOOR) {
            return aimed;
        }
        if (!level.getBlockState(aimed.above()).getCollisionShape(level, aimed.above()).isEmpty()) {
            int below = PearlDrop.floorNear(level, x, z, near, UNDER_ROOF); // a ceiling or a wall
            if (below != PearlDrop.NO_FLOOR) {
                return new BlockPos(x, below - 1, z);
            }
        }
        for (int i = 1; i <= SHORE * SHORE; i++) { // a sunflower outwards: about one try per 3 blocks
            double far = Math.sqrt(i);
            BlockPos at = BlockPos.containing(x + 0.5 + Math.cos(i * 2.399963) * far, near, z + 0.5 + Math.sin(i * 2.399963) * far);
            if (level.getChunkSource().getChunkNow(at.getX() >> 4, at.getZ() >> 4) != null) {
                int floor = PearlDrop.openFloor(level, at.getX(), at.getZ(), near, UNDER_ROOF);
                if (floor != PearlDrop.NO_FLOOR) {
                    return at.atY(floor - 1);
                }
            }
        }
        return aimed;
    }

    /** Under a roof: a picked block over lava or in rock becomes the nearest one towards the middle with a floor. */
    private static long onFloor(ServerLevel level, long goal, BlockPos middle) {
        if (!PearlDrop.underRoof(level, middle.getY() + 1)) {
            return goal;
        }
        level.getChunk(SpawnMap.x(goal) >> 4, SpawnMap.z(goal) >> 4);
        Vec3 at = PearlDrop.spot(level, SpawnMap.x(goal) + 0.5, SpawnMap.z(goal) + 0.5, new BigDrop.Middle(middle.getX() + 0.5, middle.getZ() + 0.5, middle.getY() + 1));
        return at == null ? goal : SpawnMap.pack((int) Math.floor(at.x), (int) Math.floor(at.z));
    }

    /** Is this part of a portal that a drop has open right now? */
    public static boolean isPortal(ServerLevel level, BlockPos pos) {
        return RUNS.stream().anyMatch(run -> run.level == level && run.before.containsKey(pos));
    }

    /** Whether this block has portals open, or somebody from them is still in the air. */
    static boolean running(String blockTag) {
        return RUNS.stream().anyMatch(run -> run.blockTag.equals(blockTag))
            // (one that flew to where nothing ticks stays in the air until somebody comes near: not waited for)
            || AIRBORNE.stream().anyMatch(npc -> !npc.isRemoved() && npc.entityTags().contains(blockTag)
                && npc.level() instanceof ServerLevel level && level.isPositionEntityTicking(npc.blockPosition()))
            || FLYERS.values().stream().anyMatch(f -> f.blockTag.equals(blockTag));
    }

    /** This block's NPCs that haven't come out yet (null: every block's) don't come. Returns how many. */
    static int cancel(String blockTag) {
        int left = 0;
        for (Run run : RUNS) {
            if (blockTag == null || blockTag.equals(run.blockTag)) {
                for (Plan plan : run.plans) {
                    if (!plan.done) {
                        left += run.dropNpcs(plan.queue);
                    }
                }
                for (Portal p : run.portals) {
                    left += run.dropNpcs(p.queue);
                }
            }
        }
        return left;
    }

    /** The server stops: whoever is still waiting comes out now (they're saved), and no portal is left in the world. */
    public static void finishNow(MinecraftServer server) {
        for (Run run : RUNS) {
            for (Plan plan : run.plans) {
                if (!plan.done) {
                    plan.done = true;
                    run.open(plan);
                }
            }
            run.flush();
            for (Portal p : run.portals) {
                while (!p.queue.isEmpty()) {
                    run.spit(p, p.queue.poll());
                }
            }
            run.vanish();
        }
        RUNS.clear();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            putDown(p, FLYERS.remove(p.getUUID()));
        }
    }

    /** Someone still flying goes straight to where they were headed (or right below them). */
    private static void putDown(ServerPlayer player, Flight flight) {
        if (flight == null || player.level() != flight.level || player.onGround() && flight.level.getGameTime() > flight.since + 5) {
            return;
        }
        Long goal = flight.goal;
        Vec3 at = landing(flight.level, goal != null ? SpawnMap.x(goal) + 0.5 : player.getX(), goal != null ? SpawnMap.z(goal) + 0.5 : player.getZ(),
            goal != null ? flight.height : player.getBlockY());
        player.teleportTo(at.x, at.y, at.z);
        player.setDeltaMovement(Vec3.ZERO);
        player.resetFallDistance();
    }

    /** The ground there, under any leaves. */
    private static Vec3 landing(ServerLevel level, double x, double z, int near) {
        level.getChunk((int) Math.floor(x) >> 4, (int) Math.floor(z) >> 4);
        Vec3 ground = PearlDrop.landingFrom(level, x, z, new BigDrop.Middle(x, z, near));
        return ground != null ? ground : PearlDrop.underRoof(level, near) ? new Vec3(x, near, z) : new Vec3(x, SpawnMap.height(level, (int) Math.floor(x), (int) Math.floor(z)), z);
    }

    private record Flight(ServerLevel level, String blockTag, Long goal, int height, long since) {
    }

    private static void tick(MinecraftServer server) {
        if (!AIRBORNE.isEmpty()) {
            List<LivingEntity> flying = List.copyOf(AIRBORNE); // (landing can load a chunk, with others in it that are still flying)
            AIRBORNE.clear();
            flying.stream().filter(npc -> !npc.isRemoved() && stillFlying(npc)).forEach(AIRBORNE::add);
        }
        // landed: nothing left to put down
        FLYERS.entrySet().removeIf(e -> {
            ServerPlayer p = server.getPlayerList().getPlayer(e.getKey());
            Flight f = e.getValue();
            long age = f.level.getGameTime() - f.since;
            return p == null || p.level() != f.level || age > 200 || age > 5 && p.onGround();
        });
        // a sub server that was deleted meanwhile takes its drop with it
        RUNS.removeIf(run -> {
            boolean gone = server.getLevel(run.level.dimension()) != run.level;
            if (gone) {
                PortalBlocks.delete(run.file);
            }
            return gone;
        });
        if (RUNS.isEmpty()) {
            if (!SAFE.isEmpty()) {
                long now = server.overworld().getGameTime();
                SAFE.values().removeIf(t -> t < now - 1200);
            }
            return;
        }
        Iterator<Run> it = RUNS.iterator();
        while (it.hasNext()) {
            Run run = it.next();
            run.age++;
            boolean busy = false;
            String before = SubSettings.enter(run.level);
            for (Plan plan : run.plans) {
                if (plan.done) {
                    continue;
                }
                busy = true;
                if (run.age >= plan.opensAt) {
                    plan.done = true;
                    run.open(plan);
                }
            }
            run.flush();
            int swirl = Math.max(3, Math.min(25, 500 / Math.max(1, run.portals.size()))); // (fewer each in a big swarm)
            for (Portal p : run.portals) {
                if (p.queue.isEmpty()) {
                    continue;
                }
                busy = true;
                if (p.wait % 4 == 0) { // swirling before anyone comes out
                    run.level.sendParticles(ParticleTypes.PORTAL, p.center.x, p.center.y, p.center.z, swirl, 0.6, 1.2, 0.6, 0.8);
                }
                if (--p.wait <= 0) {
                    while (!p.queue.isEmpty()) {
                        run.spit(p, p.queue.poll());
                    }
                }
            }
            if (busy) {
                run.idle = 0;
            } else if (++run.idle >= VANISH_AFTER) {
                run.vanish();
                it.remove();
            }
            SubSettings.restore(before);
        }
    }

    /** A portal that hasn't opened yet: where, which way, when (ticks after the rod), and who comes out of it. */
    private static final class Plan {
        final BlockPos spot;
        final Axis axis;
        final int opensAt;
        final ArrayDeque<Integer> queue = new ArrayDeque<>();
        boolean done;

        Plan(BlockPos spot, Axis axis, int opensAt) {
            this.spot = spot;
            this.axis = axis;
            this.opensAt = opensAt;
        }
    }

    private static final class Portal {
        final Vec3 center;
        final Axis axis;
        final ArrayDeque<Integer> queue = new ArrayDeque<>();
        /** Under a roof: no throw from here came down on a floor. */
        boolean hemmedIn;
        int wait = OPEN_DELAY; // swirls for a moment after opening before anyone comes out

        Portal(Vec3 center, Axis axis) {
            this.center = center;
            this.axis = axis;
        }

        /** Which side of the portal that is on: 1, -1, or 0 for in it. */
        double outTo(Vec3 at) {
            return Math.signum(this.axis == Axis.X ? at.z - this.center.z : at.x - this.center.x);
        }

        /** The place this far along the portal and this far out of it, from its middle. */
        Vec3 beside(double across, double out) {
            return this.axis == Axis.X ? this.center.add(across, 0.0, out) : this.center.add(out, 0.0, across);
        }
    }

    private record Launch(Vec3 pos, Vec3 vel) {
    }

    private static final class Run {
        final ServerLevel level;
        final String blockTag;
        final String owner;
        final boolean fresh;
        final long drop;
        final List<PearlDrop.Target> players;
        final BigDrop.Slots slots;
        final List<Portal> portals = new ArrayList<>();
        final List<Plan> plans = new ArrayList<>();
        /** Where each one should land (spawn map), or nothing. */
        final Map<Integer, Long> dest = new HashMap<>();
        BlockPos fallback;
        BigDrop.Middle middle;
        /** Spawn map: ticks everyone spends in the air, so they all land on the same tick. */
        int flight = MIN_FLIGHT;
        int age;
        /** Every block we changed, with what was there before (put back when the portals vanish). */
        final Map<BlockPos, BlockState> before = new LinkedHashMap<>();
        /** Ground blocks under the frames (grass turns to dirt under obsidian: put it back). */
        final Map<BlockPos, BlockState> ground = new LinkedHashMap<>();
        /** Portals that are planned in but not in the world yet: they all go in together (see {@link #flush}). */
        private final Map<BlockPos, BlockState> pending = new LinkedHashMap<>();
        final List<UUID> launched = new ArrayList<>();
        int idle;
        /** Where what's replaced is written down, in case of a crash. */
        final Path file;

        Run(ServerLevel level, String blockTag, String owner, boolean fresh, long drop, List<PearlDrop.Target> players, BigDrop.Slots slots) {
            this.level = level;
            this.blockTag = blockTag;
            this.owner = owner;
            this.fresh = fresh;
            this.drop = drop;
            this.players = players;
            this.slots = slots;
            this.file = PortalBlocks.file(level.getServer());
        }

        int dropNpcs(ArrayDeque<Integer> queue) {
            int before = queue.size();
            queue.removeIf(i -> i >= this.players.size());
            return before - queue.size();
        }

        /** Opens a planned portal (with a sound and a burst); if it can't be built there, its people go elsewhere. */
        void open(Plan plan) {
            Portal p = this.buildEither(plan.spot, plan.axis);
            if (p != null) {
                this.opened(p, plan);
                return;
            }
            // blocked: hand the people to a portal that's still coming, else one that's open, else one near there
            for (Plan other : this.plans) {
                if (!other.done) {
                    other.queue.addAll(plan.queue);
                    return;
                }
            }
            if (!this.portals.isEmpty()) {
                this.portals.get(0).queue.addAll(plan.queue);
                return;
            }
            for (int i = 1; i <= 60 && p == null; i++) { // a sunflower outwards, up to about 12 blocks
                double far = 1.5 * Math.sqrt(i);
                int x = plan.spot.getX() + (int) Math.round(Math.cos(i * 2.399963) * far);
                int z = plan.spot.getZ() + (int) Math.round(Math.sin(i * 2.399963) * far);
                int y = PearlDrop.underRoof(this.level, this.middle.near()) ? PearlDrop.openFloor(this.level, x, z, this.middle.near(), UNDER_ROOF)
                    : PearlDrop.ground(this.level, x, z, this.middle.near());
                p = y == PearlDrop.NO_FLOOR ? null : this.buildEither(new BlockPos(x, y, z), plan.axis);
            }
            if (p == null) {
                p = this.buildEither(this.fallback, plan.axis);
            }
            // no room for a portal anywhere: they come without one rather than not at all
            this.opened(p != null ? p : new Portal(Vec3.atBottomCenterOf(plan.spot).add(0.0, 2.5, 0.0), plan.axis), plan);
        }

        private void opened(Portal p, Plan plan) {
            p.queue.addAll(plan.queue);
            this.portals.add(p);
            this.level.sendParticles(ParticleTypes.REVERSE_PORTAL, p.center.x, p.center.y, p.center.z, 20, 0.8, 1.4, 0.8, 0.1);
        }

        private Portal buildEither(BlockPos spot, Axis axis) {
            Portal p = this.plan(spot, axis);
            return p != null ? p : this.plan(spot, axis == Axis.X ? Axis.Z : Axis.X);
        }

        /** A portal at s, in the world right away, or null if something there can't be replaced. */
        Portal build(BlockPos s, Axis axis) {
            Portal p = this.plan(s, axis);
            this.flush();
            return p;
        }

        /** Writes down what the new portals replace and then puts them in the world: once for all of them, not once each. */
        void flush() {
            if (this.pending.isEmpty()) {
                return;
            }
            PortalBlocks.save(this.file, this.level, this.before, this.ground); // on disk before anything changes
            this.pending.forEach((q, state) -> this.level.setBlock(q, state, 18));
            this.pending.clear();
        }

        /** A 4x5 obsidian frame with its bottom at s, or null if something there can't be replaced. */
        private Portal plan(BlockPos s, Axis axis) {
            BlockPos base = s; // on the ground, the bottom obsidian row replaces the block just above it
            if (base.getY() + 5 > this.level.getMaxY()) {
                return null;
            }
            Direction along = axis == Axis.X ? Direction.EAST : Direction.SOUTH;
            List<BlockPos> frame = new ArrayList<>();
            List<BlockPos> inside = new ArrayList<>();
            for (int w = 0; w < 4; w++) {
                for (int h = 0; h < 5; h++) {
                    BlockPos q = base.relative(along, w).above(h);
                    (w == 0 || w == 3 || h == 0 || h == 4 ? frame : inside).add(q);
                }
            }
            for (BlockPos q : frame) {
                if (!replaceable(q)) {
                    return null;
                }
            }
            for (BlockPos q : inside) {
                if (!replaceable(q)) {
                    return null;
                }
            }
            BlockState obsidian = Blocks.OBSIDIAN.defaultBlockState();
            BlockState portal = Blocks.NETHER_PORTAL.defaultBlockState().setValue(NetherPortalBlock.AXIS, axis);
            for (BlockPos q : frame) {
                BlockPos below = q.below();
                if (!this.before.containsKey(below) && !frame.contains(below) && !inside.contains(below)) {
                    this.ground.putIfAbsent(below.immutable(), this.level.getBlockState(below));
                }
            }
            frame.forEach(q -> this.before.put(q.immutable(), this.level.getBlockState(q)));
            inside.forEach(q -> this.before.put(q.immutable(), this.level.getBlockState(q)));
            frame.forEach(q -> this.pending.put(q.immutable(), obsidian));
            inside.forEach(q -> this.pending.put(q.immutable(), portal));
            Vec3 center = axis == Axis.X
                ? new Vec3(base.getX() + 2.0, base.getY() + 2.5, base.getZ() + 0.5)
                : new Vec3(base.getX() + 0.5, base.getY() + 2.5, base.getZ() + 2.0);
            return new Portal(center, axis);
        }

        private boolean replaceable(BlockPos q) {
            if (RUNS.stream().anyMatch(run -> run != this && run.before.containsKey(q)) || this.before.containsKey(q)) {
                return false; // overlaps another portal of this drop
            }
            BlockState st = this.level.getBlockState(q);
            // never touch chests/furnaces/etc., unbreakable blocks, or redstone (it can be what starts this drop)
            return this.level.getBlockEntity(q) == null && !st.isSignalSource() && st.getDestroySpeed(this.level, q) >= 0.0F;
        }

        /** Sends out the one with this number: the players come first, then the NPCs. */
        void spit(Portal p, int who) {
            Launch launch = this.throwFrom(p);
            Long dest = this.dest.get(who);
            Long goal = dest;
            int height = this.middle.near();
            if (dest != null) {
                launch = new Launch(launch.pos, arcTo(launch.pos, standingOn(this.level, dest, height), this.flight));
            } else if (PearlDrop.underRoof(this.level, height)) {
                // there can be lava, a wall or a low ceiling right beside the portal
                Vec3 floor = null;
                int tries = p.hemmedIn ? 1 : THROWS;
                for (int i = 0; i < tries && floor == null; i++) {
                    launch = i == 0 ? launch : this.throwFrom(p);
                    floor = this.comesDown(p, launch, i < THROWS / 2);
                }
                if (floor == null) {
                    p.hemmedIn = true;
                    floor = this.nearestFloor(p);
                    if (floor != null) {
                        launch = this.hopTo(p, floor);
                    }
                }
                if (floor != null) {
                    goal = SpawnMap.pack((int) Math.floor(floor.x), (int) Math.floor(floor.z));
                    height = (int) Math.floor(floor.y + 0.5);
                }
            }
            Vec3 pos = launch.pos;
            Vec3 vel = launch.vel;
            float yaw = (float) (Math.toDegrees(Math.atan2(-vel.x, vel.z)));
            Entity launched = null;
            int index = who - this.players.size();
            if (index >= 0) {
                String id = this.slots.get(index).id().toString();
                PearlDropBlockEntity from = PearlDrop.blockFromTag(this.level, this.blockTag) instanceof PearlDropBlockEntity be ? be : null;
                Mannequin npc = PearlDrop.spawnNpc(this.level, pos, id, this.slots.nameTag(index), this.blockTag, from, this.fresh,
                    List.of(PearlDrop.NPC_OWNER_PREFIX + this.owner, NpcDrops.DROP_PREFIX + this.drop));
                npc.addTag(FLYING);
                if (dest != null) {
                    npc.addTag(DEST + dest);
                }
                npc.setYRot(yaw);
                npc.setYHeadRot(yaw);
                AIRBORNE.add(npc);
                launched = npc;
            } else if (this.players.get(who).player() instanceof ServerPlayer member && member.isAlive() && !dev.stone.solsmod.sub.Freeze.is(member)) {
                member.stopRiding();
                member.teleport(new TeleportTransition(this.level, pos, Vec3.ZERO, yaw, 0.0F, Set.of(), TeleportTransition.DO_NOTHING));
                member.resetFallDistance();
                launched = member;
                FLYERS.put(member.getUUID(), new Flight(this.level, this.blockTag, goal, height, this.level.getGameTime()));
            }
            if (launched != null) {
                // no fall damage from the launch (or from landing on a frame that then vanishes)
                SAFE.put(launched.getUUID(), this.level.getGameTime() + 200);
                this.launched.add(launched.getUUID());
                launched.setPortalCooldown();
                launched.setDeltaMovement(vel);
                launched.hurtMarked = true; // sends the launch to the player's client
            }
        }

        /** Any way out of this portal: the same height and lift for everyone, so they land together. */
        private Launch throwFrom(Portal p) {
            RandomSource rnd = this.level.getRandom();
            double side = rnd.nextBoolean() ? 1.0 : -1.0;
            double across = (rnd.nextDouble() - 0.5) * 1.2;
            Vec3 pos = this.start(p, across, side);
            if (p.outTo(pos) != side) {
                side = -side; // there's a wall on that side
            }
            double speedOut = (0.55 + rnd.nextDouble() * 0.4) * side;
            double speedAcross = (rnd.nextDouble() - 0.5) * 0.4;
            double up = 0.7;
            return new Launch(pos, p.axis == Axis.X ? new Vec3(speedAcross, up, speedOut) : new Vec3(speedOut, up, speedAcross));
        }

        /**
         * Just outside the portal plane so nobody gets pulled through it: on this side, or the other one when there's a wall there
         * (or in the portal, with a wall on both sides).
         */
        private Vec3 start(Portal p, double across, double side) {
            for (double out : new double[]{1.3 * side, -1.3 * side}) {
                Vec3 at = p.beside(across, out);
                if (this.level.noCollision(EntityTypes.PLAYER.getDimensions().makeBoundingBox(at))) {
                    return at;
                }
            }
            return p.beside(across, 0.0);
        }

        /**
         * Where this throw comes down, worked out as it will really fly, or null when that isn't on a floor (or, with room, when
         * there's lava or a hole right beside it, or it bumps into a portal: that can be gone by the time they get there).
         */
        private Vec3 comesDown(Portal p, Launch launch, boolean room) {
            Vec3 at = launch.pos;
            Vec3 speed = launch.vel;
            boolean down = false;
            AABB box = EntityTypes.PLAYER.getDimensions().makeBoundingBox(at);
            for (int t = 0; t < LONGEST; t++) {
                Vec3 step = Entity.collideBoundingBox((Entity) null, speed, box, this.level, List.of());
                if (step.distanceToSqr(speed) > 1.0E-10 && this.touchesPortal(box.expandTowards(speed))) {
                    return null;
                }
                box = box.move(step);
                at = at.add(step);
                if (!this.level.getFluidState(BlockPos.containing(at)).isEmpty() || at.y < p.center.y - 3.0 - UNDER_ROOF) {
                    return null;
                }
                double slows = down ? 0.546 : 0.91; // on the ground they slide on for a bit
                down = speed.y < 0.0 && step.y > speed.y + 1.0E-5;
                speed = new Vec3(step.x == speed.x ? speed.x * slows : 0.0, ((step.y == speed.y ? speed.y : 0.0) - 0.08) * 0.98, step.z == speed.z ? speed.z * slows : 0.0);
                if (down && speed.horizontalDistance() < 0.01) {
                    return this.holds(at, room) ? at : null;
                }
            }
            return null;
        }

        private boolean touchesPortal(AABB box) {
            return BlockPos.betweenClosedStream(box).anyMatch(at -> isPortal(this.level, at) && this.solid(at));
        }

        /** Whether somebody who came down here stays there. A portal's own blocks don't count: they vanish, and there can be lava under them. */
        private boolean holds(Vec3 at, boolean room) {
            BlockPos feet = BlockPos.containing(at.x, at.y + 0.01, at.z);
            BlockPos under = BlockPos.containing(at.x, at.y - 0.01, at.z);
            if (isPortal(this.level, under) || !this.solid(under)) {
                return false;
            }
            for (Direction d : Direction.Plane.HORIZONTAL) {
                BlockPos beside = feet.relative(d);
                if (room && !this.solid(beside) && (isPortal(this.level, beside.below())
                    || PearlDrop.openFloor(this.level, beside.getX(), beside.getZ(), beside.getY(), UNDER_ROOF) == PearlDrop.NO_FLOOR)) {
                    return false;
                }
            }
            return true;
        }

        private boolean solid(BlockPos at) {
            return !this.level.getBlockState(at).getCollisionShape(this.level, at).isEmpty();
        }

        /** The first floor on the way from the portal to the middle of the drop (with room around it, if there is one like that), or null. */
        private Vec3 nearestFloor(Portal p) {
            Vec3 to = new Vec3(this.middle.x() - p.center.x, 0.0, this.middle.z() - p.center.z);
            int steps = (int) Math.ceil(to.length());
            for (boolean room : new boolean[]{true, false}) {
                for (int k = 0; k <= steps; k++) {
                    Vec3 on = steps == 0 ? p.center : p.center.add(to.scale((double) k / steps));
                    int floor = PearlDrop.openFloor(this.level, (int) Math.floor(on.x), (int) Math.floor(on.z), this.middle.near(), UNDER_ROOF);
                    Vec3 at = new Vec3(awayFromEdge(on.x), floor, awayFromEdge(on.z));
                    if (floor != PearlDrop.NO_FLOOR && this.holds(at, room)) {
                        return at;
                    }
                }
            }
            return null;
        }

        /** Out of the portal onto that floor, or straight there when something is in the way. */
        private Launch hopTo(Portal p, Vec3 floor) {
            Vec3 pos = this.start(p, 0.0, p.outTo(floor));
            for (int ticks : new int[]{22, 16, 30}) {
                Launch hop = new Launch(pos, arcTo(pos, floor, ticks));
                Vec3 at = this.comesDown(p, hop, false);
                if (at != null && at.distanceTo(floor) < 1.5) {
                    return hop;
                }
            }
            return new Launch(floor, Vec3.ZERO);
        }

        /** Not at the edge of its block, or they slide off it. */
        private static double awayFromEdge(double v) {
            double block = Math.floor(v);
            return block + 0.3 + 0.4 * (v - block);
        }

        /** How far something thrown at 1 block a tick gets in that many ticks (air drag). */
        private static double drift(int ticks) {
            return (1.0 - Math.pow(0.91, ticks)) / 0.09;
        }

        /** The middle of a picked block, at the height somebody stands there. */
        private static Vec3 standingOn(ServerLevel level, long spot, int near) {
            int x = SpawnMap.x(spot);
            int z = SpawnMap.z(spot);
            level.getChunk(x >> 4, z >> 4);
            return new Vec3(x + 0.5, PearlDrop.underRoof(level, near) ? PearlDrop.ground(level, x, z, near) : SpawnMap.height(level, x, z), z + 0.5);
        }

        /** The launch speed that lands a falling living entity (gravity 0.08, air drag) there after that many ticks. */
        static Vec3 arcTo(Vec3 from, Vec3 to, int ticks) {
            double a = 0;
            double b = 0;
            double gSum = 0;
            for (int k = 0; k < ticks; k++) {
                a += Math.pow(0.98, k);
                b += gSum;
                gSum = (gSum + 0.08) * 0.98;
            }
            double vy = (to.y - from.y + b) / a;
            double h = drift(ticks);
            return new Vec3((to.x - from.x) / h, vy, (to.z - from.z) / h);
        }

        void vanish() {
            PortalBlocks.putBack(this.level, this.before, this.ground);
            PortalBlocks.done(this.level.getServer(), this.file);
            long safeUntil = this.level.getGameTime() + 100;
            for (UUID id : this.launched) {
                SAFE.merge(id, safeUntil, Math::max);
            }
        }
    }

    /** How many portals a drop of this many opens. */
    static int portalsFor(int total) {
        return Math.min(MAX_PORTALS, Math.max(Math.max(1, Math.min(total, SWARM)), (total + PER_PORTAL - 1) / PER_PORTAL));
    }

    /** How long a flight of that many blocks takes (ticks), so far ones arc higher instead of shooting flat. */
    static int flightTicks(double dist) {
        return (int) Math.max(MIN_FLIGHT, Math.min(MAX_FLIGHT, 14 + dist * 1.1));
    }

    /** NpcBrain: true while this NPC is still flying out of a portal (it lands, then the tag goes away). */
    public static boolean stillFlying(LivingEntity npc) {
        if (!npc.entityTags().contains(FLYING)) {
            return false;
        }
        if (npc.tickCount > 5 && (npc.onGround() || npc.isInWater()) || npc.tickCount > 200) {
            npc.removeTag(FLYING);
            // spawn map: settle exactly on its picked block
            for (String t : List.copyOf(npc.entityTags())) {
                if (t.startsWith(DEST)) {
                    npc.removeTag(t);
                    try {
                        long spot = Long.parseLong(t.substring(DEST.length()));
                        if (npc.level() instanceof ServerLevel sl) {
                            int x = SpawnMap.x(spot);
                            int z = SpawnMap.z(spot);
                            Vec3 at = landing(sl, x + 0.5, z + 0.5, npc.getBlockY());
                            npc.teleportTo(at.x, at.y, at.z);
                            npc.setDeltaMovement(Vec3.ZERO);
                        }
                    } catch (NumberFormatException ignored) {
                    }
                }
            }
            npc.resetFallDistance();
            return false;
        }
        return true;
    }

    private PortalDrop() {
    }
}
