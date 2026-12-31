package dev.stone.solsmod.galaxy;

import dev.stone.solsmod.servertest.ServerTests;
import dev.stone.solsmod.servertest.TestClient;
import dev.stone.solsmod.sub.SubServers;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import static dev.stone.solsmod.servertest.ServerTests.check;
import static dev.stone.solsmod.servertest.ServerTests.sleep;

/** What AliensTest and EmpireTest share: a galaxy of their own, and two players in it. */
class AlienWorld {
    static final String NAME = "alitest";
    final ServerTests t;
    Galaxy g;
    /** With the resource pack, and without it. Neither has Solsmod. */
    TestClient a;
    TestClient b;

    AlienWorld(ServerTests t) {
        this.t = t;
        if (!t.fromServer(() -> SubServers.names().contains(NAME))) {
            t.command("solsmod-sub create " + NAME + " galaxy 4242");
        }
        t.command("difficulty easy");
        this.g = t.fromServer(() -> Galaxy.named(NAME));
        check(this.g != null, "no galaxy was made");
        this.a = t.join("AlienA");
        this.b = t.join("AlienB", false);
    }

    ServerPlayer p(TestClient c) {
        return this.t.player(c);
    }

    Civ civ(TestClient c) {
        return this.g.civ(c.uuid());
    }

    Planet home(TestClient c) {
        return this.civ(c) == null ? null : this.g.home(this.civ(c));
    }

    /** In the galaxy at home, alive, in survival, with nothing on them, and everything between them and the aliens is as on the first day. */
    void in(TestClient... who) {
        this.t.onServer(() -> {
            for (Invasion i : List.copyOf(this.g.invasions)) {
                i.troops().forEach(Entity::discard);
                i.hide();
                this.g.invasions.remove(i);
            }
            Rig.all().stream().filter(r -> r.root.level() == this.g.level()).forEach(Rig::remove);
            this.g.aliens.on = true;
            this.g.aliens.raidsOn = true;
            for (Civ c : this.g.civs()) {
                this.g.empires.fall(c);
                c.shield = 0;
            }
            for (Planet p : this.g.planets()) {
                if (p.town != null) {
                    p.town.dead.clear();
                    p.town.used.clear();
                    p.town.unrest = 0;
                    p.town.alone = 0;
                }
            }
            Fighter.all().forEach(Fighter::leave);
            this.g.aliens.raids.clear();
            this.g.empires.asks.clear();
        });
        for (TestClient c : who) {
            this.t.onServer(() -> SubServers.join(this.p(c), NAME));
            if (this.t.fromServer(() -> this.p(c).isDeadOrDying())) {
                c.respawn();
                this.t.waitFor(c.name + " to be alive", () -> this.p(c).isAlive());
            }
            this.t.waitFor(c.name + " to have a planet", () -> this.home(c) != null && this.g.online(c.uuid()) != null);
            this.t.onServer(() -> {
                ServerPlayer p = this.p(c);
                p.closeContainer();
                p.setGameMode(GameType.SURVIVAL);
                p.stopRiding();
                p.removeAllEffects();
                p.setHealth(20);
                p.getFoodData().setFoodLevel(20);
                p.getInventory().clearContent();
                this.civ(c).shield = 0;
                this.g.toHome(p, this.civ(c));
            });
            this.ready(c);
        }
    }

    void ready(TestClient c) {
        this.t.waitFor("the chunks around " + c.name, () -> this.p(c).level().isPositionEntityTicking(this.p(c).blockPosition()));
        sleep(500);
    }

    /** They can be hit, but not killed. */
    void tough(TestClient c) {
        this.t.onServer(() -> this.p(c).addEffect(new MobEffectInstance(MobEffects.REGENERATION, 20 * 600, 9)));
    }

    /** Everything is saved, forgotten and read again, as after a restart. */
    void restart() {
        this.t.onServer(() -> {
            this.g.save(true);
            this.g.invasions.forEach(Invasion::hide);
            this.g.aliens.clear();
            this.reopen();
        });
    }

