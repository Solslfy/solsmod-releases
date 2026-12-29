package dev.stone.solsmod.galaxy;

/**
 * The inside of a Planet Cracker, one deck: the hangar at the back, a corridor with the rooms on both sides, and the
 * bridge at the bow. A blue line on the floor leads from the hangar to the bridge, and one in each room's own colour goes
 * off to its door.
 */
final class CrackerRooms {
    /** Goes up whenever the rooms change: ships from before get the new ones. */
    static final int VERSION = 1;
    static final int BLUE = 0x7FD4FF;
    static final int ORANGE = 0xFFB050;
    static final int YELLOW = 0xFFE070;
    static final int RED = 0xFF7060;
    static final int GREEN = 0x80F090;
    static final int WHITE = 0xFFFFFF;
    private static Plan plan;

    static Plan plan() {
        if (plan == null) {
            plan = make();
        }
        return plan;
    }

    private static final String WALL = "gray_concrete";
    private static final String FLOOR = "polished_deepslate";
    private static final String TOP = "black_concrete";
    private static final String TRIM = "light_gray_concrete";
    private static final String LIGHT = "sea_lantern";

    private static Plan make() {
        Plan p = new Plan(21, 18, 94);
        hangar(p);
        corridor(p);
        engineering(p);
        hold(p);
        quarters(p); // (before the rooms they share a wall with, which has a picture on it)
        pods(p);
        weapons(p);
        defense(p);
        bridge(p);
        return p;
    }

    private static void hangar(Plan p) {
        p.room(-16, 2, 3, 16, 14, 28, WALL, FLOOR, TOP);
        p.fill(-11, 2, 0, 11, 2, 2, FLOOR);
        for (int z = 6; z <= 26; z += 5) {
            p.both(15, 3, z, 15, 13, z, TRIM); // ribs
            p.fill(-15, 13, z, 15, 13, z, TRIM);
            p.both(8, 13, z, 11, 13, z, LIGHT);
            p.fill(-2, 13, z, 2, 13, z, LIGHT);
        }
        p.both(16, 5, 4, 16, 5, 27, "light_blue_concrete");
        // the way out, with lights around it
        p.fill(-12, 3, 3, 12, 12, 3, LIGHT);
        p.fill(-11, 3, 3, 11, 11, 3, null);
        for (int x = -10; x <= 10; x += 10) {
            for (int z = 10; z <= 20; z += 10) {
                p.fill(x - 3, 2, z - 3, x + 3, 2, z + 3, "yellow_concrete");
                p.fill(x - 2, 2, z - 2, x + 2, 2, z + 2, FLOOR);
                p.set(x, 2, z, LIGHT);
                p.spot("bay", x, 3, z);
            }
        }
        for (int z = 5; z <= 27; z++) {
            p.set(0, 2, z, p.at(0, 2, z) == Plan.state(LIGHT) ? LIGHT : "blue_concrete");
        }
        p.spot("arrive", 0, 3, 25);
        p.fill(-1, 3, 28, 1, 5, 28, null);
        p.label(0, 7, 27.4, "BRIDGE: follow the blue line", BLUE);
        p.label(0, 10, 4.5, "The way out: fly through here", WHITE);
        p.console(5, 3, 27, "north", Cracker.POD, "ESCAPE POD: home without a ship", GREEN);
        p.console(-5, 3, 27, "north", Cracker.CREW, "ABOUT THIS SHIP", WHITE);
        p.both(13, 3, 27, 14, 4, 27, "barrel");
        p.both(14, 3, 25, 14, 3, 26, "barrel");
    }

    private static void corridor(Plan p) {
        p.room(-4, 2, 28, 4, 8, 70, WALL, FLOOR, TOP);
        p.fill(-1, 3, 28, 1, 5, 28, null);
        p.both(4, 4, 29, 4, 4, 69, TRIM);
        for (int z = 31; z <= 67; z += 4) {
            p.fill(-1, 8, z, 1, 8, z, LIGHT);
        }
        p.fill(0, 2, 28, 0, 2, 70, "blue_concrete");
        for (int z : new int[]{38, 54, 64}) {
            p.label(3.2, 6.6, z + 1, z == 38 ? "ENGINEERING" : z == 54 ? "WEAPON CONTROL" : "QUARTERS", z == 38 ? ORANGE : z == 54 ? RED : GREEN);
            p.label(-3.2, 6.6, z + 1, z == 38 ? "HOLD" : z == 54 ? "DEFENSE" : "ESCAPE PODS", z == 38 ? YELLOW : z == 54 ? BLUE : GREEN);
        }
        p.spot("guard", 0, 3, 34);
        p.spot("guard", 0, 3, 46);
    }

