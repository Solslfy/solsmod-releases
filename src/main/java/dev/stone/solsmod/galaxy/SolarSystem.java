package dev.stone.solsmod.galaxy;

import net.minecraft.core.BlockPos;
import dev.stone.solsmod.sub.SubServers;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundGameEventPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/** The shared space of one galaxy: the sun and every planet on its way around it. One per galaxy (`galaxy.space`). */
final class SolarSystem {
    /** How big the sun is, and how close to its middle a ship starts to burn. */
    static final double SUN_RADIUS = 28;
    static final double HOT = 62;
    static final double STATION_RADIUS = 9;
    /** How far from the station's middle (in the planets' world) its own bit of sky ends. */
    static final double STATION_SKY = 72;

    private final Galaxy galaxy;
    /** Ticks this galaxy has been open: how far every planet is around the sun. Saved. */
    private long clock;
    private final Map<Integer, Orbit> orbits = new HashMap<>();
    private final Orbit station;
    /** People's own stations. */
    private final List<Orbital> orbitals = new ArrayList<>();
    final Collision collision;
    /** What each player in space sees of all this. */
    private final Map<UUID, SkyView> views = new HashMap<>();
    /** The same for who's on a planet that another one is coming at. */
    private final Map<UUID, SkyView> skies = new HashMap<>();
    /** How many ticks someone has been out here without a ship. */
    private final Map<UUID, Integer> floating = new HashMap<>();
    /** How many of those they can take. */
    private static final int FLOAT = 300;

    SolarSystem(Galaxy galaxy) {
        this.galaxy = galaxy;
        this.station = Orbit.station(galaxy.seed);
        this.collision = new Collision(galaxy);
    }

    /** The galaxy whose space this world is, or null (Galaxy.of is the world with the planets). */
    static Galaxy of(Level level) {
        Galaxy g = Galaxy.around(level);
        return g != null && level == g.space.level() ? g : null;
    }

    /** The space world. */
    ServerLevel level() {
        return SubServers.endOf(this.galaxy.name);
    }

    long clock() {
        return this.clock;
    }

    // ------------------------------------------------------------------ saving

    void save(CompoundTag t) {
        t.putLong("space_clock", this.clock);
        t.put("collisions", this.collision.save());
        net.minecraft.nbt.ListTag stations = new net.minecraft.nbt.ListTag();
        this.orbitals.forEach(o -> stations.add(o.save()));
        t.put("stations", stations);
        t.putLongArray("cleared", this.cleared.stream().mapToLong(BlockPos::asLong).toArray());
    }

    /** After the planets are read. Those from before there was a solar system get the free places around the sun, the oldest first. */
    void load(CompoundTag t) {
        this.clock = t.getLongOr("space_clock", 0L);
        this.galaxy.planets().forEach(this::place);
        this.collision.load(t.getCompoundOrEmpty("collisions"));
        for (long at : t.getLongArray("cleared").orElse(new long[0])) {
            this.cleared.add(BlockPos.of(at));
        }
        this.clearAgain = !this.cleared.isEmpty();
        for (var e : t.getListOrEmpty("stations")) {
            Orbital o = e instanceof CompoundTag tag ? Orbital.load(tag) : null;
            if (o != null) {
                this.orbitals.add(o);
            }
        }
    }

    /** The world is on the disk now. */
    void worldSaved() {
        this.collision.worldSaved();
        if (!this.clearAgain && !this.cleared.isEmpty()) {
            this.cleared.clear();
            this.galaxy.changed();
        }
    }

    /** Where stations were taken away and the world isn't saved since: a crash would bring their blocks back, so it's done again then. */
    private final List<BlockPos> cleared = new ArrayList<>();
    private boolean clearAgain;

    /** A new station here: nothing is cleared where it stands any more. */
    void built(BlockPos at) {
        this.cleared.removeIf(x -> x.distSqr(at) < 60 * 60);
    }

    List<Orbital> orbitals() {
        return this.orbitals;
    }

    /** This player's own station, or null. */
    Orbital orbital(UUID owner) {
        return this.orbitals.stream().filter(o -> o.owner.equals(owner)).findFirst().orElse(null);
    }

