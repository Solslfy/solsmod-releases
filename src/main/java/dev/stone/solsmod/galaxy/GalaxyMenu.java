package dev.stone.solsmod.galaxy;

import dev.stone.solsmod.sub.Disguise;
import dev.stone.solsmod.sub.SubServers;
import dev.stone.solsmod.sub.Vanish;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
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
import net.minecraft.world.item.component.ResolvableProfile;

/** /galaxy: your civilization and the ways to the kits (`Kit`), visitors and map at the top, the ages below it, then what the workshop builds in the age you clicked (the one you're in at first). And the map, your visitors, and every planet for ops. */
final class GalaxyMenu extends ChestMenu {
    enum Page {
        MAIN("Your civilization"), MAP("Galaxy map: click to set course"), VISITORS("Visitors: click to let them in"), MOD("Moderator: click to go there");

        final String title;

        Page(String title) {
            this.title = title;
        }
    }

    static final int MOD = 0;
    static final int KITS = 2;
    static final int ALIENS = 3;
    private static final int CIV = 4;
    static final int EMPIRE = 5;
    static final int VISITORS = 6;
    /** Wrecks and Planet Crackers out in space. */
    static final int SCANNER = 7;
    static final int MAP = 8;
    /** Two rows of ages at most. */
    static final int AGES = 9;
    static final int WORKSHOP = 27;
    private static final int BACK = 45;
    static final int OWNER = 47;
    static final int STATION = 47;
    static final int ORDER = 49;
    private static final int EARLIER = 48;
    static final int EVERYONE = 49;
    private static final int LATER = 50;
    private static final int CLOSE = 53;
    private static final int PER_PAGE = 45;

    private final SimpleContainer box;
    private final ServerPlayer player;
    private final Galaxy galaxy;
    private final Page show;
    private final Map<Integer, Planet> shown = new HashMap<>();
    private final Map<Integer, Civ> people = new HashMap<>();
    /** Whose visitors this page is about: their own, or those of someone who made them a helper. */
    private Civ owner;
    private Civ listed;
    private List<Civ> list = List.of();
    private int page;
    /** The map's order: from the sun outwards, or what's closest first. */
    private boolean nearest;
    /** Whose things the workshop shows. */
    private Age looking;

    static void open(ServerPlayer p, Galaxy g, Page show) {
        p.openMenu(new SimpleMenuProvider((id, inv, pl) -> new GalaxyMenu(id, inv, new SimpleContainer(54), p, g, show),
            Component.literal(show.title)));
    }

    private GalaxyMenu(int id, Inventory inv, SimpleContainer box, ServerPlayer player, Galaxy galaxy, Page show) {
        super(MenuType.GENERIC_9x6, id, inv, box, 6);
        this.box = box;
        this.player = player;
        this.galaxy = galaxy;
        this.show = show;
        this.owner = galaxy.civ(player);
        this.looking = this.owner.age;
        this.draw();
    }

