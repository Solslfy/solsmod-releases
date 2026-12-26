package dev.stone.solsmod.pearl;

import dev.stone.solsmod.SolsMod;
import java.util.List;
import java.util.Objects;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Container;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.item.component.TooltipDisplay;

public class NpcGearMenu extends ChestMenu {
    public static final int ROWS = 4;
    private static final int SIZE = 36;
    public static final EquipmentSlot[] SLOTS = new EquipmentSlot[]{
        EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET, EquipmentSlot.MAINHAND, EquipmentSlot.OFFHAND
    };
    private static final int[] GEAR_SLOT = new int[]{1, 10, 19, 28, 9, 11};
    private static final int COPY = 4;
    private static final int CLEAR = 5;
    private static final int HELP = 8;
    private static final int INVENTORY = 7;

    @Override
    public net.minecraft.world.inventory.MenuType<?> getType() {
        // on a Polymer server players without Solsmod need a vanilla menu type (same 9x4 layout)
        return dev.stone.solsmod.SolsPolymer.active() ? net.minecraft.world.inventory.MenuType.GENERIC_9x4 : super.getType();
    }
    private static final int PORTAL = 6;
    private static final int SKIN = 15;
    private static final int NAME = 14;
    private static final int LOCK = 17;
    private static final int MAP = 3;
    private static final int FILL = 12;
    private static final int NAMES = 16;
    private static final int PRESET_LABEL = 22;
    private static final int[] PRESET_SLOTS = new int[]{23, 24, 25, 26};
    private static final String[] PRESET_NAMES = new String[]{"Netherite", "Diamond", "Iron", "Leather"};
    private static final Item[][] PRESETS = new Item[][]{
        {Items.NETHERITE_HELMET, Items.NETHERITE_CHESTPLATE, Items.NETHERITE_LEGGINGS, Items.NETHERITE_BOOTS, Items.NETHERITE_SWORD, Items.SHIELD},
        {Items.DIAMOND_HELMET, Items.DIAMOND_CHESTPLATE, Items.DIAMOND_LEGGINGS, Items.DIAMOND_BOOTS, Items.DIAMOND_SWORD, Items.SHIELD},
        {Items.IRON_HELMET, Items.IRON_CHESTPLATE, Items.IRON_LEGGINGS, Items.IRON_BOOTS, Items.IRON_SWORD, Items.SHIELD},
        {Items.LEATHER_HELMET, Items.LEATHER_CHESTPLATE, Items.LEATHER_LEGGINGS, Items.LEATHER_BOOTS, Items.WOODEN_SWORD, null}
    };
    private static final String[] ICONS = new String[]{"helmet", "chestplate", "leggings", "boots", "sword", "shield"};
    private static final String[] GEAR_NAMES = new String[]{"Helmet", "Chestplate", "Leggings", "Boots", "Main hand", "Off hand"};
    private final PearlDropBlockEntity be;
    private final Container box;

    private NpcGearMenu(int id, Inventory inv, Container box, PearlDropBlockEntity be) {
        super(SolsMod.NPC_GEAR_MENU, id, inv, box, 4);
        this.box = box;
        this.be = be;

        for (int g = 0; g < GEAR_SLOT.length; g++) {
            int slot = GEAR_SLOT[g];
            Slot old = this.slots.get(slot);
            final String icon = ICONS[g];
            Slot labelled = new Slot(box, slot, old.x, old.y) {
                {
                    Objects.requireNonNull(NpcGearMenu.this);
                }

                @Override
                public Identifier getNoItemIcon() {
                    return Identifier.withDefaultNamespace("container/slot/" + icon);
                }
            };
            labelled.index = old.index;
            this.slots.set(slot, labelled);
        }
    }

