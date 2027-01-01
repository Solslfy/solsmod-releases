package dev.stone.solsmod.galaxy;

import dev.stone.solsmod.sub.Disguise;
import dev.stone.solsmod.sub.Freeze;
import dev.stone.solsmod.sub.SubServers;
import dev.stone.solsmod.sub.Vanish;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.BossEvent;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;

/**
 * A Planet Cracker: a ship as big as a planet's ball, built out in space in stages, flown by its crew. Its owner is the
 * commander and says who does what; whatever nobody does goes on by itself. It fires at a planet it's close to, for power
 * and a fusion core, and then has to cool down and be repaired. Shooting it only breaks its shield and its systems: to
 * destroy it someone has to get inside and blow up its reactor.
 */
final class Cracker extends Vessel {
    // what can be clicked inside
    static final String HELM = "helm";
    static final String NAV = "nav";
    static final String WEAPON = "weapon";
    static final String DEFENSE = "defense";
    static final String ENGINEERING = "engineering";
    static final String HOLD = "hold";
    static final String CREW = "crew";
    static final String POD = "pod";
    static final String BUNK = "bunk";
    static final String CORE = "core";

    enum Role {
        PILOT("Pilot", "flies it"), ENGINEER("Engineer", "power and repairs"), GUNNER("Weapons", "fires the weapon"), DEFENDER("Defense", "the turrets");

        final String title;
        final String about;

        Role(String title, String about) {
            this.title = title;
            this.about = about;
        }
    }

    /** What breaks, and what repairs it at once. */
    enum Fault {
        COOLANT("Coolant pumps", "the reactor gives half its power", new Cost("iron_ingot", 16)), COILS("Charging coils", "the weapon can't charge", new Cost("redstone", 32)),
        LENS("Focus lens", "the weapon can't aim", new Cost("quartz", 16)), ENGINES("Engines", "it only crawls", new Cost("iron_ingot", 24)), SHIELDS("Shield emitters", "the shield doesn't come back", new Cost("gold_ingot", 8));

        final String title;
        final String about;
        final Cost cost;

        Fault(String title, String about, Cost cost) {
            this.title = title;
            this.about = about;
            this.cost = cost;
        }
    }

    record Stage(String title, String about, List<Cost> cost) {
    }

    /** Nuclear parts, or what's as hard to get while there's no Nuclear Age. */
    static Cost nuclear(String part, int count, String instead) {
        return Gear.byId(part) != null ? Cost.part(part, count) : new Cost(instead, count);
    }

    static Cost fuel(int count) {
        return nuclear("fuel_rod", count, "redstone_block");
    }

    static Cost fusion(int count) {
        return nuclear("fusion_core", count, "diamond_block");
    }

    static final List<Stage> STAGES = List.of(
        new Stage("Hull", "The ring, the plating and the rooms inside", List.of(Cost.part("salvage", 32), new Cost("iron_ingot", 256), new Cost("obsidian", 32))),
        new Stage("Engines", "So it can go anywhere", List.of(Cost.part("salvage", 16), Cost.part("drive_coil", 2), fuel(4), new Cost("iron_ingot", 128))),
        new Stage("Reactor", "Power for everything else", List.of(Cost.part("salvage", 16), fusion(1), fuel(8), new Cost("gold_ingot", 48))),
        new Stage("Bridge", "The helm, the shield and six turrets", List.of(Cost.part("salvage", 16), Cost.part("nav_core", 2), Cost.part("turret", 4), new Cost("redstone", 128), new Cost("glass", 64))),
        new Stage("Weapon", "The claws that crack a planet", List.of(Cost.part("salvage", 24), Cost.part("focus_lens", 2), fusion(2), new Cost("diamond", 32), new Cost("quartz", 64))));
    static final int DONE = STAGES.size();

    static final float MOST_ENERGY = 1000;
    static final float PER_ROD = 250;
    static final int MOST_RODS = 32;
    static final int MOST_CELLS = 4;
    static final float MOST_HULL = 5000;
    static final float MOST_SHIELD = 3000;
    static final float MOST_TURRET = 250;
    static final float MOST_LENS = 600;
    static final float MOST_CORE = 400;
    /** Ticks the weapon charges, and what that takes. Then come the 90 seconds everyone knows (`Invasion.CRACK`). */
    static final int CHARGE = 20 * 120;
    static final float SHOT = 800;
    /** Ticks it cools down after firing. */
    static final int COOL = 20 * 60 * 10;
    /** Every repair the crew does by hand takes this much off that. */
    private static final int HELPS = 20 * 60 * 2;
    /** Ticks in which it repairs one thing by itself. */
    private static final int BY_ITSELF = 20 * 60 * 3;
    /** How far a planet's surface may be to fire at it, and how far it may get while it charges. */
    static final double RANGE = 100;
    private static final double LOSES = 125;
    private static final double TURRETS_REACH = 90;
    /** Whoever comes this close is told to go. */
    private static final double WARNS = 125;
    /** Ticks they have for that. */
    private static final int LAST_WORD = 200;
    private static final int ANGRY = 20 * 60 * 5;
    static final int MELTDOWN = 20 * 60;
    private static final int SHIELD_BACK = 20 * 60;
    static final int MOST_BOXES = 60;
    static final double TOP_SPEED = 0.9;

    enum Mode {
        WARN("Warns strangers, then shoots", "Whoever isn't a friend and stays closer than 90 blocks"), RETURN("Only shoots back", "At whoever shot at this ship"), OFF("Off", "The turrets never shoot");

        final String title;
        final String about;

        Mode(String title, String about) {
            this.title = title;
            this.about = about;
        }
    }

    UUID owner;
    /** Its own name, or empty: then it's called after its commander. */
    String name = "";
    final Map<UUID, Set<Role>> crew = new LinkedHashMap<>();
    int stage;
    int[] delivered = new int[8];

    float energy = 200;
    /** Energy left in the fuel rod that's burning. */
    float burning;
    int rods;
    int cells;
    float hullHealth = MOST_HULL;
    float shield = MOST_SHIELD;
    /** Ticks the shield stays down once it broke. */
    int shieldOut;
    final float[] turrets = new float[CrackerHull.TURRETS.size()];
    float lens = MOST_LENS;
    /** What's broken, and how many ticks it has been repairing it by itself. */
    final Map<Fault, Integer> faults = new EnumMap<>(Fault.class);
    int cool;
    Mode mode = Mode.WARN;

    /** The planet it charges for or aims at, or -1. */
    int target = -1;
    int charge;
    /** Charged: the attack on the planet is going on (`Invasion` with this ship). */
    boolean aimed;
    /** Ticks its charging still waits for the planet's owner after a restart. */
    int waits;
    int fired;
    float core = MOST_CORE;
    /** Ticks until the reactor blows up, or 0. */
    int meltdown;
    private UUID saboteur;

    Vec3 speed = Vec3.ZERO;
    private float yawTurn;
    private float pitchTurn;
    /** The planet the autopilot flies to, or -1. */
    int course = -1;
    private Display.ItemDisplay seat;
    private UUID pilot;

    // not saved: a restart calms everyone down
    private int calm = 10000;
    private final Map<UUID, Integer> hostile = new HashMap<>();
    private final Map<UUID, Integer> warned = new HashMap<>();
    int droids = 8;
    private ServerBossEvent bar;
    private Entity glow;
    private int glowSize = -1;
    private Entity beam;
    private int beamLeft;
    private final List<Display> holo = new ArrayList<>();
    private List<Integer> holoPlanets = List.of();
    private final Map<UUID, Shuttle> shuttles = new HashMap<>();

    /** On its way to someone who has to wait where they were, without being hit (`hurt`: their `hurtTime` a tick ago). */
    private record Shuttle(Vec3 from, int left, int hurt) {
    }

    private static final Map<UUID, Cracker> SEATS = new HashMap<>();

    Cracker(Galaxy galaxy, int id, int slot, Vec3 pos, UUID owner) {
        super(galaxy, id, slot, pos);
        this.owner = owner;
        Arrays.fill(this.turrets, MOST_TURRET);
    }

    static void clearAll() {
        SEATS.clear();
    }

    // ------------------------------------------------------------------ what it is

    @Override
    String title() {
        Civ c = this.galaxy.civ(this.owner);
        return !this.name.isEmpty() ? this.name : (c == null ? "nobody" : this.galaxy.actor(c)) + "'s Planet Cracker";
    }

    @Override
    Plan plan() {
        return CrackerRooms.plan();
    }

    @Override
    List<Models.Part> model() {
        return CrackerHull.MODELS.get(this.stage);
    }

    private static final BallLook LOOK = far(CrackerHull.FAR, 32);
    private static final BallLook FRAME = far(CrackerHull.MODELS.getFirst(), 32);

    @Override
    BallLook far() {
        return this.stage == 0 ? FRAME : LOOK;
    }

    @Override
    double size() {
        return 32;
    }

    @Override
    Vec3 mouth() {
        return this.outside(CrackerHull.MOUTH.x, CrackerHull.MOUTH.y, CrackerHull.MOUTH.z);
    }

    @Override
    double mouthSize() {
        return CrackerHull.MOUTH_SIZE;
    }

    @Override
    boolean touches(Vec3 at, double half) {
        return CrackerHull.touches(this.local(at), half);
    }

    boolean finished() {
        return this.stage >= DONE;
    }

    Vec3 focus() {
        return this.outside(CrackerHull.FOCUS.x, CrackerHull.FOCUS.y, CrackerHull.FOCUS.z);
    }

    // ------------------------------------------------------------------ saving

