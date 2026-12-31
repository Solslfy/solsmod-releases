package dev.stone.solsmod.galaxy;

import com.mojang.math.Transformation;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Brightness;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.level.block.state.BlockState;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * What machines, vehicles and the fleet look like: vanilla blocks as display entities, stretched and turned, so
 * everyone sees them. The nose points to +z, y is up from the ground, and sizes are in blocks.
 */
final class Models {
    /** One stretched block: its middle, its size and how it's turned (degrees). `head` parts turn with a turret's aim. */
    record Part(String block, float x, float y, float z, float w, float h, float d, float yaw, float pitch, float roll, boolean head) {
        Part mirrored() {
            return new Part(this.block, -this.x, this.y, this.z, this.w, this.h, this.d, -this.yaw, this.pitch, -this.roll, this.head);
        }

        Part turning() {
            return new Part(this.block, this.x, this.y, this.z, this.w, this.h, this.d, this.yaw, this.pitch, this.roll, true);
        }
    }

    static Part box(String block, double x, double y, double z, double w, double h, double d) {
        return new Part(block, (float) x, (float) y, (float) z, (float) w, (float) h, (float) d, 0, 0, 0, false);
    }

    /** A block turned around all three axes. */
    static Part turned(String block, double x, double y, double z, double w, double h, double d, double yaw, double pitch, double roll) {
        return new Part(block, (float) x, (float) y, (float) z, (float) w, (float) h, (float) d, (float) yaw, (float) pitch, (float) roll, false);
    }

    /** The same part on both sides. */
    static void pair(List<Part> to, Part p) {
        to.add(p);
        to.add(p.mirrored());
    }

    /** A straight beam from one point to another. */
    static Part beam(String block, double x, double y, double z, double toX, double toY, double toZ, double thick) {
        double dx = toX - x;
        double dy = toY - y;
        double dz = toZ - z;
        double flat = Math.hypot(dx, dz);
        double yaw = flat < 1e-6 ? 0 : Math.toDegrees(Math.atan2(dx, dz));
        return turned(block, (x + toX) / 2, (y + toY) / 2, (z + toZ) / 2, thick, thick, Math.hypot(flat, dy), yaw, -Math.toDegrees(Math.atan2(dy, flat)), 0);
    }

    /** A piece fixed to another one: moved from its middle along its own sides, and turned the same way. */
    static Part on(Part base, String block, double right, double up, double forward, double w, double h, double d) {
        Vector3f at = turn(base).transform(new Vector3f((float) right, (float) up, (float) forward)).add(base.x(), base.y(), base.z());
        return new Part(block, at.x, at.y, at.z, (float) w, (float) h, (float) d, base.yaw(), base.pitch(), base.roll(), base.head());
    }

    /** A six-sided barrel lying along z, `across` from side to side. */
    static void barrel(List<Part> to, String block, double x, double y, double z, double across, double length) {
        for (int i = 0; i < 3; i++) {
            // a hair shorter each time, so the ends don't flicker through each other
            to.add(turned(block, x, y, z, across, across * 0.577, length - i * 0.012, 0, 0, i * 60 + 30));
        }
    }

    /** The same standing up. */
    static void column(List<Part> to, String block, double x, double y, double z, double across, double height) {
        for (int i = 0; i < 3; i++) {
            to.add(turned(block, x, y, z, across, height - i * 0.012, across * 0.577, i * 60, 0, 0));
        }
    }

    /**
     * A flat hull that narrows evenly from back to front: a beam along both edges, and boxes that fill the middle.
     * `half` is half its width there.
     */
    static void wedge(List<Part> to, String block, double y, double h, double back, double halfBack, double front, double halfFront, int fill) {
        double run = front - back;
        double angle = Math.atan2(halfBack - halfFront, run);
        double thick = halfFront * 2 * Math.cos(angle);
        double in = thick / 2;
        double length = Math.hypot(run, halfBack - halfFront);
        pair(to, turned(block, (halfBack + halfFront) / 2 - Math.cos(angle) * in, y, (back + front) / 2 - Math.sin(angle) * in, thick, h, length, -Math.toDegrees(angle), 0, 0));
        double step = run / (fill + 1);
        for (int i = 0; i < fill; i++) {
            double half = halfBack - (halfBack - halfFront) * (i + 1) / (fill + 1);
            to.add(box(block, 0, y, back + step * (i + 0.5), half * 2, h + 0.03, step + 0.01));
        }
        // the edges don't quite meet before the front
        to.add(box(block, 0, y, front - step * 0.75, halfFront * 2, h + 0.02, step / 2));
    }

    static List<Part> buggy() {
        List<Part> m = new ArrayList<>();
        m.add(box("gray_concrete", 0, 0.5, -0.1, 1.0, 0.16, 2.9));
        pair(m, box("orange_concrete", 0.55, 0.66, -0.4, 0.14, 0.24, 2.0));
        // the nose, with a stripe
        m.add(box("black_concrete", 0, 0.62, 1.15, 0.86, 0.3, 0.9));
        Part hood = turned("orange_concrete", 0, 0.86, 1.08, 1.0, 0.16, 1.15, 0, 13, 0);
        m.add(hood);
        m.add(on(hood, "white_concrete", 0, 0.02, 0, 0.24, 0.16, 1.16));
        m.add(box("black_concrete", 0, 0.5, 1.75, 1.3, 0.14, 0.12));
        pair(m, box("sea_lantern", 0.31, 0.66, 1.6, 0.2, 0.15, 0.1));
        // two seats
        m.add(box("black_concrete", 0, 0.66, -0.12, 0.64, 0.18, 0.6));
        m.add(turned("black_concrete", 0, 1.0, -0.48, 0.6, 0.72, 0.12, 0, -10, 0));
        m.add(box("black_concrete", 0, 0.62, -1.08, 0.64, 0.18, 0.56));
        // the engine at the back
        m.add(box("polished_deepslate", 0, 0.82, -1.6, 0.8, 0.5, 0.42));
        pair(m, beam("copper_block", 0.28, 0.9, -1.75, 0.34, 1.12, -2.05, 0.11));
        // the roll cage
        pair(m, beam("light_gray_concrete", 0.56, 0.7, 0.8, 0.5, 2.12, 0.2, 0.08));
        pair(m, box("light_gray_concrete", 0.5, 2.12, -0.55, 0.08, 0.08, 1.58));
        pair(m, beam("light_gray_concrete", 0.5, 2.12, -1.3, 0.56, 0.6, -1.7, 0.08));
        m.add(box("light_gray_concrete", 0, 2.12, 0.2, 1.0, 0.08, 0.08));
        m.add(box("light_gray_concrete", 0, 2.12, -1.3, 1.0, 0.08, 0.08));
        m.add(box("sea_lantern", 0, 2.2, 0.2, 0.66, 0.1, 0.1));
        for (int end = -1; end <= 1; end += 2) {
            // knobbly tyres, mudguards over them
            pair(m, box("black_concrete", 0.86, 0.42, end * 1.02, 0.36, 0.62, 0.62));
            pair(m, turned("black_concrete", 0.86, 0.42, end * 1.02, 0.34, 0.62, 0.62, 0, 45, 0));
            pair(m, turned("light_gray_concrete", 0.97, 0.42, end * 1.02, 0.2, 0.28, 0.28, 0, 45, 0));
            pair(m, turned("orange_concrete", 0.84, 0.94, end * 1.02, 0.42, 0.07, 0.72, 0, end * 8, 0));
        }
        return m;
    }

