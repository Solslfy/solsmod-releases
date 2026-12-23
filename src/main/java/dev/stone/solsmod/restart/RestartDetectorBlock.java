package dev.stone.solsmod.restart;

import com.mojang.serialization.MapCodec;
import dev.stone.solsmod.ServerRestart;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockBehaviour.Properties;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition.Builder;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;

/**
 * Restart Detector: looks like a target block, and from 1 minute before a server restart it looks and powers like a
 * redstone block. It turns back when the restart is cancelled, or once the server is back up.
 */
public class RestartDetectorBlock extends Block {
    public static final MapCodec<RestartDetectorBlock> CODEC = simpleCodec(RestartDetectorBlock::new);
    public static final BooleanProperty POWERED = BlockStateProperties.POWERED;
    /** How long before a restart it turns on. */
    public static final int SECONDS_BEFORE = 60;
    /** Game ticks between two looks at the countdown. */
    private static final int LOOK_EVERY = 4;

    public RestartDetectorBlock(Properties properties) {
        super(properties);
        this.registerDefaultState(this.stateDefinition.any().setValue(POWERED, false));
    }

    @Override
    protected MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(Builder<Block, BlockState> builder) {
        builder.add(POWERED);
    }

    // It keeps itself going with scheduled ticks, not a block entity, so pistons can move it like the blocks it looks
    // like. They're saved with the chunk: one that was saved while it was on turns off again after the restart.
    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moved) {
        if (!level.isClientSide() && !old.is(this)) {
            level.scheduleTick(pos, this, 1);
        }
    }

    @Override
    protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        level.scheduleTick(pos, this, LOOK_EVERY);
        boolean on = ServerRestart.isWithin(SECONDS_BEFORE);
        if (on != state.getValue(POWERED)) {
            level.setBlock(pos, state.setValue(POWERED, on), Block.UPDATE_ALL);
        }
    }

    /** Starts the looking again if its scheduled tick got lost (a world edited with another program). */
    @Override
    protected void randomTick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        if (!level.getBlockTicks().hasScheduledTick(pos, this)) {
            level.scheduleTick(pos, this, 1);
        }
    }

    @Override
    protected boolean isSignalSource(BlockState state) {
        return true;
    }

    /** Like a redstone block: powers what's next to it, not through blocks. */
    @Override
    protected int ownSignal(BlockState state, BlockGetter level, BlockPos pos) {
        return state.getValue(POWERED) ? 15 : 0;
    }
}
