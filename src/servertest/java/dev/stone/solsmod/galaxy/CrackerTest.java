package dev.stone.solsmod.galaxy;

import static dev.stone.solsmod.servertest.ServerTests.check;
import static dev.stone.solsmod.servertest.ServerTests.sleep;

import dev.stone.solsmod.servertest.ServerTests;
import dev.stone.solsmod.servertest.TestClient;
import dev.stone.solsmod.sub.SubServers;
import dev.stone.solsmod.sub.Vanish;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/** The Planet Cracker as a ship: built, boarded, flown, fired, restarted and beaten by players, and the wrecks it's built from. */
public final class CrackerTest extends GalaxyPlay {
    private static final Input FORWARD = new Input(true, false, false, false, false, false, false);
    private static final Input JUMP = new Input(false, false, false, false, true, false, false);
    private static final Input SNEAK = new Input(false, false, false, false, false, true, false);

    public static void register(Map<String, ServerTests.Test> tests) {
        tests.put("cracker: looks and rooms", t -> new CrackerTest(t).plans());
        tests.put("cracker: built in stages", t -> new CrackerTest(t).built());
        tests.put("cracker: boarding and crew", t -> new CrackerTest(t).crew());
        tests.put("cracker: flying it", t -> new CrackerTest(t).flown());
        tests.put("cracker: fires twice", t -> new CrackerTest(t).fires());
        tests.put("cracker: beaten", t -> new CrackerTest(t).beaten());
        tests.put("cracker: what it may not do", t -> new CrackerTest(t).refused());
        tests.put("cracker: wrecks", t -> new CrackerTest(t).wrecks());
        tests.put("cracker: ops stop it, and it waits for who's away", t -> new CrackerTest(t).stopped());
        tests.put("cracker: who it leaves alone, and the shuttle", t -> new CrackerTest(t).leftAlone());
        tests.put("cracker: a hangar that isn't loaded", t -> new CrackerTest(t).unloaded());
        tests.put("cracker: its pilot when it blows up, and dying in a wreck", t -> new CrackerTest(t).thrownOut());
    }

    private CrackerTest(ServerTests t) {
        super(t);
        t.onServer(() -> {
            List.copyOf(this.g.vessels.all()).forEach(v -> v.end("The test is over"));
            Rig.all().stream().filter(r -> Galaxy.around(r.root.level()) == this.g).forEach(Rig::remove);
        });
    }

    // ------------------------------------------------------------------ helpers

    /** They fly a new ship out in space. */
    private Rig fly(TestClient c, RigType type, Vec3 at) {
        Rig rig = this.t.fromServer(() -> {
            this.civ(c).program = true;
            this.p(c).stopRiding();
            Rig r = Rig.place(this.g.space.level(), type, at, 0, c.uuid(), null);
            SubServers.teleportTo(this.p(c), this.g.space.level(), r.position(), 0, 0);
            this.p(c).startRiding(r.root, true, false);
            return r;
        });
        this.t.waitFor(c.name + " to sit in it", () -> Rig.under(this.p(c)) == rig && c.vehicle() >= 0 && c.dimension().equals("solsmod:sub_" + NAME + "_end"));
        sleep(500);
        return rig;
    }

    private static float[] turn(Vec3 way) {
        return new float[]{(float) Math.toDegrees(Math.atan2(-way.x, way.z)), (float) -Math.toDegrees(Math.atan2(way.y, way.horizontalDistance()))};
    }

    /** Flies there like a player: looks at it all the time, with W held down. */
    private void flyTo(TestClient pilot, Supplier<Vec3> to, java.util.function.BooleanSupplier done, String what) {
        long until = System.currentTimeMillis() + 60000;
        while (!this.t.fromServer(done::getAsBoolean)) {
            check(System.currentTimeMillis() < until, pilot.name + " didn't get there: " + what + ", they're at " + this.t.fromServer(() -> this.p(pilot).position() + " and it's at " + to.get()) + " " + pilot.overlays().stream().skip(Math.max(0, pilot.overlays().size() - 3)).toList());
            float[] turn = this.t.fromServer(() -> turn(to.get().subtract(Rig.under(this.p(pilot)) == null ? this.p(pilot).position() : Rig.under(this.p(pilot)).middle())));
            pilot.look(turn[0], turn[1]);
            pilot.keys(FORWARD);
            sleep(100);
        }
        pilot.keys(Input.EMPTY);
    }

    private void ready(Vessel v) {
        this.t.waitFor("the rooms of " + this.t.fromServer(v::title), v::ready);
    }

    /** Is there a floor right under them? (On the server.) */
    private boolean stands(TestClient c) {
        ServerPlayer p = this.p(c);
        return !p.isPassenger() && !p.level().noCollision(p, p.getBoundingBox().move(0, -0.2, 0));
    }

    /** Falls down to the floor, as a real game does by itself. */
    private void drop(TestClient c) {
        Vec3 down = this.t.fromServer(() -> {
            ServerPlayer p = this.p(c);
            for (double d = 0; d < 6; d += 0.05) {
                if (!p.level().noCollision(p, p.getBoundingBox().move(0, -d - 0.05, 0))) {
                    return p.position().subtract(0, d, 0);
                }
            }
            throw new IllegalStateException("there's no floor under " + c.name + " at " + p.position());
        });
        check(c.walk(down), c.name + " can't get down to the floor at " + down);
        sleep(300);
    }

    /** Right-clicks this thing in the ship, standing next to it. */
    private void click(TestClient c, Vessel v, String what) {
        BlockPos at = this.t.fromServer(() -> v.plan().consoles.entrySet().stream().filter(e -> e.getValue().equals(what)).map(Map.Entry::getKey).findFirst().orElseThrow());
        this.click(c, v, at);
    }

    private void click(TestClient c, Vessel v, BlockPos in) {
        this.t.onServer(() -> {
            BlockPos stand = null;
            for (Direction d : Direction.Plane.HORIZONTAL) {
                BlockPos next = in.relative(d);
                stand = v.plan().at(next.getX(), next.getY(), next.getZ()) == null && v.plan().at(next.getX(), next.getY() + 1, next.getZ()) == null ? next : stand;
            }
            check(stand != null, "nobody can stand in front of " + in);
            this.civ(c).aboard = v.id;
            SubServers.teleportTo(this.p(c), v.level(), v.at(stand), 0, 0);
        });
        this.ready(c);
        c.useOn(v.block(in), false);
        sleep(400);
    }

    /** Opens a desk of the ship. */
    private void desk(TestClient c, Cracker ship, String what) {
        this.click(c, ship, what);
        this.t.waitFor(c.name + " to see the " + what + " desk", () -> this.p(c).containerMenu instanceof Panel);
        sleep(300);
    }

    private void press(TestClient c, int slot) {
        c.clickMenu(slot);
        sleep(300);
    }

    /** The slot with this name on it. */
    private int slot(TestClient c, String name) {
        for (int i = 0; i < 54; i++) {
            if (c.menuName(i).contains(name)) {
                return i;
            }
        }
        throw new AssertionError("there's no " + name + " in " + java.util.stream.IntStream.range(0, 54).mapToObj(c::menuName).filter(s -> !s.isEmpty()).toList());
    }

    private void give(TestClient c, Cost cost, int n) {
        this.t.onServer(() -> {
            for (int left = n; left > 0; ) {
                ItemStack s = cost.stack();
                s.setCount(Math.min(left, s.getMaxStackSize()));
                left -= s.getCount();
                check(this.p(c).getInventory().add(s) && s.isEmpty(), "no room for " + cost);
            }
        });
        sleep(200);
    }

    /** The galaxy is closed and opened again from its file, as it's after a restart. Everyone stays where they are. */
    private void reopen() {
        this.t.onServer(() -> {
            this.g.worldSaved(true); // or planets that were blown up long ago are blown up again first, like after a crash
            this.g.save(true);
            Galaxy.deleted(NAME);
            Galaxy.open(this.t.server, NAME, this.g.seed);
            this.g = Galaxy.named(NAME);
        });
        sleep(300);
    }

    /** This planet in the galaxy as it is now: after `reopen` every planet is a new object. */
    private Planet now(Planet planet) {
        return this.g.planet(planet.id);
    }

    private Cracker shipOf(TestClient c) {
        return this.t.fromServer(() -> this.g.vessels.of(c.uuid()));
    }

    private Cracker shipNextTo(TestClient owner, Planet planet) {
        Cracker ship = this.t.fromServer(() -> finished(this.g, owner.uuid(), nextTo(this.g, planet, this.g.space.radius(planet) + 60)));
        this.ready(ship);
        return ship;
    }

    private void aboard(TestClient c, Vessel v, String spot) {
        this.t.onServer(() -> {
            this.p(c).stopRiding();
            v.enter(this.p(c), v.plan().spot(spot));
        });
        this.ready(c);
    }

    // ------------------------------------------------------------------ looks and rooms

    /** Everything that can be used in a ship or wreck can be walked to from where you get out, however it's broken. */
    private void plans() {
        this.t.onServer(() -> {
            for (List<Models.Part> model : CrackerHull.MODELS) {
                check(model.size() <= 55, "a stage of the hull has " + model.size() + " parts");
            }
            WreckRooms.LOOKS.forEach(m -> check(m.size() <= 55, "a wreck has " + m.size() + " parts"));
            this.walk(this.g, CrackerRooms.plan(), "the Planet Cracker");
            for (WreckRooms.Kind k : WreckRooms.Kind.values()) {
                for (int seed = 0; seed < 25; seed++) {
                    this.walk(this.g, WreckRooms.plan(k, seed), k.title + " " + seed);
                }
            }
        });
    }

