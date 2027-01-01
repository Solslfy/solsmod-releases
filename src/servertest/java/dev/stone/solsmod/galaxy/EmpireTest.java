package dev.stone.solsmod.galaxy;

import dev.stone.solsmod.servertest.ServerTests;
import dev.stone.solsmod.servertest.TestClient;
import dev.stone.solsmod.sub.SubServers;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.Items;

import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;

import static dev.stone.solsmod.servertest.ServerTests.check;
import static dev.stone.solsmod.servertest.ServerTests.sleep;

/** The Empire Age: founding one, soldiers, vassals, tribute, uprisings and the Citadel. */
public final class EmpireTest extends AlienWorld {
    public static void register(Map<String, ServerTests.Test> tests) {
        tests.put("empire: founding one", t -> new EmpireTest(t).founding());
        tests.put("empire: soldiers", t -> new EmpireTest(t).soldiers());
        tests.put("empire: soldiers go along to an invasion", t -> new EmpireTest(t).invading());
        tests.put("empire: players as vassals", t -> new EmpireTest(t).vassals());
        tests.put("empire: soldiers guard a vassal from raiders", t -> new EmpireTest(t).guarding());
        tests.put("empire: giving in to an invasion", t -> new EmpireTest(t).givingIn());
        tests.put("empire: aliens as vassals", t -> new EmpireTest(t).aliens());
        tests.put("empire: conquered aliens rise up", t -> new EmpireTest(t).uprising());
        tests.put("empire: a citadel", t -> new EmpireTest(t).citadel());
        tests.put("empire: who fights whom", t -> new EmpireTest(t).sides());
        tests.put("empire: offers, letting go and names", t -> new EmpireTest(t).offers());
        tests.put("empire: it falls when its founder starts over", t -> new EmpireTest(t).falls());
    }

    private EmpireTest(ServerTests t) {
        super(t);
    }

    /** An empire without going through the ages. */
    private Civ empire(TestClient c, String name) {
        return this.t.fromServer(() -> {
            Civ civ = this.civ(c);
            civ.age = Age.EMPIRE;
            check(this.g.empires.found(this.p(c), civ, name, DyeColor.LIGHT_BLUE), "no empire for " + c.name);
            return civ;
        });
    }

    private List<Fighter> soldiers(TestClient c) {
        return this.t.fromServer(() -> this.g.empires.soldiers(c.uuid()).stream().filter(f -> !f.mob.isRemoved()).toList());
    }

    private void click(TestClient c, int slot) {
        c.clickMenu(slot);
        sleep(300);
    }

    private void founding() {
        this.in(this.a, this.b);
        this.t.onServer(() -> this.civ(this.a).age = Age.INFINITY);
        this.open(this.a, "galaxy empire", EmpireMenu.class);
        this.click(this.a, EmpireMenu.FOUND);
        check(this.t.fromServer(() -> this.p(this.a).containerMenu) instanceof EmpireMenu, "an empire can be founded before its age");
        this.close(this.a);
        // through the workshop into the new age
        for (Cost x : Age.EMPIRE.cost) {
            this.t.onServer(() -> {
                for (int left = x.count(); left > 0; left -= 64) {
                    this.p(this.a).getInventory().add(x.stack().copyWithCount(Math.min(64, left)));
                }
            });
        }
        this.open(this.a, "galaxy", GalaxyMenu.class);
        this.click(this.a, GalaxyMenu.AGES + Age.EMPIRE.ordinal());
        check(this.civ(this.a).age == Age.EMPIRE, "AlienA is still in the " + this.civ(this.a).age.title);
        this.a.clickMenu(GalaxyMenu.EMPIRE);
        this.t.waitFor("the empire page", () -> this.p(this.a).containerMenu instanceof EmpireMenu && this.a.menu() == this.p(this.a).containerMenu.containerId);
        sleep(300);
        this.name("x");
        this.told(this.a, "Use 3 to 24 letters");
        this.name("Star  Dominion");
        this.t.waitFor("the colors", () -> this.a.menuName(18 + DyeColor.LIGHT_BLUE.ordinal() % 8).equals("Light blue"));
        this.click(this.a, 18 + DyeColor.LIGHT_BLUE.ordinal() % 8);
        this.t.waitFor("the empire", () -> this.civ(this.a).empire != null);
        check(this.civ(this.a).empire.name.equals("Star Dominion") && this.civ(this.a).empire.color == DyeColor.LIGHT_BLUE, "the empire is " + this.civ(this.a).empire.name + " in " + this.civ(this.a).empire.color);
        this.told(this.b, "AlienA founded an empire: Star Dominion");
        check(this.a.menuName(EmpireMenu.NAME).equals("Star Dominion"), "its page shows " + this.a.menuName(EmpireMenu.NAME));
        this.close(this.a);
        check(this.t.fromServer(() -> this.g.empires.badName(this.civ(this.b), "star dominion")) != null, "two empires can have one name");
        this.restart();
        check(this.civ(this.a).empire != null && this.civ(this.a).empire.name.equals("Star Dominion") && this.civ(this.a).empire.color == DyeColor.LIGHT_BLUE && this.civ(this.a).age == Age.EMPIRE, "the empire is gone after a restart");
        // an older Solsmod that reads this galaxy has no such age
        check(Age.EMPIRE.number() == Age.INFINITY.number(), "an older Solsmod reads the new age as " + Age.EMPIRE.number());
    }

