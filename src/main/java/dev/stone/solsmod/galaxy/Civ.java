package dev.stone.solsmod.galaxy;

import dev.stone.solsmod.sub.Disguise;
import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;

/** One player's civilization in a galaxy. */
final class Civ {
    final UUID id;
    /** Their account's name. Only for ops and finding them: everyone else reads {@link #name()}. */
    String realName;
    Age age = Age.BASIC;
    /** The id of the planet they live and respawn on, or -1 when they need a new one. */
    int home = -1;
    /** Ticks of playing left in which nobody can land on or invade their home. */
    int shield;
    /** How much playing the shield was for when they got it (in ticks), or 0 when an op gave them their own time. */
    int shieldFull;
    /** An op gave them a shield that nothing takes down but an op. A rank can give it too ({@link Galaxy#forever}). */
    boolean forever;
    /** Do they know that their shield is always on? They're told when that changes, also after being away. */
    boolean toldForever;
    /** They lost everything, or gave up: they start over as soon as they're here and their planet is ready. */
    boolean startOver;
    /** They gave up: the planet that's made like new for them to start over on, or -1. */
    int again = -1;
    /** What they had when they gave up is already gone. Not saved: after a crash their old things may be back. */
    boolean wiped;
    /** How many times they started over: a ship in space from before that isn't theirs any more. */
    int lives;
    /** Players who can visit through the shield and whom the turrets leave alone. */
    final Set<UUID> friends = new LinkedHashSet<>();
    /** The friends who may also choose who else can visit. */
    final Set<UUID> helpers = new LinkedHashSet<>();
    /** Anyone may visit: the shield lets them through (they still can't touch anything while it's up) and turrets leave them alone. */
    boolean open;
    /** The kits they bought (`Kit.id()`), and when they can take each again (milliseconds since 1970). They stay when they start over. */
    final java.util.Map<String, Long> kits = new java.util.LinkedHashMap<>();
    /** The planet their ship points them to, or -1. */
    int course = -1;
    /** They've been in space: from then on the workshop builds them ships that go anywhere. */
    boolean program;
    /** The ship they were flying when they left (its type, fuel and health), or null. */
    CompoundTag flying;
    /** The Planet Cracker or wreck they're in (`Vessel.id`), or -1: after a restart they may stay there. */
    int aboard = -1;
    /** The wreck or Planet Cracker their ship points them to, or -1. */
    int seek = -1;
    /** What each alien people they've met thinks of them. */
    final Map<People, Standing> standings = new EnumMap<>(People.class);
    /** The empire they founded, or null. */
    Empire empire;
    /** Whose vassal they are, or null, and how many ticks of playing they still have to stay after giving in to an invasion. */
    UUID lord;
    int sworn;
    /** Ticks of playing since their lord's last tribute. */
    int served;
    /** The planet they were on a moment ago, to say it when they get to another one. Not saved. */
    int seen = -1;

    Civ(UUID id, String realName) {
        this.id = id;
        this.realName = realName;
    }

    /** The name everyone in the galaxy knows them by: their disguise while they have one, also when they're offline or elsewhere. */
    String name() {
        String disguise = Disguise.nameOf(this.id);
        return disguise != null ? disguise : this.realName;
    }

    CompoundTag save() {
        CompoundTag t = new CompoundTag();
        t.putString("id", this.id.toString());
        t.putString("name", this.realName);
        t.putInt("age", this.age.number());
        t.putString("age_name", this.age.name());
        t.putInt("home", this.home);
        t.putInt("shield", this.shield);
        t.putInt("shield_full", this.shieldFull);
        t.putBoolean("shield_forever", this.forever);
        t.putBoolean("told_forever", this.toldForever);
        t.putBoolean("start_over", this.startOver);
        t.putInt("again", this.again);
        t.putInt("lives", this.lives);
        t.putInt("course", this.course);
        t.putInt("aboard", this.aboard);
        t.putInt("seek", this.seek);
        t.putBoolean("program", this.program);
        t.put("friends", list(this.friends));
        t.put("helpers", list(this.helpers));
        t.putBoolean("open", this.open);
        CompoundTag bought = new CompoundTag();
        this.kits.forEach(bought::putLong);
        t.put("kits", bought);
        if (this.flying != null) {
            t.put("flying", this.flying);
        }
        CompoundTag aliens = new CompoundTag();
        this.standings.forEach((people, s) -> aliens.put(people.name(), s.save()));
        t.put("aliens", aliens);
        if (this.empire != null) {
            t.put("empire", this.empire.save());
        }
        if (this.lord != null) {
            t.putString("lord", this.lord.toString());
        }
        t.putInt("sworn", this.sworn);
        t.putInt("served", this.served);
        return t;
    }

    /** protection: the galaxy's shield time in ticks, for people saved before their own was. */
    static Civ load(CompoundTag t, int protection) {
        UUID id = Galaxy.uuid(t.getStringOr("id", ""));
        if (id == null) {
            return null;
        }
        Civ c = new Civ(id, t.getStringOr("name", "?"));
        c.age = Age.saved(t.getStringOr("age_name", ""), t.getIntOr("age", 0));
        c.home = t.getIntOr("home", -1);
        c.shield = t.getIntOr("shield", 0);
        c.shieldFull = t.getIntOr("shield_full", Math.max(c.shield, protection));
        c.forever = t.getBooleanOr("shield_forever", false);
        c.toldForever = t.getBooleanOr("told_forever", false);
        c.startOver = t.getBooleanOr("start_over", false);
        c.again = t.getIntOr("again", -1);
        c.lives = t.getIntOr("lives", 0);
        c.course = t.getIntOr("course", -1);
        c.aboard = t.getIntOr("aboard", -1);
        c.seek = t.getIntOr("seek", -1);
        c.program = t.getBooleanOr("program", c.age.ordinal() >= Age.SPACE.ordinal()); // before there was a way to space, that age was all it took
        read(t.getListOrEmpty("friends"), c.friends);
        read(t.getListOrEmpty("helpers"), c.helpers);
        c.open = t.getBooleanOr("open", false);
        CompoundTag bought = t.getCompoundOrEmpty("kits");
        bought.keySet().forEach(k -> c.kits.put(k, bought.getLongOr(k, 0L)));
        c.flying = t.getCompound("flying").orElse(null);
        CompoundTag aliens = t.getCompoundOrEmpty("aliens");
        for (People people : People.values()) {
            aliens.getCompound(people.name()).ifPresent(s -> c.standings.put(people, Standing.load(s)));
        }
        c.empire = t.getCompound("empire").map(Empire::load).orElse(null);
        c.lord = Galaxy.uuid(t.getStringOr("lord", ""));
        c.sworn = t.getIntOr("sworn", 0);
        c.served = t.getIntOr("served", 0);
        return c;
    }

    private static ListTag list(Set<UUID> ids) {
        ListTag list = new ListTag();
        ids.forEach(f -> list.add(StringTag.valueOf(f.toString())));
        return list;
    }

    private static void read(ListTag list, Set<UUID> to) {
        for (int i = 0; i < list.size(); i++) {
            UUID f = Galaxy.uuid(list.getStringOr(i, ""));
            if (f != null) {
                to.add(f);
            }
        }
    }
}
