package dev.stone.solsmod.galaxy;

import dev.stone.solsmod.sub.Disguise;
import dev.stone.solsmod.sub.Vanish;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ResolvableProfile;

/** The desks of a Planet Cracker, and the page that shows how far it's built (`/galaxy cracker`). */
abstract class CrackerMenu extends Panel {
    final Cracker ship;

    private CrackerMenu(int id, Inventory inv, ServerPlayer p, Cracker ship) {
        super(id, inv, p, ship.galaxy);
        this.ship = ship;
    }

    /** One of its desks. */
    static void open(ServerPlayer p, Cracker ship, String what) {
        switch (what) {
            case Cracker.NAV -> open(p, "Navigation", (id, inv) -> new Navigation(id, inv, p, ship));
            case Cracker.WEAPON -> open(p, "Weapon control", (id, inv) -> new Weapon(id, inv, p, ship));
            case Cracker.DEFENSE -> open(p, "Defense", (id, inv) -> new Defense(id, inv, p, ship));
            case Cracker.ENGINEERING -> open(p, "Engineering", (id, inv) -> new Engineering(id, inv, p, ship));
            case Cracker.HOLD -> HoldMenu.open(p, ship.galaxy, ship::hauls, () -> aboard(p, ship) ? null : "You left the ship");
            default -> main(p, ship);
        }
    }

    static void main(ServerPlayer p, Cracker ship) {
        open(p, "Planet Cracker", (id, inv) -> new Main(id, inv, p, ship));
    }

    private static boolean aboard(ServerPlayer p, Cracker ship) {
        return !ship.gone && ship.holds(p);
    }

    @Override
    String closed() {
        return this.ship.gone ? this.ship.title() + " is gone" : aboard(this.player, this.ship) ? null : "You left the ship";
    }

    /** Does it, and says why when it can't. */
    void did(String no) {
        if (no != null) {
            this.no(no);
        }
    }

    static String percent(float of, float most) {
        return Math.round(of * 100 / most) + "%";
    }

    /** What every desk shows on top: how the ship is. */
    void state(int slot) {
        Cracker s = this.ship;
        List<Component> lore = new ArrayList<>();
        lore.add(Gear.line("Power " + percent(s.energy, Cracker.MOST_ENERGY) + ", " + s.rods + " fuel left", s.energy < 100 ? ChatFormatting.RED : ChatFormatting.GREEN));
        lore.add(Gear.line("Shield " + percent(s.shield, Cracker.MOST_SHIELD), s.shield <= 0 ? ChatFormatting.RED : ChatFormatting.AQUA));
        lore.add(Gear.line("Hull " + percent(s.hullHealth, Cracker.MOST_HULL), s.hullHealth < Cracker.MOST_HULL / 2 ? ChatFormatting.RED : ChatFormatting.GREEN));
        long guns = java.util.stream.IntStream.range(0, s.turrets.length).filter(i -> s.turrets[i] > 0).count();
        lore.add(Gear.line(guns + " of " + s.turrets.length + " turrets work", guns < s.turrets.length ? ChatFormatting.YELLOW : ChatFormatting.GREEN));
        s.faults.keySet().forEach(f -> lore.add(Gear.line(f.title + " broken: " + f.about, ChatFormatting.RED)));
        Planet near = s.galaxy.space.near(s.pos, 200);
        lore.add(Gear.line(near == null ? "Out in space" : near.name + " is " + Math.round(s.gap(near)) + " blocks away", ChatFormatting.GRAY));
        this.put(slot, Items.RECOVERY_COMPASS, s.title(), ChatFormatting.GOLD, lore, null);
    }

    // ------------------------------------------------------------------ building it, its crew

    static final class Main extends CrackerMenu {
        static final int STATE = 4;
        static final int STAGES = 11;
        static final int PARTS = 28;
        static final int SHUTTLE = 47;
        static final int CREW = 49;
        static final int COURSE = 51;