    /** A room next to the corridor: `side` 1 or -1, with a door, and a line on the floor to it. */
    private static void beside(Plan p, int side, int z0, int z1, int top, int door, String line) {
        int near = side * 4;
        int far = side * 20;
        p.room(Math.min(near, far), 2, z0, Math.max(near, far), top, z1, WALL, FLOOR, TOP);
        p.fill(near, 3, door, near, 5, door + 2, null);
        p.fill(side, 2, door + 1, side * 7, 2, door + 1, line);
        for (int z = z0 + 3; z < z1 - 1; z += 4) {
            p.fill(side * 8, top, z, side * 9, top, z, LIGHT);
            p.fill(side * 15, top, z, side * 16, top, z, LIGHT);
        }
        p.fill(far, 5, z0 + 1, far, 5, z1 - 1, line);
    }

    private static void engineering(Plan p) {
        beside(p, 1, 32, 46, 12, 38, "orange_concrete");
        for (int x = 9; x <= 17; x++) {
            for (int z = 35; z <= 43; z++) {
                double d = Math.hypot(x - 13, z - 39);
                if (d > 3.2 && d < 4.4) {
                    p.set(x, 2, z, "orange_concrete");
                }
            }
        }
        p.fill(12, 3, 38, 14, 11, 40, "obsidian");
        p.fill(12, 4, 38, 14, 9, 40, "light_blue_stained_glass");
        p.fill(13, 4, 39, 13, 9, 39, "sea_lantern");
        for (int y = 4; y <= 9; y++) {
            for (int x = 12; x <= 14; x++) {
                for (int z = 38; z <= 40; z++) {
                    p.click(x, y, z, Cracker.CORE);
                }
            }
        }
        for (int x = 11; x <= 15; x += 4) {
            for (int z = 37; z <= 41; z += 4) {
                p.fill(x, 3, z, x, 11, z, "waxed_copper_block");
            }
        }
        p.console(8, 3, 33, "south", Cracker.ENGINEERING, "ENGINEERING: power and repairs", ORANGE);
        p.console(18, 3, 33, "south", Cracker.ENGINEERING, "ENGINEERING", ORANGE);
        p.label(13, 11.4, 36.4, "REACTOR", ORANGE);
        p.spot("core", 13, 3, 36);
        p.spot("guard", 9, 3, 43);
        p.fill(19, 3, 44, 19, 5, 45, "waxed_copper_block");
        p.fill(18, 3, 45, 18, 4, 45, "waxed_copper_block");
    }

    private static void hold(Plan p) {
        beside(p, -1, 32, 46, 10, 38, "yellow_concrete");
        for (int z = 34; z <= 44; z += 5) {
            p.fill(-18, 3, z, -11, 4, z, "barrel");
            p.fill(-17, 5, z, -13, 5, z, "barrel");
        }
        p.fill(-19, 3, 33, -19, 6, 45, "waxed_cut_copper");
        p.console(-7, 3, 33, "south", Cracker.HOLD, "HOLD: what your ship collected", YELLOW);
        p.spot("guard", -8, 3, 42);
    }

    private static void weapons(Plan p) {
        beside(p, 1, 50, 60, 10, 54, "red_concrete");
        p.fill(7, 4, 60, 17, 8, 60, TOP);
        for (int i = 0; i < 5; i++) {
            p.set(8 + i * 2, 6, 60, "redstone_block"); // a crosshair
        }
        p.fill(12, 4, 60, 12, 8, 60, "redstone_block");
        p.set(12, 6, 60, LIGHT);
        p.console(12, 3, 58, "north", Cracker.WEAPON, "WEAPON CONTROL", RED);
        p.fill(18, 3, 51, 19, 7, 52, "obsidian");
        p.fill(19, 8, 51, 19, 8, 52, "redstone_block");
    }

    private static void defense(Plan p) {
        beside(p, -1, 50, 60, 10, 54, "light_blue_concrete");
        p.fill(-17, 4, 60, -7, 8, 60, TOP);
        for (int x = -16; x <= -8; x += 2) {
            p.set(x, 5 + Math.floorMod(x / 2, 3), 60, "light_blue_concrete");
        }
        p.set(-12, 6, 60, LIGHT);
        p.console(-12, 3, 58, "north", Cracker.DEFENSE, "DEFENSE", BLUE);
        p.fill(-19, 3, 51, -19, 6, 53, "iron_block");
    }