    static ItemStack named(ItemStack s, String name, ChatFormatting color, List<Component> lore, boolean glint) {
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
        this.people.clear();
        switch (this.show) {
            case MAIN -> this.drawMain();
            case MAP, MOD -> this.drawMap(this.show == Page.MOD);
            case VISITORS -> this.drawVisitors();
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
        about.add(Gear.line(this.galaxy.forever(c) ? "Shield: always on" : c.shield > 0 ? "Shield: " + Galaxy.minutes(c.shield) + " of playing left" : "No shield: you can be invaded", c.shield > 0 || this.galaxy.forever(c) ? ChatFormatting.AQUA : ChatFormatting.RED));
        about.add(Component.empty());
        about.add(Gear.line("Lose your last planet and you start over.", ChatFormatting.DARK_GRAY));
        about.add(Gear.line("Conquer others and you live on there.", ChatFormatting.DARK_GRAY));
        about.add(Gear.line("/galaxy giveup resets your planet and you start over.", ChatFormatting.DARK_GRAY));
        this.box.setItem(CIV, named(new ItemStack(Items.RECOVERY_COMPASS), c.name() + "'s civilization", ChatFormatting.GOLD, about, false));
        this.box.setItem(MAP, named(new ItemStack(Items.SPYGLASS), "Galaxy map", ChatFormatting.GOLD, List.of(
            Gear.line("Every planet and who owns it.", ChatFormatting.GRAY), Gear.line("Click to open", ChatFormatting.YELLOW)), false));
        this.box.setItem(VISITORS, named(new ItemStack(Items.PLAYER_HEAD), "Visitors", ChatFormatting.GOLD, List.of(
            Gear.line(c.open ? "Everyone can visit your planets." : c.friends.isEmpty() ? "Nobody can visit your planets yet." : c.friends.size() + (c.friends.size() == 1 ? " player" : " players") + " can visit your planets.", ChatFormatting.GRAY),
            Gear.line("Click to choose who can", ChatFormatting.YELLOW)), false));
        long ready = java.util.Arrays.stream(Kit.values()).filter(k -> k.owns(c) && k.left(c) == 0 && (this.player.isCreative() || k.age.ordinal() <= c.age.ordinal())).count();
        this.box.setItem(KITS, named(new ItemStack(Items.CHEST), "Kits", ChatFormatting.GOLD, List.of(
            Gear.line("Bought once with diamonds, then yours again and again.", ChatFormatting.GRAY),
            Gear.line(ready > 0 ? ready + (ready == 1 ? " is" : " are") + " ready to take. Click to open" : "Click to open", ChatFormatting.YELLOW)), ready > 0));
        this.box.setItem(ALIENS, named(new ItemStack(Items.WARPED_FUNGUS), "Aliens", ChatFormatting.GOLD, List.of(
            Gear.line("Who lives out there, what they think of you,", ChatFormatting.GRAY), Gear.line("and how to trade or make peace with them.", ChatFormatting.GRAY), Gear.line("Click to open", ChatFormatting.YELLOW)), false));
        this.box.setItem(EMPIRE, named(new ItemStack(Items.GOLDEN_HELMET), "Empire", ChatFormatting.GOLD, List.of(
            c.empire != null ? Gear.line(c.empire.name + ": " + c.empire.soldiers + (c.empire.soldiers == 1 ? " soldier" : " soldiers"), ChatFormatting.GREEN)
                : c.lord != null ? Gear.line("You're a vassal of " + (this.galaxy.empires.of(c.lord) == null ? "an empire" : this.galaxy.empires.of(c.lord).name), ChatFormatting.GREEN)
                : Gear.line("Soldiers, vassals and tribute, from the " + Age.EMPIRE.title + " on.", ChatFormatting.GRAY),
            Gear.line("Click to open", ChatFormatting.YELLOW)), false));
        this.box.setItem(SCANNER, named(new ItemStack(Items.SCULK_SENSOR), "Space scanner", ChatFormatting.GOLD, List.of(
            Gear.line("Wrecks with salvage in them, and Planet Crackers.", ChatFormatting.GRAY), Gear.line("Click to open", ChatFormatting.YELLOW)), false));
        if (Galaxy.moderates(this.player)) {
            this.box.setItem(MOD, named(new ItemStack(Items.ENDER_EYE), "Moderator", ChatFormatting.LIGHT_PURPLE, List.of(
                Gear.line("Go to any planet. Shields and turrets let you through.", ChatFormatting.GRAY), Gear.line("Click to open (only moderators see this)", ChatFormatting.YELLOW)), false));
        }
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
            lore.add(a == this.looking ? Gear.line("What it builds is below", ChatFormatting.AQUA)
                : Gear.line((next && Cost.canPay(this.player, a.cost) ? "Right-click" : "Click") + " to see what it builds", ChatFormatting.YELLOW));
            ItemStack icon = new ItemStack(have || next ? a.icon : Items.STRUCTURE_VOID);
            icon.set(DataComponents.ATTRIBUTE_MODIFIERS, net.minecraft.world.item.component.ItemAttributeModifiers.EMPTY);
            this.box.setItem(AGES + a.ordinal(), named(icon, a.title, have ? ChatFormatting.GREEN : next ? ChatFormatting.YELLOW : ChatFormatting.DARK_GRAY, lore, a == this.looking));
        }
        for (Gear g : this.looking.gear()) {
            boolean open = this.unlocked(c, g);
            List<Component> lore = new ArrayList<>();
            g.about.forEach(l -> lore.add(Gear.line(l, ChatFormatting.GRAY)));
            lore.add(Component.empty());
            this.costs(lore, g.cost);
            lore.add(!open ? Gear.line(g.age.ordinal() <= c.age.ordinal() ? "First: fly to space in the Explorer Rocket" : "Unlocks in the " + g.age.title, ChatFormatting.DARK_GRAY)
                : !g.built() && !this.player.isCreative() ? Gear.line("The workshop can't build this", ChatFormatting.DARK_GRAY)
                : Cost.canPay(this.player, g.cost) ? Gear.line("Click to build", ChatFormatting.YELLOW) : Gear.line("You still need the red ones", ChatFormatting.RED));
            ItemStack icon = open ? g.stack() : new ItemStack(Items.STRUCTURE_VOID);
            icon.remove(DataComponents.CUSTOM_DATA); // only a picture of it
            this.box.setItem(slot(g), named(icon, g.title + (g.amount > 1 ? " x" + g.amount : ""), open ? ChatFormatting.GOLD : ChatFormatting.DARK_GRAY, lore, false));
        }
        this.box.setItem(CLOSE, named(new ItemStack(Items.BARRIER), "Close", ChatFormatting.RED, List.of(), false));
    }

