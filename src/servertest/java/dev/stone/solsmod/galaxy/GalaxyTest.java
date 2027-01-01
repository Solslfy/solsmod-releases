package dev.stone.solsmod.galaxy;

import static dev.stone.solsmod.servertest.ServerTests.check;
import static dev.stone.solsmod.servertest.ServerTests.sleep;

import com.stone.wirelessredstone.WirelessRedstone;
import com.stone.wirelessredstone.WirelessRedstoneBlockEntity;
import com.stone.wirelessredstone.network.ConfigurePayload;
import dev.stone.solsmod.SolsMod;
import dev.stone.solsmod.copycat.CopycatPanelBlock;
import dev.stone.solsmod.sensor.BlockSensorBlock;
import dev.stone.solsmod.sensor.BlockSensorBlockEntity;
import dev.stone.solsmod.sensor.SensorPayloads;
import dev.stone.solsmod.servertest.ServerTests;
import dev.stone.solsmod.servertest.TestClient;
import dev.stone.solsmod.sorter.SorterHopperBlockEntity;
import dev.stone.solsmod.sorter.SorterPayloads;
import dev.stone.solsmod.sub.SubServers;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/** Galaxy sub servers. In this package to look inside, but everything a player does goes through their client. */
public final class GalaxyTest {
    private static final String NAME = "galtest";
    private static final Input FORWARD = new Input(true, false, false, false, false, false, false);

    public static void register(Map<String, ServerTests.Test> tests) {
        tests.put("galaxy: everyone gets their own planet", t -> new GalaxyTest(t).ownPlanet());
        tests.put("galaxy: enough of every ore, close to the top", t -> new GalaxyTest(t).enoughOre());
        tests.put("galaxy: several kinds of land on every planet", t -> new GalaxyTest(t).lands());
        tests.put("galaxy: planets from before stay as they are", t -> new GalaxyTest(t).oldLand());
        tests.put("galaxy: nothing floats over the starter path", t -> new GalaxyTest(t).clearPath());
        tests.put("galaxy: starter house", t -> new GalaxyTest(t).house());
        tests.put("galaxy: a house from before stays as it was", t -> new GalaxyTest(t).oldHouse());
        tests.put("galaxy: a planet can't be made bigger", t -> new GalaxyTest(t).staysTheSize());
        tests.put("galaxy: a planet that was growing is finished", t -> new GalaxyTest(t).grows());
        tests.put("galaxy: a small planet from before that was growing is finished", t -> new GalaxyTest(t).oldGrows());
        tests.put("galaxy: giving up resets the planet", t -> new GalaxyTest(t).givesUp());
        tests.put("galaxy: giving up, a restart halfway and when it isn't possible", t -> new GalaxyTest(t).givesUpHalfway());
        tests.put("galaxy: visitors and helpers", t -> new GalaxyTest(t).visitors());
        tests.put("galaxy: the map says which planet an owner is on", t -> new GalaxyTest(t).whereOwnersAre());
        tests.put("galaxy: a disguise isn't given away", t -> new GalaxyTest(t).disguised());
        tests.put("galaxy: ops go to any planet", t -> new GalaxyTest(t).moderator());
        tests.put("galaxy: a rank can moderate", t -> new GalaxyTest(t).rankModerator());
        tests.put("galaxy: the last three ages", t -> new GalaxyTest(t).lastAges());
        tests.put("galaxy: ages, workshop and machines", t -> new GalaxyTest(t).workshop());
        tests.put("galaxy: ages from before are still the same", t -> new GalaxyTest(t).savedAges());
        tests.put("galaxy: paying with parts", t -> new GalaxyTest(t).paysWithParts());
        tests.put("galaxy: guns", t -> new GalaxyTest(t).guns());
        tests.put("galaxy: models", t -> new GalaxyTest(t).models());
        tests.put("galaxy: ships", t -> new GalaxyTest(t).ships());
        tests.put("galaxy: shield and friends", t -> new GalaxyTest(t).shield());
        tests.put("galaxy: a shield can be seen", t -> new GalaxyTest(t).seen());
        tests.put("galaxy: ops change shields", t -> new GalaxyTest(t).opShield());
        tests.put("galaxy: shields that are always on", t -> new GalaxyTest(t).foreverShield());
        tests.put("galaxy: invasion", t -> new GalaxyTest(t).invasion());
        tests.put("galaxy: invasion that fails", t -> new GalaxyTest(t).failedInvasion());
        tests.put("galaxy: planet cracker", t -> new GalaxyTest(t).cracker());
        tests.put("galaxy: station and shield can't be touched", t -> new GalaxyTest(t).untouchable());
        tests.put("galaxy: a shield covers sorter hoppers, sensors and wireless redstone", t -> new GalaxyTest(t).shieldedSettings());
        tests.put("galaxy: two in a ship", t -> new GalaxyTest(t).crew());
        tests.put("galaxy: quitting the game in a ship", t -> new GalaxyTest(t).quits());
        tests.put("galaxy: logging in without a lobby", t -> new GalaxyTest(t).noLobby());
        tests.put("galaxy: server crash after joining", t -> new GalaxyTest(t).crash());
        tests.put("galaxy: crash right after a new start", t -> new GalaxyTest(t).crashAfterStart());
        tests.put("galaxy: restart with a planet cracker", t -> new GalaxyTest(t).crackerRestart());
        tests.put("galaxy: with the death ban on", t -> new GalaxyTest(t).deathBan());
        tests.put("galaxy: saved and loaded", t -> new GalaxyTest(t).saved());
        tests.put("galaxy: machines of a planet that's gone", t -> new GalaxyTest(t).goneWithThePlanet());
        tests.put("galaxy: deleting it", t -> {
            new GalaxyTest(t);
            t.command("solsmod-sub delete " + NAME + " confirm");
            t.waitFor("the galaxy to be gone", () -> Galaxy.named(NAME) == null && !SubServers.names().contains(NAME));
        });
    }

    private final ServerTests t;
    private final Galaxy g;
    private TestClient a;
    private TestClient b;

    private GalaxyTest(ServerTests t) {
        this.t = t;
        if (!t.fromServer(() -> SubServers.names().contains(NAME))) {
            t.onServer(() -> com.zack858.orbitalstrikewemmbu.OrbitalStrikeWemmbuMod.mainConfig().setDeathBanEnabled(true)); // a new galaxy has it off anyway
            t.command("solsmod-sub create " + NAME + " galaxy 12345");
        }
        this.g = t.fromServer(() -> Galaxy.named(NAME));
        check(this.g != null, "no galaxy was made");
        this.a = t.join("GalA");
        this.b = t.join("GalB");
    }

    // ------------------------------------------------------------------ helpers

    private ServerPlayer p(TestClient c) {
        return this.t.player(c);
    }

    private Civ civ(TestClient c) {
        return this.g.civ(c.uuid());
    }

    private Planet home(TestClient c) {
        return this.g.home(this.civ(c));
    }

    /** Both join, land on their planets, alive and in survival, and the shield is off unless a test wants it. */
    private void in(TestClient... who) {
        this.t.onServer(() -> {
            // what a test that failed halfway may have left behind
            for (Invasion i : List.copyOf(this.g.invasions)) {
                i.hide();
                this.g.invasions.remove(i);
            }
            this.g.level().getEntitiesOfClass(net.minecraft.world.entity.monster.skeleton.Skeleton.class, new net.minecraft.world.phys.AABB(-3000, -60, -3000, 3000, 400, 3000), Invasion::isTrooper).forEach(Entity::discard);
        });
        for (TestClient c : who) {
            this.t.onServer(() -> SubServers.join(this.p(c), NAME));
            if (this.t.fromServer(() -> this.p(c).isDeadOrDying())) {
                c.respawn();
                this.t.waitFor(c.name + " to be alive", () -> this.p(c).isAlive());
            }
            this.t.waitFor(c.name + " to have a planet", () -> this.civ(c) != null && this.home(c) != null && this.g.online(c.uuid()) != null);
            this.t.onServer(() -> {
                this.p(c).setGameMode(GameType.SURVIVAL);
                this.p(c).stopRiding();
                this.g.toHome(this.p(c), this.civ(c));
                this.civ(c).shield = 0;
                this.p(c).setHealth(20);
            });
            this.ready(c);
        }
        // what someone dropped dying in an earlier test would be picked up in the middle of this one
        this.t.command("execute in solsmod:sub_" + NAME + " run kill @e[type=item]");
        sleep(100);
    }

    private void ready(TestClient c) {
        try {
            this.t.waitFor("the chunks around " + c.name, () -> this.p(c).level().isPositionEntityTicking(this.p(c).blockPosition()));
        } catch (AssertionError e) {
            throw new AssertionError(e.getMessage() + ". " + this.t.where(c), e);
        }
        sleep(600);
    }

    /** The galaxy menu is open, also for the player: a click before that goes to the menu that was open before and does nothing. */
    private boolean menuOpen(TestClient c) {
        return this.p(c).containerMenu instanceof GalaxyMenu m && c.menu() == m.containerId;
    }

    private void hold(TestClient c, Gear gear) {
        this.t.onServer(() -> {
            ItemStack s = gear.stack();
            s.setCount(gear.amount);
            this.p(c).getInventory().setItem(c.slot(), s);
        });
        sleep(200);
    }

    private int count(TestClient c, Predicate<ItemStack> what) {
        return this.t.fromServer(() -> {
            int n = 0;
            for (int i = 0; i < 36; i++) {
                ItemStack s = this.p(c).getInventory().getItem(i);
                n += what.test(s) ? s.getCount() : 0;
            }
            return n;
        });
    }

    private String items(TestClient c) {
        return this.t.fromServer(() -> {
            StringBuilder out = new StringBuilder("holding slot " + this.p(c).getInventory().getSelectedSlot());
            for (int i = 0; i < 36; i++) {
                ItemStack s = this.p(c).getInventory().getItem(i);
                out.append(s.isEmpty() ? "" : ", " + i + ": " + s.getCount() + " " + s.getHoverName().getString());
            }
            return out.toString();
        });
    }

    /** A flat place around the player to put things on. */
    private BlockPos floor(TestClient c) {
        BlockPos feet = this.t.fromServer(() -> {
            BlockPos at = this.p(c).blockPosition();
            ServerLevel level = this.g.level();
            for (BlockPos pos : BlockPos.betweenClosed(at.offset(-7, -1, -7), at.offset(7, 9, 7))) {
                level.setBlockAndUpdate(pos, pos.getY() == at.getY() - 1 ? Blocks.STONE.defaultBlockState() : Blocks.AIR.defaultBlockState());
            }
            return at.immutable();
        });
        sleep(400);
        return feet;
    }

    private Rig rig(RigType type) {
        return Rig.all().stream().filter(r -> r.type == type && r.root.level() == this.g.level()).findFirst().orElse(null);
    }

    private void clearRigs() {
        this.t.onServer(() -> Rig.all().stream().filter(r -> r.root.level() == this.g.level()).forEach(Rig::remove));
    }

    private int boxOf(Rig r) {
        return this.t.fromServer(() -> this.g.level().getEntitiesOfClass(net.minecraft.world.entity.Interaction.class, r.bounds(r.position()).inflate(1), e -> Rig.of(e) == r)
            .stream().findFirst().map(Entity::getId).orElse(-1));
    }

    private Rig place(TestClient c, Gear gear, BlockPos on) {
        this.hold(c, gear);
        int before = this.count(c, s -> Gear.of(s) == gear);
        c.useOn(on, false);
        this.t.waitFor(c.name + " to place a " + gear.title, () -> this.rig(RigType.of(gear)) != null);
        int after = this.count(c, s -> Gear.of(s) == gear);
        check(after == before - 1, "placing a " + gear.title + " should use one up, but there were " + before + " and now " + after + ": " + this.items(c));
        sleep(400);
        return this.t.fromServer(() -> this.rig(RigType.of(gear)));
    }

    private void board(TestClient c, Rig r) {
        this.t.onServer(() -> this.p(c).getInventory().setItem(c.slot(), ItemStack.EMPTY));
        sleep(200);
        c.useOn(this.boxOf(r), false);
        this.t.waitFor(c.name + " to get in", () -> Rig.under(this.p(c)) == r);
        sleep(300);
    }


    // ------------------------------------------------------------------ tests

    private void ownPlanet() {
        this.t.onServer(() -> SubServers.join(this.p(this.a), NAME));
        this.t.waitFor("GalA's planet", () -> this.civ(this.a) != null && this.home(this.a) != null);
        check(this.t.fromServer(() -> this.g.shielded(this.home(this.a))), "a new home should be shielded");
        this.in(this.a, this.b);
        Planet pa = this.t.fromServer(() -> this.home(this.a));
        Planet pb = this.t.fromServer(() -> this.home(this.b));
        check(pa != pb, "they got the same planet");
        check(this.t.fromServer(() -> this.g.planetAt(this.p(this.a).position()) == pa && this.p(this.a).onGround() || !this.g.level().getBlockState(this.p(this.a).blockPosition().below()).isAir()),
            "GalA should stand on their planet, is at " + this.t.fromServer(() -> this.p(this.a).position()));
        check(this.count(this.a, Galaxy::isGuide) == 1, "no Galaxy Guide");
        Map<String, Integer> ore = this.t.fromServer(() -> pa.shape().oreCount());
        System.out.println("SOLSTEST ore on a planet: " + ore);
        // what the shape says is really in the world, and there's nothing outside the planet
        int[] found = new int[2];
        this.slices(pa.x() - 90, pa.x() + 90, (from, to) -> {
            for (BlockPos pos : BlockPos.betweenClosed(from, 5, pa.z() - 90, to, 180, pa.z() + 90)) {
                var state = this.g.level().getBlockState(pos);
                if (state.is(Blocks.IRON_ORE) || state.is(Blocks.DEEPSLATE_IRON_ORE)) {
                    found[0]++;
                }
                if (!state.isAir() && Vec3.atCenterOf(pos).distanceTo(pa.center()) > pa.skyRadius()) {
                    found[1]++;
                }
            }
        });
        check(found[0] > 4000, "only " + found[0] + " iron ore in the planet");
        check(found[1] == 0, found[1] + " blocks float outside the planet");
        this.t.onServer(() -> check(SubServers.portalTarget(this.t.server, this.g.level(), Level.NETHER) == null, "portals should lead nowhere"));
        // the quick ways out are closed
        BlockPos before = this.t.fromServer(() -> this.p(this.a).blockPosition());
        for (String command : List.of("rtp", "home", "back", "tpa GalB")) {
            this.a.command(command);
        }
        sleep(1500);
        check(this.t.fromServer(() -> this.p(this.a).blockPosition()).distManhattan(before) < 3, "a teleport command worked in the galaxy");
        // falling off the edge
        this.t.onServer(() -> this.p(this.a).teleportTo(pa.x() + pa.radius + 5.5, 5, pa.z() + 0.5));
        this.t.waitFor("gravity to pull GalA back", () -> this.p(this.a).getY() > Planet.CENTER_Y);
        check(this.t.fromServer(() -> this.p(this.a).isAlive()), "falling off killed them");
        // dying: back home
        this.t.onServer(() -> this.p(this.a).kill(this.g.level()));
        this.t.waitFor("GalA to die", () -> this.p(this.a).isDeadOrDying());
        this.a.respawn();
        this.t.waitFor("GalA to respawn at home", () -> this.p(this.a).isAlive() && this.g.planetAt(this.p(this.a).position()) == pa);
    }

    /** What one player needs for every age, and one of everything in the workshop, at least one and a half times. */
    private void enoughOre() {
        Map<String, Double> need = new java.util.TreeMap<>();
        List<List<Cost>> all = new java.util.ArrayList<>();
        for (Age age : Age.values()) {
            all.add(age.cost);
        }
        for (Gear gear : Gear.values()) {
            all.add(gear.cost);
        }
        // ore and how many of the thing one block of it gives at least, on average
        Map<String, Object[]> from = Map.of("iron_ingot", new Object[]{"iron", 1.0}, "copper_ingot", new Object[]{"copper", 3.0}, "gold_ingot", new Object[]{"gold", 1.0},
            "redstone", new Object[]{"redstone", 4.0}, "lapis_lazuli", new Object[]{"lapis", 5.0}, "diamond", new Object[]{"diamond", 1.0}, "quartz", new Object[]{"quartz", 1.0},
            "emerald", new Object[]{"emerald", 1.0}, "netherite_scrap", new Object[]{"debris", 1.0}, "coal", new Object[]{"coal", 1.0});
        for (List<Cost> costs : all) {
            for (Cost c : costs) {
                Object[] ore = from.get(c.id());
                if (ore != null) {
                    need.merge((String) ore[0], c.count() / (Double) ore[1], Double::sum);
                    if (c.id().endsWith("_ingot")) {
                        need.merge("coal", c.count() / 8.0, Double::sum);
                    }
                }
            }
        }
        System.out.println("SOLSTEST ore needed for everything: " + need);
        for (int seed = 1; seed <= 6; seed++) {
            Planet planet = Planet.make(seed, seed, 5, seed * 7919L);
            Map<String, Integer> has = planet.shape().oreCount();
            need.forEach((ore, count) -> check(has.getOrDefault(ore, 0) >= count * 1.5, planet.type + " has " + has.getOrDefault(ore, 0) + " " + ore + ", but everything needs " + count + ": " + has));
            int shallow = 0;
            int iron = 0;
            int blocks = 0;
            for (int x = -planet.radius; x <= planet.radius; x++) {
                for (int z = -planet.radius; z <= planet.radius; z++) {
                    for (int y = GalaxyGenerator.LOW; y <= GalaxyGenerator.HIGH; y++) {
                        var s = planet.shape().at(x, y, z);
                        blocks += s == null ? 0 : 1;
                        if (s != null && (s.is(Blocks.IRON_ORE) || s.is(Blocks.DEEPSLATE_IRON_ORE))) {
                            iron++;
                            shallow += planet.shape().top(x, z) - y <= 20 ? 1 : 0;
                        }
                    }
                }
            }
            System.out.println("SOLSTEST " + planet.type + ": " + blocks + " blocks, " + has + ", " + shallow + " of " + iron + " iron within 20 blocks of the top");
            check(shallow * 2 > iron, "most iron should be close to the top, but only " + shallow + " of " + iron + " is");
        }
    }

    private void house() {
        TestClient fresh = this.t.join("GalHouse");
        this.in(fresh);
        Planet home = this.t.fromServer(() -> this.home(fresh));
        BlockPos chest = this.t.fromServer(() -> {
            ServerLevel level = this.g.level();
            Map<String, Integer> found = new java.util.TreeMap<>();
            BlockPos at = null;
            for (BlockPos pos : BlockPos.betweenClosed(home.spawn().offset(6, -6, -6), home.spawn().offset(20, 12, 6))) {
                String id = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(level.getBlockState(pos).getBlock()).getPath();
                if (List.of("red_bed", "chest", "furnace", "crafting_table", "lantern", home.type.wood + "_door", "wall_torch").contains(id)) {
                    found.merge(id, 1, Integer::sum);
                    at = id.equals("chest") ? pos.immutable() : at;
                }
            }
            check(found.size() == 7 && found.get("red_bed") == 2 && found.get(home.type.wood + "_door") == 2, "the house has only " + found);
            check(level.getBlockEntity(at) instanceof net.minecraft.world.Container c && c.countItem(Items.BREAD) == 16 && c.countItem(Items.BUCKET) == 1, "the chest isn't filled");
            BlockPos door = at.offset(-5, 0, -2);
            check(level.getBlockState(door.offset(7, 9, 0)).is(Blocks.CAMPFIRE), "no smoking chimney");
            check(BlockPos.betweenClosedStream(door.offset(-7, -6, 0), door.offset(-7, 4, 0)).anyMatch(q -> level.getBlockState(q).is(Blocks.DIRT_PATH)) || home.type == PlanetType.DESERT, "no path to the door");
            check(!level.getBlockState(door.offset(6, 5, 0)).is(Blocks.GLASS_PANE), "a window looks into the chimney");
            // nothing is in the way from the path, over the porch and through the door
            for (int x = -4; x < 0; x++) {
                for (int y = 0; y < 2; y++) {
                    var there = level.getBlockState(door.offset(x, y, 0));
                    check(there.getCollisionShape(level, door.offset(x, y, 0)).isEmpty(), there + " is in the way to the door");
                }
            }
            // the bed and the door still stand after something next to them changed
            level.setBlockAndUpdate(at.above(), Blocks.STONE.defaultBlockState());
            level.removeBlock(at.above(), false);
            return at;
        });
        // they can walk in and open it, and sleep there
        this.t.onServer(() -> SubServers.teleportTo(this.p(fresh), this.g.level(), Vec3.atBottomCenterOf(chest.offset(-1, 0, -1)), 0, 0));
        sleep(500);
        check(this.t.fromServer(() -> this.g.level().noCollision(this.p(fresh))), "there's no room to stand in the house");
        fresh.useOn(chest, false);
        this.t.waitFor("the chest to open", () -> this.p(fresh).containerMenu instanceof net.minecraft.world.inventory.ChestMenu && fresh.menu() != 0);
        this.t.onServer(() -> this.p(fresh).closeContainer());
        this.t.leave(fresh);
    }

