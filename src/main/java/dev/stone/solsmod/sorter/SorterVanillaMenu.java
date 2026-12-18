package dev.stone.solsmod.sorter;

import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemLore;

/**
 * The sorter's inventory for players without Solsmod: one chest row with the sorter's 5 slots and a "Sorting list"
 * button (vanilla's hopper screen can't have buttons). Solsmod players get the hopper screen with an Edit list button.
 */
public final class SorterVanillaMenu extends ChestMenu {
    private static final int BUTTON = 8;
    private final SorterHopperBlockEntity be;
    private final ServerPlayer player;

    /** Slots 0-4 are the sorter's own; 5-7 are blank; 8 is the button. */
    private static final class View implements Container {
        private final SorterHopperBlockEntity be;

        View(SorterHopperBlockEntity be) {
            this.be = be;
        }

        @Override
        public int getContainerSize() {
            return 9;
        }

        @Override
        public boolean isEmpty() {
            return this.be.isEmpty();
        }

        @Override
        public ItemStack getItem(int i) {
            if (i < 5) {
                return this.be.getItem(i);
            }
            if (i == BUTTON) {
                ItemStack b = new ItemStack(Items.WRITABLE_BOOK);
                b.set(DataComponents.CUSTOM_NAME, Component.literal("Sorting list").withStyle(s -> s.withItalic(false).withColor(ChatFormatting.AQUA)));
                b.set(DataComponents.LORE, new ItemLore(List.of(
                    Component.literal(this.be.filter().size() + " of 18 items. Click to change it").withStyle(s -> s.withItalic(false).withColor(ChatFormatting.GRAY)))));
                return b;
            }
            ItemStack pane = new ItemStack(net.minecraft.core.registries.BuiltInRegistries.ITEM.getValue(net.minecraft.resources.Identifier.withDefaultNamespace("gray_stained_glass_pane")));
            pane.set(DataComponents.CUSTOM_NAME, Component.literal(" "));
            return pane;
        }

        @Override
        public ItemStack removeItem(int i, int count) {
            return i < 5 ? this.be.removeItem(i, count) : ItemStack.EMPTY;
        }

        @Override
        public ItemStack removeItemNoUpdate(int i) {
            return i < 5 ? this.be.removeItemNoUpdate(i) : ItemStack.EMPTY;
        }

        @Override
        public void setItem(int i, ItemStack stack) {
            if (i < 5) {
                this.be.setItem(i, stack);
            }
        }

        @Override
        public boolean canPlaceItem(int i, ItemStack stack) {
            return i < 5;
        }

        @Override
        public void setChanged() {
            this.be.setChanged();
        }

        @Override
        public boolean stillValid(Player p) {
            return this.be.stillValid(p);
        }

        @Override
        public void clearContent() {
        }
    }

    private SorterVanillaMenu(int id, Inventory inv, SorterHopperBlockEntity be, ServerPlayer player) {
        super(MenuType.GENERIC_9x1, id, inv, new View(be), 1);
        this.be = be;
        this.player = player;
    }

    public static void open(ServerPlayer p, SorterHopperBlockEntity be) {
        p.openMenu(new SimpleMenuProvider((id, inv, pl) -> new SorterVanillaMenu(id, inv, be, p), be.getDisplayName()));
    }

    @Override
    public void clicked(int slotId, int button, ContainerInput input, Player p) {
        if (slotId >= 5 && slotId < 9) {
            if (slotId == BUTTON && input == ContainerInput.PICKUP) {
                SorterListMenu.open(this.player, this.be);
            } else {
                this.broadcastFullState();
            }
            return;
        }
        super.clicked(slotId, button, input, p);
    }

    @Override
    public ItemStack quickMoveStack(Player p, int index) {
        var slot = this.slots.get(index);
        if (!slot.hasItem() || index >= 5 && index < 9) {
            return ItemStack.EMPTY;
        }
        ItemStack stack = slot.getItem();
        ItemStack copy = stack.copy();
        if (index < 5) {
            if (!this.moveItemStackTo(stack, 9, this.slots.size(), true)) {
                return ItemStack.EMPTY;
            }
        } else if (!this.moveItemStackTo(stack, 0, 5, false)) {
            return ItemStack.EMPTY;
        }
        if (stack.isEmpty()) {
            slot.setByPlayer(ItemStack.EMPTY);
        } else {
            slot.setChanged();
        }
        return copy;
    }

    @Override
    public boolean stillValid(Player p) {
        return !this.be.isRemoved() && this.be.stillValid(p);
    }
}