    @Override
    CompoundTag save() {
        CompoundTag t = super.save();
        t.putInt("rooms", CrackerRooms.VERSION);
        t.putString("owner", this.owner.toString());
        t.putString("name", this.name);
        CompoundTag people = new CompoundTag();
        this.crew.forEach((who, roles) -> people.putString(who.toString(), roles.stream().map(Role::name).collect(Collectors.joining(","))));
        t.put("crew", people);
        t.putInt("stage", this.stage);
        t.putIntArray("delivered", this.delivered);
        t.putFloat("energy", this.energy);
        t.putFloat("burning", this.burning);
        t.putInt("rods", this.rods);
        t.putInt("cells", this.cells);
        t.putFloat("hull", this.hullHealth);
        t.putFloat("shield", this.shield);
        t.putInt("shield_out", this.shieldOut);
        for (int i = 0; i < this.turrets.length; i++) {
            t.putFloat("turret" + i, this.turrets[i]);
        }
        t.putFloat("lens", this.lens);
        CompoundTag broken = new CompoundTag();
        this.faults.forEach((f, n) -> broken.putInt(f.name(), n));
        t.put("faults", broken);
        t.putInt("cool", this.cool);
        t.putString("mode", this.mode.name());
        t.putInt("target", this.target);
        t.putInt("charge", this.charge);
        t.putBoolean("aimed", this.aimed);
        t.putInt("fired", this.fired);
        t.putFloat("core", this.core);
        t.putInt("meltdown", this.meltdown);
        if (this.saboteur != null) {
            t.putString("saboteur", this.saboteur.toString());
        }
        t.putInt("course", this.course);
        t.putDouble("vx", this.speed.x);
        t.putDouble("vy", this.speed.y);
        t.putDouble("vz", this.speed.z);
        return t;
    }

    static Cracker load(Galaxy g, CompoundTag t) {
        UUID owner = Galaxy.uuid(t.getStringOr("owner", ""));
        if (owner == null) {
            return null;
        }
        Cracker c = new Cracker(g, t.getIntOr("id", 0), t.getIntOr("slot", 0), new Vec3(t.getDoubleOr("x", 0), t.getDoubleOr("y", 128), t.getDoubleOr("z", 400)), owner);
        c.read(t);
        if (t.getIntOr("rooms", 0) != CrackerRooms.VERSION) {
            c.built = 0;
            c.builtSaved = 0;
        }
        c.name = t.getStringOr("name", "");
        CompoundTag people = t.getCompoundOrEmpty("crew");
        for (String who : people.keySet()) {
            UUID id = Galaxy.uuid(who);
            Set<Role> roles = EnumSet.noneOf(Role.class);
            for (Role r : Role.values()) {
                if (List.of(people.getStringOr(who, "").split(",")).contains(r.name())) {
                    roles.add(r);
                }
            }
            if (id != null) {
                c.crew.put(id, roles);
            }
        }
        c.stage = Math.clamp(t.getIntOr("stage", 0), 0, DONE);
        int[] got = t.getIntArray("delivered").orElse(new int[0]);
        System.arraycopy(got, 0, c.delivered, 0, Math.min(got.length, c.delivered.length));
        c.energy = Math.clamp(t.getFloatOr("energy", 0), 0, MOST_ENERGY);
        c.burning = t.getFloatOr("burning", 0);
        c.rods = t.getIntOr("rods", 0);
        c.cells = t.getIntOr("cells", 0);
        c.hullHealth = t.getFloatOr("hull", MOST_HULL);
        c.shield = t.getFloatOr("shield", 0);
        c.shieldOut = t.getIntOr("shield_out", 0);
        for (int i = 0; i < c.turrets.length; i++) {
            c.turrets[i] = t.getFloatOr("turret" + i, MOST_TURRET);
        }
        c.lens = t.getFloatOr("lens", MOST_LENS);
        CompoundTag broken = t.getCompoundOrEmpty("faults");
        for (Fault f : Fault.values()) {
            if (broken.contains(f.name())) {
                c.faults.put(f, broken.getIntOr(f.name(), 0));
            }
        }
        c.cool = t.getIntOr("cool", 0);
        for (Mode m : Mode.values()) {
            c.mode = m.name().equals(t.getStringOr("mode", "")) ? m : c.mode;
        }
        c.target = t.getIntOr("target", -1);
        c.charge = t.getIntOr("charge", 0);
        c.aimed = t.getBooleanOr("aimed", false);
        c.waits = c.target >= 0 && !c.aimed ? Invasion.COME_BACK : 0;
        c.fired = t.getIntOr("fired", 0);
        c.core = t.getFloatOr("core", MOST_CORE);
        c.meltdown = t.getIntOr("meltdown", 0);
        c.saboteur = Galaxy.uuid(t.getStringOr("saboteur", ""));
        c.course = t.getIntOr("course", -1);
        c.speed = new Vec3(t.getDoubleOr("vx", 0), t.getDoubleOr("vy", 0), t.getDoubleOr("vz", 0));
        return c;
    }

    // ------------------------------------------------------------------ people

    /** Its commander, their crew, and their friends (who may come in, but not touch the consoles). */
    boolean friend(UUID who) {
        Civ c = this.galaxy.civ(this.owner);
        return who.equals(this.owner) || this.crew.containsKey(who) || c != null && c.friends.contains(who);
    }

    boolean crewed(UUID who) {
        return who.equals(this.owner) || this.crew.containsKey(who);
    }

    /** May this player do that here? The commander does everything. */
    boolean can(ServerPlayer p, Role role) {
        return p.getUUID().equals(this.owner) || this.crew.getOrDefault(p.getUUID(), Set.of()).contains(role) || p.isCreative() && Galaxy.moderates(p);
    }

    boolean commands(ServerPlayer p) {
        return p.getUUID().equals(this.owner) || p.isCreative() && Galaxy.moderates(p);
    }

    private boolean angryAt(UUID who) {
        return this.hostile.getOrDefault(who, 0) > this.galaxy.server.getTickCount();
    }

    /** Someone aboard who has no business there: the droids go after them. An op who looks around is fine until they break something. */
    boolean intruder(ServerPlayer p) {
        return p.isAlive() && !this.friend(p.getUUID()) && !Vessels.looksAround(p) && (!Galaxy.moderates(p) || this.angryAt(p.getUUID()));
    }

    /** The people of its crew who are in the galaxy. */
    private List<ServerPlayer> crewHere() {
        return this.galaxy.players().stream().filter(p -> this.crewed(p.getUUID())).toList();
    }

    /** How others read about them: nobody hears of a vanished player. */
    private String who(ServerPlayer p) {
        return this.galaxy.actor(this.civ(p));
    }

    /** Is someone of its crew with it: inside, or right next to it? */
    boolean manned() {
        return this.crewHere().stream().anyMatch(p -> p.isAlive() && !p.isSpectator() && this.near(p));
    }

    void tellCrew(String text, ChatFormatting color) {
        this.crewHere().forEach(p -> Galaxy.say(p, text, color));
    }

    @Override
    String refuse(ServerPlayer p) {
        if (this.stage == 0) {
            return "Only its frame is there yet: /galaxy cracker shows what it needs";
        }
        if (this.friend(p.getUUID()) || Vessels.looksAround(p) || Galaxy.moderates(p) && !this.angryAt(p.getUUID())) {
            return null;
        }
        return !this.finished() ? "Only its crew can go in while it's being built" : this.shield > 0 ? "Its shield keeps you out: shoot it down first" : null;
    }

    @Override
    void entered(ServerPlayer p) {
        if (this.intruder(p)) {
            Galaxy.say(p, "You're inside. Find the reactor (orange) and blow it up, before the shield is back and the droids get you", ChatFormatting.GOLD);
            this.tellCrew(who(p) + " boarded " + this.title() + "!", ChatFormatting.RED);
        } else if (!this.finished()) {
            Galaxy.say(p, "The " + STAGES.get(this.stage).title().toLowerCase(java.util.Locale.ROOT) + " comes next: /galaxy cracker", ChatFormatting.YELLOW);
        } else {
            Galaxy.say(p, "Follow the blue line to the bridge. Right-click the desks to use them", ChatFormatting.GRAY);
        }
    }

    // ------------------------------------------------------------------ building it

    /** How much of this is still needed for the stage that's being built. */
    int needs(int i) {
        List<Cost> cost = this.finished() ? List.of() : STAGES.get(this.stage).cost();
        return i >= cost.size() ? 0 : Math.max(0, cost.get(i).count() - this.delivered[i]);
    }

    /** Is this player close enough to hand things over? */
    boolean near(ServerPlayer p) {
        return p.level() == this.level() && (this.holds(p) || p.position().distanceTo(this.pos) < 110);
    }

    /** Takes what they have of it, up to what's needed. Says why when nothing. */
    String deliver(ServerPlayer p, int i) {
        int need = this.needs(i);
        if (need == 0) {
            return "That's all there already";
        }
        if (!this.near(p)) {
            return "Fly up to it first: it's out in space";
        }
        Cost what = STAGES.get(this.stage).cost().get(i);
        int give = p.isCreative() ? need : Math.min(need, what.has(p));
        if (give == 0 || !Cost.pay(p, List.of(new Cost(what.id(), give)))) {
            return "You have none of that with you";
        }
        this.delivered[i] += give;
        p.level().playSound(null, p.blockPosition(), SoundEvents.ANVIL_USE, SoundSource.PLAYERS, 0.5F, 1.4F);
        boolean all = true;
        for (int k = 0; k < STAGES.get(this.stage).cost().size(); k++) {
            all &= this.needs(k) == 0;
        }
        if (all) {
            this.built(STAGES.get(this.stage));
        }
        this.saved(p);
        return null;
    }

