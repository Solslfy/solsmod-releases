package dev.stone.solsmod.mixin;

import com.mojang.math.Transformation;
import net.minecraft.util.Brightness;
import net.minecraft.world.entity.Display;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin(Display.class)
public interface DisplayInvoker {
    @Invoker("setGlowColorOverride")
    void solsmod$setGlowColor(int color);

    @Invoker("setBrightnessOverride")
    void solsmod$setBrightness(Brightness brightness);

    @Invoker("setViewRange")
    void solsmod$setViewRange(float range);

    @Invoker("setTransformation")
    void solsmod$setTransformation(Transformation transformation);
}
