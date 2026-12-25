package dev.stone.solsmod.sensor;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload.Type;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

public final class SensorPayloads {
    private SensorPayloads() {
    }

    public record Filter(BlockPos pos, int action, int value) implements CustomPacketPayload {
        public static final Type<SensorPayloads.Filter> TYPE = new Type<>(Identifier.fromNamespaceAndPath("solsmod", "sensor_filter"));
        public static final StreamCodec<RegistryFriendlyByteBuf, SensorPayloads.Filter> CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC,
            SensorPayloads.Filter::pos,
            ByteBufCodecs.VAR_INT,
            SensorPayloads.Filter::action,
            ByteBufCodecs.VAR_INT,
            SensorPayloads.Filter::value,
            SensorPayloads.Filter::new
        );

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Puts a block on the list or takes it off, by name: unlike {@link Filter}'s number it means the same block in every version. */
    public record Pick(BlockPos pos, Identifier block) implements CustomPacketPayload {
        public static final Type<SensorPayloads.Pick> TYPE = new Type<>(Identifier.fromNamespaceAndPath("solsmod", "sensor_pick"));
        public static final StreamCodec<RegistryFriendlyByteBuf, SensorPayloads.Pick> CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC, SensorPayloads.Pick::pos, Identifier.STREAM_CODEC, SensorPayloads.Pick::block, SensorPayloads.Pick::new
        );

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public record Open(BlockPos pos, int dir, int mode, List<Identifier> blocks, boolean locked) implements CustomPacketPayload {
        public static final Type<SensorPayloads.Open> TYPE = new Type<>(Identifier.fromNamespaceAndPath("solsmod", "sensor_open"));
        public static final StreamCodec<RegistryFriendlyByteBuf, SensorPayloads.Open> CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC,
            SensorPayloads.Open::pos,
            ByteBufCodecs.VAR_INT,
            SensorPayloads.Open::dir,
            ByteBufCodecs.VAR_INT,
            SensorPayloads.Open::mode,
            Identifier.STREAM_CODEC.apply(ByteBufCodecs.list(9)),
            SensorPayloads.Open::blocks,
            ByteBufCodecs.BOOL,
            SensorPayloads.Open::locked,
            SensorPayloads.Open::new
        );

        public static SensorPayloads.Open of(Level level, BlockPos pos) {
            BlockState state = level.getBlockState(pos);
            int dir = state.hasProperty(BlockSensorBlock.FACING) ? state.getValue(BlockSensorBlock.FACING).get3DDataValue() : 2;
            boolean locked = state.hasProperty(BlockSensorBlock.LOCKED) && state.getValue(BlockSensorBlock.LOCKED);
            return level.getBlockEntity(pos) instanceof BlockSensorBlockEntity be
                ? new SensorPayloads.Open(pos, dir, be.mode(), be.blocks().stream().map(BuiltInRegistries.BLOCK::getKey).toList(), locked)
                : new SensorPayloads.Open(pos, dir, 0, List.of(), locked);
        }

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public record SetDir(BlockPos pos, int dir) implements CustomPacketPayload {
        public static final Type<SensorPayloads.SetDir> TYPE = new Type<>(Identifier.fromNamespaceAndPath("solsmod", "sensor_set"));
        public static final StreamCodec<RegistryFriendlyByteBuf, SensorPayloads.SetDir> CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC, SensorPayloads.SetDir::pos, ByteBufCodecs.VAR_INT, SensorPayloads.SetDir::dir, SensorPayloads.SetDir::new
        );

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }
}
