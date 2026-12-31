package dev.stone.solsmod.galaxy;

import dev.stone.solsmod.sub.SubServers;
import dev.stone.solsmod.sub.Vanish;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * The way to space: a Launch Pad, then the Explorer Rocket's flight with a countdown, a stage that falls off and a
 * parachute, and only then ships that go anywhere (`Civ.program`). Later on, better engines for those ships.
 */
final class SpaceProgram {
    /** What the Explorer Rocket is doing. Saved with it (`Rig.more`), so it goes on after a restart. */
    private static final int STANDS = 0;
    private static final int COUNTS = 1;
    private static final int CLIMBS = 2;
    private static final int IN_SPACE = 3;
    private static final int FALLS = 4;
    private static final int COUNTDOWN = 200;
    /** How far from its planet the rocket gets, and what a flight needs at least. */
    private static final double LEASH = 45;
    private static final int FUEL = 30;
    /** How long a jump charges, how long the engine rests after it (in ticks), and what it uses. */
    private static final int CHARGE = 60;
    private static final int REST = 600;
    private static final int WARP_FUEL = 20;
    /** Without its first stage it's this high, and its pilot sits this high in it. */
    static final double HEIGHT = 3.1;
    static final double LIFT = 0.42;

    private static final class Falling {
        Entity prop;
        Vec3 pos;
        double speed;
        int age;
    }

    private static final List<Falling> FALLING = new ArrayList<>();

    // ------------------------------------------------------------------ the Explorer Rocket

    private static int stage(Rig rig) {
        return rig.more.getIntOr("stage", STANDS);
    }

    private static void stage(Rig rig, int stage) {
        rig.more.putInt("stage", stage);
        rig.changed();
    }

    /** It's in the world again, after its pilot left, a restart or being packed up: standing still is no reason to give up a flight, and no jump goes on. */
    static void wakes(CompoundTag more) {
        if (more.getIntOr("stage", STANDS) == CLIMBS) {
            more.remove("time");
        }
        noJump(more);
    }

    /** Whatever the Warp Drive was charging for is off. */
    static void noJump(CompoundTag more) {
        more.remove("warping");
        more.remove("warp_to");
    }

    /** Is only its capsule left? */
    static boolean capsule(Rig rig) {
        return rig.type == RigType.EXPLORER && rig.more.getBooleanOr("dropped", false);
    }

    /** What it looks like right now: with its tank or without, and with the parachute. */
    static List<Models.Part> look(Rig rig) {
        if (!capsule(rig)) {
            return rig.type.model;
        }
        List<Models.Part> parts = new ArrayList<>(rig.type.model.subList(0, Models.CAPSULE));
        if (stage(rig) == FALLS) {
            parts.addAll(Models.parachute());
        }
        return parts;
    }

    /** A flight is over (or was cut off): like a new one again, wherever it's put next. */
    static void ready(CompoundTag more) {
        more.remove("stage");
        more.remove("time");
        more.remove("dropped");
        more.remove("from");
        more.remove("x");
        more.remove("z");
    }

    private static Rig pad(ServerLevel level, Vec3 near, double within) {
        return Rig.all().stream().filter(r -> r.type == RigType.PAD && r.root.level() == level && r.position().distanceTo(near) <= within)
            .min(java.util.Comparator.comparingDouble(r -> r.position().distanceTo(near))).orElse(null);
    }

