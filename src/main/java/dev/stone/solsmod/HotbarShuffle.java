package dev.stone.solsmod;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import net.minecraft.network.protocol.game.ClientboundSetHeldSlotPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;

public final class HotbarShuffle {
    private static final Set<UUID> ENABLED = new HashSet<>();

    public static boolean toggle(ServerPlayer player) {
        boolean on = !ENABLED.remove(player.getUUID());
        if (on) {
            ENABLED.add(player.getUUID());
        }

        return on;
    }

    public static boolean isEnabled(ServerPlayer player) {
        return ENABLED.contains(player.getUUID());
    }

    public static void onBlockPlaced(ServerPlayer player) {
        if (ENABLED.contains(player.getUUID())) {
            if (!player.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER)) {
                ENABLED.remove(player.getUUID());
            } else {
                player.level().getServer().execute(() -> shuffle(player));
            }
        }
    }

    private static void shuffle(ServerPlayer player) {
        if (!player.isRemoved()) {
            Inventory inventory = player.getInventory();
            List<Integer> blockSlots = new ArrayList<>();

            for (int slot = 0; slot < Inventory.getSelectionSize(); slot++) {
                ItemStack stack = inventory.getItem(slot);
                if (!stack.isEmpty() && stack.getItem() instanceof BlockItem) {
                    blockSlots.add(slot);
                }
            }

            if (!blockSlots.isEmpty()) {
                int pick = blockSlots.get(ThreadLocalRandom.current().nextInt(blockSlots.size()));
                if (pick != inventory.getSelectedSlot()) {
                    inventory.setSelectedSlot(pick);
                    player.connection.send(new ClientboundSetHeldSlotPacket(pick));
                }
            }
        }
    }

    public static void clearAll() {
        ENABLED.clear();
    }

    private HotbarShuffle() {
    }
}
