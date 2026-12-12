package dev.stone.solsmod.mixin;

import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.Mannequin;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin({LivingEntity.class})
public class NpcNoPushMixin {
    @Inject(
        method = {"pushEntities"},
        at = {@At("HEAD")},
        cancellable = true
    )
    private void solsmod$noNpcPush(CallbackInfo ci) {
        if ((Object)this instanceof Mannequin m && m.entityTags().contains("solsmod_npc")) {
            ci.cancel();
        }
    }
}
