package dev.stone.solsmod.galaxy;

import dev.stone.solsmod.sub.SubServers;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.Container;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.Interaction;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * A vehicle or machine: one saved entity (the root, which the driver sits on) that carries its owner, health and fuel,
 * with its look (block displays riding on it), a hit box and extra seats that are made anew whenever it's loaded.
 */
final class Rig {
    static final String TAG = "solsmod_galaxy_rig";
    /** On everything that's only there for the looks: whatever still has it when it's loaded from disk is thrown away. */
    static final String TEMP = "solsmod_galaxy_temp";
    private static final Map<UUID, Rig> RIGS = new HashMap<>();
    private static final Map<UUID, Rig> BY_PART = new HashMap<>();
    private static final Set<UUID> LIVE_TEMP = new HashSet<>();
    /** The displays glide over this many ticks to where the server puts them. */
    private static final int GLIDE = 3;

    final Display.ItemDisplay root;
    final RigType type;
    UUID owner;
    float health;
    float fuel = 100.0F;
    /** Stays the same when it's packed up, stored with its pilot or loaded again: there can only ever be one with it. */
    private String ship = UUID.randomUUID().toString();
    Vec3 velocity = Vec3.ZERO;
    /** The planet it's on, or -1: that's how it knows later that its planet was blown up while it wasn't loaded. */
    private int on = -1;
    /** What its own kind of machine keeps (what's in it, how hot it is). Saved, and packed up with it. */
    final CompoundTag more = new CompoundTag();
    /** The nuclear missile this is, on its way down, or null. The missile saves it and makes it again itself. */
    Missile missile;
    /** An invasion's own beacon or cracker, which the invasion saves and makes again itself. */
    Invasion invasion;
    private final List<Display> parts = new ArrayList<>();
    private final List<Boolean> heads = new ArrayList<>();
    private final List<Display.ItemDisplay> seats = new ArrayList<>();
    private Interaction box;
    private int reload;
    private int age;
    private float aim;
    private boolean onGround;
    private boolean stateChanged;
    List<BlockPos> ores;
    long nextScan;

    private Rig(Display.ItemDisplay root, RigType type) {
        this.root = root;
        this.type = type;
        this.health = type.health;
    }

    // ------------------------------------------------------------------ finding them

    static List<Rig> all() {
        return List.copyOf(RIGS.values());
    }

    /** The rig this entity belongs to (its root, hit box or seat), or null. */
    static Rig of(Entity e) {
        return e == null ? null : RIGS.getOrDefault(e.getUUID(), BY_PART.get(e.getUUID()));
    }

    /** What this player sits in, or null. */
    static Rig under(Entity e) {
        return e.getVehicle() == null ? null : of(e.getVehicle());
    }

    ServerPlayer pilot() {
        for (Entity e : this.root.getPassengers()) {
            if (e instanceof ServerPlayer p) {
                return p;
            }
        }
        return null;
    }

    List<ServerPlayer> players() {
        List<ServerPlayer> out = new ArrayList<>();
        if (this.pilot() != null) {
            out.add(this.pilot());
        }
        for (Entity seat : this.seats) {
            seat.getPassengers().forEach(e -> {
                if (e instanceof ServerPlayer p) {
                    out.add(p);
                }
            });
        }
        return out;
    }

    /** The middle of its ground side. */
    Vec3 position() {
        return this.root.position().subtract(0, this.type.lift, 0);
    }

    Vec3 middle() {
        return this.position().add(0, this.type.height / 2, 0);
    }

    AABB bounds(Vec3 ground) {
        return new AABB(ground.x - this.type.half, ground.y, ground.z - this.type.half, ground.x + this.type.half, ground.y + this.type.height, ground.z + this.type.half);
    }

    ServerLevel level() {
        return (ServerLevel) this.root.level();
    }

    // ------------------------------------------------------------------ making and loading them

    /** Puts a new one with its ground side at `at`. `state` is a packed-up one's health and fuel, or null. */
    static Rig place(ServerLevel level, RigType type, Vec3 at, float yaw, UUID owner, CompoundTag state) {
        Display.ItemDisplay root = EntityTypes.ITEM_DISPLAY.create(level, EntitySpawnReason.COMMAND);
        root.addTag(TAG);
        root.snapTo(at.x, at.y + type.lift, at.z, yaw, 0.0F);
        root.setPosRotInterpolationDuration(GLIDE);
        Rig rig = new Rig(root, type);
        rig.owner = owner;
        rig.aim = yaw;
        if (state != null) {
            rig.health = Math.clamp(state.getFloatOr("hp", type.health), 1.0F, type.health);
            rig.fuel = Math.clamp(state.getFloatOr("fuel", 100.0F), 0.0F, 100.0F);
            rig.ship = state.getStringOr("ship", rig.ship);
            state.getCompound("more").ifPresent(rig.more::merge);
        }
        if (type == RigType.CITADEL) {
            rig.fuel = 0; // how far it's up, in percent
        }
        rig.store();
        RIGS.put(root.getUUID(), rig);
        level.addFreshEntity(root);
        rig.guard(true);
        rig.build();
        return rig;
    }

    static void loaded(Entity e, ServerLevel level) {
        if (e.entityTags().contains(TEMP) && !LIVE_TEMP.contains(e.getUUID())) {
            level.getServer().schedule(new net.minecraft.server.TickTask(0, e::discard)); // left over from before a restart
            return;
        }
        if (e instanceof Display.ItemDisplay root && e.entityTags().contains(TAG) && !RIGS.containsKey(e.getUUID())) {
            level.getServer().schedule(new net.minecraft.server.TickTask(0, () -> adopt(root)));
        }
    }

