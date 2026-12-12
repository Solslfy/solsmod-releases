package dev.stone.eventdetector;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;

public class EventDetectorBlockEntity extends BlockEntity {
    private long offAt = -1L;
    private long onAt = -1L;
    private int pendingTicks;

    public EventDetectorBlockEntity(BlockPos pos, BlockState state) {
        super(EventDetectorMod.EVENT_DETECTOR_BLOCK_ENTITY, pos, state);
    }

    public void startPulse(long gameTime, int ticks) {
        this.offAt = gameTime + ticks;
        this.setChanged();
    }

    public void restartPulse(long gameTime, int ticks) {
        this.onAt = gameTime + 2L;
        this.pendingTicks = ticks;
        this.offAt = -1L;
        this.setChanged();
    }

    public boolean isBlinking() {
        return this.onAt >= 0L;
    }

    public static void serverTick(Level level, BlockPos pos, BlockState state, EventDetectorBlockEntity be) {
        if (be.onAt >= 0L) {
            if (level.getGameTime() >= be.onAt) {
                be.onAt = -1L;
                be.offAt = level.getGameTime() + be.pendingTicks;
                be.setChanged();
                EventDetectorBlock.turnOn(level, pos, state);
            }
        } else {
            if (state.getValue(EventDetectorBlock.POWERED) && (be.offAt < 0L || level.getGameTime() >= be.offAt)) {
                be.offAt = -1L;
                be.setChanged();
                EventDetectorBlock.turnOff(level, pos, state);
            }
        }
    }

    @Override
    protected void loadAdditional(ValueInput input) {
        super.loadAdditional(input);
        this.offAt = input.getLongOr("off_at", -1L);
        this.onAt = input.getLongOr("on_at", -1L);
        this.pendingTicks = input.getIntOr("pending_ticks", 20);
    }

    @Override
    protected void saveAdditional(ValueOutput output) {
        super.saveAdditional(output);
        output.putLong("off_at", this.offAt);
        output.putLong("on_at", this.onAt);
        output.putInt("pending_ticks", this.pendingTicks);
    }
}