    private void walk(Galaxy g, Plan p, String what) {
        ServerLevel level = g.space.level();
        Set<BlockPos> seen = new HashSet<>();
        ArrayDeque<BlockPos> next = new ArrayDeque<>();
        next.add(p.spot("arrive"));
        while (!next.isEmpty()) {
            BlockPos at = next.poll();
            if (!seen.add(at)) {
                continue;
            }
            for (Direction d : Direction.Plane.HORIZONTAL) {
                for (int up = 1; up >= -3; up--) {
                    BlockPos to = at.relative(d).above(up);
                    if (Math.abs(to.getX()) <= p.half && to.getZ() >= 0 && to.getZ() <= p.length && this.open(level, p, to) && this.open(level, p, to.above()) && !this.open(level, p, to.below())
                        && (up <= 0 || this.open(level, p, at.above(2)))) {
                        next.add(to);
                        break;
                    }
                }
            }
        }
        check(seen.size() > 60, what + " has nowhere to go: " + seen.size());
        for (String spot : List.of("bay", "arrive")) {
            check(!p.spots(spot).isEmpty(), what + " has no " + spot);
        }
        // within reach of someone's arm, from their eyes; of the reactor any side will do
        p.consoles.forEach((at, kind) -> check(p.consoles.entrySet().stream().filter(e -> kind.equals(Cracker.CORE) ? e.getValue().equals(kind) : e.getKey().equals(at)).anyMatch(e -> seen.stream()
            .anyMatch(s -> Vec3.atBottomCenterOf(s).add(0, 1.62, 0).distanceTo(Vec3.atCenterOf(e.getKey())) < 3.8)), "nobody can get to the " + kind + " of " + what + " at " + at));
    }

    private boolean open(ServerLevel level, Plan p, BlockPos at) {
        BlockState s = p.at(at.getX(), at.getY(), at.getZ());
        return s == null || s.getCollisionShape(level, BlockPos.ZERO).isEmpty();
    }

    // ------------------------------------------------------------------ building it

    private void built() throws Exception {
        TestClient a = this.join("CrackA");
        TestClient b = this.join("CrackB");
        Planet home = this.home(a);
        Rig rig = this.fly(a, RigType.FIGHTER, this.t.fromServer(() -> nextTo(this.g, home, 90)));
        a.look(this.t.fromServer(() -> turn(rig.position().subtract(Orbit.SUN)))[0], 0);
        this.hold(a, Gear.CRACKER.stack());
        this.t.onServer(() -> this.civ(a).age = Age.SPACE);
        a.use();
        sleep(500);
        check(this.count(a, s -> Gear.of(s) == Gear.CRACKER) == 1 && this.shipOf(a) == null, "it was used up although they're not in the Galactic Age");
        check(a.wasTold("That takes the Galactic Age"), "nobody told them why not");
        this.t.onServer(() -> this.civ(a).age = Age.GALACTIC);
        a.use();
        this.t.waitFor("the frame out in space", () -> this.g.vessels.of(a.uuid()) != null);
        check(this.count(a, s -> Gear.of(s) == Gear.CRACKER) == 0 && !this.file(a).contains("\"cracker\""), "the frame is still in their hands");
        check(this.file().getCompoundOrEmpty("vessels").getListOrEmpty("all").size() == this.t.fromServer(() -> this.g.vessels.all().size()), "a crash now would lose the ship");
        Cracker ship = this.shipOf(a);
        // only one
        this.hold(a, Gear.CRACKER.stack());
        a.use();
        sleep(400);
        check(this.count(a, s -> Gear.of(s) == Gear.CRACKER) == 1 && a.wasTold("You have a Planet Cracker already"), "they could begin a second one");
        this.t.onServer(() -> this.p(a).getInventory().clearContent());
        // everyone out there sees it (the server of the tests shows things for 48 blocks)
        this.t.onServer(() -> rig.moveTo(ship.pos.add(0, 22, 0)));
        this.t.waitFor("the frame to be there to see", () -> ship.hull != null && a.sees(ship.hull.getId()));

        a.command("galaxy cracker");
        this.t.waitFor("its page", () -> this.p(a).containerMenu instanceof CrackerMenu.Main);
        sleep(300);
        check(a.menuName(CrackerMenu.Main.PARTS).contains("Salvage"), "the first part is " + a.menuName(CrackerMenu.Main.PARTS));
        this.press(a, CrackerMenu.Main.PARTS);
        check(ship.needs(0) == 32, "it took salvage from someone without any");
        this.give(a, Cost.part("salvage", 1), 10);
        this.press(a, CrackerMenu.Main.PARTS);
        check(ship.needs(0) == 22 && this.count(a, s -> Gear.of(s) == Gear.SALVAGE) == 0, "10 salvage and it needs " + ship.needs(0) + " more");
        check(!this.file(a).contains("\"salvage\""), "a crash now would give the salvage back");
        // a restart halfway
        this.reopen();
        Cracker same = this.shipOf(a);
        check(same != null && same != ship && same.id == ship.id && same.stage == 0 && same.needs(0) == 22 && same.pos.distanceTo(ship.pos) < 1, "after a restart it isn't as it was");
        // the rest, a stage at a time
        for (int stage = 0; stage < Cracker.DONE; stage++) {
            int now = stage;
            List<Cost> cost = Cracker.STAGES.get(stage).cost();
            for (int i = 0; i < cost.size(); i++) {
                int part = i;
                a.command("galaxy cracker");
                this.t.waitFor("its page", () -> this.p(a).containerMenu instanceof CrackerMenu.Main);
                int need = this.t.fromServer(() -> same.needs(part));
                check(need > 0, "stage " + stage + " needs nothing of " + cost.get(i));
                this.give(a, cost.get(i), need);
                if (cost.get(i).gear() != Gear.TURRET) {
                    this.give(a, cost.get(i), 3); // it takes only what it needs
                }
                sleep(700); // (the page looks again)
                this.press(a, CrackerMenu.Main.PARTS + i + (i > 3 ? 1 : 0)); // (not by its name: "Diamond" is in "Block of Diamond" too)
                Cost c = cost.get(i);
                this.t.waitFor("stage " + stage + " to take " + c, () -> same.stage > now || same.needs(part) == 0);
                int left = this.t.fromServer(() -> c.has(this.p(a)));
                check(left == (c.gear() == Gear.TURRET ? 0 : 3), "it left " + left + " of " + c);
                this.t.onServer(() -> this.p(a).getInventory().clearContent());
            }
            check(same.stage == stage + 1, "stage " + stage + " isn't finished");
        }
        check(same.finished() && b.wasTold("It can destroy planets"), "nobody heard that it's finished");
        this.ready(same);
        this.t.waitFor("its rooms on the way", () -> same.hull.getPassengers().size() == CrackerHull.MODELS.getLast().size());
        b.command("galaxy cracker");
        sleep(300);
        check(b.wasTold("You have no Planet Cracker, and you're in nobody's crew"), "someone else can open its page");
        // far away it's in the sky, and then there's no real one on their screen
        this.t.onServer(() -> SubServers.teleportTo(this.p(a), this.g.space.level(), this.p(a).position(), 0, 0));
        Rig again = this.fly(a, RigType.FIGHTER, this.t.fromServer(() -> same.pos.add(same.pos.subtract(Orbit.SUN).multiply(1, 0, 1).normalize().scale(260))));
        this.t.waitFor("it in the sky", () -> this.g.space.view(this.p(a)).ids("ship" + same.id).length > 0);
        check(!a.sees(same.hull == null ? -1 : same.hull.getId()), "they see it twice");
        this.t.onServer(() -> {
            again.remove();
            same.end("The test is over");
        });
    }

    // ------------------------------------------------------------------ boarding, crew