    private static void adopt(Display.ItemDisplay root) {
        if (root.isRemoved() || RIGS.containsKey(root.getUUID())) {
            return;
        }
        CustomData data = root.get(DataComponents.CUSTOM_DATA);
        CompoundTag t = data == null ? new CompoundTag() : data.copyTag();
        Gear gear = null;
        for (Gear g : Gear.values()) {
            gear = g.id().equals(t.getStringOr("type", "")) ? g : gear;
        }
        RigType type = RigType.of(gear);
        if (type == null) {
            root.discard();
            return;
        }
        Rig rig = new Rig(root, type);
        rig.owner = Galaxy.uuid(t.getStringOr("owner", ""));
        rig.health = Math.clamp(t.getFloatOr("hp", type.health), 1.0F, type.health);
        rig.fuel = Math.clamp(t.getFloatOr("fuel", 100.0F), 0.0F, 100.0F);
        rig.aim = root.getYRot();
        rig.ship = t.getStringOr("ship", rig.ship);
        t.getCompound("more").ifPresent(rig.more::merge);
        Galaxy g = Galaxy.of(root.level());
        rig.on = t.getIntOr("on", -1);
        Planet on = g == null ? null : g.planet(rig.on);
        if (g != null && (on != null && on.destroyed || g.shipStored(rig.ship) || g.nuclear.spent(rig.ship) || RIGS.values().stream().anyMatch(r -> r.ship.equals(rig.ship)))) {
            // its planet was blown up while it wasn't loaded, or it's an old copy from before a crash
            List.copyOf(root.getPassengers()).forEach(e -> {
                if (!(e instanceof ServerPlayer)) {
                    e.discard();
                }
            });
            root.discard();
            return;
        }
        RIGS.put(root.getUUID(), rig);
        rig.guard(true);
        rig.build();
        rig.outOfTheRock();
    }

    /** A Shield Generator that's there protects its planet, also while nobody is near enough for it to be loaded. The same for a Citadel that's finished. */
    private void guard(boolean on) {
        boolean citadel = this.type == RigType.CITADEL;
        Galaxy g = this.type == RigType.GENERATOR || citadel && (!on || this.fuel >= 100) ? Galaxy.of(this.root.level()) : null;
        Planet planet = g == null ? null : g.planetAt(this.position());
        BlockPos here = this.root.blockPosition();
        if (planet != null && on != here.equals(citadel ? planet.citadel : planet.generator)) {
            if (citadel) {
                planet.citadel = on ? here : null;
                planet.citadelMissing = 0;
            } else {
                planet.generator = on ? here : null;
                planet.generatorMissing = 0;
            }
            g.changed();
        }
    }

    /** How many of its parts are there: a Citadel is put up one after another. */
    private int shown() {
        return this.type == RigType.CITADEL ? (int) Math.ceil(this.type.model.size() * this.fuel / 100) : this.type.model.size();
    }

    private void show(Models.Part p) {
        Display.BlockDisplay d = Models.display(this.level(), p, this.type.lift, 4.0F);
        d.snapTo(this.root.getX(), this.root.getY(), this.root.getZ(), this.root.getYRot(), this.root.getXRot());
        d.setPosRotInterpolationDuration(GLIDE);
        addTemp(this.level(), d);
        d.startRiding(this.root, true, false);
        this.parts.add(d);
        this.heads.add(p.head());
    }

    /** A Citadel goes up in a minute, while someone's near enough for it to be loaded. How far it is stays saved. */
    private void rise() {
        if (this.fuel >= 100) {
            if (this.age % 100 == 0) {
                this.guard(true);
            }
            return;
        }
        if (this.age % 10 != 0) {
            return;
        }
        this.fuel = Math.min(100, this.fuel + 100 / 120F);
        this.stateChanged = true;
        Vec3 at = this.position();
        while (this.parts.size() < this.shown()) {
            Models.Part p = this.type.model.get(this.parts.size());
            this.show(p);
            this.level().sendParticles(ParticleTypes.CLOUD, at.x + p.x(), at.y + p.y(), at.z + p.z(), 4, 0.4, 0.2, 0.4, 0.01);
            this.level().playSound(null, at.x, at.y, at.z, SoundEvents.ANVIL_LAND, SoundSource.BLOCKS, 0.3F, 0.8F + this.fuel / 150);
        }
        if (this.fuel >= 100) {
            this.guard(true);
            this.store();
            Galaxy g = Galaxy.of(this.root.level());
            ServerPlayer owner = g == null ? null : g.online(this.owner());
            if (owner != null) {
                Galaxy.title(owner, "Citadel finished", "The aliens you rule stay calm now", ChatFormatting.GOLD);
            }
            this.level().playSound(null, at.x, at.y, at.z, SoundEvents.BEACON_ACTIVATE, SoundSource.BLOCKS, 3.0F, 0.7F);
        }
    }

    static void unloaded(Entity e) {
        LIVE_TEMP.remove(e.getUUID());
        BY_PART.remove(e.getUUID());
        Rig rig = RIGS.remove(e.getUUID());
        if (rig != null) {
            rig.store();
            // not right now: the game is going through this chunk's entities, and taking some out would crash it
            rig.level().getServer().schedule(new net.minecraft.server.TickTask(0, rig::clearLooks));
        }
    }

    static void clearAll() {
        RIGS.clear();
        BY_PART.clear();
        LIVE_TEMP.clear();
    }

    /** Marks an entity as only there for the looks, and puts it in the world. */
    static void addTemp(ServerLevel level, Entity e) {
        e.addTag(TEMP);
        LIVE_TEMP.add(e.getUUID());
        level.addFreshEntity(e);
    }

    /** This one is marked as temporary, but it's ours: don't throw it away. */
    static void keep(Entity e) {
        LIVE_TEMP.add(e.getUUID());
    }

