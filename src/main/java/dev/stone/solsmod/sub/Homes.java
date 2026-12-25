package dev.stone.solsmod.sub;

import dev.stone.solsmod.pearl.TextInputMenu;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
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
import net.minecraft.world.level.Level;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.phys.Vec3;

/**
 * /home in sub servers that have it turned on (/solsmod-sub home <name> on): a chest menu of your homes there (up to
 * 20). Click a home to go there after a 3 second warmup that moving cancels; right-click it to rename or delete it;
 * "Set home here" saves where you stand. Homes belong to the sub server (its overworld, nether and end).
 */
final class Homes {
    static final int MAX = 20;
    private static final int WARMUP_TICKS = 60;

    record Home(String name, ResourceKey<Level> dim, Vec3 pos, float yaw, float pitch) {
        CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putString("name", this.name);
            t.putString("dim", this.dim.identifier().toString());
            t.putDouble("x", this.pos.x);
            t.putDouble("y", this.pos.y);
            t.putDouble("z", this.pos.z);
            t.putFloat("yaw", this.yaw);
            t.putFloat("pitch", this.pitch);
            return t;
        }

        static Home load(CompoundTag t) {
            return new Home(t.getStringOr("name", "Home"),
                ResourceKey.create(Registries.DIMENSION, Identifier.parse(t.getStringOr("dim", "minecraft:overworld"))),
                new Vec3(t.getDoubleOr("x", 0), t.getDoubleOr("y", 0), t.getDoubleOr("z", 0)), t.getFloatOr("yaw", 0), t.getFloatOr("pitch", 0));
        }
    }

    private record Pending(String sub, Home home, Vec3 from, long until) {
    }

    private static final Map<UUID, Pending> PENDING = new HashMap<>();

    // ------------------------------------------------------------------ saving (inside each sub server's entry)

    static void save(SubServers.Sub sub, CompoundTag into) {
        CompoundTag all = new CompoundTag();
        sub.playerHomes.forEach((id, list) -> {
            ListTag l = new ListTag();
            list.forEach(h -> l.add(h.save()));
            all.put(id.toString(), l);
        });
        into.put("player_homes", all);
        into.putBoolean("homes_enabled", sub.homesOn); // not "homes": that's everyone's first-join RTP spawn spots
    }

    static void load(SubServers.Sub sub, CompoundTag from) {
        sub.homesOn = from.getBooleanOr("homes_enabled", from.get("homes") instanceof net.minecraft.nbt.ByteTag b && b.byteValue() != 0);
        CompoundTag all = from.getCompoundOrEmpty("player_homes");
        for (String k : all.keySet()) {
            List<Home> list = new ArrayList<>();
            for (var e : all.getListOrEmpty(k)) {
                if (e instanceof CompoundTag t) {
                    list.add(Home.load(t));
                }
            }
            try {
                sub.playerHomes.put(UUID.fromString(k), list);
            } catch (IllegalArgumentException ignored) {
            }
        }
    }

    // ------------------------------------------------------------------ the command

    /** The sub server you're in, if it has homes turned on (else tells you why not). */
    private static SubServers.Sub here(ServerPlayer p) {
        String g = SubServers.groupOf(p.level());
        SubServers.Sub sub = g.equals(SubServers.LOBBY) ? null : SubServers.sub(g);
        if (sub == null) {
            p.sendSystemMessage(Component.literal("/home only works in a sub server").withStyle(ChatFormatting.RED));
            return null;
        }
        String no = dev.stone.solsmod.galaxy.Galaxy.noTeleport(p);
        if (no != null) {
            p.sendSystemMessage(Component.literal(no).withStyle(ChatFormatting.RED));
            return null;
        }
        if (!sub.homesOn) {
            p.sendSystemMessage(Component.literal("Homes are turned off in " + sub.name).withStyle(ChatFormatting.RED));
            return null;
        }
        return sub;
    }

    static int openCommand(ServerPlayer p) {
        SubServers.Sub sub = here(p);
        if (sub == null) {
            return 0;
        }
        HomeMenu.open(p, sub);
        return 1;
    }

    static int goCommand(ServerPlayer p, String name) {
        SubServers.Sub sub = here(p);
        if (sub == null) {
            return 0;
        }
        for (Home h : homes(sub, p)) {
            if (h.name().equalsIgnoreCase(name)) {
                startTeleport(p, sub, h);
                return 1;
            }
        }
        p.sendSystemMessage(Component.literal("You have no home called " + name + " here. /home opens the list.").withStyle(ChatFormatting.RED));
        return 0;
    }

    static List<String> names(ServerPlayer p) {
        SubServers.Sub sub = SubServers.sub(SubServers.groupOf(p.level()));
        return sub == null ? List.of() : homes(sub, p).stream().map(Home::name).toList();
    }

    static List<Home> homes(SubServers.Sub sub, ServerPlayer p) {
        return sub.playerHomes.computeIfAbsent(p.getUUID(), k -> new ArrayList<>());
    }

    // ------------------------------------------------------------------ teleporting

    static void startTeleport(ServerPlayer p, SubServers.Sub sub, Home h) {
        PENDING.put(p.getUUID(), new Pending(sub.name, h, p.position(), p.level().getServer().getTickCount() + WARMUP_TICKS));
        p.sendSystemMessage(Component.literal("Going to " + h.name() + " in 3 seconds, don't move").withStyle(ChatFormatting.GRAY));
    }

    static void tick(MinecraftServer server) {
        if (PENDING.isEmpty()) {
            return;
        }
        int now = server.getTickCount();
        for (var it = PENDING.entrySet().iterator(); it.hasNext(); ) {
            var e = it.next();
            ServerPlayer p = server.getPlayerList().getPlayer(e.getKey());
            Pending pd = e.getValue();
            if (p == null || p.isDeadOrDying() || Freeze.is(p) || !SubServers.groupOf(p.level()).equals(pd.sub())) {
                it.remove();
                continue;
            }
            if (p.position().distanceToSqr(pd.from()) > 0.25) {
                it.remove();
                p.sendSystemMessage(Component.literal("Teleport cancelled: you moved").withStyle(ChatFormatting.RED));
                continue;
            }
            long left = pd.until() - now;
            if (left > 0) {
                if (left % 20 == 0) {
                    p.sendOverlayMessage(Component.literal("Teleporting in " + (left / 20) + "...").withStyle(ChatFormatting.YELLOW));
                }
                continue;
            }
            it.remove();
            ServerLevel level = server.getLevel(pd.home().dim());
            if (level == null || !SubServers.groupOf(level).equals(pd.sub())) {
                p.sendSystemMessage(Component.literal("That home's world isn't there any more").withStyle(ChatFormatting.RED));
                continue;
            }
            Teleports.rememberBack(p);
            p.teleport(new TeleportTransition(level, pd.home().pos(), Vec3.ZERO, pd.home().yaw(), pd.home().pitch(), TeleportTransition.DO_NOTHING));
            p.resetFallDistance();
            p.sendOverlayMessage(Component.literal("Welcome to " + pd.home().name()).withStyle(ChatFormatting.GREEN));
        }
    }

    // ------------------------------------------------------------------ the menus

    static ItemStack button(Item item, String name, ChatFormatting color, String... lore) {
        ItemStack s = new ItemStack(item);
        s.set(DataComponents.CUSTOM_NAME, Component.literal(name).withStyle(st -> st.withItalic(false).withColor(color)));
        List<Component> lines = new ArrayList<>();
        for (String l : lore) {
            lines.add(Component.literal(l).withStyle(st -> st.withItalic(false).withColor(ChatFormatting.GRAY)));
        }
        s.set(DataComponents.LORE, new ItemLore(lines));
        return s;
    }

    private static String where(Home h) {
        String d = h.dim().identifier().getPath().endsWith("_nether") ? " (nether)" : h.dim().identifier().getPath().endsWith("_end") ? " (end)" : "";
        return (int) Math.floor(h.pos().x) + ", " + (int) Math.floor(h.pos().y) + ", " + (int) Math.floor(h.pos().z) + d;
    }

    /** Your homes, "Set home here" and close. */
    static final class HomeMenu extends ChestMenu {
        private static final int SET = 31;
        private static final int CLOSE = 35;
        private final SimpleContainer box;
        private final SubServers.Sub sub;
        private final ServerPlayer player;

        private HomeMenu(int id, Inventory inv, SimpleContainer box, SubServers.Sub sub, ServerPlayer player) {
            super(MenuType.GENERIC_9x4, id, inv, box, 4);
            this.box = box;
            this.sub = sub;
            this.player = player;
            this.draw();
        }

        static void open(ServerPlayer p, SubServers.Sub sub) {
            p.openMenu(new SimpleMenuProvider((id, inv, pl) -> new HomeMenu(id, inv, new SimpleContainer(36), sub, p),
                Component.literal("Homes in " + sub.name)));
        }

        private void draw() {
            List<Home> list = homes(this.sub, this.player);
            for (int i = 0; i < 36; i++) {
                this.box.setItem(i, ItemStack.EMPTY);
            }
            for (int i = 0; i < list.size() && i < MAX; i++) {
                Home h = list.get(i);
                this.box.setItem(i, button(Items.COMPASS, h.name(), ChatFormatting.AQUA, where(h), "Left-click: go there", "Right-click: rename or delete"));
            }
            this.box.setItem(SET, list.size() >= MAX
                ? button(Items.BARRIER, "You have " + MAX + " homes", ChatFormatting.RED, "Delete one to set a new one")
                : button(Items.EMERALD, "Set home here", ChatFormatting.GREEN, "Saves where you're standing", list.size() + " of " + MAX + " homes used"));
            this.box.setItem(CLOSE, button(Items.OAK_DOOR, "Close", ChatFormatting.GRAY));
            this.broadcastChanges();
        }

        @Override
        public void clicked(int slotId, int button, ContainerInput input, Player p) {
            if (slotId < 0 || slotId >= 36 || input != ContainerInput.PICKUP) {
                return;
            }
            List<Home> list = homes(this.sub, this.player);
            if (slotId < MAX && slotId < list.size()) {
                Home h = list.get(slotId);
                if (button == 1) {
                    OptionsMenu.open(this.player, this.sub, h);
                } else {
                    this.player.closeContainer();
                    startTeleport(this.player, this.sub, h);
                }
            } else if (slotId == SET && list.size() < MAX) {
                setHome(this.player, this.sub);
            } else if (slotId == CLOSE) {
                this.player.closeContainer();
            }
        }

        @Override
        public net.minecraft.world.item.ItemStack quickMoveStack(Player p, int slot) {
            return ItemStack.EMPTY;
        }

        @Override
        public boolean stillValid(Player p) {
            return true;
        }
    }

    /** Saves where you stand, then asks for a name. */
    private static void setHome(ServerPlayer p, SubServers.Sub sub) {
        Home at = new Home("", p.level().dimension(), p.position(), p.getYRot(), p.getXRot());
        String suggested = "Home " + (homes(sub, p).size() + 1);
        TextInputMenu.open(p, "Name this home", suggested, typed -> {
            List<Home> list = homes(sub, p);
            if (list.size() >= MAX) {
                p.sendSystemMessage(Component.literal("You already have " + MAX + " homes here").withStyle(ChatFormatting.RED));
                return;
            }
            String name = unique(list, typed.isBlank() ? suggested : typed, null);
            list.add(new Home(name, at.dim(), at.pos(), at.yaw(), at.pitch()));
            SubServers.save();
            p.sendSystemMessage(Component.literal("Saved home " + name + " (" + where(at) + ")").withStyle(ChatFormatting.GREEN));
            HomeMenu.open(p, sub);
        }, () -> HomeMenu.open(p, sub));
    }

    private static String unique(List<Home> list, String wanted, Home except) {
        String base = wanted.length() > 32 ? wanted.substring(0, 32) : wanted;
        String name = base;
        int n = 2;
        while (true) {
            String test = name;
            if (list.stream().noneMatch(h -> h != except && h.name().equalsIgnoreCase(test))) {
                return name;
            }
            name = base + " " + n++;
        }
    }

    /** Rename, go there, or delete one home. */
    static final class OptionsMenu extends ChestMenu {
        private static final int RENAME = 11;
        private static final int GO = 13;
        private static final int DELETE = 15;
        private static final int BACK = 22;
        private final SimpleContainer box;
        private final SubServers.Sub sub;
        private final ServerPlayer player;
        private final Home home;
        private boolean confirmDelete;

        private OptionsMenu(int id, Inventory inv, SimpleContainer box, SubServers.Sub sub, ServerPlayer player, Home home) {
            super(MenuType.GENERIC_9x3, id, inv, box, 3);
            this.box = box;
            this.sub = sub;
            this.player = player;
            this.home = home;
            this.draw();
        }

        static void open(ServerPlayer p, SubServers.Sub sub, Home h) {
            p.openMenu(new SimpleMenuProvider((id, inv, pl) -> new OptionsMenu(id, inv, new SimpleContainer(27), sub, p, h),
                Component.literal(h.name())));
        }

        private void draw() {
            this.box.setItem(RENAME, button(Items.NAME_TAG, "Rename", ChatFormatting.YELLOW, "Now: " + this.home.name()));
            this.box.setItem(GO, button(Items.ENDER_PEARL, "Go there", ChatFormatting.AQUA, where(this.home)));
            this.box.setItem(DELETE, this.confirmDelete
                ? button(Items.TNT, "Click again to delete", ChatFormatting.RED, "This can't be undone")
                : button(Items.LAVA_BUCKET, "Delete", ChatFormatting.RED, "Asks again first"));
            this.box.setItem(BACK, button(Items.ARROW, "Back", ChatFormatting.GRAY));
            this.broadcastChanges();
        }

        @Override
        public void clicked(int slotId, int button, ContainerInput input, Player p) {
            if (slotId < 0 || slotId >= 27 || input != ContainerInput.PICKUP) {
                return;
            }
            List<Home> list = homes(this.sub, this.player);
            if (!list.contains(this.home)) {
                HomeMenu.open(this.player, this.sub);
                return;
            }
            if (slotId == RENAME) {
                TextInputMenu.open(this.player, "Rename home", this.home.name(), typed -> {
                    int i = list.indexOf(this.home);
                    if (i >= 0 && !typed.isBlank()) {
                        list.set(i, new Home(unique(list, typed, this.home), this.home.dim(), this.home.pos(), this.home.yaw(), this.home.pitch()));
                        SubServers.save();
                    }
                    HomeMenu.open(this.player, this.sub);
                }, () -> OptionsMenu.open(this.player, this.sub, this.home));
            } else if (slotId == GO) {
                this.player.closeContainer();
                startTeleport(this.player, this.sub, this.home);
            } else if (slotId == DELETE) {
                if (!this.confirmDelete) {
                    this.confirmDelete = true;
                    this.draw();
                } else {
                    list.remove(this.home);
                    SubServers.save();
                    this.player.sendSystemMessage(Component.literal("Deleted home " + this.home.name()).withStyle(ChatFormatting.GRAY));
                    HomeMenu.open(this.player, this.sub);
                }
            } else if (slotId == BACK) {
                HomeMenu.open(this.player, this.sub);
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

    private Homes() {
    }
}
