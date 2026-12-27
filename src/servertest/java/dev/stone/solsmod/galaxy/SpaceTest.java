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
        tests.put("space: the sun burns", t -> new SpaceTest(t).sun());
        tests.put("space: an empty ship comes home", t -> new SpaceTest(t).emptyShip());
        tests.put("space: ships from before, between the planets", t -> new SpaceTest(t).oldShips());
        tests.put("space: a buggy that falls off", t -> new SpaceTest(t).buggy());
        tests.put("space: a restart", t -> new SpaceTest(t).restart());
        tests.put("space: a crash", t -> new SpaceTest(t).crash());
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
            check(System.currentTimeMillis() < until, pilot.name + " didn't get there in a minute and a half: " + this.t.fromServer(() -> ship.position() + " in " + ship.level().dimension().identifier() + ", the goal is at " + to.get()));
            Vec3 way = this.t.fromServer(() -> to.get().subtract(this.p(pilot).getEyePosition()));
            pilot.look((float) Math.toDegrees(Math.atan2(-way.x, way.z)), (float) Math.toDegrees(-Math.atan2(way.y, way.horizontalDistance())));
            pilot.keys(FORWARD);
            sleep(100);
        }
        pilot.keys(Input.EMPTY);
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

    private void sun() {
        this.in(this.a);
        Rig ship = this.ship(RigType.FIGHTER, this.a);
        this.launch(ship, this.a);
        this.t.onServer(() -> ship.moveTo(Orbit.SUN.add(SolarSystem.WARM - 4, 0, 0)));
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
        check(this.t.fromServer(() -> this.one(RigType.FIGHTER).fuel) == 44 && this.a.wasTold("It's back"), "it came back with other fuel, or without a word");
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
            this.g.level().getChunk((int) between.x >> 4, (int) between.z >> 4);
            this.g.level().waitForEntities(net.minecraft.world.level.ChunkPos.containing(BlockPos.containing(between)), 1);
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
            r.moveTo(home.center().add(home.radius + 5, -40, 0));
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
            this.t.onServer(() -> extra.forEach(this.g::unmake));
        }
    }
}
