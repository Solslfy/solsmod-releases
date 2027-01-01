package dev.stone.solsmod.galaxy;

import dev.stone.solsmod.sub.SubServers;
import dev.stone.solsmod.sub.Vanish;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ColorParticleOption;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * What the Nuclear Age does to a galaxy's planets: which ones have a running reactor, the missiles on their way, the
 * craters that are being blown out, and the radiation that stays for a while. Everything but the power is saved.
 */
final class Nuclear {
    /** Radiation: a ball around a spot on one planet, which gets smaller until it's gone. */
    static final class Zone {
        final int planet;
        final Vec3 at;
        final double radius;
        final int full;
        int left;

        Zone(int planet, Vec3 at, double radius, int full, int left) {
            this.planet = planet;
            this.at = at;
            this.radius = radius;
            this.full = Math.max(1, full);
            this.left = left;
        }

        /** How far it reaches right now. */
        double now() {
            return this.radius * Math.sqrt(this.left / (double) this.full);
        }
    }

    /** A crater that's being blown out, from the middle to its rim. `done` counts its columns, `saved` only those the world has saved too: after a crash the rest is blown out again. */
    static final class Blast {
        final int planet;
        final Vec3 at;
        final double crater;
        int done;
        int saved;

        Blast(int planet, Vec3 at, double crater, int done) {
            this.planet = planet;
            this.at = at;
            this.crater = crater;
            this.done = done;
            this.saved = done;
        }

        int[] columns() {
            return Nuclear.columns((int) Math.ceil(this.crater) + 4);
        }

        boolean dug() {
            return this.done >= this.columns().length;
        }
    }

    /** Only for the looks, and never saved: the cloud over a crater. */
    private static final class Cloud {
        final Vec3 at;
        final double size;
        int age;

        Cloud(Vec3 at, double size) {
            this.at = at;
            this.size = size;
        }
    }

    static final DustParticleOptions GREEN = new DustParticleOptions(0x7CFF4A, 2.2F);
    /** One more than this on a planet, and the weakest one goes. */
    private static final int ZONES = 6;
    /** How far the shock wave reaches: so many times the crater's radius. */
    private static final double WAVE = 2.2;
    /** How long a crater may take of a tick, in nanoseconds. */
    private static final long SLICE = 4_000_000L;
    private static final int REMEMBERED = 60;

    final Galaxy galaxy;
    /** Whether missiles can be launched and reactors leave craters. Ops can turn it off (/solsmod-sub galaxy <name> nukes off). */
    boolean nukes = true;
    final List<Zone> zones = new ArrayList<>();
    final List<Missile> missiles = new ArrayList<>();
    /** Also those that are dug, until the world has saved them. */
    private final List<Blast> blasts = new ArrayList<>();
    private final List<Cloud> clouds = new ArrayList<>();
    /** Until when (server ticks) each planet has power: a running reactor says so every tick. */
    private final Map<Integer, Integer> power = new HashMap<>();
    /** Who is in radiation right now. */
    private final Set<UUID> exposed = new HashSet<>();
    /** The rigs (by their `ship`) that were launched or blew up: after a crash the world can still have an old copy of them. */
    private final Set<String> spent = new LinkedHashSet<>();

    Nuclear(Galaxy galaxy) {
        this.galaxy = galaxy;
    }

    // ------------------------------------------------------------------ saving

    CompoundTag save() {
        CompoundTag t = new CompoundTag();
        t.putBoolean("nukes", this.nukes);
        ListTag fog = new ListTag();
        for (Zone z : this.zones) {
            CompoundTag e = spot(z.planet, z.at);
            e.putDouble("radius", z.radius);
            e.putInt("full", z.full);
            e.putInt("left", z.left);
            fog.add(e);
        }
        t.put("zones", fog);
        ListTag holes = new ListTag();
        for (Blast b : this.blasts) {
            CompoundTag e = spot(b.planet, b.at);
            e.putDouble("crater", b.crater);
            e.putInt("done", b.saved);
            holes.add(e);
        }
        t.put("blasts", holes);
        ListTag flying = new ListTag();
        this.missiles.forEach(m -> flying.add(m.save()));
        t.put("missiles", flying);
        ListTag gone = new ListTag();
        this.spent.forEach(s -> gone.add(StringTag.valueOf(s)));
        t.put("spent", gone);
        return t;
    }

