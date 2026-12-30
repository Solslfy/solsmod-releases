package dev.stone.solsmod.galaxy;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

/**
 * A wreck that drifts around the sun, above or below the planets: a small place to explore, with droids that still guard
 * it and crates full of salvage. A few at a time. Once it's empty (or nobody came for a long time) it drifts away, and
 * later another one turns up somewhere else.
 */
final class Wreck extends Vessel {
    /** Ticks one stays when nobody comes, and after everything was taken out of it. */
    static final int STAYS = 20 * 60 * 60;
    static final int EMPTY_STAYS = 20 * 60 * 2;
    /** How long the ships of people who left without them hold it back at most. */
    private static final int WAITS = 20 * 60 * 60 * 3;

    /** This far above or below the sun no planet gets in their way. */
    private static final double AWAY = 46;

    final WreckRooms.Kind kind;
    final long seed;
    private Plan plan;
    /** What's in each crate, in the order of the plan's, and then in the strongbox. */
    final List<List<ItemStack>> crates = new ArrayList<>();
    int droids;
    private double distance;
    private double angle;
    private double turn;
    int stays = STAYS;
    private int waits = WAITS;

    private Wreck(Galaxy galaxy, int id, int slot, Vec3 pos, WreckRooms.Kind kind, long seed) {
        super(galaxy, id, slot, pos);
        this.kind = kind;
        this.seed = seed;
    }

    // ------------------------------------------------------------------ turning up

    /** A new one somewhere nobody is. When there's no such place right now, nothing happens. */
    static Wreck appear(Vessels to) {
        Galaxy g = to.galaxy;
        Random r = new Random();
        double out = Orbit.FIRST + Orbit.GAP * Math.min(5, Math.max(1, g.planets().stream().filter(p -> !p.destroyed).count()));
        for (int i = 0; i < 20; i++) {
            double far = 170 + r.nextDouble() * (out - 170);
            double a = r.nextDouble() * Math.PI * 2;
            double up = (r.nextBoolean() ? 1 : -1) * (AWAY + r.nextDouble() * 14);
            Vec3 at = Orbit.SUN.add(Math.cos(a) * far, up, Math.sin(a) * far);
            boolean free = g.space.near(at, 90) == null && at.distanceTo(g.space.station()) > 90 && g.space.orbitals().stream().allMatch(o -> o.middle().distanceTo(at) > 90) && to.all().stream().allMatch(v -> v.pos.distanceTo(at) > 120)
                && g.space.level().players().stream().allMatch(p -> p.position().distanceTo(at) > 200);
            if (free) {
                WreckRooms.Kind kind = WreckRooms.Kind.values()[r.nextInt(3)];
                for (WreckRooms.Kind k : List.of(WreckRooms.Kind.SHUTTLE, WreckRooms.Kind.FREIGHTER, WreckRooms.Kind.STATION)) {
                    if (to.wrecks().stream().noneMatch(w -> w.kind == k)) {
                        kind = k; // there's always one of each, when there are enough
                    }
                }
                return put(to, at, kind, r.nextLong());
            }
        }
        return null;
    }

    static Wreck put(Vessels to, Vec3 at, WreckRooms.Kind kind, long seed) {
        int slot = to.freeSlot(Vessels.CRACKERS, Vessels.WRECKS + Vessels.CRACKERS);
        if (slot < 0) {
            return null;
        }
        Wreck w = new Wreck(to.galaxy, to.nextId(), slot, at, kind, seed);
        Vec3 off = at.subtract(Orbit.SUN);
        w.distance = off.horizontalDistance();
        w.angle = Math.atan2(off.z, off.x);
        w.turn = Math.PI * 2 / (20 * 60 * 60 * 3);
        w.droids = kind.droids;
        w.fill(new Random(seed ^ 0x5A17A6E));
        to.add(w);
        to.galaxy.save(true);
        return w;
    }

    /** What's left where a Planet Cracker blew up. */
    static void leftOf(Vessels to, Vec3 at) {
        put(to, at, WreckRooms.Kind.CRACKER, at.hashCode());
    }