    /** Where this is in the workshop, while the menu shows its age. */
    static int slot(Gear g) {
        return WORKSHOP + g.age.gear().indexOf(g);
    }

    private boolean unlocked(Civ c, Gear g) {
        return this.player.isCreative() || g.age.ordinal() <= c.age.ordinal() && (c.program || !g.isShip() && g != Gear.STATION);
    }

    private void costs(List<Component> lore, List<Cost> costs) {
        for (Cost x : costs) {
            int has = x.has(this.player);
            boolean ok = has >= x.count() || this.player.isCreative();
            lore.add(Component.literal((ok ? "\u2714 " : "\u2718 ") + x.count() + " ").append(x.stack().getHoverName().copy().withStyle(s -> s.withColor((net.minecraft.network.chat.TextColor) null)))
                .append(ok ? "" : " (you have " + has + ")").withStyle(s -> s.withItalic(false).withColor(ok ? ChatFormatting.GREEN : ChatFormatting.RED)));
        }
    }

    // ------------------------------------------------------------------ the map

    private void drawMap(boolean mod) {
        Civ c = this.galaxy.civ(this.player);
        List<Planet> all = new ArrayList<>(this.galaxy.planets().stream().filter(p -> !p.destroyed).toList());
        if (mod) { // whoever is playing now first, then by name
            all.sort(Comparator.<Planet>comparingInt(p -> p.owner == null ? 2 : this.isOn(p.owner) ? 0 : 1).thenComparing(p -> this.galaxy.ownerName(p), String.CASE_INSENSITIVE_ORDER).thenComparingInt(p -> p.id));
        } else {
            all.sort(this.nearest ? Comparator.<Planet>comparingDouble(p -> this.galaxy.space.from(this.player, p))
                : Comparator.<Planet>comparingInt(p -> this.galaxy.space.orbit(p).ring()).thenComparingInt(p -> p.orbit));
        }
        int pages = Math.max(1, (all.size() + PER_PAGE - 1) / PER_PAGE);
        this.page = Math.clamp(this.page, 0, pages - 1);
        int most = this.galaxy.civs().stream().mapToInt(x -> this.galaxy.ownedBy(x.id).size()).max().orElse(0);
        for (int i = 0; i < PER_PAGE && this.page * PER_PAGE + i < all.size(); i++) {
            Planet p = all.get(this.page * PER_PAGE + i);
            boolean mine = c.id.equals(p.owner);
            boolean course = !mod && c.course == p.id;
            int empire = p.owner == null ? 0 : this.galaxy.ownedBy(p.owner).size();
            List<Component> lore = new ArrayList<>();
            boolean alien = p.alien();
            lore.add(Gear.line((p.aliens != null ? p.aliens.kind.substring(0, 1).toUpperCase(java.util.Locale.ROOT) + p.aliens.kind.substring(1) : p.type.title) + ", " + p.radius * 2 + " blocks wide", ChatFormatting.GRAY));
            List<Land> lands = p.destroyed ? List.of() : p.lands();
            for (int from = 0; from < lands.size(); from += 3) {
                String line = lands.subList(from, Math.min(from + 3, lands.size())).stream().map(l -> l.title).collect(java.util.stream.Collectors.joining(", "));
                lore.add(Gear.line(from == 0 ? Character.toUpperCase(line.charAt(0)) + line.substring(1) + (lands.size() > 3 ? "," : "") : line, ChatFormatting.DARK_GREEN));
            }
            lore.add(Gear.line(mine ? c.home == p.id ? "Your home" : "Yours" : alien ? "Home of the " + p.aliens.title : p.owner == null ? "Nobody lives here" : "Owner: " + this.galaxy.ownerName(p), mine ? ChatFormatting.GREEN : alien ? p.aliens.color : ChatFormatting.WHITE));
            if (alien) {
                Standing.Mood mood = this.galaxy.aliens.mood(p, c.id);
                lore.add(Gear.line(c.id.equals(p.town.lord) ? "Your vassals" : mood.title + (mood.price > 0 ? ": they trade with you" : ": they shoot at you"), mood.color));
                if (p.town.lord != null && !c.id.equals(p.town.lord)) {
                    lore.add(Gear.line("Vassals of " + this.galaxy.civ(p.town.lord).name(), ChatFormatting.LIGHT_PURPLE));
                }
            }
            Civ owned = p.owner == null ? null : this.galaxy.civ(p.owner);
            if (owned != null && (owned.empire != null || this.galaxy.empires.of(owned.lord) != null)) {
                lore.add(Gear.line(owned.empire != null ? owned.empire.name : c.id.equals(owned.lord) ? "Your vassal" : "Vassal of " + this.galaxy.empires.of(owned.lord).name, ChatFormatting.LIGHT_PURPLE));
            }
            if (empire > 1) {
                lore.add(Gear.line(empire + " planets" + (empire == most ? ", the biggest here" : ""), ChatFormatting.LIGHT_PURPLE));
            }
            if (p.owner != null && !mine && this.isOn(p.owner)) {
                // they can own several planets, and be on none of them
                boolean there = this.galaxy.on(this.galaxy.online(p.owner)) == p;
                lore.add(Gear.line(there ? "Its owner is on it now" : "Its owner is playing, but not on it", ChatFormatting.YELLOW));
            }
            String landing = this.landing(p, mine);
            if (landing != null) {
                lore.add(Gear.line(landing, ChatFormatting.AQUA));
            }
            if (this.galaxy.invasionOf(p) != null) {
                lore.add(Gear.line("Under attack right now", ChatFormatting.RED));
            }
            long away = Math.round(this.galaxy.space.from(this.player, p));
            lore.add(Gear.line(Orbit.nth(this.galaxy.space.orbit(p).ring() + 1) + " orbit from the sun, " + (this.galaxy.on(this.player) == p ? "you are here" : away + " blocks away"), ChatFormatting.GRAY));
            if (this.galaxy.space.collision.coming(p)) {
                lore.add(Gear.line("Collides with " + this.galaxy.space.collision.other(p).name + " in " + this.galaxy.space.collision.left(), ChatFormatting.RED));
            }
            if (!mod && SpaceProgram.warps(Rig.under(this.player))) {
                lore.add(Gear.line("Right-click: jump there with your Warp Drive", ChatFormatting.LIGHT_PURPLE));
            }
            lore.add(mod ? Gear.line("Click to teleport there", ChatFormatting.YELLOW) : Gear.line(course ? "Your course: click to clear it" : "Click: your ship shows the way", ChatFormatting.YELLOW));
            Item look = PlanetType.block(p.aliens != null ? p.aliens.trim : p.type.ground).getBlock().asItem();
            this.box.setItem(i, named(mod && p.owner != null ? head(this.galaxy.civ(p.owner)) : new ItemStack(look == Items.AIR ? Items.STONE : look), mod && p.owner != null ? this.galaxy.ownerName(p) + ": " + p.name : p.name, mine ? ChatFormatting.GREEN : alien ? p.aliens.color : p.owner == null ? ChatFormatting.GRAY : ChatFormatting.RED, lore, course));
            this.shown.put(i, p);
        }
        this.buttons(pages);
        if (!mod) {
            boolean station = this.galaxy.space.orbital(c.id) != null;
            this.box.setItem(STATION, named(new ItemStack(station ? Items.BEACON : Items.STRUCTURE_VOID), "Your station", station ? ChatFormatting.GOLD : ChatFormatting.DARK_GRAY, List.of(
                Gear.line(station ? c.course == Orbital.COURSE ? "Your course: click to clear it" : "Click: your ship shows the way" : "Build an Orbital Station in the workshop", station ? ChatFormatting.YELLOW : ChatFormatting.GRAY)), c.course == Orbital.COURSE));
            this.box.setItem(ORDER, named(new ItemStack(Items.COMPASS), this.nearest ? "The closest first" : "In order of their orbits, from the sun", ChatFormatting.GOLD, List.of(
                Gear.line("Click to change the order", ChatFormatting.YELLOW)), false));
        }
    }

