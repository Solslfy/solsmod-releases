package dev.stone.solsmod.mixin;

import dev.stone.solsmod.SolsPolymer;
import eu.pb4.polymer.core.api.item.PolymerItemUtils;
import net.fabricmc.fabric.api.networking.v1.context.PacketContext;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.ItemInstance;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Redirect;

/**
 * A Solsmod player already has every Solsmod item in their own creative tabs, so the Solsmod server must not send
 * them again through Polymer's creative tab sync (that showed every Solsmod item twice). Not on a different version: the
 * numbers of its own items mean something else here, so it shows ours instead (since 1.99.2).
 */
@Pseudo
@Mixin(targets = "eu.pb4.polymer.core.impl.networking.payloads.s2c.PolymerCreativeTabContentAddS2CPayload")
public abstract class PolymerTabSyncMixin {
    @Redirect(method = "of", remap = false, at = @At(value = "INVOKE",
        target = "Leu/pb4/polymer/core/api/item/PolymerItemUtils;isPolymerServerItem(Lnet/minecraft/world/item/ItemInstance;Lnet/fabricmc/fabric/api/networking/v1/context/PacketContext;)Z"))
    private static boolean solsmod$skipOwnItems(ItemInstance stack, PacketContext context, int id, CreativeModeTab tab, ServerGamePacketListenerImpl handler) {
        if (solsmod$ours(stack) && SolsPolymer.hasSolsmodContext(context)) {
            return false;
        }
        return PolymerItemUtils.isPolymerServerItem(stack, context);
    }

    @Redirect(method = "groupEntries", remap = false, require = 0, at = @At(value = "INVOKE",
        target = "Leu/pb4/polymer/core/api/item/PolymerItemUtils;isPolymerServerItem(Lnet/minecraft/world/item/ItemInstance;Lnet/fabricmc/fabric/api/networking/v1/context/PacketContext;)Z"))
    private static boolean solsmod$skipOwnItemsGrouped(ItemInstance stack, PacketContext context) {
        if (solsmod$ours(stack) && SolsPolymer.hasSolsmodContext(context)) {
            return false;
        }
        return PolymerItemUtils.isPolymerServerItem(stack, context);
    }

    /** One of our items, or one of our items already turned into its vanilla stand-in (it keeps our item model). */
    private static boolean solsmod$ours(ItemInstance stack) {
        if (SolsPolymer.isOurs(BuiltInRegistries.ITEM.getKey(stack.typeHolder().value()))) {
            return true;
        }
        if (stack instanceof net.minecraft.world.item.ItemStack s) {
            net.minecraft.resources.Identifier model = s.get(net.minecraft.core.component.DataComponents.ITEM_MODEL);
            return model != null && SolsPolymer.isOurs(model);
        }
        return false;
    }
}
