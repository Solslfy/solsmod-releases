package dev.stone.solsmod.galaxy;

import java.util.List;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/** So many of one item, taken from the player's inventory. */
record Cost(String id, int count) {
    Item item() {
        return BuiltInRegistries.ITEM.getValue(Identifier.withDefaultNamespace(this.id));
    }

    /** Only plain ones count, so nobody pays with a named or special item by accident. */
    private boolean pays(ItemStack s) {
        return s.is(this.item()) && s.getComponentsPatch().isEmpty();
    }

    int has(ServerPlayer p) {
        int n = 0;
        for (int i = 0; i < Inventory.INVENTORY_SIZE; i++) {
            ItemStack s = p.getInventory().getItem(i);
            n += this.pays(s) ? s.getCount() : 0;
        }
        return n;
    }

    /** Creative players build for free. */
    static boolean canPay(ServerPlayer p, List<Cost> costs) {
        return p.isCreative() || costs.stream().allMatch(c -> c.has(p) >= c.count());
    }

    /** What they don't have yet, like "12 more Iron Ingot and 2 more Diamond". */
    static String missing(ServerPlayer p, List<Cost> costs) {
        List<String> out = costs.stream().filter(c -> c.has(p) < c.count()).map(c -> c.count() - c.has(p) + " more " + new ItemStack(c.item()).getHoverName().getString()).toList();
        return out.size() < 2 ? String.join("", out) : String.join(", ", out.subList(0, out.size() - 1)) + " and " + out.get(out.size() - 1);
    }

    /** Takes everything, or nothing and returns false when something is missing. */
    static boolean pay(ServerPlayer p, List<Cost> costs) {
        if (p.isCreative()) {
            return true;
        }
        if (!canPay(p, costs)) {
            return false;
        }
        for (Cost c : costs) {
            int left = c.count();
            for (int i = 0; i < Inventory.INVENTORY_SIZE && left > 0; i++) {
                ItemStack s = p.getInventory().getItem(i);
                if (c.pays(s)) {
                    int take = Math.min(left, s.getCount());
                    s.shrink(take);
                    left -= take;
                }
            }
        }
        p.getInventory().setChanged();
        return true;
    }
}
