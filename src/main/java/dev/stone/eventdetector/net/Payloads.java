package dev.stone.eventdetector.net;

import dev.stone.eventdetector.EventDetectorMod;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.BlockPos;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload.Type;

public final class Payloads {
    private Payloads() {
    }

    public record OpenSettings(BlockPos pos, int mode) implements CustomPacketPayload {
        public static final Type<Payloads.OpenSettings> TYPE = new Type<>(EventDetectorMod.id("open_settings"));
        public static final StreamCodec<ByteBuf, Payloads.OpenSettings> CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC, Payloads.OpenSettings::pos, ByteBufCodecs.VAR_INT, Payloads.OpenSettings::mode, Payloads.OpenSettings::new
        );

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public record OpenSettingsRequest(BlockPos pos) implements CustomPacketPayload {
        public static final Type<Payloads.OpenSettingsRequest> TYPE = new Type<>(EventDetectorMod.id("open_settings_request"));
        public static final StreamCodec<ByteBuf, Payloads.OpenSettingsRequest> CODEC = BlockPos.STREAM_CODEC
            .map(Payloads.OpenSettingsRequest::new, Payloads.OpenSettingsRequest::pos);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public record ReplaceModeSync(boolean enabled) implements CustomPacketPayload {
        public static final Type<Payloads.ReplaceModeSync> TYPE = new Type<>(EventDetectorMod.id("replace_mode"));
        public static final StreamCodec<ByteBuf, Payloads.ReplaceModeSync> CODEC = ByteBufCodecs.BOOL
            .map(Payloads.ReplaceModeSync::new, Payloads.ReplaceModeSync::enabled);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public record SetMode(BlockPos pos, int mode) implements CustomPacketPayload {
        public static final Type<Payloads.SetMode> TYPE = new Type<>(EventDetectorMod.id("set_mode"));
        public static final StreamCodec<ByteBuf, Payloads.SetMode> CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC, Payloads.SetMode::pos, ByteBufCodecs.VAR_INT, Payloads.SetMode::mode, Payloads.SetMode::new
        );

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }
}
