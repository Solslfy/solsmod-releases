package dev.stone.solsmod.galaxy;

import static dev.stone.solsmod.galaxy.Models.barrel;
import static dev.stone.solsmod.galaxy.Models.beam;
import static dev.stone.solsmod.galaxy.Models.box;
import static dev.stone.solsmod.galaxy.Models.column;
import static dev.stone.solsmod.galaxy.Models.pair;
import static dev.stone.solsmod.galaxy.Models.turned;

import java.util.ArrayList;
import java.util.List;

/** What the machines of the Nuclear Age look like, in the same way as everything in {@link Models}. */
final class NuclearModels {
    /** A crusher: a funnel for the rock on top, rollers in the middle and green light where the uranium comes out. */
    static List<Models.Part> extractor() {
        List<Models.Part> m = new ArrayList<>();
        m.add(box("polished_deepslate", 0, 0.12, 0, 1.8, 0.24, 1.8));
        m.add(box("gray_concrete", 0, 0.72, 0, 1.3, 0.98, 1.3));
        m.add(box("yellow_concrete", 0, 1.16, 0, 1.36, 0.14, 1.36));
        // legs at the corners up to the funnel
        for (int x = -1; x <= 1; x += 2) {
            for (int z = -1; z <= 1; z += 2) {
                m.add(box("iron_block", x * 0.68, 0.84, z * 0.68, 0.16, 1.24, 0.16));
            }
        }
        // the rollers show between the body and the funnel
        for (int i = -1; i <= 1; i += 2) {
            barrel(m, "polished_andesite", i * 0.24, 1.34, 0, 0.42, 1.16);
        }
        // the funnel: four leaning plates and a rim
        for (int i = 0; i < 4; i++) {
            double a = Math.PI / 2 * i;
            double x = Math.sin(a);
            double z = Math.cos(a);
            m.add(turned("yellow_concrete", x * 0.72, 1.78, z * 0.72, 1.42, 0.62, 0.1, 90 * i, 30, 0));
            m.add(turned("gray_concrete", x * 0.88, 2.08, z * 0.88, i % 2 == 0 ? 1.92 : 1.68, 0.14, 0.12, 90 * i, 0, 0));
        }
        m.add(box("cobblestone", 0, 1.82, 0, 1.06, 0.2, 1.06));
        // the chute, with what it's all about in it
        m.add(box("black_concrete", 0, 0.62, 0.64, 0.66, 0.6, 0.1));
        m.add(box("emerald_block", 0, 0.52, 0.68, 0.44, 0.3, 0.08));
        m.add(turned("iron_block", 0, 0.34, 0.82, 0.6, 0.06, 0.4, 0, 24, 0));
        // the motor on its side
        barrel(m, "black_concrete", 0.76, 0.6, 0, 0.44, 0.7);
        m.add(box("shroomlight", -0.67, 0.86, 0.3, 0.08, 0.14, 0.14));
        return m;
    }

    /** Three spinning tubes in a frame, joined by pipes at the top. */
    static List<Models.Part> centrifuge() {
        List<Models.Part> m = new ArrayList<>();
        column(m, "polished_deepslate", 0, 0.13, 0, 1.9, 0.26);
        column(m, "gray_concrete", 0, 0.33, 0, 1.5, 0.2);
        for (int i = 0; i < 3; i++) {
            double a = Math.PI * 2 / 3 * i;
            double x = Math.sin(a) * 0.44;
            double z = Math.cos(a) * 0.44;
            column(m, "light_gray_concrete", x, 1.16, z, 0.56, 1.5);
            m.add(turned("emerald_block", x, 1.2, z, 0.52, 0.18, 0.52, Math.toDegrees(a) + 45, 0, 0));
            m.add(turned("yellow_concrete", x, 0.62, z, 0.5, 0.1, 0.5, Math.toDegrees(a) + 45, 0, 0));
            column(m, "gray_concrete", x, 1.94, z, 0.44, 0.12);
            // a pipe from each into the middle one
            m.add(box("copper_block", x, 2.06, z, 0.14, 0.24, 0.14));
            m.add(beam("copper_block", x, 2.14, z, 0, 2.14, 0, 0.12));
            // the frame between them
            double b = a + Math.PI / 3;
            m.add(beam("iron_block", Math.sin(b) * 0.8, 0.3, Math.cos(b) * 0.8, Math.sin(b) * 0.52, 1.86, Math.cos(b) * 0.52, 0.12));
        }
        column(m, "copper_block", 0, 1.95, 0, 0.26, 0.62);
        m.add(box("emerald_block", 0, 2.3, 0, 0.14, 0.12, 0.14));
        return m;
    }