    static List<Part> tank() {
        List<Part> m = new ArrayList<>();
        // tracks that come up at both ends, with road wheels
        pair(m, box("black_concrete", 1.15, 0.5, 0, 0.58, 0.98, 3.3));
        for (int end = -1; end <= 1; end += 2) {
            pair(m, turned("black_concrete", 1.15, 0.56, end * 1.62, 0.56, 0.62, 0.62, 0, 45, 0));
        }
        for (int i = 0; i < 4; i++) {
            pair(m, turned("polished_andesite", 1.43, 0.4, -1.35 + i * 0.9, 0.08, 0.44, 0.44, 0, 45, 0));
        }
        pair(m, box("green_terracotta", 1.17, 1.06, -0.05, 0.72, 0.12, 4.0));
        pair(m, box("green_terracotta", 1.5, 0.92, -0.05, 0.07, 0.26, 3.6));
        // the hull, sloped at the front
        m.add(box("green_terracotta", 0, 0.8, -0.3, 1.74, 0.76, 3.5));
        Part slope = turned("green_terracotta", 0, 0.97, 1.65, 1.72, 0.26, 1.15, 0, 26, 0);
        m.add(slope);
        m.add(turned("green_terracotta", 0, 0.58, 1.75, 1.7, 0.26, 0.9, 0, -36, 0));
        pair(m, on(slope, "sea_lantern", 0.66, 0.16, 0.22, 0.2, 0.12, 0.14));
        m.add(box("polished_deepslate", 0, 1.2, -1.55, 1.3, 0.1, 0.8));
        pair(m, box("black_concrete", 0.6, 0.95, -2.12, 0.24, 0.24, 0.3));
        // the turret
        m.add(box("green_terracotta", 0, 1.6, -0.45, 1.4, 0.66, 1.5));
        pair(m, turned("green_terracotta", 0.72, 1.56, -0.45, 0.26, 0.66, 1.5, 0, 0, 16));
        pair(m, turned("green_terracotta", 0.42, 1.58, 0.42, 0.98, 0.58, 0.5, 26, 0, 0));
        m.add(box("gray_concrete", 0, 1.62, -1.4, 1.2, 0.44, 0.5));
        m.add(box("black_concrete", 0, 1.96, -0.25, 0.86, 0.1, 0.86));
        m.add(turned("gray_concrete", 0, 2.2, -0.85, 0.72, 0.08, 0.6, 0, -72, 0));
        m.add(box("black_concrete", -0.56, 2.45, -1.4, 0.04, 1.3, 0.04));
        m.add(box("redstone_block", 0.44, 1.8, 0.62, 0.2, 0.12, 0.2));
        // the gun
        m.add(box("gray_concrete", 0, 1.6, 0.78, 0.5, 0.44, 0.4));
        barrel(m, "gray_concrete", 0, 1.6, 2.0, 0.2, 2.4);
        m.add(box("green_terracotta", 0, 1.6, 1.4, 0.3, 0.3, 0.9));
        m.add(box("black_concrete", 0, 1.6, 3.2, 0.38, 0.26, 0.44));
        return m;
    }

    static List<Part> fighter() {
        List<Part> m = new ArrayList<>();
        // a slim body with a long nose
        m.add(box("smooth_quartz", 0, 0.95, -0.3, 0.86, 0.62, 3.3));
        m.add(turned("light_gray_concrete", 0, 0.9, -0.3, 0.72, 0.72, 3.2, 0, 0, 45));
        pair(m, turned("smooth_quartz", 0.21, 0.92, 2.1, 0.4, 0.46, 2.1, -6, 0, 0));
        Part top = turned("smooth_quartz", 0, 1.14, 1.75, 0.56, 0.24, 1.7, 0, 9, 0);
        m.add(top);
        m.add(on(top, "red_concrete", 0, 0.02, 0.1, 0.18, 0.24, 1.5));
        m.add(box("red_concrete", 0, 0.9, 3.25, 0.36, 0.32, 0.5));
        m.add(box("black_concrete", 0, 0.9, 3.75, 0.06, 0.06, 0.7));
        // the pilot's head is inside the canopy, and from inside it can't be seen
        m.add(turned("light_blue_stained_glass", 0, 1.76, 0.12, 0.7, 1.2, 1.5, 0, 14, 0));
        m.add(turned("gray_concrete", 0, 1.55, -1.2, 0.6, 0.8, 1.5, 0, -14, 0));
        // swept wings with a long gun on each tip
        Part wing = turned("smooth_quartz", 1.72, 1.4, -0.85, 2.7, 0.12, 1.2, 17, 0, 21);
        pair(m, wing);
        pair(m, on(wing, "red_concrete", 0.45, 0, 0, 0.5, 0.15, 1.22));
        pair(m, on(wing, "gray_concrete", -0.1, 0, -0.66, 2.3, 0.08, 0.3));
        pair(m, box("light_gray_concrete", 3.0, 1.94, -1.15, 0.32, 0.36, 1.4));
        pair(m, box("gray_concrete", 3.0, 1.97, 0.35, 0.16, 0.16, 2.0));
        pair(m, box("redstone_block", 3.0, 1.97, 1.4, 0.12, 0.12, 0.24));
        // engines
        for (int side = -1; side <= 1; side += 2) {
            barrel(m, "gray_concrete", side * 0.74, 0.95, -1.55, 0.66, 1.9);
        }
        pair(m, box("black_concrete", 0.74, 0.95, -0.6, 0.42, 0.34, 0.1));
        pair(m, box("shroomlight", 0.74, 0.95, -2.5, 0.44, 0.34, 0.1));
        // tail fins
        Part fin = turned("smooth_quartz", 0.82, 1.75, -2.0, 0.1, 1.2, 0.75, 0, -28, -20);
        pair(m, fin);
        pair(m, on(fin, "red_concrete", 0, 0.5, 0, 0.13, 0.24, 0.77));
        // skids
        pair(m, box("black_concrete", 0.5, 0.3, -0.4, 0.1, 0.5, 0.14));
        pair(m, box("black_concrete", 0.5, 0.06, -0.3, 0.18, 0.1, 1.3));
        return m;
    }

