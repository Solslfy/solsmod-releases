package dev.stone.solsmod.galaxy;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * What the Planet Cracker looks like from outside, and where shots hit it. Its middle is 0, the bow is at +z: a long spine
 * with the hangar and the engines at the back, a bridge tower on top, and a great open ring in front whose claws bring the
 * light together in one spot.
 */
final class CrackerHull {
    /** Where the light comes together: its weak spot. */
    static final Vec3 FOCUS = new Vec3(0, 0, 30);
    /** Where you fly in, and how wide that is. */
    static final Vec3 MOUTH = new Vec3(0, -1.5, -26);
    static final double MOUTH_SIZE = 6;
    /** Where the pilot sits, in the dome on the tower. */
    static final Vec3 HELM = new Vec3(0, 11.9, -10);
    static final List<Vec3> TURRETS = List.of(new Vec3(0, 3.7, 4), new Vec3(0, -3.7, 4), new Vec3(6.5, 4.4, -16), new Vec3(-6.5, 4.4, -16), new Vec3(6.5, -6.4, -16), new Vec3(-6.5, -6.4, -16));

    /** What each building stage adds. The first is the bare frame. */
    private static List<List<Models.Part>> stages() {
        List<List<Models.Part>> out = new ArrayList<>();
        List<Models.Part> frame = new ArrayList<>();
        frame.add(Models.box("polished_deepslate", 0, 0, -2, 4.6, 4.6, 40));
        for (int i = 0; i < 4; i++) {
            double a = Math.PI / 2 * i + Math.PI / 4;
            frame.add(Models.beam("black_concrete", Math.sin(a) * 2, Math.cos(a) * 2, 7, Math.sin(a) * 13.4, Math.cos(a) * 13.4, 14, 1.5));
        }
        out.add(frame);

        List<Models.Part> hull = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            double a = Math.PI / 4 * i;
            Models.Part ring = Models.turned("gray_concrete", Math.sin(a) * 14, Math.cos(a) * 14, 14, 11.9, 3.6, 5, 0, 0, -45 * i);
            hull.add(ring);
            if (i % 2 == 0) {
                hull.add(Models.on(ring, "light_gray_concrete", 0, 0.2, 0, 7, 3.7, 5.5));
            }
        }
        hull.add(Models.box("gray_concrete", 0, 2.6, -3, 5.6, 0.9, 32));
        hull.add(Models.box("gray_concrete", 0, -2.6, -3, 5.6, 0.9, 32));
        hull.add(Models.box("polished_deepslate", 0, -1, -17, 16, 10, 14));
        hull.add(Models.box("gray_concrete", 0, -1, -17, 17, 3, 12));
        out.add(hull);

        List<Models.Part> engines = new ArrayList<>();
        Models.pair(engines, Models.box("gray_concrete", 12, -1, -17, 5, 5, 13));
        Models.pair(engines, Models.turned("black_concrete", 12, -1, -17, 5, 5, 12.4, 0, 0, 45));
        Models.pair(engines, Models.box("sea_lantern", 12, -1, -23.6, 3.4, 3.4, 0.6));
        out.add(engines);

        List<Models.Part> reactor = new ArrayList<>();
        Models.pair(reactor, Models.box("redstone_block", 2.35, 0, -1, 0.3, 0.7, 30));
        Models.barrel(reactor, "obsidian", 0, 0, 17, 7, 6);
        out.add(reactor);

        List<Models.Part> bridge = new ArrayList<>();
        bridge.add(Models.box("gray_concrete", 0, 6, -10, 6, 7, 9));
        bridge.add(Models.box("light_gray_concrete", 0, 9.8, -10, 9, 2, 7.4));
        bridge.add(Models.box("sea_lantern", 0, 9.9, -6.4, 8.2, 0.7, 0.5));
        bridge.add(Models.box("light_blue_stained_glass", 0, 12.4, -10, 3.6, 2.8, 3.6));
        bridge.add(Models.box("black_concrete", 0, -1.5, -23.9, 12, 6, 0.5));
        bridge.add(Models.box("light_blue_stained_glass", 0, -1.5, -24.3, 10.4, 5, 0.5));
        bridge.add(Models.box("sea_lantern", 0, 1.7, -24.2, 11, 0.4, 0.5));
        for (Vec3 t : TURRETS) {
            bridge.add(Models.box("light_gray_concrete", t.x, t.y, t.z, 1.8, 1.4, 1.8));
        }
        out.add(bridge);

