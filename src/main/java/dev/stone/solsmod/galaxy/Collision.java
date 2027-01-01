package dev.stone.solsmod.galaxy;

import dev.stone.solsmod.sub.SubServers;
import dev.stone.solsmod.sub.Vanish;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.BossEvent;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ai.village.poi.PoiManager;
import net.minecraft.world.entity.ai.village.poi.PoiTypes;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Now and then two planets of a galaxy leave their orbits and hit each other: announced minutes before, seen from
 * everywhere, with meteors on both that leave craters with ore in the wild. Afterwards they have swapped orbits. A
 * Planet Thruster on one of them can push it out of the way in time.
 */
final class Collision {
    /** How long before it everyone knows, and how long the planets take to their new orbits, in ticks. */
    private static final int WARNING = 20 * 60 * 6;
    private static final int AFTER = 20 * 60 * 3;
    /** Hours of someone playing between two of them, on average. */
    static final double HOURS = 6;
    /** How many meteors fall on each planet, and how many ticks there are between two. */
    private static final int METEORS = 10;
    private static final int EVERY = 90;
    /** Nothing falls closer than this to a house, a spawn point or a bed, and closer than this to anything someone built. */
    static final int SAFE = 42;
    private static final int BUILT = 5;
    /** How much coal pushes a planet away. */
    private static final int COAL = 96;

    /** One of them. The planets are in it by id, with the orbits they had. */
    private static final class Event {
        int a;
        int b;
        int orbitA;
        int orbitB;
        long start;
        long hit;
        /** Where they meet: how far from the sun, in which direction, and how high. */
        double far;
        double turn;
        double high;
        /** How far the thrusters have pushed them apart: 1 is enough. */
        double push;
        boolean over;
        boolean missed;
        int leftA;
        int leftB;
        /** From start to hit as it was planned, when it ended early. */
        long length;

        long full() {
            return this.length > 0 ? this.length : this.hit - this.start;
        }
    }

    private static final class Meteor {
        Planet planet;
        BlockPos to;
        int size;
        Entity prop;
        int age;
        /** It came down before the server stopped, maybe without its crater being saved: there's nothing to do when that's there. */
        boolean again;
    }

    private final Galaxy galaxy;
    private final Random random = new Random();
    /** Hours of playing between two of them on average, or 0 when an op turned them off. */
    double hours = HOURS;
    /** Ticks with someone playing until the next one. */
    private int wait = this.next();
    private Event event;
    private ServerBossEvent bar;
    private final List<Meteor> falling = new ArrayList<>();
    /** Their craters are there, but the world wasn't saved since. */
    private final List<Meteor> landed = new ArrayList<>();
    private UUID pusher;

    Collision(Galaxy galaxy) {
        this.galaxy = galaxy;
    }

    private int next() {
        return (int) (this.hours * 72000 * (0.5 + this.random.nextDouble()));
    }

    // ------------------------------------------------------------------ saving

    CompoundTag save() {
        CompoundTag t = new CompoundTag();
        t.putDouble("hours", this.hours);
        t.putInt("wait", this.wait);
        Event e = this.event;
        if (e != null) {
            CompoundTag c = new CompoundTag();
            c.putInt("a", e.a);
            c.putInt("b", e.b);
            c.putInt("orbit_a", e.orbitA);
            c.putInt("orbit_b", e.orbitB);
            c.putLong("start", e.start);
            c.putLong("hit", e.hit);
            c.putLong("length", e.length);
            c.putDouble("far", e.far);
            c.putDouble("turn", e.turn);
            c.putDouble("high", e.high);
            c.putDouble("push", e.push);
            c.putBoolean("over", e.over);
            c.putBoolean("missed", e.missed);
            c.putInt("left_a", e.leftA + (int) this.falling.stream().filter(m -> !m.again && m.planet.id == e.a).count());
            c.putInt("left_b", e.leftB + (int) this.falling.stream().filter(m -> !m.again && m.planet.id == e.b).count());
            t.put("event", c);
        }
        net.minecraft.nbt.ListTag craters = new net.minecraft.nbt.ListTag();
        java.util.stream.Stream.concat(this.landed.stream(), this.falling.stream().filter(m -> m.again)).forEach(m -> {
            CompoundTag c = new CompoundTag();
            c.putInt("planet", m.planet.id);
            c.putLong("at", m.to.asLong());
            c.putInt("size", m.size);
            craters.add(c);
        });
        t.put("craters", craters);
        return t;
    }

