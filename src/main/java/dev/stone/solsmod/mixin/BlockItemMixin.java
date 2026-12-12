package dev.stone.solsmod.mixin;

import dev.stone.solsmod.HotbarShuffle;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.context.BlockPlaceContext;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin({BlockItem.class})
public abstract class BlockItemMixin {
    @Inject(
        method = {"place"},
        at = {@At("RETURN")}
    )
    private void solsmod$afterPlace(BlockPlaceContext context, CallbackInfoReturnable<InteractionResult> cir) {
        if (context.getPlayer() instanceof ServerPlayer player
            && context.getHand() == InteractionHand.MAIN_HAND
            && ((InteractionResult)cir.getReturnValue()).consumesAction()) {
            HotbarShuffle.onBlockPlaced(player);
        }
    }
}
