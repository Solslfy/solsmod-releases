package dev.stone.solsmod.galaxy;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import net.minecraft.core.BlockPos;

/** The three kinds of wrecks that drift in space: what they look like from outside, and their rooms, broken in another way each time. */
final class WreckRooms {
    enum Kind {
        SHUTTLE("Abandoned shuttle", 6, 2, "nav_core"), FREIGHTER("Drifting freighter", 9, 3, "drive_coil"), STATION("Broken station", 10, 4, "focus_lens"), CRACKER("Remains of a Planet Cracker", 11, 3, "drive_coil");

        final String title;
        final double size;
        /** How many droids still guard it. */
        final int droids;
        /** What's in its strongbox. */
        final String part;

        Kind(String title, double size, int droids, String part) {
            this.title = title;
            this.size = size;
            this.droids = droids;
            this.part = part;
        }
    }

    static final String BOX = "box";
    static final String CRATE = "crate";
    private static final String WALL = "light_gray_concrete";
    private static final String FLOOR = "polished_andesite";
    private static final String TOP = "gray_concrete";
    private static final String LIGHT = "sea_lantern";
    private static final int AMBER = 0xFFC060;

    // ------------------------------------------------------------------ inside

    static Plan plan(Kind kind, long seed) {
        Plan p = new Plan(17, 14, 46);
        // where you land: an open deck that's still there
        p.fill(-9, 2, 0, 9, 2, 13, FLOOR);
        p.fill(-4, 2, 4, 4, 2, 12, "yellow_concrete");
        p.fill(-3, 2, 5, 3, 2, 11, FLOOR);
        p.set(0, 2, 8, LIGHT);
        p.both(9, 3, 3, 9, 3, 13, "iron_bars");
        p.both(9, 3, 13, 9, 6, 13, WALL);
        p.both(9, 7, 13, 9, 7, 13, LIGHT);
        p.spot("bay", -5, 3, 8);
        p.spot("bay", 5, 3, 8);
        p.spot("arrive", 0, 3, 12);
        p.console(-7, 3, 12, "north", Cracker.POD, "RESCUE POD: home without a ship", AMBER);
        switch (kind) {
            case SHUTTLE -> shuttle(p);
            case FREIGHTER -> freighter(p);
            case STATION -> station(p);
            case CRACKER -> remains(p);
        }
        p.label(0, 6, 13, kind.title, AMBER);
        ruin(p, new Random(seed));
        return p;
    }

    private static void crate(Plan p, int x, int y, int z) {
        p.set(x, y, z, "barrel[facing=up]");
        p.click(x, y, z, CRATE);
    }

    private static void box(Plan p, int x, int y, int z) {
        p.set(x, y, z, "lodestone");
        p.click(x, y, z, BOX);
        p.label(x, y + 1.6, z, "STRONGBOX", AMBER);
    }

    /** One cabin with seats, and the cockpit behind a wall. */
    private static void shuttle(Plan p) {
        p.room(-5, 2, 14, 5, 8, 38, WALL, FLOOR, TOP);
        p.fill(-1, 3, 14, 1, 5, 14, null);
        p.fill(-5, 3, 30, 5, 7, 30, WALL);
        p.fill(-1, 3, 30, 1, 5, 30, null);
        p.fill(-4, 4, 38, 4, 6, 38, "light_blue_stained_glass");
        for (int z = 17; z <= 27; z += 3) {
            p.both(3, 3, z, 3, 3, z, "quartz_stairs[facing=north]");
            p.fill(-1, 8, z, 1, 8, z, LIGHT);
        }
        p.both(2, 3, 35, 2, 3, 35, "polished_blackstone_stairs[facing=north]");
        p.fill(-4, 3, 37, 4, 3, 37, "polished_blackstone_slab[type=top]");
        crate(p, -4, 3, 28);
        crate(p, 4, 3, 28);
        crate(p, -4, 3, 32);
        box(p, 4, 3, 32);
        p.spot("droid", 0, 3, 26);
        p.spot("droid", 0, 3, 34);
    }

