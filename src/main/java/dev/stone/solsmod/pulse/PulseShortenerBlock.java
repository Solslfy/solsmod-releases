package dev.stone.solsmod.pulse;

import com.mojang.serialization.MapCodec;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.ScheduledTickAccess;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.HorizontalDirectionalBlock;
import net.minecraft.world.level.block.RedStoneWireBlock;
import net.minecraft.world.level.block.state.BlockBehaviour.Properties;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition.Builder;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.redstone.Orientation;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

/**
 * Pulse Shortener: a flat, repeater-like block. When the input at its back turns ON it sends a short pulse out of
 * its front, however long the input stays on. Right-click sets the pulse to 1-4 redstone ticks (like a repeater's
 * delay); a new pulse only fires after the input turns off and on again.
 */
public class PulseShortenerBlock extends HorizontalDirectionalBlock {
    public static final MapCodec<PulseShortenerBlock> CODEC = simpleCodec(PulseShortenerBlock::new);
    public static final BooleanProperty POWERED = BlockStateProperties.POWERED;
    public static final BooleanProperty INPUT = BooleanProperty.create("input");
    /** Pulse length in redstone ticks (1 redstone tick = 2 game ticks), like a repeater's delay. */
    public static final IntegerProperty LENGTH = IntegerProperty.create("length", 1, 4);
    private static final VoxelShape SHAPE = Block.column(16.0, 0.0, 2.0);

    public PulseShortenerBlock(Properties properties) {
        super(properties);
        this.registerDefaultState(
            this.stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(POWERED, false).setValue(INPUT, false).setValue(LENGTH, 1)
        );
    }

    @Override
    protected MapCodec<? extends HorizontalDirectionalBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(Builder<Block, BlockState> builder) {
        builder.add(FACING, POWERED, INPUT, LENGTH);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        // same as a repeater: the input is behind you, the pulse comes out the side facing away from you
        return this.defaultBlockState().setValue(FACING, ctx.getHorizontalDirection().getOpposite());
    }

    @Override
    protected boolean canSurvive(BlockState state, LevelReader level, BlockPos pos) {
        return canSupportRigidBlock(level, pos.below());
    }

    @Override
    protected BlockState updateShape(
        BlockState state, LevelReader level, ScheduledTickAccess ticks, BlockPos pos, Direction dir, BlockPos neighborPos, BlockState neighbor, RandomSource random
    ) {
        return dir == Direction.DOWN && !this.canSurvive(state, level, pos) ? Blocks.AIR.defaultBlockState() : state;
    }

    /** Game ticks the output stays on. */
    public static int pulseTicks(BlockState state) {
        return state.getValue(LENGTH) * 2;
    }

    private static boolean inputOn(Level level, BlockPos pos, BlockState state) {
        Direction in = state.getValue(FACING);
        BlockPos from = pos.relative(in);
        if (level.getSignal(from, in) > 0) {
            return true;
        }
        BlockState wire = level.getBlockState(from);
        return wire.is(Blocks.REDSTONE_WIRE) && wire.getValue(RedStoneWireBlock.POWER) > 0;
    }

    @Override
    protected void neighborChanged(BlockState state, Level level, BlockPos pos, Block block, Orientation orientation, boolean moved) {
        if (level.isClientSide()) {
            return;
        }
        if (!state.canSurvive(level, pos)) {
            dropResources(state, level, pos);
            level.removeBlock(pos, false);
            return;
        }
        boolean on = inputOn(level, pos, state);
        if (on == state.getValue(INPUT)) {
            return;
        }
        if (on && !state.getValue(POWERED)) {
            // rising edge: fire one short pulse
            BlockState pulsing = state.setValue(INPUT, true).setValue(POWERED, true);
            level.setBlock(pos, pulsing, 2);
            this.updateFront(level, pos, pulsing);
            level.scheduleTick(pos, this, pulseTicks(state));
        } else {
            level.setBlock(pos, state.setValue(INPUT, on), 2);
        }
    }

    @Override
    protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        if (state.getValue(POWERED)) {
            BlockState off = state.setValue(POWERED, false);
            level.setBlock(pos, off, 2);
            this.updateFront(level, pos, off);
        }
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moved) {
        if (!level.isClientSide() && !old.is(this)) {
            // placed next to a signal that's already on: remember it, but don't pulse
            boolean on = inputOn(level, pos, state);
            if (on != state.getValue(INPUT)) {
                level.setBlock(pos, state.setValue(INPUT, on), 2);
            }
        }
    }

    @Override
    protected void affectNeighborsAfterRemoval(BlockState state, ServerLevel level, BlockPos pos, boolean moved) {
        if (!moved && state.getValue(POWERED)) {
            this.updateFront(level, pos, state);
        }
    }

    private void updateFront(Level level, BlockPos pos, BlockState state) {
        BlockPos front = pos.relative(state.getValue(FACING).getOpposite());
        level.updateNeighborsAt(pos, this);
        level.updateNeighborsAt(front, this);
    }

    @Override
    protected boolean isSignalSource(BlockState state) {
        return true;
    }

    @Override
    protected int getSignal(BlockState state, BlockGetter level, BlockPos pos, Direction direction) {
        return state.getValue(POWERED) && state.getValue(FACING) == direction ? 15 : 0;
    }

    @Override
    protected int getDirectSignal(BlockState state, BlockGetter level, BlockPos pos, Direction direction) {
        return this.getSignal(state, level, pos, direction);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!player.getAbilities().mayBuild) {
            return InteractionResult.PASS;
        }
        if (!level.isClientSide()) {
            BlockState next = state.cycle(LENGTH);
            level.setBlock(pos, next, 3);
            int len = next.getValue(LENGTH);
            level.playSound(null, pos, SoundEvents.COMPARATOR_CLICK, SoundSource.BLOCKS, 0.3F, 0.5F + 0.1F * len);
            player.sendOverlayMessage(
                Component.literal("Pulse: " + len + " redstone tick" + (len == 1 ? "" : "s") + " (" + len * 2 + " game ticks)").withStyle(ChatFormatting.AQUA)
            );
        }
        return InteractionResult.SUCCESS;
    }
}