    void load(CompoundTag t) {
        this.hours = Math.clamp(t.getDoubleOr("hours", HOURS), 0.0, 1000.0);
        this.wait = t.getIntOr("wait", this.next());
        this.event = null;
        for (var x : t.getListOrEmpty("craters")) {
            Planet p = x instanceof CompoundTag c ? this.galaxy.planet(c.getIntOr("planet", -1)) : null;
            if (p != null) {
                Meteor m = new Meteor();
                m.planet = p;
                m.to = BlockPos.of(((CompoundTag) x).getLongOr("at", 0));
                m.size = Math.clamp(((CompoundTag) x).getIntOr("size", 3), 2, 5);
                m.again = true;
                this.falling.add(m);
            }
        }
        t.getCompound("event").ifPresent(c -> {
            Event e = new Event();
            e.a = c.getIntOr("a", -1);
            e.b = c.getIntOr("b", -1);
            e.orbitA = c.getIntOr("orbit_a", 0);
            e.orbitB = c.getIntOr("orbit_b", 1);
            e.start = c.getLongOr("start", 0);
            e.hit = c.getLongOr("hit", 0);
            e.length = c.getLongOr("length", 0);
            e.far = c.getDoubleOr("far", Orbit.FIRST);
            e.turn = c.getDoubleOr("turn", 0);
            e.high = c.getDoubleOr("high", Orbit.SUN.y);
            e.push = c.getDoubleOr("push", 0);
            e.over = c.getBooleanOr("over", false);
            e.missed = c.getBooleanOr("missed", false);
            e.leftA = c.getIntOr("left_a", 0);
            e.leftB = c.getIntOr("left_b", 0);
            this.event = this.galaxy.planet(e.a) == null || this.galaxy.planet(e.b) == null || e.a == e.b ? null : e;
        });
    }

    /** The world is on the disk now, and every crater in it. */
    void worldSaved() {
        if (!this.landed.isEmpty()) {
            this.landed.clear();
            this.galaxy.changed();
        }
    }

    /** Their planet gets new again: no crater comes back. */
    void forget(UUID owner) {
        this.landed.removeIf(m -> owner.equals(m.planet.owner));
        this.falling.removeIf(m -> m.again && owner.equals(m.planet.owner));
    }

    /** The galaxy closes: only what's saved stays. */
    void hide() {
        this.falling.forEach(m -> {
            if (m.prop != null) {
                Arms.removeProp(m.prop);
            }
        });
        if (this.bar != null) {
            this.bar.removeAllPlayers();
            this.bar = null;
        }
    }

    // ------------------------------------------------------------------ where the planets are

    /** Where this planet is while it's in a collision, or null when it just follows its orbit. */
    Vec3 at(Planet p, double clock) {
        Event e = this.event;
        if (e == null || p.id != e.a && p.id != e.b) {
            return null;
        }
        boolean first = p.id == e.a;
        boolean back = clock > e.hit && (e.over || e.missed);
        int slot = first != (back && !e.missed) ? e.orbitA : e.orbitB;
        Vec3 orbit = this.galaxy.space.orbit(slot).at(clock);
        if (e.missed) {
            // they turned away before they met, and go back from however far they had come
            double came = came(e, e.hit);
            double left = Math.clamp((clock - e.hit) / AFTER, 0.0, 1.0);
            return this.between(orbit, this.spot(e, first), clock <= e.hit ? came(e, clock) : came * (1 - left * left * (3 - 2 * left)));
        }
        if (!back) {
            return this.between(orbit, this.spot(e, first), came(e, clock));
        }
        double gone = Math.clamp((clock - e.hit) / AFTER, 0.0, 1.0);
        return this.between(this.spot(e, first), orbit, 1 - (1 - gone) * (1 - gone) * (1 + 2 * gone));
    }

    /** How far on the way to where they meet they are: slow at first, then faster and faster. */
    private static double came(Event e, double clock) {
        double far = Math.clamp((clock - e.start) / Math.max(1, e.full()), 0.0, 1.0);
        return far * far;
    }

    /** Where the middle of one of the two is when they touch. */
    private Vec3 spot(Event e, boolean first) {
        Planet p = this.galaxy.planet(first ? e.a : e.b);
        Vec3 meet = new Vec3(Orbit.SUN.x + Math.cos(e.turn) * e.far, e.high, Orbit.SUN.z + Math.sin(e.turn) * e.far);
        double apart = this.galaxy.space.radius(p) * 0.92 * (first ? 1 : -1); // side by side along the way around the sun
        return meet.add(-Math.sin(e.turn) * apart, 0, Math.cos(e.turn) * apart);
    }

    /** From one place to another around the sun, never through it. */
    private Vec3 between(Vec3 from, Vec3 to, double part) {
        double a = Math.atan2(from.z - Orbit.SUN.z, from.x - Orbit.SUN.x);
        double b = Math.atan2(to.z - Orbit.SUN.z, to.x - Orbit.SUN.x);
        double turn = a + Math.IEEEremainder(b - a, Math.PI * 2) * part;
        double far = net.minecraft.util.Mth.lerp(part, Math.hypot(from.x - Orbit.SUN.x, from.z - Orbit.SUN.z), Math.hypot(to.x - Orbit.SUN.x, to.z - Orbit.SUN.z));
        return new Vec3(Orbit.SUN.x + Math.cos(turn) * far, net.minecraft.util.Mth.lerp(part, from.y, to.y), Orbit.SUN.z + Math.sin(turn) * far);
    }

    // ------------------------------------------------------------------ starting one

