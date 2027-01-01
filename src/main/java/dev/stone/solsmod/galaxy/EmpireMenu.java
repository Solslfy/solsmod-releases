package dev.stone.solsmod.galaxy;

import dev.stone.solsmod.pearl.TextInputMenu;
import dev.stone.solsmod.sub.Vanish;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** /galaxy empire: founding one, its soldiers, its vassals and what they bring. */
final class EmpireMenu extends PageMenu {
    static final int FOUND = 22;
    static final int NAME = 4;
    static final int COLOR = 5;
    static final int RECRUIT = 10;
    static final int ORDER = 11;
    static final int TREASURY = 13;
    static final int CITADEL = 15;
    static final int ASK = 16;
    /** The colours to choose from, and the vassals and conquered villages, in the rows from here. */
    static final int LIST = 27;

    /** Choosing a colour: for a new empire with this name, or for the one they have when it's empty. */
    private String naming;

    static void open(ServerPlayer p, Galaxy g) {
        open(p, g, null);
    }

    private static void open(ServerPlayer p, Galaxy g, String naming) {
        p.openMenu(new SimpleMenuProvider((id, inv, pl) -> {
            EmpireMenu m = new EmpireMenu(id, inv, p, g);
            m.naming = naming;
            m.redraw();
            return m;
        }, Component.literal(naming != null ? "Choose your empire's color" : "Empire")));
    }

    private EmpireMenu(int id, Inventory inv, ServerPlayer p, Galaxy g) {
        super(id, inv, p, g);
    }

    @Override
    void draw() {
        Civ c = this.galaxy.civ(this.player);
        if (this.naming != null) {
            this.colors(c);
        } else if (c.empire != null) {
            this.empire(c);
        } else if (c.lord != null) {
            this.vassal(c);
        } else {
            this.none(c);
        }
    }

    // ------------------------------------------------------------------ before there is one

    private void none(Civ c) {
        boolean can = c.age.ordinal() >= Age.EMPIRE.ordinal() || this.player.isCreative();
        List<Component> lore = new ArrayList<>(List.of(gray("Give it a name and a color, and lead soldiers of"), gray("your own. Other players and aliens can join it as"), gray("vassals, and pay you a small tribute.")));
        lore.add(can ? yellow("Click to choose its name") : Gear.line("Unlocks in the " + Age.EMPIRE.title, ChatFormatting.RED));
        this.put(FOUND, new ItemStack(can ? Items.NETHER_STAR : Items.STRUCTURE_VOID), "Found an empire", can ? ChatFormatting.GOLD : ChatFormatting.DARK_GRAY, lore, can ? () -> this.name(c) : null);
    }

    private void name(Civ c) {
        Galaxy g = this.galaxy;
        ServerPlayer p = this.player;
        Planet home = g.home(c);
        String first = c.empire != null ? c.empire.name : home == null ? "Empire" : home.name.replaceAll("-\\d+$", "") + " Empire";
        TextInputMenu.open(p, "Your empire's name", first, "Type a name", name -> {
            if (Galaxy.around(p.level()) != g) {
                return;
            }
            String clean = name.trim().replaceAll("\\s+", " ");
            String no = g.empires.badName(c, clean);
            if (no != null) {
                Galaxy.say(p, no, ChatFormatting.RED);
                open(p, g);
            } else if (c.empire != null) {
                c.empire.name = clean;
                g.changed();
                g.empires.soldiers(c.id).forEach(Fighter::leave); // they come back with the new name
                open(p, g);
            } else {
                open(p, g, clean);
            }
        }, () -> open(p, g));
    }

    private void colors(Civ c) {
        int i = 0;
        for (DyeColor color : DyeColor.values()) {
            String title = color.getName().replace('_', ' ');
            this.put(LIST - 9 + i / 8 * 9 + i % 8, new ItemStack(item(color.getName() + "_banner")), Component.literal(title.substring(0, 1).toUpperCase(java.util.Locale.ROOT) + title.substring(1)).withStyle(s -> s.withItalic(false).withColor(color.getTextColor())),
                List.of(gray("Your soldiers wear it"), yellow("Click to choose it")), () -> {
                    if (c.empire == null) {
                        this.galaxy.empires.found(this.player, c, this.naming, color);
                    } else {
                        c.empire.color = color;
                        this.galaxy.changed();
                        this.galaxy.empires.soldiers(c.id).forEach(Fighter::leave);
                    }
                    open(this.player, this.galaxy);
                });
            i++;
        }
    }

    // ------------------------------------------------------------------ someone else's vassal

