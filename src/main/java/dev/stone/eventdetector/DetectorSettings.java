package dev.stone.eventdetector;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import com.zack858.orbitalstrikewemmbu.OrbitalStrikeConfig;
import com.zack858.orbitalstrikewemmbu.OrbitalStrikeWemmbuMod;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

public class DetectorSettings extends SavedData {
    public static final int DEFAULT_PULSE_TICKS = 20;
    public static final Codec<DetectorSettings> CODEC = RecordCodecBuilder.create(
        i -> i.group(
                Codec.INT.fieldOf("pulse_ticks").forGetter(DetectorSettings::pulseTicks),
                Codec.BOOL.optionalFieldOf("vanishing", true).forGetter(DetectorSettings::vanishing)
            )
            .apply(i, DetectorSettings::new)
    );
    public static final SavedDataType<DetectorSettings> TYPE = new SavedDataType<>(
        EventDetectorMod.id("settings"), DetectorSettings::new, CODEC, DataFixTypes.SAVED_DATA_COMMAND_STORAGE
    );
    private int pulseTicks;
    private boolean vanishing;

    public DetectorSettings() {
        this(20, true);
    }

    public DetectorSettings(int pulseTicks, boolean vanishing) {
        this.pulseTicks = Math.max(1, pulseTicks);
        this.vanishing = vanishing;
    }

    public boolean vanishing() {
        return OrbitalStrikeWemmbuMod.getConfig().isRodVanishing();
    }

    public void setVanishing(boolean vanishing) {
        OrbitalStrikeConfig cfg = OrbitalStrikeWemmbuMod.getConfig();
        cfg.setRodVanishing(vanishing);
        cfg.save();
    }

    public int pulseTicks() {
        return OrbitalStrikeWemmbuMod.getConfig().getDetectorPulseTicks();
    }

    public void setPulseTicks(int ticks) {
        OrbitalStrikeConfig cfg = OrbitalStrikeWemmbuMod.getConfig();
        cfg.setDetectorPulseTicks(ticks);
        cfg.save();
    }

    public static DetectorSettings get(MinecraftServer server) {
        DetectorSettings old = server.overworld().getDataStorage().computeIfAbsent(TYPE);
        OrbitalStrikeConfig cfg = OrbitalStrikeWemmbuMod.getConfig();
        if (!cfg.isDetectorSettingsMoved()) {
            if (old.pulseTicks != DEFAULT_PULSE_TICKS) {
                cfg.setDetectorPulseTicks(old.pulseTicks);
            }
            cfg.setDetectorSettingsMoved(true);
            cfg.save();
        }

        return old;
    }
}