    static List<Part> dropship() {
        List<Part> m = new ArrayList<>();
        m.add(box("gray_concrete", 0, 1.35, -0.9, 2.5, 1.0, 5.6));
        pair(m, turned("gray_concrete", 1.1, 1.15, -0.9, 0.7, 0.7, 5.4, 0, 0, 45));
        m.add(box("light_gray_concrete", 0, 0.72, -0.9, 1.9, 0.3, 5.0));
        // the cabin: every head is inside all of these boxes (from inside a box can't be seen), and a row of windows below the eyes
        m.add(box("light_gray_concrete", 0, 2.35, -2.2, 2.3, 1.0, 3.4));
        m.add(box("light_gray_concrete", 0, 2.55, -2.2, 1.7, 1.2, 3.4));
        m.add(box("light_gray_concrete", 0, 2.45, -2.2, 2.0, 1.1, 3.4));
        pair(m, box("black_concrete", 1.15, 2.36, -2.1, 0.06, 0.4, 2.7));
        for (int i = 0; i < 3; i++) {
            pair(m, box("sea_lantern", 1.17, 2.36, -3.0 + i * 0.9, 0.06, 0.26, 0.5));
        }
        // the pilot's head is inside the cockpit glass, and from inside it can't be seen
        m.add(turned("light_blue_stained_glass", 0, 2.35, 0.4, 1.8, 1.3, 2.0, 0, 14, 0));
        // the nose
        Part nose = turned("light_gray_concrete", 0, 1.52, 2.4, 2.2, 0.6, 1.9, 0, 17, 0);
        m.add(nose);
        m.add(on(nose, "red_concrete", 0, 0.02, -0.35, 2.24, 0.6, 0.3));
        m.add(turned("gray_concrete", 0, 1.08, 2.3, 2.1, 0.5, 1.9, 0, -10, 0));
        m.add(box("black_concrete", 0, 1.2, 3.25, 1.7, 0.36, 0.3));
        pair(m, box("sea_lantern", 0.6, 1.2, 3.42, 0.34, 0.16, 0.06));
        // stub wings with an engine on each
        Part wing = turned("gray_concrete", 2.3, 1.85, -1.3, 2.4, 0.2, 1.9, 6, 0, 9);
        pair(m, wing);
        pair(m, on(wing, "red_concrete", 0, 0.01, 0.6, 2.2, 0.21, 0.24));
        for (int side = -1; side <= 1; side += 2) {
            barrel(m, "light_gray_concrete", side * 3.75, 2.05, -1.3, 1.1, 2.7);
        }
        pair(m, box("black_concrete", 3.75, 2.05, 0.05, 0.74, 0.6, 0.1));
        pair(m, box("shroomlight", 3.75, 2.05, -2.66, 0.7, 0.56, 0.1));
        // the tail
        Part fin = turned("gray_concrete", 0.95, 3.45, -3.6, 0.16, 1.3, 1.0, 0, -24, -16);
        pair(m, fin);
        pair(m, on(fin, "red_concrete", 0, 0.55, 0, 0.19, 0.24, 1.02));
        m.add(turned("polished_deepslate", 0, 1.75, -3.85, 1.7, 1.7, 0.14, 0, 10, 0));
        pair(m, box("shroomlight", 0.72, 1.05, -3.72, 0.6, 0.36, 0.1));
        // landing gear
        for (int end = -1; end <= 1; end += 2) {
            pair(m, beam("black_concrete", 0.8, 0.7, -0.8 + end * 1.8, 1.1, 0.1, -0.8 + end * 2.0, 0.16));
            pair(m, box("black_concrete", 1.1, 0.06, -0.8 + end * 2.0, 0.36, 0.12, 0.6));
        }
        return m;
    }

