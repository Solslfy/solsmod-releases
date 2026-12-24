package dev.stone.solsmod.galaxy;

import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;

/** One player's civilization in a galaxy. */
final class Civ {
    final UUID id;
    String name;
    Age age = Age.BASIC;
    /** The id of the planet they live and respawn on, or -1 when they need a new one. */
    int home = -1;
    /** Ticks of playing left in which nobody can land on or invade their home. */
    int shield;
    /** How much playing the shield was for when they got it (in ticks), or 0 when an op gave them their own time. */
    int shieldFull;
    /** They lost everything while they were away or dead: they start over as soon as they're back. */
    boolean startOver;
    /** Players who can visit through the shield and whom the turrets leave alone. */
    final Set<UUID> friends = new LinkedHashSet<>();
    /** The planet their ship points them to, or -1. */
    int course = -1;
    /** The ship they were flying when they left (its type, fuel and health), or null. */
    CompoundTag flying;
    /** The planet they were on a moment ago, to say it when they get to another one. Not saved. */
    int seen = -1;

    Civ(UUID id, String name) {
        this.id = id;
        this.name = name;
    }

    CompoundTag save() {
        CompoundTag t = new CompoundTag();
        t.putString("id", this.id.toString());
        t.putString("name", this.name);
        t.putInt("age", this.age.ordinal());
        t.putInt("home", this.home);
        t.putInt("shield", this.shield);
        t.putInt("shield_full", this.shieldFull);
        t.putBoolean("start_over", this.startOver);
        t.putInt("course", this.course);
        ListTag list = new ListTag();
        this.friends.forEach(f -> list.add(StringTag.valueOf(f.toString())));
        t.put("friends", list);
        if (this.flying != null) {
            t.put("flying", this.flying);
        }
        return t;
    }

    /** protection: the galaxy's shield time in ticks, for people saved before their own was. */
    static Civ load(CompoundTag t, int protection) {
        UUID id = Galaxy.uuid(t.getStringOr("id", ""));
        if (id == null) {
            return null;
        }
        Civ c = new Civ(id, t.getStringOr("name", "?"));
        c.age = Age.of(t.getIntOr("age", 0));
        c.home = t.getIntOr("home", -1);
        c.shield = t.getIntOr("shield", 0);
        c.shieldFull = t.getIntOr("shield_full", Math.max(c.shield, protection));
        c.startOver = t.getBooleanOr("start_over", false);
        c.course = t.getIntOr("course", -1);
        ListTag list = t.getListOrEmpty("friends");
        for (int i = 0; i < list.size(); i++) {
            UUID f = Galaxy.uuid(list.getStringOr(i, ""));
            if (f != null) {
                c.friends.add(f);
            }
        }
        c.flying = t.getCompound("flying").orElse(null);
        return c;
    }
}
