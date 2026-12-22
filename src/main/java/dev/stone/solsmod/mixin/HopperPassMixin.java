package dev.stone.solsmod.mixin;

import dev.stone.solsmod.FastHoppers;
import dev.stone.solsmod.ItemPassMemory;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.Hopper;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin({HopperBlockEntity.class})
public abstract class HopperPassMixin implements ItemPassMemory {
    @Unique
    private long solsmod$lastHad = -1L;
    @Unique
    private long solsmod$blinkUntil = 0L;

    @Override
    public long solsmod$blinkUntil() {
        return this.solsmod$blinkUntil;
    }

    @Override
    public void solsmod$setBlinkUntil(long time) {
        this.solsmod$blinkUntil = time;
    }

    @Override
    public long solsmod$lastHad() {
        return this.solsmod$lastHad;
    }

    @Override
    public void solsmod$setLastHad(long time) {
        this.solsmod$lastHad = time;
    }

    @Inject(
        method = {"pushItemsTick"},
        at = {@At("HEAD")}
    )
    private static void solsmod$before(Level level, BlockPos pos, BlockState state, HopperBlockEntity be, CallbackInfo ci) {
        ItemPassMemory.tick(level, pos, state, be, (ItemPassMemory)be);
    }

    @Inject(
        method = {"ejectItems"},
        at = {@At("RETURN")}
    )
    private static void solsmod$pushed(Level level, BlockPos pos, HopperBlockEntity be, CallbackInfoReturnable<Boolean> cir) {
        if (cir.getReturnValueZ()) {
            ItemPassMemory.afterPush(level, pos, (ItemPassMemory)be);
        }
    }

    @Inject(
        method = {"suckInItems"},
        at = {@At("HEAD")},
        cancellable = true
    )
    private static void solsmod$leaveItems(Level level, Hopper hopper, CallbackInfoReturnable<Boolean> cir) {
        if (hopper instanceof BlockEntity be && FastHoppers.leaveItems(level, be.getBlockPos())) {
            cir.setReturnValue(false);
        }
    }

    @Inject(
        method = {"pushItemsTick"},
        at = {@At("TAIL")}
    )
    private static void solsmod$after(Level level, BlockPos pos, BlockState state, HopperBlockEntity be, CallbackInfo ci) {
        ItemPassMemory.afterMove(level, be, (ItemPassMemory)be);
    }
}
