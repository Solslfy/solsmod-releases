package dev.stone.solsmod.client.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.stone.solsmod.client.CompactF3;
import java.util.List;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.util.profiling.ResultField;
import org.joml.Matrix3x2fStack;
import org.joml.Vector2f;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * While compact F3 is drawn at 75%, the screen is reported 1/0.75 bigger, so the right column, graphs and
 * pie chart (which place themselves from the screen size) still sit on the right and bottom edges.
 */
@Mixin(GuiGraphicsExtractor.class)
public abstract class CompactF3SizeMixin {
    @Unique
    private static boolean solsmod$inPie;

    @Shadow
    public abstract Matrix3x2fStack pose();

    @Shadow
    public abstract void profilerChart(List<ResultField> chartData, int x0, int y0, int x1, int y1);

    @ModifyReturnValue(method = "guiWidth", at = @At("RETURN"))
    private int solsmod$width(int width) {
        return CompactF3.scaled(width);
    }

    @ModifyReturnValue(method = "guiHeight", at = @At("RETURN"))
    private int solsmod$height(int height) {
        return CompactF3.scaled(height);
    }

    /**
     * The profiler pie (F3 + 1) is drawn on its own, at fixed screen coordinates that ignore the 75% shrink.
     * Shrink its box the same way as everything else, or it's full size and hangs off the bottom right.
     */
    @Inject(method = "profilerChart", at = @At("HEAD"), cancellable = true)
    private void solsmod$smallPie(List<ResultField> chartData, int x0, int y0, int x1, int y1, CallbackInfo ci) {
        if (!CompactF3.drawingSmall || solsmod$inPie) return;
        Vector2f a = pose().transformPosition(x0, y0, new Vector2f());
        Vector2f b = pose().transformPosition(x1, y1, new Vector2f());
        solsmod$inPie = true;
        try {
            profilerChart(chartData, Math.round(a.x), Math.round(a.y), Math.round(b.x), Math.round(b.y));
        } finally {
            solsmod$inPie = false;
        }
        ci.cancel();
    }
}