        private Main(int id, Inventory inv, ServerPlayer p, Cracker ship) {
            super(id, inv, p, ship);
        }

        @Override
        String closed() {
            return this.ship.gone ? this.ship.title() + " is gone" : Galaxy.around(this.player.level()) != this.galaxy ? "You left the galaxy" : null;
        }

        @Override
        void draw() {
            Cracker s = this.ship;
            if (s.finished()) {
                this.state(STATE);
            } else {
                this.put(STATE, Gear.CRACKER.stack(), s.title(), ChatFormatting.GOLD, lines("Built in " + Cracker.DONE + " stages. It takes salvage from wrecks,|nuclear parts, and a lot of everything else", ChatFormatting.GRAY), false, null);
            }
            Item[] icons = {Items.IRON_BLOCK, Items.FIREWORK_ROCKET, Items.REDSTONE_LAMP, Items.LECTERN, Items.END_CRYSTAL};
            for (int i = 0; i < Cracker.DONE; i++) {
                Cracker.Stage stage = Cracker.STAGES.get(i);
                boolean done = i < s.stage;
                List<Component> lore = lines(stage.about(), ChatFormatting.GRAY);
                if (!done) {
                    stage.cost().forEach(c -> lore.add(Component.literal(c.count() + " ").append(c.stack().getHoverName().copy()).withStyle(x -> x.withItalic(false).withColor(ChatFormatting.DARK_GRAY))));
                }
                lore.add(Gear.line(done ? "Finished" : i == s.stage ? "Being built now" : "Later", done ? ChatFormatting.GREEN : i == s.stage ? ChatFormatting.YELLOW : ChatFormatting.DARK_GRAY));
                this.put(STAGES + i + (i > 1 ? i > 2 ? 1 : 0 : 0), new ItemStack(done || i == s.stage ? icons[i] : Items.STRUCTURE_VOID), i + 1 + ". " + stage.title(), done ? ChatFormatting.GREEN : i == s.stage ? ChatFormatting.YELLOW : ChatFormatting.DARK_GRAY, lore, i == s.stage, null);
            }
            if (!s.finished()) {
                List<Cost> cost = Cracker.STAGES.get(s.stage).cost();
                for (int i = 0; i < cost.size(); i++) {
                    Cost c = cost.get(i);
                    int need = s.needs(i);
                    int part = i;
                    List<Component> lore = new ArrayList<>();
                    lore.add(Gear.line(c.count() - need + " of " + c.count() + " are there", need == 0 ? ChatFormatting.GREEN : ChatFormatting.WHITE));
                    if (need > 0) {
                        lore.add(Gear.line("You have " + c.has(this.player), ChatFormatting.GRAY));
                        if (c.gear() != null && c.gear().cost.isEmpty()) {
                            lore.add(Gear.line(c.gear().about.getFirst(), ChatFormatting.DARK_AQUA));
                        }
                        lore.add(s.near(this.player) ? Gear.line("Click to hand over what you have", ChatFormatting.YELLOW) : Gear.line("Fly up to it in space to hand them over", ChatFormatting.RED));
                    }
                    ItemStack icon = c.stack();
                    String name = icon.getHoverName().getString();
                    icon.setCount(Math.clamp(need, 1, Math.min(99, icon.getMaxStackSize())));
                    this.put(PARTS + i + (i > 3 ? 1 : 0), icon, name, need == 0 ? ChatFormatting.GREEN : ChatFormatting.GOLD, lore, need == 0, need == 0 ? null : right -> this.did(s.deliver(this.player, part)));
                }
            } else {
                this.put(31, Items.LECTERN, "Aboard", ChatFormatting.GOLD, lines("Fly into the blue hangar at its back.|Follow the blue line to the bridge: the helm, the autopilot,|the weapon, the turrets and engineering are all there.|One player can do it all, or everyone takes a desk", ChatFormatting.GRAY), null);
            }
            if (s.friend(this.player.getUUID()) && !s.holds(this.player)) {
                String no = s.cantFetch(this.player);
                this.put(SHUTTLE, Items.MINECART, "Shuttle", ChatFormatting.GOLD, List.of(Gear.line("Brings you from a planet up into its hangar", ChatFormatting.GRAY),
                    no == null ? Gear.line("Click to call it", ChatFormatting.YELLOW) : Gear.line(no, ChatFormatting.RED)), right -> {
                    String why = s.cantFetch(this.player);
                    if (why != null) {
                        this.no(why);
                    } else {
                        s.fetch(this.player);
                        this.player.closeContainer();
                    }
                });
            }
            if (s.crewed(this.player.getUUID()) || s.commands(this.player)) {
                this.put(CREW, Items.PLAYER_HEAD, "Crew", ChatFormatting.GOLD, List.of(Gear.line(s.crew.isEmpty() ? "Only its commander so far" : s.crew.size() + 1 + " people", ChatFormatting.GRAY),
                    Gear.line(s.commands(this.player) ? "Click to choose who does what" : "Click to see who does what", ChatFormatting.YELLOW)), right -> open(this.player, "Crew", (id, inv) -> new Crew(id, inv, this.player, s)));
            }
            Civ c = this.galaxy.civ(this.player);
            this.put(COURSE, Items.COMPASS, "Show me the way", ChatFormatting.GOLD, List.of(Gear.line(c.seek == s.id ? "Your ship points to it. Click to stop that" : "Click: your ship points to it out in space", ChatFormatting.YELLOW)), right -> {
                c.seek = c.seek == s.id ? -1 : s.id;
                this.galaxy.changed();
                this.sound(1.4F);
            });
        }
    }

