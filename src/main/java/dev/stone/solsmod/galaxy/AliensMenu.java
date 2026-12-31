package dev.stone.solsmod.galaxy;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/** /galaxy aliens, and what an elder shows: what each people thinks of you, how to make peace, and where their villages are. */
final class AliensMenu extends PageMenu {
    /** One row for each people: what they think of you first, then peace, then their planets. */
    static final int FIRST = 9;
    static final int PEACE = 1;
    static final int PLANETS = 2;
    /** The village whose elder they talk to. */
    static final int JOIN = 49;
    private static final int HELP = 4;

    private final Planet talking;

    static void open(ServerPlayer p, Galaxy g, Planet talking) {
        p.openMenu(new SimpleMenuProvider((id, inv, pl) -> {
            AliensMenu m = new AliensMenu(id, inv, p, g, talking);
            m.redraw();
            return m;
        }, Component.literal(talking == null ? "Aliens" : "The " + talking.aliens.title + " of " + talking.name)));
    }

    private AliensMenu(int id, Inventory inv, ServerPlayer p, Galaxy g, Planet talking) {
        super(id, inv, p, g);
        this.talking = talking;
    }

    static ItemStack hat(People people) {
        return new ItemStack(BuiltInRegistries.ITEM.getValue(Identifier.withDefaultNamespace(people.hat)));
    }

    @Override
    void draw() {
        Civ c = this.galaxy.civ(this.player);
        this.put(HELP, new ItemStack(Items.WRITABLE_BOOK), "How it works", ChatFormatting.GOLD, List.of(
            gray("Aliens live on planets of their own. Fly there and"), gray("right-click the traders on their square."), Component.empty(),
            Gear.line("Friends: trade, or sneak and right-click them", ChatFormatting.GREEN), Gear.line("with gold, emeralds, diamonds or what they love.", ChatFormatting.GREEN),
            Gear.line("Enemies: break, steal or kill there.", ChatFormatting.RED), Component.empty(),
            gray("An Invasion Beacon takes their planet, like anyone's."), gray("Beat their guards first.")), null);
        int row = 0;
        for (People people : People.values()) {
            this.row(c, people, FIRST + 9 * row++);
        }
        if (this.talking != null && this.talking.alien()) {
            this.join(c);
        }
    }

    private void row(Civ c, People people, int at) {
        Standing s = this.galaxy.aliens.standing(c, people);
        Standing.Mood mood = s.mood();
        List<Component> lore = new ArrayList<>();
        lore.add(gray(people.kind.substring(0, 1).toUpperCase(java.util.Locale.ROOT) + people.kind.substring(1)));
        lore.add(Gear.line(mood.title + " (" + s.points + ")", mood.color));
        lore.addAll(wrapped(mood.about, ChatFormatting.GRAY));
        lore.add(gray("They love " + Aliens.loved(people).getName(new ItemStack(Aliens.loved(people))).getString().toLowerCase(java.util.Locale.ROOT)));
        if (mood != Standing.Mood.ALLY && mood.price > 0) {
            Standing.Mood next = Standing.Mood.values()[mood.ordinal() + 1];
            lore.add(Gear.line(next.title + " from " + (mood.most + 1), ChatFormatting.DARK_GRAY));
        }
        this.put(at, hat(people), "The " + people.title, people.color, lore, null);
        List<Cost> cost = this.galaxy.aliens.tribute(c, people);
        if (!cost.isEmpty()) {
            List<Component> pay = new ArrayList<>(List.of(gray("They forget what you did"), gray("and trade with you again.")));
            this.costs(pay, cost);
            pay.add(Cost.canPay(this.player, cost) ? yellow("Click to pay") : Gear.line("You still need the red ones", ChatFormatting.RED));
            this.put(at + PEACE, new ItemStack(EmpireMenu.item("white_banner")), "Make peace", ChatFormatting.WHITE, pay, () -> this.galaxy.aliens.makePeace(this.player, people));
        }
        List<Planet> planets = this.galaxy.planets().stream().filter(p -> p.aliens == people && !p.destroyed && !p.town.gone)
            .sorted(Comparator.comparingDouble(p -> p.center().distanceToSqr(this.player.position()))).limit(7).toList();
        for (int i = 0; i < planets.size(); i++) {
            Planet p = planets.get(i);
            boolean course = c.course == p.id;
            Civ lord = this.galaxy.civ(p.owner != null ? p.owner : p.town.lord);
            List<Component> about = new ArrayList<>();
            about.add(p.owner != null ? Gear.line(p.owner.equals(c.id) ? "You rule here" : lord.name() + " rules here", ChatFormatting.GOLD)
                : lord != null ? Gear.line(lord == c ? "Your vassals" : "Vassals of " + lord.name(), ChatFormatting.GOLD) : gray("They live here on their own"));
            about.add(gray(Math.round(p.center().distanceTo(this.player.position())) + " blocks away"));
            about.add(yellow(course ? "Your course: click to clear it" : "Click: your ship shows the way"));
            this.put(at + PLANETS + i, new ItemStack(PlanetType.block(people.trim).getBlock().asItem()), p.name + (course ? " (your course)" : ""), p.owner == null ? people.color : ChatFormatting.GRAY, about, () -> {
                c.course = c.course == p.id ? -1 : p.id;
                this.galaxy.changed();
            });
        }
        if (planets.isEmpty()) {
            this.put(at + PLANETS, new ItemStack(Items.STRUCTURE_VOID), "None of their planets are left", ChatFormatting.DARK_GRAY, List.of(), null);
        }
    }

    /** The peaceful way into an empire. */
    private void join(Civ c) {
        Planet p = this.talking;
        if (c.id.equals(p.town.lord)) {
            this.put(JOIN, new ItemStack(Items.GOLDEN_HELMET), "Your vassals", ChatFormatting.GOLD, List.of(gray("They serve your empire. /galaxy empire"), gray("shows their tribute.")), null);
            return;
        }
        String no = this.galaxy.empires.cantJoin(c, p);
        List<Component> lore = new ArrayList<>(wrapped("They keep their planet, pay you a small tribute and your soldiers guard them.", ChatFormatting.GRAY));
        lore.addAll(no == null ? List.of(yellow("Click to ask them")) : wrapped(no, ChatFormatting.RED));
        this.put(JOIN, new ItemStack(Items.GOLDEN_HELMET), "Join my empire", ChatFormatting.GOLD, lore, () -> this.galaxy.empires.join(this.player, c, p));
    }
}
