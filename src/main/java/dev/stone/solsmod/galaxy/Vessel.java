package dev.stone.solsmod.galaxy;

import dev.stone.solsmod.sub.SubServers;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.util.Brightness;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Something big out in space that you can go into: a Planet Cracker, or a wreck. From outside it's a look that moves, and
 * a place in the galaxy's file when nobody is near. Its rooms are real blocks in the same world, far away from the sun
 * (`FAR`), each in its own slot there. Flying into it brings you there with your ship, flying out of it back.
 */
abstract class Vessel {
    static final int FAR = 30_000;
    static final int APART = 512;
    static final int BOTTOM = 64;
    /** Someone this close may see it, so it's there. */
    private static final double SEEN = 190;
    private static final int QUIET = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS | Block.UPDATE_SKIP_ALL_SIDEEFFECTS;
    static final int READY = Integer.MAX_VALUE;

    final Galaxy galaxy;
    final int id;
    final int slot;
    /** Its middle, out in space. */
    Vec3 pos;
    float yaw;
    float pitch;
    /** How many chunks of its rooms are there: READY when it's all of them. */
    int built;
    /** The same as far as the world is saved: after a crash the rest is made again. */
    int builtSaved;
    /** The ships in it, by their `Rig.ship()`: what they are and whose, for when they have to go while nobody is there. */
    final Map<String, CompoundTag> docked = new LinkedHashMap<>();
    Display hull;
    private List<Models.Part> shown;
    private final List<Display> labels = new ArrayList<>();
    int age;
    /** It's over: destroyed, or drifted away. */
    boolean gone;

    Vessel(Galaxy galaxy, int id, int slot, Vec3 pos) {
        this.galaxy = galaxy;
        this.id = id;
        this.slot = slot;
        this.pos = pos;
    }

    abstract String title();

    abstract Plan plan();

    abstract List<Models.Part> model();

    /** How far from its middle a ship bumps into it. */
    abstract double size();

    /** Someone clicked something in it. */
    abstract void use(ServerPlayer p, String what, BlockPos in);

    /** Why this player can't fly into it now, or null when they can. */
    abstract String refuse(ServerPlayer p);

    /** Where you fly into it. */
    abstract Vec3 mouth();

    abstract double mouthSize();

    // ------------------------------------------------------------------ saving

    CompoundTag save() {
        CompoundTag t = new CompoundTag();
        t.putInt("id", this.id);
        t.putInt("slot", this.slot);
        t.putDouble("x", this.pos.x);
        t.putDouble("y", this.pos.y);
        t.putDouble("z", this.pos.z);
        t.putFloat("yaw", this.yaw);
        t.putFloat("pitch", this.pitch);
        t.putInt("built", this.builtSaved);
        CompoundTag in = new CompoundTag();
        this.docked.forEach(in::put);
        t.put("docked", in);
        return t;
    }

    void read(CompoundTag t) {
        this.yaw = t.getFloatOr("yaw", 0);
        this.pitch = t.getFloatOr("pitch", 0);
        this.built = t.getIntOr("built", 0);
        this.builtSaved = this.built;
        CompoundTag in = t.getCompoundOrEmpty("docked");
        for (String ship : in.keySet()) {
            in.getCompound(ship).ifPresent(s -> this.docked.put(ship, s));
        }
    }

    // ------------------------------------------------------------------ where things are

    ServerLevel level() {
        return this.galaxy.space.level();
    }

    /** The slot of the rooms around here, or -1 when this isn't where rooms are. */
    static int slotAt(Vec3 at) {
        return at.x < FAR - APART / 2.0 || at.z < FAR - APART / 2.0 || at.z > FAR + APART ? -1 : (int) Math.floor((at.x - FAR + APART / 2.0) / APART);
    }

    /** A place in its rooms as the plan names it, in the world. */
    BlockPos block(BlockPos in) {
        return new BlockPos(FAR + this.slot * APART + in.getX(), BOTTOM + in.getY(), FAR + in.getZ());
    }

    Vec3 at(BlockPos in) {
        return Vec3.atBottomCenterOf(this.block(in));
    }

    Vec3 at(double x, double y, double z) {
        return new Vec3(FAR + this.slot * APART + 0.5 + x, BOTTOM + y, FAR + 0.5 + z);
    }

