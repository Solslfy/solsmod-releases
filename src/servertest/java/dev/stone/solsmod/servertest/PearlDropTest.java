package dev.stone.solsmod.servertest;

import static dev.stone.solsmod.servertest.ServerTests.check;
import static dev.stone.solsmod.servertest.ServerTests.sleep;

import dev.stone.solsmod.SolsMod;
import dev.stone.solsmod.pearl.PearlDrop;
import dev.stone.solsmod.pearl.PearlDropBlockEntity;
import dev.stone.solsmod.pearl.PortalDrop;
import dev.stone.solsmod.pearl.SpawnMap;
import dev.stone.solsmod.sub.SubServers;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.Mannequin;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownEnderpearl;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap.Types;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.phys.Vec3;

/**
 * A Pearl Drop's pearls come in from the thrower's side (z 60, the spots are around z 14), or from straight above when
 * something is in its way, and every NPC ends up on a picked spot either way.
 */
final class PearlDropTest {
    private static final String MAIN = "minecraft:overworld";
    private static final String SUB = "solsmod:sub_pearltest";

    static void register(Map<String, ServerTests.Test> tests) {
        tests.put("pearl drop in the open", t -> new Drop(t, MAIN).pull(true));
        tests.put("pearl drop in a sub server", t -> {
            if (!t.fromServer(() -> SubServers.names().contains("pearltest"))) {
                t.command("solsmod-sub create pearltest flat");
                t.waitFor("the sub server", () -> SubServers.names().contains("pearltest"));
            }
            new Drop(t, SUB).pull(true);
        });
        tests.put("pearl drop thrown from a cliff top", t -> {
            Drop d = new Drop(t, MAIN);
            // low enough for the pearls to start above it, but their way down to the spots goes through its edge
            d.throwerUp = 16;
            d.build(-15, 30, 0, 15, 20, 62, Blocks.STONE);
            d.pull(false);
        });
        tests.put("pearl drop with a wall before the spots", t -> {
            Drop d = new Drop(t, MAIN);
            d.build(-20, 35, 0, 100, 35, 35, Blocks.STONE);
            d.pull(false);
        });
        tests.put("pearl drop flies smoothly and lands as a wave", t -> {
            Drop d = new Drop(t, MAIN);
            // far enough apart that who's first is clear
            d.radius = 15;
            List<Double> order = java.util.Collections.synchronizedList(new ArrayList<>());
            ServerEntityEvents.ENTITY_LOAD.register((e, level) -> {
                if (e instanceof Mannequin && level == d.level) {
                    order.add(e.getZ());
                }
            });
            d.pull(true);
            // they used to fly in a line, then all turn off at once in mid-air
            check(d.watcher.pearlsSeen() > 0 && d.watcher.pearlTurn() < 0.05, "a pearl changed its speed by " + d.watcher.pearlTurn() + " blocks a tick in mid-air");
            // the thrower is at the high z: the nearest to them land first, the farthest last
            int half = order.size() / 2;
            double first = order.subList(0, half).stream().mapToDouble(z -> z).average().orElseThrow();
            double last = order.subList(half, order.size()).stream().mapToDouble(z -> z).average().orElseThrow();
            check(first > last + 8.0, "the first half landed around z " + first + " and the second around z " + last);
        });
        tests.put("pearl drop with a tower between the spots", t -> {
            Drop d = new Drop(t, MAIN);
            d.build(11, 13, 0, 60, 17, 19, Blocks.STONE);
            d.not = s -> SpawnMap.x(s) >= 11 && SpawnMap.z(s) >= 17;
            d.pull(true);
        });
        tests.put("pearl drop under trees", t -> {
            Drop d = new Drop(t, MAIN);
            // two canopies over the spots, so a pearl has to get through both
            d.build(-5, 25, 10, 10, 0, 30, Blocks.OAK_LEAVES);
            d.build(-5, 25, 30, 30, 0, 30, Blocks.OAK_LEAVES);
            d.pull(true);
        });
        tests.put("portal drop in a sub server", t -> {
            if (!t.fromServer(() -> SubServers.names().contains("pearltest"))) {
                t.command("solsmod-sub create pearltest flat");
                t.waitFor("the sub server", () -> SubServers.names().contains("pearltest"));
            }
            Drop d = new Drop(t, SUB);
            d.portal = true;
            d.pull(true);
        });
        tests.put("portal drop stopped by npc-kill and by a restart", t -> {
            Drop d = new Drop(t, MAIN);
            d.portal = true;
            d.interrupted();
        });
        tests.put("portal drop: its portals don't take anyone to the nether", t -> {
            Drop d = new Drop(t, MAIN);
            d.portal = true;
            d.noNether();
        });
        tests.put("portal drop: a crash leaves no portals behind", t -> {
            Drop d = new Drop(t, MAIN);
            d.portal = true;
            d.crash();
        });
        tests.put("pearl drop on a wide map", t -> {
            Drop d = new Drop(t, MAIN);
            d.radius = 15;
            d.pull(true);
        });
    }