    private void build() {
        this.clearLooks();
        ServerLevel level = this.level();
        for (Entity e : List.copyOf(this.root.getPassengers())) {
            if (!(e instanceof ServerPlayer)) {
                e.discard();
            }
        }
        this.type.model.subList(0, this.shown()).forEach(this::show);
        this.box = EntityTypes.INTERACTION.create(level, EntitySpawnReason.COMMAND);
        this.box.setWidth((float) (this.type.half * 2));
        this.box.setHeight((float) this.type.height);
        this.box.setResponse(true);
        Vec3 at = this.position();
        this.box.snapTo(at.x, at.y, at.z, 0, 0);
        BY_PART.put(this.box.getUUID(), this);
        addTemp(level, this.box);
        for (int i = 0; i < this.type.seats.length; i++) {
            Display.ItemDisplay seat = EntityTypes.ITEM_DISPLAY.create(level, EntitySpawnReason.COMMAND);
            seat.setPosRotInterpolationDuration(GLIDE);
            seat.snapTo(this.seatAt(i));
            BY_PART.put(seat.getUUID(), this);
            addTemp(level, seat);
            this.seats.add(seat);
        }
    }

    private void clearLooks() {
        this.parts.forEach(Entity::discard);
        this.parts.clear();
        this.heads.clear();
        this.seats.forEach(s -> {
            s.ejectPassengers();
            s.discard();
        });
        this.seats.clear();
        if (this.box != null) {
            this.box.discard();
            this.box = null;
        }
    }

    private Vec3 seatAt(int i) {
        double[] s = this.type.seats[i];
        double yaw = Math.toRadians(this.root.getYRot());
        return this.root.position().add(-Math.sin(yaw) * s[2] - Math.cos(yaw) * s[0], s[1], Math.cos(yaw) * s[2] - Math.sin(yaw) * s[0]);
    }

    /** Its health and fuel, to pack it up with. */
    CompoundTag state() {
        CompoundTag t = new CompoundTag();
        t.putFloat("hp", this.health);
        t.putFloat("fuel", this.fuel);
        t.putString("ship", this.ship);
        if (!this.more.isEmpty()) {
            t.put("more", this.more.copy());
        }
        return t;
    }

    /** Something about it is different: it's saved within a second, not only every ten. */
    void changed() {
        this.stateChanged = true;
    }

    int age() {
        return this.age;
    }

    /** What stays the same about it when it's packed up and placed again. */
    String ship() {
        return this.ship;
    }

    private void store() {
        CompoundTag t = this.state();
        t.putString("type", this.type.id());
        Galaxy g = Galaxy.of(this.root.level());
        if (g != null) { // it's closed already when a stopping server saves the last chunks: then what it knew is still right
            Planet there = g.planetAt(this.position());
            this.on = there == null ? -1 : there.id;
        }
        t.putInt("on", this.on);
        if (this.owner != null) {
            t.putString("owner", this.owner.toString());
        }
        this.root.setComponent(DataComponents.CUSTOM_DATA, CustomData.of(t));
        this.stateChanged = false;
    }

    static void storeAll() {
        RIGS.values().forEach(Rig::store);
    }

    void remove() {
        this.guard(false);
        this.clearLooks();
        RIGS.remove(this.root.getUUID());
        this.root.ejectPassengers();
        this.root.discard();
    }

    void moveTo(Vec3 ground) {
        this.root.setPos(ground.x, ground.y + this.type.lift, ground.z);
        this.follow();
    }

    /** The planet grew where it floats: up onto the new ground. */
    void outOfTheRock() {
        BlockPos middle = BlockPos.containing(this.middle());
        if (this.level().getBlockState(middle).isSuffocating(this.level(), middle)) {
            this.velocity = Vec3.ZERO;
            this.moveTo(Galaxy.onTop(this.level(), this.position()));
        }
    }

    private void follow() {
        Vec3 at = this.position();
        if (this.box != null) {
            this.box.setPos(at.x, at.y, at.z);
        }
        for (int i = 0; i < this.seats.size(); i++) {
            this.seats.get(i).setPos(this.seatAt(i));
        }
        for (int i = 0; i < this.parts.size(); i++) {
            Display d = this.parts.get(i);
            d.setYRot(this.heads.get(i) ? this.aim : this.root.getYRot());
            d.setXRot(this.root.getXRot());
        }
    }

    // ------------------------------------------------------------------ damage

    /** Does it take damage from this attacker? An invasion's things don't from the one who's invading. */
    void hurt(float amount, Entity by) {
        if (amount <= 0 || this.root.isRemoved()) {
            return;
        }
        if (by != null && (this.invasion != null && by.getUUID().equals(this.invasion.attacker) || this.missile != null && by.getUUID().equals(this.missile.attacker))) {
            return;
        }
        if (this.unbreakable(by)) {
            return;
        }
        if (by instanceof ServerPlayer p && this.invasion == null && this.missile == null && !p.getUUID().equals(this.owner())) {
            if (!SubServers.pvpAllowed(p, this.root.level(), BlockPos.containing(this.position()))) {
                return;
            }
            Galaxy g = Galaxy.of(this.root.level());
            if (g != null) {
                g.attacked(p, this.position());
            }
        }
        this.health -= amount;
        this.stateChanged = true;
        Vec3 m = this.middle();
        this.level().playSound(null, m.x, m.y, m.z, SoundEvents.IRON_GOLEM_HURT, SoundSource.NEUTRAL, 1.0F, 1.2F);
        this.level().sendParticles(ParticleTypes.ELECTRIC_SPARK, m.x, m.y, m.z, 8, this.type.half * 0.5, this.type.height * 0.3, this.type.half * 0.5, 0.1);
        if (this.invasion != null) {
            this.invasion.attackedBy(by);
        }
        if (by instanceof ServerPlayer p) {
            p.sendOverlayMessage(Component.literal(this.type.gear.title + ": " + Math.max(0, Math.round(this.health)) + "/" + Math.round(this.type.health)).withStyle(ChatFormatting.RED));
        }
        if (this.health <= 0) {
            this.blowUp();
        }
    }

    /** Is it the Shield Generator of someone whose shield is always on? Whatever destroys a rig without {@link #hurt} asks this first: only whoever may build there can still break it. */
    boolean unbreakable(Entity by) {
        if (this.type != RigType.GENERATOR) {
            return false;
        }
        Galaxy g = Galaxy.of(this.root.level());
        Planet planet = g == null ? null : g.planetAt(this.position());
        Civ owner = planet == null || planet.owner == null ? null : g.civ(planet.owner);
        if (owner == null || !g.forever(owner) || by instanceof ServerPlayer friend && g.welcome(planet, friend)) {
            return false;
        }
        if (by instanceof ServerPlayer p) {
            p.sendOverlayMessage(Component.literal(owner.name() + "'s Shield Generators can't be shot down").withStyle(ChatFormatting.RED));
        }
        return true;
    }

