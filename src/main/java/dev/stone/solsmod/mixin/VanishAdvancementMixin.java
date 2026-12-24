package dev.stone.solsmod.mixin;

import com.llamalad7.mixinextras.injector.wrapmethod.WrapMethod;
import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import dev.stone.solsmod.sub.Vanish;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.server.PlayerAdvancements;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;

/** Only a vanished player hears about their advancements. */
@Mixin(PlayerAdvancements.class)
public abstract class VanishAdvancementMixin {
    @Shadow
    private ServerPlayer player;

    @WrapMethod(method = "award")
    private boolean solsmod$awardQuietly(AdvancementHolder advancement, String criterion, Operation<Boolean> original) {
        boolean[] got = new boolean[1];
        Vanish.quietly(this.player, () -> got[0] = original.call(advancement, criterion));
        return got[0];
    }
}
