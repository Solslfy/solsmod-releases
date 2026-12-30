package dev.stone.solsmod.galaxy;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.nbt.CompoundTag;

/** What changes about the village on an alien planet: who's dead, what's sold out, and whose empire it belongs to. Saved with the planet. */
final class Town {
    /** At this much unrest (seconds) they rise up, and at half of it they say so. */
    static final int UPRISING = 2400;
    static final int REBELS = 5;
    /** How long they stay on their own after they were let go or broke free, in ticks. */
    static final int ALONE = 20 * 60 * 20;

    /** They fled for good (their planet was plundered). */
    boolean gone;
    /** The player whose empire they joined while they keep their planet, or null. */
    UUID lord;
    int unrest;
    /** Ticks an uprising still lasts, or 0, and how many rebels are left to beat. */
    int uprising;
    int rebels;
    /** Who died (the number of their spot in `Village.spots`), and when someone new takes their place (the world's game time). */
    final Map<Integer, Long> dead = new HashMap<>();
    /** How often each trade was used since the traders last got new goods, and when they get them (the world's game time). */
    final Map<String, Integer> used = new HashMap<>();
    long restock;
    /** Until when they join no empire (the world's game time). */
    long alone;

    /** How many ticks they still want to be on their own. */
    int alone(long now) {
        return (int) (this.alone <= now || this.alone > now + ALONE ? 0 : this.alone - now); // (an imported world can have an earlier time)
    }

    /** New goods when it's time for them. */
    void restock(long now) {
        if (now >= this.restock || this.restock > now + Market.RESTOCK) { // (an imported world can have an earlier time)
            this.used.clear();
        }
    }

    boolean dead(int spot, long now) {
        Long back = this.dead.get(spot);
        if (back != null && (now >= back || back > now + Aliens.BACK)) {
            this.dead.remove(spot);
            return false;
        }
        return back != null;
    }

    CompoundTag save() {
        CompoundTag t = new CompoundTag();
        t.putBoolean("gone", this.gone);
        if (this.lord != null) {
            t.putString("lord", this.lord.toString());
        }
        t.putInt("unrest", this.unrest);
        t.putInt("uprising", this.uprising);
        t.putInt("rebels", this.rebels);
        t.putLong("restock", this.restock);
        t.putLong("alone", this.alone);
        CompoundTag back = new CompoundTag();
        this.dead.forEach((spot, at) -> back.putLong(String.valueOf(spot), at));
        t.put("dead", back);
        CompoundTag sold = new CompoundTag();
        this.used.forEach(sold::putInt);
        t.put("used", sold);
        return t;
    }

    static Town load(CompoundTag t) {
        Town town = new Town();
        town.gone = t.getBooleanOr("gone", false);
        town.lord = Galaxy.uuid(t.getStringOr("lord", ""));
        town.unrest = t.getIntOr("unrest", 0);
        town.uprising = t.getIntOr("uprising", 0);
        town.rebels = t.getIntOr("rebels", 0);
        town.restock = t.getLongOr("restock", 0L);
        town.alone = t.getLongOr("alone", 0L);
        CompoundTag back = t.getCompoundOrEmpty("dead");
        for (String spot : back.keySet()) {
            try {
                town.dead.put(Integer.parseInt(spot), back.getLongOr(spot, 0L));
            } catch (NumberFormatException ignored) {
            }
        }
        CompoundTag sold = t.getCompoundOrEmpty("used");
        for (String trade : sold.keySet()) {
            town.used.put(trade, sold.getIntOr(trade, 0));
        }
        return town;
    }
}