    /** Clicks the name button and types this. */
    private void name(String name) {
        int menu = this.a.menu();
        this.a.clickMenu(EmpireMenu.FOUND);
        this.t.waitFor("the text box", () -> this.a.menu() != 0 && this.a.menu() != menu);
        int box = this.a.menu();
        this.a.type(name);
        sleep(300);
        this.a.clickMenu(2);
        this.t.waitFor("the next page", () -> this.a.menu() != 0 && this.a.menu() != box);
        sleep(300);
    }

    private void recruit(TestClient c, int times) {
        this.give(c, Items.IRON_INGOT, 64);
        this.give(c, Items.REDSTONE, 32);
        this.give(c, Items.GOLD_INGOT, 16);
        this.open(c, "galaxy empire", EmpireMenu.class);
        for (int i = 0; i < times; i++) {
            c.clickMenu(EmpireMenu.RECRUIT);
            sleep(150);
        }
        this.close(c);
    }

    private void soldiers() {
        this.in(this.a, this.b);
        Civ c = this.empire(this.a, "Iron Moon");
        this.recruit(this.a, 8);
        check(c.empire.soldiers == 6, "one planet gives " + c.empire.soldiers + " soldiers");
        check(this.count(this.a, Items.IRON_INGOT) == 64 - 36 && this.count(this.a, Items.REDSTONE) == 32 - 12 && this.count(this.a, Items.GOLD_INGOT) == 16 - 6, "six soldiers cost " + (64 - this.count(this.a, Items.IRON_INGOT)) + " iron");
        Planet home = this.t.fromServer(() -> this.home(this.a));
        this.t.waitFor("the soldiers on guard", () -> this.soldiers(this.a).size() == 6);
        check(this.soldiers(this.a).stream().allMatch(f -> f.planet == home), "they guard another planet");
        // they aren't their lord's enemy, and shoot whoever hits them
        this.hit(this.a, this.soldiers(this.a).getFirst().mob, 10);
        this.t.onServer(() -> SubServers.teleportTo(this.p(this.b), this.g.level(), this.p(this.a).position().add(2, 0.2, 0), 0, 0));
        this.ready(this.b);
        this.t.onServer(() -> {
            this.p(this.b).setHealth(20);
            this.p(this.a).setHealth(20);
        });
        sleep(500);
        check(this.t.fromServer(() -> this.p(this.a).getHealth()) == 20, "the soldiers shoot their lord");
        this.tough(this.a);
        this.b.attack(this.t.fromServer(() -> this.p(this.a).getId()));
        this.t.waitFor("the soldiers to defend AlienA", () -> this.p(this.b).getHealth() < 20 || this.p(this.b).isDeadOrDying());
        this.t.onServer(() -> this.g.toHome(this.p(this.b), this.civ(this.b)));
        // one falls for good
        this.hit(this.b, this.soldiers(this.a).getFirst().mob, 1000);
        sleep(2500);
        check(c.empire.soldiers == 5 && this.soldiers(this.a).size() == 5, "after one fell there are " + c.empire.soldiers + ", and " + this.soldiers(this.a).size() + " to see");
        // along to another planet
        this.open(this.a, "galaxy empire", EmpireMenu.class);
        this.click(this.a, EmpireMenu.ORDER);
        this.close(this.a);
        check(c.empire.order == Empire.Order.FOLLOW, "the order is " + c.empire.order);
        Planet there = this.planet(People.CINDARI);
        this.village(this.a, there);
        this.t.waitFor("the soldiers to come along", () -> this.soldiers(this.a).size() == 5 && this.soldiers(this.a).stream().allMatch(f -> f.planet == there && f.follows));
        sleep(3000);
        check(this.t.fromServer(() -> this.g.aliens.guards(there)) == 6 && this.points(this.a, People.CINDARI) == 0 && c.empire.soldiers == 5, "a visit became a war");
        // the same number after a restart, and nobody twice
        this.restart();
        this.t.waitFor("the soldiers after a restart", () -> this.soldiers(this.a).size() == 5);
        sleep(1500);
        check(this.soldiers(this.a).size() == 5 && this.civ(this.a).empire.soldiers == 5 && this.civ(this.a).empire.order == Empire.Order.FOLLOW, "a restart made " + this.soldiers(this.a).size() + " soldiers");
        this.t.onServer(() -> SubServers.toLobby(this.p(this.a)));
        this.t.waitFor("the soldiers to wait in their barracks", () -> this.soldiers(this.a).isEmpty());
        check(this.civ(this.a).empire.soldiers == 5, "soldiers are lost when their lord leaves");
    }

    private void invading() {
        this.in(this.a, this.b);
        Civ c = this.empire(this.a, "Iron Moon");
        this.t.onServer(() -> {
            c.empire.soldiers = 6;
            c.empire.order = Empire.Order.INVADE;
        });
        this.tough(this.a);
        Planet there = this.planet(People.SPORRI);
        Invasion i = this.invade(this.a, there);
        this.t.waitFor("the soldiers at the beacon", () -> this.soldiers(this.a).stream().filter(f -> f.planet == there).count() == 6);
        this.t.waitFor("them to fight the guards", () -> this.g.aliens.guards(there) < 6 || Fighter.on(there).stream().anyMatch(f -> f.kind == Fighter.Kind.GUARD && f.mob.getHealth() < f.mob.getMaxHealth()));
        this.t.onServer(() -> this.rig(RigType.BEACON).blowUp());
        this.t.waitFor("it to be over", () -> this.g.invasionOf(there) == null && this.soldiers(this.a).stream().noneMatch(f -> f.planet == there));
        check(i != null && c.empire.soldiers > 0, "the soldiers who came back are gone");
    }

