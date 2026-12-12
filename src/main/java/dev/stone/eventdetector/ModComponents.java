package dev.stone.eventdetector;

import java.util.List;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.component.DataComponentType.Builder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.codec.ByteBufCodecs;

public final class ModComponents {
    public static final DataComponentType<List<GlobalPos>> LINKED_DETECTORS = Registry.register(
        BuiltInRegistries.DATA_COMPONENT_TYPE,
        EventDetectorMod.id("linked_detectors"),
        new Builder<List<GlobalPos>>().persistent(GlobalPos.CODEC.listOf()).networkSynchronized(GlobalPos.STREAM_CODEC.apply(ByteBufCodecs.list())).build()
    );

    public static void init() {
    }

    private ModComponents() {
    }
}
