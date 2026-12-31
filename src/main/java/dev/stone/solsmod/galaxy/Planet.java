package dev.stone.solsmod.galaxy;

import java.util.List;
import java.util.Random;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/** One planet: where it is, what it's made of and who owns it. */
final class Planet {
    /** Every planet sits in the middle of its own square of space this wide, so neighbours are a short flight apart. */
    static final int CELL = 400;
    static final int CENTER_Y = 96;
    /** How big a planet can be, from its middle to its rim: what every planet was from 1.92.0 until 1.100.0, then the sizes it could be made until 1.93.1 (those keep theirs). */
    static final int[] RADII = {64, 76, 88, 100};
    /** How big a new planet is since 1.100.0. More than 78 wouldn't fit: chunks further out than 80 may be saved as empty space already (`GalaxyGenerator.SMALLEST`). */
    static final int RADIUS = 78;
    /** How far a planet's sky reaches above its ground. Beyond it is space. */
    static final int SKY = 26;
    private static final String[] FIRST = {"Kep", "Vor", "Tal", "Zer", "Ori", "Nex", "Cal", "Dra", "Hel", "Ix", "Myr", "Sol", "Ty", "Quo", "Arc", "Bel"};
    private static final String[] LAST = {"ra", "os", "ion", "ara", "ix", "une", "eth", "ori", "andor", "us", "ea", "aan"};

    final int id;
    final int cellX;
    final int cellZ;
    final long seed;
    final PlanetType type;
    /** Read by the threads that make chunks. */
    volatile int radius;
    /** How big it was made before 1.92.0, when planets were small balls, or 0. That part keeps its shape for good. */
    final int old;
    /** Which starter house it has: 0 the plain one of before 1.97.1, 1 the cottage. Saved, so a house that's there is never changed. */
    int house = 1;
    /** What land it has: 0 one kind everywhere, as before 1.100.0, 1 several (`LandShape`). Saved, so land that's there is never changed. */
    int land;
    /** Whose planet it was made for, or null for one like the players': their land and their village (`Village`). Saved, and never changed. */
    People aliens;
    /** Their village, or null like `aliens`. */
    Town town;
    /** How big it was before it was made bigger, and how many of its chunks have the new land so far (it goes on after a restart). */
    int from;
    int grown = Integer.MAX_VALUE;
    /** The same, but only counting what the world has saved too: a crash must never leave a hole in the planet. */
    int grownSaved = Integer.MAX_VALUE;
    /** While it grows: its shape before, and the column of the current chunk that's next (also while it's reset). */
    PlanetShape before;
    int column;
    /** Its Shield Generator, or null: nobody can bomb, invade or crack the planet while it stands. */
    BlockPos generator;
    /** How often in a row it wasn't where it should be. */
    int generatorMissing;
    /** Which orbit around the sun it has (`Orbit.of`), or -1 when it didn't get one yet. */
    int orbit = -1;
    /** The finished Citadel on it, or null, and how often in a row that wasn't where it should be. */
    BlockPos citadel;
    int citadelMissing;
    String name;
    /** Null = nobody's (destroyed, or it was given up). */
    UUID owner;
    volatile boolean destroyed;
    /** How many of a destroyed planet's chunks have been blown up so far (it goes on after a restart). */
    volatile int blown = Integer.MAX_VALUE;
    /** The same, but only counting what the world has saved too: after a crash the rest is blown up again. */
    int blownSaved = Integer.MAX_VALUE;
    /** How many of those chunks were gone through for what's of worth in them (`Haul`). On the disk before the chunk itself is blown up there: after a crash nothing counts twice, and nothing is lost. */
    int counted = Integer.MAX_VALUE;
    /** Its owner gave up: how far making it like new again is, in chunks (each comes by twice), and the same counting only what the world has saved. */
    int reset = Integer.MAX_VALUE;
    int resetSaved = Integer.MAX_VALUE;
    private volatile PlanetShape shape;

