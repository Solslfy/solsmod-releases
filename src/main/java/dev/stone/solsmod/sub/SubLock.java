package dev.stone.solsmod.sub;

import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.server.level.ServerPlayer;

/** One lock on a sub server (joining, building or PvP): a minimum rank and/or a whitelist. Either lets you in. */
final class SubLock {
    Ranks.Rank minRank = Ranks.Rank.NONE;
    final Set<String> names = new LinkedHashSet<>();

    boolean on() {
        return this.minRank != Ranks.Rank.NONE || !this.names.isEmpty();
    }

    boolean allows(ServerPlayer p) {
        if (!this.on()) {
            return true;
        }
        if (this.minRank != Ranks.Rank.NONE && Ranks.of(p).order >= this.minRank.order) {
            return true;
        }
        return this.names.contains(p.getGameProfile().name().toLowerCase(Locale.ROOT));
    }

    /** "Builder+", "whitelist", "Builder+ or whitelist", or "open". */
    String describe() {
        String rank = this.minRank == Ranks.Rank.NONE ? null : rankName(this.minRank) + "+";
        if (rank != null && !this.names.isEmpty()) {
            return rank + " or whitelist";
        }
        return rank != null ? rank : this.names.isEmpty() ? "open" : "whitelist";
    }

    static String rankName(Ranks.Rank r) {
        return switch (r) {
            case OWNER -> "Owner";
            case OP -> "OP";
            case BUILDER -> "Builder";
            case NONE -> "anyone";
        };
    }

    CompoundTag save() {
        CompoundTag t = new CompoundTag();
        t.putString("rank", this.minRank.name());
        ListTag list = new ListTag();
        this.names.forEach(n -> list.add(StringTag.valueOf(n)));
        t.put("names", list);
        return t;
    }

    static SubLock load(CompoundTag t) {
        SubLock l = new SubLock();
        try {
            l.minRank = Ranks.Rank.valueOf(t.getStringOr("rank", "NONE"));
        } catch (IllegalArgumentException ignored) {
        }
        for (var e : t.getListOrEmpty("names")) {
            e.asString().ifPresent(l.names::add);
        }
        return l;
    }
}