    /** A lord's soldiers stand on their vassal's planet, and shoot whoever raids it. */
    private void guarding() {
        this.in(this.a, this.b);
        Civ lord = this.empire(this.a, "Iron Moon");
        Planet home = this.t.fromServer(() -> this.home(this.b));
        this.tough(this.b);
        this.t.onServer(() -> {
            this.civ(this.b).lord = lord.id;
            lord.empire.soldiers = 4;
            lord.empire.order = Empire.Order.GUARD;
            SubServers.toLobby(this.p(this.a)); // (they guard it without their lord too, and all four are here)
        });
        this.t.waitFor("the soldiers on the vassal's planet", () -> this.soldiers(this.a).stream().filter(f -> f.planet == home).count() == 4);
        // only a people who still has a village of its own raids anyone, and an earlier test may have wiped one out
        this.t.waitFor("an alien planet", () -> this.g.planets().stream().anyMatch(Planet::alien));
        People people = this.t.fromServer(() -> this.g.planets().stream().filter(Planet::alien).findFirst().orElseThrow().aliens);
        this.think(this.b, people, -100);
        this.t.onServer(() -> this.g.aliens.standing(this.civ(this.b), people).raid = 20);
        this.t.waitFor("raiders on the vassal's planet", () -> !this.fighters(home, Fighter.Kind.RAIDER).isEmpty());
        this.t.onServer(() -> {
            Fighter raider = this.fighters(home, Fighter.Kind.RAIDER).getFirst();
            for (Fighter f : this.soldiers(this.a)) {
                check(f.foe(raider.mob) && raider.foe(f.mob), "a lord's soldiers and who raids their vassal leave each other alone");
            }
        });
        // (AlienB does nothing: only the soldiers can hurt them)
        this.t.waitFor("the soldiers to shoot the raiders", () -> this.fighters(home, Fighter.Kind.RAIDER).stream().anyMatch(f -> f.mob.getHealth() < f.mob.getMaxHealth()) || this.g.aliens.raids.isEmpty());
        // whoever doesn't rule here has nothing to do with it
        this.t.onServer(() -> {
            this.civ(this.b).lord = null;
            for (Fighter raider : this.fighters(home, Fighter.Kind.RAIDER)) {
                check(this.soldiers(this.a).stream().noneMatch(f -> f.foe(raider.mob)), "soldiers fight for someone who isn't their vassal");
            }
        });
    }

    private void vassals() {
        this.in(this.a, this.b);
        Civ lord = this.empire(this.a, "Iron Moon");
        Civ c = this.t.fromServer(() -> this.civ(this.b));
        Planet mine = this.t.fromServer(() -> this.home(this.b));
        this.askThroughMenu();
        this.told(this.b, "asks you to become a vassal of Iron Moon");
        this.b.command("galaxy vassal refuse");
        this.told(this.a, "AlienB doesn't want to be your vassal");
        this.b.command("galaxy vassal accept");
        sleep(500);
        check(c.lord == null, "AlienB is a vassal without being asked");
        this.t.onServer(() -> this.g.empires.asks.clear());
        this.askThroughMenu();
        this.b.command("galaxy vassal accept");
        this.t.waitFor("AlienB to be a vassal", () -> lord.id.equals(c.lord));
        check(this.t.fromServer(() -> Invasion.refuse(this.g, this.p(this.a), mine)) != null && this.t.fromServer(() -> Invasion.refuse(this.g, this.p(this.b), this.home(this.a))) != null, "a lord and their vassal can attack each other");
        // tribute for the time they play, and nothing out of their pockets
        this.give(this.b, Items.IRON_INGOT, 10);
        this.t.onServer(() -> c.served = Empires.TRIBUTE_EVERY - 40);
        this.t.waitFor("tribute", () -> !lord.empire.treasury.isEmpty());
        check(lord.empire.treasury.equals(Map.of("iron_ingot", 6, "gold_ingot", 1)) && this.count(this.b, Items.IRON_INGOT) == 10, "the tribute is " + lord.empire.treasury);
        this.t.onServer(() -> {
            for (int i = 0; i < 30; i++) {
                lord.empire.bring("iron_ingot", 6);
            }
        });
        check(lord.empire.treasury.get("iron_ingot") == Empire.MOST, "the treasury has no end");
        this.restart();
        Civ again = this.t.fromServer(() -> this.civ(this.b));
        check(this.a.uuid().equals(again.lord) && this.civ(this.a).empire.treasury.get("iron_ingot") == Empire.MOST, "the vassal or the treasury is gone after a restart");
        this.open(this.a, "galaxy empire", EmpireMenu.class);
        this.click(this.a, EmpireMenu.TREASURY);
        this.click(this.a, EmpireMenu.TREASURY);
        this.close(this.a);
        check(this.count(this.a, Items.IRON_INGOT) == 64 && this.count(this.a, Items.GOLD_INGOT) == 1 && this.civ(this.a).empire.treasury.isEmpty(), "AlienA collected " + this.count(this.a, Items.IRON_INGOT) + " iron");
        // an empty purse while they don't play
        this.t.onServer(() -> {
            SubServers.toLobby(this.p(this.b));
            again.served = Empires.TRIBUTE_EVERY - 40;
        });
        sleep(3500);
        check(this.civ(this.a).empire.treasury.isEmpty(), "someone who's away pays tribute");
        this.t.onServer(() -> SubServers.join(this.p(this.b), NAME));
        this.t.waitFor("AlienB to be back", () -> this.g.online(this.b.uuid()) != null);
        sleep(500);
        this.b.command("galaxy vassal leave");
        this.t.waitFor("AlienB to be free", () -> again.lord == null);
        this.told(this.a, "AlienB broke free from Iron Moon");
        // a lord lets one go, and who's vanished can't be asked
        this.t.onServer(() -> this.g.empires.asks.clear());
        this.askThroughMenu();
        this.b.command("galaxy vassal accept");
        this.t.waitFor("AlienB to be a vassal again", () -> again.lord != null);
        this.open(this.a, "galaxy empire", EmpireMenu.class);
        this.click(this.a, EmpireMenu.LIST);
        this.close(this.a);
        check(again.lord == null, "a lord can't let a vassal go");
        this.t.command("op AlienB");
        this.b.command("vanish");
        this.t.waitFor("AlienB to vanish", () -> dev.stone.solsmod.sub.Vanish.is(this.p(this.b)));
        try {
            this.open(this.a, "galaxy empire", EmpireMenu.class);
            this.click(this.a, EmpireMenu.ASK);
            check(this.a.menuName(EmpireMenu.LIST).isEmpty(), "someone vanished is on the list");
            this.close(this.a);
        } finally {
            this.b.command("vanish");
            sleep(300);
            this.t.command("deop AlienB");
        }
    }

