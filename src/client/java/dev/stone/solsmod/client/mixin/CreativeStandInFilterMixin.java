package dev.stone.solsmod.client.mixin;

import dev.stone.solsmod.SolsPolymer;
import dev.stone.solsmod.client.SolsModClient;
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
 * This game has every Solsmod item in its creative tabs itself, and a Solsmod server can send its vanilla look-alikes of
 * them too (a lodestone "Pearl Drop", ...). Only one of the two works, so only that one is shown: ours when the server has
 * exactly the same items, the server's when it has another version (none on a server without Solsmod).
 */
@Mixin(value = CreativeModeTab.class, priority = 2000)
public abstract class CreativeStandInFilterMixin {
    @Shadow
    private Collection<ItemStack> displayItems;
    @Shadow
    private Set<ItemStack> displayItemsSearchTab;

    @Inject(method = "buildContents", at = @At("TAIL"))
    private void solsmod$dropStandIns(CreativeModeTab.ItemDisplayParameters params, CallbackInfo ci) {
        boolean ours = SolsModClient.serverSharesOurs();
        this.displayItems.removeIf(s -> ours ? solsmod$standIn(s) : solsmod$own(s));
        this.displayItemsSearchTab.removeIf(s -> ours ? solsmod$standIn(s) : solsmod$own(s));
    }

    private static boolean solsmod$standIn(ItemStack s) {
        Identifier model = s.get(DataComponents.ITEM_MODEL);
        return model != null && SolsPolymer.isOurs(model) && !solsmod$own(s);
    }

    private static boolean solsmod$own(ItemStack s) {
        return SolsPolymer.isOurs(BuiltInRegistries.ITEM.getKey(s.getItem()));
    }
}