    /** A steel vessel with green light in its windows, thick water pipes up its sides and a chimney for the steam. */
    static List<Models.Part> reactor() {
        List<Models.Part> m = new ArrayList<>();
        column(m, "polished_deepslate", 0, 0.14, 0, 2.8, 0.28);
        column(m, "yellow_concrete", 0, 0.34, 0, 2.3, 0.12);
        column(m, "light_gray_concrete", 0, 1.2, 0, 1.9, 1.7);
        // windows on its six sides
        for (int i = 0; i < 3; i++) {
            m.add(turned("black_concrete", 0, 1.22, 0, 1.96, 1.0, 0.7, i * 60, 0, 0));
            m.add(turned("emerald_block", 0, 1.22, 0, 2.0, 0.76, 0.42, i * 60, 0, 0));
        }
        column(m, "gray_concrete", 0, 2.13, 0, 2.04, 0.2);
        // the lid and the chimney, wider at both ends
        column(m, "light_gray_concrete", 0, 2.34, 0, 1.5, 0.26);
        column(m, "smooth_quartz", 0, 2.76, 0, 0.96, 0.6);
        column(m, "gray_concrete", 0, 3.1, 0, 1.12, 0.16);
        // the water pipes at the corners, with a red valve on each
        for (int i = 0; i < 4; i++) {
            double a = Math.PI / 2 * i + Math.PI / 4;
            double x = Math.sin(a);
            double z = Math.cos(a);
            m.add(turned("copper_block", x * 1.12, 1.16, z * 1.12, 0.24, 1.9, 0.24, 45, 0, 0));
            m.add(beam("copper_block", x * 1.12, 2.02, z * 1.12, x * 0.56, 2.56, z * 0.56, 0.2));
            m.add(turned("redstone_block", x * 1.26, 1.2, z * 1.26, 0.24, 0.24, 0.1, Math.toDegrees(a), 0, 45));
        }
        return m;
    }

    /** A ring of magnets around a small sun, between two heavy plates. */
    static List<Models.Part> fusion() {
        List<Models.Part> m = new ArrayList<>();
        column(m, "polished_deepslate", 0, 0.14, 0, 2.7, 0.28);
        column(m, "gray_concrete", 0, 0.4, 0, 1.3, 0.3);
        m.add(turned("shroomlight", 0, 1.4, 0, 0.62, 0.62, 0.62, 45, 35, 0));
        m.add(box("shroomlight", 0, 1.4, 0, 0.6, 0.6, 0.6));
        m.add(box("light_blue_stained_glass", 0, 1.4, 0, 0.98, 1.72, 0.98));
        for (int i = 0; i < 8; i++) {
            double a = Math.PI / 4 * i;
            double x = Math.sin(a);
            double z = Math.cos(a);
            m.add(turned(i % 2 == 0 ? "smooth_quartz" : "gray_concrete", x * 1.02, 1.4, z * 1.02, i % 2 == 0 ? 0.62 : 0.8, i % 2 == 0 ? 0.72 : 0.54, i % 2 == 0 ? 0.5 : 0.4, 45 * i, 0, 0));
            if (i % 2 == 0) {
                // the magnets are held from below and above
                m.add(turned("orange_concrete", x * 1.02, 1.4, z * 1.02, 0.3, 0.78, 0.56, 45 * i, 0, 0));
                m.add(beam("iron_block", x * 1.05, 0.24, z * 1.05, x * 1.05, 1.1, z * 1.05, 0.18));
                m.add(beam("iron_block", x * 1.02, 1.7, z * 1.02, x * 0.5, 2.4, z * 0.5, 0.18));
            } else {
                m.add(turned("sea_lantern", x * 1.02, 1.4, z * 1.02, 0.82, 0.12, 0.44, 45 * i, 0, 0));
            }
        }
        column(m, "gray_concrete", 0, 2.42, 0, 1.4, 0.3);
        column(m, "light_gray_concrete", 0, 2.64, 0, 0.9, 0.16);
        m.add(box("sea_lantern", 0, 2.78, 0, 0.3, 0.16, 0.3));
        return m;
    }

