package dev.stone.solsmod.mixin;

import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

@Mixin({Entity.class})
public interface EntityFlagInvoker {
    @Invoker("setSharedFlag")
    void solsmod$setSharedFlag(int var1, boolean var2);
}
