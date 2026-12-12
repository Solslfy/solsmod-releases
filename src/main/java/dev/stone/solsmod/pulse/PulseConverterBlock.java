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
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.BlockBehaviour.Properties;
import net.minecraft.world.level.block.state.StateDefinition.Builder;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.redstone.Orientation;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

public class PulseConverterBlock extends HorizontalDirectionalBlock {
    public static final MapCodec<PulseConverterBlock> CODEC = simpleCodec(PulseConverterBlock::new);
    public static final BooleanProperty POWERED = BlockStateProperties.POWERED;
    public static final BooleanProperty INPUT = BooleanProperty.create("input");
    public static final BooleanProperty WOOD = BooleanProperty.create("wood");
    private static final VoxelShape SHAPE = Block.column(16.0, 0.0, 2.0);

    public PulseConverterBlock(Properties properties) {
        super(properties);
        this.registerDefaultState(
            this.stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(POWERED, false).setValue(INPUT, false).setValue(WOOD, false)
        );
    }

    @Override
    protected MapCodec<? extends HorizontalDirectionalBlock> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(Builder<Block, BlockState> builder) {
        builder.add(FACING, POWERED, INPUT, WOOD);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        return this.defaultBlockState().setValue(FACING, ctx.getHorizontalDirection().getOpposite());
    }

    @Override
    protected boolean canSurvive(BlockState state, LevelReader level, BlockPos pos) {
        BlockPos below = pos.below();
        return canSupportRigidBlock(level, below);
    }

    @Override
    protected BlockState updateShape(
        BlockState state,
        LevelReader level,
        ScheduledTickAccess ticks,
        BlockPos pos,
        Direction dir,
        BlockPos neighborPos,
        BlockState neighbor,
        RandomSource random
    ) {
        return dir == Direction.DOWN && !this.canSurvive(state, level, pos) ? Blocks.AIR.defaultBlockState() : state;
    }

    public static int pulseTicks(BlockState state) {
        return state.getValue(WOOD) ? 30 : 20;
    }

    private static boolean inputOn(Level level, BlockPos pos, BlockState state) {
        Direction in = state.getValue(FACING);
        BlockPos from = pos.relative(in);
        int signal = level.getSignal(from, in);
        if (signal > 0) {
            return true;
        } else {
            BlockState wire = level.getBlockState(from);
            return wire.is(Blocks.REDSTONE_WIRE) && wire.getValue(RedStoneWireBlock.POWER) > 0;
        }
    }

    @Override
    protected void neighborChanged(BlockState state, Level level, BlockPos pos, Block block, Orientation orientation, boolean moved) {
        if (!level.isClientSide()) {
            if (!state.canSurvive(level, pos)) {
                dropResources(state, level, pos);
                level.removeBlock(pos, false);
            } else {
                boolean on = inputOn(level, pos, state);
                if (on != state.getValue(INPUT)) {
                    if (on) {
                        BlockState pressed = state.setValue(INPUT, true).setValue(POWERED, true);
                        level.setBlock(pos, pressed, 2);
                        this.updateFront(level, pos, pressed);
                        level.scheduleTick(pos, this, pulseTicks(state));
                    } else {
                        level.setBlock(pos, state.setValue(INPUT, false), 2);
                    }
                }
            }
        }
    }

    @Override
    protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        if (state.getValue(POWERED)) {
            BlockState released = state.setValue(POWERED, false);
            level.setBlock(pos, released, 2);
            this.updateFront(level, pos, released);
        }
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moved) {
        if (!level.isClientSide() && !old.is(this)) {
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
        Direction out = state.getValue(FACING).getOpposite();
        BlockPos front = pos.relative(out);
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
        } else {
            if (!level.isClientSide()) {
                BlockState next = state.cycle(WOOD);
                level.setBlock(pos, next, 3);
                level.playSound(
                    null, pos, next.getValue(WOOD) ? SoundEvents.WOODEN_BUTTON_CLICK_ON : SoundEvents.STONE_BUTTON_CLICK_ON, SoundSource.BLOCKS, 0.4F, 1.0F
                );
                player.sendOverlayMessage(
                    Component.literal(next.getValue(WOOD) ? "Wooden button pulse (1.5 seconds)" : "Stone button pulse (1 second)")
                        .withStyle(ChatFormatting.AQUA)
                );
            }

            return InteractionResult.SUCCESS;
        }
    }
}
