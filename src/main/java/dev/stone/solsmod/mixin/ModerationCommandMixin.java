package dev.stone.solsmod.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.brigadier.ParseResults;
import dev.stone.solsmod.sub.Moderation;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import org.spongepowered.asm.mixin.Mixin;

/** Muted players can't talk with commands (/msg, /me), and frozen players can only talk. */
@Mixin(Commands.class)
public class ModerationCommandMixin {
    @WrapMethod(method = "performCommand")
    private void solsmod$mayRun(ParseResults<CommandSourceStack> command, String typed, Operation<Void> perform) {
        if (Moderation.mayRun(command)) {
            perform.call(command, typed);
        }
    }
}
