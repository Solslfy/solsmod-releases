package dev.stone.solsmod.pearl;

import com.zack858.orbitalstrikewemmbu.OrbitalStrikeWemmbuMod;
import dev.stone.solsmod.mixin.ChunkMapAccessor;
import dev.stone.solsmod.mixin.TrackedEntityInvoker;
import dev.stone.solsmod.sub.SubSettings;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.function.Predicate;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.decoration.Mannequin;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownEnderpearl;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.entity.EntityTickList;
import net.minecraft.world.phys.AABB;

/**
 * Keeps thousands of NPCs (a 100,000 pearl drop) from slowing the game down. With more than {@link #SMALL} NPCs loaded:
 * <ul>
 * <li>NPCs that just stand there rest: the server leaves them out of everything it does each tick until something
 * happens to them (they're hit, pushed or moved, a block next to them changes, they get a job, gear or a new look), see
 * CrowdNpcMixin. Now and then one gets up for a tick anyway, in case something was missed.</li>
 * <li>Every player is only sent the NPCs nearest to them (setting npc-view-limit), however many there are.</li>
 * <li>When NPCs walk, fight or follow (npc-behavior), only the {@link #MOST_THINKERS} nearest to each player do, fewer
 * while the server can't keep up.</li>
 * <li>The autosave writes them down bit by bit instead of all in one tick.</li>
 * </ul>
 * Fewer NPCs than that work as they always did.
 */
public final class NpcCrowd {
    /** Up to this many loaded NPCs nothing here does anything. */
    public static final int SMALL = 500;
    private static final int MOST_THINKERS = 500;
    private static final int LEAST_THINKERS = 100;
    /** Every resting NPC gets up for a tick once in about this many. */
    private static final int LOOK_EVERY = 1200;
    /** The players around are told where an NPC stands in the first ticks of its rest. */
    private static final int SETTLE = 5;
    /** A tick's work on a crowd (NPCs landing or being removed) stops once the tick has taken this long... */
    private static final long TICK_NANOS = 40_000_000L;
    /** ...but always gets this long, so a busy server still finishes it. */
    private static final long LEAST_NANOS = 3_000_000L;
    private static final long SAVE_NANOS = 2_000_000L;
    /** A player further than this from where they last looked around looks again before they're sent any NPC. */
    private static final double FRESH = 32.0;

    /** An NPC's side of it, on every mannequin. */
    public interface Member {
        boolean solsmod$isNpc();

        boolean solsmod$resting();

        int solsmod$restNumber();

        /** Something changed about it: it gets up if it rests, and doesn't rest before it ticked again. */
        void solsmod$happened();

        /** Gets it up for this many ticks. */
        void solsmod$wake(int ticks);

        /** When its tick comes (or it's too far from everyone to tick): true when it rests from now on. */
        boolean solsmod$rest(long now, boolean ticks);
    }

    /** A world's list of what ticks. */
    public interface World {
        EntityTickList solsmod$ticking();

        /** Whether what's here is in that list. */
        boolean solsmod$ticks(BlockPos pos);
    }

    /** A world's list of who sees what. */
    public interface Tracker {
        void solsmod$leaveOut(int entity);

        void solsmod$include(int entity);
    }

    /** A world's entities in its files. */
    public interface Saver {
        void solsmod$startSave();

        /** Saves the next chunk's. False when it's done. */
        boolean solsmod$saveNext();
    }

    /** How far a player is sent NPCs, and how far NPCs around them think for themselves (blocks, flat). */
    private record Sight(ServerLevel level, double view, double think, double x, double z) {
    }

    private record Settling(Mannequin npc, int rest, int at) {
    }

