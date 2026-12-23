package dev.stone.solsmod.galaxy;

import dev.stone.solsmod.sub.SubServers;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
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
import net.minecraft.world.item.component.ItemLore;

/** /galaxy: your civilization at the top, the ages below it, then everything the workshop can build. And the map. */
final class GalaxyMenu extends ChestMenu {
    private static final int CIV = 4;
    private static final int MAP = 8;
    private static final int AGES = 11;
    static final int WORKSHOP = 27;
    private static final int BACK = 45;
    private static final int EARLIER = 48;
    private static final int LATER = 50;
    private static final int CLOSE = 53;
    private static final int PER_PAGE = 45;

    private final SimpleContainer box;
    private final ServerPlayer player;
    private final Galaxy galaxy;
    private final boolean map;
    private final Map<Integer, Planet> shown = new HashMap<>();
    private int page;

    static void open(ServerPlayer p, Galaxy g, boolean map) {
        p.openMenu(new SimpleMenuProvider((id, inv, pl) -> new GalaxyMenu(id, inv, new SimpleContainer(54), p, g, map),
            Component.literal(map ? "Galaxy map: click to set course" : "Your civilization")));
    }

    private GalaxyMenu(int id, Inventory inv, SimpleContainer box, ServerPlayer player, Galaxy galaxy, boolean map) {
        super(MenuType.GENERIC_9x6, id, inv, box, 6);
        this.box = box;
        this.player = player;
        this.galaxy = galaxy;
        this.map = map;
        this.draw();
    }

    private static ItemStack named(ItemStack s, String name, ChatFormatting color, List<Component> lore, boolean glint) {
        s.set(DataComponents.CUSTOM_NAME, Gear.line(name, color));
        s.set(DataComponents.LORE, new ItemLore(lore));
        if (glint) {
            s.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
        }
        return s;
    }

    private void draw() {
        this.box.clearContent();
        this.shown.clear();
        if (this.map) {
            this.drawMap();
        } else {
            this.drawMain();
        }
    }

    // ------------------------------------------------------------------ the main page

    private void drawMain() {
        Civ c = this.galaxy.civ(this.player);
        Planet home = this.galaxy.home(c);
        List<Component> about = new ArrayList<>();
        if (home != null) {
            about.add(Gear.line("Home: " + home.name + " (" + home.type.title + ")", ChatFormatting.GRAY));
        }
        about.add(Gear.line("Planets: " + this.galaxy.ownedBy(c.id).size(), ChatFormatting.GRAY));
        about.add(Gear.line(c.shield > 0 ? "Shield: " + Galaxy.minutes(c.shield) + " of playing left" : "No shield: you can be invaded", c.shield > 0 ? ChatFormatting.AQUA : ChatFormatting.RED));
        about.add(Component.empty());
        about.add(Gear.line("Lose your last planet and you start over.", ChatFormatting.DARK_GRAY));
        about.add(Gear.line("Conquer others and you live on there.", ChatFormatting.DARK_GRAY));
        this.box.setItem(CIV, named(new ItemStack(Items.RECOVERY_COMPASS), c.name + "'s civilization", ChatFormatting.GOLD, about, false));
        this.box.setItem(MAP, named(new ItemStack(Items.SPYGLASS), "Galaxy map", ChatFormatting.GOLD, List.of(
            Gear.line("Every planet and who owns it.", ChatFormatting.GRAY), Gear.line("Click to open", ChatFormatting.YELLOW)), false));
        for (Age a : Age.values()) {
            boolean have = a.ordinal() <= c.age.ordinal();
            boolean next = a == c.age.next();
            List<Component> lore = new ArrayList<>();
            lore.add(Gear.line(a.about, ChatFormatting.GRAY));
            if (have) {
                lore.add(Gear.line(a == c.age ? "You are here" : "Done", ChatFormatting.GREEN));
            } else {
                this.costs(lore, a.cost);
                lore.add(next ? Gear.line(Cost.canPay(this.player, a.cost) ? "Click to advance" : "You still need the red ones", Cost.canPay(this.player, a.cost) ? ChatFormatting.YELLOW : ChatFormatting.RED)
                    : Gear.line("First: " + Age.of(a.ordinal() - 1).title, ChatFormatting.DARK_GRAY));
            }
            ItemStack icon = new ItemStack(have || next ? a.icon : Items.STRUCTURE_VOID);
            icon.set(DataComponents.ATTRIBUTE_MODIFIERS, net.minecraft.world.item.component.ItemAttributeModifiers.EMPTY);
            this.box.setItem(AGES + a.ordinal(), named(icon, a.title, have ? ChatFormatting.GREEN : next ? ChatFormatting.YELLOW : ChatFormatting.DARK_GRAY, lore, a == c.age));
        }
        for (Gear g : Gear.values()) {
            boolean open = this.unlocked(c, g);
            List<Component> lore = new ArrayList<>();
            g.about.forEach(l -> lore.add(Gear.line(l, ChatFormatting.GRAY)));
            lore.add(Component.empty());
            this.costs(lore, g.cost);
            lore.add(!open ? Gear.line("Unlocks in the " + g.age.title, ChatFormatting.DARK_GRAY)
                : Cost.canPay(this.player, g.cost) ? Gear.line("Click to build", ChatFormatting.YELLOW) : Gear.line("You still need the red ones", ChatFormatting.RED));
            ItemStack icon = open ? g.stack() : new ItemStack(Items.STRUCTURE_VOID);
            icon.remove(DataComponents.CUSTOM_DATA); // only a picture of it
            this.box.setItem(WORKSHOP + g.ordinal(), named(icon, g.title + (g.amount > 1 ? " x" + g.amount : ""), open ? ChatFormatting.GOLD : ChatFormatting.DARK_GRAY, lore, false));
        }
        this.box.setItem(CLOSE, named(new ItemStack(Items.BARRIER), "Close", ChatFormatting.RED, List.of(), false));
    }

