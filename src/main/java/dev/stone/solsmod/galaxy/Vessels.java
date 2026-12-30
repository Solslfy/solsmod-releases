package dev.stone.solsmod.galaxy;

import dev.stone.solsmod.sub.SubServers;
import dev.stone.solsmod.sub.Vanish;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.player.AttackBlockCallback;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.item.BoatItem;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/** The Planet Crackers and wrecks of one galaxy (`galaxy.vessels`): who's in them, what flies into them, and when there are new wrecks. */
final class Vessels {
    /** The first slots are for Planet Crackers, the ones after them for wrecks. */
    static final int CRACKERS = 8;
    static final int WRECKS = 5;
    /** Ticks between a wreck that went and the next one. */
    private static final int NEXT_WRECK = 20 * 60 * 4;

    final Galaxy galaxy;
    private final Map<Integer, Vessel> all = new LinkedHashMap<>();
    private int next = 1;
    private int untilWreck;

    Vessels(Galaxy galaxy) {
        this.galaxy = galaxy;
    }

    // ------------------------------------------------------------------ saving

    void save(CompoundTag t) {
        CompoundTag own = new CompoundTag();
        own.putInt("next", this.next);
        own.putInt("until_wreck", this.untilWreck);
        ListTag list = new ListTag();
        this.all.values().forEach(v -> {
            CompoundTag e = v.save();
            e.putString("kind", v instanceof Cracker ? "cracker" : "wreck");
            list.add(e);
        });
        own.put("all", list);
        t.put("vessels", own);
    }

    void load(CompoundTag t) {
        CompoundTag own = t.getCompoundOrEmpty("vessels");
        this.next = own.getIntOr("next", 1);
        this.untilWreck = own.getIntOr("until_wreck", 0);
        for (var e : own.getListOrEmpty("all")) {
            if (e instanceof CompoundTag tag) {
                Vessel v = tag.getStringOr("kind", "").equals("cracker") ? Cracker.load(this.galaxy, tag) : Wreck.load(this.galaxy, tag);
                if (v != null) {
                    this.all.put(v.id, v);
                }
            }
        }
    }

    void clear() {
        this.all.clear();
    }

    void worldSaved() {
        for (Vessel v : this.all.values()) {
            if (v.builtSaved != v.built) {
                v.builtSaved = v.built;
                this.galaxy.changed();
            }
        }
    }

    void hide() {
        this.all.values().forEach(Vessel::hide);
    }

    // ------------------------------------------------------------------ seeing them from far away

    /** At most this many are in someone's sky, next to the one they look for. */
    private static final int SEEN = 4;

    /** The way from this player's eyes to something out in space: from the windows of a ship that's not where they really are. */
    static Vec3 way(ServerPlayer p, Vec3 at) {
        Vessel in = aboard(p);
        return in == null ? at.subtract(p.getEyePosition()) : in.local(at);
    }

    /** What else there's to see out there: the ships and wrecks that are too far away for the player's game to show the real ones. */
    void sky(ServerPlayer p, Vessel in, Vec3 eye, List<SkyView.Thing> out) {
        Civ c = this.galaxy.civ(p.getUUID());
        int seeks = c == null ? -1 : c.seek;
        double real = in != null ? 0 : Math.min(150, Math.min(p.requestedViewDistance(), this.galaxy.server.getPlayerList().getViewDistance()) * 16 * 0.9);
        this.all.values().stream().filter(v -> v != in && !v.gone && v.pos.distanceTo(eye) > real).sorted(java.util.Comparator.comparingDouble(v -> v.id == seeks ? -1 : v.pos.distanceToSqr(eye))).limit(SEEN).forEach(v ->
            out.add(new SkyView.Thing("ship" + v.id, v.far(), v.pos.subtract(eye), v.size(), null, v.title(), v.id == seeks ? ChatFormatting.YELLOW : v instanceof Cracker ? ChatFormatting.RED : ChatFormatting.GRAY, (float) Math.toRadians(-v.yaw))));
    }

    // ------------------------------------------------------------------ finding them

    List<Vessel> all() {
        return List.copyOf(this.all.values());
    }

    List<Cracker> crackers() {
        List<Cracker> out = new ArrayList<>();
        this.all.values().forEach(v -> {
            if (v instanceof Cracker c) {
                out.add(c);
            }
        });
        return out;
    }

    List<Wreck> wrecks() {
        List<Wreck> out = new ArrayList<>();
        this.all.values().forEach(v -> {
            if (v instanceof Wreck w) {
                out.add(w);
            }
        });
        return out;
    }