    /** What this planet's shield and its owner's visitors mean for whoever looks at the map, or null when it's like any other. */
    private String landing(Planet p, boolean mine) {
        boolean shielded = this.galaxy.shielded(p);
        Civ owner = p.owner == null ? null : this.galaxy.civ(p.owner);
        if (owner == null) {
            return null;
        }
        if (mine) {
            return shielded ? owner.open ? "Shielded, but open: everyone can visit" : "Shielded: only your visitors can land" : owner.open ? "Open: everyone can visit" : null;
        }
        if (owner.friends.contains(this.player.getUUID())) {
            return (shielded ? "Shielded, but you" : "You") + " can visit and build here";
        }
        if (!this.galaxy.mayVisit(p, this.player)) {
            return shielded ? this.galaxy.forever(owner) && owner.home == p.id ? "Always shielded: you can't land" : "Shielded: you can't land yet" : null;
        }
        return owner.open ? shielded ? "Shielded, but open: you can visit" : "Open: you can visit" : shielded ? "Shielded, but moderators can land" : null;
    }

    private void buttons(int pages) {
        this.box.setItem(BACK, named(new ItemStack(Items.ARROW), "Back", ChatFormatting.YELLOW, List.of(), false));
        if (this.page > 0) {
            this.box.setItem(EARLIER, named(new ItemStack(Items.PAPER), "Previous page", ChatFormatting.YELLOW, List.of(), false));
        }
        if (this.page < pages - 1) {
            this.box.setItem(LATER, named(new ItemStack(Items.PAPER), "Next page", ChatFormatting.YELLOW, List.of(), false));
        }
        this.box.setItem(CLOSE, named(new ItemStack(Items.BARRIER), "Close", ChatFormatting.RED, List.of(), false));
    }

