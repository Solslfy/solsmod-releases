package dev.stone.solsmod.galaxy;

import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.DyeColor;

/** A player's empire: its name and colour, how many soldiers it has and what they do, and the tribute that waits for them. Saved with their civilization. */
final class Empire {
    enum Order {
        GUARD("Guard my planets", "They stand on every planet of yours, and of your vassals, as soon as someone is there"),
        FOLLOW("Follow me", "Up to 8 go with you on foot. They wait aboard while you fly. The others guard"),
        INVADE("Join my invasions", "Up to 8 land with your troops on the planet you invade. The others guard");

        final String title;
        final String about;

        Order(String title, String about) {
            this.title = title;
            this.about = about;
        }

        Order next() {
            return values()[(this.ordinal() + 1) % values().length];
        }
    }

    /** At most this much of one thing waits for them. */
    static final int MOST = 64;

    String name;
    DyeColor color;
    int soldiers;
    Order order = Order.GUARD;
    /** Ticks of playing since the last tribute. */
    int since;
    /** Tribute that hasn't been collected yet, by item id. */
    final Map<String, Integer> treasury = new LinkedHashMap<>();

    Empire(String name, DyeColor color) {
        this.name = name;
        this.color = color;
    }

    void bring(String item, int count) {
        this.treasury.merge(item, count, (a, b) -> Math.min(MOST, a + b));
    }

    CompoundTag save() {
        CompoundTag t = new CompoundTag();
        t.putString("name", this.name);
        t.putString("color", this.color.getName());
        t.putInt("soldiers", this.soldiers);
        t.putString("order", this.order.name());
        t.putInt("since", this.since);
        CompoundTag things = new CompoundTag();
        this.treasury.forEach(things::putInt);
        t.put("treasury", things);
        return t;
    }

    static Empire load(CompoundTag t) {
        Empire e = new Empire(t.getStringOr("name", "?"), DyeColor.byName(t.getStringOr("color", ""), DyeColor.BLUE));
        e.soldiers = Math.clamp(t.getIntOr("soldiers", 0), 0, Empires.MOST_SOLDIERS);
        for (Order o : Order.values()) {
            e.order = o.name().equals(t.getStringOr("order", "")) ? o : e.order;
        }
        e.since = t.getIntOr("since", 0);
        CompoundTag things = t.getCompoundOrEmpty("treasury");
        for (String item : things.keySet()) {
            e.treasury.put(item, Math.clamp(things.getIntOr(item, 0), 0, MOST));
        }
        return e;
    }
}