    void blowUp() {
        Vec3 m = this.middle();
        ServerLevel level = this.level();
        Invasion of = this.invasion;
        if (this.type == RigType.REACTOR && Reactor.destroyed(this)) {
            return;
        }
        this.remove();
        level.explode(null, m.x, m.y, m.z, 2.0F, Level.ExplosionInteraction.NONE);
        level.sendParticles(ParticleTypes.EXPLOSION_EMITTER, true, true, m.x, m.y, m.z, 2, 1, 1, 1, 0);
        if (of != null) {
            of.beaconDestroyed();
        }
        if (this.missile != null) {
            this.missile.shotDown();
        }
    }

    // ------------------------------------------------------------------ using them

    /** Right-click with whatever is in the hand. */
    InteractionResult use(ServerPlayer p, InteractionHand hand) {
        if (hand != InteractionHand.MAIN_HAND) {
            return InteractionResult.FAIL;
        }
        if (this.invasion != null || this.missile != null) {
            return InteractionResult.FAIL;
        }
        ItemStack held = p.getItemInHand(hand);
        boolean mine = p.isCreative() || p.getUUID().equals(this.owner());
        if (p.isShiftKeyDown()) {
            this.pack(p, mine);
            return InteractionResult.SUCCESS;
        }
        if (held.is(Items.IRON_INGOT) && Gear.of(held) == null && this.health < this.type.health) {
            held.consume(1, p);
            this.health = Math.min(this.type.health, this.health + 20);
            this.stateChanged = true;
            p.level().playSound(null, p.blockPosition(), SoundEvents.IRON_GOLEM_REPAIR, SoundSource.PLAYERS, 1.0F, 1.0F);
            p.sendOverlayMessage(Component.literal(this.type.gear.title + ": " + Math.round(this.health) + "/" + Math.round(this.type.health)).withStyle(ChatFormatting.GREEN));
            return InteractionResult.SUCCESS;
        }
        if (this.type == RigType.REFINERY) {
            this.refine(p, held);
            return InteractionResult.SUCCESS;
        }
        if (Machines.is(this.type)) {
            Machines.use(this, p, held);
            return InteractionResult.SUCCESS;
        }
        if (this.type == RigType.REACTOR) {
            Reactor.use(this, p, held);
            return InteractionResult.SUCCESS;
        }
        if (this.type == RigType.MISSILE && mine) {
            MissileMenu.open(p, this);
            return InteractionResult.SUCCESS;
        }
        if (!this.type.vehicle()) {
            p.sendOverlayMessage(Component.literal(this.type.gear.title + ": " + Math.round(this.health) + "/" + Math.round(this.type.health)
                + (this.type == RigType.CITADEL && this.fuel < 100 ? ", " + (int) this.fuel + "% up" : "") + (mine ? ". Sneak and right-click to pick it up" : "")).withStyle(ChatFormatting.GRAY));
            return InteractionResult.SUCCESS;
        }
        if (this.refuel(p, held)) {
            return InteractionResult.SUCCESS;
        }
        this.board(p);
        return InteractionResult.SUCCESS;
    }

    /** Machines belong to whoever has the planet now, vehicles to whoever flew them last. */
    UUID owner() {
        if (this.type.vehicle()) {
            return this.owner;
        }
        Galaxy g = Galaxy.of(this.root.level());
        Planet p = g == null ? null : g.planetAt(this.position());
        return p != null && p.owner != null ? p.owner : this.owner;
    }

    private void pack(ServerPlayer p, boolean mine) {
        if (!mine) {
            Galaxy.say(p, this.type.vehicle() ? "Only its owner can pack it up. Get in and fly it, then it's yours." : "Only the planet's owner can pick this up", ChatFormatting.RED);
        } else if (!this.players().isEmpty()) {
            Galaxy.say(p, "Someone's still in it", ChatFormatting.RED);
        } else if (this.type == RigType.REACTOR && Reactor.heat(this) > 0) {
            Galaxy.say(p, "It's too hot to pick up. Give it a water bucket, or right-click it to stop it, and wait until it has cooled down", ChatFormatting.RED);
        } else {
            CompoundTag state = this.state();
            this.remove();
            Gear.give(p, this.type.gear.stack(state));
            p.level().playSound(null, p.blockPosition(), SoundEvents.ITEM_PICKUP, SoundSource.PLAYERS, 1.0F, 0.8F);
        }
    }

    private static final Map<Item, Float> FUELS = Map.of(Items.COAL, 5.0F, Items.CHARCOAL, 5.0F, Items.COAL_BLOCK, 45.0F, Items.LAVA_BUCKET, 60.0F, Items.BLAZE_ROD, 10.0F);

    private boolean refuel(ServerPlayer p, ItemStack held) {
        Float worth = FUELS.get(held.getItem());
        if (worth == null || this.fuel > 99.0F) {
            return false;
        }
        int use = Math.min(held.getCount(), (int) Math.ceil((100.0F - this.fuel) / worth));
        boolean lava = held.is(Items.LAVA_BUCKET);
        held.consume(use, p);
        if (lava && !p.isCreative()) {
            Gear.give(p, new ItemStack(Items.BUCKET));
        }
        this.fuel = Math.min(100.0F, this.fuel + worth * use);
        this.stateChanged = true;
        p.level().playSound(null, p.blockPosition(), SoundEvents.BUCKET_FILL_LAVA, SoundSource.PLAYERS, 1.0F, 1.0F);
        p.sendOverlayMessage(Component.literal("Fuel: " + Math.round(this.fuel) + "%").withStyle(ChatFormatting.GREEN));
        return true;
    }