    private void askThroughMenu() {
        this.open(this.a, "galaxy empire", EmpireMenu.class);
        this.click(this.a, EmpireMenu.ASK);
        check(this.a.menuName(EmpireMenu.LIST).equals("AlienB"), "the list of who to ask begins with " + this.a.menuName(EmpireMenu.LIST));
        this.click(this.a, EmpireMenu.LIST);
        this.close(this.a);
    }

    private void givingIn() {
        this.in(this.a, this.b);
        Civ lord = this.empire(this.a, "Iron Moon");
        Civ c = this.t.fromServer(() -> this.civ(this.b));
        Planet mine = this.t.fromServer(() -> this.home(this.b));
        this.tough(this.a);
        this.tough(this.b);
        this.invade(this.a, mine);
        this.told(this.b, "Give in: you keep your planet and become a vassal of Iron Moon");
        this.b.command("galaxy vassal submit");
        this.t.waitFor("the invasion to be over", () -> this.g.invasionOf(mine) == null);
        check(lord.id.equals(c.lord) && c.id.equals(mine.owner) && this.rig(RigType.BEACON) == null, "AlienB gave in, and still " + (c.lord == null ? "isn't a vassal" : "lost the planet"));
        this.b.command("galaxy vassal leave");
        this.told(this.b, "you can break free after 30 minutes");
        check(c.lord != null, "AlienB broke their word");
        this.t.onServer(() -> c.sworn = 40);
        this.t.waitFor("the time to be over", () -> c.sworn == 0);
        this.b.command("galaxy vassal leave");
        this.t.waitFor("AlienB to be free", () -> c.lord == null);
    }

    private void aliens() {
        this.in(this.a, this.b);
        Civ c = this.empire(this.a, "Iron Moon");
        People people = People.SPORRI;
        Planet p = this.planet(people);
        this.tough(this.a);
        Invasion i = this.invade(this.a, p);
        this.a.command("galaxy vassal spare");
        this.told(this.a, "They don't give in yet");
        this.fighters(p, Fighter.Kind.GUARD);
        this.t.waitFor("the guards", () -> this.fighters(p, Fighter.Kind.GUARD).size() + 6 - this.g.aliens.guards(p) >= 6);
        this.fighters(p, Fighter.Kind.GUARD).forEach(f -> this.hit(this.a, f.mob, 1000));
        this.t.onServer(() -> i.progress = Invasion.TAKE / 2);
        this.told(this.a, "offer to serve you");
        this.a.command("galaxy vassal spare");
        this.t.waitFor("them to be vassals", () -> c.id.equals(p.town.lord) && this.g.invasionOf(p) == null);
        check(p.alien() && this.points(this.a, people) == 0 && this.t.fromServer(() -> Invasion.refuse(this.g, this.p(this.a), p)) != null, "they lost their planet, or are still at war");
        this.t.onServer(() -> c.empire.since = Empires.TRIBUTE_EVERY - 40);
        this.t.waitFor("their tribute", () -> !c.empire.treasury.isEmpty());
        check(c.empire.treasury.equals(Map.of("emerald", 2, "iron_ingot", 4)), "they bring " + c.empire.treasury);
        this.restart();
        Planet same = this.t.fromServer(() -> this.g.planet(p.id));
        check(this.a.uuid().equals(same.town.lord), "the alien vassals are gone after a restart");
        // someone else attacks them: their lord hears about it
        this.tough(this.b);
        this.invade(this.b, same);
        this.told(this.a, "Your vassals on " + same.name + " are under attack");
        this.t.onServer(() -> this.rig(RigType.BEACON).blowUp());
        // nobody keeps order: they break free, and it was said before
        this.t.onServer(() -> same.town.unrest = Town.UPRISING / 2 - 2);
        this.told(this.a, "are restless");
        this.t.onServer(() -> same.town.unrest = Town.UPRISING - 2);
        this.t.waitFor("them to break free", () -> same.town.lord == null);
        this.t.onServer(() -> same.town.alone = 0);
        check(same.alien() && this.points(this.a, people) < 0, "they're free and as friendly as before");
        // allies join on their own, when their elder is asked
        this.think(this.a, people, 60);
        this.village(this.a, same);
        Aliens.Folk elder = this.one(same, Village.Role.ELDER);
        this.t.onServer(() -> SubServers.teleportTo(this.p(this.a), this.g.level(), elder.mob().position().add(1.2, 0, 1.2), 0, 0));
        sleep(400);
        this.a.useOn(elder.mob().getId(), false);
        this.t.waitFor("the elder's page", () -> this.p(this.a).containerMenu instanceof AliensMenu m && this.a.menu() == m.containerId);
        sleep(300);
        this.click(this.a, AliensMenu.JOIN);
        this.close(this.a);
        check(this.a.uuid().equals(same.town.lord), "allies don't join");
        this.open(this.a, "galaxy empire", EmpireMenu.class);
        this.click(this.a, EmpireMenu.LIST);
        this.close(this.a);
        check(same.town.lord == null, "they can't be let go");
    }

