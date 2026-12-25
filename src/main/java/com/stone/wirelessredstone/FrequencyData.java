package com.stone.wirelessredstone;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.GlobalPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import org.jspecify.annotations.Nullable;

public class FrequencyData extends SavedData {
    public static final int MIN_FREQ = 1;
    public static final int MAX_FREQ = 9999;
    private static final Codec<Map<String, List<GlobalPos>>> POS_MAP = Codec.unboundedMap(Codec.STRING, GlobalPos.CODEC.listOf());
    public static final Codec<FrequencyData> CODEC = RecordCodecBuilder.create(
        i -> i.group(
                POS_MAP.optionalFieldOf("blocks", Map.of()).forGetter(d -> toStringMap(d.blocks)),
                POS_MAP.optionalFieldOf("active", Map.of()).forGetter(d -> toStringMap(d.active)),
                Codec.unboundedMap(Codec.STRING, Codec.INT).optionalFieldOf("last", Map.of()).forGetter(d -> {
                    Map<String, Integer> out = new HashMap<>();
                    d.lastFreq.forEach((k, v) -> out.put(k.toString(), v));
                    return out;
                }),
                GlobalPos.CODEC.listOf().optionalFieldOf("receivers", List.of()).forGetter(d -> d.withMode(true)),
                GlobalPos.CODEC.listOf().optionalFieldOf("transmitters", List.of()).forGetter(d -> d.withMode(false))
            )
            .apply(i, FrequencyData::new)
    );
    public static final SavedDataType<FrequencyData> TYPE = new SavedDataType<>(
        WirelessRedstone.id("frequencies"), FrequencyData::new, CODEC, DataFixTypes.SAVED_DATA_COMMAND_STORAGE
    );
    private final Map<Integer, Set<GlobalPos>> blocks = new HashMap<>();
    private final Map<Integer, Set<GlobalPos>> active = new HashMap<>();
    private final Map<UUID, Integer> lastFreq = new HashMap<>();
    /** Whether a block is a receiver, for the ones in chunks that aren't loaded (their own state is what counts). */
    private final Map<GlobalPos, Boolean> receivers = new HashMap<>();
    private final Random random = new Random();

    public FrequencyData() {
    }

    private FrequencyData(Map<String, List<GlobalPos>> blocks, Map<String, List<GlobalPos>> active, Map<String, Integer> last,
        List<GlobalPos> receivers, List<GlobalPos> transmitters) {
        fromStringMap(blocks, this.blocks);
        fromStringMap(active, this.active);
        last.forEach((k, v) -> {
            try {
                this.lastFreq.put(UUID.fromString(k), v);
            } catch (IllegalArgumentException var4) {
            }
        });
        transmitters.forEach(pos -> this.receivers.put(pos, false));
        receivers.forEach(pos -> this.receivers.put(pos, true));
    }

    /** Every wireless block's frequency, and which ones are sending (for world exports). */
    public Map<Integer, Set<GlobalPos>> blocksView() {
        return this.blocks;
    }

    public Map<Integer, Set<GlobalPos>> activeView() {
        return this.active;
    }

    private List<GlobalPos> withMode(boolean receiver) {
        return this.receivers.entrySet().stream().filter(e -> e.getValue() == receiver).map(Map.Entry::getKey).toList();
    }

    /** Is the block there a receiver? Null when that was never seen (it's from before this was kept, or an imported world). */
    @Nullable
    public Boolean isReceiver(GlobalPos pos) {
        return this.receivers.get(pos);
    }

    public void setReceiver(GlobalPos pos, boolean receiver) {
        if (!Boolean.valueOf(receiver).equals(this.receivers.put(pos, receiver))) {
            this.setDirty();
        }
    }

    public static FrequencyData get(MinecraftServer server) {
        return server.getDataStorage().computeIfAbsent(TYPE);
    }

    private static Map<String, List<GlobalPos>> toStringMap(Map<Integer, Set<GlobalPos>> map) {
        Map<String, List<GlobalPos>> out = new HashMap<>();
        map.forEach((k, v) -> {
            if (!v.isEmpty()) {
                out.put(Integer.toString(k), new ArrayList<>(v));
            }
        });
        return out;
    }

