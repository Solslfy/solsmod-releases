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
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemLore;

/**
 * The sorter's list as a chest menu, for players without Solsmod: the top two rows are the list (click one to take it
 * off), click an item in your own inventory to add it (you keep the item), and Clear empties the list.
 */
public final class SorterListMenu extends ChestMenu {
    private static final int CLEAR = 22;
    private static final int CLOSE = 26;
    private final SimpleContainer box;
    private final SorterHopperBlockEntity be;
    private final ServerPlayer player;

    private SorterListMenu(int id, Inventory inv, SimpleContainer box, SorterHopperBlockEntity be, ServerPlayer player) {
        super(MenuType.GENERIC_9x3, id, inv, box, 3);
        this.box = box;
        this.be = be;
        this.player = player;
        this.draw();
    }

    public static void open(ServerPlayer p, SorterHopperBlockEntity be) {
        p.openMenu(new SimpleMenuProvider((id, inv, pl) -> new SorterListMenu(id, inv, new SimpleContainer(27), be, p),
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
        for (int i = 0; i < 27; i++) {
            this.box.setItem(i, ItemStack.EMPTY);
        }
        for (int i = 0; i < list.size() && i < 18; i++) {
            ItemStack s = list.get(i).copyWithCount(1);
            List<Component> lore = new ArrayList<>();
            lore.add(Component.literal("Click to take it off the list").withStyle(st -> st.withItalic(false).withColor(ChatFormatting.GRAY)));
            s.set(DataComponents.LORE, new ItemLore(lore));
            this.box.setItem(i, s);
        }
        this.box.setItem(CLEAR, named(new ItemStack(Items.LAVA_BUCKET), "Clear the list", ChatFormatting.RED, list.size() + " of 18 items"));
        this.box.setItem(CLOSE, named(new ItemStack(Items.OAK_DOOR), "Close", ChatFormatting.GRAY));
        this.broadcastFullState();
    }

    @Override
    public void clicked(int slotId, int button, ContainerInput input, Player p) {
        if (this.be.isRemoved() || input != ContainerInput.PICKUP || slotId < 0) {
            this.broadcastFullState();
            return;
        }
        if (slotId < 18) {
            if (slotId < this.be.filter().size()) {
                this.be.remove(slotId);
            }
        } else if (slotId == CLEAR) {
            this.be.clearFilter();
        } else if (slotId == CLOSE) {
            this.player.closeContainer();
            return;
        } else if (slotId >= 27 && slotId < this.slots.size()) {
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