    private void built(Stage done) {
        this.stage++;
        Arrays.fill(this.delivered, 0);
        Civ c = this.galaxy.civ(this.owner);
        this.near(200).forEach(p -> {
            p.level().playSound(null, p.blockPosition(), SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, SoundSource.PLAYERS, 1.0F, 1.0F);
            Galaxy.title(p, done.title() + " finished", this.finished() ? this.title() + " is ready" : "Next: " + STAGES.get(this.stage).title(), ChatFormatting.GOLD);
        });
        if (this.finished()) {
            this.shield = 0;
            this.galaxy.announce((c == null ? "Someone" : this.galaxy.actor(c)) + " finished " + (this.name.isEmpty() ? "a Planet Cracker" : "the Planet Cracker " + this.name) + "! It can destroy planets", ChatFormatting.DARK_RED);
            this.tellCrew("It flies, but the weapon needs power: load fuel rods in engineering and a fusion core at the weapon desk", ChatFormatting.YELLOW);
        }
    }

    /** Both files right away, like a chest: a crash in between would give things twice, or lose them. */
    void saved(ServerPlayer p) {
        this.galaxy.changed();
        this.galaxy.save(true);
        SubServers.savePlayer(p);
    }

    // ------------------------------------------------------------------ the desks

    @Override
    void use(ServerPlayer p, String what, BlockPos in) {
        switch (what) {
            case POD -> {
                this.galaxy.vessels.pod(p, this);
                return;
            }
            case BUNK -> {
                if (this.intruder(p)) {
                    p.sendOverlayMessage(Component.literal("Only its crew can rest here").withStyle(ChatFormatting.RED));
                } else {
                    this.rest(p);
                }
                return;
            }
            case CORE -> {
                p.sendOverlayMessage(Component.literal("Reactor: " + Math.round(this.core * 100 / MOST_CORE) + "%" + (this.intruder(p) ? ". Hit it, shoot it, blow it up!" : ". Its desk is over there")).withStyle(ChatFormatting.GOLD));
                return;
            }
            default -> {
            }
        }
        String no = !this.crewed(p.getUUID()) && !this.commands(p) ? "Only its crew can use this" : switch (what) {
            case HELM, NAV, DEFENSE -> this.stage < 4 ? "This works once the bridge is built" : null;
            case ENGINEERING -> this.stage < 3 ? "This works once the reactor is built" : null;
            case WEAPON -> !this.finished() ? "This works once the weapon is built" : null;
            default -> null;
        };
        if (no != null) {
            p.sendOverlayMessage(Component.literal(no).withStyle(ChatFormatting.RED));
            return;
        }
        if (what.equals(HELM)) {
            this.takeHelm(p);
        } else {
            CrackerMenu.open(p, this, what);
        }
    }

    private void rest(ServerPlayer p) {
        if (this.calm < 200 && this.finished()) {
            p.sendOverlayMessage(Component.literal("Not while the ship is under fire").withStyle(ChatFormatting.RED));
            return;
        }
        p.setHealth(p.getMaxHealth());
        p.removeAllEffects();
        p.level().playSound(null, p.blockPosition(), SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.PLAYERS, 1.0F, 1.0F);
        p.sendOverlayMessage(Component.literal("Rested: you're as good as new").withStyle(ChatFormatting.GREEN));
    }

    // ------------------------------------------------------------------ flying it

    /** The ship this player steers right now, or null. */
    static Cracker steers(Entity p) {
        return p.getVehicle() == null ? null : SEATS.get(p.getVehicle().getUUID());
    }

    ServerPlayer steersman() {
        return this.seat != null && this.seat.getFirstPassenger() instanceof ServerPlayer p ? p : null;
    }

    /** Is this who sat at the helm a moment ago? */
    boolean satHere(ServerPlayer p) {
        return p.getUUID().equals(this.pilot);
    }

    void takeHelm(ServerPlayer p) {
        ServerPlayer there = this.steersman();
        String no = !this.can(p, Role.PILOT) ? "The commander didn't make you a pilot" : there != null ? who(there) + " is flying it" : null;
        if (no != null) {
            p.sendOverlayMessage(Component.literal(no).withStyle(ChatFormatting.RED));
            return;
        }
        this.clearSeat();
        ServerLevel level = this.level();
        Vec3 at = this.outside(CrackerHull.HELM.x, CrackerHull.HELM.y, CrackerHull.HELM.z);
        ChunkPos chunk = ChunkPos.containing(BlockPos.containing(at));
        level.getChunkSource().addTicketWithRadius(TicketType.PORTAL, chunk, 3);
        level.getChunk(chunk.x(), chunk.z());
        this.seat = EntityTypes.ITEM_DISPLAY.create(level, EntitySpawnReason.COMMAND);
        this.seat.setPosRotInterpolationDuration(3);
        this.seat.snapTo(at.x, at.y, at.z, 0, 0);
        SEATS.put(this.seat.getUUID(), this);
        Rig.addTemp(level, this.seat);
        this.pilot = p.getUUID();
        SubServers.teleportTo(p, level, at, this.yaw, this.pitch);
        p.startRiding(this.seat, true, false);
        Galaxy.say(p, "W speeds up, S brakes, look where you want to go: it's heavy, so it turns slowly. Sneak to go back to the bridge.", ChatFormatting.GRAY);
    }

    private void clearSeat() {
        if (this.seat != null) {
            SEATS.remove(this.seat.getUUID());
            this.seat.ejectPassengers();
            this.seat.discard();
            this.seat = null;
        }
        this.pilot = null;
    }

    /** From the helm back onto the bridge. */
    void stepBack(ServerPlayer p) {
        this.clearSeat();
        if (p.isAlive()) {
            this.enter(p, this.plan().spot("bridge"));
        }
    }

    private void fly() {
        ServerPlayer p = this.steersman();
        if (this.seat != null && p == null) {
            ServerPlayer left = this.galaxy.server.getPlayerList().getPlayer(this.pilot);
            if (left != null && left.level() == this.level() && slotAt(left.position()) < 0) {
                this.stepBack(left);
            } else {
                this.clearSeat();
            }
        }
        boolean works = this.stage >= 2;
        Input in = p == null ? Input.EMPTY : p.getLastClientInput();
        float wantYaw = this.yaw;
        float wantPitch = this.pitch;
        double throttle = 0;
        boolean steered = false;
        if (p != null) {
            wantYaw = p.getYRot();
            wantPitch = Math.clamp(p.getXRot(), -40, 40);
            throttle = in.forward() ? 1 : in.backward() ? -0.25 : 0;
            steered = in.forward() || in.backward();
            if (steered && this.course >= 0) {
                this.course = -1;
                p.sendOverlayMessage(Component.literal("Autopilot off").withStyle(ChatFormatting.YELLOW));
            }
        }
        Planet to = this.course < 0 ? null : this.galaxy.planet(this.course);
        if (this.course >= 0 && (to == null || to.destroyed)) {
            this.course = -1;
        }
        if (to != null && !steered && works) {
            Vec3 ball = this.galaxy.space.at(to);
            double gap = ball.distanceTo(this.pos) - this.galaxy.space.radius(to);
            Vec3 way = this.around(ball).subtract(this.pos);
            wantYaw = (float) Math.toDegrees(Math.atan2(-way.x, way.z));
            wantPitch = (float) Math.clamp(-Math.toDegrees(Math.atan2(way.y, way.horizontalDistance())), -40, 40);
            boolean faces = Math.abs(Mth.wrapDegrees(wantYaw - this.yaw)) < 6;
            throttle = gap < 62 ? 0 : Math.abs(Mth.wrapDegrees(wantYaw - this.yaw)) > 60 ? 0.15 : Math.clamp((gap - 50) / 90, 0.15, 1);
            if (gap < 66 && faces && this.speed.length() < 0.25) {
                this.course = -1;
                this.tellCrew(this.title() + " is at " + to.name, ChatFormatting.AQUA);
            }
        }
        float power = !works ? 0 : this.faults.containsKey(Fault.ENGINES) || this.energy < 1 ? 0.3F : 1; // without power: slow, but never stranded
        this.yawTurn = turn(this.yawTurn, Mth.wrapDegrees(wantYaw - this.yaw), power);
        this.pitchTurn = turn(this.pitchTurn, wantPitch - this.pitch, power);
        this.yaw = Mth.wrapDegrees(this.yaw + this.yawTurn);
        this.pitch += this.pitchTurn;
        Vec3 ahead = Vec3.directionFromRotation(this.pitch, this.yaw);
        Vec3 want = ahead.scale(throttle * TOP_SPEED * power);
        boolean coasts = p != null && throttle == 0 && this.course < 0;
        this.speed = coasts ? this.speed.scale(0.995) : this.speed.lerp(want, throttle == 0 ? 0.03 : 0.012);
        if (this.speed.lengthSqr() < 1.0E-5) {
            this.speed = Vec3.ZERO;
        }
        if (throttle != 0) {
            this.energy = Math.max(0, this.energy - 0.02F);
        }
        Vec3 next = this.pos.add(this.speed);
        Planet near = this.galaxy.space.near(this.pos, 100);
        if (near != null) { // close to a planet it goes along with it
            Vec3 ball = this.galaxy.space.at(near);
            double gap = ball.distanceTo(this.pos) - this.galaxy.space.radius(near);
            next = next.add(ball.subtract(this.galaxy.space.at(near, this.galaxy.space.clock() - 1)).scale(Math.clamp((100 - gap) / 30, 0.0, 1.0)));
            next = this.keepOff(next, ball, this.galaxy.space.radius(near) + 36);
        }
        next = this.keepOff(next, Orbit.SUN, SolarSystem.HOT + 40);
        next = this.keepOff(next, this.galaxy.space.station(), 60);
        for (Orbital o : this.galaxy.space.orbitals()) {
            next = this.keepOff(next, o.middle(), 50);
        }
        for (Vessel v : this.galaxy.vessels.all()) {
            if (v != this) {
                next = this.keepOff(next, v.pos, v.size() + 34);
            }
        }
        this.pos = new Vec3(next.x, Math.clamp(next.y, 50, 210), next.z);
        if (this.seat != null) {
            Vec3 at = this.outside(CrackerHull.HELM.x, CrackerHull.HELM.y, CrackerHull.HELM.z);
            this.seat.setPos(at.x, at.y, at.z);
        }
        if (this.speed.length() > 0.08 && this.hull != null && this.age % 2 == 0) {
            for (int side = -1; side <= 1; side += 2) {
                Vec3 out = this.outside(12 * side, -1, -25);
                this.level().sendParticles(ParticleTypes.SOUL_FIRE_FLAME, true, true, out.x, out.y, out.z, 4, 0.8, 0.8, 0.8, 0.02);
            }
        }
        if (p != null && this.age % 5 == 0) {
            this.dashboard(p);
        }
    }

