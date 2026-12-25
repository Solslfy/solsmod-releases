package dev.stone.solsmod.autodropper;

import com.zack858.orbitalstrikewemmbu.OrbitalStrikeWemmbuMod;
import dev.stone.solsmod.ItemPassMemory;
import dev.stone.solsmod.SolsMod;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.DispenserBlock;
import net.minecraft.world.level.block.entity.DispenserBlockEntity;
import net.minecraft.world.level.block.state.BlockState;

public class AutoDropperBlockEntity extends DispenserBlockEntity implements ItemPassMemory {
    public static final int DELAY = 4;
    private int cooldown;
    private long lastHad = -1L;
    private long blinkUntil = -1L;

    @Override
    public long solsmod$lastHad() {
        return this.lastHad;
    }

    @Override
    public void solsmod$setLastHad(long time) {
        this.lastHad = time;
    }

    @Override
    public long solsmod$blinkUntil() {
        return this.blinkUntil;
    }

    @Override
    public void solsmod$setBlinkUntil(long time) {
        this.blinkUntil = time;
    }

    public AutoDropperBlockEntity(BlockPos pos, BlockState state) {
        super(SolsMod.AUTO_DROPPER_BE, pos, state);
    }

    @Override
    protected Component getDefaultName() {
        return dev.stone.solsmod.SolsPolymer.named("block.solsmod.auto_dropper");
    }

    public static void serverTick(Level level, BlockPos pos, BlockState state, AutoDropperBlockEntity be) {
        ItemPassMemory.tick(level, pos, state, be, be);
        if (be.cooldown > 0) {
            be.cooldown--;
        } else if (!state.getValue(DispenserBlock.TRIGGERED) && !be.isEmpty() && level instanceof ServerLevel sl) {
            be.cooldown = OrbitalStrikeWemmbuMod.getConfig().isFastHoppers() ? 0 : 3;
            be.lastHad = level.getGameTime(); // an item just went through: comparators see it even if it's already gone
            ((AutoDropperBlock)state.getBlock()).fire(sl, state, pos, be);
            ItemPassMemory.afterMove(level, be, be);
            level.updateNeighbourForOutputSignal(pos, state.getBlock());
        }
    }
}
