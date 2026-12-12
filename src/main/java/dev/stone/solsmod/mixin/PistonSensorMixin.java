package dev.stone.solsmod.mixin;

import dev.stone.solsmod.sensor.BlockSensorBlock;
import dev.stone.solsmod.sensor.BlockSensorBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import net.minecraft.world.level.block.piston.PistonStructureResolver;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin({PistonBaseBlock.class})
public abstract class PistonSensorMixin {
    @Inject(
        method = {"isPushable"},
        at = {@At("RETURN")},
        cancellable = true
    )
    private static void solsmod$sensorPushable(
        BlockState state, Level level, BlockPos pos, Direction direction, boolean allowDestroy, Direction pistonFacing, CallbackInfoReturnable<Boolean> cir
    ) {
        if (!cir.getReturnValueZ() && state.getBlock() instanceof BlockSensorBlock && !state.getValue(BlockSensorBlock.LOCKED)) {
            if (pos.getY() >= level.getMinY() && pos.getY() <= level.getMaxY() && level.getWorldBorder().isWithinBounds(pos)) {
                if ((direction != Direction.DOWN || pos.getY() != level.getMinY()) && (direction != Direction.UP || pos.getY() != level.getMaxY())) {
                    cir.setReturnValue(true);
                }
            }
        }
    }

    @Inject(
        method = {"moveBlocks"},
        at = {@At("HEAD")}
    )
    private void solsmod$carrySensorSettings(Level level, BlockPos pos, Direction direction, boolean extending, CallbackInfoReturnable<Boolean> cir) {
        if (!level.isClientSide()) {
            PistonStructureResolver resolver = new PistonStructureResolver(level, pos, direction, extending);
            resolver.resolve();
            Direction move = extending ? direction : direction.getOpposite();

            for (BlockPos p : resolver.getToPush()) {
                if (level.getBlockEntity(p) instanceof BlockSensorBlockEntity be) {
                    BlockSensorBlockEntity.carry(level, p.relative(move), be);
                }
            }
        }
    }
}
