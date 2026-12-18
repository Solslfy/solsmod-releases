package dev.stone.solsmod.autodropper;

import dev.stone.solsmod.ItemPassMemory;
import dev.stone.solsmod.SolsMod;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.dispenser.BlockSource;
import net.minecraft.core.dispenser.DefaultDispenseItemBehavior;
import net.minecraft.core.dispenser.DispenseItemBehavior;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.DropperBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.BlockBehaviour.Properties;
import net.minecraft.world.level.redstone.Orientation;

public class AutoDropperBlock extends DropperBlock {
    private static final DispenseItemBehavior DROP = new DefaultDispenseItemBehavior();

    public AutoDropperBlock(Properties properties) {
        super(properties);
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new AutoDropperBlockEntity(pos, state);
    }

    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        return level.isClientSide() ? null : createTickerHelper(type, SolsMod.AUTO_DROPPER_BE, AutoDropperBlockEntity::serverTick);
    }

    @Override
    protected void neighborChanged(BlockState state, Level level, BlockPos pos, Block block, Orientation orientation, boolean movedByPiston) {
        boolean powered = level.hasNeighborSignal(pos) || level.hasNeighborSignal(pos.above());
        if (powered != state.getValue(TRIGGERED)) {
            level.setBlock(pos, state.setValue(TRIGGERED, powered), 2);
        }
    }

    @Override
    protected int getAnalogOutputSignal(BlockState state, Level level, BlockPos pos, Direction dir) {
        return ItemPassMemory.signalAlways(level, super.getAnalogOutputSignal(state, level, pos, dir), level.getBlockEntity(pos));
    }

    @Override
    protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
    }

    @Override
    protected void dispenseFrom(ServerLevel level, BlockState state, BlockPos pos) {
        if (level.getBlockEntity(pos) instanceof AutoDropperBlockEntity be) {
            this.fire(level, state, pos, be);
        }
    }

    void fire(ServerLevel level, BlockState state, BlockPos pos, AutoDropperBlockEntity be) {
        int slot = be.getRandomSlot(level.getRandom());
        if (slot >= 0) {
            ItemStack stack = be.getItem(slot);
            Direction facing = state.getValue(FACING);
            Container target = HopperBlockEntity.getContainerAt(level, pos.relative(facing));
            ItemStack rest;
            if (target == null) {
                dev.stone.solsmod.copycat.PanelPass.dispensing++;
                try {
                    rest = DROP.dispense(new BlockSource(level, pos, state, be), stack);
                } finally {
                    dev.stone.solsmod.copycat.PanelPass.dispensing--;
                }
            } else {
                ItemStack left = HopperBlockEntity.addItem(be, target, stack.copyWithCount(1), facing.getOpposite());
                if (left.isEmpty()) {
                    rest = stack.copy();
                    rest.shrink(1);
                } else {
                    rest = stack.copy();
                }
            }

            be.setItem(slot, rest);
        }
    }
}