    private void crew() throws Exception {
        TestClient a = this.join("CrackA");
        TestClient b = this.in(this.t.join("CrackNoPack", false)); // no mod, and no resource pack either
        TestClient c = this.join("CrackC");
        Planet home = this.home(a);
        Cracker ship = this.shipNextTo(a, home);
        // in through the hangar, in their own ship
        Rig rig = this.fly(a, RigType.FIGHTER, this.t.fromServer(() -> ship.outside(0, -1.5, -75)));
        String is = this.t.fromServer(rig::ship);
        this.flyTo(a, ship::mouth, () -> Vessels.aboard(this.p(a)) == ship, "into the hangar");
        this.t.waitFor("the ship to stand in the hangar", () -> ship.docked.containsKey(is) && Rig.under(this.p(a)) != null && ship.holds(Rig.under(this.p(a)).root));
        check(this.t.fromServer(() -> this.civ(a).aboard) == ship.id, "the galaxy doesn't know they're aboard");
        sleep(1000);
        a.keys(SNEAK);
        this.t.waitFor("a to get out of it", () -> !this.p(a).isPassenger());
        a.keys(Input.EMPTY);
        sleep(500);
        this.drop(a);
        check(this.t.fromServer(() -> Vessels.aboard(this.p(a)) == ship && this.stands(a) && this.p(a).getY() > Vessel.BOTTOM + 2), "they don't stand on the hangar's floor: " + this.t.fromServer(() -> this.p(a).position()));
        check(this.t.fromServer(() -> this.p(a).level().getBlockState(ship.block(new BlockPos(0, 2, 15))).getBlock() == PlanetType.block("blue_concrete").getBlock()), "there's no line to the bridge");
        check(this.t.fromServer(() -> this.p(a).level().getEntitiesOfClass(net.minecraft.world.entity.Display.TextDisplay.class, this.p(a).getBoundingBox().inflate(40)).size()) > 2, "nothing says where what is");

        // a stranger: the shield keeps them out, and then the turrets shoot
        Rig other = this.fly(c, RigType.FIGHTER, this.t.fromServer(() -> ship.outside(6, -1.5, -60)));
        this.t.waitFor("a warning", () -> c.wasTold("Stay away: in 10 seconds its turrets shoot"));
        this.flyTo(c, ship::mouth, () -> c.overlays().stream().anyMatch(s -> s.contains("Its shield keeps you out")), "to the hangar of a stranger");
        check(this.t.fromServer(() -> Vessels.aboard(this.p(c)) == null), "a stranger got in through the shield");
        this.t.waitFor("the turrets to hit them", () -> other.health < RigType.FIGHTER.health);
        this.t.onServer(() -> {
            other.remove();
            this.g.toHome(this.p(c), this.civ(c));
        });

        // the commander takes someone into the crew
        this.desk(a, ship, Cracker.CREW);
        this.press(a, CrackerMenu.Main.CREW);
        this.press(a, this.slot(a, "CrackNoPack"));
        check(this.t.fromServer(() -> ship.crewed(b.uuid()) && ship.can(this.p(b), Cracker.Role.ENGINEER)), "they aren't in the crew");
        check(b.wasTold("You're in the crew of"), "nobody told them");
        this.press(a, this.slot(a, "CrackNoPack"));
        this.t.waitFor("what they do", () -> this.p(a).containerMenu instanceof CrackerMenu.Roles);
        sleep(300);
        this.press(a, CrackerMenu.Roles.FIRST + Cracker.Role.ENGINEER.ordinal() * 2);
        check(this.t.fromServer(() -> !ship.can(this.p(b), Cracker.Role.ENGINEER) && ship.can(this.p(b), Cracker.Role.GUNNER)), "they're still an engineer");
        a.command("galaxy cracker name Old Betsy");
        this.t.waitFor("its name", () -> ship.title().equals("Old Betsy"));
        b.command("galaxy cracker name Mine");
        sleep(300);
        check(ship.title().equals("Old Betsy") && b.wasTold("no Planet Cracker of your own"), "the crew can give it another name");

        // the shuttle fetches crew from the planet it's next to
        this.t.onServer(() -> SubServers.teleportTo(this.p(b), this.g.level(), this.g.standOn(home), 0, 0));
        this.ready(b);
        b.command("galaxy cracker");
        this.t.waitFor("its page", () -> this.p(b).containerMenu instanceof CrackerMenu.Main);
        sleep(300);
        this.press(b, CrackerMenu.Main.SHUTTLE);
        this.t.waitFor("the shuttle", () -> Vessels.aboard(this.p(b)) == ship);
        this.ready(b);

        // each at their desk, at the same time
        this.t.onServer(() -> {
            ship.cells = 0;
            ship.rods = 0;
        });
        this.give(b, Cracker.fusion(1), 2);
        this.give(b, Cracker.fuel(1), 5);
        this.desk(b, ship, Cracker.WEAPON);
        this.desk(a, ship, Cracker.DEFENSE);
        this.press(b, CrackerMenu.Weapon.CELLS);
        this.press(a, CrackerMenu.Defense.MODES + Cracker.Mode.OFF.ordinal() * 2);
        check(this.t.fromServer(() -> ship.cells == 2 && Cracker.fusion(1).has(this.p(b)) == 0 && ship.mode == Cracker.Mode.OFF), "two at two desks: " + ship.cells + " cells, mode " + ship.mode);
        this.desk(b, ship, Cracker.ENGINEERING);
        this.press(b, CrackerMenu.Engineering.FUEL);
        check(this.t.fromServer(() -> ship.rods == 0 && Cracker.fuel(1).has(this.p(b)) == 5) && b.wasTold("didn't make you an engineer"), "someone who isn't an engineer loaded fuel");

        // nothing in there can be built or broken
        BlockPos wall = this.t.fromServer(() -> ship.block(new BlockPos(6, 3, 32)));
        this.aboard(b, ship, "core");
        BlockPos floor = this.t.fromServer(() -> this.p(b).blockPosition().below());
        BlockState was = this.t.fromServer(() -> this.p(b).level().getBlockState(floor));
        b.dig(floor, Direction.UP);
        this.hold(b, new ItemStack(Items.TNT, 5));
        b.useOn(floor, true);
        sleep(600);
        check(this.t.fromServer(() -> this.p(b).level().getBlockState(floor) == was && this.p(b).level().getBlockState(floor.above()).isAir() && !this.p(b).level().getBlockState(wall).isAir()), "the ship can be broken or built on");
        check(this.count(b, s -> s.is(Items.TNT)) == 5 && b.held().getCount() == 5, "the block they tried to place is gone");
        b.dig(this.t.fromServer(() -> ship.block(new BlockPos(13, 5, 38))), Direction.NORTH);
        sleep(300);
        check(this.t.fromServer(() -> ship.core) == Cracker.MOST_CORE, "the crew can break its own reactor");

        // logging out aboard: they're still there when they come back
        Vec3 stood = this.t.fromServer(() -> this.p(b).position());
        this.t.leave(b);
        this.reopen();
        TestClient back = this.t.join("CrackNoPack", false);
        this.t.onServer(() -> SubServers.join(this.p(back), NAME));
        this.ready(back);
        sleep(1000);
        Cracker still = this.shipOf(a);
        check(this.t.fromServer(() -> Vessels.aboard(this.p(back)) == still && this.p(back).position().distanceTo(stood) < 2), "after logging out aboard they're at " + this.t.fromServer(() -> this.p(back).position()));
        check(this.t.fromServer(() -> still.title().equals("Old Betsy") && still.crewed(back.uuid()) && !still.can(this.p(back), Cracker.Role.ENGINEER) && still.cells == 2 && still.mode == Cracker.Mode.OFF && still.docked.containsKey(is)), "a restart forgot something about the ship");
        check(this.t.fromServer(() -> Rig.all().stream().filter(r -> r.ship().equals(is)).count()) == 1, "after a restart the ship in the hangar is there " + this.t.fromServer(() -> Rig.all().stream().filter(r -> r.ship().equals(is)).count()) + " times");

        check(this.t.fromServer(() -> !this.file().getCompoundOrEmpty("hangar").contains(is)), "the ship in the hangar is also on its way home");

        // a crash: the world on the disk is from before the rooms were made, and before the ship flew in
        this.t.onServer(() -> {
            Rig.all().stream().filter(r -> r.ship().equals(is)).findFirst().orElseThrow().root.discard();
            for (BlockPos pos : BlockPos.betweenClosed(still.block(new BlockPos(-15, 0, 0)), still.block(new BlockPos(15, 12, 30)))) {
                still.level().setBlock(pos, Blocks.AIR.defaultBlockState(), 2);
            }
            still.built = 0;
            still.builtSaved = 0;
        });
        this.reopen();
        Cracker now = this.shipOf(a);
        this.ready(now);
        this.t.waitFor("the ship in the hangar to be back", () -> Rig.all().stream().filter(r -> r.ship().equals(is) && now.holds(r.root)).count() == 1);
        sleep(500);
        this.drop(a);
        check(this.t.fromServer(() -> Vessels.aboard(this.p(a)) == now && this.stands(a) && this.p(a).isAlive() && Vessels.aboard(this.p(back)) == now), "a crash threw them out: " + this.t.fromServer(() -> this.p(a).position() + " " + this.p(back).position()));
        check(this.t.fromServer(() -> Rig.all().stream().filter(r -> r.ship().equals(is)).count() == 1 && now.docked.containsKey(is) && now.level().getBlockState(now.block(new BlockPos(0, 2, 15))).is(PlanetType.block("blue_concrete").getBlock())), "after a crash the hangar isn't as it was");

        // home without a ship of your own
        this.click(back, now, Cracker.POD);
        this.t.waitFor("the pod", () -> back.vehicle() >= 0 || this.g.on(this.p(back)) != null);
        this.t.waitFor("the pod to land", () -> this.g.on(this.p(back)) == this.g.home(this.civ(back)));
        check(this.t.fromServer(() -> this.p(back).isAlive() && this.civ(back).aboard == -1), "the pod killed them");

        // dying inside: they wake up at home and it's no trap
        this.t.onServer(() -> this.p(a).kill(this.p(a).level()));
        sleep(500);
        a.respawn();
        this.t.waitFor("a to be home", () -> this.p(a).isAlive() && this.g.on(this.p(a)) == this.now(home));

        // out through the hangar: back in space, right behind it
        this.aboard(a, now, "arrive");
        Rig parked = this.t.fromServer(() -> Rig.all().stream().filter(r -> r.ship().equals(is)).findFirst().orElseThrow());
        this.t.onServer(() -> SubServers.teleportTo(this.p(a), now.level(), parked.position().add(3.5, 0.2, 0), 0, 0));
        this.ready(a);
        a.useOn(this.boxOf(parked), false);
        this.t.waitFor("a to be in their ship", () -> Rig.under(this.p(a)) == parked);
        this.flyTo(a, () -> now.at(0, 7, -6), () -> Vessels.aboard(this.p(a)) == null, "out of the hangar");
        check(this.t.fromServer(() -> parked.root.level() == now.level() && this.p(a).position().distanceTo(now.pos) < 90 && !now.docked.containsKey(is) && Rig.under(this.p(a)) == parked), "they didn't fly out next to it: " + this.t.fromServer(() -> this.p(a).position()));

        // it's gone while they're away: they're at home then, not in the void
        this.aboard(back, now, "bridge");
        this.t.leave(back);
        this.t.onServer(() -> now.end("The test is over"));
        TestClient late = this.t.join("CrackNoPack", false);
        this.t.onServer(() -> SubServers.join(this.p(late), NAME));
        this.t.waitFor("them to be home", () -> this.g.on(this.p(late)) == this.g.home(this.civ(late)) && this.p(late).isAlive());
        this.t.leave(late);
    }

    // ------------------------------------------------------------------ flying it