    static final class Crew extends CrackerMenu {
        private static final int PER_PAGE = 45;
        static final int BACK = 45;
        static final int NEXT = 50;
        private List<Civ> list;
        private int page;

        private Crew(int id, Inventory inv, ServerPlayer p, Cracker ship) {
            super(id, inv, p, ship);
        }

        @Override
        String closed() {
            return this.ship.gone ? this.ship.title() + " is gone" : Galaxy.around(this.player.level()) != this.galaxy ? "You left the galaxy" : null;
        }

        private boolean here(Civ c) {
            ServerPlayer p = this.galaxy.online(c.id);
            return p != null && (p == this.player || !Vanish.is(p));
        }

        private ItemStack head(Civ of) {
            ItemStack s = new ItemStack(Items.PLAYER_HEAD);
            ServerPlayer online = this.galaxy.server.getPlayerList().getPlayer(of.id);
            s.set(DataComponents.PROFILE, online != null ? ResolvableProfile.createResolved(Disguise.shownProfile(online)) : ResolvableProfile.createUnresolved(of.realName));
            return s;
        }

        @Override
        void draw() {
            Cracker s = this.ship;
            boolean boss = s.commands(this.player);
            if (this.list == null) { // sorted once, so nobody moves under the mouse
                this.list = new ArrayList<>(this.galaxy.civs().stream().filter(c -> !c.id.equals(s.owner) && (boss || s.crew.containsKey(c.id))).toList());
                this.list.sort(Comparator.<Civ>comparingInt(c -> s.crew.containsKey(c.id) ? 0 : this.here(c) ? 1 : 2).thenComparing(Civ::name, String.CASE_INSENSITIVE_ORDER));
            }
            int pages = Math.max(1, (this.list.size() + PER_PAGE - 1) / PER_PAGE);
            this.page = Math.clamp(this.page, 0, pages - 1);
            for (int i = 0; i < PER_PAGE && this.page * PER_PAGE + i < this.list.size(); i++) {
                Civ c = this.list.get(this.page * PER_PAGE + i);
                Set<Cracker.Role> roles = s.crew.get(c.id);
                List<Component> lore = new ArrayList<>();
                if (roles == null) {
                    lore.add(Gear.line("Not in the crew", ChatFormatting.GRAY));
                } else {
                    for (Cracker.Role r : Cracker.Role.values()) {
                        lore.add(Gear.line((roles.contains(r) ? "\u2714 " : "\u2718 ") + r.title + ": " + r.about, roles.contains(r) ? ChatFormatting.GREEN : ChatFormatting.DARK_GRAY));
                    }
                }
                if (this.here(c)) {
                    lore.add(Gear.line("Here now", ChatFormatting.YELLOW));
                }
                if (boss) {
                    lore.add(Gear.line(roles == null ? "Click to take them into the crew" : "Click to choose what they do", ChatFormatting.YELLOW));
                    if (roles != null) {
                        lore.add(Gear.line("Right-click to throw them out", ChatFormatting.YELLOW));
                    }
                }
                this.put(i, this.head(c), c.name(), roles != null ? ChatFormatting.GREEN : ChatFormatting.WHITE, lore, false, !boss ? null : right -> this.click(c, right));
            }
            if (this.list.isEmpty()) {
                this.put(22, Items.PAPER, "Nobody else yet", ChatFormatting.GRAY, List.of(), null);
            }
            this.put(BACK, Items.ARROW, "Back", ChatFormatting.YELLOW, List.of(), right -> main(this.player, s));
            if (this.page < pages - 1 || this.page > 0) {
                this.put(NEXT, Items.PAPER, "Next page", ChatFormatting.YELLOW, List.of(), right -> this.page = (this.page + 1) % pages);
            }
        }