    /** A flying fortress: a long wedge of plates with a bridge at the back and twin guns. */
    static List<Part> battleship() {
        List<Part> m = new ArrayList<>();
        wedge(m, "light_gray_concrete", 1.3, 0.8, -6.4, 3.8, 7.4, 0.55, 4);
        wedge(m, "gray_concrete", 0.75, 0.5, -6.0, 2.7, 5.6, 0.5, 3);
        // a line of light along both edges
        double angle = Math.atan2(3.25, 13.8);
        pair(m, turned("sea_lantern", 2.2, 1.3, 0.5, 0.06, 0.12, 12.6, -Math.toDegrees(angle), 0, 0));
        wedge(m, "smooth_quartz", 1.86, 0.36, -6.0, 2.3, 4.6, 0.5, 2);
        m.add(box("cyan_concrete", 0, 1.9, 2.9, 0.36, 0.36, 3.6));
        // the pilot's head is inside the cockpit glass, and from inside it can't be seen
        m.add(turned("light_blue_stained_glass", 0, 2.75, 0.1, 1.3, 1.3, 1.9, 0, 12, 0));
        // everyone else sits in here, with their heads inside the upper box
        m.add(box("light_gray_concrete", 0, 2.65, -3.2, 2.9, 1.5, 4.6));
        m.add(box("light_gray_concrete", 0, 2.2, -3.2, 3.6, 0.7, 4.8));
        pair(m, box("sea_lantern", 1.45, 2.8, -3.0, 0.06, 0.14, 3.2));
        // the bridge
        m.add(turned("light_gray_concrete", 0, 3.9, -5.0, 1.7, 1.2, 1.4, 0, -12, 0));
        m.add(box("smooth_quartz", 0, 4.5, -5.2, 3.6, 0.5, 1.1));
        m.add(box("sea_lantern", 0, 4.52, -4.66, 3.2, 0.16, 0.08));
        pair(m, box("gray_concrete", 1.5, 4.95, -5.3, 0.4, 0.5, 0.5));
        m.add(box("black_concrete", 0, 5.3, -5.4, 0.08, 1.2, 0.08));
        // the guns
        pair(m, box("polished_deepslate", 1.7, 2.0, 0.9, 0.9, 0.5, 1.3));
        pair(m, turned("gray_concrete", 1.7, 2.4, 0.9, 0.7, 0.4, 1.1, 0, 10, 0));
        for (int i = -1; i <= 1; i += 2) {
            pair(m, box("gray_concrete", 1.7 + i * 0.17, 2.42, 2.4, 0.14, 0.14, 2.4));
        }
        pair(m, box("emerald_block", 1.7, 2.42, 3.55, 0.56, 0.1, 0.12));
        // engines
        for (int x = -1; x <= 1; x++) {
            m.add(box("gray_concrete", x * 2.2, 1.2, -6.7, 1.7, 1.1, 0.9));
            m.add(box("black_concrete", x * 2.2, 1.2, -7.12, 1.4, 0.84, 0.1));
            m.add(box("shroomlight", x * 2.2, 1.2, -7.18, 1.1, 0.58, 0.1));
        }
        return m;
    }

    /** Four legs up to a motor, with feet and a brace around the middle. */
    private static void derrick(List<Part> m, String legs, String dark) {
        for (int x = -1; x <= 1; x += 2) {
            for (int z = -1; z <= 1; z += 2) {
                m.add(beam(legs, x * 0.86, 0.05, z * 0.86, x * 0.3, 2.2, z * 0.3, 0.14));
                m.add(box(dark, x * 0.86, 0.06, z * 0.86, 0.34, 0.12, 0.34));
            }
        }
        for (int i = -1; i <= 1; i += 2) {
            m.add(box(dark, i * 0.6, 1.05, 0, 0.1, 0.1, 1.2));
            m.add(box(dark, 0, 1.05, i * 0.6, 1.2, 0.1, 0.1));
        }
    }

    static List<Part> drill() {
        List<Part> m = new ArrayList<>();
        derrick(m, "yellow_concrete", "gray_concrete");
        m.add(box("yellow_concrete", 0, 2.3, 0, 0.9, 0.44, 0.9));
        m.add(box("black_concrete", 0, 2.3, 0, 0.94, 0.14, 0.94));
        m.add(box("gray_concrete", 0, 2.58, 0, 0.6, 0.16, 0.6));
        m.add(box("shroomlight", 0.18, 2.74, 0.18, 0.16, 0.18, 0.16));
        m.add(box("black_concrete", -0.2, 2.8, -0.2, 0.14, 0.34, 0.14));
        // the shaft, and a bit that gets thinner
        m.add(box("iron_block", 0, 1.5, 0, 0.2, 1.3, 0.2));
        m.add(box("gray_concrete", 0, 1.05, 0, 0.4, 0.26, 0.4));
        m.add(box("iron_block", 0, 0.78, 0, 0.44, 0.24, 0.44));
        m.add(turned("polished_andesite", 0, 0.56, 0, 0.36, 0.24, 0.36, 45, 0, 0));
        m.add(box("iron_block", 0, 0.34, 0, 0.26, 0.24, 0.26));
        m.add(turned("polished_andesite", 0, 0.12, 0, 0.15, 0.24, 0.15, 45, 0, 0));
        return m;
    }

    static List<Part> quantumDrill() {
        List<Part> m = new ArrayList<>();
        derrick(m, "smooth_quartz", "cyan_concrete");
        m.add(box("smooth_quartz", 0, 2.3, 0, 0.9, 0.4, 0.9));
        m.add(turned("cyan_concrete", 0, 2.3, 0, 0.76, 0.26, 0.76, 45, 0, 0));
        m.add(box("black_concrete", 0, 2.56, 0, 0.56, 0.14, 0.56));
        m.add(box("sea_lantern", 0, 2.7, 0, 0.3, 0.16, 0.3));
        // a beam of light in rings instead of a shaft
        m.add(box("sea_lantern", 0, 1.05, 0, 0.16, 2.1, 0.16));
        m.add(box("light_blue_stained_glass", 0, 1.27, 0, 0.36, 1.7, 0.36));
        m.add(turned("cyan_concrete", 0, 1.55, 0, 0.5, 0.1, 0.5, 45, 0, 0));
        m.add(box("black_concrete", 0, 0.8, 0, 0.56, 0.12, 0.56));
        m.add(turned("cyan_concrete", 0, 0.45, 0, 0.44, 0.1, 0.44, 45, 0, 0));
        return m;
    }

    /** A bright core between leaning pylons on a heavy foot, with a tilted ring around it. */
    static List<Part> generator() {
        List<Part> m = new ArrayList<>();
        column(m, "gray_concrete", 0, 0.14, 0, 1.9, 0.28);
        column(m, "black_concrete", 0, 0.4, 0, 1.3, 0.3);
        m.add(box("sea_lantern", 0, 1.55, 0, 0.44, 1.9, 0.44));
        m.add(turned("sea_lantern", 0, 1.55, 0, 0.6, 0.6, 0.6, 45, 35, 0));
        m.add(box("light_blue_stained_glass", 0, 1.55, 0, 0.92, 1.96, 0.92));
        for (int i = 0; i < 4; i++) {
            double a = Math.PI / 2 * i + Math.PI / 4;
            double x = Math.sin(a);
            double z = Math.cos(a);
            m.add(beam("smooth_quartz", x * 0.85, 0.25, z * 0.85, x * 1.0, 1.55, z * 1.0, 0.2));
            m.add(beam("smooth_quartz", x * 1.0, 1.5, z * 1.0, x * 0.6, 2.7, z * 0.6, 0.2));
            m.add(turned("cyan_concrete", x * 1.0, 1.55, z * 1.0, 0.3, 0.3, 0.3, 45, 0, 0));
        }
        column(m, "gray_concrete", 0, 2.68, 0, 1.4, 0.26);
        m.add(box("cyan_concrete", 0, 2.88, 0, 0.6, 0.16, 0.6));
        m.add(box("sea_lantern", 0, 3.0, 0, 0.26, 0.14, 0.26));
        return m;
    }