    private void pay(TestClient c, List<Cost> costs) {
        this.t.onServer(() -> {
            this.p(c).getInventory().clearContent();
            for (Cost cost : costs) {
                for (int left = cost.count(); left > 0; left -= 64) {
                    this.p(c).getInventory().add(cost.stack().copyWithCount(Math.min(64, left)));
                }
            }
        });
    }

    private void waitGrown(Planet p) {
        this.waitWorking(p.name + " to finish growing", () -> !p.growing());
    }

    /** Planets grow and are reset a few milliseconds each tick, which takes minutes on a busy machine: only a minute without any progress is too long. */
    private void waitWorking(String what, java.util.function.BooleanSupplier done) {
        long since = System.currentTimeMillis();
        int before = 0;
        while (!this.t.fromServer(done::getAsBoolean)) {
            int now = this.t.fromServer(() -> this.g.planets().stream().mapToInt(p -> p.grown * 7 + p.reset * 3 + p.column).sum());
            if (now != before) {
                before = now;
                since = System.currentTimeMillis();
            }
            check(System.currentTimeMillis() - since < 60_000, "waited a minute for " + what);
            sleep(200);
        }
    }

    /**
     * What isn't as a planet that grew to this size should be: what a chunk already had stays, and the next size adds to
     * it. A chunk nobody had seen yet is made at the size of that moment, so each may start with another size. The room
     * and the tower of this test are up to 200 blocks.
     */
    private void checkBlocks(Planet p) {
        List<PlanetShape> sizes = this.t.fromServer(() -> java.util.Arrays.stream(Planet.RADII).filter(r -> r <= p.radius).mapToObj(p::shape).toList());
        Map<String, Integer> all = new java.util.TreeMap<>();
        this.chunks(p, p.radius + 6, (cx, cz) -> {
            Map<String, Integer> least = null;
            for (int from = 0; from < sizes.size() && (least == null || !least.isEmpty()); from++) {
                Map<String, Integer> now = this.differs(p, cx, cz, sizes.subList(from, sizes.size()));
                least = least == null || total(now) < total(least) ? now : least;
            }
            least.forEach((kind, count) -> all.merge(kind, count, Integer::sum));
        });
        check(total(all) < 200, total(all) + " blocks aren't what a planet of " + p.radius + " has: " + all);
    }

    private interface Two {
        void at(int a, int b);
    }

    /** Looks at a lot of blocks in small steps, each its own call: the server has to go on in between, or players time out. */
    private void slices(int from, int to, Two look) {
        for (int i = from; i <= to; i += 8) {
            int x = i;
            this.t.onServer(() -> look.at(x, Math.min(to, x + 7)));
        }
    }

    /** The same for every chunk this close to a planet. */
    private void chunks(Planet p, int reach, Two look) {
        for (int i = p.x() - reach >> 4; i <= p.x() + reach >> 4; i++) {
            for (int j = p.z() - reach >> 4; j <= p.z() + reach >> 4; j++) {
                int cx = i;
                int cz = j;
                this.t.onServer(() -> look.at(cx, cz));
            }
        }
    }

    private static int total(Map<String, Integer> counts) {
        return counts.values().stream().mapToInt(Integer::intValue).sum();
    }

    private Map<String, Integer> differs(Planet p, int cx, int cz, List<PlanetShape> sizes) {
        Map<String, Integer> kinds = new java.util.TreeMap<>();
        for (BlockPos pos : BlockPos.betweenClosed(cx * 16, GalaxyGenerator.LOW, cz * 16, cx * 16 + 15, GalaxyGenerator.HIGH, cz * 16 + 15)) {
            int x = pos.getX() - p.x();
            int z = pos.getZ() - p.z();
            net.minecraft.world.level.block.state.BlockState want = null;
            for (PlanetShape size : sizes) {
                if (size.covers(x, pos.getY(), z)) {
                    want = size.at(x, pos.getY(), z);
                    break;
                }
            }
            var has = this.g.level().getBlockState(pos);
            // grass turns to dirt and back, plants and leaves come and go by themselves
            boolean plant = want != null && (want.is(net.minecraft.tags.BlockTags.LEAVES) || want.is(Blocks.CACTUS));
            boolean right = want == null ? has.isAir() || !has.isSolid() : want.is(has.getBlock()) || !want.isSolid() || plant || !IslandShape.rock(want) && !has.isAir();
            if (!right) {
                kinds.merge((want == null ? "nothing" : want.getBlock().getDescriptionId().substring(16)) + " is " + has.getBlock().getDescriptionId().substring(16), 1, Integer::sum);
            }
        }
        return kinds;
    }

    /** The server starts with this Solsmod while an older one was making this planet bigger, and had put none of the new land on the disk. */
    private Planet wasGrowing(Planet p, int size) {
        return this.t.fromServer(() -> {
            net.minecraft.nbt.CompoundTag t = p.save();
            t.putInt("from", p.radius);
            t.putInt("radius", size);
            t.putInt("grown", 0);
            Planet read = Planet.load(t);
            check(read.growing() && read.from == p.radius && read.radius == size, "a planet that was growing isn't read right");
            this.g.add(read);
            return read;
        });
    }

    /** No command and no button makes a planet bigger, whatever they carry; one that was made bigger before stays like that. */
    private void staysTheSize() {
        TestClient fresh = this.t.join("GalStay");
        this.in(fresh);
        Planet p = this.t.fromServer(() -> this.home(fresh));
        check(this.t.fromServer(() -> p.radius) == Planet.RADIUS, "a new planet should be " + Planet.RADIUS + " blocks from its middle to its rim");
        List<Cost> plenty = List.of(new Cost("cobblestone", 384), new Cost("iron_ingot", 160), new Cost("coal", 64), new Cost("copper_ingot", 64), new Cost("gold_ingot", 64), new Cost("quartz", 64), new Cost("diamond", 64));
        this.pay(fresh, plenty);
        String had = this.t.fromServer(() -> this.items(fresh));
        fresh.command("galaxy grow");
        fresh.command("galaxy");
        this.t.waitFor("the menu", () -> this.menuOpen(fresh));
        for (int slot = 0; slot < GalaxyMenu.AGES; slot++) {
            if (slot == GalaxyMenu.VISITORS || slot == GalaxyMenu.MAP) {
                continue; // they open another page
            }
            int at = slot;
            String name = this.t.fromServer(() -> this.p(fresh).containerMenu.getSlot(at).getItem().getHoverName().getString());
            check(!name.contains("bigger"), "the menu still has " + name);
            fresh.clickMenu(slot);
        }
        sleep(500);
        this.t.onServer(() -> {
            check(this.home(fresh) == p && p.radius == Planet.RADIUS && !p.growing(), "it grew to " + p.radius);
            check(this.items(fresh).equals(had), "it cost them something: " + this.items(fresh));
            check(this.g.server.getCommands().getDispatcher().getRoot().getChild("galaxy").getChild("grow") == null, "/galaxy grow is still there");
            this.p(fresh).closeContainer();
            net.minecraft.nbt.CompoundTag big = p.save();
            big.remove("land");
            big.putInt("radius", Planet.RADII[2]);
            big.putInt("from", Planet.RADII[1]);
            Planet read = Planet.load(big);
            check(read.radius == Planet.RADII[2] && !read.growing() && read.shape() instanceof IslandShape, "a planet that was made bigger before doesn't keep its size");
        });
        this.t.leave(fresh);
    }

    /** Gives someone a home of before 1.100.0, with one kind of land, where nobody has been yet. */
    private Planet older(TestClient c, int id, int cell) {
        Planet p = new Planet(id, cell, cell, 4200L + id, PlanetType.TERRA, Planet.RADII[0], 0, "Older-" + id);
        this.t.onServer(() -> {
            this.home(c).owner = null;
            this.g.add(p);
            p.owner = c.uuid();
            this.civ(c).home = p.id;
            this.g.toHome(this.p(c), this.civ(c));
        });
        this.ready(c);
        return p;
    }

    private void grows() {
        TestClient fresh = this.t.join("GalGrow");
        this.in(fresh);
        Planet first = this.older(fresh, 9004, 14);
        // a tower on the rim, a cellar, a room out in space with them in it, and a mob where the ground will be
        int r = Planet.RADII[0];
        BlockPos rim = new BlockPos(first.x() - r + 3, this.t.fromServer(() -> first.shape().top(-r + 3, 0)), first.z());
        BlockPos out = new BlockPos(first.x() - r - 7, rim.getY() - 3, first.z());
        this.t.onServer(() -> {
            for (int y = 1; y < 6; y++) {
                this.g.level().setBlockAndUpdate(rim.above(y), Blocks.GOLD_BLOCK.defaultBlockState());
            }
            this.g.level().setBlockAndUpdate(rim.offset(12, -7, 0), Blocks.STONE.defaultBlockState()); // or gravel falls in
            for (int y = 0; y < 3; y++) {
                this.g.level().setBlockAndUpdate(rim.offset(12, -8 - y, 0), Blocks.AIR.defaultBlockState());
            }
            for (BlockPos pos : BlockPos.betweenClosed(out.offset(-2, 0, -2), out.offset(2, 4, 2))) {
                boolean air = pos.getY() > out.getY() && pos.getY() < out.getY() + 4 && Math.abs(pos.getX() - out.getX()) < 2 && Math.abs(pos.getZ() - out.getZ()) < 2;
                this.g.level().setBlockAndUpdate(pos, air ? Blocks.AIR.defaultBlockState() : Blocks.DIAMOND_BLOCK.defaultBlockState());
            }
            SubServers.teleportTo(this.p(fresh), this.g.level(), Vec3.atBottomCenterOf(out.above()), 0, 0);
        });
        // both a few blocks deep in what will be ground, however high the land is there
        BlockPos mobIn = this.t.fromServer(() -> new BlockPos(first.x() - r - 8, first.shape(Planet.RADII[1]).top(-r - 8, 9) - 2, first.z() + 9));
        BlockPos shipIn = this.t.fromServer(() -> new BlockPos(first.x() - r - 7, first.shape(Planet.RADII[1]).top(-r - 7, -12) - 3, first.z() - 12));
        // they were just moved out here: a ship put down before its chunk is there can be taken out again and read back as another one
        this.t.waitFor("the chunk the ship goes in", () -> this.g.level().isPositionEntityTicking(shipIn));
        Zombie floating = this.zombie(mobIn);
        this.t.onServer(() -> floating.setNoGravity(true));
        Rig ship = this.t.fromServer(() -> Rig.place(this.g.level(), RigType.FIGHTER, Vec3.atBottomCenterOf(shipIn), 0, fresh.uuid(), null));
        Planet p = this.wasGrowing(first, Planet.RADII[1]);
        this.waitGrown(p);
        sleep(500);
        this.t.onServer(() -> {
            ServerLevel level = this.g.level();
            for (int y = 1; y < 6; y++) {
                check(level.getBlockState(rim.above(y)).is(Blocks.GOLD_BLOCK), "the tower on the rim is gone");
            }
            for (int y = 0; y < 3; y++) {
                check(level.getBlockState(rim.offset(12, -8 - y, 0)).isAir(), "the cellar was filled in with " + level.getBlockState(rim.offset(12, -8 - y, 0)) + " at " + (-8 - y) + " under " + p.shape().top(-r + 15, 0) + ", rim " + rim.getY());
            }
            for (BlockPos pos : BlockPos.betweenClosed(out.offset(-2, 0, -2), out.offset(2, 4, 2))) {
                boolean air = pos.getY() > out.getY() && pos.getY() < out.getY() + 4 && Math.abs(pos.getX() - out.getX()) < 2 && Math.abs(pos.getZ() - out.getZ()) < 2;
                check(air ? level.getBlockState(pos).isAir() : level.getBlockState(pos).is(Blocks.DIAMOND_BLOCK), "the room out there has " + level.getBlockState(pos) + " in it");
            }
            check(!level.getBlockState(out.below()).isAir(), "no land came up under the room");
            check(level.noCollision(this.p(fresh)) && this.p(fresh).blockPosition().equals(out.above()) && this.p(fresh).isAlive(), "they were moved out of their room to " + this.p(fresh).position());
            check(floating.isAlive() && level.noCollision(floating) && floating.getY() > mobIn.getY() + 2, "a mob is stuck in the new ground at " + floating.position() + (floating.isAlive() ? "" : ", dead") + ", it was at " + mobIn);
            check(!level.getBlockState(BlockPos.containing(ship.middle())).isSuffocating(level, BlockPos.containing(ship.middle())), "a ship is stuck in the new ground at " + ship.position() + (Rig.all().contains(ship) ? "" : ", and it was read in again meanwhile"));
            floating.discard();
            ship.remove();
            check(level.getBiome(new BlockPos(p.x() + p.radius - 2, rim.getY(), p.z())).is(p.type.biome), "the new land still has the biome of space");
        });
        this.checkBlocks(p);
        // while a backup pauses saving, a save doesn't put the new land on the disk, so it doesn't count
        this.t.onServer(() -> {
            p.grownSaved = 0;
            this.g.level().noSave = true;
            try {
                this.g.server.saveEverything(true, false, false);
                check(p.grownSaved == 0, "land that isn't on the disk counts as saved during a backup");
            } finally {
                this.g.level().noSave = false;
            }
            this.g.server.saveEverything(true, false, false);
            check(p.grownSaved == Integer.MAX_VALUE, "the new land doesn't count as saved after the backup");
        });
        // a crash before the new land was saved: what's done is left alone. And a drill (close to them, or it stands still) that had run out of ore
        // (the hole is at the very bottom: anywhere higher, the land below it would keep it open anyway)
        BlockPos dug = this.t.fromServer(() -> {
            BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos(p.x() + 71, GalaxyGenerator.LOW, p.z());
            while (this.g.level().getBlockState(at).isAir() && at.getY() < GalaxyGenerator.HIGH) {
                at.move(0, 1, 0);
            }
            return at.immutable();
        });
        Rig drill = this.t.fromServer(() -> {
            check(p.shape().at(71, dug.getY(), 0) != null, "no new land at " + dug);
            for (int y = 0; y < 3; y++) {
                this.g.level().setBlockAndUpdate(dug.above(y), Blocks.AIR.defaultBlockState());
            }
            Rig d = Rig.place(this.g.level(), RigType.DRILL, Vec3.atBottomCenterOf(rim.offset(8, p.shape().top(-r + 11, 0) - rim.getY() + 1, 0)), 0, fresh.uuid(), null);
            d.ores = new java.util.ArrayList<>();
            d.nextScan = this.g.level().getGameTime() + 12000;
            p.grown = 0;
            p.grownSaved = 0;
            Planet again = Planet.load(p.save());
            check(again.growing() && again.from == Planet.RADII[0] && again.radius == Planet.RADII[1], "a planet that's growing isn't saved right");
            return d;
        });
        this.waitGrown(p);
        check(this.t.fromServer(() -> this.g.level().getBlockState(dug).isAir() && this.g.level().getBlockState(dug.above(2)).isAir()), "a hole they dug was filled in after the restart");
        this.t.waitFor("the drill to find the new ore", () -> drill.ores != null && !drill.ores.isEmpty());
        this.t.onServer(drill::remove);
        this.checkBlocks(p);
        this.t.leave(fresh);
    }

    /** One of the small balls of before 1.92.0 was becoming the middle of a big planet: nothing on it moves, and it gets more ore. */
    private void oldGrows() {
        this.in(this.a);
        Planet ball = this.t.fromServer(() -> {
            Planet small = new Planet(9001, 11, 11, 4242L, PlanetType.FOREST, 41, 41, "Old Rock");
            this.g.add(small);
            small.owner = this.a.uuid();
            return small;
        });
        Planet read = Planet.load(this.withoutNew(ball.save()));
        check(read.old == 41 && read.radius == 41 && !read.growing() && read.shape() instanceof BallShape, "a planet saved by an older Solsmod isn't kept as it is");
        this.t.onServer(() -> SubServers.teleportTo(this.p(this.a), this.g.level(), this.g.standOn(ball), 0, 0));
        this.ready(this.a);
        BlockPos home = this.t.fromServer(ball::spawn);
        Map<BlockPos, net.minecraft.world.level.block.state.BlockState> before = new java.util.HashMap<>();
        this.t.onServer(() -> {
            this.g.level().setBlockAndUpdate(home.above(3), Blocks.GOLD_BLOCK.defaultBlockState());
            this.g.level().setBlockAndUpdate(home.below(9), Blocks.AIR.defaultBlockState());
            for (BlockPos pos : BlockPos.betweenClosed(ball.x() - 42, 40, ball.z() - 42, ball.x() + 42, 150, ball.z() + 42)) {
                if (ball.shape().covers(pos.getX() - ball.x(), pos.getY(), pos.getZ() - ball.z())) {
                    before.put(pos.immutable(), this.g.level().getBlockState(pos));
                }
            }
            this.p(this.a).getInventory().clearContent();
        });
        Planet p = this.wasGrowing(ball, Planet.RADII[0]);
        this.waitGrown(p);
        this.t.onServer(() -> {
            int ore = 0;
            int changed = 0;
            for (var e : before.entrySet()) {
                var now = this.g.level().getBlockState(e.getKey());
                if (now.is(e.getValue().getBlock())) {
                    continue;
                }
                String id = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(now.getBlock()).getPath();
                if (IslandShape.rock(e.getValue()) && (id.endsWith("_ore") || id.equals("ancient_debris"))) {
                    ore++;
                } else if (e.getValue().isSolid() && !e.getValue().is(Blocks.GRASS_BLOCK) && !e.getValue().is(Blocks.DIRT)) {
                    changed++;
                }
            }
            check(changed == 0, changed + " blocks of the old planet changed");
            check(ore > 1000, "only " + ore + " more ore in the old planet");
            check(this.g.level().getBlockState(home.above(3)).is(Blocks.GOLD_BLOCK) && this.g.level().getBlockState(home.below(9)).isAir(), "what they built or dug changed");
            int chests = 0;
            for (BlockPos pos : BlockPos.betweenClosed(p.x() + 44, 90, p.z() - 6, p.x() + 64, 140, p.z() + 6)) {
                chests += this.g.level().getBlockEntity(pos) instanceof net.minecraft.world.Container c && c.countItem(Items.BREAD) == 16 ? 1 : 0;
            }
            check(chests == 1, chests + " filled chests in the house on the new land");
            // can they walk off the old planet? never more than a few blocks up at once
            int last = p.shape().top(-41, 0);
            for (int x = -42; x > -62; x--) {
                int top = p.shape().top(x, 0);
                check(Math.abs(top - last) <= 3, "a wall of " + (top - last) + " at the old rim");
                last = top;
            }
        });
        this.t.onServer(() -> {
            p.owner = null;
            this.g.toHome(this.p(this.a), this.civ(this.a));
        });
    }

