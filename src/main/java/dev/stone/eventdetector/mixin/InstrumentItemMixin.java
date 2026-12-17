package dev.stone.eventdetector.mixin;

import dev.stone.eventdetector.DetectorEvents;
import dev.stone.eventdetector.DetectorMode;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.InstrumentItem;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin({InstrumentItem.class})
public abstract class InstrumentItemMixin {
    @Inject(
        method = {"use"},
        at = {@At("RETURN")}
    )
    private void eventdetector$hornBlown(Level level, Player player, InteractionHand hand, CallbackInfoReturnable<InteractionResult> cir) {
        if (level instanceof ServerLevel serverLevel && cir.getReturnValue() == InteractionResult.CONSUME) {
            DetectorEvents.fire(serverLevel.getServer(), player.getItemInHand(hand), DetectorMode.GOAT_HORN, serverLevel);
        }
    }
}