    private void flown() {
        TestClient a = this.join("CrackA");
        TestClient b = this.join("CrackB");
        TestClient c = this.join("CrackC");
        Planet home = this.home(a);
        Planet other = this.home(b);
        Cracker ship = this.shipNextTo(a, home);
        this.t.onServer(() -> ship.crew.put(b.uuid(), java.util.EnumSet.allOf(Cracker.Role.class)));
        this.aboard(b, ship, "bridge");
        this.t.waitFor("the hologram", () -> !b.displaysAround(ship.block(ship.plan().spot("holo"))).isEmpty());
        this.t.waitFor("the planets through its windows", () -> this.g.space.view(this.p(b)).ids(home.id + "").length > 0 || this.g.space.view(this.p(b)).ids(home.id + "g").length > 0);
        Rig watcher = this.fly(c, RigType.FIGHTER, this.t.fromServer(() -> ship.pos.add(0, 32, 0)));
        this.t.onServer(() -> {
            ship.mode = Cracker.Mode.OFF;
            this.g.level(); // (the watcher only watches)
        });
        this.t.waitFor("someone else to see it", () -> ship.hull != null && c.sees(ship.hull.getId()));

        this.click(a, ship, Cracker.HELM);
        this.t.waitFor("a to be at the helm", () -> Cracker.steers(this.p(a)) == ship && a.vehicle() >= 0);
        this.click(b, ship, Cracker.HELM);
        check(this.t.fromServer(() -> Cracker.steers(this.p(b)) == null) && b.overlays().stream().anyMatch(s -> s.contains("CrackA is flying it")), "two at one helm");
        float out = this.t.fromServer(() -> turn(ship.pos.subtract(this.g.space.at(home))))[0];
        a.look(out, 0);
        a.keys(FORWARD);
        double most = 0;
        double turned = 0;
        Vec3 at = this.t.fromServer(() -> ship.pos);
        Vec3 last = at;
        int tick = this.t.fromServer(this.t.server::getTickCount);
        float yaw = this.t.fromServer(() -> ship.yaw);
        for (int i = 0; i < 160; i++) {
            Object[] now = this.t.fromServer(() -> new Object[]{ship.pos, this.t.server.getTickCount(), ship.yaw});
            int ticks = (int) now[1] - tick;
            if (ticks > 0) {
                most = Math.max(most, ((Vec3) now[0]).distanceTo(last) / ticks);
                turned = Math.max(turned, Math.abs(net.minecraft.util.Mth.wrapDegrees((float) now[2] - yaw)) / ticks);
                last = (Vec3) now[0];
                tick = (int) now[1];
                yaw = (float) now[2];
            }
            sleep(60);
        }
        double flew = last.distanceTo(at);
        System.out.println("SOLSTEST it flew " + flew + " blocks, at most " + most + " a tick, and turned at most " + turned + " degrees a tick");
        check(flew > 25 && most < 1.5 && turned < 1.0, "it flew " + flew + " blocks, at most " + most + " a tick, turned " + turned);
        double fast = this.t.fromServer(() -> ship.speed.length());
        a.keys(Input.EMPTY);
        sleep(1000);
        check(this.t.fromServer(() -> ship.speed.length()) > fast * 0.5, "it stops at once, as if it weighed nothing");
        check(this.t.fromServer(() -> this.p(a).position().distanceTo(ship.pos)) < 25, "the pilot fell behind");
        check(this.t.fromServer(() -> ship.hull.position().distanceTo(ship.pos)) < 1 && this.t.fromServer(() -> Vessels.aboard(this.p(b)) == ship), "what's seen of it isn't where it is");
        // back onto the bridge
        a.keys(SNEAK);
        this.t.waitFor("a to be on the bridge", () -> Vessels.aboard(this.p(a)) == ship && !this.p(a).isPassenger());
        a.keys(Input.EMPTY);
        this.ready(a);
        // logging out at the helm
        this.click(a, ship, Cracker.HELM);
        this.t.waitFor("a to be at the helm again", () -> Cracker.steers(this.p(a)) == ship);
        this.t.leave(a);
        TestClient back = this.t.join("CrackA");
        this.t.onServer(() -> SubServers.join(this.p(back), NAME));
        this.ready(back);
        sleep(700);
        check(this.t.fromServer(() -> Vessels.aboard(this.p(back)) == ship && ship.steersman() == null), "whoever logs out at the helm is at " + this.t.fromServer(() -> this.p(back).position()));
        // the autopilot flies there by itself, around the sun and never into anything
        this.desk(back, ship, Cracker.NAV);
        this.press(back, this.slot(back, this.t.fromServer(() -> other.name)));
        check(ship.course == other.id, "the autopilot isn't on");
        double before = this.t.fromServer(() -> ship.gap(other));
        double[] close = {1000, 1000};
        long until = System.currentTimeMillis() + 150000;
        while (this.t.fromServer(() -> ship.course) >= 0) {
            check(System.currentTimeMillis() < until, "after 150 seconds it's still " + this.t.fromServer(() -> ship.gap(other)) + " blocks away, it was " + before);
            this.t.onServer(() -> {
                close[0] = Math.min(close[0], ship.pos.distanceTo(Orbit.SUN));
                close[1] = Math.min(close[1], this.g.planets().stream().filter(p -> !p.destroyed).mapToDouble(ship::gap).min().orElse(1000));
                ship.energy = Cracker.MOST_ENERGY;
            });
            sleep(200);
        }
        check(close[0] > SolarSystem.HOT + 30 && close[1] > 30, "on the way it came as close as " + close[0] + " to the sun and " + close[1] + " to a planet");
        check(this.t.fromServer(() -> ship.gap(other)) < Cracker.RANGE, "it stopped " + this.t.fromServer(() -> ship.gap(other)) + " blocks away from " + other.name);
        this.t.onServer(() -> {
            watcher.remove();
            ship.end("The test is over");
        });
    }

    // ------------------------------------------------------------------ firing it

    private void fires() throws Exception {
        TestClient a = this.join("CrackA");
        TestClient b = this.join("CrackB");
        TestClient c = this.join("CrackC");
        this.t.onServer(() -> this.g.hauls.clear());
        Planet first = this.home(b);
        Planet second = this.home(c);
        for (TestClient victim : List.of(b, c)) {
            BlockPos at = this.floor(victim);
            this.t.onServer(() -> {
                ServerLevel level = this.g.level();
                level.setBlockAndUpdate(at.offset(3, 0, 0), Blocks.CHEST.defaultBlockState());
                ((Container) level.getBlockEntity(at.offset(3, 0, 0))).setItem(4, new ItemStack(Items.NETHERITE_INGOT, victim == b ? 7 : 11));
                for (int i = 0; i < 5; i++) {
                    level.setBlockAndUpdate(at.offset(-3, 0, i), Blocks.EMERALD_BLOCK.defaultBlockState());
                }
            });
        }
        Cracker ship = this.shipNextTo(a, first);
        this.aboard(a, ship, "bridge");
        this.t.onServer(() -> {
            ship.cells = 0;
            ship.mode = Cracker.Mode.OFF;
        });
        this.desk(a, ship, Cracker.WEAPON);
        this.press(a, CrackerMenu.Weapon.FIRE);
        this.press(a, CrackerMenu.Weapon.FIRE);
        check(ship.target < 0 && a.wasTold("Load a "), "it fires without a fusion core");
        this.give(a, Cracker.fusion(1), 2);
        this.press(a, CrackerMenu.Weapon.CELLS);
        this.press(a, CrackerMenu.Weapon.FIRE);
        check(ship.target < 0, "one click is enough to destroy a planet");
        this.press(a, CrackerMenu.Weapon.FIRE);
        check(ship.target == first.id, "it doesn't charge");
        check(b.wasTold("is charging its weapon next to " + first.name) && c.wasTold("is charging its weapon"), "not everyone was warned");
        int charge = ship.charge;
        float energy = ship.energy;
        sleep(3000);
        check(ship.charge > charge + 30 && ship.energy < energy, "it doesn't charge up: " + ship.charge + ", power " + ship.energy);
        // a restart while it charges
        this.reopen();
        Cracker charging = this.shipOf(a);
        check(charging.target == first.id && charging.charge >= charge && !charging.aimed && charging.cells == 2, "a restart stopped it: " + charging.target + " " + charging.charge);
        this.t.onServer(() -> charging.charge = Cracker.CHARGE - 20);
        this.t.waitFor("it to take aim", () -> this.g.invasionOf(this.now(first)) != null && this.g.invasionOf(this.now(first)).ship == charging.id);
        check(charging.aimed && charging.cells == 1, "the shot costs no fusion core");
        // its people shoot down the focus over their planet
        this.t.waitFor("the focus over the planet", () -> this.focus(this.now(first)) != null);
        this.t.onServer(() -> this.focus(this.now(first)).hurt(1000, this.p(b)));
        this.t.waitFor("the planet to be safe", () -> this.g.invasionOf(this.now(first)) == null);
        check(!this.now(first).destroyed && charging.target < 0 && charging.cool > 0 && charging.faults.containsKey(Cracker.Fault.LENS) && b.wasTold("was shot down. It's safe!"), "the shot wasn't stopped as it should be");
        // it isn't ready again until it's looked after: a new lens, by hand
        this.desk(a, charging, Cracker.WEAPON);
        this.press(a, CrackerMenu.Weapon.FIRE);
        check(charging.target < 0 && a.wasTold("It cools down for another"), "it fires again at once");
        this.desk(a, charging, Cracker.ENGINEERING);
        int cool = charging.cool;
        this.press(a, this.slot(a, Cracker.Fault.LENS.title));
        check(charging.faults.containsKey(Cracker.Fault.LENS), "it's repaired for nothing");
        this.give(a, Cracker.Fault.LENS.cost, Cracker.Fault.LENS.cost.count());
        this.press(a, this.slot(a, Cracker.Fault.LENS.title));
        check(!charging.faults.containsKey(Cracker.Fault.LENS) && charging.cool < cool - 1200 && this.t.fromServer(() -> Cracker.Fault.LENS.cost.has(this.p(a))) == 0, "repairing it doesn't help");

        this.crack(a, b, first, 7);
        Cracker after = this.shipOf(a);
        check(after.fired == 1 && after.cool > Cracker.COOL / 2 && after.faults.size() >= 3 && after.cells == 0, "after a shot it's as good as new");
        check(this.t.fromServer(() -> after.cantCrack(this.p(a), this.now(second))) != null, "it can fire again at once");
        this.reopen();
        Cracker again = this.shipOf(a);
        check(again.cool > Cracker.COOL / 2 && again.faults.size() >= 3 && again.fired == 1, "a restart cooled it down");

        // looked after, and off to the second one
        this.t.onServer(() -> {
            finish(again);
            again.speed = Vec3.ZERO;
            again.pos = nextTo(this.g, this.now(second), this.g.space.radius(this.now(second)) + 60);
        });
        this.crack(a, c, second, 11);
        Cracker done = this.shipOf(a);
        check(done.fired == 2, "it fired " + done.fired + " times");
        // both hauls are in its hold, and come out of it with a click
        this.t.onServer(() -> this.p(a).getInventory().clearContent());
        this.desk(a, done, Cracker.HOLD);
        int boxes = this.t.fromServer(done::boxes);
        check(boxes >= 2, "there are " + boxes + " boxes in the hold");
        for (int i = 0; i < 45 && this.count(a, s -> !s.isEmpty()) < boxes; i++) {
            this.press(a, 0);
            if (this.t.fromServer(done::boxes) == 0) {
                break;
            }
            if (this.t.fromServer(() -> !(this.p(a).containerMenu instanceof HoldMenu))) {
                this.desk(a, done, Cracker.HOLD);
            }
        }
        System.out.println("SOLSTEST boxes: " + boxes + ", left " + this.t.fromServer(done::boxes) + ", taken " + this.count(a, s -> !s.isEmpty()));
        List<ItemStack> all = this.t.fromServer(() -> {
            List<ItemStack> out = new ArrayList<>();
            for (int i = 0; i < 36; i++) {
                out.add(this.p(a).getInventory().getItem(i).copy());
            }
            done.hauls().forEach(h -> out.addAll(stacks(h)));
            return out;
        });
        check(inBoxes(all, Items.NETHERITE_INGOT) == 18, "18 netherite was on the two planets, and in the boxes is " + inBoxes(all, Items.NETHERITE_INGOT));
        check(inBoxes(all, Items.EMERALD_BLOCK) == 10, "10 emerald blocks were on the two planets, and in the boxes are " + inBoxes(all, Items.EMERALD_BLOCK));
        check(all.stream().filter(s -> !s.isEmpty()).anyMatch(s -> s.getHoverName().getString().contains(first.name)) && all.stream().anyMatch(s -> s.getHoverName().getString().contains(second.name)), "the boxes aren't named after the planets");
        this.t.onServer(() -> {
            done.end("The test is over");
            this.g.hauls.clear();
        });
    }