    static CompoundTag spot(int planet, Vec3 at) {
        CompoundTag t = new CompoundTag();
        t.putInt("planet", planet);
        t.putDouble("x", at.x);
        t.putDouble("y", at.y);
        t.putDouble("z", at.z);
        return t;
    }

    static Vec3 spot(CompoundTag t) {
        return new Vec3(t.getDoubleOr("x", 0), t.getDoubleOr("y", 0), t.getDoubleOr("z", 0));
    }

    /** After the planets were read. A galaxy from before the Nuclear Age has nothing of it saved. */
    void load(CompoundTag t) {
        this.nukes = t.getBooleanOr("nukes", true);
        for (var e : t.getListOrEmpty("zones")) {
            if (e instanceof CompoundTag z && this.alive(z.getIntOr("planet", -1))) {
                this.zones.add(new Zone(z.getIntOr("planet", -1), spot(z), z.getDoubleOr("radius", 1), z.getIntOr("full", 1), z.getIntOr("left", 0)));
            }
        }
        for (var e : t.getListOrEmpty("blasts")) {
            if (e instanceof CompoundTag b && this.alive(b.getIntOr("planet", -1))) {
                this.blasts.add(new Blast(b.getIntOr("planet", -1), spot(b), Math.clamp(b.getDoubleOr("crater", 1), 1, 32), Math.max(0, b.getIntOr("done", 0))));
            }
        }
        for (var e : t.getListOrEmpty("missiles")) {
            Missile m = e instanceof CompoundTag tag ? Missile.load(this.galaxy, tag) : null;
            if (m != null && this.alive(m.planet)) {
                this.missiles.add(m);
            }
        }
        ListTag gone = t.getListOrEmpty("spent");
        for (int i = 0; i < gone.size(); i++) {
            this.spent.add(gone.getStringOr(i, ""));
        }
    }

    private boolean alive(int planet) {
        Planet p = this.galaxy.planet(planet);
        return p != null && !p.destroyed && !p.resetting();
    }

    /** The planet is gone or made like new: nothing of this is left on it. */
    void forget(int planet) {
        this.zones.removeIf(z -> z.planet == planet);
        this.blasts.removeIf(b -> b.planet == planet);
        this.power.remove(planet);
        for (Missile m : List.copyOf(this.missiles)) {
            if (m.planet == planet) {
                m.end();
            }
        }
    }

    /** Someone else has the planet now: the fallout is gone and no missile meant for the last owner hits it. A crater that's being dug is finished. */
    void changedHands(int planet) {
        List<Blast> digging = this.blasts.stream().filter(b -> b.planet == planet).toList();
        this.forget(planet);
        this.blasts.addAll(digging);
    }

    /** The save file couldn't be read: nothing of it counts. */
    void clear() {
        this.zones.clear();
        this.blasts.clear();
        this.missiles.clear();
        this.spent.clear();
    }

    /** This one is used up for good: a copy of it that comes back after a crash is thrown away (`Rig.adopt`). */
    void spend(String ship) {
        this.spent.add(ship);
        while (this.spent.size() > REMEMBERED) {
            this.spent.remove(this.spent.iterator().next());
        }
    }

    boolean spent(String ship) {
        return this.spent.contains(ship);
    }

    /** Takes away what's only there for the looks. */
    void hide() {
        this.missiles.forEach(Missile::hide);
        this.clouds.clear();
        this.exposed.clear();
    }

    /** An op turns the whole thing on or off. What's already flying is taken out of the sky. */
    void allow(boolean on) {
        this.nukes = on;
        if (!on) {
            for (Missile m : List.copyOf(this.missiles)) {
                m.fizzle("An op turned nuclear missiles off: the one on its way to " + m.target() + " is gone");
            }
        }
        this.galaxy.changed();
    }

    // ------------------------------------------------------------------ power

    /** This planet's reactor is running. */
    void power(Planet planet) {
        this.power.put(planet.id, this.galaxy.server.getTickCount() + 2);
    }

    boolean powered(Planet planet) {
        return this.power.getOrDefault(planet.id, 0) > this.galaxy.server.getTickCount();
    }

