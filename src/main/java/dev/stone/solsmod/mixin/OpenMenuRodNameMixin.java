package dev.stone.solsmod.mixin;

import dev.stone.solsmod.pearl.PearlDrop;
import java.util.OptionalInt;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.MenuProvider;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin({ServerPlayer.class})
public class OpenMenuRodNameMixin {
    @Inject(
        method = {"openMenu"},
        at = {@At("RETURN")}
    )
    private void solsmod$refreshRodNames(MenuProvider provider, CallbackInfoReturnable<OptionalInt> cir) {
        if (((OptionalInt)cir.getReturnValue()).isPresent()) {
            PearlDrop.refreshRodNames((ServerPlayer)(Object)this);
        }
    }
}