    private static List<ItemStack> stacks(Haul h) {
        return h.boxes().stream().map(h::stack).toList();
    }

    private Rig focus(Planet over) {
        return Rig.all().stream().filter(r -> r.type == RigType.CRACKER && r.invasion != null && r.invasion.planet == over && !r.root.isRemoved()).findFirst().orElse(null);
    }

    /** All the way, with a restart while it aims: the planet is gone, and what was on it is in the hold. */
    private void crack(TestClient a, TestClient victim, Planet planet, int netherite) {
        Cracker ship = this.shipOf(a);
        this.t.onServer(() -> {
            ship.cool = 0;
            ship.faults.clear();
        });
        this.desk(a, ship, Cracker.WEAPON);
        this.press(a, CrackerMenu.Weapon.FIRE);
        this.press(a, CrackerMenu.Weapon.FIRE);
        check(ship.target == planet.id, "it doesn't charge for " + planet.name + ": " + a.overlays().stream().skip(Math.max(0, a.overlays().size() - 3)).toList());
        this.t.onServer(() -> ship.charge = Cracker.CHARGE - 20);
        this.t.waitFor("it to take aim at " + planet.name, () -> this.g.invasionOf(this.now(planet)) != null);
        this.t.onServer(() -> this.g.invasionOf(this.now(planet)).progress = 300);
        this.reopen();
        Cracker same = this.shipOf(a);
        Planet now = this.t.fromServer(() -> this.now(planet));
        this.t.waitFor("the attack to go on after the restart", () -> same.aimed && same.target == now.id && this.g.invasionOf(now) != null && this.g.invasionOf(now).ship == same.id && this.g.invasionOf(now).progress > 300);
        this.t.onServer(() -> this.g.invasionOf(now).progress = Invasion.CRACK - 40);
        this.t.waitFor(planet.name + " to be destroyed", () -> now.destroyed);
        check(this.t.fromServer(() -> same.target < 0 && this.g.invasionOf(now) == null), "the attack goes on after the shot");
        this.t.waitFor(victim.name + " to die with it", () -> this.p(victim).isDeadOrDying());
        victim.respawn();
        this.collecting(now, same);
        this.t.onServer(() -> {
            Haul h = this.g.hauls.stream().filter(x -> x.planet == now.id).findFirst().orElseThrow();
            check(inBoxes(stacks(h), Items.NETHERITE_INGOT) == netherite, "of " + netherite + " netherite " + inBoxes(stacks(h), Items.NETHERITE_INGOT) + " is in the hold");
        });
        this.t.waitFor("everyone aboard to hear of it", () -> a.wasTold("are in the hold") || a.wasTold(planet.name));
    }

    private void collecting(Planet planet, Cracker ship) {
        long began = System.currentTimeMillis();
        int from = this.t.fromServer(this.t.server::getTickCount);
        while (!this.t.fromServer(() -> this.g.hauls.stream().anyMatch(h -> h.planet == planet.id && h.ship == ship.id && h.done))) {
            check(System.currentTimeMillis() - began < 60000, "waited a minute for everything to be collected: " + this.t.fromServer(() -> "in " + (this.t.server.getTickCount() - from) + " ticks " + planet.blown + " chunks were blown up, its turn is in "
                + (this.g.blowAgain - this.t.server.getTickCount()) + " ticks, and being blown up are " + this.g.planets().stream().filter(p -> p.destroyed && p.blown != Integer.MAX_VALUE).map(p -> p.id + " (" + p.blown + ")").toList()));
            sleep(100);
        }
        System.out.println("SOLSTEST collecting took " + (System.currentTimeMillis() - began) + " ms, " + (this.t.fromServer(this.t.server::getTickCount) - from) + " ticks");
    }

    // ------------------------------------------------------------------ beating it

