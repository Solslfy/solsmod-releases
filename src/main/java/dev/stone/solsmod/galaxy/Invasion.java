package dev.stone.solsmod.galaxy;

import dev.stone.solsmod.sub.SubServers;
import dev.stone.solsmod.sub.Vanish;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.BossEvent;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.skeleton.Skeleton;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.equipment.trim.ArmorTrim;
import net.minecraft.world.item.equipment.trim.TrimMaterials;
import net.minecraft.world.item.equipment.trim.TrimPatterns;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * One attack on a planet, from a placed beacon to the end. Taking a planet: a fleet over it, troops dropped in pods and
 * fire from orbit, until the attacker has held it for 4 minutes, or the beacon is destroyed, or nobody of theirs is
 * left. Cracking a planet: 90 seconds to shoot the machine down. Since Planet Crackers are ships (`Cracker`), that's the
 * end of what one does out in space: its weapon takes aim, and what hangs over the planet is the weapon's focus.
 * It's saved, so both go on after a restart.
 */
final class Invasion {
    static final int TAKE = 20 * 60 * 4;
    static final int CRACK = 20 * 90;
    /** Ticks without any attacker on the planet before the invasion fails. */
    static final int GIVE_UP = 20 * 60;
    /** After a restart everyone gets this long to come back. */
    static final int COME_BACK = 20 * 60 * 5;
    /** What's at least left of a Planet Cracker's countdown when it goes on after a restart. */
    private static final int LAST_CHANCE = 20 * 30;
    private static final int MOST_TROOPS = 14;
    private static final int WAVES = 4;
    private static final String TROOPER = "solsmod_trooper";
    private static final String TROOPER_OF = "solsmod_trooper=";
    private static final Set<Skeleton> TROOPS = new HashSet<>();

    final Galaxy galaxy;
    final Planet planet;
    final UUID attacker;
    /** For an attacker the galaxy doesn't know (any more). */
    private final String savedName;
    final boolean crack;
    /** The Planet Cracker (`Vessel.id`) that does it, or -1 for a beacon and for the ones of before they were ships. */
    final int ship;
    private final Vec3 at;
    int progress;
    private int wave;
    int absent;
    /** Ticks a Planet Cracker's countdown still waits for the planet's owner after a restart. */
    private int waits;
    private float health;
    private boolean over;
    /** Everyone who fought the invaders, next to the planet's owner. Troops leave other people alone. */
    private final Set<UUID> defenders = new HashSet<>();
    /** Friends among the aliens came to help its owner already (`Aliens.help`). */
    boolean helped;
    /** Who came, and how many of them are still alive: they come back after a restart. */
    People helpers;
    int helping;
    /** Aliens who are losing offered to serve the attacker's empire. */
    private boolean offered;
    private Rig rig;
    private int age;
    private ServerBossEvent bar;
    private final List<Entity> fleet = new ArrayList<>();
    private final List<Pod> pods = new ArrayList<>();
    private final List<Strike> strikes = new ArrayList<>();

    private static final class Pod {
        Entity prop;
        Vec3 pos;
        double ground;
    }

    /** A turbolaser shot from orbit that's on its way: a red light on the ground first, so there's time to run. */
    static final class Strike {
        ServerLevel level;
        Vec3 to;
        int in;
        Entity by;
    }

    private Invasion(Galaxy galaxy, Planet planet, UUID attacker, String savedName, boolean crack, Vec3 at, int ship) {
        this.galaxy = galaxy;
        this.planet = planet;
        this.attacker = attacker;
        this.savedName = savedName;
        this.crack = crack;
        this.at = at;
        this.ship = ship;
        this.health = (crack ? RigType.CRACKER : RigType.BEACON).health;
    }

    // ------------------------------------------------------------------ starting one

    /** Why this player can't attack this planet right now, or null if they can. */
    static String refuse(Galaxy g, ServerPlayer p, Planet planet) {
        if (planet == null) {
            return "Use it on someone else's planet";
        }
        if (planet.owner == null && !planet.alien()) {
            return "Nobody lives on " + planet.name + " any more";
        }
        if (planet.alien() && !g.aliens.on) {
            return "The " + planet.aliens.title + " are away: an op turned the aliens off here";
        }
        if (p.getUUID().equals(planet.owner)) {
            return planet.name + " is already yours";
        }
        String bound = g.empires.bound(g.civ(p), planet);
        if (bound != null) {
            return bound;
        }
        if (g.shielded(planet)) {
            return planet.name + " is shielded: " + g.ownerName(planet) + " is new here";
        }
        if (g.invasionOf(planet) != null) {
            return planet.name + " is already under attack";
        }
        if (planet.generator != null) {
            return "A Shield Generator protects " + planet.name + ": shoot it down first";
        }
        if (!g.offlineRaids && planet.owner != null && (g.online(planet.owner) == null || Vanish.is(g.online(planet.owner)))) {
            return g.ownerName(planet) + " isn't here: you can only attack while they are";
        }
        return null;
    }

