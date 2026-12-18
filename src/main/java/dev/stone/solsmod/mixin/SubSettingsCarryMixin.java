package dev.stone.solsmod.mixin;

import dev.stone.solsmod.sub.SubSettings;
import net.minecraft.util.thread.BlockableEventLoop;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/** Work handed to the server for later (by a delayed action, or from inside a sub server) runs with the sub server settings it came from. */
@Mixin(BlockableEventLoop.class)
public class SubSettingsCarryMixin {
    @ModifyVariable(method = "execute(Ljava/lang/Runnable;)V", at = @At("HEAD"), argsOnly = true)
    private Runnable solsmod$carry(Runnable r) {
        String group = SubSettings.CARRY.get() != null ? SubSettings.CARRY.get() : SubSettings.currentGroup();
        return group == null ? r : SubSettings.within(group, r);
    }
}
