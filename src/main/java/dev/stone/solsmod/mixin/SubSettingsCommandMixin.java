package dev.stone.solsmod.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.brigadier.ParseResults;
import dev.stone.solsmod.sub.SubSettings;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import org.spongepowered.asm.mixin.Mixin;

/**
 * A command uses (and changes) the settings of the sub server it's typed in. Typed commands don't come in like other
 * packets (SubSettingsPacketMixin): the network thread hands them straight to the server.
 */
@Mixin(Commands.class)
public class SubSettingsCommandMixin {
    @WrapMethod(method = "performCommand")
    private void solsmod$inSub(ParseResults<CommandSourceStack> command, String typed, Operation<Void> perform) {
        String before = SubSettings.enter(command.getContext().getSource().getLevel());
        try {
            perform.call(command, typed);
        } finally {
            SubSettings.restore(before);
        }
    }
}
