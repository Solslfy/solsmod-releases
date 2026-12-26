package dev.stone.solsmod.galaxy;

import java.util.List;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

/** So many of one item, or of something from the workshop, taken from the player's inventory. */
record Cost(String id, int count) {
    private static final String PART = "part:";

    /** Paid with something the workshop builds or a machine makes, by its `Gear.id()` (a name, as gear can cost other gear). */
    static Cost part(String gear, int count) {
        return new Cost(PART + gear, count);
    }

    /** The gear it's paid with, or null when that's a normal item. */
    Gear gear() {
        return this.id.startsWith(PART) ? Gear.byId(this.id.substring(PART.length())) : null;
    }

    /** One of what it's paid with, as people see it. */
    ItemStack stack() {
        Gear part = this.gear();
        return part == null ? new ItemStack(this.item()) : part.stack();
    }

    Item item() {
        Gear part = this.gear();
        return part != null ? part.base : BuiltInRegistries.ITEM.getValue(Identifier.withDefaultNamespace(this.id));
    }

    /** Only plain ones count, so nobody pays with a named or special item by accident. */
    private boolean pays(ItemStack s) {
        Gear part = this.gear();
        return part != null ? Gear.of(s) == part : s.is(this.item()) && s.getComponentsPatch().isEmpty();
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