    /** A dark tower on buttresses with gold at its top, from the ground up: that's the order it's put up in. */
    static List<Part> citadel() {
        List<Part> m = new ArrayList<>();
        column(m, "gray_concrete", 0, 0.25, 0, 4.2, 0.5);
        column(m, "polished_blackstone_bricks", 0, 0.72, 0, 3.4, 0.46);
        column(m, "polished_blackstone_bricks", 0, 3.55, 0, 2.2, 5.3);
        column(m, "gold_block", 0, 4.95, 0, 2.42, 0.18);
        column(m, "black_concrete", 0, 6.35, 0, 2.9, 0.4);
        column(m, "polished_blackstone_bricks", 0, 7.2, 0, 1.1, 1.4);
        for (int i = 0; i < 4; i++) {
            double x = i < 2 ? 1 : -1;
            double z = i % 2 == 0 ? 1 : -1;
            m.add(beam("black_concrete", x * 1.55, 0.6, z * 1.55, x * 0.75, 4.5, z * 0.75, 0.42));
            m.add(box("gray_concrete", x * 1.55, 1.5, z * 1.55, 0.6, 2.0, 0.6));
            m.add(box("gold_block", x * 1.55, 2.56, z * 1.55, 0.7, 0.14, 0.7));
            m.add(turned("shroomlight", x * 1.55, 2.82, z * 1.55, 0.34, 0.34, 0.34, 45, 0, 0));
        }
        for (int i = 0; i < 6; i++) {
            double a = Math.PI / 3 * i;
            // a window on each side, and a merlon over it
            m.add(turned("sea_lantern", Math.cos(a) * 1.08, 3.5, Math.sin(a) * 1.08, 0.12, 1.9, 0.32, -60 * i, 0, 0));
            m.add(turned("black_concrete", Math.cos(a) * 1.3, 6.8, Math.sin(a) * 1.3, 0.3, 0.55, 0.6, -60 * i, 0, 0));
        }
        m.add(box("black_concrete", 0, 1.65, 1.15, 1.0, 1.5, 0.5));
        m.add(box("shroomlight", 0, 1.55, 1.38, 0.56, 1.2, 0.08));
        m.add(box("gold_block", 0, 2.48, 1.17, 1.16, 0.18, 0.58));
        m.add(turned("gold_block", 0, 8.05, 0, 0.6, 0.6, 0.6, 45, 35, 0));
        m.add(turned("sea_lantern", 0, 8.55, 0, 0.42, 0.42, 0.42, 45, 35, 0));
        m.add(box("gold_block", 0, 9.05, 0, 0.12, 1.0, 0.12));
        m.sort(java.util.Comparator.comparingDouble(p -> p.y()));
        return m;
    }

    static List<Part> forge() {
        List<Part> m = new ArrayList<>();
        m.add(box("polished_deepslate", 0, 0.14, 0, 1.9, 0.28, 1.9));
        m.add(box("obsidian", 0, 0.42, 0, 1.5, 0.3, 1.5));
        m.add(box("magma_block", 0, 0.52, 0, 1.0, 0.18, 1.0));
        // a crystal that floats over the fire
        m.add(turned("amethyst_block", 0, 1.3, 0, 0.62, 0.62, 0.62, 45, 35, 0));
        m.add(turned("amethyst_block", 0, 1.3, 0, 0.5, 0.95, 0.5, 20, 0, 0));
        m.add(box("sea_lantern", 0, 1.3, 0, 0.16, 1.2, 0.16));
        // gold claws that hold it in place
        for (int x = -1; x <= 1; x += 2) {
            for (int z = -1; z <= 1; z += 2) {
                m.add(beam("gold_block", x * 0.66, 0.3, z * 0.66, x * 0.82, 1.3, z * 0.82, 0.17));
                m.add(beam("gold_block", x * 0.82, 1.24, z * 0.82, x * 0.5, 2.1, z * 0.5, 0.17));
            }
        }
        m.add(box("obsidian", 0, 2.12, 0, 1.3, 0.2, 1.3));
        m.add(turned("gold_block", 0, 2.24, 0, 0.7, 0.12, 0.7, 45, 0, 0));
        m.add(box("magma_block", 0, 2.0, 0, 0.5, 0.12, 0.5));
        return m;
    }

    static List<Part> refinery() {
        List<Part> m = new ArrayList<>();
        m.add(box("polished_deepslate", 0, 0.12, 0, 1.9, 0.24, 1.6));
        // the furnace, with its fire at the front
        m.add(box("gray_concrete", -0.4, 0.78, 0, 1.0, 1.1, 1.2));
        m.add(box("black_concrete", -0.4, 0.66, 0.58, 0.66, 0.6, 0.1));
        m.add(box("magma_block", -0.4, 0.6, 0.62, 0.48, 0.4, 0.06));
        m.add(box("iron_block", -0.4, 1.06, 0.62, 0.76, 0.08, 0.14));
        m.add(box("light_gray_concrete", -0.4, 1.38, 0, 1.1, 0.12, 1.3));
        // the chimney
        m.add(box("light_gray_concrete", -0.6, 1.8, -0.25, 0.36, 0.8, 0.36));
        m.add(box("black_concrete", -0.6, 2.22, -0.25, 0.46, 0.14, 0.46));
        m.add(box("shroomlight", -0.6, 2.28, -0.25, 0.26, 0.06, 0.26));
        // the copper tank and its pipes
        column(m, "copper_block", 0.55, 1.05, 0, 0.72, 1.5);
        column(m, "gray_concrete", 0.55, 0.5, 0, 0.8, 0.14);
        column(m, "gray_concrete", 0.55, 1.6, 0, 0.8, 0.14);
        m.add(box("copper_block", 0.55, 1.9, 0, 0.3, 0.26, 0.3));
        m.add(box("copper_block", 0.1, 1.95, 0, 1.0, 0.14, 0.14));
        m.add(box("copper_block", -0.33, 1.68, 0, 0.14, 0.6, 0.14));
        m.add(box("black_concrete", 0.55, 1.05, 0.38, 0.26, 0.26, 0.06));
        m.add(box("sea_lantern", 0.55, 1.05, 0.41, 0.16, 0.16, 0.04));
        return m;
    }