    private void uprising() {
        this.in(this.a);
        Civ c = this.empire(this.a, "Iron Moon");
        Planet p = this.planet(People.CINDARI);
        this.t.onServer(() -> {
            this.g.conquered(p, this.a.uuid(), "AlienA");
            p.town.unrest = Town.UPRISING - 2;
        });
        this.tough(this.a);
        this.visit(this.a, p, 3, 0);
        this.t.waitFor("the uprising", () -> p.town.uprising > 0 && this.fighters(p, Fighter.Kind.RAIDER).size() == Town.REBELS);
        this.told(this.a, "Uprising on " + p.name);
        Fighter one = this.fighters(p, Fighter.Kind.RAIDER).getFirst();
        this.hit(this.a, one.mob, 1000);
        // whoever is beaten stays beaten, also after a restart
        this.restart();
        Planet same = this.t.fromServer(() -> this.g.planet(p.id));
        this.t.waitFor("the other rebels", () -> this.fighters(same, Fighter.Kind.RAIDER).size() == Town.REBELS - 1);
        sleep(1500);
        check(this.fighters(same, Fighter.Kind.RAIDER).size() == Town.REBELS - 1, "there's no end to the rebels");
        this.fighters(same, Fighter.Kind.RAIDER).forEach(f -> this.hit(this.a, f.mob, 1000));
        this.t.waitFor("the uprising to be over", () -> same.town.uprising == 0 && same.town.unrest < 5);
        check(this.a.uuid().equals(same.owner), "AlienA won and lost the planet");
        // four soldiers who guard keep them calm
        this.t.onServer(() -> {
            this.civ(this.a).empire.soldiers = 4;
            same.town.unrest = 100;
        });
        sleep(3000);
        check(same.town.unrest == 100, "with soldiers on guard the unrest is " + same.town.unrest);
        this.t.onServer(() -> {
            this.civ(this.a).empire.soldiers = 0;
            this.g.aliens.changedHands(same); // nobody left to fight for it
            same.town.uprising = 60;
            same.town.rebels = 2;
        });
        this.t.waitFor("the planet to be theirs again", () -> same.owner == null && same.alien());
        // plundered, it's empty for good: two clicks, and paid once
        this.t.onServer(() -> this.g.conquered(same, this.a.uuid(), "AlienA"));
        this.t.onServer(() -> this.p(this.a).getInventory().clearContent());
        this.open(this.a, "galaxy empire", EmpireMenu.class);
        this.click(this.a, EmpireMenu.LIST);
        check(!same.town.gone, "one click plunders a village");
        this.click(this.a, EmpireMenu.LIST);
        this.click(this.a, EmpireMenu.LIST);
        this.close(this.a);
        check(same.town.gone && this.count(this.a, Items.EMERALD) == 48 && this.count(this.a, Items.DIAMOND) == 14, "plundering brought " + this.count(this.a, Items.EMERALD) + " emeralds");
        this.t.waitFor("everyone to flee", () -> this.folk(same).isEmpty());
        check(this.t.fromServer(() -> this.g.empires.subjects(this.a.uuid()).isEmpty()), "nobody lives there, and they still pay");
        this.t.onServer(() -> { // as it was, for the next test
            same.town.gone = false;
            same.owner = null;
            this.g.aliens.changedHands(same);
        });
        check(c != null, "no empire");
    }

