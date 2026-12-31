package dev.stone.solsmod;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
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
import net.minecraft.world.level.ItemLike;

/**
 * A block's settings as a chest full of buttons: what players whose game can't show Solsmod's own screen get instead.
 * `draw` puts the buttons in, and runs again after every click. Nothing can be taken out of it or put in.
 */
public final class ClickMenu extends ChestMenu {
    private final ServerPlayer player;
    private final SimpleContainer box;
    private final BooleanSupplier usable;
    private final Consumer<ClickMenu> draw;
    private final Map<Integer, Runnable> buttons = new HashMap<>();
    private Consumer<ItemStack> yours;
    private int every;
    private int age;

    private ClickMenu(int id, Inventory inv, SimpleContainer box, int rows, ServerPlayer player, BooleanSupplier usable, Consumer<ClickMenu> draw) {
        super(switch (rows) {
            case 1 -> MenuType.GENERIC_9x1;
            case 2 -> MenuType.GENERIC_9x2;
            case 3 -> MenuType.GENERIC_9x3;
            case 4 -> MenuType.GENERIC_9x4;
            case 5 -> MenuType.GENERIC_9x5;
            default -> MenuType.GENERIC_9x6;
        }, id, inv, box, rows);
        this.player = player;
        this.box = box;
        this.usable = usable;
        this.draw = draw;
        this.redraw();
    }

    /** Opens it, with 1 to 6 rows. It closes by itself once `usable` says no (the block is gone, or they walked off). */
    public static void open(ServerPlayer p, String title, int rows, BooleanSupplier usable, Consumer<ClickMenu> draw) {
        p.openMenu(new SimpleMenuProvider((id, inv, pl) -> new ClickMenu(id, inv, new SimpleContainer(rows * 9), rows, p, usable, draw), Component.literal(title)));
    }

    /** For `draw`: a button, with gray lines under its name. */
    public void button(int slot, ItemLike item, String name, ChatFormatting color, Runnable click, String... lines) {
        ItemStack s = new ItemStack(item);
        s.set(DataComponents.CUSTOM_NAME, Component.literal(name).withStyle(st -> st.withItalic(false).withColor(color)));
        s.set(DataComponents.LORE, new ItemLore(Arrays.stream(lines)
            .<Component>map(l -> Component.literal(l).withStyle(st -> st.withItalic(false).withColor(ChatFormatting.GRAY))).toList()));
        this.button(slot, s, click);
    }

    /** For `draw`: a button that looks like this, name and lines included. */
    public void button(int slot, ItemStack look, Runnable click) {
        this.box.setItem(slot, look);
        this.buttons.put(slot, click);
    }

    /** For `draw`: draws itself again every so many ticks, for what changes by itself. */
    public void refresh(int ticks) {
        this.every = ticks;
    }

    @Override
    public void broadcastChanges() {
        if (this.every > 0 && ++this.age % this.every == 0) {
            this.box.clearContent();
            this.buttons.clear();
            this.draw.accept(this); // only what's different is sent
        }
        super.broadcastChanges();
    }

    public void closeButton(int slot) {
        this.button(slot, Items.OAK_DOOR, "Close", ChatFormatting.GRAY, this.player::closeContainer);
    }

    /** For `draw`: what a click on an item in their own inventory does. They keep the item. */
    public void yours(Consumer<ItemStack> click) {
        this.yours = click;
    }

    private void redraw() {
        this.box.clearContent();
        this.buttons.clear();
        this.draw.accept(this);
        this.broadcastFullState(); // the player's game moved the clicked item to their cursor
    }

    @Override
    public void clicked(int slotId, int button, ContainerInput input, Player p) {
        if (input == ContainerInput.PICKUP && this.usable.getAsBoolean()) {
            if (slotId >= 0 && slotId < this.box.getContainerSize()) {
                Runnable click = this.buttons.get(slotId);
                if (click != null) {
                    click.run();
                }
            } else if (slotId >= this.box.getContainerSize() && slotId < this.slots.size() && this.yours != null && this.slots.get(slotId).hasItem()) {
                this.yours.accept(this.slots.get(slotId).getItem().copy());
            }
        }
        if (this.player.containerMenu == this) { // a button can close it or open another one
            this.redraw();
        }
    }

    @Override
    public ItemStack quickMoveStack(Player p, int slot) {
        return ItemStack.EMPTY;
    }

    @Override
    public boolean stillValid(Player p) {
        return this.usable.getAsBoolean();
    }
}
