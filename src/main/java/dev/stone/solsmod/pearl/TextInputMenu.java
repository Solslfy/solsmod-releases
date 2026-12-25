package dev.stone.solsmod.pearl;

import java.util.function.Consumer;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AnvilMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * A text box made from the vanilla anvil screen (so it also works for players without Solsmod): type in the name
 * field, then click the name tag on the right to confirm. Costs no XP, gives no items. Empty text = "turn it off".
 * Closing it with Esc goes back without changing anything.
 */
public class TextInputMenu extends AnvilMenu {
    private final Consumer<String> done;
    private final Runnable back;
    private final String blank;
    private String text;
    private boolean finished;

    public TextInputMenu(int id, Inventory inv, String initial, String blank, Consumer<String> done, Runnable back) {
        super(id, inv, ContainerLevelAccess.NULL);
        this.done = done;
        this.back = back;
        this.blank = blank;
        this.text = initial == null ? "" : initial;
        // a name tag in and a name tag out, named what you type: your game predicts the anvil's result itself while you
        // type, and when it matches what the server sends, the slot doesn't flick back and forth
        ItemStack paper = new ItemStack(Items.NAME_TAG);
        paper.set(DataComponents.CUSTOM_NAME, Component.literal(this.text));
        this.inputSlots.setItem(0, paper);
        this.createResult();
    }

    @Override
    public boolean setItemName(String name) {
        this.text = name == null ? "" : name;
        this.createResult();
        return true;
    }

    @Override
    public void createResult() {
        if (this.text == null) {
            return; // called by the anvil's constructor before ours runs
        }
        ItemStack confirm = new ItemStack(Items.NAME_TAG);
        if (this.text.isBlank()) {
            confirm.set(DataComponents.CUSTOM_NAME, Component.literal(this.blank));
        } else {
            confirm.set(DataComponents.CUSTOM_NAME, Component.literal(this.text));
        }
        this.resultSlots.setItem(0, confirm);
        this.broadcastChanges();
    }

    @Override
    protected boolean mayPickup(Player player, boolean hasStack) {
        return true;
    }

    @Override
    public void clicked(int slotId, int button, ContainerInput input, Player player) {
        if (slotId == 2 && !this.finished) {
            this.finished = true;
            String t = this.text.trim();
            if (player instanceof ServerPlayer sp) {
                sp.closeContainer();
            }
            this.done.accept(t);
        }
        // every other click does nothing: the paper and name tag are only for show
    }

    @Override
    public ItemStack quickMoveStack(Player player, int slot) {
        return ItemStack.EMPTY;
    }

    @Override
    public void removed(Player player) {
        this.inputSlots.setItem(0, ItemStack.EMPTY);
        this.inputSlots.setItem(1, ItemStack.EMPTY);
        this.resultSlots.setItem(0, ItemStack.EMPTY);
        this.setCarried(ItemStack.EMPTY);
        super.removed(player);
        if (!this.finished && player instanceof ServerPlayer sp) {
            sp.level().getServer().execute(this.back);
        }
    }

    @Override
    public boolean stillValid(Player player) {
        return true;
    }

    /** Opens a text box titled `title`; `done` gets the typed text, `back` runs if it's closed without confirming. */
    public static void open(ServerPlayer player, String title, String initial, Consumer<String> done, Runnable back) {
        open(player, title, initial, "Turn it off", done, back);
    }

    /** The same, with what the button says while nothing is typed. */
    public static void open(ServerPlayer player, String title, String initial, String blank, Consumer<String> done, Runnable back) {
        player.openMenu(new net.minecraft.world.SimpleMenuProvider(
            (id, inv, p) -> new TextInputMenu(id, inv, initial, blank, done, back), Component.literal(title)));
    }
}
