package dev.stone.solsmod.sub;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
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
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.level.GameType;

/**
 * /solsmod-rank order: the ranks top to bottom in tab-list order. Click a rank to pick it up, then click
 * where it goes (it takes that spot and the rest move down); click it again to put it back. Right-click a
 * rank for its color, bold and permissions. Hovering a rank shows who has it. The Owner only, checked on every click.
 */
final class RankMenu {
    /** Ranks fit in the top 5 rows; the bottom row has the help and Close. */
    static final int RANK_SLOTS = 45;
    private static final int HELP = 49;
    private static final int CLOSE = 53;
    /** How many names a rank's hover text lists before "and N more". */
    private static final int SHOWN_NAMES = 10;

    private RankMenu() {
    }

    static void open(ServerPlayer p) {
        p.openMenu(new SimpleMenuProvider((id, inv, pl) -> new OrderMenu(id, inv, new SimpleContainer(54), p), Component.literal("Rank order (top of the tab list first)")));
    }

    /** The dye-ish item that shows a chat color. */
    static Item itemFor(ChatFormatting color) {
        return switch (color) {
            case BLACK -> Items.DYE.pick(net.minecraft.world.item.DyeColor.BLACK);
            case DARK_BLUE -> Items.DYE.pick(net.minecraft.world.item.DyeColor.BLUE);
            case DARK_GREEN -> Items.DYE.pick(net.minecraft.world.item.DyeColor.GREEN);
            case DARK_AQUA -> Items.DYE.pick(net.minecraft.world.item.DyeColor.CYAN);
            case DARK_RED -> Items.REDSTONE;
            case DARK_PURPLE -> Items.DYE.pick(net.minecraft.world.item.DyeColor.PURPLE);
            case GOLD -> Items.DYE.pick(net.minecraft.world.item.DyeColor.ORANGE);
            case GRAY -> Items.DYE.pick(net.minecraft.world.item.DyeColor.LIGHT_GRAY);
            case DARK_GRAY -> Items.DYE.pick(net.minecraft.world.item.DyeColor.GRAY);
            case BLUE -> Items.LAPIS_LAZULI;
            case GREEN -> Items.DYE.pick(net.minecraft.world.item.DyeColor.LIME);
            case AQUA -> Items.DYE.pick(net.minecraft.world.item.DyeColor.LIGHT_BLUE);
            case RED -> Items.DYE.pick(net.minecraft.world.item.DyeColor.RED);
            case LIGHT_PURPLE -> Items.DYE.pick(net.minecraft.world.item.DyeColor.MAGENTA);
            case YELLOW -> Items.DYE.pick(net.minecraft.world.item.DyeColor.YELLOW);
            default -> Items.DYE.pick(net.minecraft.world.item.DyeColor.WHITE);
        };
    }

    private static Component line(String text, ChatFormatting color) {
        return Component.literal(text).withStyle(st -> st.withItalic(false).withColor(color));
    }

    private static ItemStack named(Item item, Component name, List<Component> lore, boolean glint) {
        ItemStack s = new ItemStack(item);
        s.set(DataComponents.CUSTOM_NAME, name);
        s.set(DataComponents.LORE, new ItemLore(lore));
        if (glint) {
            s.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
        }
        return s;
    }

    private static Component rankName(Ranks.Custom r) {
        return Component.literal("[" + r.tag + "] ").withStyle(st -> st.withItalic(false).withColor(r.color).withBold(r.bold))
            .append(Component.literal(r.id).withStyle(st -> st.withItalic(false).withColor(ChatFormatting.WHITE).withBold(false)));
    }

    /** Who has the rank, for its hover text. */
    private static List<Component> membersLore(Ranks.Custom r) {
        List<Component> lore = new ArrayList<>();
        List<String> names = Ranks.members(r);
        String who = r.id.equals("op") ? "Opped" : "Members";
        if (names.isEmpty()) {
            lore.add(line(who + ": nobody yet", ChatFormatting.GRAY));
        } else {
            lore.add(line(who + " (" + names.size() + "):", ChatFormatting.GRAY));
            for (int i = 0; i < names.size() && i < SHOWN_NAMES; i++) {
                lore.add(line("  " + names.get(i), ChatFormatting.WHITE));
            }
            if (names.size() > SHOWN_NAMES) {
                lore.add(line("  and " + (names.size() - SHOWN_NAMES) + " more", ChatFormatting.GRAY));
            }
        }
        return lore;
    }

