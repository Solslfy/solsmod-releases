package dev.stone.solsmod.copycat;

import net.minecraft.core.BlockPos;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.BlockBehaviour.Properties;
import net.minecraft.world.level.block.state.properties.BlockSetType;
import net.minecraft.world.phys.BlockHitResult;

public class CopycatTrapdoorBlock extends TrapDoorBlock implements EntityBlock {
    public CopycatTrapdoorBlock(Properties properties) {
        super(BlockSetType.OAK, properties);
    }

    @Override
    protected InteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
        if (stack.getItem() instanceof BlockItem blockItem && !(blockItem.getBlock() instanceof CopycatTrapdoorBlock)) {
            BlockState copy = blockItem.getBlock().defaultBlockState();
            if (CopycatPanelBlock.canCopy(copy, level, pos) && level.getBlockEntity(pos) instanceof CopycatTrapdoorBlockEntity be) {
                BlockState old = be.getCopied();
                if (old != null) {
                    return InteractionResult.TRY_WITH_EMPTY_HAND;
                } else if (level.isClientSide()) {
                    return InteractionResult.SUCCESS;
                } else {
                    boolean creative = player.getAbilities().instabuild;
                    be.setCopied(copy);
                    level.sendBlockUpdated(pos, state, state, 3);
                    if (!creative) {
                        stack.shrink(1);
                    }

                    SoundType sound = copy.getSoundType();
                    level.playSound(null, pos, sound.getPlaceSound(), SoundSource.BLOCKS, (sound.getVolume() + 1.0F) / 2.0F, sound.getPitch() * 0.8F);
                    return InteractionResult.SUCCESS_SERVER;
                }
            } else {
                return InteractionResult.TRY_WITH_EMPTY_HAND;
            }
        } else {
            return InteractionResult.TRY_WITH_EMPTY_HAND;
        }
    }

    @Override
    protected float getShadeBrightness(BlockState state, BlockGetter level, BlockPos pos) {
        return 1.0F;
    }

    @Override
    protected boolean propagatesSkylightDown(BlockState state) {
        return true;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new CopycatTrapdoorBlockEntity(pos, state);
    }
}