    /** Why this planet can't be in one, or null. */
    private String cant(Planet p) {
        ServerPlayer owner = this.galaxy.online(p.owner);
        return p.destroyed ? "Only rubble is left of " + p.name : this.galaxy.closed(p) || p.growing() ? p.name + " is still being made"
            : this.galaxy.shielded(p) ? p.name + " is shielded: " + this.galaxy.ownerName(p) + " is new here"
            : this.galaxy.invasionOf(p) != null ? p.name + " is under attack right now"
            : p.owner != null && !this.galaxy.offlineRaids && (owner == null || Vanish.is(owner)) ? this.galaxy.ownerName(p) + " isn't here, and planets are left alone while their owner is away" : null;
    }

    private boolean plays(Planet p) {
        ServerPlayer owner = this.galaxy.online(p.owner);
        return owner != null && !Vanish.is(owner);
    }

    /** Sends two planets at each other, `a` and `b` if they're given. Says why not, or null when they're on their way. */
    String start(Planet a, Planet b, int warning) {
        if (this.event != null) {
            String two = this.galaxy.planet(this.event.a).name + " and " + this.galaxy.planet(this.event.b).name;
            return this.event.over || this.event.missed ? two + " are still flying back to their orbits: try again in a few minutes" : two + " are already on their way to each other";
        }
        for (Planet p : new Planet[]{a, b}) {
            if (p != null && this.cant(p) != null) {
                return this.cant(p);
            }
        }
        List<Planet> can = this.galaxy.planets().stream().filter(p -> this.cant(p) == null).toList();
        Event best = null;
        double most = -1;
        Map<Planet, Vec3[]> orbits = this.orbits(warning);
        for (Planet[] two : this.pairs(a, b, can)) {
            for (int i = 0; i < 3; i++) {
                Event e = this.plan(two[0], two[1], warning, i);
                // not always the same two: how good a way it is and luck count
                double worth = Math.min(40, this.room(e, orbits)) + this.random.nextDouble() * 30 - this.apart(e) * 6;
                if (best == null || worth > most) {
                    best = e;
                    most = worth;
                }
            }
        }
        if (best == null) {
            return "No two planets can collide right now: one of them needs an owner who's playing, and new players' planets are left alone";
        }
        this.event = best;
        this.pusher = null;
        this.wait = this.next();
        this.galaxy.changed();
        Planet x = this.galaxy.planet(best.a);
        Planet y = this.galaxy.planet(best.b);
        this.galaxy.announce(this.full(x) + " and " + this.full(y) + " are going to collide in " + time(best.hit - best.start) + "!", ChatFormatting.RED);
        this.galaxy.announce("They meet " + place(best.far) + ". Meteors will fall on both, far from every house. A Planet Thruster (/galaxy) with coal in it can push one of them out of the way.", ChatFormatting.YELLOW);
        for (ServerPlayer p : this.galaxy.players()) {
            Planet on = this.galaxy.on(p);
            if (on == x || on == y) {
                Galaxy.title(p, "Collision ahead", (on == x ? y : x).name + " is coming at " + on.name, ChatFormatting.RED);
            }
            p.level().playSound(null, p.blockPosition(), SoundEvents.BELL_RESONATE, SoundSource.AMBIENT, 2.0F, 0.6F);
        }
        return null;
    }

    /** Any of the planets that can collide, two by two, at most this many: looking at all of them would hold up the server. */
    private static final int PAIRS = 20;

    private List<Planet[]> pairs(Planet a, Planet b, List<Planet> can) {
        List<Planet> first = new ArrayList<>(a != null ? List.of(a) : b != null ? can : can.stream().filter(this::plays).toList());
        List<Planet> second = new ArrayList<>(b != null ? List.of(b) : can);
        java.util.Collections.shuffle(first, this.random);
        java.util.Collections.shuffle(second, this.random);
        List<Planet[]> pairs = new ArrayList<>();
        // each of the first with the next one of the second, then with the one after that, and so on
        for (int off = 0; off < second.size() && pairs.size() < PAIRS; off++) {
            for (int i = 0; i < first.size() && pairs.size() < PAIRS; i++) {
                Planet x = first.get(i);
                Planet y = second.get((i + off) % second.size());
                if (x != y) {
                    pairs.add(new Planet[]{x, y});
                }
            }
        }
        return pairs;
    }

    String start(Planet a, Planet b) {
        return this.start(a, b, WARNING);
    }

    private String full(Planet p) {
        return p.name + (p.owner == null && !p.alien() ? "" : " (" + (p.alien() ? this.galaxy.whose(p) : this.galaxy.ownerName(p)) + ")");
    }

    static String place(double far) {
        int ring = (int) Math.floor((far - Orbit.FIRST) / Orbit.GAP);
        return ring < 0 ? "close to the sun" : "between the " + Orbit.nth(ring + 1) + " and the " + Orbit.nth(ring + 2) + " orbit";
    }

    private static String time(long ticks) {
        long left = Math.max(0, ticks / 20);
        return left / 60 + ":" + (left % 60 < 10 ? "0" : "") + left % 60;
    }