    /** The name they show now: a disguise put on or taken off halfway counts too. */
    private String attackerName() {
        return this.galaxy.actor(this.attacker, this.savedName);
    }

    static void start(Galaxy g, ServerPlayer p, Planet planet, Vec3 at) {
        Civ c = g.civ(p);
        unshield(g, c);
        Invasion i = begin(g, new Invasion(g, planet, p.getUUID(), c.realName, false, at, -1));
        String who = i.attackerName();
        g.announce(who + "'s fleet is invading " + planet.name + "!", ChatFormatting.RED);
        warn(g, planet, "INVASION", who + " is taking " + planet.name + ". Destroy the beacon!", who + " is invading your planet " + planet.name);
        if (planet.alien()) {
            g.aliens.attackedBy(c, planet, "You're invading them");
            Galaxy.say(p, "Beat the " + planet.aliens.title + "' guards: they shoot at your beacon, and time stands still while they're next to it", ChatFormatting.YELLOW);
        }
        g.empires.threatened(i);
    }

    /** The weapon of a Planet Cracker is charged and takes aim at this planet: the last 90 seconds. */
    static void crack(Galaxy g, Civ by, Planet planet, Cracker ship) {
        Invasion i = begin(g, new Invasion(g, planet, by.id, by.realName, true, new Vec3(planet.x() + 0.5, planet.spawn().getY() + 34, planet.z() + 0.5), ship.id));
        g.announce(ship.title() + " takes aim at " + planet.name + "! 90 seconds to shoot down its focus over the planet.", ChatFormatting.RED);
        warn(g, planet, "PLANET CRACKER", "Shoot down its focus over " + planet.name + " or it's gone", ship.title() + " is destroying your planet " + planet.name);
        if (planet.alien()) { // (they mind since it began to charge)
            ship.tellCrew("Stay with the ship: over a planet of the " + planet.aliens.title + " the countdown only goes on while someone of the crew is there, and it's over when nobody is for a minute. Their guards shoot at the focus over the planet when they see one of you", ChatFormatting.YELLOW);
        }
        g.empires.threatened(i);
    }

    /** Whoever attacks can be attacked. */
    static void unshield(Galaxy g, Civ c) {
        if (c != null && c.shield > 0) {
            c.shield = 0;
            g.changed();
            ServerPlayer p = g.online(c.id);
            if (p != null) {
                Galaxy.say(p, "Your own planet's shield is down: whoever attacks can be attacked", ChatFormatting.YELLOW);
            }
        }
    }

    /** Tells whoever lives there, wherever on the server they are. */
    static void warn(Galaxy g, Planet planet, String big, String small, String chat) {
        ServerPlayer owner = planet.owner == null ? null : g.server.getPlayerList().getPlayer(planet.owner);
        if (owner != null) {
            Galaxy.title(owner, big, small, ChatFormatting.RED);
            if (g.online(owner.getUUID()) == null) {
                owner.sendSystemMessage(Component.literal(chat + " in " + g.name + "! ").withStyle(ChatFormatting.RED)
                    .append(Component.literal("[Defend it]").withStyle(s -> s.withColor(ChatFormatting.GREEN).withBold(true)
                        .withClickEvent(new ClickEvent.RunCommand("/solsmod-sub join " + g.name)))));
            }
        }
    }

    private static Invasion begin(Galaxy g, Invasion i) {
        g.invasions.add(i);
        g.changed();
        g.save(true);
        for (ServerPlayer near : g.players()) {
            near.level().playSound(null, near.getX(), near.getY(), near.getZ(), SoundEvents.RAID_HORN.value(), SoundSource.HOSTILE, 60.0F, 0.6F);
            near.level().playSound(null, near.getX(), near.getY(), near.getZ(), SoundEvents.WITHER_SPAWN, SoundSource.HOSTILE, 0.5F, 0.5F);
        }
        return i;
    }

    // ------------------------------------------------------------------ saving

    int waits() {
        return this.waits;
    }

    void waitAtMost(int ticks) {
        this.waits = Math.min(this.waits, ticks);
    }

    CompoundTag save() {
        CompoundTag t = new CompoundTag();
        t.putInt("planet", this.planet.id);
        t.putString("attacker", this.attacker.toString());
        t.putString("name", this.savedName);
        t.putBoolean("crack", this.crack);
        t.putInt("ship", this.ship);
        t.putDouble("x", this.at.x);
        t.putDouble("y", this.at.y);
        t.putDouble("z", this.at.z);
        t.putInt("progress", this.progress);
        t.putInt("wave", this.wave);
        t.putFloat("health", this.rig != null ? this.rig.health : this.health);
        t.putBoolean("helped", this.helped);
        if (this.helpers != null) {
            t.putString("helpers", this.helpers.name());
            t.putInt("helping", this.helping);
        }
        t.putString("defenders", String.join(",", this.defenders.stream().map(UUID::toString).toList()));
        return t;
    }

