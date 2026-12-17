package dev.stone.eventdetector.mixin;

import com.zack858.orbitalstrikewemmbu.OrbitalItems;
import com.zack858.orbitalstrikewemmbu.OrbitalStrikeWemmbuMod;
import dev.stone.eventdetector.DetectorEvents;
import dev.stone.eventdetector.DetectorMode;
import dev.stone.solsmod.ItemSettingsSync;
import dev.stone.solsmod.RodReel;
import dev.stone.solsmod.pearl.PearlDrop;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.FishingRodItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin({FishingRodItem.class})
public abstract class FishingRodItemMixin {
    @Inject(
        method = {"use"},
        at = {@At("HEAD")},
        cancellable = true
    )
    private void eventdetector$holdReel(Level level, Player player, InteractionHand hand, CallbackInfoReturnable<InteractionResult> cir) {
        if (player.fishing != null && RodReel.isWaiting(player)) {
            cir.setReturnValue(InteractionResult.FAIL);
        }
    }

    @Inject(
        method = {"use"},
        at = {@At("RETURN")}
    )
    private void eventdetector$rodCast(Level level, Player player, InteractionHand hand, CallbackInfoReturnable<InteractionResult> cir) {
        if (level instanceof ServerLevel) {
            ItemStack held = player.getItemInHand(hand);
            if (ItemSettingsSync.isUnbreakable(held)
                && held.isDamageableItem()
                && held.getDamageValue() > 0
                && (DetectorEvents.isLinked(held) || PearlDrop.isLinkedRod(held))) {
                held.setDamageValue(0);
            }
        }

        if (level instanceof ServerLevel serverLevel && player.fishing != null && player.fishing.tickCount == 0) {
            ItemStack rod = player.getItemInHand(hand);
            boolean pearlRod = OrbitalStrikeWemmbuMod.getConfig().isPearlDropDetectorRod() && PearlDrop.isLinkedRod(rod) && player instanceof ServerPlayer;
            if (pearlRod) {
                PearlDrop.pull((ServerPlayer)player, rod);
            }

            if (DetectorEvents.isLinked(rod) || pearlRod) {
                if (DetectorEvents.isLinked(rod)) {
                    DetectorEvents.fire(serverLevel.getServer(), rod.copy(), DetectorMode.FISHING_ROD, serverLevel);
                }

                if (ItemSettingsSync.isUnbreakable(rod)) {
                    rod.setDamageValue(0);
                    double reel = OrbitalStrikeWemmbuMod.getConfig().getRodReelDelay();
                    if (reel > 0.0 && player instanceof ServerPlayer sp) {
                        RodReel.start(sp, player.fishing, reel);
                    }

                    return;
                }

                if (OrbitalStrikeWemmbuMod.getConfig().getRodBreakDelay() > 0.0 && player instanceof ServerPlayer sp) {
                    OrbitalItems.breakRodLater(sp, hand, rod);
                    return;
                }

                Item item = rod.getItem();
                rod.shrink(1);
                player.onEquippedItemBroken(item, hand.asEquipmentSlot());
            }
        }
    }
}