    private static float turn(float now, float off, float power) {
        float want = Math.clamp(off * 0.03F, -0.6F, 0.6F) * power;
        return now + Math.clamp(want - now, -0.02F, 0.02F);
    }

    /** Where to steer to get there: straight, or past the sun when that's in the way. */
    private Vec3 around(Vec3 to) {
        Vec3 way = to.subtract(this.pos);
        double along = Math.clamp(Orbit.SUN.subtract(this.pos).dot(way) / way.lengthSqr(), 0.0, 1.0);
        Vec3 closest = this.pos.add(way.scale(along));
        Vec3 off = new Vec3(closest.x - Orbit.SUN.x, 0, closest.z - Orbit.SUN.z);
        double room = SolarSystem.HOT + 70;
        if (off.length() > room || along <= 0 || along >= 1) {
            return to;
        }
        Vec3 side = off.lengthSqr() < 1 ? new Vec3(-way.z, 0, way.x).normalize() : off.normalize();
        return Orbit.SUN.add(side.scale(room + 25)).add(way.normalize().scale(20));
    }

    private Vec3 keepOff(Vec3 at, Vec3 middle, double least) {
        Vec3 out = at.subtract(middle);
        double d = out.length();
        if (d >= least) {
            return at;
        }
        out = d < 0.01 ? new Vec3(1, 0, 0) : out.scale(1 / d);
        double in = this.speed.dot(out);
        if (in < 0) {
            this.speed = this.speed.subtract(out.scale(in)); // along it, not into it
        }
        return middle.add(out.scale(Math.min(least, d + 0.5)));
    }

    private void dashboard(ServerPlayer p) {
        Planet near = this.galaxy.space.near(this.pos, 160);
        String text = "Speed " + Math.round(this.speed.length() * 20) + "  Power " + Math.round(this.energy * 100 / MOST_ENERGY) + "%  Shield " + Math.round(this.shield * 100 / MOST_SHIELD) + "%";
        Civ c = this.galaxy.civ(p.getUUID());
        Planet to = c == null ? null : this.galaxy.planet(c.course);
        if (near != null) {
            text += "  " + near.name + " " + Math.round(this.gap(near)) + "m";
        }
        if (to != null && to != near && !to.destroyed) {
            text += "  " + Rig.arrow(p, this.galaxy.space.at(to)) + " " + to.name + " " + Math.round(this.gap(to)) + "m";
        }
        p.sendOverlayMessage(Component.literal(text).withStyle(this.energy < 50 ? ChatFormatting.RED : ChatFormatting.AQUA));
    }

    double gap(Planet p) {
        return this.galaxy.space.at(p).distanceTo(this.pos) - this.galaxy.space.radius(p);
    }

    // ------------------------------------------------------------------ power and repairs

    /** What the reactor gives each tick while a rod burns. */
    float output() {
        return this.faults.containsKey(Fault.COOLANT) ? 0.12F : 0.25F;
    }

    private void power() {
        if (this.stage < 3) {
            return;
        }
        if (this.burning <= 0 && this.rods > 0 && this.energy < MOST_ENERGY - PER_ROD * 0.5F) {
            this.rods--;
            this.burning = PER_ROD;
            this.galaxy.changed();
        }
        if (this.burning > 0 && this.energy < MOST_ENERGY) {
            float give = Math.min(this.output(), this.burning);
            this.burning -= give;
            this.energy = Math.min(MOST_ENERGY, this.energy + give);
        } else if (this.energy < 100) {
            this.energy += 0.02F; // its solar panels: enough to get home
        }
    }

    private void repair() {
        this.calm++;
        if (this.shieldOut > 0) {
            this.shieldOut--;
        }
        if (this.stage >= 4 && this.calm > 200 && this.shieldOut == 0 && this.shield < MOST_SHIELD && !this.faults.containsKey(Fault.SHIELDS) && this.energy > 1 && this.meltdown == 0) {
            this.shield = Math.min(MOST_SHIELD, this.shield + 2);
            this.energy = Math.max(0, this.energy - 0.03F);
        }
        if (this.age % 20 == 0) {
            this.hullHealth = Math.min(MOST_HULL, this.hullHealth + 2);
            if (this.calm > 200) {
                this.lens = Math.min(MOST_LENS, this.lens + 2);
                for (int i = 0; i < this.turrets.length; i++) {
                    this.turrets[i] = Math.min(MOST_TURRET, this.turrets[i] + 2);
                }
            }
            if (this.meltdown == 0 && this.aboard().stream().noneMatch(this::intruder)) {
                this.core = Math.min(MOST_CORE, this.core + 4);
            }
        }
        // one thing after another by itself: whatever the crew doesn't do
        for (Map.Entry<Fault, Integer> f : this.faults.entrySet()) {
            f.setValue(f.getValue() + 1);
            if (f.getValue() >= BY_ITSELF) {
                this.faults.remove(f.getKey());
                this.tellCrew(this.title() + " repaired its " + f.getKey().title.toLowerCase(java.util.Locale.ROOT) + " by itself", ChatFormatting.GREEN);
                this.galaxy.changed();
            }
            break;
        }
        if (this.cool > 0) {
            this.cool--;
        }
    }

    /** The crew repairs it: at once, and the weapon is ready sooner. Says why when it can't. */
    String fix(ServerPlayer p, Fault f) {
        if (!this.can(p, Role.ENGINEER)) {
            return "The commander didn't make you an engineer";
        }
        if (!this.faults.containsKey(f)) {
            return "That works already";
        }
        if (!Cost.pay(p, List.of(f.cost))) {
            return "You need " + f.cost.count() + " " + f.cost.stack().getHoverName().getString() + " for that";
        }
        this.faults.remove(f);
        this.cool = Math.max(0, this.cool - HELPS);
        p.level().playSound(null, p.blockPosition(), SoundEvents.IRON_GOLEM_REPAIR, SoundSource.PLAYERS, 1.0F, 1.0F);
        this.saved(p);
        return null;
    }

    /** Iron for the hull, 40 for each ingot. */
    String patch(ServerPlayer p) {
        Cost iron = new Cost("iron_ingot", 1);
        int n = (int) Math.min(Math.ceil((MOST_HULL - this.hullHealth) / 40), p.isCreative() ? 64 : Math.min(64, iron.has(p)));
        if (!this.can(p, Role.ENGINEER)) {
            return "The commander didn't make you an engineer";
        }
        if (this.hullHealth >= MOST_HULL) {
            return "The hull is as good as new";
        }
        if (n <= 0 || !Cost.pay(p, List.of(new Cost("iron_ingot", n)))) {
            return "You need iron ingots for that";
        }
        this.hullHealth = Math.min(MOST_HULL, this.hullHealth + n * 40);
        p.level().playSound(null, p.blockPosition(), SoundEvents.IRON_GOLEM_REPAIR, SoundSource.PLAYERS, 1.0F, 1.0F);
        this.saved(p);
        return null;
    }

    /** Fuel rods into the reactor: as many as they have and as fit. */
    String loadRods(ServerPlayer p) {
        Cost rod = fuel(1);
        int n = Math.min(MOST_RODS - this.rods, p.isCreative() ? MOST_RODS : rod.has(p));
        if (!this.can(p, Role.ENGINEER)) {
            return "The commander didn't make you an engineer";
        }
        if (this.rods >= MOST_RODS) {
            return "It's full of fuel";
        }
        if (n <= 0 || !Cost.pay(p, List.of(new Cost(rod.id(), n)))) {
            return "You have no " + rod.stack().getHoverName().getString() + " with you";
        }
        this.rods += n;
        p.level().playSound(null, p.blockPosition(), SoundEvents.BEACON_ACTIVATE, SoundSource.PLAYERS, 0.7F, 1.4F);
        this.saved(p);
        return null;
    }

    /** Fusion cores into the weapon: it uses one for each shot. */
    String loadCells(ServerPlayer p) {
        Cost cell = fusion(1);
        int n = Math.min(MOST_CELLS - this.cells, p.isCreative() ? MOST_CELLS : cell.has(p));
        if (!this.can(p, Role.GUNNER) && !this.can(p, Role.ENGINEER)) {
            return "The commander didn't give you the weapon";
        }
        if (this.cells >= MOST_CELLS) {
            return "It holds " + MOST_CELLS + " at most";
        }
        if (n <= 0 || !Cost.pay(p, List.of(new Cost(cell.id(), n)))) {
            return "You have no " + cell.stack().getHoverName().getString() + " with you";
        }
        this.cells += n;
        p.level().playSound(null, p.blockPosition(), SoundEvents.RESPAWN_ANCHOR_CHARGE, SoundSource.PLAYERS, 1.0F, 1.0F);
        this.saved(p);
        return null;
    }