    /** The missile itself, along z with its middle at `y` (0 to 1 = tail to nose), or standing on its tail at `y`. */
    private static void rocket(List<Models.Part> m, double y, boolean standing) {
        double[][] body = {{0, 1.95, 0.84, 2.9}, {1, 0.75, 0.86, 0.3}, {1, 3.1, 0.86, 0.14}, {2, 3.64, 0.7, 0.62}, {2, 4.12, 0.46, 0.44}, {3, 0.32, 0.62, 0.36}};
        String[] look = {"white_concrete", "yellow_concrete", "red_concrete", "gray_concrete"};
        for (double[] b : body) {
            if (standing) {
                column(m, look[(int) b[0]], 0, y + b[1], 0, b[2], b[3]);
            } else {
                barrel(m, look[(int) b[0]], 0, y, b[1] - 2.25, b[2], b[3]);
            }
        }
        // the tip, four fins and the fire hole
        double tip = 4.46;
        for (int i = 0; i < 4; i++) {
            double a = Math.PI / 2 * i;
            double x = Math.sin(a) * 0.62;
            double z = Math.cos(a) * 0.62;
            if (standing) {
                m.add(turned("red_concrete", x, y + 0.62, z, 0.08, 0.9, 0.56, 90 * i, 0, 0));
                m.add(turned("red_concrete", x * 1.42, y + 0.3, z * 1.42, 0.07, 0.6, 0.3, 90 * i, 0, 0));
            } else {
                m.add(turned("red_concrete", x, y + z, 0.62 - 2.25, 0.08, 0.56, 0.9, 0, 0, -90 * i));
                m.add(turned("red_concrete", x * 1.42, y + z * 1.42, 0.3 - 2.25, 0.07, 0.3, 0.6, 0, 0, -90 * i));
            }
        }
        if (standing) {
            m.add(turned("red_concrete", 0, y + tip, 0, 0.24, 0.32, 0.24, 45, 0, 0));
        } else {
            m.add(turned("red_concrete", 0, y, tip - 2.25, 0.24, 0.24, 0.32, 0, 0, 45));
            m.add(box("shroomlight", 0, y, 0.1 - 2.25, 0.4, 0.4, 0.14));
        }
    }

    /** On its launch pad, held by two arms. */
    static List<Models.Part> missile() {
        List<Models.Part> m = new ArrayList<>();
        m.add(box("polished_deepslate", 0, 0.1, 0, 2.6, 0.2, 2.6));
        m.add(box("yellow_concrete", 0, 0.16, 0, 2.2, 0.12, 2.2));
        m.add(box("gray_concrete", 0, 0.25, 0, 1.9, 0.1, 1.9));
        rocket(m, 0.42, true);
        for (int i = -1; i <= 1; i += 2) {
            m.add(box("iron_block", i * 1.06, 1.7, 0, 0.2, 3.1, 0.2));
            m.add(box("black_concrete", i * 1.06, 0.36, 0, 0.36, 0.34, 0.5));
            m.add(box("iron_block", i * 0.74, 3.0, 0, 0.62, 0.14, 0.14));
            m.add(box("iron_block", i * 0.74, 1.9, 0, 0.62, 0.14, 0.14));
            m.add(box("shroomlight", i * 1.06, 3.32, 0, 0.14, 0.16, 0.14));
        }
        return m;
    }

    /** The same in the air: its nose points to +z, and its middle is `Missile.HALF` above its ground. */
    static List<Models.Part> warhead() {
        List<Models.Part> m = new ArrayList<>();
        rocket(m, 2.3, false);
        return m;
    }

    /** The missile that just left its pad. */
    static List<Models.Part> rising() {
        List<Models.Part> m = new ArrayList<>();
        rocket(m, 0.42, true);
        return m;
    }

    private NuclearModels() {
    }
}
