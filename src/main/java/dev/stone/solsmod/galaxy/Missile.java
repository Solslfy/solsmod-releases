package dev.stone.solsmod.galaxy;

import dev.stone.solsmod.sub.SubServers;
import dev.stone.solsmod.sub.Vanish;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.BossEvent;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

/**
 * A nuclear missile on its way to a spot on someone's planet: everyone is warned, whoever is there sees where it comes
 * down, and in the last seconds it falls out of the sky, where turrets and players can shoot it down. A Shield Generator
 * stops it. It's saved, and after a restart it waits for the planet's owner.
 */
final class Missile {
    /** Ticks from the launch until it hits, and how many of those it can be seen coming down. */
    static final int FLIGHT = 20 * 40;
    static final int FALL = 160;
    private static final double SPEED = 0.8;
    static final double CRATER = 14;
    static final double RADIATION = 36;
    static final int FADES = 20 * 60 * 20;
    /** After a restart: how long it waits for the planet's owner, and what's at least left then. */
    private static final int COME_BACK = 20 * 60 * 5;
    private static final int LAST_CHANCE = 20 * 30;
    /** How far from where it hits it's safe outside, more or less. */
    private static final double DANGER = RADIATION + 4;
    private static final DustParticleOptions RED = new DustParticleOptions(0xFF2010, 2.5F);

    final Galaxy galaxy;
    final int planet;
    final UUID attacker;
    /** For an attacker the galaxy doesn't know (any more). */
    private final String savedName;
    private Vec3 at;
    int left = FLIGHT;
    int waits;
    private float health = RigType.WARHEAD.health;
    private boolean over;
    private Rig rig;
    /** The one that takes off, only for the looks. */
    private Entity rising;
    private double climb;
    private ServerBossEvent bar;

    private Missile(Galaxy galaxy, int planet, Vec3 at, UUID attacker, String savedName) {
        this.galaxy = galaxy;
        this.planet = planet;
        this.at = at;
        this.attacker = attacker;
        this.savedName = savedName;
    }

    // ------------------------------------------------------------------ launching

    /** Why this player can't launch one at this planet right now, or null if they can. The same rules as for an invasion. */
    static String refuse(Galaxy g, ServerPlayer p, Planet planet) {
        if (!g.nuclear.nukes) {
            return "Nuclear missiles are turned off in this galaxy";
        }
        if (g.home(g.civ(p)) == null) {
            return "You need a planet of your own first";
        }
        String no = Invasion.refuse(g, p, planet);
        if (no != null) {
            return no;
        }
        if (planet.destroyed || planet.resetting()) {
            return planet.name + " isn't there right now";
        }
        if (!SubServers.pvpAllowed(p, g.level(), planet.spawn())) {
            return "You can't attack other players here: PvP is off for you";
        }
        return g.nuclear.missileTo(planet) != null ? "A nuclear missile is already on its way to " + planet.name : null;
    }

    /** Why this missile can't take off, or null if it can. */
    static String grounded(ServerPlayer p, Rig rig) {
        Vec3 at = rig.position();
        return rig.root.isRemoved() || rig.level() != p.level() || at.distanceTo(p.position()) > 16 ? "Stand next to your missile"
            : !p.isCreative() && !p.getUUID().equals(rig.owner()) ? "Only the planet's owner can launch it"
            : !Arms.clear(rig.level(), at.add(0, 5.2, 0), at.add(0, 60, 0), rig.root) ? "Something is above the missile: it needs open sky" : null;
    }

    /** Uses up the missile that stands there. False (and it says why) when it can't be launched at this spot. */
    static boolean launch(Galaxy g, ServerPlayer p, Rig from, Planet to, int x, int z) {
        String no = to == null ? "Choose a planet first" : grounded(p, from);
        no = no != null ? no : refuse(g, p, to);
        int top = no != null ? 0 : to.shape().top(x - to.x(), z - to.z());
        no = no != null ? no : top == Integer.MIN_VALUE ? "There's no ground there" : null;
        if (no != null) {
            Galaxy.say(p, no, ChatFormatting.RED);
            return false;
        }
        Civ c = g.civ(p);
        if (c.shield > 0) {
            c.shield = 0;
            Galaxy.say(p, "Your own planet's shield is down: whoever attacks can be attacked", ChatFormatting.YELLOW);
        }
        Vec3 pad = from.position();
        Missile m = new Missile(g, to.id, new Vec3(x + 0.5, top + 1, z + 0.5), p.getUUID(), c.realName);
        g.nuclear.missiles.add(m);
        g.nuclear.spend(from.ship());
        g.changed();
        g.save(true); // before the missile on the pad is gone: after a crash in between that one is thrown away
        from.remove();
        SubServers.savePlayer(p); // what's saved of them can still have the missile in their hand
        m.rising = Arms.prop(g.level(), NuclearModels.rising(), pad, 4.0F, 3);
        g.level().playSound(null, pad.x, pad.y, pad.z, SoundEvents.FIREWORK_ROCKET_LAUNCH, SoundSource.BLOCKS, 4.0F, 0.5F);
        g.level().playSound(null, pad.x, pad.y, pad.z, SoundEvents.GENERIC_EXPLODE.value(), SoundSource.BLOCKS, 2.0F, 0.6F);
        m.warn();
        if (to.alien()) {
            g.aliens.attackedBy(c, to, "You launched a nuclear missile at them");
        }
        return true;
    }