    private void board(ServerPlayer p) {
        if (under(p) == this && this.pilot() != null) {
            return; // already in it (someone in the back can take over when nobody flies it)
        }
        if (this.pilot() == null) {
            p.startRiding(this.root, true, false);
            this.owner = p.getUUID();
            this.stateChanged = true;
            Galaxy.say(p, this.type.flies
                ? "W flies where you look, S brakes, A and D slide, Space " + (this.type == RigType.DROPSHIP ? "drops bombs" : "fires") + ", Sprint boosts. Land and sneak to get out."
                : "W and S drive, look to steer" + (this.type == RigType.TANK ? ", Space fires" : "") + ". Sneak to get out.", ChatFormatting.GRAY);
            return;
        }
        for (Entity seat : this.seats) {
            if (seat.getPassengers().isEmpty()) {
                p.startRiding(seat, true, false);
                return;
            }
        }
        p.sendOverlayMessage(Component.literal("It's full").withStyle(ChatFormatting.RED));
    }

    /** The first passenger moves to the front when nobody flies it any more. */
    void nextPilot() {
        for (Entity seat : this.seats) {
            for (Entity e : List.copyOf(seat.getPassengers())) {
                if (this.pilot() == null && e instanceof ServerPlayer p) {
                    p.startRiding(this.root, true, false);
                    this.owner = p.getUUID();
                    this.stateChanged = true;
                    Galaxy.say(p, "You're flying it now", ChatFormatting.YELLOW);
                }
            }
        }
    }

    /** Sneaking mustn't throw anyone out into space: a flying ship only lets you out close above the ground. */
    static boolean staysAboard(ServerPlayer p) {
        Rig rig = under(p);
        if (rig == null || !rig.type.flies || rig.root.isRemoved() || rig.landed()) {
            return false;
        }
        p.sendOverlayMessage(Component.literal("Land first to get out").withStyle(ChatFormatting.RED));
        return true;
    }

    private boolean landed() {
        AABB below = this.bounds(this.position()).move(0, -2.5, 0);
        return !this.level().noCollision(this.root, below);
    }

    // ------------------------------------------------------------------ every tick

    static void tickAll() {
        for (Rig rig : all()) {
            Galaxy g = Galaxy.of(rig.root.level());
            Planet near = g == null ? null : g.cellPlanet(rig.position().x, rig.position().z);
            if (near != null && near.resetting() && near.around(rig.position()) && rig.players().isEmpty()) {
                continue; // the ground under it is being made again: it stays where it is until that's done
            }
            if (g != null && !rig.root.isRemoved() && rig.level().isPositionEntityTicking(rig.root.blockPosition())) {
                rig.tick();
            }
        }
    }

    private void tick() {
        this.age++;
        if (this.reload > 0) {
            this.reload--;
        }
        if (this.box == null || this.box.isRemoved() || this.parts.stream().anyMatch(Entity::isRemoved) || this.seats.stream().anyMatch(Entity::isRemoved)) {
            this.build();
        }
        this.work();
        if (Reactor.powers(this)) {
            this.age++; // twice as fast
            this.work();
        }
        if (this.stateChanged && this.level().getGameTime() % 20 == 0 || this.level().getGameTime() % 200 == this.root.getId() % 200) {
            this.store();
        }
    }

    private void work() {
        if (this.type.vehicle()) {
            this.drive();
        } else if (this.type == RigType.DRILL || this.type == RigType.QUANTUM_DRILL) {
            this.drill();
        } else if (this.type == RigType.FORGE) {
            this.forge();
        } else if (this.type == RigType.GENERATOR) {
            this.glow();
        } else if (this.type == RigType.CITADEL) {
            this.rise();
        } else if (this.type == RigType.TURRET) {
            this.defend();
        } else if (Machines.is(this.type)) {
            Machines.work(this);
        } else if (this.type == RigType.REACTOR) {
            Reactor.work(this);
        }
    }

    private void drive() {
        ServerPlayer pilot = this.pilot();
        Input in = pilot == null ? Input.EMPTY : pilot.getLastClientInput();
        Vec3 was = this.position();
        float power = this.fuel > 0 || pilot != null && pilot.isCreative() ? 1.0F : 0.25F; // empty: slow, but never stranded
        if (this.type.flies) {
            Vec3 want = Vec3.ZERO;
            if (pilot != null) {
                Vec3 look = pilot.getLookAngle();
                Vec3 right = new Vec3(-look.z, 0, look.x);
                right = right.lengthSqr() < 1.0E-4 ? Vec3.ZERO : right.normalize();
                double speed = this.type.speed * power * (in.sprint() && this.fuel > 0 ? 1.6 : 1.0);
                want = want.add(look.scale((in.forward() ? speed : 0) - (in.backward() ? speed * 0.35 : 0)));
                want = want.add(right.scale((in.right() ? 0.35 : 0) - (in.left() ? 0.35 : 0)));
                this.turn(pilot.getYRot(), pilot.getXRot(), 9.0F);
            } else {
                Galaxy g = Galaxy.of(this.root.level());
                if (g != null && g.planetAt(was) != null && !this.onGround) {
                    want = new Vec3(0, -0.25, 0); // nobody in it: it settles on the planet, and just drifts in space
                }
                this.turn(this.root.getYRot(), 0.0F, 3.0F);
            }
            this.velocity = this.velocity.lerp(want, want.lengthSqr() < this.velocity.lengthSqr() ? 0.14 : 0.08);
        } else {
            double ahead = pilot == null ? 0 : (in.forward() ? 1.0 : 0) - (in.backward() ? 0.5 : 0);
            if (pilot != null && ahead != 0) {
                this.turn(pilot.getYRot(), 0.0F, this.type == RigType.TANK ? 5.0F : 9.0F);
            }
            double speed = this.type.speed * ahead * power;
            double yaw = Math.toRadians(this.root.getYRot());
            double grip = this.onGround ? 0.18 : 0.03;
            this.velocity = new Vec3(Mth.lerp(grip, this.velocity.x, -Math.sin(yaw) * speed), Math.max(-2.0, this.velocity.y - 0.08), Mth.lerp(grip, this.velocity.z, Math.cos(yaw) * speed));
        }
        if (this.velocity.lengthSqr() < 1.0E-6) {
            this.velocity = Vec3.ZERO;
        }
        this.move();
        Vec3 now = this.position();
        double moved = now.distanceTo(was);
        if (pilot != null && moved > 0.05 && !pilot.isCreative() && this.fuel > 0) {
            this.fuel = Math.max(0, this.fuel - (this.type.flies && in.sprint() ? 0.04F : 0.02F)); // a full tank is about 4 minutes, less with boost
            this.stateChanged = true;
        }
        if (pilot != null && in.jump() && this.reload == 0) {
            this.fire(pilot);
        }
        if (this.type.flies && moved > 0.3) {
            Vec3 back = now.add(0, 1, 0).subtract(Vec3.directionFromRotation(this.root.getXRot(), this.root.getYRot()).scale(3));
            this.level().sendParticles(ParticleTypes.SOUL_FIRE_FLAME, back.x, back.y, back.z, 2, 0.25, 0.15, 0.25, 0.01);
        }
        if (now.y < this.level().getMinY() - 40) {
            this.blowUp();
            return;
        }
        if (pilot != null && this.age % 4 == 0) {
            this.dashboard(pilot, moved);
        }
    }