    private void citadel() {
        this.in(this.a);
        this.empire(this.a, "Iron Moon");
        Planet home = this.t.fromServer(() -> this.home(this.a));
        BlockPos at = this.floor(this.a);
        this.hold(this.a, Gear.CITADEL.stack());
        this.a.useOn(at.offset(3, -1, 3), false);
        this.t.waitFor("the Citadel", () -> this.rig(RigType.CITADEL) != null);
        Rig rig = this.t.fromServer(() -> this.rig(RigType.CITADEL));
        check(rig.fuel < 20 && home.citadel == null && this.count(this.a, s -> Gear.of(s) == Gear.CITADEL) == 0, "it's there at once");
        sleep(3000);
        int early = this.a.displaysAround(at.offset(3, 0, 3)).size();
        check(this.t.fromServer(() -> rig.fuel) > 2 && this.t.fromServer(() -> !this.g.empires.citadel(this.a.uuid())), "it doesn't go up, or counts already");
        this.t.onServer(() -> rig.fuel = 97);
        this.t.waitFor("it to be finished", () -> home.citadel != null);
        sleep(500);
        int parts = this.a.displaysAround(at.offset(3, 0, 3)).size();
        check(parts > early && parts >= Models.citadel().size(), "AlienA sees " + early + " and then " + parts + " of its " + Models.citadel().size() + " parts");
        check(this.t.fromServer(() -> this.g.empires.citadel(this.a.uuid()) && this.g.empires.mostSoldiers(this.a.uuid()) == 12), "it brings no room for soldiers");
        // one is enough
        this.hold(this.a, Gear.CITADEL.stack());
        this.a.useOn(at.offset(-3, -1, -3), false);
        sleep(500);
        check(this.t.fromServer(() -> Rig.all().stream().filter(r -> r.type == RigType.CITADEL).count()) == 1 && this.count(this.a, s -> Gear.of(s) == Gear.CITADEL) == 1, "a planet can have two of them");
        this.t.onServer(() -> this.p(this.a).getInventory().clearContent());
        this.restart();
        Planet same = this.t.fromServer(() -> this.home(this.a));
        sleep(6000);
        check(same.citadel != null, "it's forgotten after a restart");
        // aliens calm down with it
        Planet p = this.planet(People.CINDARI);
        this.t.onServer(() -> {
            this.g.conquered(p, this.a.uuid(), "AlienA");
            p.town.unrest = 100;
        });
        this.t.waitFor("the aliens to calm down", () -> p.town.unrest < 95);
        this.t.onServer(() -> {
            p.owner = null;
            this.g.aliens.changedHands(p);
        });
        // packed up it doesn't count, and it starts again when it's placed
        this.a.useOn(this.boxOf(rig), true);
        this.t.waitFor("it to be packed up", () -> same.citadel == null && this.count(this.a, s -> Gear.of(s) == Gear.CITADEL) == 1);
        sleep(300); // two clicks in the same moment count as one
        this.a.useOn(at.offset(3, -1, 3), false);
        this.t.waitFor("it to be placed again", () -> this.rig(RigType.CITADEL) != null);
        check(this.t.fromServer(() -> this.rig(RigType.CITADEL).fuel) < 20, "the second time it's there at once");
        // shot down it's gone
        this.t.onServer(() -> this.rig(RigType.CITADEL).fuel = 99);
        this.t.waitFor("it to be finished again", () -> same.citadel != null);
        this.t.onServer(() -> this.rig(RigType.CITADEL).hurt(10000, null));
        check(this.t.fromServer(() -> same.citadel == null && this.rig(RigType.CITADEL) == null), "it still keeps order");
    }

    private <T extends net.minecraft.world.entity.Mob> T spawn(net.minecraft.world.entity.EntityType<T> type, Vec3 at) {
        T m = type.create(this.g.level(), net.minecraft.world.entity.EntitySpawnReason.COMMAND);
        m.snapTo(at.x, at.y, at.z);
        m.setNoAi(true);
        m.setPersistenceRequired();
        this.g.level().addFreshEntity(m);
        return m;
    }

    /** What this does to this fighter's health. */
    private float hurts(Fighter f, java.util.function.Supplier<net.minecraft.world.damagesource.DamageSource> how) {
        return this.t.fromServer(() -> {
            f.mob.setHealth(f.mob.getMaxHealth());
            f.mob.invulnerableTime = 0;
            f.mob.hurtServer(this.g.level(), how.get(), 5);
            return f.mob.getMaxHealth() - f.mob.getHealth();
        });
    }

