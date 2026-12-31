package dev.stone.solsmod.galaxy;

import dev.stone.solsmod.sub.Vanish;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

/**
 * The Nuclear Reactor: burns Fuel Rods, and while it does every machine on its planet works twice as fast. It drinks
 * water. Without any it gets hot, warns for 90 seconds and then melts down. It only runs (and only gets hot) while its
 * owner is in the galaxy, so nobody comes back to a crater. What it has in it is saved on it, also when it's packed up.
 */
final class Reactor {
    /** How long a Fuel Rod and a full tank of water last, and how long it takes from dry to a meltdown. */
    static final int ROD = 20 * 60 * 5;
    static final int TANK = 20 * 60 * 10;
    static final int BUCKET = TANK / 2;
    static final int HOT = 20 * 90;
    private static final int COOLS = 5;
    private static final int MOST_RODS = 64;
    /** The crater of a meltdown, how far its radiation reaches, and for how long. */
    static final double CRATER = 7;
    static final double RADIATION = 26;
    static final int FADES = 20 * 60 * 12;
    /** How far away its alarm is heard and seen. */
    private static final double ALARM = 48;

    static boolean running(Rig rig) {
        return rig.more.getBooleanOr("on", false);
    }

    static int heat(Rig rig) {
        return rig.more.getIntOr("heat", 0);
    }

    /** Does a running reactor make this machine work twice as fast? */
    static boolean powers(Rig rig) {
        Galaxy g = Machines.boosted(rig.type) ? Galaxy.of(rig.level()) : null;
        Planet planet = g == null ? null : g.planetAt(rig.position());
        return planet != null && g.nuclear.powered(planet);
    }

    /** Its owner is away, so it stands still: nothing burns, heats up or cools down. */
    private static boolean asleep(Galaxy g, Planet planet) {
        ServerPlayer owner = g.online(planet.owner);
        return owner == null || Vanish.is(owner) || dev.stone.solsmod.sub.SubServers.waitsForLobby(owner);
    }

    static void work(Rig rig) {
        Galaxy g = Galaxy.of(rig.level());
        Planet planet = g == null ? null : g.planetAt(rig.position());
        if (planet == null || asleep(g, planet)) {
            return;
        }
        int rods = rig.more.getIntOr("rods", 0);
        int burn = rig.more.getIntOr("burn", 0);
        int water = rig.more.getIntOr("water", 0);
        int heat = heat(rig);
        boolean on = running(rig);
        if (rig.age() % 20 == 0) {
            if (rods == 0 && burn < 200) {
                rods += Machines.take(rig, s -> Gear.of(s) == Gear.FUEL_ROD, 1);
            }
            if (water <= TANK - BUCKET && Machines.take(rig, Reactor::water, 1) == 1) {
                water += BUCKET;
                rig.output(rig.level(), BlockPos.containing(rig.position()), new ItemStack(Items.BUCKET));
                splash(rig);
            }
            rig.changed();
        }
        if (!on && water > 0 && (burn > 0 || rods > 0)) {
            on = true;
            rig.level().playSound(null, rig.root.blockPosition(), SoundEvents.BEACON_ACTIVATE, SoundSource.BLOCKS, 1.0F, 0.6F);
        }
        if (on && burn == 0) {
            if (rods > 0) {
                rods--;
                burn = ROD;
            } else {
                on = false;
                rig.level().playSound(null, rig.root.blockPosition(), SoundEvents.BEACON_DEACTIVATE, SoundSource.BLOCKS, 1.0F, 0.6F);
                tell(g, planet, "Your Nuclear Reactor on " + planet.name + " is out of Fuel Rods, so it stopped", ChatFormatting.YELLOW);
            }
        }
        boolean dry = false;
        if (on) {
            burn--;
            dry = water == 0;
            water = Math.max(0, water - 1);
            g.nuclear.power(planet);
        }
        heat = dry ? heat + 1 : Math.max(0, heat - COOLS);
        rig.more.putInt("rods", rods);
        rig.more.putInt("burn", burn);
        rig.more.putInt("water", water);
        rig.more.putInt("heat", heat);
        rig.more.putBoolean("on", on);
        if (on) {
            looks(rig, heat);
        }
        if (on && water == 1200) {
            tell(g, planet, "Your Nuclear Reactor on " + planet.name + " has water for 1 more minute. Right-click it with a water bucket, or put one in the chest next to it", ChatFormatting.YELLOW);
        }
        if (dry) {
            alarm(rig, g, planet, heat);
            if (heat >= HOT) {
                meltdown(rig, g, planet);
            }
        }
    }

