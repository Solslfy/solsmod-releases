package dev.stone.solsmod.galaxy;

import static dev.stone.solsmod.servertest.ServerTests.check;
import static dev.stone.solsmod.servertest.ServerTests.sleep;

import dev.stone.solsmod.servertest.ServerTests;
import dev.stone.solsmod.servertest.TestClient;
import dev.stone.solsmod.sub.SubServers;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;

/** The space around a galaxy's planets: the sun, the way of the planets, and everyone who flies between them. */
public final class SpaceTest {
    private static final String NAME = "spacetest";
    private static final String GROUND = "solsmod:sub_" + NAME;
    private static final String SPACE = GROUND + "_end";
    private static final Input FORWARD = new Input(true, false, false, false, false, false, false);

    public static void register(Map<String, ServerTests.Test> tests) {
        tests.put("space: out, around and back", t -> new SpaceTest(t).flight());
        tests.put("space: two in a ship", t -> new SpaceTest(t).crew());
        tests.put("space: a shielded planet refuses", t -> new SpaceTest(t).refused());
        tests.put("space: logging out and in again", t -> new SpaceTest(t).logsOut());
        tests.put("space: on foot", t -> new SpaceTest(t).onFoot());
    }

    private final ServerTests t;
    private Galaxy g;
    private TestClient a;
    private TestClient b;

    private SpaceTest(ServerTests t) {
        this.t = t;
        if (!t.fromServer(() -> SubServers.names().contains(NAME))) {
            t.command("solsmod-sub create " + NAME + " galaxy 777");
        }
        this.g = t.fromServer(() -> Galaxy.named(NAME));
        this.a = t.join("SpaceA");
        this.b = t.join("SpaceB");
        t.onServer(() -> Rig.all().stream().filter(r -> Galaxy.around(r.root.level()) == this.g).forEach(Rig::remove));
    }

    // ------------------------------------------------------------------ helpers

    private ServerPlayer p(TestClient c) {
        return this.t.player(c);
    }

    private Civ civ(TestClient c) {
        return this.g.civ(c.uuid());
    }

    private Planet home(TestClient c) {
        return this.t.fromServer(() -> this.g.home(this.civ(c)));
    }

    /** They stand on their own planet, alive, in survival and without a shield. */
    private void in(TestClient... who) {
        for (TestClient c : who) {
            this.t.onServer(() -> SubServers.join(this.p(c), NAME));
            if (this.t.fromServer(() -> this.p(c).isDeadOrDying())) {
                c.respawn();
                this.t.waitFor(c.name + " to be alive", () -> this.p(c).isAlive());
            }
            this.t.waitFor(c.name + " to have a planet", () -> this.civ(c) != null && this.g.home(this.civ(c)) != null && this.g.online(c.uuid()) != null);
            this.t.onServer(() -> {
                this.p(c).setGameMode(GameType.SURVIVAL);
                this.p(c).stopRiding();
                this.g.toHome(this.p(c), this.civ(c));
                this.civ(c).shield = 0;
                this.civ(c).course = -1;
                this.p(c).setHealth(20);
                this.p(c).getInventory().clearContent();
            });
            this.t.waitFor("the chunks around " + c.name, () -> this.p(c).level().isPositionEntityTicking(this.p(c).blockPosition()));
            sleep(400);
        }
    }

    /** A ship high in the sky over their home, with these players in it, the first one flying. */
    private Rig ship(RigType type, TestClient... crew) {
        Rig ship = this.t.fromServer(() -> {
            Planet home = this.g.home(this.civ(crew[0]));
            Rig r = Rig.place(this.g.level(), type, Vec3.atBottomCenterOf(home.spawn().above(20)), 0, crew[0].uuid(), null);
            for (TestClient c : crew) {
                SubServers.teleportTo(this.p(c), this.g.level(), r.position(), 0, 0);
            }
            this.p(crew[0]).startRiding(r.root, true, false);
            for (int i = 1; i < crew.length; i++) {
                r.use(this.p(crew[i]), net.minecraft.world.InteractionHand.MAIN_HAND);
            }
            return r;
        });
        for (TestClient c : crew) {
            this.t.waitFor(c.name + " to be in the ship", () -> Rig.under(this.p(c)) == ship && c.vehicle() >= 0);
        }
        return ship;
    }

    private void launch(Rig ship, TestClient pilot) {
        pilot.look(0, -88);
        sleep(200);
        pilot.keys(FORWARD);
        this.t.waitFor("the ship to reach space", () -> ship.level() == this.g.space.level());
        pilot.keys(Input.EMPTY);
        this.t.waitFor(pilot.name + "'s game to be in space", () -> pilot.dimension().equals(SPACE) && ship.holds() == 0);
        sleep(200);
    }

