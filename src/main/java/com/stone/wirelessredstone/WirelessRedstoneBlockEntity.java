package com.stone.wirelessredstone;

import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;

public class WirelessRedstoneBlockEntity extends BlockEntity {
    private int frequency = 0;
    private boolean tracked = false;

    public WirelessRedstoneBlockEntity(BlockPos pos, BlockState state) {
        super(WirelessRedstone.WIRELESS_BE, pos, state);
    }

    public int getFrequency() {
        return this.frequency;
    }

    public void setFrequency(int freq) {
        if (!FrequencyData.isValid(freq)) {
            freq = 0;
        }

        this.frequency = freq;
        this.setChanged();
        if (this.level instanceof ServerLevel serverLevel) {
            FrequencyData data = FrequencyData.get(serverLevel.getServer());
            data.track(this.globalPos(), freq);
            if (FrequencyData.isValid(freq)) {
                data.setReceiver(this.globalPos(), this.getBlockState().getValue(WirelessRedstoneBlock.RECEIVER));
            }
            this.tracked = true;
        }
    }

    private GlobalPos globalPos() {
        return GlobalPos.of(this.level.dimension(), this.worldPosition);
    }

    @Override
    protected void loadAdditional(ValueInput input) {
        super.loadAdditional(input);
        this.frequency = input.getIntOr("frequency", 0);
        this.tracked = false;
    }

    @Override
    protected void saveAdditional(ValueOutput output) {
        super.saveAdditional(output);
        output.putInt("frequency", this.frequency);
        BlockState st = this.getBlockState();
        if (st.hasProperty(WirelessRedstoneBlock.RECEIVER)) {
            output.putBoolean("receiver", st.getValue(WirelessRedstoneBlock.RECEIVER));
        }
    }

    @Override
    public void preRemoveSideEffects(BlockPos pos, BlockState state) {
        super.preRemoveSideEffects(pos, state);
        if (this.level instanceof ServerLevel serverLevel) {
            FrequencyData.get(serverLevel.getServer()).untrack(GlobalPos.of(this.level.dimension(), pos));
        }
    }

    public static void serverTick(Level level, BlockPos pos, BlockState state, WirelessRedstoneBlockEntity be) {
        if (level instanceof ServerLevel serverLevel) {
            FrequencyData data = FrequencyData.get(serverLevel.getServer());
            GlobalPos gp = GlobalPos.of(level.dimension(), pos);
            if (!be.tracked) {
                if (FrequencyData.isValid(be.frequency) && !data.isTracked(gp, be.frequency)) {
                    data.track(gp, be.frequency);
                }

                if (FrequencyData.isValid(be.frequency)) {
                    data.setReceiver(gp, state.getValue(WirelessRedstoneBlock.RECEIVER));
                }

                be.tracked = true;
            }

            boolean receiver = state.getValue(WirelessRedstoneBlock.RECEIVER);
            boolean powered;
            if (receiver) {
                powered = FrequencyData.isValid(be.frequency) && data.isActive(be.frequency);
            } else {
                powered = level.hasNeighborSignal(pos);
                data.setTransmitting(gp, be.frequency, powered && FrequencyData.isValid(be.frequency));
            }

            if (state.getValue(WirelessRedstoneBlock.POWERED) != powered) {
                level.setBlock(pos, state.setValue(WirelessRedstoneBlock.POWERED, powered), 3);
                if (receiver) {
                    WirelessRedstoneBlock.updateAround(level, pos, state.getBlock());
                }
            }
        }
    }
}