    /** The station this is at, or null. */
    Orbital orbital(Vec3 at) {
        return this.orbitals.stream().filter(o -> o.holds(at)).findFirst().orElse(null);
    }

    /** They start over: their station goes, too. */
    void forget(UUID owner) {
        this.collision.forget(owner);
        Orbital o = this.orbital(owner);
        if (o != null) {
            this.orbitals.remove(o);
            Orbital.clear(this.level(), o.at);
            this.cleared.add(o.at);
            this.galaxy.changed();
        }
    }

    /** Gives a planet its own way around the sun, unless it has one. */
    void place(Planet p) {
        if (p.orbit < 0) {
            Set<Integer> taken = new HashSet<>();
            this.galaxy.planets().forEach(x -> taken.add(x.orbit));
            int free = 0;
            while (taken.contains(free)) {
                free++;
            }
            p.orbit = free;
        }
    }

    // ------------------------------------------------------------------ where everything is

    Orbit orbit(int slot) {
        return this.orbits.computeIfAbsent(slot, s -> Orbit.of(s, this.galaxy.seed));
    }

    Orbit orbit(Planet p) {
        this.place(p); // (one that was only just added has none yet)
        return this.orbit(p.orbit);
    }

    /** The middle of its ball right now (server side, saved clock, the same for everyone). */
    Vec3 at(Planet p) {
        return this.at(p, this.clock);
    }

    Vec3 at(Planet p, double clock) {
        Vec3 leaving = this.collision.at(p, clock);
        return leaving != null ? leaving : this.orbit(p).at(clock);
    }

    /** How big its ball is there, in blocks. */
    double radius(Planet p) {
        return Math.clamp(p.radius / 5.0, 8.0, 20.0);
    }

    /** The middle of the station's place in space. */
    Vec3 station() {
        return this.station.at(this.clock);
    }

    /** The closest planet whose ball's surface is within this distance, or null. One that was destroyed has no ball any more. */
    Planet near(Vec3 at, double within) {
        Planet best = null;
        double least = within;
        for (Planet p : this.galaxy.planets()) {
            double d = p.destroyed ? Double.MAX_VALUE : this.at(p).distanceTo(at) - this.radius(p);
            if (d <= least) {
                least = d;
                best = p;
            }
        }
        return best;
    }

    // ------------------------------------------------------------------ to space and back

    /** From its planet's sky to space, next to its ball, with everyone in it. */
    void launch(Rig rig) {
        Vec3 at = rig.position();
        Planet from = this.galaxy.cellPlanet(at.x, at.z);
        boolean deck = from == null && Planet.cell(at.x) == 0 && Planet.cell(at.z) == 0;
        if (from == null && !deck) {
            // between the planets, where ships flew before there was a solar system: the closest one
            from = this.galaxy.planets().stream().min(java.util.Comparator.comparingDouble(p -> p.center().distanceToSqr(at))).orElse(null);
        }
        Vec3 out = deck || from == null ? at.subtract(Galaxy.station()) : at.subtract(from.center());
        out = out.lengthSqr() < 0.01 ? new Vec3(0, 1, 0) : out.normalize();
        ServerLevel sky = rig.level();
        sky.sendParticles(ParticleTypes.CLOUD, true, true, at.x, at.y, at.z, 40, rig.type.half, 1, rig.type.half, 0.15);
        sky.playSound(null, at.x, at.y, at.z, SoundEvents.FIREWORK_ROCKET_LARGE_BLAST_FAR, SoundSource.PLAYERS, 4.0F, 0.6F);
        Vec3 ball = from == null ? this.station() : this.at(from);
        double size = from == null ? STATION_RADIUS : this.radius(from);
        rig.travel(this.level(), ball.add(out.scale(size + 9 + rig.type.half)), out.scale(0.5), rig.root.getYRot(), rig.root.getXRot());
        this.arrive(rig, "Space", from == null ? "The station is behind you" : from.name + " is behind you");
        SpaceProgram.reached(this.galaxy, rig);
    }

    /** From space into that planet's sky, with everyone in it. */
    void land(Rig rig, Planet to) {
        if (rig.type == RigType.EXPLORER) {
            SpaceProgram.comeBack(this.galaxy, rig, to);
        } else {
            this.enter(rig, to.center(), to.skyRadius(), this.at(to));
        }
        this.arrive(rig, to.name, upper(this.galaxy.whose(to)));
    }

