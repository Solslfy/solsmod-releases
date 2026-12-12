package dev.stone.solsmod.copycat;

import dev.stone.solsmod.SolsMod;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.block.state.BlockState;

public class CopycatStairsBlockEntity extends CopycatTrapdoorBlockEntity {
    public CopycatStairsBlockEntity(BlockPos pos, BlockState state) {
        super(SolsMod.COPYCAT_STAIRS_BE, pos, state);
    }
}