    private static void fromStringMap(Map<String, List<GlobalPos>> in, Map<Integer, Set<GlobalPos>> out) {
        in.forEach((k, v) -> {
            try {
                out.computeIfAbsent(Integer.parseInt(k), x -> new HashSet<>()).addAll(v);
            } catch (NumberFormatException var4) {
            }
        });
    }

    public static boolean isValid(int freq) {
        return freq >= 1 && freq <= 9999;
    }

    public void track(GlobalPos pos, int freq) {
        Boolean receiver = this.receivers.get(pos);
        this.untrack(pos);
        if (isValid(freq)) {
            if (receiver != null) {
                this.receivers.put(pos, receiver);
            }
            this.blocks.computeIfAbsent(freq, x -> new HashSet<>()).add(pos);
        }

        this.setDirty();
    }

    public void untrack(GlobalPos pos) {
        removeFrom(this.blocks, pos);
        removeFrom(this.active, pos);
        this.receivers.remove(pos);
        this.setDirty();
    }

    public boolean isTracked(GlobalPos pos, int freq) {
        Set<GlobalPos> set = this.blocks.get(freq);
        return set != null && set.contains(pos);
    }

    private static boolean removeFrom(Map<Integer, Set<GlobalPos>> map, GlobalPos pos) {
        boolean changed = false;

        for (Set<GlobalPos> set : map.values()) {
            changed |= set.remove(pos);
        }

        map.values().removeIf(Set::isEmpty);
        return changed;
    }

    public void validate(MinecraftServer server) {
        Set<GlobalPos> seen = new HashSet<>();
        this.blocks.values().forEach(seen::addAll);
        this.active.values().forEach(seen::addAll);

        for (GlobalPos gp : seen) {
            ServerLevel level = server.getLevel(gp.dimension());
            if (level == null) {
                this.untrack(gp);
            } else if (level.isLoaded(gp.pos())) {
                if (level.getBlockEntity(gp.pos()) instanceof WirelessRedstoneBlockEntity be) {
                    int f = be.getFrequency();
                    if (!isValid(f)) {
                        this.untrack(gp);
                    } else if (!this.isTracked(gp, f)) {
                        this.track(gp, f);
                    }

                    boolean receiver = level.getBlockState(gp.pos()).getValue(WirelessRedstoneBlock.RECEIVER);
                    if (isValid(f)) {
                        this.setReceiver(gp, receiver);
                    }

                    if (receiver) {
                        this.stopTransmitting(gp);
                    }
                } else {
                    this.untrack(gp);
                }
            }
        }
    }

    public void setTransmitting(GlobalPos pos, int freq, boolean powered) {
        if (isValid(freq)) {
            Set<GlobalPos> set = this.active.computeIfAbsent(freq, x -> new HashSet<>());
            boolean changed = powered ? set.add(pos) : set.remove(pos);
            if (set.isEmpty()) {
                this.active.remove(freq);
            }

            if (changed) {
                this.setDirty();
            }
        }
    }

    public void stopTransmitting(GlobalPos pos) {
        if (removeFrom(this.active, pos)) {
            this.setDirty();
        }
    }

    public boolean isActive(int freq) {
        Set<GlobalPos> set = this.active.get(freq);
        return set != null && !set.isEmpty();
    }

    public int findUnusedFrequency() {
        for (int tries = 0; tries < 500; tries++) {
            int f = 1 + this.random.nextInt(9999);
            if (!this.blocks.containsKey(f) && !this.active.containsKey(f)) {
                return f;
            }
        }

        for (int f = 1; f <= 9999; f++) {
            if (!this.blocks.containsKey(f) && !this.active.containsKey(f)) {
                return f;
            }
        }

        return 0;
    }

    public int getLastFrequency(UUID player) {
        return this.lastFreq.getOrDefault(player, 0);
    }

    public void setLastFrequency(UUID player, int freq) {
        if (isValid(freq)) {
            this.lastFreq.put(player, freq);
            this.setDirty();
        }
    }
}