    private void fill(Random r) {
        int n = (int) this.plan().consoles.values().stream().filter(WreckRooms.CRATE::equals).count();
        for (int i = 0; i < n; i++) {
            List<ItemStack> in = new ArrayList<>();
            in.add(gear(Gear.SALVAGE, 3 + r.nextInt(4)));
            for (int k = 0; k < 2; k++) {
                switch (r.nextInt(9)) {
                    case 0 -> in.add(new ItemStack(Items.IRON_INGOT, 8 + r.nextInt(17)));
                    case 1 -> in.add(new ItemStack(Items.GOLD_INGOT, 4 + r.nextInt(9)));
                    case 2 -> in.add(new ItemStack(Items.REDSTONE, 8 + r.nextInt(17)));
                    case 3 -> in.add(new ItemStack(Items.QUARTZ, 6 + r.nextInt(11)));
                    case 4 -> in.add(new ItemStack(Items.DIAMOND, 1 + r.nextInt(3)));
                    case 5 -> in.add(gear(Gear.AMMO, 16 + r.nextInt(17)));
                    case 6 -> in.add(gear(Gear.ROCKET, 2 + r.nextInt(3)));
                    case 7 -> in.add(new ItemStack(Items.GOLDEN_APPLE, 1));
                    default -> in.add(part("fuel_rod", 1 + r.nextInt(2), new ItemStack(Items.COPPER_INGOT, 12)));
                }
            }
            this.crates.add(in);
        }
        List<ItemStack> box = new ArrayList<>();
        box.add(gear(Gear.byId(this.kind.part), this.kind == WreckRooms.Kind.CRACKER ? 2 : 1));
        box.add(gear(Gear.SALVAGE, this.kind == WreckRooms.Kind.CRACKER ? 32 : 6));
        box.add(new ItemStack(Items.DIAMOND, 2 + r.nextInt(4)));
        if (r.nextInt(3) == 0) {
            box.add(part("fusion_core", 1, new ItemStack(Items.EMERALD, 4)));
        }
        this.crates.add(box);
    }

    private static ItemStack gear(Gear g, int count) {
        ItemStack s = g.stack();
        s.setCount(count);
        return s;
    }

    /** One of the nuclear parts, or something else while there are none. */
    private static ItemStack part(String id, int count, ItemStack instead) {
        Gear g = Gear.byId(id);
        return g == null ? instead : gear(g, count);
    }

    // ------------------------------------------------------------------ saving

    @Override
    CompoundTag save() {
        CompoundTag t = super.save();
        t.putString("type", this.kind.name());
        t.putLong("seed", this.seed);
        t.putInt("droids", this.droids);
        t.putDouble("distance", this.distance);
        t.putDouble("angle", this.angle);
        t.putDouble("turn", this.turn);
        t.putInt("stays", this.stays);
        t.putInt("waits", this.waits);
        HolderLookup.Provider registries = this.galaxy.server.registryAccess();
        ListTag all = new ListTag();
        for (List<ItemStack> crate : this.crates) {
            CompoundTag c = new CompoundTag();
            c.store("in", ItemStack.CODEC.listOf(), registries.createSerializationContext(NbtOps.INSTANCE), crate);
            all.add(c);
        }
        t.put("crates", all);
        return t;
    }

    static Wreck load(Galaxy g, CompoundTag t) {
        WreckRooms.Kind kind = null;
        for (WreckRooms.Kind k : WreckRooms.Kind.values()) {
            kind = k.name().equals(t.getStringOr("type", "")) ? k : kind;
        }
        if (kind == null) {
            return null;
        }
        Wreck w = new Wreck(g, t.getIntOr("id", 0), t.getIntOr("slot", 0), new Vec3(t.getDoubleOr("x", 0), t.getDoubleOr("y", 128), t.getDoubleOr("z", 300)), kind, t.getLongOr("seed", 0));
        w.read(t);
        w.droids = t.getIntOr("droids", 0);
        w.distance = t.getDoubleOr("distance", 300);
        w.angle = t.getDoubleOr("angle", 0);
        w.turn = t.getDoubleOr("turn", 0);
        w.stays = t.getIntOr("stays", STAYS);
        w.waits = t.getIntOr("waits", WAITS);
        for (var e : t.getListOrEmpty("crates")) {
            List<ItemStack> in = new ArrayList<>();
            if (e instanceof CompoundTag c) {
                c.read("in", ItemStack.CODEC.listOf(), g.server.registryAccess().createSerializationContext(NbtOps.INSTANCE)).ifPresent(in::addAll);
            }
            w.crates.add(in);
        }
        return w;
    }

    // ------------------------------------------------------------------ what it is

    @Override
    String title() {
        return this.kind.title;
    }

    @Override
    Plan plan() {
        if (this.plan == null) {
            this.plan = WreckRooms.plan(this.kind, this.seed);
        }
        return this.plan;
    }

    @Override
    List<Models.Part> model() {
        return WreckRooms.LOOKS.get(this.kind.ordinal());
    }

    private static final List<BallLook> FAR = java.util.Arrays.stream(WreckRooms.Kind.values()).map(k -> far(WreckRooms.LOOKS.get(k.ordinal()), k.size)).toList();

    @Override
    BallLook far() {
        return FAR.get(this.kind.ordinal());
    }

    @Override
    double size() {
        return this.kind.size;
    }

    @Override
    Vec3 mouth() {
        return this.pos;
    }

