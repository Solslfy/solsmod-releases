package dev.stone.solsmod.galaxy;

import dev.stone.solsmod.sub.SubServers;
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
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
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
    /** How many ticks someone has been out here without a ship. */
    private final Map<UUID, Integer> floating = new HashMap<>();
    /** How many of those they can take. */
    private static final int FLOAT = 300;

    SolarSystem(Galaxy galaxy) {
        this.galaxy = galaxy;
        this.station = Orbit.station(galaxy.seed);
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
    }

    /** After the planets are read. Those from before there was a solar system get the free places around the sun, the oldest first. */
    void load(CompoundTag t) {
        this.clock = t.getLongOr("space_clock", 0L);
        this.galaxy.planets().forEach(this::place);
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

    private Orbit orbit(int slot) {
        return this.orbits.computeIfAbsent(slot, s -> Orbit.of(s, this.galaxy.seed));
    }

    Orbit orbit(Planet p) {
        return this.orbit(p.orbit);
    }

    /** The middle of its ball right now (server side, saved clock, the same for everyone). */
    Vec3 at(Planet p) {
        return this.at(p, this.clock);
    }

    Vec3 at(Planet p, double clock) {
        return this.orbit(p).at(clock);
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
        Vec3 ball = from == null ? this.station() : this.at(from);
        double size = from == null ? STATION_RADIUS : this.radius(from);
        rig.travel(this.level(), ball.add(out.scale(size + 9 + rig.type.half)), out.scale(Math.max(0.5, Math.min(1.2, rig.velocity.length()))), rig.root.getYRot(), rig.root.getXRot());
        this.arrive(rig, "Space", from == null ? "The station is behind you" : from.name + " is behind you");
    }

    /** From space into that planet's sky, with everyone in it. */
    void land(Rig rig, Planet to) {
        this.enter(rig, to.center(), to.skyRadius(), this.at(to));
        this.arrive(rig, to.name, to.owner == null ? "Nobody's planet" : this.galaxy.ownerName(to) + "'s planet");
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
            Vec3 way = at.subtract(p.getEyePosition());
            Vec3 there = way.length() < 90 ? at : p.getEyePosition().add(way.normalize().scale(90));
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
    }

    /** Someone who's out here. On foot that goes well for a moment only. */
    void tick(ServerPlayer p, Civ c) {
        boolean walks = !p.isPassenger() && !p.isCreative() && !p.isSpectator() && p.isAlive();
        if (!walks) {
            this.floating.remove(p.getUUID());
            return;
        }
        int left = FLOAT - this.floating.merge(p.getUUID(), 1, Integer::sum);
        if (left <= 0) {
            this.floating.remove(p.getUUID());
            this.galaxy.toHome(p, c);
            p.hurtServer(p.level(), p.damageSources().freeze(), Math.clamp(p.getHealth() - 1.0F, 0.0F, 8.0F));
            Galaxy.say(p, "You can't live in space without a ship. You were brought home just in time", ChatFormatting.RED);
        } else if (left % 20 == 0) {
            p.sendOverlayMessage(Component.literal("You're floating in space! Right-click a ship to get in: " + left / 20 + "s").withStyle(ChatFormatting.RED));
        }
    }

    /** What a ship meets out here: a planet or the station it can fly into. False when it's in another world now. */
    boolean tick(Rig rig) {
        Vec3 at = rig.middle();
        List<ServerPlayer> crew = rig.players();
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
            if (!crew.isEmpty()) {
                this.dock(rig);
                return false;
            }
            this.push(rig, deck, STATION_RADIUS, "");
        }
        if (at.distanceTo(Orbit.SUN) < SUN_RADIUS + rig.type.half + 2) {
            this.push(rig, Orbit.SUN, SUN_RADIUS + 2, "");
        }
        return true;
    }

    /** Away from a ball it can't go into. */
    private void push(Rig rig, Vec3 ball, double size, String why) {
        Vec3 out = rig.middle().subtract(ball);
        out = out.lengthSqr() < 0.01 ? new Vec3(0, 1, 0) : out.normalize();
        rig.moveTo(ball.add(out.scale(size + rig.type.half + 4)).subtract(0, rig.type.height / 2, 0));
        rig.velocity = out.scale(0.8);
        for (ServerPlayer p : why.isEmpty() ? List.<ServerPlayer>of() : rig.players()) {
            p.sendOverlayMessage(Component.literal(why).withStyle(ChatFormatting.AQUA));
            p.level().playSound(null, p.blockPosition(), SoundEvents.BEACON_POWER_SELECT, SoundSource.PLAYERS, 1.0F, 1.6F);
        }
    }
}
