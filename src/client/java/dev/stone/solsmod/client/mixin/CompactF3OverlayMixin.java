package dev.stone.solsmod.client.mixin;

import com.llamalad7.mixinextras.injector.ModifyExpressionValue;
import dev.stone.solsmod.client.CompactF3;
import java.util.Collection;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.DebugScreenOverlay;
import net.minecraft.client.gui.components.debug.DebugScreenEntryList;
import net.minecraft.resources.Identifier;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Compact F3 (CompactF3): draws the open F3 screen at 75% with only a few entries, graphs included. */
@Mixin(DebugScreenOverlay.class)
public abstract class CompactF3OverlayMixin {
    @Unique
    private boolean solsmod$pushed;

    @Inject(method = "extractRenderState", at = @At("HEAD"))
    private void solsmod$shrink(GuiGraphicsExtractor graphics, CallbackInfo ci) {
        solsmod$pushed = false;
        if (CompactF3.active()) {
            graphics.pose().pushMatrix();
            graphics.pose().scale(CompactF3.SCALE, CompactF3.SCALE);
            CompactF3.drawingSmall = true;
            solsmod$pushed = true;
        }
    }

    @Inject(method = "extractRenderState", at = @At("RETURN"))
    private void solsmod$unshrink(GuiGraphicsExtractor graphics, CallbackInfo ci) {
        if (solsmod$pushed) {
            graphics.pose().popMatrix();
            CompactF3.drawingSmall = false;
            solsmod$pushed = false;
        }
    }

    /** Only FPS, TPS and position. */
    @ModifyExpressionValue(method = "extractRenderState",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/components/debug/DebugScreenEntryList;getCurrentlyEnabled()Ljava/util/Collection;"))
    private Collection<Identifier> solsmod$fewerEntries(Collection<Identifier> shown) {
        return CompactF3.filter(shown);
    }

    /** Leave out the four "Debug charts: ... / To edit: ..." hint lines at the bottom of the left side. */
    @ModifyExpressionValue(method = "extractRenderState",
        at = @At(value = "INVOKE", target = "Lnet/minecraft/client/gui/components/debug/DebugScreenEntryList;isOverlayVisible()Z"))
    private boolean solsmod$noHints(boolean visible) {
        return visible && !CompactF3.drawingSmall;
    }
}