    private static final class Drop {
        final ServerTests t;
        final String dim;
        final TestClient thrower;
        final TestClient watcher;
        final ServerLevel level;
        final int ground;
        final List<BlockPos> built = new ArrayList<>();
        int throwerUp = 0;
        int radius = 5;
        boolean portal = false;
        /** Linked players who get dropped too. */
        final List<TestClient> linked = new ArrayList<>();
        Predicate<Long> not = s -> false;

        Drop(ServerTests t, String dim) {
            this.t = t;
            this.dim = dim;
            this.thrower = t.join("PearlA");
            this.watcher = t.join("PearlB");
            if (dim.equals(SUB)) {
                for (TestClient c : new TestClient[]{this.thrower, this.watcher}) {
                    sleep(300);
                    t.onServer(() -> SubServers.join(t.player(c), "pearltest"));
                }
                sleep(1000);
            }
            t.safe(this.thrower);
            t.safe(this.watcher);
            t.command("execute in " + dim + " run forceload add -80 -80 80 128");
            this.level = t.fromServer(() -> {
                for (ServerLevel l : t.server.getAllLevels()) {
                    if (l.dimension().identifier().toString().equals(dim)) {
                        return l;
                    }
                }
                throw new AssertionError("no " + dim);
            });
            t.waitFor("the chunks of " + dim, () -> this.level.isPositionEntityTicking(new BlockPos(8, 0, 14))
                && this.level.isPositionEntityTicking(new BlockPos(8, 0, 80)));
            this.ground = t.fromServer(() -> this.level.getHeight(Types.MOTION_BLOCKING_NO_LEAVES, 8, 14));
            // the drop tests leave a stone platform at y 99 over the spots: it would catch the pearls
            t.command(in(dim) + "fill -30 99 -30 40 104 40 minecraft:air");
            sleep(500);
        }

        private static String in(String dim) {
            return "execute in " + dim + " run ";
        }

        void build(int x0, int x1, int up0, int up1, int z0, int z1, Block block) {
            this.t.onServer(() -> {
                for (BlockPos at : BlockPos.betweenClosed(x0, this.ground + up0, z0, x1, this.ground + up1, z1)) {
                    this.level.setBlock(at, block.defaultBlockState(), 2);
                    this.built.add(at.immutable());
                }
            });
        }