    /** Reads the save file again. The world stays open, so its chunks must be made from what was read, as they are after a real restart. */
    void reopen() {
        Object made = this.g.level().getChunkSource().getGenerator();
        Galaxy.open(this.t.server, NAME, this.g.seed);
        this.g = Galaxy.named(NAME);
        try {
            for (Object o : List.of(made, ((GalaxyGenerator) made).getBiomeSource())) {
                java.lang.reflect.Field galaxy = o.getClass().getDeclaredField("galaxy");
                galaxy.setAccessible(true);
                galaxy.set(o, this.g);
            }
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    Planet planet(People people) {
        this.t.waitFor("a planet of the " + people.title, () -> this.g.planets().stream().anyMatch(p -> p.aliens == people && p.alien()));
        return this.t.fromServer(() -> this.g.planets().stream().filter(p -> p.aliens == people && p.alien()).findFirst().orElseThrow());
    }

    /** Puts them this far from the middle of a planet, on the ground. */
    void visit(TestClient c, Planet p, int dx, int dz) {
        this.t.onServer(() -> {
            ServerLevel level = this.g.level();
            int x = p.x() + dx;
            int z = p.z() + dz;
            level.getChunk(x >> 4, z >> 4);
            SubServers.teleportTo(this.p(c), level, dx == 0 && dz == 0 ? this.g.standOn(p) : Galaxy.onTop(level, new Vec3(x + 0.5, 0, z + 0.5)), 0, 0);
        });
        this.ready(c);
    }

    void village(TestClient c, Planet p) {
        this.visit(c, p, 0, 0);
        try {
            this.t.waitFor("the village to be full", () -> this.folk(p).size() == 7);
        } catch (AssertionError e) {
            throw new AssertionError(e.getMessage() + ": " + this.t.fromServer(() -> this.missing(p)));
        }
    }

    /** Which of a village's people aren't there, and what's where they should be. */
    private String missing(Planet p) {
        ServerLevel level = this.g.level();
        StringBuilder out = new StringBuilder(p.name + " of the " + p.aliens.title + ", gone " + p.town.gone + ", dead " + p.town.dead + ", players " + this.g.players().stream().filter(q -> p.contains(q.position())).toList());
        for (Village.Spot spot : p.village().spots) {
            BlockPos at = new BlockPos(p.x() + spot.at().getX(), Planet.CENTER_Y + spot.at().getY(), p.z() + spot.at().getZ());
            out.append("; ").append(spot.role()).append(" at ").append(at.toShortString()).append(level.isPositionEntityTicking(at) ? "" : " not ticking")
                .append(" in ").append(level.getBlockState(at).getBlock().getName().getString()).append(" on ").append(level.getBlockState(at.below()).getBlock().getName().getString())
                .append(" there: ").append(level.getEntitiesOfClass(net.minecraft.world.entity.Mob.class, new AABB(at).inflate(3)).size());
        }
        return out.toString();
    }

    List<Aliens.Folk> folk(Planet p) {
        return this.t.fromServer(() -> this.g.level().getEntitiesOfClass(Villager.class, AABB.ofSize(p.center(), 200, 300, 200)).stream().map(Aliens::folk).filter(java.util.Objects::nonNull).toList());
    }

    Aliens.Folk one(Planet p, Village.Role role) {
        return this.folk(p).stream().filter(f -> f.role() == role).findFirst().orElseThrow();
    }

    List<Fighter> fighters(Planet p, Fighter.Kind kind) {
        return this.t.fromServer(() -> Fighter.on(p).stream().filter(f -> f.kind == kind && !f.mob.isRemoved()).toList());
    }

    int points(TestClient c, People people) {
        return this.t.fromServer(() -> this.g.aliens.standing(this.civ(c), people).points);
    }

    void think(TestClient c, People people, int points) {
        this.t.onServer(() -> {
            Standing s = this.g.aliens.standing(this.civ(c), people);
            s.points = points;
            s.until = 0;
            s.traded = 0;
            s.given = 0;
        });
    }

    void give(TestClient c, Item item, int count) {
        this.t.onServer(() -> this.p(c).getInventory().add(new ItemStack(item, count)));
    }

    /** Into the slot they hold. */
    void hold(TestClient c, ItemStack s) {
        this.t.onServer(() -> this.p(c).getInventory().setItem(c.slot(), s));
        sleep(200);
    }

    int count(TestClient c, Predicate<ItemStack> what) {
        return this.t.fromServer(() -> {
            int n = 0;
            for (int i = 0; i < 36; i++) {
                ItemStack s = this.p(c).getInventory().getItem(i);
                n += what.test(s) ? s.getCount() : 0;
            }
            return n;
        });
    }

    int count(TestClient c, Item what) {
        return this.count(c, s -> s.is(what) && Gear.of(s) == null);
    }

    Rig rig(RigType type) {
        return Rig.all().stream().filter(r -> r.type == type && r.root.level() == this.g.level()).findFirst().orElse(null);
    }

    int boxOf(Rig r) {
        return this.t.fromServer(() -> this.g.level().getEntitiesOfClass(net.minecraft.world.entity.Interaction.class, r.bounds(r.position()).inflate(1), e -> Rig.of(e) == r)
            .stream().findFirst().map(Entity::getId).orElse(-1));
    }

    /** A flat place around the player to put things on. */
    BlockPos floor(TestClient c) {
        BlockPos feet = this.t.fromServer(() -> {
            BlockPos at = this.p(c).blockPosition();
            for (BlockPos pos : BlockPos.betweenClosed(at.offset(-7, -1, -7), at.offset(7, 12, 7))) {
                this.g.level().setBlockAndUpdate(pos, pos.getY() == at.getY() - 1 ? Blocks.STONE.defaultBlockState() : Blocks.AIR.defaultBlockState());
            }
            return at.immutable();
        });
        sleep(400);
        return feet;
    }

    /** This player places an Invasion Beacon on that planet, some way from its middle. */
    Invasion invade(TestClient c, Planet p) {
        this.t.onServer(() -> this.civ(c).age = this.civ(c).age.ordinal() < Age.GALACTIC.ordinal() ? Age.GALACTIC : this.civ(c).age);
        this.visit(c, p, 26, 0);
        BlockPos at = this.floor(c);
        this.hold(c, Gear.INVASION.stack());
        c.useOn(at.offset(2, -1, 2), false);
        this.t.waitFor(c.name + "'s invasion of " + p.name, () -> this.g.invasionOf(p) != null && this.rig(RigType.BEACON) != null);
        check(this.count(c, s -> Gear.of(s) == Gear.INVASION) == 0, "the beacon isn't used up");
        return this.t.fromServer(() -> this.g.invasionOf(p));
    }

    /** This player hits it with this much, as with a weapon. */
    void hit(TestClient by, Entity e, float damage) {
        this.t.onServer(() -> {
            e.invulnerableTime = 0;
            ((net.minecraft.world.entity.LivingEntity) e).hurtServer(this.g.level(), this.g.level().damageSources().playerAttack(this.p(by)), damage);
        });
    }

    void open(TestClient c, String command, Class<?> menu) {
        c.command(command);
        for (long until = System.currentTimeMillis() + 20000; !this.t.fromServer(() -> menu.isInstance(this.p(c).containerMenu) && c.menu() == this.p(c).containerMenu.containerId); ) {
            check(System.currentTimeMillis() < until, "/" + command + " opened " + this.t.fromServer(() -> this.p(c).containerMenu.getClass().getSimpleName() + " " + this.p(c).containerMenu.containerId) + ", and " + c.name + " sees "
                + c.menu() + " and was told " + this.lately(c));
            sleep(50);
        }
        sleep(300);
    }

    void close(TestClient c) {
        this.t.onServer(() -> this.p(c).closeContainer());
        sleep(200);
    }

    private List<String> lately(TestClient c) {
        return c.chat().stream().map(net.minecraft.network.chat.Component::getString).skip(Math.max(0, c.chat().size() - 6)).toList();
    }

    void told(TestClient c, String what) {
        for (long until = System.currentTimeMillis() + 10000; !c.wasTold(what) && System.currentTimeMillis() < until; ) {
            sleep(50);
        }
        check(c.wasTold(what), c.name + " wasn't told \"" + what + "\", only " + this.lately(c));
    }
}