    Vessel get(int id) {
        return this.all.get(id);
    }

    Cracker cracker(int id) {
        return this.all.get(id) instanceof Cracker c ? c : null;
    }

    /** The Planet Cracker of this player, or null. */
    Cracker of(UUID owner) {
        return this.crackers().stream().filter(c -> c.owner.equals(owner)).findFirst().orElse(null);
    }

    private Vessel inSlot(int slot) {
        return this.all.values().stream().filter(v -> v.slot == slot).findFirst().orElse(null);
    }

    /** The one whose rooms are here, or null. */
    Vessel at(Vec3 at) {
        int slot = Vessel.slotAt(at);
        return slot < 0 ? null : this.inSlot(slot);
    }

    /** Is this where the rooms of ships are, far away from the sun? */
    static boolean zone(Level level, Vec3 at) {
        return Vessel.slotAt(at) >= 0 && SolarSystem.of(level) != null;
    }

    /** The one this player or thing is in, or null. */
    static Vessel aboard(Entity e) {
        Galaxy g = Vessel.slotAt(e.position()) < 0 ? null : SolarSystem.of(e.level());
        return g == null ? null : g.vessels.at(e.position());
    }

    // ------------------------------------------------------------------ new ones

    void add(Vessel v) {
        this.all.put(v.id, v);
        this.galaxy.changed();
    }

    /** The next wreck turns up right away (for the tests). */
    void soon() {
        this.untilWreck = 0;
    }

    int nextId() {
        return this.next++;
    }

    /** A free slot of the first `most` from `from`, or -1. */
    int freeSlot(int from, int most) {
        for (int i = from; i < from + most; i++) {
            if (this.inSlot(i) == null) {
                return i;
            }
        }
        return -1;
    }

    void remove(Vessel v) {
        this.all.remove(v.id);
        if (v instanceof Wreck) {
            this.untilWreck = NEXT_WRECK;
        }
        this.galaxy.civs().forEach(c -> c.seek = c.seek == v.id ? -1 : c.seek);
    }

    /** Someone puts the frame of a new Planet Cracker into space. Says why when they can't. */
    boolean begin(ServerPlayer p) {
        Civ c = this.galaxy.civ(p);
        Vec3 at = p.position().add(p.getLookAngle().scale(40));
        int slot = this.freeSlot(0, CRACKERS);
        Cracker own = this.of(c.id);
        String no = zone(p.level(), p.position()) ? "Not in here: fly out into space with it"
            : c.age.ordinal() < Age.GALACTIC.ordinal() && !p.isCreative() ? "That takes the " + Age.GALACTIC.title
            : own != null ? "You have a Planet Cracker already: " + own.title() + ". See /galaxy cracker"
            : slot < 0 ? "There are " + CRACKERS + " Planet Crackers in this galaxy already"
            : at.distanceTo(Orbit.SUN) < SolarSystem.HOT + 60 ? "Too close to the sun"
            : this.galaxy.space.near(at, 45) != null || at.distanceTo(this.galaxy.space.station()) < 60 ? "Too close to " + (this.galaxy.space.near(at, 45) != null ? this.galaxy.space.near(at, 45).name : "the station") + ": fly a bit further out into space"
            : this.galaxy.space.orbitals().stream().anyMatch(o -> o.middle().distanceTo(at) < 60) ? "Too close to a station: fly a bit further out into space"
            : this.all.values().stream().anyMatch(v -> v.pos.distanceTo(at) < 90) ? "Too close to another ship" : null;
        if (no != null) {
            p.sendOverlayMessage(Component.literal(no).withStyle(ChatFormatting.RED));
            Galaxy.say(p, no, ChatFormatting.RED);
            return false;
        }
        Cracker made = new Cracker(this.galaxy, this.nextId(), slot, new Vec3(at.x, Math.clamp(at.y, 90, 170), at.z), c.id);
        made.yaw = p.getYRot();
        this.add(made);
        this.galaxy.save(true);
        SubServers.savePlayer(p);
        this.galaxy.announce((Vanish.is(p) ? "Someone" : c.name()) + " began to build a Planet Cracker out in space", ChatFormatting.GOLD);
        Galaxy.title(p, "Your Planet Cracker", "/galaxy cracker shows what it needs", ChatFormatting.GOLD);
        return true;
    }

    // ------------------------------------------------------------------ every tick

