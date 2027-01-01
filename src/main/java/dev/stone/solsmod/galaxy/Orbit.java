package dev.stone.solsmod.galaxy;

import net.minecraft.world.phys.Vec3;

/**
 * One way around the sun, out of how far the galaxy's clock is: nothing is remembered, so it's the same for everyone and
 * after every restart. Orbits lie in rings. Everything in a ring goes equally fast and has its own part of it, and the
 * rings are further apart than the balls and their wobble need, so on their own no two planets ever meet.
 */
record Orbit(int ring, double distance, double turn, double start, double stretch, double stretchAt, double tilt, double tiltAt) {
    /** The sun's middle, and the height all orbits go around it at. */
    static final Vec3 SUN = new Vec3(0, 128, 0);
    /** How far the first ring is from the sun, how far apart the rings are, and the most an orbit goes in, out, up or down from its ring. */
    static final double FIRST = 240;
    static final double GAP = 110;
    private static final double WOBBLE = 14;
    /** At least this much room along a ring for each planet in it. */
    private static final double ROOM = 260;
    /** The rings that fill up together, a planet in each at a time: a galaxy with a few planets has them all at different distances. */
    private static final int TOGETHER = 5;
    /** Once around the first ring, in ticks. The rings further out are slower, like real planets. */
    private static final double YEAR = 20 * 60 * 32;

    /** The orbit with this number. Every planet has its own, given out from 0 up. */
    static Orbit of(int slot, long seed) {
        if (slot < 0) {
            throw new IllegalArgumentException("a planet without an orbit"); // (counting down from there held up the server for a minute)
        }
        int ring = 0;
        int place = slot;
        int within = 0;
        for (int from = 0; ; from += TOGETHER) {
            int all = 0;
            for (int i = from; i < from + TOGETHER; i++) {
                all += room(i);
            }
            if (place >= all) {
                place -= all;
                continue;
            }
            // one in each ring, then a second in each, and so on, while there's room in them
            for (int round = 0; ; round++) {
                for (int i = from; i < from + TOGETHER; i++) {
                    if (round < room(i) && place-- == 0) {
                        ring = i;
                        within = round;
                        return in(ring, within, seed);
                    }
                }
            }
        }
    }

    private static int room(int ring) {
        return (int) (Math.PI * 2 * (FIRST + ring * GAP) / ROOM);
    }

    private static Orbit in(int ring, int within, long seed) {
        java.util.Random r = new java.util.Random(seed ^ ring * 0x9E3779B97F4A7C15L);
        double first = r.nextDouble() * Math.PI * 2;
        int room = room(ring);
        int step = Math.max(1, (int) Math.round(room * 0.382)); // the second one isn't right next to the first
        while (gcd(step, room) != 1) {
            step++;
        }
        double start = first + Math.PI * 2 * (within * step % room) / room;
        double distance = FIRST + ring * GAP;
        java.util.Random own = new java.util.Random(seed ^ (ring * 31L + within + 7) * 0xD1B54A32D192ED03L);
        return new Orbit(ring, distance, Math.PI * 2 / (YEAR * Math.pow(distance / FIRST, 1.5)), start,
            (0.3 + own.nextDouble() * 0.7) * WOBBLE, own.nextDouble() * Math.PI * 2, (0.3 + own.nextDouble() * 0.7) * WOBBLE, own.nextDouble() * Math.PI * 2);
    }

    /** The station goes around on its own, inside the first ring. */
    static Orbit station(long seed) {
        return new Orbit(-1, 130, Math.PI * 2 / (20 * 60 * 24), new java.util.Random(seed ^ 0x57A7105L).nextDouble() * Math.PI * 2, 4, 0, 5, 1);
    }

    private static int gcd(int a, int b) {
        return b == 0 ? a : gcd(b, a % b);
    }

    /** 1st, 2nd, 3rd, ... */
    static String nth(int n) {
        return n + (n % 100 / 10 == 1 ? "th" : n % 10 == 1 ? "st" : n % 10 == 2 ? "nd" : n % 10 == 3 ? "rd" : "th");
    }

    Vec3 at(double clock) {
        double a = this.start + this.turn * clock;
        double out = this.distance + this.stretch * Math.cos(a - this.stretchAt);
        return SUN.add(Math.cos(a) * out, this.tilt * Math.sin(a - this.tiltAt), Math.sin(a) * out);
    }
}
