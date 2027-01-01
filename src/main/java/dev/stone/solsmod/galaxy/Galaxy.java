package dev.stone.solsmod.galaxy;

import dev.stone.solsmod.SolsMod;
import dev.stone.solsmod.sub.Ranks;
import dev.stone.solsmod.sub.SubServers;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitlesAnimationPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

/**
 * The Galaxy game mode, (c) Solslfy, bot.solslfy.dev (see LICENSE-GALAXY.md).
 * A galaxy sub server (/solsmod-sub create <name> galaxy): everyone gets a planet of their own with only so much ore in it, works their way up to spaceships, and takes other people's planets when their own runs out.
 * Everything about it is saved in the world's own folder, so backups and deleting the sub server include it.
 */
public final class Galaxy {
    private static final Map<String, Galaxy> ALL = new LinkedHashMap<>();
    /** Nobody can build, break or fight this close to the station in the middle. */
    public static final int STATION_RADIUS = 24;
    static final String FILE = "solsmod_galaxy.dat";
    /** Straight down from here (below a planet's lowest point) its gravity pulls you back up onto it. */
    private static final int FALL = 14;
    /** For many blocks at once: only the players see it, nothing falls, drops or reacts. */
    static final int QUIET = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS | Block.UPDATE_SKIP_ALL_SIDEEFFECTS;

    final String name;
    final long seed;
    final MinecraftServer server;
    private final Map<Integer, Planet> planets = new LinkedHashMap<>();
    /** Read by the threads that make chunks. */
    private final Map<Long, Planet> cells = new ConcurrentHashMap<>();
    private final Set<Long> spoiled = new HashSet<>();
    private volatile boolean spoiledUnsaved;
    private final Map<UUID, Civ> civs = new LinkedHashMap<>();
    /** Ships that drifted off with nobody in them. */
    final Hangar hangar = new Hangar(this);
    /** How its space looks: black with stars, and no day or night. */
    public static final net.minecraft.resources.ResourceKey<net.minecraft.world.level.dimension.DimensionType> SPACE_TYPE =
        net.minecraft.resources.ResourceKey.create(Registries.DIMENSION_TYPE, net.minecraft.resources.Identifier.fromNamespaceAndPath("solsmod", "space"));
    public static final net.minecraft.resources.ResourceKey<net.minecraft.world.level.biome.Biome> SPACE_BIOME = GalaxyGenerator.SPACE;

    final List<Invasion> invasions = new ArrayList<>();
    /** The sun, and where every planet is around it. */
    final SolarSystem space;
    /** The Planet Crackers and wrecks out there. */
    final Vessels vessels;
    /** Whether Planet Crackers can fire. */
    boolean cracking = true;
    /** Of every ship that went to another world: how often it did. A copy with fewer trips is from before a crash. */
    private final Map<String, Integer> trips = new java.util.HashMap<>();
    /** What was collected from the planets that were destroyed. */
    final List<Haul> hauls = new ArrayList<>();
    private int nextHaul = 1;
    /** What lay around, hung or stood on a planet, and was counted since the world was saved: after a crash it's there again, and then it goes. */
    final java.util.Set<UUID> taken = new java.util.HashSet<>();
    /** Reactors, missiles and radiation. */
    final Nuclear nuclear = new Nuclear(this);
    /** Who broke or hurt something on someone else's planet, and until when (server ticks) every turret shoots at them for it. */
    final Map<UUID, Integer> hostile = new java.util.HashMap<>();
    private static final int ANGRY = 20 * 60 * 5;
    /** The alien planets' ids begin here, so which planet a new player gets never depends on them. */
    static final int ALIENS = 100_000;
    final Aliens aliens = new Aliens(this);
    final Empires empires = new Empires(this);
    private int nextPlanet = 1;
    private boolean dirty;
    /** Ticks until the planet that's being reset has to be kept loaded again. */
    private int keepLoaded;
    /** Minutes of playing in which nobody can attack a new home. */
    int protection = 120;
    /** Whether planets can be attacked while their owner isn't in the galaxy. */
    boolean offlineRaids = true;
    /** The ranks whose players' shields are always on. */
    final java.util.Set<String> shieldRanks = new java.util.LinkedHashSet<>();

    private Galaxy(MinecraftServer server, String name, long seed) {
        this.server = server;
        this.name = name;
        this.seed = seed;
        this.space = new SolarSystem(this);
        this.vessels = new Vessels(this);
    }

    // ------------------------------------------------------------------ opening and closing

    /** Reads the galaxy (or starts a new one), before its world opens: making chunks needs to know the planets. */
    public static ChunkGenerator open(MinecraftServer server, String name, long seed) {
        Galaxy g = new Galaxy(server, name, seed);
        g.load();
        ALL.put(name, g);
        return new GalaxyGenerator(g, server.registryAccess().lookupOrThrow(Registries.BIOME));
    }

    /** The world was deleted (its folder took the save file with it). */
    public static void deleted(String name) {
        Galaxy g = ALL.remove(name);
        if (g != null) {
            g.invasions.forEach(Invasion::hide);
            g.vessels.hide();
            g.space.collision.hide();
            g.aliens.clear();
            g.nuclear.hide();
        }
    }

    /** Does this world folder hold a galaxy? (An imported or restored one.) */
    public static boolean in(Path dimensionDir) {
        return Files.exists(dimensionDir.resolve(FILE));
    }

    static void closeAll() {
        ALL.values().forEach(g -> g.nuclear.closing());
        ALL.values().forEach(g -> g.save(true));
        ALL.values().forEach(g -> g.invasions.forEach(Invasion::hide));
        ALL.values().forEach(g -> g.vessels.hide());
        ALL.values().forEach(g -> g.space.collision.hide());
        ALL.values().forEach(g -> g.aliens.clear());
        ALL.values().forEach(g -> g.nuclear.hide());
        ALL.clear();
    }

    static Collection<Galaxy> all() {
        return ALL.values();
    }

    static Galaxy named(String name) {
        return ALL.get(name);
    }

    /** The galaxy this world belongs to: its planets' world or its space. Null for any other. */
    static Galaxy around(Level level) {
        if (ALL.isEmpty() || level.isClientSide()) {
            return null;
        }
        Galaxy g = ALL.get(SubServers.groupOf(level));
        return g != null && (level == g.level() || level == g.space.level()) ? g : null;
    }

    /** The galaxy this world has the planets of, or null (also for its space: that's `SolarSystem.of`). */
    static Galaxy of(Level level) {
        if (ALL.isEmpty() || level.isClientSide()) {
            return null;
        }
        Galaxy g = ALL.get(SubServers.groupOf(level));
        return g != null && level == g.level() ? g : null;
    }

    /** Is this a galaxy's world, or its space? */
    public static boolean is(Level level) {
        return around(level) != null;
    }