    /** Puts the rocket in the player's hand on the closest pad, whether they clicked that or the ground next to it. */
    static void put(ServerPlayer p, ItemStack held, Vec3 clicked) {
        ServerLevel level = p.level();
        Rig pad = pad(level, clicked, 7);
        if (pad == null) {
            say(p, "It needs a Launch Pad: build one, place it on your planet and use this on it");
            return;
        }
        Vec3 at = pad.position().add(0, 0.35, 0);
        double half = RigType.EXPLORER.half;
        AABB box = new AABB(at.x - half, at.y, at.z - half, at.x + half, at.y + RigType.EXPLORER.height, at.z + half);
        if (Rig.all().stream().anyMatch(r -> r != pad && r.root.level() == level && r.bounds(r.position()).intersects(box))) {
            say(p, "There's already something on this Launch Pad");
            return;
        }
        if (!level.noCollision(null, box) || covered(level, at)) {
            say(p, "Something is in the way above the Launch Pad: a rocket needs open sky");
            return;
        }
        CompoundTag state = Gear.state(held);
        if (state != null) {
            ready(state.getCompoundOrEmpty("more"));
        }
        Rig.place(level, RigType.EXPLORER, at, pad.root.getYRot(), p.getUUID(), state);
        held.consume(1, p);
        level.playSound(null, BlockPos.containing(at), SoundEvents.ANVIL_PLACE, SoundSource.BLOCKS, 0.6F, 1.2F);
        p.sendOverlayMessage(Component.literal("Right-click the rocket to get in").withStyle(ChatFormatting.GREEN));
    }

