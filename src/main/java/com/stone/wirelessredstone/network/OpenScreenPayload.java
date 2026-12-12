package com.stone.wirelessredstone.network;

import com.stone.wirelessredstone.FrequencyData;
import com.stone.wirelessredstone.WirelessRedstone;
import com.stone.wirelessredstone.WirelessRedstoneBlock;
import com.stone.wirelessredstone.WirelessRedstoneBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload.Type;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.state.BlockState;

public record OpenScreenPayload(BlockPos pos, int frequency, boolean receiver, int lastFrequency) implements CustomPacketPayload {
    public static final Type<OpenScreenPayload> TYPE = new Type<>(WirelessRedstone.id("open_screen"));
    public static final StreamCodec<RegistryFriendlyByteBuf, OpenScreenPayload> CODEC = StreamCodec.composite(
        BlockPos.STREAM_CODEC,
        OpenScreenPayload::pos,
        ByteBufCodecs.VAR_INT,
        OpenScreenPayload::frequency,
        ByteBufCodecs.BOOL,
        OpenScreenPayload::receiver,
        ByteBufCodecs.VAR_INT,
        OpenScreenPayload::lastFrequency,
        OpenScreenPayload::new
    );

    public static OpenScreenPayload of(ServerPlayer player, BlockPos pos, WirelessRedstoneBlockEntity be, BlockState state) {
        int last = FrequencyData.get(player.level().getServer()).getLastFrequency(player.getUUID());
        return new OpenScreenPayload(pos, be.getFrequency(), state.getValue(WirelessRedstoneBlock.RECEIVER), last);
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
