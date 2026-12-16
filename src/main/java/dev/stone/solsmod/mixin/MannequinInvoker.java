package dev.stone.solsmod.mixin;

import net.minecraft.world.entity.decoration.Mannequin;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(Mannequin.class)
public interface MannequinInvoker {
    /** Hides the grey "NPC" line under a mannequin's name. */
    @Invoker("setHideDescription")
    void solsmod$setHideDescription(boolean hide);

    @Invoker("setImmovable")
    void solsmod$setImmovable(boolean immovable);
}