        private void click(Civ c, boolean right) {
            Cracker s = this.ship;
            if (!s.commands(this.player)) {
                this.no("Only the commander can do that");
                return;
            }
            ServerPlayer them = this.galaxy.online(c.id);
            if (!s.crew.containsKey(c.id)) {
                s.crew.put(c.id, EnumSet.allOf(Cracker.Role.class));
                if (them != null) {
                    Galaxy.say(them, "You're in the crew of " + s.title() + " now: /galaxy cracker", ChatFormatting.GREEN);
                }
            } else if (right) {
                s.crew.remove(c.id);
                if (them != null) {
                    Galaxy.say(them, "You're not in the crew of " + s.title() + " any more", ChatFormatting.RED);
                }
            } else {
                open(this.player, "What " + c.name() + " does", (id, inv) -> new Roles(id, inv, this.player, s, c));
            }
            this.galaxy.changed();
            this.sound(1.4F);
        }
    }

    static final class Roles extends CrackerMenu {
        static final int FIRST = 19;
        private final Civ who;

        private Roles(int id, Inventory inv, ServerPlayer p, Cracker ship, Civ who) {
            super(id, inv, p, ship);
            this.who = who;
        }

        @Override
        String closed() {
            return this.ship.gone || !this.ship.crew.containsKey(this.who.id) ? this.who.name() + " isn't in the crew any more" : Galaxy.around(this.player.level()) != this.galaxy ? "You left the galaxy" : null;
        }

        @Override
        void draw() {
            Set<Cracker.Role> has = this.ship.crew.getOrDefault(this.who.id, Set.of());
            Item[] icons = {Items.ELYTRA, Items.REDSTONE_LAMP, Items.END_CRYSTAL, Items.SHIELD};
            for (Cracker.Role r : Cracker.Role.values()) {
                boolean on = has.contains(r);
                this.put(FIRST + r.ordinal() * 2, new ItemStack(icons[r.ordinal()]), r.title, on ? ChatFormatting.GREEN : ChatFormatting.GRAY, List.of(Gear.line(r.about, ChatFormatting.GRAY),
                    Gear.line(on ? "Click to take it away" : "Click to let them", ChatFormatting.YELLOW)), on, right -> {
                    Set<Cracker.Role> now = this.ship.crew.get(this.who.id);
                    if (!this.ship.commands(this.player) || now == null) {
                        this.no("Only the commander can do that");
                        return;
                    }
                    if (!now.remove(r)) {
                        now.add(r);
                    }
                    this.galaxy.changed();
                    this.sound(1.4F);
                });
            }
            this.put(45, Items.ARROW, "Back", ChatFormatting.YELLOW, List.of(), right -> open(this.player, "Crew", (id, inv) -> new Crew(id, inv, this.player, this.ship)));
        }
    }