    static List<Part> turret() {
        List<Part> m = new ArrayList<>();
        m.add(box("gray_concrete", 0, 0.3, 0, 0.7, 0.3, 0.7));
        for (int i = 0; i < 4; i++) {
            double a = Math.PI / 2 * i + Math.PI / 4;
            m.add(beam("gray_concrete", Math.sin(a) * 0.3, 0.42, Math.cos(a) * 0.3, Math.sin(a) * 0.86, 0.06, Math.cos(a) * 0.86, 0.2));
        }
        m.add(box("black_concrete", 0, 0.75, 0, 0.36, 0.8, 0.36));
        m.add(box("polished_deepslate", 0, 1.12, 0, 0.6, 0.12, 0.6).turning());
        // the head: armor plates around a dark body
        m.add(box("gray_concrete", 0, 1.45, -0.1, 0.6, 0.5, 1.0).turning());
        pair(m, turned("smooth_quartz", 0.36, 1.45, -0.1, 0.14, 0.56, 0.96, 0, 0, 10).turning());
        Part top = turned("smooth_quartz", 0, 1.74, 0.0, 0.66, 0.1, 0.9, 0, 8, 0).turning();
        m.add(top);
        m.add(on(top, "red_concrete", 0, 0.02, 0, 0.16, 0.1, 0.91));
        m.add(box("black_concrete", 0, 1.42, -0.66, 0.44, 0.36, 0.2).turning());
        // the guns
        pair(m, box("gray_concrete", 0.2, 1.42, 0.62, 0.22, 0.22, 0.5).turning());
        pair(m, box("black_concrete", 0.2, 1.42, 1.05, 0.12, 0.12, 0.8).turning());
        pair(m, box("gray_concrete", 0.2, 1.42, 1.42, 0.17, 0.17, 0.14).turning());
        m.add(box("redstone_block", 0, 1.6, 0.44, 0.3, 0.1, 0.06).turning());
        return m;
    }

    /** A black spike like an occupying army's tower: blades around a red core, with a red eye on top. */
    static List<Part> beacon() {
        List<Part> m = new ArrayList<>();
        column(m, "polished_deepslate", 0, 0.2, 0, 2.2, 0.4);
        m.add(box("gray_concrete", 0, 0.55, 0, 1.3, 0.4, 1.3));
        m.add(turned("redstone_block", 0, 2.6, 0, 0.62, 4.4, 0.62, 45, 0, 0));
        for (int i = 0; i < 4; i++) {
            double a = Math.PI / 2 * i;
            double x = Math.sin(a);
            double z = Math.cos(a);
            // a blade up each side, and a claw at its foot
            Part blade = turned("gray_concrete", x * 0.55, 2.9, z * 0.55, 0.3, 4.9, 0.5, 90 * i, -4, 0);
            m.add(blade);
            m.add(on(blade, "black_concrete", 0, -0.7, 0.2, 0.16, 3.2, 0.3));
            m.add(beam("black_concrete", x * 0.5, 1.3, z * 0.5, x * 1.3, 0.05, z * 1.3, 0.28));
        }
        m.add(box("black_concrete", 0, 5.0, 0, 0.9, 0.24, 0.9));
        m.add(box("black_concrete", 0, 5.9, 0, 0.16, 1.8, 0.16));
        for (int i = -1; i <= 1; i += 2) {
            m.add(beam("gray_concrete", i * 0.35, 5.0, 0, i * 0.5, 6.2, 0, 0.16));
        }
        m.add(turned("redstone_block", 0, 5.75, 0, 0.42, 0.42, 0.42, 45, 35, 0));
        return m;
    }