        void pull(boolean fromTheSide) {
            List<Long> spots = new ArrayList<>();
            for (int x = 8 - this.radius; x < 8 + this.radius; x++) {
                for (int z = 14 - this.radius; z < 14 + this.radius; z++) {
                    long s = SpawnMap.pack(x, z);
                    if (!this.not.test(s)) {
                        spots.add(s);
                    }
                }
            }
            try {
                String in = "execute in " + this.dim + " run ";
                this.t.command(in + "tp PearlA 8.5 " + (this.ground + this.throwerUp) + " 60.5 180 0");
                // right in the middle: NPCs further than 32 blocks away aren't sent to a player
                this.t.command(in + "tp PearlB 8.5 " + this.ground + " 14.5");
                sleep(1000);
                this.t.onServer(() -> throwRod(spots));
                double[] side = {Double.NEGATIVE_INFINITY}; // how far to the thrower's side the pearls have been
                this.t.waitFor("all " + spots.size() + " NPCs to land", () -> {
                    all(ThrownEnderpearl.class).forEach(e -> side[0] = Math.max(side[0], e.getZ()));
                    return all(Mannequin.class).size() == spots.size();
                });
                if (this.portal) {
                    check(side[0] == Double.NEGATIVE_INFINITY, "a portal drop throws no pearls");
                    this.t.waitFor("the portals to vanish", () -> portalBlocks() == 0);
                    // they're settled on their spot once they've landed
                    sleep(4000);
                } else {
                    check(fromTheSide ? side[0] > 40.0 : side[0] < 20.0, "the pearls should come from " + (fromTheSide ? "the thrower's side" : "straight above")
                        + " but were seen up to z " + side[0]);
                }
                // every NPC lands on the ground of a picked spot (not on a canopy), and the spots each get one
                List<String> off = this.t.fromServer(() -> all(Mannequin.class).stream()
                    .filter(e -> spots.stream().noneMatch(s -> Math.hypot(SpawnMap.x(s) + 0.5 - e.getX(), SpawnMap.z(s) + 0.5 - e.getZ()) <= 3.0 && e.getY() < this.ground + 1.5))
                    .map(e -> e.position().toString()).toList());
                check(off.isEmpty(), "NPCs landed off the picked spots or above the ground, at " + off);
                int covered = this.t.fromServer(() -> (int)spots.stream().filter(s -> all(Mannequin.class).stream()
                    .anyMatch(e -> Math.hypot(SpawnMap.x(s) + 0.5 - e.getX(), SpawnMap.z(s) + 0.5 - e.getZ()) <= 2.0)).count());
                check(covered >= spots.size() * 0.9, "only " + covered + " of " + spots.size() + " spots got an NPC");
                for (int i = 0; i < 100 && (this.watcher.sees("mannequin") != spots.size() || this.watcher.sees("ender_pearl") > 0); i++) {
                    sleep(100);
                }
                check(this.watcher.sees("mannequin") == spots.size() && this.watcher.sees("ender_pearl") == 0, "PearlB sees " + this.watcher.sees("mannequin")
                    + " of " + spots.size() + " NPCs and " + this.watcher.sees("ender_pearl") + " pearls (" + this.t.fromServer(() -> "on the server: "
                    + all(Mannequin.class).size() + " NPCs, " + all(ThrownEnderpearl.class).size() + " pearls, PearlB at " + this.t.player(this.watcher).position()) + ")");
            } finally {
                this.t.onServer(() -> {
                    all(Mannequin.class).forEach(Entity::discard);
                    all(ThrownEnderpearl.class).forEach(Entity::discard);
                    this.built.forEach(at -> this.level.setBlock(at, Blocks.AIR.defaultBlockState(), 2));
                });
            }
        }

        private void throwRod(List<Long> spots) {
            BlockPos block = new BlockPos(-40, this.ground, 8);
            this.level.setBlockAndUpdate(block, SolsMod.PEARL_DROP.defaultBlockState());
            PearlDropBlockEntity be = (PearlDropBlockEntity)this.level.getBlockEntity(block);
            be.setNpcCount(spots.size(), "Zed");
            be.setSpots(new ArrayList<>(spots));
            be.setPortalDrop(this.portal);
            be.getMembers().clear();
            this.linked.forEach(c -> be.getMembers().add(c.uuid()));
            CompoundTag tag = new CompoundTag();
            tag.putString("pearl_drop_dim", this.dim);
            tag.putInt("pearl_drop_x", block.getX());
            tag.putInt("pearl_drop_y", block.getY());
            tag.putInt("pearl_drop_z", block.getZ());
            ItemStack rod = new ItemStack(Items.FISHING_ROD);
            rod.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
            PearlDrop.pull(this.t.player(this.thrower), rod);
        }