    // ------------------------------------------------------------------ visitors

    /** Online, as far as this player may know. */
    private boolean isOn(UUID id) {
        ServerPlayer p = this.galaxy.online(id);
        return p != null && (p == this.player || !Vanish.is(p));
    }

    private ItemStack head(Civ of) {
        ItemStack s = new ItemStack(Items.PLAYER_HEAD);
        ServerPlayer online = this.galaxy.server.getPlayerList().getPlayer(of.id);
        s.set(DataComponents.PROFILE, online != null ? ResolvableProfile.createResolved(Disguise.shownProfile(online)) : ResolvableProfile.createUnresolved(of.realName));
        return s;
    }

    /** Everyone whose visitors this player can choose, themselves first. */
    private List<Civ> owners() {
        List<Civ> all = new ArrayList<>();
        all.add(this.galaxy.civ(this.player));
        this.galaxy.civs().stream().filter(x -> x != all.get(0) && GalaxyCommands.manages(this.player, x)).forEach(all::add);
        return all;
    }

    private void drawVisitors() {
        List<Civ> owners = this.owners();
        if (!owners.contains(this.owner)) {
            this.owner = owners.get(0);
        }
        Civ of = this.owner;
        boolean mine = of == owners.get(0);
        if (this.listed != of) { // sorted once, so nobody moves under the mouse while they click
            this.listed = of;
            this.list = new ArrayList<>(this.galaxy.civs().stream().filter(x -> x != of && !x.id.equals(this.player.getUUID())).toList());
            this.list.sort(Comparator.<Civ>comparingInt(x -> of.friends.contains(x.id) ? 0 : this.isOn(x.id) ? 1 : 2).thenComparing(x -> x.name(), String.CASE_INSENSITIVE_ORDER));
        }
        List<Civ> all = this.list;
        int pages = Math.max(1, (all.size() + PER_PAGE - 1) / PER_PAGE);
        this.page = Math.clamp(this.page, 0, pages - 1);
        for (int i = 0; i < PER_PAGE && this.page * PER_PAGE + i < all.size(); i++) {
            Civ x = all.get(this.page * PER_PAGE + i);
            boolean can = of.friends.contains(x.id);
            boolean helps = of.helpers.contains(x.id);
            List<Component> lore = new ArrayList<>();
            lore.add(Gear.line(helps ? "Can visit and build, and let others in" : can ? "Can visit and build" : of.open ? "Can visit, like everyone" : "Can't visit", can || of.open ? ChatFormatting.GREEN : ChatFormatting.GRAY));
            if (this.isOn(x.id)) {
                lore.add(Gear.line("Here now", ChatFormatting.YELLOW));
            }
            lore.add(Component.empty());
            if (mine || !helps) {
                lore.add(Gear.line(can ? "Click: stop letting them visit" : "Click: let them visit", ChatFormatting.YELLOW));
            }
            if (mine) {
                lore.add(Gear.line(helps ? "Right-click: don't let them invite others" : "Right-click: let them invite others too", ChatFormatting.YELLOW));
            }
            this.box.setItem(i, named(this.head(x), x.name(), can ? ChatFormatting.GREEN : ChatFormatting.WHITE, lore, false));
            this.people.put(i, x);
        }
        if (all.isEmpty()) {
            this.box.setItem(22, named(new ItemStack(Items.PAPER), "Nobody else has been here yet", ChatFormatting.GRAY, List.of(), false));
        }
        this.buttons(pages);
        if (mine) {
            this.box.setItem(EVERYONE, named(new ItemStack(of.open ? Items.OAK_DOOR : Items.IRON_DOOR), of.open ? "Open to everyone" : "Only the visitors you choose", of.open ? ChatFormatting.GREEN : ChatFormatting.GRAY, List.of(
                Gear.line("Open: anyone can visit. While your shield is up they", ChatFormatting.GRAY), Gear.line("can't break, build or hurt anything there.", ChatFormatting.GRAY),
                Gear.line(of.open ? "Click to close" : "Click to open", ChatFormatting.YELLOW)), false));
        }
        if (owners.size() > 1) {
            this.box.setItem(OWNER, named(this.head(of), mine ? "Your planets" : of.name() + "'s planets", ChatFormatting.GOLD, List.of(
                Gear.line("You can choose visitors for " + (owners.size() - 1) + (owners.size() == 2 ? " other player" : " other players"), ChatFormatting.GRAY), Gear.line("Click to switch", ChatFormatting.YELLOW)), false));
        }
    }