    Planet(int id, int cellX, int cellZ, long seed, PlanetType type, int radius, int old, String name) {
        this.id = id;
        this.cellX = cellX;
        this.cellZ = cellZ;
        this.seed = seed;
        this.type = type;
        this.radius = radius;
        this.from = radius;
        this.old = old;
        this.name = name;
    }

    static Planet make(int id, int cellX, int cellZ, long seed) {
        Random r = new Random(seed);
        PlanetType[] types = PlanetType.values();
        PlanetType type = types[r.nextInt(types.length)];
        String name = FIRST[r.nextInt(FIRST.length)] + LAST[r.nextInt(LAST.length)] + "-" + id;
        return varied(id, cellX, cellZ, seed, type, name);
    }

    /** A planet like every new one, with several kinds of land. */
    static Planet varied(int id, int cellX, int cellZ, long seed, PlanetType type, String name) {
        Planet p = new Planet(id, cellX, cellZ, seed, type, RADIUS, 0, name);
        p.land = 1;
        return p;
    }

    /** A planet of an alien people, with their village on it. */
    static Planet alien(int id, int cellX, int cellZ, long seed, People people) {
        Planet p = make(id, cellX, cellZ, seed);
        p.name = p.name.substring(0, p.name.lastIndexOf('-'));
        p.aliens = people;
        p.town = new Town();
        return p;
    }

    /** The same planet as on its first day, for the owner it has now. Its chunks still have to be made like that (`Galaxy.resetMore`). */
    Planet again() {
        Planet p = varied(this.id, this.cellX, this.cellZ, this.seed, this.type, this.name);
        p.owner = this.owner;
        p.orbit = this.orbit;
        p.reset = 0;
        p.resetSaved = 0;
        return p;
    }

    /** In the part of space that's made again when it's reset (all the way up and down), whatever size it has now. */
    boolean around(Vec3 at) {
        double reach = (Galaxy.RESET_AROUND + 1) * 16;
        return Math.abs(at.x - this.x()) <= reach && Math.abs(at.z - this.z()) <= reach;
    }

    /** Do aliens live here, on a planet of their own? One that was conquered belongs to its owner. */
    boolean alien() {
        return this.aliens != null && this.owner == null && !this.destroyed && !this.town.gone;
    }

    /** The village on an alien planet. */
    Village village() {
        return ((LandShape) this.shape()).village;
    }

    /** Did the aliens build this block, which is (or was) there? What someone put in its place, or inside a house, isn't theirs. */
    boolean built(BlockPos pos, BlockState is) {
        BlockState theirs = this.aliens == null || !this.village().built.contains(this.local(pos)) ? null : this.shape().at(pos.getX() - this.x(), pos.getY(), pos.getZ() - this.z());
        return theirs != null && is.is(theirs.getBlock());
    }

    /** Is this the chest in their hall with what they own? */
    boolean treasure(BlockPos pos) {
        return this.aliens != null && this.village().treasure != null && this.village().treasure.asLong() == this.local(pos);
    }

    /** Is this spot a part of the village the aliens built, also when something else is there now? */
    boolean ofVillage(BlockPos pos) {
        return this.aliens != null && this.village().built.contains(this.local(pos));
    }

    private long local(BlockPos pos) {
        return BlockPos.asLong(pos.getX() - this.x(), pos.getY() - CENTER_Y, pos.getZ() - this.z());
    }

    boolean resetting() {
        return this.reset != Integer.MAX_VALUE;
    }

    /** How many chunks around its middle are cleared away when it's destroyed. */
    int blownAround() {
        return (this.skyRadius() + 15) / 16;
    }