    /** Planets saved by an older Solsmod have the plain house built already: their shape must stay what it was. */
    private void oldHouse() {
        this.t.onServer(() -> {
            Planet fresh = new Planet(1, 1, 1, 99L, PlanetType.TERRA, Planet.RADII[0], 0, "Cottage");
            var saved = fresh.save();
            check(Planet.load(saved).house == 1, "a planet forgot it has a cottage");
            saved.remove("house");
            Planet old = Planet.load(saved);
            check(old.house == 0 && Planet.load(old.save()).house == 0, "an old planet got a new house");
            check(fresh.again().house == 1 && old.again().house == 1, "a planet that's reset should get the cottage");
            int f = old.shape().top(13, 0);
            BlockPos chimney = new BlockPos(17, f + 10 - Planet.CENTER_Y, 0);
            check(fresh.shape().at(chimney.getX(), f + 10, 0).is(Blocks.CAMPFIRE), "no cottage on a new planet");
            var there = old.shape().at(chimney.getX(), f + 10, 0);
            check(there == null || there.isAir(), "an old planet's house changed: " + there);
            check(old.shape().at(10, f + 1, 0).getBlock() instanceof net.minecraft.world.level.block.DoorBlock
                && old.shape().at(8, f + 1, 0) == null, "the plain house isn't there any more");
        });
    }

    /** Block for block what planets of before 1.100.0 were: chunks nobody has seen yet are still made from this. */
    private void oldLand() {
        check(Planet.load(Planet.make(1, 1, 1, 99L).save()).shape() instanceof LandShape, "a new planet forgot its lands");
        Map.of(new Planet(1, 1, 1, 4243L, PlanetType.TERRA, 64, 0, "x"), 559794578857151836L,
            new Planet(1, 1, 1, 4244L, PlanetType.FOREST, 64, 41, "x"), -815296576287352995L,
            new Planet(1, 1, 1, 4249L, PlanetType.ICE, 64, 0, "x"), -4539695003485030293L).forEach((planet, was) -> {
                var saved = planet.save();
                saved.remove("land");
                if (planet.type == PlanetType.FOREST) {
                    saved.remove("house"); // even older
                }
                Planet p = Planet.load(saved);
                check(p.radius == 64 && p.shape() instanceof IslandShape && p.lands().isEmpty(), "an old " + p.type + " planet became a new one");
                long hash = 7;
                for (int x = -68; x <= 68; x++) {
                    for (int z = -68; z <= 68; z++) {
                        for (int y = GalaxyGenerator.LOW; y <= GalaxyGenerator.HIGH; y++) {
                            BlockState b = p.shape().at(x, y, z);
                            hash = hash * 31 + (b == null ? 0 : b.toString().hashCode());
                        }
                    }
                }
                check(hash == was, "an old " + p.type + " planet looks different: " + hash);
            });
    }

    /** One planet of each type in the world: all its lands are there, and every block can stay where it is. */
    private void lands() {
        java.util.Set<Land> seen = java.util.EnumSet.noneOf(Land.class);
        for (PlanetType type : PlanetType.values()) {
            Planet p = Planet.varied(9100 + type.ordinal(), -14, 10 + type.ordinal(), 777L + type.ordinal(), type, "Lands-" + type);
            this.t.onServer(() -> this.g.add(p));
            seen.addAll(p.lands());
            check(p.lands().size() == 6 && java.util.EnumSet.copyOf(p.lands()).size() == 6, type + " has " + p.lands());
            Map<Land, Integer> size = new java.util.EnumMap<>(Land.class);
            Map<String, Integer> wrong = new java.util.TreeMap<>();
            Map<String, Integer> kinds = new java.util.TreeMap<>();
            java.util.Set<String> biomes = new java.util.TreeSet<>();
            int around = 6;
            for (int cx = -around; cx < around; cx++) {
                int row = (p.x() >> 4) + cx;
                for (int i = -around; i < around; i++) {
                    int cz = i;
                    this.t.onServer(() -> { // one chunk at a time: the server has to go on in between, or players time out
                        ServerLevel level = this.g.level();
                        for (BlockPos pos : BlockPos.betweenClosed(row * 16, GalaxyGenerator.LOW, p.z() + cz * 16, row * 16 + 15, GalaxyGenerator.HIGH, p.z() + cz * 16 + 15)) {
                            BlockState s = level.getBlockState(pos);
                            if (s.isAir()) {
                                continue;
                            }
                            String id = BuiltInRegistries.BLOCK.getKey(s.getBlock()).getPath();
                            kinds.merge(id, 1, Integer::sum);
                            String problem = this.problem(level, pos, s);
                            if (problem != null) {
                                wrong.merge(id + " " + problem, 1, Integer::sum);
                            }
                        }
                    });
                }
            }
            for (int i = -p.radius; i <= p.radius; i += 2) {
                int x = i;
                this.t.onServer(() -> {
                    LandShape shape = (LandShape) p.shape();
                    for (int z = -p.radius; z <= p.radius; z += 2) {
                        if (shape.top(x, z) != Integer.MIN_VALUE) {
                            size.merge(shape.land(x, z), 4, Integer::sum);
                            biomes.add(this.g.level().getBiome(new BlockPos(p.x() + x, shape.top(x, z) + 1, p.z() + z)).unwrapKey().orElseThrow().identifier().getPath());
                        }
                    }
                });
            }
            System.out.println("SOLSTEST " + type + ": " + size + ", biomes " + biomes + ", " + kinds.size() + " kinds of blocks, wrong " + wrong);
            check(wrong.isEmpty(), type + " has blocks that can't stay where they are: " + wrong);
            check(size.size() == 6 && size.values().stream().allMatch(n -> n > 600), type + " has a land that's too small: " + size);
            check(biomes.size() == 6, type + " has only the biomes " + biomes);
            check(kinds.size() > 70 && kinds.getOrDefault("water", 0) > 200, type + " has only " + kinds);
            check(kinds.getOrDefault(type.wood + "_log", 0) + kinds.getOrDefault("oak_log", 0) + kinds.getOrDefault("birch_log", 0) > 60, type + " has too little wood: " + kinds);
        }
        check(seen.size() >= 18, "eight planets only have " + seen);
        // what a player is told about them
        this.in(this.b);
        this.mapSays(this.b, this.t.fromServer(() -> this.g.planet(9100)), Planet.RADIUS * 2 + " blocks wide");
        this.mapSays(this.b, this.t.fromServer(() -> this.g.planet(9100)), "Plains, mountains");
    }

    /** Tall grass and flowers that grew where the path goes left their top halves hanging over it. */
    private void clearPath() {
        java.util.List<String> floating = new java.util.ArrayList<>();
        for (PlanetType type : PlanetType.values()) {
            for (long seed = 0; seed < 12; seed++) {
                PlanetShape shape = Planet.varied(1, 1, 1, seed * 7919 + 5, type, "Path").shape();
                for (int x = 3; x <= 7; x++) {
                    for (int up = 1; up <= 2; up++) {
                        BlockState above = shape.at(x, shape.top(x, 0) + up, 0);
                        if (above != null) {
                            floating.add(type + " " + seed + " at " + x + ": " + BuiltInRegistries.BLOCK.getKey(above.getBlock()).getPath());
                        }
                    }
                }
            }
        }
        check(floating.isEmpty(), floating.size() + " blocks are over the starter path: " + floating);
    }

    /** Why this block wouldn't stay like this once something next to it changes, or null when it's fine. */
    private String problem(ServerLevel level, BlockPos pos, BlockState s) {
        if (!s.canSurvive(level, pos)) {
            return "can't be on " + BuiltInRegistries.BLOCK.getKey(level.getBlockState(pos.below()).getBlock()).getPath();
        }
        var distance = net.minecraft.world.level.block.state.properties.BlockStateProperties.DISTANCE;
        if (s.hasProperty(distance) && !s.getValue(net.minecraft.world.level.block.state.properties.BlockStateProperties.PERSISTENT)) {
            for (Direction side : Direction.values()) {
                BlockState next = level.getBlockState(pos.relative(side));
                if (next.is(net.minecraft.tags.BlockTags.LOGS) || next.hasProperty(distance) && next.getValue(distance) < s.getValue(distance)) {
                    return null;
                }
            }
            return "would decay";
        }
        if (s.is(Blocks.WATER)) {
            for (Direction side : List.of(Direction.DOWN, Direction.NORTH, Direction.SOUTH, Direction.EAST, Direction.WEST)) {
                if (level.getBlockState(pos.relative(side)).isAir()) {
                    return "runs out";
                }
            }
        }
        if ((s.is(Blocks.SAND) || s.is(Blocks.RED_SAND) || s.is(Blocks.GRAVEL)) && level.getBlockState(pos.below()).isAir() && pos.getY() > Planet.CENTER_Y + 5) {
            return "would fall";
        }
        return null;
    }

    /** The starter house's chest on this planet, or null when it's gone. */
    private net.minecraft.world.Container starterChest(Planet p) {
        for (BlockPos pos : BlockPos.betweenClosed(p.spawn().offset(6, -6, -6), p.spawn().offset(20, 12, 6))) {
            if (this.g.level().getBlockEntity(pos) instanceof net.minecraft.world.level.block.entity.ChestBlockEntity c) {
                return c;
            }
        }
        return null;
    }

    private void waitStarted(TestClient c) {
        this.waitWorking(c.name + " to start over on their reset planet", () -> !this.civ(c).startOver && this.home(c) != null && this.p(c).isAlive());
    }

    /** /galaxy giveup: everything they built and had is gone, and their planet is the one of their first day again. */
    private void givesUp() throws Exception {
        TestClient fresh = this.t.join("GalQuit");
        this.in(fresh, this.a);
        Planet was = this.wasGrowing(this.older(fresh, 9005, 15), Planet.RADII[3]); // made bigger with an older Solsmod: it's like any new one again
        this.waitGrown(was);
        BlockPos top = this.t.fromServer(was::spawn);
        BlockPos rim = new BlockPos(was.x() + 90, 120, was.z());
        BlockPos sky = new BlockPos(was.x() + 40, 250, was.z() + 90);
        Planet second = this.t.fromServer(() -> {
            ServerLevel level = this.g.level();
            for (BlockPos pos : List.of(top.above(6), rim, sky)) {
                level.setBlockAndUpdate(pos, Blocks.GOLD_BLOCK.defaultBlockState());
            }
            for (int y = 1; y < 30; y++) {
                level.setBlockAndUpdate(top.offset(-5, -y, -5), Blocks.AIR.defaultBlockState());
            }
            level.setBlockAndUpdate(top.offset(-4, 3, 4), Blocks.CHEST.defaultBlockState());
            ((net.minecraft.world.Container) level.getBlockEntity(top.offset(-4, 3, 4))).setItem(0, new ItemStack(Items.DIAMOND, 32));
            level.setBlockAndUpdate(top.offset(-9, 8, -9), Blocks.WATER.defaultBlockState());
            this.starterChest(was).clearContent();
            Entity cart = EntityTypes.CHEST_MINECART.create(level, EntitySpawnReason.COMMAND);
            cart.snapTo(top.getX() - 8.5, top.getY() + 2, top.getZ() + 0.5, 0, 0);
            level.addFreshEntity(cart);
            Rig.place(level, RigType.DRILL, Vec3.atBottomCenterOf(top.offset(3, 1, -8)), 0, fresh.uuid(), null);
            Rig.place(level, RigType.FIGHTER, Vec3.atBottomCenterOf(top.offset(-14, 6, 8)), 0, this.a.uuid(), null);
            // out where the biggest planet reaches, but the new one doesn't
            BlockPos far = new BlockPos(was.x() - 90, was.shape().top(-90, 0) + 1, was.z());
            level.setBlockAndUpdate(far.below(), Blocks.STONE.defaultBlockState());
            Rig.place(level, RigType.TANK, Vec3.atBottomCenterOf(far), 0, this.a.uuid(), null);
            level.setBlockAndUpdate(top.offset(112, 20, 0), Blocks.GOLD_BLOCK.defaultBlockState());
            Planet other = new Planet(9002, 12, 12, 4243L, PlanetType.FOREST, Planet.RADII[0], 0, "Second Rock");
            this.g.add(other);
            other.owner = fresh.uuid();
            this.civ(fresh).age = Age.INDUSTRIAL;
            this.civ(fresh).friends.add(this.a.uuid());
            this.p(fresh).getInventory().setItem(9, new ItemStack(Items.DIAMOND, 7));
            this.p(fresh).getEnderChestInventory().setItem(0, new ItemStack(Items.DIAMOND, 7));
            SubServers.teleportTo(this.p(this.a), level, Vec3.atBottomCenterOf(top.offset(112, 21, 0)), 0, 0); // on a platform outside the new planet's sky
            return other;
        });
        sleep(500);
        // it asks first
        fresh.command("galaxy giveup");
        sleep(500);
        check(this.t.fromServer(() -> this.home(fresh) == was && this.p(fresh).isAlive() && this.count(fresh, s -> s.is(Items.DIAMOND)) == 7), "it happened without confirming");
        long from = System.currentTimeMillis();
        fresh.command("galaxy giveup confirm");
        this.t.waitFor("GalQuit to give up", () -> this.civ(fresh).startOver);
        this.t.onServer(() -> this.p(fresh).getInventory().add(new ItemStack(Items.APPLE, 3))); // a friend gives them something
        this.waitStarted(fresh);
        System.out.println("SOLSTEST resetting a planet took " + (System.currentTimeMillis() - from) + " ms");
        sleep(500);
        Planet p = this.t.fromServer(() -> this.home(fresh));
        check(p.id == was.id && p.x() == was.x() && p.z() == was.z() && p.name.equals(was.name) && p.radius == Planet.RADIUS && p.lands().size() == 6, "they're on another planet: " + p.name + ", " + p.radius);
        Map<String, Integer> wrong = new java.util.TreeMap<>();
        this.chunks(p, 130, (cx, cz) -> this.differs(p, cx, cz, List.of(p.shape())).forEach((kind, count) -> wrong.merge(kind, count, Integer::sum)));
        this.t.onServer(() -> {
            ServerLevel level = this.g.level();
            check(total(wrong) < 20, total(wrong) + " blocks aren't like on a new planet: " + wrong);
            check(level.getBlockState(sky).isAir(), "a block high above the planet is still there");
            check(level.getFluidState(top.offset(-9, 8, -9)).isEmpty() && level.getFluidState(top.offset(-9, 7, -9)).isEmpty(), "their water is still there");
            check(this.starterChest(p) != null && this.starterChest(p).countItem(Items.BREAD) == 16, "the starter house's chest isn't filled again");
            check(level.getBiome(new BlockPos(p.x() + 112, 120, p.z())).is(GalaxyGenerator.SPACE), "its sky is still as big as before");
            net.minecraft.world.phys.AABB all = new net.minecraft.world.phys.AABB(p.x() - 100, 0, p.z() - 100, p.x() + 100, 300, p.z() + 100);
            check(level.getEntitiesOfClass(net.minecraft.world.entity.vehicle.minecart.MinecartChest.class, all).isEmpty(), "a chest minecart is still there");
            check(!level.getEntitiesOfClass(net.minecraft.world.entity.animal.Animal.class, all).isEmpty(), "there are no animals");
            check(this.rig(RigType.DRILL) == null, "their drill is still there");
            Rig parked = this.rig(RigType.FIGHTER);
            check(parked != null && !level.getBlockState(BlockPos.containing(parked.middle())).isSuffocating(level, BlockPos.containing(parked.middle())), "GalA's ship is gone or stuck");
            Rig tank = this.rig(RigType.TANK);
            check(tank != null && this.g.planetAt(tank.position()) == p && !level.getBlockState(BlockPos.containing(tank.position()).below()).isAir(), "GalA's tank " + (tank == null ? "is gone" : "is at " + tank.position()));
            check(level.getBlockState(top.offset(112, 20, 0)).isAir(), "a platform next to the planet is still there");
            check(this.g.planetAt(this.p(this.a).position()) == this.home(this.a) && this.p(this.a).isAlive(), "GalA wasn't sent home but is at " + this.p(this.a).position());
            check(this.g.planetAt(this.p(fresh).position()) == p && this.g.shielded(p), "they aren't on their planet, with a new shield");
            check(fresh.uuid().equals(second.owner), "they lost their other planet");
            check(this.civ(fresh).age == Age.BASIC && this.p(fresh).getEnderChestInventory().isEmpty(), "they kept their age or ender chest");
        });
        check(this.count(fresh, s -> s.is(Items.DIAMOND)) == 0 && this.count(fresh, Galaxy::isGuide) == 1 && this.count(fresh, s -> s.is(Items.APPLE)) == 3, "after starting over they have " + this.items(fresh));
        check(!this.file(fresh).contains("id:\"minecraft:diamond\"") && this.file(fresh).contains("solsmod_galaxy_guide"), "a crash now would undo starting over");
        this.clearRigs();
        this.t.onServer(() -> second.owner = null);
        this.t.leave(fresh);
    }

    private void givesUpHalfway() {
        TestClient fresh = this.t.join("GalQuitB");
        this.in(fresh, this.a);
        this.clearRigs();
        Planet was = this.t.fromServer(() -> this.home(fresh));
        // not in the middle of an attack, on their planet or by them
        for (boolean own : new boolean[]{false, true}) {
            this.t.onServer(() -> Invasion.start(this.g, this.p(own ? fresh : this.a), own ? this.home(this.a) : was, this.p(fresh).position()));
            fresh.command("galaxy giveup confirm");
            sleep(500);
            this.t.onServer(() -> {
                check(this.home(fresh) == was && !this.civ(fresh).startOver, own ? "they gave up while attacking someone" : "they gave up a planet that's under attack");
                for (Invasion i : List.copyOf(this.g.invasions)) {
                    i.hide();
                    this.g.invasions.remove(i);
                }
            });
        }
        // only stranded: home again, and nothing on the planet changes
        BlockPos gold = this.t.fromServer(was::spawn).above(6);
        this.t.onServer(() -> {
            this.g.level().setBlockAndUpdate(gold, Blocks.GOLD_BLOCK.defaultBlockState());
            this.p(fresh).teleportTo(was.x() + 199.5, 120, was.z() + 0.5);
        });
        fresh.command("galaxy stuck");
        sleep(300);
        check(this.t.fromServer(() -> this.p(fresh).isAlive()), "stuck didn't ask first");
        fresh.command("galaxy stuck confirm");
        this.t.waitFor("GalQuitB to die", () -> this.p(fresh).isDeadOrDying());
        fresh.respawn();
        this.t.waitFor("GalQuitB to be home", () -> this.p(fresh).isAlive() && this.g.planetAt(this.p(fresh).position()) == was);
        check(this.t.fromServer(() -> this.home(fresh) == was && this.g.level().getBlockState(gold).is(Blocks.GOLD_BLOCK)), "getting home changed the planet");
        // they give up in their ship and leave right away; nobody gets onto the planet meanwhile
        this.t.onServer(() -> {
            Rig ship = Rig.place(this.g.level(), RigType.FIGHTER, this.p(fresh).position().add(0, 30, 0), 0, fresh.uuid(), null);
            this.p(fresh).startRiding(ship.root, true, false);
        });
        fresh.command("galaxy giveup confirm");
        this.t.waitFor("GalQuitB to give up", () -> this.civ(fresh).startOver);
        Planet p = this.t.fromServer(() -> this.g.planet(was.id));
        sleep(1000);
        check(this.t.fromServer(() -> p.resetting() && this.p(fresh).position().distanceTo(Galaxy.station()) < 16 && this.rig(RigType.FIGHTER) == null), "they don't wait on the station, without their ship");
        fresh.command("galaxy giveup confirm"); // again
        sleep(200);
        check(this.t.fromServer(() -> this.g.planet(was.id) == p), "it started again from the beginning");
        this.t.onServer(() -> SubServers.toLobby(this.p(fresh)));
        this.t.onServer(() -> {
            this.civ(fresh).friends.add(this.a.uuid());
            this.p(this.a).teleportTo(p.x() + 0.5, 150, p.z() + 0.5);
        });
        sleep(500);
        this.t.onServer(() -> {
            check(this.g.planetAt(this.p(this.a).position()) != p, "a friend can be on a planet that's being reset");
            check(Invasion.refuse(this.g, this.p(this.a), p) != null, "it can be attacked while it's reset");
            check(p.resetSaved != Integer.MAX_VALUE && Planet.load(p.save()).reset == p.resetSaved, "a restart now would leave it half done");
            this.g.level().noSave = true; // a backup starts
        });
        try {
            this.t.waitFor("every chunk to be done", () -> p.reset == Galaxy.RESET_CHUNKS);
            sleep(500);
            check(this.t.fromServer(p::resetting), "it's done although it isn't on the disk");
        } finally {
            this.t.onServer(() -> this.g.level().noSave = false);
        }
        this.t.waitFor("the planet to be done", () -> !p.resetting());
        check(this.t.fromServer(() -> p.resetSaved == Integer.MAX_VALUE && this.civ(fresh).startOver && this.g.shielded(p) && this.g.level().getBlockState(gold).isAir()), "it isn't kept safe for them until they're back");
        this.t.onServer(() -> this.p(this.a).teleportTo(p.x() + 0.5, 150, p.z() + 0.5));
        this.t.waitFor("GalA to be sent home", () -> this.g.planetAt(this.p(this.a).position()) == this.home(this.a));
        check(this.t.fromServer(() -> { Civ read = Civ.load(this.civ(fresh).save(), 0); return read.startOver && read.again == p.id && !read.wiped; }), "a restart would forget which planet is theirs");
        // a restart halfway: it goes on from what was saved, and they wait for it when they come back
        this.t.onServer(() -> {
            this.g.level().setBlockAndUpdate(gold, Blocks.GOLD_BLOCK.defaultBlockState());
            p.reset = Galaxy.RESET_CHUNKS / 4 - 40;
            p.resetSaved = p.reset;
            SubServers.join(this.p(fresh), NAME);
        });
        sleep(300);
        check(this.t.fromServer(() -> this.civ(fresh).startOver && this.p(fresh).position().distanceTo(Galaxy.station()) < 16), "they're let onto a planet that isn't done");
        this.waitStarted(fresh);
        check(this.t.fromServer(() -> this.home(fresh) == p && this.g.planetAt(this.p(fresh).position()) == p && this.g.level().getBlockState(gold).isAir()), "it wasn't finished after the restart");
        // a normal player again: what they build stays, also when the world is saved
        this.t.onServer(() -> {
            this.g.level().setBlockAndUpdate(gold, Blocks.GOLD_BLOCK.defaultBlockState());
            this.g.server.saveEverything(true, false, false);
        });
        sleep(1000);
        check(this.t.fromServer(() -> this.g.level().getBlockState(gold).is(Blocks.GOLD_BLOCK) && !p.resetting()), "what they built afterwards was taken away");
        this.t.leave(fresh);
    }

