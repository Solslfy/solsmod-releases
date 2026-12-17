package dev.stone.solsmod.mixin;

import com.zack858.orbitalstrikewemmbu.OrbitalStrikeWemmbuMod;
import dev.stone.eventdetector.EventDetectorMod;
import net.minecraft.world.item.ItemStackTemplate;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.level.Level;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** The Event Detector recipe only works while /solsmod set detector-recipe is true (off by default). */
@Mixin(ShapedRecipe.class)
public class DetectorRecipeMixin {
    @Shadow
    @Final
    private ItemStackTemplate result;

    @Inject(method = "matches(Lnet/minecraft/world/item/crafting/CraftingInput;Lnet/minecraft/world/level/Level;)Z", at = @At("HEAD"), cancellable = true)
    private void solsmod$detectorRecipe(CraftingInput input, Level level, CallbackInfoReturnable<Boolean> cir) {
        if (this.result.item().value() == EventDetectorMod.EVENT_DETECTOR_ITEM && !OrbitalStrikeWemmbuMod.getConfig().isDetectorRecipe()) {
            cir.setReturnValue(false);
        }
    }
}