        private int portalBlocks() {
            int n = 0;
            for (BlockPos at : BlockPos.betweenClosed(-40, this.ground, -40, 60, this.ground + 30, 70)) {
                BlockState state = this.level.getBlockState(at);
                if (state.is(Blocks.OBSIDIAN) || state.is(Blocks.NETHER_PORTAL)) {
                    n++;
                }
            }
            return n;
        }

        void interrupted() {
            List<Long> spots = new ArrayList<>();
            for (int x = 3; x < 13; x++) {
                spots.add(SpawnMap.pack(x, 14));
            }
            try {
                this.t.command("tp PearlA 8.5 " + this.ground + " 60.5 180 0");
                this.linked.add(this.watcher);
                sleep(1000);
                this.t.onServer(() -> throwRod(spots));
                this.t.waitFor("the portals to open", () -> portalBlocks() > 0);
                this.t.command("npc-kill");
                this.t.waitFor("the portals to vanish", () -> portalBlocks() == 0);
                check(this.t.fromServer(() -> all(Mannequin.class).isEmpty()), "npc-kill should stop the ones still in the portals");
                this.t.onServer(() -> throwRod(spots));
                this.t.waitFor("the portals to open", () -> portalBlocks() > 0);
                // what the server does when it stops
                this.t.onServer(() -> PortalDrop.finishNow(this.t.server));
                int[] left = this.t.fromServer(() -> new int[]{portalBlocks(), all(Mannequin.class).size()});
                check(left[0] == 0 && left[1] == spots.size(), "a stop should bring everyone out and take the portals away, not "
                    + left[1] + " NPCs and " + left[0] + " portal blocks");
                // the player isn't saved in mid-air: they'd fall when the server is back
                Vec3 at = this.t.fromServer(() -> this.t.player(this.watcher).position());
                check(at.y < this.ground + 1.5 && Math.abs(at.z - 14.5) < 2.0, "a stop should put the player down on their spot, not at " + at);
            } finally {
                this.t.onServer(() -> all(Mannequin.class).forEach(Entity::discard));
            }
        }

        /** Someone in creative goes through a portal at once, and a dropped item too. */
        void noNether() {
            List<Long> spots = new ArrayList<>();
            for (int x = 3; x < 13; x++) {
                spots.add(SpawnMap.pack(x, 14));
            }
            Entity[] item = new Entity[1];
            try {
                this.t.command("tp PearlA 8.5 " + this.ground + " 60.5 180 0");
                sleep(1000);
                this.t.onServer(() -> throwRod(spots));
                this.t.waitFor("someone to stand in a portal", () -> {
                    for (BlockPos at : BlockPos.betweenClosed(-39, this.ground, -40, 60, this.ground + 30, 70)) {
                        if (this.level.getBlockState(at).is(Blocks.NETHER_PORTAL)) {
                            Vec3 mid = Vec3.atBottomCenterOf(at);
                            this.t.player(this.watcher).teleportTo(mid.x, mid.y, mid.z);
                            item[0] = new net.minecraft.world.entity.item.ItemEntity(this.level, mid.x, mid.y, mid.z, new ItemStack(Items.STICK), 0, 0, 0);
                            ((net.minecraft.world.entity.item.ItemEntity)item[0]).setNeverPickUp();
                            this.level.addFreshEntity(item[0]);
                            return true;
                        }
                    }
                    return false;
                });
                this.t.waitFor("the portals to vanish", () -> portalBlocks() == 0);
                String where = this.t.fromServer(() -> this.t.player(this.watcher).level().dimension().identifier().toString());
                check(where.equals(this.dim), "a drop's portal took a player to " + where);
                check(this.t.fromServer(() -> !item[0].isRemoved()), "a drop's portal took an item away");
            } finally {
                this.t.onServer(() -> {
                    all(Mannequin.class).forEach(Entity::discard);
                    if (item[0] != null) {
                        item[0].discard();
                    }
                });
                this.t.command("execute in " + this.dim + " run tp PearlB 8.5 " + this.ground + " 14.5");
            }
        }