    // ------------------------------------------------------------------ the weapon

    int boxes() {
        return this.hauls().stream().mapToInt(h -> h.boxes().size()).sum();
    }

    List<Haul> hauls() {
        return this.galaxy.hauls.stream().filter(h -> h.ship == this.id).toList();
    }

    /** Why the weapon can't fire at all now, or null. */
    String notReady() {
        return !this.finished() ? "It isn't built yet"
            : this.meltdown > 0 ? "The reactor is melting down"
            : this.cool > 0 ? "It cools down for another " + Galaxy.minutes(this.cool)
            : this.faults.containsKey(Fault.COILS) ? "Its charging coils are broken: engineering can repair them"
            : this.faults.containsKey(Fault.LENS) ? "Its focus lens is broken: engineering can repair it"
            : this.cells == 0 ? "Load a " + fusion(1).stack().getHoverName().getString() + " first"
            : this.energy < 100 ? "Not enough power: engineering needs fuel rods"
            : this.boxes() >= MOST_BOXES ? "The hold is full: empty it first" : null;
    }

    /** Why it can't fire at this planet now, or null. */
    String cantCrack(ServerPlayer p, Planet planet) {
        if (!this.can(p, Role.GUNNER)) {
            return "The commander didn't give you the weapon";
        }
        if (!this.galaxy.cracking) {
            return "An op turned planet cracking off in this galaxy";
        }
        if (this.target >= 0) {
            return "It's charging already";
        }
        String no = this.notReady();
        if (no != null) {
            return no;
        }
        if (planet == null || planet.destroyed) {
            return "Fly up to a planet first: at most " + (int) RANGE + " blocks from it";
        }
        if (this.gap(planet) > RANGE) {
            return planet.name + " is too far away: get within " + (int) RANGE + " blocks";
        }
        if (planet.owner != null && this.crewed(planet.owner)) {
            return planet.owner.equals(this.owner) ? planet.name + " is your own commander's planet" : this.galaxy.ownerName(planet) + " is in the crew";
        }
        String bound = p.getUUID().equals(this.owner) ? null : this.bound(planet);
        return bound != null ? bound : Invasion.refuse(this.galaxy, p, planet);
    }

    /** Why its commander can't attack who lives there: they're in one empire. Or null. */
    private String bound(Planet planet) {
        Civ boss = this.galaxy.civ(this.owner);
        return boss == null || this.galaxy.empires.bound(boss, planet) == null ? null : planet.name + " is in one empire with " + this.title();
    }

    /** Starts to charge for this planet, after `cantCrack` said nothing. Everyone is told. */
    void aim(ServerPlayer p, Planet planet) {
        this.target = planet.id;
        this.charge = 0;
        this.waits = 0;
        this.aimed = false;
        Invasion.unshield(this.galaxy, this.galaxy.civ(this.owner));
        Invasion.unshield(this.galaxy, this.galaxy.civ(p));
        if (planet.alien()) {
            this.galaxy.aliens.attackedBy(this.galaxy.civ(this.owner), planet, "You're cracking their planet");
            if (!p.getUUID().equals(this.owner)) {
                this.galaxy.aliens.attackedBy(this.galaxy.civ(p), planet, "You're cracking their planet");
            }
        }
        this.galaxy.changed();
        this.galaxy.save(true);
        this.galaxy.announce(this.title() + " is charging its weapon next to " + planet.name + "! In " + CHARGE / 1200 + " minutes it takes aim. Stop it: shoot at the ship out in space, or build a Shield Generator", ChatFormatting.RED);
        Invasion.warn(this.galaxy, planet, "PLANET CRACKER", "It's charging next to " + planet.name, this.title() + " is about to destroy your planet " + planet.name);
        this.everywhere(SoundEvents.RAID_HORN.value(), 0.5F);
    }

    /** The weapon goes off without a shot. `broke` when someone broke it. */
    void callOff(String why, boolean broke) {
        if (this.target < 0) {
            return;
        }
        Planet planet = this.galaxy.planet(this.target);
        Invasion attack = this.attack();
        this.target = -1;
        this.charge = 0;
        this.aimed = false;
        if (broke) {
            this.cool = Math.max(this.cool, COOL / 2);
            this.faults.putIfAbsent(Fault.LENS, 0);
        }
        this.galaxy.changed();
        if (attack != null) {
            attack.callOff();
        }
        this.galaxy.announce(why + (planet == null ? "" : ". " + planet.name + " is safe for now"), ChatFormatting.GREEN);
        this.galaxy.save(true);
    }

    Invasion attack() {
        return this.galaxy.invasions.stream().filter(i -> i.ship == this.id).findFirst().orElse(null);
    }