    /** The other way round. */
    BlockPos in(BlockPos world) {
        return new BlockPos(world.getX() - FAR - this.slot * APART, world.getY() - BOTTOM, world.getZ() - FAR);
    }

    Vec3 in(Vec3 world) {
        return new Vec3(world.x - FAR - this.slot * APART - 0.5, world.y - BOTTOM, world.z - FAR - 0.5);
    }

    boolean holds(Entity e) {
        return e.level() == this.level() && slotAt(e.position()) == this.slot;
    }

    /** Everyone in it (also who only watches). */
    List<ServerPlayer> aboard() {
        ServerLevel level = this.level();
        return level == null ? List.of() : level.players().stream().filter(this::holds).toList();
    }

    List<Rig> rigs() {
        return Rig.all().stream().filter(r -> this.holds(r.root)).toList();
    }

    private Quaternionf turn() {
        return new Quaternionf().rotationYXZ((float) Math.toRadians(-this.yaw), (float) Math.toRadians(this.pitch), 0);
    }

    /** A place on its outside (as in its model, the bow at +z), in the world. */
    Vec3 outside(double x, double y, double z) {
        Vector3f v = this.turn().transform(new Vector3f((float) x, (float) y, (float) z));
        return this.pos.add(v.x, v.y, v.z);
    }

    /** The other way round. */
    Vec3 local(Vec3 world) {
        Vec3 d = world.subtract(this.pos);
        Vector3f v = this.turn().conjugate().transform(new Vector3f((float) d.x, (float) d.y, (float) d.z));
        return new Vec3(v.x, v.y, v.z);
    }

    // ------------------------------------------------------------------ making its rooms

    boolean ready() {
        return this.built == READY;
    }

    /** Makes its rooms as they're planned, for a few milliseconds each tick. What's there from an earlier one in this slot goes. */
    void buildMore() {
        ServerLevel level = this.level();
        Plan plan = this.plan();
        int middle = FAR + this.slot * APART;
        int x0 = middle - plan.half - 1 >> 4;
        int wide = (middle + plan.half + 1 >> 4) - x0 + 1;
        int z0 = FAR - 1 >> 4;
        int deep = (FAR + plan.length >> 4) - z0 + 1;
        long until = System.nanoTime() + 5_000_000L;
        while (this.built < wide * deep) {
            int cx = x0 + this.built % wide;
            int cz = z0 + this.built / wide;
            if (!level.areEntitiesLoaded(ChunkPos.pack(cx, cz))) {
                for (int ahead = 0; ahead < 4; ahead++) {
                    int next = Math.min(this.built + ahead, wide * deep - 1);
                    level.getChunkSource().addTicketWithRadius(TicketType.PORTAL, new ChunkPos(x0 + next % wide, z0 + next / wide), 0);
                }
                return;
            }
            LevelChunk chunk = level.getChunk(cx, cz);
            this.clear(level, chunk);
            for (int x = cx * 16; x < cx * 16 + 16; x++) {
                for (int z = cz * 16; z < cz * 16 + 16; z++) {
                    for (int y = 0; y < Math.max(plan.height, 32); y++) {
                        BlockState want = plan.at(x - middle, y, z - FAR);
                        want = want == null ? Blocks.AIR.defaultBlockState() : want;
                        BlockPos at = new BlockPos(x, BOTTOM + y, z);
                        if (chunk.getBlockState(at) != want) {
                            if (chunk.getBlockState(at).hasBlockEntity()) {
                                level.removeBlockEntity(at);
                            }
                            level.setBlock(at, want, QUIET);
                        }
                    }
                }
            }
            this.built++;
            if (System.nanoTime() > until) {
                return;
            }
        }
        this.built = READY;
        this.galaxy.changed();
    }

    /** Takes away what lies or stands around there, but not the ships that belong in it. */
    private void clear(ServerLevel level, LevelChunk chunk) {
        AABB all = new AABB(chunk.getPos().getMinBlockX(), level.getMinY(), chunk.getPos().getMinBlockZ(), chunk.getPos().getMaxBlockX() + 1, level.getMaxY(), chunk.getPos().getMaxBlockZ() + 1);
        for (Entity e : level.getEntities((Entity) null, all, e -> !(e instanceof ServerPlayer) && !e.entityTags().contains(Rig.TEMP))) {
            if (e.entityTags().contains(Rig.TAG)) {
                var data = e.get(DataComponents.CUSTOM_DATA);
                if (data != null && this.docked.containsKey(data.copyTag().getStringOr("ship", ""))) {
                    continue;
                }
                Rig rig = Rig.of(e);
                if (rig != null) {
                    rig.remove();
                    continue;
                }
            }
            e.discard();
        }
    }