    private static void quarters(Plan p) {
        beside(p, 1, 60, 70, 8, 64, "lime_concrete");
        for (int x = 10; x <= 18; x += 4) {
            p.set(x, 3, 68, "cyan_bed[facing=south,part=foot]");
            p.set(x, 3, 69, "cyan_bed[facing=south,part=head]");
            p.click(x, 3, 68, Cracker.BUNK);
            p.click(x, 3, 69, Cracker.BUNK);
            p.set(x + 1, 3, 69, "barrel");
        }
        p.label(14, 5.2, 68, "BUNKS: rest and heal", GREEN);
        p.fill(16, 3, 62, 17, 3, 63, "smooth_quartz_slab[type=top]");
        p.set(15, 3, 62, "quartz_stairs[facing=west]");
        p.set(18, 3, 63, "quartz_stairs[facing=east]");
        p.set(19, 3, 61, "potted_fern");
        p.set(5, 3, 69, "bookshelf");
        p.set(5, 4, 69, "bookshelf");
    }

    private static void pods(Plan p) {
        beside(p, -1, 60, 70, 8, 64, "lime_concrete");
        for (int x = -18; x <= -8; x += 5) {
            p.fill(x - 1, 3, 69, x + 1, 6, 69, TRIM);
            p.fill(x, 3, 69, x, 5, 69, "light_blue_stained_glass");
            for (int y = 3; y <= 5; y++) {
                p.click(x, y, 69, Cracker.POD);
            }
            p.label(x, 6.8, 67.8, "ESCAPE POD", GREEN);
        }
        p.label(-13, 5.2, 66, "Right-click a pod: it brings you home", WHITE);
    }

    private static void bridge(Plan p) {
        p.room(-16, 2, 70, 16, 14, 92, WALL, FLOOR, TOP);
        p.fill(-1, 3, 70, 1, 5, 70, null);
        p.fill(-13, 4, 92, 13, 12, 92, "glass");
        for (int x = -5; x <= 5; x += 10) {
            p.fill(x, 4, 92, x, 12, 92, TRIM);
        }
        p.both(16, 5, 80, 16, 10, 90, "glass");
        for (int z = 73; z <= 89; z += 4) {
            p.both(9, 14, z, 12, 14, z, LIGHT);
            p.both(15, 3, z, 15, 13, z, TRIM);
        }
        // the commander's place
        p.fill(-4, 3, 72, 4, 3, 76, FLOOR);
        p.fill(-4, 3, 71, 4, 3, 71, "polished_deepslate_stairs[facing=south]");
        p.fill(-4, 3, 77, 4, 3, 77, "polished_deepslate_stairs[facing=north]");
        p.set(0, 4, 74, "polished_blackstone_stairs[facing=north]");
        p.fill(0, 2, 70, 0, 2, 70, "blue_concrete");
        p.console(2, 4, 76, "north", Cracker.CREW, "COMMANDER: crew and ship", WHITE);
        // the hologram stands on a round table
        for (int x = -3; x <= 3; x++) {
            for (int z = 79; z <= 85; z++) {
                double d = Math.hypot(x, z - 82);
                if (d < 3.4) {
                    p.set(x, 3, z, d < 1.2 ? LIGHT : TOP);
                }
            }
        }
        p.spot("holo", 0, 7, 82);
        p.console(0, 3, 90, "north", Cracker.HELM, "HELM: fly the ship", BLUE);
        p.console(-4, 3, 89, "north", Cracker.NAV, "NAVIGATION: autopilot", BLUE);
        p.console(4, 3, 89, "north", Cracker.WEAPON, "WEAPON", RED);
        p.console(-8, 3, 87, "north", Cracker.DEFENSE, "DEFENSE", BLUE);
        p.console(8, 3, 87, "north", Cracker.ENGINEERING, "ENGINEERING", ORANGE);
        p.console(-13, 3, 76, "east", Cracker.POD, "ESCAPE POD", GREEN);
        p.console(13, 3, 76, "west", Cracker.HOLD, "HOLD", YELLOW);
        p.spot("bridge", 0, 3, 88);
        p.spot("guard", -8, 3, 79);
        p.spot("guard", 8, 3, 79);
    }

    private CrackerRooms() {
    }
}
