package dev.stone.solsmod.mixin;

import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Who really ran a command: /execute as changes the player it runs as, not this. */
@Mixin(CommandSourceStack.class)
public interface CommandSourceAccessor {
    @Accessor("source")
    CommandSource solsmod$source();
}