    public static NpcGearMenu create(int id, Inventory inv, PearlDropBlockEntity be) {
        SimpleContainer box = new SimpleContainer(36);
        fillButtons(box);
        box.setItem(PORTAL, portalButton(be.isPortalDrop()));
        box.setItem(SKIN, skinButton(be.getSkinName()));
        box.setItem(NAMES, namesButton(be.isRandomNames()));
        box.setItem(NAME, nameButton(be.getNpcName()));
        box.setItem(LOCK, lockButton(be.isLockSkin()));
        box.setItem(MAP, mapButton(be.getSpots().size()));
        box.setItem(FILL, fillButton(be.isFillSpots()));
        List<ItemStack> gear = be.getGear();

        for (int g = 0; g < GEAR_SLOT.length; g++) {
            box.setItem(GEAR_SLOT[g], gear.get(g).copy());
        }

        return new NpcGearMenu(id, inv, box, be);
    }

    public static NpcGearMenu client(int id, Inventory inv) {
        SimpleContainer box = new SimpleContainer(36);
        fillButtons(box);
        return new NpcGearMenu(id, inv, box, null);
    }

    private static int gearAt(int slot) {
        for (int g = 0; g < GEAR_SLOT.length; g++) {
            if (GEAR_SLOT[g] == slot) {
                return g;
            }
        }

        return -1;
    }

    private static int presetAt(int slot) {
        for (int i = 0; i < PRESET_SLOTS.length; i++) {
            if (PRESET_SLOTS[i] == slot) {
                return i;
            }
        }

        return -1;
    }

    private static void fillButtons(SimpleContainer box) {
        for (int slot = 0; slot < 36; slot++) {
            if (gearAt(slot) < 0) {
                box.setItem(slot, button(slot));
            }
        }
    }

    private static ItemStack button(int slot) {
        if (slot == 4) {
            return named(Items.ARMOR_STAND, "Copy my gear", ChatFormatting.GREEN, line("Copies the armor and both hands"), line("you're wearing right now"));
        } else if (slot == 5) {
            return named(Items.BARRIER, "Clear all", ChatFormatting.RED, line("Empties every gear slot"));
        } else if (slot == 7) {
            return named(
                Items.CHEST,
                "Inventory & hotbar",
                ChatFormatting.GOLD,
                line("Opens the 36-slot inventory every NPC"),
                line("from this Pearl Drop spawns with"),
                line("(bottom row = hotbar)."),
                line(""),
                line("NPCs build with blocks from it, use"),
                line("boats and food, mine faster with tools,"),
                line("and keep what they dig in it.")
            );
        } else if (slot == 8) {
            return named(
                Items.BOOK,
                "How it works",
                ChatFormatting.LIGHT_PURPLE,
                line("Gear slots are laid out like a body:"),
                line("head on top, then chest with a hand"),
                line("on each side, then legs, then feet."),
                line(""),
                line("Put an item in to copy it (you keep yours)"),
                line("Shift-click from your inventory"),
                line("to put it in the right slot"),
                line("Armor always goes to its own slot"),
                line("Click with an empty hand to clear a slot"),
                line(""),
                line("New NPCs spawn with this gear")
            );
        } else if (slot == 22) {
            return named(glass(true), "Presets →", ChatFormatting.LIGHT_PURPLE, line("Click one to fill every slot"));
        } else {
            int p = presetAt(slot);
            if (p >= 0) {
                Item icon = PRESETS[p][1];
                return named(
                    icon,
                    PRESET_NAMES[p] + " preset",
                    ChatFormatting.AQUA,
                    line(p == 3 ? "Leather armor + wooden sword" : "Full " + PRESET_NAMES[p].toLowerCase() + " armor,"),
                    line(p == 3 ? "(nothing in the off hand)" : PRESET_NAMES[p].toLowerCase() + " sword + shield")
                );
            } else {
                return switch (slot) {
                    case 0 -> named(glass(false), "↓ Main hand", ChatFormatting.GRAY);
                    case 2 -> named(glass(false), "↓ Off hand", ChatFormatting.GRAY);
                    default -> named(glass(false), " ", ChatFormatting.GRAY);
                };
            }
        }
    }

