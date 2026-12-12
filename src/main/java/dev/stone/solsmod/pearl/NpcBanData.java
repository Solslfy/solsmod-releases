package dev.stone.solsmod.pearl;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.UUIDUtil;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

public class NpcBanData extends SavedData {
    public static final Codec<NpcBanData> CODEC = Codec.unboundedMap(UUIDUtil.STRING_CODEC, NpcBanData.Entry.CODEC)
        .xmap(NpcBanData::new, d -> d.entries)
        .fieldOf("npcs")
        .codec();
    public static final SavedDataType<NpcBanData> TYPE = new SavedDataType<>(
        Identifier.fromNamespaceAndPath("solsmod", "npc_bans"), NpcBanData::new, CODEC, DataFixTypes.SAVED_DATA_COMMAND_STORAGE
    );
    private final Map<UUID, NpcBanData.Entry> entries = new HashMap<>();

    public NpcBanData() {
    }

    private NpcBanData(Map<UUID, NpcBanData.Entry> loaded) {
        this.entries.putAll(loaded);
    }

    public static NpcBanData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(TYPE);
    }

    public boolean isBanned(UUID slot) {
        NpcBanData.Entry e = this.entries.get(slot);
        if (e == null || e.until() == 0L) {
            return false;
        } else if (e.until() != -1L && e.until() <= System.currentTimeMillis()) {
            this.entries.remove(slot);
            this.setDirty();
            return false;
        } else {
            return true;
        }
    }

    public int addDeath(UUID slot) {
        NpcBanData.Entry e = this.entries.getOrDefault(slot, new NpcBanData.Entry(0, 0L));
        int deaths = e.deaths() + 1;
        this.entries.put(slot, new NpcBanData.Entry(deaths, e.until()));
        this.setDirty();
        return deaths;
    }

    public void ban(UUID slot, long until) {
        this.entries.put(slot, new NpcBanData.Entry(0, until));
        this.setDirty();
    }

    public void resetDeaths(UUID slot) {
        this.entries.remove(slot);
        this.setDirty();
    }

    public record Entry(int deaths, long until) {
        static final Codec<NpcBanData.Entry> CODEC = RecordCodecBuilder.create(
            i -> i.group(Codec.INT.fieldOf("deaths").forGetter(NpcBanData.Entry::deaths), Codec.LONG.fieldOf("until").forGetter(NpcBanData.Entry::until))
                .apply(i, NpcBanData.Entry::new)
        );
    }
}
