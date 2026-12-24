package dev.stone.solsmod.mixin;

import dev.stone.solsmod.sub.Vanish;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.saveddata.maps.MapItemSavedData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** Vanished players aren't on others' copies of their map, like someone wearing a pumpkin. */
@Mixin(MapItemSavedData.class)
public abstract class VanishMapMixin {
    @Inject(method = "hasMapInvisibilityItemEquipped", at = @At("HEAD"), cancellable = true)
    private static void solsmod$notOnMaps(Player p, CallbackInfoReturnable<Boolean> cir) {
        if (Vanish.is(p)) {
            cir.setReturnValue(true);
        }
    }
}