    private static ItemStack skinButton(String who) {
        boolean on = who != null;
        return named(
            on ? Items.PLAYER_HEAD : Items.SKELETON_SKULL,
            "Copy skin: " + (on ? "ON (" + who + ")" : "OFF"),
            on ? ChatFormatting.LIGHT_PURPLE : ChatFormatting.GRAY,
            line("Every NPC from this Pearl Drop wears"),
            line("this player's skin."),
            line(""),
            line("Click: type any player's name"),
            line("(empty = turn off)"),
            line("Right-click: turn off")
        );
    }

    private static ItemStack nameButton(String name) {
        boolean on = name != null;
        return named(
            on ? Items.NAME_TAG : Items.PAPER,
            "NPC name: " + (on ? name : "their own names"),
            on ? ChatFormatting.LIGHT_PURPLE : ChatFormatting.GRAY,
            line("Every NPC from this Pearl Drop gets"),
            line("this name (turns random usernames off)."),
            line(""),
            line("Click: type a name (empty = off)"),
            line("Right-click: turn off")
        );
    }

    private static ItemStack lockButton(boolean on) {
        return named(
            on ? Items.IRON_BARS : Items.GLASS_PANE,
            "Keep original skin: " + (on ? "ON" : "OFF"),
            on ? ChatFormatting.LIGHT_PURPLE : ChatFormatting.GRAY,
            line("ON: NPCs keep the copied skin exactly as"),
            line("it was when you picked it, even if that"),
            line("player changes their skin later."),
            line("OFF: they always wear the current skin."),
            line(""),
            line("Click to turn " + (on ? "off" : "on"))
        );
    }

    private static ItemStack fillButton(boolean on) {
        return named(
            on ? Items.ARMOR_STAND : Items.STICK,
            "Fill every spot: " + (on ? "ON" : "OFF"),
            on ? ChatFormatting.LIGHT_PURPLE : ChatFormatting.GRAY,
            line("ON: if the spawn map has more spots"),
            line("than NPCs, extra NPCs are made so"),
            line("every spot gets one."),
            line(""),
            line("Click to turn " + (on ? "off" : "on"))
        );
    }

    private static ItemStack mapButton(int spots) {
        return named(
            Items.FILLED_MAP,
            "Spawn map: " + (spots > 0 ? spots + " spot" + (spots == 1 ? "" : "s") : "OFF"),
            spots > 0 ? ChatFormatting.LIGHT_PURPLE : ChatFormatting.GRAY,
            line("Pick blocks on a map of the world:"),
            line("every pearl (players and NPCs) lands"),
            line("on them instead of where you aim (or"),
            line("around this block, with redstone)."),
            line(""),
            line("Click to open the map")
        );
    }

    /** Reopens this Pearl Drop's NPC Gear menu (after a text box). */
    static void reopen(ServerPlayer sp, PearlDropBlockEntity be) {
        if (!be.isRemoved()) {
            sp.openMenu(new SimpleMenuProvider((id, inv, p) -> create(id, inv, be), Component.literal("NPC Gear")));
        }
    }

    private static ItemStack namesButton(boolean on) {
        return named(
            on ? Items.NAME_TAG : Items.PAPER,
            "Random usernames: " + (on ? "ON" : "OFF"),
            on ? ChatFormatting.LIGHT_PURPLE : ChatFormatting.GRAY,
            line("ON: NPCs get random player-like names"),
            line("(e.g. qbUMZl95eys5Gk) instead of their"),
            line("own, and the grey \"NPC\" line under"),
            line("their name is hidden."),
            line(""),
            line("Click to turn " + (on ? "off" : "on"))
        );
    }

