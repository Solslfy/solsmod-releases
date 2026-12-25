package dev.stone.solsmod.mixin;

import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.commands.BanPlayerCommands;
import net.minecraft.server.commands.KickCommand;
import net.minecraft.server.commands.PardonCommand;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** The game's own /kick, /ban and /pardon aren't added: Moderation has them, written the same way, with ranks and lengths. */
@Mixin({KickCommand.class, BanPlayerCommands.class, PardonCommand.class})
public class ModerationReplaceMixin {
    @Inject(method = "register", at = @At("HEAD"), cancellable = true)
    private static void solsmod$ours(CommandDispatcher<CommandSourceStack> dispatcher, CallbackInfo ci) {
        ci.cancel();
    }
}