    private void sides() {
        this.in(this.a, this.b);
        Civ lord = this.empire(this.a, "Iron Moon");
        Civ c = this.t.fromServer(() -> this.civ(this.b));
        Planet home = this.t.fromServer(() -> this.home(this.a));
        BlockPos at = this.floor(this.a);
        Vec3 here = Vec3.atBottomCenterOf(at);
        this.t.onServer(() -> {
            lord.empire.soldiers = 4;
            lord.open = false;
            c.lord = lord.id;
            Rig.place(this.g.level(), RigType.TURRET, here.add(-4, 0, 4), 0, lord.id, null);
            SubServers.teleportTo(this.p(this.b), this.g.level(), here.add(3, 0, 3), 0, 0);
        });
        this.ready(this.b);
        this.t.waitFor("the soldiers", () -> this.soldiers(this.a).size() == 4);
        var sources = this.g.level().damageSources();
        // a vassal who comes to a closed planet isn't an enemy, and can't kill who guards it
        this.t.onServer(() -> this.p(this.b).setHealth(20));
        sleep(3000);
        check(this.t.fromServer(() -> this.p(this.b).getHealth()) == 20, "a vassal is shot on their lord's planet");
        check(this.hurts(this.soldiers(this.a).getFirst(), () -> sources.playerAttack(this.p(this.b))) == 0, "a vassal can kill their lord's soldiers");
        // the soldiers who look after a place let everyone sleep there, and a raider doesn't
        this.t.onServer(() -> {
            check(!((net.minecraft.world.entity.monster.Monster) this.soldiers(this.a).getFirst().mob).isPreventingPlayerRest(this.g.level(), this.p(this.a)), "nobody can sleep next to their own soldiers");
            Fighter raider = Fighter.alien(this.g, Fighter.Kind.RAIDER, home, People.IRIDI, lord.id, here.add(0, 0, -6), here);
            check(((net.minecraft.world.entity.monster.Monster) raider.mob).isPreventingPlayerRest(this.g.level(), this.p(this.a)), "a raider lets them sleep");
            raider.leave();
        });
        // only monsters they shoot at hurt them, and a pet is as good as who it belongs to
        this.t.onServer(() -> {
            c.lord = null;
            lord.open = true;
            this.g.level().getEntitiesOfClass(net.minecraft.world.entity.monster.Monster.class, new net.minecraft.world.phys.AABB(at).inflate(40), m -> Fighter.of(m) == null).forEach(net.minecraft.world.entity.Entity::discard);
        });
        sleep(500);
        check(!this.t.fromServer(() -> this.g.turretsShoot(home, this.p(this.b))), "a visitor is an enemy");
        var wolf = this.t.fromServer(() -> this.spawn(net.minecraft.world.entity.EntityTypes.WOLF, here.add(5, 0, 0)));
        var golem = this.t.fromServer(() -> this.spawn(net.minecraft.world.entity.EntityTypes.IRON_GOLEM, here.add(5, 0, 3)));
        Fighter one = this.soldiers(this.a).getFirst();
        check(this.hurts(one, () -> sources.mobAttack(wolf)) == 0 && this.hurts(one, () -> sources.mobAttack(golem)) == 0, "a wild wolf or a golem hurts soldiers who never shoot back");
        this.t.onServer(() -> wolf.tame(this.p(this.a)));
        check(this.hurts(one, () -> sources.mobAttack(wolf)) == 0, "AlienA's own dog hurts their soldiers");
        this.t.onServer(() -> wolf.tame(this.p(this.b)));
        check(this.hurts(one, () -> sources.mobAttack(wolf)) > 0 && this.t.fromServer(() -> this.g.turretsShoot(home, this.p(this.b))), "nobody minds what AlienB's dog does");
        this.t.waitFor("AlienB to be shot for it", () -> this.p(this.b).getHealth() < 20 || this.p(this.b).isDeadOrDying());
        // turrets know an intruder's soldiers while the two fight
        this.t.onServer(() -> {
            wolf.discard();
            golem.discard();
            c.empire = new Empire("Red Sun", DyeColor.RED);
            Fighter theirs = Fighter.soldier(this.g, home, c, here.add(0, 0, 6), here);
            Fighter.fought(this.p(this.a), this.p(this.b));
            check(theirs.attacks(lord.id), "a turret ignores soldiers who fight its owner");
            theirs.leave();
            c.empire = null;
            this.p(this.b).setGameMode(GameType.CREATIVE);
            lord.empire.soldiers = 1;
        });
        this.t.waitFor("one soldier", () -> this.soldiers(this.a).size() == 1);
        // he keeps shooting at a monster, not only now and then
        var husk = this.t.fromServer(() -> {
            Rig.all().stream().filter(r -> r.type == RigType.TURRET).forEach(Rig::remove);
            // where he can see it: he walks around, and next to the house there's a wall in between on one side
            var soldier = this.soldiers(this.a).getFirst().mob;
            Vec3 there = java.util.stream.IntStream.range(0, 24).mapToObj(i -> soldier.position().add(4 * Math.cos(Math.toRadians(i * 15)), 0.2, 4 * Math.sin(Math.toRadians(i * 15))))
                .filter(x -> Arms.clear(this.g.level(), soldier.getEyePosition(), x.add(0, 1.4, 0), soldier)).findFirst().orElseThrow();
            var h = this.spawn(net.minecraft.world.entity.EntityTypes.HUSK, there);
            h.getAttribute(net.minecraft.world.entity.ai.attributes.Attributes.MAX_HEALTH).setBaseValue(1000);
            h.setHealth(1000);
            return h;
        });
        sleep(8000);
        float lost = this.t.fromServer(() -> 1000 - husk.getHealth());
        check(lost > 10, "a soldier did only " + lost + " to a monster next to him in 8 seconds: he's at " + this.t.fromServer(() -> this.soldiers(this.a).stream().map(f -> f.mob.position()).toList()) + ", it's at " + husk.position());
        // a turret whose owner is away hurts who it shoots at
        Fighter raider = this.t.fromServer(() -> {
            husk.discard();
            lord.empire.soldiers = 0;
            SubServers.toLobby(this.p(this.a));
            this.soldiers(this.a).forEach(Fighter::leave);
            Rig.place(this.g.level(), RigType.TURRET, here.add(-4, 0, 4), 0, lord.id, null);
            return Fighter.alien(this.g, Fighter.Kind.RAIDER, home, People.IRIDI, lord.id, here.add(4, 0, 4), here);
        });
        this.t.waitFor("the turret to hurt a raider while AlienA is away", () -> raider.mob.getHealth() < raider.mob.getMaxHealth());
    }

    /** What the last [button] with this text in someone's chat runs. */
    private String button(TestClient c, String text) {
        for (int i = c.chat().size() - 1; i >= 0; i--) {
            for (var part : c.chat().get(i).getSiblings()) {
                if (part.getString().equals(text) && part.getStyle().getClickEvent() instanceof net.minecraft.network.chat.ClickEvent.RunCommand run) {
                    return run.command().replaceFirst("^/", "");
                }
            }
        }
        throw new AssertionError(c.name + " has no " + text + " to click");
    }

