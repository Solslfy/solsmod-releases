package dev.stone.solsmod.galaxy;

import java.util.Comparator;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/**
 * A planet's shield, to see: a bubble of glowing dots where its sky ends. Aqua for a new player's shield (nobody lands),
 * purple for a Shield Generator (nobody bombs or invades). Only particles, so vanilla players see it too and there's
 * nothing to save or clean up.
 */
final class ShieldDome {
    static final DustParticleOptions SHIELD = new DustParticleOptions(0x55FFFF, 4.0F);
    static final DustParticleOptions GENERATOR = new DustParticleOptions(0xC060FF, 4.0F);
    /** How many dots a bubble has, and how many ticks it takes to draw them all once (they glow for 32 or more). */
    private static final int DOTS = 800;
    private static final int TICKS = 32;
    /** Only the nearest few, so a galaxy full of new players doesn't flood anyone. */
    private static final int PLANETS = 4;
    private static final double RANGE = 600;
    private static final Vec3[] SPHERE = sphere();

    private ShieldDome() {
    }

    /** Dots spread evenly over a ball of radius 1 (a golden spiral). */
    private static Vec3[] sphere() {
        Vec3[] dots = new Vec3[DOTS];
        double turn = Math.PI * (3 - Math.sqrt(5));
        for (int i = 0; i < DOTS; i++) {
            double y = 1 - (i + 0.5) * 2 / DOTS;
            double flat = Math.sqrt(1 - y * y);
            dots[i] = new Vec3(Math.cos(turn * i) * flat, y, Math.sin(turn * i) * flat);
        }
        return dots;
    }

    /** This tick's share of the bubbles around the shielded planets near this player. */
    static void show(Galaxy g, ServerPlayer p, int now) {
        if (p.level() != g.level()) {
            return; // (out there `SkyView` draws them)
        }
        Vec3 at = p.position();
        for (Planet planet : g.planets().stream()
                .filter(x -> !x.destroyed && (x.generator != null || g.shielded(x)) && x.center().distanceToSqr(at) < RANGE * RANGE)
                .sorted(Comparator.comparingDouble(x -> x.center().distanceToSqr(at))).limit(PLANETS).toList()) {
            DustParticleOptions dust = g.shielded(planet) ? SHIELD : GENERATOR;
            Vec3 middle = planet.center();
            for (int i = now % TICKS; i < DOTS; i += TICKS) {
                Vec3 dot = middle.add(SPHERE[i].scale(planet.skyRadius()));
                // forced: seen from far away, and with particles turned down
                g.level().sendParticles(p, dust, true, true, dot.x, dot.y, dot.z, 1, 0, 0, 0, 0);
            }
        }
    }
}