    /** Flies there like a player: looks at it all the time, with W held down. */
    private void flyTo(Rig ship, TestClient pilot, java.util.function.Supplier<Vec3> to, java.util.function.BooleanSupplier done) {
        long until = System.currentTimeMillis() + 90000;
        while (!this.t.fromServer(done::getAsBoolean)) {
            check(System.currentTimeMillis() < until, pilot.name + " didn't get there in a minute and a half: " + this.t.fromServer(() -> ship.position() + " in " + ship.level().dimension().identifier() + ", the goal is at " + to.get()));
            Vec3 way = this.t.fromServer(() -> to.get().subtract(this.p(pilot).getEyePosition()));
            pilot.look((float) Math.toDegrees(Math.atan2(-way.x, way.z)), (float) Math.toDegrees(-Math.atan2(way.y, way.horizontalDistance())));
            pilot.keys(FORWARD);
            sleep(100);
        }
        pilot.keys(Input.EMPTY);
    }

    // ------------------------------------------------------------------ tests

    /** Off a planet, to someone else's and out again, all by flying. */
    private void flight() {
        this.in(this.a, this.b);
        Rig ship = this.ship(RigType.FIGHTER, this.a);
        this.launch(ship, this.a);
        Planet home = this.home(this.a);
        Planet other = this.home(this.b);
        check(this.t.fromServer(() -> Rig.under(this.p(this.a)) == ship && ship.pilot() == this.p(this.a)), "the pilot lost their ship on the way out");
        check(this.a.vehicle() == this.t.fromServer(() -> ship.root.getId()), "the pilot's game doesn't know they sit in the ship");
        double gap = this.t.fromServer(() -> this.g.space.at(home).distanceTo(ship.position()) - this.g.space.radius(home));
        check(gap > 2 && gap < 40, "came out " + gap + " from their planet's ball");
        check(this.t.fromServer(() -> this.g.space.near(ship.position(), 50)) == home, "their own planet isn't the closest one");
        check(this.t.fromServer(() -> this.g.players().contains(this.p(this.a)) && this.g.on(this.p(this.a)) == null), "someone in space is on no planet, but still in the galaxy");
        // everything is on its way
        Vec3 was = this.t.fromServer(() -> this.g.space.at(other));
        sleep(1000);
        check(this.t.fromServer(() -> this.g.space.at(other)).distanceTo(was) > 0.2, "the planets stand still");
        this.t.onServer(() -> this.civ(this.a).course = other.id);
        this.flyTo(ship, this.a, () -> this.g.space.at(other), () -> ship.level() == this.g.level());
        this.t.waitFor("GalA's game to be on the other planet", () -> this.a.dimension().equals(GROUND));
        check(this.t.fromServer(() -> this.g.on(this.p(this.a))) == other, "landed at " + this.t.fromServer(() -> this.p(this.a).position()) + " instead of " + other.center());
        check(this.t.fromServer(() -> Rig.under(this.p(this.a)) == ship && Rig.all().stream().filter(r -> r.type == RigType.FIGHTER).count() == 1), "the ship was lost or doubled");
        check(this.t.fromServer(() -> ship.velocity.length() < 1.3 && ship.position().y > other.center().y), "came in too fast or too low");
        this.t.waitFor("the other sky to be there", () -> ship.holds() == 0);
        this.launch(ship, this.a);
        check(this.t.fromServer(() -> this.g.space.near(ship.position(), 50)) == other, "should be next to the planet they left");
    }

    private void crew() {
        this.in(this.a, this.b);
        Rig ship = this.ship(RigType.DROPSHIP, this.a, this.b);
        this.launch(ship, this.a);
        this.t.waitFor("SpaceB's game to be in space", () -> this.b.dimension().equals(SPACE));
        check(this.t.fromServer(() -> ship.pilot() == this.p(this.a) && ship.players().equals(List.of(this.p(this.a), this.p(this.b)))), "not everyone came along");
        check(this.b.vehicle() >= 0 && this.b.vehicle() != this.a.vehicle(), "the passenger's game doesn't know their seat");
        // the pilot goes: the passenger flies on, and takes the ship along when they go too
        this.t.onServer(() -> SubServers.toLobby(this.p(this.a)));
        this.t.waitFor("SpaceB to take over", () -> ship.pilot() == this.p(this.b));
        check(this.t.fromServer(() -> this.civ(this.a).flying) == null, "the ship was stored with who left");
        Planet back = this.home(this.b);
        this.flyTo(ship, this.b, () -> this.g.space.at(back), () -> ship.level() == this.g.level());
        check(this.t.fromServer(() -> this.g.on(this.p(this.b))) == back, "SpaceB isn't home");
        this.t.onServer(() -> SubServers.join(this.p(this.a), NAME));
        this.t.waitFor("SpaceA to be home, not in space", () -> this.g.on(this.p(this.a)) == this.home(this.a));
    }