    static Invasion load(Galaxy g, CompoundTag t) {
        Planet planet = g.planet(t.getIntOr("planet", -1));
        UUID attacker = Galaxy.uuid(t.getStringOr("attacker", ""));
        if (planet == null || planet.destroyed || attacker == null) {
            return null;
        }
        Invasion i = new Invasion(g, planet, attacker, t.getStringOr("name", "?"), t.getBooleanOr("crack", false),
            new Vec3(t.getDoubleOr("x", 0), t.getDoubleOr("y", 0), t.getDoubleOr("z", 0)), t.getIntOr("ship", -1));
        i.progress = t.getIntOr("progress", 0);
        i.wave = t.getIntOr("wave", 0);
        i.health = t.getFloatOr("health", i.health);
        i.helped = t.getBooleanOr("helped", false);
        i.helpers = People.byName(t.getStringOr("helpers", ""));
        i.helping = i.helpers == null ? 0 : Math.clamp(t.getIntOr("helping", 0), 0, Aliens.HELPERS);
        i.absent = GIVE_UP - COME_BACK;
        i.waits = i.crack ? COME_BACK : 0;
        for (String s : t.getStringOr("defenders", "").split(",")) {
            UUID id = Galaxy.uuid(s);
            if (id != null) {
                i.defenders.add(id);
            }
        }
        return i;
    }

    // ------------------------------------------------------------------ every tick

    private ServerLevel level() {
        return this.galaxy.level();
    }

    void tick() {
        if (this.over || this.planet.destroyed) {
            this.end();
            return;
        }
        this.age++;
        ServerLevel level = this.level();
        boolean loaded = level.isPositionEntityTicking(BlockPos.containing(this.at));
        if (loaded && (this.rig == null || this.rig.root.isRemoved())) {
            this.rig = Rig.place(level, this.crack ? RigType.CRACKER : RigType.BEACON, this.at, 0, this.attacker, null);
            this.rig.health = this.health;
            this.rig.invasion = this;
            this.rig.root.addTag(Rig.TEMP); // made again from here, so never load it from disk
            Rig.keep(this.rig.root);
        }
        if (this.rig != null) {
            this.health = this.rig.health;
        }
        if (this.crack) {
            this.tickCrack(level, loaded);
        } else {
            this.tickTake(level, loaded);
        }
        if (this.over) {
            return;
        }
        this.showBar();
        for (Strike s : List.copyOf(this.strikes)) {
            if (tickStrike(s)) {
                this.strikes.remove(s);
            }
        }
        if (this.age % 100 == 0) {
            this.galaxy.changed();
        }
    }

    /** Is this player here? Logging in goes through the galaxy on the way to the lobby: that's not being back yet. */
    static boolean back(Galaxy g, UUID who) {
        ServerPlayer p = g.online(who);
        return p != null && !SubServers.waitsForLobby(p) && p.connection.hasClientLoaded();
    }