    // ------------------------------------------------------------------ the desks

    static final class Navigation extends CrackerMenu {
        static final int FIRST = 9;
        static final int STOP = 49;

        private Navigation(int id, Inventory inv, ServerPlayer p, Cracker ship) {
            super(id, inv, p, ship);
        }

        @Override
        void draw() {
            Cracker s = this.ship;
            this.state(4);
            List<Planet> all = this.galaxy.planets().stream().filter(p -> !p.destroyed).sorted(Comparator.comparingDouble(s::gap)).limit(36).toList();
            for (int i = 0; i < all.size(); i++) {
                Planet p = all.get(i);
                boolean on = s.course == p.id;
                Item look = PlanetType.block(p.type.ground).getBlock().asItem();
                this.put(FIRST + i, new ItemStack(look == Items.AIR ? Items.STONE : look), p.name, on ? ChatFormatting.AQUA : p.alien() ? ChatFormatting.LIGHT_PURPLE : p.owner == null ? ChatFormatting.GRAY : s.crewed(p.owner) ? ChatFormatting.GREEN : ChatFormatting.RED, List.of(
                    Gear.line(p.alien() ? "Home of the " + p.aliens.title : p.owner == null ? "Nobody lives here" : "Owner: " + this.galaxy.ownerName(p), ChatFormatting.WHITE), Gear.line(Math.round(s.gap(p)) + " blocks away", ChatFormatting.GRAY),
                    Gear.line(on ? "The autopilot flies there now" : "Click: the autopilot flies there", ChatFormatting.YELLOW)), on, right -> {
                    if (!s.can(this.player, Cracker.Role.PILOT)) {
                        this.no("The commander didn't make you a pilot");
                        return;
                    }
                    s.course = p.id;
                    this.galaxy.changed();
                    this.sound(1.4F);
                });
            }
            this.put(STOP, s.course >= 0 ? Items.REDSTONE_BLOCK : Items.LEVER, s.course >= 0 ? "Stop the autopilot" : "The autopilot is off", s.course >= 0 ? ChatFormatting.RED : ChatFormatting.GRAY, List.of(), right -> {
                if (s.can(this.player, Cracker.Role.PILOT)) {
                    s.course = -1;
                    this.galaxy.changed();
                }
            });
        }
    }

    static final class Weapon extends CrackerMenu {
        static final int CELLS = 20;
        static final int FIRE = 22;
        static final int POWER = 24;
        private boolean sure;

        private Weapon(int id, Inventory inv, ServerPlayer p, Cracker ship) {
            super(id, inv, p, ship);
        }

