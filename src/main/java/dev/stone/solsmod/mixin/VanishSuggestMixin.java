package dev.stone.solsmod.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.stone.solsmod.sub.Vanish;
import java.util.Collection;
import net.minecraft.commands.CommandSourceStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Commands don't suggest vanished players to anyone who may not know about them. */
@Mixin(CommandSourceStack.class)
public abstract class VanishSuggestMixin {
    @ModifyReturnValue(method = "getOnlinePlayerNames", at = @At("RETURN"))
    private Collection<String> solsmod$withoutVanished(Collection<String> names) {
        CommandSourceStack source = (CommandSourceStack) (Object) this;
        return names.stream().filter(n -> !Vanish.hiddenFrom(source, source.getServer().getPlayerList().getPlayerByName(n))).toList();
    }
}