    private void weapon() {
        if (this.beam != null && --this.beamLeft <= 0) {
            Arms.removeProp(this.beam);
            this.beam = null;
        }
        if (this.target < 0) {
            this.glow(0);
            return;
        }
        Planet planet = this.galaxy.planet(this.target);
        if (planet == null || planet.destroyed) {
            this.callOff(this.title() + " has nothing left to fire at", false);
            return;
        }
        if (this.gap(planet) > LOSES) {
            this.callOff(this.title() + " got too far away from " + planet.name, false);
            return;
        }
        if (!this.galaxy.cracking) { // also when it has taken aim already
            this.callOff("An op stopped " + this.title(), false);
            return;
        }
        if (!this.aimed && this.age % 20 == 0) {
            String no = planet.owner == null && !planet.alien() ? "Nobody lives on " + planet.name + " any more"
                : planet.alien() && !this.galaxy.aliens.on ? "The " + planet.aliens.title + " are away" : this.bound(planet) != null ? this.bound(planet)
                : planet.generator != null ? "A Shield Generator went up on " + planet.name : this.galaxy.shielded(planet) ? this.galaxy.shieldedText(planet) : null;
            if (no != null) {
                this.callOff(no, false);
                return;
            }
        }
        if (!this.aimed) {
            if (this.waits > 0) { // after a restart whoever lives there gets the time to come back, as in Invasion
                this.waits = planet.owner == null || Invasion.back(this.galaxy, planet.owner) ? 0 : this.waits - 1;
                if (this.waits > 0) {
                    return;
                }
            }
            if (this.charge >= CHARGE - 1 && !this.galaxy.offlineRaids && planet.owner != null && (!Invasion.back(this.galaxy, planet.owner) || Vanish.is(this.galaxy.online(planet.owner)))) {
                if (this.age % 200 == 0) { // it stays charged: logging out saves nobody's planet for good
                    this.tellCrew(this.galaxy.ownerName(planet) + " isn't here: the weapon takes aim as soon as they are", ChatFormatting.YELLOW);
                }
                return;
            }
            float use = SHOT / CHARGE;
            if (this.energy < use) {
                if (this.age % 200 == 0) {
                    this.tellCrew("No power: the weapon doesn't charge any further. Load fuel rods in engineering", ChatFormatting.RED);
                }
                return;
            }
            this.energy -= use;
            this.charge++;
            this.glow(1 + this.charge * 9 / CHARGE);
            if (this.charge == CHARGE / 2) {
                this.galaxy.announce(this.title() + " is half charged. " + CHARGE / 2400 + " minute until it aims at " + planet.name, ChatFormatting.RED);
            }
            if (this.charge >= CHARGE) {
                this.cells--;
                this.aimed = true;
                Invasion.crack(this.galaxy, this.galaxy.civ(this.owner), planet, this);
            }
        } else {
            Invasion attack = this.attack();
            if (attack == null) {
                this.missed(); // the save is from in between
                return;
            }
            this.glow(10);
            if (Invasion.CRACK - attack.progress <= 60 && this.beam == null) {
                this.shine(planet);
            }
        }
        if (this.age % 4 == 0 && this.hull != null) {
            DustParticleOptions dust = new DustParticleOptions(0xFF5010, 2.5F);
            Vec3 focus = this.focus();
            for (int i = 0; i < 4; i++) {
                double a = Math.PI / 2 * i;
                Vec3 claw = this.outside(Math.sin(a) * 9, Math.cos(a) * 9, 21);
                double k = (this.age / 4 % 5 + 1) / 5.0;
                this.particle(dust, claw.lerp(focus, k), 1, 0.1);
            }
            this.particle(ParticleTypes.LAVA, focus, 2, 0.8);
        }
        if (this.age % (this.aimed ? 20 : 40) == 0) {
            float pitch = this.aimed ? 1.4F : 0.6F + 0.6F * this.charge / CHARGE;
            this.near(180).forEach(p -> p.level().playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.WARDEN_HEARTBEAT, SoundSource.HOSTILE, 1.5F, pitch));
        }
    }

    /** To everyone out in space, however far. */
    private void particle(ParticleOptions what, Vec3 at, int count, double spread) {
        this.level().sendParticles(what, true, true, at.x, at.y, at.z, count, spread, spread, spread, 0);
    }

    /** The light that grows in its focus, in ten steps. */
    private void glow(int size) {
        if (size == 0 || this.hull == null) {
            if (this.glow != null) {
                Arms.removeProp(this.glow);
                this.glow = null;
            }
            this.glowSize = -1;
            return;
        }
        if (this.glow == null || this.glow.isRemoved() || this.glowSize != size) {
            if (this.glow != null) {
                Arms.removeProp(this.glow);
            }
            double s = 0.8 + size * 0.42;
            Vec3 f = CrackerHull.FOCUS;
            this.glow = Arms.prop(this.level(), List.of(Models.box("shroomlight", f.x, f.y, f.z, s, s, s), Models.turned("magma_block", f.x, f.y, f.z, s * 0.92, s * 0.92, s * 0.92, 45, 45, 0)), this.pos, 8.0F, 3);
            this.glowSize = size;
        }
        this.glow.setPos(this.pos.x, this.pos.y, this.pos.z);
        Arms.turnProp(this.glow, this.yaw, this.pitch);
    }

    /** The beam, from its focus to the planet's ball. */
    private void shine(Planet planet) {
        Vec3 from = this.focus();
        Vec3 way = this.galaxy.space.at(planet).subtract(from);
        this.beamLeft = 100;
        if (this.hull == null) {
            return;
        }
        this.beam = Arms.prop(this.level(), List.of(Models.beam("shroomlight", 0, 0, 0, way.x, way.y, way.z, 1.6), Models.beam("orange_stained_glass", 0, 0, 0, way.x, way.y, way.z, 3.2)), from, 8.0F, 0);
        this.near(260).forEach(p -> p.level().playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.WARDEN_SONIC_BOOM, SoundSource.HOSTILE, 4.0F, 0.5F));
    }

    /** The planet is gone: it has to cool down and be looked after now. */
    void shot(Planet planet) {
        this.target = -1;
        this.charge = 0;
        this.aimed = false;
        this.fired++;
        this.cool = COOL;
        this.faults.putIfAbsent(Fault.COOLANT, 0);
        this.faults.putIfAbsent(Fault.COILS, 0);
        this.faults.putIfAbsent(Fault.LENS, 0);
        this.galaxy.changed();
        this.tellCrew(planet.name + " is gone. The weapon cools down for " + Galaxy.minutes(COOL) + ": whatever you repair in engineering makes that shorter. What was of worth there comes into the hold", ChatFormatting.GOLD);
        this.galaxy.save(true); // the planet's end is saved already: a crash can't give it a weapon that's still cool
    }

    /** The attack ended without a shot: its light over the planet was shot down. */
    void missed() {
        if (this.target < 0) {
            return;
        }
        this.target = -1;
        this.charge = 0;
        this.aimed = false;
        this.cool = Math.max(this.cool, COOL / 2);
        this.faults.putIfAbsent(Fault.LENS, 0);
        this.galaxy.changed();
        this.tellCrew("The shot was stopped. The weapon needs a new lens and " + Galaxy.minutes(this.cool) + " to cool down", ChatFormatting.RED);
    }

    // ------------------------------------------------------------------ being shot at

    @Override
    Hit hit(Vec3 from, Vec3 to) {
        double far = from.distanceTo(to);
        if (from.distanceTo(this.pos) > far + 50) {
            return null;
        }
        CrackerHull.Found f = CrackerHull.hit(this.local(from), this.local(to));
        return f == null ? null : new Hit(this, this.outside(f.at().x, f.at().y, f.at().z), f.part());
    }

    @Override
    void hurt(String part, Entity by, float damage) {
        ServerPlayer p = by instanceof ServerPlayer x ? x : null;
        if (p == null || damage <= 0 || this.gone) {
            return;
        }
        if (this.friend(p.getUUID())) {
            p.sendOverlayMessage(Component.literal("That's a friend's ship").withStyle(ChatFormatting.GRAY));
            return;
        }
        if (!this.finished()) {
            p.sendOverlayMessage(Component.literal("It's still being built: nobody can hurt it yet").withStyle(ChatFormatting.GRAY));
            return;
        }
        if (this.left()) {
            p.sendOverlayMessage(Component.literal("None of its crew is here: you can only attack it while they are").withStyle(ChatFormatting.GRAY));
            return;
        }
        if (!SubServers.pvpAllowed(p, this.level(), BlockPos.containing(this.pos))) {
            return;
        }
        this.angry(p);
        this.calm = 0;
        this.galaxy.changed();
        if (this.shield > 0) {
            this.shield -= damage;
            if (this.shield <= 0) {
                this.shield = 0;
                this.shieldOut = SHIELD_BACK;
                this.near(300).forEach(x -> x.level().playSound(null, x.blockPosition(), SoundEvents.BEACON_DEACTIVATE, SoundSource.HOSTILE, 2.0F, 0.6F));
                this.tellCrew("The shield of " + this.title() + " is down! Its hangar is open to everyone", ChatFormatting.RED);
                this.near(300).stream().filter(x -> !this.crewed(x.getUUID())).forEach(x -> Galaxy.say(x, "The shield of " + this.title() + " is down: fly into its hangar and blow up the reactor", ChatFormatting.GOLD));
            }
            p.sendOverlayMessage(Component.literal(this.title() + ": shield " + Math.round(this.shield) + "/" + Math.round(MOST_SHIELD)).withStyle(ChatFormatting.AQUA));
            return;
        }
        if (part.startsWith(CrackerHull.TURRET)) {
            int i = part.charAt(part.length() - 1) - '0';
            if (this.turrets[i] > 0) {
                this.turrets[i] = Math.max(0, this.turrets[i] - damage);
                if (this.turrets[i] <= 0) {
                    Vec3 t = CrackerHull.TURRETS.get(i);
                    this.particle(ParticleTypes.EXPLOSION_EMITTER, this.outside(t.x, t.y, t.z), 2, 0.5);
                }
                p.sendOverlayMessage(Component.literal("Turret: " + Math.round(this.turrets[i]) + "/" + Math.round(MOST_TURRET)).withStyle(ChatFormatting.RED));
                return;
            }
        }
        if (part.equals(CrackerHull.WEAPON) && this.target >= 0) {
            this.lens = Math.max(0, this.lens - damage);
            p.sendOverlayMessage(Component.literal("The weapon's focus: " + Math.round(this.lens) + "/" + Math.round(MOST_LENS)).withStyle(ChatFormatting.RED));
            if (this.lens <= 0) {
                this.lens = MOST_LENS / 2;
                this.particle(ParticleTypes.EXPLOSION_EMITTER, this.focus(), 8, 3);
                this.callOff(who(p) + " broke the weapon of " + this.title(), true);
            }
            return;
        }
        int before = (int) (this.hullHealth / 1000);
        this.hullHealth = Math.max(0, this.hullHealth - damage);
        if ((int) (this.hullHealth / 1000) < before) {
            List<Fault> can = Arrays.stream(Fault.values()).filter(f -> !this.faults.containsKey(f)).toList();
            if (!can.isEmpty()) {
                Fault f = can.get(this.level().getRandom().nextInt(can.size()));
                this.faults.put(f, 0);
                this.tellCrew(f.title + " of " + this.title() + " broke: " + f.about, ChatFormatting.RED);
            }
        }
        p.sendOverlayMessage(Component.literal(this.title() + ": hull " + Math.round(this.hullHealth) + "/" + Math.round(MOST_HULL)
            + (this.hullHealth <= 0 ? ". Only its reactor is left: get inside" : "")).withStyle(ChatFormatting.RED));
    }

    /** An op turned raids on people who aren't there off, and none of its crew is. */
    private boolean left() {
        return !this.galaxy.offlineRaids && this.target < 0 && this.crewHere().stream().allMatch(dev.stone.solsmod.sub.Vanish::is);
    }

    /** They attacked it: the turrets shoot at them for a while, and their own planet loses its shield. */
    private void angry(ServerPlayer p) {
        this.hostile.put(p.getUUID(), this.galaxy.server.getTickCount() + ANGRY);
        Invasion.unshield(this.galaxy, this.galaxy.civ(p));
    }

    @Override
    void hurtInside(BlockPos in, Entity by, float damage) {
        if (!CORE.equals(this.plan().consoles.get(in)) || !(by instanceof ServerPlayer p) || !this.finished()) {
            return;
        }
        if (this.friend(p.getUUID())) {
            p.sendOverlayMessage(Component.literal("Careful, that's the reactor of your own ship").withStyle(ChatFormatting.YELLOW));
            return;
        }
        if (this.meltdown > 0 || p.isSpectator() || this.left()) {
            return;
        }
        this.angry(p);
        this.calm = 0;
        this.core = Math.max(0, this.core - damage);
        Vec3 at = this.at(in);
        this.level().sendParticles(ParticleTypes.ELECTRIC_SPARK, at.x, at.y + 0.5, at.z, 20, 0.6, 0.8, 0.6, 0.3);
        this.level().playSound(null, this.block(in), SoundEvents.IRON_GOLEM_HURT, SoundSource.HOSTILE, 2.0F, 0.6F);
        p.sendOverlayMessage(Component.literal("Reactor: " + Math.round(this.core) + "/" + Math.round(MOST_CORE)).withStyle(ChatFormatting.RED));
        if (this.core <= 0) {
            this.meltdown = MELTDOWN;
            this.saboteur = p.getUUID();
            this.galaxy.announce("The reactor of " + this.title() + " is melting down! It blows up in " + MELTDOWN / 20 + " seconds", ChatFormatting.DARK_RED);
            this.galaxy.changed();
            this.galaxy.save(true);
        }
    }

    /** The crew stops the meltdown at the engineering desk: it costs all the power there is. */
    String shutDown(ServerPlayer p) {
        if (this.meltdown <= 0) {
            return "The reactor is fine";
        }
        this.meltdown = 0;
        this.core = MOST_CORE / 4;
        this.energy = 0;
        this.burning = 0;
        this.saboteur = null;
        this.galaxy.announce(who(p) + " stopped the meltdown of " + this.title(), ChatFormatting.GREEN);
        this.saved(p);
        return null;
    }

    private void melt() {
        if (this.meltdown <= 0) {
            return;
        }
        if (--this.meltdown <= 0) {
            this.blowUp();
            return;
        }
        if (this.meltdown % 20 == 0) {
            int left = this.meltdown / 20;
            for (ServerPlayer p : this.aboard()) {
                p.level().playSound(null, p.blockPosition(), SoundEvents.NOTE_BLOCK_BELL.value(), SoundSource.HOSTILE, 1.5F, left < 10 ? 1.6F : 0.7F);
                p.sendOverlayMessage(Component.literal("MELTDOWN in " + left + "s: " + (this.crewed(p.getUUID()) ? "stop it at the engineering desk" : "get to your ship or an escape pod")).withStyle(ChatFormatting.RED));
            }
            this.particle(ParticleTypes.EXPLOSION, this.outside(0, 0, -5), 4, 6);
        }
    }

    /** The end of it: whoever did it gets what was in the hold, and a wreck of it drifts there. */
    void blowUp() {
        UUID winner = this.saboteur;
        Civ w = winner == null ? null : this.galaxy.civ(winner);
        String title = this.title();
        this.callOff(title + " never got to fire", false);
        for (Haul h : this.hauls()) {
            h.ship = -1;
            h.owner = w != null ? w.id : h.owner;
        }
        ServerPlayer p = w == null ? null : this.galaxy.server.getPlayerList().getPlayer(w.id);
        if (p != null && this.galaxy.hauls.stream().anyMatch(h -> h.ship < 0 && h.owner.equals(w.id))) {
            Galaxy.say(p, "What was in its hold is yours now: /galaxy salvage", ChatFormatting.GOLD);
        }
        this.end("You got out of " + title + " just in time");
        Vec3 at = this.pos;
        this.galaxy.announce((w == null ? "Nobody stopped its meltdown: " : this.galaxy.actor(w) + " destroyed ") + title + "!", ChatFormatting.DARK_RED);
        this.particle(ParticleTypes.EXPLOSION_EMITTER, at, 40, 12);
        this.galaxy.space.boom(at, 28);
        Wreck.leftOf(this.galaxy.vessels, at);
        this.galaxy.changed();
        this.galaxy.save(true);
    }

    @Override
    void end(String why) {
        ServerPlayer pilot = this.steersman(); // sits out in space, not in its rooms
        this.gone = true;
        this.clearSeat();
        if (pilot != null) {
            this.out(pilot, why);
        }
        super.end(why);
    }

    // ------------------------------------------------------------------ its defenses

    private void defend() {
        int now = this.galaxy.server.getTickCount();
        if (this.stage < 4 || this.age % 5 != 0 || this.hull == null) {
            return;
        }
        List<ServerPlayer> around = this.level().players().stream().filter(p -> slotAt(p.position()) < 0 && p.isAlive() && !Vessels.looksAround(p) && !this.friend(p.getUUID())
            && !this.galaxy.vessels.inPod(p) && (!Galaxy.moderates(p) || this.angryAt(p.getUUID())) && p.position().distanceTo(this.pos) < WARNS + 30).toList();
        this.warned.keySet().removeIf(id -> around.stream().noneMatch(p -> p.getUUID().equals(id)));
        List<ServerPlayer> targets = new ArrayList<>();
        for (ServerPlayer p : around) {
            double d = p.position().distanceTo(this.pos);
            Rig rig = Rig.under(p);
            boolean angry = this.angryAt(p.getUUID()) || rig != null && rig.players().stream().anyMatch(x -> this.angryAt(x.getUUID()));
            Civ c = this.galaxy.civ(p.getUUID());
            if (!SubServers.pvpAllowed(p, this.level(), p.blockPosition()) || !angry && c != null && (c.shield > 0 || this.galaxy.forever(c))) {
                this.warned.remove(p.getUUID()); // they can't shoot back, or are new here and did nothing
                continue;
            }
            if (this.mode == Mode.WARN && !angry && !this.galaxy.empires.linked(this.owner, p.getUUID()) && d < WARNS && this.warned.putIfAbsent(p.getUUID(), now) == null) {
                Galaxy.say(p, "This is " + this.title() + ". Stay away: in " + LAST_WORD / 20 + " seconds its turrets shoot at everyone closer than " + (int) TURRETS_REACH + " blocks", ChatFormatting.RED);
                p.level().playSound(null, p.blockPosition(), SoundEvents.NOTE_BLOCK_BELL.value(), SoundSource.HOSTILE, 1.0F, 0.6F);
            }
            boolean late = this.mode == Mode.WARN && !this.galaxy.empires.linked(this.owner, p.getUUID()) && now - this.warned.getOrDefault(p.getUUID(), now) > LAST_WORD;
            if (this.mode != Mode.OFF && (angry || late) && d < TURRETS_REACH + 25 && this.galaxy.space.near(p.position(), 0) == null) {
                targets.add(p);
            }
        }
        if (targets.isEmpty() || this.energy < 1) {
            return;
        }
        for (int i = 0; i < this.turrets.length; i++) {
            if (this.turrets[i] <= 0 || (this.age / 5 + i) % 3 != 0) {
                continue;
            }
            Vec3 t = CrackerHull.TURRETS.get(i);
            Vec3 muzzle = this.outside(t.x, t.y + (t.y > 0 ? 1.3 : -1.3), t.z);
            ServerPlayer at = targets.stream().filter(p -> p.position().distanceTo(muzzle) < TURRETS_REACH).min(Comparator.comparingDouble(p -> p.position().distanceToSqr(muzzle))).orElse(null);
            if (at != null) {
                this.shoot(muzzle, at);
            }
        }
    }

    /** One shot of a turret: the further away and the faster, the more of them miss. */
    private void shoot(Vec3 muzzle, ServerPlayer at) {
        ServerLevel level = this.level();
        Rig rig = Rig.under(at);
        Vec3 aim = rig != null ? rig.middle() : at.getBoundingBox().getCenter();
        double fast = rig != null ? rig.velocity.length() : 0;
        boolean hits = level.getRandom().nextDouble() < Math.clamp(0.85 - aim.distanceTo(muzzle) / TURRETS_REACH * 0.35 - fast * 0.18, 0.15, 0.85);
        Vec3 to = hits ? aim : aim.add(level.getRandom().nextGaussian() * 4, level.getRandom().nextGaussian() * 4, level.getRandom().nextGaussian() * 4);
        DustParticleOptions dust = new DustParticleOptions(Arms.GREEN, 1.4F);
        Vec3 way = to.subtract(muzzle);
        for (double d = 1; d < way.length(); d += 3.5) {
            Vec3 x = muzzle.add(way.normalize().scale(d));
            level.sendParticles(dust, true, false, x.x, x.y, x.z, 1, 0, 0, 0, 0);
        }
        level.playSound(null, muzzle.x, muzzle.y, muzzle.z, SoundEvents.FIREWORK_ROCKET_LARGE_BLAST, SoundSource.HOSTILE, 4.0F, 1.5F);
        this.energy = Math.max(0, this.energy - 0.05F);
        if (hits && rig != null) {
            rig.hurt(6, null);
        } else if (hits) {
            Arms.hurt(level, this.hull, at, 6);
        }
    }

    // ------------------------------------------------------------------ inside

    @Override
    void tickInside(List<ServerPlayer> aboard) {
        super.tickInside(aboard);
        List<ServerPlayer> intruders = aboard.stream().filter(this::intruder).toList();
        List<Mob> guards = Guard.of(this);
        if (intruders.isEmpty()) {
            if (this.age % 200 == 0) {
                guards.forEach(Entity::discard);
            }
            if (this.age % 1200 == 0) {
                this.droids = Math.min(8, this.droids + 1);
            }
        } else {
            if (this.age % 100 == 0 && guards.size() < Math.min(4, 1 + intruders.size() * 2) && this.droids > 0 && this.stage >= 4) {
                // as far from them as there is a place
                BlockPos spot = this.plan().spots("guard").stream().max(Comparator.comparingDouble(s -> intruders.stream().mapToDouble(p -> p.position().distanceTo(this.at(s))).min().orElse(0))).orElseThrow();
                if (this.level().isPositionEntityTicking(this.block(spot))) {
                    this.droids--;
                    Guard.appear(this, spot, "Security droid", 24);
                }
            }
            if (this.age % 5 == 0) {
                Guard.command(this, intruders, 3);
            }
        }
        this.hologram(aboard);
        if (this.age % 10 == 0 && this.stage >= 3) {
            Vec3 at = this.at(13, 7, 39);
            this.level().sendParticles(this.meltdown > 0 ? ParticleTypes.LAVA : ParticleTypes.ELECTRIC_SPARK, at.x, at.y, at.z, this.burning > 0 || this.meltdown > 0 ? 8 : 1, 1, 2, 1, 0.05);
        }
    }

    @Override
    void emptied() {
        super.emptied();
        if (!this.holo.isEmpty()) {
            this.holo.forEach(Entity::discard);
            this.holo.clear();
        }
        Guard.of(this).forEach(Entity::discard);
    }

    @Override
    boolean tickInside(Rig rig) {
        if (this.in(rig.position()).z > 26.5) { // not through the corridor
            rig.velocity = Vec3.ZERO;
            Vec3 at = rig.position();
            rig.moveTo(new Vec3(at.x, at.y, this.at(0, 0, 26).z));
        }
        return super.tickInside(rig);
    }

    /** The solar system over the table on the bridge, with this ship in it: moved twice a second while someone is there. */
    private void hologram(List<ServerPlayer> aboard) {
        BlockPos spot = this.plan().spot("holo");
        Vec3 middle = this.at(spot).add(0, 0.5, 0);
        boolean watched = this.stage >= 4 && aboard.stream().anyMatch(p -> p.position().distanceTo(middle) < 24);
        if (!watched || !this.level().isPositionEntityTicking(this.block(spot))) {
            if (!this.holo.isEmpty()) {
                this.holo.forEach(Entity::discard);
                this.holo.clear();
            }
            return;
        }
        if (this.age % 10 != 0) {
            return;
        }
        SolarSystem space = this.galaxy.space;
        List<Planet> planets = this.galaxy.planets().stream().filter(p -> !p.destroyed).sorted(Comparator.comparingDouble(p -> space.at(p).distanceTo(this.pos))).limit(24).sorted(Comparator.comparingInt(p -> p.id)).toList();
        double far = Math.max(this.pos.distanceTo(Orbit.SUN), planets.stream().mapToDouble(p -> space.at(p).distanceTo(Orbit.SUN)).max().orElse(300));
        double scale = 5.2 / far;
        List<Integer> ids = planets.stream().map(p -> p.id).toList();
        if (this.holo.isEmpty() || !ids.equals(this.holoPlanets) || this.holo.stream().anyMatch(Entity::isRemoved)) {
            this.holo.forEach(Entity::discard);
            this.holo.clear();
            this.holoPlanets = ids;
            this.holo.add(this.dot("shroomlight", 0.7F, middle));
            this.holo.add(this.dot("redstone_block", 0.22F, middle));
            for (Planet p : planets) {
                this.holo.add(this.dot(p.type.ground, 0.32F, middle));
            }
            this.holo.add(text(this.level(), middle, "", CrackerRooms.WHITE, 0.9F));
        }
        this.holo.get(1).setPos(middle.add(this.flat(this.pos, scale)));
        for (int i = 0; i < planets.size(); i++) {
            this.holo.get(2 + i).setPos(middle.add(this.flat(space.at(planets.get(i)), scale)));
        }
        Planet near = space.near(this.pos, 300);
        Display.TextDisplay text = (Display.TextDisplay) this.holo.getLast();
        text.setPos(middle.add(0, 1.6, 0));
        text.setText(Component.literal((near == null ? "Open space" : near.name + ", " + Math.round(this.gap(near)) + " blocks away") + (this.course >= 0 ? "\nAutopilot on" : "") + (this.target >= 0 ? "\nWEAPON " + (this.aimed ? "FIRING" : this.charge * 100 / CHARGE + "%") : "")).withColor(this.target >= 0 ? CrackerRooms.RED : CrackerRooms.BLUE));
    }

    private Vec3 flat(Vec3 at, double scale) {
        return new Vec3((at.x - Orbit.SUN.x) * scale, (at.y - Orbit.SUN.y) * scale, (at.z - Orbit.SUN.z) * scale);
    }

    private Display dot(String block, float size, Vec3 at) {
        Display d = Models.display(this.level(), Models.box(block, 0, 0, 0, size, size, size), 0, 1.0F);
        d.snapTo(at.x, at.y, at.z, 0, 0);
        d.setPosRotInterpolationDuration(10);
        d.setBrightnessOverride(net.minecraft.util.Brightness.FULL_BRIGHT);
        Rig.addTemp(this.level(), d);
        return d;
    }

    // ------------------------------------------------------------------ the shuttle

    /** Why the shuttle can't fetch this player from where they are, or null: only from a planet the ship is next to. */
    String cantFetch(ServerPlayer p) {
        Planet here = this.galaxy.on(p);
        return this.stage < 1 ? "It has no hangar yet" : !this.friend(p.getUUID()) ? "Only for its crew and friends" : here == null ? "The shuttle fetches you from a planet"
            : this.gap(here) > 160 ? "It's too far away from " + here.name + ": bring it within 160 blocks" : p.isPassenger() ? "Get out of what you sit in first" : null;
    }

    void fetch(ServerPlayer p) {
        this.shuttles.put(p.getUUID(), new Shuttle(p.position(), 100, p.hurtTime));
        Galaxy.title(p, "Shuttle on its way", "Don't move for 5 seconds", ChatFormatting.AQUA);
    }

    private void shuttles() {
        for (Map.Entry<UUID, Shuttle> e : List.copyOf(this.shuttles.entrySet())) {
            Shuttle s = e.getValue();
            ServerPlayer p = this.galaxy.online(e.getKey());
            String no = p == null || !p.isAlive() ? "gone" : Freeze.is(p) ? "you're frozen" : p.position().distanceToSqr(s.from) > 0.25 ? "you moved" : p.hurtTime > s.hurt ? "you were hit" : this.cantFetch(p);
            if (no != null || !this.ready()) {
                this.shuttles.remove(e.getKey());
                if (p != null && no != null) {
                    p.sendOverlayMessage(Component.literal("The shuttle went back without you: " + no).withStyle(ChatFormatting.RED));
                }
                continue;
            }
            if (s.left > 0) {
                this.shuttles.put(e.getKey(), new Shuttle(s.from, s.left - 1, p.hurtTime));
                if (s.left % 5 == 0) {
                    p.level().sendParticles(ParticleTypes.CLOUD, p.getX(), p.getY() + 0.2, p.getZ(), 12, 0.6, 0.1, 0.6, 0.05);
                }
                continue;
            }
            this.shuttles.remove(e.getKey());
            this.enter(p, this.plan().spot("arrive"));
            Galaxy.title(p, this.title(), "Follow the blue line to the bridge", ChatFormatting.AQUA);
        }
    }

    // ------------------------------------------------------------------ every tick

    @Override
    void tick() {
        if (this.stage >= 2 || this.galaxy.space.near(this.pos, 100) != null) {
            this.fly();
        }
        this.power();
        this.repair();
        super.tick();
        if (!this.shuttles.isEmpty()) {
            this.shuttles();
        }
        if (this.finished()) {
            this.weapon();
        }
        this.defend();
        this.melt();
        if (!this.gone) {
            this.showBar();
            if (this.age % 100 == 0) {
                this.galaxy.changed();
            }
        }
    }

    /** Everyone out in space this close to it, and everyone aboard. */
    List<ServerPlayer> near(double within) {
        return this.level().players().stream().filter(p -> this.holds(p) || p.position().distanceTo(this.pos) < within).toList();
    }

    private void everywhere(SoundEvent sound, float pitch) {
        this.galaxy.players().forEach(p -> p.level().playSound(null, p.getX(), p.getY(), p.getZ(), sound, SoundSource.HOSTILE, 40.0F, pitch));
    }

    private static String clock(int ticks) {
        int s = Math.max(0, ticks) / 20;
        return s / 60 + ":" + (s % 60 < 10 ? "0" : "") + s % 60;
    }

    private void showBar() {
        if (this.age % 10 != 1) {
            return;
        }
        boolean fight = this.calm < 400;
        boolean charging = this.target >= 0 && !this.aimed;
        List<ServerPlayer> see = !this.finished() ? List.of() : charging && this.charge < CHARGE - 1 ? this.galaxy.players()
            : this.near(fight || this.meltdown > 0 || charging || this.aimed ? 200 : 0); // (charged, it can wait for someone for ever)
        if (see.isEmpty()) {
            this.hideBar();
            return;
        }
        if (this.bar == null) {
            this.bar = new ServerBossEvent(UUID.randomUUID(), Component.empty(), BossEvent.BossBarColor.WHITE, BossEvent.BossBarOverlay.PROGRESS);
        }
        Planet planet = this.galaxy.planet(this.target);
        Invasion attack = this.aimed ? this.attack() : null;
        String text;
        float full;
        BossEvent.BossBarColor color;
        if (this.meltdown > 0) {
            text = this.title() + ": MELTDOWN in " + clock(this.meltdown);
            full = this.meltdown / (float) MELTDOWN;
            color = BossEvent.BossBarColor.RED;
        } else if (charging && planet != null) {
            text = this.title() + " charges next to " + planet.name + ": aims in " + clock(CHARGE - this.charge) + (this.energy < SHOT / CHARGE ? " (no power)" : "");
            full = this.charge / (float) CHARGE;
            color = BossEvent.BossBarColor.YELLOW;
        } else if (attack != null && !fight) {
            text = this.title() + " fires at " + attack.planet.name + " in " + clock(Invasion.CRACK - attack.progress);
            full = attack.progress / (float) Invasion.CRACK;
            color = BossEvent.BossBarColor.RED;
        } else if (this.shield > 0) {
            text = this.title() + ": shield";
            full = this.shield / MOST_SHIELD;
            color = BossEvent.BossBarColor.BLUE;
        } else {
            text = this.title() + ": no shield, hull";
            full = this.hullHealth / MOST_HULL;
            color = BossEvent.BossBarColor.GREEN;
        }
        this.bar.setName(Component.literal(text).withStyle(color == BossEvent.BossBarColor.RED ? ChatFormatting.RED : ChatFormatting.WHITE));
        this.bar.setProgress(Math.clamp(full, 0.0F, 1.0F));
        this.bar.setColor(color);
        for (ServerPlayer p : List.copyOf(this.bar.getPlayers())) {
            if (!see.contains(p)) {
                this.bar.removePlayer(p);
            }
        }
        see.forEach(this.bar::addPlayer);
    }

    private void hideBar() {
        if (this.bar != null) {
            this.bar.removeAllPlayers();
            this.bar = null;
        }
    }

    @Override
    void hide() {
        super.hide();
        this.hideBar();
        this.glow(0);
        if (this.beam != null) {
            Arms.removeProp(this.beam);
            this.beam = null;
        }
    }
}