        @Override
        void draw() {
            Cracker s = this.ship;
            this.state(4);
            Cost cell = Cracker.fusion(1);
            ItemStack core = cell.stack();
            String name = core.getHoverName().getString();
            core.setCount(Math.clamp(s.cells, 1, core.getMaxStackSize()));
            this.put(CELLS, core, name + ": " + s.cells + " of " + Cracker.MOST_CELLS, s.cells > 0 ? ChatFormatting.GREEN : ChatFormatting.RED, List.of(Gear.line("Each shot uses one", ChatFormatting.GRAY),
                Gear.line("You have " + cell.has(this.player), ChatFormatting.GRAY), Gear.line("Click to load them", ChatFormatting.YELLOW)), false, right -> this.did(s.loadCells(this.player)));
            this.put(POWER, Items.REDSTONE, "Power: " + percent(s.energy, Cracker.MOST_ENERGY), s.energy >= Cracker.SHOT ? ChatFormatting.GREEN : ChatFormatting.YELLOW, lines("A shot takes " + percent(Cracker.SHOT, Cracker.MOST_ENERGY) + " while it charges.|Engineering loads the fuel", ChatFormatting.GRAY), null);
            Planet planet = this.galaxy.space.near(s.pos, Cracker.RANGE + 60);
            if (s.target >= 0) {
                Planet at = this.galaxy.planet(s.target);
                this.put(FIRE, Items.REDSTONE_BLOCK, s.aimed ? "Firing at " + (at == null ? "?" : at.name) : "Charging: " + s.charge * 100 / Cracker.CHARGE + "%", ChatFormatting.RED, List.of(Gear.line("Stay next to it, and keep them off", ChatFormatting.GRAY),
                    Gear.line("Click to call it off", ChatFormatting.YELLOW)), right -> {
                    if (s.can(this.player, Cracker.Role.GUNNER)) {
                        s.callOff(s.title() + " called it off", false);
                    } else {
                        this.no("The commander didn't give you the weapon");
                    }
                });
                return;
            }
            String no = s.cantCrack(this.player, planet);
            List<Component> lore = new ArrayList<>();
            if (no != null) {
                this.sure = false;
                lore.add(Gear.line(no, ChatFormatting.RED));
            } else {
                lore.add(Gear.line("It charges for " + Cracker.CHARGE / 1200 + " minutes, then they have 90 seconds.", ChatFormatting.GRAY));
                lore.add(Gear.line("Everyone sees it, and it can't be undone:", ChatFormatting.GRAY));
                lore.add(Gear.line(planet.name + " will be gone for good. You get what was on it", ChatFormatting.GRAY));
                lore.add(Gear.line(this.sure ? "Click again if you're sure" : "Click to charge", this.sure ? ChatFormatting.RED : ChatFormatting.YELLOW));
            }
            this.put(FIRE, no != null ? Items.STRUCTURE_VOID : Items.END_CRYSTAL, planet == null ? "No planet in reach" : "Crack " + planet.name, no != null ? ChatFormatting.DARK_GRAY : ChatFormatting.RED, lore, right -> {
                Planet now = this.galaxy.space.near(s.pos, Cracker.RANGE + 60);
                String why = s.cantCrack(this.player, now);
                if (why != null || now != planet) {
                    this.sure = false;
                    this.no(why != null ? why : now.name + " is closer now");
                } else if (!this.sure) {
                    this.sure = true;
                    this.sound(0.8F);
                } else {
                    this.sure = false;
                    s.aim(this.player, now);
                }
            });
        }
    }

    static final class Defense extends CrackerMenu {
        static final int MODES = 20;
        static final int TURRETS = 28;

        private Defense(int id, Inventory inv, ServerPlayer p, Cracker ship) {
            super(id, inv, p, ship);
        }

        @Override
        void draw() {
            Cracker s = this.ship;
            this.state(4);
            Item[] icons = {Items.BELL, Items.SHIELD, Items.BARRIER};
            for (Cracker.Mode m : Cracker.Mode.values()) {
                boolean on = s.mode == m;
                this.put(MODES + m.ordinal() * 2, new ItemStack(icons[m.ordinal()]), m.title, on ? ChatFormatting.GREEN : ChatFormatting.GRAY, List.of(Gear.line(m.about, ChatFormatting.GRAY),
                    Gear.line(on ? "That's how it is" : "Click to choose", on ? ChatFormatting.GREEN : ChatFormatting.YELLOW)), on, right -> {
                    if (!s.can(this.player, Cracker.Role.DEFENDER)) {
                        this.no("The commander didn't give you the turrets");
                        return;
                    }
                    s.mode = m;
                    this.galaxy.changed();
                    this.sound(1.4F);
                });
            }
            for (int i = 0; i < s.turrets.length; i++) {
                boolean works = s.turrets[i] > 0;
                this.put(TURRETS + i + (i > 2 ? 1 : 0), works ? Items.DISPENSER : Items.STRUCTURE_VOID, "Turret " + (i + 1) + ": " + percent(s.turrets[i], Cracker.MOST_TURRET), works ? ChatFormatting.GREEN : ChatFormatting.RED,
                    lines("They find their targets by themselves,|and never shoot at the crew or its friends.|They repair themselves once it's quiet", ChatFormatting.GRAY), null);
            }
        }
    }

