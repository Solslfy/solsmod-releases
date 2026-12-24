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
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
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
        tests.put("galaxy: ages, workshop and machines", t -> new GalaxyTest(t).workshop());
        tests.put("galaxy: guns", t -> new GalaxyTest(t).guns());
        tests.put("galaxy: ships", t -> new GalaxyTest(t).ships());
        tests.put("galaxy: shield and friends", t -> new GalaxyTest(t).shield());
        tests.put("galaxy: ops change shields", t -> new GalaxyTest(t).opShield());
        tests.put("galaxy: invasion", t -> new GalaxyTest(t).invasion());
        tests.put("galaxy: invasion that fails", t -> new GalaxyTest(t).failedInvasion());
        tests.put("galaxy: planet cracker", t -> new GalaxyTest(t).cracker());
        tests.put("galaxy: station and shield can't be touched", t -> new GalaxyTest(t).untouchable());
        tests.put("galaxy: a shield covers sorter hoppers, sensors and wireless redstone", t -> new GalaxyTest(t).shieldedSettings());
        tests.put("galaxy: two in a ship", t -> new GalaxyTest(t).crew());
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
        this.t.waitFor("the chunks around " + c.name, () -> this.p(c).level().isPositionEntityTicking(this.p(c).blockPosition()));
        sleep(600);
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
        this.t.onServer(() -> {
            ServerLevel level = this.g.level();
            int iron = 0;
            int outside = 0;
            for (BlockPos pos : BlockPos.betweenClosed(pa.x() - 50, 20, pa.z() - 50, pa.x() + 50, 180, pa.z() + 50)) {
                var state = level.getBlockState(pos);
                if (state.is(Blocks.IRON_ORE) || state.is(Blocks.DEEPSLATE_IRON_ORE)) {
                    iron++;
                }
                if (!state.isAir() && Vec3.atCenterOf(pos).distanceTo(pa.center()) > pa.skyRadius()) {
                    outside++;
                }
            }
            check(iron > 100, "only " + iron + " iron ore in the planet");
            check(outside == 0, outside + " blocks float outside the planet");
            check(SubServers.portalTarget(this.t.server, level, Level.NETHER) == null, "portals should lead nowhere");
        });
        // the quick ways out are closed
        BlockPos before = this.t.fromServer(() -> this.p(this.a).blockPosition());
        for (String command : List.of("rtp", "home", "back", "tpa GalB")) {
            this.a.command(command);
        }
        sleep(1500);
        check(this.t.fromServer(() -> this.p(this.a).blockPosition()).distManhattan(before) < 3, "a teleport command worked in the galaxy");
        // falling off the edge
        this.t.onServer(() -> this.p(this.a).teleportTo(pa.x() + pa.radius + 5.5, 20, pa.z() + 0.5));
        this.t.waitFor("gravity to pull GalA back", () -> this.p(this.a).getY() > Planet.CENTER_Y);
        check(this.t.fromServer(() -> this.p(this.a).isAlive()), "falling off killed them");
        // dying: back home
        this.t.onServer(() -> this.p(this.a).kill(this.g.level()));
        this.t.waitFor("GalA to die", () -> this.p(this.a).isDeadOrDying());
        this.a.respawn();
        this.t.waitFor("GalA to respawn at home", () -> this.p(this.a).isAlive() && this.g.planetAt(this.p(this.a).position()) == pa);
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
        this.t.waitFor("the guide to open the menu", () -> this.p(this.a).containerMenu instanceof GalaxyMenu && this.a.menu() != 0);
        this.a.clickMenu(12); // one iron short
        sleep(400);
        check(this.t.fromServer(() -> this.civ(this.a).age) == Age.BASIC && this.count(this.a, s -> s.is(Items.COBBLESTONE)) == 64, "advanced (or paid) without enough iron");
        this.a.clickMenu(GalaxyMenu.WORKSHOP + Gear.BUGGY.ordinal());
        this.a.clickMenu(13); // skipping an age
        sleep(400);
        check(this.count(this.a, s -> Gear.of(s) != null) == 0 && this.t.fromServer(() -> this.civ(this.a).age) == Age.BASIC, "built or skipped something that's locked");
        this.t.onServer(() -> this.p(this.a).getInventory().setItem(12, new ItemStack(Items.IRON_INGOT, 64)));
        this.a.clickMenu(12);
        this.t.waitFor("the Industrial Age", () -> this.civ(this.a).age == Age.INDUSTRIAL);
        check(this.count(this.a, s -> s.is(Items.COBBLESTONE)) == 0 && this.count(this.a, s -> s.is(Items.IRON_INGOT)) == 48 && this.count(this.a, s -> s.is(Items.COAL)) == 4, "the Industrial Age cost the wrong things");
        this.t.onServer(() -> {
            this.p(this.a).getInventory().setItem(13, new ItemStack(Items.REDSTONE, 40));
            this.p(this.a).getInventory().setItem(14, new ItemStack(Items.COPPER_INGOT, 40));
        });
        this.a.clickMenu(GalaxyMenu.WORKSHOP + Gear.DRILL.ordinal());
        this.t.waitFor("a drill rig", () -> this.count(this.a, s -> Gear.of(s) == Gear.DRILL) == 1);
        // nothing can be taken out of the menu
        this.a.clickMenu(4);
        sleep(300);
        check(this.t.fromServer(() -> this.p(this.a).containerMenu.getCarried().isEmpty()), "took the menu's own item");
        this.a.clickMenu(8);
        sleep(400);
        this.t.onServer(() -> this.p(this.a).closeContainer());
        this.a.command("galaxy map");
        this.t.waitFor("the map", () -> this.p(this.a).containerMenu instanceof GalaxyMenu);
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
        this.t.waitFor("the ship to reach space", () -> this.p(this.a).getY() > home.spawn().getY() + 40);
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
            Arms.explode(this.g.level(), null, r.middle().add(0, 3, 0), 2, false);
            check(r.health < hull, "the explosion didn't hurt the ship");
            this.p(this.a).invulnerableTime = 0;
            this.p(this.a).hurtServer(this.g.level(), this.g.level().damageSources().mobAttack(EntityTypes.ZOMBIE.create(this.g.level(), EntitySpawnReason.COMMAND)), 5);
            check(this.p(this.a).getHealth() == health, "the pilot was hurt inside the ship");
        });
        // land at home, get out, and see that it's still there after its chunk was unloaded and loaded again
        this.t.onServer(() -> {
            Rig r = Rig.under(this.p(this.a));
            r.velocity = Vec3.ZERO;
            r.moveTo(Vec3.atBottomCenterOf(at.offset(0, 1, 0)));
        });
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
        this.hold(this.b, Gear.CRACKER);
        this.t.onServer(() -> SubServers.savePlayer(this.p(this.b)));
        check(this.file(this.b).contains('"' + Gear.CRACKER.id() + '"'), "the test looks for the wrong thing in the file");
        this.b.use();
        this.t.waitFor("the cracker over the planet", () -> this.rig(RigType.CRACKER) != null);
        check(!this.file(this.b).contains('"' + Gear.CRACKER.id() + '"'), "a crash now would give the used Planet Cracker back");
        // shot down: it's safe
        this.t.onServer(() -> this.rig(RigType.CRACKER).hurt(1000, this.p(this.a)));
        this.t.waitFor("the planet to be safe", () -> this.g.invasionOf(pa) == null);
        check(!pa.destroyed, "it was shot down but the planet is gone");
        sleep(400);
        this.hold(this.b, Gear.CRACKER);
        this.b.use();
        this.t.waitFor("the second cracker", () -> this.g.invasionOf(pa) != null);
        this.t.onServer(() -> {
            SubServers.teleportTo(this.p(this.b), this.g.level(), this.g.standOn(pb), 0, 0);
            this.g.invasionOf(pa).progress = Invasion.CRACK - 30;
        });
        this.t.waitFor("the planet to blow up", () -> pa.destroyed && this.p(this.a).isDeadOrDying());
        check(this.t.fromServer(() -> this.p(this.b).isAlive()), "the attacker died on their own planet");
        this.a.respawn();
        this.t.waitFor("GalA to get another planet", () -> this.p(this.a).isAlive() && this.home(this.a) != null && this.g.planetAt(this.p(this.a).position()) == this.home(this.a));
        check(this.count(this.a, s -> s.is(Items.DIAMOND)) == 0, "GalA kept their things");
        this.t.waitFor("the planet to be cleared away", () -> pa.blown == Integer.MAX_VALUE);
        this.t.onServer(() -> {
            int left = 0;
            for (BlockPos pos : BlockPos.betweenClosed(pa.x() - 45, 50, pa.z() - 45, pa.x() + 45, 150, pa.z() + 45)) {
                left += this.g.level().getBlockState(pos).isAir() ? 0 : 1;
            }
            System.out.println("SOLSTEST blocks of rubble left: " + left);
            check(left < 30000, left + " blocks are still there");
        });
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
        this.t.waitFor("the menu", () -> this.p(fresh).containerMenu instanceof GalaxyMenu && fresh.menu() != 0);
        fresh.clickMenu(12);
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
            Invasion.start(this.g, this.p(this.b), pa, true, this.p(this.a).position());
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
