package com.stone.wirelessredstone.network;

import com.stone.wirelessredstone.WirelessRedstone;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload.Type;

public record ConfigurePayload(BlockPos pos, int action, int value) implements CustomPacketPayload {
    public static final int SET = 0;
    public static final int UNIQUE = 1;
    public static final int LAST = 2;
    public static final int MODE = 3;
    public static final Type<ConfigurePayload> TYPE = new Type<>(WirelessRedstone.id("configure"));
    public static final StreamCodec<RegistryFriendlyByteBuf, ConfigurePayload> CODEC = StreamCodec.composite(
        BlockPos.STREAM_CODEC,
        ConfigurePayload::pos,
        ByteBufCodecs.VAR_INT,
        ConfigurePayload::action,
        ByteBufCodecs.VAR_INT,
        ConfigurePayload::value,
        ConfigurePayload::new
    );

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