    private static ItemStack portalButton(boolean on) {
        return named(
            on ? Items.CRYING_OBSIDIAN : Items.OBSIDIAN,
            "Portal drop: " + (on ? "ON" : "OFF"),
            on ? ChatFormatting.LIGHT_PURPLE : ChatFormatting.GRAY,
            line("ON: NPCs and players fly out of a swarm"),
            line("of nether portals hovering all over the"),
            line("area, instead of falling as pearls."),
            line("No fall damage. The portals vanish"),
            line("afterwards."),
            line(""),
            line("Click to turn " + (on ? "off" : "on"))
        );
    }

    private static Item glass(boolean purple) {
        return purple ? Items.STAINED_GLASS_PANE.purple() : Items.STAINED_GLASS_PANE.black();
    }

    private static ItemStack named(Item item, String name, ChatFormatting color, Component... lore) {
        ItemStack s = new ItemStack(item);
        s.set(DataComponents.CUSTOM_NAME, Component.literal(name).withStyle(st -> st.withItalic(false).withColor(color)));
        if (lore.length > 0) {
            s.set(DataComponents.LORE, new ItemLore(List.of(lore)));
        }

        s.set(DataComponents.TOOLTIP_DISPLAY, TooltipDisplay.DEFAULT.withHidden(DataComponents.ATTRIBUTE_MODIFIERS, true));
        return s;
    }

    private static Component line(String text) {
        return Component.literal(text).withStyle(s -> s.withItalic(false).withColor(ChatFormatting.GRAY));
    }

    private void setGear(int g, ItemStack stack) {
        ItemStack copy = stack.isEmpty() ? ItemStack.EMPTY : stack.copyWithCount(g >= 4 ? stack.getCount() : 1);
        this.box.setItem(GEAR_SLOT[g], copy);
        if (this.be != null) {
            this.be.setGear(g, copy);
        }
    }

    private static int slotFor(Player player, ItemStack stack) {
        EquipmentSlot fits = player.getEquipmentSlotForItem(stack);

        for (int g = 0; g < SLOTS.length; g++) {
            if (SLOTS[g] == fits) {
                return g;
            }
        }

        return 4;
    }

    private void deny(Player player) {
        if (!player.level().isClientSide()) {
            player.level().playSound(null, player.blockPosition(), SoundEvents.VILLAGER_NO, SoundSource.PLAYERS, 0.5F, 1.0F);
        }
    }

    private void click(Player player) {
        if (!player.level().isClientSide()) {
            player.level().playSound(null, player.blockPosition(), SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.PLAYERS, 0.4F, 1.0F);
        }
    }