    /** Resends the menu so the client drops any item it thinks it picked up. */
    private static void resync(ChestMenu menu) {
        menu.setCarried(ItemStack.EMPTY);
        menu.sendAllDataToRemote();
    }

    /** A rank changed: whoever has its colors or permissions open sees it, so a click does what the item says. */
    static void redraw(net.minecraft.server.MinecraftServer server) {
        if (server == null) {
            return;
        }
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (p.containerMenu instanceof PermMenu menu) {
                menu.draw();
            } else if (p.containerMenu instanceof StyleMenu menu) {
                menu.draw();
            }
        }
    }

    /** Says the menu closed because the player can't change ranks any more. */
    private static boolean lostAccess(ServerPlayer p) {
        if (Ranks.canEdit(p)) {
            return false;
        }
        p.closeContainer();
        p.sendSystemMessage(Component.literal("Only the Owner can change ranks").withStyle(ChatFormatting.RED));
        return true;
    }

    static final class OrderMenu extends ChestMenu {
        private final SimpleContainer box;
        private final ServerPlayer player;
        /** The id of the rank picked up to move, or null. */
        private String held;

        private OrderMenu(int id, Inventory inv, SimpleContainer box, ServerPlayer player) {
            super(MenuType.GENERIC_9x6, id, inv, box, 6);
            this.box = box;
            this.player = player;
            this.draw();
        }

        private void draw() {
            List<Ranks.Custom> ranks = Ranks.ordered();
            for (int i = 0; i < 54; i++) {
                this.box.setItem(i, ItemStack.EMPTY);
            }
            for (int i = 0; i < ranks.size() && i < RANK_SLOTS; i++) {
                Ranks.Custom r = ranks.get(i);
                boolean picked = r.id.equals(this.held);
                List<Component> lore = new ArrayList<>();
                lore.add(line("#" + (i + 1) + " in the tab list", ChatFormatting.GRAY));
                lore.addAll(membersLore(r));
                lore.add(Component.empty());
                if (picked) {
                    lore.add(line("Picked up: click where it goes", ChatFormatting.YELLOW));
                    lore.add(line("Click it again to put it back", ChatFormatting.YELLOW));
                } else if (this.held != null) {
                    lore.add(line("Click: put the picked rank here", ChatFormatting.YELLOW));
                } else {
                    lore.add(line("Left-click: pick up to move", ChatFormatting.YELLOW));
                    lore.add(line("Right-click: color, bold, permissions", ChatFormatting.YELLOW));
                }
                this.box.setItem(i, named(itemFor(r.color), rankName(r), lore, picked));
            }
            this.box.setItem(HELP, named(Items.BOOK, line("How this works", ChatFormatting.GOLD), List.of(
                line("Ranks higher up show higher in the tab list.", ChatFormatting.GRAY),
                line("Click a rank, then click where it goes.", ChatFormatting.GRAY),
                line("Ops with a rank above OP show that rank.", ChatFormatting.GRAY),
                line("Make ranks with /solsmod-rank create.", ChatFormatting.GRAY),
                line("Right-click one to pick what it can do.", ChatFormatting.GRAY)), false));
            this.box.setItem(CLOSE, named(Items.OAK_DOOR, line("Close", ChatFormatting.GRAY), List.of(), false));
            this.broadcastChanges();
        }

        @Override
        public void clicked(int slotId, int button, ContainerInput input, Player p) {
            if (slotId < 0 || slotId >= 54) {
                return; // their own inventory: nothing to do, and nothing taken
            }
            resync(this);
            if (input != ContainerInput.PICKUP || lostAccess(this.player)) {
                return;
            }
            if (slotId == CLOSE) {
                this.player.closeContainer();
                return;
            }
            List<Ranks.Custom> ranks = Ranks.ordered();
            if (slotId >= RANK_SLOTS || slotId >= ranks.size()) {
                return;
            }
            Ranks.Custom clicked = ranks.get(slotId);
            if (this.held == null) {
                if (button == 1) {
                    StyleMenu.open(this.player, clicked.id);
                    return;
                }
                this.held = clicked.id;
            } else if (this.held.equals(clicked.id)) {
                this.held = null;
            } else {
                Ranks.Custom moving = null;
                for (Ranks.Custom r : ranks) {
                    if (r.id.equals(this.held)) {
                        moving = r;
                    }
                }
                this.held = null;
                if (moving != null) { // gone if it was deleted while held
                    ranks.remove(moving);
                    ranks.add(slotId, moving);
                    Ranks.reorder(ranks);
                    this.player.sendSystemMessage(Component.literal("Moved " + moving.id + " to #" + (slotId + 1) + " in the tab list (shows for everyone now)").withStyle(ChatFormatting.GREEN));
                }
            }
            this.draw();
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

    /** A rank's color (16 chat colors) and bold, with its permissions and Back to the order. */
    static final class StyleMenu extends ChestMenu {
        private static final int BOLD = 21;
        private static final int PREVIEW = 22;
        private static final int PERMS = 23;
        private static final int BACK = 26;
        private final SimpleContainer box;
        private final ServerPlayer player;
        private final String rank;

        private StyleMenu(int id, Inventory inv, SimpleContainer box, ServerPlayer player, String rank) {
            super(MenuType.GENERIC_9x3, id, inv, box, 3);
            this.box = box;
            this.player = player;
            this.rank = rank;
            this.draw();
        }

        static void open(ServerPlayer p, String rank) {
            p.openMenu(new SimpleMenuProvider((id, inv, pl) -> new StyleMenu(id, inv, new SimpleContainer(27), p, rank), Component.literal("Change the rank " + rank)));
        }

        private Ranks.Custom find() {
            for (Ranks.Custom r : Ranks.ordered()) {
                if (r.id.equals(this.rank)) {
                    return r;
                }
            }
            return null;
        }

        private void draw() {
            Ranks.Custom r = this.find();
            for (int i = 0; i < 27; i++) {
                this.box.setItem(i, ItemStack.EMPTY);
            }
            if (r == null) {
                return;
            }
            for (int i = 0; i < Ranks.COLORS.size(); i++) {
                ChatFormatting c = Ranks.colorByName(Ranks.COLORS.get(i));
                boolean now = c == r.color;
                String name = Ranks.COLORS.get(i).replace('_', ' ');
                this.box.setItem(i, named(itemFor(c), line(name.substring(0, 1).toUpperCase(Locale.ROOT) + name.substring(1), c),
                    List.of(line(now ? "Current color" : "Click: use this color", now ? ChatFormatting.GREEN : ChatFormatting.YELLOW)), now));
            }
            this.box.setItem(BOLD, named(r.bold ? Items.IRON_INGOT : Items.IRON_NUGGET, line("Bold: " + (r.bold ? "on" : "off"), ChatFormatting.WHITE),
                List.of(line("Click: turn bold " + (r.bold ? "off" : "on"), ChatFormatting.YELLOW)), r.bold));
            this.box.setItem(PREVIEW, named(Items.NAME_TAG, rankName(r), List.of(line("How it looks", ChatFormatting.GRAY)), false));
            boolean editable = Ranks.editableModes(r);
            boolean builder = editable && Ranks.builtin(r);
            String status = builder ? "Other permissions are fixed" : !editable ? "Can do everything"
                : "On: " + r.perms.size() + " of " + Ranks.Perm.values().length;
            this.box.setItem(PERMS, named(Items.IRON_SWORD, line(builder ? "Game modes" : "Permissions", ChatFormatting.GOLD), List.of(
                line(status, ChatFormatting.GRAY),
                line(!editable ? "Make your own rank to pick them" : builder ? "Click: pick game modes" : "Click: pick permissions and game modes", ChatFormatting.YELLOW)), false));
            this.box.setItem(BACK, named(Items.ARROW, line("Back to rank order", ChatFormatting.GRAY), List.of(), false));
            this.broadcastChanges();
        }

        @Override
        public void clicked(int slotId, int button, ContainerInput input, Player p) {
            if (slotId < 0 || slotId >= 27) {
                return;
            }
            resync(this);
            if (input != ContainerInput.PICKUP || lostAccess(this.player)) {
                return;
            }
            if (slotId == BACK) {
                RankMenu.open(this.player);
                return;
            }
            Ranks.Custom r = this.find();
            if (r == null) {
                this.player.closeContainer();
                this.player.sendSystemMessage(Component.literal("That rank was deleted").withStyle(ChatFormatting.RED));
                return;
            }
            if (slotId < Ranks.COLORS.size()) {
                ChatFormatting c = Ranks.colorByName(Ranks.COLORS.get(slotId));
                if (c == r.color) {
                    return;
                }
                r.color = c;
            } else if (slotId == BOLD) {
                r.bold = !r.bold;
            } else if (slotId == PERMS && Ranks.editableModes(r)) {
                PermMenu.open(this.player, r.id);
                return;
            } else {
                return;
            }
            Ranks.changed();
            this.draw();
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

    /** Moderation on top, other permissions in the middle and individual game modes below. Builder only gets the modes. */
    static final class PermMenu extends ChestMenu {
        private static final int OTHERS = 9;
        private static final int ALL = 18;
        private static final int FIRST_MODE = 20;
        private static final List<GameType> MODES = List.of(GameType.SURVIVAL, GameType.CREATIVE, GameType.ADVENTURE, GameType.SPECTATOR);
        private static final int NAME = 24;
        private static final int BACK = 26;
        private final SimpleContainer box;
        private final ServerPlayer player;
        private final String rank;

        private PermMenu(int id, Inventory inv, SimpleContainer box, ServerPlayer player, String rank) {
            super(MenuType.GENERIC_9x3, id, inv, box, 3);
            this.box = box;
            this.player = player;
            this.rank = rank;
            this.draw();
        }

        static void open(ServerPlayer p, String rank) {
            p.openMenu(new SimpleMenuProvider((id, inv, pl) -> new PermMenu(id, inv, new SimpleContainer(27), p, rank), Component.literal("What " + rank + " can do")));
        }

        private Ranks.Custom find() {
            for (Ranks.Custom r : Ranks.ordered()) {
                if (r.id.equals(this.rank) && Ranks.editableModes(r)) {
                    return r;
                }
            }
            return null;
        }

        private static Item itemFor(Ranks.Perm perm) {
            return switch (perm) {
                case KICK -> Items.LEATHER_BOOTS;
                case BAN -> Items.BARRIER;
                case MUTE -> Items.PAPER;
                case WARN -> Items.BELL;
                case FREEZE -> Items.BLUE_ICE;
                case INVSEE -> Items.CHEST;
                case GALAXY_MOD -> Items.SPYGLASS;
                case TELEPORT -> Items.ENDER_PEARL;
                case LOBBY_BUILD -> Items.BRICKS;
                case GAMEMODE -> Items.GRASS_BLOCK;
                case SPAWN_BYPASS -> Items.BEACON;
                case NO_RTP_COOLDOWN -> Items.CLOCK;
                case DISGUISE -> Items.NAME_TAG;
                case VANISH -> Items.GLASS;
            };
        }

        /** Which permission a slot is, or null. */
        private static Ranks.Perm at(int slot) {
            int moderation = 0;
            int others = OTHERS;
            for (Ranks.Perm perm : Ranks.Perm.values()) {
                if ((Ranks.MODERATION.contains(perm) ? moderation++ : others++) == slot) {
                    return perm;
                }
            }
            return null;
        }

        private void draw() {
            Ranks.Custom r = this.find();
            for (int i = 0; i < 27; i++) {
                this.box.setItem(i, ItemStack.EMPTY);
            }
            if (r == null) {
                return;
            }
            boolean builder = Ranks.builtin(r);
            for (int i = 0; i < ALL; i++) {
                Ranks.Perm perm = at(i);
                if (perm != null && (!builder || perm == Ranks.Perm.GAMEMODE)) {
                    boolean on = r.perms.contains(perm);
                    List<Component> lore = new ArrayList<>();
                    if (perm == Ranks.Perm.GAMEMODE) {
                        lore.add(line((on ? "Allowed: " : "Turn on for: ") + Ranks.names(r.modes), ChatFormatting.GRAY));
                        lore.add(line("Pick individual modes below.", ChatFormatting.GRAY));
                    }
                    lore.add(line("Click: turn " + (on ? "off" : "on"), ChatFormatting.YELLOW));
                    this.box.setItem(i, named(itemFor(perm), line(perm.what.substring(0, 1).toUpperCase(Locale.ROOT) + perm.what.substring(1) + ": " + (on ? "on" : "off"),
                        on ? ChatFormatting.GREEN : ChatFormatting.RED), lore, on));
                }
            }
            for (int i = 0; i < MODES.size(); i++) {
                GameType mode = MODES.get(i);
                boolean on = r.perms.contains(Ranks.Perm.GAMEMODE) && r.modes.contains(mode);
                Item icon = switch (mode) {
                    case SURVIVAL -> Items.IRON_PICKAXE;
                    case CREATIVE -> Items.COMMAND_BLOCK;
                    case ADVENTURE -> Items.MAP;
                    case SPECTATOR -> Items.ENDER_EYE;
                };
                String name = mode.getName();
                String label = name.substring(0, 1).toUpperCase(Locale.ROOT) + name.substring(1) + ": " + (on ? "on" : "off");
                this.box.setItem(FIRST_MODE + i, named(icon, line(label, on ? ChatFormatting.GREEN : ChatFormatting.RED), List.of(
                    line("Click to " + (on ? "remove" : "allow") + " /gamemode " + name, ChatFormatting.YELLOW),
                    line("You can pick more than one.", ChatFormatting.GRAY)), on));
            }
            if (!builder) {
                boolean all = r.perms.containsAll(Ranks.MODERATION);
                this.box.setItem(ALL, named(Items.DIAMOND_SWORD, line("All moderation: " + (all ? "on" : "off"), all ? ChatFormatting.GREEN : ChatFormatting.RED), List.of(
                    line("The whole top row in one click", ChatFormatting.GRAY),
                    line("Click: turn it all " + (all ? "off" : "on"), ChatFormatting.YELLOW)), all));
                this.box.setItem(NAME, named(Items.BOOK, rankName(r), List.of(
                    line("Staff also get /history and /staffchat, and", ChatFormatting.GRAY),
                    line("see what other staff do. They can't do", ChatFormatting.GRAY),
                    line("anything to ops, the Owner or higher staff.", ChatFormatting.GRAY)), false));
            }
            this.box.setItem(BACK, named(Items.ARROW, line("Back", ChatFormatting.GRAY), List.of(), false));
            this.broadcastChanges();
        }

        @Override
        public void clicked(int slotId, int button, ContainerInput input, Player p) {
            if (slotId < 0 || slotId >= 27) {
                return;
            }
            resync(this);
            if (input != ContainerInput.PICKUP || lostAccess(this.player)) {
                return;
            }
            if (slotId == BACK) {
                StyleMenu.open(this.player, this.rank);
                return;
            }
            Ranks.Custom r = this.find();
            if (r == null) {
                this.player.closeContainer();
                this.player.sendSystemMessage(Component.literal("That rank was deleted").withStyle(ChatFormatting.RED));
                return;
            }
            Ranks.Perm perm = at(slotId);
            if (slotId >= FIRST_MODE && slotId < FIRST_MODE + MODES.size()) {
                GameType mode = MODES.get(slotId - FIRST_MODE);
                var selected = r.activeModes();
                if (!selected.remove(mode)) {
                    selected.add(mode);
                }
                r.setModes(selected);
            } else if (Ranks.builtin(r) && perm != Ranks.Perm.GAMEMODE) {
                return;
            } else if (slotId == ALL) {
                if (!r.perms.containsAll(Ranks.MODERATION)) {
                    r.perms.addAll(Ranks.MODERATION);
                } else {
                    r.perms.removeAll(Ranks.MODERATION);
                }
            } else if (perm == null) {
                return;
            } else if (!r.perms.remove(perm)) {
                r.perms.add(perm);
            }
            Ranks.changed();
            this.draw();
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
}