    private void offers() {
        TestClient other = this.t.join("AlienC", false);
        this.in(this.a, this.b, other);
        Civ first = this.empire(this.a, "Iron Moon");
        Civ second = this.empire(other, "Red Sun");
        Civ c = this.t.fromServer(() -> this.civ(this.b));
        // one question at a time, and an old button never answers a new one
        this.a.command("galaxy vassal ask AlienB");
        this.told(this.b, "AlienA asks you to become a vassal of Iron Moon");
        String old = this.button(this.b, "[Accept]");
        other.command("galaxy vassal ask AlienB");
        this.told(other, "AlienB is still thinking about someone else's offer");
        this.a.command("galaxy vassal ask AlienB");
        this.told(this.a, "wait for their answer");
        this.b.command(this.button(this.b, "[No]"));
        this.told(this.a, "AlienB doesn't want to be your vassal");
        this.a.command("galaxy vassal ask AlienB");
        this.told(this.a, "You can ask again in");
        other.command("galaxy vassal ask AlienB");
        this.told(this.b, "AlienC asks you to become a vassal of Red Sun");
        this.b.command(old);
        this.told(this.b, "That offer isn't open any more");
        check(c.lord == null, "an old button answered another question");
        this.b.command(this.button(this.b, "[Accept]"));
        this.t.waitFor("AlienB to be AlienC's vassal", () -> second.id.equals(c.lord));
        // nobody hears who a vanished player is
        this.t.command("op AlienB");
        this.b.command("vanish");
        this.t.waitFor("AlienB to vanish", () -> dev.stone.solsmod.sub.Vanish.is(this.p(this.b)));
        try {
            this.b.command("galaxy vassal leave");
            this.told(this.a, "Someone broke free from Red Sun");
            check(!this.a.wasTold("AlienB broke free"), "a vanished player's name was said");
        } finally {
            this.b.command("vanish");
            sleep(300);
            this.t.command("deop AlienB");
        }
        this.t.leave(other);
        // letting aliens go and taking them back calms nobody
        People people = People.CINDARI;
        Planet p = this.planet(people);
        this.think(this.a, people, 80);
        this.t.onServer(() -> {
            p.town.lord = first.id;
            p.town.unrest = Town.UPRISING - 400;
            check(this.g.empires.release(this.p(this.a), first, p), "they can't be let go");
            check(p.town.unrest == Town.UPRISING - 400 && this.g.aliens.standing(first, people).points == 80, "letting them go calms them, or makes friends");
            check(!this.g.empires.join(this.p(this.a), first, p), "they come back at once");
        });
        this.restart();
        Planet same = this.t.fromServer(() -> this.g.planet(p.id));
        this.t.onServer(() -> {
            check(!this.g.empires.join(this.p(this.a), this.civ(this.a), same), "they come back after a restart");
            same.town.alone = 0;
            check(this.g.empires.join(this.p(this.a), this.civ(this.a), same) && same.town.unrest == Town.UPRISING / 2 - 60, "they joined again with an unrest of " + same.town.unrest);
            same.town.lord = null;
        });
        // rebels go home while the aliens are turned off, and while the one they rise up against is away
        this.t.onServer(() -> this.g.conquered(same, this.a.uuid(), "AlienA"));
        this.tough(this.a);
        this.visit(this.a, same, 0, 0);
        this.visit(this.b, same, 4, 4);
        this.t.onServer(() -> {
            this.p(this.b).setGameMode(GameType.CREATIVE);
            this.g.empires.rise(this.p(this.a), this.civ(this.a), same);
        });
        this.t.waitFor("the rebels", () -> !this.fighters(same, Fighter.Kind.RAIDER).isEmpty());
        this.t.onServer(() -> this.g.aliens.on = false);
        this.t.waitFor("the rebels to go when aliens are off", () -> this.fighters(same, Fighter.Kind.RAIDER).isEmpty());
        int left = same.town.uprising;
        sleep(2500);
        check(same.town.uprising == left && left > 0, "the uprising goes on without aliens");
        this.t.onServer(() -> this.g.aliens.on = true);
        this.t.waitFor("the rebels to be back", () -> !this.fighters(same, Fighter.Kind.RAIDER).isEmpty());
        this.t.onServer(() -> SubServers.toLobby(this.p(this.a)));
        this.t.waitFor("the rebels to go when AlienA does", () -> this.fighters(same, Fighter.Kind.RAIDER).isEmpty());
        this.t.onServer(() -> {
            same.owner = null;
            same.town.uprising = 0;
            this.g.aliens.changedHands(same);
        });
    }

    private void falls() {
        this.in(this.a, this.b);
        Civ c = this.empire(this.a, "Iron Moon");
        this.t.onServer(() -> {
            c.empire.soldiers = 3;
            check(this.g.empires.ask(this.p(this.a), c, this.civ(this.b)) && this.g.empires.answer(this.p(this.b), this.civ(this.b), true, 0), "AlienB doesn't become a vassal");
        });
        this.t.waitFor("the soldiers", () -> this.soldiers(this.a).size() == 3);
        this.a.command("galaxy giveup confirm");
        this.t.waitFor("the empire to be gone", () -> c.empire == null && this.civ(this.b).lord == null && this.soldiers(this.a).isEmpty());
        this.told(this.b, "AlienA's empire fell");
        this.t.waitFor("AlienA to start over", () -> !c.startOver && this.home(this.a) != null);
        check(c.age == Age.BASIC && c.empire == null, "something of the empire is left");
    }
}