    static final class Engineering extends CrackerMenu {
        static final int FUEL = 19;
        static final int HULL = 21;
        static final int STOP = 25;
        static final int FAULTS = 28;

        private Engineering(int id, Inventory inv, ServerPlayer p, Cracker ship) {
            super(id, inv, p, ship);
        }

        @Override
        void draw() {
            Cracker s = this.ship;
            this.state(4);
            Cost rod = Cracker.fuel(1);
            ItemStack icon = rod.stack();
            String name = icon.getHoverName().getString();
            icon.setCount(Math.clamp(s.rods, 1, icon.getMaxStackSize()));
            this.put(FUEL, icon, name + ": " + s.rods + " of " + Cracker.MOST_RODS, s.rods > 0 ? ChatFormatting.GREEN : ChatFormatting.RED, List.of(Gear.line("The reactor burns them when it needs power", ChatFormatting.GRAY),
                Gear.line("You have " + rod.has(this.player), ChatFormatting.GRAY), Gear.line("Click to load them", ChatFormatting.YELLOW)), false, right -> this.did(s.loadRods(this.player)));
            this.put(HULL, Items.IRON_INGOT, "Hull: " + percent(s.hullHealth, Cracker.MOST_HULL), s.hullHealth < Cracker.MOST_HULL ? ChatFormatting.YELLOW : ChatFormatting.GREEN, List.of(Gear.line("It repairs itself slowly", ChatFormatting.GRAY),
                Gear.line("Click to patch it with iron ingots", ChatFormatting.YELLOW)), right -> this.did(s.patch(this.player)));
            this.put(HULL + 2, Items.CLOCK, s.cool > 0 ? "The weapon cools down: " + Galaxy.minutes(s.cool) : "The weapon is cool", s.cool > 0 ? ChatFormatting.YELLOW : ChatFormatting.GREEN, lines("Every repair you do yourself|makes it 2 minutes shorter", ChatFormatting.GRAY), null);
            if (s.meltdown > 0) {
                this.put(STOP, Items.REDSTONE_BLOCK, "MELTDOWN: stop it!", ChatFormatting.RED, lines("Costs all the power there is|Click to shut the reactor down", ChatFormatting.YELLOW), right -> this.did(s.shutDown(this.player)));
            } else {
                this.put(STOP, Items.SEA_LANTERN, "Reactor: " + percent(s.core, Cracker.MOST_CORE), ChatFormatting.GREEN, lines("Keep strangers away from it", ChatFormatting.GRAY), null);
            }
            for (Cracker.Fault f : Cracker.Fault.values()) {
                boolean broken = s.faults.containsKey(f);
                List<Component> lore = new ArrayList<>();
                lore.add(Gear.line(broken ? "Broken: " + f.about : "Works", broken ? ChatFormatting.RED : ChatFormatting.GREEN));
                if (broken) {
                    this.costs(lore, List.of(f.cost));
                    lore.add(Gear.line("Click to repair it now. Later it does that by itself", ChatFormatting.YELLOW));
                }
                this.put(FAULTS + f.ordinal() + (f.ordinal() > 1 ? 1 : 0), broken ? Items.REDSTONE_TORCH : Items.LEVER, f.title, broken ? ChatFormatting.RED : ChatFormatting.GREEN, lore, !broken ? null : right -> this.did(s.fix(this.player, f)));
            }
        }

        @Override
        int every() {
            return 5;
        }
    }

    // ------------------------------------------------------------------ the scanner

    /** Everything that flies around out there: wrecks and Planet Crackers. A click shows the way. */
    static final class Scanner extends Panel {
        static final int BUILD = 49;

        private Scanner(int id, Inventory inv, ServerPlayer p, Galaxy g) {
            super(id, inv, p, g);
        }