    // ------------------------------------------------------------------ clicks

    @Override
    public void clicked(int slot, int button, ContainerInput input, Player who) {
        this.setCarried(ItemStack.EMPTY);
        if (Galaxy.around(this.player.level()) != this.galaxy) {
            this.player.closeContainer();
            return;
        }
        if (slot >= 0 && slot < 54 && (input == ContainerInput.PICKUP || input == ContainerInput.QUICK_MOVE)) {
            if (slot == CLOSE) {
                this.player.closeContainer();
                return;
            }
            if (this.show == Page.MAIN && slot == SCANNER) {
                CrackerMenu.Scanner.open(this.player, this.galaxy);
                return;
            }
            if (this.show == Page.MAIN && slot == KITS) {
                Kit.open(this.player, this.galaxy);
                return;
            }
            if (this.show == Page.MAIN) {
                Page to = slot == MAP ? Page.MAP : slot == VISITORS ? Page.VISITORS : slot == MOD && Galaxy.moderates(this.player) ? Page.MOD : null;
                if (to != null) {
                    open(this.player, this.galaxy, to);
                    return;
                }
                if (slot == ALIENS || slot == EMPIRE) {
                    if (slot == ALIENS) {
                        AliensMenu.open(this.player, this.galaxy, null);
                    } else {
                        EmpireMenu.open(this.player, this.galaxy);
                    }
                    return;
                }
                this.mainClick(slot, button == 1);
            } else if (slot == BACK) {
                open(this.player, this.galaxy, Page.MAIN);
                return;
            } else if (this.show == Page.VISITORS) {
                this.visitorClick(slot, button == 1);
            } else if (this.show == Page.MOD && this.shown.get(slot) != null) {
                Planet to = this.shown.get(slot);
                this.player.closeContainer();
                this.galaxy.inspect(this.player, to);
                return;
            } else {
                this.mapClick(slot, button == 1);
            }
        }
        this.draw(); // what they have may have changed too
        this.sendAllDataToRemote();
    }

