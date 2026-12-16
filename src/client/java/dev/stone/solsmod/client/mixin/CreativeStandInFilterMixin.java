package dev.stone.solsmod.client.mixin;

import dev.stone.solsmod.SolsPolymer;
import java.util.Collection;
import java.util.Set;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * This game already has every Solsmod item in its creative tabs. A Solsmod server on a different version sends its
 * vanilla look-alikes of them too (a lodestone "Pearl Drop", ...), which showed every item twice: drop those.
 */
@Mixin(value = CreativeModeTab.class, priority = 2000)
public abstract class CreativeStandInFilterMixin {
    @Shadow
    private Collection<ItemStack> displayItems;
    @Shadow
    private Set<ItemStack> displayItemsSearchTab;

    @Inject(method = "buildContents", at = @At("TAIL"))
    private void solsmod$dropStandIns(CreativeModeTab.ItemDisplayParameters params, CallbackInfo ci) {
        this.displayItems.removeIf(CreativeStandInFilterMixin::solsmod$standIn);
        this.displayItemsSearchTab.removeIf(CreativeStandInFilterMixin::solsmod$standIn);
    }

    private static boolean solsmod$standIn(ItemStack s) {
        Identifier model = s.get(DataComponents.ITEM_MODEL);
        return model != null && SolsPolymer.isOurs(model) && !SolsPolymer.isOurs(BuiltInRegistries.ITEM.getKey(s.getItem()));
    }
}