    private void beaten() throws Exception {
        TestClient a = this.join("CrackA");
        TestClient b = this.join("CrackB");
        TestClient c = this.join("CrackC");
        Planet home = this.home(a);
        Cracker ship = this.shipNextTo(a, home);
        this.aboard(a, ship, "bridge");
        Rig own = this.t.fromServer(() -> Rig.place(ship.level(), RigType.DROPSHIP, ship.at(ship.plan().spot("bay")), 0, a.uuid(), null));
        String is = this.t.fromServer(own::ship);
        this.t.waitFor("it to know of the ship in its hangar", () -> ship.docked.containsKey(is));
        this.t.onServer(() -> {
            this.civ(a).friends.add(b.uuid());
            Haul h = this.g.newHaul(a.uuid(), ship.id, 9999, "Lost World");
            h.add(new ItemStack(Items.DIAMOND, 40), this.t.server.registryAccess());
            h.done = true;
        });
        Rig friend = this.fly(b, RigType.FIGHTER, this.t.fromServer(() -> ship.outside(30, 10, -60)));
        Rig enemy = this.fly(c, RigType.FIGHTER, this.t.fromServer(() -> ship.outside(0, -1.5, -70)));
        this.t.onServer(() -> {
            ship.mode = Cracker.Mode.RETURN;
            this.civ(c).shield = 5000;
        });
        sleep(3000);
        check(this.t.fromServer(() -> enemy.health == RigType.FIGHTER.health && friend.health == RigType.FIGHTER.health), "it shoots at people who did nothing");
        // a friend's shots do nothing, and neither do those of who's only an op looking around
        this.shootAt(b, ship);
        sleep(1500);
        b.keys(Input.EMPTY);
        check(ship.shield == Cracker.MOST_SHIELD, "a friend hurts it");
        // shot at with the lasers of a fighter
        this.shootAt(c, ship);
        this.t.waitFor("the shield to take hits", () -> ship.shield < Cracker.MOST_SHIELD - 20);
        check(this.t.fromServer(() -> this.civ(c).shield) == 0, "whoever attacks it keeps the shield of their own planet");
        this.t.waitFor("the turrets to shoot back", () -> enemy.health < RigType.FIGHTER.health);
        check(this.t.fromServer(() -> friend.health) == RigType.FIGHTER.health, "the turrets shoot at a friend");
        // vanished: nothing of it shoots at them any more
        this.t.onServer(() -> this.t.server.getPlayerList().op(new net.minecraft.server.players.NameAndId(this.p(c).getGameProfile())));
        c.command("vanish");
        this.t.waitFor("c to be vanished", () -> Vanish.is(this.p(c)));
        c.keys(Input.EMPTY);
        sleep(1000);
        float health = this.t.fromServer(() -> enemy.health);
        sleep(3000);
        check(this.t.fromServer(() -> enemy.health) == health, "the turrets give a vanished player away");
        c.command("vanish");
        this.t.waitFor("c to be seen again", () -> !Vanish.is(this.p(c)));
        this.t.onServer(() -> {
            this.t.server.getPlayerList().deop(new net.minecraft.server.players.NameAndId(this.p(c).getGameProfile()));
            enemy.health = RigType.FIGHTER.health;
            ship.shield = 12;
        });
        this.shootAt(c, ship);
        this.t.waitFor("the shield to break", () -> ship.shield <= 0);
        c.keys(Input.EMPTY);
        this.t.waitFor("everyone to be told that the shield is down", () -> a.wasTold("The shield of ") && c.wasTold("fly into its hangar and blow up the reactor")); // (sent at the end of that tick)
        this.t.onServer(() -> {
            java.util.Arrays.fill(ship.turrets, 0); // (shot off)
            enemy.health = RigType.FIGHTER.health;
        });
        this.flyTo(c, ship::mouth, () -> Vessels.aboard(this.p(c)) == ship, "into the open hangar");
        this.t.waitFor("the crew to hear of it", () -> a.wasTold("CrackC boarded"));
        this.t.waitFor("a droid", () -> !Guard.of(ship).isEmpty());
        this.aboard(c, ship, "core");
        this.t.onServer(() -> {
            Vec3 at = ship.at(new BlockPos(9, 3, 36));
            Guard.of(ship).getFirst().teleportTo(at.x, at.y, at.z);
        });
        this.t.waitFor("the droids to shoot at them", () -> this.p(c).getHealth() < 20);
        check(this.t.fromServer(() -> this.p(a).getHealth()) == 20, "the droids shoot at the crew");
        this.t.onServer(() -> {
            ship.droids = 0;
            Guard.of(ship).forEach(Mob::discard);
            this.p(c).setHealth(20);
        });
        BlockPos reactor = this.t.fromServer(() -> ship.block(new BlockPos(13, 5, 38)));
        c.dig(reactor, Direction.NORTH);
        this.t.waitFor("the reactor to take a hit", () -> ship.core < Cracker.MOST_CORE);
        this.t.onServer(() -> ship.core = 0.1F);
        sleep(700);
        c.dig(reactor, Direction.NORTH);
        this.t.waitFor("the meltdown", () -> ship.meltdown > 0);
        // the crew can stop it
        this.desk(a, ship, Cracker.ENGINEERING);
        this.press(a, CrackerMenu.Engineering.STOP);
        // it costs all the power there was; the next fuel rod starts to burn right after it
        check(ship.meltdown == 0 && ship.energy < Cracker.PER_ROD / 10 && ship.core > 0, "the crew couldn't stop the meltdown: " + ship.meltdown + " left, power " + ship.energy + ", core " + ship.core);
        this.t.onServer(() -> ship.core = 0.1F);
        sleep(700);
        c.dig(reactor, Direction.NORTH);
        this.t.waitFor("the second meltdown", () -> ship.meltdown > 0);
        // a restart in the middle of it
        this.reopen();
        Cracker same = this.shipOf(a);
        check(same.meltdown > 0 && same.meltdown <= Cracker.MELTDOWN, "a restart stopped the meltdown");
        this.t.onServer(() -> same.meltdown = 40);
        this.t.waitFor("it to blow up", () -> this.g.vessels.of(a.uuid()) == null);
        for (TestClient x : List.of(a, c)) {
            this.t.waitFor(x.name + " to be thrown out alive", () -> this.p(x).isAlive() && this.g.on(this.p(x)) == this.g.home(this.civ(x)));
        }
        check(this.t.fromServer(() -> this.g.hauls.stream().anyMatch(h -> h.ship < 0 && h.owner.equals(c.uuid()) && inBoxes(stacks(h), Items.DIAMOND) == 40)), "what was in its hold isn't the winner's now");
        check(this.t.fromServer(() -> this.g.vessels.wrecks().stream().anyMatch(w -> w.kind == WreckRooms.Kind.CRACKER)), "there's nothing left of it");
        check(b.wasTold("destroyed CrackA's Planet Cracker"), "nobody heard of it");
        // the ships that were in it are at their owner's house
        this.t.waitFor("a's ship to be back", () -> Rig.all().stream().anyMatch(r -> r.ship().equals(is) && r.root.level() == this.g.level()));
        sleep(500);
        check(this.t.fromServer(() -> Rig.all().stream().filter(r -> r.ship().equals(is)).count()) == 1, "a's ship is there more than once");
        // a crash right after it came home wouldn't lose it: the galaxy knows it until the world is saved with it
        this.t.onServer(() -> {
            Rig back = Rig.all().stream().filter(r -> r.ship().equals(is)).findFirst().orElseThrow();
            this.g.hangar.take(back);
            this.g.hangar.giveBack(this.p(a), this.g.home(this.civ(a)));
            check(Rig.all().stream().filter(r -> r.ship().equals(is) && !r.root.isRemoved()).count() == 1 && this.file().getCompoundOrEmpty("hangar").contains(is), "a crash now would lose the ship that just came home");
        });
        c.command("galaxy salvage");
        this.t.waitFor("the boxes", () -> this.p(c).containerMenu instanceof HoldMenu);
        sleep(300);
        this.press(c, 0);
        check(this.t.fromServer(() -> {
            List<ItemStack> has = new ArrayList<>();
            for (int i = 0; i < 36; i++) {
                has.add(this.p(c).getInventory().getItem(i));
            }
            return inBoxes(has, Items.DIAMOND);
        }) == 40, "the winner can't take the boxes");
        this.t.onServer(() -> this.civ(a).friends.clear());
    }

    /** Looks at the ship and holds down the trigger. */
    private void shootAt(TestClient c, Cracker ship) {
        float[] turn = this.t.fromServer(() -> turn(ship.outside(0, -1, -17).subtract(Rig.under(this.p(c)).middle())));
        c.look(turn[0], turn[1]);
        sleep(300);
        c.keys(JUMP);
    }

    // ------------------------------------------------------------------ what it may not do

    private void refused() {
        TestClient a = this.join("CrackA");
        TestClient b = this.join("CrackB");
        TestClient c = this.join("CrackC");
        Planet home = this.home(b);
        Cracker ship = this.shipNextTo(a, home);
        this.aboard(a, ship, "bridge");
        this.refuses(a, ship, home, null);
        this.refuses(c, ship, home, "didn't give you the weapon");
        this.t.onServer(() -> this.civ(b).shield = 100);
        this.refuses(a, ship, home, "is shielded");
        // one that's always on: nobody can aim at it, and one that's charging stops
        this.t.onServer(() -> {
            this.civ(b).shield = 0;
            this.g.setForever(this.civ(b));
        });
        this.refuses(a, ship, home, "is always shielded");
        this.t.onServer(() -> {
            this.g.setShield(this.civ(b), 0);
            this.civ(a).shield = 5000;
            this.g.setForever(this.civ(a));
            ship.aim(this.p(a), home);
        });
        check(this.t.fromServer(() -> this.civ(a).shield > 4000 && this.g.shielded(this.home(this.civ(a)))), "firing took down a shield that's always on");
        this.t.onServer(() -> this.g.setForever(this.civ(b)));
        this.t.waitFor("the shield to stop it", () -> ship.target < 0);
        this.t.onServer(() -> {
            this.g.setShield(this.civ(a), 0);
            this.g.setShield(this.civ(b), 0);
        });
        this.t.onServer(() -> ship.crew.put(b.uuid(), java.util.EnumSet.noneOf(Cracker.Role.class)));
        this.refuses(a, ship, home, "is in the crew");
        this.t.onServer(() -> ship.crew.clear());
        this.refuses(a, ship, this.home(c), "too far away");
        this.t.command("solsmod-sub galaxy " + NAME + " crackers off");
        this.refuses(a, ship, home, "An op turned planet cracking off");
        this.t.command("solsmod-sub galaxy " + NAME + " crackers on");
        this.refuses(a, ship, home, null);
        this.t.command("solsmod-sub galaxy " + NAME + " offlineraids off");
        this.t.leave(b);
        this.refuses(a, ship, home, "isn't here");
        this.t.command("solsmod-sub galaxy " + NAME + " offlineraids on");
        this.refuses(a, ship, home, null);
        // an op stops one that's charging
        this.t.onServer(() -> ship.aim(this.p(a), home));
        sleep(500);
        check(ship.target == home.id, "it doesn't charge");
        this.t.command("solsmod-sub galaxy " + NAME + " crackers off");
        this.t.waitFor("it to stop", () -> ship.target < 0);
        check(!this.t.fromServer(() -> this.g.vessels.of(a.uuid()).faults.containsKey(Cracker.Fault.LENS)), "an op broke its lens");
        this.reopen();
        check(!this.g.cracking, "a restart turned planet cracking on again");
        this.t.command("solsmod-sub galaxy " + NAME + " crackers on");
        // its people build a Shield Generator while it charges (they're there: else its chunk unloads, and it can't be taken away again below)
        this.join("CrackB");
        Cracker same = this.shipOf(a);
        Planet now = this.t.fromServer(() -> this.g.planet(home.id));
        this.t.onServer(() -> {
            same.aim(this.p(a), now);
            Rig.place(this.g.level(), RigType.GENERATOR, this.g.standOn(now), 0, now.owner, null);
        });
        this.t.waitFor("the generator to stop it", () -> same.target < 0);
        this.t.onServer(() -> {
            Rig.all().stream().filter(r -> r.type == RigType.GENERATOR && r.root.level() == this.g.level()).forEach(Rig::remove);
            check(now.generator == null, "the generator is still there");
            same.end("The test is over");
        });
    }

    private void refuses(TestClient by, Cracker ship, Planet planet, String why) {
        String no = this.t.fromServer(() -> ship.cantCrack(this.p(by), planet));
        check(why == null ? no == null : no != null && no.contains(why), "it should be " + why + " but it says " + no);
    }