    private static boolean covered(ServerLevel level, Vec3 at) {
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (level.getHeight(Heightmap.Types.MOTION_BLOCKING, (int) Math.floor(at.x + dx * 0.8), (int) Math.floor(at.z + dz * 0.8)) > at.y + 1) {
                    return true;
                }
            }
        }
        return false;
    }

    /** One tick of the rocket on a planet: standing, counting down, going up or hanging under its parachute. Sets its speed. */
    static void fly(Rig rig, ServerPlayer pilot, Input in) {
        ServerLevel level = rig.level();
        Vec3 at = rig.position();
        int time = rig.more.getIntOr("time", 0);
        switch (stage(rig)) {
            case COUNTS -> {
                rig.velocity = Vec3.ZERO;
                if (pilot == null) {
                    stage(rig, STANDS);
                    return;
                }
                rig.more.putInt("time", --time);
                if (time % 20 == 0 && time > 0) {
                    title(rig, String.valueOf(time / 20), time > 100 ? "Sneak to get out" : "Hold on", ChatFormatting.GOLD);
                    level.playSound(null, at.x, at.y, at.z, SoundEvents.NOTE_BLOCK_BIT.value(), SoundSource.PLAYERS, 2.0F, time <= 60 ? 1.4F : 0.9F);
                }
                if (time < 60 && time % 2 == 0) {
                    level.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE, true, true, at.x, at.y + 0.2, at.z, 5, 1.2, 0.1, 1.2, 0.02);
                    level.sendParticles(ParticleTypes.FLAME, true, true, at.x, at.y + 0.2, at.z, 6, 0.3, 0.1, 0.3, 0.05);
                }
                if (time <= 0) {
                    stage(rig, CLIMBS);
                    title(rig, "Lift-off!", "", ChatFormatting.GOLD);
                    level.playSound(null, at.x, at.y, at.z, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.PLAYERS, 3.0F, 0.5F);
                    level.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE, true, true, at.x, at.y + 0.3, at.z, 60, 2.2, 0.2, 2.2, 0.06);
                }
            }
            case CLIMBS -> {
                if (pilot == null || time > 20 && rig.velocity.y <= 0) {
                    if (!capsule(rig)) {
                        drop(rig);
                    }
                    // nobody flies it any more (they died), or something was built over it: down again
                    stage(rig, FALLS);
                    rig.build();
                    return;
                }
                rig.velocity = new Vec3(0, Math.min(0.8, Math.max(0.02, rig.velocity.y) + 0.007), 0);
                rig.more.putInt("time", ++time);
                rig.fuel = Math.max(0, rig.fuel - 0.12F);
                level.sendParticles(ParticleTypes.FLAME, true, true, at.x, at.y, at.z, 10, 0.25, 0.3, 0.25, 0.04);
                level.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE, true, true, at.x, at.y - 0.8, at.z, 3, 0.3, 0.2, 0.3, 0.01);
                if (time % 8 == 0) {
                    level.playSound(null, at.x, at.y, at.z, SoundEvents.FIREWORK_ROCKET_LAUNCH, SoundSource.PLAYERS, 3.0F, 0.5F);
                }
                Planet under = Galaxy.of(level).cellPlanet(at.x, at.z);
                if (!capsule(rig) && (under == null || at.distanceTo(under.center()) > under.radius + 2)) {
                    drop(rig);
                }
            }
            case FALLS -> {
                Vec3 look = pilot == null ? Vec3.ZERO : pilot.getLookAngle().multiply(1, 0, 1);
                double steer = in.forward() && look.lengthSqr() > 1.0E-4 ? 0.2 : 0;
                Vec3 want = (steer == 0 ? Vec3.ZERO : look.normalize().scale(steer)).add(0, -0.34, 0);
                rig.velocity = rig.velocity.lerp(want, 0.1);
                boolean wet = !level.getFluidState(BlockPos.containing(at.add(0, -0.3, 0))).isEmpty();
                if (rig.landed(0.1) || wet) {
                    rig.velocity = Vec3.ZERO;
                    stage(rig, STANDS);
                    rig.build();
                    level.playSound(null, at.x, at.y, at.z, SoundEvents.WOOL_FALL, SoundSource.PLAYERS, 2.0F, 0.6F);
                    level.sendParticles(ParticleTypes.CLOUD, at.x, at.y + 0.3, at.z, 20, 0.8, 0.1, 0.8, 0.03);
                    title(rig, "Safe landing", "Sneak to get out", ChatFormatting.GREEN);
                } else if (pilot != null && level.getGameTime() % 10 == 0) {
                    pilot.sendOverlayMessage(Component.literal("Coming down by parachute. Hold W to steer").withStyle(ChatFormatting.AQUA));
                }
            }
            default -> {
                boolean wet = !level.getFluidState(BlockPos.containing(at.add(0, -0.3, 0))).isEmpty();
                rig.velocity = rig.landed(0.1) || wet ? Vec3.ZERO : new Vec3(0, -0.3, 0);
                if (pilot == null) {
                    return;
                }
                boolean flown = capsule(rig);
                if (in.jump() && rig.holds() <= 0 && time <= 0) {
                    rig.more.putInt("time", 20); // (Space is held down for a moment)
                    String no = flown || pad(level, at, 2) == null ? "It only starts from a Launch Pad: get out, pick it up (sneak and right-click) and put it on one"
                        : rig.fuel < FUEL && !pilot.isCreative() ? "It needs fuel first: right-click it with coal"
                        : covered(level, at.add(0, rig.height(), 0)) ? "Something is in the way above it: a rocket needs open sky" : null;
                    if (no != null) {
                        rig.note(no);
                        return;
                    }
                    stage(rig, COUNTS);
                    rig.more.putInt("time", COUNTDOWN);
                    Planet from = Galaxy.of(level).cellPlanet(at.x, at.z);
                    rig.more.putInt("from", from == null ? -1 : from.id);
                    rig.more.putInt("x", (int) Math.floor(at.x));
                    rig.more.putInt("z", (int) Math.floor(at.z));
                    title(rig, "10", "Sneak to get out", ChatFormatting.GOLD);
                } else if (time > 0) {
                    rig.more.putInt("time", time - 1);
                } else if (level.getGameTime() % 10 == 0) {
                    pilot.sendOverlayMessage(Component.literal(flown ? "Sneak to get out. On a Launch Pad it's ready to go again" : "Fuel " + Math.round(rig.fuel) + "%  Press Space to start the countdown").withStyle(ChatFormatting.AQUA));
                }
            }
        }
    }

    /** Can someone get out by sneaking? Not while it counts its last seconds, flies or hangs in the air. */
    static boolean letsOut(Rig rig) {
        return stage(rig) == STANDS && rig.level() == Galaxy.around(rig.level()).level() || stage(rig) == COUNTS && rig.more.getIntOr("time", 0) > 100;
    }

    /** The first stage is empty: it falls back to the ground. */
    private static void drop(Rig rig) {
        ServerLevel level = rig.level();
        Vec3 at = rig.position();
        rig.more.putBoolean("dropped", true); // (what's left stays where it is: its ground side is higher up from now on)
        rig.velocity = rig.velocity.scale(0.6);
        rig.changed();
        rig.build();
        Falling f = new Falling();
        f.pos = at;
        f.speed = 0.1;
        f.prop = Arms.prop(level, rig.type.model.subList(Models.CAPSULE, rig.type.model.size()), at, 4.0F, 2);
        FALLING.add(f);
        level.playSound(null, at.x, at.y, at.z, SoundEvents.PISTON_CONTRACT, SoundSource.PLAYERS, 3.0F, 0.6F);
        level.sendParticles(ParticleTypes.CLOUD, true, true, at.x, at.y + 3.4, at.z, 30, 0.5, 0.2, 0.5, 0.1);
        title(rig, "", "First stage away", ChatFormatting.AQUA);
    }

    static void tickAll() {
        for (Falling f : List.copyOf(FALLING)) {
            ServerLevel level = (ServerLevel) f.prop.level();
            f.speed = Math.max(-1.6, f.speed - 0.04);
            f.pos = f.pos.add(0.05, f.speed, 0.03);
            BlockPos under = BlockPos.containing(f.pos);
            if (f.prop.isRemoved() || ++f.age > 300 || !level.isLoaded(under) || !level.getBlockState(under).isAir() || f.pos.y < level.getMinY()) {
                level.sendParticles(ParticleTypes.EXPLOSION, true, true, f.pos.x, f.pos.y + 1, f.pos.z, 4, 0.8, 0.5, 0.8, 0);
                level.playSound(null, f.pos.x, f.pos.y, f.pos.z, SoundEvents.ANVIL_LAND, SoundSource.PLAYERS, 2.0F, 0.6F);
                Arms.removeProp(f.prop);
                FALLING.remove(f);
                continue;
            }
            f.prop.setPos(f.pos.x, f.pos.y, f.pos.z);
            if (f.age % 3 == 0) {
                level.sendParticles(ParticleTypes.SMOKE, true, true, f.pos.x, f.pos.y + 1, f.pos.z, 3, 0.3, 0.6, 0.3, 0.01);
            }
        }
    }

    static void clear() {
        FALLING.clear();
    }

    /** It just left its planet's sky. Whoever is in it for the first time has a space program from now on. */
    static void reached(Galaxy g, Rig rig) {
        if (rig.type == RigType.EXPLORER) {
            stage(rig, IN_SPACE);
        }
        for (ServerPlayer p : rig.players()) {
            Civ c = g.civ(p);
            if (c.program) {
                continue;
            }
            c.program = true;
            g.changed();
            Galaxy.title(p, "You're in space!", "Your first flight", ChatFormatting.GOLD);
            p.level().playSound(null, p.blockPosition(), SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, SoundSource.PLAYERS, 1.0F, 1.0F);
            Galaxy.say(p, "Look around: every ball is a planet, and they all go around the sun. This rocket only gets a little way from yours: fly back into it (W) and it comes down by parachute.", ChatFormatting.GREEN);
            Galaxy.say(p, "You can build ships that go anywhere now, and your own Orbital Station: /galaxy", ChatFormatting.YELLOW);
            if (!Vanish.is(p)) {
                g.announce(g.actor(c) + " made their first flight to space!", ChatFormatting.GOLD);
            }
        }
    }

    /** The planet it goes back to, or null when it can't (any more): then it may land on others. */
    static Planet from(Galaxy g, Rig rig) {
        Planet from = g.planet(rig.more.getIntOr("from", -1));
        return from == null || from.destroyed || g.closed(from)
            || g.shielded(from) && rig.players().stream().anyMatch(p -> !g.mayVisit(from, p)) ? null : from;
    }

    /** Back into a planet's sky: high above the pad it came from (or the middle), and down by parachute. */
    static void comeBack(Galaxy g, Rig rig, Planet to) {
        boolean home = to == from(g, rig);
        Vec3 middle = to.center();
        double x = home ? rig.more.getIntOr("x", (int) middle.x) + 0.5 : to.spawn().getX() + 0.5;
        double z = home ? rig.more.getIntOr("z", (int) middle.z) + 0.5 : to.spawn().getZ() + 0.5;
        double off = (x - middle.x) * (x - middle.x) + (z - middle.z) * (z - middle.z);
        double up = Math.sqrt(Math.max(100, to.skyRadius() * to.skyRadius() - off)) - 8;
        rig.more.putBoolean("dropped", true);
        stage(rig, FALLS);
        rig.travel(g.level(), new Vec3(x, middle.y + up, z), new Vec3(0, -0.34, 0), rig.root.getYRot(), 0);
    }

    /** The rocket out in space: it can't get far from its planet. */
    static void leash(Galaxy g, Rig rig) {
        Planet from = from(g, rig);
        if (from == null) {
            return;
        }
        Vec3 way = g.space.at(from).subtract(rig.middle());
        double gap = way.length() - g.space.radius(from);
        if (gap > LEASH) {
            rig.velocity = rig.velocity.add(way.normalize().scale(Math.min(0.6, (gap - LEASH) * 0.05)));
            if (g.server.getTickCount() % 40 == 0) {
                rig.note("This rocket can't get further from " + from.name + ". Fly back into it to land");
            }
        }
    }

    /** Why the rocket can't land there, or null: it only goes back to where it came from, while that's possible. */
    static String refuse(Galaxy g, Rig rig, Planet to) {
        Planet from = rig.type == RigType.EXPLORER ? from(g, rig) : null;
        return from == null || from == to ? null : "This rocket can only go back to " + from.name;
    }

    // ------------------------------------------------------------------ better engines

    static boolean ion(Rig rig) {
        return rig.more.getBooleanOr("ion", false);
    }

    static boolean warps(Rig rig) {
        return rig != null && rig.more.getBooleanOr("warp", false);
    }

    /** Builds an engine into the ship they right-clicked. */
    static void install(ServerPlayer p, Rig rig, ItemStack held, boolean mine) {
        Gear engine = Gear.of(held);
        String key = engine == Gear.ION_DRIVE ? "ion" : "warp";
        String no = rig.type == RigType.EXPLORER || !rig.type.flies ? "It only fits in a ship that flies from planet to planet"
            : !mine ? "That's not your ship" : rig.more.getBooleanOr(key, false) ? "This ship already has one" : null;
        if (no != null) {
            say(p, no);
            return;
        }
        rig.more.putBoolean(key, true);
        rig.changed();
        held.consume(1, p);
        Galaxy.around(rig.level()).hangar.secure(rig); // both right away: after a crash they'd have the engine in the ship or in their hand
        SubServers.savePlayer(p);
        p.level().playSound(null, p.blockPosition(), SoundEvents.SMITHING_TABLE_USE, SoundSource.PLAYERS, 1.0F, 1.0F);
        Galaxy.say(p, engine == Gear.ION_DRIVE ? "Ion Drive built in: in space this ship flies 1.6 times as fast on half the fuel"
            : "Warp Drive built in: in space, open /galaxy map and right-click a planet to jump there", ChatFormatting.GREEN);
    }

    /** Someone right-clicked this planet on their map. */
    static void warp(ServerPlayer p, Galaxy g, Planet to) {
        Rig rig = Rig.under(p);
        int rest = rig == null ? 0 : rig.more.getIntOr("rest", 0);
        String no = rig == null || rig.pilot() != p ? "You have to fly a ship to do that" : !warps(rig) ? "This ship has no Warp Drive: the workshop builds one in the Quantum Age"
            : p.level() != g.space.level() ? "Fly up into space first" : to.destroyed ? "Only rubble is left of " + to.name
            : rig.more.getIntOr("warping", 0) > 0 ? "It's already charging" : rest > 0 ? "The Warp Drive has to cool down: " + (rest + 19) / 20 + " more seconds"
            : rig.fuel < WARP_FUEL && !p.isCreative() ? "A jump needs " + WARP_FUEL + "% fuel" : null;
        if (no != null) {
            say(p, no);
            return;
        }
        rig.more.putInt("warping", CHARGE);
        rig.more.putInt("warp_to", to.id);
    }

    /** Charging, jumping and cooling down. False when the ship jumped just now. */
    static boolean tickWarp(Galaxy g, Rig rig) {
        int rest = rig.more.getIntOr("rest", 0);
        if (rest > 0) {
            rig.more.putInt("rest", rest - 1);
        }
        int left = rig.more.getIntOr("warping", 0);
        if (left <= 0) {
            return true;
        }
        Planet to = g.planet(rig.more.getIntOr("warp_to", -1));
        ServerPlayer pilot = rig.pilot();
        if (pilot == null || to == null || to.destroyed) {
            noJump(rig.more);
            return true;
        }
        Vec3 at = rig.middle();
        rig.more.putInt("warping", --left);
        if (left > 0) {
            if (left % 20 == 19) {
                rig.note("Jumping to " + to.name + " in " + (left / 20 + 1));
                rig.level().playSound(null, at.x, at.y, at.z, SoundEvents.BEACON_POWER_SELECT, SoundSource.PLAYERS, 1.0F, 2.0F - left / 60.0F);
            }
            rig.level().sendParticles(ParticleTypes.PORTAL, true, false, at.x, at.y, at.z, 12, rig.type.half, 1, rig.type.half, 1.0);
            return true;
        }
        noJump(rig.more);
        if (rig.fuel < WARP_FUEL && !pilot.isCreative()) {
            say(pilot, "A jump needs " + WARP_FUEL + "% fuel"); // (it flew on while it charged)
            return true;
        }
        rig.more.putInt("rest", REST);
        if (!pilot.isCreative()) {
            rig.fuel = Math.max(0, rig.fuel - WARP_FUEL);
        }
        rig.level().sendParticles(ParticleTypes.REVERSE_PORTAL, true, true, at.x, at.y, at.z, 120, rig.type.half, 1.5, rig.type.half, 0.4);
        Vec3 ball = g.space.at(to);
        Vec3 out = at.subtract(ball);
        out = out.horizontalDistance() < 1 ? new Vec3(1, 0, 0) : new Vec3(out.x, 0, out.z).normalize();
        Vec3 there = ball.add(out.scale(g.space.radius(to) + 16 + rig.type.half));
        float yaw = (float) Math.toDegrees(Math.atan2(out.x, -out.z));
        rig.travel(rig.level(), there.subtract(0, rig.height() / 2, 0), out.scale(-0.1), yaw, 0);
        for (ServerPlayer p : rig.players()) {
            Galaxy.title(p, to.name, SolarSystem.upper(g.whose(to)), ChatFormatting.LIGHT_PURPLE);
            p.level().playSound(null, there.x, there.y, there.z, SoundEvents.ENDERMAN_TELEPORT, SoundSource.PLAYERS, 1.0F, 0.6F);
        }
        return false;
    }

    // ------------------------------------------------------------------ messages

    private static void say(ServerPlayer p, String text) {
        p.sendOverlayMessage(Component.literal(text).withStyle(ChatFormatting.RED));
        Galaxy.say(p, text, ChatFormatting.RED);
    }

    private static void title(Rig rig, String big, String small, ChatFormatting color) {
        rig.players().forEach(p -> Galaxy.title(p, big, small, color));
    }

    private SpaceProgram() {
    }
}