    private static final Map<UUID, Sight> SIGHTS = new HashMap<>();
    /** Where players teleported away from: they can still see the resting NPCs there until the next look. */
    private static final Map<UUID, List<Sight>> LEFT = new HashMap<>();
    /** Worlds whose NPCs do things by themselves (behavior, shields) right now. */
    private static final Set<ServerLevel> BUSY = java.util.Collections.newSetFromMap(new WeakHashMap<>());
    /** The NPCs that ticked this tick, by world: with a crowd, the only ones NpcBrain looks at. */
    private static final Map<ServerLevel, List<LivingEntity>> AWAKE = new HashMap<>();
    /** NPCs that rested since the crowd got big, to look at in turn. One can have got up again. */
    private static final Set<Mannequin> RESTED = new LinkedHashSet<>();
    private static final ArrayDeque<Settling> SETTLING = new ArrayDeque<>();
    /** What counts for mob spawning, by world. */
    private static final Map<ServerLevel, Set<Entity>> MOBS = new WeakHashMap<>();
    private static final Map<ServerLevel, Saver> SAVING = new LinkedHashMap<>();
    private static final ArrayDeque<Entity> LEAVING = new ArrayDeque<>();
    private static boolean on;
    private static int thinkers = MOST_THINKERS;
    /** How many NPCs were loaded about a second ago. */
    private static int looked;
    private static long tickStart = System.nanoTime();

