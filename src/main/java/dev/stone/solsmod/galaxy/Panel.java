package dev.stone.solsmod.galaxy;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiFunction;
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
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.item.component.ItemLore;

/** A console of the Planet Cracker, or anything else shown as a chest full of buttons. It keeps itself up to date while it's open. */
abstract class Panel extends ChestMenu {
    static final int CLOSE = 53;

    interface Click {
        void on(boolean right);
    }

    final ServerPlayer player;
    final Galaxy galaxy;
    private final SimpleContainer box;
    private final Map<Integer, Click> buttons = new HashMap<>();
    private int age;

    Panel(int id, Inventory inv, ServerPlayer player, Galaxy galaxy) {
        this(id, inv, new SimpleContainer(54), player, galaxy);
    }

    private Panel(int id, Inventory inv, SimpleContainer box, ServerPlayer player, Galaxy galaxy) {
        super(MenuType.GENERIC_9x6, id, inv, box, 6);
        this.box = box;
        this.player = player;
        this.galaxy = galaxy;
    }

    static void open(ServerPlayer p, String title, BiFunction<Integer, Inventory, Panel> make) {
        p.openMenu(new SimpleMenuProvider((id, inv, pl) -> {
            Panel panel = make.apply(id, inv);
            panel.redraw();
            return panel;
        }, Component.literal(title)));
    }

    /** Puts in what there is to see and click right now. */
    abstract void draw();

    /** Why it can't be used any more (they left the ship, or it's gone), or null while it can. */
    abstract String closed();

    /** Ticks between two looks at whether something changed. */
    int every() {
        return 10;
    }

    final void redraw() {
        this.box.clearContent();
        this.buttons.clear();
        this.draw();
        this.put(CLOSE, new ItemStack(Items.BARRIER), "Close", ChatFormatting.RED, List.of(), false, right -> this.player.closeContainer());
    }

    /** Lines of a description: "|" starts a new one. */
    static List<Component> lines(String text, ChatFormatting color) {
        List<Component> out = new ArrayList<>();
        for (String line : text.split("\\|")) {
            out.add(line.isEmpty() ? Component.empty() : Gear.line(line, color));
        }
        return out;
    }

    static ItemStack named(ItemStack s, String name, ChatFormatting color, List<Component> lore, boolean glint) {
        s.set(DataComponents.CUSTOM_NAME, Gear.line(name, color));
        s.set(DataComponents.LORE, new ItemLore(lore));
        s.remove(DataComponents.CUSTOM_DATA); // only a picture of it
        s.set(DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.EMPTY);
        if (glint) {
            s.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
        }
        return s;
    }

    void put(int slot, ItemStack icon, String name, ChatFormatting color, List<Component> lore, boolean glint, Click click) {
        this.box.setItem(slot, named(icon, name, color, lore, glint));
        if (click != null) {
            this.buttons.put(slot, click);
        }
    }

    void put(int slot, Item icon, String name, ChatFormatting color, List<Component> lore, Click click) {
        this.put(slot, new ItemStack(icon), name, color, lore, false, click);
    }

    /** What something costs, with what they have of it. */
    void costs(List<Component> lore, List<Cost> costs) {
        for (Cost x : costs) {
            int has = x.has(this.player);
            boolean ok = has >= x.count() || this.player.isCreative();
            lore.add(Component.literal((ok ? "\u2714 " : "\u2718 ") + x.count() + " ").append(x.stack().getHoverName().copy().withStyle(s -> s.withColor((net.minecraft.network.chat.TextColor) null)))
                .append(ok ? "" : " (you have " + has + ")").withStyle(s -> s.withItalic(false).withColor(ok ? ChatFormatting.GREEN : ChatFormatting.RED)));
        }
    }

    /** The answer to a click: said in chat, as the menu covers the line above the hotbar. */
    void no(String why) {
        Galaxy.say(this.player, why, ChatFormatting.RED);
        this.sound(0.5F);
    }

    void sound(float pitch) {
        this.player.level().playSound(null, this.player.blockPosition(), SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.PLAYERS, 0.4F, pitch);
    }

    @Override
    public void clicked(int slot, int button, ContainerInput input, Player who) {
        this.setCarried(ItemStack.EMPTY);
        if (this.leave()) {
            return;
        }
        Click click = this.buttons.get(slot);
        if (click != null && (input == ContainerInput.PICKUP || input == ContainerInput.QUICK_MOVE)) {
            click.on(button == 1);
        }
        if (this.player.containerMenu == this) {
            this.redraw(); // what they have may have changed too
            this.sendAllDataToRemote();
        }
    }

    private boolean leave() {
        String why = this.closed();
        if (why != null) {
            this.player.closeContainer();
            this.player.sendOverlayMessage(Component.literal(why).withStyle(ChatFormatting.RED));
        }
        return why != null;
    }

    /** Every tick while it's open. */
    @Override
    public void broadcastChanges() {
        if (++this.age % this.every() == 0) {
            if (this.closed() != null) {
                this.player.level().getServer().schedule(new net.minecraft.server.TickTask(0, () -> { // not in the middle of the player's own tick
                    if (this.player.containerMenu == this) {
                        this.leave();
                    }
                }));
                return;
            }
            this.redraw();
        }
        super.broadcastChanges();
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