    static UUID uuid(String s) {
        try {
            return s.isEmpty() ? null : UUID.fromString(s);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    ServerLevel level() {
        return SubServers.overworldOf(this.name);
    }

    private Path file() {
        return SubServers.dimensionDir(this.server, this.name, "").resolve(FILE);
    }

    void changed() {
        this.dirty = true;
    }

    private void load() {
        Path f = this.file();
        if (!Files.exists(f)) {
            return;
        }
        try {
            CompoundTag t = NbtIo.readCompressed(f, NbtAccounter.unlimitedHeap());
            this.nextPlanet = t.getIntOr("next", 1);
            this.protection = t.getIntOr("protection", 120);
            this.offlineRaids = t.getBooleanOr("offline_raids", true);
            this.cracking = t.getBooleanOr("cracking", true);
            var ranks = t.getListOrEmpty("shield_ranks");
            for (int i = 0; i < ranks.size(); i++) {
                ranks.getString(i).ifPresent(this.shieldRanks::add);
            }
            this.aliens.on = t.getBooleanOr("aliens", true);
            this.aliens.raidsOn = t.getBooleanOr("alien_raids", true);
            for (var e : t.getListOrEmpty("planets")) {
                if (e instanceof CompoundTag p) {
                    this.add(Planet.load(p));
                }
            }
            this.space.load(t);
            t.getCompoundOrEmpty("trips").forEach((ship, n) -> this.trips.put(ship, n.asInt().orElse(0)));
            for (var e : t.getListOrEmpty("civs")) {
                Civ c = e instanceof CompoundTag tag ? Civ.load(tag, this.protection * 1200) : null;
                if (c != null) {
                    this.civs.put(c.id, c);
                }
            }
            for (long cell : t.getLongArray("spoiled").orElse(new long[0])) {
                this.spoiled.add(cell);
            }
            this.nextHaul = t.getIntOr("next_haul", 1);
            long[] taken = t.getLongArray("taken").orElse(new long[0]);
            for (int i = 0; i + 1 < taken.length; i += 2) {
                this.taken.add(new UUID(taken[i], taken[i + 1]));
            }
            for (var e : t.getListOrEmpty("hauls")) {
                Haul h = e instanceof CompoundTag tag ? Haul.load(tag, this.server.registryAccess()) : null;
                if (h != null) {
                    this.hauls.add(h);
                }
            }
            this.vessels.load(t);
            for (var e : t.getListOrEmpty("invasions")) {
                Invasion i = e instanceof CompoundTag tag ? Invasion.load(this, tag) : null;
                if (i != null) {
                    this.invasions.add(i);
                }
            }
            this.hangar.load(t);
            if (!t.contains("space_clock")) { // from when people flew between the planets right here
                this.hangar.findOld(f.resolveSibling("entities"));
            }
            this.nuclear.load(t.getCompoundOrEmpty("nuclear"));
        } catch (IOException | RuntimeException e) {
            // the unreadable file is kept: starting without it is better than a server that can't start
            SolsMod.LOGGER.error("Couldn't read the galaxy of sub server {}. It's kept as {}.broken; restore a backup with /solsmod-backup restore", this.name, f, e);
            this.planets.clear();
            this.cells.clear();
            this.civs.clear();
            this.invasions.clear();
            this.hauls.clear();
            this.vessels.clear();
            this.nuclear.clear();
            try {
                Files.move(f, f.resolveSibling(FILE + ".broken"), StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException ignored) {
            }
        }
    }

    /** How often the file was written since it was opened. */
    int saves;

    synchronized void save(boolean now) {
        if (!now && !this.dirty && !this.spoiledUnsaved) {
            return;
        }
        this.dirty = false;
        this.spoiledUnsaved = false;
        this.saves++;
        CompoundTag t = new CompoundTag();
        t.putInt("next", this.nextPlanet);
        t.putInt("protection", this.protection);
        t.putBoolean("offline_raids", this.offlineRaids);
        t.putBoolean("cracking", this.cracking);
        ListTag ranks = new ListTag();
        this.shieldRanks.forEach(r -> ranks.add(net.minecraft.nbt.StringTag.valueOf(r)));
        t.put("shield_ranks", ranks);
        t.putBoolean("aliens", this.aliens.on);
        t.putBoolean("alien_raids", this.aliens.raidsOn);
        ListTag list = new ListTag();
        this.planets.values().forEach(p -> list.add(p.save()));
        t.put("planets", list);
        ListTag people = new ListTag();
        this.civs.values().forEach(c -> people.add(c.save()));
        t.put("civs", people);
        t.putLongArray("spoiled", this.spoiled.stream().mapToLong(Long::longValue).toArray());
        ListTag attacks = new ListTag();
        this.invasions.forEach(i -> attacks.add(i.save()));
        t.put("invasions", attacks);
        this.space.save(t);
        this.hangar.save(t);
        CompoundTag went = new CompoundTag();
        this.trips.forEach(went::putInt);
        t.put("trips", went);
        t.putInt("next_haul", this.nextHaul);
        ListTag hauls = new ListTag();
        this.hauls.forEach(h -> hauls.add(h.save(this.server.registryAccess())));
        t.put("hauls", hauls);
        t.putLongArray("taken", this.taken.stream().flatMapToLong(id -> java.util.stream.LongStream.of(id.getMostSignificantBits(), id.getLeastSignificantBits())).toArray());
        this.vessels.save(t);
        t.put("nuclear", this.nuclear.save());
        Path f = this.file();
        Path part = f.resolveSibling(FILE + ".part");
        try {
            Files.createDirectories(f.getParent());
            NbtIo.writeCompressed(t, part);
            Files.move(part, f, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE); // a crash never leaves half a file
        } catch (IOException e) {
            SolsMod.LOGGER.error("Couldn't save the galaxy {}", this.name, e);
        }
    }

    // ------------------------------------------------------------------ planets

    void add(Planet p) {
        this.planets.put(p.id, p);
        this.cells.put(Planet.cellKey(p.cellX, p.cellZ), p);
    }

    Collection<Planet> planets() {
        return this.planets.values();
    }

    Planet planet(int id) {
        return this.planets.get(id);
    }

    /** The planet in this square of space, also when it was destroyed. Any thread. */
    Planet cellPlanet(double x, double z) {
        return this.cells.get(Planet.cellKey(Planet.cell(x), Planet.cell(z)));
    }

    /** The planet this is on or in the sky of, or null: also for everything out in space, whatever its coordinates are. */
    Planet on(Entity e) {
        return e.level() == this.level() ? this.planetAt(e.position()) : null;
    }

    /** Is this (in the planets' world) in a planet's sky or the station's? Where it isn't, space begins. */
    boolean inSky(Vec3 at) {
        Planet p = this.cellPlanet(at.x, at.z);
        return p != null ? at.distanceTo(p.center()) <= p.skyRadius()
            : Planet.cell(at.x) == 0 && Planet.cell(at.z) == 0 && at.distanceTo(station()) <= SolarSystem.STATION_SKY;
    }

    /** The planet whose ground or sky this is (in the planets' world), or null between them. */
    Planet planetAt(Vec3 at) {
        Planet p = this.cellPlanet(at.x, at.z);
        return p != null && p.contains(at) ? p : null;
    }

    /**
     * A chunk in the middle of this square was made while no planet was there. It's saved as empty space, so the square
     * stays empty. Returns the planet when it got one just now. Any thread.
     */
    synchronized Planet spoil(int cellX, int cellZ) {
        long key = Planet.cellKey(cellX, cellZ);
        Planet p = this.cells.get(key);
        if (p == null && this.spoiled.add(key)) {
            this.spoiledUnsaved = true;
        }
        return p;
    }

    /** A new planet in the free square closest to the station. */
    synchronized Planet create() {
        for (int ring = 1; ; ring++) {
            for (int x = -ring; x <= ring; x++) {
                for (int z = -ring; z <= ring; z++) {
                    long key = Planet.cellKey(x, z);
                    if (Math.max(Math.abs(x), Math.abs(z)) != ring || this.cells.containsKey(key) || this.spoiled.contains(key)) {
                        continue;
                    }
                    int id = this.nextPlanet++;
                    Planet p = Planet.make(id, x, z, new Random(this.seed ^ id * 0x9E3779B97F4A7C15L).nextLong());
                    this.space.place(p);
                    this.add(p);
                    this.changed();
                    return p;
                }
            }
        }
    }

    /** Takes a planet away that nobody has seen yet, as if it was never there (for the tests). */
    synchronized void unmake(Planet p) {
        this.planets.remove(p.id);
        this.cells.remove(Planet.cellKey(p.cellX, p.cellZ));
        this.changed();
    }

    /**
     * A new planet of this alien people, in a free square a flight away from the station. Squares where a chunk was made
     * already stay as they are, so it can also come into a galaxy that exists. Null when there's no such square.
     */
    synchronized Planet createAlien(People people) {
        int id = ALIENS;
        while (this.planets.containsKey(id)) {
            id++;
        }
        Random r = new Random(this.seed ^ id * 0x9E3779B97F4A7C15L);
        for (int i = 0; i < 600; i++) {
            int ring = 2 + i / 30; // close by first, further out when it's full there
            int x = r.nextInt(ring * 2 + 1) - ring;
            int z = r.nextInt(ring * 2 + 1) - ring;
            long key = Planet.cellKey(x, z);
            if (Math.max(Math.abs(x), Math.abs(z)) < 2 || this.cells.containsKey(key) || this.spoiled.contains(key)
                || this.planets.values().stream().anyMatch(p -> p.aliens != null && Math.max(Math.abs(p.cellX - x), Math.abs(p.cellZ - z)) < 2)) {
                continue;
            }
            Planet p = Planet.alien(id, x, z, r.nextLong(), people);
            if (this.planets.values().stream().anyMatch(o -> o.name.equalsIgnoreCase(p.name))) {
                continue;
            }
            this.space.place(p);
            this.add(p);
            this.changed();
            return p;
        }
        return null;
    }

    List<Planet> ownedBy(UUID who) {
        return this.planets.values().stream().filter(p -> !p.destroyed && who.equals(p.owner)).toList();
    }

    String ownerName(Planet p) {
        Civ c = p.owner == null ? null : this.civs.get(p.owner);
        return c != null ? c.name() : p.alien() ? "the " + p.aliens.title : "nobody";
    }

    /** Their name in what others are told about something they did: never that of someone who's vanished. */
    String actor(Civ c) {
        return this.actor(c.id, c.realName);
    }

    /** The same for someone this galaxy may not know (any more). */
    String actor(UUID who, String otherwise) {
        ServerPlayer p = this.server.getPlayerList().getPlayer(who);
        Civ c = this.civ(who);
        return p != null && dev.stone.solsmod.sub.Vanish.is(p) ? "Someone" : c == null ? otherwise : c.name();
    }

    /** The same for whoever gets there or looks at it. */
    String whose(Planet p) {
        return p.owner != null ? this.ownerName(p) + "'s planet" : p.alien() ? "home of the " + p.aliens.title : "nobody's planet";
    }

    /** Is this someone's new home that can't be attacked yet, or is it being reset for them? */
    boolean shielded(Planet p) {
        Civ c = p.owner == null ? null : this.civs.get(p.owner);
        return c != null && (this.kept(c) == p || c.home == p.id && (c.shield > 0 || this.forever(c) && this.invasionOf(p) == null)); // (an attack that was already going on isn't cut off)
    }

    /** Is this player's shield always on? Then time, attacking others and they themselves don't take it down, and their Shield Generators can't be shot down. */
    boolean forever(Civ c) {
        return c.forever || this.shieldRank(c) != null;
    }

    /** The rank that keeps this player's shield on, or null. */
    String shieldRank(Civ c) {
        if (this.shieldRanks.isEmpty()) {
            return null;
        }
        var who = new net.minecraft.server.players.NameAndId(c.id, c.realName);
        return this.shieldRanks.stream().filter(r -> Ranks.hasRank(who, r)).findFirst().orElse(null);
    }

    /** A new rank with the name of a deleted one doesn't get its shields, also after a crash. */
    public static void rankDeleted(String rank) {
        for (Galaxy g : ALL.values()) {
            if (g.shieldRanks.remove(rank)) {
                g.changed();
                g.save(true);
            }
        }
    }

    /** What to tell whoever is kept off a shielded planet. */
    String shieldedText(Planet p) {
        Civ c = this.civs.get(p.owner);
        return p.name + (c.home == p.id && this.forever(c) ? " is always shielded: only " + c.name() + "'s visitors can land" : " is shielded: " + c.name() + " is new here");
    }

    /** The planet's owner, their friends, and ops in creative can be and build there whatever the shield and turrets think. */
    boolean welcome(Planet p, ServerPlayer who) {
        return this.lives(p, who.getUUID()) || who.isCreative() || who.isSpectator();
    }

    /** Is this the planet's owner or one of their friends (or has it no owner)? */
    boolean lives(Planet p, UUID who) {
        Civ owner = p.owner == null ? null : this.civs.get(p.owner);
        return owner == null || owner.id.equals(who) || owner.friends.contains(who);
    }

    /** Can this player be there: also when the owner lets everyone in, and moderators, to look after things. Building there is another matter (`welcome`). */
    boolean mayVisit(Planet p, ServerPlayer who) {
        if (this.welcome(p, who)) {
            return true;
        }
        Invasion attack = this.invasionOf(p);
        if (moderates(who)) {
            return attack == null || !attack.attacker.equals(who.getUUID()); // a moderator who's playing gets no free pass through the turrets
        }
        return attack == null && this.civs.get(p.owner).open;
    }

    /** Do this planet's turrets shoot at this player? Also at a guest or moderator who started to break things here. */
    boolean turretsShoot(Planet p, ServerPlayer who) {
        return p.owner != null && !this.welcome(p, who) && (!this.mayVisit(p, who) && !this.empires.linked(p.owner, who.getUUID()) || this.hostile.getOrDefault(who.getUUID(), 0) > this.server.getTickCount());
    }

    /** Ops, and players whose rank lets them moderate galaxies. */
    static boolean moderates(ServerPlayer p) {
        return Ranks.has(p, Ranks.Perm.GALAXY_MOD);
    }

    /** The ship with this id waits for its pilot to come back, so any copy of it in the world is an old one. */
    boolean shipStored(String ship) {
        return !ship.isEmpty() && this.civs.values().stream().anyMatch(c -> c.flying != null && ship.equals(c.flying.getStringOr("ship", "")));
    }

    /** Someone who attacks can be attacked: their own planet's shield goes down when they hurt what isn't theirs. */
    void attacked(ServerPlayer by, Vec3 where) {
        Planet there = this.planetAt(where);
        Civ c = this.civs.get(by.getUUID());
        if (c == null || by.isCreative() || there == null || there.owner == null || this.welcome(there, by)) {
            return;
        }
        this.hostile.put(by.getUUID(), this.server.getTickCount() + ANGRY);
        if (c.shield <= 0 || this.forever(c)) {
            return;
        }
        c.shield = 0;
        this.changed();
        say(by, "You attacked " + this.ownerName(there) + "'s planet, so your own planet's shield is down now", ChatFormatting.YELLOW);
    }

    /**
     * How long new players are shielded. Who still has a shield gets the new time too, minus what they already played;
     * a shield that's gone stays gone, and one an op set for someone stays as it is. Says how many are still shielded.
     */
    String protect(int minutes) {
        this.protection = minutes;
        int full = minutes * 1200;
        int kept = 0;
        int ended = 0;
        for (Civ c : this.civs.values()) {
            if (c.shield <= 0 || c.shieldFull <= 0) {
                continue;
            }
            int left = Math.max(0, full - (c.shieldFull - c.shield));
            boolean same = left == c.shield;
            c.shield = left;
            c.shieldFull = full;
            boolean forever = this.forever(c); // this time only counts once that ends
            if (left > 0 || forever) {
                kept++;
            } else {
                ended++;
            }
            if (!same && !forever) {
                this.tellShield(c);
            }
        }
        this.changed();
        return kept + ended == 0 ? "" : " Of the players who were still shielded, " + kept + " still " + (kept == 1 ? "is" : "are") + " and " + ended + (ended == 1 ? " isn't" : " aren't") + " any more.";
    }

    /** An op gives someone this many minutes of shield, whatever they had; 0 takes it away. */
    void setShield(Civ c, int minutes) {
        c.shield = minutes * 1200;
        c.shieldFull = 0;
        c.forever = false;
        c.toldForever = false;
        this.changed();
        this.tellShield(c);
    }

    /** An op gives someone a shield that's always on, until an op turns it off or gives them a number of minutes. */
    void setForever(Civ c) {
        c.forever = true;
        this.changed();
        this.tellForever(c);
    }

    /** Tells a player who's online when their shield is always on from now, or not any more. */
    void tellForever(Civ c) {
        boolean forever = this.forever(c);
        ServerPlayer p = c.toldForever == forever ? null : this.server.getPlayerList().getPlayer(c.id);
        if (p == null) {
            return;
        }
        c.toldForever = forever;
        this.changed();
        String mine = "Your planet's shield in " + this.name;
        say(p, forever ? mine + " is always on now: only your visitors can land on your home, nobody can invade it, and attacking others doesn't turn it off. Nobody can shoot down your Shield Generators either"
            : c.shield > 0 ? mine + " isn't always on any more: it lasts " + minutes(c.shield) + " of playing from now"
            : mine + " isn't always on any more, so it's gone: anyone with a ship can land on it or invade it now", forever ? ChatFormatting.AQUA : ChatFormatting.RED);
    }

    private void tellShield(Civ c) {
        ServerPlayer p = this.server.getPlayerList().getPlayer(c.id);
        if (p != null) {
            say(p, c.shield > 0 ? "An op changed your planet's shield in " + this.name + ": it lasts " + minutes(c.shield) + " of playing from now"
                : "An op turned off your planet's shield in " + this.name + ": anyone with a ship can land on it or invade it now", c.shield > 0 ? ChatFormatting.AQUA : ChatFormatting.RED);
        }
    }

    /** Someone else's new planet, in the square of space around which this player can't touch any block. */
    boolean keepsOut(ServerPlayer p, BlockPos pos) {
        Planet planet = this.cellPlanet(pos.getX(), pos.getZ());
        return planet != null && !planet.destroyed && this.shielded(planet) && !this.welcome(planet, p);
    }

    /** The same for any player in any world: false where there's no galaxy. */
    public static boolean shieldBlocks(Player player, Level level, BlockPos pos) {
        Galaxy g = of(level);
        return g != null && player instanceof ServerPlayer p && g.keepsOut(p, pos) || Orbital.keepsOut(player, level, pos);
    }

    Invasion invasionOf(Planet p) {
        return this.invasions.stream().filter(i -> i.planet == p).findFirst().orElse(null);
    }

    // ------------------------------------------------------------------ people

    Civ civ(UUID id) {
        return this.civs.get(id);
    }

    Collection<Civ> civs() {
        return this.civs.values();
    }

    /** Their civilization; a new one with a new planet and a few things to start with when they have none. */
    Civ civ(ServerPlayer p) {
        String name = p.getGameProfile().name();
        Civ c = this.civs.get(p.getUUID());
        if (c == null) {
            c = new Civ(p.getUUID(), name);
            this.civs.put(c.id, c);
        }
        if (!c.realName.equals(name)) {
            c.realName = name;
            this.changed();
        }
        return c;
    }

    /** Everyone in it, on the planets and out in space. */
    List<ServerPlayer> players() {
        List<ServerPlayer> all = new ArrayList<>();
        for (ServerLevel level : new ServerLevel[]{this.level(), this.space.level()}) {
            if (level != null) {
                all.addAll(level.players());
            }
        }
        return all;
    }

    /** Those of them who are on this planet or in its sky. */
    List<ServerPlayer> playersOn(Planet planet) {
        return this.level().players().stream().filter(p -> planet.contains(p.position())).toList();
    }

    ServerPlayer online(UUID id) {
        ServerPlayer p = id == null ? null : this.server.getPlayerList().getPlayer(id);
        return p != null && around(p.level()) == this ? p : null;
    }

    /** The planet that's kept for someone who gave up, to start over on, or null. */
    private Planet kept(Civ c) {
        Planet p = c.startOver ? this.planets.get(c.again) : null;
        return p == null || p.destroyed || !c.id.equals(p.owner) ? null : p;
    }

    /** The planet around here that nobody can be on for now: it's being reset, or it's ready for an owner who isn't back yet. Or null. */
    private Planet closedAt(Vec3 at) {
        Planet p = this.cellPlanet(at.x, at.z);
        return p != null && p.around(at) && this.closed(p) ? p : null;
    }

    /** Nobody can be on this planet for now: it's being reset, or it's ready for an owner who isn't back yet. */
    boolean closed(Planet p) {
        Civ c = p.owner == null ? null : this.civs.get(p.owner);
        return p.resetting() || c != null && this.kept(c) == p;
    }

    /** This ship went to another world, for the so manieth time. Saved at once, so an older copy of it is known. */
    void travelled(String ship, int trips) {
        this.trips.put(ship, trips);
        this.changed();
        this.save(true);
    }

    /** The ship that was loaded says this: right when a crash lost what this galaxy knew about it. */
    void knows(String ship, int trips) {
        if (this.trips.getOrDefault(ship, 0) < trips) {
            this.trips.put(ship, trips);
            this.changed();
        }
    }

    /** Is there a newer copy of this ship than one with this many trips? */
    boolean outdated(String ship, int trips) {
        return this.trips.getOrDefault(ship, 0) > trips;
    }

    /** Gives them a new planet (or their own again, after giving up) and puts them on it with the starter kit. */
    private Planet settle(ServerPlayer p, Civ c) {
        Planet kept = this.kept(c);
        Planet planet = kept != null ? kept : this.create();
        planet.owner = c.id;
        c.home = planet.id;
        c.shield = this.protection * 1200;
        c.shieldFull = c.shield;
        c.course = -1;
        c.flying = null;
        c.startOver = false;
        c.again = -1;
        c.wiped = false;
        this.changed();
        this.save(true); // before the player's things are: after a crash they'd otherwise get a second planet
        this.toHome(p, c);
        for (ItemStack s : List.of(guide(), new ItemStack(Items.BREAD, 16), new ItemStack(Items.TORCH, 16), new ItemStack(Items.WHEAT_SEEDS, 6),
            new ItemStack(Items.WOODEN_PICKAXE), new ItemStack(Items.WOODEN_AXE))) {
            Gear.give(p, s.copy());
        }
        SubServers.savePlayer(p); // right away too: a crash would lose these things, or bring back what they had before starting over
        title(p, "Planet " + planet.name, "It's yours, but it won't last forever", ChatFormatting.GREEN);
        say(p, "This is " + planet.name + ", your own planet. The house next to you is yours too: there's a bed, a furnace and a chest with things to start with.", ChatFormatting.GREEN);
        List<Land> lands = planet.lands();
        if (!lands.isEmpty()) {
            say(p, "Have a look around: there's " + lands.stream().skip(1).limit(lands.size() - 2).map(l -> l.title).collect(java.util.stream.Collectors.joining(", ")) + " and " + lands.getLast().title + " around you.", ChatFormatting.GREEN);
        }
        say(p, "Its ore is all there is: once it runs out, take someone else's planet.", ChatFormatting.GREEN);
        say(p, "Type /galaxy (or right-click the Galaxy Guide) to advance your civilization, build machines and ships, and see every planet.", ChatFormatting.YELLOW);
        if (this.forever(c)) {
            say(p, "Your shield is always on: only your visitors can land here.", ChatFormatting.GRAY);
            c.toldForever = true;
        } else if (this.protection > 0) {
            say(p, "A shield keeps everyone else away for your first " + minutes(c.shield) + " of playing here.", ChatFormatting.GRAY);
        }
        return planet;
    }

    static String minutes(int ticks) {
        int m = (ticks + 1199) / 1200;
        return m >= 120 && m % 60 == 0 ? m / 60 + " hours" : m == 1 ? "1 minute" : m + " minutes";
    }

    static ItemStack guide() {
        ItemStack s = new ItemStack(Items.COMPASS);
        CompoundTag data = new CompoundTag();
        data.putBoolean("solsmod_galaxy_guide", true);
        s.set(net.minecraft.core.component.DataComponents.CUSTOM_DATA, net.minecraft.world.item.component.CustomData.of(data));
        s.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME, Gear.line("Galaxy Guide", ChatFormatting.GOLD));
        s.set(net.minecraft.core.component.DataComponents.LORE, new net.minecraft.world.item.component.ItemLore(List.of(
            Gear.line("Right-click: your civilization, workshop and map", ChatFormatting.GRAY), Gear.line("(the same as /galaxy)", ChatFormatting.DARK_GRAY))));
        return s;
    }

    static boolean isGuide(ItemStack s) {
        var data = s.isEmpty() ? null : s.get(net.minecraft.core.component.DataComponents.CUSTOM_DATA);
        return data != null && data.copyTag().getBooleanOr("solsmod_galaxy_guide", false);
    }

    /** They lost their last planet or gave up: everything they had is gone, and they begin again. */
    private void startOver(ServerPlayer p, Civ c) {
        boolean gaveUp = this.kept(c) != null;
        if (!gaveUp || !c.wiped) {
            Rig rig = Rig.under(p);
            wipe(p); // (what a friend gave them while they waited is theirs)
            this.leftShip(c, rig);
            if (!gaveUp) {
                c.lives++;
            }
            c.flying = null;
            this.hangar.startOver(c.id);
        }
        c.age = Age.BASIC;
        c.program = false;
        this.space.forget(c.id);
        Planet planet = this.settle(p, c);
        p.inventoryMenu.sendAllDataToRemote();
        if (!c.kits.isEmpty()) {
            say(p, "The kits you bought are still yours: /galaxy kits. Each unlocks again in its age", ChatFormatting.GREEN);
        }
        title(p, "Start over", gaveUp ? planet.name + " is like new again" : "Your planet is gone. Rebuild on a new one", gaveUp ? ChatFormatting.GREEN : ChatFormatting.RED);
    }

    /** They were in this ship (or in none) and start over: it's gone, unless someone else is still in it. */
    private void leftShip(Civ c, Rig rig) {
        if (rig != null && rig.players().isEmpty() && c.id.equals(rig.owner())) {
            rig.remove();
        } else if (rig != null) {
            rig.nextPilot(); // someone still in it takes over
        }
    }

    /** Takes everything they have on them, in their ender chest and in experience, and heals them. */
    private static void wipe(ServerPlayer p) {
        p.closeContainer();
        p.stopRiding();
        p.getInventory().clearContent();
        for (EquipmentSlot slot : EquipmentSlot.values()) {
            p.setItemSlot(slot, ItemStack.EMPTY);
        }
        p.getEnderChestInventory().clearContent();
        p.setExperienceLevels(0);
        p.setExperiencePoints(0);
        p.removeAllEffects();
        p.setHealth(p.getMaxHealth());
        p.getFoodData().setFoodLevel(20);
        p.setRespawnPosition(null, false);
        p.inventoryMenu.sendAllDataToRemote();
    }

    /** Where they live: their home planet, or null when they don't have one (yet). */
    Planet home(Civ c) {
        Planet p = this.planets.get(c.home);
        return p == null || p.destroyed || !c.id.equals(p.owner) ? null : p;
    }

    void toHome(ServerPlayer p, Civ c) {
        Planet home = this.home(c);
        if (home != null) {
            p.stopRiding();
            SubServers.teleportTo(p, this.level(), this.standOn(home), p.getYRot(), 0.0F);
        }
    }

    /** A moderator goes to look at someone's planet. */
    void inspect(ServerPlayer op, Planet shown) {
        Planet planet = this.planet(shown.id); // it may have been reset since they opened the menu
        if (!moderates(op) || planet.destroyed) {
            say(op, planet.destroyed ? planet.name + " is gone" : "Only ops and galaxy moderators can do that", ChatFormatting.RED);
            return;
        }
        if (planet.resetting()) {
            say(op, planet.name + " is being reset. Try again in a minute", ChatFormatting.RED);
            return;
        }
        if (Rig.under(op) != null) {
            say(op, "Get out of your ship first", ChatFormatting.RED);
            return;
        }
        SubServers.teleportTo(op, this.level(), this.standOn(planet), op.getYRot(), 0.0F);
        say(op, "You're on " + planet.name + " (" + this.whose(planet) + "). /galaxy mod takes you to the next one", ChatFormatting.LIGHT_PURPLE);
    }

    /** This close to where someone should be, up or down, is near enough. */
    static final int NEAR = 16;

    /**
     * Where someone comes to stand here: on top of everything. When that's high over `around` because someone built a tower or a
     * big roof there, on the planet's own ground under it: it mustn't keep anyone away.
     */
    BlockPos ground(int x, int z, double around) {
        ServerLevel level = this.level();
        BlockPos top = new BlockPos(x, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z), z);
        Planet planet = top.getY() < around + NEAR ? null : this.cellPlanet(x, z);
        int own = planet == null ? Integer.MIN_VALUE : planet.shape().top(x - planet.x(), z - planet.z());
        if (own == Integer.MIN_VALUE || Math.abs(own + 1 - around) >= NEAR) {
            return top; // (or `around` is deep in a cave: nobody comes to one that may have no way out)
        }
        for (int off = 0; off < NEAR; off++) {
            for (BlockPos feet : List.of(top.atY(own + 1 + off), top.atY(own + 1 - off))) {
                if (Math.abs(feet.getY() - around) < NEAR && safe(level, feet)) {
                    return feet;
                }
            }
        }
        return top;
    }

    /** A safe place to stand near the middle of the planet's top, whatever was built or dug there since. */
    Vec3 standOn(Planet planet) {
        ServerLevel level = this.level();
        BlockPos middle = planet.spawn();
        for (int r = 0; r <= 12; r++) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != r) {
                        continue;
                    }
                    int x = middle.getX() + dx;
                    int z = middle.getZ() + dz;
                    level.getChunk(x >> 4, z >> 4);
                    BlockPos feet = this.ground(x, z, middle.getY());
                    if (safe(level, feet)) {
                        return Vec3.atBottomCenterOf(feet);
                    }
                }
            }
        }
        // the whole middle is water, lava or a pit: something to stand on
        BlockPos ground = middle.below();
        level.setBlockAndUpdate(ground, Blocks.COBBLESTONE.defaultBlockState());
        level.setBlockAndUpdate(middle, Blocks.AIR.defaultBlockState());
        level.setBlockAndUpdate(middle.above(), Blocks.AIR.defaultBlockState());
        return Vec3.atBottomCenterOf(middle);
    }

    private static boolean safe(ServerLevel level, BlockPos feet) {
        BlockState g = level.getBlockState(feet.below());
        if (feet.getY() <= level.getMinY() + 1 || !g.getFluidState().isEmpty() || !g.isFaceSturdy(level, feet.below(), net.minecraft.core.Direction.UP)
            || g.is(Blocks.MAGMA_BLOCK) || g.is(Blocks.CACTUS)) {
            return false;
        }
        return level.getBlockState(feet).getCollisionShape(level, feet).isEmpty() && level.getBlockState(feet).getFluidState().isEmpty()
            && level.getBlockState(feet.above()).getCollisionShape(level, feet.above()).isEmpty() && level.getBlockState(feet.above()).getFluidState().isEmpty()
            && !level.getBlockState(feet).is(Blocks.FIRE) && !level.getBlockState(feet).is(Blocks.SWEET_BERRY_BUSH);
    }

    // ------------------------------------------------------------------ coming, going and respawning

    /** About to leave this world for another one, or the server: whoever flies a ship takes it along. */
    public static void leaving(ServerPlayer p) {
        Galaxy g = around(p.level());
        Civ c = g == null ? null : g.civs.get(p.getUUID());
        if (c == null) {
            return;
        }
        g.vessels.leaving(p);
        g.nuclear.left(p.getUUID());
        Rig rig = Rig.under(p);
        if (rig != null && rig.pilot() == p && rig.players().size() == 1) {
            c.flying = rig.stored();
            g.trips.put(rig.ship(), rig.trips());
            g.space.remember(p, c.flying);
            p.stopRiding();
            rig.remove();
            g.changed();
            g.save(true);
        } else if (rig != null) {
            boolean flew = rig.pilot() == p;
            p.stopRiding();
            if (flew) {
                rig.nextPilot(); // someone still in it takes over, so it doesn't drift away with them
            }
        }
    }

    /** Just came in from another world (or logged in here): back into the ship they left in, or home if they'd be floating in space. */
    public static void arrived(ServerPlayer p) {
        Galaxy g = around(p.level());
        Civ c = g == null ? null : g.civs.get(p.getUUID());
        if (c == null || c.startOver || g.home(c) == null || p.isDeadOrDying()) {
            return; // new here: the next tick gives them a planet
        }
        if (c.flying != null) {
            CompoundTag was = c.flying;
            RigType type = RigType.byId(was.getStringOr("type", ""));
            if (type != null) {
                g.space.backTo(p, was);
                Rig rig = Rig.place(p.level(), type, p.position().add(0, 0.2, 0), p.getYRot(), p.getUUID(), was);
                rig.hold();
                rig.outOfTheRock();
                p.startRiding(rig.root, true, false);
                // First their own file, which has the ship they sit in, then ours without it. A crash in between leaves both,
                // and then Rig.adopt throws the one in the world away, so there's never none and never two.
                SubServers.savePlayer(p);
                c.flying = null;
                g.changed();
                g.save(true);
                return;
            }
            c.flying = null;
            g.changed();
        }
        if (Rig.waits(p)) {
            GalaxyEvents.arrivesLater(p); // the ship they were saved in is still being loaded
            return;
        }
        Rig in = Rig.under(p);
        if (in != null) {
            in.outOfTheRock(); // they were saved in it (the server crashed), and go on where they were
            return;
        }
        Vec3 at = p.position();
        boolean stuck = p.level().getBlockState(BlockPos.containing(p.getEyePosition())).isSuffocating(p.level(), BlockPos.containing(p.getEyePosition())); // the planet grew there meanwhile
        if ((g.on(p) == null && !onStation(p) && !g.vessels.staysIn(p, c) && !(p.level() == g.space.level() && g.space.orbital(at) != null) || stuck) && !p.isCreative() && !p.isSpectator()) {
            g.toHome(p, c);
        }
    }

    static boolean onStation(ServerPlayer p) {
        Vec3 at = p.position();
        return of(p.level()) != null && Math.hypot(at.x, at.z) < 16 && at.y > GalaxyGenerator.STATION_Y - 1 && at.y < GalaxyGenerator.STATION_Y + 40;
    }

    /** Someone who's new here and didn't get their planet yet, or has to start over, waits on the station for a moment. */
    public static Vec3 station() {
        return new Vec3(0.5, GalaxyGenerator.STATION_Y + 1, 0.5);
    }

    /** Where someone who died here comes back: their own bed on a planet of theirs, else their home. */
    public static Vec3 respawn(ServerPlayer p, net.minecraft.world.level.portal.TeleportTransition bed) {
        Galaxy g = around(p.level());
        Civ c = g == null ? null : g.civs.get(p.getUUID());
        Planet home = c == null || c.startOver ? null : g.home(c);
        if (home == null) {
            return station();
        }
        if (bed != null && bed.newLevel() == g.level()) {
            Planet there = g.planetAt(bed.position());
            if (there != null && c.id.equals(there.owner)) {
                return null; // vanilla's choice is right
            }
        }
        if (bed != null && bed.newLevel() == g.space.level() && g.space.orbital(bed.position()) != null && Orbital.mayBuild(g, p, BlockPos.containing(bed.position()))) {
            return null; // on their own station, or a friend's
        }
        return g.standOn(home);
    }

    /** Why someone here can't use a command that would skip the flying, or null if they can. */
    public static String noTeleport(ServerPlayer p) {
        return is(p.level()) ? "You can't teleport in a galaxy: build a spaceship to get around (/galaxy)" : null;
    }

    /** Is this player on the planet they live on, in a galaxy? */
    public static boolean onHomePlanet(ServerPlayer p) {
        Galaxy g = of(p.level());
        Civ c = g == null ? null : g.civs.get(p.getUUID());
        Planet home = c == null ? null : g.home(c);
        return home != null && g.on(p) == home;
    }

    /** To the middle of their home planet, unless they sit in a ship. */
    public static void goHome(ServerPlayer p) {
        Galaxy g = around(p.level());
        Civ c = g == null ? null : g.civs.get(p.getUUID());
        if (c != null && Rig.under(p) == null) {
            g.toHome(p, c);
        }
    }

    // ------------------------------------------------------------------ losing a planet

    /** The planet's owner loses it. With another planet they live on there; without one they start over. */
    private void lost(Planet planet, String how) {
        Civ c = planet.owner == null ? null : this.civs.get(planet.owner);
        planet.owner = null;
        this.changed();
        if (c == null) {
            return;
        }
        ServerPlayer p = this.server.getPlayerList().getPlayer(c.id);
        if (c.home != planet.id) {
            if (p != null) {
                say(p, planet.name + " " + how, ChatFormatting.RED);
            }
            return;
        }
        List<Planet> left = this.ownedBy(c.id);
        if (left.isEmpty()) {
            c.home = -1;
            c.startOver = true;
            c.flying = null;
            this.empires.fall(c);
            if (p != null) {
                say(p, "Your home " + planet.name + " " + how + ". You have no planet left: you start over on a new one.", ChatFormatting.RED);
            }
        } else {
            Planet next = left.get(left.size() - 1);
            c.home = next.id;
            c.shield = 0;
            if (p != null) {
                say(p, "Your home " + planet.name + " " + how + ". Your empire lives on: your new home is " + next.name + ".", ChatFormatting.RED);
                if (around(p.level()) == this) {
                    title(p, "Home lost", "You live on " + next.name + " now", ChatFormatting.RED);
                }
            }
        }
    }

    void conquered(Planet planet, UUID winner, String winnerName) {
        String loser = this.ownerName(planet);
        this.lost(planet, "was conquered by " + winnerName);
        planet.owner = winner;
        this.aliens.changedHands(planet);
        this.nuclear.changedHands(planet.id);
        Civ w = this.civs.get(winner);
        if (w != null && this.home(w) == null) {
            // their last planet fell while their troops were still fighting for this one: they live on here
            w.home = planet.id;
            w.startOver = false;
        }
        this.changed();
        this.save(true);
        this.announce(winnerName + " conquered " + planet.name + " from " + loser + "!", ChatFormatting.GOLD);
        ServerPlayer p = this.online(winner);
        if (p != null) {
            title(p, planet.name + " is yours", "Your empire has " + this.ownedBy(winner).size() + " planets", ChatFormatting.GREEN);
            p.level().playSound(null, p.blockPosition(), SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, SoundSource.PLAYERS, 1.0F, 1.0F);
        }
    }

    /** Blows the planet up with everyone and everything on it. */
    void destroy(Planet planet, UUID by, String byName) {
        this.destroy(planet, by, byName, -1);
    }

    /** `ship` is the Planet Cracker that did it, whose hold gets what's left of worth, or -1. */
    void destroy(Planet planet, UUID by, String byName, int ship) {
        ServerLevel level = this.level();
        List<ServerPlayer> there = this.playersOn(planet).stream().filter(p -> !p.isCreative() && !p.isSpectator() && p.isAlive()).toList();
        String loser = this.ownerName(planet);
        this.lost(planet, "was destroyed by " + byName);
        planet.destroyed = true;
        planet.blown = 0;
        planet.blownSaved = 0;
        planet.counted = 0;
        Haul haul = null;
        if (by != null) { // (nobody collects anything when no one did it)
            haul = this.newHaul(by, ship, planet.id, planet.name);
        }
        this.aliens.changedHands(planet);
        this.nuclear.forget(planet.id);
        this.announce(byName + " destroyed " + planet.name + ", the planet of " + loser + "!", ChatFormatting.DARK_RED);
        for (Rig rig : Rig.all()) {
            if (rig.root.level() == level && rig.position().distanceTo(planet.center()) <= planet.skyRadius()) {
                if (haul != null && rig.invasion == null && rig.missile == null) {
                    haul.addRig(rig.state().getStringOr("ship", ""), Salvage.packed(rig.type, rig.state()), level.registryAccess());
                }
                rig.blowUp();
            }
        }
        for (ServerPlayer p : there) {
            p.stopRiding();
            p.kill(level);
            if (haul != null) {
                Salvage.dropped(level, p, haul);
            }
        }
        this.changed();
        this.save(true);
        // Their own files too: in an older one they still have what's in the boxes now, and the ship they sat in.
        there.forEach(SubServers::savePlayer);
        Vec3 c = planet.center();
        for (ServerPlayer p : level.players()) {
            level.sendParticles(p, net.minecraft.core.particles.ParticleTypes.EXPLOSION_EMITTER, true, true, c.x, c.y, c.z, 60, 18, 14, 18, 0);
        }
        this.space.boom(this.space.at(planet), this.space.radius(planet));
    }

    // ------------------------------------------------------------------ giving up

    /** Why they can't give up right now, or null if they can. */
    String cantGiveUp(ServerPlayer p, Civ c) {
        Planet home = this.home(c);
        Invasion own = this.invasions.stream().filter(i -> i.attacker.equals(c.id)).findFirst().orElse(null);
        return p.isDeadOrDying() ? "Respawn first" : home == null ? "Your planet is still being made, try again in a moment"
            : this.invasionOf(home) != null ? home.name + " is under attack: that comes first"
            : own != null ? "You're attacking " + own.planet.name + ": that comes first"
            : this.level().noSave ? "The world is being backed up. Try again in a minute" : null;
    }

    /** Everything they have on them goes, and their home planet is made like new again for them. Their other planets stay theirs. */
    boolean giveUp(ServerPlayer p, Civ c) {
        Planet home = this.home(c);
        String no = this.cantGiveUp(p, c);
        if (no != null) {
            say(p, no, ChatFormatting.RED);
            return false;
        }
        Rig rig = Rig.under(p);
        p.stopRiding();
        this.leftShip(c, rig);
        c.lives++;
        this.hangar.startOver(c.id);
        this.aliens.changedHands(home);
        this.empires.fall(c);
        this.nuclear.forget(home.id);
        this.add(home.again());
        c.home = -1;
        c.shield = 0;
        c.course = -1;
        c.flying = null;
        c.startOver = true;
        c.again = home.id;
        c.wiped = true;
        this.changed();
        this.save(true); // before their things: after a crash in between they still start over, and lose them then
        wipe(p);
        SubServers.teleportTo(p, this.level(), station(), p.getYRot(), 0.0F);
        SubServers.savePlayer(p);
        this.announce(this.actor(c) + " gave up and starts over on " + home.name, ChatFormatting.YELLOW);
        say(p, home.name + " is being made new again. Wait here on the station: it usually takes less than a minute.", ChatFormatting.GREEN);
        return true;
    }

    /** Someone who gave up waits on the station until their planet is ready. False once it is. */
    private boolean waits(ServerPlayer p, Civ c, int now) {
        Planet planet = this.kept(c);
        if (planet == null || !planet.resetting()) {
            return false;
        }
        if (!onStation(p)) {
            p.stopRiding();
            SubServers.teleportTo(p, this.level(), station(), p.getYRot(), 0.0F);
        }
        if (now % 10 == 0) {
            boolean paused = planet.reset >= RESET_CHUNKS && this.level().noSave;
            p.sendOverlayMessage(Component.literal(paused ? planet.name + " is ready as soon as the world's backup is done" : "Resetting " + planet.name + ": " + Math.min(99, planet.reset * 100 / RESET_CHUNKS) + "%").withStyle(ChatFormatting.GREEN));
        }
        return true;
    }

    /** How many chunks around its middle a planet that's reset is made again: as far as the biggest one's sky reaches, whatever size it had. */
    static final int RESET_AROUND = (Planet.RADII[Planet.RADII.length - 1] + Planet.SKY + 15) / 16;
    private static final int RESET_WIDE = RESET_AROUND * 2 + 1;
    /** Each chunk comes by twice. */
    static final int RESET_CHUNKS = RESET_WIDE * RESET_WIDE * 2;

    /**
     * Makes the chunks of a planet like new again, for a few milliseconds each tick. Each comes by twice: water, sand or
     * a minecart from a chunk that wasn't done yet can still get into one that was.
     */
    private void resetMore(Planet planet) {
        ServerLevel level = this.level();
        int all = RESET_CHUNKS / 2;
        if (--this.keepLoaded <= 0) {
            this.keepLoaded = 100;
            level.getChunkSource().addTicketWithRadius(net.minecraft.server.level.TicketType.PORTAL, new ChunkPos(planet.x() >> 4, planet.z() >> 4), RESET_AROUND); // or its machines and chest minecarts aren't there to take away
        }
        long until = System.nanoTime() + 7_000_000L;
        while (planet.reset < RESET_CHUNKS) {
            int i = planet.reset % all;
            int cx = (planet.x() >> 4) - RESET_AROUND + i % RESET_WIDE;
            int cz = (planet.z() >> 4) - RESET_AROUND + i / RESET_WIDE;
            if (!level.areEntitiesLoaded(ChunkPos.pack(cx, cz))) {
                return;
            }
            LevelChunk chunk = level.getChunk(cx, cz);
            if (planet.column == 0 && !this.clearThings(level, planet, chunk)) {
                return;
            }
            while (planet.column < 256) {
                this.resetColumn(level, chunk, planet, cx * 16 + (planet.column >> 4), cz * 16 + (planet.column & 15));
                planet.column++;
                if (System.nanoTime() > until) {
                    return;
                }
            }
            if (planet.reset < all) {
                // it may have been bigger, with a sky that reached further
                chunk.fillBiomesFromNoise(level.getChunkSource().getGenerator().getBiomeSource(), level.getChunkSource().randomState().sampler());
                level.getChunkSource().chunkMap.resendBiomesForChunks(List.of(chunk));
                chunk.markUnsaved();
            } else {
                GalaxyGenerator.mobs(level, planet, chunk.getPos());
            }
            this.makeRoom(level, chunk);
            planet.column = 0;
            planet.reset++;
            this.changed();
        }
        if (level.noSave) {
            return; // a backup is running: done once this can be saved
        }
        this.landShips(level, planet);
        // on the disk before they're back on it: after a crash it would be reset again, with what they built since
        level.save(null, true, false);
        planet.reset = Integer.MAX_VALUE;
        planet.resetSaved = Integer.MAX_VALUE;
        this.keepLoaded = 0;
        this.changed();
        this.save(true);
    }

    /** Other people's ships that were parked there stood still meanwhile: onto the new ground, or to its rim when there's none under them any more. */
    private void landShips(ServerLevel level, Planet planet) {
        for (Rig rig : Rig.all()) {
            if (rig.root.level() != level || this.cellPlanet(rig.position().x, rig.position().z) != planet || !planet.around(rig.position())) {
                continue;
            }
            Vec3 at = rig.position();
            double x = at.x - planet.x();
            double z = at.z - planet.z();
            double out = Math.hypot(x, z);
            double rim = planet.radius - 8;
            if (out > rim) {
                at = new Vec3(planet.x() + x * rim / out, at.y, planet.z() + z * rim / out);
            }
            rig.velocity = Vec3.ZERO;
            rig.moveTo(onTop(level, at));
        }
    }

    /** Takes away the machines, animals and everything else in this chunk that isn't a block. Ships of other people stay. False when some of it is still loading. */
    private boolean clearThings(ServerLevel level, Planet planet, LevelChunk chunk) {
        net.minecraft.world.phys.AABB all = box(level, chunk);
        List<Entity> there = level.getEntities((Entity) null, all, e -> !(e instanceof Player) && Rig.of(e) == null && !e.entityTags().contains(Rig.TEMP));
        if (there.stream().anyMatch(e -> e.entityTags().contains(Rig.TAG))) {
            return false; // a ship or machine that was loaded just now
        }
        for (Rig rig : Rig.all()) {
            if (rig.root.level() == level && all.contains(rig.position()) && (!rig.type.vehicle() || java.util.Objects.equals(planet.owner, rig.owner()))) {
                rig.remove();
            }
        }
        there.forEach(Entity::discard);
        return true;
    }

    private void resetColumn(ServerLevel level, LevelChunk chunk, Planet planet, int x, int z) {
        int rx = x - planet.x();
        int rz = z - planet.z();
        boolean land = Math.hypot(rx, rz) <= planet.radius + 4;
        BlockState air = Blocks.AIR.defaultBlockState();
        for (int y = level.getMinY(); y <= level.getMaxY(); y++) {
            boolean ground = land && y >= GalaxyGenerator.LOW && y <= GalaxyGenerator.HIGH;
            if (!ground && chunk.getSection(chunk.getSectionIndex(y)).hasOnlyAir()) {
                continue;
            }
            BlockState now = ground ? planet.shape().at(rx, y, rz) : null;
            now = now == null ? air : now;
            BlockPos pos = new BlockPos(x, y, z);
            BlockState was = chunk.getBlockState(pos);
            if (was == now && !now.hasBlockEntity()) {
                continue;
            }
            if (was.hasBlockEntity()) {
                level.removeBlockEntity(pos); // with what's in it
                level.setBlock(pos, air, QUIET);
            }
            level.setBlock(pos, now, QUIET);
            fill(level, planet, pos, now);
        }
    }

    // ------------------------------------------------------------------ finishing a planet that was growing when growing was taken out (1.93.1)

    /** Adds the new land to the chunks there are already, for a few milliseconds each tick. */
    private void growMore(Planet planet) {
        ServerLevel level = this.level();
        int around = (planet.skyRadius() + 15) / 16;
        int wide = around * 2 + 1;
        if (planet.before == null) {
            planet.before = planet.shape(planet.from);
        }
        long until = System.nanoTime() + 7_000_000L;
        while (planet.grown < wide * wide) {
            int cx = (planet.x() >> 4) - around + planet.grown % wide;
            int cz = (planet.z() >> 4) - around + planet.grown / wide;
            LevelChunk chunk = level.getChunk(cx, cz);
            while (planet.column < 256) {
                this.growColumn(level, chunk, planet, cx * 16 + (planet.column >> 4), cz * 16 + (planet.column & 15));
                planet.column++;
                if (System.nanoTime() > until) {
                    return;
                }
            }
            // its sky reaches further too
            chunk.fillBiomesFromNoise(level.getChunkSource().getGenerator().getBiomeSource(), level.getChunkSource().randomState().sampler());
            chunk.markUnsaved();
            level.getChunkSource().chunkMap.resendBiomesForChunks(List.of(chunk));
            this.makeRoom(level, chunk);
            planet.column = 0;
            planet.grown++;
            this.changed();
        }
        planet.grown = Integer.MAX_VALUE;
        planet.before = null;
        this.changed();
        for (Rig rig : Rig.all()) {
            if (rig.root.level() == level && planet.under(rig.position())) {
                rig.newOre();
            }
        }
        ServerPlayer owner = this.online(planet.owner);
        if (owner != null) {
            title(owner, planet.name + " has grown", "It's " + planet.radius * 2 + " blocks wide now", ChatFormatting.GREEN);
        }
    }

    private void growColumn(ServerLevel level, LevelChunk chunk, Planet planet, int x, int z) {
        int rx = x - planet.x();
        int rz = z - planet.z();
        if (Math.hypot(rx, rz) > planet.radius + 4) {
            return;
        }
        PlanetShape shape = planet.shape();
        boolean first = planet.from == planet.old; // the small planet itself gets more ore too, where there's still rock
        boolean land = planet.before.top(rx, rz) != Integer.MIN_VALUE; // on the land there was already nothing new comes on top
        List<BlockPos> where = new ArrayList<>();
        List<BlockState> what = new ArrayList<>();
        List<BlockPos> built = new ArrayList<>();
        for (int y = GalaxyGenerator.LOW; y <= GalaxyGenerator.HIGH; y++) {
            BlockState now = shape.at(rx, y, rz);
            if (now == null) {
                continue;
            }
            BlockPos pos = new BlockPos(x, y, z);
            BlockState was = chunk.getBlockState(pos);
            if (!planet.before.covers(rx, y, rz)) {
                if (was == now) {
                    return; // this column was done before the last restart, and they may have dug here since
                }
                if (!was.isAir()) {
                    built.add(pos);
                } else if (!land || y < planet.before.top(rx, rz)) {
                    where.add(pos);
                    what.add(now);
                }
            } else if (first && IslandShape.rock(was) && was != now && was == planet.before.at(rx, y, rz)) {
                where.add(pos);
                what.add(now);
            }
        }
        // someone's platform or house next to the planet: the land comes up to its lowest block, never into its rooms
        int upTo = built.isEmpty() ? Integer.MAX_VALUE : built.get(0).getY();
        for (int i = 0; i < where.size(); i++) {
            BlockPos pos = where.get(i);
            if (pos.getY() > upTo) {
                break;
            }
            level.setBlock(pos, what.get(i), QUIET);
            fill(level, planet, pos, what.get(i));
        }
    }

    /** Puts what a new planet has in this block (the starter house's chest) into it. */
    private static void fill(ServerLevel level, Planet planet, BlockPos pos, BlockState state) {
        CompoundTag things = state.hasBlockEntity() ? planet.shape().inside(new BlockPos(pos.getX() - planet.x(), pos.getY() - Planet.CENTER_Y, pos.getZ() - planet.z())) : null;
        if (things == null) {
            return;
        }
        things.putInt("x", pos.getX());
        things.putInt("y", pos.getY());
        things.putInt("z", pos.getZ());
        var full = net.minecraft.world.level.block.entity.BlockEntity.loadStatic(pos, state, things, level.registryAccess());
        if (full != null) {
            level.setBlockEntity(full);
        }
    }

    private static net.minecraft.world.phys.AABB box(ServerLevel level, LevelChunk chunk) {
        return new net.minecraft.world.phys.AABB(chunk.getPos().getMinBlockX(), level.getMinY(), chunk.getPos().getMinBlockZ(),
            chunk.getPos().getMaxBlockX() + 1, level.getMaxY(), chunk.getPos().getMaxBlockZ() + 1);
    }

    /** Whoever and whatever is inside the new ground now goes up onto it. */
    private void makeRoom(ServerLevel level, LevelChunk chunk) {
        net.minecraft.world.phys.AABB all = box(level, chunk);
        for (Rig rig : Rig.all()) {
            if (rig.root.level() == level && all.contains(rig.position())) {
                rig.outOfTheRock();
            }
        }
        for (net.minecraft.world.entity.LivingEntity e : level.getEntitiesOfClass(net.minecraft.world.entity.LivingEntity.class, all)) {
            if (e.isPassenger() || e.isSpectator() || level.noCollision(e, e.getBoundingBox().deflate(0.05))) {
                continue;
            }
            Vec3 to = onTop(level, e.position());
            if (e instanceof ServerPlayer p) {
                SubServers.teleportTo(p, level, to, p.getYRot(), p.getXRot());
            } else {
                e.teleportTo(to.x, to.y, to.z);
            }
        }
    }

    static Vec3 onTop(ServerLevel level, Vec3 at) {
        return new Vec3(at.x, level.getHeight(Heightmap.Types.MOTION_BLOCKING, (int) Math.floor(at.x), (int) Math.floor(at.z)) + 0.1, at.z);
    }

    /** The world is on the disk now, so what grew, blew up or was reset before this is safe. Not while its saving is paused (a backup), unless it was `forced`. */
    void worldSaved(boolean forced) {
        this.hangar.worldSaved(forced);
        if ((this.level().noSave || this.space.level().noSave) && !forced) {
            return;
        }
        this.vessels.worldSaved();
        this.space.worldSaved();
        if (!this.taken.isEmpty() && this.planets.values().stream().allMatch(p -> p.blown >= p.counted)) { // (after a crash: not before all of it was there once)
            this.taken.clear();
            this.changed();
        }
        this.nuclear.worldSaved();
        for (Planet p : this.planets.values()) {
            if (p.grownSaved != p.grown || p.blownSaved != p.blown || p.resetSaved != p.reset) {
                p.grownSaved = p.grown;
                p.blownSaved = p.blown;
                p.resetSaved = p.reset;
                this.changed();
            }
        }
        for (Orbital o : this.space.orbitals()) {
            if (o.worldSaved()) {
                this.changed();
            }
        }
    }

    /** After a crash a Shield Generator can be gone while its planet still thinks it's there: that would protect it for ever. */
    private void checkGenerator(Planet p) {
        if (p.generator == null || !this.level().isPositionEntityTicking(p.generator)) {
            return;
        }
        BlockPos at = p.generator;
        boolean there = Rig.all().stream().anyMatch(r -> r.type == RigType.GENERATOR && r.root.level() == this.level() && r.root.blockPosition().equals(at));
        p.generatorMissing = there ? 0 : p.generatorMissing + 1;
        if (p.generatorMissing >= 3) {
            p.generator = null;
            p.generatorMissing = 0;
            this.changed();
        }
    }

    /** The same for a Citadel: it would keep order for ever. */
    private void checkCitadel(Planet p) {
        if (p.citadel == null || !this.level().isPositionEntityTicking(p.citadel)) {
            return;
        }
        BlockPos at = p.citadel;
        boolean there = Rig.all().stream().anyMatch(r -> r.type == RigType.CITADEL && r.root.level() == this.level() && r.root.blockPosition().equals(at));
        p.citadelMissing = there ? 0 : p.citadelMissing + 1;
        if (p.citadelMissing >= 3) {
            p.citadel = null;
            p.citadelMissing = 0;
            this.changed();
        }
    }

    /** A new, empty one: boxes named after `name`, for this player or in the hold of this ship. */
    Haul newHaul(UUID owner, int ship, int planet, String name) {
        Haul haul = new Haul(this.nextHaul++, owner, ship, planet, name);
        this.hauls.add(haul);
        return haul;
    }

    /** Something was loaded: was it counted already? */
    static void loaded(net.minecraft.world.entity.Entity e, ServerLevel level) {
        Galaxy g = of(level);
        if (g != null && g.taken.contains(e.getUUID())) {
            level.getServer().schedule(new net.minecraft.server.TickTask(0, () -> Salvage.again(e)));
        }
    }

    /** What's collected from this planet, or null when it isn't (any more). */
    Haul haulOf(Planet planet) {
        return this.hauls.stream().filter(h -> h.planet == planet.id).findFirst().orElse(null);
    }

    /** A ship or machine turned up that was on this planet when it was blown up. */
    void wreckedWith(Planet planet, RigType type, CompoundTag state) {
        Haul haul = this.haulOf(planet);
        if (haul != null && haul.addRig(state.getStringOr("ship", ""), Salvage.packed(type, state), this.level().registryAccess())) {
            this.changed();
            this.save(true);
        }
    }

    /** Clears one more chunk of a planet that was destroyed, down to the rubble that stays, after collecting what's of worth in it. */
    private void blowUpMore(Planet planet) {
        // The haul has to be on the disk before a chunk it came from can be, so it's written in the same tick. Writing everything is
        // slow with a full hold, so that's done once for a few chunks. Then it rests: it's as fast as one chunk every 2 ticks.
        long until = System.nanoTime() + BLOW_FOR;
        int at = planet.blown;
        while (this.blowUpOne(planet) && planet.blown - at < BLOW_AT_ONCE && System.nanoTime() < until) {
        }
        int did = planet.blown == Integer.MAX_VALUE ? 0 : planet.blown - at;
        this.blowAgain = this.server.getTickCount() + Math.max(2, did * 2);
        if (did > 0 && this.haulOf(planet) != null) {
            this.save(true); // after a crash they're blown up again, but never counted again
        }
    }

    /** At most so many chunks of a destroyed planet, and nanoseconds, before it's saved. */
    private static final int BLOW_AT_ONCE = 8;
    private static final long BLOW_FOR = 20_000_000L;
    /** The server's tick from which it goes on. */
    int blowAgain;

    /** One chunk. False when it has to wait for it, or there's none left. */
    private boolean blowUpOne(Planet planet) {
        ServerLevel level = this.level();
        int around = planet.blownAround();
        int wide = around * 2 + 1;
        Haul haul = this.haulOf(planet);
        if (planet.blown >= wide * wide) {
            planet.blown = Integer.MAX_VALUE;
            planet.counted = Integer.MAX_VALUE;
            this.changed();
            if (haul != null) {
                haul.done = true;
                this.save(true);
                this.collected(planet, haul);
            }
            return false;
        }
        int cx = (planet.x() >> 4) - around + planet.blown % wide;
        int cz = (planet.z() >> 4) - around + planet.blown / wide;
        if (haul != null && planet.blown >= planet.counted || planet.blown < planet.counted && !this.taken.isEmpty()) {
            if (!level.areEntitiesLoaded(ChunkPos.pack(cx, cz))) {
                // its machines, chest minecarts and what lies around: they load a moment later than the blocks
                for (int ahead = 0; ahead < BLOW_AT_ONCE; ahead++) {
                    int next = Math.min(planet.blown + ahead, wide * wide - 1);
                    level.getChunkSource().addTicketWithRadius(net.minecraft.server.level.TicketType.PORTAL, new ChunkPos((planet.x() >> 4) - around + next % wide, (planet.z() >> 4) - around + next / wide), 0);
                }
                return false;
            }
        }
        LevelChunk chunk = level.getChunk(cx, cz);
        if (planet.blown >= planet.counted) {
            if (haul != null) {
                Salvage.collect(level, planet, chunk, haul, this.taken);
            }
            planet.counted = planet.blown + 1;
        }
        LevelChunkSection[] sections = chunk.getSections();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int i = 0; i < sections.length; i++) {
            if (sections[i].hasOnlyAir()) {
                continue;
            }
            int low = level.getMinY() + i * 16;
            for (int y = low; y < low + 16; y++) {
                for (int x = 0; x < 16; x++) {
                    for (int z = 0; z < 16; z++) {
                        pos.set(cx * 16 + x, y, cz * 16 + z);
                        BlockState was = chunk.getBlockState(pos);
                        if (was.isAir()) {
                            continue;
                        }
                        double out = Vec3.atCenterOf(pos).distanceTo(planet.center());
                        BlockState left = out < planet.radius + 6 ? PlanetShape.debris(planet.seed, pos.getX() - planet.x(), y, pos.getZ() - planet.z()) : null;
                        level.setBlock(pos, left == null ? Blocks.AIR.defaultBlockState() : left, QUIET);
                    }
                }
            }
        }
        if (planet.blown % 3 == 0) {
            level.sendParticles(net.minecraft.core.particles.ParticleTypes.EXPLOSION_EMITTER, true, true, cx * 16 + 8, Planet.CENTER_Y, cz * 16 + 8, 6, 6, 16, 6, 0);
        }
        planet.blown++;
        this.changed();
        return true;
    }

    /** All of it is collected: tells whoever destroyed it where it is. */
    private void collected(Planet planet, Haul haul) {
        int boxes = haul.boxes().size();
        Cracker ship = this.vessels.cracker(haul.ship);
        if (ship != null) {
            this.players().stream().filter(x -> ship.crewed(x.getUUID())).forEach(x -> say(x, "Everything of worth from " + planet.name + " is in the hold of " + ship.title() + ": " + boxes + (boxes == 1 ? " box" : " boxes"), ChatFormatting.GOLD));
            return;
        }
        ServerPlayer p = this.server.getPlayerList().getPlayer(haul.owner);
        if (p != null && boxes > 0) {
            say(p, "Everything of worth from " + planet.name + " is collected: " + boxes + (boxes == 1 ? " box" : " boxes") + ". Take " + (boxes == 1 ? "it" : "them") + " out with /galaxy salvage", ChatFormatting.GOLD);
        }
    }

    // ------------------------------------------------------------------ every tick

    static void tickAll() {
        for (Galaxy g : List.copyOf(ALL.values())) {
            if (g.level() != null) {
                g.tick();
            }
        }
    }

    private void tick() {
        int now = this.server.getTickCount();
        this.space.tick();
        this.vessels.tick();
        for (ServerPlayer p : List.copyOf(this.players())) {
            if (!p.isDeadOrDying() && !SubServers.waitsForLobby(p)) {
                this.tick(p, now);
                ShieldDome.show(this, p, now);
                this.nuclear.radiate(p, now);
            }
        }
        for (Invasion i : List.copyOf(this.invasions)) {
            i.tick();
        }
        this.aliens.tick(now);
        this.empires.tick(now);
        this.nuclear.tick();
        for (Planet p : this.planets.values()) {
            if (now % 100 == 0) {
                this.checkGenerator(p);
                this.checkCitadel(p);
            }
        }
        for (Planet p : this.planets.values()) {
            if (p.growing() && !p.destroyed) {
                this.growMore(p);
                break; // one at a time
            }
        }
        for (Planet p : this.planets.values()) {
            if (p.destroyed && p.blown != Integer.MAX_VALUE && now >= this.blowAgain) {
                this.blowUpMore(p);
                break; // one at a time
            }
        }
        for (Planet p : this.planets.values()) {
            if (p.resetting() && !(p.reset >= RESET_CHUNKS && this.level().noSave)) { // (one that only waits for a backup holds up nobody)
                this.resetMore(p);
                break; // one at a time
            }
        }
        if (this.spoiledUnsaved || now % 100 == 0) {
            this.save(false);
        }
    }

    private void tick(ServerPlayer p, int now) {
        Civ c = this.civ(p);
        if (c.aboard >= 0 && p.level() == this.level()) { // they died in there, or were brought home: it doesn't wait for them any more
            c.aboard = -1;
            this.changed();
        }
        if (c.startOver) {
            if (!this.waits(p, c, now)) {
                this.startOver(p, c);
            }
            return;
        }
        if (this.home(c) == null) {
            this.settle(p, c);
            return;
        }
        Vec3 at = p.position();
        boolean out = p.level() != this.level();
        Planet here = this.on(p);
        this.tellForever(c); // their rank may have changed
        if (c.shield > 0 && !p.isSpectator() && !this.forever(c)) {
            c.shield--;
            if (c.shield == 0) {
                say(p, "Your planet's shield is gone: anyone with a ship can land on it or invade it now. Build turrets!"
                    + (c.open ? " It's open to everyone, so visitors can break things there too: /galaxy open off closes it" : ""), ChatFormatting.RED);
            }
            if (c.shield % 1200 == 0) {
                this.changed();
            }
        }
        Planet closed = out || p.isCreative() || p.isSpectator() ? null : this.closedAt(at);
        if (closed != null) {
            this.bounce(p, c, closed);
            return;
        }
        if (here != null && this.shielded(here) && !this.mayVisit(here, p)) {
            this.bounce(p, c, here);
            return;
        }
        int id = here == null ? -1 : here.id;
        if (id != c.seen) {
            c.seen = id;
            if (here != null) {
                boolean mine = c.id.equals(here.owner);
                p.sendOverlayMessage(Component.literal(here.name + ", " + (mine ? "your planet" : this.whose(here)))
                    .withStyle(mine ? ChatFormatting.GREEN : ChatFormatting.YELLOW));
            } else if (now % 20 == 0 || Rig.under(p) == null) {
                p.sendOverlayMessage(Component.literal("Space").withStyle(ChatFormatting.DARK_AQUA));
            }
        }
        if (out) {
            if (!this.vessels.tick(p, c)) {
                this.space.tick(p, c);
            }
            return;
        }
        if (now % 20 == 0 && here != null && here.id == c.home) {
            this.hangar.giveBack(p, here);
        }
        // a planet pulls whoever falls off its edge back on
        if (!p.isPassenger() && !p.isCreative() && !p.isSpectator()) {
            Planet above = this.cellPlanet(at.x, at.z);
            if (above != null && fallsOff(above, at)) {
                SubServers.teleportTo(p, this.level(), this.standOn(above), p.getYRot(), 0.0F);
                p.hurtServer(this.level(), p.damageSources().fall(), Math.clamp(p.getHealth() - 1.0F, 0.0F, 6.0F));
                p.sendOverlayMessage(Component.literal(above.name + "'s gravity pulled you back").withStyle(ChatFormatting.YELLOW));
            }
        }
    }

    /** Is this so far under the planet that it's only falling? */
    static boolean fallsOff(Planet planet, Vec3 at) {
        return planet.under(at) && at.y < Planet.CENTER_Y - planet.radius * 0.8 - FALL;
    }

    /** Nobody gets through a new planet's shield, or onto one that's being reset. */
    private void bounce(ServerPlayer p, Civ c, Planet planet) {
        Rig rig = Rig.under(p);
        boolean closed = this.closedAt(p.position()) == planet;
        p.sendOverlayMessage(Component.literal(closed ? planet.name + " is being reset: " + this.ownerName(planet) + " starts over" : this.shieldedText(planet)).withStyle(ChatFormatting.AQUA));
        if (rig != null && rig.type.flies) {
            this.space.launch(rig);
        } else {
            this.toHome(p, c);
        }
        p.level().playSound(null, p.blockPosition(), SoundEvents.BEACON_POWER_SELECT, SoundSource.PLAYERS, 1.0F, 1.6F);
    }

    // ------------------------------------------------------------------ messages

    static void say(ServerPlayer p, String text, ChatFormatting color) {
        p.sendSystemMessage(Component.literal(text).withStyle(color));
    }

    /** To everyone in the galaxy. */
    void announce(String text, ChatFormatting color) {
        this.players().forEach(p -> say(p, text, color));
    }

    static void title(ServerPlayer p, String big, String small, ChatFormatting color) {
        MutableComponent t = Component.literal(big).withStyle(color, ChatFormatting.BOLD);
        p.connection.send(new ClientboundSetTitlesAnimationPacket(10, 60, 20));
        p.connection.send(new ClientboundSetSubtitleTextPacket(Component.literal(small).withStyle(ChatFormatting.GRAY)));
        p.connection.send(new ClientboundSetTitleTextPacket(t));
    }
}
