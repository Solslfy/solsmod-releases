package dev.stone.solsmod.mixin;

import dev.stone.solsmod.pearl.NpcNameTags;
import java.util.List;
import net.minecraft.network.syncher.SyncedDataHolder;
import net.minecraft.network.syncher.SynchedEntityData;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/** What players are sent about an NPC, both when it comes into view and when something changes. */
@Mixin(SynchedEntityData.class)
public class NpcNameTagMixin {
    @Shadow
    @Final
    private SyncedDataHolder entity;

    @Inject(method = "packDirty", at = @At("RETURN"), cancellable = true)
    private void solsmod$hideChangedNameTag(CallbackInfoReturnable<List<SynchedEntityData.DataValue<?>>> cir) {
        if (NpcNameTags.isNpc(this.entity)) {
            cir.setReturnValue(NpcNameTags.sneaking(cir.getReturnValue(), false));
        }
    }

    @Inject(method = "getNonDefaultValues", at = @At("RETURN"), cancellable = true)
    private void solsmod$hideNameTag(CallbackInfoReturnable<List<SynchedEntityData.DataValue<?>>> cir) {
        if (NpcNameTags.isNpc(this.entity)) {
            cir.setReturnValue(NpcNameTags.sneaking(cir.getReturnValue(), true));
        }
    }
}
