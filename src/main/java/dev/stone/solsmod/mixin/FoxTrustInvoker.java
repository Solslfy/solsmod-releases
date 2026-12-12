package dev.stone.solsmod.mixin;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.animal.fox.Fox;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/** Lets the Fox Cannon make its foxes trust their owner (so they don't run away from them). */
@Mixin(Fox.class)
public interface FoxTrustInvoker {
    @Invoker("addTrustedEntity")
    void solsmod$trust(LivingEntity entity);

    @Invoker("setSleeping")
    void solsmod$setSleeping(boolean sleeping);
}
