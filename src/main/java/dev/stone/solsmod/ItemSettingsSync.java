package dev.stone.solsmod;

import com.zack858.orbitalstrikewemmbu.OrbitalStrikeConfig;
import com.zack858.orbitalstrikewemmbu.OrbitalStrikeWemmbuMod;
import dev.stone.eventdetector.DetectorEvents;
import dev.stone.solsmod.pearl.PearlDrop;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;

public final class ItemSettingsSync {
    public static final String KEY_UNBREAKABLE = "sols_unbreakable";

    public static void register() {
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (server.getTickCount() % 20 == 0) {
                syncAll(server);
            }
        });
    }

    public static void syncAll(MinecraftServer server) {
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            Inventory inv = p.getInventory();

            for (int i = 0; i < inv.getContainerSize(); i++) {
                sync(p, inv.getItem(i));
            }
        }
    }

    public static boolean isSolsItem(ItemStack stack) {
        if (!stack.is(Items.FISHING_ROD) && !stack.is(Items.CROSSBOW)) {
            return false;
        } else {
            CustomData data = stack.get(DataComponents.CUSTOM_DATA);
            return data != null && data.copyTag().contains("item_uuid") ? true : DetectorEvents.isLinked(stack) || PearlDrop.isLinkedRod(stack);
        }
    }

    public static void stampUnbreakable(ItemStack stack, boolean unbreakable) {
        CompoundTag tag = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        tag.putBoolean("sols_unbreakable", unbreakable);
        stack.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
    }

    public static boolean isUnbreakable(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        if (data != null) {
            CompoundTag tag = data.copyTag();
            if (tag.contains("sols_unbreakable")) {
                return tag.getBooleanOr("sols_unbreakable", false);
            }
        }

        return OrbitalStrikeWemmbuMod.getConfig().isRodUnbreakable();
    }

    private static void sync(ServerPlayer p, ItemStack stack) {
        if (!stack.isEmpty() && isSolsItem(stack)) {
            OrbitalStrikeConfig cfg = OrbitalStrikeWemmbuMod.getConfig();
            CustomData data = stack.get(DataComponents.CUSTOM_DATA);
            boolean orbital = data != null && data.copyTag().contains("item_uuid");
            if (orbital) {
                if (stack.is(Items.FISHING_ROD) && stack.isDamageableItem()) {
                    int want = cfg.isRodUnbreakable() ? 0 : stack.getMaxDamage() - 1;
                    if (stack.getDamageValue() != want) {
                        stack.setDamageValue(want);
                    }
                }
            } else {
                if (data == null || !data.copyTag().contains("sols_unbreakable")) {
                    stampUnbreakable(stack, stack.is(Items.FISHING_ROD) && stack.isDamageableItem() && stack.getDamageValue() == 0);
                }
            }
        }
    }

    private ItemSettingsSync() {
    }
}