    private void turn(float yaw, float pitch, float most) {
        this.root.setYRot(this.root.getYRot() + Math.clamp(Mth.wrapDegrees(yaw - this.root.getYRot()), -most, most));
        this.root.setXRot(this.root.getXRot() + Math.clamp(Math.clamp(pitch, -60.0F, 60.0F) - this.root.getXRot(), -most, most));
    }

    /** Moves by its velocity, stopping at blocks; what drives also climbs single steps. */
    private void move() {
        Vec3 at = this.position();
        AABB box = this.bounds(at);
        Vec3 want = this.velocity;
        Vec3 can = Entity.collideBoundingBox(this.root, want, box, this.root.level(), List.of());
        boolean blocked = Math.abs(can.x - want.x) > 1.0E-5 || Math.abs(can.z - want.z) > 1.0E-5;
        this.onGround = want.y < 0 && can.y > want.y + 1.0E-5;
        if (blocked && !this.type.flies && this.onGround) {
            Vec3 up = Entity.collideBoundingBox(this.root, new Vec3(0, 1.1, 0), box, this.root.level(), List.of());
            Vec3 over = Entity.collideBoundingBox(this.root, new Vec3(want.x, 0, want.z), box.move(up), this.root.level(), List.of());
            if (over.horizontalDistanceSqr() > can.horizontalDistanceSqr() + 1.0E-5) {
                Vec3 down = Entity.collideBoundingBox(this.root, new Vec3(0, -1.2, 0), box.move(up).move(over), this.root.level(), List.of());
                can = up.add(over).add(down);
                blocked = false;
            }
        }
        this.velocity = new Vec3(blocked && can.x != want.x ? 0 : want.x, can.y != want.y ? 0 : want.y, blocked && can.z != want.z ? 0 : want.z);
        Vec3 to = at.add(can);
        double top = this.level().getMaxY() + 20;
        if (to.y > top) {
            to = new Vec3(to.x, top, to.z);
        }
        if (this.type.flies && to.y < this.level().getMinY()) {
            to = new Vec3(to.x, this.level().getMinY(), to.z);
        }
        this.moveTo(to);
    }

    private void fire(ServerPlayer pilot) {
        Vec3 look = pilot.getLookAngle();
        ServerLevel level = this.level();
        switch (this.type) {
            case FIGHTER -> {
                this.reload = 4;
                double yaw = Math.toRadians(this.root.getYRot());
                double side = (this.age / 4 % 2 == 0 ? 3.0 : -3.0);
                Vec3 muzzle = pilot.getEyePosition().add(-Math.cos(yaw) * side, 0, -Math.sin(yaw) * side);
                Arms.shoot(level, pilot, pilot.getEyePosition(), muzzle, look, 140, 7, Arms.RED);
                level.playSound(null, muzzle.x, muzzle.y, muzzle.z, SoundEvents.FIREWORK_ROCKET_BLAST, SoundSource.PLAYERS, 1.6F, 1.7F);
            }
            case BATTLESHIP -> {
                this.reload = 8;
                double yaw = Math.toRadians(this.root.getYRot());
                for (int side = -1; side <= 1; side += 2) {
                    Vec3 muzzle = pilot.getEyePosition().add(-Math.cos(yaw) * side * 1.7, -0.6, -Math.sin(yaw) * side * 1.7).add(look.scale(3.6));
                    Arms.shoot(level, pilot, pilot.getEyePosition(), muzzle, look, 180, 14, Arms.GREEN);
                }
                level.playSound(null, pilot.getX(), pilot.getY(), pilot.getZ(), SoundEvents.FIREWORK_ROCKET_LARGE_BLAST, SoundSource.PLAYERS, 2.0F, 0.6F);
            }
            case TANK -> {
                this.reload = 45;
                Arms.launch(level, pilot, Arms.Kind.SHELL, this.position().add(0, 1.6, 0).add(look.scale(3.4)), look.scale(2.6));
                level.playSound(null, pilot.getX(), pilot.getY(), pilot.getZ(), SoundEvents.GENERIC_EXPLODE.value(), SoundSource.PLAYERS, 1.2F, 1.5F);
            }
            case DROPSHIP -> {
                this.reload = 25;
                Arms.launch(level, pilot, Arms.Kind.BOMB, this.position().add(0, -1.2, 0), this.velocity.scale(0.6).add(0, -0.3, 0));
                level.playSound(null, pilot.getX(), pilot.getY(), pilot.getZ(), SoundEvents.DISPENSER_LAUNCH, SoundSource.PLAYERS, 1.5F, 0.6F);
            }
            default -> {
            }
        }
    }

