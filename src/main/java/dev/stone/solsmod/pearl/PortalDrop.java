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
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.Mannequin;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.NetherPortalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.phys.Vec3;

/**
 * Pearl Drop "portal drop" mode: instead of pearls falling from the sky, nether portals open where you aim (or around its spawn map or block) and the
 * NPCs and players shoot out of them in arcs (like the Portal Cannon's TNT carts). About 1 portal per 8 people
 * (1-30). Nobody takes fall damage from the launch, and the portals disappear afterwards, putting back whatever
 * blocks were there. A drop of more than {@link BigDrop#FROM}, or onto spots further than {@link BigDrop#PEARL_RADIUS}
 * from their middle, falls as pearls instead. What the portals replace is written down first ({@link PortalBlocks}), so a
 * crash doesn't leave them in the world. A restart while people are still waiting brings them all out at once and takes
 * the portals away first.
 */
public final class PortalDrop {
    /** Tag on NPCs that are still flying out of a portal: their brain leaves them alone until they land. */
    public static final String FLYING = "solsmod_portal_flying";
    private static final String DEST = "solsmod_pd_dest:";
    private static final int PER_PORTAL = 8;
    /** With a spawn map: how far from the aim point the portals open, and how many blocks above the ground. */
    private static final int MAP_DISTANCE = 28;
    private static final int MAP_HEIGHT = 20;
    /** In the nether portals only open on floors this far up or down from there. */
    private static final int UNDER_ROOF = 6;
    private static final int MAX_PORTALS = 30;
    private static final int MIN_FLIGHT = 18;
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
    static void start(ServerLevel level, BlockPos target, List<PearlDrop.Target> players, BigDrop.Slots slots,
                      String blockTag, String owner, boolean fresh, long drop, List<Long> picked) {
        int total = players.size() + slots.size();
        int n = Math.max(1, Math.min(MAX_PORTALS, (total + PER_PORTAL - 1) / PER_PORTAL));
        RandomSource rnd = level.getRandom();
        double radius = n == 1 ? 0 : 4.0 + 3.2 * Math.sqrt(n);
        // spawn map: everyone flies to their picked block anyway, so the portals open farther out and higher up
        boolean far = !picked.isEmpty();
        double ring = far ? MAP_DISTANCE : 0;
        WitherCannon.keepLoaded(level, target.getX(), target.getZ(), ring + radius + 16.0, 400);
        Run run = new Run(level, blockTag, owner, fresh, drop, players, slots);

        // spots: a sunflower spiral around the aim point, at least 6 blocks apart
        List<BlockPos> spots = new ArrayList<>();
        for (int i = 0, tries = 0; spots.size() < n && tries < n * 30; tries++, i++) {
            double r = ring + (n == 1 && spots.isEmpty() ? 0 : Math.min(radius, 2.5 * Math.sqrt(i + 1) + rnd.nextDouble()));
            double a = i * 2.399963 + rnd.nextDouble() * 0.3;
            int x = target.getX() + (int) Math.round(Math.cos(a) * r);
            int z = target.getZ() + (int) Math.round(Math.sin(a) * r);
            boolean ok = true;
            for (BlockPos o : spots) {
                if (o.distToCenterSqr(x, o.getY(), z) < 36) {
                    ok = false;
                    break;
                }
            }
            if (ok) {
                int y = PearlDrop.ground(level, x, z, target.getY() + 1);
                if (PearlDrop.underRoof(level, target.getY() + 1) && Math.abs(y - target.getY() - 1) > UNDER_ROOF) {
                    continue; // over lava or in rock: that's the roof, or another cave
                }
                // (in a cave they stay under its ceiling)
                int high = Math.min((int) PearlDrop.freeAbove(level, new Vec3(x + 0.5, y, z + 0.5), y + MAP_HEIGHT + 6.0) - 6, level.getMaxY() - 8);
                spots.add(new BlockPos(x, far ? Math.max(y, high) : y, z));
            }
        }
        if (spots.isEmpty()) {
            spots.add(target.above(3));
        }
        // every portal opens at once, swirls for a moment, then everyone comes out together
        // (about 2 seconds after using the rod)
        for (BlockPos spot : spots) {
            run.plans.add(new Plan(spot, rnd.nextBoolean() ? Axis.X : Axis.Z, 0));
        }
        for (int i = 0; i < total; i++) {
            run.plans.get(i % run.plans.size()).queue.add(i);
        }
        run.fallback = target.above(3);
        run.near = target.getY() + 1;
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
        Vec3 at = landing(flight.level, goal != null ? SpawnMap.x(goal) + 0.5 : player.getX(), goal != null ? SpawnMap.z(goal) + 0.5 : player.getZ(), player.getBlockY());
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

    private record Flight(ServerLevel level, String blockTag, Long goal, long since) {
    }

    private static void tick(MinecraftServer server) {
        if (!AIRBORNE.isEmpty()) {
            AIRBORNE.removeIf(npc -> npc.isRemoved() || !stillFlying(npc));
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
            for (Portal p : run.portals) {
                if (p.queue.isEmpty()) {
                    continue;
                }
                busy = true;
                if (p.wait % 4 == 0) { // swirling before anyone comes out
                    run.level.sendParticles(ParticleTypes.PORTAL, p.center.x, p.center.y, p.center.z, 25, 0.6, 1.2, 0.6, 0.8);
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
        int wait = OPEN_DELAY; // swirls for a moment after opening before anyone comes out

        Portal(Vec3 center, Axis axis) {
            this.center = center;
            this.axis = axis;
        }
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
        /** The height it was aimed at (see PearlDrop.ground). */
        int near;
        /** Spawn map: ticks everyone spends in the air, so they all land on the same tick. */
        int flight = MIN_FLIGHT;
        int age;
        /** Every block we changed, with what was there before (put back when the portals vanish). */
        final Map<BlockPos, BlockState> before = new LinkedHashMap<>();
        /** Ground blocks under the frames (grass turns to dirt under obsidian: put it back). */
        final Map<BlockPos, BlockState> ground = new LinkedHashMap<>();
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
            Portal p = this.build(plan.spot, plan.axis);
            if (p == null) {
                p = this.build(plan.spot, plan.axis == Axis.X ? Axis.Z : Axis.X);
            }
            if (p != null) {
                p.queue.addAll(plan.queue);
                this.portals.add(p);
                this.level.sendParticles(ParticleTypes.REVERSE_PORTAL, p.center.x, p.center.y, p.center.z, 60, 0.8, 1.4, 0.8, 0.1);
                return;
            }
            // blocked: hand the people to a portal that's still coming, else one that's open, else one at the aim point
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
            if (this.fallback != null && !this.fallback.equals(plan.spot)) {
                Plan last = new Plan(this.fallback, Axis.X, 0);
                last.queue.addAll(plan.queue);
                this.fallback = null;
                this.open(last);
            }
        }

        /** A 4x5 obsidian frame standing on the ground at s, or null if something there can't be replaced. */
        Portal build(BlockPos s, Axis axis) {
            BlockPos base = s; // the bottom obsidian row replaces the block just above the ground
            if (base.getY() + 5 > this.level.getMaxY()) {
                return null;
            }
            Direction along = axis == Axis.X ? Direction.EAST : Direction.SOUTH;
            Direction side = along.getClockWise();
            List<BlockPos> frame = new ArrayList<>();
            List<BlockPos> inside = new ArrayList<>();
            for (int w = 0; w < 4; w++) {
                for (int h = 0; h < 5; h++) {
                    BlockPos q = base.relative(along, w).above(h);
                    (w == 0 || w == 3 || h == 0 || h == 4 ? frame : inside).add(q);
                }
            }
            for (int w = 1; w <= 2; w++) { // feet so it doesn't look like it floats
                frame.add(base.relative(along, w).relative(side, 1));
                frame.add(base.relative(along, w).relative(side, -1));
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
            PortalBlocks.save(this.file, this.level, this.before, this.ground); // on disk before anything changes
            frame.forEach(q -> this.level.setBlock(q, obsidian, 18));
            inside.forEach(q -> this.level.setBlock(q, portal, 18));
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
            RandomSource rnd = this.level.getRandom();
            double side = rnd.nextBoolean() ? 1.0 : -1.0;
            double across = (rnd.nextDouble() - 0.5) * 1.2;
            double y = p.center.y; // same height and lift for everyone, so they land together
            double out = 1.3 * side; // start just outside the portal plane so nobody gets pulled through it
            double speedOut = (0.55 + rnd.nextDouble() * 0.4) * side;
            double speedAcross = (rnd.nextDouble() - 0.5) * 0.4;
            double up = 0.7;
            Vec3 pos = p.axis == Axis.X ? new Vec3(p.center.x + across, y, p.center.z + out) : new Vec3(p.center.x + out, y, p.center.z + across);
            Vec3 vel = p.axis == Axis.X ? new Vec3(speedAcross, up, speedOut) : new Vec3(speedOut, up, speedAcross);
            Long goal = this.dest.get(who);
            if (goal != null) {
                vel = arcTo(this.level, pos, goal, this.flight, this.near);
            }
            final Long dest = goal;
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
                FLYERS.put(member.getUUID(), new Flight(this.level, this.blockTag, goal, this.level.getGameTime()));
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

        /** The launch speed that lands a falling living entity (gravity 0.08, air drag) on that block after that many ticks. */
        static Vec3 arcTo(ServerLevel level, Vec3 from, long spot, int ticks, int near) {
            int x = SpawnMap.x(spot);
            int z = SpawnMap.z(spot);
            double tx = x + 0.5;
            double tz = z + 0.5;
            level.getChunk(x >> 4, z >> 4);
            double ty = PearlDrop.underRoof(level, near) ? PearlDrop.ground(level, x, z, near) : SpawnMap.height(level, x, z);
            double a = 0;
            double b = 0;
            double h = 0;
            double gSum = 0;
            for (int k = 0; k < ticks; k++) {
                a += Math.pow(0.98, k);
                b += gSum;
                gSum = (gSum + 0.08) * 0.98;
                h += Math.pow(0.91, k);
            }
            double vy = (ty - from.y + b) / a;
            return new Vec3((tx - from.x) / h, vy, (tz - from.z) / h);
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