    private void warn() {
        Planet to = this.galaxy.planet(this.planet);
        String who = this.attackerName();
        this.galaxy.announce(who + " launched a nuclear missile at " + to.name + "! It hits in " + this.left / 20 + " seconds: turrets can shoot it down, a Shield Generator stops it", ChatFormatting.RED);
        ServerPlayer owner = to.owner == null ? null : this.galaxy.server.getPlayerList().getPlayer(to.owner);
        if (owner != null) {
            Galaxy.title(owner, "NUCLEAR MISSILE", "It hits " + to.name + " in " + this.left / 20 + " seconds", ChatFormatting.RED);
            if (this.galaxy.online(owner.getUUID()) == null) {
                owner.sendSystemMessage(Component.literal(who + " launched a nuclear missile at your planet " + to.name + " in " + this.galaxy.name + "! ").withStyle(ChatFormatting.RED)
                    .append(Component.literal("[Go there]").withStyle(s -> s.withColor(ChatFormatting.GREEN).withBold(true)
                        .withClickEvent(new ClickEvent.RunCommand("/solsmod-sub join " + this.galaxy.name)))));
            }
        }
        for (ServerPlayer near : this.galaxy.players()) {
            near.level().playSound(null, near.getX(), near.getY(), near.getZ(), SoundEvents.RAID_HORN.value(), SoundSource.HOSTILE, 60.0F, 1.2F);
        }
    }

    /** The name they show now: a disguise put on or taken off halfway counts too. */
    private String attackerName() {
        ServerPlayer by = this.galaxy.server.getPlayerList().getPlayer(this.attacker);
        Civ c = this.galaxy.civ(this.attacker);
        return by != null && Vanish.is(by) ? "Someone" : c == null ? this.savedName : c.name();
    }

    String target() {
        Planet to = this.galaxy.planet(this.planet);
        return to == null ? "nowhere" : to.name;
    }

    Rig rig() {
        return this.rig;
    }

    // ------------------------------------------------------------------ saving

    CompoundTag save() {
        CompoundTag t = Nuclear.spot(this.planet, this.at);
        t.putString("attacker", this.attacker.toString());
        t.putString("name", this.savedName);
        t.putInt("left", this.left);
        t.putFloat("health", this.rig != null ? this.rig.health : this.health);
        return t;
    }

    static Missile load(Galaxy g, CompoundTag t) {
        UUID attacker = Galaxy.uuid(t.getStringOr("attacker", ""));
        if (attacker == null) {
            return null;
        }
        Missile m = new Missile(g, t.getIntOr("planet", -1), Nuclear.spot(t), attacker, t.getStringOr("name", "?"));
        m.left = Math.clamp(t.getIntOr("left", FLIGHT), 1, FLIGHT);
        m.health = Math.clamp(t.getFloatOr("health", m.health), 1, m.health);
        m.waits = COME_BACK;
        return m;
    }

    // ------------------------------------------------------------------ every tick

    void tick() {
        Planet to = this.galaxy.planet(this.planet);
        if (this.over || to == null || to.destroyed || to.resetting()) {
            this.end();
            return;
        }
        this.climbs();
        if (this.waits > 0) {
            ServerPlayer owner = to.owner == null ? null : this.galaxy.online(to.owner);
            boolean back = to.owner == null || owner != null && !SubServers.waitsForLobby(owner) && owner.connection.hasClientLoaded(); // (aliens are always there)
            this.waits = back ? 0 : this.waits - 1;
            if (this.waits > 0) {
                return;
            }
            this.left = Math.max(this.left, LAST_CHANCE);
            this.warn();
        }
        this.left--;
        ServerLevel level = this.galaxy.level();
        if (this.left < FALL + 100 && this.left % 60 == 0 || this.left == FALL + 99) {
            level.getChunkSource().addTicketWithRadius(TicketType.PORTAL, ChunkPos.containing(BlockPos.containing(this.at)), 5); // also when nobody's there; it runs out by itself
        }
        if (this.left <= FALL) {
            this.fall(level, to);
        }
        if (this.over) {
            return; // shot down just now
        }
        this.alarm(level, to);
        if (this.left % 100 == 0) {
            this.galaxy.changed();
        }
        if (this.left <= 0) {
            this.impact(to);
        }
    }