    void tick() {
        ServerLevel level = this.galaxy.space.level();
        if (level == null) {
            return;
        }
        for (Vessel v : this.all()) {
            if (!v.gone) {
                v.tick();
            }
        }
        // one at a time, and first where someone is waiting in there
        this.all.values().stream().filter(v -> !v.ready()).min(java.util.Comparator.comparing(v -> v.aboard().isEmpty())).ifPresent(Vessel::buildMore);
        this.tickPods();
        if (this.untilWreck > 0) {
            this.untilWreck--;
        } else if (this.galaxy.server.getTickCount() % 40 == 0 && this.wrecks().size() < WRECKS && !this.galaxy.players().isEmpty()) {
            Wreck.appear(this);
        }
    }

    /** Someone who's out in space (or in a ship there): true when they're aboard something, so space itself does nothing to them. */
    boolean tick(ServerPlayer p, Civ c) {
        Vessel at = this.at(p.position());
        if (Vessel.slotAt(p.position()) < 0) {
            if (Cracker.steers(p) != null || this.inPod(p)) {
                return true;
            }
            Cracker flew = this.cracker(c.aboard);
            if (flew != null && flew.satHere(p)) {
                flew.stepBack(p); // they got up from its helm
                return true;
            }
            if (c.aboard >= 0) {
                c.aboard = -1;
                this.galaxy.changed();
            }
            return false;
        }
        if (p.isCreative() || p.isSpectator() || !p.isAlive()) {
            return true;
        }
        if (at == null || at.id != c.aboard) {
            // it went while they were away, or a crash took them back in time
            c.aboard = -1;
            this.back(p, c);
            Galaxy.say(p, "The ship you were in is gone. You were brought " + (this.galaxy.home(c) != null ? "home" : "to the station"), ChatFormatting.YELLOW);
            return true;
        }
        if (at.ready()) {
            at.tick(p, c);
        } else {
            at.waits(p);
        }
        return true;
    }

    /** Out of here: home, or to the station when they have none. */
    void back(ServerPlayer p, Civ c) {
        p.stopRiding();
        if (this.galaxy.home(c) != null) {
            this.galaxy.toHome(p, c);
        } else {
            SubServers.teleportTo(p, this.galaxy.level(), Galaxy.station(), p.getYRot(), 0);
        }
        p.resetFallDistance();
    }

    /** Back in the galaxy: may they stay where they are? */
    boolean staysIn(ServerPlayer p, Civ c) {
        Vessel at = p.level() == this.galaxy.space.level() ? this.at(p.position()) : null;
        return at != null && at.id == c.aboard;
    }

    /** A ship out in space, or in one of these. False when it's somewhere else now. */
    boolean tick(Rig rig) {
        int slot = Vessel.slotAt(rig.position());
        if (slot >= 0) {
            Vessel v = this.inSlot(slot);
            if (v != null) {
                return v.tickInside(rig);
            }
            if (rig.players().isEmpty()) {
                this.galaxy.hangar.take(rig); // what it was in is gone: it's at home when they are (once, also when it's in there already)
                if (!rig.root.isRemoved()) {
                    rig.remove(); // it's nobody's
                }
                return false;
            }
            return true;
        }
        for (Vessel v : this.all()) {
            if (!v.gone && !v.meets(rig)) {
                return false;
            }
        }
        return true;
    }

    /** Is it in the rooms of a ship? That one remembers it then (`Vessel.docked`), not the `Hangar`. `now`: also what it's like now. */
    boolean docks(Rig rig, boolean now) {
        Vessel v = Vessel.slotAt(rig.position()) >= 0 && rig.level() == this.galaxy.space.level() ? this.at(rig.position()) : null;
        if (v == null || v.gone) {
            return false;
        }
        boolean known = v.docked.containsKey(rig.ship());
        if (known ? now : v.ready() || !rig.players().isEmpty()) { // (what stands there while the rooms are made is from an earlier ship)
            v.docked.put(rig.ship(), Vessel.packed(rig));
            this.galaxy.changed();
        }
        return true;
    }

    /** It's taken out of the world: packed up, blown up, or gone with its pilot. */
    void undock(Rig rig) {
        Vessel v = rig.level() == this.galaxy.space.level() ? this.at(rig.position()) : null;
        if (v != null && v.docked.remove(rig.ship()) != null) {
            this.galaxy.changed();
        }
    }

    /** About to leave this galaxy or the server. */
    void leaving(ServerPlayer p) {
        Cracker at = Cracker.steers(p);
        if (at != null) {
            at.stepBack(p); // they come back on the bridge
        }
        if (this.inPod(p)) {
            this.landPod(p);
        }
    }