    public static void register() {
        BigDrop.init();
        ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> {
            if (entity.getType().getCategory() != MobCategory.MISC) {
                MOBS.computeIfAbsent(level, l -> new LinkedHashSet<>()).add(entity);
            } else if (entity instanceof ThrownEnderpearl pearl) {
                NpcDrops.pearlLoaded(level, pearl);
            }
        });
        ServerEntityEvents.ENTITY_UNLOAD.register((entity, level) -> {
            if (entity.getType().getCategory() != MobCategory.MISC && MOBS.get(level) instanceof Set<Entity> mobs) {
                mobs.remove(entity);
            } else if (entity instanceof Mannequin m) {
                RESTED.remove(m);
            }
        });
        ServerTickEvents.START_SERVER_TICK.register(server -> {
            tickStart = System.nanoTime();
            boolean was = on;
            on = NpcBrain.loaded() > SMALL;
            if (was && !on) {
                everyoneUp(server);
            }
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            settle(server.getTickCount());
            glance();
            if (on && server.getTickCount() % 20 == 10) {
                server.getAllLevels().forEach(NpcCrowd::restFar);
            }
            saveSome();
            long until = Math.max(tickStart + TICK_NANOS, System.nanoTime() + LEAST_NANOS);
            while (!LEAVING.isEmpty() && System.nanoTime() < until) {
                LEAVING.poll().discard();
            }
            PearlRain.tick(server.getTickCount());
            BigDrop.tick(server, until);
            look(server);
        });
        ServerLifecycleEvents.SERVER_STARTED.register(BigDrop::carryOn);
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            LEAVING.forEach(Entity::discard);
            LEAVING.clear();
            SAVING.clear(); // stopping saves everything
            BigDrop.stop(server);
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            SIGHTS.clear();
            LEFT.clear();
            BUSY.clear();
            PearlRain.clear();
            AWAKE.clear();
            RESTED.clear();
            SETTLING.clear();
            MOBS.clear();
            on = false;
        });
    }

    /** Whether there are enough NPCs for any of this. */
    public static boolean on() {
        return on;
    }

    /** The crowd is small enough again: everything as it always was. */
    private static void everyoneUp(MinecraftServer server) {
        for (Mannequin m : new ArrayList<>(RESTED)) {
            ((Member) m).solsmod$wake(0);
        }
        RESTED.clear();
        SETTLING.clear();
        AWAKE.clear();
        // whoever saw only the nearest sees all of them again
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (SIGHTS.get(p.getUUID()) instanceof Sight old && old.view != Double.MAX_VALUE) {
                refresh(p, around(p, reach(p)));
            }
        }
        SIGHTS.clear();
        LEFT.clear();
    }

    /** Removes these entities as fast as the server can without lagging, a few at once, before any more NPCs land. */
    static void remove(List<? extends Entity> entities) {
        if (entities.size() <= SMALL) {
            entities.forEach(Entity::discard);
        } else {
            LEAVING.addAll(entities);
        }
    }

    /** Removes it at the end of the tick (one that's being loaded right now can't be). */
    static void removeSoon(Entity entity) {
        LEAVING.add(entity);
    }

    /** The mobs of this world, the ones mob spawning counts. */
    public static Iterable<Entity> mobs(ServerLevel level) {
        return MOBS.getOrDefault(level, Set.of());
    }

    /** The mobs of this type, without going over every NPC and item of the world to find them. */
    public static <T extends Mob> List<T> mobs(ServerLevel level, EntityType<T> type, Predicate<T> which) {
        List<T> found = new ArrayList<>();
        for (Entity e : mobs(level)) {
            T mob = type.tryCast(e);
            if (mob != null && which.test(mob)) {
                found.add(mob);
            }
        }
        return found;
    }

    /** The autosave of this world's entities: with a crowd it's spread over the next ticks (true). */
    public static boolean saveSlowly(ServerLevel level, Saver entities) {
        if (!on || level.getServer().getPlayerCount() == 0) { // (nobody to lag, and an empty server can stop ticking)
            SAVING.remove(level);
            return false;
        }
        BigDrop.saving(level);
        entities.solsmod$startSave();
        SAVING.put(level, entities);
        return true;
    }

    /** All of this world is written down right now (a backup, a restart). */
    public static void savesAll(ServerLevel level) {
        SAVING.remove(level);
    }

    /** All of this world's entities were just written down. */
    public static void savedAll(ServerLevel level) {
        BigDrop.saving(level);
        BigDrop.saved(level);
    }

    private static void saveSome() {
        long until = System.nanoTime() + SAVE_NANOS;
        SAVING.entrySet().removeIf(e -> {
            ServerLevel level = e.getKey();
            if (level.getServer().getLevel(level.dimension()) != level) {
                return true;
            }
            while (!level.noSave && System.nanoTime() < until) { // (its files stay as they are while it's backed up)
                if (!e.getValue().solsmod$saveNext()) {
                    BigDrop.saved(level);
                    return true;
                }
            }
            return false;
        });
    }

    // ------------------------------------------------------------------ resting

    /** Called for everything a world ticks: true when it's an NPC that rests. */
    public static boolean rests(ServerLevel level, Entity entity) {
        if (!on) {
            return false;
        }
        if (entity instanceof Member m) {
            if (m.solsmod$rest(level.getGameTime(), true)) {
                leaveOut(level, (Mannequin) entity);
                return true;
            }
            awake(level, entity);
        }
        if (!entity.getPassengers().isEmpty()) {
            for (Entity rider : entity.getIndirectPassengers()) {
                awake(level, rider);
            }
        }
        return false;
    }

    private static void leaveOut(ServerLevel level, Mannequin npc) {
        ((World) level).solsmod$ticking().remove(npc);
        RESTED.add(npc);
        SETTLING.add(new Settling(npc, ((Member) npc).solsmod$restNumber(), level.getServer().getTickCount() + SETTLE));
    }

    /** NPCs in sight but too far from every player to tick (simulation distance) rest as well. */
    private static void restFar(ServerLevel level) {
        var ticking = level.getChunkSource().chunkMap.getDistanceManager();
        List<Mannequin> far = new ArrayList<>();
        ((World) level).solsmod$ticking().forEach(e -> {
            if (e instanceof Mannequin npc && !ticking.inEntityTickingRange(npc.chunkPosition().pack()) && ((Member) npc).solsmod$rest(level.getGameTime(), false)) {
                far.add(npc);
            }
        });
        far.forEach(npc -> leaveOut(level, npc));
    }

    /** A resting NPC gets up. False if it can't yet: its chunk doesn't tick (once it does it's asked again). */
    public static boolean up(ServerLevel level, Mannequin npc) {
        if (npc.isRemoved() || !((World) level).solsmod$ticks(npc.blockPosition())) {
            return false;
        }
        ((World) level).solsmod$ticking().add(npc);
        heard(level, npc);
        return true;
    }

    /** The players around hear about it again. */
    public static void heard(ServerLevel level, Mannequin npc) {
        ((Tracker) level.getChunkSource().chunkMap).solsmod$include(npc.getId());
    }

    private static void settle(int tick) {
        while (!SETTLING.isEmpty() && SETTLING.peek().at <= tick) {
            Settling s = SETTLING.poll();
            Member m = (Member) s.npc;
            if (m.solsmod$resting() && m.solsmod$restNumber() == s.rest && !s.npc.isRemoved() && s.npc.level() instanceof ServerLevel level) {
                ((Tracker) level.getChunkSource().chunkMap).solsmod$leaveOut(s.npc.getId());
            }
        }
    }

    /** Gets the ones that rested the longest up for a tick. */
    private static void glance() {
        int now = Math.min(RESTED.size(), (RESTED.size() + LOOK_EVERY - 1) / LOOK_EVERY);
        for (int i = 0; i < now; i++) {
            Mannequin m = ((LinkedHashSet<Mannequin>) RESTED).removeFirst();
            if (!m.isRemoved() && ((Member) m).solsmod$resting()) {
                ((Member) m).solsmod$wake(2);
                RESTED.add(m);
            }
        }
    }

    private static void awake(ServerLevel level, Entity entity) {
        if (entity instanceof Mannequin m) {
            AWAKE.computeIfAbsent(level, l -> new ArrayList<>()).add(m);
        }
    }

    /** The NPCs of this world that ticked this tick (once: the list starts again). */
    static List<LivingEntity> takeAwake(ServerLevel level) {
        List<LivingEntity> awake = AWAKE.remove(level);
        return awake == null ? List.of() : awake;
    }

    static void setBusy(ServerLevel level, boolean busy) {
        if (busy) {
            BUSY.add(level);
        } else {
            BUSY.remove(level);
        }
    }

    /** Whether this NPC has something to do, or could any moment, so it mustn't rest. */
    public static boolean needed(Mannequin npc) {
        if (NpcBrain.hasWork(npc) || npc.entityTags().contains(PortalDrop.FLYING)) {
            return true;
        }
        if (!(npc.level() instanceof ServerLevel level) || !BUSY.contains(level)) {
            return false;
        }
        for (ServerPlayer p : level.players()) {
            Sight sight = SIGHTS.get(p.getUUID());
            if (sight == null || sight.level != level || flat(npc, p) <= sight.think * sight.think) {
                return true;
            }
        }
        return false;
    }

    /** A block changed: NPCs on it, in it or beside it look again whether they fall, burn or get pushed out. */
    public static void blockChanged(ServerLevel level, BlockPos pos, BlockState old, BlockState now) {
        if (on && (!old.is(now.getBlock()) || old.getCollisionShape(level, pos) != now.getCollisionShape(level, pos))) {
            for (Mannequin m : level.getEntities(EntityTypes.MANNEQUIN, new AABB(pos).inflate(0.5, 1.0, 0.5), m -> true)) {
                ((Member) m).solsmod$happened();
            }
        }
    }

    // ------------------------------------------------------------------ what players are sent

    /** How far this player is sent this entity, of the distance the game would (blocks). */
    public static int viewRange(Entity entity, ServerPlayer player, int range) {
        if (!on || !(entity instanceof Member m) || !m.solsmod$isNpc()) {
            return range;
        }
        Sight sight = SIGHTS.get(player.getUUID());
        double dx = sight == null ? 0.0 : player.getX() - sight.x;
        double dz = sight == null ? 0.0 : player.getZ() - sight.z;
        if (sight == null || sight.level != player.level() || dx * dx + dz * dz > FRESH * FRESH) {
            // they just joined or teleported: not the whole crowd until the next look
            // with no look of them yet they may see anything from before the crowd: the next look goes over all of it
            LEFT.computeIfAbsent(player.getUUID(), id -> new ArrayList<>())
                .add(sight != null ? sight : new Sight(player.level(), Double.MAX_VALUE, Double.MAX_VALUE, player.getX(), player.getZ()));
            sight = sight(player);
            SIGHTS.put(player.getUUID(), sight);
        }
        return (int) Math.min(range, sight.view);
    }

    /** Works out what each player sees: once a second, and more often while they move or NPCs come and go. */
    private static void look(MinecraftServer server) {
        if (!on) {
            return;
        }
        int loaded = NpcBrain.loaded();
        boolean changing = BigDrop.landing() || Math.abs(loaded - looked) > SMALL;
        if (server.getTickCount() % 20 == 0) {
            looked = loaded;
            float tick = server.getCurrentSmoothedTickTime();
            thinkers = tick > 45.0F ? Math.max(LEAST_THINKERS, thinkers * 4 / 5) : tick < 35.0F ? Math.min(MOST_THINKERS, thinkers + 25) : thinkers;
            SIGHTS.keySet().removeIf(id -> server.getPlayerList().getPlayer(id) == null);
            LEFT.keySet().removeIf(id -> server.getPlayerList().getPlayer(id) == null);
        }
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            Sight sight = SIGHTS.get(p.getUUID());
            boolean moved = sight == null || Math.hypot(p.getX() - sight.x, p.getZ() - sight.z) > 1.0;
            if (Math.floorMod(p.getId() + server.getTickCount(), changing || moved ? 5 : 20) == 0) {
                look(p);
            }
        }
    }

    private static void look(ServerPlayer player) {
        Sight old = SIGHTS.get(player.getUUID());
        Sight now = sight(player);
        SIGHTS.put(player.getUUID(), now);
        // resting NPCs are only looked at here: the ones that came into view, and the ones that left it
        double moved = old == null || old.level != now.level ? Double.MAX_VALUE : Math.hypot(now.x - old.x, now.z - old.z);
        List<Mannequin> npcs = around(player, Math.min(reach(player), Math.max(now.view, moved == Double.MAX_VALUE ? moved : old.view + moved) + 1.0));
        refresh(player, npcs);
        if (LEFT.remove(player.getUUID()) instanceof List<Sight> left) {
            for (Sight s : left) {
                if (s.level == now.level) {
                    refresh(player, around(s.level, s.x, s.z, Math.min(reach(player), s.view) + FRESH + 1.0));
                }
            }
        }
        if (BUSY.contains(now.level)) {
            for (Mannequin m : npcs) {
                if (((Member) m).solsmod$resting() && flat(m, player) <= now.think * now.think) {
                    ((Member) m).solsmod$wake(0);
                }
            }
        }
    }

    /** Has the game look again whether it sends this player each of these. */
    private static void refresh(ServerPlayer player, List<Mannequin> npcs) {
        var tracked = ((ChunkMapAccessor) player.level().getChunkSource().chunkMap).solsmod$getEntityMap();
        for (Mannequin m : npcs) {
            if (tracked.get(m.getId()) instanceof TrackedEntityInvoker t) {
                t.solsmod$updatePlayer(player);
            }
        }
    }

    private static Sight sight(ServerPlayer player) {
        ServerLevel level = player.level();
        String before = SubSettings.enter(level);
        int limit;
        try {
            limit = OrbitalStrikeWemmbuMod.getConfig().getNpcViewLimit();
        } finally {
            SubSettings.restore(before);
        }
        // look a bit further each time, until there are enough
        double most = reach(player);
        for (double r = 32.0; ; r *= 2.0) {
            boolean last = r >= most;
            int[] rings = new int[(int) Math.min(r, most) + 1];
            int n = 0;
            for (Mannequin m : around(player, rings.length)) {
                // rounded up: ring r is everything further than r - 1 and at most r away, as the game measures it
                int d = (int) Math.ceil(Math.sqrt(flat(m, player)));
                if (d < rings.length) {
                    rings[d]++;
                    n++;
                }
            }
            if (last || n > Math.max(limit, thinkers)) {
                return new Sight(level, nearest(rings, limit), nearest(rings, thinkers), player.getX(), player.getZ());
            }
        }
    }

    /** The biggest distance with at most this many NPCs in it (everything, if there aren't more). */
    private static double nearest(int[] rings, int limit) {
        int n = 0;
        for (int r = 0; r < rings.length; r++) {
            n += rings[r];
            if (n > limit) {
                return Math.max(1, r - 1); // a player standing in a pile of them still sees that pile
            }
        }
        return Double.MAX_VALUE;
    }

    /** How far away this player still sees NPCs (everything the game sends them, without a crowd). */
    static double view(ServerPlayer player) {
        return on && SIGHTS.get(player.getUUID()) instanceof Sight s && s.level == player.level() ? s.view : Double.MAX_VALUE;
    }

    /** As far as the game could send this player anything. */
    private static double reach(ServerPlayer player) {
        return player.level().getServer().getPlayerList().getViewDistance() * 16.0 + 32.0;
    }

    private static List<Mannequin> around(ServerPlayer player, double r) {
        return around(player.level(), player.getX(), player.getZ(), r);
    }

    private static List<Mannequin> around(ServerLevel level, double x, double z, double r) {
        List<Mannequin> found = new ArrayList<>();
        AABB box = new AABB(x - r, level.getMinY() - 64.0, z - r, x + r, level.getMaxY() + 64.0, z + r);
        level.getEntities(EntityTypes.MANNEQUIN, box, m -> ((Member) m).solsmod$isNpc()).forEach(found::add);
        return found;
    }

    private static double flat(Entity a, Entity b) {
        double dx = a.getX() - b.getX();
        double dz = a.getZ() - b.getZ();
        return dx * dx + dz * dz;
    }

    private NpcCrowd() {
    }
}