    private void tickCrack(ServerLevel level, boolean loaded) {
        if (this.ship >= 0 && this.galaxy.vessels.cracker(this.ship) == null) {
            this.callOff(); // (it tells everyone itself when it's destroyed)
            return;
        }
        if (!this.galaxy.cracking && this.ship < 0) { // (a ship calls it off itself)
            this.fail("An op stopped the Planet Cracker over " + this.planet.name + ". It's safe");
            return;
        }
        if (!this.galaxy.cracking) {
            return;
        }
        if (loaded && this.age % 4 == 0) {
            DustParticleOptions dust = new DustParticleOptions(0xFF5010, 3.0F);
            double top = this.planet.spawn().getY();
            for (double y = this.at.y; y > top; y -= 1.5) {
                level.sendParticles(dust, true, true, this.at.x, y, this.at.z, 1, 0.15, 0.2, 0.15, 0);
            }
            level.sendParticles(ParticleTypes.LAVA, true, true, this.at.x, top, this.at.z, 6, 1.5, 0.3, 1.5, 0);
        }
        if (this.planet.alien()) {
            this.waits = 0; // its guards are always there
            Cracker by = this.galaxy.vessels.cracker(this.ship);
            if (!loaded && (by == null || !by.manned())) { // nobody's near enough for them to do anything about it
                if (++this.absent >= GIVE_UP) {
                    this.fail("Nobody stayed near the Planet Cracker over " + this.planet.name + (by == null ? ": it's gone" : ": the shot is off"));
                }
                return;
            }
            this.absent = 0;
        }
        if (this.waits > 0) {
            this.waits = back(this.galaxy, this.planet.owner) ? 0 : this.waits - 1;
            if (this.waits > 0) {
                return;
            }
            this.progress = Math.min(this.progress, CRACK - LAST_CHANCE);
            this.galaxy.announce("The Planet Cracker over " + this.planet.name + " goes on: " + (CRACK - this.progress) / 20 + " seconds to shoot it down!", ChatFormatting.RED);
        }
        this.progress++;
        int left = (CRACK - this.progress) / 20;
        if (this.progress % 20 == 0 && (left % 10 == 0 || left < 10)) {
            for (ServerPlayer p : this.there()) {
                level.playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.WARDEN_HEARTBEAT, SoundSource.HOSTILE, 2.0F, left < 10 ? 1.4F : 0.7F);
            }
        }
        if (this.progress >= CRACK) {
            this.end();
            this.galaxy.destroy(this.planet, this.attacker, this.attackerName(), this.ship);
            Cracker by = this.galaxy.vessels.cracker(this.ship);
            if (by != null) {
                by.shot(this.planet);
            }
        }
    }

    private void tickTake(ServerLevel level, boolean loaded) {
        List<ServerPlayer> there = this.there();
        boolean attackerHere = there.stream().anyMatch(p -> p.getUUID().equals(this.attacker) && p.isAlive() && !p.isSpectator());
        List<Skeleton> troops = this.troops();
        if (attackerHere || !troops.isEmpty()) {
            this.absent = Math.min(this.absent, 0);
            boolean contested = there.stream().anyMatch(p -> this.defends(p) && p.isAlive() && p.position().distanceTo(this.at) < 9)
                || Fighter.on(this.planet).stream().anyMatch(f -> f.fights(this.attacker) && f.mob.position().distanceTo(this.at) < 9);
            if (!contested && loaded) {
                this.progress++;
            }
        } else if (++this.absent >= GIVE_UP) {
            this.fail("Nobody of " + this.attackerName() + "'s was left on " + this.planet.name);
            return;
        }
        if (loaded) {
            this.tickFleet(level);
            if (this.wave < WAVES && this.age > 60 && this.progress >= this.wave * TAKE / WAVES) {
                this.wave++;
                this.dropWave(level, troops.size());
            }
            if (this.age % 260 == 130) {
                this.bombard(level, there);
            }
            if (this.age % 5 == 0) {
                troops.forEach(t -> this.command(level, t, there));
            }
            if (this.age % 10 == 0) {
                DustParticleOptions dust = new DustParticleOptions(Arms.RED, 2.5F);
                for (double y = 6; y < 60; y += 2) {
                    level.sendParticles(dust, true, true, this.at.x, this.at.y + y, this.at.z, 1, 0.1, 0.4, 0.1, 0);
                }
            }
            if (this.age % 160 == 0) {
                level.playSound(null, this.at.x, this.at.y + 20, this.at.z, SoundEvents.BEACON_AMBIENT, SoundSource.HOSTILE, 6.0F, 0.5F);
            }
        }
        if (!this.offered && this.planet.alien() && this.losing()) {
            this.offered = true;
            this.galaxy.empires.offer(this);
        }
        if (this.progress >= TAKE) {
            this.end();
            this.galaxy.conquered(this.planet, this.attacker, this.attackerName());
        }
    }

    private List<ServerPlayer> there() {
        return this.galaxy.playersOn(this.planet);
    }

    private boolean defends(ServerPlayer p) {
        return !p.isCreative() && !p.isSpectator() && this.defends(p.getUUID());
    }

    boolean defends(UUID who) {
        return !who.equals(this.attacker) && (who.equals(this.planet.owner) || this.defenders.contains(who));
    }

    Set<UUID> defenders() {
        return Set.copyOf(this.defenders);
    }

    /** Where its beacon stands, or its Planet Cracker hangs. */
    Vec3 where() {
        return this.at;
    }

    /** Aliens give in once their guards are beaten and half the time is over. */
    boolean losing() {
        return !this.crack && this.progress >= TAKE / 2 && this.galaxy.aliens.guards(this.planet) == 0;
    }

    /** It ends without a winner: the two agreed. */
    void settle(String why) {
        String over = why + ": " + this.attackerName() + "'s attack is over";
        Cracker by = this.galaxy.vessels.cracker(this.ship);
        this.end();
        if (by != null) {
            by.callOff(over, false); // (it says so)
        } else {
            this.galaxy.announce(over, ChatFormatting.GREEN);
        }
    }

    /** Someone shot the invaders: from now on the troops shoot back. */
    void attackedBy(Entity by) {
        if (by instanceof ServerPlayer p && !p.getUUID().equals(this.attacker)) {
            this.defenders.add(p.getUUID());
        }
    }

    void beaconDestroyed() {
        this.rig = null;
        if (this.planet.alien()) {
            this.galaxy.aliens.saved(this);
        }
        Cracker by = this.galaxy.vessels.cracker(this.ship);
        this.fail(!this.crack ? "The invasion beacon on " + this.planet.name + " was destroyed"
            : by != null ? "The focus of " + by.title() + " over " + this.planet.name + " was shot down. It's safe!" : "The Planet Cracker over " + this.planet.name + " was shot down. It's safe!");
        if (by != null) {
            by.missed();
        }
    }

    /** It ends without a shot, and whoever does this says why. */
    void callOff() {
        this.end();
    }

    private void fail(String why) {
        this.end();
        this.galaxy.announce(why + (this.crack ? "" : ": " + this.attackerName() + "'s invasion failed!"), ChatFormatting.GREEN);
        for (ServerPlayer p : this.there()) {
            p.level().playSound(null, p.blockPosition(), SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, SoundSource.PLAYERS, 1.0F, 1.0F);
        }
    }

    private void end() {
        this.over = true;
        this.galaxy.invasions.remove(this);
        this.galaxy.aliens.attackOver(this);
        this.troops().forEach(t -> {
            this.level().sendParticles(ParticleTypes.CLOUD, t.getX(), t.getY(1), t.getZ(), 10, 0.3, 0.6, 0.3, 0.02);
            t.discard();
        });
        this.hide();
        this.galaxy.changed();
        this.galaxy.save(true);
    }

    /** Takes away everything that's only there for the looks (it's made again if the invasion goes on). */
    void hide() {
        if (this.rig != null) {
            this.health = this.rig.health;
            this.rig.remove();
            this.rig = null;
        }
        this.fleet.forEach(Arms::removeProp);
        this.fleet.clear();
        this.pods.forEach(p -> Arms.removeProp(p.prop));
        this.pods.clear();
        if (this.bar != null) {
            this.bar.removeAllPlayers();
            this.bar = null;
        }
    }

    private void showBar() {
        if (this.bar == null) {
            this.bar = new ServerBossEvent(UUID.randomUUID(), Component.empty(), BossEvent.BossBarColor.RED, BossEvent.BossBarOverlay.NOTCHED_10);
            this.bar.setDarkenScreen(true);
        }
        if (this.age % 10 != 1) {
            return;
        }
        int left = ((this.crack ? CRACK : TAKE) - this.progress) / 20;
        String time = left / 60 + ":" + (left % 60 < 10 ? "0" : "") + left % 60;
        this.bar.setName(Component.literal(this.crack ? "Planet Cracker over " + this.planet.name + ": shoot down its focus! " + (this.waits > 0 ? "(waiting for " + this.galaxy.ownerName(this.planet) + " after the restart)" : time)
            : this.attackerName() + " is invading " + this.planet.name + ": " + (this.absent > 0 ? "no attackers left, over in " + (GIVE_UP - this.absent) / 20 + "s" : time)).withStyle(ChatFormatting.RED));
        this.bar.setProgress(Math.clamp(this.progress / (float) (this.crack ? CRACK : TAKE), 0.0F, 1.0F));
        for (ServerPlayer p : this.galaxy.server.getPlayerList().getPlayers()) {
            boolean sees = p.level() == this.level() && (this.planet.contains(p.position()) || p.getUUID().equals(this.attacker) || p.getUUID().equals(this.planet.owner));
            if (sees) {
                this.bar.addPlayer(p);
            } else {
                this.bar.removePlayer(p);
            }
        }
    }

    // ------------------------------------------------------------------ the fleet

    private void tickFleet(ServerLevel level) {
        double y = this.planet.spawn().getY() + 58;
        double[][] spots = {{0, 0, 14}, {-44, 7, -22}, {44, 10, -26}};
        if (this.fleet.isEmpty() || this.fleet.stream().anyMatch(Entity::isRemoved)) {
            this.fleet.forEach(Arms::removeProp);
            this.fleet.clear();
            boolean arriving = this.progress < 100;
            for (double[] s : spots) {
                // they come out of space in one long glide
                Display ship = (Display) Arms.prop(level, Models.cruiser(), new Vec3(this.planet.x() + s[0], y + s[1] + (arriving ? 30 : 0), this.planet.z() + s[2] - (arriving ? 60 : 0)), 8.0F, 59);
                this.fleet.add(ship);
            }
            this.age = arriving ? 0 : this.age;
            return;
        }
        if (this.age == 5) {
            for (int i = 0; i < spots.length; i++) {
                this.fleet.get(i).setPos(this.planet.x() + spots[i][0], y + spots[i][1], this.planet.z() + spots[i][2]);
            }
        }
    }

    private void dropWave(ServerLevel level, int alive) {
        RandomSource r = level.getRandom();
        int drop = Math.min(3, (MOST_TROOPS - alive + 1) / 2);
        for (int i = 0; i < drop; i++) {
            double a = r.nextDouble() * Math.PI * 2;
            double d = 5 + r.nextDouble() * 9;
            int x = (int) Math.floor(this.at.x + Math.cos(a) * d);
            int z = (int) Math.floor(this.at.z + Math.sin(a) * d);
            int ground = this.galaxy.ground(x, z, this.at.y).getY(); // (through a roof that's high over the beacon)
            if (ground <= level.getMinY() + 1) {
                x = (int) Math.floor(this.at.x) + 2; // over the edge: next to the beacon instead
                z = (int) Math.floor(this.at.z);
                ground = this.galaxy.ground(x, z, this.at.y).getY();
            }
            Pod pod = new Pod();
            pod.ground = ground;
            pod.pos = new Vec3(x + 0.5, ground + 52 + i * 8, z + 0.5);
            pod.prop = Arms.prop(level, Models.pod(), pod.pos, 4.0F, 2);
            this.pods.add(pod);
        }
        for (ServerPlayer p : this.there()) {
            p.sendOverlayMessage(Component.literal("Drop pods incoming!").withStyle(ChatFormatting.RED));
            level.playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.RAID_HORN.value(), SoundSource.HOSTILE, 30.0F, 0.8F);
        }
    }

    private void tickPods(ServerLevel level) {
        for (Pod pod : List.copyOf(this.pods)) {
            pod.pos = pod.pos.add(0, -1.6, 0);
            level.sendParticles(ParticleTypes.FLAME, true, true, pod.pos.x, pod.pos.y + 3, pod.pos.z, 6, 0.3, 0.6, 0.3, 0.02);
            if (pod.pos.y > pod.ground) {
                pod.prop.setPos(pod.pos.x, pod.pos.y, pod.pos.z);
                continue;
            }
            this.pods.remove(pod);
            Arms.removeProp(pod.prop);
            level.explode(null, pod.pos.x, pod.ground + 0.2, pod.pos.z, 1.5F, net.minecraft.world.level.Level.ExplosionInteraction.NONE);
            level.sendParticles(ParticleTypes.CAMPFIRE_SIGNAL_SMOKE, true, true, pod.pos.x, pod.ground + 0.5, pod.pos.z, 12, 0.8, 0.4, 0.8, 0.02);
            this.trooper(level, pod.pos.x - 0.6, pod.ground, pod.pos.z);
            this.trooper(level, pod.pos.x + 0.6, pod.ground, pod.pos.z);
        }
    }

    /** The fleet fires at a defender on the planet, or somewhere around the beacon. */
    private void bombard(ServerLevel level, List<ServerPlayer> there) {
        RandomSource r = level.getRandom();
        List<ServerPlayer> targets = there.stream().filter(p -> this.defends(p) && p.isAlive()).toList();
        Vec3 around = targets.isEmpty() ? this.at : targets.get(r.nextInt(targets.size())).position();
        for (int i = 0; i < 3; i++) {
            Vec3 to = around.add(r.nextGaussian() * 9, 0, r.nextGaussian() * 9);
            if (to.distanceTo(this.at) > 9) { // not on their own beacon
                this.strikes.add(strike(level, to, 40 + i * 12, null));
            }
        }
    }

    // ------------------------------------------------------------------ fire from orbit (also the Bombardment Beacon's)

    private static final List<Strike> CALLED = new ArrayList<>();

    static Strike strike(ServerLevel level, Vec3 near, int in, Entity by) {
        Strike s = new Strike();
        s.level = level;
        int x = (int) Math.floor(near.x);
        int z = (int) Math.floor(near.z);
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
        s.to = new Vec3(x + 0.5, y <= level.getMinY() + 1 ? near.y : y, z + 0.5);
        s.in = in;
        s.by = by;
        return s;
    }

    static void call(ServerPlayer p, Vec3 at) {
        RandomSource r = p.level().getRandom();
        for (int i = 0; i < 5; i++) {
            Vec3 to = i == 0 ? at : at.add(r.nextGaussian() * 3.5, 0, r.nextGaussian() * 3.5);
            CALLED.add(strike(p.level(), to, 50 + i * 9, p));
        }
    }

    /** True when it's over. */
    private static boolean tickStrike(Strike s) {
        s.in--;
        if (s.in > 0) {
            if (s.in % 4 == 0) {
                DustParticleOptions dust = new DustParticleOptions(Arms.RED, 1.6F);
                for (int i = 0; i < 10; i++) {
                    double a = Math.PI / 5 * i;
                    s.level.sendParticles(dust, true, true, s.to.x + Math.cos(a) * 2.5, s.to.y + 0.2, s.to.z + Math.sin(a) * 2.5, 1, 0, 0, 0, 0);
                }
                s.level.playSound(null, s.to.x, s.to.y, s.to.z, SoundEvents.NOTE_BLOCK_BASS.value(), SoundSource.HOSTILE, 1.5F, 2.0F);
            }
            return false;
        }
        if (!s.level.isPositionEntityTicking(BlockPos.containing(s.to))) {
            return true;
        }
        DustParticleOptions beam = new DustParticleOptions(Arms.GREEN, 3.5F);
        for (double y = 0; y < 70; y += 1.2) {
            s.level.sendParticles(beam, true, true, s.to.x, s.to.y + y, s.to.z, 1, 0.08, 0.2, 0.08, 0);
        }
        s.level.playSound(null, s.to.x, s.to.y, s.to.z, SoundEvents.WARDEN_SONIC_BOOM, SoundSource.HOSTILE, 5.0F, 0.7F);
        Arms.explode(s.level, s.by, s.to.add(0, 0.4, 0), 3.2F, true);
        return true;
    }

    static void tickCalled() {
        CALLED.removeIf(Invasion::tickStrike);
        for (Galaxy g : Galaxy.all()) {
            g.invasions.forEach(i -> {
                if (!i.pods.isEmpty()) {
                    i.tickPods(g.level());
                }
            });
        }
    }

    // ------------------------------------------------------------------ troops

    static boolean isTrooper(Entity e) {
        return e.entityTags().contains(TROOPER);
    }

    /** A trooper's shots go past its own side: other troopers, whoever sent them and their beacon. */
    static boolean friendly(Entity shooter, Entity target) {
        if (!isTrooper(shooter)) {
            return false;
        }
        Rig rig = Rig.of(target);
        if (isTrooper(target) || rig != null && rig.invasion != null || Aliens.folk(target) != null) {
            return true;
        }
        Galaxy g = Galaxy.of(shooter.level());
        Fighter f = Fighter.of(target);
        if (g != null && f != null) {
            UUID by = sentBy(g, shooter);
            return by == null || !f.fights(by);
        }
        Entity who = rig != null ? rig.pilot() : target;
        return g != null && who != null && g.invasions.stream().anyMatch(i -> shooter.entityTags().contains(TROOPER_OF + i.planet.id) && who.getUUID().equals(i.attacker));
    }

    /** Whose trooper this is, or null when its invasion is over. */
    static UUID sentBy(Galaxy g, Entity trooper) {
        return g.invasions.stream().filter(i -> trooper.entityTags().contains(TROOPER_OF + i.planet.id)).map(i -> i.attacker).findFirst().orElse(null);
    }

    List<Skeleton> troops() {
        return TROOPS.stream().filter(t -> t.isAlive() && !t.isRemoved() && t.entityTags().contains(TROOPER_OF + this.planet.id) && t.level() == this.level()).toList();
    }

    /** A soldier in black plate with a red trim. A vanilla skeleton underneath, with none of its own ideas. */
    private void trooper(ServerLevel level, double x, double y, double z) {
        Skeleton t = EntityTypes.SKELETON.create(level, EntitySpawnReason.MOB_SUMMONED);
        t.snapTo(x, y, z, level.getRandom().nextFloat() * 360, 0);
        t.addTag(TROOPER);
        t.addTag(TROOPER_OF + this.planet.id);
        t.setPersistenceRequired();
        t.setSilent(true);
        t.setCanPickUpLoot(false);
        var registries = level.registryAccess();
        ArmorTrim trim = new ArmorTrim(registries.lookupOrThrow(Registries.TRIM_MATERIAL).getOrThrow(TrimMaterials.REDSTONE),
            registries.lookupOrThrow(Registries.TRIM_PATTERN).getOrThrow(TrimPatterns.SILENCE));
        Object[][] worn = {{EquipmentSlot.HEAD, Items.NETHERITE_HELMET}, {EquipmentSlot.CHEST, Items.NETHERITE_CHESTPLATE}, {EquipmentSlot.LEGS, Items.NETHERITE_LEGGINGS}, {EquipmentSlot.FEET, Items.NETHERITE_BOOTS}};
        for (Object[] w : worn) {
            ItemStack s = new ItemStack((net.minecraft.world.item.Item) w[1]);
            s.set(DataComponents.TRIM, trim);
            s.set(DataComponents.ATTRIBUTE_MODIFIERS, net.minecraft.world.item.component.ItemAttributeModifiers.EMPTY); // looks heavy; its health below is what counts
            t.setItemSlot((EquipmentSlot) w[0], s);
        }
        ItemStack gun = Gear.RIFLE.stack();
        gun.set(DataComponents.ITEM_MODEL, net.minecraft.resources.Identifier.fromNamespaceAndPath("solsmod", "galaxy/trooper_rifle"));
        t.setItemSlot(EquipmentSlot.MAINHAND, gun);
        for (EquipmentSlot slot : EquipmentSlot.values()) {
            t.setDropChance(slot, 0.0F);
        }
        t.getAttribute(Attributes.MAX_HEALTH).setBaseValue(36);
        t.getAttribute(Attributes.MOVEMENT_SPEED).setBaseValue(0.27);
        t.getAttribute(Attributes.FOLLOW_RANGE).setBaseValue(48);
        t.getAttribute(Attributes.ARMOR).setBaseValue(6);
        t.setHealth(36);
        t.setCustomName(Component.literal(this.attackerName() + "'s trooper").withStyle(ChatFormatting.RED));
        t.removeAllGoals(g -> true);
        TROOPS.add(t);
        level.addFreshEntity(t);
    }

    static void trooperLoaded(Entity e) {
        if (!(e instanceof Skeleton t) || !isTrooper(e) || TROOPS.contains(t)) {
            return;
        }
        Galaxy g = Galaxy.of(e.level());
        boolean wanted = g != null && g.invasions.stream().anyMatch(i -> !i.crack && e.entityTags().contains(TROOPER_OF + i.planet.id));
        if (!wanted) {
            e.level().getServer().schedule(new net.minecraft.server.TickTask(0, e::discard)); // its invasion ended while it wasn't loaded
            return;
        }
        t.removeAllGoals(goal -> true);
        TROOPS.add(t);
    }

    static void trooperUnloaded(Entity e) {
        TROOPS.remove(e);
    }

    static void clearAll() {
        TROOPS.clear();
        CALLED.clear();
    }

    /** What the soldier does now: shoot a defender it sees, go after one it doesn't, or guard the beacon. */
    private void command(ServerLevel level, Mob t, List<ServerPlayer> there) {
        LivingEntity target = null;
        double best = Double.MAX_VALUE;
        for (Fighter f : Fighter.on(this.planet)) {
            double d = f.mob.distanceToSqr(t) * (t.hasLineOfSight(f.mob) ? 1 : 6);
            if (d < best && d < 48 * 48 * 6 && f.mob.isAlive() && f.fights(this.attacker)) {
                best = d;
                target = f.mob;
            }
        }
        for (ServerPlayer p : there) {
            double d = p.distanceToSqr(t) * (t.hasLineOfSight(p) ? 1 : 6);
            if (this.defends(p) && p.isAlive() && d < best) {
                best = d;
                target = p;
            }
        }
        Vec3 eye = t.getEyePosition();
        Rig turret = null;
        if (target == null || !t.hasLineOfSight(target)) {
            for (Rig r : Rig.all()) {
                if (r.type == RigType.TURRET && r.root.level() == level && r.middle().distanceTo(eye) < 24 && Arms.clear(level, eye, r.middle(), t)) {
                    turret = r;
                }
            }
        }
        Vec3 aim = turret != null ? turret.middle() : target != null && t.hasLineOfSight(target) ? target.getEyePosition().subtract(0, 0.35, 0) : null;
        t.setAggressive(aim != null);
        boolean fires = aim != null && aim.distanceTo(eye) < 30;
        if (aim != null) {
            t.getLookControl().setLookAt(aim.x, aim.y, aim.z, 60, 60);
        }
        if (fires) {
            if (aim.distanceTo(eye) < 13) {
                t.getNavigation().stop();
            }
            if ((this.age / 5 + t.getId()) % 5 == 0) {
                Vec3 dir = Arms.spread(aim.subtract(eye).normalize(), 0.045, level.getRandom());
                Arms.shoot(level, t, eye, eye.add(dir.scale(0.9)).add(0, -0.25, 0), dir, 40, 3, Arms.RED);
                level.playSound(null, eye.x, eye.y, eye.z, SoundEvents.FIREWORK_ROCKET_BLAST, SoundSource.HOSTILE, 1.2F, 1.8F);
                t.swing(net.minecraft.world.InteractionHand.MAIN_HAND);
            }
        }
        if (this.age % 20 == 0 && (!fires || aim.distanceTo(eye) > 14)) {
            Vec3 go = target != null ? target.position() : turret != null ? turret.position() : this.at.add(level.getRandom().nextGaussian() * 7, 0, level.getRandom().nextGaussian() * 7);
            if (target != null || t.getNavigation().isDone()) {
                t.getNavigation().moveTo(go.x, go.y, go.z, 1.1);
            }
        }
        // off the edge of the planet: back to the beacon
        if (t.getY() < Planet.CENTER_Y - this.planet.radius - 8) {
            t.teleportTo(this.at.x + 1.5, this.at.y + 0.5, this.at.z);
            t.resetFallDistance();
        }
    }

    /** Someone hurt a soldier. */
    static void trooperHurt(LivingEntity t, Entity by) {
        Galaxy g = Galaxy.of(t.level());
        if (g != null) {
            g.invasions.stream().filter(i -> t.entityTags().contains(TROOPER_OF + i.planet.id)).forEach(i -> i.attackedBy(by));
        }
    }
}
