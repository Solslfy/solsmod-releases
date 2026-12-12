package com.stone.wirelessredstone;

import com.mojang.serialization.MapCodec;
import com.stone.wirelessredstone.network.OpenScreenPayload;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.component.TypedEntityData;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseEntityBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.BlockBehaviour.Properties;
import net.minecraft.world.level.block.state.StateDefinition.Builder;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.BlockHitResult;
import org.jspecify.annotations.Nullable;

public class WirelessRedstoneBlock extends BaseEntityBlock {
    public static final MapCodec<WirelessRedstoneBlock> CODEC = simpleCodec(WirelessRedstoneBlock::new);
    public static final BooleanProperty RECEIVER = BooleanProperty.create("receiver");
    public static final BooleanProperty POWERED = BooleanProperty.create("powered");

    public WirelessRedstoneBlock(Properties properties) {
        super(properties);
        this.registerDefaultState(this.stateDefinition.any().setValue(RECEIVER, false).setValue(POWERED, false));
    }

    @Override
    protected MapCodec<WirelessRedstoneBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(Builder<Block, BlockState> builder) {
        builder.add(RECEIVER, POWERED);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        BlockState state = this.defaultBlockState();
        TypedEntityData<BlockEntityType<?>> data = ctx.getItemInHand().get(DataComponents.BLOCK_ENTITY_DATA);
        if (data != null && data.contains("receiver")) {
            state = state.setValue(RECEIVER, data.getUnsafe().getBooleanOr("receiver", false));
        }

        return state;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new WirelessRedstoneBlockEntity(pos, state);
    }

    @Nullable
    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        return level.isClientSide() ? null : createTickerHelper(type, WirelessRedstone.WIRELESS_BE, WirelessRedstoneBlockEntity::serverTick);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!player.mayBuild()) {
            return InteractionResult.PASS;
        } else {
            if (!level.isClientSide() && player instanceof ServerPlayer sp && level.getBlockEntity(pos) instanceof WirelessRedstoneBlockEntity be) {
                ServerPlayNetworking.send(sp, OpenScreenPayload.of(sp, pos, be, state));
            }

            return InteractionResult.SUCCESS;
        }
    }

    public static void updateAround(Level level, BlockPos pos, Block block) {
        level.updateNeighborsAt(pos, block);

        for (Direction dir : Direction.values()) {
            level.updateNeighborsAt(pos.relative(dir), block);
        }
    }

    @Override
    protected void affectNeighborsAfterRemoval(BlockState state, ServerLevel level, BlockPos pos, boolean movedByPiston) {
        if (state.getValue(RECEIVER) && state.getValue(POWERED)) {
            updateAround(level, pos, this);
        }
    }

    @Override
    protected boolean isSignalSource(BlockState state) {
        return true;
    }

    @Override
    protected int getSignal(BlockState state, BlockGetter level, BlockPos pos, Direction direction) {
        return state.getValue(RECEIVER) && state.getValue(POWERED) ? 15 : 0;
    }

    @Override
    protected int getDirectSignal(BlockState state, BlockGetter level, BlockPos pos, Direction direction) {
        return this.getSignal(state, level, pos, direction);
    }
}
