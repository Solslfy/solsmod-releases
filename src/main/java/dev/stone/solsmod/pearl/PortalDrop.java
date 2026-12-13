package dev.stone.solsmod.pearl;

import com.zack858.orbitalstrikewemmbu.WitherCannon;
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
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Direction.Axis;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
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
import net.minecraft.world.level.levelgen.Heightmap.Types;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.phys.Vec3;

/**
 * Pearl Drop "portal drop" mode: instead of pearls falling from the sky, nether portals open where you aim and the
 * NPCs and players shoot out of them in arcs (like the Portal Cannon's TNT carts). About 1 portal per 8 people
 * (1-30). Nobody takes fall damage from the launch, and the portals disappear afterwards, putting back whatever
 * blocks were there.
 */
public final class PortalDrop {
    /** Tag on NPCs that are still flying out of a portal: their brain leaves them alone until they land. */
    public static final String FLYING = "solsmod_portal_flying";
    private static final int PER_PORTAL = 8;
    private static final int MAX_PORTALS = 30;
    private static final int SPIT_EVERY = 4; // ticks between people from the same portal
    private static final int VANISH_AFTER = 60; // ticks after the last one comes out
    private static final List<Run> RUNS = new ArrayList<>();
    /** Players launched out of a portal -> game time until which they take no fall damage. */
    private static final Map<UUID, Long> SAFE = new HashMap<>();
    /** NPCs still in the air after a launch. */
    private static final List<LivingEntity> AIRBORNE = new ArrayList<>();

    public static void register() {
        ServerTickEvents.END_SERVER_TICK.register(PortalDrop::tick);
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

    static void start(ServerLevel level, BlockPos target, List<PearlDrop.Target> targets, List<PearlDropBlockEntity.NpcSlot> allSlots,
                      String blockTag, UUID owner, boolean fresh) {
        int n = Math.max(1, Math.min(MAX_PORTALS, (targets.size() + PER_PORTAL - 1) / PER_PORTAL));
        RandomSource rnd = level.getRandom();
        double radius = n == 1 ? 0 : 4.0 + 3.2 * Math.sqrt(n);
        WitherCannon.keepLoaded(level, target.getX(), target.getZ(), radius + 16.0, 400);
        Run run = new Run(level, blockTag, owner, fresh, allSlots);

        // spots: a sunflower spiral around the aim point, at least 6 blocks apart
        List<BlockPos> spots = new ArrayList<>();
        for (int i = 0, tries = 0; spots.size() < n && tries < n * 30; tries++, i++) {
            double r = n == 1 && spots.isEmpty() ? 0 : Math.min(radius, 2.5 * Math.sqrt(i + 1) + rnd.nextDouble());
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
                spots.add(new BlockPos(x, level.getHeight(Types.MOTION_BLOCKING_NO_LEAVES, x, z), z));
            }
        }
        for (BlockPos s : spots) {
            Axis axis = rnd.nextBoolean() ? Axis.X : Axis.Z;
            Portal p = run.build(s, axis);
            if (p == null) {
                p = run.build(s, axis == Axis.X ? Axis.Z : Axis.X); // try the other way round
            }
            if (p != null) {
                run.portals.add(p);
            }
        }
        if (run.portals.isEmpty()) { // nowhere to build (e.g. build height): fall back to one at the aim point, high up
            Portal p = run.build(target.above(3), Axis.X);
            if (p != null) {
                run.portals.add(p);
            }
        }
        if (run.portals.isEmpty()) {
            return;
        }
        for (int i = 0; i < targets.size(); i++) {
            run.portals.get(i % run.portals.size()).queue.add(targets.get(i));
        }
        dev.stone.solsmod.SolsMod.LOGGER.info("Portal drop: {} portals (wanted {}) for {} NPCs/players", run.portals.size(), n, targets.size());
        for (Portal p : run.portals) {
            level.playSound(null, p.center.x, p.center.y, p.center.z, SoundEvents.PORTAL_TRIGGER, SoundSource.BLOCKS, 1.0F, 1.2F);
        }
        RUNS.add(run);
    }