    /** What an older Solsmod would have saved. */
    private net.minecraft.nbt.CompoundTag withoutNew(net.minecraft.nbt.CompoundTag t) {
        List.of("old", "from", "grown", "generator", "reset").forEach(t::remove);
        return t;
    }

    private boolean stays(TestClient c, Planet on) {
        this.t.onServer(() -> SubServers.teleportTo(this.p(c), this.g.level(), this.g.standOn(on), 0, 0));
        sleep(1200);
        return this.t.fromServer(() -> this.g.planetAt(this.p(c).position()) == on);
    }

    /** Someone with two planets is only on one of them, or on neither. */
    private void whereOwnersAre() {
        this.in(this.a, this.b);
        Planet home = this.t.fromServer(() -> this.home(this.a));
        Planet second = new Planet(9003, 13, 13, 4244L, PlanetType.FOREST, Planet.RADII[0], 0, "Twin Rock");
        this.t.onServer(() -> {
            second.owner = this.a.uuid();
            this.g.add(second);
        });
        try {
            this.mapSays(this.b, home, "Its owner is on it now");
            this.mapSays(this.b, second, "Its owner is playing, but not on it");
            this.t.onServer(() -> SubServers.teleportTo(this.p(this.a), this.g.level(), second.center().add(0, 20, 0), 0, 0));
            this.mapSays(this.b, second, "Its owner is on it now");
            this.mapSays(this.b, home, "Its owner is playing, but not on it");
            this.t.onServer(() -> SubServers.teleportTo(this.p(this.a), this.g.level(), Galaxy.station(), 0, 0));
            this.mapSays(this.b, home, "Its owner is playing, but not on it");
            this.mapSays(this.b, second, "Its owner is playing, but not on it");
        } finally {
            this.t.onServer(() -> second.owner = null);
        }
    }

    /** What the galaxy map tells this player about that planet. */
    private void mapSays(TestClient c, Planet about, String line) {
        c.command("galaxy map");
        this.t.waitFor(c.name + "'s map", () -> this.menuOpen(c));
        String lore = this.t.fromServer(() -> {
            for (int i = 0; i < 45; i++) {
                ItemStack s = this.p(c).containerMenu.getSlot(i).getItem();
                if (s.getHoverName().getString().equals(about.name)) {
                    return s.get(net.minecraft.core.component.DataComponents.LORE).lines().stream().map(net.minecraft.network.chat.Component::getString).toList().toString();
                }
            }
            return "nothing about " + about.name;
        });
        this.t.onServer(() -> this.p(c).closeContainer());
        check(lore.contains("[" + line + ",") || lore.contains(", " + line + ","), "the map tells " + c.name + " " + lore + " instead of " + line);
        sleep(300);
    }

    /** Guests on an open planet that's shielded get away again: in a ship they had packed up, and in the back of another guest's. */
    private void guestsShips(TestClient c, Planet pa) {
        this.clearRigs();
        check(this.stays(this.b, pa), "GalB can't visit the open planet");
        this.ready(c);
        BlockPos at = this.floor(c);
        this.t.onServer(() -> {
            this.p(c).getInventory().clearContent();
            this.g.level().setBlockAndUpdate(at.offset(0, 0, 3), Blocks.CHEST.defaultBlockState());
            this.g.hostile.remove(c.uuid());
        });
        // no blocks and no machines, on the ground or on a chest
        for (ItemStack no : List.of(new ItemStack(Items.STONE), Gear.DRILL.stack())) {
            this.t.onServer(() -> this.p(c).getInventory().setItem(c.slot(), no.copy()));
            sleep(200);
            c.useOn(at.offset(2, -1, 0), false);
            sleep(400);
            check(this.t.fromServer(() -> this.g.level().getBlockState(at.offset(2, 0, 0)).isAir() && Rig.all().stream().noneMatch(r -> r.type == RigType.DRILL)), "a guest placed " + no.getHoverName().getString());
        }
        // a ship, also when they click a chest, which stays closed
        Rig ship = this.place(c, Gear.DROPSHIP, at.offset(0, 0, 3));
        check(this.t.fromServer(() -> this.p(c).containerMenu == this.p(c).inventoryMenu && !this.g.hostile.containsKey(c.uuid())), "placing a ship on a chest opened it");
        check(this.t.fromServer(() -> c.uuid().equals(ship.owner())), "the ship isn't GalC's");
        // GalB can't take it, only come along once GalC is in, and get back in after getting out
        this.t.onServer(() -> {
            SubServers.teleportTo(this.p(this.b), this.g.level(), Vec3.atBottomCenterOf(at.offset(1, 0, 0)), 0, 0);
            this.p(this.b).getInventory().clearContent();
        });
        sleep(500);
        this.b.useOn(this.boxOf(ship), false);
        sleep(600);
        check(this.t.fromServer(() -> Rig.under(this.p(this.b)) == null && c.uuid().equals(ship.owner())), "a guest took another guest's ship");
        this.board(c, ship);
        for (int i = 0; i < 2; i++) {
            this.board(this.b, ship);
            check(this.t.fromServer(() -> ship.pilot() == this.p(c)), "GalB should sit in the back");
            this.t.onServer(() -> {
                this.p(this.b).stopRiding();
                SubServers.teleportTo(this.p(this.b), this.g.level(), Vec3.atBottomCenterOf(at.offset(1, 0, 0)), 0, 0);
            });
            sleep(500);
        }
        this.b.attack(this.boxOf(ship));
        sleep(400);
        check(this.t.fromServer(() -> ship.health == ship.type.health), "a guest can hurt another guest's ship");
        // but not into one the planet's owner sits in: they'd have it as soon as the owner gets out
        this.t.onServer(() -> {
            this.p(c).stopRiding();
            SubServers.teleportTo(this.p(this.a), this.g.level(), Vec3.atBottomCenterOf(at.offset(-1, 0, 0)), 0, 0);
        });
        sleep(500);
        this.board(this.a, ship);
        this.b.useOn(this.boxOf(ship), false);
        sleep(600);
        check(this.t.fromServer(() -> Rig.under(this.p(this.b)) == null && ship.players().size() == 1), "a guest got into the ship of the planet's owner");
        this.t.onServer(() -> this.p(this.a).stopRiding());
        this.clearRigs();
        this.t.onServer(() -> {
            this.g.toHome(this.p(this.b), this.civ(this.b));
            SubServers.teleportTo(this.p(c), this.g.level(), this.g.standOn(pa), 0, 0);
        });
    }

    /** Everyone in the galaxy reads and types the name someone shows; only ops can use the real one. */
    private void disguised() {
        TestClient c = this.t.join("GalC");
        this.in(this.a, this.b, c);
        this.t.onServer(() -> {
            this.civ(this.a).friends.clear();
            this.civ(this.a).helpers.clear();
        });
        int before = this.a.chat().size();
        this.t.command("disguise GalB Stormy");
        this.t.waitFor("the galaxy to know GalB as Stormy", () -> this.civ(this.b).name().equals("Stormy"));
        var offered = this.t.fromServer(() -> {
            var d = this.t.server.getCommands().getDispatcher();
            return d.getCompletionSuggestions(d.parse("galaxy friend ", this.p(this.a).createCommandSourceStack()));
        }).join().getList().stream().map(x -> x.getText()).toList();
        check(offered.contains("Stormy") && !offered.contains("GalB"), "/galaxy friend suggests " + offered);
        this.a.command("galaxy friend GalB");
        this.t.waitFor("GalB not to be found", () -> this.a.wasTold("GalB has never been in this galaxy"));
        this.a.command("galaxy helper Stormy");
        this.t.waitFor("Stormy to be a helper", () -> this.civ(this.a).helpers.contains(this.b.uuid()));
        this.b.command("galaxy friend GalC GalA");
        this.t.waitFor("GalA to hear who let GalC in", () -> this.a.wasTold("Stormy let GalC visit your planets"));
        check(this.a.chat().stream().skip(before).noneMatch(m -> m.getString().contains("GalB") && !m.getString().contains("GalB has never been")), "GalA was told the real name");
        // an op (here the console) still finds them by the real one
        this.t.command("solsmod-sub galaxy " + NAME + " shield GalB 5");
        this.t.waitFor("GalB's shield", () -> this.civ(this.b).shield > 0);
        this.b.command("undisguise");
        this.t.waitFor("the galaxy to know GalB again, first time", () -> this.civ(this.b).name().equals("GalB"));

        // disguised outside the galaxy: nobody in it has seen them under that name yet
        this.t.onServer(() -> {
            this.civ(this.a).friends.clear();
            this.civ(this.a).helpers.clear();
        });
        this.b.command("lobby");
        this.t.waitFor("GalB to be in the lobby", () -> this.g.online(this.b.uuid()) == null);
        int then = this.a.chat().size();
        this.t.command("disguise GalB Cloudy");
        this.t.waitFor("the disguise", () -> this.b.wasTold("you now show as Cloudy"));
        this.a.command("galaxy friend Cloudy");
        this.t.waitFor("an answer about Cloudy", () -> this.a.wasTold("Cloudy can visit your planets now"));
        this.a.command("galaxy friends");
        sleep(400);
        // and once they're offline: ops can use both names, others only the one they show
        this.t.leave(this.b);
        this.t.onServer(() -> this.civ(this.b).shield = 0);
        this.t.command("solsmod-sub galaxy " + NAME + " shield GalB 5");
        this.t.waitFor("the shield of GalB, who's offline", () -> this.civ(this.b).shield > 0);
        this.t.command("solsmod-sub galaxy " + NAME + " shield Cloudy off");
        this.t.waitFor("the shield of Cloudy, who's offline", () -> this.civ(this.b).shield == 0);
        this.a.command("galaxy friend Cloudy");
        this.t.waitFor("Cloudy not to be a visitor any more", () -> !this.civ(this.a).friends.contains(this.b.uuid()));
        check(this.a.chat().stream().skip(then).noneMatch(m -> m.getString().contains("GalB")), "GalA was told the real name of someone disguised outside the galaxy");
        this.a.command("galaxy friend GalB");
        this.t.waitFor("GalB not to be found", () -> this.a.chat().stream().skip(then).anyMatch(m -> m.getString().contains("GalB has never been in this galaxy")));
        this.b = this.t.join("GalB");
        this.b.command("undisguise");
        this.t.waitFor("the galaxy to know GalB again", () -> this.civ(this.b).name().equals("GalB"));
        this.t.onServer(() -> {
            this.civ(this.a).friends.clear();
            this.civ(this.a).helpers.clear();
        });
    }

    private void visitors() {
        TestClient c = this.t.join("GalC");
        this.in(this.a, this.b, c);
        Planet pa = this.t.fromServer(() -> this.home(this.a));
        this.t.onServer(() -> {
            this.civ(this.a).shield = 72000;
            this.civ(this.a).friends.clear();
            this.civ(this.a).helpers.clear();
            this.civ(this.a).open = false;
        });
        check(!this.stays(c, pa), "a stranger could stay on a shielded planet");
        this.mapSays(c, pa, "Shielded: you can't land yet");
        this.mapSays(this.a, pa, "Shielded: only your visitors can land");
        // someone who may not choose for them
        this.b.command("galaxy friend GalC GalA");
        sleep(400);
        check(this.t.fromServer(() -> this.civ(this.a).friends.isEmpty()), "anyone can let visitors in");
        this.a.command("galaxy friend GalB");
        this.t.waitFor("GalB to be a visitor", () -> this.civ(this.a).friends.contains(this.b.uuid()));
        this.b.command("galaxy friend GalC GalA");
        sleep(400);
        check(this.t.fromServer(() -> this.civ(this.a).friends.size()) == 1, "a visitor who's no helper let someone in");
        // the owner makes B a helper in the menu, and B lets C in through theirs
        this.a.command("galaxy visitors");
        this.t.waitFor("the visitors page", () -> this.menuOpen(this.a));
        this.a.clickMenu(0, 1); // visitors come first
        this.t.waitFor("GalB to be a helper", () -> this.civ(this.a).helpers.contains(this.b.uuid()));
        this.t.onServer(() -> this.p(this.a).closeContainer());
        this.b.command("galaxy visitors");
        this.t.waitFor("GalB's visitors page", () -> this.menuOpen(this.b));
        this.b.clickMenu(GalaxyMenu.OWNER);
        sleep(300);
        int slot = this.t.fromServer(() -> {
            for (int i = 0; i < 45; i++) {
                if (this.p(this.b).containerMenu.getSlot(i).getItem().getHoverName().getString().equals("GalC")) {
                    return i;
                }
            }
            return -1;
        });
        check(slot >= 0, "GalC isn't on GalB's page");
        this.b.clickMenu(slot);
        this.t.waitFor("GalC to be let in by GalB", () -> this.civ(this.a).friends.contains(c.uuid()));
        this.t.onServer(() -> this.p(this.b).closeContainer());
        check(this.stays(c, pa), "GalC was let in but is kept out");
        this.mapSays(c, pa, "Shielded, but you can visit and build here");
        // it's all saved
        Civ again = this.t.fromServer(() -> Civ.load(this.civ(this.a).save(), 0));
        check(again.friends.size() == 2 && again.helpers.equals(java.util.Set.of(this.b.uuid())), "visitors and helpers aren't saved");
        // out again, and no longer a helper once they can't visit
        this.b.command("galaxy friend GalC GalA");
        this.t.waitFor("GalC to be out again", () -> !this.civ(this.a).friends.contains(c.uuid()));
        this.a.command("galaxy friend GalB");
        this.t.waitFor("GalB to be nothing any more", () -> this.civ(this.a).friends.isEmpty() && this.civ(this.a).helpers.isEmpty());
        // open to everyone: they can be there, but not touch anything while the shield is up
        this.a.command("galaxy open on");
        this.t.waitFor("the planet to be open", () -> this.civ(this.a).open);
        check(this.stays(c, pa), "an open planet keeps people out");
        this.mapSays(c, pa, "Shielded, but open: you can visit");
        this.mapSays(this.a, pa, "Shielded, but open: everyone can visit");
        check(this.t.fromServer(() -> !this.p(c).gameMode.destroyBlock(pa.spawn().below()) && this.g.keepsOut(this.p(c), pa.spawn())), "a guest can break an open planet that's shielded");
        // not the ships and machines there either, but their own ship works
        Rig parked = this.t.fromServer(() -> Rig.place(this.g.level(), RigType.TANK, this.p(c).position().add(0, 0, 3), 0, this.a.uuid(), null));
        this.t.onServer(() -> this.p(c).getInventory().setItem(c.slot(), ItemStack.EMPTY));
        sleep(500);
        c.useOn(this.boxOf(parked), false);
        c.attack(this.boxOf(parked));
        sleep(600);
        check(this.t.fromServer(() -> Rig.under(this.p(c)) == null && parked.health == parked.type.health && this.a.uuid().equals(parked.owner())), "a guest took or hurt a ship on a shielded planet");
        this.t.onServer(() -> parked.owner = c.uuid());
        c.useOn(this.boxOf(parked), false);
        this.t.waitFor("GalC to get into their own tank", () -> Rig.under(this.p(c)) == parked);
        this.t.onServer(() -> {
            this.p(c).stopRiding();
            parked.remove();
        });
        this.guestsShips(c, pa);
        this.t.onServer(() -> {
            // once the shield is gone turrets leave guests alone, until they break something
            this.civ(this.a).shield = 0;
            check(!this.g.turretsShoot(pa, this.p(c)), "turrets shoot at guests of an open planet");
            this.g.attacked(this.p(c), Vec3.atCenterOf(pa.spawn()));
            check(this.g.turretsShoot(pa, this.p(c)), "turrets leave a guest alone who breaks things");
            this.civ(this.a).shield = 72000;
        });
        this.a.command("galaxy open off");
        this.t.waitFor("GalC to be sent home", () -> this.g.planetAt(this.p(c).position()) == this.home(c));
        this.t.leave(c);
    }

    private void moderator() {
        this.in(this.a, this.b);
        Planet pa = this.t.fromServer(() -> this.home(this.a));
        this.t.onServer(() -> {
            this.civ(this.a).shield = 72000;
            this.civ(this.a).friends.clear();
            this.civ(this.a).open = false;
        });
        this.b.command("galaxy mod");
        sleep(500);
        check(this.t.fromServer(() -> !(this.p(this.b).containerMenu instanceof GalaxyMenu)), "someone who's no op opened the moderator menu");
        this.b.command("galaxy");
        this.t.waitFor("GalB's menu", () -> this.menuOpen(this.b));
        check(this.t.fromServer(() -> this.p(this.b).containerMenu.getSlot(GalaxyMenu.MOD).getItem().isEmpty()), "players see the moderator button");
        this.b.clickMenu(GalaxyMenu.MOD);
        sleep(300);
        this.t.onServer(() -> {
            check(this.p(this.b).containerMenu instanceof GalaxyMenu, "clicking nothing closed the menu");
            this.g.inspect(this.p(this.b), pa);
            check(this.g.planetAt(this.p(this.b).position()) != pa, "someone who's no op teleported to a planet");
            this.p(this.b).closeContainer();
        });
        this.t.command("op GalB");
        try {
            sleep(300);
            this.b.command("galaxy");
            this.t.waitFor("the op's menu", () -> this.menuOpen(this.b));
            this.b.clickMenu(GalaxyMenu.MOD);
            this.t.waitFor("the moderator menu", () -> this.p(this.b).containerMenu.getSlot(0).getItem().getHoverName().getString().startsWith("GalA"));
            sleep(300);
            this.b.clickMenu(0);
            this.t.waitFor("the op to be on GalA's planet", () -> this.g.planetAt(this.p(this.b).position()) == pa);
            sleep(1500);
            check(this.t.fromServer(() -> this.g.planetAt(this.p(this.b).position())) == pa, "the shield threw the op out");
            check(this.t.fromServer(() -> this.g.keepsOut(this.p(this.b), pa.spawn())), "an op in survival can break a shielded planet");
        } finally {
            this.t.command("deop GalB");
        }
        this.t.waitFor("the shield to work again without op", () -> this.g.planetAt(this.p(this.b).position()) == this.home(this.b));
    }