    private void vassal(Civ c) {
        Civ lord = this.galaxy.civ(c.lord);
        String empire = lord == null || lord.empire == null ? "an empire" : lord.empire.name;
        List<Component> lore = new ArrayList<>(List.of(gray("You keep your planets and everything on them."), gray("You and " + (lord == null ? "your lord" : lord.name()) + " can't attack each other,"), gray("and their soldiers help to guard you."),
            gray("They get 6 iron and 1 gold for every 20 minutes"), gray("you play. Nothing is taken from you."), Component.empty()));
        lore.add(c.sworn > 0 ? Gear.line("You gave in: free to go after " + Galaxy.minutes(c.sworn) + " of playing", ChatFormatting.RED) : yellow("Click to break free"));
        this.put(FOUND, new ItemStack(Items.GOLDEN_HELMET), "Vassal of " + empire, ChatFormatting.GOLD, lore, () -> this.galaxy.empires.leave(this.player, c));
    }

    // ------------------------------------------------------------------ their own

    private void empire(Civ c) {
        Empire e = c.empire;
        Empires all = this.galaxy.empires;
        List<Planet> subjects = all.subjects(c.id);
        List<Civ> vassals = all.vassals(c.id);
        this.put(NAME, new ItemStack(item(e.color.getName() + "_banner")), Empires.named(e).withStyle(s -> s.withItalic(false)), List.of(gray("Planets: " + this.galaxy.ownedBy(c.id).size()), gray("Vassals: " + all.vassalCount(c.id) + " of " + Empires.MOST_VASSALS),
            yellow("Click to change its name")), () -> this.name(c));
        this.put(COLOR, new ItemStack(item(e.color.getName() + "_dye")), "Color", ChatFormatting.WHITE, List.of(yellow("Click to change it")), () -> open(this.player, this.galaxy, e.name));

        int most = all.mostSoldiers(c.id);
        List<Component> lore = new ArrayList<>(List.of(gray("You have " + e.soldiers + " of at most " + most + "."), gray("They're paid for once, and gone when they die."), gray("More planets, vassals and a Citadel: more soldiers."), Component.empty()));
        this.costs(lore, Empires.SOLDIER);
        lore.add(e.soldiers >= most ? Gear.line("You can't lead more right now", ChatFormatting.RED) : Cost.canPay(this.player, Empires.SOLDIER) ? yellow("Click to recruit one") : Gear.line("You still need the red ones", ChatFormatting.RED));
        if (Fighter.peaceful(this.player.level())) {
            lore.add(Gear.line("On Peaceful difficulty they stay in their barracks", ChatFormatting.RED));
        }
        ItemStack soldier = new ItemStack(item(e.color.getName() + "_stained_glass"));
        soldier.setCount(Math.clamp(e.soldiers, 1, 64));
        this.put(RECRUIT, soldier, "Soldiers", ChatFormatting.GOLD, lore, () -> all.recruit(this.player, c));

        List<Component> orders = new ArrayList<>();
        for (Empire.Order o : Empire.Order.values()) {
            orders.add(Gear.line((o == e.order ? "\u25B6 " : "   ") + o.title, o == e.order ? ChatFormatting.GREEN : ChatFormatting.DARK_GRAY));
        }
        orders.addAll(wrapped(e.order.about, ChatFormatting.GRAY));
        orders.add(yellow("Click for the next order"));
        this.put(ORDER, new ItemStack(Items.GOAT_HORN), "Orders", ChatFormatting.GOLD, orders, () -> all.order(this.player, c, e.order.next()));

        List<Component> gold = new ArrayList<>();
        if (e.treasury.isEmpty()) {
            gold.add(gray("Nothing to collect right now."));
        }
        e.treasury.forEach((item, n) -> gold.add(Component.literal(n + " ").append(new ItemStack(item(item)).getHoverName()).withStyle(s -> s.withItalic(false).withColor(ChatFormatting.GREEN))));
        gold.add(Component.empty());
        Map<String, Integer> next = all.tribute(c.id);
        if (next.isEmpty() && vassals.isEmpty()) {
            gold.addAll(wrapped("Alien villages you rule and vassals bring tribute every 20 minutes.", ChatFormatting.GRAY));
        } else {
            if (!next.isEmpty()) {
                gold.add(gray("The aliens you rule bring " + next.get("emerald") + " emeralds and"));
                gold.add(gray(next.get("iron_ingot") + " iron in " + Galaxy.minutes(Empires.TRIBUTE_EVERY - e.since) + " of your playing."));
            }
            if (!vassals.isEmpty()) {
                gold.add(gray("Every player who's your vassal: 6 iron and 1 gold"));
                gold.add(gray("for each 20 minutes they play."));
            }
        }
        if (!e.treasury.isEmpty()) {
            gold.add(yellow("Click to collect it"));
        }
        this.put(TREASURY, new ItemStack(e.treasury.isEmpty() ? Items.CHEST : Items.GOLD_INGOT), "Tribute", ChatFormatting.GOLD, gold, () -> all.collect(this.player, c));

        boolean citadel = all.citadel(c.id);
        this.put(CITADEL, Gear.CITADEL.stack(), "Citadel", citadel ? ChatFormatting.GREEN : ChatFormatting.GRAY, List.of(Gear.line(citadel ? "It stands: your aliens stay calm" : "You have none", citadel ? ChatFormatting.GREEN : ChatFormatting.RED),
            gray("Keeps order on every planet you rule, brings more"), gray("tribute and room for 6 more soldiers."), gray("Build one in the workshop (" + Age.EMPIRE.title + ")"), gray("and place it on a planet of yours.")), null);
        this.put(ASK, new ItemStack(Items.PLAYER_HEAD), "Ask for a vassal", ChatFormatting.GOLD, this.askable(c).isEmpty() ? List.of(gray("Nobody here right now who could become one.")) : List.of(gray("They have to accept it, and can leave again."), yellow("Click to choose who: " + this.askable(c).size() + " here")),
            () -> this.asking = !this.asking);

        int slot = LIST;
        if (this.asking) {
            for (ServerPlayer x : this.askable(c)) {
                if (slot < PageMenu.BACK) {
                    Civ other = this.galaxy.civ(x);
                    this.put(slot++, new ItemStack(Items.PLAYER_HEAD), other.name(), ChatFormatting.WHITE, List.of(yellow("Click to ask them")), () -> {
                        this.asking = false;
                        all.ask(this.player, c, other);
                    });
                }
            }
            return;
        }
        for (Civ v : vassals) {
            if (slot < PageMenu.BACK) {
                this.put(slot++, new ItemStack(Items.PLAYER_HEAD), v.name(), ChatFormatting.GREEN, List.of(gray("Your vassal"), gray("Planets: " + this.galaxy.ownedBy(v.id).size()), yellow("Click to let them go")), () -> all.release(this.player, c, v));
            }
        }
        for (Planet p : subjects) {
            if (slot < PageMenu.BACK) {
                this.subject(c, p, slot++);
            }
        }
    }

