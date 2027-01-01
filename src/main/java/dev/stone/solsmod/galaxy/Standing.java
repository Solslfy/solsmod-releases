package dev.stone.solsmod.galaxy;

import net.minecraft.ChatFormatting;
import net.minecraft.nbt.CompoundTag;

/** What one alien people thinks of one player: -100 (war) to 100 (allies). Saved with their civilization. */
final class Standing {
    enum Mood {
        WAR("At war with you", -60, ChatFormatting.DARK_RED, 0, "They raid your home while you play. A tribute brings peace"),
        ANGRY("Angry", -20, ChatFormatting.RED, 0, "Their guards shoot at you and nobody trades with you. A tribute brings peace"),
        WARY("Wary", -1, ChatFormatting.GOLD, 1.3, "They trade, but it costs you more"),
        NEUTRAL("Neutral", 24, ChatFormatting.WHITE, 1, "They trade with you at normal prices"),
        FRIEND("Friends", 59, ChatFormatting.GREEN, 0.85, "Cheaper trades, and they sell you their better things too"),
        ALLY("Allies", 100, ChatFormatting.AQUA, 0.67, "The lowest prices, a gift now and then, and fighters when you're invaded");

        final String title;
        /** Up to this many points. */
        final int most;
        final ChatFormatting color;
        /** What prices are multiplied by, or 0 when they don't trade. */
        final double price;
        final String about;

        Mood(String title, int most, ChatFormatting color, double price, String about) {
            this.title = title;
            this.most = most;
            this.color = color;
            this.price = price;
            this.about = about;
        }

        static Mood of(int points) {
            for (Mood m : values()) {
                if (points <= m.most) {
                    return m;
                }
            }
            return ALLY;
        }
    }

    /** How many points trading and gifts can bring in one period: a friendship takes a few visits. */
    static final int MOST_TRADED = 10;
    static final int MOST_GIVEN = 15;
    /** How long a period is, in ticks. */
    static final int PERIOD = 20 * 60 * 20;

    int points;
    /** When this period began (the world's game time), and what trades and gifts brought in it. */
    long since;
    int traded;
    int given;
    /** When an ally's next gift is ready (the world's game time), or 0 before the first. */
    long gift;
    /** Ticks of playing until their next raid while they're at war. */
    int raid;
    /** Has this player been in one of their villages? */
    boolean met;
    /** Their guards shoot at this player until then (server ticks), whatever they think of them otherwise. Not saved. */
    int until;
    /** Ore dug on their planet that they haven't minded yet. Not saved. */
    int dug;

    Mood mood() {
        return Mood.of(this.points);
    }

    /** Starts a new period when the last one is over. */
    void period(long now) {
        if (now >= this.since + PERIOD || now < this.since) { // (an imported world can have an earlier time)
            this.since = now;
            this.traded = 0;
            this.given = 0;
        }
    }

    CompoundTag save() {
        CompoundTag t = new CompoundTag();
        t.putInt("points", this.points);
        t.putLong("since", this.since);
        t.putInt("traded", this.traded);
        t.putInt("given", this.given);
        t.putLong("gift", this.gift);
        t.putInt("raid", this.raid);
        t.putBoolean("met", this.met);
        return t;
    }

    static Standing load(CompoundTag t) {
        Standing s = new Standing();
        s.points = Math.clamp(t.getIntOr("points", 0), -100, 100);
        s.since = t.getLongOr("since", 0L);
        s.traded = t.getIntOr("traded", 0);
        s.given = t.getIntOr("given", 0);
        s.gift = t.getLongOr("gift", 0L);
        s.raid = t.getIntOr("raid", 0);
        s.met = t.getBooleanOr("met", false);
        return s;
    }
}