    static String upper(String s) {
        return s.substring(0, 1).toUpperCase(java.util.Locale.ROOT) + s.substring(1);
    }

    /** From space to the station in the middle of the planets' world. */
    void dock(Rig rig) {
        this.enter(rig, Galaxy.station(), STATION_SKY, this.station());
        this.arrive(rig, "The station", "Everyone can land here");
    }

    /** Into a sky, from the side they come from, high enough to come in over the ground, and looking at the middle of it. */
    private void enter(Rig rig, Vec3 middle, double sky, Vec3 ball) {
        Vec3 from = rig.position().subtract(ball);
        double flat = from.horizontalDistance();
        double up = Math.toRadians(Math.clamp(Math.toDegrees(Math.atan2(from.y, flat)), 32.0, 65.0));
        Vec3 side = flat < 0.01 ? new Vec3(0, 0, -1) : new Vec3(from.x / flat, 0, from.z / flat);
        Vec3 in = new Vec3(side.x * Math.cos(up), Math.sin(up), side.z * Math.cos(up));
        float yaw = (float) Math.toDegrees(Math.atan2(in.x, -in.z));
        rig.travel(this.galaxy.level(), middle.add(in.scale(sky - 7)), in.scale(-0.6), yaw, (float) Math.toDegrees(up) * 0.8F);
    }

