package com.zack858.orbitalstrikewemmbu;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.minecraft.world.phys.Vec3;

public class DeathSpotData extends SavedData {
    private static final Codec<DeathBanHandler.DeathSpot> SPOT_CODEC = RecordCodecBuilder.create(
        i -> i.group(
                ResourceKey.codec(Registries.DIMENSION).fieldOf("dimension").forGetter(DeathBanHandler.DeathSpot::dimension),
                Vec3.CODEC.fieldOf("pos").forGetter(DeathBanHandler.DeathSpot::pos),
                Codec.FLOAT.fieldOf("y_rot").forGetter(DeathBanHandler.DeathSpot::yRot),
                Codec.FLOAT.fieldOf("x_rot").forGetter(DeathBanHandler.DeathSpot::xRot)
            )
            .apply(i, DeathBanHandler.DeathSpot::new)
    );
    public static final Codec<DeathSpotData> CODEC = Codec.unboundedMap(UUIDUtil.STRING_CODEC, SPOT_CODEC)
        .xmap(DeathSpotData::new, d -> d.spots)
        .fieldOf("spots")
        .codec();
    public static final SavedDataType<DeathSpotData> TYPE = new SavedDataType<>(
        Identifier.fromNamespaceAndPath("solsmod", "death_spots"), DeathSpotData::new, CODEC, DataFixTypes.SAVED_DATA_COMMAND_STORAGE
    );
    private final Map<UUID, DeathBanHandler.DeathSpot> spots = new HashMap<>();

    public DeathSpotData() {
    }

    private DeathSpotData(Map<UUID, DeathBanHandler.DeathSpot> loaded) {
        this.spots.putAll(loaded);
    }

    public static DeathSpotData get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(TYPE);
    }

    public boolean has(UUID id) {
        return this.spots.containsKey(id);
    }

    public void put(UUID id, DeathBanHandler.DeathSpot spot) {
        this.spots.put(id, spot);
        this.setDirty();
    }

    public DeathBanHandler.DeathSpot remove(UUID id) {
        DeathBanHandler.DeathSpot spot = this.spots.remove(id);
        if (spot != null) {
            this.setDirty();
        }

        return spot;
    }
}