    /** They meet in between two rings, where nobody else flies, halfway between where they'd be by then. */
    private Event plan(Planet x, Planet y, int warning, int which) {
        Event e = new Event();
        this.galaxy.space.place(x);
        this.galaxy.space.place(y);
        e.a = x.id;
        e.b = y.id;
        e.orbitA = x.orbit;
        e.orbitB = y.orbit;
        e.start = this.galaxy.space.clock();
        e.hit = e.start + warning;
        Vec3 px = this.galaxy.space.orbit(x.orbit).at(e.hit);
        Vec3 py = this.galaxy.space.orbit(y.orbit).at(e.hit);
        double ax = Math.atan2(px.z, px.x);
        double off = Math.IEEEremainder(Math.atan2(py.z, py.x) - ax, Math.PI * 2);
        e.turn = ax + off / 2;
        int low = Math.min(this.galaxy.space.orbit(x.orbit).ring(), this.galaxy.space.orbit(y.orbit).ring());
        e.far = Orbit.FIRST + (Math.max(0, low + which - 1) + 0.5) * Orbit.GAP;
        e.high = Orbit.SUN.y + 6;
        // side by side the short way, so they don't have to go around each other
        if (off > 0) {
            e.a = y.id;
            e.b = x.id;
            e.orbitA = y.orbit;
            e.orbitB = x.orbit;
        }
        return e;
    }

    /** How far around the sun the two are from each other when they start to come closer. */
    private double apart(Event e) {
        Vec3 a = this.galaxy.space.orbit(e.orbitA).at(e.hit);
        Vec3 b = this.galaxy.space.orbit(e.orbitB).at(e.hit);
        return Math.abs(Math.IEEEremainder(Math.atan2(a.z, a.x) - Math.atan2(b.z, b.x), Math.PI * 2));
    }

    /** How many moments of their way `room` looks at. */
    private static final int MOMENTS = 13;

    /** Where every planet on its orbit is at each of those moments: worked out once, and not again for every two that could collide. */
    private Map<Planet, Vec3[]> orbits(int warning) {
        Map<Planet, Vec3[]> all = new java.util.IdentityHashMap<>();
        double start = this.galaxy.space.clock();
        for (Planet p : this.galaxy.planets()) {
            if (!p.destroyed) {
                Vec3[] at = new Vec3[MOMENTS];
                for (int i = 0; i < MOMENTS; i++) {
                    at[i] = this.galaxy.space.orbit(p).at(start + warning * i / (MOMENTS - 1.0));
                }
                all.put(p, at);
            }
        }
        return all;
    }

    /** How close the two come to any other planet on their way. */
    private double room(Event e, Map<Planet, Vec3[]> orbits) {
        Event was = this.event;
        this.event = e;
        double least = Double.MAX_VALUE;
        try {
            for (int i = 0; i < MOMENTS; i++) {
                double clock = net.minecraft.util.Mth.lerp(i / (MOMENTS - 1.0), e.start, e.hit);
                for (Planet moving : List.of(this.galaxy.planet(e.a), this.galaxy.planet(e.b))) {
                    Vec3 at = this.at(moving, clock);
                    for (var other : orbits.entrySet()) {
                        Planet p = other.getKey();
                        if (p.id != e.a && p.id != e.b) {
                            least = Math.min(least, other.getValue()[i].distanceTo(at) - this.galaxy.space.radius(p) - this.galaxy.space.radius(moving));
                        }
                    }
                }
            }
        } finally {
            this.event = was;
        }
        return least;
    }

    // ------------------------------------------------------------------ every tick

    /** Are these two planets on their way to each other, or is this one? For the names in the sky and the map. */
    boolean coming(Planet p) {
        return this.event != null && !this.event.over && !this.event.missed && (p.id == this.event.a || p.id == this.event.b);
    }

    /** The planet that's coming at this one or just hit it, or null. */
    Planet other(Planet p) {
        Event e = this.event;
        return e == null || p == null || p.id != e.a && p.id != e.b ? null : this.galaxy.planet(p.id == e.a ? e.b : e.a);
    }

    String left() {
        return time(this.event.hit - this.galaxy.space.clock());
    }

    void tick() {
        List<ServerPlayer> here = this.galaxy.players();
        this.tickMeteors();
        Event e = this.event;
        if (e == null) {
            if (this.hours > 0 && !here.isEmpty() && --this.wait <= 0 && this.start(null, null, WARNING) != null) {
                this.wait = 2400; // nobody it could happen to: look again in a while
            }
            return;
        }
        long clock = this.galaxy.space.clock();
        Planet a = this.galaxy.planet(e.a);
        Planet b = this.galaxy.planet(e.b);
        if (!e.over && !e.missed) {
            String no = this.cant(a) != null ? this.cant(a) : this.cant(b);
            if (e.push >= 1) {
                this.thanked(a);
                this.thanked(b);
                ServerPlayer hero = this.galaxy.online(this.pusher);
                Civ c = hero == null || Vanish.is(hero) ? null : this.galaxy.civ(this.pusher);
                this.miss(e, clock, c == null ? "The thrusters pushed them apart" : c.name() + " pushed them apart in time");
            } else if (no != null && clock < e.hit - 1) {
                this.miss(e, clock, "They passed each other");
            } else if (clock >= e.hit) {
                this.hit(e, a, b);
            } else {
                this.before(e, a, b, clock);
            }
            return;
        }
        if (this.bar != null) {
            this.bar.removeAllPlayers();
            this.bar = null;
        }
        if (e.over && !e.missed && clock % EVERY == 0) {
            if (e.leftA > 0 && this.fall(a)) {
                e.leftA--;
            }
        } else if (e.over && !e.missed && clock % EVERY == EVERY / 2 && e.leftB > 0 && this.fall(b)) {
            e.leftB--;
        }
        if (clock >= e.hit + AFTER && e.leftA <= 0 && e.leftB <= 0 && this.falling.isEmpty()) {
            this.event = null;
            this.galaxy.changed();
        }
    }