    /** The missile that took off goes up out of sight, faster and faster. */
    private void climbs() {
        if (this.rising == null) {
            return;
        }
        this.climb = Math.min(this.climb + 0.03, 2.5);
        Vec3 now = this.rising.position().add(0, this.climb, 0);
        ServerLevel level = this.galaxy.level();
        if (this.rising.isRemoved() || now.y > level.getMaxY() + 60) {
            Arms.removeProp(this.rising);
            this.rising = null;
            return;
        }
        this.rising.setPos(now.x, now.y, now.z);
        level.sendParticles(ParticleTypes.FLAME, true, true, now.x, now.y, now.z, 6, 0.25, 0.3, 0.25, 0.03);
        level.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE, true, true, now.x, now.y - 0.5, now.z, 4, 0.4, 0.2, 0.4, 0.02);
    }

    /** Where the ground is by now. Something built high over it doesn't keep the missile up there. */
    private void ground(ServerLevel level, Planet to) {
        int x = (int) Math.floor(this.at.x);
        int z = (int) Math.floor(this.at.z);
        if (level.hasChunk(x >> 4, z >> 4)) {
            int first = to.shape().top(x - to.x(), z - to.z()) + 1;
            int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING, x, z);
            this.at = new Vec3(this.at.x, top <= level.getMinY() ? first : Math.min(top, first + 8), this.at.z);
        }
    }

    private void fall(ServerLevel level, Planet to) {
        if (this.left == FALL) {
            this.ground(level, to);
        }
        Vec3 now = this.at.add(0, this.left * SPEED, 0);
        if (this.rig == null || this.rig.root.isRemoved()) {
            this.rig = null;
            if (!level.isPositionEntityTicking(BlockPos.containing(now.x, Math.min(now.y, level.getMaxY()), now.z))) {
                return;
            }
            this.rig = Rig.place(level, RigType.WARHEAD, now, 0, this.attacker, null);
            this.rig.health = this.health;
            this.rig.missile = this;
            this.rig.root.setXRot(90); // its nose points down
            this.rig.root.addTag(Rig.TEMP); // made again from here, so never load it from disk
            Rig.keep(this.rig.root);
        }
        this.health = this.rig.health;
        this.rig.moveTo(now);
        Vec3 tail = this.rig.position().add(0, RigType.WARHEAD.lift + 2.6, 0);
        level.sendParticles(ParticleTypes.FLAME, true, true, tail.x, tail.y, tail.z, 5, 0.2, 0.4, 0.2, 0.02);
        level.sendParticles(ParticleTypes.CAMPFIRE_COSY_SMOKE, true, true, tail.x, tail.y + 1, tail.z, 3, 0.2, 0.5, 0.2, 0.01);
    }

    /** A red ring and a red light where it hits, and on the screen how far away that is. */
    private void alarm(ServerLevel level, Planet to) {
        if (this.left % 10 != 0) {
            return;
        }
        if (this.bar == null) {
            this.bar = new ServerBossEvent(UUID.randomUUID(), Component.empty(), BossEvent.BossBarColor.RED, BossEvent.BossBarOverlay.PROGRESS);
        }
        int seconds = (this.left + 19) / 20;
        this.bar.setName(Component.literal("Nuclear missile to " + to.name + ": " + seconds + (seconds == 1 ? " second" : " seconds")).withStyle(ChatFormatting.RED));
        this.bar.setProgress(Math.clamp(this.left / (float) FLIGHT, 0.0F, 1.0F));
        for (ServerPlayer p : this.galaxy.server.getPlayerList().getPlayers()) {
            boolean there = p.level() == level && to.contains(p.position());
            if (!there && !(p.level() == level && (p.getUUID().equals(this.attacker) || p.getUUID().equals(to.owner)))) {
                this.bar.removePlayer(p);
                continue;
            }
            this.bar.addPlayer(p);
            if (!there) {
                continue;
            }
            double far = Math.hypot(p.getX() - this.at.x, p.getZ() - this.at.z);
            this.mark(level, p, far);
            if (this.left % 20 == 0 && Rig.under(p) == null) {
                p.sendOverlayMessage(Component.literal(far > DANGER ? "It comes down " + Math.round(far) + " blocks " + Rig.arrow(p, this.at) + " from here: stay away from there"
                    : "It comes down " + Math.round(far) + " blocks " + Rig.arrow(p, this.at) + " from here: run away, or go deep underground").withStyle(far > DANGER ? ChatFormatting.YELLOW : ChatFormatting.RED));
                level.playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.NOTE_BLOCK_BIT.value(), SoundSource.HOSTILE, far > DANGER ? 0.5F : 1.2F, this.left % 40 == 0 ? 0.6F : 0.9F);
            }
        }
    }

    private void mark(ServerLevel level, ServerPlayer p, double far) {
        if (far > 110) {
            return;
        }
        for (int i = 0; i < 32; i++) {
            double a = Math.PI * 2 * (i + (this.left / 10 % 2) * 0.5) / 32;
            double x = this.at.x + Math.cos(a) * CRATER;
            double z = this.at.z + Math.sin(a) * CRATER;
            if (level.hasChunk((int) Math.floor(x) >> 4, (int) Math.floor(z) >> 4)) {
                double y = level.getHeight(Heightmap.Types.MOTION_BLOCKING, (int) Math.floor(x), (int) Math.floor(z));
                level.sendParticles(p, RED, true, true, x, (y <= level.getMinY() ? this.at.y : y) + 0.3, z, 1, 0, 0, 0, 0);
            }
        }
        for (int y = 1; y < 40; y += 2) {
            level.sendParticles(p, RED, true, true, this.at.x, this.at.y + y, this.at.z, 1, 0.05, 0.3, 0.05, 0);
        }
    }

    // ------------------------------------------------------------------ how it ends

    private void impact(Planet to) {
        Civ from = this.galaxy.civ(this.attacker);
        String no = !this.galaxy.nuclear.nukes ? "An op turned nuclear missiles off" : to.owner == null && !(to.alien() && this.galaxy.aliens.on) ? "Nobody lives on " + to.name + " any more"
            : from != null && this.galaxy.empires.bound(from, to) != null ? "There's peace with " + to.name + " now"
            : this.galaxy.shielded(to) ? to.name + " is shielded" : to.generator != null ? "The Shield Generator on " + to.name + " held" : null;
        if (no != null) {
            Vec3 high = this.at.add(0, 20, 0);
            this.galaxy.level().sendParticles(ParticleTypes.END_ROD, true, true, high.x, high.y, high.z, 60, 3, 1, 3, 0.2);
            this.fizzle(no + ": " + this.attackerName() + "'s missile did nothing");
            return;
        }
        this.ground(this.galaxy.level(), to);
        this.end();
        this.galaxy.nuclear.explode(to, this.at, CRATER, this.attacker, RADIATION, FADES);
        this.galaxy.announce(this.attackerName() + "'s nuclear missile hit " + to.name + "! The green fog there is radiation: it's gone in " + Galaxy.minutes(FADES), ChatFormatting.DARK_RED);
        ServerPlayer by = this.galaxy.online(this.attacker);
        if (by != null) {
            this.galaxy.attacked(by, this.at);
        }
    }

    void fizzle(String why) {
        this.end();
        this.galaxy.announce(why, ChatFormatting.GREEN);
    }

    /** Called when its hull is gone. */
    void shotDown() {
        Planet to = this.galaxy.planet(this.planet);
        this.end();
        if (to != null && !to.destroyed) {
            this.galaxy.announce(this.attackerName() + "'s nuclear missile was shot down over " + to.name + ". It's safe!", ChatFormatting.GREEN);
        }
    }

    void end() {
        this.over = true;
        this.hide();
        this.galaxy.nuclear.missiles.remove(this);
        this.galaxy.changed();
    }

    /** Takes away everything that's only there for the looks (what falls is made again if it goes on). */
    void hide() {
        if (this.rig != null) {
            this.health = Math.max(1, this.rig.health);
            this.rig.missile = null;
            if (!this.rig.root.isRemoved()) {
                this.rig.remove();
            }
            this.rig = null;
        }
        if (this.rising != null) {
            Arms.removeProp(this.rising);
            this.rising = null;
        }
        if (this.bar != null) {
            this.bar.removeAllPlayers();
            this.bar = null;
        }
    }
}