    /** A rank the Owner made can do in galaxies what ops can: the menu, going to any planet, and nothing else there. */
    private void rankModerator() {
        this.in(this.a, this.b);
        Planet pa = this.t.fromServer(() -> this.home(this.a));
        this.t.onServer(() -> {
            this.civ(this.a).shield = 72000;
            this.civ(this.a).friends.clear();
            this.civ(this.a).open = false;
        });
        this.t.command("solsmod-rank create galmod red");
        this.t.command("solsmod-rank GalB galmod");
        try {
            sleep(500);
            this.b.command("galaxy mod");
            sleep(500);
            check(this.t.fromServer(() -> !(this.p(this.b).containerMenu instanceof GalaxyMenu)), "a rank that can't moderate galaxies opened the moderator menu");
            this.t.command("solsmod-rank edit galmod perm galaxy_mod on");
            sleep(500);
            this.b.command("galaxy");
            this.t.waitFor("the moderator's menu", () -> this.menuOpen(this.b));
            this.b.clickMenu(GalaxyMenu.MOD);
            this.t.waitFor("the page with every planet", () -> this.p(this.b).containerMenu.getSlot(0).getItem().getHoverName().getString().startsWith("GalA"));
            this.t.onServer(() -> this.p(this.b).closeContainer());
            this.b.command("galaxy mod");
            this.t.waitFor("/galaxy mod", () -> this.menuOpen(this.b) && this.p(this.b).containerMenu.getSlot(0).getItem().getHoverName().getString().startsWith("GalA"));
            sleep(300);
            this.b.clickMenu(0);
            this.t.waitFor("the moderator to be on GalA's planet", () -> this.g.planetAt(this.p(this.b).position()) == pa);
            sleep(1500);
            check(this.t.fromServer(() -> this.g.planetAt(this.p(this.b).position())) == pa, "the shield threw the moderator out");
            this.t.onServer(() -> {
                check(this.g.keepsOut(this.p(this.b), pa.spawn()), "a moderator can break a shielded planet");
                check(!this.g.turretsShoot(pa, this.p(this.b)), "turrets shoot at a moderator");
            });
            this.b.command("solsmod-sub galaxy " + NAME + " shield GalA off");
            sleep(500);
            check(this.t.fromServer(() -> this.civ(this.a).shield) > 0, "a moderator who isn't op turned off a shield");
            this.t.command("solsmod-rank edit galmod perm galaxy_mod off");
            this.t.waitFor("the shield to work again without the permission", () -> this.g.planetAt(this.p(this.b).position()) == this.home(this.b));
        } finally {
            this.t.command("solsmod-rank delete galmod");
        }
    }

    private void lastAges() {
        this.in(this.a, this.b);
        this.clearRigs();
        this.t.onServer(() -> this.civ(this.a).age = Age.GALACTIC);
        for (Age age : List.of(Age.QUANTUM, Age.STELLAR, Age.INFINITY)) {
            this.pay(this.a, age.cost);
            this.a.command("galaxy");
            this.t.waitFor("the menu", () -> this.menuOpen(this.a));
            this.a.clickMenu(GalaxyMenu.AGES + age.ordinal());
            this.t.waitFor("the " + age.title, () -> this.civ(this.a).age == age);
            check(this.count(this.a, s -> true) == 0, "the " + age.title + " cost the wrong things");
            // each can be built with what it says it costs, and fits on the page
            for (Gear gear : Gear.values()) {
                if (gear.age != age) {
                    continue;
                }
                check(GalaxyMenu.slot(gear) < 53, gear.title + " is under the Close button");
                this.pay(this.a, gear.cost);
                sleep(200);
                if (gear.isShip()) {
                    // only for who has been in space with their first rocket
                    long paid = this.count(this.a, s -> !s.isEmpty());
                    this.a.clickMenu(GalaxyMenu.slot(gear));
                    sleep(300);
                    check(this.count(this.a, s -> !s.isEmpty()) == paid && this.count(this.a, s -> Gear.of(s) == gear) == 0, gear.title + " can be built without ever having been in space");
                    this.t.onServer(() -> this.civ(this.a).program = true);
                }
                this.a.clickMenu(GalaxyMenu.slot(gear));
                this.t.waitFor("a " + gear.title, () -> this.count(this.a, s -> !s.isEmpty()) == (gear == Gear.POWER_ARMOR ? 4 : 1));
            }
            this.t.onServer(() -> this.p(this.a).closeContainer());
            sleep(200);
        }
        BlockPos at = this.floor(this.a);
        this.t.onServer(() -> {
            this.p(this.a).getInventory().clearContent();
            this.g.level().setBlockAndUpdate(at.offset(3, 0, 0), Blocks.CHEST.defaultBlockState());
            this.g.level().setBlockAndUpdate(at.offset(-3, 0, 0), Blocks.CHEST.defaultBlockState());
            this.g.level().setBlockAndUpdate(at.offset(-4, -3, 0), Blocks.ANCIENT_DEBRIS.defaultBlockState());
        });
        this.place(this.a, Gear.FORGE, at.offset(2, -1, 0));
        this.place(this.a, Gear.QUANTUM_DRILL, at.offset(-4, -1, 0));
        this.t.waitFor("the forge to make something", () -> !((net.minecraft.world.Container) this.g.level().getBlockEntity(at.offset(3, 0, 0))).isEmpty());
        this.t.waitFor("the quantum drill to dig out ancient debris", () -> ((net.minecraft.world.Container) this.g.level().getBlockEntity(at.offset(-3, 0, 0))).countItem(Items.ANCIENT_DEBRIS) == 1);
        // the railgun: no ammo, one big hit
        Zombie z = this.zombie(at.offset(0, 0, 6));
        this.hold(this.a, Gear.RAILGUN);
        this.a.look(0, 5);
        sleep(400);
        this.a.use();
        this.t.waitFor("the railgun to kill a zombie", () -> !z.isAlive());
        // the shield generator: no bombs, no invasion, until it's shot down
        Rig generator = this.place(this.a, Gear.GENERATOR, at.offset(0, -1, 4));
        Planet pa = this.t.fromServer(() -> this.home(this.a));
        this.t.onServer(() -> {
            check(pa.generator != null && Planet.load(pa.save()).generator.equals(pa.generator), "the generator doesn't protect the planet, or isn't saved");
            check(Invasion.refuse(this.g, this.p(this.b), pa) != null, "a planet with a Shield Generator can be invaded");
            BlockPos ground = at.offset(6, -1, 6);
            Arms.explode(this.g.level(), this.p(this.b), Vec3.atCenterOf(ground.above()), 4, true);
            check(!this.g.level().getBlockState(ground).isAir() && generator.health == RigType.GENERATOR.health, "a stranger's bomb went through the Shield Generator");
            // a crash that took the generator but not the note about it
            BlockPos real = pa.generator;
            pa.generator = real.above(9);
        });
        this.t.waitFor("the planet to know where its generator really is", () -> pa.generator != null && generator.root.blockPosition().equals(pa.generator));
        this.t.onServer(() -> generator.hurt(1000, this.p(this.b)));
        this.t.onServer(() -> check(pa.generator == null && Invasion.refuse(this.g, this.p(this.b), pa) == null, "the planet is still protected without its generator"));
        this.t.onServer(() -> pa.generator = at.above(20));
        this.t.waitFor("a generator that isn't there to be forgotten", () -> pa.generator == null);
        this.clearRigs();
        // the battlecruiser flies and shoots
        this.t.onServer(() -> SubServers.teleportTo(this.p(this.a), this.g.level(), Vec3.atBottomCenterOf(at.offset(-6, 0, -6)), 0, 0));
        sleep(400);
        this.t.onServer(() -> BlockPos.betweenClosed(at.offset(-7, 0, -7), at.offset(7, 8, 7)).forEach(pos -> this.g.level().removeBlock(pos, false)));
        Rig ship = this.t.fromServer(() -> Rig.place(this.g.level(), RigType.BATTLESHIP, Vec3.atBottomCenterOf(at), 0, this.a.uuid(), null));
        sleep(500);
        this.t.onServer(() -> SubServers.teleportTo(this.p(this.a), this.g.level(), Vec3.atBottomCenterOf(at.offset(4, 0, 0)), 90, 0));
        sleep(400);
        this.board(this.a, ship);
        Zombie target = this.zombie(at.offset(0, 0, 12));
        this.t.onServer(() -> {
            target.setNoGravity(true);
            target.snapTo(ship.position().x, ship.position().y + 1.6, ship.position().z + 9, 0, 0);
        });
        this.a.look(0, 0);
        sleep(300);
        this.a.keys(new Input(false, false, false, false, true, false, false));
        this.t.waitFor("the battlecruiser to hit something", () -> !target.isAlive() || target.getHealth() < target.getMaxHealth());
        this.a.look(0, -80);
        this.a.keys(FORWARD);
        double y = this.t.fromServer(() -> ship.position().y);
        this.t.waitFor("the battlecruiser to take off", () -> ship.position().y > y + 20);
        this.a.keys(Input.EMPTY);
        this.clearRigs();
        this.t.onServer(() -> {
            this.civ(this.a).age = Age.BASIC;
            this.g.toHome(this.p(this.a), this.civ(this.a));
        });
    }

    private void workshop() {
        this.in(this.a);
        this.t.onServer(() -> {
            this.civ(this.a).age = Age.BASIC;
            this.p(this.a).getInventory().clearContent();
            this.p(this.a).getInventory().setItem(0, Galaxy.guide());
            this.p(this.a).getInventory().setItem(10, new ItemStack(Items.COBBLESTONE, 64));
            this.p(this.a).getInventory().setItem(11, new ItemStack(Items.COAL, 20));
            this.p(this.a).getInventory().setItem(12, new ItemStack(Items.IRON_INGOT, 15));
        });
        this.a.selectSlot(0);
        sleep(300);
        this.a.use();
        this.t.waitFor("the guide to open the menu", () -> this.menuOpen(this.a));
        this.a.clickMenu(GalaxyMenu.AGES + 1); // one iron short
        sleep(400);
        check(this.t.fromServer(() -> this.civ(this.a).age) == Age.BASIC && this.count(this.a, s -> s.is(Items.COBBLESTONE)) == 64, "advanced (or paid) without enough iron");
        this.a.clickMenu(GalaxyMenu.slot(Gear.BUGGY)); // (the click before shows the Industrial Age's things)
        this.a.clickMenu(GalaxyMenu.AGES + 2); // skipping an age
        sleep(400);
        check(this.count(this.a, s -> Gear.of(s) != null) == 0 && this.t.fromServer(() -> this.civ(this.a).age) == Age.BASIC, "built or skipped something that's locked");
        this.t.onServer(() -> this.p(this.a).getInventory().setItem(12, new ItemStack(Items.IRON_INGOT, 64)));
        this.a.clickMenu(GalaxyMenu.AGES + 1);
        this.t.waitFor("the Industrial Age", () -> this.civ(this.a).age == Age.INDUSTRIAL);
        check(this.count(this.a, s -> s.is(Items.COBBLESTONE)) == 0 && this.count(this.a, s -> s.is(Items.IRON_INGOT)) == 48 && this.count(this.a, s -> s.is(Items.COAL)) == 4, "the Industrial Age cost the wrong things");
        this.t.onServer(() -> {
            this.p(this.a).getInventory().setItem(13, new ItemStack(Items.REDSTONE, 40));
            this.p(this.a).getInventory().setItem(14, new ItemStack(Items.COPPER_INGOT, 40));
        });
        this.a.clickMenu(GalaxyMenu.slot(Gear.DRILL)); // advancing shows what the new age builds
        this.t.waitFor("a drill rig", () -> this.count(this.a, s -> Gear.of(s) == Gear.DRILL) == 1);
        // nothing can be taken out of the menu
        this.a.clickMenu(4);
        sleep(300);
        check(this.t.fromServer(() -> this.p(this.a).containerMenu.getCarried().isEmpty()), "took the menu's own item");
        this.a.clickMenu(8);
        sleep(400);
        this.t.onServer(() -> this.p(this.a).closeContainer());
        this.a.command("galaxy map");
        this.t.waitFor("the map", () -> this.menuOpen(this.a));
        this.a.clickMenu(1);
        this.t.waitFor("a course", () -> this.civ(this.a).course != -1 || this.g.planets().stream().filter(p -> !p.destroyed).count() < 2);
        this.t.onServer(() -> this.p(this.a).closeContainer());

        this.clearRigs();
        BlockPos at = this.floor(this.a);
        this.t.onServer(() -> this.g.level().setBlockAndUpdate(at.offset(3, 0, 0), Blocks.CHEST.defaultBlockState()));
        this.a.selectSlot(3);
        sleep(200);
        Rig drill = this.place(this.a, Gear.DRILL, at.offset(2, -1, 0));
        this.t.waitFor("the drill to fill the chest", () -> !((net.minecraft.world.Container) this.g.level().getBlockEntity(at.offset(3, 0, 0))).isEmpty());
        // sneaking picks it up again
        this.t.onServer(() -> this.p(this.a).getInventory().setItem(3, ItemStack.EMPTY));
        this.a.keys(new Input(false, false, false, false, false, true, false));
        sleep(300);
        this.a.useOn(this.boxOf(drill), true);
        this.t.waitFor("the drill to be packed up", () -> this.rig(RigType.DRILL) == null);
        this.a.keys(Input.EMPTY);
        check(this.count(this.a, s -> Gear.of(s) == Gear.DRILL) == 2, "no drill came back, only the one that was never placed: " + this.items(this.a));
        // the refinery
        this.t.onServer(() -> this.p(this.a).getInventory().clearContent());
        Rig refinery = this.place(this.a, Gear.REFINERY, at.offset(-3, -1, 0));
        this.t.onServer(() -> {
            this.p(this.a).getInventory().setItem(3, new ItemStack(Items.RAW_IRON, 10));
            this.p(this.a).getInventory().setItem(20, new ItemStack(Items.COAL, 5));
        });
        sleep(300);
        this.a.useOn(this.boxOf(refinery), false);
        this.t.waitFor("20 iron from 10 raw iron", () -> this.count(this.a, s -> s.is(Items.IRON_INGOT)) == 20);
        check(this.count(this.a, s -> s.is(Items.COAL)) == 3, "10 ore should take 2 coal");
        // a gear item is never placed as the block it's made of
        this.hold(this.a, Gear.TURRET);
        this.a.useOn(at.offset(0, -1, 3), true);
        this.t.waitFor("the turret", () -> this.rig(RigType.TURRET) != null);
        check(this.t.fromServer(() -> this.g.level().getBlockState(at.offset(0, 0, 3)).isAir()), "the turret was placed as a block");
        // and the turret shoots monsters
        Zombie z = this.zombie(at.offset(0, 0, -5));
        this.t.waitFor("the turret to kill a zombie", () -> !z.isAlive());
        check(this.t.fromServer(() -> this.p(this.a).getHealth()) == 20.0F, "the turret shot its owner");
        check(this.t.fromServer(() -> this.rig(RigType.TURRET).health) == RigType.TURRET.health, "the turret shot itself");
    }

    /** What costs our own gear takes that and never the plain item it's made of, and the other way round. */
    private void paysWithParts() {
        this.in(this.a);
        this.t.onServer(() -> {
            ServerPlayer p = this.p(this.a);
            List<Cost> parts = List.of(Cost.part("ammo", 3));
            List<Cost> plain = List.of(new Cost("disc_fragment_5", 3));
            p.getInventory().clearContent();
            p.getInventory().add(new ItemStack(Items.DISC_FRAGMENT_5, 5));
            check(!Cost.pay(p, parts) && Cost.pay(p, plain), "plain items paid for what costs our own gear");
            p.getInventory().clearContent();
            p.getInventory().add(Gear.AMMO.stack().copyWithCount(5));
            check(!Cost.pay(p, plain) && Cost.pay(p, parts), "our own gear can't be paid with, or was taken for a plain item");
            check(parts.get(0).has(p) == 2 && parts.get(0).stack().getHoverName().getString().equals("Ammo"), "paying with gear took the wrong amount, or it has no name");
            p.getInventory().clearContent();
        });
    }

    /** Ages were saved by their number: new ones in between must not move anyone, and what's saved now must be read by an older Solsmod too. */
    private void savedAges() {
        List<Age> before = List.of(Age.BASIC, Age.INDUSTRIAL, Age.MILITARY, Age.SPACE, Age.GALACTIC, Age.QUANTUM, Age.STELLAR, Age.INFINITY);
        for (int i = 0; i < before.size(); i++) {
            net.minecraft.nbt.CompoundTag old = new Civ(java.util.UUID.randomUUID(), "Old").save();
            old.remove("age_name");
            old.putInt("age", i);
            check(Civ.load(old, 0).age == before.get(i), "someone in the " + before.get(i).title + " is in another age after the update");
        }
        for (Age age : Age.values()) {
            Civ c = new Civ(java.util.UUID.randomUUID(), "New");
            c.age = age;
            check(Civ.load(c.save(), 0).age == age, "the " + age.title + " isn't saved");
            check(before.get(c.save().getIntOr("age", -1)).ordinal() <= age.ordinal(), "an older Solsmod would give someone a later age than the " + age.title);
            check(GalaxyMenu.AGES + age.ordinal() < GalaxyMenu.WORKSHOP, "the " + age.title + " is under the workshop");
            check(GalaxyMenu.WORKSHOP + age.gear().size() <= 53, "the " + age.title + " builds more than fits in the menu");
        }
    }

    private Zombie zombie(BlockPos at) {
        return this.t.fromServer(() -> {
            Zombie z = EntityTypes.ZOMBIE.create(this.g.level(), EntitySpawnReason.COMMAND);
            z.snapTo(Vec3.atBottomCenterOf(at), 0, 0);
            z.setNoAi(true);
            z.setPersistenceRequired();
            z.setItemSlot(net.minecraft.world.entity.EquipmentSlot.HEAD, new ItemStack(Items.STONE_BUTTON));
            this.g.level().addFreshEntity(z);
            return z;
        });
    }

    private void guns() {
        this.in(this.a);
        this.clearRigs();
        BlockPos at = this.floor(this.a);
        this.t.onServer(() -> SubServers.teleportTo(this.p(this.a), this.g.level(), Vec3.atBottomCenterOf(at), 0, 0));
        sleep(500);
        this.t.onServer(() -> this.p(this.a).getInventory().clearContent());
        for (Gear gun : List.of(Gear.PISTOL, Gear.RIFLE, Gear.SHOTGUN, Gear.SNIPER, Gear.PLASMA)) {
            Zombie z = this.zombie(at.offset(0, 0, 5));
            this.hold(this.a, gun);
            this.a.look(0, 5);
            sleep(400);
            if (gun != Gear.PLASMA) {
                this.a.use();
                sleep(300);
                check(this.t.fromServer(z::getHealth) == z.getMaxHealth(), "the " + gun.title + " shot without ammo");
                this.t.onServer(() -> this.p(this.a).getInventory().setItem(20, Gear.AMMO.stack().copyWithCount(5)));
                sleep(900);
            }
            this.a.use();
            this.t.waitFor("the " + gun.title + " to hit", () -> z.getHealth() < z.getMaxHealth() || !z.isAlive());
            sleep(200);
            check(gun == Gear.PLASMA || this.count(this.a, s -> Gear.of(s) == Gear.AMMO) == 4, "the " + gun.title + " should use 1 ammo");
            this.t.onServer(() -> {
                z.discard();
                this.p(this.a).getInventory().clearContent();
            });
            sleep(1700);
        }
        // the grenade and the rocket
        for (Gear boom : List.of(Gear.GRENADE, Gear.LAUNCHER)) {
            Zombie z = this.zombie(at.offset(0, 0, 6));
            this.hold(this.a, boom);
            this.t.onServer(() -> this.p(this.a).getInventory().setItem(20, Gear.ROCKET.stack()));
            this.a.look(0, boom == Gear.GRENADE ? 40 : 8);
            sleep(400);
            this.a.use();
            this.t.waitFor("the " + boom.title + " to hurt a zombie", () -> z.getHealth() < z.getMaxHealth() || !z.isAlive());
            this.t.onServer(z::discard);
            sleep(1500);
        }
        check(this.t.fromServer(() -> this.p(this.a).isAlive()), "they blew themselves up");
        this.t.onServer(() -> this.p(this.a).setHealth(20));
        // called from the hand: the Bombardment Beacon
        this.floor(this.a);
        this.hold(this.a, Gear.DESIGNATOR);
        this.a.look(0, 30);
        sleep(300);
        this.t.onServer(() -> this.p(this.a).setGameMode(GameType.CREATIVE));
        this.a.use();
        this.t.waitFor("the orbital strike", () -> {
            for (BlockPos pos : BlockPos.betweenClosed(at.offset(-9, -2, -9), at.offset(9, -1, 9))) {
                if (pos.getY() == at.getY() - 1 && Math.abs(pos.getX() - at.getX()) <= 7 && Math.abs(pos.getZ() - at.getZ()) <= 7 && this.g.level().getBlockState(pos).isAir()) {
                    return true;
                }
            }
            return false;
        });
        sleep(3000);
    }