    /** A long hold full of crates with rooms at the side, and the engine room at the end. */
    private static void freighter(Plan p) {
        p.room(-10, 2, 14, 10, 11, 34, WALL, FLOOR, TOP);
        p.fill(-2, 3, 14, 2, 6, 14, null);
        for (int z = 17; z <= 31; z += 7) {
            p.both(6, 3, z, 8, 5, z + 1, "barrel");
            p.both(7, 6, z, 8, 6, z + 1, "barrel");
            p.fill(-2, 11, z, 2, 11, z, LIGHT);
            p.both(10, 3, z + 3, 10, 10, z + 3, TOP);
        }
        p.fill(-1, 3, 22, 1, 4, 24, "waxed_cut_copper");
        p.room(-7, 2, 34, 7, 9, 45, WALL, FLOOR, TOP);
        p.fill(-1, 3, 34, 1, 5, 34, null);
        p.both(3, 3, 38, 4, 6, 43, "polished_deepslate");
        p.both(3, 4, 37, 4, 5, 37, "waxed_copper_block");
        p.fill(0, 9, 38, 0, 9, 42, LIGHT);
        crate(p, -5, 3, 18);
        crate(p, 5, 3, 25);
        crate(p, -5, 3, 32);
        crate(p, 0, 5, 23);
        crate(p, -1, 3, 44);
        box(p, 0, 3, 43);
        p.spot("droid", -4, 3, 21);
        p.spot("droid", 4, 3, 29);
        p.spot("droid", 0, 3, 39);
    }

    /** A round hub with a garden that went wild, and three rooms around it. */
    private static void station(Plan p) {
        for (int x = -9; x <= 9; x++) {
            for (int z = -9; z <= 9; z++) {
                double d = Math.hypot(x, z);
                if (d < 9.4) {
                    boolean wall = d >= 8.2;
                    p.set(x, 2, 23 + z, FLOOR);
                    p.set(x, 10, 23 + z, d < 3 ? LIGHT : TOP);
                    for (int y = 3; y <= 9; y++) {
                        p.set(x, y, 23 + z, wall ? y == 6 ? "light_blue_stained_glass" : WALL : null);
                    }
                }
            }
        }
        p.fill(-1, 3, 13, 1, 5, 15, null);
        for (int x = -3; x <= 3; x++) {
            for (int z = -3; z <= 3; z++) {
                if (Math.hypot(x, z) < 3.4) {
                    p.set(x, 3, 23 + z, Math.hypot(x, z) > 2.4 ? "polished_andesite" : "moss_block");
                }
            }
        }
        p.fill(0, 4, 23, 0, 6, 23, "oak_log");
        p.fill(-1, 6, 22, 1, 7, 24, "azalea_leaves[persistent=true]");
        p.room(-16, 2, 18, -8, 8, 28, WALL, FLOOR, TOP);
        p.fill(-9, 3, 22, -7, 5, 24, null);
        p.room(8, 2, 18, 16, 8, 28, WALL, FLOOR, TOP);
        p.fill(7, 3, 22, 9, 5, 24, null);
        p.room(-6, 2, 31, 6, 9, 42, WALL, FLOOR, TOP);
        p.fill(-1, 3, 30, 1, 5, 32, null);
        p.fill(-1, 2, 30, 1, 2, 32, FLOOR);
        p.fill(-5, 4, 42, 5, 8, 42, "light_blue_stained_glass");
        p.fill(-12, 8, 22, -12, 8, 24, LIGHT);
        p.fill(12, 8, 22, 12, 8, 24, LIGHT);
        p.fill(-1, 9, 36, 1, 9, 37, LIGHT);
        p.fill(-1, 3, 38, 1, 3, 39, "amethyst_block");
        crate(p, -15, 3, 19);
        crate(p, -15, 3, 27);
        p.fill(-12, 3, 19, -11, 3, 19, "smooth_quartz_slab[type=top]");
        p.set(13, 3, 27, "white_bed[facing=east,part=foot]");
        p.set(14, 3, 27, "white_bed[facing=east,part=head]");
        crate(p, 15, 3, 19);
        crate(p, -5, 3, 33);
        box(p, 0, 4, 39);
        p.spot("droid", 0, 3, 28);
        p.spot("droid", -12, 3, 23);
        p.spot("droid", 12, 3, 23);
        p.spot("droid", 3, 3, 36);
    }

    /** What's left when a Planet Cracker blew up: a piece of its spine. */
    private static void remains(Plan p) {
        p.room(-8, 2, 14, 8, 10, 40, "gray_concrete", "polished_deepslate", "black_concrete");
        p.fill(-3, 3, 14, 3, 7, 14, null);
        for (int z = 17; z <= 37; z += 5) {
            p.fill(-1, 10, z, 1, 10, z, LIGHT);
            p.both(7, 3, z, 7, 9, z, "light_gray_concrete");
        }
        p.fill(-2, 3, 26, 2, 7, 28, "obsidian");
        p.fill(-1, 4, 26, 1, 6, 28, "magma_block");
        p.fill(0, 2, 14, 0, 2, 40, "blue_concrete");
        crate(p, -6, 3, 20);
        crate(p, 6, 3, 23);
        crate(p, -6, 3, 32);
        crate(p, 6, 3, 35);
        crate(p, 3, 3, 38);
        box(p, 0, 3, 38);
        p.spot("droid", -4, 3, 30);
        p.spot("droid", 4, 3, 33);
        p.spot("droid", 0, 3, 35);
    }

