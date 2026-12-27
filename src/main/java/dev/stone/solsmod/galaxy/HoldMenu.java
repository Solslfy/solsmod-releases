package dev.stone.solsmod.galaxy;

import dev.stone.solsmod.sub.SubServers;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** What was collected from destroyed planets, a shulker box in each slot. A click takes one along. */
final class HoldMenu extends Panel {
    private static final int PER_PAGE = 45;
    static final int BEFORE = 45;
    static final int ALL = 49;
    static final int NEXT = 51;
    private final Supplier<List<Haul>> hauls;
    private final Supplier<String> closed;
    private int page;

    private HoldMenu(int id, Inventory inv, ServerPlayer p, Galaxy g, Supplier<List<Haul>> hauls, Supplier<String> closed) {
        super(id, inv, p, g);
        this.hauls = hauls;
        this.closed = closed;
    }

    static void open(ServerPlayer p, Galaxy g, Supplier<List<Haul>> hauls, Supplier<String> closed) {
        open(p, "Hold: click a box to take it", (id, inv) -> new HoldMenu(id, inv, p, g, hauls, closed));
    }

    @Override
    String closed() {
        return this.closed.get();
    }

    private record Shown(Haul haul, Haul.Box box) {
    }

    @Override
    void draw() {
        List<Shown> all = new ArrayList<>();
        List<Component> about = new ArrayList<>();
        for (Haul h : this.hauls.get()) {
            List<Haul.Box> boxes = h.boxes();
            boxes.forEach(b -> all.add(new Shown(h, b)));
            about.add(Gear.line(h.name + ": " + boxes.size() + (boxes.size() == 1 ? " box" : " boxes") + (h.done ? "" : ", still collecting"), ChatFormatting.GRAY));
        }
        int pages = Math.max(1, (all.size() + PER_PAGE - 1) / PER_PAGE);
        this.page = Math.clamp(this.page, 0, pages - 1);
        for (int i = 0; i < PER_PAGE && this.page * PER_PAGE + i < all.size(); i++) {
            Shown s = all.get(this.page * PER_PAGE + i);
            ItemStack icon = s.haul.stack(s.box);
            List<Component> lore = new ArrayList<>();
            if (s.box.loose()) {
                lore.add(Gear.line("From " + s.haul.name, ChatFormatting.GRAY));
            } else {
                lore.add(Gear.line(s.box.count() + " things from " + s.haul.name, ChatFormatting.GRAY));
            }
            lore.add(Gear.line(this.player.getInventory().getFreeSlot() < 0 ? "Your inventory is full" : "Click to take it", this.player.getInventory().getFreeSlot() < 0 ? ChatFormatting.RED : ChatFormatting.YELLOW));
            this.put(i, icon, s.box.loose() ? icon.getHoverName().getString() : "Salvage from " + s.haul.name, ChatFormatting.GOLD, lore, false, right -> this.take(s));
        }
        if (all.isEmpty()) {
            this.put(22, Items.PAPER, "Nothing in here", ChatFormatting.GRAY, lines("What a Planet Cracker leaves of a planet|ends up here, in shulker boxes", ChatFormatting.GRAY), null);
        } else {
            about.add(Gear.line("Click: take as many as you can carry", ChatFormatting.YELLOW));
            this.put(ALL, Items.HOPPER, "Take all", ChatFormatting.GOLD, about, right -> this.takeAll());
        }
        if (this.page > 0) {
            this.put(BEFORE, Items.ARROW, "Previous page", ChatFormatting.YELLOW, List.of(), right -> this.page--);
        }
        if (this.page < pages - 1) {
            this.put(NEXT, Items.ARROW, "Next page", ChatFormatting.YELLOW, List.of(), right -> this.page++);
        }
    }

    private void take(Shown wanted) {
        if (this.player.getInventory().getFreeSlot() < 0) {
            this.no("Your inventory is full: make room for a box first");
            return;
        }
        // as it is now: someone else may have taken one since this was drawn
        Haul.Box box = this.hauls.get().contains(wanted.haul) ? wanted.haul.boxes().stream().filter(b -> b.same(wanted.box)).findFirst().orElse(null) : null;
        if (box == null) {
            this.no("Someone just took that one");
            return;
        }
        this.hand(wanted.haul, box);
        this.saved();
    }

    private void takeAll() {
        int took = 0;
        for (Haul h : List.copyOf(this.hauls.get())) {
            for (Haul.Box box : h.boxes()) {
                if (this.player.getInventory().getFreeSlot() < 0) {
                    break;
                }
                this.hand(h, box);
                took++;
            }
        }
        if (took == 0) {
            this.no("Your inventory is full: make room for a box first");
            return;
        }
        this.saved();
    }

    private void hand(Haul h, Haul.Box box) {
        ItemStack s = h.stack(box);
        h.take(box);
        if (!this.player.getInventory().add(s) && !s.isEmpty()) {
            this.player.drop(s, false); // can't happen: there was a free slot
        }
    }

    /** Both on the disk right away: a crash in between would give a box twice, or lose it. */
    private void saved() {
        this.galaxy.hauls.removeIf(h -> h.done && h.isEmpty());
        this.galaxy.changed();
        this.galaxy.save(true);
        SubServers.savePlayer(this.player);
        this.player.level().playSound(null, this.player.blockPosition(), SoundEvents.SHULKER_BOX_CLOSE, SoundSource.PLAYERS, 0.8F, 1.2F);
    }
}