    /** A ring with a drill of light in it, pointing down at the planet. */
    static List<Part> cracker() {
        List<Part> m = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            double a = Math.PI / 4 * i;
            double x = Math.sin(a);
            double z = Math.cos(a);
            Part ring = turned("gray_concrete", x * 4.1, 4, z * 4.1, 3.6, 1.0, 0.8, 45 * i, 0, 0);
            m.add(ring);
            m.add(on(ring, "black_concrete", 0, 0, 0.1, 2.6, 0.5, 0.9));
            if (i % 2 == 0) {
                m.add(on(ring, "redstone_block", 0, 0, 0.12, 1.6, 0.16, 0.92));
                m.add(beam("gray_concrete", x * 0.6, 5.2, z * 0.6, x * 3.9, 4.2, z * 3.9, 0.5));
            } else {
                // claws that point the light at the planet
                m.add(beam("black_concrete", x * 4.0, 3.8, z * 4.0, x * 1.5, 1.2, z * 1.5, 0.42));
                m.add(box("redstone_block", x * 1.5, 1.2, z * 1.5, 0.36, 0.36, 0.36));
            }
        }
        m.add(box("obsidian", 0, 5.2, 0, 1.7, 2.0, 1.7));
        m.add(turned("polished_deepslate", 0, 5.2, 0, 1.6, 1.5, 1.6, 45, 0, 0));
        m.add(box("black_concrete", 0, 6.35, 0, 0.9, 0.4, 0.9));
        m.add(box("magma_block", 0, 3.7, 0, 1.3, 1.2, 1.3));
        m.add(turned("magma_block", 0, 2.7, 0, 0.9, 1.1, 0.9, 45, 0, 0));
        m.add(box("shroomlight", 0, 1.4, 0, 0.5, 2.2, 0.5));
        return m;
    }

    /** How many of the Explorer Rocket's parts are its capsule: they come first, then the engine and tank it drops on the way up. */
    static final int CAPSULE = 13;

    /** The first rocket: a tank that's dropped halfway up, and a capsule on top. It stands up, and the pilot sits in the white part. */
    static List<Part> explorer() {
        List<Part> m = new ArrayList<>();
        column(m, "white_concrete", 0, 4.6, 0, 1.42, 1.7);
        column(m, "orange_concrete", 0, 3.72, 0, 1.46, 0.2);
        column(m, "light_gray_concrete", 0, 5.65, 0, 1.0, 0.42);
        m.add(box("orange_concrete", 0, 6.02, 0, 0.5, 0.36, 0.5));
        m.add(turned("orange_concrete", 0, 6.02, 0, 0.5, 0.35, 0.5, 45, 0, 0));
        m.add(box("light_gray_concrete", 0, 6.6, 0, 0.08, 0.85, 0.08));
        m.add(box("black_concrete", 0, 3.52, 0, 0.7, 0.25, 0.7));
        // the tank and the engine
        column(m, "white_concrete", 0, 2.1, 0, 1.5, 2.7);
        column(m, "black_concrete", 0, 2.95, 0, 1.54, 0.22);
        column(m, "orange_concrete", 0, 1.1, 0, 1.54, 0.3);
        column(m, "gray_concrete", 0, 0.62, 0, 1.0, 0.36);
        for (int i = 0; i < 4; i++) {
            double a = Math.PI / 2 * i;
            m.add(turned("orange_concrete", Math.sin(a) * 1.0, 0.85, Math.cos(a) * 1.0, 0.12, 1.2, 0.7, i * 90, 0, 0));
        }
        m.add(box("shroomlight", 0, 0.42, 0, 0.5, 0.14, 0.5));
        return m;
    }

    /** What the capsule hangs under on its way down. */
    static List<Part> parachute() {
        List<Part> m = new ArrayList<>();
        m.add(box("orange_wool", 0, 11.2, 0, 3.2, 0.3, 3.2));
        pair(m, turned("white_wool", 2.1, 10.75, 0, 1.5, 0.28, 3.16, 0, 0, -38));
        m.add(turned("white_wool", 0, 10.75, 2.1, 3.16, 0.28, 1.5, 0, 38, 0));
        m.add(turned("white_wool", 0, 10.75, -2.1, 3.16, 0.28, 1.5, 0, -38, 0));
        for (int i = 0; i < 4; i++) {
            double a = Math.PI / 2 * i + Math.PI / 4;
            m.add(beam("light_gray_concrete", Math.sin(a) * 0.4, 5.9, Math.cos(a) * 0.4, Math.sin(a) * 2.7, 10.5, Math.cos(a) * 2.7, 0.06));
        }
        return m;
    }

    static List<Part> pad() {
        List<Part> m = new ArrayList<>();
        m.add(box("gray_concrete", 0, 0.13, 0, 4.4, 0.24, 4.4));
        for (int side = -1; side <= 1; side += 2) {
            m.add(box("yellow_concrete", 0, 0.15, side * 2.1, 4.5, 0.26, 0.26));
            m.add(box("yellow_concrete", side * 2.1, 0.151, 0, 0.26, 0.26, 4.5));
            for (int z = -1; z <= 1; z += 2) {
                m.add(box("sea_lantern", side * 1.95, 0.3, z * 1.95, 0.24, 0.16, 0.24));
            }
        }
        m.add(box("light_gray_concrete", 0, 0.24, 0, 2.2, 0.12, 2.2));
        m.add(turned("light_gray_concrete", 0, 0.239, 0, 2.2, 0.12, 2.2, 45, 0, 0));
        m.add(box("black_concrete", 0, 0.27, 0, 1.1, 0.1, 1.1));
        // the tower next to the rocket, with an arm to its capsule
        for (int x = -1; x <= 1; x += 2) {
            for (int z = -1; z <= 1; z += 2) {
                m.add(box("orange_concrete", -1.75 + x * 0.28, 2.9, z * 0.28, 0.1, 5.4, 0.1));
            }
        }
        for (int i = 0; i < 4; i++) {
            m.add(box("orange_concrete", -1.75, 1.2 + i * 1.3, 0, 0.66, 0.08, 0.66));
        }
        m.add(box("light_gray_concrete", -1.15, 4.0, 0, 0.9, 0.1, 0.3));
        m.add(box("redstone_block", -1.75, 5.7, 0, 0.2, 0.2, 0.2));
        return m;
    }

    /** Pushes a whole planet: a big engine that points at the sky. */
    static List<Part> thruster() {
        List<Part> m = new ArrayList<>();
        column(m, "gray_concrete", 0, 0.25, 0, 1.85, 0.5);
        column(m, "black_concrete", 0, 0.85, 0, 1.3, 0.8);
        column(m, "copper_block", 0, 1.3, 0, 1.4, 0.16);
        column(m, "light_gray_concrete", 0, 1.75, 0, 1.0, 0.8);
        column(m, "gray_concrete", 0, 2.3, 0, 1.5, 0.4);
        m.add(box("shroomlight", 0, 2.46, 0, 0.8, 0.14, 0.8));
        for (int i = 0; i < 4; i++) {
            double a = Math.PI / 2 * i + Math.PI / 4;
            m.add(beam("light_gray_concrete", Math.sin(a) * 0.95, 0.3, Math.cos(a) * 0.95, Math.sin(a) * 0.6, 1.9, Math.cos(a) * 0.6, 0.12));
        }
        return m;
    }

    /** A warship of the invasion fleet: a dark 48 block long blade with red light in its seams and a bridge on top. */
    static List<Part> cruiser() {
        List<Part> m = new ArrayList<>();
        wedge(m, "gray_concrete", 0, 2.2, -20, 12, 26, 1.6, 4);
        wedge(m, "polished_deepslate", -1.6, 1.4, -19, 8.5, 20, 1.4, 3);
        // light along both edges, and down the keel
        double angle = Math.atan2(10.4, 46);
        pair(m, turned("redstone_block", 6.85, 0, 3, 0.2, 0.36, 42, -Math.toDegrees(angle), 0, 0));
        m.add(box("redstone_block", 0, -2.3, 1, 1.2, 0.3, 22));
        // the upper decks
        wedge(m, "light_gray_concrete", 1.6, 1.2, -19, 7.6, 15, 1.2, 3);
        m.add(box("gray_concrete", 0, 2.6, -8, 5, 1.2, 18));
        m.add(box("redstone_block", 0, 2.5, -8, 5.1, 0.24, 14));
        // the bridge
        m.add(turned("light_gray_concrete", 0, 4.6, -13.5, 6.5, 4, 7, 0, 12, 0));
        m.add(box("gray_concrete", 0, 7.4, -15.5, 3, 3.6, 3.4));
        m.add(box("light_gray_concrete", 0, 9.6, -15.5, 10, 1.6, 3.2));
        m.add(box("redstone_block", 0, 9.7, -13.85, 8.4, 0.34, 0.14));
        pair(m, turned("gray_concrete", 5.2, 10.6, -16, 0.6, 4, 2.4, 0, -20, -14));
        // guns on both sides
        pair(m, box("black_concrete", 5.2, 2.4, -4, 2.2, 1.0, 3));
        pair(m, box("black_concrete", 5.2, 2.6, -0.4, 0.5, 0.5, 5));
        for (int x = -1; x <= 1; x++) {
            m.add(box("black_concrete", x * 6.5, 0.1, -20.8, 4.6, 3.2, 2.4));
            m.add(box("shroomlight", x * 6.5, 0.1, -22.05, 3.4, 2.0, 0.3));
        }
        return m;
    }

    /** A burning rock that falls from the sky. */
    static List<Part> meteor() {
        List<Part> m = new ArrayList<>();
        m.add(turned("magma_block", 0, 0, 0, 2.0, 1.8, 1.9, 20, 30, 0));
        m.add(turned("blackstone", 0.4, 0.3, -0.2, 1.7, 1.9, 1.6, 70, 10, 40));
        m.add(turned("blackstone", -0.4, -0.3, 0.3, 1.6, 1.5, 1.9, 130, 50, 10));
        return m;
    }

    static List<Part> pod() {
        List<Part> m = new ArrayList<>();
        column(m, "black_concrete", 0, 1.4, 0, 1.4, 2.0);
        column(m, "redstone_block", 0, 1.9, 0, 1.44, 0.16);
        m.add(box("gray_concrete", 0, 2.5, 0, 1.0, 0.4, 1.0));
        m.add(turned("gray_concrete", 0, 2.85, 0, 0.6, 0.4, 0.6, 45, 0, 0));
        m.add(box("shroomlight", 0, 0.36, 0, 0.7, 0.16, 0.7));
        for (int i = 0; i < 4; i++) {
            double a = Math.PI / 2 * i + Math.PI / 4;
            m.add(beam("gray_concrete", Math.sin(a) * 0.6, 1.5, Math.cos(a) * 0.6, Math.sin(a) * 1.1, 0.05, Math.cos(a) * 1.1, 0.2));
        }
        return m;
    }

    static List<Part> rocket() {
        return List.of(box("light_gray_concrete", 0, 0, 0, 0.16, 0.16, 0.7), turned("red_concrete", 0, 0, 0.4, 0.13, 0.13, 0.2, 0, 0, 45),
            box("red_concrete", 0, 0, -0.27, 0.4, 0.03, 0.18), box("red_concrete", 0, 0, -0.27, 0.03, 0.4, 0.18), box("shroomlight", 0, 0, -0.38, 0.1, 0.1, 0.08));
    }

    static List<Part> grenade() {
        return List.of(box("green_concrete", 0, 0, 0, 0.2, 0.24, 0.2), turned("green_concrete", 0, 0, 0, 0.2, 0.23, 0.2, 45, 0, 0),
            box("redstone_block", 0, 0, 0, 0.215, 0.05, 0.215), turned("redstone_block", 0, 0, 0, 0.215, 0.049, 0.215, 45, 0, 0),
            box("gray_concrete", 0, 0.14, 0, 0.1, 0.07, 0.1), box("light_gray_concrete", 0.05, 0.185, 0, 0.17, 0.03, 0.06));
    }

    static List<Part> bomb() {
        return List.of(box("black_concrete", 0, 0, 0, 0.46, 0.8, 0.46), turned("black_concrete", 0, -0.05, 0, 0.42, 0.7, 0.42, 45, 0, 0),
            box("yellow_concrete", 0, 0.12, 0, 0.48, 0.1, 0.48), box("redstone_block", 0, -0.44, 0, 0.26, 0.14, 0.26),
            box("gray_concrete", 0, 0.52, 0, 0.6, 0.3, 0.05), box("gray_concrete", 0, 0.52, 0, 0.05, 0.3, 0.6));
    }

    private static final java.util.Map<String, BlockState> BLOCKS = new java.util.HashMap<>();
    /** Lights, engines and fire: as bright at night as by day. */
    static final java.util.Set<String> GLOWS = java.util.Set.of("sea_lantern", "shroomlight", "redstone_block", "magma_block", "emerald_block");

    /** A display entity for one part, not in the world yet. `lift` is how high the entity itself sits above the model's ground. */
    static Display.BlockDisplay display(ServerLevel level, Part p, double lift, float range) {
        Display.BlockDisplay d = EntityTypes.BLOCK_DISPLAY.create(level, EntitySpawnReason.COMMAND);
        d.setBlockState(BLOCKS.computeIfAbsent(p.block(), PlanetType::block));
        d.setTransformation(transform(p, lift));
        d.setViewRange(range);
        if (GLOWS.contains(p.block())) {
            d.setBrightnessOverride(Brightness.FULL_BRIGHT);
        }
        return d;
    }

    private static Quaternionf turn(Part p) {
        return new Quaternionf().rotationYXZ((float) Math.toRadians(p.yaw()), (float) Math.toRadians(p.pitch()), (float) Math.toRadians(p.roll()));
    }

    static Transformation transform(Part p, double lift) {
        Quaternionf turn = turn(p);
        // a block is drawn from its corner: move it so its middle ends up at the part's middle, also when turned
        Vector3f corner = turn.transform(new Vector3f(-p.w() / 2, -p.h() / 2, -p.d() / 2)).add(p.x(), (float) (p.y() - lift), p.z());
        return new Transformation(corner, turn, new Vector3f(p.w(), p.h(), p.d()), new Quaternionf());
    }

    private Models() {
    }
}
