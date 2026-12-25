package dev.stone.solsmod.client.mixin;

import dev.stone.solsmod.SolsPolymer;
import dev.stone.solsmod.client.SolsModClient;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.MultiPlayerGameMode;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * A Solsmod item that still gets into a creative inventory (a saved hotbar) on a server that doesn't have the same ones:
 * telling the server about it would disconnect us, or give another item. It's taken away instead.
 */
@Mixin(MultiPlayerGameMode.class)
public abstract class CreativeOwnItemMixin {
    @Shadow
    @Final
    private Minecraft minecraft;

    @Inject(method = "handleCreativeModeItemAdd", at = @At("HEAD"), cancellable = true)
    private void solsmod$notHere(ItemStack stack, int slot, CallbackInfo ci) {
        if (this.solsmod$unknown(stack)) {
            if (slot >= 0 && slot < this.minecraft.player.inventoryMenu.slots.size()) {
                this.minecraft.player.inventoryMenu.getSlot(slot).set(ItemStack.EMPTY);
            }
            ci.cancel();
        }
    }

    @Inject(method = "handleCreativeModeItemDrop", at = @At("HEAD"), cancellable = true)
    private void solsmod$notHere(ItemStack stack, CallbackInfo ci) {
        if (this.solsmod$unknown(stack)) {
            ci.cancel();
        }
    }

    private boolean solsmod$unknown(ItemStack stack) {
        if (this.minecraft.player == null || !SolsPolymer.isOurs(BuiltInRegistries.ITEM.getKey(stack.getItem())) || SolsModClient.serverSharesOurs()) {
            return false;
        }
        this.minecraft.player.sendOverlayMessage(Component.literal("This server doesn't have your version of " + stack.getHoverName().getString()).withStyle(ChatFormatting.RED));
        return true;
    }
}