    // ------------------------------------------------------------------ every tick

    void tick() {
        this.age++;
        this.look();
        List<ServerPlayer> aboard = this.aboard();
        if (aboard.isEmpty()) {
            this.emptied();
        } else if (this.ready()) {
            if (this.age % 20 == 0) {
                this.countRigs();
            }
            this.tickInside(aboard);
        }
    }

    /** While someone is in it: its labels and whatever else is only there for them. */
    void tickInside(List<ServerPlayer> aboard) {
        if (this.labels.isEmpty() || this.age % 40 == 0 && this.labels.stream().anyMatch(Entity::isRemoved)) {
            this.labels.forEach(Entity::discard);
            this.labels.clear();
            if (!this.level().isPositionEntityTicking(aboard.getFirst().blockPosition())) {
                return;
            }
            for (Plan.Label l : this.plan().labels) {
                this.labels.add(text(this.level(), this.at(l.x(), l.y(), l.z()), l.text(), l.color(), 0.7F));
            }
        }
    }

    /** The last one left it. */
    void emptied() {
        if (!this.labels.isEmpty()) {
            this.labels.forEach(Entity::discard);
            this.labels.clear();
        }
    }

    static Display.TextDisplay text(ServerLevel level, Vec3 at, String text, int color, float size) {
        Display.TextDisplay d = EntityTypes.TEXT_DISPLAY.create(level, EntitySpawnReason.COMMAND);
        d.snapTo(at.x, at.y, at.z, 0, 0);
        d.setText(Component.literal(text).withColor(color));
        d.setBillboardConstraints(Display.BillboardConstraints.CENTER);
        d.setBackgroundColor(0x60000000);
        d.setBrightnessOverride(Brightness.FULL_BRIGHT);
        d.setTransformation(new com.mojang.math.Transformation(new Vector3f(), new Quaternionf(), new Vector3f(size, size, size), new Quaternionf()));
        d.setViewRange(0.6F);
        Rig.addTemp(level, d);
        return d;
    }

    /** What's in the hangar now. Only right while someone is there: else its chunks may not be loaded. */
    void countRigs() {
        Map<String, CompoundTag> now = new LinkedHashMap<>();
        for (Rig r : this.rigs()) {
            now.put(r.ship(), packed(r));
        }
        if (!now.keySet().equals(this.docked.keySet())) {
            this.galaxy.changed();
        }
        this.docked.clear();
        this.docked.putAll(now);
    }

    private static CompoundTag packed(Rig r) {
        CompoundTag t = r.state();
        t.putString("type", r.type.id());
        t.putString("owner", r.owner == null ? "" : r.owner.toString());
        return t;
    }

    // ------------------------------------------------------------------ what you see of it

    /** Its look goes where it is, while someone is near enough to see it. */
    private void look() {
        ServerLevel level = this.level();
        boolean seen = level.players().stream().anyMatch(p -> p.position().distanceToSqr(this.pos) < SEEN * SEEN);
        if (!seen) {
            this.hideHull();
            return;
        }
        BlockPos at = BlockPos.containing(this.pos);
        if (this.age % 100 == 1 || !level.isPositionEntityTicking(at)) {
            level.getChunkSource().addTicketWithRadius(TicketType.PORTAL, new ChunkPos(at.getX() >> 4, at.getZ() >> 4), 2);
        }
        if (!level.isPositionEntityTicking(at)) {
            return;
        }
        List<Models.Part> model = this.model();
        if (this.hull == null || this.hull.isRemoved() || this.shown != model || this.hull.getPassengers().size() != model.size()) {
            this.hideHull();
            this.hull = Arms.prop(level, model, this.pos, 8.0F, 3);
            this.shown = model;
        }
        this.hull.setPos(this.pos.x, this.pos.y, this.pos.z);
        if (this.hull.getYRot() != this.yaw || this.hull.getXRot() != this.pitch) {
            Arms.turnProp(this.hull, this.yaw, this.pitch);
        }
    }

