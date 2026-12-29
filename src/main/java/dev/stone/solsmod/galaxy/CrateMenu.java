package dev.stone.solsmod.galaxy;

import dev.stone.solsmod.sub.SubServers;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** What's in a crate of a wreck. A click takes it. */
final class CrateMenu extends Panel {
    static final int FIRST = 10;
    static final int ALL = 49;
    private final Wreck wreck;
    private final List<ItemStack> in;

    private CrateMenu(int id, Inventory inv, ServerPlayer p, Wreck wreck, int crate) {
        super(id, inv, p, wreck.galaxy);
        this.wreck = wreck;
        this.in = wreck.crates.get(crate);
    }

    static void open(ServerPlayer p, Wreck wreck, int crate) {
        open(p, crate == wreck.crates.size() - 1 ? "Strongbox" : "Crate", (id, inv) -> new CrateMenu(id, inv, p, wreck, crate));
        p.level().playSound(null, p.blockPosition(), SoundEvents.BARREL_OPEN, SoundSource.BLOCKS, 0.7F, 1.0F);
    }

    @Override
    String closed() {
        return this.wreck.gone || !this.wreck.holds(this.player) ? "You left the wreck" : null;
    }

    @Override
    void draw() {
        for (int i = 0; i < this.in.size(); i++) {
            ItemStack s = this.in.get(i);
            this.put(FIRST + i, s.copy(), s.getHoverName().getString(), ChatFormatting.GOLD, lines("Click to take it", ChatFormatting.YELLOW), false, right -> this.take(s));
        }
        if (this.in.isEmpty()) {
            this.put(22, Items.PAPER, "Empty", ChatFormatting.GRAY, List.of(), null);
        } else {
            this.put(ALL, Items.HOPPER, "Take all", ChatFormatting.GOLD, List.of(), right -> List.copyOf(this.in).forEach(this::move));
        }
    }

    private void take(ItemStack s) {
        if (!this.in.contains(s)) { // (the very same one: someone else may have taken it)
            this.no("Someone just took that");
            return;
        }
        this.move(s);
    }

    private void move(ItemStack s) {
        ItemStack give = s.copy();
        this.player.getInventory().add(give);
        if (give.getCount() == s.getCount()) {
            this.no("Your inventory is full");
            return;
        }
        s.setCount(give.getCount()); // what didn't fit stays
        this.in.removeIf(ItemStack::isEmpty);
        this.galaxy.changed();
        this.galaxy.save(true); // both right away: a crash in between would give it twice, or lose it
        SubServers.savePlayer(this.player);
        this.player.level().playSound(null, this.player.blockPosition(), SoundEvents.ITEM_PICKUP, SoundSource.PLAYERS, 0.5F, 1.0F);
    }
}
