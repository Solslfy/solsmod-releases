package dev.stone.solsmod.mixin;

import com.llamalad7.mixinextras.injector.ModifyReturnValue;
import dev.stone.solsmod.sub.Vanish;
import java.util.List;
import net.minecraft.network.chat.Component;
import net.minecraft.world.damagesource.CombatEntry;
import net.minecraft.world.damagesource.CombatTracker;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;

/** Whoever a vanished player kills "died": the message doesn't say by whom. */
@Mixin(CombatTracker.class)
public abstract class VanishKillMixin {
    @Shadow
    @Final
    private List<CombatEntry> entries;
    @Shadow
    @Final
    private LivingEntity mob;

    @ModifyReturnValue(method = "getDeathMessage", at = @At("RETURN"))
    private Component solsmod$byNobody(Component message) {
        return Vanish.is(this.mob.getKillCredit()) || this.entries.stream().anyMatch(e -> Vanish.is(e.source().getEntity()))
            ? Component.translatable("death.attack.generic", this.mob.getDisplayName()) : message;
    }
}
