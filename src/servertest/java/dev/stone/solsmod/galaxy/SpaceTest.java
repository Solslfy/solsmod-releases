package dev.stone.solsmod.galaxy;

import static dev.stone.solsmod.servertest.ServerTests.check;
import static dev.stone.solsmod.servertest.ServerTests.sleep;

import dev.stone.solsmod.servertest.ServerTests;
import dev.stone.solsmod.servertest.TestClient;
import dev.stone.solsmod.sub.SubServers;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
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
        tests.put("space: quitting the game in a ship", t -> new SpaceTest(t).quits());
        tests.put("space: on foot", t -> new SpaceTest(t).onFoot());
        tests.put("space: the sun burns", t -> new SpaceTest(t).sun());
        tests.put("space: an empty ship comes home", t -> new SpaceTest(t).emptyShip());
        tests.put("space: ships from before, between the planets", t -> new SpaceTest(t).oldShips());
        tests.put("space: a buggy that falls off", t -> new SpaceTest(t).buggy());
        tests.put("space: the first rocket", t -> new SpaceTest(t).rocket());
        tests.put("space: better engines", t -> new SpaceTest(t).engines());
        tests.put("space: a station of your own", t -> new SpaceTest(t).station());
        tests.put("space: nuclear things stay on their planet", t -> new SpaceTest(t).fallout());
        tests.put("space: to an alien planet and back", t -> new SpaceTest(t).alienPlanet());
        tests.put("space: raiders and soldiers stay behind", t -> new SpaceTest(t).leftBehind());
        tests.put("space: an alien planet in a collision", t -> new SpaceTest(t).alienCollision());
        tests.put("space: the map", t -> new SpaceTest(t).map());
        tests.put("space: two planets collide", t -> new SpaceTest(t).collide());
        tests.put("space: a thruster pushes a planet away", t -> new SpaceTest(t).thruster());
        tests.put("space: meteors leave every build alone", t -> new SpaceTest(t).builds());
        tests.put("space: starting over takes the ships in space", t -> new SpaceTest(t).startsOver());
        tests.put("space: a rocket goes on up when its pilot is back", t -> new SpaceTest(t).climbsOn());
        tests.put("space: a jump that was cut off", t -> new SpaceTest(t).cutOff());
        tests.put("space: the pilot leaves at the edge of the sky", t -> new SpaceTest(t).edge());
        tests.put("space: a restart", t -> new SpaceTest(t).restart());
        tests.put("space: a crash", t -> new SpaceTest(t).crash());
        tests.put("space: a crash with two in a ship", t -> new SpaceTest(t).crashWithTwo());
        tests.put("space: fifty planets", t -> new SpaceTest(t).crowded());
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
            this.t.onServer(() -> {
                if (this.civ(c) != null) {
                    this.civ(c).flying = null; // what an earlier test left behind
                }
                SubServers.join(this.p(c), NAME);
            });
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
            check(System.currentTimeMillis() < until, pilot.name + " didn't get there in a minute and a half: " + this.t.fromServer(() -> ship.position() + " in " + ship.level().dimension().identifier() + ", the goal is at " + to.get() + ", " + this.state(ship, pilot)));
            Vec3 way = this.t.fromServer(() -> to.get().subtract(this.p(pilot).getEyePosition()));
            pilot.look((float) Math.toDegrees(Math.atan2(-way.x, way.z)), (float) Math.toDegrees(-Math.atan2(way.y, way.horizontalDistance())));
            pilot.keys(FORWARD);
            sleep(100);
        }
        pilot.keys(Input.EMPTY);
    }

    /** What can hold a ship where it is, for what a failed test says. */
    private String state(Rig ship, TestClient pilot) {
        ServerPlayer p = this.p(pilot);
        return "pilot " + ship.pilot() + ", keys " + p.getLastClientInput() + ", looks " + p.getLookAngle() + ", held " + ship.holds() + ", fuel " + ship.fuel + ", speed " + ship.velocity
            + ", its chunk " + (ship.level().isPositionEntityTicking(ship.root.blockPosition()) ? "runs" : "stands still") + (Rig.all().contains(ship) ? "" : ", forgotten") + (ship.root.isRemoved() ? ", gone" : "")
            + (Rig.under(p) == ship ? "" : ", they sit in " + Rig.under(p)) + this.g.planets().stream().filter(x -> this.g.space.at(x).distanceTo(ship.middle()) < 90)
                .map(x -> ", near " + x.name + " at " + this.g.space.at(x) + " (" + this.g.space.refuse(ship, x) + ")").collect(java.util.stream.Collectors.joining());
    }

    /**
     * What's on their screen for this ball: in the direction it really is, and as big as it would be from there. `at` is
     * null for a planet.
     */
    private void looksRight(TestClient c, String key, Vec3 at, double radius) {
        int[] ids = this.t.fromServer(() -> this.g.space.view(this.p(c)).ids(key));
        check(ids.length > 0, "nothing is drawn for " + key);
        Vec3[] now = this.t.fromServer(() -> new Vec3[]{this.p(c).getEyePosition(), at != null ? at : this.g.space.at(this.g.planet(Integer.parseInt(key)))});
        boolean real = this.t.fromServer(() -> this.g.space.view(this.p(c)).real(key));
        TestClient.BlockDisplay cube = c.blockDisplay(ids[0]); // (the middle one)
        check(cube != null, key + " never came to the player");
        check(real != c.ridingOnMe().contains(ids[0]), key + (real ? " should have its place in the world" : " should go along with the player"));
        org.joml.Vector3f middle = new org.joml.Vector3f(cube.scale()).mul(0.5F).rotate(cube.turn()).add(cube.move());
        Vec3 seen = new Vec3(middle.x, middle.y, middle.z).add(real ? cube.pos().subtract(now[0]) : new Vec3(0, 0.18, 0));
        Vec3 way = now[1].subtract(now[0]);
        double off = Math.toDegrees(Math.acos(Math.clamp(seen.normalize().dot(way.normalize()), -1, 1)));
        check(off < 4, key + " is drawn " + off + " degrees away from where it is");
        double size = cube.scale().x() / 2 / 0.6 / seen.length();
        check(Math.abs(size / (radius / way.length()) - 1) < 0.2, key + " looks " + size + " big instead of " + radius / way.length());
        check(seen.length() < 160, key + " is drawn " + seen.length() + " away: too far for the game to show it");
    }

    /** The names of what goes along with them hang over what they belong to, wherever they look, and can be read from where they are. */
    private void namesRight(TestClient c) {
        int names = 0;
        for (Planet planet : this.t.fromServer(() -> List.copyOf(this.g.planets()))) {
            for (String key : List.of(planet.id + "", planet.id + "s")) {
                int id = this.t.fromServer(() -> { // (-1: it's drawn under the other key, or has no name)
                    SkyView view = this.g.space.view(this.p(c));
                    return view.label(key) < 0 || view.real(key) ? -1 : view.label(key);
                });
                TestClient.TextLook look = id < 0 ? null : c.textLook(id);
                if (look == null) {
                    continue;
                }
                names++;
                Vec3 way = this.t.fromServer(() -> this.g.space.at(planet).subtract(this.p(c).getEyePosition()));
                check(!look.billboard(), "the name of " + planet.name + " hangs at the same spot of the screen wherever they look");
                Vec3 at = new Vec3(look.move().x(), look.move().y() + 0.18, look.move().z()).normalize();
                double side = Math.toDegrees(Math.abs(Math.atan2(at.x, at.z) - Math.atan2(way.x, way.z)));
                check(Math.min(side, 360 - side) < 4 && at.y > way.normalize().y, "the name of " + planet.name + " hangs " + side + " degrees next to it");
                org.joml.Vector3f front = new org.joml.Vector3f(0, 0, 1).rotate(look.turn());
                check(-at.dot(new Vec3(front.x, front.y, front.z)) > 0.99, "the name of " + planet.name + " isn't turned towards them");
            }
        }
        check(names > 0, "no planet far away has its name over it");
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
        this.looksRight(this.a, "sun", Orbit.SUN, SolarSystem.SUN_RADIUS);
        this.looksRight(this.a, other.id + "", null, this.g.space.radius(other));
        this.looksRight(this.a, home.id + "", null, this.g.space.radius(home));
        this.namesRight(this.a);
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
        // one that's always on keeps them out too, and says so
        this.t.onServer(() -> {
            this.civ(this.b).shield = 0;
            this.civ(this.b).forever = true;
        });
        try {
            this.flyTo(ship, this.a, () -> this.g.space.at(other), () -> this.a.overlays().stream().anyMatch(s -> s.contains("is always shielded")));
            check(this.t.fromServer(() -> ship.level() == this.g.space.level()), "got through a shield that's always on");
        } finally {
            this.t.onServer(() -> {
                this.civ(this.b).forever = false;
                this.civ(this.b).shield = 72000;
            });
        }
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
        check(this.t.fromServer(() -> Rig.all().stream().noneMatch(r -> r.type == RigType.DROPSHIP)), "the ship stayed behind: " + this.t.fromServer(() -> Rig.all().stream().map(r -> r.type + (r == ship ? " (it)" : "") + " at " + r.position() + " in " + r.root.level().dimension().identifier() + (r.root.isRemoved() ? " removed" : "")).toList()));
        sleep(500);
        this.a = this.t.join("SpaceA");
        this.t.onServer(() -> SubServers.join(this.p(this.a), NAME));
        this.t.waitFor("SpaceA to be back in the ship", () -> Rig.under(this.p(this.a)) != null && this.a.dimension().equals(SPACE));
        sleep(500);
        check(this.t.fromServer(() -> Rig.under(this.p(this.a)).fuel) == fuel && this.t.fromServer(() -> Rig.all().stream().filter(r -> r.type == RigType.DROPSHIP).count()) == 1, "it came back with other fuel, or twice");
    }

    private static final java.util.concurrent.atomic.AtomicInteger ELSEWHERE = new java.util.concurrent.atomic.AtomicInteger();

    /**
     * When a player's game closes the connection, Fabric says so on the network's thread. Taking their ship out of the
     * world there broke the world's list of entities now and then: the player was never removed, and couldn't join any more.
     */
    private void quits() {
        this.in(this.a);
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents.ENTITY_UNLOAD.register((e, level) -> {
            if (!level.getServer().isSameThread()) {
                ELSEWHERE.incrementAndGet();
            }
        });
        for (int i = 0; i < 3; i++) {
            Rig ship = this.ship(RigType.FIGHTER, this.a);
            this.t.leave(this.a);
            check(ship.root.isRemoved(), "the ship stayed behind");
            check(ELSEWHERE.get() == 0, ELSEWHERE.get() + " entities were taken out of the world by another thread");
            this.a = this.t.join("SpaceA");
            this.in(this.a);
        }
    }

    private void onFoot() {
        this.in(this.a);
        Rig ship = this.ship(RigType.FIGHTER, this.a);
        this.launch(ship, this.a);
        this.t.onServer(ship::remove);
        this.t.waitFor("SpaceA to be told what to do", () -> this.a.overlays().stream().anyMatch(s -> s.contains("floating in space")));
        this.t.waitFor("SpaceA to be brought home", () -> this.g.on(this.p(this.a)) == this.home(this.a));
        check(this.t.fromServer(() -> this.p(this.a).isAlive() && this.p(this.a).getHealth() < 20), "it should hurt, but not kill");
        this.t.waitFor("someone to tell them why", () -> this.a.wasTold("without a ship"));
    }

    /** Puts a ship with everyone in it somewhere else in space. */
    private void fly(Rig ship, Vec3 to) {
        this.t.onServer(() -> ship.travel(this.g.space.level(), to, Vec3.ZERO, 0, 0));
        this.t.waitFor("the ship to be there", () -> ship.holds() == 0);
    }

    private void sun() {
        this.in(this.a);
        Rig ship = this.ship(RigType.FIGHTER, this.a);
        this.launch(ship, this.a);
        this.fly(ship, Orbit.SUN.add(SolarSystem.WARM - 4, 0, 0));
        this.t.waitFor("a warning", () -> this.a.overlays().stream().anyMatch(s -> s.contains("getting hot")));
        check(this.t.fromServer(() -> ship.health) == RigType.FIGHTER.health, "a warning shouldn't hurt yet");
        this.t.onServer(() -> ship.moveTo(Orbit.SUN.add(SolarSystem.HOT - 12, 0, 0)));
        this.t.waitFor("the ship to melt", () -> this.a.overlays().stream().anyMatch(s -> s.contains("melting")) && ship.health < RigType.FIGHTER.health);
        this.t.waitFor("the ship to be gone", () -> ship.root.isRemoved());
        this.t.waitFor("SpaceA to burn", () -> this.p(this.a).getHealth() < 20);
        this.t.waitFor("SpaceA to be home, or dead and home after that", () -> {
            if (this.p(this.a).isDeadOrDying()) {
                this.a.respawn();
            }
            return this.p(this.a).isAlive() && this.g.on(this.p(this.a)) == this.home(this.a);
        });
    }

    private long ships(RigType type) {
        return this.t.fromServer(() -> Rig.all().stream().filter(r -> r.type == type && Galaxy.around(r.root.level()) == this.g).count());
    }

    /** Whoever flew it is gone: it waits for them at home. */
    private void emptyShip() {
        this.in(this.a);
        Rig ship = this.ship(RigType.FIGHTER, this.a);
        this.launch(ship, this.a);
        this.t.onServer(() -> {
            ship.fuel = 44;
            this.p(this.a).stopRiding();
            this.p(this.a).kill(this.p(this.a).level());
        });
        this.t.waitFor("SpaceA to die", () -> this.p(this.a).isDeadOrDying());
        this.a.respawn();
        this.t.waitFor("SpaceA to wake up at home", () -> this.p(this.a).isAlive() && this.g.on(this.p(this.a)) == this.home(this.a));
        this.t.waitFor("the ship to be home too", () -> this.ships(RigType.FIGHTER) == 1 && this.g.on(this.one(RigType.FIGHTER).root) == this.home(this.a));
        check(this.t.fromServer(() -> this.one(RigType.FIGHTER).fuel) == 44 && this.a.wasTold("came home by itself"), "it came back with other fuel, or without a word");
        check(this.t.fromServer(() -> this.one(RigType.FIGHTER).position().distanceTo(Vec3.atCenterOf(this.home(this.a).spawn()))) < 60, "it came back far from the house");
        // its copy out there, if the game saved one, is an old one
        this.t.onServer(() -> {
            net.minecraft.nbt.CompoundTag old = this.one(RigType.FIGHTER).state();
            old.putInt("trips", old.getIntOr("trips", 0) - 1);
            Rig copy = Rig.place(this.g.level(), RigType.FIGHTER, this.p(this.a).position().add(0, 9, 0), 0, this.a.uuid(), old);
            Rig.unloaded(copy.root);
            Rig.loaded(copy.root, this.g.level());
        });
        sleep(500);
        check(this.ships(RigType.FIGHTER) == 1, "an old copy of the ship stayed");
    }

    private int boxOf(Rig r) {
        return this.t.fromServer(() -> r.level().getEntitiesOfClass(net.minecraft.world.entity.Interaction.class, r.bounds(r.position()).inflate(1), e -> Rig.of(e) == r)
            .stream().findFirst().map(Entity::getId).orElse(-1));
    }

    private void hold(TestClient c, net.minecraft.world.item.ItemStack s) {
        this.t.onServer(() -> this.p(c).getInventory().setItem(0, s));
        c.selectSlot(0);
        sleep(300);
    }

    private int has(TestClient c, Gear gear) {
        return this.t.fromServer(() -> {
            int n = 0;
            for (int i = 0; i < 36; i++) {
                n += Gear.of(this.p(c).getInventory().getItem(i)) == gear ? 1 : 0;
            }
            return n;
        });
    }

    /** Clicks something in the workshop with all it costs in their pockets. */
    private void builds(TestClient c, Gear gear) {
        this.t.onServer(() -> {
            this.p(c).getInventory().clearContent();
            for (Cost x : gear.cost) {
                for (int left = x.count(); left > 0; left -= 64) {
                    Gear.give(this.p(c), x.stack().copyWithCount(Math.min(64, left)));
                }
            }
        });
        c.command("galaxy");
        this.t.waitFor("the menu", () -> this.p(c).containerMenu instanceof GalaxyMenu m && c.menu() == m.containerId);
        c.clickMenu(GalaxyMenu.slot(gear));
        sleep(400);
        this.t.onServer(() -> this.p(c).closeContainer());
    }

    /** Flat ground with nothing above it where they stand. */
    private BlockPos field(TestClient c) {
        return this.t.fromServer(() -> {
            BlockPos at = this.p(c).blockPosition();
            for (BlockPos pos : BlockPos.betweenClosed(at.offset(-6, -1, -6), at.offset(6, 45, 6))) {
                this.g.level().setBlock(pos, pos.getY() < at.getY() ? net.minecraft.world.level.block.Blocks.STONE.defaultBlockState() : net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 2);
            }
            return at;
        });
    }

    /** From nothing to space, like a player: workshop, launch pad, countdown, the flight up, around and back by parachute. */
    private void rocket() {
        this.in(this.a);
        Planet home = this.home(this.a);
        this.t.onServer(() -> {
            this.civ(this.a).age = Age.SPACE;
            this.civ(this.a).program = false;
        });
        this.builds(this.a, Gear.FIGHTER);
        check(this.has(this.a, Gear.FIGHTER) == 0, "built a ship before ever being in space");
        this.builds(this.a, Gear.STATION);
        check(this.has(this.a, Gear.STATION) == 0, "built a station before ever being in space");
        this.builds(this.a, Gear.PAD);
        check(this.has(this.a, Gear.PAD) == 1, "couldn't build a launch pad");
        this.builds(this.a, Gear.EXPLORER);
        check(this.has(this.a, Gear.EXPLORER) == 1, "couldn't build the rocket");
        BlockPos at = this.field(this.a);
        this.hold(this.a, Gear.EXPLORER.stack());
        this.a.useOn(at.offset(3, -1, 0), false);
        this.t.waitFor("the rocket to need a launch pad", () -> this.a.wasTold("It needs a Launch Pad"));
        this.hold(this.a, Gear.PAD.stack());
        this.a.useOn(at.offset(3, -1, 0), false);
        this.t.waitFor("a launch pad", () -> this.one(RigType.PAD) != null);
        this.hold(this.a, Gear.EXPLORER.stack());
        this.a.useOn(this.boxOf(this.one(RigType.PAD)), false);
        this.t.waitFor("the rocket on it", () -> this.one(RigType.EXPLORER) != null);
        Rig rocket = this.one(RigType.EXPLORER);
        check(this.t.fromServer(() -> rocket.position().distanceTo(this.one(RigType.PAD).position())) < 0.5, "it isn't on the pad");
        this.t.onServer(() -> this.p(this.a).getInventory().clearContent());
        sleep(200);
        this.a.useOn(this.boxOf(rocket), false);
        this.t.waitFor("SpaceA to be in it", () -> Rig.under(this.p(this.a)) == rocket);
        // out again before it's too late, and nothing takes off without them
        Input jump = new Input(false, false, false, false, true, false, false);
        Input sneak = new Input(false, false, false, false, false, true, false);
        this.a.keys(jump);
        this.t.waitFor("the countdown", () -> rocket.more.getIntOr("stage", 0) == 1);
        this.a.keys(Input.EMPTY);
        sleep(1200);
        this.a.keys(sneak);
        this.t.waitFor("SpaceA to get out", () -> Rig.under(this.p(this.a)) == null);
        this.a.keys(Input.EMPTY);
        this.t.waitFor("the countdown to stop", () -> rocket.more.getIntOr("stage", 0) == 0);
        sleep(300);
        this.t.onServer(() -> this.p(this.a).teleportTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5));
        this.a.useOn(this.boxOf(rocket), false);
        this.t.waitFor("SpaceA to be in it again", () -> Rig.under(this.p(this.a)) == rocket);
        double ground = this.t.fromServer(() -> rocket.position().y);
        this.a.keys(jump);
        this.t.waitFor("the second countdown", () -> rocket.more.getIntOr("stage", 0) == 1);
        this.a.keys(Input.EMPTY);
        this.t.waitFor("lift-off", () -> rocket.position().y > ground + 5);
        this.a.keys(sneak);
        sleep(300);
        this.a.keys(Input.EMPTY);
        check(this.t.fromServer(() -> Rig.under(this.p(this.a))) == rocket, "got out in the air");
        this.t.waitFor("the first stage to drop", () -> SpaceProgram.capsule(rocket));
        check(this.a.vehicle() == this.t.fromServer(() -> rocket.root.getId()), "their game lost the rocket");
        this.t.waitFor("space", () -> rocket.level() == this.g.space.level() && rocket.holds() == 0);
        this.t.waitFor("their game to be there", () -> this.a.dimension().equals(SPACE));
        check(this.t.fromServer(() -> this.civ(this.a).program) && this.a.wasTold("made their first flight"), "that wasn't their first flight");
        // it can't get away from its planet
        this.a.look(90, 0);
        this.a.keys(FORWARD);
        this.t.waitFor("the end of its reach", () -> this.a.overlays().stream().anyMatch(s -> s.contains("can't get further")));
        sleep(3000);
        this.a.keys(Input.EMPTY);
        check(this.t.fromServer(() -> rocket.middle().distanceTo(this.g.space.at(home)) - this.g.space.radius(home)) < 75, "it got too far");
        // logging out up there and back
        this.t.leave(this.a);
        this.a = this.t.join("SpaceA");
        this.t.onServer(() -> SubServers.join(this.p(this.a), NAME));
        this.t.waitFor("SpaceA to be back in the rocket", () -> Rig.under(this.p(this.a)) != null && this.a.dimension().equals(SPACE) && Rig.under(this.p(this.a)).holds() == 0);
        Rig back = this.one(RigType.EXPLORER);
        check(SpaceProgram.capsule(back), "it grew its first stage back");
        this.flyTo(back, this.a, () -> this.g.space.at(home), () -> back.level() == this.g.level());
        this.t.waitFor("the parachute", () -> back.more.getIntOr("stage", 0) == 4);
        this.t.waitFor("a safe landing", () -> back.more.getIntOr("stage", 0) == 0);
        check(this.t.fromServer(() -> this.p(this.a).getHealth()) == 20 && this.t.fromServer(() -> this.g.on(back.root)) == home, "that landing hurt, or was somewhere else");
        double off = this.t.fromServer(() -> back.position().subtract(this.one(RigType.PAD).position()).horizontalDistance());
        check(off < 12, "came down " + off + " from the pad");
        this.t.waitFor("SpaceA's game to be home", () -> this.a.dimension().equals(GROUND));
        this.a.keys(sneak);
        this.t.waitFor("SpaceA to get out after landing", () -> Rig.under(this.p(this.a)) == null);
        // packed up and on the pad it's a whole rocket again
        this.a.useOn(this.boxOf(back), true);
        this.t.waitFor("the rocket to be packed up", () -> this.has(this.a, Gear.EXPLORER) == 1 && this.one(RigType.EXPLORER) == null);
        this.a.keys(Input.EMPTY);
        this.t.onServer(() -> this.p(this.a).teleportTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5));
        sleep(500);
        this.a.useOn(this.boxOf(this.one(RigType.PAD)), false);
        this.t.waitFor("the rocket to stand again", () -> this.one(RigType.EXPLORER) != null);
        check(this.t.fromServer(() -> !SpaceProgram.capsule(this.one(RigType.EXPLORER)) && this.one(RigType.EXPLORER).more.isEmpty()), "it isn't whole again");
        // and now ships
        this.builds(this.a, Gear.FIGHTER);
        check(this.has(this.a, Gear.FIGHTER) == 1, "still can't build a ship");
    }

    private void engines() {
        this.in(this.a, this.b);
        Rig ship = this.ship(RigType.FIGHTER, this.a);
        this.t.onServer(() -> {
            this.p(this.a).stopRiding();
            this.g.toHome(this.p(this.a), this.civ(this.a)); // (first: the field is made where they are)
            ship.moveTo(Vec3.atBottomCenterOf(this.field(this.a).offset(3, 0, 0)));
        });
        sleep(500);
        this.t.onServer(() -> ship.moveTo(this.p(this.a).position().add(3, 0.5, 0)));
        for (Gear engine : List.of(Gear.ION_DRIVE, Gear.WARP_DRIVE)) {
            this.hold(this.a, engine.stack());
            this.a.useOn(this.boxOf(ship), false);
            this.t.waitFor("the " + engine.title, () -> engine == Gear.ION_DRIVE ? SpaceProgram.ion(ship) : SpaceProgram.warps(ship));
            check(this.has(this.a, engine) == 0, "the engine is still in the hand");
        }
        // they stay in it when it's packed up
        this.t.onServer(() -> this.p(this.a).getInventory().clearContent());
        this.a.keys(new Input(false, false, false, false, false, true, false));
        sleep(300);
        this.a.useOn(this.boxOf(ship), true);
        this.t.waitFor("the ship to be packed up", () -> this.has(this.a, Gear.FIGHTER) == 1);
        this.a.keys(Input.EMPTY);
        net.minecraft.nbt.CompoundTag packed = this.t.fromServer(() -> {
            for (int i = 0; i < 36; i++) {
                if (Gear.of(this.p(this.a).getInventory().getItem(i)) == Gear.FIGHTER) {
                    return Gear.state(this.p(this.a).getInventory().getItem(i));
                }
            }
            return null;
        });
        this.t.onServer(() -> this.p(this.a).getInventory().clearContent());
        Rig fast = this.ship(RigType.FIGHTER, this.a);
        this.t.onServer(() -> fast.more = packed.getCompoundOrEmpty("more").copy());
        this.launch(fast, this.a);
        Planet other = this.home(this.b);
        // a jump: chosen on the map
        this.a.command("galaxy map");
        this.t.waitFor("the map", () -> this.p(this.a).containerMenu instanceof GalaxyMenu m && this.a.menu() == m.containerId);
        int slot = this.t.fromServer(() -> ((GalaxyMenu) this.p(this.a).containerMenu).slotOf(other));
        this.a.clickMenu(slot, 1);
        this.t.waitFor("SpaceA to be next to the other planet", () -> fast.holds() == 0 && this.g.space.near(fast.middle(), 30) == other && fast.more.getIntOr("rest", 0) > 0);
        check(this.t.fromServer(() -> Rig.under(this.p(this.a))) == fast && this.t.fromServer(() -> fast.fuel) < 85, "lost the ship, or the jump was free");
        this.t.onServer(() -> SpaceProgram.warp(this.p(this.a), this.g, this.home(this.a)));
        this.t.waitFor("the engine to rest", () -> this.a.wasTold("cool down"));
        // in a straight line, away from everything
        this.fly(fast, new Vec3(0, 230, 200));
        this.a.look(90, 0);
        this.a.keys(FORWARD);
        sleep(3000);
        double quick = this.t.fromServer(() -> fast.velocity.length());
        this.t.onServer(() -> fast.more.remove("ion"));
        sleep(2500);
        double plain = this.t.fromServer(() -> fast.velocity.length());
        this.a.keys(Input.EMPTY);
        check(quick > plain * 1.4, "with the Ion Drive " + quick + ", without it " + plain);
    }

    /** Built from the ship, landed on, slept on, and nobody else's to break. */
    private void station() {
        this.in(this.a, this.b);
        this.t.onServer(() -> {
            this.g.space.forget(this.a.uuid());
            this.civ(this.a).friends.clear();
        });
        Rig ship = this.ship(RigType.DROPSHIP, this.a, this.b);
        this.launch(ship, this.a);
        this.t.onServer(() -> ship.fuel = 50);
        this.fly(ship, new Vec3(0, 190, 260));
        this.hold(this.a, Gear.STATION.stack());
        this.a.look(0, 0);
        sleep(200);
        this.a.use();
        this.t.waitFor("the station", () -> this.g.space.orbital(this.a.uuid()) != null);
        check(this.has(this.a, Gear.STATION) == 0 && this.t.fromServer(() -> Rig.under(this.p(this.a))) == ship, "the kit wasn't used up, or they fell out of the ship");
        Orbital o = this.t.fromServer(() -> this.g.space.orbital(this.a.uuid()));
        this.t.waitFor("SpaceA's game to see the deck", () -> this.a.blockInWorld(o.at, this.g.space.level()).is(net.minecraft.world.level.block.Blocks.STONE) || !this.a.blockInWorld(o.at, this.g.space.level()).isAir());
        // a second one isn't possible
        this.hold(this.a, Gear.STATION.stack());
        this.a.use();
        this.t.waitFor("one station only", () -> this.a.wasTold("already have a station"));
        this.t.onServer(() -> this.p(this.a).getInventory().clearContent());
        // down on the deck
        this.fly(ship, Vec3.atBottomCenterOf(o.at.above(3)));
        this.a.look(0, 90);
        this.a.keys(FORWARD);
        this.t.waitFor("the ship to stand on the deck", () -> ship.landed(0.6));
        this.a.keys(Input.EMPTY);
        this.t.waitFor("some fuel", () -> ship.fuel > 53);
        this.a.keys(new Input(false, false, false, false, false, true, false));
        this.b.keys(new Input(false, false, false, false, false, true, false));
        this.t.waitFor("both to get out", () -> ship.players().isEmpty());
        this.a.keys(Input.EMPTY);
        this.b.keys(Input.EMPTY);
        Vec3 door = this.t.fromServer(o::door);
        this.t.onServer(() -> {
            this.p(this.a).teleportTo(door.x, door.y, door.z);
            this.p(this.b).teleportTo(door.x + 1, door.y, door.z);
        });
        sleep(18000); // longer than anyone can float
        check(this.t.fromServer(() -> this.p(this.a).level() == this.g.space.level() && this.p(this.a).getY() < o.at.getY() + 1.6 && this.p(this.a).getHealth() == 20), "can't stand on the station");
        check(this.ships(RigType.DROPSHIP) == 1 && this.t.fromServer(() -> ship.root.level() == this.g.space.level() && !ship.root.isRemoved() && this.g.hangar.size() == 0), "the parked ship was taken away");
        // only its people build there
        BlockPos floor = this.t.fromServer(() -> BlockPos.containing(door).below());
        this.b.dig(floor, net.minecraft.core.Direction.UP);
        this.t.onServer(() -> this.p(this.b).gameMode.destroyBlock(floor));
        this.hold(this.b, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.STONE, 4));
        this.b.useOn(floor, true);
        sleep(500);
        check(this.t.fromServer(() -> !this.g.space.level().getBlockState(floor).isAir() && this.g.space.level().getBlockState(floor.above()).isAir()), "a stranger changed the station");
        this.hold(this.a, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.STONE, 4));
        this.a.useOn(floor.west(), true);
        this.t.waitFor("the owner to build", () -> this.g.space.level().getBlockState(floor.west().above()).is(net.minecraft.world.level.block.Blocks.STONE));
        this.leavesThings(o, BlockPos.containing(door));
        this.t.onServer(() -> check(!Orbital.mayBuild(this.g, this.p(this.a), o.at.offset(40, 0, 0)), "building anywhere in space is possible"));
        // off the edge
        this.t.onServer(() -> this.p(this.b).teleportTo(o.at.getX() + 14.5, o.at.getY() - 5, o.at.getZ() + 0.5));
        this.t.waitFor("SpaceB to be pulled back", () -> this.p(this.b).position().distanceTo(door) < 2);
        // its bed is a home
        BlockPos bed = o.at.offset(-2, 1, -13);
        this.t.onServer(() -> this.p(this.a).teleportTo(o.at.getX() + 0.5, o.at.getY() + 1, o.at.getZ() - 11.5));
        sleep(500);
        this.t.onServer(() -> this.p(this.a).getInventory().clearContent());
        this.a.useOn(bed, false);
        this.t.waitFor("the bed to be their spawn", () -> this.p(this.a).getRespawnConfig() != null);
        this.t.onServer(() -> this.p(this.a).kill(this.p(this.a).level()));
        this.t.waitFor("SpaceA to die", () -> this.p(this.a).isDeadOrDying());
        this.a.respawn();
        this.t.waitFor("SpaceA to wake up on the station", () -> this.p(this.a).isAlive() && this.p(this.a).level() == this.g.space.level() && o.holds(this.p(this.a).position()));
        // saved, and made again when a crash lost its blocks
        this.t.onServer(() -> {
            Orbital again = Orbital.load(o.save());
            check(again.at.equals(o.at) && again.owner.equals(o.owner), "it isn't saved right");
        });
        // logging out and in on it
        this.t.command("solsmod-sub lobby off");
        try {
            this.t.leave(this.a);
            this.a = this.t.join("SpaceA");
            sleep(1500);
            check(this.t.fromServer(() -> this.p(this.a).level() == this.g.space.level() && o.holds(this.p(this.a).position())), "SpaceA isn't on the station any more");
        } finally {
            this.t.command("solsmod-sub lobby on");
        }
        // nobody is stuck there without a ship
        this.t.onServer(() -> this.p(this.b).getInventory().setItem(5, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.DIAMOND, 3)));
        this.b.command("galaxy stuck");
        this.t.waitFor("SpaceB to be home", () -> this.g.on(this.p(this.b)) == this.home(this.b) && this.p(this.b).isAlive() && this.p(this.b).getInventory().getItem(5).getCount() == 3);
        this.t.onServer(() -> {
            this.g.space.forget(this.a.uuid());
            check(this.g.space.level().getBlockState(o.at).isAir() && this.g.space.level().getBlockState(bed).isAir(), "its blocks are still there after starting over");
        });
    }

    private void map() {
        this.in(this.a, this.b);
        this.a.command("galaxy map");
        this.t.waitFor("the map", () -> this.p(this.a).containerMenu instanceof GalaxyMenu m && this.a.menu() == m.containerId);
        java.util.function.Supplier<List<Planet>> shown = () -> this.t.fromServer(() -> {
            GalaxyMenu m = (GalaxyMenu) this.p(this.a).containerMenu;
            return this.g.planets().stream().filter(p -> m.slotOf(p) >= 0).sorted(java.util.Comparator.comparingInt(m::slotOf)).toList();
        });
        List<Planet> order = shown.get();
        check(order.size() == this.t.fromServer(() -> this.g.planets().stream().filter(p -> !p.destroyed).count()), "not every planet is on the map");
        for (int i = 1; i < order.size(); i++) {
            check(this.g.space.orbit(order.get(i - 1)).ring() <= this.g.space.orbit(order.get(i)).ring(), "the map isn't in order of the orbits");
        }
        this.a.clickMenu(GalaxyMenu.ORDER);
        // (their own planet can be the first one in both orders: wait for the button to say so)
        this.t.waitFor("the other order", () -> this.p(this.a).containerMenu.getSlot(GalaxyMenu.ORDER).getItem().getHoverName().getString().equals("The closest first"));
        this.t.waitFor("the closest first", () -> ((GalaxyMenu) this.p(this.a).containerMenu).slotOf(this.home(this.a)) == 0);
        int slot = this.t.fromServer(() -> ((GalaxyMenu) this.p(this.a).containerMenu).slotOf(this.g.home(this.civ(this.b))));
        this.a.clickMenu(slot);
        this.t.waitFor("a course", () -> this.civ(this.a).course == this.home(this.b).id);
        this.t.onServer(() -> this.p(this.a).closeContainer());
    }

    /** How big the other planet looks in their sky (its radius for every block it's away). */
    private double looms(TestClient c, Planet other) {
        int[] ids = this.t.fromServer(() -> this.g.space.sky(this.p(c)) == null ? new int[0] : this.g.space.sky(this.p(c)).ids(other.id + ""));
        TestClient.BlockDisplay cube = ids.length == 0 ? null : c.blockDisplay(ids[0]);
        if (cube == null) {
            return 0;
        }
        org.joml.Vector3f middle = new org.joml.Vector3f(cube.scale()).mul(0.5F).rotate(cube.turn()).add(cube.move());
        check(middle.y > 0, "it's drawn under the ground");
        return cube.scale().x() / 2 / 0.6 / middle.length();
    }

    /** From one tick to the next a planet never jumps, from the start of it until it's on its orbit again. */
    private void smooth(Planet p, long from, long to) {
        this.t.onServer(() -> {
            for (long clock = from; clock < to; clock++) {
                double step = this.g.space.at(p, clock).distanceTo(this.g.space.at(p, clock + 1));
                check(step < 2.5, p.name + " jumps " + step + " at " + (clock - from));
                check(this.g.space.at(p, clock).distanceTo(Orbit.SUN) > 150, p.name + " comes too close to the sun");
            }
        });
    }

    /** A stranger takes nothing from someone's station with an empty hand either, but can walk through its doors. */
    private void leavesThings(Orbital o, BlockPos at) {
        ServerLevel level = this.g.space.level();
        BlockPos pot = at.offset(1, 0, 1);
        BlockPos lectern = at.offset(-1, 0, 1);
        BlockPos gate = at.offset(-1, 0, -1);
        BlockPos under = at.offset(2, 0, 0);
        net.minecraft.world.entity.Entity[] made = this.t.fromServer(() -> {
            this.p(this.b).getInventory().clearContent();
            this.p(this.b).teleportTo(at.getX() + 0.5, at.getY(), at.getZ() + 0.5);
            level.setBlockAndUpdate(pot, net.minecraft.world.level.block.Blocks.POTTED_POPPY.defaultBlockState());
            level.setBlockAndUpdate(gate, net.minecraft.world.level.block.Blocks.OAK_FENCE_GATE.defaultBlockState());
            level.setBlockAndUpdate(lectern, net.minecraft.world.level.block.Blocks.LECTERN.defaultBlockState());
            net.minecraft.world.level.block.LecternBlock.tryPlaceBook(null, level, lectern, level.getBlockState(lectern), new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.WRITTEN_BOOK));
            var frame = new net.minecraft.world.entity.decoration.ItemFrame(level, under, net.minecraft.core.Direction.UP);
            frame.setItem(new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.DIAMOND));
            level.addFreshEntity(frame);
            var stand = new net.minecraft.world.entity.decoration.ArmorStand(level, at.getX() + 0.5, at.getY(), at.getZ() + 2.5);
            stand.setItemSlot(net.minecraft.world.entity.EquipmentSlot.CHEST, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.DIAMOND_CHESTPLATE));
            level.addFreshEntity(stand);
            var cart = net.minecraft.world.entity.EntityTypes.CHEST_MINECART.create(level, net.minecraft.world.entity.EntitySpawnReason.COMMAND);
            cart.snapTo(at.getX() + 0.5, at.getY(), at.getZ() - 1.5, 0, 0);
            level.addFreshEntity(cart);
            return new net.minecraft.world.entity.Entity[]{frame, stand, cart};
        });
        this.b.selectSlot(0);
        for (var e : made) {
            this.t.waitFor("SpaceB to see it", () -> this.b.sees(e.getId()));
        }
        List<String> taken = new java.util.ArrayList<>();
        this.b.attack(made[0].getId());
        sleep(500);
        this.b.useOn(made[1].getId(), false);
        sleep(500);
        this.b.useOn(made[2].getId(), false);
        sleep(500);
        check(this.b.disconnected() == null, "SpaceB was disconnected: " + this.b.disconnected());
        this.t.onServer(() -> {
            if (((net.minecraft.world.entity.decoration.ItemFrame) made[0]).getItem().isEmpty()) {
                taken.add("the picture in the item frame");
            }
            if (((net.minecraft.world.entity.LivingEntity) made[1]).getItemBySlot(net.minecraft.world.entity.EquipmentSlot.CHEST).isEmpty()) {
                taken.add("the armor stand's armor");
            }
            if (this.p(this.b).containerMenu != this.p(this.b).inventoryMenu) {
                taken.add("what's in the minecart");
            }
            this.p(this.b).closeContainer();
            this.p(this.b).getInventory().clearContent();
        });
        this.b.useOn(lectern, false);
        sleep(500);
        this.t.onServer(() -> {
            if (this.p(this.b).containerMenu != this.p(this.b).inventoryMenu) {
                taken.add("the lectern's book");
            }
            this.p(this.b).closeContainer();
        });
        this.b.useOn(pot, false);
        this.b.useOn(gate, false);
        sleep(500);
        this.t.onServer(() -> {
            if (!level.getBlockState(pot).is(net.minecraft.world.level.block.Blocks.POTTED_POPPY)) {
                taken.add("the flower");
            }
            check(level.getBlockState(gate).getValue(net.minecraft.world.level.block.FenceGateBlock.OPEN), "a visitor can't open a gate");
        });
        check(taken.isEmpty(), "a stranger could take " + taken);
        this.t.onServer(() -> {
            for (var e : made) {
                e.discard();
            }
            for (BlockPos pos : List.of(pot, lectern, gate)) {
                level.removeBlockEntity(pos);
                level.setBlock(pos, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), 18);
            }
        });
    }

    private void collide() {
        this.in(this.a, this.b);
        Planet pa = this.home(this.a);
        Planet pb = this.home(this.b);
        // not with someone who's new here
        this.t.onServer(() -> this.civ(this.b).shield = 5000);
        this.t.command("solsmod-sub galaxy " + NAME + " collisions start \"" + pa.name + "\" \"" + pb.name + "\"");
        check(this.t.fromServer(() -> !this.g.space.collision.coming(pa)), "a new player's planet can be hit");
        this.t.onServer(() -> this.civ(this.b).shield = 0);
        // what someone built in the wild, and a drill
        BlockPos hut = this.t.fromServer(() -> {
            for (int i = 0; i < 360; i += 15) {
                int x = pa.x() + (int) (Math.cos(Math.toRadians(i)) * 58);
                int z = pa.z() + (int) (Math.sin(Math.toRadians(i)) * 58);
                BlockPos at = new BlockPos(x, pa.shape().top(x - pa.x(), z - pa.z()) + 1, z);
                this.g.level().getChunk(x >> 4, z >> 4);
                if (this.g.space.collision.wild(pa, at.below(), 3)) {
                    for (BlockPos pos : BlockPos.betweenClosed(at, at.offset(3, 2, 3))) {
                        this.g.level().setBlockAndUpdate(pos, net.minecraft.world.level.block.Blocks.BRICKS.defaultBlockState());
                    }
                    check(!this.g.space.collision.wild(pa, at.offset(6, -1, 0), 3), "something built isn't noticed");
                    return at;
                }
            }
            throw new AssertionError("no wild place 58 blocks from the middle");
        });
        java.util.function.Supplier<Integer> house = () -> this.t.fromServer(() -> {
            int hash = 0;
            BlockPos at = pa.spawn();
            for (BlockPos pos : BlockPos.betweenClosed(at.offset(-30, -6, -30), at.offset(30, 12, 30))) {
                net.minecraft.world.level.block.state.BlockState s = this.g.level().getBlockState(pos);
                hash = hash * 31 + (s.is(net.minecraft.world.level.block.Blocks.MAGMA_BLOCK) || s.is(net.minecraft.world.level.block.Blocks.BLACKSTONE) || s.is(net.minecraft.world.level.block.Blocks.BASALT) ? 1 : 0);
            }
            return hash;
        });
        int before = house.get();
        int orbitA = pa.orbit;
        int orbitB = pb.orbit;
        this.a.packets.clear();
        long start = this.t.fromServer(() -> {
            String no = this.g.space.collision.start(pa, pb, 1200);
            check(no == null, "couldn't start: " + no);
            this.g.space.collision.craters.clear();
            return this.g.space.clock();
        });
        this.smooth(pa, start - 5, start + 1200);
        this.smooth(pb, start - 5, start + 1200);
        this.t.waitFor("everyone to hear about it", () -> this.a.wasTold("are going to collide in 1:00") && this.b.wasTold("They meet ") && this.a.packets.getOrDefault("ClientboundBossEventPacket", 0) > 0);
        this.t.waitFor("the other planet in the sky", () -> this.looms(this.a, pb) > 0);
        double small = this.looms(this.a, pb);
        // the server restarts halfway
        sleep(15000);
        this.t.onServer(() -> {
            Vec3 at = this.g.space.at(pa);
            this.g.save(true);
            this.g.space.collision.hide();
            Galaxy.open(this.t.server, NAME, this.g.seed);
            this.g = Galaxy.named(NAME);
            check(this.g.space.at(this.g.planet(pa.id)).distanceTo(at) < 0.01, "it's somewhere else after a restart");
            check(this.g.space.collision.coming(this.g.planet(pb.id)), "the collision was forgotten");
        });
        Planet na = this.g.planet(pa.id);
        Planet nb = this.g.planet(pb.id);
        this.t.waitFor("the last seconds", () -> this.g.space.clock() > start + 1150);
        double big = this.looms(this.a, nb);
        // (they stand on the side of their planet, not in its middle, so the other one is closer to them than the two middles are to each other)
        double real = this.t.fromServer(() -> this.g.space.radius(nb) / (this.g.space.at(na).distanceTo(this.g.space.at(nb)) - this.g.space.radius(na) * 0.6));
        check(big > small * 2 && Math.abs(big / real - 1) < 0.25, "it looked " + small + " big at first, and " + big + " right before instead of " + real);
        this.t.waitFor("the impact", () -> !this.g.space.collision.coming(na));
        double gap = this.t.fromServer(() -> this.g.space.at(na).distanceTo(this.g.space.at(nb)) - this.g.space.radius(na) - this.g.space.radius(nb));
        check(gap < 1, "they missed each other by " + gap);
        check(na.orbit == orbitB && nb.orbit == orbitA, "their orbits didn't change");
        this.smooth(na, start + 1190, start + 1200 + 3700);
        this.smooth(nb, start + 1190, start + 1200 + 3700);
        this.t.waitFor("the news", () -> this.b.wasTold("collided!"));
        sleep(52000);
        this.t.onServer(() -> {
            List<BlockPos> craters = this.g.space.collision.craters;
            for (Planet p : List.of(na, nb)) {
                long n = craters.stream().filter(c -> this.g.cellPlanet(c.getX(), c.getZ()) == p).count();
                check(n >= 5 && n <= 10, p.name + " has " + n + " craters");
            }
            int ore = 0;
            for (BlockPos c : craters) {
                Planet on = this.g.cellPlanet(c.getX(), c.getZ());
                check(Math.hypot(c.getX() - on.spawn().getX(), c.getZ() - on.spawn().getZ()) >= Collision.SAFE, "a crater " + c + " is close to the house of " + on.name);
                check(c.distManhattan(hut) > 5, "a crater hit something that was built");
                this.g.level().getChunk(c.getX() >> 4, c.getZ() >> 4);
                for (BlockPos pos : BlockPos.betweenClosed(c.offset(-1, -6, -1), c.offset(1, 0, 1))) {
                    ore += this.g.level().getBlockState(pos).is(net.minecraft.world.level.block.Blocks.DEEPSLATE_DIAMOND_ORE) || this.g.level().getBlockState(pos).is(net.minecraft.world.level.block.Blocks.ANCIENT_DEBRIS) ? 1 : 0;
                }
                check(this.g.level().getBlockState(c).isAir(), "there's no hole at " + c);
            }
            check(ore >= craters.size() / 2, "only " + ore + " good ore in " + craters.size() + " craters");
            for (BlockPos pos : BlockPos.betweenClosed(hut, hut.offset(3, 2, 3))) {
                check(this.g.level().getBlockState(pos).is(net.minecraft.world.level.block.Blocks.BRICKS), "the hut lost a block");
            }
        });
        // the server crashes before the world is saved: a crater that's lost comes down again, one that's there stays
        BlockPos lost = this.t.fromServer(() -> {
            this.t.server.getAllLevels().forEach(l -> l.noSave = true); // (a save in between would make them safe)
            Collision c = this.g.space.collision;
            BlockPos at = c.save().getListOrEmpty("craters").isEmpty() ? null : BlockPos.of(((net.minecraft.nbt.CompoundTag) c.save().getListOrEmpty("craters").getLast()).getLongOr("at", 0));
            if (at != null) {
                Planet on = this.g.cellPlanet(at.getX(), at.getZ());
                for (BlockPos pos : BlockPos.betweenClosed(at.offset(-8, -8, -8), at.offset(8, 14, 8))) {
                    net.minecraft.world.level.block.state.BlockState was = on.shape().at(pos.getX() - on.x(), pos.getY(), pos.getZ() - on.z());
                    this.g.level().setBlock(pos, was == null ? net.minecraft.world.level.block.Blocks.AIR.defaultBlockState() : was, 18);
                }
                this.g.save(true);
                c.hide();
                Galaxy.open(this.t.server, NAME, this.g.seed);
                this.g = Galaxy.named(NAME);
            }
            return at;
        });
        try {
            check(lost != null, "no crater is remembered until the world is saved");
            this.t.waitFor("the lost crater to come back", () -> this.g.space.collision.craters.contains(lost));
            sleep(4000);
            check(this.t.fromServer(() -> this.g.space.collision.craters.size()) == 1, "craters that were there came down again");
        } finally {
            this.t.onServer(() -> this.t.server.getAllLevels().forEach(l -> l.noSave = false));
        }
        this.t.command("save-all");
        this.t.waitFor("the craters to be safe", () -> this.g.space.collision.save().getListOrEmpty("craters").isEmpty());
        check(house.get() == before, "the ground around the house changed");
        check(this.t.fromServer(() -> this.p(this.a).isAlive()), "SpaceA died at home");
    }

    /** Builds of what the ground is made of, or of nothing solid, are builds too. What grew there by itself isn't. */
    private void builds() {
        this.in(this.a);
        Planet home = this.home(this.a);
        this.t.onServer(() -> {
            Collision c = this.g.space.collision;
            ServerLevel level = this.g.level();
            BlockPos at = null;
            int wild = 0;
            for (int i = 0; i < 360; i += 5) {
                int out = 54 + i % 3 * 5;
                int x = home.x() + (int) (Math.cos(Math.toRadians(i)) * out);
                int z = home.z() + (int) (Math.sin(Math.toRadians(i)) * out);
                BlockPos top = new BlockPos(x, home.shape().top(x - home.x(), z - home.z()) + 1, z);
                if (c.wild(home, top.below(), 3)) {
                    wild++;
                    // room for a hut: nothing but air
                    at = at == null && BlockPos.betweenClosedStream(top, top.offset(3, 2, 3)).allMatch(b -> level.getBlockState(b).isAir()) ? top : at;
                }
            }
            check(wild >= 24, "only " + wild + " of 72 places are wild");
            check(at != null, "no wild place has room for a hut");
            var air = net.minecraft.world.level.block.Blocks.AIR.defaultBlockState();
            List<String> missed = new java.util.ArrayList<>();
            for (var block : List.of(net.minecraft.world.level.block.Blocks.COBBLESTONE, net.minecraft.world.level.block.Blocks.STONE, net.minecraft.world.level.block.Blocks.OBSIDIAN,
                net.minecraft.world.level.block.Blocks.OAK_LOG, net.minecraft.world.level.block.Blocks.DIRT, net.minecraft.world.level.block.Blocks.RAIL, net.minecraft.world.level.block.Blocks.TORCH,
                net.minecraft.world.level.block.Blocks.OAK_DOOR, net.minecraft.world.level.block.Blocks.WHEAT)) {
                for (BlockPos pos : BlockPos.betweenClosed(at, at.offset(3, 0, 3))) {
                    level.setBlock(pos, block.defaultBlockState(), 18 | net.minecraft.world.level.block.Block.UPDATE_SKIP_ON_PLACE); // (or rails without ground under them pop off)
                }
                if (c.wild(home, at.below(), 3)) {
                    missed.add(block.getDescriptionId());
                }
                BlockPos.betweenClosed(at, at.offset(3, 0, 3)).forEach(pos -> level.setBlock(pos, air, 18));
            }
            // a cellar
            for (BlockPos pos : BlockPos.betweenClosed(at.offset(0, -3, 0), at.offset(2, -2, 2))) {
                level.setBlock(pos, air, 18);
            }
            if (c.wild(home, at.below(), 3)) {
                missed.add("a cellar");
            }
            for (BlockPos pos : BlockPos.betweenClosed(at.offset(0, -3, 0), at.offset(2, -2, 2))) {
                var was = home.shape().at(pos.getX() - home.x(), pos.getY(), pos.getZ() - home.z());
                level.setBlock(pos, was == null ? air : was, 18);
            }
            check(missed.isEmpty(), "a meteor could land on a build of " + missed);
            check(c.wild(home, at.below(), 3), "it isn't wild any more after taking it all away");
            for (var plant : List.of(net.minecraft.world.level.block.Blocks.SHORT_GRASS, net.minecraft.world.level.block.Blocks.POPPY, net.minecraft.world.level.block.Blocks.SNOW, net.minecraft.world.level.block.Blocks.WATER, net.minecraft.world.level.block.Blocks.OAK_LEAVES)) {
                BlockPos.betweenClosed(at, at.offset(3, 0, 3)).forEach(pos -> level.setBlock(pos, plant.defaultBlockState(), 18));
                boolean still = c.wild(home, at.below(), 3);
                BlockPos.betweenClosed(at, at.offset(3, 0, 3)).forEach(pos -> level.setBlock(pos, air, 18));
                check(still, "a place where " + plant.getDescriptionId() + " spread isn't wild any more");
            }
        });
    }

    /** Whoever starts over has nothing left: no ship in space, none that waits for them, and none in a chunk that isn't loaded. */
    private void startsOver() {
        this.in(this.a);
        Planet was = this.home(this.a);
        Rig ship = this.ship(RigType.FIGHTER, this.a);
        this.launch(ship, this.a);
        net.minecraft.world.item.component.CustomData asleep = this.t.fromServer(() -> {
            Rig waits = Rig.place(this.g.space.level(), RigType.DROPSHIP, ship.position().add(0, 20, 0), 0, this.a.uuid(), null);
            this.g.hangar.take(waits);
            Rig far = Rig.place(this.g.space.level(), RigType.TANK, ship.position().add(0, 30, 0), 0, this.a.uuid(), null);
            var data = far.root.get(net.minecraft.core.component.DataComponents.CUSTOM_DATA);
            far.remove();
            this.p(this.a).stopRiding();
            this.g.toHome(this.p(this.a), this.civ(this.a));
            check(this.g.giveUp(this.p(this.a), this.civ(this.a)), "couldn't give up");
            check(ship.root.isRemoved(), "the empty ship in space is still there");
            check(this.g.hangar.size() == 0, "a ship still waits for them");
            return data;
        });
        // a few milliseconds of work each tick: on a busy machine it takes over a minute, and only a minute without any progress is too long
        int before = -1;
        long since = System.currentTimeMillis();
        while (!this.t.fromServer(() -> this.home(this.a) != null && this.home(this.a).id == was.id && this.g.on(this.p(this.a)) != null)) {
            Planet made = this.t.fromServer(() -> this.g.planet(was.id));
            int now = made.reset * 256 + made.column;
            since = now == before ? since : System.currentTimeMillis();
            before = now;
            check(System.currentTimeMillis() - since < 60000, "a minute without any progress at chunk " + made.reset + " of " + Galaxy.RESET_CHUNKS + ", column " + made.column + ", starting over " + this.civ(this.a).startOver + ", no saving " + this.g.level().noSave);
            sleep(200);
        }
        this.t.onServer(() -> {
            // the chunk with the third one is loaded now
            Rig copy = Rig.place(this.g.space.level(), RigType.TANK, new Vec3(0, 190, 260), 0, null, null);
            copy.root.setComponent(net.minecraft.core.component.DataComponents.CUSTOM_DATA, asleep);
            Rig.unloaded(copy.root);
            Rig.loaded(copy.root, this.g.space.level());
        });
        sleep(6000);
        check(this.ships(RigType.FIGHTER) + this.ships(RigType.DROPSHIP) + this.ships(RigType.TANK) == 0 && this.t.fromServer(() -> this.g.hangar.size()) == 0 && !this.a.wasTold("came home by itself"), "a ship from before came back");
        this.in(this.a);
    }

    /** A rocket in the middle of its flight up, saved with its pilot. */
    private void climbsOn() {
        this.in(this.a);
        this.t.onServer(() -> {
            Planet home = this.g.home(this.civ(this.a));
            net.minecraft.nbt.CompoundTag more = new net.minecraft.nbt.CompoundTag();
            more.putInt("stage", 2);
            more.putInt("from", home.id);
            more.putInt("x", home.spawn().getX());
            more.putInt("z", home.spawn().getZ());
            net.minecraft.nbt.CompoundTag state = new net.minecraft.nbt.CompoundTag();
            state.put("more", more);
            Rig r = Rig.place(this.g.level(), RigType.EXPLORER, Vec3.atBottomCenterOf(home.spawn().above(20)), 0, this.a.uuid(), state);
            SubServers.teleportTo(this.p(this.a), this.g.level(), r.position(), 0, 0);
            this.p(this.a).startRiding(r.root, true, false);
        });
        this.t.waitFor("the rocket to climb", () -> this.one(RigType.EXPLORER).more.getIntOr("time", 0) > 25);
        this.t.leave(this.a);
        this.a = this.t.join("SpaceA");
        this.t.onServer(() -> SubServers.join(this.p(this.a), NAME));
        this.t.waitFor("SpaceA to be back in the rocket", () -> Rig.under(this.p(this.a)) != null);
        Rig back = this.t.fromServer(() -> Rig.under(this.p(this.a)));
        double at = this.t.fromServer(() -> back.position().y);
        this.t.waitFor("the rocket to go on, or give up", () -> back.level() == this.g.space.level() || back.position().y > at + 5 || back.more.getIntOr("stage", 0) != 2);
        check(this.t.fromServer(() -> back.level() == this.g.space.level() || back.more.getIntOr("stage", 0) == 2), "the rocket gave up when its pilot came back");
        this.t.waitFor("space", () -> back.level() == this.g.space.level() && Rig.under(this.p(this.a)) == back);
        this.t.onServer(back::remove);
        this.in(this.a);
    }

    private void cutOff() {
        this.in(this.a, this.b);
        Rig ship = this.ship(RigType.FIGHTER, this.a);
        this.launch(ship, this.a);
        Planet other = this.home(this.b);
        this.t.onServer(() -> {
            ship.more.putBoolean("warp", true);
            check(SpaceProgram.warps(ship), "this isn't how a Warp Drive is saved");
            SpaceProgram.warp(this.p(this.a), this.g, other);
            check(ship.more.getIntOr("warping", 0) > 0, "it doesn't charge");
            this.g.space.land(ship, this.home(this.a));
        });
        this.t.waitFor("the ship to be home", () -> ship.level() == this.g.level() && ship.holds() == 0);
        check(this.t.fromServer(() -> ship.more.getIntOr("warping", 0)) == 0, "it still wants to jump on its next flight");
        // the fuel goes while it charges
        this.fly(ship, new Vec3(0, 230, 200));
        this.t.onServer(() -> {
            ship.more.remove("warping");
            ship.fuel = 100;
            SpaceProgram.warp(this.p(this.a), this.g, other);
            check(ship.more.getIntOr("warping", 0) > 0, "it doesn't charge again");
            ship.fuel = 7;
        });
        this.t.waitFor("the end of charging", () -> ship.more.getIntOr("warping", 0) == 0);
        sleep(500);
        check(this.t.fromServer(() -> this.g.space.near(ship.middle(), 30)) != other, "it jumped without the fuel for it");
        check(this.a.overlays().stream().anyMatch(s -> s.contains("A jump needs")), "nobody said why it didn't jump");
        this.t.onServer(ship::remove);
        this.in(this.a);
    }

    private void edge() {
        this.in(this.a, this.b);
        Rig ship = this.ship(RigType.DROPSHIP, this.a, this.b);
        this.t.waitFor("the ship to fly", () -> ship.holds() == 0);
        this.t.onServer(() -> {
            Planet home = this.g.home(this.civ(this.a));
            ship.moveTo(home.center().add(0, home.skyRadius() + 6, 0));
            this.p(this.a).stopRiding();
            this.g.toHome(this.p(this.a), this.civ(this.a));
        });
        sleep(1500);
        check(this.t.fromServer(() -> Rig.under(this.p(this.b)) == ship && ship.pilot() == this.p(this.b) && ship.level() == this.g.space.level()), "SpaceB was thrown out at the edge of the sky");
        this.t.onServer(ship::remove);
        this.in(this.b);
    }

    private void thruster() {
        this.in(this.a, this.b);
        Planet pa = this.home(this.a);
        Planet pb = this.home(this.b);
        BlockPos at = this.field(this.a);
        this.hold(this.a, Gear.THRUSTER.stack());
        this.a.useOn(at.offset(2, -1, 0), false);
        this.t.waitFor("the thruster", () -> this.one(RigType.THRUSTER) != null);
        this.hold(this.a, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.COAL_BLOCK, 20));
        this.a.useOn(this.boxOf(this.one(RigType.THRUSTER)), false);
        this.t.waitFor("nothing to push for", () -> this.a.overlays().stream().anyMatch(s -> s.contains("Nothing is coming")));
        int orbitA = pa.orbit;
        long start = this.t.fromServer(() -> {
            this.stopCollision();
            String no = this.g.space.collision.start(pa, pb, 2400);
            check(no == null, "couldn't start: " + no);
            return this.g.space.clock();
        });
        sleep(5000);
        this.a.useOn(this.boxOf(this.one(RigType.THRUSTER)), false);
        this.t.waitFor("both to be safe", () -> this.a.wasTold("pushed them apart in time") && this.b.wasTold("won't collide"));
        check(this.t.fromServer(() -> this.p(this.a).getInventory().getItem(0).getCount()) == 9, "it burned " + this.t.fromServer(() -> 20 - this.p(this.a).getInventory().getItem(0).getCount()) + " coal blocks instead of 11");
        check(pa.orbit == orbitA, "it has another orbit although nothing hit it");
        this.smooth(pa, start, start + 4000);
        this.smooth(pb, start, start + 4000);
        // turned off: one that's on its way is called off, and whoever did it reads that
        this.t.onServer(() -> {
            this.stopCollision();
            check(this.g.space.collision.start(pa, pb, 2400) == null, "couldn't start another one");
        });
        this.t.command("op SpaceA");
        try {
            sleep(500);
            this.a.command("solsmod-sub galaxy " + NAME + " collisions off");
            sleep(1000);
            check(this.t.fromServer(() -> !this.g.space.collision.coming(pa) && !this.g.space.collision.coming(pb)), "it's still coming after turning collisions off");
            this.t.waitFor("the answer", () -> this.a.wasTold("is called off") && this.b.wasTold("An op called it off"));
            check(pa.orbit == orbitA, "it changed orbits although it was called off");
            // right after they hit, the meteors that are still due don't come
            this.t.onServer(() -> {
                this.stopCollision();
                check(this.g.space.collision.start(pa, pb, 40) == null, "couldn't start a third one");
            });
            this.t.waitFor("the impact", () -> this.g.space.collision.save().getCompoundOrEmpty("event").getIntOr("left_a", 0) > 0);
            this.a.command("solsmod-sub galaxy " + NAME + " collisions off");
            this.t.waitFor("the answer about the meteors", () -> this.a.wasTold("meteors that were still to come"));
            check(this.t.fromServer(() -> this.g.space.collision.save().getCompoundOrEmpty("event").getIntOr("left_a", 0) + this.g.space.collision.save().getCompoundOrEmpty("event").getIntOr("left_b", 0)) == 0, "meteors still come down");
        } finally {
            this.t.command("deop SpaceA");
        }
        this.t.onServer(this::stopCollision);
        sleep(1000);
        check(this.t.fromServer(() -> this.g.space.collision.hours) == 0 && this.t.fromServer(() -> !this.g.space.collision.coming(pa) && !this.g.space.collision.coming(pb)), "one started although they're off");
        this.t.command("solsmod-sub galaxy " + NAME + " collisions on");
        check(this.t.fromServer(() -> this.g.space.collision.hours) == Collision.HOURS, "they aren't on again");
    }

    /** As if the last one was long ago. */
    private void stopCollision() {
        net.minecraft.nbt.CompoundTag t = this.g.space.collision.save();
        t.remove("event");
        this.g.space.collision.load(t);
    }

    private Rig one(RigType type) {
        return this.t.fromServer(() -> Rig.all().stream().filter(r -> r.type == type && Galaxy.around(r.root.level()) == this.g).findFirst().orElse(null));
    }

    /** A galaxy from before 1.103.0 with a ship floating between two planets, in a chunk nobody comes to any more. */
    private void oldShips() throws Exception {
        this.in(this.a);
        Planet home = this.home(this.a);
        Vec3 between = home.center().add(150, 10, 150);
        this.t.onServer(() -> {
            check(!this.g.inSky(between), "that's in a sky");
            // loaded, but not enough to tick: out here it would be taken in at once (and waiting for entities nothing keeps loaded never ends)
            this.g.level().getChunkSource().addTicketWithRadius(net.minecraft.server.level.TicketType.PORTAL, net.minecraft.world.level.ChunkPos.containing(BlockPos.containing(between)), 1);
            this.g.level().waitForEntities(net.minecraft.world.level.ChunkPos.containing(BlockPos.containing(between)), 0);
            net.minecraft.nbt.CompoundTag state = new net.minecraft.nbt.CompoundTag();
            state.putFloat("fuel", 33);
            Rig old = Rig.place(this.g.level(), RigType.DROPSHIP, between, 0, this.a.uuid(), state);
            check(old.root.level() == this.g.level(), "it isn't there");
            SubServers.toLobby(this.p(this.a));
        });
        this.t.waitFor("the old ship's chunk to unload", () -> this.ships(RigType.DROPSHIP) == 0);
        this.t.command("save-all flush");
        this.t.onServer(() -> {
            this.g.save(true);
            java.nio.file.Path file = SubServers.dimensionDir(this.t.server, NAME, "").resolve("solsmod_galaxy.dat");
            try {
                net.minecraft.nbt.CompoundTag saved = net.minecraft.nbt.NbtIo.readCompressed(file, net.minecraft.nbt.NbtAccounter.unlimitedHeap());
                for (String key : List.of("space_clock", "trips", "hangar")) {
                    saved.remove(key);
                }
                saved.getListOrEmpty("planets").forEach(p -> ((net.minecraft.nbt.CompoundTag) p).remove("orbit"));
                net.minecraft.nbt.NbtIo.writeCompressed(saved, file);
            } catch (java.io.IOException e) {
                throw new IllegalStateException(e);
            }
            Galaxy.open(this.t.server, NAME, this.g.seed);
            this.g = Galaxy.named(NAME);
            check(this.g.hangar.size() == 1, this.g.hangar.size() + " ships were found between the planets");
            check(this.g.planets().stream().map(p -> p.orbit).distinct().count() == this.g.planets().size() && this.g.planets().stream().allMatch(p -> p.orbit >= 0), "not every planet has its own orbit");
        });
        this.in(this.a);
        this.t.waitFor("the old ship to be at home", () -> this.ships(RigType.DROPSHIP) == 1 && this.g.on(this.one(RigType.DROPSHIP).root) == this.home(this.a));
        check(this.t.fromServer(() -> this.one(RigType.DROPSHIP).fuel) == 33, "it has other fuel");
        // who comes back in the old space in a ship goes on in the new one
        this.t.onServer(() -> {
            Rig ship = this.one(RigType.DROPSHIP);
            SubServers.teleportTo(this.p(this.a), this.g.level(), between, 0, 0);
            ship.moveTo(between);
            this.p(this.a).startRiding(ship.root, true, false);
        });
        this.t.waitFor("the ship to come to space", () -> Rig.under(this.p(this.a)) != null && this.p(this.a).level() == this.g.space.level());
        this.t.waitFor("it to be next to a planet", () -> this.g.space.near(this.p(this.a).position(), 80) == this.home(this.a));
    }

    private void buggy() {
        this.in(this.a);
        Planet home = this.home(this.a);
        Rig buggy = this.t.fromServer(() -> {
            Rig r = Rig.place(this.g.level(), RigType.BUGGY, this.p(this.a).position().add(0, 6, 0), 0, this.a.uuid(), null);
            this.p(this.a).startRiding(r.root, true, false);
            r.travel(this.g.level(), home.center().add(home.radius + 5, -40, 0), Vec3.ZERO, 0, 0); // (it keeps the chunks there)
            return r;
        });
        this.t.waitFor("the planet to pull the buggy back", () -> buggy.position().y > home.center().y && !buggy.root.isRemoved() && Rig.under(this.p(this.a)) == buggy);
    }

    /** The clock and with it every planet goes on where it was, and an empty ship isn't forgotten. */
    private void restart() {
        this.in(this.a, this.b);
        Rig mine = this.ship(RigType.FIGHTER, this.a);
        this.launch(mine, this.a);
        Rig empty = this.t.fromServer(() -> Rig.place(this.g.space.level(), RigType.DROPSHIP, mine.position().add(20, 0, 0), 0, this.b.uuid(), null));
        sleep(500);
        this.t.onServer(() -> {
            Vec3 at = this.g.space.at(this.home(this.b));
            long clock = this.g.space.clock();
            // the server stops: like SERVER_STOPPING, but the players stay connected
            Galaxy.leaving(this.p(this.a));
            this.g.space.closing();
            this.g.save(true);
            Galaxy.open(this.t.server, NAME, this.g.seed);
            Galaxy again = Galaxy.named(NAME);
            check(again != this.g && again.space.clock() == clock, "the clock says " + again.space.clock() + " instead of " + clock);
            check(again.space.at(again.home(again.civ(this.b.uuid()))).distanceTo(at) < 1.0E-6, "SpaceB's planet is somewhere else now");
            this.g = again;
            check(empty.root.isRemoved() && this.g.hangar.size() == 1, "the empty ship was left in space");
            Galaxy.arrived(this.p(this.a));
        });
        this.t.waitFor("SpaceA to be in the ship again", () -> Rig.under(this.p(this.a)) != null && this.p(this.a).level() == this.g.space.level());
        check(this.ships(RigType.FIGHTER) == 1, "the ship was doubled");
        this.t.waitFor("SpaceB's ship to be at home", () -> this.ships(RigType.DROPSHIP) == 1 && this.g.on(this.one(RigType.DROPSHIP).root) == this.home(this.b));
    }

    private java.nio.file.Path find(String name) throws java.io.IOException {
        java.nio.file.Path world = this.t.server.getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT);
        try (var files = java.nio.file.Files.walk(world)) {
            return files.filter(f -> f.getFileName().toString().equals(name)).findFirst().orElseThrow();
        }
    }

    /** The server dies right after the ship came to space, before it saved the world: everything on disk is from that moment, or older. */
    private void crash() throws Exception {
        this.in(this.a);
        this.t.command("solsmod-sub lobby off"); // straight back to where they were
        try {
            Rig ship = this.ship(RigType.FIGHTER, this.a);
            int trips = ship.trips();
            this.launch(ship, this.a);
            java.nio.file.Path own = this.find(this.a.uuid() + ".dat");
            java.nio.file.Path file = SubServers.dimensionDir(this.t.server, NAME, "").resolve("solsmod_galaxy.dat");
            byte[] player = java.nio.file.Files.readAllBytes(own);
            byte[] galaxy = java.nio.file.Files.readAllBytes(file);
            net.minecraft.nbt.CompoundTag saved = net.minecraft.nbt.NbtIo.readCompressed(own, net.minecraft.nbt.NbtAccounter.unlimitedHeap());
            check(saved.contains("RootVehicle"), "the ship isn't in their file: " + saved.keySet());
            net.minecraft.nbt.CompoundTag before = this.t.fromServer(ship::state);
            this.t.leave(this.a);
            this.t.onServer(() -> {
                this.g.save(true);
                try {
                    java.nio.file.Files.write(own, player);
                    java.nio.file.Files.write(file, galaxy);
                } catch (java.io.IOException e) {
                    throw new IllegalStateException(e);
                }
                Galaxy.open(this.t.server, NAME, this.g.seed);
                this.g = Galaxy.named(NAME);
            });
            this.a = this.t.join("SpaceA");
            this.t.waitFor("SpaceA to be in the ship in space", () -> Rig.under(this.p(this.a)) != null && this.p(this.a).level() == this.g.space.level());
            sleep(1000);
            check(this.ships(RigType.FIGHTER) == 1, "there are " + this.ships(RigType.FIGHTER) + " ships after the crash");
            // the planet's chunk was saved with the ship still standing there
            this.t.onServer(() -> {
                before.putInt("trips", trips);
                Vec3 at = this.home(this.a).center().add(0, 60, 0);
                this.g.level().getChunk((int) at.x >> 4, (int) at.z >> 4);
                Rig copy = Rig.place(this.g.level(), RigType.FIGHTER, at, 0, this.a.uuid(), before);
                Rig.unloaded(copy.root);
                Rig.loaded(copy.root, this.g.level());
            });
            sleep(500);
            check(this.ships(RigType.FIGHTER) == 1 && this.t.fromServer(() -> Rig.under(this.p(this.a)) != null), "the copy from before the crash stayed");
        } finally {
            this.t.command("solsmod-sub lobby on");
        }
    }

    /** With two in it, it's in neither one's file. And right after landing and getting out, it's in no file of the world yet. */
    private void crashWithTwo() throws Exception {
        this.in(this.a, this.b);
        this.t.command("solsmod-sub lobby off");
        try {
            Rig ship = this.ship(RigType.DROPSHIP, this.a, this.b);
            this.launch(ship, this.a);
            this.t.waitFor("SpaceB to be in it too", () -> ship.players().size() == 2);
            sleep(200);
            this.crashNow(ship);
            this.t.waitFor("everyone to be at home", () -> this.g.on(this.p(this.a)) == this.home(this.a) && this.g.on(this.p(this.b)) == this.home(this.b));
            this.t.waitFor("the ship to be home too", () -> this.ships(RigType.DROPSHIP) == 1 && this.g.on(this.one(RigType.DROPSHIP).root) == this.home(this.a));
            // it came back a moment ago, with nobody in it
            sleep(200);
            this.crashNow(this.one(RigType.DROPSHIP));
            this.t.waitFor("the ship to be home again", () -> this.ships(RigType.DROPSHIP) == 1 && this.g.on(this.one(RigType.DROPSHIP).root) == this.home(this.a));
            // a normal stop, while the world isn't saved with it yet: it's there when the server is back
            sleep(200);
            this.t.onServer(() -> {
                this.g.hangar.stopping();
                this.g.save(true);
                Galaxy.open(this.t.server, NAME, this.g.seed);
                this.g = Galaxy.named(NAME);
            });
            Rig parked = this.one(RigType.DROPSHIP);
            sleep(5000);
            check(this.ships(RigType.DROPSHIP) == 1 && this.t.fromServer(() -> !parked.root.isRemoved() && this.g.hangar.size() == 0), "the parked ship was taken away by a restart");
            // the same, but the server was killed while it saved its worlds
            this.t.onServer(() -> {
                parked.kept = false;
                this.g.hangar.watch(parked);
                this.g.hangar.stopping();
                this.g.hangar.save(this.before);
                Galaxy.open(this.t.server, NAME, this.g.seed);
                parked.remove(); // (it's in the closed one no more, so the new one still looks for it)
                this.g = Galaxy.named(NAME);
                this.g.hangar.load(this.before);
            });
            this.t.waitFor("the lost ship to be home", () -> this.ships(RigType.DROPSHIP) == 1 && this.one(RigType.DROPSHIP) != parked);
            // once the world is saved, that's where it is
            this.t.command("save-all");
            sleep(500);
            check(this.t.fromServer(() -> this.one(RigType.DROPSHIP).kept), "it isn't in the world's files after saving");
        } finally {
            this.t.command("solsmod-sub lobby on");
        }
    }

    private net.minecraft.nbt.CompoundTag before = new net.minecraft.nbt.CompoundTag();

    /** Everything that wasn't on the disk is lost: the files of now come back after everyone left, and the ship that was only in the world is gone. */
    private void crashNow(Rig ship) throws Exception {
        java.nio.file.Path file = SubServers.dimensionDir(this.t.server, NAME, "").resolve("solsmod_galaxy.dat");
        java.util.Map<java.nio.file.Path, byte[]> files = new java.util.HashMap<>();
        for (java.nio.file.Path f : List.of(this.find(this.a.uuid() + ".dat"), this.find(this.b.uuid() + ".dat"), file)) {
            files.put(f, java.nio.file.Files.readAllBytes(f));
        }
        this.t.leave(this.a);
        this.t.leave(this.b);
        this.t.onServer(() -> {
            if (!ship.root.isRemoved()) {
                ship.remove();
            }
            this.g.save(true);
            files.forEach((f, was) -> {
                try {
                    java.nio.file.Files.write(f, was);
                } catch (java.io.IOException e) {
                    throw new IllegalStateException(e);
                }
            });
            Galaxy.open(this.t.server, NAME, this.g.seed);
            this.g = Galaxy.named(NAME);
        });
        this.a = this.t.join("SpaceA");
        this.b = this.t.join("SpaceB");
    }

    /** A blast and its radiation are in the planets' world: whoever is at the same spot out in space only sees a flash. Kits open there, too. */
    private void fallout() {
        this.in(this.a);
        Rig ship = this.ship(RigType.FIGHTER, this.a);
        this.launch(ship, this.a);
        float health = this.t.fromServer(() -> {
            this.g.nuclear.explode(this.home(this.a), ship.position(), 6, null, 30, 2400);
            return this.p(this.a).getHealth();
        });
        sleep(3500);
        check(!this.a.wasTold("Radiation!") && this.a.overlays().stream().noneMatch(x -> x.contains("Radiation")), "there's radiation in space");
        check(this.t.fromServer(() -> this.p(this.a).getHealth()) == health && this.t.fromServer(() -> Rig.under(this.p(this.a))) == ship, "the blast hurt someone in space");
        this.a.command("galaxy kits");
        this.t.waitFor("the kits", () -> this.p(this.a).containerMenu != this.p(this.a).inventoryMenu);
        sleep(1000);
        check(this.t.fromServer(() -> this.p(this.a).containerMenu != this.p(this.a).inventoryMenu), "the kits closed again in space");
        this.t.onServer(() -> {
            this.p(this.a).closeContainer();
            this.g.nuclear.forget(this.home(this.a).id);
        });
    }

    private Planet alien() {
        this.t.waitFor("an alien planet", () -> this.g.planets().stream().anyMatch(Planet::alien));
        return this.t.fromServer(() -> this.g.planets().stream().filter(Planet::alien).findFirst().orElseThrow());
    }

    /** Theirs move around the sun like all others, and whoever flies into one is over their village. */
    private void alienPlanet() {
        this.in(this.a);
        Planet to = this.alien();
        check(this.t.fromServer(() -> this.g.planets().stream().map(p -> p.orbit).distinct().count() == this.g.planets().size() && to.orbit >= 0), "an alien planet has no orbit of its own");
        Rig ship = this.ship(RigType.FIGHTER, this.a);
        this.launch(ship, this.a);
        this.fly(ship, this.t.fromServer(() -> {
            Vec3 at = this.g.space.at(to);
            return at.add(at.subtract(Orbit.SUN).multiply(1, 0, 1).normalize().scale(this.g.space.radius(to) + 30));
        }));
        sleep(1500);
        this.looksRight(this.a, to.id + "", null, this.g.space.radius(to));
        this.flyTo(ship, this.a, () -> this.g.space.at(to), () -> ship.level() == this.g.level());
        check(this.t.fromServer(() -> this.g.on(ship.root) == to && Rig.under(this.p(this.a)) == ship), "that's not their planet");
        this.t.waitFor("SpaceA to read whose planet it is", () -> this.a.overlays().stream().anyMatch(x -> x.contains("home of the " + to.aliens.title)));
        this.t.onServer(() -> {
            this.p(this.a).stopRiding();
            Vec3 ground = this.g.standOn(to);
            this.p(this.a).teleportTo(ground.x, ground.y, ground.z);
        });
        this.t.waitFor("someone who lives there", () -> this.g.level().getEntitiesOfClass(net.minecraft.world.entity.npc.villager.Villager.class, new net.minecraft.world.phys.AABB(to.spawn()).inflate(40)).stream().anyMatch(Aliens::ours));
        this.t.onServer(() -> this.p(this.a).startRiding(ship.root, true, false));
        this.launch(ship, this.a);
        check(this.t.fromServer(() -> this.g.space.near(ship.position(), 40)) == to, "space is somewhere else than next to their planet");
    }

    /** Neither has a way to follow a ship: a raid is over, and soldiers wait until their leader is back. */
    private void leftBehind() {
        this.in(this.a);
        Civ c = this.t.fromServer(() -> this.civ(this.a));
        People people = this.alien().aliens;
        String was = this.t.fromServer(() -> this.t.server.overworld().getDifficulty().getSerializedName());
        this.t.command("difficulty easy"); // nobody fights on Peaceful
        // a big roof high over their home: whoever comes, comes under it
        BlockPos roof = this.t.fromServer(() -> this.g.home(c).spawn().above(18));
        try {
            this.t.onServer(() -> {
                this.roof(roof, net.minecraft.world.level.block.Blocks.STONE);
                this.g.toHome(this.p(this.a), c);
                check(this.p(this.a).getY() < roof.getY() - 2, "they came home on top of their roof, at " + this.p(this.a).position());
                check(this.g.ground(roof.getX() + 9, roof.getZ(), roof.getY() - 18).getY() < roof.getY() && this.g.ground(roof.getX() + 9, roof.getZ(), roof.getY() - 70).getY() > roof.getY(), "drop pods land on the roof, or someone comes into a cave");
                c.empire = new Empire("Red Sun", net.minecraft.world.item.DyeColor.RED);
                c.empire.soldiers = 3;
                this.p(this.a).setInvulnerable(true);
            });
            this.soldiersCome(c, "the soldiers");
            check(this.t.fromServer(() -> {
                this.g.aliens.raidsOn = true;
                this.g.aliens.standing(c, people).points = -100;
                return this.g.aliens.raid(this.p(this.a), c, people);
            }), "no raid came");
            this.t.waitFor("a raider", () -> !this.g.aliens.raids.isEmpty() && !this.g.aliens.raiders(this.g.aliens.raids.iterator().next()).isEmpty());
            Rig ship = this.ship(RigType.FIGHTER, this.a);
            this.launch(ship, this.a);
            this.t.waitFor("the raid to be over", () -> this.g.aliens.raids.isEmpty() && this.a.wasTold("raiders are gone again"));
            this.t.waitFor("the soldiers to go", () -> this.g.empires.soldiers(c.id).isEmpty());
            check(this.t.fromServer(() -> c.empire.soldiers) == 3, "soldiers were lost on the way to space");
            // the same spot as their house, but out in space: still nobody comes
            sleep(3000);
            check(this.t.fromServer(() -> this.g.empires.soldiers(c.id).isEmpty() && this.g.aliens.raids.isEmpty()), "someone came while SpaceA was in space");
            this.t.onServer(() -> {
                this.p(this.a).stopRiding();
                ship.remove();
                this.g.toHome(this.p(this.a), c);
            });
            this.soldiersCome(c, "the soldiers to be back with their leader");
        } finally {
            this.t.onServer(() -> {
                c.empire = null;
                c.standings.clear();
                this.p(this.a).setInvulnerable(false);
                this.roof(roof, net.minecraft.world.level.block.Blocks.AIR);
            });
            this.t.command("difficulty " + was);
        }
    }

    private void roof(BlockPos at, net.minecraft.world.level.block.Block block) {
        BlockPos.betweenClosed(at.offset(-20, 0, -20), at.offset(20, 0, 20)).forEach(pos -> this.g.level().setBlock(pos, block.defaultBlockState(), 18));
    }

    /** All three are there, or why not: how many are left, where they'd stand, and what the ground around is like. */
    private void soldiersCome(Civ c, String what) {
        try {
            this.t.waitFor(what, () -> this.g.empires.soldiers(c.id).size() == 3);
        } catch (AssertionError e) {
            throw new AssertionError(e.getMessage() + ": " + this.t.fromServer(() -> {
                ServerPlayer p = this.p(this.a);
                BlockPos at = p.blockPosition();
                List<String> ground = new java.util.ArrayList<>();
                for (int x = -6; x <= 6; x += 3) {
                    for (int z = -6; z <= 6; z += 3) {
                        BlockPos feet = at.offset(x, 0, z).atY(this.g.level().getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, at.getX() + x, at.getZ() + z));
                        ground.add(feet.getY() + " " + net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(this.g.level().getBlockState(feet.below()).getBlock()).getPath());
                    }
                }
                Planet on = this.g.on(p);
                return this.g.empires.soldiers(c.id).size() + " there, the empire has " + (c.empire == null ? "gone" : c.empire.soldiers + ", order " + c.empire.order) + ", SpaceA at " + p.position() + " in " + p.level().dimension().identifier()
                    + " on " + (on == null ? "nothing" : on.name + " with its spawn at " + on.spawn()) + ", alive " + p.isAlive() + ", " + p.gameMode() + ", starts over " + c.startOver + ", lord " + c.lord + ", in a rig " + (Rig.under(p) != null)
                    + ", ticking " + this.g.level().isPositionEntityTicking(at) + ", the ground every 3 blocks " + ground + ", told " + this.a.overlays().stream().filter(s -> s.contains("soldier")).toList();
            }));
        }
    }

    /** No meteor ever lands on their village, and they know who saved their planet. */
    private void alienCollision() {
        this.in(this.a);
        Planet pa = this.home(this.a);
        Planet to = this.alien();
        this.t.onServer(() -> {
            int free = 0;
            for (int i = 0; i < 360; i += 9) {
                int out = 44 + i % 5 * 5;
                int x = to.x() + (int) (Math.cos(Math.toRadians(i)) * out);
                int z = to.z() + (int) (Math.sin(Math.toRadians(i)) * out);
                BlockPos at = new BlockPos(x, to.shape().top(x - to.x(), z - to.z()), z);
                if (this.g.space.collision.wild(to, at, 3)) {
                    free++;
                    for (BlockPos pos : BlockPos.betweenClosed(at.offset(-4, -4, -4), at.offset(4, 14, 4))) {
                        check(!to.ofVillage(pos), "a meteor may land on the village, at " + at);
                    }
                }
            }
            check(free > 0, "no meteor could ever land on an alien planet");
            for (BlockPos pos : BlockPos.betweenClosed(to.spawn().offset(-60, -5, -60), to.spawn().offset(60, 5, 60))) {
                if (to.ofVillage(pos) && (pos.getX() + pos.getZ()) % 7 == 0) {
                    check(!this.g.space.collision.wild(to, pos.immutable(), 3), "a meteor may land on the village's " + pos);
                }
            }
        });
        Civ c = this.t.fromServer(() -> this.civ(this.a));
        BlockPos at = this.field(this.a);
        this.hold(this.a, Gear.THRUSTER.stack());
        this.a.useOn(at.offset(2, -1, 0), false);
        this.t.waitFor("the thruster", () -> this.one(RigType.THRUSTER) != null);
        int before = this.t.fromServer(() -> {
            this.stopCollision();
            String no = this.g.space.collision.start(pa, to, 2400);
            check(no == null, "couldn't start: " + no);
            return this.g.aliens.standing(c, to.aliens).points;
        });
        this.t.waitFor("everyone to hear whose planet it is", () -> this.a.wasTold("home of the " + to.aliens.title));
        this.hold(this.a, new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.COAL_BLOCK, 20));
        this.a.useOn(this.boxOf(this.one(RigType.THRUSTER)), false);
        this.t.waitFor("both to be safe", () -> this.a.wasTold("won't collide"));
        check(this.t.fromServer(() -> this.g.aliens.standing(c, to.aliens).points) == before + 15, "they don't care that their planet was saved");
        this.t.onServer(() -> {
            this.stopCollision();
            c.standings.clear();
        });
    }

    /** What a big galaxy costs: entities on one player's screen, and packets while they fly through it. */
    private void crowded() {
        this.in(this.a);
        List<Planet> extra = this.t.fromServer(() -> {
            List<Planet> made = new java.util.ArrayList<>();
            while (this.g.planets().size() < 50) {
                made.add(this.g.create());
            }
            return made;
        });
        try {
            Rig ship = this.ship(RigType.FIGHTER, this.a);
            this.launch(ship, this.a);
            sleep(1000);
            int entities = this.t.fromServer(() -> this.g.space.view(this.p(this.a)).size());
            this.a.packets.clear();
            sleep(5000);
            int still = this.a.packets.getOrDefault("ClientboundSetEntityDataPacket", 0) / 5;
            this.a.packets.clear();
            long tick = System.nanoTime();
            int from = this.t.server.getTickCount();
            this.a.look(90, 0);
            this.a.keys(new Input(true, false, false, false, false, false, true));
            sleep(5000);
            this.a.keys(Input.EMPTY);
            int flying = this.a.packets.getOrDefault("ClientboundSetEntityDataPacket", 0) / 5;
            double tps = (this.t.server.getTickCount() - from) * 1.0E9 / (System.nanoTime() - tick);
            System.out.println("SOLSTEST 50 planets: " + entities + " entities on the screen, " + still + " updates a second standing still, " + flying + " while flying, " + Math.round(tps) + " ticks a second");
            check(entities < 400, entities + " entities for one player");
            check(flying < 700, flying + " updates a second for one player");
            for (Planet p : extra.subList(0, 10)) {
                this.looksRight(this.a, p.id + "", null, this.g.space.radius(p));
            }
            // one that was just added has no orbit yet, and gets one when it's needed
            this.t.onServer(() -> {
                int orbit = extra.getLast().orbit;
                extra.getLast().orbit = -1;
                long since = System.nanoTime();
                this.g.space.orbit(extra.getLast());
                check(System.nanoTime() - since < 1.0E9 && extra.getLast().orbit == orbit, "a planet without an orbit held up the server, or got the wrong one: " + extra.getLast().orbit);
            });
            // choosing two of them doesn't hold up the server, however many are being played on
            double ms = this.t.fromServer(() -> {
                extra.forEach(p -> p.owner = this.a.uuid());
                double best = Double.MAX_VALUE;
                for (int i = 0; i < 12; i++) { // (the fastest: the machine may be busy with something else)
                    this.stopCollision();
                    long since = System.nanoTime();
                    String no = this.g.space.collision.start(null, null);
                    best = Math.min(best, (System.nanoTime() - since) / 1.0E6);
                    check(no == null, "couldn't start: " + no);
                }
                this.stopCollision();
                extra.forEach(p -> p.owner = null);
                return best;
            });
            System.out.println("SOLSTEST choosing two of 50 planets took " + ms + " ms");
            check(ms < 100, "choosing two planets held up the server for " + ms + " ms");
            // no two planets come close to each other on their own
            this.t.onServer(() -> {
                List<Planet> all = List.copyOf(this.g.planets());
                double least = Double.MAX_VALUE;
                for (int hour = 0; hour < 60; hour++) {
                    for (int i = 0; i < all.size(); i++) {
                        for (int j = 0; j < i; j++) {
                            least = Math.min(least, this.g.space.at(all.get(i), hour * 7777.0).distanceTo(this.g.space.at(all.get(j), hour * 7777.0)));
                        }
                    }
                }
                System.out.println("SOLSTEST the closest two of 50 planets ever come is " + Math.round(least));
                check(least > 60, "two planets come within " + least + " of each other");
            });
        } finally {
            this.t.onServer(() -> {
                this.stopCollision();
                extra.forEach(p -> p.owner = null);
                extra.forEach(this.g::unmake);
            });
        }
    }
}