    // ------------------------------------------------------------------ missiles

    /** The missile that comes down on this planet and is close enough to be shot at from here, or null. */
    Rig falling(Planet planet, Vec3 from, double range) {
        for (Missile m : this.missiles) {
            Rig rig = planet != null && m.planet == planet.id ? m.rig() : null;
            if (rig != null && !rig.root.isRemoved() && rig.middle().distanceToSqr(from) < range * range) {
                return rig;
            }
        }
        return null;
    }

    Missile missileTo(Planet planet) {
        return this.missiles.stream().filter(m -> m.planet == planet.id).findFirst().orElse(null);
    }

    // ------------------------------------------------------------------ every tick

    void tick() {
        for (Missile m : List.copyOf(this.missiles)) {
            m.tick();
        }
        this.blasts.removeIf(b -> !this.alive(b.planet));
        this.blasts.stream().filter(b -> !b.dug()).findFirst().ifPresent(this::dig); // one at a time
        for (Cloud c : List.copyOf(this.clouds)) {
            if (!this.rise(c)) {
                this.clouds.remove(c);
            }
        }
        for (Zone z : List.copyOf(this.zones)) {
            z.left--;
            if (z.left % 1200 == 0) {
                this.galaxy.changed();
            }
            if (z.left <= 0) {
                this.zones.remove(z);
                Planet planet = this.galaxy.planet(z.planet);
                ServerPlayer owner = planet == null ? null : this.galaxy.online(planet.owner);
                if (owner != null) {
                    Galaxy.say(owner, "The radiation on " + planet.name + " is gone", ChatFormatting.GREEN);
                }
            }
        }
    }

    // ------------------------------------------------------------------ radiation

    /** The radiation here, or null: of several the strongest. */
    Zone at(Vec3 at) {
        Zone worst = null;
        double most = 0;
        for (Zone z : this.zones) {
            double strength = 1 - at.distanceTo(z.at) / z.now();
            if (strength > most) {
                most = strength;
                worst = z;
            }
        }
        return worst;
    }

    /** Shows the green fog to a player near it, and hurts who's in it without protection. Runs for each player, every tick. */
    void radiate(ServerPlayer p, int now) {
        if (now % 10 != 0 || this.zones.isEmpty() && this.exposed.isEmpty()) {
            return;
        }
        boolean here = p.level() == this.galaxy.level(); // (not out in space)
        for (Zone z : here ? this.zones : List.<Zone>of()) {
            if (p.position().distanceTo(z.at) < z.now() + 32) {
                fog(p, z);
            }
        }
        Zone in = !here || p.isCreative() || p.isSpectator() || Vanish.is(p) || p.isDeadOrDying() ? null : this.at(p.position());
        if (in == null) {
            if (this.exposed.remove(p.getUUID()) && !p.isDeadOrDying()) {
                p.sendOverlayMessage(Component.literal("You're out of the radiation").withStyle(ChatFormatting.GREEN));
            }
            return;
        }
        Rig rig = Rig.under(p);
        boolean safe = rig != null && rig.type.armored() || Suit.protects(p);
        boolean first = this.exposed.add(p.getUUID());
        if (safe) {
            if (rig == null && (first || now % 40 == 0)) {
                p.sendOverlayMessage(Component.literal("Radiation: your suit keeps it out").withStyle(ChatFormatting.GREEN));
            }
            return;
        }
        if (first) {
            Galaxy.say(p, "Radiation! It hurts you until you're out of the green fog. It gets smaller by itself and is gone in " + Galaxy.minutes(in.left)
                + ". A full Hazmat Suit or power armor that has power keeps it out", ChatFormatting.RED);
        }
        p.sendOverlayMessage(Component.literal("Radiation! Get out of the green fog, or put on a full Hazmat Suit").withStyle(ChatFormatting.RED));
        if (now % 40 == 0) {
            p.hurtServer(p.level(), p.damageSources().wither(), 1 + (float) (3 * (1 - p.position().distanceTo(in.at) / in.now())));
        }
        if (now % 20 == 0) {
            p.level().playSound(null, p.blockPosition(), SoundEvents.NOTE_BLOCK_HAT.value(), SoundSource.PLAYERS, 0.7F, 1.4F + p.getRandom().nextFloat() * 0.5F);
        }
    }