    private void refused() {
        this.in(this.a, this.b);
        Planet other = this.home(this.b);
        this.t.onServer(() -> this.civ(this.b).shield = 72000);
        Rig ship = this.ship(RigType.FIGHTER, this.a);
        this.launch(ship, this.a);
        this.flyTo(ship, this.a, () -> this.g.space.at(other), () -> this.a.overlays().stream().anyMatch(s -> s.contains("is shielded")));
        sleep(500);
        check(this.t.fromServer(() -> ship.level() == this.g.space.level() && Rig.under(this.p(this.a)) == ship), "got through the shield");
        check(this.t.fromServer(() -> ship.middle().distanceTo(this.g.space.at(other)) > this.g.space.radius(other)), "inside the planet");
        // a friend may land
        this.t.onServer(() -> this.civ(this.b).friends.add(this.a.uuid()));
        try {
            this.flyTo(ship, this.a, () -> this.g.space.at(other), () -> ship.level() == this.g.level());
            check(this.t.fromServer(() -> this.g.on(this.p(this.a))) == other, "a friend landed somewhere else");
            // no longer welcome: the ship is put out, not left there
            this.t.onServer(() -> this.civ(this.b).friends.clear());
            this.t.waitFor("the ship to be sent back to space", () -> ship.level() == this.g.space.level() && Rig.under(this.p(this.a)) == ship);
        } finally {
            this.t.onServer(() -> {
                this.civ(this.b).friends.clear();
                this.civ(this.b).shield = 0;
            });
        }
    }

    private void logsOut() {
        this.in(this.a, this.b);
        Rig ship = this.ship(RigType.DROPSHIP, this.a, this.b);
        this.launch(ship, this.a);
        this.t.waitFor("SpaceB's game to be in space", () -> this.b.dimension().equals(SPACE));
        // the passenger leaves: the ship flies on, and they wake up at home
        this.t.leave(this.b);
        check(this.t.fromServer(() -> ship.pilot() == this.p(this.a) && ship.players().size() == 1), "the ship isn't as it should be");
        this.b = this.t.join("SpaceB");
        this.t.onServer(() -> SubServers.join(this.p(this.b), NAME));
        this.t.waitFor("SpaceB to be home", () -> this.g.on(this.p(this.b)) == this.home(this.b));
        // the pilot leaves: their ship goes along and comes back with them
        float fuel = this.t.fromServer(() -> {
            ship.fuel = 61;
            return ship.fuel;
        });
        this.t.leave(this.a);
        check(this.t.fromServer(() -> Rig.all().stream().noneMatch(r -> r.type == RigType.DROPSHIP)), "the ship stayed behind");
        sleep(500);
        this.a = this.t.join("SpaceA");
        this.t.onServer(() -> SubServers.join(this.p(this.a), NAME));
        this.t.waitFor("SpaceA to be back in the ship", () -> Rig.under(this.p(this.a)) != null && this.a.dimension().equals(SPACE));
        sleep(500);
        check(this.t.fromServer(() -> Rig.under(this.p(this.a)).fuel) == fuel && this.t.fromServer(() -> Rig.all().stream().filter(r -> r.type == RigType.DROPSHIP).count()) == 1, "it came back with other fuel, or twice");
    }

    private void onFoot() {
        this.in(this.a);
        Rig ship = this.ship(RigType.FIGHTER, this.a);
        this.launch(ship, this.a);
        this.t.onServer(ship::remove);
        this.t.waitFor("SpaceA to be told what to do", () -> this.a.overlays().stream().anyMatch(s -> s.contains("floating in space")));
        this.t.waitFor("SpaceA to be brought home", () -> this.g.on(this.p(this.a)) == this.home(this.a));
        check(this.t.fromServer(() -> this.p(this.a).isAlive() && this.p(this.a).getHealth() < 20), "it should hurt, but not kill");
        check(this.a.wasTold("without a ship"), "nobody told them why");
    }
}
