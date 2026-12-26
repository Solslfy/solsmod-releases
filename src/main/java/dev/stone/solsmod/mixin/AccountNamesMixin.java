package dev.stone.solsmod.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import dev.stone.solsmod.sub.Disguise;
import java.util.Collection;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.arguments.GameProfileArgument;
import net.minecraft.server.players.NameAndId;
import org.spongepowered.asm.mixin.Mixin;

/** /op, /ban, /whitelist and the like go by account: a disguise's name would mean a stranger who's really called that. */
@Mixin(GameProfileArgument.class)
public abstract class AccountNamesMixin {
    @WrapMethod(method = "getGameProfiles")
    private static Collection<NameAndId> solsmod$notDisguises(CommandContext<CommandSourceStack> c, String argument,
        Operation<Collection<NameAndId>> original) throws CommandSyntaxException {
        Collection<NameAndId> accounts = original.call(c, argument);
        for (NameAndId account : accounts) {
            if (Disguise.isOnlyDisguise(c.getSource().getServer(), account.name())) {
                throw Disguise.ONLY_DISGUISE.create(Disguise.disguiseSpelling(c.getSource().getServer(), account.name()));
            }
        }
        return accounts;
    }
}