    /** Holes in the walls, dead lights, cobwebs and things that lie around: never where you walk through or click. */
    private static void ruin(Plan p, Random r) {
        for (int x = -p.half; x <= p.half; x++) {
            for (int y = 3; y < p.height; y++) {
                for (int z = 14; z < p.length; z++) {
                    var s = p.at(x, y, z);
                    if (s == Plan.state(LIGHT)) {
                        if (r.nextInt(5) < 2) {
                            p.set(x, y, z, "redstone_lamp");
                        }
                    } else if (s != null && (s == Plan.state(WALL) || s == Plan.state(TOP) || s == Plan.state("gray_concrete"))) {
                        int roll = r.nextInt(100);
                        if (roll < 3 && y > 5) {
                            p.set(x, y, z, null);
                        } else if (roll < 9) {
                            p.set(x, y, z, "cracked_stone_bricks");
                        } else if (roll < 13) {
                            p.set(x, y, z, "light_gray_concrete_powder");
                        }
                    } else if (s == null && r.nextInt(60) == 0 && corner(p, x, y, z)) {
                        p.set(x, y, z, "cobweb");
                    }
                }
            }
        }
        // a bigger hole, high up
        int hx = r.nextInt(7) - 3;
        int hz = 18 + r.nextInt(12);
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                for (int y = 7; y < p.height; y++) {
                    if (r.nextInt(5) > 0 && p.at(hx + dx, y, hz + dz) != null && !p.consoles.containsKey(new BlockPos(hx + dx, y, hz + dz))) {
                        p.set(hx + dx, y, hz + dz, null);
                    }
                }
            }
        }
    }

    private static boolean corner(Plan p, int x, int y, int z) {
        boolean side = solid(p, x - 1, y, z) || solid(p, x + 1, y, z);
        return side && solid(p, x, y + 1, z);
    }

    private static boolean solid(Plan p, int x, int y, int z) {
        return p.at(x, y, z) != null;
    }

    // ------------------------------------------------------------------ outside

    static final List<List<Models.Part>> LOOKS = List.of(lookShuttle(), lookFreighter(), lookStation(), lookRemains());

    private static List<Models.Part> lookShuttle() {
        List<Models.Part> m = new ArrayList<>();
        m.add(Models.box("light_gray_concrete", 0, 0, 0, 3.4, 3, 9));
        Models.Part nose = Models.turned("light_gray_concrete", 0, -0.3, 5.4, 3.2, 2.2, 3, 0, 12, 0);
        m.add(nose);
        m.add(Models.on(nose, "light_blue_stained_glass", 0, 0.75, 0.2, 2.6, 0.9, 1.8));
        m.add(Models.box("gray_concrete", 0, -1.4, -0.5, 3.8, 0.7, 9.4));
        m.add(Models.turned("light_gray_concrete", 3.6, -0.6, -2, 4.6, 0.4, 4, -18, 0, -6));
        m.add(Models.turned("gray_concrete", -2.6, -0.9, -1.6, 2, 0.4, 3.4, 24, 0, 22)); // the other wing broke off
        m.add(Models.turned("light_gray_concrete", 0.5, 2.6, -3.6, 0.4, 3.2, 2.6, 0, -20, -14));
        Models.pair(m, Models.box("black_concrete", 1.2, 0, -4.9, 1.5, 1.5, 1));
        m.add(Models.box("orange_concrete", 1.75, 0.4, 0.6, 0.1, 0.5, 5));
        m.add(Models.turned("cracked_stone_bricks", -1.72, 0.5, 1.4, 0.1, 1.6, 2.4, 0, 20, 0));
        m.add(Models.turned("iron_block", -4.8, 1.8, 2.6, 0.7, 0.2, 1.3, 40, 30, 12));
        m.add(Models.turned("light_gray_concrete", -5.6, -1.2, -1, 1.6, 0.3, 0.9, 70, 12, 40));
        return List.copyOf(m);
    }

    private static List<Models.Part> lookFreighter() {
        List<Models.Part> m = new ArrayList<>();
        m.add(Models.box("gray_concrete", 0, 0, 0, 3, 2, 17));
        for (int i = 0; i < 4; i++) {
            String color = new String[]{"orange_concrete", "blue_concrete", "white_concrete", "red_concrete"}[i];
            if (i != 2) {
                m.add(Models.box(color, 2.9, 0, 5 - i * 3.6, 2.8, 2.8, 3.2));
            }
            if (i != 1) {
                m.add(Models.box(color, -2.9, 0, 5 - i * 3.6, 2.8, 2.8, 3.2));
            }
        }
        m.add(Models.turned("white_concrete", 7.4, 2.6, -3.2, 2.8, 2.8, 3.2, 30, 40, 15)); // a container that got loose
        m.add(Models.box("light_gray_concrete", 0, 1.6, 7.6, 3.6, 3.6, 3));
        m.add(Models.box("black_concrete", 0, 2.2, 9.15, 3, 1, 0.1));
        m.add(Models.box("polished_deepslate", 0, 0, -9, 5.6, 4, 3));
        Models.pair(m, Models.box("black_concrete", 1.6, 0, -10.8, 1.8, 1.8, 0.8));
        m.add(Models.turned("light_gray_concrete", 0.4, 3.4, -8.6, 0.3, 3.4, 0.3, 0, 0, 24));
        m.add(Models.turned("cracked_stone_bricks", 0, 1.1, 1, 2.2, 0.1, 4, 14, 0, 0));
        m.add(Models.turned("iron_block", -6.4, -2.4, 5, 1.2, 0.2, 0.8, 20, 50, 0));
        return List.copyOf(m);
    }

    private static List<Models.Part> lookStation() {
        List<Models.Part> m = new ArrayList<>();
        Models.column(m, "light_gray_concrete", 0, 0, 0, 5, 7);
        Models.column(m, "light_blue_stained_glass", 0, 0.4, 0, 5.3, 1.4);
        for (int i = 0; i < 8; i++) {
            double a = Math.PI / 4 * i;
            if (i == 3 || i == 4) {
                continue; // this part of the ring is gone
            }
            m.add(Models.turned("light_gray_concrete", Math.sin(a) * 9, 0, Math.cos(a) * 9, 7.7, 2, 2, 45 * i, 0, 0));
        }
        for (int i = 0; i < 4; i++) {
            double a = Math.PI / 2 * i;
            m.add(Models.beam("gray_concrete", Math.sin(a) * 2, 0, Math.cos(a) * 2, Math.sin(a) * (i == 2 ? 5.6 : 8.4), i == 2 ? 1 : 0, Math.cos(a) * (i == 2 ? 5.6 : 8.4), 0.8));
        }
        m.add(Models.box("gray_concrete", 0, 4.4, 0, 2.4, 2, 2.4));
        m.add(Models.turned("iron_block", 0.6, 7, 0, 0.25, 3.6, 0.25, 0, 0, -12));
        Models.pair(m, Models.turned("blue_concrete", 5.2, 5, 0, 6, 0.15, 2.4, 0, 18, 8));
        m.add(Models.turned("light_gray_concrete", 5, -2.6, -9, 3.4, 1.8, 1.8, 65, 22, 30));
        m.add(Models.turned("cracked_stone_bricks", -3, 2.4, -8, 1.6, 0.4, 1.2, 10, 45, 0));
        m.add(Models.box("redstone_block", 0, -3.8, 0, 0.8, 0.5, 0.8));
        return List.copyOf(m);
    }

    private static List<Models.Part> lookRemains() {
        List<Models.Part> m = new ArrayList<>();
        m.add(Models.turned("polished_deepslate", 0, 0, -1, 4.6, 4.6, 15, 0, 0, 12));
        m.add(Models.turned("magma_block", 0, 0, 6.8, 3.6, 3.6, 0.8, 0, 8, 30));
        m.add(Models.turned("gray_concrete", 0.4, 2.8, -2, 5.4, 0.8, 10, 3, 4, 12));
        m.add(Models.turned("gray_concrete", 9, 3, 6, 11.9, 3.6, 5, 60, 20, 40));
        m.add(Models.turned("gray_concrete", -8, -4, 2, 9, 3.6, 5, -40, 35, 10));
        m.add(Models.turned("black_concrete", 6, -5, -6, 1.8, 1.8, 11, 35, 25, 0));
        m.add(Models.turned("black_concrete", -7, 6, -4, 1.8, 1.8, 8, -60, -30, 0));
        m.add(Models.turned("gray_concrete", 4, 6, -8, 5, 5, 8, 25, 40, 70));
        m.add(Models.turned("shroomlight", 4.6, 6.4, -4, 2.4, 2.4, 0.4, 25, 40, 70));
        m.add(Models.turned("redstone_block", -3, -6, 7, 1.2, 1.2, 1.2, 20, 40, 30));
        m.add(Models.turned("light_gray_concrete", -10, 1, -7, 3, 2, 3.6, 70, 12, 33));
        m.add(Models.turned("obsidian", 2, -4, 9, 2.6, 2.6, 2.2, 45, 45, 0));
        return List.copyOf(m);
    }

    private WreckRooms() {
    }
}
