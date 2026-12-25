package dev.stone.solsmod.sub;

import java.util.List;
import java.util.Locale;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.EquipmentSlot;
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
 * /invsee: what a player carries, wears and has in their ender chest, as it is right now. Only to look at: nothing can
 * be taken out or put in. It closes when they leave, or when whoever looks may not any more.
 */
final class InvSee extends ChestMenu {
    private static final int HOTBAR = 27;
    private static final int WORN = 36;
    private static final int OTHER = 45;
    private static final int INFO = 49;
    private static final int CLOSE = 53;
    private static final List<EquipmentSlot> WEARS = List.of(EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET, EquipmentSlot.OFFHAND);

    private final SimpleContainer box;
    private final ServerPlayer viewer;
    private final UUID who;
    private boolean ender;

    static void open(ServerPlayer viewer, ServerPlayer who, boolean ender) {
        viewer.openMenu(new SimpleMenuProvider((id, inv, pl) -> new InvSee(id, inv, new SimpleContainer(54), viewer, who.getUUID(), ender),
            Component.literal(Moderation.nameFor(viewer.createCommandSourceStack(), who) + " (only to look at)")));
    }

    private InvSee(int id, Inventory inv, SimpleContainer box, ServerPlayer viewer, UUID who, boolean ender) {
        super(MenuType.GENERIC_9x6, id, inv, box, 6);
        this.box = box;
        this.viewer = viewer;
        this.who = who;
        this.ender = ender;
        this.draw();
    }

    /** A new object after every death. */
    private ServerPlayer target() {
        return this.viewer.level().getServer().getPlayerList().getPlayer(this.who);
    }

    private static Component line(String text, ChatFormatting color) {
        return Component.literal(text).withStyle(st -> st.withItalic(false).withColor(color));
    }

    private static ItemStack button(Item item, String name, String... lore) {
        ItemStack s = new ItemStack(item);
        s.set(DataComponents.CUSTOM_NAME, line(name, ChatFormatting.GOLD));
        s.set(DataComponents.LORE, new ItemLore(java.util.Arrays.stream(lore).map(l -> line(l, ChatFormatting.GRAY)).toList()));
        return s;
    }

    private void put(int slot, ItemStack stack) {
        if (!ItemStack.matches(this.box.getItem(slot), stack)) {
            this.box.setItem(slot, stack.copy());
        }
    }

    private void draw() {
        ServerPlayer p = this.target();
        if (p == null) {
            return;
        }
        for (int i = 0; i < 27; i++) {
            this.put(i, this.ender ? p.getEnderChestInventory().getItem(i) : p.getInventory().getItem(i + 9));
        }
        for (int i = 0; i < 9; i++) {
            this.put(HOTBAR + i, this.ender ? ItemStack.EMPTY : p.getInventory().getItem(i));
            this.put(WORN + i, this.ender || i >= WEARS.size() ? ItemStack.EMPTY : p.getItemBySlot(WEARS.get(i)));
        }
        this.put(OTHER, this.ender ? button(Items.CHEST, "Show their inventory") : button(Items.ENDER_CHEST, "Show their ender chest"));
        this.put(INFO, button(Items.NAME_TAG, Moderation.nameFor(this.viewer.createCommandSourceStack(), p),
            String.format(Locale.ROOT, "Health: %.0f of %.0f", p.getHealth(), p.getMaxHealth()), "Food: " + p.getFoodData().getFoodLevel() + " of 20",
            "Level: " + p.experienceLevel, "Game mode: " + p.gameMode.getGameModeForPlayer().getName(),
            "Where: " + SubServers.groupOf(p.level()) + ", " + p.getBlockX() + " " + p.getBlockY() + " " + p.getBlockZ()));
        this.put(CLOSE, button(Items.OAK_DOOR, "Close"));
    }

    @Override
    public void broadcastChanges() {
        this.draw();
        super.broadcastChanges();
    }

    @Override
    public void clicked(int slot, int button, ContainerInput input, Player p) {
        this.setCarried(ItemStack.EMPTY);
        this.sendAllDataToRemote(); // their game thinks it picked something up
        if (input != ContainerInput.PICKUP) {
            return;
        }
        if (slot == CLOSE) {
            this.viewer.closeContainer();
        } else if (slot == OTHER) {
            this.ender = !this.ender;
            this.broadcastChanges();
        }
    }

    @Override
    public ItemStack quickMoveStack(Player p, int slot) {
        return ItemStack.EMPTY;
    }

    @Override
    public boolean stillValid(Player p) {
        ServerPlayer who = this.target();
        return who != null && Moderation.may(this.viewer.createCommandSourceStack(), Ranks.Perm.INVSEE)
            && !Vanish.hiddenFrom(this.viewer.createCommandSourceStack(), who);
    }
}