    /** Aliens who live on a planet that was saved like it better who did that. */
    private void thanked(Planet p) {
        Civ c = this.pusher == null ? null : this.galaxy.civ(this.pusher);
        if (c != null && p.alien()) {
            this.galaxy.aliens.change(c, p.aliens, 15, "You saved " + p.name);
        }
    }

    private void miss(Event e, long clock, String why) {
        e.missed = true;
        e.length = e.full();
        e.hit = clock;
        this.galaxy.announce(why + ": " + this.galaxy.planet(e.a).name + " and " + this.galaxy.planet(e.b).name + " won't collide", ChatFormatting.GREEN);
        this.galaxy.changed();
        this.galaxy.save(true);
    }

    /** Until it happens: the bar with the time that's left, and a rumble that gets louder. */
    private void before(Event e, Planet a, Planet b, long clock) {
        long left = e.hit - clock;
        if (this.bar == null) {
            this.bar = new ServerBossEvent(UUID.randomUUID(), Component.empty(), BossEvent.BossBarColor.YELLOW, BossEvent.BossBarOverlay.PROGRESS);
        }
        if (clock % 10 == 0) {
            this.bar.setName(Component.literal(a.name + " and " + b.name + " collide in " + time(left) + (e.push > 0 ? "  (pushed away: " + (int) (e.push * 100) + "%)" : "")).withStyle(ChatFormatting.RED));
            this.bar.setProgress(Math.clamp(left / (float) e.full(), 0.0F, 1.0F));
            for (ServerPlayer p : this.galaxy.server.getPlayerList().getPlayers()) {
                if (Galaxy.around(p.level()) == this.galaxy) {
                    this.bar.addPlayer(p);
                } else {
                    this.bar.removePlayer(p);
                }
            }
        }
        if (left == 1200) {
            this.galaxy.announce("One minute until " + a.name + " and " + b.name + " collide! Look up", ChatFormatting.RED);
        }
        if (left < 1200 && clock % 60 == 0) {
            float loud = 0.3F + (1200 - left) / 1200.0F * 0.9F;
            for (ServerPlayer p : this.galaxy.players()) {
                if (this.other(this.galaxy.on(p)) != null) {
                    p.level().playSound(null, p.blockPosition(), SoundEvents.WARDEN_HEARTBEAT, SoundSource.AMBIENT, loud * 2, 0.5F);
                }
            }
        }
    }

    private void hit(Event e, Planet a, Planet b) {
        SolarSystem space = this.galaxy.space;
        Vec3 at = this.spot(e, true).lerp(this.spot(e, false), 0.5);
        e.over = true;
        a.orbit = e.orbitB;
        b.orbit = e.orbitA;
        e.leftA = meteors(a);
        e.leftB = meteors(b);
        this.galaxy.changed();
        this.galaxy.save(true);
        space.boom(at, 45);
        for (Rig rig : Rig.all()) {
            if (rig.root.level() == space.level() && rig.middle().distanceTo(at) < 60) {
                rig.velocity = rig.middle().subtract(at).normalize().scale(1.6);
                rig.hurt(30, null);
            }
        }
        for (ServerPlayer p : this.galaxy.players()) {
            Planet on = this.galaxy.on(p);
            boolean theirs = on == a || on == b;
            Galaxy.title(p, theirs ? "IMPACT" : "", theirs ? "Watch out for meteors!" : a.name + " and " + b.name + " collided", ChatFormatting.RED);
            p.level().playSound(null, p.blockPosition(), SoundEvents.GENERIC_EXPLODE.value(), SoundSource.AMBIENT, theirs ? 4.0F : 1.5F, 0.5F);
        }
        this.galaxy.announce(a.name + " and " + b.name + " collided! Each flies on in the other's orbit now. The craters on both have rare ore in them", ChatFormatting.GOLD);
    }

    private static int meteors(Planet p) {
        return p.generator != null ? METEORS / 2 : METEORS;
    }

    // ------------------------------------------------------------------ the thruster