    private void arrive(Rig rig, String where, String more) {
        for (ServerPlayer p : rig.players()) {
            Galaxy.title(p, where, more, ChatFormatting.AQUA);
            p.level().playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.FIREWORK_ROCKET_LARGE_BLAST_FAR, SoundSource.PLAYERS, 1.0F, 0.5F);
        }
    }

    /** Why this ship can't land there with who's in it, or null when it can. */
    String refuse(Rig rig, Planet to) {
        if (to.destroyed) {
            return "Only rubble is left of " + to.name;
        }
        if (this.galaxy.closed(to)) {
            return to.name + " is being reset: " + this.galaxy.ownerName(to) + " starts over";
        }
        String goesBack = SpaceProgram.refuse(this.galaxy, rig, to);
        if (goesBack != null) {
            return goesBack;
        }
        for (ServerPlayer p : rig.players()) {
            if (this.galaxy.shielded(to) && !this.galaxy.mayVisit(to, p)) {
                return to.name + " is shielded: " + this.galaxy.ownerName(to) + " is new here";
            }
        }
        return null;
    }

    /** A flash and sound that everyone in space sees, and a light in the sky for who's on a planet. */
    void boom(Vec3 at, double size) {
        ServerLevel level = this.level();
        for (ServerPlayer p : level.players()) {
            Vec3 way = Vessels.way(p, at);
            Vec3 there = way.length() < 90 ? p.getEyePosition().add(way) : p.getEyePosition().add(way.normalize().scale(90));
            level.sendParticles(p, ParticleTypes.EXPLOSION_EMITTER, true, true, there.x, there.y, there.z, 6, size * 0.2, size * 0.2, size * 0.2, 0);
            p.connection.send(new net.minecraft.network.protocol.game.ClientboundSoundPacket(SoundEvents.GENERIC_EXPLODE, SoundSource.AMBIENT, p.getX(), p.getY(), p.getZ(), 4.0F, 0.5F, 0L));
        }
        for (ServerPlayer p : this.galaxy.level().players()) {
            Vec3 there = p.getEyePosition().add(this.sky(p, at).scale(80));
            this.galaxy.level().sendParticles(p, ParticleTypes.END_ROD, true, true, there.x, there.y, there.z, 60, 3, 3, 3, 0.2);
            p.connection.send(new net.minecraft.network.protocol.game.ClientboundSoundPacket(SoundEvents.GENERIC_EXPLODE, SoundSource.AMBIENT, p.getX(), p.getY(), p.getZ(), 1.0F, 0.5F, 0L));
        }
    }

    /** Where in the sky someone on a planet sees something that's out in space: always over the horizon. */
    Vec3 sky(ServerPlayer p, Vec3 at) {
        Planet here = this.galaxy.on(p);
        Vec3 way = at.subtract(here == null ? this.station() : this.at(here));
        way = way.lengthSqr() < 0.01 ? new Vec3(0, 1, 0) : way.normalize();
        return new Vec3(way.x, Math.max(0.35, way.y), way.z).normalize();
    }

    // ------------------------------------------------------------------ every tick

    void tick() {
        this.clock++;
        if (this.clock % 20 == 0) {
            this.orbitals.forEach(o -> o.again(this.level()));
            if (this.clearAgain) {
                this.clearAgain = false;
                this.cleared.forEach(at -> Orbital.clear(this.level(), at));
            }
        }
        this.collision.tick();
        this.galaxy.hangar.tick();
        this.look(this.galaxy.server.getTickCount());
    }

    private static final net.minecraft.resources.Identifier WEIGHTLESS = net.minecraft.resources.Identifier.fromNamespaceAndPath("solsmod", "in_space");

    /** Nothing falls out here (and the game doesn't kick anyone for floating). Not saved, so it can't stay on someone. */
    private static void weightless(ServerPlayer p, boolean on) {
        AttributeInstance gravity = p.getAttribute(Attributes.GRAVITY);
        if (gravity != null && on != gravity.hasModifier(WEIGHTLESS)) {
            if (on) {
                gravity.addTransientModifier(new AttributeModifier(WEIGHTLESS, -1, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
            } else {
                gravity.removeModifier(WEIGHTLESS);
                p.connection.resetFlyingTicks(); // what they floated out here doesn't count
            }
        }
    }

    /** How far this planet's ground is from a player, through space. */
    double from(ServerPlayer p, Planet to) {
        Planet on = this.galaxy.on(p);
        Vec3 here = p.level() == this.level() ? p.position() : on != null ? this.at(on) : this.station();
        return on == to ? 0 : Math.max(0, here.distanceTo(this.at(to)) - this.radius(to));
    }

    /** What every player who's in a galaxy's worlds, or just left them, sees and feels of its space. */
    void look(int now) {
        ServerLevel level = this.level();
        this.views.entrySet().removeIf(e -> {
            ServerPlayer p = this.galaxy.server.getPlayerList().getPlayer(e.getKey());
            if (p != null && p.level() != level) {
                weightless(p, false);
            }
            return p == null || p.level() != level;
        });
        for (ServerPlayer p : level.players()) {
            SkyView view = this.views.get(p.getUUID());
            if (view == null) {
                this.views.put(p.getUUID(), view = new SkyView());
                // the game's own sun and moon hide when it rains, and here it never does
                p.connection.send(new ClientboundGameEventPacket(ClientboundGameEventPacket.RAIN_LEVEL_CHANGE, 1.0F));
            }
            view.show(p, this.around(p, now), now);
        }
        this.coming(now);
    }

    /** On the two planets of a collision: the other one in the sky, closer and closer. */
    private void coming(int now) {
        ServerLevel level = this.galaxy.level();
        this.skies.entrySet().removeIf(e -> {
            ServerPlayer p = this.galaxy.server.getPlayerList().getPlayer(e.getKey());
            boolean there = p != null && p.level() == level;
            boolean sees = there && this.collision.other(this.galaxy.on(p)) != null;
            if (there && !sees) {
                e.getValue().hide(p);
            }
            return !sees;
        });
        for (ServerPlayer p : level.players()) {
            Planet here = this.galaxy.on(p);
            Planet other = this.collision.other(here);
            if (other != null) {
                double size = this.radius(other);
                double far = Math.max(size * 1.3, this.at(other).distanceTo(this.at(here)) - this.radius(here) * 0.6);
                this.skies.computeIfAbsent(p.getUUID(), id -> new SkyView()).show(p, List.of(new SkyView.Thing(other.id + "", BallLook.of(other, false), this.sky(p, this.at(other)).scale(far), size, null,
                    other.name, ChatFormatting.RED, (float) (this.clock * 0.002 % (Math.PI * 2)))), now);
            }
        }
    }

    SkyView view(ServerPlayer p) {
        return this.views.get(p.getUUID());
    }

    /** What they see in the sky of a planet, or null. */
    SkyView sky(ServerPlayer p) {
        return this.skies.get(p.getUUID());
    }

    /** Everything there is to see from where they are, the closest first. */
    private List<SkyView.Thing> around(ServerPlayer p, int now) {
        Vessel in = Vessels.aboard(p);
        Vec3 eye = in == null ? p.getEyePosition() : in.pos; // from the windows of a ship you see what's around that
        Civ c = this.galaxy.civ(p.getUUID());
        List<SkyView.Thing> all = new ArrayList<>();
        this.galaxy.vessels.sky(p, in, eye, all);
        all.add(new SkyView.Thing("sun", BallLook.SUN, Orbit.SUN.subtract(eye), SUN_RADIUS, Orbit.SUN, "", ChatFormatting.GOLD, this.clock * 0.0005F));
        Vec3 deck = this.station();
        all.add(new SkyView.Thing("station", BallLook.STATION, deck.subtract(eye), STATION_RADIUS, deck, "The station", ChatFormatting.WHITE, 0));
        for (Planet planet : this.galaxy.planets()) {
            Vec3 at = this.at(planet);
            boolean mine = p.getUUID().equals(planet.owner);
            boolean course = c != null && c.course == planet.id;
            boolean shielded = !planet.destroyed && this.galaxy.shielded(planet);
            all.add(new SkyView.Thing(planet.id + (planet.destroyed ? "x" : shielded ? "s" : planet.generator != null ? "g" : ""), BallLook.of(planet, shielded), at.subtract(eye), this.radius(planet), at,
                planet.destroyed ? "What's left of " + planet.name : planet.name + (this.collision.coming(planet) ? " (collides in " + this.collision.left() + ")" : ""), this.collision.coming(planet) ? ChatFormatting.RED : course ? ChatFormatting.YELLOW : mine ? ChatFormatting.GREEN : planet.destroyed ? ChatFormatting.DARK_GRAY : planet.alien() ? planet.aliens.color : ChatFormatting.WHITE,
                (float) ((this.clock * (0.0008 + planet.id % 5 * 0.0002)) % (Math.PI * 2))));
        }
        double blocks = Math.min(this.galaxy.server.getPlayerList().getViewDistance(), p.requestedViewDistance()) * 16 - 24; // closer than that they see its real blocks
        this.orbitals.stream().filter(o -> o.middle().distanceTo(eye) > blocks)
            .sorted(java.util.Comparator.comparingDouble(o -> o.owner.equals(p.getUUID()) ? 0 : o.middle().distanceToSqr(eye))).limit(6).forEach(o -> {
                boolean mine = o.owner.equals(p.getUUID());
                Civ owner = this.galaxy.civ(o.owner);
                all.add(new SkyView.Thing("o" + o.at.asLong(), BallLook.STATION, o.middle().subtract(eye), STATION_RADIUS, null,
                    mine ? "Your station" : (owner == null ? "Someone" : owner.name()) + "'s station", mine ? c != null && c.course == Orbital.COURSE ? ChatFormatting.YELLOW : ChatFormatting.GREEN : ChatFormatting.WHITE, 0));
            });
        all.sort(java.util.Comparator.comparingDouble(t -> t.way().lengthSqr()));
        return in == null ? all : in.seen(all);
    }

    /** Someone who's out here. On foot that goes well for a moment only. */
    void tick(ServerPlayer p, Civ c) {
        boolean walks = !p.isPassenger() && !p.isCreative() && !p.isSpectator() && p.isAlive();
        Orbital on = walks ? this.orbital(p.position()) : null;
        if (on != null) {
            weightless(p, false);
            this.floating.remove(p.getUUID());
            on.walks(p);
            return;
        }
        weightless(p, walks);
        if (!walks) {
            this.floating.remove(p.getUUID());
            return;
        }
        int left = FLOAT - this.floating.merge(p.getUUID(), 1, Integer::sum);
        if (p.position().distanceTo(Orbit.SUN) < HOT && left % 10 == 0) {
            p.igniteForTicks(40);
            p.hurtServer(p.level(), p.damageSources().inFire(), 3);
        }
        if (left <= 0) {
            this.floating.remove(p.getUUID());
            p.invulnerableTime = 0;
            p.hurtServer(p.level(), p.damageSources().freeze(), Math.clamp(p.getHealth() - 1.0F, 0.0F, 8.0F)); // (before: nothing hurts who's changing worlds)
            p.clearFire();
            this.galaxy.toHome(p, c);
            Galaxy.say(p, "You can't live in space without a ship. You were brought home just in time", ChatFormatting.RED);
        } else if (left % 20 == 0) {
            p.sendOverlayMessage(Component.literal("You're floating in space! Right-click a ship to get in: " + left / 20 + "s").withStyle(ChatFormatting.RED));
        }
    }

    /** Someone leaves the galaxy in their ship: out here, next to which planet that was. */
    void remember(ServerPlayer p, CompoundTag flying) {
        Planet near = p.level() == this.level() ? this.near(p.position(), 60) : null;
        if (near != null) {
            Vec3 off = p.position().subtract(this.at(near));
            flying.putInt("near", near.id);
            flying.putDouble("dx", off.x);
            flying.putDouble("dy", off.y);
            flying.putDouble("dz", off.z);
        }
    }

    /** They're back: the planet they were next to has moved on, so they are next to it again. Never in a planet or the sun. */
    void backTo(ServerPlayer p, CompoundTag flying) {
        if (p.level() != this.level()) {
            return;
        }
        Vec3 at = p.position();
        Planet near = this.galaxy.planet(flying.getIntOr("near", -1));
        if (near != null && !near.destroyed) {
            at = this.at(near).add(flying.getDoubleOr("dx", 0), flying.getDoubleOr("dy", 0), flying.getDoubleOr("dz", 0));
        }
        Planet in = this.near(at, 12);
        if (in != null) {
            at = away(at, this.at(in), this.radius(in) + 16);
        }
        if (at.distanceTo(Orbit.SUN) < WARM) {
            at = away(at, Orbit.SUN, WARM + 5);
        }
        if (at.distanceToSqr(p.position()) > 0.1) {
            SubServers.teleportTo(p, this.level(), at, p.getYRot(), p.getXRot());
        }
    }

    private static Vec3 away(Vec3 at, Vec3 from, double least) {
        Vec3 out = at.subtract(from);
        return from.add((out.lengthSqr() < 0.01 ? new Vec3(0, 1, 0) : out.normalize()).scale(least));
    }

    /** The server stops: ships with nobody in them are taken in, so they're at home after it. */
    void closing() {
        for (Rig rig : Rig.all()) {
            if (rig.root.level() == this.level() && rig.players().isEmpty() && this.orbital(rig.middle()) == null && !Vessels.zone(this.level(), rig.position())) { // (in a hangar they stay)
                this.galaxy.hangar.take(rig);
            }
        }
        this.galaxy.hangar.stopping();
    }

    /** How close to the sun's middle someone is told to turn around. */
    static final double WARM = HOT + 18;
    /** How long a ship drifts around with nobody in it or near it. */
    private static final int ALONE = 600;
    private static final double TOP = 246;
    private static final double BOTTOM = 10;

    /** The end of the known world: a good way past the last planet's orbit. */
    double edge() {
        return this.galaxy.planets().stream().mapToDouble(p -> this.orbit(p).distance()).max().orElse(Orbit.FIRST) + 150;
    }

    /** Nobody in it: it waits a moment for someone to get back in, then it's taken in. False when it's gone. */
    private boolean empty(Rig rig) {
        this.galaxy.hangar.adrift(rig);
        boolean someone = this.level().players().stream().anyMatch(p -> !p.isSpectator() && p.distanceToSqr(rig.position()) < 64 * 64);
        rig.alone = someone ? 0 : rig.alone + 1;
        if (rig.alone >= ALONE) {
            this.galaxy.hangar.take(rig);
            return false;
        }
        return true;
    }

    /** Too close to the sun: first a warning, then its hull melts. False when it did. */
    private boolean burns(Rig rig, double far) {
        int now = this.galaxy.server.getTickCount();
        if (now % 20 == 0 && !rig.players().isEmpty()) {
            rig.note(far < HOT ? "Your ship is melting! Fly away from the sun" : "It's getting hot: don't fly closer to the sun");
            this.level().playSound(null, rig.root.getX(), rig.root.getY(), rig.root.getZ(), far < HOT ? SoundEvents.FIRE_EXTINGUISH : SoundEvents.NOTE_BLOCK_BIT.value(), SoundSource.PLAYERS, 1.0F, far < HOT ? 0.8F : 1.6F);
        }
        if (far < HOT) {
            Vec3 at = rig.middle();
            this.level().sendParticles(ParticleTypes.FLAME, true, false, at.x, at.y, at.z, 8, rig.type.half * 0.6, rig.height() * 0.4, rig.type.half * 0.6, 0.03);
            if (now % 10 == 0) {
                rig.hurt(3 + (float) ((HOT - far) / (HOT - SUN_RADIUS) * 9), null);
                return !rig.root.isRemoved();
            }
        }
        return true;
    }

    /** What a ship meets out here: a planet or the station it can fly into. False when it's in another world now. */
    boolean tick(Rig rig) {
        Vec3 at = rig.middle();
        if (Vessels.zone(this.level(), at)) {
            rig.alone = 0;
            return true; // in the hangar of a ship, far from everything out here
        }
        List<ServerPlayer> crew = rig.players();
        if (rig.type == RigType.EXPLORER) {
            SpaceProgram.leash(this.galaxy, rig);
        } else if (!SpaceProgram.tickWarp(this.galaxy, rig)) {
            return false;
        }
        if (this.orbital(at) != null) {
            rig.alone = 0;
            if (this.clock % 20 == 0) {
                Orbital.service(rig);
            }
            return true;
        }
        if (crew.isEmpty()) {
            if (!this.empty(rig)) {
                return false;
            }
        } else {
            rig.alone = 0;
        }
        double sun = at.distanceTo(Orbit.SUN);
        if (sun < WARM && !this.burns(rig, sun)) {
            return false;
        }
        Planet near = this.near(at, 60);
        if (near != null && rig.holds() <= 0) {
            // close to a planet everything goes along with it
            Vec3 ball = this.at(near);
            double gap = ball.distanceTo(at) - this.radius(near);
            rig.moveTo(rig.position().add(ball.subtract(this.at(near, this.clock - 1)).scale(Math.clamp((60 - gap) / 20, 0.0, 1.0))));
            if (gap < rig.type.half + 1) {
                String no = crew.isEmpty() ? "" : this.refuse(rig, near);
                if (no == null) {
                    this.land(rig, near);
                    return false;
                }
                this.push(rig, ball, this.radius(near), no);
            }
        }
        Vec3 deck = this.station();
        if (rig.holds() <= 0 && deck.distanceTo(at) < STATION_RADIUS + rig.type.half + 1) {
            if (!crew.isEmpty() && rig.type != RigType.EXPLORER) {
                this.dock(rig);
                return false;
            }
            this.push(rig, deck, STATION_RADIUS, crew.isEmpty() ? "" : "This rocket can't dock here: it only goes back to its planet");
        }
        if (sun < SUN_RADIUS + rig.type.half + 2) {
            this.push(rig, Orbit.SUN, SUN_RADIUS + 2, "");
        }
        double edge = this.edge();
        double out = at.horizontalDistance();
        if (out > edge || at.y > TOP || at.y < BOTTOM) {
            double in = Math.min(1, edge / Math.max(1, out));
            rig.moveTo(new Vec3(at.x * in, Math.clamp(at.y, BOTTOM, TOP) - rig.height() / 2, at.z * in));
            rig.velocity = rig.velocity.scale(0.5);
            if (!crew.isEmpty()) {
                rig.note(out > edge ? "There's nothing further out: turn around" : "The planets are all " + (at.y > TOP ? "below" : "above") + " you");
            }
        }
        return true;
    }

    /** Away from a ball it can't go into. */
    private void push(Rig rig, Vec3 ball, double size, String why) {
        Vec3 out = rig.middle().subtract(ball);
        out = out.lengthSqr() < 0.01 ? new Vec3(0, 1, 0) : out.normalize();
        rig.moveTo(ball.add(out.scale(size + rig.type.half + 4)).subtract(0, rig.height() / 2, 0));
        rig.velocity = out.scale(0.8);
        if (!why.isEmpty()) {
            rig.note(why);
        }
        for (ServerPlayer p : why.isEmpty() ? List.<ServerPlayer>of() : rig.players()) {
            p.level().playSound(null, p.blockPosition(), SoundEvents.BEACON_POWER_SELECT, SoundSource.PLAYERS, 1.0F, 1.6F);
        }
    }
}