    @Override
    double mouthSize() {
        return this.kind.size;
    }

    @Override
    String refuse(ServerPlayer p) {
        return null;
    }

    @Override
    void entered(ServerPlayer p) {
        Galaxy.say(p, this.droids > 0 ? "Old droids still guard this place. Its crates are full of salvage" : "It's quiet in here. Have a look at the crates", ChatFormatting.YELLOW);
    }

    boolean looted() {
        return this.crates.stream().allMatch(List::isEmpty);
    }

    // ------------------------------------------------------------------ every tick

    @Override
    void tick() {
        this.angle += this.turn;
        double up = this.pos.y - Orbit.SUN.y;
        double y = this.pos.y + (Math.abs(up) >= AWAY ? 0 : up >= 0 ? 0.03 : -0.03); // what's left of a Planet Cracker drifts out of the way of the planets
        this.pos = new Vec3(Orbit.SUN.x + Math.cos(this.angle) * this.distance, y, Orbit.SUN.z + Math.sin(this.angle) * this.distance);
        this.yaw = net.minecraft.util.Mth.wrapDegrees(this.yaw + 0.05F);
        super.tick();
        boolean visited = !this.aboard().isEmpty() || this.galaxy.civs().stream().anyMatch(c -> c.aboard == this.id && this.galaxy.server.getPlayerList().getPlayer(c.id) != null);
        if (visited) {
            this.waits = WAITS;
            this.stays = Math.max(this.stays, EMPTY_STAYS);
            return;
        }
        if (this.looted() && this.stays > EMPTY_STAYS) {
            this.stays = EMPTY_STAYS;
        }
        this.stays--;
        this.waits--;
        boolean seen = this.level().players().stream().anyMatch(p -> p.position().distanceTo(this.pos) < 60);
        if (this.stays <= 0 && !seen && (this.docked.isEmpty() || this.waits <= 0)) {
            this.end("The " + this.title().toLowerCase(java.util.Locale.ROOT) + " drifted away");
        }
        if (this.age % 1200 == 0) {
            this.galaxy.changed();
        }
    }

    @Override
    void tickInside(List<ServerPlayer> aboard) {
        super.tickInside(aboard);
        List<ServerPlayer> targets = aboard.stream().filter(p -> p.isAlive() && !Vessels.looksAround(p) && this.in(p.position()).z > 14).toList();
        List<net.minecraft.world.entity.Mob> there = Guard.of(this);
        if (there.size() < this.droids && this.age % 20 == 0) {
            List<BlockPos> spots = this.plan().spots("droid");
            BlockPos spot = spots.get((this.droids - 1) % spots.size());
            if (this.level().isPositionEntityTicking(this.block(spot)) && there.stream().noneMatch(m -> m.position().distanceTo(this.at(spot)) < 2)) {
                Guard.appear(this, spot, "Rogue droid", 20);
            } else if (this.level().isPositionEntityTicking(this.block(spots.get(this.age / 20 % spots.size())))) {
                Guard.appear(this, spots.get(this.age / 20 % spots.size()), "Rogue droid", 20);
            }
        }
        if (this.age % 5 == 0) {
            Guard.command(this, targets, 2);
        }
    }

    /** One of its droids was killed. */
    void droidDown() {
        this.droids = Math.max(0, this.droids - 1);
        this.galaxy.changed();
    }

    @Override
    void emptied() {
        super.emptied();
        Guard.of(this).forEach(Entity::discard);
    }

    // ------------------------------------------------------------------ its crates

    @Override
    void use(ServerPlayer p, String what, BlockPos in) {
        if (what.equals(Cracker.POD)) {
            this.galaxy.vessels.pod(p, this);
        } else {
            this.open(p, in);
        }
    }

    /** Which crate this block is: the strongbox is the last one. */
    int crate(BlockPos in) {
        int i = 0;
        for (var e : this.plan().consoles.entrySet()) {
            if (e.getValue().equals(WreckRooms.CRATE)) {
                if (e.getKey().equals(in)) {
                    return i;
                }
                i++;
            } else if (e.getValue().equals(WreckRooms.BOX) && e.getKey().equals(in)) {
                return this.crates.size() - 1;
            }
        }
        return -1;
    }

    private void open(ServerPlayer p, BlockPos in) {
        int i = this.crate(in);
        if (i < 0 || i >= this.crates.size()) {
            return;
        }
        if (i == this.crates.size() - 1 && this.droids > 0 && this.level().getDifficulty() != net.minecraft.world.Difficulty.PEACEFUL && !p.isCreative()) {
            p.sendOverlayMessage(Component.literal("It's locked while there are droids: " + this.droids + " left").withStyle(ChatFormatting.RED));
            return;
        }
        CrateMenu.open(p, this, i);
    }
}