    /** They put coal in a Planet Thruster. True when it burned any. */
    boolean push(ServerPlayer p, Rig thruster, ItemStack held) {
        Planet on = this.galaxy.planetAt(thruster.position());
        Event e = this.event;
        if (on == null || e == null || !this.coming(on)) {
            say(p, "Nothing is coming at this planet. When something is, right-click this with coal", ChatFormatting.GRAY);
            return false;
        }
        int worth = held.is(Items.COAL) || held.is(Items.CHARCOAL) ? 1 : held.is(Items.COAL_BLOCK) ? 9 : 0;
        if (worth == 0) {
            say(p, "Right-click it with coal: " + (int) Math.ceil((1 - e.push) * COAL) + " more push " + on.name + " out of the way", ChatFormatting.YELLOW);
            return false;
        }
        int use = Math.min(Math.min(held.getCount(), 16), (int) Math.ceil((1 - e.push) * COAL / worth));
        held.consume(use, p);
        e.push = Math.min(1, e.push + use * worth / (double) COAL + 1.0E-9);
        this.pusher = p.getUUID();
        this.galaxy.changed();
        this.galaxy.save(true); // both right away: a crash can't give the coal back, or take the push away
        SubServers.savePlayer(p);
        ServerLevel level = thruster.level();
        Vec3 at = thruster.position().add(0, 2.6, 0);
        for (int i = 0; i < 12; i++) {
            level.sendParticles(ParticleTypes.SOUL_FIRE_FLAME, true, true, at.x, at.y + i, at.z, 6, 0.2 + i * 0.03, 0.3, 0.2 + i * 0.03, 0.02);
        }
        level.playSound(null, at.x, at.y, at.z, SoundEvents.FIREWORK_ROCKET_LAUNCH, SoundSource.BLOCKS, 3.0F, 0.5F);
        say(p, on.name + " is pushed away: " + (int) (e.push * 100) + "%", ChatFormatting.GREEN);
        return true;
    }

    private static void say(ServerPlayer p, String text, ChatFormatting color) {
        p.sendOverlayMessage(Component.literal(text).withStyle(color));
    }

    // ------------------------------------------------------------------ meteors

    /** One more on its way to a place where it hurts nobody's things. False when it has to wait. */
    private boolean fall(Planet p) {
        if (this.galaxy.level().noSave) {
            return false; // a backup is being made right now
        }
        if (this.cant(p) != null) {
            return true; // attacked or given up meanwhile: no more
        }
        Meteor m = new Meteor();
        m.planet = p;
        m.size = p.generator != null ? 2 : 3 + this.random.nextInt(3);
        for (int i = 0; i < 6 && m.to == null; i++) {
            m.to = this.target(p, m.size);
        }
        if (m.to == null) {
            return true; // built up everywhere: it burns up in the sky
        }
        Vec3 from = Vec3.atCenterOf(m.to).add(36, 80, 20);
        ServerLevel level = this.galaxy.level();
        if (level.isPositionEntityTicking(m.to)) {
            m.prop = Arms.prop(level, Models.meteor(), from, 8.0F, 2);
            level.playSound(null, m.to, SoundEvents.FIREWORK_ROCKET_LARGE_BLAST_FAR, SoundSource.AMBIENT, 8.0F, 0.5F);
        }
        // its chunks stay for a few seconds, so what stands in them is there when it lands: that's loaded after the blocks
        this.stay(m);
        this.falling.add(m);
        return true;
    }

    private void stay(Meteor m) {
        this.galaxy.level().getChunkSource().addTicketWithRadius(net.minecraft.server.level.TicketType.PORTAL, ChunkPos.containing(m.to), 3);
    }