    /** Where this planet is on the page that's open, or -1. */
    int slotOf(Planet p) {
        return this.shown.entrySet().stream().filter(e -> e.getValue() == p).findFirst().map(Map.Entry::getKey).orElse(-1);
    }

    private void mapClick(int slot, boolean right) {
        if (slot == EARLIER && this.page > 0) {
            this.page--;
        } else if (slot == LATER) {
            this.page++;
        } else if (this.show == Page.MAP && slot == ORDER) {
            this.nearest = !this.nearest;
            this.page = 0;
            this.click(1.4F);
        } else if (this.show == Page.MAP && slot == STATION) {
            Orbital.course(this.player, this.galaxy, this.galaxy.civ(this.player));
            this.click(1.4F);
        } else if (this.show == Page.MAP && this.shown.get(slot) != null) {
            Civ c = this.galaxy.civ(this.player);
            Planet p = this.shown.get(slot);
            if (right && SpaceProgram.warps(Rig.under(this.player))) {
                this.player.closeContainer();
                SpaceProgram.warp(this.player, this.galaxy, p);
                return;
            }
            c.course = c.course == p.id ? -1 : p.id;
            this.galaxy.changed();
            this.click(1.4F);
        }
    }

    private void visitorClick(int slot, boolean right) {
        Civ me = this.galaxy.civ(this.player);
        Civ x = this.people.get(slot);
        if (x != null) {
            if (right && this.owner == me) {
                GalaxyCommands.helper(this.player, this.galaxy, me, x);
            } else {
                GalaxyCommands.friend(this.player, this.galaxy, this.owner, x); // checks again whether they (still) may
            }
        } else if (slot == EVERYONE && this.owner == me) {
            GalaxyCommands.open(this.player, this.galaxy, me, !me.open);
        } else if (slot == OWNER) {
            List<Civ> owners = this.owners();
            this.owner = owners.get((owners.indexOf(this.owner) + 1) % owners.size());
            this.page = 0;
        } else {
            this.mapClick(slot, right);
            return;
        }
        this.click(1.4F);
    }

    private void mainClick(int slot, boolean right) {
        Civ c = this.galaxy.civ(this.player);
        if (c.startOver) {
            return;
        }
        if (slot >= AGES && slot < AGES + Age.values().length) {
            Age a = Age.of(slot - AGES);
            if (right || a != c.age.next() || !Cost.pay(this.player, a.cost)) {
                this.looking = a;
                this.click(1.4F);
                return;
            }
            c.age = a;
            this.looking = a;
            this.galaxy.changed();
            // both right away: a crash in between would give back what it cost, or take the age away again
            this.galaxy.save(true);
            SubServers.savePlayer(this.player);
            Galaxy.title(this.player, a.title, a.about, ChatFormatting.GOLD);
            this.galaxy.announce(this.galaxy.actor(c) + " reached the " + a.title, ChatFormatting.GOLD);
            this.player.level().playSound(null, this.player.blockPosition(), SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, SoundSource.PLAYERS, 1.0F, 1.0F);
            return;
        }
        int n = slot - WORKSHOP;
        List<Gear> things = this.looking.gear();
        if (n >= 0 && n < things.size()) {
            Gear g = things.get(n);
            if (!this.unlocked(c, g) || !g.built() && !this.player.isCreative() || !Cost.pay(this.player, g.cost)) {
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