    // ------------------------------------------------------------------ wrecks

    private void wrecks() throws Exception {
        TestClient a = this.join("CrackA");
        TestClient b = this.join("CrackNoPack2");
        this.t.onServer(() -> this.g.vessels.soon());
        this.t.waitFor("wrecks to turn up", () -> this.g.vessels.wrecks().size() >= 3);
        this.t.onServer(() -> {
            for (Wreck w : this.g.vessels.wrecks()) {
                check(this.g.space.near(w.pos, 60) == null && w.pos.distanceTo(Orbit.SUN) > SolarSystem.HOT + 40, "a wreck in a planet or the sun: " + w.pos);
            }
            this.g.vessels.wrecks().forEach(w -> w.end("The test is over"));
        });
        Planet home = this.home(a);
        Wreck wreck = this.t.fromServer(() -> {
            Vec3 at = this.g.space.at(home);
            Vec3 off = at.subtract(Orbit.SUN).multiply(1, 0, 1).normalize();
            return Wreck.put(this.g.vessels, at.add(off.scale(30)).add(0, 60, 0), WreckRooms.Kind.SHUTTLE, 42);
        });
        this.ready(wreck);
        // the scanner shows the way
        a.command("galaxy");
        this.t.waitFor("the menu", () -> this.p(a).containerMenu instanceof GalaxyMenu);
        sleep(300);
        this.press(a, GalaxyMenu.SCANNER);
        this.t.waitFor("the scanner", () -> this.p(a).containerMenu instanceof CrackerMenu.Scanner);
        sleep(300);
        this.press(a, this.slot(a, wreck.title()));
        check(this.t.fromServer(() -> this.civ(a).seek) == wreck.id, "the scanner doesn't set the course");
        this.fly(a, RigType.FIGHTER, this.t.fromServer(() -> wreck.pos.add(0, 0, -70)));
        this.t.waitFor("the ship to point to it", () -> a.overlays().stream().anyMatch(s -> s.contains(wreck.title())));
        this.flyTo(a, () -> wreck.pos, () -> Vessels.aboard(this.p(a)) == wreck, "into the wreck");
        sleep(500);
        a.keys(SNEAK);
        this.t.waitFor("a to get out", () -> !this.p(a).isPassenger());
        a.keys(Input.EMPTY);
        this.aboard(a, wreck, "arrive"); // (a test client doesn't fall down next to its ship: it would be kicked for floating)
        int droids = wreck.droids;
        this.t.waitFor("its droids", () -> Guard.of(wreck).size() == droids);
        // the strongbox is locked as long as there are droids
        BlockPos strong = this.t.fromServer(() -> wreck.plan().consoles.entrySet().stream().filter(e -> e.getValue().equals(WreckRooms.BOX)).map(Map.Entry::getKey).findFirst().orElseThrow());
        this.t.onServer(() -> this.p(a).setInvulnerable(true));
        this.click(a, wreck, strong);
        check(a.overlays().stream().anyMatch(s -> s.contains("It's locked while there are droids")) && this.t.fromServer(() -> !(this.p(a).containerMenu instanceof CrateMenu)), "the strongbox opens with droids around");
        // shot by a player, one after the other
        while (this.t.fromServer(() -> wreck.droids) > 0) {
            int left = wreck.droids;
            this.t.onServer(() -> Guard.of(wreck).stream().findFirst().ifPresent(m -> Arms.hurt(wreck.level(), this.p(a), m, 100)));
            this.t.waitFor("a droid to go down", () -> wreck.droids < left);
        }
        sleep(500);
        check(this.t.fromServer(() -> Guard.of(wreck).isEmpty()), "the droids come back");
        List<ItemStack> loot = this.t.fromServer(() -> wreck.crates.stream().flatMap(List::stream).map(ItemStack::copy).toList());
        check(loot.stream().anyMatch(s -> Gear.of(s) == Gear.NAV_CORE), "there's no rare part in it");
        // with a full inventory nothing is lost
        this.t.onServer(() -> {
            for (int i = 0; i < 36; i++) {
                this.p(a).getInventory().setItem(i, new ItemStack(Items.STICK, 64));
            }
        });
        this.click(a, wreck, strong);
        this.t.waitFor("the strongbox", () -> this.p(a).containerMenu instanceof CrateMenu);
        sleep(300);
        this.press(a, CrateMenu.ALL);
        check(sum(this.t.fromServer(() -> wreck.crates.stream().flatMap(List::stream).map(ItemStack::copy).toList())) == sum(loot), "a full inventory swallowed something");
        this.t.onServer(() -> this.p(a).getInventory().clearContent());
        List<BlockPos> crates = this.t.fromServer(() -> wreck.plan().consoles.entrySet().stream().filter(e -> !e.getValue().equals(Cracker.POD)).map(Map.Entry::getKey).toList());
        for (BlockPos at : crates) {
            this.click(a, wreck, at);
            this.t.waitFor("the crate at " + at, () -> this.p(a).containerMenu instanceof CrateMenu);
            sleep(300);
            this.press(a, CrateMenu.ALL);
        }
        check(this.t.fromServer(wreck::looted), "not everything can be taken");
        List<ItemStack> has = this.t.fromServer(() -> {
            List<ItemStack> out = new ArrayList<>();
            for (int i = 0; i < 36; i++) {
                out.add(this.p(a).getInventory().getItem(i).copy());
            }
            return out;
        });
        check(sum(has) == sum(loot), "in the crates was " + loot + ", and they have " + has.stream().filter(s -> !s.isEmpty()).toList());
        check(this.file(a).contains("nav_core") && !this.file().getCompoundOrEmpty("vessels").toString().contains("nav_core"), "a crash now would double or lose the loot");
        this.reopen();
        Wreck same = this.t.fromServer(() -> this.g.vessels.get(wreck.id) instanceof Wreck w ? w : null);
        check(same != null && this.t.fromServer(() -> same.looted() && same.droids == 0 && same.pos.distanceTo(wreck.pos) < 1), "after a restart the wreck is full again");
        check(this.t.fromServer(() -> Vessels.aboard(this.p(a)) == same && this.civ(a).aboard == same.id), "a restart threw them out");
        // someone who loses their planet while they're in there, or in the pod on their way to it, starts over on a new one
        for (boolean pod : new boolean[]{false, true}) {
            this.t.onServer(() -> same.enter(this.p(b), same.plan().spot("arrive")));
            this.ready(b);
            if (pod) {
                this.t.onServer(() -> this.g.vessels.pod(this.p(b), same));
                this.t.waitFor("the pod to leave", () -> b.vehicle() >= 0);
            }
            Planet old = this.home(b);
            this.t.onServer(() -> this.g.conquered(old, a.uuid(), "CrackA"));
            this.t.waitFor("b to be on a new planet", () -> this.g.home(this.civ(b)) != null && this.g.home(this.civ(b)) != old && this.g.on(this.p(b)) == this.g.home(this.civ(b)));
            check(this.t.fromServer(() -> this.p(b).isAlive() && !this.p(b).isPassenger()), "they came to their new planet dead or in the pod");
        }
        // out again, and it drifts away when nobody is around
        Rig parked = this.t.fromServer(() -> same.rigs().getFirst());
        this.t.onServer(() -> SubServers.teleportTo(this.p(a), same.level(), parked.position().add(3, 0.2, 0), 0, 0));
        this.ready(a);
        a.useOn(this.boxOf(parked), false);
        this.t.waitFor("a to be in their ship", () -> Rig.under(this.p(a)) == parked);
        this.flyTo(a, () -> same.at(0, 7, -6), () -> Vessels.aboard(this.p(a)) == null, "out of the wreck");
        this.t.onServer(() -> {
            this.p(a).setInvulnerable(false);
            parked.remove();
            this.g.toHome(this.p(a), this.civ(a));
        });
        check(this.t.fromServer(() -> same.stays) <= Wreck.STAYS, "it stays for longer than it may");
        this.t.waitFor("it to know that it's empty", () -> same.stays <= Wreck.EMPTY_STAYS);
        this.t.onServer(() -> same.stays = 5);
        this.t.waitFor("it to drift away", () -> this.g.vessels.get(same.id) == null);
        check(this.t.fromServer(() -> this.civ(a).seek) == -1, "their ship still points to it");
        // never more than there may be
        this.t.onServer(() -> this.g.vessels.soon());
        this.t.waitFor("new ones", () -> this.g.vessels.wrecks().size() >= 3);
        sleep(8000);
        check(this.t.fromServer(() -> this.g.vessels.wrecks().size()) <= Vessels.WRECKS, "there are too many wrecks");
        this.t.leave(b);
    }

    private int charge(Cracker ship) {
        return this.t.fromServer(() -> ship.charge);
    }

