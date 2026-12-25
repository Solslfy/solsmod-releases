package dev.stone.solsmod.sorter;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload.Type;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;

public final class SorterPayloads {
    private SorterPayloads() {
    }

    public record Filter(BlockPos pos, int action, int value) implements CustomPacketPayload {
        public static final Type<SorterPayloads.Filter> TYPE = new Type<>(Identifier.fromNamespaceAndPath("solsmod", "sorter_filter"));
        public static final StreamCodec<RegistryFriendlyByteBuf, SorterPayloads.Filter> CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC,
            SorterPayloads.Filter::pos,
            ByteBufCodecs.VAR_INT,
            SorterPayloads.Filter::action,
            ByteBufCodecs.VAR_INT,
            SorterPayloads.Filter::value,
            SorterPayloads.Filter::new
        );

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Puts a plain item on the list or takes it off, by name: unlike {@link Filter}'s number it means the same item in every version. */
    public record Pick(BlockPos pos, Identifier item) implements CustomPacketPayload {
        public static final Type<SorterPayloads.Pick> TYPE = new Type<>(Identifier.fromNamespaceAndPath("solsmod", "sorter_pick"));
        public static final StreamCodec<RegistryFriendlyByteBuf, SorterPayloads.Pick> CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC, SorterPayloads.Pick::pos, Identifier.STREAM_CODEC, SorterPayloads.Pick::item, SorterPayloads.Pick::new
        );

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public record Open(BlockPos pos, List<ItemStack> items, int match) implements CustomPacketPayload {
        public static final Type<SorterPayloads.Open> TYPE = new Type<>(Identifier.fromNamespaceAndPath("solsmod", "sorter_open"));
        public static final StreamCodec<RegistryFriendlyByteBuf, SorterPayloads.Open> CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC,
            SorterPayloads.Open::pos,
            ItemStack.OPTIONAL_LIST_STREAM_CODEC,
            SorterPayloads.Open::items,
            ByteBufCodecs.VAR_INT,
            SorterPayloads.Open::match,
            SorterPayloads.Open::new
        );

        public static SorterPayloads.Open of(SorterHopperBlockEntity be) {
            return new SorterPayloads.Open(be.getBlockPos(), be.filter().stream().map(ItemStack::copy).toList(), be.match());
        }

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public record OpenList() implements CustomPacketPayload {
        public static final Type<SorterPayloads.OpenList> TYPE = new Type<>(Identifier.fromNamespaceAndPath("solsmod", "sorter_open_list"));
        public static final StreamCodec<RegistryFriendlyByteBuf, SorterPayloads.OpenList> CODEC = StreamCodec.unit(new SorterPayloads.OpenList());

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }
}
