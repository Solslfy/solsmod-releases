package dev.stone.solsmod.galaxy;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** A page of the galaxy menu with its own buttons: a chest screen everyone has. Draws itself again after every click. */
abstract class PageMenu extends ChestMenu {
    static final int BACK = 45;
    static final int CLOSE = 53;
    private final SimpleContainer box;
    private final Map<Integer, Runnable> clicks = new HashMap<>();
    final ServerPlayer player;
    final Galaxy galaxy;

    PageMenu(int id, Inventory inv, ServerPlayer player, Galaxy galaxy) {
        this(id, inv, new SimpleContainer(54), player, galaxy);
    }

    private PageMenu(int id, Inventory inv, SimpleContainer box, ServerPlayer player, Galaxy galaxy) {
        super(MenuType.GENERIC_9x6, id, inv, box, 6);
        this.box = box;
        this.player = player;
        this.galaxy = galaxy;
    }

    abstract void draw();

    final void redraw() {
        this.box.clearContent();
        this.clicks.clear();
        this.draw();
        this.put(BACK, new ItemStack(Items.ARROW), "Back", ChatFormatting.YELLOW, List.of(), () -> GalaxyMenu.open(this.player, this.galaxy, GalaxyMenu.Page.MAIN));
        this.put(CLOSE, new ItemStack(Items.BARRIER), "Close", ChatFormatting.RED, List.of(), this.player::closeContainer);
    }

    /** A picture with lines under its name, and what a click on it does (or null for nothing). */
    final void put(int slot, ItemStack icon, String name, ChatFormatting color, List<Component> lore, Runnable click) {
        this.put(slot, icon, Gear.line(name, color), lore, click);
    }

    final void put(int slot, ItemStack icon, Component name, List<Component> lore, Runnable click) {
        icon.remove(net.minecraft.core.component.DataComponents.CUSTOM_DATA); // only a picture of it
        ItemStack s = GalaxyMenu.named(icon, "", ChatFormatting.WHITE, new ArrayList<>(lore), false);
        s.set(net.minecraft.core.component.DataComponents.CUSTOM_NAME, name);
        s.set(net.minecraft.core.component.DataComponents.ATTRIBUTE_MODIFIERS, net.minecraft.world.item.component.ItemAttributeModifiers.EMPTY);
        this.box.setItem(slot, s);
        if (click != null) {
            this.clicks.put(slot, click);
        }
    }

    /** What something costs, with what's missing in red. */
    final void costs(List<Component> lore, List<Cost> costs) {
        for (Cost x : costs) {
            int has = x.has(this.player);
            boolean ok = has >= x.count() || this.player.isCreative();
            lore.add(Component.literal((ok ? "\u2714 " : "\u2718 ") + x.count() + " ").append(x.stack().getHoverName().copy().withStyle(s -> s.withColor((net.minecraft.network.chat.TextColor) null)))
                .append(ok ? "" : " (you have " + has + ")").withStyle(s -> s.withItalic(false).withColor(ok ? ChatFormatting.GREEN : ChatFormatting.RED)));
        }
    }

    static Component gray(String text) {
        return Gear.line(text, ChatFormatting.GRAY);
    }

    static Component yellow(String text) {
        return Gear.line(text, ChatFormatting.YELLOW);
    }

    /** A text over as many lines as it takes: a line under an item doesn't wrap by itself. */
    static List<Component> wrapped(String text, ChatFormatting color) {
        List<Component> out = new ArrayList<>();
        StringBuilder line = new StringBuilder();
        for (String word : text.split(" ")) {
            if (line.length() + word.length() > 46) {
                out.add(Gear.line(line.toString().trim(), color));
                line.setLength(0);
            }
            line.append(word).append(' ');
        }
        out.add(Gear.line(line.toString().trim(), color));
        return out;
    }

    @Override
    public void clicked(int slot, int button, ContainerInput input, Player who) {
        this.setCarried(ItemStack.EMPTY);
        if (Galaxy.around(this.player.level()) != this.galaxy || this.galaxy.civ(this.player).startOver) {
            this.player.closeContainer();
            return;
        }
        Runnable click = input == ContainerInput.PICKUP || input == ContainerInput.QUICK_MOVE ? this.clicks.get(slot) : null;
        if (click != null) {
            this.player.level().playSound(null, this.player.blockPosition(), SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.PLAYERS, 0.4F, 1.4F);
            click.run();
        }
        if (this.player.containerMenu == this) {
            this.redraw(); // what they have may have changed too
            this.sendAllDataToRemote();
        }
    }

    @Override
    public ItemStack quickMoveStack(Player p, int slot) {
        return ItemStack.EMPTY;
    }

    @Override
    public boolean stillValid(Player p) {
        return true;
    }
}