    private boolean unlocked(Civ c, Gear g) {
        return this.player.isCreative() || g.age.ordinal() <= c.age.ordinal();
    }

    private void costs(List<Component> lore, List<Cost> costs) {
        for (Cost x : costs) {
            int has = x.has(this.player);
            boolean ok = has >= x.count() || this.player.isCreative();
            lore.add(Component.literal((ok ? "\u2714 " : "\u2718 ") + x.count() + " ").append(new ItemStack(x.item()).getHoverName())
                .append(ok ? "" : " (you have " + has + ")").withStyle(s -> s.withItalic(false).withColor(ok ? ChatFormatting.GREEN : ChatFormatting.RED)));
        }
    }

    // ------------------------------------------------------------------ the map

    private void drawMap() {
        Civ c = this.galaxy.civ(this.player);
        List<Planet> all = new ArrayList<>(this.galaxy.planets().stream().filter(p -> !p.destroyed).toList());
        all.sort(Comparator.<Planet>comparingInt(p -> c.id.equals(p.owner) ? 0 : 1).thenComparingDouble(p -> p.center().distanceToSqr(this.player.position())));
        int pages = Math.max(1, (all.size() + PER_PAGE - 1) / PER_PAGE);
        this.page = Math.clamp(this.page, 0, pages - 1);
        int most = this.galaxy.civs().stream().mapToInt(x -> this.galaxy.ownedBy(x.id).size()).max().orElse(0);
        for (int i = 0; i < PER_PAGE && this.page * PER_PAGE + i < all.size(); i++) {
            Planet p = all.get(this.page * PER_PAGE + i);
            boolean mine = c.id.equals(p.owner);
            boolean course = c.course == p.id;
            int empire = p.owner == null ? 0 : this.galaxy.ownedBy(p.owner).size();
            List<Component> lore = new ArrayList<>();
            lore.add(Gear.line(p.type.title, ChatFormatting.GRAY));
            lore.add(Gear.line(mine ? c.home == p.id ? "Your home" : "Yours" : p.owner == null ? "Nobody lives here" : "Owner: " + this.galaxy.ownerName(p), mine ? ChatFormatting.GREEN : ChatFormatting.WHITE));
            if (empire > 1) {
                lore.add(Gear.line("Empire of " + empire + " planets" + (empire == most ? ", the biggest here" : ""), ChatFormatting.LIGHT_PURPLE));
            }
            if (p.owner != null && !mine && this.galaxy.online(p.owner) != null) {
                lore.add(Gear.line("Its owner is here now", ChatFormatting.YELLOW));
            }
            if (this.galaxy.shielded(p)) {
                lore.add(Gear.line("Shielded: nobody can land yet", ChatFormatting.AQUA));
            }
            if (this.galaxy.invasionOf(p) != null) {
                lore.add(Gear.line("Under attack right now", ChatFormatting.RED));
            }
            lore.add(Gear.line(Math.round(p.center().distanceTo(this.player.position())) + " blocks away", ChatFormatting.GRAY));
            lore.add(Gear.line(course ? "Your course: click to clear it" : "Click: your ship shows the way", ChatFormatting.YELLOW));
            Item look = PlanetType.block(p.type.ground).getBlock().asItem();
            this.box.setItem(i, named(new ItemStack(look == Items.AIR ? Items.STONE : look), p.name, mine ? ChatFormatting.GREEN : p.owner == null ? ChatFormatting.GRAY : ChatFormatting.RED, lore, course));
            this.shown.put(i, p);
        }
        this.box.setItem(BACK, named(new ItemStack(Items.ARROW), "Back", ChatFormatting.YELLOW, List.of(), false));
        if (this.page > 0) {
            this.box.setItem(EARLIER, named(new ItemStack(Items.PAPER), "Previous page", ChatFormatting.YELLOW, List.of(), false));
        }
        if (this.page < pages - 1) {
            this.box.setItem(LATER, named(new ItemStack(Items.PAPER), "Next page", ChatFormatting.YELLOW, List.of(), false));
        }
        this.box.setItem(CLOSE, named(new ItemStack(Items.BARRIER), "Close", ChatFormatting.RED, List.of(), false));
    }