        void crash() {
            List<Long> spots = new ArrayList<>();
            for (int x = 3; x < 13; x++) {
                spots.add(SpawnMap.pack(x, 14));
            }
            // grass that other tests' stone killed grows back at random, which would look like a block that wasn't put back
            this.t.command("gamerule random_tick_speed 0");
            try {
                this.t.command("tp PearlA 8.5 " + this.ground + " 60.5 180 0");
                sleep(1000);
                Map<BlockPos, BlockState> was = this.t.fromServer(this::area);
                this.t.onServer(() -> throwRod(spots));
                this.t.waitFor("the portals to open", () -> portalBlocks() > 0);
                check(savedPortals() > 0, "what the portals replace should be on disk");
                // the grass under the frames dies, as it does after a while
                this.t.onServer(() -> {
                    for (BlockPos at : BlockPos.betweenClosed(-39, this.ground, -40, 60, this.ground, 70)) {
                        if (this.level.getBlockState(at).is(Blocks.OBSIDIAN) && this.level.getBlockState(at.below()).is(Blocks.GRASS_BLOCK)) {
                            this.level.setBlock(at.below(), Blocks.DIRT.defaultBlockState(), 2);
                        }
                    }
                });
                // the server crashes and starts again: the portals are in the world, everything in memory is gone
                this.t.onServer(() -> {
                    call("forgetRuns", null);
                    call("load", this.t.server);
                });
                this.t.waitFor("the leftover portals to be taken away", () -> portalBlocks() == 0);
                List<BlockPos> changed = this.t.fromServer(() -> area().entrySet().stream()
                    .filter(e -> was.get(e.getKey()) != e.getValue()).map(Map.Entry::getKey).toList());
                check(changed.isEmpty(), "blocks weren't put back at " + changed);
                this.t.waitFor("the file to go", () -> savedPortals() == 0);
            } finally {
                this.t.command("gamerule random_tick_speed 3");
                this.t.onServer(() -> all(Mannequin.class).forEach(Entity::discard));
            }
        }

        private Map<BlockPos, BlockState> area() {
            Map<BlockPos, BlockState> blocks = new HashMap<>();
            for (BlockPos at : BlockPos.betweenClosed(-40, this.ground - 1, -40, 60, this.ground + 30, 70)) {
                // the Pearl Drop block itself is placed by the test
                if (at.getX() != -40) {
                    blocks.put(at.immutable(), this.level.getBlockState(at));
                }
            }
            return blocks;
        }

        private int savedPortals() {
            String[] files = this.t.server.getWorldPath(LevelResource.ROOT).resolve("solsmod/portal_drops").toFile().list((dir, name) -> name.endsWith(".dat"));
            return files == null ? 0 : files.length;
        }

        /** forgetRuns: what a crash does to the drop in memory. load: what the server does when it starts. */
        private static void call(String what, MinecraftServer server) {
            try {
                if (server == null) {
                    var runs = PortalDrop.class.getDeclaredField("RUNS");
                    runs.setAccessible(true);
                    ((List<?>) runs.get(null)).clear();
                } else {
                    var load = Class.forName("dev.stone.solsmod.pearl.PortalBlocks").getDeclaredMethod(what, MinecraftServer.class);
                    load.setAccessible(true);
                    load.invoke(null, server);
                }
            } catch (ReflectiveOperationException e) {
                throw new AssertionError(e);
            }
        }

        private List<Entity> all(Class<? extends Entity> type) {
            List<Entity> found = new ArrayList<>();
            for (Entity e : this.level.getAllEntities()) {
                if (type.isInstance(e)) {
                    found.add(e);
                }
            }
            return found;
        }
    }

    private PearlDropTest() {
    }
}