    /** `crackers off` stops it at any moment, and nobody loses a planet right after a restart, or while they're away when that's not allowed. */
    private void stopped() throws Exception {
        TestClient a = this.join("CrackA");
        TestClient b = this.join("CrackB");
        Planet victim = this.home(b);
        Cracker ship = this.shipNextTo(a, victim);
        this.aboard(a, ship, "bridge");
        try {
            this.t.onServer(() -> charged(ship, this.p(a), victim));
            this.t.waitFor("it to take aim", () -> this.g.invasionOf(victim) != null);
            this.t.command("solsmod-sub galaxy " + NAME + " crackers off");
            sleep(500);
            check(this.t.fromServer(() -> this.g.invasionOf(victim) == null && ship.target < 0 && !ship.faults.containsKey(Cracker.Fault.LENS)), "an op can't stop a shot that has been aimed");
            // one from before they were ships
            this.t.onServer(() -> {
                this.g.cracking = true;
                net.minecraft.nbt.CompoundTag old = new net.minecraft.nbt.CompoundTag();
                old.putInt("planet", victim.id);
                old.putString("attacker", a.uuid().toString());
                old.putBoolean("crack", true);
                old.putDouble("x", victim.x());
                old.putDouble("y", victim.spawn().getY() + 34);
                old.putDouble("z", victim.z());
                this.g.invasions.add(Invasion.load(this.g, old));
                this.g.cracking = false;
            });
            sleep(500);
            check(this.t.fromServer(() -> this.g.invasionOf(victim)) == null, "an op can't stop an old Planet Cracker");
            this.t.command("solsmod-sub galaxy " + NAME + " crackers on");

            // the owner is away: after a restart it waits for them
            this.t.onServer(() -> {
                finish(ship);
                charged(ship, this.p(a), victim);
                ship.charge = 1000;
            });
            this.t.leave(b);
            this.reopen();
            Cracker same = this.shipOf(a);
            int was = this.charge(same);
            sleep(2000);
            check(this.charge(same) - was < 5, "after a restart it charges on while nobody's back: " + (this.charge(same) - was));
            TestClient back = this.join("CrackB");
            for (int i = 0; i < 100 && this.charge(same) <= was + 20; i++) {
                sleep(100);
            }
            check(this.charge(same) > was + 20, "it doesn't charge on once they're back: " + this.t.fromServer(() -> same.target + " " + same.charge + " waits " + same.waits + " power " + same.energy + " gap " + same.gap(this.now(victim)))
                + " " + a.chat().stream().map(net.minecraft.network.chat.Component::getString).skip(Math.max(0, a.chat().size() - 4)).toList());

            // only while they're here
            this.t.leave(back);
            this.t.onServer(() -> {
                this.g.offlineRaids = false;
                same.charge = Cracker.CHARGE - 20;
            });
            sleep(2500);
            check(this.t.fromServer(() -> !same.aimed && same.target == victim.id && this.g.invasionOf(this.now(victim)) == null), "it took aim at someone who's away, though raids on them are off");
            this.join("CrackB");
            this.t.waitFor("it to take aim once they're back", () -> same.aimed);
        } finally {
            this.t.onServer(() -> {
                this.g.cracking = true;
                this.g.offlineRaids = true;
                List.copyOf(this.g.invasions).forEach(i -> i.settle("The test is over"));
            });
        }
    }

    /** Turrets don't shoot at who's new or can't shoot back, and the shuttle only takes who stands still. */
    private void leftAlone() throws Exception {
        TestClient a = this.join("CrackA");
        TestClient b = this.join("CrackB");
        TestClient c = this.join("CrackC");
        Cracker ship = this.shipNextTo(a, this.home(a));
        this.t.onServer(() -> this.civ(c).shield = 24000); // before it sees them
        Rig rig = this.fly(c, RigType.FIGHTER, this.t.fromServer(() -> ship.outside(6, -1.5, -60)));
        sleep(14000);
        check(this.t.fromServer(() -> rig.health) == RigType.FIGHTER.health && !c.wasTold("Stay away: in 10 seconds"), "it shoots at someone who's new here");
        this.t.onServer(() -> this.g.setForever(this.civ(c)));
        this.t.onServer(() -> this.civ(c).shield = 0);
        sleep(14000);
        check(this.t.fromServer(() -> rig.health) == RigType.FIGHTER.health, "it shoots at someone whose shield is always on");
        this.t.onServer(() -> this.g.setShield(this.civ(c), 0));
        this.t.command("solsmod-sub lock " + NAME + " pvp rank owner");
        try {
            sleep(14000);
            check(this.t.fromServer(() -> rig.health) == RigType.FIGHTER.health, "it shoots at someone who can't shoot back");
        } finally {
            this.t.command("solsmod-sub lock " + NAME + " pvp clear");
        }
        this.t.waitFor("the turrets to hit them without all that", () -> rig.health < RigType.FIGHTER.health);
        this.t.onServer(() -> {
            rig.remove();
            this.g.toHome(this.p(c), this.civ(c));
            ship.crew.put(b.uuid(), java.util.EnumSet.noneOf(Cracker.Role.class));
            this.g.toHome(this.p(b), this.civ(b));
            ship.pos = nextTo(this.g, this.home(this.civ(b)), this.g.space.radius(this.home(this.civ(b))) + 60);
        });
        this.ready(b);
        for (String why : List.of("you moved", "you were hit", "you're frozen", "")) {
            this.t.onServer(() -> this.g.toHome(this.p(b), this.civ(b))); // (a test client doesn't fall down after it was moved)
            this.ready(b);
            int told = b.overlays().size();
            this.t.onServer(() -> ship.fetch(this.p(b)));
            sleep(1000);
            if (why.equals("you moved")) {
                this.t.onServer(() -> this.p(b).teleportTo(this.p(b).getX() + 0.7, this.p(b).getY(), this.p(b).getZ())); // (still on the same block: in the air they'd be kicked)
            } else if (why.equals("you were hit")) {
                this.t.onServer(() -> this.p(b).hurtServer(this.p(b).level(), this.p(b).damageSources().magic(), 1));
            } else if (why.equals("you're frozen")) {
                this.t.command("freeze CrackB");
            }
            sleep(5500);
            boolean aboard = this.t.fromServer(() -> Vessels.aboard(this.p(b)) == ship);
            if (why.equals("you're frozen")) {
                this.t.command("unfreeze CrackB");
            }
            check(aboard == why.isEmpty(), why.isEmpty() ? "it didn't come: " + b.overlays().stream().skip(told).toList() : "it took them though " + why);
            check(why.isEmpty() || b.overlays().stream().skip(told).anyMatch(s -> s.contains(why)), "nobody told them why: " + why);
        }
    }

    private Planet home(Civ c) {
        return this.g.home(c);
    }

    /** A ship stands in the hangar, everyone's away and its chunks aren't loaded: the next one gets another place. */
    private void unloaded() throws Exception {
        TestClient a = this.join("CrackA");
        TestClient b = this.join("CrackB");
        Planet home = this.home(a);
        Cracker ship = this.shipNextTo(a, home);
        this.t.onServer(() -> ship.crew.put(b.uuid(), java.util.EnumSet.noneOf(Cracker.Role.class)));
        String first = this.t.fromServer(this.fly(a, RigType.FIGHTER, this.t.fromServer(() -> ship.outside(0, -1.5, -75)))::ship);
        this.flyTo(a, ship::mouth, () -> Vessels.aboard(this.p(a)) == ship, "into the hangar");
        this.t.waitFor("the ship to be known", () -> ship.docked.containsKey(first));
        sleep(1500);
        this.t.onServer(() -> {
            this.p(a).stopRiding();
            this.g.vessels.back(this.p(a), this.civ(a));
        });
        this.t.waitFor("the hangar to be unloaded", () -> Rig.all().stream().noneMatch(r -> r.ship().equals(first)) && ship.plan().spots("bay").stream().noneMatch(x -> ship.level().areEntitiesLoaded(net.minecraft.world.level.ChunkPos.pack(ship.block(x)))));
        check(this.t.fromServer(() -> ship.docked.containsKey(first)), "it forgot the ship when its hangar was unloaded");
        String second = this.t.fromServer(this.fly(b, RigType.FIGHTER, this.t.fromServer(() -> ship.outside(0, -1.5, -75)))::ship);
        this.flyTo(b, ship::mouth, () -> Vessels.aboard(this.p(b)) == ship, "into the hangar");
        this.t.waitFor("both ships", () -> Rig.all().stream().filter(r -> r.ship().equals(first) || r.ship().equals(second)).count() == 2);
        double apart = this.t.fromServer(() -> {
            List<Rig> both = Rig.all().stream().filter(r -> r.ship().equals(first) || r.ship().equals(second)).toList();
            return both.get(0).position().distanceTo(both.get(1).position());
        });
        check(apart > 4, "the second ship landed on the first one: " + apart + " blocks apart");
        sleep(1500);
        check(this.t.fromServer(() -> ship.docked.keySet().containsAll(List.of(first, second)) && ship.docked.size() == 2), "it doesn't know both ships");
    }

    /** The pilot of a ship that blows up is brought home, and a wreck doesn't wait for someone who died in it. */
    private void thrownOut() throws Exception {
        TestClient a = this.join("CrackA");
        Planet home = this.home(a);
        Cracker ship = this.shipNextTo(a, home);
        this.click(a, ship, Cracker.HELM);
        this.t.waitFor("a to be at the helm", () -> Cracker.steers(this.p(a)) == ship);
        this.t.onServer(ship::blowUp);
        this.t.onServer(() -> check(this.p(a).isAlive() && this.g.on(this.p(a)) == home, "its pilot was left at " + this.p(a).position()));
        check(a.wasTold("just in time"), "nobody told the pilot");
        Wreck wreck = this.t.fromServer(() -> Wreck.put(this.g.vessels, nextTo(this.g, home, 160).add(0, 40, 0), WreckRooms.Kind.SHUTTLE, 42));
        this.ready(wreck);
        this.aboard(a, wreck, "arrive");
        this.t.onServer(() -> this.p(a).kill(this.p(a).level()));
        sleep(500);
        a.respawn();
        this.t.waitFor("a to be home", () -> this.p(a).isAlive() && this.g.on(this.p(a)) == home);
        sleep(300);
        check(this.t.fromServer(() -> this.civ(a).aboard) == -1, "the wreck still waits for who died in it");
        this.t.onServer(() -> wreck.stays = 5);
        this.t.waitFor("it to drift away", () -> this.g.vessels.get(wreck.id) == null);
    }

    private static int sum(List<ItemStack> of) {
        return of.stream().mapToInt(s -> s.is(Items.STICK) ? 0 : s.getCount()).sum();
    }
}