    private void hideHull() {
        if (this.hull != null) {
            Arms.removeProp(this.hull);
            this.hull = null;
        }
    }

    /** Takes away everything that's only there for the looks. */
    void hide() {
        this.hideHull();
        this.emptied();
    }

    // ------------------------------------------------------------------ in and out

    /** Flies in, with everyone in it, onto a free place in the hangar. */
    void enter(Rig rig) {
        BlockPos bay = this.plan().spots("bay").stream().filter(b -> this.rigs().stream().noneMatch(r -> r.position().distanceTo(this.at(b)) < 4.5 + rig.type.half)).findFirst().orElse(null);
        List<ServerPlayer> crew = rig.players();
        if (bay == null) {
            crew.forEach(p -> p.sendOverlayMessage(Component.literal("Its hangar is full: a ship has to leave first").withStyle(ChatFormatting.RED)));
            this.bounce(rig);
            return;
        }
        CompoundTag was = packed(rig);
        was.putInt("trips", rig.trips() + 1);
        this.docked.put(rig.ship(), was); // before it's saved in `travel`
        crew.forEach(p -> this.civ(p).aboard = this.id);
        rig.travel(this.level(), this.at(bay).add(0, 0.05, 0), Vec3.ZERO, 0, 0);
        this.countRigs();
        for (ServerPlayer p : crew) {
            Galaxy.title(p, this.title(), "Sneak to get out", ChatFormatting.AQUA);
            this.entered(p);
        }
    }

    /** On foot, or out of the pilot's seat. */
    void enter(ServerPlayer p, BlockPos spot) {
        this.civ(p).aboard = this.id;
        this.galaxy.changed();
        SubServers.teleportTo(p, this.level(), this.at(spot), 0, 0);
        this.galaxy.save(true);
        SubServers.savePlayer(p);
    }

    void entered(ServerPlayer p) {
    }

    /** Flies out of the hangar into space. */
    void leave(Rig rig) {
        this.docked.remove(rig.ship());
        List<ServerPlayer> crew = rig.players();
        crew.forEach(p -> this.civ(p).aboard = -1);
        Vec3 mouth = this.mouth();
        Vec3 out = mouth.subtract(this.pos).normalize();
        float to = (float) Math.toDegrees(Math.atan2(-out.x, out.z));
        rig.travel(this.level(), mouth.add(out.scale(this.mouthSize() + rig.type.half + 4)).subtract(0, rig.type.height / 2, 0), out.scale(0.7), to, 0);
        for (ServerPlayer p : crew) {
            Galaxy.title(p, "Space", this.title() + " is behind you", ChatFormatting.AQUA);
        }
    }

    Civ civ(ServerPlayer p) {
        return this.galaxy.civ(p);
    }

    /** A ship inside. False when it flew out. */
    boolean tickInside(Rig rig) {
        Vec3 at = this.in(rig.position());
        Plan plan = this.plan();
        if (rig.holds() > 0) {
            return true;
        }
        if (at.z < 1.0) {
            if (rig.pilot() != null) {
                this.leave(rig);
                return false;
            }
            this.park(rig);
        } else if (at.y < 0 || at.y > plan.height || Math.abs(at.x) > plan.half || at.z > plan.length) {
            this.park(rig);
        }
        return true;
    }

    private void park(Rig rig) {
        rig.velocity = Vec3.ZERO;
        rig.moveTo(this.at(this.plan().spot("bay")).add(0, 0.05, 0));
    }

    /** Someone in its rooms: who falls out of them is put back. */
    void tick(ServerPlayer p, Civ c) {
        Vec3 at = this.in(p.position());
        Plan plan = this.plan();
        if (!p.isPassenger() && p.isAlive() && (at.y < -2 || at.z < 0.4 || at.z > plan.length + 2 || at.y > plan.height + 6 || Math.abs(at.x) > plan.half + 2)) {
            SubServers.teleportTo(p, this.level(), this.at(plan.spot("arrive")), 0, 0);
            p.resetFallDistance();
            p.sendOverlayMessage(Component.literal("That's space out there: take a ship").withStyle(ChatFormatting.RED));
        }
    }