    private void ships() {
        this.in(this.a, this.b);
        this.clearRigs();
        BlockPos at = this.floor(this.a);
        this.t.onServer(() -> this.p(this.a).getInventory().clearContent());
        Rig ship = this.place(this.a, Gear.FIGHTER, at.offset(3, -1, 3));
        int root = ship.root.getId();
        this.t.waitFor("GalA to see the ship", () -> this.a.sees(root));
        this.board(this.a, ship);
        // out into space
        this.a.look(0, -80);
        sleep(200);
        this.a.keys(FORWARD);
        Planet home = this.t.fromServer(() -> this.home(this.a));
        this.t.waitFor("the ship to reach space", () -> this.p(this.a).level() == this.g.space.level());
        this.a.keys(Input.EMPTY);
        this.t.waitFor("GalA's game to be there", () -> this.a.dimension().equals("solsmod:sub_" + NAME + "_end") && ship.holds() == 0);
        check(this.t.fromServer(() -> this.g.space.near(ship.position(), 40)) == home, "space is somewhere else than next to their planet");
        check(this.t.fromServer(() -> Rig.under(this.p(this.a)) == ship && ship.fuel < 100), "should still be flying and have used fuel");
        // sneaking doesn't throw you out
        this.a.keys(new Input(false, false, false, false, false, true, false));
        sleep(1200);
        check(this.t.fromServer(() -> Rig.under(this.p(this.a)) == ship), "sneaking threw the pilot out into space");
        this.a.keys(Input.EMPTY);
        sleep(300);
        // to the lobby and back: still in it, and only one of them
        float fuel = this.t.fromServer(() -> ship.fuel);
        this.t.onServer(() -> SubServers.toLobby(this.p(this.a)));
        sleep(1000);
        check(this.t.fromServer(() -> this.rig(RigType.FIGHTER)) == null, "the ship stayed behind without its pilot");
        this.t.onServer(() -> SubServers.join(this.p(this.a), NAME));
        this.t.waitFor("the ship to come back", () -> Rig.under(this.p(this.a)) != null);
        check(Math.abs(this.t.fromServer(() -> Rig.under(this.p(this.a)).fuel) - fuel) < 1, "the ship came back with other fuel");
        sleep(500);
        // leaving the game in it
        Vec3 where = this.t.fromServer(() -> this.p(this.a).position());
        this.t.leave(this.a);
        sleep(500);
        this.a = this.t.join("GalA");
        this.t.onServer(() -> SubServers.join(this.p(this.a), NAME));
        this.t.waitFor("the ship after logging in again", () -> Rig.under(this.p(this.a)) != null);
        check(this.t.fromServer(() -> this.p(this.a).position()).distanceTo(where) < 12, "came back somewhere else");
        check(this.t.fromServer(() -> Rig.all().stream().filter(r -> r.type == RigType.FIGHTER).count()) == 1, "there are two ships now");
        // shooting it from outside hurts the ship, not the pilot
        this.t.onServer(() -> {
            Rig r = Rig.under(this.p(this.a));
            float health = this.p(this.a).getHealth();
            float hull = r.health;
            Arms.explode(r.level(), null, r.middle().add(0, 3, 0), 2, false);
            check(r.health < hull, "the explosion didn't hurt the ship");
            this.p(this.a).invulnerableTime = 0;
            this.p(this.a).hurtServer(r.level(), r.level().damageSources().mobAttack(EntityTypes.ZOMBIE.create(r.level(), EntitySpawnReason.COMMAND)), 5);
            check(this.p(this.a).getHealth() == health, "the pilot was hurt inside the ship");
        });
        // land at home, get out, and see that it's still there after its chunk was unloaded and loaded again
        this.t.onServer(() -> {
            Rig r = Rig.under(this.p(this.a));
            r.travel(this.g.level(), Vec3.atBottomCenterOf(at.offset(0, 1, 0)), Vec3.ZERO, 0, 0);
        });
        this.t.waitFor("GalA's game to be home", () -> this.a.dimension().equals("solsmod:sub_" + NAME) && Rig.under(this.p(this.a)).holds() == 0);
        this.a.look(0, 40);
        sleep(1500);
        this.a.keys(new Input(false, false, false, false, false, true, false));
        this.t.waitFor("GalA to get out", () -> Rig.under(this.p(this.a)) == null);
        this.a.keys(Input.EMPTY);
        sleep(500);
        for (TestClient c : List.of(this.a, this.b)) {
            this.t.onServer(() -> SubServers.toLobby(this.p(c)));
        }
        this.t.waitFor("the planet to unload", () -> this.rig(RigType.FIGHTER) == null);
        this.t.onServer(() -> SubServers.join(this.p(this.a), NAME));
        this.t.waitFor("the parked ship to load again", () -> this.rig(RigType.FIGHTER) != null);
        sleep(1500);
        this.t.onServer(() -> {
            Rig r = this.rig(RigType.FIGHTER);
            int boxes = this.g.level().getEntitiesOfClass(net.minecraft.world.entity.Interaction.class, r.bounds(r.position()).inflate(3)).size();
            int displays = this.g.level().getEntitiesOfClass(net.minecraft.world.entity.Display.class, r.bounds(r.position()).inflate(3)).size();
            check(boxes == 1, boxes + " hit boxes after loading");
            check(displays == r.type.model.size() + 1, displays + " displays after loading instead of " + (r.type.model.size() + 1));
        });
        this.clearRigs();
    }

    /** Every look can be made and isn't too much to send, its lights shine at night, and the item in your hand is the same thing. */
    private void models() {
        this.t.onServer(() -> {
            java.util.Map<String, List<Models.Part>> all = new java.util.HashMap<>();
            for (RigType r : RigType.values()) {
                all.put(r.id(), r.model);
            }
            for (Arms.Kind k : Arms.Kind.values()) {
                all.put(k.name(), k.model);
            }
            all.put("cruiser", Models.cruiser());
            all.put("pod", Models.pod());
            all.forEach((name, model) -> {
                check(model.size() <= 55, name + " is " + model.size() + " entities");
                for (Models.Part part : model) {
                    net.minecraft.world.entity.Display.BlockDisplay d = Models.display(this.g.level(), part, 0, 1);
                    boolean bright = net.minecraft.util.Brightness.FULL_BRIGHT.equals(d.getBrightnessOverride());
                    check(bright == Models.GLOWS.contains(part.block()), name + ": " + part.block() + (bright ? " shines" : " doesn't shine"));
                }
            });
            for (Gear gear : Gear.values()) {
                String path = "/assets/solsmod/models/item/galaxy/" + gear.id() + ".json";
                try (java.io.InputStream in = Models.class.getResourceAsStream(path)) {
                    if (in == null) {
                        check(RigType.of(gear) == null, "no item model for " + gear.id());
                        continue;
                    }
                    com.google.gson.JsonArray elements = com.google.gson.JsonParser.parseReader(new java.io.InputStreamReader(in)).getAsJsonObject().getAsJsonArray("elements");
                    for (com.google.gson.JsonElement e : elements) {
                        for (String corner : List.of("from", "to")) {
                            for (com.google.gson.JsonElement at : e.getAsJsonObject().getAsJsonArray(corner)) {
                                // the game refuses a model that's bigger than this, and shows a purple block
                                check(at.getAsFloat() >= -16 && at.getAsFloat() <= 32, gear.id() + " has a corner at " + at);
                            }
                        }
                    }
                    if (RigType.of(gear) != null) {
                        check(elements.size() == RigType.of(gear).model.size(), "the item of " + gear.id() + " doesn't look like the one you place");
                    }
                } catch (java.io.IOException e) {
                    throw new java.io.UncheckedIOException(e);
                }
            }
        });
    }

    private void shield() {
        this.in(this.a, this.b);
        Planet pa = this.t.fromServer(() -> this.home(this.a));
        this.t.onServer(() -> {
            this.civ(this.a).shield = 72000;
            this.civ(this.a).friends.clear();
            SubServers.teleportTo(this.p(this.b), this.g.level(), this.g.standOn(pa), 0, 0);
        });
        this.t.waitFor("GalB to be kept off GalA's planet", () -> this.g.planetAt(this.p(this.b).position()) == this.home(this.b));
        // an attack isn't possible either
        check(this.t.fromServer(() -> Invasion.refuse(this.g, this.p(this.b), pa)) != null, "a shielded planet could be invaded");
        this.a.command("galaxy friend galb");
        this.t.waitFor("GalB to be a friend", () -> this.civ(this.a).friends.contains(this.b.uuid()));
        this.t.onServer(() -> SubServers.teleportTo(this.p(this.b), this.g.level(), this.g.standOn(pa), 0, 0));
        sleep(1500);
        check(this.t.fromServer(() -> this.g.planetAt(this.p(this.b).position())) == pa, "a friend was kept out");
        this.a.command("galaxy friend galb");
        this.t.waitFor("GalB not to be a friend any more", () -> !this.civ(this.a).friends.contains(this.b.uuid()));
        this.a.command("galaxy shield off");
        this.t.waitFor("the shield to be off", () -> !this.g.shielded(pa));
        this.a.command("galaxy rename Test Rock");
        this.t.waitFor("the new name", () -> pa.name.equals("Test Rock"));
    }

    /** How many dots of a bubble of this colour around the planet they get in three seconds. */
    private long dots(TestClient c, Planet planet, int color) {
        sleep(1000); // what was on its way
        c.domeDots.clear();
        sleep(3000);
        double red = (color >> 16 & 255) / 255.0;
        return c.domeDots.stream().filter(d -> Math.abs(new Vec3(d.getX(), d.getY(), d.getZ()).distanceTo(planet.center()) - planet.skyRadius()) < 1
            && Math.abs(((DustParticleOptions) d.getParticle()).getColor().x() - red) < 0.05).count();
    }

    private void seen() {
        this.in(this.a, this.b);
        Planet pa = this.t.fromServer(() -> this.home(this.a));
        this.t.onServer(() -> this.civ(this.a).shield = 72000);
        long own = this.dots(this.a, pa, 0x55FFFF);
        check(own >= 800, "the owner doesn't see their whole shield: " + own + " dots");
        // others see it out in space, around the planet's ball
        this.t.onServer(() -> {
            this.p(this.b).setGameMode(GameType.CREATIVE);
            SubServers.teleportTo(this.p(this.b), this.g.space.level(), this.g.space.at(pa).add(50, 0, 0), 90, 0);
        });
        this.t.waitFor("a neighbour in space to see the shield", () -> this.g.space.view(this.p(this.b)) != null
            && this.g.space.view(this.p(this.b)).ids(pa.id + "s").length > 0 && this.b.blockDisplay(this.g.space.view(this.p(this.b)).ids(pa.id + "s")[0]) != null);
        this.t.onServer(() -> {
            this.p(this.b).setGameMode(GameType.SURVIVAL);
            this.g.toHome(this.p(this.b), this.civ(this.b));
        });
        this.t.onServer(() -> this.civ(this.a).shield = 0);
        long off = this.dots(this.a, pa, 0x55FFFF);
        check(off == 0, "a shield that's off is still drawn: " + off + " dots");
        this.t.onServer(() -> pa.generator = pa.spawn());
        long generator = this.dots(this.a, pa, 0xC060FF);
        this.t.onServer(() -> pa.generator = null);
        check(generator > 0, "a Shield Generator's shield can't be seen");
    }

    /** What GalA and GalB have left of their shields, in minutes. */
    private String shields() {
        return this.t.fromServer(() -> (this.civ(this.a).shield + 1199) / 1200 + " " + (this.civ(this.b).shield + 1199) / 1200);
    }

    private void opShield() {
        this.in(this.a, this.b);
        Planet pa = this.t.fromServer(() -> this.home(this.a));
        String ops = "solsmod-sub galaxy " + NAME + " ";
        this.t.onServer(() -> {
            this.g.protection = 120;
            this.civ(this.a).shield = this.civ(this.b).shield = 90 * 1200; // both played 30 minutes
            this.civ(this.a).shieldFull = this.civ(this.b).shieldFull = 120 * 1200;
        });
        // only ops can
        this.b.command(ops + "shield GalA off");
        this.b.command(ops + "protection 0");
        sleep(500);
        check(this.shields().equals("90 90") && this.t.fromServer(() -> this.g.protection) == 120, "a player who isn't op changed shields: " + this.shields());
        // one player, whatever the case of the name; asking doesn't change it
        this.t.command(ops + "shield GalA");
        check(this.shields().equals("90 90"), "asking changed a shield");
        this.t.command(ops + "shield gala off");
        check(this.shields().equals("0 90"), "after turning GalA's off: " + this.shields());
        check(this.t.fromServer(() -> Invasion.refuse(this.g, this.p(this.b), pa)) == null, "GalA still can't be invaded");
        this.t.waitFor("GalA to hear about it", () -> this.a.wasTold("An op turned off your planet's shield"));
        this.t.onServer(() -> SubServers.teleportTo(this.p(this.b), this.g.level(), this.g.standOn(pa), 0, 0));
        sleep(1500);
        check(this.t.fromServer(() -> this.g.planetAt(this.p(this.b).position())) == pa, "GalB was kept off a planet whose shield is off");
        // names, amounts and galaxies that aren't there change nothing
        this.t.command(ops + "shield Nobody off");
        this.t.command(ops + "shield GalA 0");
        this.t.command(ops + "shield GalB -5");
        this.t.command("solsmod-sub galaxy nosuch shield GalB off");
        check(this.shields().equals("0 90"), "a wrong command changed shields: " + this.shields());
        // everyone's time: minus what they played, and a shield that's gone stays gone
        this.t.command(ops + "protection 60");
        check(this.shields().equals("0 30"), "after protection 60: " + this.shields());
        this.t.command(ops + "protection 60");
        check(this.shields().equals("0 30"), "after protection 60 again: " + this.shields());
        this.t.command(ops + "protection 200");
        check(this.shields().equals("0 170"), "after protection 200: " + this.shields());
        // someone's own time isn't changed by that, also after a restart
        this.t.command(ops + "shield GalA 45");
        check(this.shields().equals("45 170"), "after giving GalA 45 minutes: " + this.shields());
        this.t.onServer(() -> {
            Civ own = Civ.load(this.civ(this.a).save(), 120 * 1200);
            Civ normal = Civ.load(this.civ(this.b).save(), 120 * 1200);
            check(own.shieldFull == 0 && own.shield == this.civ(this.a).shield && normal.shieldFull == 200 * 1200, "shields aren't saved right");
            net.minecraft.nbt.CompoundTag old = this.civ(this.b).save();
            old.remove("shield_full");
            old.putInt("shield", 100 * 1200);
            check(Civ.load(old, 120 * 1200).shieldFull == 120 * 1200 && Civ.load(old, 30 * 1200).shieldFull == 100 * 1200, "shields from older saves aren't read right");
        });
        this.t.command(ops + "protection 20");
        check(this.shields().equals("45 0"), "after protection 20: " + this.shields());
        this.t.waitFor("GalB to hear about it", () -> this.b.wasTold("An op turned off your planet's shield"));
        // not in the middle of an attack
        this.t.command(ops + "shield GalA off");
        Invasion i = this.attack(pa);
        this.t.command(ops + "shield GalA 45");
        check(this.shields().equals("0 0"), "GalA got a shield in the middle of an attack");
        this.t.onServer(() -> {
            i.hide();
            this.g.invasions.remove(i);
        });
        this.t.command(ops + "protection 120");
    }

    /** Shields an op keeps on for a player or a whole rank: time, attacking, their owner and strangers don't take them down. */
    private void foreverShield() {
        this.in(this.a, this.b);
        this.clearRigs();
        Planet pa = this.t.fromServer(() -> this.home(this.a));
        Planet pb = this.t.fromServer(() -> this.home(this.b));
        String ops = "solsmod-sub galaxy " + NAME + " ";
        this.t.onServer(() -> {
            this.civ(this.a).friends.clear();
            this.civ(this.a).open = false;
        });
        try {
            this.b.command(ops + "shield GalB forever");
            this.b.command(ops + "shieldrank builder on");
            sleep(500);
            check(this.t.fromServer(() -> !this.civ(this.b).forever && this.g.shieldRanks.isEmpty()), "a player who isn't op made a shield last for ever");

            // one player, whose shield was already gone
            this.t.command(ops + "shield GalA forever");
            this.t.waitFor("GalA to hear about it", () -> this.a.wasTold("is always on now"));
            this.always(pa);
            this.t.onServer(() -> SubServers.teleportTo(this.p(this.b), this.g.level(), this.g.standOn(pa), 0, 0));
            this.t.waitFor("GalB to be kept off", () -> this.g.planetAt(this.p(this.b).position()) == pb);
            this.a.command("galaxy shield off");
            this.t.waitFor("GalA to be told they can't", () -> this.a.wasTold("only an op can turn it off"));
            // they attack someone, time goes by, and everyone's time changes
            this.t.onServer(() -> {
                this.civ(this.a).shield = 2;
                this.civ(this.a).shieldFull = 120 * 1200;
                this.g.attacked(this.p(this.a), this.g.standOn(pb));
            });
            this.t.command(ops + "protection 1");
            sleep(500);
            this.always(pa);
            this.t.command(ops + "protection 120");
            // their Shield Generator only breaks for who may build there
            this.t.onServer(() -> this.p(this.a).stopRiding());
            BlockPos at = this.floor(this.a);
            Rig generator = this.place(this.a, Gear.GENERATOR, at.offset(0, -1, 4));
            this.t.onServer(() -> {
                generator.hurt(1000, this.p(this.b));
                generator.hurt(1000, null);
                check(pa.generator != null && generator.health == RigType.GENERATOR.health, "a Shield Generator that can't be shot down was");
                generator.hurt(1000, this.p(this.a));
                check(pa.generator == null, "GalA can't break their own Shield Generator");
                Civ saved = Civ.load(this.civ(this.a).save(), 1200);
                check(saved.forever && saved.toldForever, "a shield that's always on isn't saved");
            });
            this.t.command(ops + "shield GalA off");
            this.t.waitFor("the op to turn it off", () -> !this.g.shielded(pa) && !this.civ(this.a).forever);
            this.t.command(ops + "shield GalA forever");
            this.t.command(ops + "shield GalA 45");
            this.t.waitFor("a shield of 45 minutes", () -> !this.g.forever(this.civ(this.a)) && this.g.shielded(pa));
            this.t.command(ops + "shield GalA off");

            // a rank, also when they get it later, and gone with the rank
            this.t.command(ops + "shieldrank nosuch on");
            check(this.t.fromServer(() -> this.g.shieldRanks.isEmpty()), "a rank that doesn't exist got shields");
            this.t.command("solsmod-rank create galvip gold");
            this.t.command(ops + "shieldrank GalVip on");
            check(this.t.fromServer(() -> !this.g.shielded(pa)), "someone without the rank is shielded");
            this.t.command("solsmod-rank GalA galvip");
            this.t.waitFor("GalA to hear about the rank's shield", () -> this.a.chat().stream().filter(m -> m.getString().contains("is always on now")).count() == 3);
            this.always(pa);
            this.t.command(ops + "shield GalA off");
            this.always(pa);
            // an attack that's going on isn't cut off by it, and the shield is there again after it
            this.t.command(ops + "shieldrank galvip off");
            this.t.waitFor("GalA to hear it's gone", () -> this.a.wasTold("so it's gone"));
            Invasion i = this.attack(pa);
            this.t.command(ops + "shield GalA forever");
            check(this.t.fromServer(() -> !this.civ(this.a).forever), "GalA got a shield in the middle of an attack");
            this.t.command(ops + "shieldrank galvip on");
            check(this.t.fromServer(() -> !this.g.shielded(pa)), "the attack was cut off");
            this.t.onServer(() -> {
                i.hide();
                this.g.invasions.remove(i);
            });
            this.always(pa);
            this.t.onServer(() -> this.g.save(true)); // (the autosave)
            check(this.savedRanks().size() == 1, "the rank isn't in the galaxy's file: " + this.savedRanks());
            this.t.command("solsmod-rank delete galvip");
            check(this.t.fromServer(() -> !this.g.shielded(pa) && this.g.shieldRanks.isEmpty()), "the shield outlived its rank");
            check(this.savedRanks().isEmpty(), "after a crash the deleted rank's shields are back: " + this.savedRanks());
            // a galaxy from a backup can list a rank that's gone: it can be taken off, and a new rank with that name starts without
            this.t.onServer(() -> this.g.shieldRanks.add("galvip"));
            this.t.command(ops + "shieldrank galvip off");
            check(this.t.fromServer(() -> this.g.shieldRanks.isEmpty()), "a rank that's gone can't be taken off the list");
            this.t.onServer(() -> this.g.shieldRanks.add("galvip"));
            this.t.command("solsmod-rank create galvip gold");
            check(this.t.fromServer(() -> this.g.shieldRanks.isEmpty()), "a new rank got the shields of an old one");
            // ops are a rank too
            this.t.command(ops + "shieldrank op on");
            this.t.command("op GalA");
            this.always(pa);
            this.t.onServer(() -> {
                this.g.save(true);
                Galaxy.open(this.t.server, NAME, this.g.seed); // reads it again, as after a restart
                Galaxy again = Galaxy.named(NAME);
                check(again != this.g && again.shieldRanks.equals(java.util.Set.of("op")) && again.shielded(again.planet(pa.id)), "the ranks aren't saved");
            });
        } finally {
            this.t.command("deop GalA");
            this.t.command("solsmod-rank delete galvip");
            this.t.onServer(() -> {
                Galaxy now = Galaxy.named(NAME);
                now.shieldRanks.clear();
                now.civ(this.a.uuid()).forever = false;
            });
            this.t.command(ops + "protection 120");
        }
    }