    private void tickMeteors() {
        for (Meteor m : List.copyOf(this.falling)) {
            ServerLevel level = this.galaxy.level();
            if (m.age++ == 0 && m.again) {
                this.stay(m);
            }
            if (m.prop != null && !m.prop.isRemoved()) {
                Vec3 at = Vec3.atCenterOf(m.to).add(new Vec3(36, 80, 20).scale(1 - m.age / 60.0));
                m.prop.setPos(at.x, at.y, at.z);
                Arms.turnProp(m.prop, m.age * 9, m.age * 5);
                level.sendParticles(ParticleTypes.FLAME, true, true, at.x, at.y + 1, at.z, 12, 0.6, 0.8, 0.6, 0.04);
                level.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE, true, true, at.x, at.y + 2, at.z, 3, 0.5, 0.8, 0.5, 0.01);
            }
            if (m.age == 60 && m.prop != null) {
                Arms.removeProp(m.prop);
                m.prop = null;
            }
            // (never wait for it: that would hold up the whole server)
            boolean ready = near(level, m.to, m.size + BUILT).stream().allMatch(c -> level.areEntitiesLoaded(c.pack()));
            if (m.age >= 60 && (ready || m.age > 280)) {
                this.falling.remove(m);
                m.planet = this.galaxy.planet(m.planet.id); // (another one when its owner gave up meanwhile)
                if (ready && (m.again ? !m.planet.destroyed && !this.galaxy.closed(m.planet) : this.cant(m.planet) == null) && this.crater(m)) {
                    this.landed.add(m);
                }
                this.galaxy.changed();
            }
        }
    }

    /** A wild place on the ground for a crater of this size, or null when the one it tried is too close to something. */
    private BlockPos target(Planet p, int size) {
        double turn = this.random.nextDouble() * Math.PI * 2;
        double out = Math.sqrt(this.random.nextDouble()) * (p.radius - size - 4);
        int x = (int) Math.round(Math.cos(turn) * out);
        int z = (int) Math.round(Math.sin(turn) * out);
        int top = p.shape().top(x, z);
        if (top == Integer.MIN_VALUE) {
            return null;
        }
        BlockPos at = new BlockPos(p.x() + x, top, p.z() + z);
        return this.wild(p, at, size) ? at : null;
    }

    /** Is there nothing of anyone's around here: no house, bed or spawn point, nothing built or dug, no ship and no pet? */
    boolean wild(Planet p, BlockPos at, int size) {
        if (flat(at, p.spawn()) < SAFE + size) {
            return false;
        }
        for (ServerPlayer x : this.galaxy.server.getPlayerList().getPlayers()) {
            var spawn = x.getRespawnConfig();
            if (spawn != null && spawn.respawnData().dimension() == this.galaxy.level().dimension() && flat(at, spawn.respawnData().pos()) < SAFE + size) {
                return false;
            }
        }
        ServerLevel level = this.galaxy.level();
        if (level.getPoiManager().getInRange(t -> t.is(PoiTypes.HOME), at, SAFE + size, PoiManager.Occupancy.ANY).findAny().isPresent()) {
            return false;
        }
        int r = size + BUILT;
        near(level, at, r).forEach(c -> level.getChunk(c.x(), c.z()));
        if (near(level, at, r).stream().allMatch(c -> level.areEntitiesLoaded(c.pack())) && someonesThing(level, at, r)) {
            return false;
        }
        PlanetShape shape = p.shape();
        int changed = 0;
        for (BlockPos pos : BlockPos.betweenClosed(at.offset(-r, -r, -r), at.offset(r, 14, r))) {
            BlockState is = level.getBlockState(pos);
            if (is.hasBlockEntity() || p.ofVillage(pos)) {
                return false;
            }
            BlockState was = shape.at(pos.getX() - p.x(), pos.getY(), pos.getZ() - p.z());
            if (is.getBlock() != (was == null ? Blocks.AIR : was.getBlock()) && !byItself(level, pos, was, is)) {
                if (++changed > 3) {
                    return false;
                }
            }
        }
        return true;
    }

    private static List<ChunkPos> near(ServerLevel level, BlockPos at, int r) {
        return ChunkPos.rangeClosed(ChunkPos.containing(at.offset(-r - 3, 0, -r - 3)), ChunkPos.containing(at.offset(r + 3, 0, r + 3))).toList();
    }

    /** Ships, machines, pictures, armor stands and anything with a name or an owner. Only right once the chunks' entities are loaded. */
    private static boolean someonesThing(ServerLevel level, BlockPos at, int r) {
        return !level.getEntities((Entity) null, new AABB(at).inflate(r + 3, 14, r + 3), e -> !(e instanceof ServerPlayer) && (e.entityTags().contains(Rig.TAG)
            || e instanceof net.minecraft.world.entity.decoration.HangingEntity || e instanceof net.minecraft.world.entity.decoration.ArmorStand || e.hasCustomName() || Aliens.ours(e)
            || e instanceof net.minecraft.world.entity.TamableAnimal t && t.isTame())).isEmpty();
    }

    private static double flat(BlockPos a, BlockPos b) {
        return Math.hypot(a.getX() - b.getX(), a.getZ() - b.getZ());
    }

    /** Could this block have changed without anyone: did something grow, wither, spread, melt or flow there? `was` is null for air. */
    private static boolean byItself(ServerLevel level, BlockPos pos, BlockState was, BlockState is) {
        if (was == null || was.isAir() || passes(was)) {
            return is.isAir() || passes(is)
                || (is.is(Blocks.STONE) || is.is(Blocks.COBBLESTONE) || is.is(Blocks.OBSIDIAN)) && beside(level, pos, s -> !s.getFluidState().isEmpty()) // water met lava
                || is.is(BlockTags.LOGS) && beside(level, pos, Collision::grownLeaves);
        }
        return soil(was) && soil(is);
    }

    private static boolean beside(ServerLevel level, BlockPos pos, java.util.function.Predicate<BlockState> what) {
        for (net.minecraft.core.Direction side : net.minecraft.core.Direction.values()) {
            if (what.test(level.getBlockState(pos.relative(side)))) {
                return true;
            }
        }
        return false;
    }

    /** Grass and what it's on turn into each other. */
    private static boolean soil(BlockState s) {
        return s.is(BlockTags.DIRT) || s.is(Blocks.GRASS_BLOCK) || s.is(Blocks.MYCELIUM) || s.is(Blocks.PODZOL);
    }

    private static boolean grownLeaves(BlockState s) {
        return s.is(BlockTags.LEAVES) && !s.getValueOrElse(net.minecraft.world.level.block.state.properties.BlockStateProperties.PERSISTENT, false);
    }

    /** Plants, leaves, snow, ice and fluids come and go. Not what someone sows: a field is theirs. */
    private static boolean passes(BlockState s) {
        Block b = s.getBlock();
        return grownLeaves(s) || s.canBeReplaced() || b instanceof net.minecraft.world.level.block.LiquidBlock || s.is(Blocks.SNOW) || s.is(BlockTags.ICE)
            || b instanceof net.minecraft.world.level.block.VegetationBlock && !(b instanceof net.minecraft.world.level.block.CropBlock) && !(b instanceof net.minecraft.world.level.block.StemBlock)
            || b instanceof net.minecraft.world.level.block.GrowingPlantBlock || s.is(Blocks.SUGAR_CANE) || s.is(Blocks.CACTUS) || s.is(Blocks.CACTUS_FLOWER) || s.is(Blocks.BAMBOO) || s.is(Blocks.BAMBOO_SAPLING);
    }

    /** Where it lands: a bowl of burnt rock with what's left of it, and its ore, in the middle. */
    private boolean crater(Meteor m) {
        ServerLevel level = this.galaxy.level();
        BlockPos at = m.to;
        if (!this.wild(m.planet, at, m.size)) {
            return false; // someone started to build here while it fell, or it's there already
        }
        double r = m.size + 0.4;
        for (BlockPos pos : BlockPos.betweenClosed(at.offset(-m.size - 1, -m.size - 1, -m.size - 1), at.offset(m.size + 1, 14, m.size + 1))) {
            double out = Math.hypot(pos.getX() - at.getX(), pos.getZ() - at.getZ());
            double deep = Math.sqrt(out * out + Math.pow(Math.min(0, pos.getY() - at.getY()) * 1.3, 2));
            BlockState is = level.getBlockState(pos);
            if (is.is(Blocks.BEDROCK)) {
                continue;
            }
            if (deep <= r) {
                if (!is.isAir()) {
                    level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
                }
            } else if (deep <= r + 1.1 && pos.getY() <= at.getY() && !is.isAir()) {
                int which = this.random.nextInt(10);
                level.setBlock(pos, (which < 5 ? Blocks.BLACKSTONE : which < 8 ? Blocks.BASALT : which == 8 ? Blocks.MAGMA_BLOCK : Blocks.COBBLED_DEEPSLATE).defaultBlockState(), Block.UPDATE_CLIENTS);
            }
        }
        BlockPos floor = at.below((int) Math.floor(r / 1.3));
        List<BlockPos> core = new ArrayList<>(List.of(floor, floor.north(), floor.east(), floor.south(), floor.west(), floor.above()));
        for (BlockPos pos : core.subList(0, Math.min(core.size(), m.size + 1))) {
            int which = this.random.nextInt(20);
            level.setBlock(pos, (which < 7 ? Blocks.DEEPSLATE_DIAMOND_ORE : which < 13 ? Blocks.DEEPSLATE_GOLD_ORE : which < 16 ? Blocks.DEEPSLATE_LAPIS_ORE : Blocks.ANCIENT_DEBRIS).defaultBlockState(), Block.UPDATE_ALL);
        }
        Vec3 c = Vec3.atCenterOf(at);
        level.sendParticles(ParticleTypes.EXPLOSION_EMITTER, true, true, c.x, c.y, c.z, 3, m.size * 0.4, 0.5, m.size * 0.4, 0);
        level.playSound(null, at, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.AMBIENT, 6.0F, 0.6F);
        for (ServerPlayer p : level.players()) {
            double near = p.position().distanceTo(c);
            if (near < m.size + 5 && !p.isCreative() && !p.isSpectator()) {
                p.hurtServer(level, p.damageSources().explosion(null, null), (float) Math.clamp(12 - near, 1, 9));
            }
        }
        this.craters.add(at);
        Rig.all().stream().filter(x -> x.root.level() == level && this.galaxy.planetAt(x.position()) == m.planet).forEach(Rig::newOre);
        return true;
    }

    /** Where the last ones came down since the server started, for the tests. */
    final List<BlockPos> craters = new ArrayList<>();

    /** What ops read about it. */
    String about() {
        String now = this.event == null ? "" : this.event.over ? " (one was just now)" : this.event.missed ? " (one was just called off or pushed away)" : " (" + this.galaxy.planet(this.event.a).name + " and " + this.galaxy.planet(this.event.b).name + " in " + this.left() + ")";
        return (this.hours > 0 ? "Planets collide after about " + (this.hours == Math.rint(this.hours) ? String.valueOf((int) this.hours) : String.valueOf(this.hours)) + (this.hours == 1 ? " hour" : " hours") + " of playing" : "Planets don't collide on their own") + now
            + " (collisions on|off|<hours>|start).";
    }

    /** 0 is off: then one that's on its way is called off, too. Says what that stopped, or "". */
    String every(double hours) {
        this.hours = hours;
        this.wait = this.next();
        this.galaxy.changed();
        Event e = hours > 0 ? null : this.event;
        if (e == null) {
            return "";
        }
        if (!e.over && !e.missed) {
            this.miss(e, this.galaxy.space.clock(), "An op called it off");
            return " The collision of " + this.galaxy.planet(e.a).name + " and " + this.galaxy.planet(e.b).name + " is called off.";
        }
        List<Meteor> due = this.falling.stream().filter(m -> !m.again).toList();
        int count = e.leftA + e.leftB + due.size();
        e.leftA = 0;
        e.leftB = 0;
        due.forEach(m -> {
            if (m.prop != null) {
                Arms.removeProp(m.prop);
            }
        });
        this.falling.removeAll(due);
        return count == 0 ? "" : " The " + count + " meteors that were still to come are called off.";
    }
}