    @Override
    public void clicked(int slotId, int button, ContainerInput input, Player player) {
        if (slotId >= 0 && slotId < 36) {
            int gear = gearAt(slotId);
            if (input == ContainerInput.PICKUP) {
                if (gear >= 0) {
                    ItemStack carried = this.getCarried();
                    if (carried.isEmpty()) {
                        this.setGear(gear, ItemStack.EMPTY);
                    } else {
                        int right = slotFor(player, carried);
                        boolean armor = right < 4;
                        if (gear < 4) {
                            if (armor) {
                                this.setGear(right, carried);
                            } else {
                                this.deny(player);
                            }
                        } else {
                            this.setGear(armor ? right : gear, carried);
                        }
                    }
                } else if (slotId == 7 && this.be != null && player instanceof ServerPlayer sp) {
                    PearlDropBlockEntity block = this.be;
                    sp.openMenu(
                        new SimpleMenuProvider(
                            (id, inv, p) -> new ChestMenu(MenuType.GENERIC_9x4, id, inv, NpcInventory.container(block.getInventory(), block::setChanged), 4),
                            Component.literal("NPC Inventory (bottom row = hotbar)")
                        )
                    );
                } else if (slotId == SKIN && this.be != null && player instanceof ServerPlayer sp) {
                    PearlDropBlockEntity block = this.be;
                    this.click(player);
                    if (button == 1) {
                        block.setSkin(null, null);
                        block.setSkinSnapshot(null, null);
                        this.box.setItem(SKIN, skinButton(null));
                    } else {
                        TextInputMenu.open(sp, "Copy whose skin?", block.getSkinName() != null ? block.getSkinName() : sp.getGameProfile().name(),
                            text -> SkinLookup.pick(sp, block, text, () -> reopen(sp, block)), () -> reopen(sp, block));
                    }
                } else if (slotId == NAME && this.be != null && player instanceof ServerPlayer sp) {
                    PearlDropBlockEntity block = this.be;
                    this.click(player);
                    if (button == 1) {
                        block.setNpcName(null);
                        this.box.setItem(NAME, nameButton(null));
                    } else {
                        TextInputMenu.open(sp, "Name for the NPCs", block.getNpcName() != null ? block.getNpcName() : "",
                            text -> {
                                block.setNpcName(text.length() > 32 ? text.substring(0, 32) : text);
                                reopen(sp, block);
                            }, () -> reopen(sp, block));
                    }
                } else if (slotId == FILL && this.be != null) {
                    boolean on = !this.be.isFillSpots();
                    this.be.setFillSpots(on);
                    this.box.setItem(FILL, fillButton(on));
                    this.click(player);
                } else if (slotId == MAP && this.be != null && player instanceof ServerPlayer sp) {
                    this.click(player);
                    SpawnMap.open(sp, this.be);
                } else if (slotId == LOCK && this.be != null) {
                    boolean on = !this.be.isLockSkin();
                    this.be.setLockSkin(on);
                    this.box.setItem(LOCK, lockButton(on));
                    this.click(player);
                } else if (slotId == NAMES && this.be != null) {
                    boolean on = !this.be.isRandomNames();
                    this.be.setRandomNames(on);
                    this.box.setItem(NAMES, namesButton(on));
                    this.box.setItem(NAME, nameButton(this.be.getNpcName()));
                    this.click(player);
                } else if (slotId == PORTAL && this.be != null) {
                    boolean on = !this.be.isPortalDrop();
                    this.be.setPortalDrop(on);
                    this.box.setItem(PORTAL, portalButton(on));
                    this.click(player);
                } else if (slotId == 4) {
                    for (int g = 0; g < SLOTS.length; g++) {
                        this.setGear(g, player.getItemBySlot(SLOTS[g]));
                    }

                    this.click(player);
                } else if (slotId == 5) {
                    for (int g = 0; g < SLOTS.length; g++) {
                        this.setGear(g, ItemStack.EMPTY);
                    }

                    this.click(player);
                } else if (presetAt(slotId) >= 0) {
                    Item[] set = PRESETS[presetAt(slotId)];

                    for (int g = 0; g < SLOTS.length; g++) {
                        this.setGear(g, set[g] == null ? ItemStack.EMPTY : new ItemStack(set[g]));
                    }

                    this.click(player);
                }
            }

            if (!player.level().isClientSide()) {
                this.sendAllDataToRemote();
            }
        } else if (input == ContainerInput.QUICK_MOVE && slotId >= 36 && slotId < this.slots.size()) {
            ItemStack stack = this.slots.get(slotId).getItem();
            if (!stack.isEmpty()) {
                this.setGear(slotFor(player, stack), stack);
            }

            if (!player.level().isClientSide()) {
                this.sendAllDataToRemote();
            }
        } else if (input != ContainerInput.PICKUP_ALL && input != ContainerInput.QUICK_CRAFT) {
            super.clicked(slotId, button, input, player);
        } else {
            if (!player.level().isClientSide()) {
                this.sendAllDataToRemote();
            }
        }
    }

    @Override
    public ItemStack quickMoveStack(Player player, int slot) {
        return ItemStack.EMPTY;
    }

    @Override
    public boolean stillValid(Player player) {
        if (this.be == null) {
            return true;
        } else {
            BlockPos p = this.be.getBlockPos();
            return !this.be.isRemoved() && player.distanceToSqr(p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5) <= 64.0;
        }
    }
}