    // ------------------------------------------------------------------ clicks

    @Override
    public void clicked(int slot, int button, ContainerInput input, Player who) {
        this.setCarried(ItemStack.EMPTY);
        if (Galaxy.of(this.player.level()) != this.galaxy) {
            this.player.closeContainer();
            return;
        }
        if (slot >= 0 && slot < 54 && (input == ContainerInput.PICKUP || input == ContainerInput.QUICK_MOVE)) {
            if (slot == CLOSE) {
                this.player.closeContainer();
                return;
            }
            if (this.map) {
                if (slot == BACK) {
                    open(this.player, this.galaxy, false);
                    return;
                }
                this.mapClick(slot);
            } else {
                if (slot == MAP) {
                    open(this.player, this.galaxy, true);
                    return;
                }
                this.mainClick(slot);
            }
        }
        this.draw(); // what they have may have changed too
        this.sendAllDataToRemote();
    }

    private void mapClick(int slot) {
        if (slot == EARLIER && this.page > 0) {
            this.page--;
        } else if (slot == LATER) {
            this.page++;
        } else if (this.shown.get(slot) != null) {
            Civ c = this.galaxy.civ(this.player);
            Planet p = this.shown.get(slot);
            c.course = c.course == p.id ? -1 : p.id;
            this.galaxy.changed();
            this.click(1.4F);
        }
    }

    private void mainClick(int slot) {
        Civ c = this.galaxy.civ(this.player);
        if (c.startOver) {
            return;
        }
        if (slot >= AGES && slot < AGES + Age.values().length) {
            Age a = Age.of(slot - AGES);
            if (a != c.age.next()) {
                return;
            }
            if (!Cost.pay(this.player, a.cost)) {
                this.click(0.5F);
                return;
            }
            c.age = a;
            this.galaxy.changed();
            // both right away: a crash in between would give back what it cost, or take the age away again
            this.galaxy.save(true);
            SubServers.savePlayer(this.player);
            Galaxy.title(this.player, a.title, a.about, ChatFormatting.GOLD);
            this.galaxy.announce(c.name + " reached the " + a.title, ChatFormatting.GOLD);
            this.player.level().playSound(null, this.player.blockPosition(), SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, SoundSource.PLAYERS, 1.0F, 1.0F);
            return;
        }
        int n = slot - WORKSHOP;
        if (n >= 0 && n < Gear.values().length) {
            Gear g = Gear.values()[n];
            if (!this.unlocked(c, g) || !Cost.pay(this.player, g.cost)) {
                this.click(0.5F);
                return;
            }
            g.give(this.player);
            this.player.level().playSound(null, this.player.blockPosition(), SoundEvents.ANVIL_USE, SoundSource.PLAYERS, 0.5F, 1.4F);
        }
    }

    private void click(float pitch) {
        this.player.level().playSound(null, this.player.blockPosition(), SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.PLAYERS, 0.4F, pitch);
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