    private static boolean water(ItemStack s) {
        return s.is(Items.WATER_BUCKET) && Gear.of(s) == null;
    }

    private static void looks(Rig rig, int heat) {
        Vec3 at = rig.position();
        if (rig.age() % 8 == 0) {
            rig.level().sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE, at.x, at.y + 3.3, at.z, 2, 0.15, 0.05, 0.15, 0.01);
        }
        if (rig.age() % 80 == 0) {
            rig.level().playSound(null, at.x, at.y, at.z, SoundEvents.BEACON_AMBIENT, SoundSource.BLOCKS, 1.0F, 0.5F);
        }
        if (heat > 0 && rig.age() % 4 == 0) {
            float hot = heat / (float) HOT;
            rig.level().sendParticles(ParticleTypes.FLAME, at.x, at.y + 1.6, at.z, 1 + Math.round(hot * 8), 0.9, 0.9, 0.9, 0.02);
            rig.level().sendParticles(ParticleTypes.LARGE_SMOKE, at.x, at.y + 3.2, at.z, 1 + Math.round(hot * 5), 0.4, 0.2, 0.4, 0.03);
        }
    }

    private static void splash(Rig rig) {
        Vec3 at = rig.middle();
        rig.level().playSound(null, at.x, at.y, at.z, SoundEvents.BUCKET_EMPTY, SoundSource.BLOCKS, 1.0F, 1.0F);
        if (heat(rig) > 0) {
            rig.level().playSound(null, at.x, at.y, at.z, SoundEvents.LAVA_EXTINGUISH, SoundSource.BLOCKS, 1.0F, 0.8F);
            rig.level().sendParticles(ParticleTypes.CLOUD, at.x, at.y + 0.5, at.z, 40, 0.9, 0.9, 0.9, 0.05);
        }
    }

    private static void tell(Galaxy g, Planet planet, String text, ChatFormatting color) {
        ServerPlayer owner = g.online(planet.owner);
        if (owner != null) {
            Galaxy.say(owner, text, color);
        }
    }

    /** What to do is said every time: the planet's owner anywhere in the galaxy, and whoever is near it. */
    private static void alarm(Rig rig, Galaxy g, Planet planet, int heat) {
        int left = (HOT - heat) / 20;
        ServerPlayer owner = g.online(planet.owner);
        if (heat == 1 && owner != null) {
            Galaxy.title(owner, "Reactor overheating", left + " seconds until it melts down on " + planet.name, ChatFormatting.RED);
        }
        if (heat == 1 || heat % 600 == 0 && left > 0) {
            tell(g, planet, "Your Nuclear Reactor on " + planet.name + " is out of water and melts down in " + left + " seconds! Give it a water bucket, or right-click it to stop it", ChatFormatting.RED);
        }
        if (heat % 20 != 0) {
            return;
        }
        Vec3 at = rig.middle();
        rig.level().playSound(null, at.x, at.y, at.z, SoundEvents.NOTE_BLOCK_BIT.value(), SoundSource.BLOCKS, 3.0F, heat % 40 == 0 ? 0.7F : 1.0F);
        for (ServerPlayer p : g.level().players()) {
            if (p.position().distanceTo(at) < ALARM) {
                p.sendOverlayMessage(Component.literal("Reactor meltdown in " + left + " seconds! Water bucket, or right-click it to stop it").withStyle(ChatFormatting.RED));
            }
        }
    }

    /** Where it stood there's a crater now, with radiation around it. */
    private static void meltdown(Rig rig, Galaxy g, Planet planet) {
        if (!g.nuclear.nukes) {
            // an op turned craters off here: it only breaks down
            rig.more.putBoolean("on", false);
            rig.more.putInt("burn", 0);
            tell(g, planet, "Your Nuclear Reactor on " + planet.name + " burnt out its Fuel Rod and stopped. It needs water", ChatFormatting.RED);
            return;
        }
        Vec3 at = rig.position().add(0, 0.5, 0);
        g.nuclear.spend(rig.ship());
        rig.remove();
        g.nuclear.explode(planet, at, CRATER, null, RADIATION, FADES);
        g.announce("A Nuclear Reactor melted down on " + planet.name + "! Stay away from the green fog, or wear a Hazmat Suit", ChatFormatting.RED);
    }

    /** It was shot down. While it was running that's a meltdown too. */
    static boolean destroyed(Rig rig) {
        Galaxy g = Galaxy.of(rig.level());
        Planet planet = g == null ? null : g.planetAt(rig.position());
        if (planet == null || !running(rig) || asleep(g, planet) || !g.nuclear.nukes) {
            return false;
        }
        meltdown(rig, g, planet);
        return true;
    }

    /** Right-click: a water bucket or Fuel Rods go in, an overheating one is stopped, else it says how it is. */
    static void use(Rig rig, ServerPlayer p, ItemStack held) {
        Galaxy g = Galaxy.of(rig.level());
        Planet planet = g == null ? null : g.planetAt(rig.position());
        if (planet == null) {
            return;
        }
        int rods = rig.more.getIntOr("rods", 0);
        int water = rig.more.getIntOr("water", 0);
        if (water(held)) {
            if (water > TANK - 1200) {
                Galaxy.say(p, "Its water tank is full", ChatFormatting.YELLOW);
                return;
            }
            held.consume(1, p);
            if (!p.isCreative()) {
                Gear.give(p, new ItemStack(Items.BUCKET));
            }
            rig.more.putInt("water", Math.min(TANK, water + BUCKET));
            rig.changed();
            splash(rig);
        } else if (Gear.of(held) == Gear.FUEL_ROD) {
            int n = Math.min(held.getCount(), MOST_RODS - rods);
            held.consume(Math.max(0, n), p);
            rig.more.putInt("rods", rods + n);
            rig.changed();
            rig.level().playSound(null, rig.root.blockPosition(), SoundEvents.IRON_DOOR_OPEN, SoundSource.BLOCKS, 0.8F, 1.6F);
        } else if (running(rig) && heat(rig) > 0 && water == 0 && (g.lives(planet, p.getUUID()) || p.isCreative())) {
            rig.more.putBoolean("on", false);
            rig.changed();
            rig.level().playSound(null, rig.root.blockPosition(), SoundEvents.BEACON_DEACTIVATE, SoundSource.BLOCKS, 1.5F, 0.6F);
            Galaxy.say(p, "You stopped the reactor: it cools down now. It starts again when it gets water", ChatFormatting.GREEN);
            return;
        }
        state(rig, p, g, planet);
    }

    private static void state(Rig rig, ServerPlayer p, Galaxy g, Planet planet) {
        int rods = rig.more.getIntOr("rods", 0);
        int burn = rig.more.getIntOr("burn", 0);
        int water = rig.more.getIntOr("water", 0);
        boolean on = running(rig);
        boolean asleep = asleep(g, planet);
        Galaxy.say(p, "Nuclear Reactor: " + (asleep ? "asleep until its owner is back" : on ? "running, every machine on " + planet.name + " works twice as fast" : "off"), on && !asleep ? ChatFormatting.GREEN : ChatFormatting.GOLD);
        Galaxy.say(p, "Fuel: " + rods + (rods == 1 ? " rod" : " rods") + (burn > 0 ? " and " + time(burn) + " of the one that's burning" : "") + ". Water: " + water * 100 / TANK + "%" + (water > 0 ? ", enough for " + time(water) : ""), ChatFormatting.GRAY);
        String needs = water == 0 && rods + burn == 0 ? "a water bucket and Fuel Rods" : water <= TANK / 5 ? "a water bucket" : rods + burn == 0 ? "Fuel Rods" : null;
        if (needs != null) {
            Galaxy.say(p, "It needs " + needs + ": put " + (needs.contains("Rods") ? "them" : "it") + " in a chest next to it, or right-click it with " + (needs.contains("Rods") ? "them" : "it"), ChatFormatting.YELLOW);
        }
    }

    private static String time(int ticks) {
        return ticks < 1200 ? Math.max(1, ticks / 20) + " seconds" : ticks < 2400 ? "1 minute" : ticks / 1200 + " minutes";
    }

    private Reactor() {
    }
}
