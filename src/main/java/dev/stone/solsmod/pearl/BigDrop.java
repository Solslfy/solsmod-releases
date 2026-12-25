package dev.stone.solsmod.pearl;

import dev.stone.solsmod.SolsMod;
import dev.stone.solsmod.sub.SubSettings;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.WeakHashMap;
import java.util.stream.LongStream;
import java.util.stream.Stream;
import net.minecraft.ChatFormatting;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.StringTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Util;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.decoration.Mannequin;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * The part of a very big (or very wide) pearl drop that has no pearls of its own. {@link #PEARLS} pearls come down in the
 * middle; once they land, everyone else lands around them, chunk by chunk from the middle outwards, as many a tick as
 * the server can take. Players near them see pearls come down for those too ({@link PearlRain}). Chunks load in the
 * background and are let go again once their NPCs are in them.
 * <p>
 * What's still to land is kept in world/solsmod/pearl_drops/, so a restart or crash carries on with it.
 */
final class BigDrop {
    /** Drops of more than this many work like this. */
    static final int FROM = 1000;
    /** The pearls such a drop throws. */
    static final int PEARLS = 600;
    /** Pearls only go this far from the middle (drops wider than this land in the background too). */
    static final double PEARL_RADIUS = 64.0;
    /** The rest starts landing when the first pearls do: about as long as they fly, less what the others' pearls take. */
    private static final int WAIT = 60 - PearlRain.TICKS;
    /** Chunks loading at the same time. */
    private static final int LOADING = 16;
    /** Chunks in use at the same time, also those with pearls on their way down. */
    private static final int IN_USE = 64;
    /** Once this many landed in finished chunks, the next chunks wait a tick: writing down the ones that unload takes time too. */
    private static final int A_TICK = 400;
    /** However slow the server is, pearls come down for this many a tick (while the ones before are down in time). */
    private static final double LEAST_PACE = 10.0;
    /** A chunk that takes longer than this (ticks) is skipped, so the drop always ends. */
    private static final int CHUNK_TIMEOUT = 1200;
    /** A sub server's worlds can open after the server has started: a saved drop waits this long for them. */
    private static final int WORLD_TIMEOUT = 1200;
    /** Every this many NPCs one is heard landing. */
    private static final int SOUND_EVERY = 20;
    /** Loads chunks (nothing ticks), isn't saved, and ends by itself even if something goes wrong. */
    private static final TicketType TICKET = Registry.register(
        BuiltInRegistries.TICKET_TYPE, Identifier.fromNamespaceAndPath("solsmod", "pearl_drop"), new TicketType(6000L, TicketType.FLAG_LOADING));
    /** Ticks after which a chunk that still isn't there is asked for again. */
    private static final int ASK_AGAIN = 100;
    private static final List<BigDrop> LANDING = new ArrayList<>();
    /** Drops whose NPCs all landed, but aren't in the world's files yet: after a crash they land again. */
    private static final List<BigDrop> DONE = new ArrayList<>();
    /** How many drops need each chunk: they share one ticket. */
    private static final Map<ServerLevel, Map<Long, Integer>> HELD = new WeakHashMap<>();
    /** Pearls waiting for the terrain they come down on. */
    private static final List<Runnable> THROWING = new ArrayList<>();
    /** Saving and deleting the files, one after another, away from the server's ticks. */
    private static CompletableFuture<Void> files = CompletableFuture.completedFuture(null);

    /**
     * Everything about the drop that stays the same, and who still has to land where (sorted by chunk): the number of an
     * NPC, or -1, -2, ... for the first, second, ... of the players.
     */
    private record Plan(
        ResourceKey<net.minecraft.world.level.Level> world, String blockTag, String owner, boolean fresh, long drop, Slots slots, List<UUID> players,
        Middle middle, double[] xs, double[] zs, int[] who
    ) {
        Plan(
            ResourceKey<net.minecraft.world.level.Level> world, String blockTag, String owner, boolean fresh, long drop, Slots slots, List<UUID> players, Middle middle,
            Places at
        ) {
            this(world, blockTag, owner, fresh, drop, slots, players, middle, at.xs, at.zs, at.who);
        }
    }

    /** The middle of a drop, and the height it was aimed at (see PearlDrop.ground). */
    record Middle(double x, double z, int near) {
    }

    /**
     * The NPCs of a drop, by number: the Pearl Drop's own, then copies of them for "fill every spot" (made when
     * they're needed: a hundred thousand of them don't have to exist at once).
     */
    record Slots(List<PearlDropBlockEntity.NpcSlot> own, int[] numbers, int size, int linked) {
        PearlDropBlockEntity.NpcSlot get(int i) {
            if (i < this.own.size()) {
                return this.own.get(i);
            }
            int k = i - this.own.size();
            PearlDropBlockEntity.NpcSlot from = this.own.get(k % this.own.size());
            return new PearlDropBlockEntity.NpcSlot(UUID.nameUUIDFromBytes((from.id() + "#" + k).getBytes()), from.name());
        }

        /** The name its pearl and NPC carry: its own (which picks its skin too), or "NPC" with its number. */
        String nameTag(int i) {
            String name = this.get(i).name();
            return name.isEmpty() ? "NPC " + (i < this.numbers.length ? this.numbers[i] : this.linked + i - this.numbers.length + 1) + "|default" : name + "|skin";
        }
    }

    private final Plan plan;
    private final long startsAt;
    /** It was cut off by a restart or crash: some of the next ones may be there already. */
    private final boolean resumed;
    private final int total;
    /** Its world, once it's there: a sub server that's deleted and made again is another one. */
    private ServerLevel level;
    /** After a restart or crash: this drop's NPCs that are there already (slot to entity), wherever they walked. */
    private final Map<UUID, UUID> seen = new HashMap<>();
    private int next;
    /** Its Pearl Drop block, looked up once: it can be in a chunk nobody keeps loaded. */
    private PearlDropBlockEntity block;
    private boolean lookedUp;
    /** The chunks being loaded, in the order they're needed: where each one's NPCs end, and when it was asked for. */
    private final ArrayDeque<Part> loading = new ArrayDeque<>();
    private int asked;
    /** How many NPCs a tick get pearls now, and how many may get them right away. */
    private double pace = 50.0;
    private double mayThrow;
    private int missed;
    private int waitedForWorld;
    private boolean cancelled;
    private boolean finished;
    /** It landed before the save of its world that's going on now. */
    private boolean beingSaved;
    /** After a crash: the NPCs that had a pearl land here too, so any pearl of it that's still around is void. */
    private boolean pearlsVoid;

    private static final class Part {
        final ChunkPos chunk;
        final int start;
        final int end;
        final int since;
        /** When its NPCs land (their pearls are on the way down until then), or -1 while it's loading. */
        int landsAt = -1;
        boolean pearls;

        Part(ChunkPos chunk, int start, int end, int since) {
            this.chunk = chunk;
            this.start = start;
            this.end = end;
            this.since = since;
        }
    }

    private BigDrop(Plan plan, int startsAt, boolean resumed, int total) {
        this.plan = plan;
        this.startsAt = startsAt;
        this.resumed = resumed;
        this.total = total;
    }

    /** Loads this class while the mod starts: ticket types can't be added later. */
    static void init() {
    }

    static boolean landing() {
        return !LANDING.isEmpty();
    }

    /** Whether a drop of this block is still landing. */
    static boolean landing(String blockTag) {
        return LANDING.stream().anyMatch(d -> !d.cancelled && d.plan.blockTag.equals(blockTag));
    }

    /** Places on the ground, and who lands on each (see Plan). */
    record Places(double[] xs, double[] zs, int[] who) {
        Places and(Places more) {
            int n = this.who.length;
            int all = n + more.who.length;
            double[] x = Arrays.copyOf(this.xs, all);
            double[] z = Arrays.copyOf(this.zs, all);
            int[] w = Arrays.copyOf(this.who, all);
            System.arraycopy(more.xs, 0, x, n, more.who.length);
            System.arraycopy(more.zs, 0, z, n, more.who.length);
            System.arraycopy(more.who, 0, w, n, more.who.length);
            return new Places(x, z, w);
        }
    }

    /**
     * Lands these once the pearls are down. The NPCs with a pearl are only written down with them: pearls in the air (and
     * NPCs that just landed) are lost in a crash, a drop that carries on after one lands everybody who isn't there.
     */
    static void start(
        ServerLevel level, String blockTag, String owner, boolean fresh, long drop, Slots slots, List<UUID> players, int near, Places rest, Places pearls,
        double cx, double cz, int total
    ) {
        Middle middle = new Middle(cx, cz, near);
        BigDrop big = new BigDrop(
            new Plan(level.dimension(), blockTag, owner, fresh, drop, slots, players, middle, inOrder(rest, cx, cz)), level.getServer().getTickCount() + WAIT, false, total
        );
        LANDING.add(big);
        big.save(level.getServer(), new Plan(level.dimension(), blockTag, owner, fresh, drop, slots, players, middle, inOrder(rest.and(pearls), cx, cz)), 0, true);
    }

    private static Places inOrder(Places places, double cx, double cz) {
        double[] xs = places.xs;
        double[] zs = places.zs;
        int[] who = places.who;
        int n = xs.length;
        // by chunk: the ones with players, then the nearest to the middle first
        Map<Long, List<Integer>> chunks = new HashMap<>();
        for (int i = 0; i < n; i++) {
            chunks.computeIfAbsent(ChunkPos.pack((int) Math.floor(xs[i]) >> 4, (int) Math.floor(zs[i]) >> 4), c -> new ArrayList<>()).add(i);
        }
        int[] order = chunks.entrySet().stream()
            .sorted(Comparator.<Map.Entry<Long, List<Integer>>>comparingInt(c -> c.getValue().stream().anyMatch(i -> who[i] < 0) ? 0 : 1)
                .thenComparingDouble(c -> Math.hypot(ChunkPos.getX(c.getKey()) * 16.0 + 8.0 - cx, ChunkPos.getZ(c.getKey()) * 16.0 + 8.0 - cz)))
            .flatMapToInt(c -> c.getValue().stream().mapToInt(i -> i)).toArray();
        double[] x = new double[n];
        double[] z = new double[n];
        int[] w = new int[n];
        for (int i = 0; i < n; i++) {
            x[i] = xs[order[i]];
            z[i] = zs[order[i]];
            w[i] = who[order[i]];
        }
        return new Places(x, z, w);
    }

    /** Runs this (on the server thread) once the terrain around the middle of a drop is there, right away if it is already. */
    static void whenLoaded(ServerLevel level, double cx, double cz, double radius, Runnable then) {
        ChunkPos middle = new ChunkPos((int) Math.floor(cx) >> 4, (int) Math.floor(cz) >> 4);
        // at least as far as the pearls come from
        int around = (int) Math.ceil(Math.max(radius + 8.0, 64.0) / 16.0);
        THROWING.add(then);
        level.getChunkSource().addTicketAndLoadWithRadius(TICKET, middle, around).handleAsync((done, error) -> {
            level.getChunkSource().removeTicketWithRadius(TICKET, middle, around);
            if (THROWING.remove(then)) {
                then.run();
            }
            return null;
        }, level.getServer());
    }

    /** The server stops: pearls waiting for their terrain are thrown now (waiting for it after all). */
    static void throwWaiting() {
        List<Runnable> waiting = List.copyOf(THROWING);
        THROWING.clear();
        waiting.forEach(Runnable::run);
    }

    /** Stops this block's drops that are still landing (null: every one). Returns how many NPCs don't come. */
    static int cancel(MinecraftServer server, String blockTag) {
        int left = 0;
        for (BigDrop d : LANDING) {
            if (!d.cancelled && (blockTag == null || blockTag.equals(d.plan.blockTag))) {
                d.cancelled = true;
                left += d.plan.xs.length - d.next;
            }
        }
        DONE.removeIf(d -> {
            boolean gone = blockTag == null || blockTag.equals(d.plan.blockTag);
            if (gone) {
                d.delete(server);
            }
            return gone;
        });
        return left;
    }

    /** Lands as many as fit before this time (System.nanoTime). */
    static void tick(MinecraftServer server, long until) {
        LANDING.removeIf(d -> {
            boolean done;
            try {
                done = d.cancelled || d.land(server, until);
            } catch (RuntimeException e) {
                SolsMod.LOGGER.error("A big pearl drop stopped", e);
                done = true;
            }
            if (done) {
                d.letGo();
                if (d.finished) {
                    DONE.add(d);
                } else {
                    d.delete(server);
                }
            }
            return done;
        });
        DONE.removeIf(d -> {
            boolean gone = server.getLevel(d.plan.world) != d.level; // its sub server was deleted
            if (gone) {
                d.delete(server);
            }
            return gone;
        });
    }

    /** This world's entities are being written down from now on. */
    static void saving(ServerLevel level) {
        // (pearls that still have to be thrown aren't in the world yet, so the save misses them)
        if (THROWING.isEmpty()) {
            DONE.forEach(d -> d.beingSaved |= d.level == level);
        }
    }

    /** They're written down: the drops that had landed by then don't have to land again after a crash. */
    static void saved(ServerLevel level) {
        DONE.removeIf(d -> {
            boolean safe = d.beingSaved && d.level == level;
            if (safe) {
                d.delete(level.getServer());
            }
            return safe;
        });
    }

    private boolean land(MinecraftServer server, long until) {
        if (server.getTickCount() < this.startsAt) {
            return false;
        }
        ServerLevel level = server.getLevel(this.plan.world);
        if (this.level != null && level != this.level) {
            return true; // its sub server was deleted (and maybe made again)
        }
        if (level == null) {
            return ++this.waitedForWorld > WORLD_TIMEOUT;
        }
        this.level = level;
        if (this.pearlsVoid) {
            this.pearlsVoid = false;
            NpcDrops.voidPearls(level, this.plan.drop);
        }
        String before = SubSettings.enter(level);
        try {
            int first = this.next;
            int tick = server.getTickCount();
            this.loadAhead(level, tick);
            this.throwPearls(level, tick, until);
            while (this.next - first < A_TICK) {
                this.loadAhead(level, tick);
                Part part = this.loading.peek();
                if (part == null) {
                    this.finished = true;
                    this.tell(server, true);
                    return true;
                }
                if (!this.ready(level, part)) { // (or not any more: its ticket ran out)
                    int waited = tick - Math.max(part.since, part.landsAt);
                    if (waited > CHUNK_TIMEOUT) {
                        SolsMod.LOGGER.warn("Pearl drop: chunk {} didn't load, {} NPCs skipped", part.chunk, part.end - this.next);
                        this.missed += part.end - this.next;
                        this.next = part.end;
                        this.finish(level, part);
                        continue;
                    }
                    if (waited > 0 && waited % ASK_AGAIN == 0) {
                        level.getChunkSource().addTicketWithRadius(TICKET, part.chunk, 0);
                    }
                    break;
                }
                if (part.landsAt < 0 || part.landsAt > tick) {
                    break; // still loading, or its pearls are still in the air: carry on in a later tick
                }
                if (!this.lookedUp) {
                    this.block = PearlDrop.blockFromTag(level, this.plan.blockTag) instanceof PearlDropBlockEntity be ? be : null;
                    this.lookedUp = true;
                }
                while (this.next < part.end) {
                    if (this.next > first && System.nanoTime() >= until) { // (at least one a tick, however slow the server is)
                        this.tell(server, false);
                        return false;
                    }
                    this.landOne(level, this.block, this.next++);
                }
                this.finish(level, part);
            }
            this.tell(server, false);
            return false;
        } finally {
            SubSettings.restore(before);
        }
    }

    private boolean ready(ServerLevel level, Part part) {
        return level.getChunkSource().getChunkNow(part.chunk.x(), part.chunk.z()) != null
            && (!this.resumed || level.areEntitiesLoaded(part.chunk.pack()));
    }

    /**
     * Lets go of the pearls for the next chunks that are there, where someone sees them: their NPCs land when those do. No
     * more of them than have been landing in time lately, or the pearls would be gone long before their NPCs are there.
     */
    private void throwPearls(ServerLevel level, int tick, long until) {
        Part head = this.loading.peek();
        if (head != null && head.landsAt >= 0 && head.landsAt < tick) {
            if (head.pearls) {
                this.pace = Math.max(LEAST_PACE, this.pace * 0.9);
            }
            return; // the server can't keep up: first the ones that should be down already
        }
        this.pace = Math.min(A_TICK, this.pace + 1.0);
        this.mayThrow = Math.min(A_TICK, this.mayThrow + this.pace);
        boolean any = false;
        for (Part part : this.loading) {
            if (part.landsAt >= 0) {
                continue;
            }
            if (!this.ready(level, part) || any && System.nanoTime() >= until) {
                return;
            }
            List<ServerGamePacketListenerImpl> seenBy = PearlRain.seenBy(level, part.chunk);
            if (!seenBy.isEmpty() && this.mayThrow <= 0.0) {
                return;
            }
            any = true;
            if (this.resumed) {
                this.alreadyThere(level, part.chunk);
            }
            if (seenBy.isEmpty()) {
                part.landsAt = tick;
                continue;
            }
            List<double[]> places = new ArrayList<>();
            for (int i = part.start; i < part.end; i++) {
                if (!this.isDown(i)) {
                    places.add(new double[]{this.plan.xs[i], this.plan.zs[i]});
                }
            }
            PearlRain.show(level, this.plan.middle, seenBy, places);
            part.landsAt = tick + PearlRain.TICKS;
            part.pearls = true;
            this.mayThrow -= part.end - part.start;
        }
    }

    /** Whether this one landed before the restart or crash. */
    private boolean isDown(int i) {
        return !this.seen.isEmpty() && this.plan.who[i] >= 0 && this.seen.containsKey(this.plan.slots.get(this.plan.who[i]).id());
    }

    private void loadAhead(ServerLevel level, int tick) {
        while (this.loading.size() < IN_USE && this.asked < this.plan.xs.length
            && this.loading.stream().filter(p -> p.landsAt < 0).count() < LOADING) {
            int from = this.asked;
            int cx = (int) Math.floor(this.plan.xs[from]) >> 4;
            int cz = (int) Math.floor(this.plan.zs[from]) >> 4;
            int end = from;
            while (end < this.plan.xs.length && (int) Math.floor(this.plan.xs[end]) >> 4 == cx && (int) Math.floor(this.plan.zs[end]) >> 4 == cz) {
                end++;
            }
            ChunkPos chunk = new ChunkPos(cx, cz);
            hold(level, chunk);
            this.loading.add(new Part(chunk, from, end, tick));
            this.asked = end;
        }
    }

    private void finish(ServerLevel level, Part part) {
        this.loading.remove(part);
        release(level, part.chunk);
    }

    private void letGo() {
        for (Part part : this.loading) {
            release(this.level, part.chunk);
        }
        this.loading.clear();
    }

    private static void hold(ServerLevel level, ChunkPos chunk) {
        HELD.computeIfAbsent(level, l -> new HashMap<>()).merge(chunk.pack(), 1, Integer::sum);
        level.getChunkSource().addTicketWithRadius(TICKET, chunk, 0);
    }

    /** The chunk may unload, once no other drop needs it. */
    private static void release(ServerLevel level, ChunkPos chunk) {
        Map<Long, Integer> held = HELD.get(level);
        if (held == null || held.computeIfPresent(chunk.pack(), (c, n) -> n == 1 ? null : n - 1) == null) {
            level.getChunkSource().removeTicketWithRadius(TICKET, chunk, 0);
        }
    }

    private void landOne(ServerLevel level, PearlDropBlockEntity block, int i) {
        int who = this.plan.who[i];
        UUID id = who < 0 ? null : this.plan.slots.get(who).id();
        if (id != null && this.seen.containsKey(id)) {
            return;
        }
        Vec3 at = PearlDrop.landingFrom(level, this.plan.xs[i], this.plan.zs[i], this.plan.middle);
        if (at == null) {
            this.missed++; // nothing to land on (the void)
            return;
        }
        if (id == null) {
            PearlDrop.landPlayer(level, this.plan.players.get(-1 - who), at);
            return;
        }
        Mannequin npc = PearlDrop.spawnNpc(
            level, at, id.toString(), this.plan.slots.nameTag(who), this.plan.blockTag, block, this.plan.fresh,
            List.of(PearlDrop.NPC_OWNER_PREFIX + this.plan.owner, NpcDrops.DROP_PREFIX + this.plan.drop)
        );
        npc.setOnGround(true);
        if (i % SOUND_EVERY == 0) {
            level.playSound(null, at.x, at.y, at.z, SoundEvents.PLAYER_TELEPORT, SoundSource.PLAYERS, 1.0F, 1.0F);
        }
    }

    /** Finds the NPCs of this drop that landed in this chunk before the restart. */
    private void alreadyThere(ServerLevel level, ChunkPos chunk) {
        AABB box = new AABB(chunk.getMinBlockX(), level.getMinY() - 64.0, chunk.getMinBlockZ(), chunk.getMaxBlockX() + 1.0, level.getMaxY() + 64.0, chunk.getMaxBlockZ() + 1.0);
        for (Mannequin m : level.getEntities(EntityTypes.MANNEQUIN, box, m -> true)) {
            this.isThere(m);
        }
    }

    /** Remembers this NPC if it's one of this drop (its pearls have the same tags). False if it's there twice. */
    private boolean isThere(Entity npc) {
        if (npc instanceof Mannequin && npc.entityTags().contains(NpcDrops.DROP_PREFIX + this.plan.drop)) {
            for (String t : npc.entityTags()) {
                if (t.startsWith(PearlDrop.NPC_PREFIX)) {
                    UUID was = this.seen.putIfAbsent(UUID.fromString(t.substring(PearlDrop.NPC_PREFIX.length())), npc.getUUID());
                    return was == null || was.equals(npc.getUUID());
                }
            }
        }
        return true;
    }

    /**
     * An NPC of this throw loaded: false if the drop landed it once more after a crash, because it had walked into a
     * chunk that wasn't loaded yet.
     */
    static boolean loaded(long drop, Entity npc) {
        for (List<BigDrop> drops : List.of(LANDING, DONE)) {
            for (BigDrop d : drops) {
                if (d.resumed && d.plan.drop == drop) {
                    return d.isThere(npc);
                }
            }
        }
        return true;
    }

    /** Keeps whoever threw it up to date, above their hotbar. */
    private void tell(MinecraftServer server, boolean done) {
        if (!done && server.getTickCount() % 20 != 0) {
            return;
        }
        ServerPlayer owner = server.getPlayerList().getPlayer(UUID.fromString(this.plan.owner));
        if (owner != null) {
            int landed = this.total - (this.plan.xs.length - this.next) - this.missed;
            owner.sendOverlayMessage(Component.literal(
                    done ? String.format("%,d landed", landed) + (this.missed > 0 ? String.format(", %,d had nowhere to land", this.missed) : "")
                        : String.format("Landing: %,d of %,d", landed, this.total))
                .withStyle(ChatFormatting.LIGHT_PURPLE));
        }
    }

    // ------------------------------------------------------------------ over a restart

    private static Path folder(MinecraftServer server) {
        return server.getWorldPath(LevelResource.ROOT).resolve("solsmod").resolve("pearl_drops");
    }

    private Path file(MinecraftServer server) {
        return folder(server).resolve(this.plan.drop + ".dat");
    }

    /** Writes down who still has to land from here on, in the background (withPearls: also those who have a pearl). */
    private void save(MinecraftServer server, Plan p, int from, boolean withPearls) {
        Path file = this.file(server);
        int total = this.total;
        int missed = this.missed;
        files = files.thenRunAsync(() -> {
            try {
                Files.createDirectories(file.getParent());
                Path half = file.resolveSibling(file.getFileName() + ".tmp");
                CompoundTag tag = write(p, from, total, missed);
                tag.putBoolean("with_pearls", withPearls);
                NbtIo.writeCompressed(tag, half);
                Files.move(half, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException | RuntimeException e) {
                SolsMod.LOGGER.error("Couldn't save a pearl drop: a restart now would lose the NPCs still landing", e);
            }
        }, Util.ioPool());
    }

    private void delete(MinecraftServer server) {
        Path file = this.file(server);
        files = files.thenRunAsync(() -> {
            try {
                Files.deleteIfExists(file);
            } catch (IOException e) {
                SolsMod.LOGGER.error("Couldn't delete a finished pearl drop", e);
            }
        }, Util.ioPool());
    }

    private static CompoundTag write(Plan p, int from, int total, int missed) {
        CompoundTag tag = new CompoundTag();
        tag.putString("world", p.world.identifier().toString());
        tag.putString("block", p.blockTag);
        tag.putString("owner", p.owner);
        tag.putBoolean("fresh", p.fresh);
        tag.putLong("drop", p.drop);
        tag.putDouble("middle_x", p.middle.x);
        tag.putDouble("middle_z", p.middle.z);
        tag.putInt("near", p.middle.near);
        tag.putInt("total", total);
        tag.putInt("missed", missed);
        int n = p.xs.length - from;
        // hundredths of a block: pearls that share a block stand a little apart
        int[] xs = new int[n];
        int[] zs = new int[n];
        for (int i = 0; i < n; i++) {
            xs[i] = (int) Math.floor(p.xs[from + i] * 100.0);
            zs[i] = (int) Math.floor(p.zs[from + i] * 100.0);
        }
        tag.putIntArray("x", xs);
        tag.putIntArray("z", zs);
        tag.putIntArray("who", Arrays.copyOfRange(p.who, from, p.who.length));
        long[] ids = new long[p.slots.own.size() * 2];
        ListTag names = new ListTag();
        for (int i = 0; i < p.slots.own.size(); i++) {
            PearlDropBlockEntity.NpcSlot slot = p.slots.own.get(i);
            ids[i * 2] = slot.id().getMostSignificantBits();
            ids[i * 2 + 1] = slot.id().getLeastSignificantBits();
            names.add(StringTag.valueOf(slot.name()));
        }
        tag.putLongArray("npc_ids", ids);
        tag.put("npc_names", names);
        tag.putIntArray("npc_numbers", p.slots.numbers);
        tag.putInt("npcs", p.slots.size);
        tag.putInt("linked", p.slots.linked);
        tag.putLongArray("players", p.players.stream().flatMapToLong(id -> LongStream.of(id.getMostSignificantBits(), id.getLeastSignificantBits())).toArray());
        return tag;
    }

    private static BigDrop read(CompoundTag tag) {
        int[] xs = tag.getIntArray("x").orElseThrow();
        int[] zs = tag.getIntArray("z").orElseThrow();
        long[] ids = tag.getLongArray("npc_ids").orElseThrow();
        ListTag names = tag.getListOrEmpty("npc_names");
        List<PearlDropBlockEntity.NpcSlot> own = new ArrayList<>();
        for (int i = 0; i < names.size(); i++) {
            own.add(new PearlDropBlockEntity.NpcSlot(new UUID(ids[i * 2], ids[i * 2 + 1]), names.getStringOr(i, "")));
        }
        Slots slots = new Slots(own, tag.getIntArray("npc_numbers").orElseThrow(), tag.getIntOr("npcs", 0), tag.getIntOr("linked", 0));
        long[] ps = tag.getLongArray("players").orElse(new long[0]);
        List<UUID> players = new ArrayList<>();
        for (int i = 0; i < ps.length; i += 2) {
            players.add(new UUID(ps[i], ps[i + 1]));
        }
        // (one from before 1.98.0 doesn't say where its middle is: its next places are the nearest to that)
        Middle middle = new Middle(
            tag.getDoubleOr("middle_x", xs.length == 0 ? 0.0 : xs[0] / 100.0), tag.getDoubleOr("middle_z", zs.length == 0 ? 0.0 : zs[0] / 100.0),
            tag.getIntOr("near", Integer.MAX_VALUE)
        );
        Plan plan = new Plan(
            ResourceKey.create(Registries.DIMENSION, Identifier.parse(tag.getStringOr("world", ""))), tag.getStringOr("block", ""), tag.getStringOr("owner", ""),
            tag.getBooleanOr("fresh", false), tag.getLongOr("drop", 0L), slots, players, middle, Arrays.stream(xs).mapToDouble(v -> v / 100.0 + 0.005).toArray(),
            Arrays.stream(zs).mapToDouble(v -> v / 100.0 + 0.005).toArray(), tag.getIntArray("who").orElseThrow()
        );
        BigDrop big = new BigDrop(plan, 0, true, tag.getIntOr("total", xs.length));
        big.missed = tag.getIntOr("missed", 0);
        big.pearlsVoid = tag.getBooleanOr("with_pearls", false);
        return big;
    }

    /** The server started: drops that a restart or crash cut off land the rest. */
    static void carryOn(MinecraftServer server) {
        if (!Files.isDirectory(folder(server))) {
            return;
        }
        try (Stream<Path> saved = Files.list(folder(server))) {
            for (Path file : saved.filter(f -> f.toString().endsWith(".dat")).sorted().toList()) {
                try {
                    BigDrop d = read(NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap()));
                    for (ServerLevel level : server.getAllLevels()) {
                        level.getAllEntities().forEach(d::isThere); // loaded before this
                    }
                    LANDING.add(d);
                } catch (IOException | RuntimeException e) {
                    SolsMod.LOGGER.error("Couldn't read the pearl drop {}, it's left out", file, e);
                    Files.move(file, file.resolveSibling(file.getFileName() + ".broken"), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                }
            }
        } catch (IOException e) {
            SolsMod.LOGGER.error("Couldn't read the pearl drops that were still landing", e);
        }
    }

    /** These worlds were put back from a backup: what was still landing in them doesn't belong there any more. */
    static void forget(MinecraftServer server, Set<Identifier> worlds) {
        if (!Files.isDirectory(folder(server))) {
            return;
        }
        try (Stream<Path> saved = Files.list(folder(server))) {
            for (Path file : saved.filter(f -> f.toString().endsWith(".dat")).toList()) {
                if (worlds.contains(Identifier.tryParse(NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap()).getStringOr("world", "")))) {
                    Files.delete(file);
                }
            }
        } catch (IOException | RuntimeException e) {
            SolsMod.LOGGER.error("Couldn't stop the pearl drops of a restored world", e);
        }
    }

    /** The server stops: writes down what's left, and waits for it. */
    static void stop(MinecraftServer server) {
        for (BigDrop d : LANDING) {
            d.letGo();
            if (d.cancelled) {
                d.delete(server);
            } else {
                d.save(server, d.plan, d.next, d.pearlsVoid);
            }
        }
        LANDING.clear();
        DONE.forEach(d -> d.delete(server)); // the worlds are saved after this
        DONE.clear();
        files.join();
    }
}