    /** Fuel, health and speed for the pilot, and the way to the planet they set course for. */
    private void dashboard(ServerPlayer pilot, double moved) {
        String text = "Fuel " + Math.round(this.fuel) + "%  Hull " + Math.round(this.health) + "  " + Math.round(moved * 20) + " b/s";
        Galaxy g = Galaxy.of(this.root.level());
        Civ c = g == null ? null : g.civ(pilot.getUUID());
        if (this.type.flies && c != null) {
            Planet to = g.planet(c.course);
            if (to == null || to.destroyed) {
                to = g.home(c);
            }
            Planet here = g.planetAt(this.position());
            if (to != null && here == to) {
                text += "  At " + to.name;
            } else if (to != null) {
                text += "  " + arrow(pilot, to.center()) + " " + to.name + " " + Math.round(Math.max(0, to.center().distanceTo(this.position()) - to.radius)) + "m";
            }
        }
        pilot.sendOverlayMessage(Component.literal(text).withStyle(this.fuel < 15 ? ChatFormatting.RED : ChatFormatting.AQUA));
    }

    /** Which way to turn to look at a spot. */
    static String arrow(ServerPlayer p, Vec3 to) {
        double turn = Mth.wrapDegrees(Math.toDegrees(Math.atan2(-(to.x - p.getX()), to.z - p.getZ())) - p.getYRot());
        return List.of("\u2193", "\u2199", "\u2190", "\u2196", "\u2191", "\u2197", "\u2192", "\u2198").get(Math.floorMod((int) Math.round(turn / 45) + 4, 8));
    }

    // ------------------------------------------------------------------ machines

    /** The planet got new land: a drill that found nothing any more looks again right away. */
    void newOre() {
        this.ores = null;
    }

    /** Every 4 seconds (a Quantum Drill: every second): takes the closest ore under it out of the planet. */
    private void drill() {
        boolean quantum = this.type == RigType.QUANTUM_DRILL;
        int reach = quantum ? 16 : 9;
        if (this.age % 20 == 0) {
            Vec3 at = this.position();
            this.level().sendParticles(ParticleTypes.SMOKE, at.x, at.y + 0.3, at.z, 4, 0.2, 0.1, 0.2, 0.02);
        }
        if ((this.age + this.root.getId() * 7) % (quantum ? 20 : 80) != 0) {
            return; // not all of a planet's drills in the same tick
        }
        ServerLevel level = this.level();
        BlockPos base = BlockPos.containing(this.position());
        if (this.ores == null || this.ores.isEmpty() && level.getGameTime() >= this.nextScan) {
            this.nextScan = level.getGameTime() + 12000; // it found everything there is: new ore only comes with new land (newOre)
            this.ores = new ArrayList<>();
            for (BlockPos pos : BlockPos.betweenClosed(base.offset(-reach, -110, -reach), base.offset(reach, 0, reach))) {
                if (pos.getY() >= level.getMinY() && level.isLoaded(pos) && isOre(level.getBlockState(pos))) {
                    this.ores.add(pos.immutable());
                }
            }
            this.ores.sort(java.util.Comparator.comparingDouble(o -> -o.distSqr(base))); // the closest one last
        }
        while (!this.ores.isEmpty()) {
            BlockPos ore = this.ores.remove(this.ores.size() - 1);
            BlockState state = level.getBlockState(ore);
            if (!isOre(state)) {
                continue;
            }
            List<ItemStack> drops = net.minecraft.world.level.block.Block.getDrops(state, level, ore, null, null, new ItemStack(Items.DIAMOND_PICKAXE));
            level.setBlockAndUpdate(ore, ore.getY() < base.getY() - 6 ? Blocks.COBBLESTONE.defaultBlockState() : Blocks.AIR.defaultBlockState());
            drops.forEach(s -> this.output(level, base, s));
            Galaxy g = Galaxy.of(level);
            if (g != null && Machines.uranium(level, state, g.civ(this.owner()))) {
                this.output(level, base, Gear.URANIUM.stack());
            }
            level.playSound(null, base, SoundEvents.GRINDSTONE_USE, SoundSource.BLOCKS, 0.6F, 0.6F);
            return;
        }
    }

    private static final Set<net.minecraft.world.level.block.Block> ORES = new HashSet<>();

    static boolean isOre(BlockState s) {
        if (ORES.isEmpty()) {
            net.minecraft.core.registries.BuiltInRegistries.BLOCK.forEach(b -> {
                if (net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(b).getPath().endsWith("_ore")) {
                    ORES.add(b);
                }
            });
            ORES.add(Blocks.ANCIENT_DEBRIS);
        }
        return ORES.contains(s.getBlock());
    }

    /** Every spot within 2 blocks of the machine, the closest first: its chests are there. */
    List<BlockPos> around() {
        BlockPos base = BlockPos.containing(this.position());
        List<BlockPos> near = new ArrayList<>();
        BlockPos.betweenClosed(base.offset(-2, -1, -2), base.offset(2, 2, 2)).forEach(pos -> near.add(pos.immutable()));
        near.sort(java.util.Comparator.comparingDouble(pos -> pos.distSqr(base)));
        return near;
    }

    /** Into the closest chest (or anything that holds items) within 2 blocks of the machine, else on the ground on top of it. */
    void output(ServerLevel level, BlockPos base, ItemStack s) {
        for (BlockPos pos : this.around()) {
            Container c = s.isEmpty() || !level.getBlockState(pos).hasBlockEntity() ? null : HopperBlockEntity.getContainerAt(level, pos);
            if (c != null) {
                s = HopperBlockEntity.addItem(null, c, s, Direction.UP);
            }
        }
        if (!s.isEmpty()) {
            Vec3 at = this.position();
            level.addFreshEntity(new ItemEntity(level, at.x + 1.1, at.y + 0.5, at.z, s));
        }
    }