    private static void tick(MinecraftServer server) {
        if (!AIRBORNE.isEmpty()) {
            AIRBORNE.removeIf(npc -> npc.isRemoved() || !stillFlying(npc));
        }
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
            boolean busy = false;
            for (Portal p : run.portals) {
                if (p.queue.isEmpty()) {
                    continue;
                }
                busy = true;
                if (--p.wait <= 0) {
                    p.wait = SPIT_EVERY;
                    run.spit(p, p.queue.poll());
                }
            }
            if (busy) {
                run.idle = 0;
            } else if (++run.idle >= VANISH_AFTER) {
                run.vanish();
                it.remove();
            }
        }
    }

    private static final class Portal {
        final Vec3 center;
        final Axis axis;
        final ArrayDeque<PearlDrop.Target> queue = new ArrayDeque<>();
        int wait = 6; // a short moment after the portal opens

        Portal(Vec3 center, Axis axis) {
            this.center = center;
            this.axis = axis;
        }
    }

    private static final class Run {
        final ServerLevel level;
        final String blockTag;
        final UUID owner;
        final boolean fresh;
        final List<PearlDropBlockEntity.NpcSlot> allSlots;
        final List<Portal> portals = new ArrayList<>();
        /** Every block we changed, with what was there before (put back when the portals vanish). */
        final Map<BlockPos, BlockState> before = new LinkedHashMap<>();
        /** Ground blocks under the frames (grass turns to dirt under obsidian: put it back). */
        final Map<BlockPos, BlockState> ground = new LinkedHashMap<>();
        final List<UUID> launched = new ArrayList<>();
        int idle;

        Run(ServerLevel level, String blockTag, UUID owner, boolean fresh, List<PearlDropBlockEntity.NpcSlot> allSlots) {
            this.level = level;
            this.blockTag = blockTag;
            this.owner = owner;
            this.fresh = fresh;
            this.allSlots = allSlots;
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
                if (!this.before.containsKey(below)) {
                    this.ground.putIfAbsent(below.immutable(), this.level.getBlockState(below));
                }
                this.set(q, obsidian);
            }
            for (BlockPos q : inside) {
                this.set(q, portal);
            }
            Vec3 center = axis == Axis.X
                ? new Vec3(base.getX() + 2.0, base.getY() + 2.5, base.getZ() + 0.5)
                : new Vec3(base.getX() + 0.5, base.getY() + 2.5, base.getZ() + 2.0);
            return new Portal(center, axis);
        }

        private boolean replaceable(BlockPos q) {
            if (this.before.containsKey(q)) {
                return false; // overlaps another portal of this drop
            }
            BlockState st = this.level.getBlockState(q);
            // never touch chests/furnaces/etc. or unbreakable blocks
            return this.level.getBlockEntity(q) == null && st.getDestroySpeed(this.level, q) >= 0.0F;
        }

        private void set(BlockPos q, BlockState state) {
            this.before.putIfAbsent(q.immutable(), this.level.getBlockState(q));
            this.level.setBlock(q, state, 18);
        }

        void spit(Portal p, PearlDrop.Target who) {
            if (who == null) {
                return;
            }
            RandomSource rnd = this.level.getRandom();
            double side = rnd.nextBoolean() ? 1.0 : -1.0;
            double across = (rnd.nextDouble() - 0.5) * 1.2;
            double y = p.center.y + (rnd.nextDouble() - 0.5);
            double out = 1.3 * side; // start just outside the portal plane so nobody gets pulled through it
            double speedOut = (0.55 + rnd.nextDouble() * 0.4) * side;
            double speedAcross = (rnd.nextDouble() - 0.5) * 0.4;
            double up = 0.55 + rnd.nextDouble() * 0.3;
            Vec3 pos = p.axis == Axis.X ? new Vec3(p.center.x + across, y, p.center.z + out) : new Vec3(p.center.x + out, y, p.center.z + across);
            Vec3 vel = p.axis == Axis.X ? new Vec3(speedAcross, up, speedOut) : new Vec3(speedOut, up, speedAcross);
            float yaw = (float) (Math.toDegrees(Math.atan2(-vel.x, vel.z)));
            Entity launched = null;
            if (who.npc() != null) {
                PearlDropBlockEntity.NpcSlot slot = who.npc();
                String name = slot.name().isEmpty() ? "NPC " + (this.allSlots.indexOf(slot) + 1) : slot.name();
                Mannequin npc = PearlDrop.spawnNpc(this.level, pos, slot.id().toString(), name + (slot.name().isEmpty() ? "|default" : "|skin"), this.blockTag, this.fresh);
                npc.addTag("solsmod_pd_owner:" + this.owner);
                npc.addTag(FLYING);
                npc.setYRot(yaw);
                npc.setYHeadRot(yaw);
                AIRBORNE.add(npc);
                launched = npc;
            } else if (who.player() instanceof ServerPlayer member && member.isAlive()) {
                member.stopRiding();
                member.teleport(new TeleportTransition(this.level, pos, Vec3.ZERO, yaw, 0.0F, Set.of(), TeleportTransition.DO_NOTHING));
                member.resetFallDistance();
                launched = member;
            }
            if (launched != null) {
                // no fall damage from the launch (or from landing on a frame that then vanishes)
                SAFE.put(launched.getUUID(), this.level.getGameTime() + 200);
                this.launched.add(launched.getUUID());
                launched.setPortalCooldown();
                launched.setDeltaMovement(vel);
                launched.hurtMarked = true; // sends the launch to the player's client
                this.level.playSound(null, pos.x, pos.y, pos.z, SoundEvents.PORTAL_TRAVEL, SoundSource.PLAYERS, 0.25F, 1.6F);
            }
        }

        void vanish() {
            List<BlockPos> order = new ArrayList<>(this.before.keySet());
            // portal blocks first, then the frames, so nothing pops or drops
            order.sort((a, b) -> Boolean.compare(!this.level.getBlockState(a).is(Blocks.NETHER_PORTAL), !this.level.getBlockState(b).is(Blocks.NETHER_PORTAL)));
            for (BlockPos q : order) {
                BlockState now = this.level.getBlockState(q);
                if (now.is(Blocks.NETHER_PORTAL) || now.is(Blocks.OBSIDIAN)) { // leave it if a player changed it since
                    this.level.setBlock(q, this.before.get(q), 18);
                }
            }
            for (Map.Entry<BlockPos, BlockState> g : this.ground.entrySet()) {
                BlockState now = this.level.getBlockState(g.getKey());
                if (g.getValue().is(Blocks.GRASS_BLOCK) && now.is(Blocks.DIRT)) {
                    this.level.setBlock(g.getKey(), g.getValue(), 18);
                }
            }
            for (BlockPos q : order) {
                this.level.updateNeighborsAt(q, this.level.getBlockState(q).getBlock());
            }
            long safeUntil = this.level.getGameTime() + 100;
            for (UUID id : this.launched) {
                SAFE.merge(id, safeUntil, Math::max);
            }
            for (Portal p : this.portals) {
                this.level.playSound(null, p.center.x, p.center.y, p.center.z, SoundEvents.PORTAL_TRAVEL, SoundSource.BLOCKS, 0.2F, 2.0F);
            }
        }
    }

    /** NpcBrain: true while this NPC is still flying out of a portal (it lands, then the tag goes away). */
    public static boolean stillFlying(LivingEntity npc) {
        if (!npc.entityTags().contains(FLYING)) {
            return false;
        }
        if (npc.tickCount > 5 && (npc.onGround() || npc.isInWater()) || npc.tickCount > 200) {
            npc.removeTag(FLYING);
            npc.resetFallDistance();
            return false;
        }
        return true;
    }

    private PortalDrop() {
    }
}