    /** What the pilot of a ship sees of the wreck or Planet Cracker they look for, or null. */
    String course(ServerPlayer p, Civ c) {
        Vessel to = this.get(c.seek);
        return to == null ? null : Rig.arrow(p, to.pos) + " " + to.title() + " " + Math.round(to.pos.distanceTo(p.position())) + "m";
    }

    // ------------------------------------------------------------------ escape pods

    private static final class Pod {
        Entity seat;
        Vec3 way;
        int left;
    }

    /** Who sits in one right now. They fly for a moment, then they're home. */
    private final Map<UUID, Pod> pods = new HashMap<>();
    private static final int POD_FLIES = 70;

    private static boolean podded(ServerPlayer p) {
        Galaxy g = p.isPassenger() ? SolarSystem.of(p.level()) : null;
        return g != null && g.vessels.inPod(p);
    }

    boolean inPod(ServerPlayer p) {
        return this.pods.containsKey(p.getUUID());
    }

    /** Off this ship without one of their own. */
    void pod(ServerPlayer p, Vessel from) {
        Civ c = this.galaxy.civ(p);
        if (this.inPod(p) || !p.isAlive()) {
            return;
        }
        ServerLevel level = from.level();
        Pod pod = new Pod();
        Planet home = this.galaxy.home(c);
        pod.way = (home != null ? this.galaxy.space.at(home) : this.galaxy.space.station()).subtract(from.pos).normalize();
        Vec3 at = from.pos.add(pod.way.scale(from.size() + 4));
        net.minecraft.world.level.ChunkPos chunk = net.minecraft.world.level.ChunkPos.containing(BlockPos.containing(at));
        level.getChunkSource().addTicketWithRadius(net.minecraft.server.level.TicketType.PORTAL, chunk, 3);
        level.getChunk(chunk.x(), chunk.z());
        pod.seat = Arms.prop(level, Models.pod(), at, 4.0F, 3);
        pod.left = POD_FLIES;
        this.pods.put(p.getUUID(), pod);
        c.aboard = -1;
        p.stopRiding();
        SubServers.teleportTo(p, level, at, (float) Math.toDegrees(Math.atan2(-pod.way.x, pod.way.z)), 0);
        p.startRiding(pod.seat, true, false);
        this.galaxy.changed();
        Galaxy.title(p, "Escape pod", home != null ? "It brings you home" : "It brings you to the station", ChatFormatting.AQUA);
        p.level().playSound(null, p.blockPosition(), net.minecraft.sounds.SoundEvents.FIREWORK_ROCKET_LARGE_BLAST, net.minecraft.sounds.SoundSource.PLAYERS, 1.0F, 0.6F);
    }

    /** It's there (or they go away): they're home. */
    private void landPod(ServerPlayer p) {
        Pod pod = this.pods.remove(p.getUUID());
        if (pod != null) {
            p.stopRiding();
            Arms.removeProp(pod.seat);
            this.back(p, this.galaxy.civ(p));
            SubServers.savePlayer(p);
        }
    }

    private void tickPods() {
        for (Map.Entry<UUID, Pod> e : List.copyOf(this.pods.entrySet())) {
            Pod pod = e.getValue();
            ServerPlayer p = this.galaxy.server.getPlayerList().getPlayer(e.getKey());
            if (p == null || p.level() != this.galaxy.space.level() || !p.isAlive()) {
                this.pods.remove(e.getKey());
                Arms.removeProp(pod.seat);
            } else if (--pod.left <= 0 || p.getVehicle() != pod.seat) {
                this.landPod(p);
            } else {
                Vec3 to = pod.seat.position().add(pod.way.scale(0.9));
                pod.seat.setPos(to.x, to.y, to.z);
            }
        }
    }

    // ------------------------------------------------------------------ shots

    /** The first ship a shot from here to there hits, or null. */
    static Vessel.Hit hit(ServerLevel level, Vec3 from, Vec3 to) {
        Galaxy g = SolarSystem.of(level);
        Vessel.Hit best = null;
        for (Vessel v : g == null || zone(level, from) ? List.<Vessel>of() : g.vessels.all()) {
            Vessel.Hit hit = v.hit(from, to);
            if (hit != null && (best == null || hit.at().distanceToSqr(from) < best.at().distanceToSqr(from))) {
                best = hit;
            }
        }
        return best;
    }

    /** A bullet hit this block. */
    static void hitBlock(ServerLevel level, BlockPos pos, Entity by, float damage) {
        Galaxy g = zone(level, Vec3.atCenterOf(pos)) ? SolarSystem.of(level) : null;
        Vessel v = g == null ? null : g.vessels.at(Vec3.atCenterOf(pos));
        if (v != null) {
            v.hurtInside(v.in(pos), by, damage);
        }
    }