    /** The ranks in the galaxy's file: what's left after a crash right now. */
    private net.minecraft.nbt.ListTag savedRanks() {
        return this.t.fromServer(() -> {
            try {
                return net.minecraft.nbt.NbtIo.readCompressed(SubServers.dimensionDir(this.t.server, NAME, "").resolve(Galaxy.FILE), net.minecraft.nbt.NbtAccounter.unlimitedHeap()).getListOrEmpty("shield_ranks");
            } catch (java.io.IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
        });
    }

    private void always(Planet pa) {
        String no = this.t.fromServer(() -> Invasion.refuse(this.g, this.p(this.b), pa));
        check(this.t.fromServer(() -> this.g.shielded(pa)) && no != null && no.contains("always shielded"), "GalA's shield isn't always on: " + no);
    }

    /** B puts an invasion beacon on A's planet. */
    private Invasion attack(Planet pa) {
        this.t.onServer(() -> {
            this.civ(this.b).age = Age.GALACTIC;
            this.p(this.b).getInventory().clearContent();
            this.p(this.a).getInventory().clearContent();
            this.p(this.a).getInventory().setItem(5, new ItemStack(Items.DIAMOND, 7));
            Vec3 at = this.g.standOn(pa);
            SubServers.teleportTo(this.p(this.b), this.g.level(), at, 0, 0);
        });
        this.ready(this.b);
        BlockPos at = this.floor(this.b);
        this.t.onServer(() -> SubServers.teleportTo(this.p(this.a), this.g.level(), Vec3.atBottomCenterOf(at.offset(-6, 0, -6)), 0, 0));
        this.hold(this.b, Gear.INVASION);
        this.b.useOn(at.offset(2, -1, 2), false);
        this.t.waitFor("the invasion", () -> this.g.invasionOf(pa) != null);
        this.t.waitFor("the beacon", () -> this.rig(RigType.BEACON) != null);
        check(this.count(this.b, s -> Gear.of(s) == Gear.INVASION) == 0, "the beacon should be used up");
        return this.t.fromServer(() -> this.g.invasionOf(pa));
    }

    private long troopers() {
        return this.g.level().getEntitiesOfClass(net.minecraft.world.entity.monster.skeleton.Skeleton.class,
            this.home(this.a) == null ? new net.minecraft.world.phys.AABB(-1000, 0, -1000, 1000, 300, 1000) : net.minecraft.world.phys.AABB.ofSize(this.home(this.a).center(), 200, 300, 200), Invasion::isTrooper).size();
    }

    private void invasion() {
        this.in(this.a, this.b);
        this.clearRigs();
        this.command("difficulty easy");
        Planet pa = this.t.fromServer(() -> this.home(this.a));
        Planet pb = this.t.fromServer(() -> this.home(this.b));
        Invasion i = this.attack(pa);
        this.t.waitFor("troops to land", () -> this.troopers() >= 6);
        check(this.t.fromServer(() -> this.b.sees("block_display")) > 50, "the attacker doesn't see the fleet");
        // they shoot the owner, not the attacker
        this.t.onServer(() -> {
            this.p(this.b).setHealth(20);
            this.p(this.a).setGameMode(GameType.SURVIVAL);
        });
        this.t.waitFor("the troops to shoot GalA", () -> this.p(this.a).getHealth() < 20 || this.p(this.a).isDeadOrDying());
        this.t.onServer(() -> this.p(this.a).setGameMode(GameType.CREATIVE));
        this.t.onServer(() -> this.p(this.a).setHealth(20));
        // the invasion goes on after its things were put away and made again (a restart)
        this.t.onServer(() -> {
            var saved = i.save();
            Invasion again = Invasion.load(this.g, saved);
            check(again != null && again.planet == pa && again.attacker.equals(i.attacker) && again.progress == i.progress, "the invasion doesn't load as it was saved");
            i.hide();
        });
        this.t.waitFor("the beacon to be there again", () -> this.rig(RigType.BEACON) != null);
        // held long enough
        this.t.onServer(() -> i.progress = Invasion.TAKE - 40);
        this.t.waitFor("the planet to be conquered", () -> this.b.uuid().equals(pa.owner));
        this.t.waitFor("GalA to start over on another planet", () -> this.home(this.a) != null && this.home(this.a) != pa);
        sleep(500);
        check(this.count(this.a, s -> s.is(Items.DIAMOND)) == 0, "GalA kept their things");
        check(this.count(this.a, Galaxy::isGuide) == 1, "GalA got no new guide");
        check(this.t.fromServer(() -> this.civ(this.a).age) == Age.BASIC, "GalA kept their age");
        check(this.t.fromServer(() -> this.g.level().getEntitiesOfClass(net.minecraft.world.entity.monster.skeleton.Skeleton.class,
            net.minecraft.world.phys.AABB.ofSize(pa.center(), 200, 300, 200), Invasion::isTrooper).isEmpty() && this.rig(RigType.BEACON) == null), "the troops or the beacon stayed");
        this.t.waitFor("the fleet to leave", () -> this.g.level().getEntitiesOfClass(net.minecraft.world.entity.Display.class,
            net.minecraft.world.phys.AABB.ofSize(pa.center(), 300, 400, 300)).isEmpty());
        // B's own home falls: they live on, on the planet they took
        this.t.onServer(() -> {
            this.p(this.b).getInventory().setItem(7, new ItemStack(Items.EMERALD, 3));
            this.g.destroy(pb, this.a.uuid(), "GalA");
        });
        this.t.waitFor("GalB's empire to live on", () -> this.home(this.b) == pa);
        this.t.onServer(() -> this.p(this.b).kill(this.g.level()));
        this.t.waitFor("GalB to die", () -> this.p(this.b).isDeadOrDying());
        this.b.respawn();
        this.t.waitFor("GalB to respawn on the conquered planet", () -> this.p(this.b).isAlive() && this.g.planetAt(this.p(this.b).position()) == pa);
        check(this.t.fromServer(() -> this.civ(this.b).age) == Age.GALACTIC, "GalB lost their age with an empire left");
        this.t.waitFor("the destroyed planet to be gone", () -> pb.blown == Integer.MAX_VALUE);
    }

    private void command(String c) {
        this.t.command(c);
    }

    private void failedInvasion() {
        this.in(this.a, this.b);
        this.clearRigs();
        Planet pa = this.t.fromServer(() -> this.home(this.a));
        this.attack(pa);
        sleep(500);
        // the owner breaks the beacon with their hands, through their own client
        this.t.onServer(() -> {
            Rig beacon = this.rig(RigType.BEACON);
            beacon.health = 1;
            this.p(this.a).setGameMode(GameType.SURVIVAL);
            SubServers.teleportTo(this.p(this.a), this.g.level(), beacon.position().add(2.2, 0, 0), 90, 0);
        });
        sleep(700);
        int box = this.boxOf(this.t.fromServer(() -> this.rig(RigType.BEACON)));
        this.b.attack(box);
        sleep(300);
        check(this.t.fromServer(() -> this.g.invasionOf(pa)) != null, "the attacker broke their own beacon");
        this.a.attack(box);
        this.t.waitFor("the invasion to fail", () -> this.g.invasionOf(pa) == null);
        sleep(300);
        check(this.t.fromServer(() -> this.home(this.a)) == pa && this.t.fromServer(this::troopers) == 0, "GalA should keep their planet, without troops on it");
    }

    private void cracker() throws Exception {
        this.in(this.a, this.b);
        this.clearRigs();
        Planet pa = this.t.fromServer(() -> this.home(this.a));
        Planet pb = this.t.fromServer(() -> this.home(this.b));
        this.t.onServer(() -> {
            this.p(this.b).getInventory().clearContent();
            this.p(this.a).getInventory().clearContent();
            this.p(this.a).getInventory().setItem(5, new ItemStack(Items.DIAMOND, 7));
            SubServers.teleportTo(this.p(this.b), this.g.level(), this.g.standOn(pa), 0, 0);
        });
        this.ready(this.b);
        // one from before they were ships: it does nothing on a planet any more, and isn't used up either
        this.hold(this.b, Gear.CRACKER);
        this.b.use();
        sleep(400);
        check(this.count(this.b, s -> Gear.of(s) == Gear.CRACKER) == 1 && this.t.fromServer(() -> this.g.invasions.isEmpty()), "using it on a planet used it up");
        check(this.b.overlays().stream().anyMatch(x -> x.contains("Take it out to space")), "nobody told them what to do with it now: " + this.b.overlays());
        this.t.onServer(() -> SubServers.savePlayer(this.p(this.b)));
        check(this.file(this.b).contains('"' + Gear.CRACKER.id() + '"'), "the test looks for the wrong thing in the file");
        Vec3 out = this.t.fromServer(() -> GalaxyPlay.nextTo(this.g, pa, 60));
        this.t.onServer(() -> {
            this.p(this.b).setNoGravity(true);
            this.p(this.b).setInvulnerable(true);
            this.civ(this.b).age = Age.GALACTIC; // (also when this test runs alone)
            Vec3 way = out.subtract(this.g.space.at(pa)); // it's put 40 blocks in front of them: away from the planet
            SubServers.teleportTo(this.p(this.b), this.g.space.level(), out, (float) Math.toDegrees(Math.atan2(-way.x, way.z)), 0);
        });
        this.ready(this.b);
        this.b.use();
        this.t.waitFor("their own Planet Cracker out there", () -> this.g.vessels.of(this.b.uuid()) != null);
        check(!this.file(this.b).contains('"' + Gear.CRACKER.id() + '"'), "a crash now would give the used frame back");
        Cracker ship = this.t.fromServer(() -> {
            Cracker x = this.g.vessels.of(this.b.uuid());
            this.p(this.b).setNoGravity(false);
            this.p(this.b).setInvulnerable(false);
            GalaxyPlay.finish(x);
            SubServers.teleportTo(this.p(this.b), this.g.level(), this.g.standOn(pa), 0, 0);
            return x;
        });
        this.ready(this.b);
        this.t.onServer(() -> {
            GalaxyPlay.charged(ship, this.p(this.b), pa);
        });
        this.t.waitFor("the cracker over the planet", () -> this.rig(RigType.CRACKER) != null);
        // shot down: it's safe
        this.t.onServer(() -> this.rig(RigType.CRACKER).hurt(1000, this.p(this.a)));
        this.t.waitFor("the planet to be safe", () -> this.g.invasionOf(pa) == null);
        check(!pa.destroyed, "it was shot down but the planet is gone");
        sleep(400);
        check(this.t.fromServer(() -> ship.target < 0 && ship.cool > 0 && ship.cantCrack(this.p(this.b), pa) != null), "it can fire again right after it was stopped");
        this.t.onServer(() -> {
            GalaxyPlay.finish(ship);
            GalaxyPlay.charged(ship, this.p(this.b), pa);
        });
        this.t.waitFor("it to take aim again", () -> this.g.invasionOf(pa) != null);
        this.t.onServer(() -> {
            SubServers.teleportTo(this.p(this.b), this.g.level(), this.g.standOn(pb), 0, 0);
            this.g.invasionOf(pa).progress = Invasion.CRACK - 30;
        });
        this.t.waitFor("the planet to blow up", () -> pa.destroyed && this.p(this.a).isDeadOrDying());
        check(this.t.fromServer(() -> this.p(this.b).isAlive()), "the attacker died on their own planet");
        this.a.respawn();
        this.t.waitFor("GalA to get another planet", () -> this.p(this.a).isAlive() && this.home(this.a) != null && this.g.planetAt(this.p(this.a).position()) == this.home(this.a));
        check(this.count(this.a, s -> s.is(Items.DIAMOND)) == 0, "GalA kept their things");
        // a crash halfway: what the world hadn't saved yet is blown up again, or pieces of the planet would stay
        this.t.waitFor("it to be cleared away for a part", () -> pa.blown > 5);
        this.t.onServer(() -> {
            this.g.server.saveEverything(true, false, false);
            int saved = pa.blown;
            pa.blown += 3;
            check(Planet.load(pa.save()).blown == saved, "after a crash it would go on after chunks that weren't saved");
            pa.blown = saved;
        });
        this.t.waitFor("the planet to be cleared away", () -> pa.blown == Integer.MAX_VALUE);
        int[] left = new int[1];
        this.slices(pa.x() - 84, pa.x() + 84, (from, to) -> {
            for (BlockPos pos : BlockPos.betweenClosed(from, 10, pa.z() - 84, to, 162, pa.z() + 84)) {
                left[0] += this.g.level().getBlockState(pos).isAir() ? 0 : 1;
            }
        });
        System.out.println("SOLSTEST blocks of rubble left: " + left[0]);
        check(left[0] < 40000, left[0] + " blocks are still there");
        this.t.onServer(() -> this.g.vessels.of(this.b.uuid()).end(""));
    }

    private void untouchable() {
        this.in(this.a, this.b);
        this.clearRigs();
        this.t.onServer(() -> SubServers.teleportTo(this.p(this.a), this.g.level(), Galaxy.station(), 0, 0));
        this.ready(this.a);
        this.t.onServer(() -> {
            ServerPlayer p = this.p(this.a);
            BlockPos deck = BlockPos.containing(Galaxy.station()).below().offset(1, 0, 1);
            check(!this.g.level().getBlockState(deck).isAir(), "no station deck");
            check(!p.gameMode.destroyBlock(deck) && !this.g.level().getBlockState(deck).isAir(), "the station's deck can be mined");
            Arms.explode(this.g.level(), p, Vec3.atCenterOf(deck.above()), 4, true);
            check(!this.g.level().getBlockState(deck).isAir(), "the station's deck can be blown up");
            p.setHealth(20);
        });
        // but a ship can be parked on it
        this.t.onServer(() -> this.p(this.a).getInventory().clearContent());
        this.place(this.a, Gear.FIGHTER, BlockPos.containing(Galaxy.station()).below().offset(0, 0, 4));
        this.clearRigs();
        // a shielded home: no digging, no building nearby, no arrows
        Planet pb = this.t.fromServer(() -> this.home(this.b));
        Planet pa = this.t.fromServer(() -> this.home(this.a));
        this.t.onServer(() -> {
            this.civ(this.b).shield = 72000;
            this.civ(this.b).friends.clear();
            this.civ(this.a).friends.clear();
            check(this.g.keepsOut(this.p(this.a), new BlockPos(pb.x(), 200, pb.z())), "someone can build over a shielded planet");
            check(!this.g.keepsOut(this.p(this.b), new BlockPos(pb.x(), 200, pb.z())), "its owner can't build there");
            check(!this.p(this.a).gameMode.destroyBlock(pb.spawn().below()), "a shielded planet can be mined");
            // nor one side of a copycat panel with more sides
            BlockPos panel = new BlockPos(pb.x(), 200, pb.z());
            BlockState sides = SolsMod.COPYCAT_PANEL.defaultBlockState().setValue(CopycatPanelBlock.SIDE.get(Direction.NORTH), true);
            this.g.level().setBlockAndUpdate(panel, sides);
            SubServers.teleportTo(this.p(this.a), this.g.level(), Vec3.atBottomCenterOf(panel.offset(0, -1, -2)), 0, 0);
            this.p(this.a).gameMode.destroyBlock(panel);
            check(this.g.level().getBlockState(panel) == sides, "a side of a copycat panel over a shielded planet can be broken");
            this.g.level().setBlockAndUpdate(panel, Blocks.AIR.defaultBlockState());
            this.p(this.b).invulnerableTime = 0;
            this.p(this.b).hurtServer(this.g.level(), this.g.level().damageSources().playerAttack(this.p(this.a)), 4);
            check(this.p(this.b).getHealth() == 20, "someone on a shielded planet was hurt by another player");
            // who attacks loses their own shield
            this.civ(this.b).shield = 0;
            this.civ(this.a).shield = 72000;
            this.g.attacked(this.p(this.a), Vec3.atCenterOf(pa.spawn()));
            check(this.civ(this.a).shield > 0, "defending your own planet took your shield away");
            Arms.explode(this.g.level(), this.p(this.a), Vec3.atCenterOf(pb.spawn().above(20)), 1, false);
            check(this.civ(this.a).shield == 0, "an attacker kept their shield");
        });
    }

    /** On a platform over GalB's shielded planet: GalA can't change what a block is set to, GalB can. */
    private void shieldedSettings() {
        this.in(this.a, this.b);
        this.clearRigs();
        ServerLevel level = this.g.level();
        Planet pb = this.t.fromServer(() -> this.home(this.b));
        BlockPos sorter = new BlockPos(pb.x(), 200, pb.z());
        BlockPos sensor = sorter.east();
        BlockPos wireless = sorter.west();
        Iterable<BlockPos> platform = BlockPos.betweenClosed(sorter.offset(-2, -1, -3), sorter.offset(2, -1, 1));
        this.t.onServer(() -> {
            this.civ(this.b).shield = 72000;
            this.civ(this.b).friends.clear();
            platform.forEach(pos -> level.setBlockAndUpdate(pos, Blocks.STONE.defaultBlockState()));
            level.setBlockAndUpdate(sorter, SolsMod.SORTER_HOPPER.defaultBlockState());
            level.setBlockAndUpdate(sensor, SolsMod.BLOCK_SENSOR.defaultBlockState());
            level.setBlockAndUpdate(wireless, WirelessRedstone.WIRELESS_BLOCK.defaultBlockState());
        });
        try {
            String before = this.t.fromServer(() -> settings(level, sorter, sensor, wireless));
            this.useAll(this.a, sorter, sensor, wireless);
            sleep(1000);
            check(this.a.menu() == 0, "the list of a sorter hopper on a shielded planet can be opened");
            String after = this.t.fromServer(() -> settings(level, sorter, sensor, wireless));
            check(after.equals(before), "settings of blocks on a shielded planet can be changed: " + before + " became " + after);
            // the planet's owner, with the very same clicks and packets
            this.useAll(this.b, sorter, sensor, wireless);
            this.t.waitFor("the owner to open the sorter's list", () -> this.b.menu() != 0);
            this.t.waitFor("the owner to change every setting", () -> {
                String[] was = before.split(", ");
                String[] now = settings(level, sorter, sensor, wireless).split(", ");
                return java.util.stream.IntStream.range(0, was.length).noneMatch(i -> was[i].equals(now[i]));
            });
        } finally {
            this.t.onServer(() -> {
                List.of(sorter, sensor, wireless).forEach(pos -> level.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState()));
                platform.forEach(pos -> level.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState()));
                this.civ(this.b).shield = 0;
            });
        }
    }

    /** Sneak and right-click the sorter with an item, and the packets the screens of all three send. */
    private void useAll(TestClient c, BlockPos sorter, BlockPos sensor, BlockPos wireless) {
        this.t.onServer(() -> {
            ServerPlayer p = this.p(c);
            p.getInventory().clearContent();
            p.getInventory().setItem(p.getInventory().getSelectedSlot(), new ItemStack(Items.STICK));
            SubServers.teleportTo(p, this.g.level(), Vec3.atBottomCenterOf(sorter.offset(0, 0, -2)), 0, 0);
        });
        this.ready(c);
        c.keys(new Input(false, false, false, false, false, true, false));
        this.t.waitFor(c.name + " to sneak", () -> this.p(c).isSecondaryUseActive());
        c.send(new SorterPayloads.Filter(sorter, 0, BuiltInRegistries.ITEM.getId(Items.DIAMOND)));
        c.send(new SensorPayloads.SetDir(sensor, this.t.fromServer(() -> this.g.level().getBlockState(sensor).getValue(BlockSensorBlock.FACING).getOpposite().get3DDataValue())));
        c.send(new SensorPayloads.Filter(sensor, 4, BuiltInRegistries.BLOCK.getId(Blocks.STONE)));
        c.send(new ConfigurePayload(wireless, 0, 4321));
        c.useOn(sorter, false);
        c.keys(Input.EMPTY);
    }

    private static String settings(ServerLevel level, BlockPos sorter, BlockPos sensor, BlockPos wireless) {
        return "sorter list " + ((SorterHopperBlockEntity) level.getBlockEntity(sorter)).filter().size()
            + ", sensor side " + level.getBlockState(sensor).getValue(BlockSensorBlock.FACING)
            + ", sensor blocks " + ((BlockSensorBlockEntity) level.getBlockEntity(sensor)).blocks().size()
            + ", frequency " + ((WirelessRedstoneBlockEntity) level.getBlockEntity(wireless)).getFrequency();
    }

    /** The pilot leaves a ship in space: the passenger flies on. Both leave as when the server stops: the ship is kept. */
    private void crew() {
        this.in(this.a, this.b);
        this.clearRigs();
        BlockPos at = this.floor(this.a);
        this.t.onServer(() -> SubServers.teleportTo(this.p(this.b), this.g.level(), Vec3.atBottomCenterOf(at.offset(-4, 0, -4)), 0, 0));
        this.t.onServer(() -> this.p(this.a).getInventory().clearContent());
        sleep(500);
        Rig ship = this.place(this.a, Gear.DROPSHIP, at.offset(0, -1, 4));
        this.board(this.a, ship);
        this.t.onServer(() -> SubServers.teleportTo(this.p(this.b), this.g.level(), Vec3.atBottomCenterOf(at.offset(0, 0, 1)), 0, 0));
        sleep(500);
        this.board(this.b, ship);
        check(this.t.fromServer(() -> ship.pilot() == this.p(this.a) && ship.players().size() == 2), "GalB should be a passenger");
        this.t.onServer(() -> SubServers.toLobby(this.p(this.a)));
        this.t.waitFor("GalB to take over", () -> ship.pilot() == this.p(this.b));
        check(this.t.fromServer(() -> this.civ(this.a).flying) == null, "the ship was also stored with GalA");
        this.t.onServer(() -> SubServers.toLobby(this.p(this.b)));
        check(this.t.fromServer(() -> this.civ(this.b).flying) != null && this.t.fromServer(() -> this.rig(RigType.DROPSHIP)) == null, "the ship wasn't stored with GalB");
        // an old copy of it, as a crash can leave one in the world, is thrown away
        this.t.onServer(() -> SubServers.join(this.p(this.a), NAME));
        sleep(1000);
        this.t.onServer(() -> {
            Rig copy = Rig.place(this.g.level(), RigType.DROPSHIP, this.p(this.a).position().add(0, 3, 0), 0, this.b.uuid(), this.civ(this.b).flying);
            Rig.unloaded(copy.root);
            Rig.loaded(copy.root, this.g.level());
        });
        this.t.waitFor("the old copy to be gone", () -> this.rig(RigType.DROPSHIP) == null);
        this.t.onServer(() -> SubServers.join(this.p(this.b), NAME));
        this.t.waitFor("GalB's ship to come back", () -> Rig.under(this.p(this.b)) != null);
        check(this.t.fromServer(() -> this.civ(this.b).flying) == null, "the ship is both flying and stored");
        this.clearRigs();
    }

    private void noLobby() {
        this.in(this.a);
        this.clearRigs();
        BlockPos at = this.floor(this.a);
        this.t.onServer(() -> this.p(this.a).getInventory().clearContent());
        this.board(this.a, this.place(this.a, Gear.FIGHTER, at.offset(3, -1, 3)));
        this.t.command("solsmod-sub lobby off");
        try {
            this.t.leave(this.a);
            sleep(500);
            this.a = this.t.join("GalA");
            this.t.waitFor("GalA to be back in their ship", () -> this.g.online(this.a.uuid()) != null && Rig.under(this.p(this.a)) != null);
            sleep(500);
            check(this.t.fromServer(() -> Rig.all().stream().filter(r -> r.type == RigType.FIGHTER).count()) == 1, "there are two ships now");
        } finally {
            this.t.command("solsmod-sub lobby on");
        }
        this.clearRigs();
    }

    private static final java.util.concurrent.atomic.AtomicInteger ELSEWHERE = new java.util.concurrent.atomic.AtomicInteger();

    /**
     * When a player's game closes the connection, Fabric says so on the network's thread. Taking their ship out of the world
     * there broke the world's lists now and then: the server crashed, or nothing around them moved any more when they came back.
     */
    private void quits() {
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents.ENTITY_UNLOAD.register((e, level) -> {
            if (!level.getServer().isSameThread()) {
                ELSEWHERE.incrementAndGet();
            }
        });
        for (int i = 0; i < 3; i++) {
            this.in(this.a);
            this.clearRigs();
            BlockPos at = this.floor(this.a);
            this.t.onServer(() -> this.p(this.a).getInventory().clearContent());
            Rig ship = this.place(this.a, Gear.FIGHTER, at.offset(3, -1, 3));
            this.board(this.a, ship);
            this.t.leave(this.a);
            check(this.t.fromServer(ship.root::isRemoved), "the ship stayed behind");
            check(ELSEWHERE.get() == 0, ELSEWHERE.get() + " entities were taken out of the world by another thread");
            this.a = this.t.join("GalA");
        }
        this.in(this.a);
        this.clearRigs();
    }

    /** The server crashes before the player's own file is saved again: it's put back to what it was before they joined. */
    private void crash() throws Exception {
        this.in(this.a);
        this.t.onServer(() -> SubServers.toLobby(this.p(this.a)));
        this.t.onServer(() -> {
            this.p(this.a).getInventory().clearContent();
            this.p(this.a).getInventory().setItem(4, new ItemStack(Items.POTATO, 5));
        });
        this.t.leave(this.a);
        sleep(500);
        java.nio.file.Path world = this.t.server.getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT);
        java.nio.file.Path own;
        try (var files = java.nio.file.Files.walk(world)) {
            own = files.filter(f -> f.getFileName().toString().equals(this.a.uuid() + ".dat")).findFirst().orElseThrow();
        }
        byte[] before = java.nio.file.Files.readAllBytes(own);
        this.a = this.t.join("GalA");
        this.t.onServer(() -> SubServers.join(this.p(this.a), NAME));
        sleep(1000);
        java.nio.file.Path state;
        try (var files = java.nio.file.Files.walk(world)) {
            state = files.filter(f -> f.toString().contains(this.a.uuid().toString()) && f.getFileName().toString().equals(NAME + ".dat")).findFirst().orElseThrow();
        }
        this.t.onServer(() -> this.p(this.a).getInventory().setItem(6, new ItemStack(Items.DIAMOND, 9)));
        this.t.onServer(() -> SubServers.toLobby(this.p(this.a))); // saves the diamonds
        sleep(300);
        this.t.onServer(() -> SubServers.join(this.p(this.a), NAME));
        sleep(500);
        check(!net.minecraft.nbt.NbtIo.readCompressed(state, net.minecraft.nbt.NbtAccounter.unlimitedHeap()).contains("saved_on_leave"), "what was saved when they quit is trusted for ever");
        byte[] good = java.nio.file.Files.readAllBytes(state);
        this.t.leave(this.a);
        sleep(500);
        java.nio.file.Files.write(own, before);
        java.nio.file.Files.write(state, good);
        this.a = this.t.join("GalA");
        sleep(1000);
        check(this.count(this.a, s -> s.is(Items.DIAMOND)) == 0, "the galaxy's things came to the lobby");
        this.t.onServer(() -> SubServers.join(this.p(this.a), NAME));
        sleep(1000);
        check(this.count(this.a, s -> s.is(Items.DIAMOND)) == 9 && this.count(this.a, s -> s.is(Items.POTATO)) == 0, "after a crash they have " + this.items(this.a));
        check(this.t.fromServer(() -> this.g.planetAt(this.p(this.a).position())) == this.t.fromServer(() -> this.home(this.a)), "after a crash they aren't home but at " + this.t.fromServer(() -> this.p(this.a).position()));
    }

    /** Kicked to the lobby for dying, their spot in the galaxy is forgotten: they come back at home, not on the station. */
    private void deathBan() {
        this.in(this.a);
        this.t.command("solsmod-sub settings " + NAME + " deathban kick");
        try {
            this.t.onServer(() -> this.p(this.a).kill(this.g.level()));
            this.t.waitFor("GalA to die", () -> this.p(this.a).isDeadOrDying());
            this.a.respawn();
            this.t.waitFor("GalA to be in the lobby", () -> this.p(this.a).isAlive() && this.g.online(this.a.uuid()) == null);
            sleep(500);
            this.t.onServer(() -> SubServers.join(this.p(this.a), NAME));
            sleep(1000);
            check(this.t.fromServer(() -> this.g.planetAt(this.p(this.a).position()) == this.home(this.a)), "GalA came back at " + this.t.fromServer(() -> this.p(this.a).position()));
        } finally {
            this.t.command("solsmod-sub settings " + NAME + " deathban off");
        }
    }

    /** This player's own file as it's on the disk right now: what they'd have after a crash. */
    private String file(TestClient c) throws Exception {
        java.nio.file.Path world = this.t.server.getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT);
        java.nio.file.Path own;
        try (var files = java.nio.file.Files.walk(world)) {
            own = files.filter(f -> f.getFileName().toString().equals(c.uuid() + ".dat")).findFirst().orElseThrow();
        }
        return this.t.fromServer(() -> {
            try {
                return net.minecraft.nbt.NbtIo.readCompressed(own, net.minecraft.nbt.NbtAccounter.unlimitedHeap()).toString();
            } catch (java.io.IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
        });
    }

    /** The galaxy remembers their new planet at once, so their own file has to have what came with it. */
    private void crashAfterStart() throws Exception {
        TestClient fresh = this.t.join("GalNew");
        this.in(fresh);
        check(this.file(fresh).contains("solsmod_galaxy_guide"), "a crash now would lose the things a new player starts with");
        this.t.onServer(() -> {
            this.p(fresh).getInventory().setItem(9, new ItemStack(Items.DIAMOND, 7));
            SubServers.savePlayer(this.p(fresh));
        });
        check(this.file(fresh).contains("id:\"minecraft:diamond\""), "the test looks at the wrong file");
        Planet was = this.t.fromServer(() -> this.home(fresh));
        this.t.onServer(() -> this.g.conquered(was, this.a.uuid(), "GalA"));
        this.t.waitFor("GalNew to start over", () -> this.home(fresh) != null && this.home(fresh) != was);
        sleep(300);
        String after = this.file(fresh);
        check(!after.contains("id:\"minecraft:diamond\"") && after.contains("solsmod_galaxy_guide"), "a crash now would undo starting over");
        // paying for an age: the galaxy has the age at once, so what it cost has to be gone too
        this.t.onServer(() -> {
            this.p(fresh).getInventory().setItem(10, new ItemStack(Items.COBBLESTONE, 64));
            this.p(fresh).getInventory().setItem(11, new ItemStack(Items.COAL, 16));
            this.p(fresh).getInventory().setItem(12, new ItemStack(Items.IRON_INGOT, 16));
            SubServers.savePlayer(this.p(fresh));
        });
        fresh.command("galaxy");
        this.t.waitFor("the menu", () -> this.menuOpen(fresh));
        fresh.clickMenu(GalaxyMenu.AGES + 1);
        this.t.waitFor("the Industrial Age", () -> this.civ(fresh).age == Age.INDUSTRIAL);
        check(!this.file(fresh).contains("id:\"minecraft:iron_ingot\""), "a crash now would give back what the age cost");
        this.t.leave(fresh);
    }

    /** After a restart the countdown waits for the planet's owner: they were thrown out of the game too. */
    private void crackerRestart() {
        this.in(this.a, this.b);
        this.clearRigs();
        Planet pa = this.t.fromServer(() -> this.home(this.a));
        this.t.onServer(() -> {
            GalaxyPlay.charged(GalaxyPlay.finished(this.g, this.b.uuid(), GalaxyPlay.nextTo(this.g, pa, 60)), this.p(this.b), pa);
        });
        this.t.waitFor("it to take aim", () -> this.g.invasionOf(pa) != null);
        this.t.onServer(() -> {
            this.g.invasionOf(pa).progress = Invasion.CRACK - 100;
            SubServers.toLobby(this.p(this.a));
            Invasion before = this.g.invasionOf(pa);
            Invasion after = Invasion.load(this.g, before.save());
            before.hide();
            this.g.invasions.remove(before);
            this.g.invasions.add(after);
        });
        int was = this.t.fromServer(() -> this.g.invasionOf(pa).progress);
        sleep(8000); // longer than what was left of the countdown
        check(!pa.destroyed && this.t.fromServer(() -> this.g.invasionOf(pa).progress) == was, "the countdown went on before the owner could come back");
        this.t.onServer(() -> SubServers.join(this.p(this.a), NAME));
        this.t.waitFor("the countdown to go on", () -> this.g.invasionOf(pa).progress > 0 && this.g.invasionOf(pa).waits() == 0);
        check(this.t.fromServer(() -> Invasion.CRACK - this.g.invasionOf(pa).progress) > 20 * 20, "the owner has no time left to do anything");
        // nobody comes back: it doesn't wait for ever
        this.t.onServer(() -> {
            SubServers.toLobby(this.p(this.a));
            Invasion before = this.g.invasionOf(pa);
            Invasion after = Invasion.load(this.g, before.save());
            before.hide();
            this.g.invasions.remove(before);
            this.g.invasions.add(after);
            after.waitAtMost(20);
        });
        int then = this.t.fromServer(() -> this.g.invasionOf(pa).progress);
        this.t.waitFor("the countdown to go on without the owner", () -> this.g.invasionOf(pa).progress > then);
        this.t.onServer(() -> SubServers.join(this.p(this.a), NAME));
        this.t.waitFor("the cracker to be there again", () -> this.rig(RigType.CRACKER) != null);
        this.t.onServer(() -> this.rig(RigType.CRACKER).hurt(1000, null));
        this.t.waitFor("the planet to be safe", () -> this.g.invasionOf(pa) == null && !pa.destroyed);
        // one that was going on when Planet Crackers became ships: there's no ship to it, and it still ends properly
        this.t.onServer(() -> {
            this.g.vessels.of(this.b.uuid()).end("");
            CompoundTag old = new CompoundTag();
            old.putInt("planet", pa.id);
            old.putString("attacker", this.b.uuid().toString());
            old.putString("name", "GalB");
            old.putBoolean("crack", true);
            old.putDouble("x", pa.x() + 0.5);
            old.putDouble("y", pa.spawn().getY() + 34);
            old.putDouble("z", pa.z() + 0.5);
            old.putInt("progress", 200);
            this.g.invasions.add(Invasion.load(this.g, old));
        });
        this.t.waitFor("the old cracker over the planet", () -> this.rig(RigType.CRACKER) != null && this.g.invasionOf(pa).progress > 200);
        this.t.onServer(() -> this.g.invasionOf(pa).progress = Invasion.CRACK - 30);
        this.t.waitFor("the old attack to end properly", () -> pa.destroyed && this.g.invasionOf(pa) == null);
        check(this.t.fromServer(() -> this.g.hauls.stream().anyMatch(h -> h.planet == pa.id && h.owner.equals(this.b.uuid()) && h.ship < 0)), "nothing is collected for them");
        this.t.waitFor("GalA to die with it", () -> this.p(this.a).isDeadOrDying());
        this.a.respawn();
        this.t.waitFor("GalA to get another planet", () -> this.p(this.a).isAlive() && this.home(this.a) != null && this.g.planetAt(this.p(this.a).position()) == this.home(this.a));
    }

    /** A server that stops closes the galaxy before the last chunks are saved: a tank still has to know which planet it's on. */
    private void goneWithThePlanet() {
        this.in(this.a, this.b);
        this.clearRigs();
        Planet pb = this.t.fromServer(() -> this.home(this.b));
        Rig parked = this.t.fromServer(() -> Rig.place(this.g.level(), RigType.TANK, this.p(this.b).position().add(4, 1, 0), 0, this.b.uuid(), null));
        sleep(500);
        check(this.t.fromServer(() -> !parked.root.isRemoved() && this.rig(RigType.TANK) == parked), "the tank isn't there to begin with");
        for (boolean gone : new boolean[]{false, true}) {
            this.t.onServer(() -> {
                Galaxy.named(NAME).save(true);
                Galaxy.deleted(NAME);
                Rig.unloaded(parked.root);
                Galaxy.open(this.t.server, NAME, this.g.seed);
                Galaxy.named(NAME).planet(pb.id).destroyed = gone;
                Galaxy.named(NAME).planet(pb.id).blown = gone ? Integer.MAX_VALUE : pb.blown; // all over by the time the tank loads
                Rig.loaded(parked.root, Galaxy.named(NAME).level());
            });
            sleep(500);
            this.t.onServer(() -> {
                Galaxy.named(NAME).planet(pb.id).destroyed = false;
                Galaxy.named(NAME).planet(pb.id).blown = pb.blown;
            });
            check(this.t.fromServer(() -> parked.root.isRemoved() == gone && (this.rig(RigType.TANK) == null) == gone),
                gone ? "a tank outlived its planet" : "the tank didn't come back after a restart");
        }
    }

    private void saved() throws Exception {
        this.in(this.a, this.b);
        this.t.onServer(() -> SubServers.toLobby(this.p(this.b)));
        this.t.onServer(() -> {
            this.g.save(true);
            int planets = this.g.planets().size();
            long blocks = this.g.planets().stream().filter(p -> !p.destroyed).count();
            Galaxy.open(this.t.server, NAME, this.g.seed); // reads it again, as after a restart
            Galaxy again = Galaxy.named(NAME);
            check(again != this.g && again.planets().size() == planets && again.planets().stream().filter(p -> !p.destroyed).count() == blocks, "not every planet was loaded");
            for (Planet p : this.g.planets()) {
                Planet q = again.planet(p.id);
                check(q.name.equals(p.name) && q.type == p.type && q.radius == p.radius && java.util.Objects.equals(q.owner, p.owner)
                    && q.shape().oreCount().equals(p.shape().oreCount()), "planet " + p.name + " changed");
            }
            Civ c = again.civ(this.a.uuid());
            check(c != null && c.home == this.civ(this.a).home && c.age == this.civ(this.a).age, "GalA's civilization changed");
        });
        sleep(1000);
        Galaxy now = this.t.fromServer(() -> Galaxy.named(NAME));
        check(this.t.fromServer(() -> now.planetAt(this.p(this.a).position()) == now.home(now.civ(this.a.uuid()))), "GalA isn't at home after it");
    }
}