    private boolean asking;
    /** The planet they clicked to plunder: a second click does it. */
    private Planet sure;

    private List<ServerPlayer> askable(Civ c) {
        return this.galaxy.players().stream().filter(x -> x != this.player && !Vanish.is(x) && this.galaxy.civ(x.getUUID()) != null).filter(x -> {
            Civ o = this.galaxy.civ(x.getUUID());
            return o.lord == null && o.empire == null && !o.startOver;
        }).toList();
    }

    private void subject(Civ c, Planet p, int slot) {
        boolean mine = p.owner != null;
        Town town = p.town;
        List<Component> lore = new ArrayList<>();
        lore.add(gray(mine ? "Conquered: they live under you" : "Your vassals"));
        lore.add(town.uprising > 0 ? Gear.line("UPRISING: beat " + town.rebels + " rebels there in " + Galaxy.minutes(town.uprising), ChatFormatting.RED)
            : town.unrest * 2 >= Town.UPRISING ? Gear.line("Restless: they rise up in about " + Math.max(1, (Town.UPRISING - town.unrest) / 60) + " minutes", ChatFormatting.RED)
            : Gear.line("Calm", ChatFormatting.GREEN));
        lore.addAll(wrapped("A Citadel, or 4 soldiers with the order to guard, keeps them calm.", ChatFormatting.DARK_GRAY));
        if (mine) {
            lore.add(Component.empty());
            lore.add(Gear.line(this.sure == p ? "Click again: they flee for good" : "Click to plunder their village", ChatFormatting.RED));
        } else {
            lore.add(yellow("Click to let them go"));
        }
        this.put(slot, AliensMenu.hat(p.aliens), p.name + " (" + p.aliens.title + ")", p.aliens.color, lore, () -> {
            if (!mine) {
                this.galaxy.empires.release(this.player, c, p);
            } else if (this.sure == p) {
                this.sure = null;
                this.galaxy.aliens.plunder(this.player, p);
            } else {
                this.sure = p;
            }
        });
    }

    static net.minecraft.world.item.Item item(String id) {
        return BuiltInRegistries.ITEM.getValue(Identifier.withDefaultNamespace(id));
    }
}
