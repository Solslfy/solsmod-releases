package dev.stone.solsmod.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.stone.solsmod.sub.SubSettings;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;

/**
 * A player's own tick (lava, fire, drowning, starving, the void) runs with their connection, not with their world, so
 * it needs the settings of the sub server they're in too.
 */
@Mixin(ServerPlayer.class)
public class SubSettingsPlayerTickMixin {
    @WrapMethod(method = "doTick")
    private void solsmod$inSub(Operation<Void> tick) {
        String before = SubSettings.enter(((ServerPlayer)(Object)this).level());
        try {
            tick.call();
        } finally {
            SubSettings.restore(before);
        }
    }
}