    private static final Map<Item, Item> REFINED = Map.of(Items.RAW_IRON, Items.IRON_INGOT, Items.RAW_GOLD, Items.GOLD_INGOT, Items.RAW_COPPER, Items.COPPER_INGOT,
        Items.ANCIENT_DEBRIS, Items.NETHERITE_SCRAP);

    /** Twice the ingots a furnace gives, for 1 coal per 8 ore (rounded up). */
    private void refine(ServerPlayer p, ItemStack held) {
        Item to = REFINED.get(held.getItem());
        if (to == null) {
            p.sendOverlayMessage(Component.literal("Right-click it with raw iron, copper, gold or ancient debris").withStyle(ChatFormatting.YELLOW));
            return;
        }
        Cost coal = new Cost("coal", 1);
        int n = Math.min(held.getCount(), p.isCreative() ? 64 : coal.has(p) * 8);
        if (n == 0) {
            p.sendOverlayMessage(Component.literal("It needs coal in your inventory: 1 per 8 ore").withStyle(ChatFormatting.RED));
            return;
        }
        Cost.pay(p, List.of(new Cost("coal", (n + 7) / 8)));
        held.consume(n, p);
        for (int left = n * 2; left > 0; left -= 64) {
            Gear.give(p, new ItemStack(to, Math.min(64, left)));
        }
        Vec3 at = this.position();
        this.level().playSound(null, at.x, at.y, at.z, SoundEvents.FURNACE_FIRE_CRACKLE, SoundSource.BLOCKS, 1.5F, 0.8F);
        this.level().sendParticles(ParticleTypes.CAMPFIRE_SIGNAL_SMOKE, at.x - 0.6, at.y + 2.4, at.z, 6, 0.05, 0.1, 0.05, 0.02);
    }

    /** What a Matter Forge makes, and how many times in 100. */
    private static final List<Map.Entry<Item, Integer>> FORGED = List.of(Map.entry(Items.RAW_IRON, 34), Map.entry(Items.COAL, 16), Map.entry(Items.RAW_COPPER, 14), Map.entry(Items.REDSTONE, 12),
        Map.entry(Items.RAW_GOLD, 9), Map.entry(Items.QUARTZ, 7), Map.entry(Items.LAPIS_LAZULI, 4), Map.entry(Items.DIAMOND, 3), Map.entry(Items.ANCIENT_DEBRIS, 1));

    private void forge() {
        Vec3 at = this.position();
        if (this.age % 10 == 0) {
            this.level().sendParticles(ParticleTypes.PORTAL, at.x, at.y + 1.3, at.z, 6, 0.3, 0.3, 0.3, 0.4);
        }
        if ((this.age + this.root.getId() * 7) % 100 != 0) {
            return;
        }
        int roll = this.level().getRandom().nextInt(100);
        for (var each : FORGED) {
            roll -= each.getValue();
            if (roll < 0) {
                this.output(this.level(), BlockPos.containing(at), new ItemStack(each.getKey()));
                this.level().playSound(null, at.x, at.y, at.z, SoundEvents.AMETHYST_BLOCK_CHIME, SoundSource.BLOCKS, 0.8F, 0.7F);
                return;
            }
        }
    }

    private void glow() {
        if (this.age % 10 == 0) {
            Vec3 at = this.position();
            this.level().sendParticles(ParticleTypes.END_ROD, true, false, at.x, at.y + 3.2, at.z, 2, 0.1, 1.2, 0.1, 0.02);
        }
        if (this.age % 100 == 0) {
            this.guard(true);
        }
    }

    private static final double TURRET_RANGE = 28;
    /** How far up it reaches a falling missile. */
    private static final double TURRET_SKY = 70;

    /** Shoots the closest enemy it can see. */
    private void defend() {
        if (this.age % 10 != 0) {
            return;
        }
        ServerLevel level = this.level();
        Galaxy g = Galaxy.of(level);
        Vec3 eye = this.position().add(0, 1.45, 0);
        Rig falling = g.nuclear.falling(g.planetAt(this.position()), eye, TURRET_SKY);
        if (falling != null && Arms.clear(level, eye, falling.middle(), this.root)) {
            this.shootAt(g, level, eye, falling.middle(), TURRET_SKY + 4);
            return;
        }
        LivingEntity target = null;
        double best = TURRET_RANGE * TURRET_RANGE;
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, AABB.ofSize(eye, TURRET_RANGE * 2, TURRET_RANGE * 2, TURRET_RANGE * 2))) {
            double d = e.distanceToSqr(eye);
            if (d < best && e.isAlive() && this.enemy(g, e) && Arms.clear(level, eye, e.getEyePosition(), this.root)) {
                best = d;
                target = e;
            }
        }
        if (target == null) {
            return;
        }
        this.shootAt(g, level, eye, target.getBoundingBox().getCenter(), TURRET_RANGE + 4);
    }

    private void shootAt(Galaxy g, ServerLevel level, Vec3 eye, Vec3 at, double range) {
        Vec3 dir = at.subtract(eye).normalize();
        this.aim = (float) Math.toDegrees(Math.atan2(-dir.x, dir.z));
        this.follow();
        ServerPlayer owner = g.online(this.owner());
        Arms.shoot(level, owner != null ? owner : this.root, this, eye, eye.add(dir.scale(1.2)), dir, range, 4, Arms.YELLOW);
        level.playSound(null, eye.x, eye.y, eye.z, SoundEvents.FIREWORK_ROCKET_BLAST, SoundSource.BLOCKS, 1.0F, 1.4F);
    }

    private boolean enemy(Galaxy g, LivingEntity e) {
        Planet planet = g.planetAt(this.position());
        if (Invasion.isTrooper(e)) {
            Invasion i = planet == null ? null : g.invasionOf(planet);
            return i != null;
        }
        Fighter f = Fighter.of(e);
        if (f != null) {
            return planet != null && planet.owner != null && f.attacks(planet.owner);
        }
        if (e instanceof ServerPlayer p) {
            return planet != null && !dev.stone.solsmod.sub.Vanish.is(p) && g.turretsShoot(planet, p);
        }
        return e instanceof Enemy;
    }
}
