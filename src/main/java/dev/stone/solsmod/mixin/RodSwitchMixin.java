package dev.stone.solsmod.mixin;

import com.zack858.orbitalstrikewemmbu.OrbitalStrikeWemmbuMod;
import dev.stone.solsmod.pearl.PearlDrop;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.projectile.FishingHook;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin({ServerGamePacketListenerImpl.class})
public class RodSwitchMixin {
    @Shadow
    public ServerPlayer player;
    @Unique
    private int solsmod$oldSlot = -1;

    @Inject(
        method = {"handleSetCarriedItem"},
        at = {@At("HEAD")}
    )
    private void solsmod$rememberSlot(ServerboundSetCarriedItemPacket packet, CallbackInfo ci) {
        this.solsmod$oldSlot = this.player.getInventory().getSelectedSlot();
    }

    @Inject(
        method = {"handleSetCarriedItem"},
        at = {@At("TAIL")}
    )
    private void solsmod$dropOldCast(ServerboundSetCarriedItemPacket packet, CallbackInfo ci) {
        FishingHook hook = this.player.fishing;
        int old = this.solsmod$oldSlot;
        if (hook != null && old >= 0 && old != this.player.getInventory().getSelectedSlot()) {
            ItemStack oldRod = this.player.getInventory().getItem(old);
            if (oldRod.is(Items.FISHING_ROD) && PearlDrop.isLinkedRod(oldRod) && !OrbitalStrikeWemmbuMod.getConfig().isPearlDropDetectorRod()) {
                PearlDrop.pull(this.player, oldRod);
            }

            hook.discard();
            this.player.fishing = null;
        }
    }
}
