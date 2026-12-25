package dev.stone.solsmod.sorter;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemLore;

/**
 * The sorter's list as a chest menu, for players without Solsmod: the top two rows are the list (click one to take it
 * off), click an item in your own inventory to add it (you keep the item), Clear empties the list, and the third row is
 * what has to be the same for an item to match.
 */
public final class SorterListMenu extends ChestMenu {
    private static final int MATCH = 18;
    private static final int CLEAR = 30;
    private static final int CLOSE = 32;
    private static final int SIZE = 36;
    private static final List<Item> ICONS = List.of(Items.DIAMOND_SWORD, Items.ENCHANTED_BOOK, Items.NAME_TAG, Items.SMITHING_TABLE, Items.LOOM, Items.POTION,
        Items.LEATHER_CHESTPLATE, Items.WRITTEN_BOOK);
    private final SimpleContainer box;
    private final SorterHopperBlockEntity be;
    private final ServerPlayer player;

    private SorterListMenu(int id, Inventory inv, SimpleContainer box, SorterHopperBlockEntity be, ServerPlayer player) {
        super(MenuType.GENERIC_9x4, id, inv, box, 4);
        this.box = box;
        this.be = be;
        this.player = player;
        this.draw();
    }

    public static void open(ServerPlayer p, SorterHopperBlockEntity be) {
        p.openMenu(new SimpleMenuProvider((id, inv, pl) -> new SorterListMenu(id, inv, new SimpleContainer(SIZE), be, p),
            Component.literal("Sorter list: click your items to add")));
    }

    private static ItemStack named(ItemStack s, String name, ChatFormatting color, String... lore) {
        s.set(DataComponents.CUSTOM_NAME, Component.literal(name).withStyle(st -> st.withItalic(false).withColor(color)));
        List<Component> lines = new ArrayList<>();
        for (String l : lore) {
            lines.add(Component.literal(l).withStyle(st -> st.withItalic(false).withColor(ChatFormatting.GRAY)));
        }
        s.set(DataComponents.LORE, new ItemLore(lines));
        return s;
    }

    private void draw() {
        List<ItemStack> list = this.be.filter();
        for (int i = 0; i < SIZE; i++) {
            this.box.setItem(i, ItemStack.EMPTY);
        }
        for (int i = 0; i < list.size() && i < 18; i++) {
            ItemStack s = list.get(i).copyWithCount(1);
            List<Component> lore = new ArrayList<>();
            lore.add(Component.literal("Click to take it off the list").withStyle(st -> st.withItalic(false).withColor(ChatFormatting.GRAY)));
            s.set(DataComponents.LORE, new ItemLore(lore));
            this.box.setItem(i, s);
        }
        for (int i = 0; i < ICONS.size(); i++) {
            boolean counts = i == 0 ? (this.be.match() & SorterHopperBlockEntity.IGNORE_ITEM) == 0 : (this.be.match() & bit(i)) != 0;
            String what = i == 0 ? "Item type" : SorterHopperBlockEntity.DETAIL_NAMES[i - 1];
            this.box.setItem(MATCH + i, named(new ItemStack(ICONS.get(i)), what + ": " + (counts ? "counts" : "ignored"), counts ? ChatFormatting.GREEN : ChatFormatting.GRAY,
                counts ? "Has to be the same as on the list" : "Doesn't matter for this sorter", "Click to change"));
        }
        this.box.setItem(CLEAR, named(new ItemStack(Items.LAVA_BUCKET), "Clear the list", ChatFormatting.RED, list.size() + " of 18 items"));
        this.box.setItem(CLOSE, named(new ItemStack(Items.OAK_DOOR), "Close", ChatFormatting.GRAY));
        this.broadcastFullState();
    }

    private static int bit(int i) {
        return i == 0 ? SorterHopperBlockEntity.IGNORE_ITEM : 1 << i - 1;
    }

    @Override
    public void clicked(int slotId, int button, ContainerInput input, Player p) {
        // checked on every click: a build lock can come on while it's open
        if (this.be.isRemoved() || input != ContainerInput.PICKUP || slotId < 0
            || slotId != CLOSE && (!p.mayBuild() || dev.stone.solsmod.sub.SubServers.interactBlocked(p, this.player.level(), this.be.getBlockPos()))) {
            this.broadcastFullState();
            return;
        }
        if (slotId < 18) {
            if (slotId < this.be.filter().size()) {
                this.be.remove(slotId);
            }
        } else if (slotId >= MATCH && slotId < MATCH + ICONS.size()) {
            this.be.toggleDetail(bit(slotId - MATCH));
        } else if (slotId == CLEAR) {
            this.be.clearFilter();
        } else if (slotId == CLOSE) {
            this.player.closeContainer();
            return;
        } else if (slotId >= SIZE && slotId < this.slots.size()) {
            ItemStack yours = this.slots.get(slotId).getItem();
            if (!yours.isEmpty() && !this.be.add(yours)) {
                this.player.sendOverlayMessage(Component.literal("The list is full (18 items)").withStyle(ChatFormatting.RED));
            }
        } else {
            this.broadcastFullState();
            return;
        }
        this.player.level().playSound(null, this.be.getBlockPos(), SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.BLOCKS, 0.4F, 1.4F);
        this.draw();
    }

    @Override
    public ItemStack quickMoveStack(Player p, int slot) {
        return ItemStack.EMPTY;
    }

    @Override
    public boolean stillValid(Player p) {
        return !this.be.isRemoved() && p.distanceToSqr(net.minecraft.world.phys.Vec3.atCenterOf(this.be.getBlockPos())) < 64;
    }
}
