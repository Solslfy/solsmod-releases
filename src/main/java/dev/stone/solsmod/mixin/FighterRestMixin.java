package dev.stone.solsmod.mixin;

import dev.stone.solsmod.galaxy.GalaxyEvents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** You can sleep next to the soldiers and guards who look after a galaxy's planet: "there are monsters nearby" isn't about them. */
@Mixin(Monster.class)
public abstract class FighterRestMixin {
    @Inject(method = "isPreventingPlayerRest", at = @At("HEAD"), cancellable = true)
    private void solsmod$guardsLetYouSleep(ServerLevel level, Player player, CallbackInfoReturnable<Boolean> cir) {
        if (GalaxyEvents.letsSleep((Monster) (Object) this)) {
            cir.setReturnValue(false);
        }
    }
}