        static void open(ServerPlayer p, Galaxy g) {
            open(p, "Space scanner", (id, inv) -> new Scanner(id, inv, p, g));
        }

        @Override
        String closed() {
            return Galaxy.around(this.player.level()) == this.galaxy ? null : "You left the galaxy";
        }

        @Override
        int every() {
            return 20;
        }

        @Override
        void draw() {
            Civ c = this.galaxy.civ(this.player);
            boolean out = SolarSystem.of(this.player.level()) != null && Vessel.slotAt(this.player.position()) < 0;
            Planet here = this.galaxy.on(this.player);
            net.minecraft.world.phys.Vec3 from = out ? this.player.position() : here != null ? this.galaxy.space.at(here) : this.galaxy.vessels.get(c.aboard) != null ? this.galaxy.vessels.get(c.aboard).pos : this.galaxy.space.station();
            List<Vessel> all = this.galaxy.vessels.all().stream().sorted(Comparator.<Vessel>comparingInt(v -> v instanceof Cracker ? 0 : 1).thenComparingInt(v -> v.id)).limit(45).toList();
            for (int i = 0; i < all.size(); i++) {
                Vessel v = all.get(i);
                boolean on = c.seek == v.id;
                List<Component> lore = new ArrayList<>();
                if (v instanceof Wreck w) {
                    lore.add(Gear.line("Fly into it: salvage, and a " + Gear.byId(w.kind.part).title, ChatFormatting.GRAY));
                    lore.add(Gear.line(w.droids > 0 ? w.droids + " droids still guard it" : "No droids left", w.droids > 0 ? ChatFormatting.RED : ChatFormatting.GREEN));
                } else if (v instanceof Cracker x) {
                    lore.add(Gear.line(!x.finished() ? "Still being built" : x.friend(c.id) ? "A friend's ship" : "Its turrets shoot at strangers", x.friend(c.id) ? ChatFormatting.GREEN : ChatFormatting.RED));
                }
                lore.add(Gear.line(Math.round(v.pos.distanceTo(from)) + " blocks away", ChatFormatting.GRAY));
                lore.add(Gear.line(on ? "Your ship points to it. Click to stop that" : "Click: your ship shows the way out in space", ChatFormatting.YELLOW));
                if (v instanceof Cracker x && x.crewed(c.id)) {
                    lore.add(Gear.line("Right-click: its page", ChatFormatting.YELLOW));
                }
                Item icon = v instanceof Cracker ? Items.END_CRYSTAL : v instanceof Wreck w && w.kind == WreckRooms.Kind.STATION ? Items.SPYGLASS : v instanceof Wreck w && w.kind == WreckRooms.Kind.SHUTTLE ? Items.ELYTRA : Items.BARREL;
                this.put(i, new ItemStack(icon), v.title(), v instanceof Cracker ? ChatFormatting.RED : ChatFormatting.GOLD, lore, on, right -> {
                    if (right && v instanceof Cracker x && x.crewed(c.id)) {
                        main(this.player, x);
                        return;
                    }
                    c.seek = c.seek == v.id ? -1 : v.id;
                    this.galaxy.changed();
                    this.sound(1.4F);
                });
            }
            if (all.isEmpty()) {
                this.put(22, Items.PAPER, "Nothing out there right now", ChatFormatting.GRAY, lines("New wrecks turn up every few minutes", ChatFormatting.GRAY), null);
            }
            Cracker mine = this.galaxy.vessels.of(c.id);
            this.put(BUILD, Gear.CRACKER.stack(), mine == null ? "Your own Planet Cracker" : mine.title(), ChatFormatting.GOLD, mine != null ? lines("Click to see how it is", ChatFormatting.YELLOW)
                : lines("1. Build its frame in the workshop (" + Gear.CRACKER.age.title + ")|2. Fly out into space with it and use it there|3. Bring it what each stage needs: salvage, nuclear parts,|and the rare parts from the strongboxes of wrecks", ChatFormatting.GRAY), false, mine == null ? null : right -> main(this.player, mine));
        }
    }
}
