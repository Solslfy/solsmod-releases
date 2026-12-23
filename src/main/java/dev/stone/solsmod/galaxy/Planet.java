package dev.stone.solsmod.galaxy;

import java.util.Random;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.phys.Vec3;

/** One planet: where it is, what it's made of and who owns it. */
final class Planet {
    /** Every planet sits in the middle of its own square of space this wide, so neighbours are a short flight apart. */
    static final int CELL = 400;
    static final int CENTER_Y = 96;
    /** How far a planet's sky reaches above its ground. Beyond it is space. */
    static final int SKY = 26;
    private static final String[] FIRST = {"Kep", "Vor", "Tal", "Zer", "Ori", "Nex", "Cal", "Dra", "Hel", "Ix", "Myr", "Sol", "Ty", "Quo", "Arc", "Bel"};
    private static final String[] LAST = {"ra", "os", "ion", "ara", "ix", "une", "eth", "ori", "andor", "us", "ea", "aan"};

    final int id;
    final int cellX;
    final int cellZ;
    final long seed;
    final PlanetType type;
    final int radius;
    String name;
    /** Null = nobody's (destroyed, or it was given up). */
    UUID owner;
    boolean destroyed;
    /** How many of a destroyed planet's chunks have been blown up so far (it goes on after a restart). */
    int blown = Integer.MAX_VALUE;
    private volatile PlanetShape shape;

    Planet(int id, int cellX, int cellZ, long seed, PlanetType type, int radius, String name) {
        this.id = id;
        this.cellX = cellX;
        this.cellZ = cellZ;
        this.seed = seed;
        this.type = type;
        this.radius = radius;
        this.name = name;
    }

    static Planet make(int id, int cellX, int cellZ, long seed) {
        Random r = new Random(seed);
        PlanetType[] types = PlanetType.values();
        PlanetType type = types[r.nextInt(types.length)];
        String name = FIRST[r.nextInt(FIRST.length)] + LAST[r.nextInt(LAST.length)] + "-" + id;
        return new Planet(id, cellX, cellZ, seed, type, 38 + r.nextInt(7), name);
    }

    int x() {
        return this.cellX * CELL;
    }

    int z() {
        return this.cellZ * CELL;
    }

    Vec3 center() {
        return new Vec3(this.x() + 0.5, CENTER_Y + 0.5, this.z() + 0.5);
    }

    static int cell(double block) {
        return Math.floorDiv((int) Math.floor(block) + CELL / 2, CELL);
    }

    static long cellKey(int cellX, int cellZ) {
        return (long) cellX << 32 | cellZ & 0xFFFFFFFFL;
    }

    /** Distance from the planet's middle at which space begins. */
    int skyRadius() {
        return this.radius + SKY;
    }

    /** On the planet or in its sky (a destroyed one has none). */
    boolean contains(Vec3 at) {
        return !this.destroyed && at.distanceToSqr(this.center()) <= (double) this.skyRadius() * this.skyRadius();
    }

    /** Straight above or below the planet, however high. */
    boolean under(Vec3 at) {
        double dx = at.x - this.x() - 0.5;
        double dz = at.z - this.z() - 0.5;
        return !this.destroyed && dx * dx + dz * dz <= (double) this.skyRadius() * this.skyRadius();
    }

    PlanetShape shape() {
        PlanetShape s = this.shape;
        if (s == null) {
            synchronized (this) {
                s = this.shape;
                if (s == null) {
                    s = this.shape = new PlanetShape(this);
                }
            }
        }
        return s;
    }

    /** Where people land: the ground in the middle of the top, before anyone built there. */
    BlockPos spawn() {
        return new BlockPos(this.x(), this.shape().top(0, 0) + 1, this.z());
    }

    CompoundTag save() {
        CompoundTag t = new CompoundTag();
        t.putInt("id", this.id);
        t.putInt("cx", this.cellX);
        t.putInt("cz", this.cellZ);
        t.putLong("seed", this.seed);
        t.putString("type", this.type.name());
        t.putInt("radius", this.radius);
        t.putString("name", this.name);
        if (this.owner != null) {
            t.putString("owner", this.owner.toString());
        }
        t.putBoolean("destroyed", this.destroyed);
        t.putInt("blown", this.blown);
        return t;
    }

    static Planet load(CompoundTag t) {
        Planet p = new Planet(t.getIntOr("id", 0), t.getIntOr("cx", 0), t.getIntOr("cz", 0), t.getLongOr("seed", 0L),
            PlanetType.byName(t.getStringOr("type", "")), Math.clamp(t.getIntOr("radius", 40), 20, 60), t.getStringOr("name", "?"));
        p.owner = Galaxy.uuid(t.getStringOr("owner", ""));
        p.destroyed = t.getBooleanOr("destroyed", false);
        p.blown = t.getIntOr("blown", Integer.MAX_VALUE);
        return p;
    }
}