    void left(UUID who) {
        this.exposed.remove(who);
    }

    /** Green dust on the ground near them, and on the edge, so everyone sees where it ends. Only they are sent it. */
    private static void fog(ServerPlayer p, Zone z) {
        ServerLevel level = p.level();
        RandomSource random = p.getRandom();
        double r = z.now();
        for (int i = 0; i < 26; i++) {
            double x;
            double zz;
            if (i < 14) {
                x = p.getX() + (random.nextDouble() - 0.5) * 36;
                zz = p.getZ() + (random.nextDouble() - 0.5) * 36;
            } else {
                double toward = Math.atan2(p.getZ() - z.at.z, p.getX() - z.at.x) + (random.nextDouble() - 0.5) * Math.min(2 * Math.PI, 40 / Math.max(1, r));
                x = z.at.x + Math.cos(toward) * r;
                zz = z.at.z + Math.sin(toward) * r;
            }
            double dx = x - z.at.x;
            double dz = zz - z.at.z;
            if (dx * dx + dz * dz > r * r + 0.5 || !level.hasChunk((int) Math.floor(x) >> 4, (int) Math.floor(zz) >> 4)) {
                continue;
            }
            double y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, (int) Math.floor(x), (int) Math.floor(zz));
            boolean under = p.getY() < y - 4; // in a cave they'd see nothing of it
            y = under ? p.getY() + random.nextDouble() * 2 : y + 0.2 + random.nextDouble() * 1.6;
            if (Math.abs(y - z.at.y) < r + 2) {
                level.sendParticles(p, GREEN, true, false, x, y, zz, 1, 0.3, 0.2, 0.3, 0);
            }
        }
    }

    // ------------------------------------------------------------------ blowing up

    /** A nuclear explosion: hurts everyone near it at once, blows out a crater over the next ticks and leaves radiation. `by` is who did it, or null. */
    void explode(Planet planet, Vec3 at, double crater, UUID by, double radiation, int fades) {
        List<Zone> there = new ArrayList<>(this.zones.stream().filter(z -> z.planet == planet.id).toList());
        there.sort(java.util.Comparator.comparingDouble(Zone::now));
        while (there.size() >= ZONES) {
            this.zones.remove(there.removeFirst());
        }
        this.zones.add(new Zone(planet.id, at, radiation, fades, fades));
        this.blasts.add(new Blast(planet.id, at, crater, 0));
        this.clouds.add(new Cloud(at, crater));
        this.galaxy.changed();
        this.galaxy.save(true); // before the crater is there: a crash in between never leaves a crater without its radiation
        ServerLevel level = this.galaxy.level();
        SolarSystem space = this.galaxy.space;
        space.boom(space.at(planet), crater); // seen from space, too
        for (ServerPlayer p : level.players()) {
            double far = p.position().distanceTo(at);
            if (far < 260) {
                level.sendParticles(p, ColorParticleOption.create(ParticleTypes.FLASH, 0xFFFFFFFF), true, true, at.x, at.y + 3, at.z, 3, 2, 2, 2, 0);
                level.sendParticles(p, ParticleTypes.EXPLOSION_EMITTER, true, true, at.x, at.y + 2, at.z, 8, crater * 0.5, crater * 0.3, crater * 0.5, 0);
                Vec3 to = p.position().add(at.subtract(p.position()).normalize().scale(Math.min(far, 8)));
                level.playSound(null, to.x, to.y, to.z, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.BLOCKS, 3.0F, 0.5F);
            }
        }
        this.hit(level, at, crater, by);
        this.galaxy.aliens.nuked(planet, at, crater * 1.3);
    }

    /** The shock wave. A roof over the head helps a lot, being further away helps more. */
    private void hit(ServerLevel level, Vec3 at, double crater, UUID by) {
        ServerPlayer who = this.galaxy.online(by);
        double reach = crater * WAVE;
        Arms.whileExploding(() -> {
            for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, AABB.ofSize(at, reach * 2, reach * 2, reach * 2))) {
                double d = e.position().distanceTo(at);
                if (d > reach || !e.isAlive() || Vanish.is(e) || e instanceof ServerPlayer v && who != null && v != who && !SubServers.pvpAllowed(who, v)) {
                    continue;
                }
                boolean cover = d > crater && !Arms.clear(level, at.add(0, 4, 0), e.getEyePosition(), e);
                e.invulnerableTime = 0;
                e.hurtServer(level, level.damageSources().explosion(who, who), (float) ((1 - d / reach) * 80 + 3) * (cover ? 0.25F : 1.0F));
                if (!cover && !e.isPassenger()) {
                    Vec3 away = e.position().subtract(at).normalize();
                    e.push(away.x * 1.4, 0.5, away.z * 1.4);
                    e.hurtMarked = true;
                }
            }
            for (Rig rig : Rig.all()) {
                if (rig.root.isRemoved() || rig.root.level() != level || rig.missile != null) {
                    continue;
                }
                double d = Math.sqrt(rig.bounds(rig.position()).distanceToSqr(at));
                if (d < reach && rig.unbreakable(who)) {
                    continue; // also right next to it
                }
                if (d < crater * 0.9 && rig.invasion == null) {
                    rig.blowUp();
                } else if (d < reach) {
                    rig.hurt((float) ((1 - d / reach) * 160), who);
                }
            }
        });
    }

    // ------------------------------------------------------------------ the crater

    /** Is a crater still being blown out? */
    boolean digging() {
        return this.blasts.stream().anyMatch(b -> !b.dug());
    }

    /** The world is on the disk now, with what was blown out of it so far. */
    void worldSaved() {
        if (this.blasts.stream().anyMatch(b -> b.saved != b.done)) {
            this.blasts.forEach(b -> b.saved = b.done);
            this.galaxy.changed();
        }
        this.blasts.removeIf(b -> b.dug());
    }

    /** The server stops: this is saved before its worlds are, so a crater would be blown out again after the restart, with what was built in it since. */
    void closing() {
        ServerLevel level = this.galaxy.level();
        if (level != null && !level.noSave && this.blasts.stream().anyMatch(b -> b.saved != b.done)) {
            level.save(null, true, false);
            this.worldSaved();
        }
    }

    private static final Map<Integer, int[]> COLUMNS = new HashMap<>();

    /** Every column of a crater this wide with its rim, from the middle outward: x and z in one number. */
    private static int[] columns(int reach) {
        return COLUMNS.computeIfAbsent(reach, r -> {
            List<int[]> all = new ArrayList<>();
            for (int x = -r; x <= r; x++) {
                for (int z = -r; z <= r; z++) {
                    if (x * x + z * z <= r * r) {
                        all.add(new int[] {x, z});
                    }
                }
            }
            all.sort(java.util.Comparator.comparingInt(c -> c[0] * c[0] + c[1] * c[1]));
            return all.stream().mapToInt(c -> c[0] + 512 << 10 | c[1] + 512).toArray();
        });
    }

    /** Blows out the next columns, for a few milliseconds. It comes out the same however often it's done again. */
    private void dig(Blast b) {
        ServerLevel level = this.galaxy.level();
        int[] columns = b.columns();
        long until = System.nanoTime() + SLICE;
        while (b.done < columns.length) {
            int c = columns[b.done++];
            column(level, b, (c >> 10) - 512, (c & 1023) - 512);
            if (System.nanoTime() > until) {
                return;
            }
        }
    }

    private static void column(ServerLevel level, Blast b, int dx, int dz) {
        int x = (int) Math.floor(b.at.x) + dx;
        int z = (int) Math.floor(b.at.z) + dz;
        int middle = (int) Math.floor(b.at.y);
        double d = Math.hypot(dx, dz);
        double wide = b.crater * (0.95 + 0.05 * Math.sin(x * 0.7 + z * 0.31) + 0.05 * Math.sin(z * 0.83 - x * 0.27)); // a bit ragged
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos(x, middle, z);
        if (d >= wide) {
            rim(level, pos, middle, b.crater);
            return;
        }
        double half = Math.sqrt(1 - d * d / (wide * wide));
        int low = Math.max(level.getMinY(), middle - (int) Math.round(half * wide * 0.55));
        int high = Math.min(level.getMaxY(), middle + (int) Math.round(half * wide * 1.1) + 2);
        for (int y = high; y >= low; y--) {
            pos.setY(y);
            BlockState was = level.getBlockState(pos);
            if (was.isAir() || was.getDestroySpeed(level, pos) < 0) {
                continue;
            }
            if (was.hasBlockEntity()) {
                level.removeBlockEntity(pos); // with what's in it
            }
            level.setBlock(pos, Blocks.AIR.defaultBlockState(), Galaxy.QUIET);
        }
        for (int y = low - 1; y >= Math.max(level.getMinY(), low - 2); y--) {
            pos.setY(y);
            BlockState was = level.getBlockState(pos);
            if (was.isCollisionShapeFullBlock(level, pos) && !was.hasBlockEntity() && was.getDestroySpeed(level, pos) >= 0 && !Rig.isOre(was)) {
                level.setBlock(pos, burnt(x, y, z, d / wide), Galaxy.QUIET);
            }
        }
    }

    private static BlockState burnt(int x, int y, int z, double out) {
        int roll = Math.floorMod((x * 73428767 ^ y * 9122077 ^ z * 912931) >>> 7, 100);
        return (roll < 40 * (1 - out) ? Blocks.MAGMA_BLOCK : roll < 62 ? Blocks.BLACKSTONE : roll < 84 ? Blocks.SMOOTH_BASALT : Blocks.TUFF).defaultBlockState();
    }

    /** Around the crater the grass is burnt, what hung on what's gone falls off, and water flows in. */
    private static void rim(ServerLevel level, BlockPos.MutableBlockPos pos, int middle, double crater) {
        for (int y = middle - (int) crater; y <= middle + (int) crater + 2; y++) {
            pos.setY(y);
            BlockState was = level.getBlockState(pos);
            if (was.isAir()) {
                continue;
            }
            if (was.is(BlockTags.DIRT) && !was.is(Blocks.COARSE_DIRT) && level.getBlockState(pos.above()).isAir()) {
                level.setBlock(pos, Blocks.COARSE_DIRT.defaultBlockState(), Galaxy.QUIET);
                continue;
            }
            BlockPos here = pos.immutable();
            BlockState now = Block.updateFromNeighbourShapes(was, level, here);
            if (now != was) {
                Block.updateOrDestroy(was, now, level, here, Block.UPDATE_ALL);
            }
            if (!was.getFluidState().isEmpty()) {
                level.scheduleTick(here, was.getFluidState().getType(), was.getFluidState().getType().getTickDelay(level));
            }
        }
    }

    /** The cloud goes up: a stem of smoke with a burning cap. False when it's over. */
    private boolean rise(Cloud c) {
        c.age++;
        if (c.age % 4 == 0) {
            double high = Math.min(c.age * 0.4, c.size * 2.4);
            double wide = c.size * 0.35 + c.age * 0.05;
            for (ServerPlayer p : this.galaxy.level().players()) {
                if (p.position().distanceTo(c.at) > 260) {
                    continue;
                }
                puff(p, ParticleTypes.CAMPFIRE_SIGNAL_SMOKE, c.at.add(0, high * 0.5, 0), 4, c.size * 0.1, high * 0.3);
                puff(p, ParticleTypes.LARGE_SMOKE, c.at.add(0, high * 0.4, 0), 8, c.size * 0.14, high * 0.3);
                for (int i = 0; i < 10; i++) {
                    double a = p.getRandom().nextDouble() * Math.PI * 2;
                    Vec3 cap = c.at.add(Math.cos(a) * wide, high + p.getRandom().nextDouble() * 2, Math.sin(a) * wide);
                    puff(p, i % 3 == 0 ? ParticleTypes.FLAME : i % 3 == 1 ? ParticleTypes.CAMPFIRE_COSY_SMOKE : ParticleTypes.LARGE_SMOKE, cap, 2, 0.8, 0.5);
                }
            }
        }
        return c.age < 180;
    }

    private static void puff(ServerPlayer p, ParticleOptions what, Vec3 at, int count, double wide, double high) {
        p.level().sendParticles(p, what, true, true, at.x, at.y, at.z, count, wide, high, wide, 0.01);
    }
}