    /** A ship out in space close to it: in through its hangar, or off its hull. False when it went in. */
    boolean meets(Rig rig) {
        Vec3 at = rig.middle();
        double d = at.distanceTo(this.pos);
        if (d > this.size() + 40 || rig.holds() > 0 || !this.ready()) {
            return true;
        }
        List<ServerPlayer> crew = rig.players();
        if (!crew.isEmpty() && at.distanceTo(this.mouth()) < this.mouthSize() + rig.type.half * 0.5) {
            String no = crew.stream().map(this::refuse).filter(x -> x != null).findFirst().orElse(null);
            if (no == null) {
                this.enter(rig);
                return false;
            }
            crew.forEach(p -> p.sendOverlayMessage(Component.literal(no).withStyle(ChatFormatting.RED)));
            this.bounce(rig);
            return true;
        }
        if (this.touches(at, rig.type.half)) {
            this.bounce(rig);
        }
        return true;
    }

    /** Is something of this size, here, in its hull? */
    boolean touches(Vec3 at, double half) {
        return at.distanceTo(this.pos) < this.size() * 0.5 + half;
    }

    private void bounce(Rig rig) {
        Vec3 out = rig.middle().subtract(this.pos);
        out = out.lengthSqr() < 0.01 ? new Vec3(0, 1, 0) : out.normalize();
        rig.velocity = out.scale(0.8);
        rig.moveTo(rig.position().add(out.scale(1.5)));
    }

    /** What a shot from here to there hits of it, or null. */
    Hit hit(Vec3 from, Vec3 to) {
        return null;
    }

    record Hit(Vessel vessel, Vec3 at, String part) {
    }

    /** It was shot, or something exploded at it. */
    void hurt(String part, Entity by, float damage) {
    }

    /** One of its blocks was hit. */
    void hurtInside(BlockPos in, Entity by, float damage) {
    }

    // ------------------------------------------------------------------ the end of it

    /** It's over: everyone in it goes home, and the ships in it are kept for whoever they belong to. */
    void end(String why) {
        this.gone = true;
        for (ServerPlayer p : List.copyOf(this.aboard())) {
            p.stopRiding();
            this.out(p, why);
        }
        this.countIfLoaded();
        Map<UUID, Haul> back = new LinkedHashMap<>();
        for (CompoundTag t : this.docked.values()) {
            this.giveBack(t, back);
        }
        this.docked.clear();
        this.rigs().forEach(Rig::remove);
        this.hide();
        this.galaxy.vessels.remove(this);
        back.forEach((who, haul) -> {
            ServerPlayer p = this.galaxy.server.getPlayerList().getPlayer(who);
            if (p != null) {
                Galaxy.say(p, "Your ship that was in " + this.title() + " is safe: take it out with /galaxy salvage", ChatFormatting.YELLOW);
            }
        });
        this.galaxy.changed();
        this.galaxy.save(true);
    }

    /** Home (or to the station when they have none). */
    void out(ServerPlayer p, String why) {
        Civ c = this.civ(p);
        c.aboard = -1;
        if (this.galaxy.home(c) != null) {
            this.galaxy.toHome(p, c);
        } else {
            SubServers.teleportTo(p, this.galaxy.level(), Galaxy.station(), p.getYRot(), 0);
        }
        p.resetFallDistance();
        Galaxy.say(p, why, ChatFormatting.YELLOW);
        SubServers.savePlayer(p);
    }

    private void countIfLoaded() {
        for (Rig r : this.rigs()) {
            this.docked.put(r.ship(), packed(r));
        }
    }

    private void giveBack(CompoundTag t, Map<UUID, Haul> back) {
        UUID owner = Galaxy.uuid(t.getStringOr("owner", ""));
        Gear gear = Gear.byId(t.getStringOr("type", ""));
        if (owner == null || gear == null) {
            return;
        }
        CompoundTag state = t.copy();
        state.remove("owner");
        state.remove("type");
        state.putInt("trips", t.getIntOr("trips", 0) + 1); // the copy that may still be in the world is an old one now
        this.galaxy.travelled(t.getStringOr("ship", ""), state.getIntOr("trips", 0));
        Haul haul = back.computeIfAbsent(owner, o -> this.galaxy.newHaul(o, -1, -1, this.title()));
        haul.addRig(t.getStringOr("ship", ""), gear.stack(state), this.galaxy.server.registryAccess());
        haul.done = true;
    }
}
