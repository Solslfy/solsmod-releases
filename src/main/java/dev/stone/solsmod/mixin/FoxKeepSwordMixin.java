package dev.stone.solsmod.mixin;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.animal.fox.Fox;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Fox Cannon foxes keep their sword: they never pick up (and swap it for) food or other items. */
@Mixin(Fox.class)
public class FoxKeepSwordMixin {
    @Inject(method = "canHoldItem", at = @At("HEAD"), cancellable = true)
    private void solsmod$keepSword(ItemStack stack, CallbackInfoReturnable<Boolean> cir) {
        if (((Fox) (Object) this).entityTags().contains(dev.stone.solsmod.FoxCannon.TAG)) {
            cir.setReturnValue(false);
        }
    }

    private boolean solsmod$keeps() {
        return ((Fox) (Object) this).entityTags().contains(dev.stone.solsmod.FoxCannon.TAG)
            && com.zack858.orbitalstrikewemmbu.OrbitalStrikeWemmbuMod.getConfig().isFoxKeepSwords();
    }

    /** Setting fox-keep-swords: a cannon fox's sword vanishes with it instead of dropping when it dies. */
    @Inject(method = "dropAllDeathLoot", at = @At("HEAD"))
    private void solsmod$noSwordOnDeath(ServerLevel level, net.minecraft.world.damagesource.DamageSource source, CallbackInfo ci) {
        if (this.solsmod$keeps()) {
            ((Fox) (Object) this).setItemSlot(net.minecraft.world.entity.EquipmentSlot.MAINHAND, ItemStack.EMPTY);
        }
    }

    /** ...and it never spits or drops it while alive either. */
    @Inject(method = {"spitOutItem", "dropItemStack"}, at = @At("HEAD"), cancellable = true)
    private void solsmod$noSwordDrop(ItemStack stack, CallbackInfo ci) {
        if (this.solsmod$keeps()) {
            ci.cancel();
        }
    }

    @Inject(method = "pickUpItem", at = @At("HEAD"), cancellable = true)
    private void solsmod$noPickUp(ServerLevel level, ItemEntity item, CallbackInfo ci) {
        if (((Fox) (Object) this).entityTags().contains(dev.stone.solsmod.FoxCannon.TAG)) {
            ci.cancel();
        }
    }
}