        List<Models.Part> weapon = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            double a = Math.PI / 2 * i;
            weapon.add(Models.beam("black_concrete", Math.sin(a) * 13, Math.cos(a) * 13, 16, Math.sin(a) * 4, Math.cos(a) * 4, 28, 2.1));
            weapon.add(Models.box("redstone_block", Math.sin(a) * 3.7, Math.cos(a) * 3.7, 28.4, 1.2, 1.2, 1.2));
        }
        weapon.add(Models.box("magma_block", 0, 0, 20.4, 3.4, 3.4, 1.4));
        out.add(weapon);
        return out;
    }

    /** What stands there after so many stages. */
    static final List<List<Models.Part>> MODELS = new ArrayList<>();
    /** The same for who's too far away to see it all: a small ship of a few pieces. */
    static final List<Models.Part> FAR = List.of(Models.box("polished_deepslate", 0, 0, -4, 5, 5, 38), Models.box("gray_concrete", 0, -1, -17, 26, 7, 13), Models.box("gray_concrete", 0, 7, -10, 7, 9, 8),
        Models.box("gray_concrete", 0, 14, 14, 26, 4, 5), Models.box("gray_concrete", 0, -14, 14, 26, 4, 5), Models.box("gray_concrete", 13, 0, 14, 4, 26, 5), Models.box("gray_concrete", -13, 0, 14, 4, 26, 5),
        Models.box("sea_lantern", 0, -1, -23.8, 20, 4, 0.6), Models.box("redstone_block", 0, 0, 20, 2.4, 2.4, 13));

    static {
        List<Models.Part> all = new ArrayList<>();
        for (List<Models.Part> stage : stages()) {
            all.addAll(stage);
            MODELS.add(List.copyOf(all));
        }
    }

    // ------------------------------------------------------------------ hitting it

    record Shape(String part, AABB box) {
    }

    static final String HULL = "hull";
    static final String WEAPON = "focus";
    static final String TURRET = "turret";
    private static final List<Shape> SHAPES = new ArrayList<>();

    private static AABB around(double x, double y, double z, double w, double h, double d) {
        return new AABB(x - w / 2, y - h / 2, z - d / 2, x + w / 2, y + h / 2, z + d / 2);
    }

    static {
        for (int i = 0; i < TURRETS.size(); i++) {
            Vec3 t = TURRETS.get(i);
            SHAPES.add(new Shape(TURRET + i, around(t.x, t.y, t.z, 2.6, 2.4, 2.6)));
        }
        SHAPES.add(new Shape(WEAPON, around(FOCUS.x, FOCUS.y, FOCUS.z, 7, 7, 6)));
        SHAPES.add(new Shape(HULL, around(0, 0, -2, 5.6, 6.2, 40)));
        SHAPES.add(new Shape(HULL, around(0, -1, -17, 17, 10, 14)));
        SHAPES.add(new Shape(HULL, around(12, -1, -17, 6, 6, 13.5)));
        SHAPES.add(new Shape(HULL, around(-12, -1, -17, 6, 6, 13.5)));
        SHAPES.add(new Shape(HULL, around(0, 7.5, -10, 9, 10, 9)));
        for (int i = 0; i < 8; i++) {
            double a = Math.PI / 4 * i;
            double w = i % 4 == 0 ? 12 : i % 2 == 0 ? 4 : 9;
            double h = i % 4 == 0 ? 4 : i % 2 == 0 ? 12 : 9;
            SHAPES.add(new Shape(HULL, around(Math.sin(a) * 14, Math.cos(a) * 14, 14, w, h, 5)));
        }
        for (int i = 0; i < 4; i++) {
            double a = Math.PI / 2 * i;
            SHAPES.add(new Shape(HULL, around(Math.sin(a) * 8.5, Math.cos(a) * 8.5, 22, i % 2 == 0 ? 3 : 10, i % 2 == 0 ? 10 : 3, 12)));
        }
    }

    record Found(String part, Vec3 at) {
    }

    /** The first thing a line hits, both ends as in the model. */
    static Found hit(Vec3 from, Vec3 to) {
        Found best = null;
        for (Shape s : SHAPES) {
            Vec3 at = s.box.contains(from) ? from : s.box.clip(from, to).orElse(null);
            if (at != null && (best == null || at.distanceToSqr(from) < best.at.distanceToSqr(from))) {
                best = new Found(s.part, at);
            }
        }
        return best;
    }

    /** Is something of this size, here, in the hull? */
    static boolean touches(Vec3 at, double half) {
        return SHAPES.stream().anyMatch(s -> s.box.inflate(half).contains(at));
    }

    private CrackerHull() {
    }
}
