package dev.stone.solsmod.client.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.stone.solsmod.client.CompactF3;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/**
 * While compact F3 is drawn at 75%, the screen is reported 1/0.75 bigger, so the right column, graphs and
 * pie chart (which place themselves from the screen size) still sit on the right and bottom edges.
 */
@Mixin(GuiGraphicsExtractor.class)
public abstract class CompactF3SizeMixin {
    @ModifyReturnValue(method = "guiWidth", at = @At("RETURN"))
    private int solsmod$width(int width) {
        return CompactF3.scaled(width);
    }

    @ModifyReturnValue(method = "guiHeight", at = @At("RETURN"))
    private int solsmod$height(int height) {
        return CompactF3.scaled(height);
    }
}