    /** Something exploded here: at the hull of a ship, or in one. */
    static void explosion(ServerLevel level, Entity by, Vec3 at, float power) {
        Galaxy g = SolarSystem.of(level);
        if (g == null) {
            return;
        }
        Vessel in = g.vessels.at(at);
        if (in != null) {
            for (Map.Entry<BlockPos, String> e : in.plan().consoles.entrySet()) {
                double d = in.at(e.getKey()).add(0, 0.5, 0).distanceTo(at);
                if (e.getValue().equals(Cracker.CORE) && d < power * 1.5) {
                    in.hurtInside(e.getKey(), by, (float) ((1 - d / (power * 1.5)) * power * 14));
                    return; // once, whatever number of its blocks are near
                }
            }
            return;
        }
        for (Vessel v : g.vessels.all()) {
            for (Vec3 way : new Vec3[]{v.pos.subtract(at), v.mouth().subtract(at)}) {
                Vessel.Hit hit = way.lengthSqr() < 0.01 ? null : v.hit(at, at.add(way.normalize().scale(power)));
                if (hit != null) {
                    v.hurt(hit.part(), by, power * 14);
                    break;
                }
            }
        }
    }

    // ------------------------------------------------------------------ clicks

    /** May a ship be put down here, in someone's hangar? */
    static boolean parks(ServerPlayer p, Gear g) {
        RigType type = RigType.of(g);
        return type != null && type.flies && aboard(p) != null;
    }

    static void register() {
        ServerEntityEvents.ENTITY_UNLOAD.register((e, level) -> Guard.unloaded(e));
        ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) ->
            !(entity instanceof ServerPlayer p) || Cracker.steers(p) == null && !podded(p) || source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)); // the hull takes it
        ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> Guard.died(entity));
    }

    /** Before the galaxy's own clicks: what's in these rooms can be used, but not built or broken. */
    static void registerClicks() {
        UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
            if (level.isClientSide() || !(player instanceof ServerPlayer p) || !zone(level, Vec3.atCenterOf(hit.getBlockPos())) || p.isSpectator()) {
                return InteractionResult.PASS;
            }
            Vessel v = SolarSystem.of(level).vessels.at(Vec3.atCenterOf(hit.getBlockPos()));
            String what = v == null ? null : v.plan().consoles.get(v.in(hit.getBlockPos()));
            if (what != null) {
                if (hand == InteractionHand.MAIN_HAND && !GalaxyEvents.again(p)) {
                    v.use(p, what, v.in(hit.getBlockPos()));
                }
                p.inventoryMenu.sendAllDataToRemote();
                return InteractionResult.SUCCESS;
            }
            if (Gear.of(p.getItemInHand(hand)) != null || p.isCreative()) {
                return InteractionResult.PASS;
            }
            p.inventoryMenu.sendAllDataToRemote(); // their game may think it placed something
            return InteractionResult.FAIL;
        });
        UseItemCallback.EVENT.register((player, level, hand) -> {
            ItemStack held = player.getItemInHand(hand);
            return !level.isClientSide() && zone(level, player.position()) && !player.isCreative() && (held.getItem() instanceof BucketItem || held.getItem() instanceof BoatItem)
                ? InteractionResult.FAIL : InteractionResult.PASS;
        });
        PlayerBlockBreakEvents.BEFORE.register((level, player, pos, state, be) -> player.isCreative() || !zone(level, Vec3.atCenterOf(pos)));
        AttackBlockCallback.EVENT.register((player, level, hand, pos, side) -> {
            if (level.isClientSide() || !(player instanceof ServerPlayer p) || p.isCreative() || p.isSpectator() || !zone(level, Vec3.atCenterOf(pos))) {
                return InteractionResult.PASS;
            }
            float strength = p.getAttackStrengthScale(0.5F);
            hitBlock(p.level(), pos, p, (float) p.getAttributeValue(Attributes.ATTACK_DAMAGE) * (0.2F + strength * strength * 0.8F));
            p.resetAttackStrengthTicker();
            return InteractionResult.FAIL;
        });
    }

    // ------------------------------------------------------------------ people

    /** Someone the crew's guns and drones leave alone whatever they do: who can't be seen, and who only looks around. */
    static boolean looksAround(ServerPlayer p) {
        return p.isCreative() || p.isSpectator() || Vanish.is(p);
    }

}