    /** It's destroyed, and only rubble is left in this chunk. Until its turn has come a chunk is still made whole: what's in it counts too. */
    boolean rubble(int chunkX, int chunkZ) {
        int around = this.blownAround();
        int x = chunkX - (this.x() >> 4) + around;
        int z = chunkZ - (this.z() >> 4) + around;
        int wide = around * 2 + 1;
        return this.destroyed && (x < 0 || z < 0 || x >= wide || z >= wide || z * wide + x < this.blown);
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
                    s = this.shape = this.shape(this.radius);
                }
            }
        }
        return s;
    }

    /** What it looks like (or looked like) at this size. */
    PlanetShape shape(int size) {
        return this.land == 1 ? new LandShape(this, size) : size == this.old ? new BallShape(this, size) : new IslandShape(this, size, this.old);
    }

    /** The biome here (in blocks from its middle), also in the sky. */
    ResourceKey<Biome> biome(int x, int z) {
        return this.shape() instanceof LandShape s ? s.land(x, z).biome : this.type.biome;
    }

    /** The kinds of land it has, the one in the middle first, or nothing when it's all the same. */
    List<Land> lands() {
        return this.land != 1 ? List.of() : this.aliens != null ? this.aliens.lands(this.seed).subList(0, 4) : this.type.lands(this.seed);
    }

    /** It was made bigger with an older Solsmod, and its new land isn't all there yet. */
    boolean growing() {
        return this.grown != Integer.MAX_VALUE;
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
        t.putInt("old", this.old);
        t.putInt("house", this.house);
        t.putInt("land", this.land);
        if (this.aliens != null) {
            t.putString("aliens", this.aliens.name());
            t.put("town", this.town.save());
        }
        t.putInt("from", this.from);
        t.putInt("grown", this.grownSaved);
        if (this.generator != null) {
            t.putLong("generator", this.generator.asLong());
        }
        t.putInt("orbit", this.orbit);
        if (this.citadel != null) {
            t.putLong("citadel", this.citadel.asLong());
        }
        t.putString("name", this.name);
        if (this.owner != null) {
            t.putString("owner", this.owner.toString());
        }
        t.putBoolean("destroyed", this.destroyed);
        t.putInt("blown", this.blownSaved);
        t.putInt("counted", this.counted);
        t.putInt("reset", this.resetSaved);
        return t;
    }

    static Planet load(CompoundTag t) {
        int radius = Math.clamp(t.getIntOr("radius", RADII[0]), 20, RADII[RADII.length - 1]);
        Planet p = new Planet(t.getIntOr("id", 0), t.getIntOr("cx", 0), t.getIntOr("cz", 0), t.getLongOr("seed", 0L),
            PlanetType.byName(t.getStringOr("type", "")), radius, t.getIntOr("old", radius), t.getStringOr("name", "?")); // saved without "old": from before 1.92.0
        p.house = t.getIntOr("house", 0); // saved without it: the plain house is what's built there
        p.land = t.getIntOr("land", 0); // saved without it: one kind of land is what's there
        p.aliens = People.byName(t.getStringOr("aliens", ""));
        p.town = p.aliens == null ? null : Town.load(t.getCompoundOrEmpty("town"));
        p.from = t.getIntOr("from", radius);
        p.grown = t.getIntOr("grown", Integer.MAX_VALUE);
        p.grownSaved = p.grown;
        p.generator = t.getLong("generator").map(BlockPos::of).orElse(null);
        p.orbit = t.getIntOr("orbit", -1);
        p.citadel = t.getLong("citadel").map(BlockPos::of).orElse(null);
        p.owner = Galaxy.uuid(t.getStringOr("owner", ""));
        p.destroyed = t.getBooleanOr("destroyed", false);
        p.blown = t.getIntOr("blown", Integer.MAX_VALUE);
        p.blownSaved = p.blown;
        p.counted = t.getIntOr("counted", Integer.MAX_VALUE); // saved without it: blown up by an older Solsmod, which kept nothing
        p.reset = t.getIntOr("reset", Integer.MAX_VALUE);
        p.resetSaved = p.reset;
        return p;
    }
}
