package dev.stone.solsmod.galaxy;

import static dev.stone.solsmod.servertest.ServerTests.check;
import static dev.stone.solsmod.servertest.ServerTests.sleep;

import dev.stone.solsmod.servertest.ServerTests;
import dev.stone.solsmod.servertest.TestClient;
import dev.stone.solsmod.sub.SubServers;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/** What the tests of the Planet Cracker and its salvage share: a galaxy of their own, and players in it. */
abstract class GalaxyPlay {
    static final String NAME = "cracktest";
    final ServerTests t;
    Galaxy g;

    GalaxyPlay(ServerTests t) {
        this.t = t;
        if (!t.fromServer(() -> SubServers.names().contains(NAME))) {
            t.command("solsmod-sub create " + NAME + " galaxy 4711");
        }
        this.g = t.fromServer(() -> Galaxy.named(NAME));
        check(this.g != null, "no galaxy was made");
    }

    ServerPlayer p(TestClient c) {
        return this.t.player(c);
    }

    Civ civ(TestClient c) {
        return this.g.civ(c.uuid());
    }

    Planet home(TestClient c) {
        return this.t.fromServer(() -> this.g.home(this.civ(c)));
    }

    TestClient join(String name) {
        return this.in(this.t.join(name));
    }

    /** Onto their planet, alive, in survival, with nothing on them and without a shield. */
    TestClient in(TestClient c) {
        this.t.onServer(() -> SubServers.join(this.p(c), NAME));
        if (this.t.fromServer(() -> this.p(c).isDeadOrDying())) {
            c.respawn();
            this.t.waitFor(c.name + " to be alive", () -> this.p(c).isAlive());
        }
        this.t.waitFor(c.name + " to have a planet", () -> this.civ(c) != null && this.g.home(this.civ(c)) != null && SubServers.groupOf(this.p(c).level()).equals(NAME));
        this.t.onServer(() -> {
            this.p(c).setGameMode(GameType.SURVIVAL);
            this.p(c).stopRiding();
            this.p(c).getInventory().clearContent();
            this.g.toHome(this.p(c), this.civ(c));
            this.civ(c).shield = 0;
            this.p(c).setHealth(20);
        });
        this.ready(c);
        return c;
    }

    void ready(TestClient c) {
        this.t.waitFor("the chunks around " + c.name, () -> this.p(c).level().isPositionEntityTicking(this.p(c).blockPosition()));
        sleep(600);
    }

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

    /** A flat place around the player to put things on. Gives the spot of their feet. */
    BlockPos floor(TestClient c) {
        BlockPos feet = this.t.fromServer(() -> {
            BlockPos at = this.p(c).blockPosition();
            ServerLevel level = this.p(c).level();
            for (BlockPos pos : BlockPos.betweenClosed(at.offset(-7, -1, -7), at.offset(7, 9, 7))) {
                level.setBlockAndUpdate(pos, pos.getY() == at.getY() - 1 ? Blocks.STONE.defaultBlockState() : Blocks.AIR.defaultBlockState());
            }
            return at.immutable();
        });
        sleep(400);
        return feet;
    }

    int boxOf(Rig r) {
        return this.t.fromServer(() -> r.level().getEntitiesOfClass(net.minecraft.world.entity.Interaction.class, r.bounds(r.position()).inflate(1), e -> Rig.of(e) == r)
            .stream().findFirst().map(Entity::getId).orElse(-1));
    }

    void moveTo(TestClient c, ServerLevel level, Vec3 at) {
        this.t.onServer(() -> SubServers.teleportTo(this.p(c), level, at, 0, 0));
        this.ready(c);
    }

    /** The galaxy's file as it's on the disk right now: what there would be after a crash. */
    CompoundTag file() {
        return this.t.fromServer(() -> {
            try {
                return NbtIo.readCompressed(SubServers.dimensionDir(this.t.server, NAME, "").resolve("solsmod_galaxy.dat"), NbtAccounter.unlimitedHeap());
            } catch (java.io.IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
        });
    }

    /** This player's own file as it's on the disk right now. */
    String file(TestClient c) throws java.io.IOException {
        Path world = this.t.server.getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT);
        Path own;
        try (var files = Files.walk(world)) {
            own = files.filter(f -> f.getFileName().toString().equals(c.uuid() + ".dat")).findFirst().orElseThrow();
        }
        return this.t.fromServer(() -> {
            try {
                return NbtIo.readCompressed(own, NbtAccounter.unlimitedHeap()).toString();
            } catch (java.io.IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
        });
    }

    /** How many of an item are in these shulker boxes. */
    static int inBoxes(List<ItemStack> boxes, Item item) {
        return boxes.stream().mapToInt(b -> {
            var in = b.get(net.minecraft.core.component.DataComponents.CONTAINER);
            return b.is(item) ? b.getCount() : in == null ? 0 : in.nonEmptyItemCopyStream().filter(s -> s.is(item)).mapToInt(ItemStack::getCount).sum();
        }).sum();
    }
}
