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
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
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
 * A Pearl Drop's pearls come down like the wither cannon's shot (all at once, in a ball that opens up from the middle), or
 * straight down when something is in their way, and every NPC ends up on a picked spot either way.
 */
final class PearlDropTest {
    private static final String MAIN = "minecraft:overworld";
    private static final String SUB = "solsmod:sub_pearltest";

    static void register(Map<String, ServerTests.Test> tests) {
        tests.put("pearl drop in the open", t -> new Drop(t, MAIN).pull());
        tests.put("pearl drop in a sub server", t -> {
            if (!t.fromServer(() -> SubServers.names().contains("pearltest"))) {
                t.command("solsmod-sub create pearltest flat");
                t.waitFor("the sub server", () -> SubServers.names().contains("pearltest"));
            }
            new Drop(t, SUB).pull();
        });
        tests.put("pearl drop thrown from a cliff top", t -> {
            Drop d = new Drop(t, MAIN);
            // low enough for the pearls to start above it, but their way down to the spots goes through its edge
            d.throwerUp = 16;
            d.build(-15, 30, 0, 15, 20, 62, Blocks.STONE);
            d.pull();
        });
        tests.put("pearl drop with a wall before the spots", t -> {
            Drop d = new Drop(t, MAIN);
            d.build(-20, 35, 0, 100, 35, 35, Blocks.STONE);
            d.pull();
        });
        tests.put("pearl drop comes down like the wither cannon's shot", t -> {
            Drop d = new Drop(t, MAIN);
            // far enough apart that who's first is clear
            d.radius = 15;
            List<Double> order = java.util.Collections.synchronizedList(new ArrayList<>());
            ServerEntityEvents.ENTITY_LOAD.register((e, level) -> {
                if (e instanceof Mannequin && level == d.level) {
                    order.add(Math.hypot(e.getX() - 8.0, e.getZ() - 14.0));
                }
            });
            Map<Integer, List<Vec3>> ways = new HashMap<>();
            List<Integer> thrown = new ArrayList<>();
            boolean[] watch = {true};
            ServerTickEvents.END_SERVER_TICK.register(server -> {
                if (watch[0]) {
                    int before = ways.size();
                    d.all(ThrownEnderpearl.class).forEach(e -> ways.computeIfAbsent(e.getId(), id -> new ArrayList<>()).add(e.position()));
                    if (ways.size() > before) {
                        thrown.add(ways.size() - before);
                    }
                }
            });
            d.pull();
            watch[0] = false;
            check(d.watcher.pearlsSeen() > 0 && d.watcher.pearlTurn() < 0.05, "a pearl changed its speed by " + d.watcher.pearlTurn() + " blocks a tick in mid-air");
            check(thrown.equals(List.of(30 * 30)), "the pearls should all leave in the same tick, not " + thrown);
            // seen from above it's one small round shape that only gets bigger: everyone goes straight out from the middle
            Vec3 middle = new Vec3(8.0, 0.0, 14.0);
            for (List<Vec3> way : ways.values()) {
                Vec3 first = way.getFirst().subtract(middle).multiply(1.0, 0.0, 1.0);
                Vec3 last = way.getLast().subtract(middle).multiply(1.0, 0.0, 1.0);
                check(first.length() < 7.0, "a pearl started " + first.length() + " blocks from the middle");
                check(last.length() > first.length() * 2.5, "a pearl only went from " + first.length() + " to " + last.length() + " blocks from the middle");
                double off = Math.abs(first.x * last.z - first.z * last.x) / Math.max(1.0E-6, first.length());
                check(off < 0.05, "a pearl went " + off + " blocks sideways instead of straight out from the middle");
            }
            int shortest = ways.values().stream().mapToInt(List::size).min().orElseThrow();
            int longest = ways.values().stream().mapToInt(List::size).max().orElseThrow();
            check(longest - shortest <= 10, "the outside pearls trailed the middle by " + (longest - shortest) + " ticks");
            // the ball's middle is its lowest: it lands from the middle out
            int half = order.size() / 2;
            double first = order.subList(0, half).stream().mapToDouble(z -> z).average().orElseThrow();
            double last = order.subList(half, order.size()).stream().mapToDouble(z -> z).average().orElseThrow();
            check(first < last - 5.0, "the first half landed " + first + " blocks from the middle and the second " + last);
        });
        tests.put("pearl drop with redstone lands around its block", t -> {
            Drop d = new Drop(t, MAIN);
            d.redstone();
        });
        tests.put("pearl drop with redstone lands on its spawn map and only takes players of the same world", t -> {
            if (!t.fromServer(() -> SubServers.names().contains("pearltest"))) {
                t.command("solsmod-sub create pearltest flat");
                t.waitFor("the sub server", () -> SubServers.names().contains("pearltest"));
            }
            Drop d = new Drop(t, SUB);
            d.redstoneOnSpots();
        });
        tests.put("portal drop with redstone: a clock with replace on lets everyone land", t -> {
            Drop d = new Drop(t, MAIN);
            d.portal = true;
            d.portalsOnClock();
        });
        tests.put("portal drop: NPCs that fly out together don't push each other off their way", t -> {
            Drop d = new Drop(t, MAIN); // (loads the place)
            List<Mannequin> npcs = new ArrayList<>();
            t.command("solsmod-setting npc-behavior walk");
            t.onServer(() -> {
                for (int i = 0; i < 6; i++) {
                    Mannequin m = new Mannequin(net.minecraft.world.entity.EntityTypes.MANNEQUIN, d.level);
                    m.snapTo(0.5, d.ground + 3, 0.5 + i / 2 * 0.1, 0.0F, 0.0F); // (two on each spot)
                    m.addTag(PearlDrop.NPC_TAG);
                    m.addTag(PortalDrop.FLYING);
                    m.setDeltaMovement(0.4, 0.7, 0.0);
                    d.level.addFreshEntity(m);
                    npcs.add(m);
                }
            });
            try {
                t.waitFor("the NPCs to fly", () -> npcs.getFirst().tickCount >= 12);
                List<Vec3> at = t.fromServer(() -> npcs.stream().map(Entity::position).toList());
                check(at.getFirst().x > 2 && at.getFirst().y > d.ground + 1, "they should still be flying, not at " + at);
                check(java.util.stream.IntStream.range(0, 6).allMatch(i -> at.get(i).distanceTo(at.getFirst().add(0, 0, i / 2 * 0.1)) < 0.01), "they should all fly the same way, not to " + at);
                t.waitFor("the NPCs to make room for each other once they've landed", () -> npcs.stream().allMatch(m -> npcs.stream().allMatch(o -> o == m || o.distanceTo(m) > 0.4)));
            } finally {
                t.command("solsmod-setting npc-behavior idle");
                t.onServer(() -> npcs.forEach(Entity::discard));
            }
        });
        tests.put("portal drop: nobody counts on a portal that's gone when they get there", PearlDropTest::pastPortal);
        tests.put("pearl drop with redstone in the nether lands under the roof", t -> {
            Drop d = new Drop(t, MAIN);
            d.redstoneInNether();
        });
        tests.put("pearl drop with redstone: old blocks on both sides of a chunk's edge look for a signal without the chunk beside it", t -> {
            ServerLevel level = t.server.overworld();
            List<BlockPos> blocks = new ArrayList<>();
            for (int i = 0; i < 12; i++) {
                blocks.add(new BlockPos(4000 + 15, 0, 4000 + 8 + i * 160)); // the next one east is in the next chunk
            }
            java.util.function.Predicate<BlockPos> loaded = at -> level.getChunkSource().getChunkNow(at.getX() >> 4, at.getZ() >> 4) != null;
            // in chunks that don't tick, without telling the blocks beside them: they're saved without having looked, like before redstone
            t.onServer(() -> blocks.forEach(at -> {
                level.getChunk(at);
                level.getChunk(at.east());
                level.setBlock(at, SolsMod.PEARL_DROP.defaultBlockState(), 18);
                level.setBlock(at.east(), SolsMod.PEARL_DROP.defaultBlockState(), 18);
                level.setBlock(at.east().above(), Blocks.REDSTONE_BLOCK.defaultBlockState(), 18);
            }));
            t.waitFor("their chunks to unload", () -> blocks.stream().noneMatch(at -> loaded.test(at) || loaded.test(at.east())));
            try {
                t.onServer(() -> {
                    blocks.forEach(level::getChunk);
                    check(blocks.stream().noneMatch(at -> loaded.test(at.east())), "the chunks beside them shouldn't be loaded yet");
                    check(blocks.stream().noneMatch(at -> powered(level, at).isPresent()), "they shouldn't know yet whether they have a signal");
                    blocks.forEach(at -> level.setChunkForced(at.getX() >> 4, at.getZ() >> 4, true));
                });
                t.waitFor("all of them to look for a signal", () -> blocks.stream().allMatch(at -> loaded.test(at) && loaded.test(at.east())
                    && powered(level, at).equals(java.util.Optional.of(false)) && powered(level, at.east()).equals(java.util.Optional.of(true))));
            } finally {
                t.onServer(() -> blocks.forEach(at -> level.setChunkForced(at.getX() >> 4, at.getZ() >> 4, false)));
            }
        });
        tests.put("pearl drop with a tower between the spots", t -> {
            Drop d = new Drop(t, MAIN);
            d.build(11, 13, 0, 60, 17, 19, Blocks.STONE);
            d.not = s -> SpawnMap.x(s) >= 11 && SpawnMap.z(s) >= 17;
            d.pull();
        });
        tests.put("pearl drop under trees", t -> {
            Drop d = new Drop(t, MAIN);
            // two canopies over the spots, so a pearl has to get through both
            d.build(-5, 25, 10, 10, 0, 30, Blocks.OAK_LEAVES);
            d.build(-5, 25, 30, 30, 0, 30, Blocks.OAK_LEAVES);
            d.pull();
        });
        tests.put("portal drop in a sub server", t -> {
            if (!t.fromServer(() -> SubServers.names().contains("pearltest"))) {
                t.command("solsmod-sub create pearltest flat");
                t.waitFor("the sub server", () -> SubServers.names().contains("pearltest"));
            }
            Drop d = new Drop(t, SUB);
            d.portal = true;
            d.pull();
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
        tests.put("portal drop: a swarm of portals hovering over the area, all facing one way", t -> {
            Drop d = new Drop(t, MAIN);
            d.portal = true;
            d.swarm();
        });
        tests.put("portal drop on a spawn map: nobody flies back through the portal they came out of", t -> {
            Drop d = new Drop(t, MAIN);
            d.portal = true;
            d.cleanFlight();
        });
        tests.put("portal drop: a crash leaves no portals behind", t -> {
            Drop d = new Drop(t, MAIN);
            d.portal = true;
            d.crash();
        });
        tests.put("pearl drop on a wide map", t -> {
            Drop d = new Drop(t, MAIN);
            d.radius = 15;
            d.pull();
        });
    }

    /** The signal this Pearl Drop would save, or nothing when it hasn't looked for one yet. */
    private static java.util.Optional<Boolean> powered(ServerLevel level, BlockPos at) {
        return level.getBlockEntity(at).saveWithoutMetadata(level.registryAccess()).getBoolean("powered");
    }

    /**
     * Under a roof, whoever comes out of a portal only gets thrown to where there's a floor. Here another portal stands behind
     * lava: it's gone before they'd bump into it. Every throw that counts as safe is flown for real.
     */
    private static void pastPortal(ServerTests t) {
        ServerLevel nether = t.server.getLevel(net.minecraft.world.level.Level.NETHER);
        String in = "execute in minecraft:the_nether run ";
        t.command(in + "forceload add 100 100 140 140");
        t.waitFor("the nether's chunks", () -> BlockPos.betweenClosedStream(7, 60, 7, 8, 60, 8).allMatch(c -> nether.isPositionEntityTicking(c.multiply(16).atY(60))));
        t.command(in + "fill 100 58 100 140 58 140 minecraft:stone");
        t.command(in + "fill 100 59 100 140 59 140 minecraft:stone");
        t.command(in + "fill 100 65 100 140 65 140 minecraft:stone");
        t.command(in + "fill 100 60 100 140 64 140 minecraft:air");
        t.command(in + "fill 111 59 104 112 59 112 minecraft:lava");
        List<Mannequin> npcs = new ArrayList<>();
        try {
            t.onServer(() -> {
                try {
                    Class<?> runs = Class.forName(PortalDrop.class.getName() + "$Run");
                    Class<?> launches = Class.forName(PortalDrop.class.getName() + "$Launch");
                    var make = runs.getDeclaredConstructors()[0];
                    make.setAccessible(true);
                    Object run = make.newInstance(nether, "none", "none", false, 0L, List.of(), null);
                    var field = PortalDrop.class.getDeclaredField("RUNS");
                    field.setAccessible(true);
                    @SuppressWarnings("unchecked") List<Object> all = (List<Object>)field.get(null);
                    all.add(run); // (without anyone in it, it closes its portals by itself, as soon as after the last one came out)
                    var build = runs.getDeclaredMethod("build", BlockPos.class, net.minecraft.core.Direction.Axis.class);
                    build.setAccessible(true);
                    Object from = build.invoke(run, new BlockPos(104, 60, 110), net.minecraft.core.Direction.Axis.Z);
                    check(from != null && build.invoke(run, new BlockPos(110, 60, 113), net.minecraft.core.Direction.Axis.X) != null, "both portals should fit");
                    // ledges at both portals' feet that are part of them (they vanish with them): one of them over the lava
                    var made = runs.getDeclaredField("before");
                    made.setAccessible(true);
                    @SuppressWarnings("unchecked") java.util.Map<BlockPos, BlockState> before = (java.util.Map<BlockPos, BlockState>)made.get(run);
                    for (int[] ledge : new int[][]{{103, 111}, {103, 112}, {105, 111}, {105, 112}, {111, 112}, {112, 112}, {111, 114}, {112, 114}}) {
                        BlockPos at = new BlockPos(ledge[0], 60, ledge[1]);
                        before.put(at, nether.getBlockState(at));
                        nether.setBlockAndUpdate(at, Blocks.OBSIDIAN.defaultBlockState());
                    }
                    var comesDown = java.util.Arrays.stream(runs.getDeclaredMethods()).filter(m -> m.getName().equals("comesDown")).findFirst().orElseThrow();
                    comesDown.setAccessible(true);
                    var launch = launches.getDeclaredConstructors()[0];
                    launch.setAccessible(true);
                    for (int i = 0; i < 400; i++) {
                        Vec3 pos = new Vec3(105.8, 62.5, 111.4 + i % 5 * 0.3);
                        Vec3 speed = new Vec3(0.55 + i / 5 % 16 * 0.025, 0.7, -0.2 + i / 80 * 0.1);
                        if (comesDown.invoke(run, from, launch.newInstance(pos, speed), true) != null) {
                            Mannequin m = new Mannequin(net.minecraft.world.entity.EntityTypes.MANNEQUIN, nether);
                            m.snapTo(pos.x, pos.y, pos.z, 0.0F, 0.0F);
                            m.addTag(PearlDrop.NPC_TAG);
                            m.addTag(PortalDrop.FLYING);
                            m.setDeltaMovement(speed);
                            nether.addFreshEntity(m);
                            npcs.add(m);
                        }
                    }
                } catch (ReflectiveOperationException e) {
                    throw new IllegalStateException(e);
                }
            });
            check(npcs.size() > 9, "only " + npcs.size() + " of 400 throws are safe");
            t.waitFor("the NPCs to land", () -> npcs.stream().allMatch(m -> m.isRemoved() || m.tickCount > 40));
            List<Vec3> burned = t.fromServer(() -> npcs.stream().filter(m -> !m.isAlive() || m.isInLava()).map(Entity::position).toList());
            check(burned.isEmpty(), burned.size() + " of " + npcs.size() + " came down in lava, at " + burned);
        } finally {
            t.onServer(() -> npcs.forEach(Entity::discard));
            t.command(in + "forceload remove all");
        }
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

        void pull() {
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
                double[] side = {Double.NEGATIVE_INFINITY}; // how far from the middle the pearls have been
                this.t.waitFor("all " + spots.size() + " NPCs to land", () -> {
                    all(ThrownEnderpearl.class).forEach(e -> side[0] = Math.max(side[0], Math.max(Math.abs(e.getX() - 8.0), Math.abs(e.getZ() - 14.0))));
                    return all(Mannequin.class).size() == spots.size();
                });
                if (this.portal) {
                    check(side[0] == Double.NEGATIVE_INFINITY, "a portal drop throws no pearls");
                    this.t.waitFor("the portals to vanish", () -> portalBlocks() == 0);
                    // they're settled on their spot once they've landed
                    sleep(4000);
                } else {
                    check(side[0] <= this.radius + 1.0, "the pearls should come from above the spots, but were seen " + side[0] + " blocks from their middle");
                }
                // every NPC lands on the ground of a picked spot (not on a canopy), and the spots each get one
                List<String> off = this.t.fromServer(() -> all(Mannequin.class).stream()
                    .filter(e -> spots.stream().noneMatch(s -> Math.hypot(SpawnMap.x(s) + 0.5 - e.getX(), SpawnMap.z(s) + 0.5 - e.getZ()) <= 3.0
                        && e.getY() < this.ground + 1.5 && e.getY() > this.ground - 0.01))
                    .map(e -> e.position().toString()).toList());
                check(off.isEmpty(), "NPCs landed off the picked spots, or not on the ground (y " + this.ground + "), at " + off);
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

        /** A Pearl Drop with this many NPCs and spots at a place, set down by PearlA. */
        private PearlDropBlockEntity place(ServerLevel in, BlockPos at, int npcs, List<Long> spots) {
            in.setBlockAndUpdate(at, SolsMod.PEARL_DROP.defaultBlockState());
            SolsMod.PEARL_DROP.setPlacedBy(in, at, in.getBlockState(at), this.t.player(this.thrower), ItemStack.EMPTY);
            PearlDropBlockEntity be = (PearlDropBlockEntity)in.getBlockEntity(at);
            be.setNpcCount(npcs, "Zed");
            be.setSpots(spots);
            be.setPortalDrop(this.portal);
            return be;
        }

        private void power(ServerLevel in, BlockPos at, boolean on) {
            this.t.onServer(() -> in.setBlockAndUpdate(at, (on ? Blocks.REDSTONE_BLOCK : at.getY() < this.ground ? Blocks.GRASS_BLOCK : Blocks.AIR).defaultBlockState()));
        }

        void redstone() {
            BlockPos block = new BlockPos(8, this.ground, 14);
            BlockPos power = block.below(); // (nothing around the block is higher than the ground)
            try {
                sleep(500);
                this.t.onServer(() -> place(this.level, block, 20, List.of()));
                power(this.level, power, true);
                double[] high = {0.0};
                this.t.waitFor("all 20 NPCs to land", () -> {
                    all(ThrownEnderpearl.class).forEach(e -> high[0] = Math.max(high[0], e.getY()));
                    return all(Mannequin.class).size() == 20;
                });
                check(high[0] > this.ground + 40.0, "the pearls should come from the sky, but were only seen " + (high[0] - this.ground) + " blocks up");
                check(this.t.fromServer(() -> all(Mannequin.class).stream().allMatch(e -> Math.hypot(e.getX() - 8.5, e.getZ() - 14.5) < 1.7 * Math.sqrt(20) + 1.0
                    && e.getY() < this.ground + 2.5 && e.getY() > this.ground - 0.01)), "they should land around the block");
                String owner = PearlDrop.NPC_OWNER_PREFIX + this.thrower.uuid();
                check(this.t.fromServer(() -> all(Mannequin.class).stream().allMatch(e -> e.entityTags().contains(owner))), "they should be PearlA's, who placed the block");
                // the signal stays on, and something else next to it changes: only a new signal drops again
                this.t.onServer(() -> this.level.setBlockAndUpdate(block.west(), Blocks.STONE.defaultBlockState()));
                sleep(5000);
                check(this.t.fromServer(() -> all(Mannequin.class).size()) == 20, "a signal that stays on should drop once");
                check(this.t.fromServer(() -> this.level.getBlockEntity(block).saveWithoutMetadata(this.level.registryAccess()).getBooleanOr("powered", false)),
                    "the block should know after a restart that its signal was on already");
                power(this.level, power, false);
                sleep(200);
                check(this.t.fromServer(() -> all(ThrownEnderpearl.class).isEmpty()), "the signal going off shouldn't drop");
                // a fast clock: once every 3 seconds at most
                for (int i = 0; i < 5; i++) {
                    power(this.level, power, true);
                    sleep(150);
                    power(this.level, power, false);
                    sleep(100);
                }
                this.t.waitFor("another 20 NPCs", () -> all(Mannequin.class).size() >= 40 && all(ThrownEnderpearl.class).isEmpty());
                sleep(1500);
                check(this.t.fromServer(() -> all(Mannequin.class).size()) == 40, "a fast clock should drop once every 3 seconds, there are " + all(Mannequin.class).size());
                // a clock that never stops, and each throw replaces the one before: they still get to land
                this.t.onServer(() -> all(Mannequin.class).forEach(Entity::discard));
                this.t.command("solsmod-setting pearl-drop-replace-npcs true");
                int most = 0;
                for (int i = 0; i < 40 && most < 20; i++) {
                    power(this.level, power, i % 2 == 0);
                    for (int k = 0; k < 10; k++) {
                        sleep(50);
                        most = Math.max(most, this.t.fromServer(() -> all(Mannequin.class).size()));
                    }
                }
                check(most == 20, "with a clock on only " + most + " of 20 NPCs landed");
                power(this.level, power, false);
                this.t.waitFor("the last pearls to land", () -> all(ThrownEnderpearl.class).isEmpty());
                this.t.command("solsmod-setting pearl-drop-replace-npcs false");
                // put down next to a signal that's on: nothing until the next one
                this.t.onServer(() -> all(Mannequin.class).forEach(Entity::discard));
                this.t.onServer(() -> {
                    this.level.setBlockAndUpdate(block, Blocks.AIR.defaultBlockState());
                    this.level.setBlockAndUpdate(power, Blocks.REDSTONE_BLOCK.defaultBlockState());
                    place(this.level, block, 5, List.of());
                    this.level.setBlockAndUpdate(block.west(), Blocks.DIRT.defaultBlockState());
                });
                sleep(5000);
                check(this.t.fromServer(() -> all(Mannequin.class).isEmpty()), "placing it next to a signal shouldn't drop");
                // the same for one that a command puts there, or that's from before redstone could drop it
                this.t.onServer(() -> {
                    this.level.setBlockAndUpdate(block, Blocks.AIR.defaultBlockState());
                    this.level.setBlockAndUpdate(block, SolsMod.PEARL_DROP.defaultBlockState());
                    ((PearlDropBlockEntity)this.level.getBlockEntity(block)).setNpcCount(5, "Zed");
                });
                sleep(500);
                this.t.onServer(() -> this.level.setBlockAndUpdate(block.west(), Blocks.STONE.defaultBlockState()));
                sleep(4000);
                check(this.t.fromServer(() -> all(Mannequin.class).isEmpty()), "a signal from before the block shouldn't drop");
                // nobody linked: nothing breaks
                power(this.level, power, false);
                this.t.onServer(() -> ((PearlDropBlockEntity)this.level.getBlockEntity(block)).setNpcCount(0, ""));
                power(this.level, power, true);
                sleep(1000);
                check(this.t.fromServer(() -> all(ThrownEnderpearl.class).isEmpty()), "nobody is linked");
            } finally {
                this.t.onServer(() -> {
                    all(Mannequin.class).forEach(Entity::discard);
                    for (BlockPos at : List.of(block.west(), block)) {
                        this.level.setBlockAndUpdate(at, Blocks.AIR.defaultBlockState());
                    }
                });
                power(this.level, power, false);
                this.t.command("solsmod-setting pearl-drop-replace-npcs false");
            }
        }

        void redstoneOnSpots() {
            BlockPos block = new BlockPos(-40, this.ground, 8);
            List<Long> spots = List.of(SpawnMap.pack(8, 14), SpawnMap.pack(12, 14), SpawnMap.pack(8, 18), SpawnMap.pack(12, 18));
            // PearlA stays in the sub server, PearlB is in the lobby
            this.t.command(in(this.dim) + "tp PearlA -30.5 " + this.ground + " 30.5");
            this.t.onServer(() -> SubServers.toLobby(this.t.player(this.watcher)));
            this.t.waitFor("PearlB to be in the lobby", () -> SubServers.groupOf(this.t.player(this.watcher).level()).isEmpty());
            sleep(500);
            try {
                this.t.onServer(() -> {
                    PearlDropBlockEntity be = place(this.level, block, 3, spots);
                    be.toggle(this.thrower.uuid());
                    be.toggle(this.watcher.uuid());
                });
                power(this.level, block.above(), true);
                this.t.waitFor("3 NPCs and PearlA to land", () -> all(Mannequin.class).size() == 3 && this.t.player(this.thrower).getX() > 0.0);
                List<Vec3> landed = this.t.fromServer(() -> java.util.stream.Stream.concat(all(Mannequin.class).stream().map(Entity::position),
                    java.util.stream.Stream.of(this.t.player(this.thrower).position())).toList());
                check(spots.stream().allMatch(s -> landed.stream().anyMatch(v -> Math.hypot(v.x - SpawnMap.x(s) - 0.5, v.z - SpawnMap.z(s) - 0.5) < 1.5)),
                    "every spot should get one, they landed at " + landed);
                sleep(1000);
                check(this.t.fromServer(() -> SubServers.groupOf(this.t.player(this.watcher).level()).isEmpty()), "redstone shouldn't take a player out of another sub server");
            } finally {
                this.t.onServer(() -> {
                    all(Mannequin.class).forEach(Entity::discard);
                    this.level.setBlockAndUpdate(block.above(), Blocks.AIR.defaultBlockState());
                    this.level.setBlockAndUpdate(block, Blocks.AIR.defaultBlockState());
                });
            }
        }

        /** Out of a portal they fly longer than the portal is there: the next signal has to wait for them too. */
        void portalsOnClock() {
            BlockPos block = new BlockPos(-40, this.ground, 8);
            BlockPos power = block.above();
            // far apart, so the flight is a long one
            List<Long> spots = new ArrayList<>();
            for (int x = -16; x <= 32; x += 12) {
                spots.add(SpawnMap.pack(x, -10));
                spots.add(SpawnMap.pack(x, 38));
            }
            java.util.function.Supplier<List<Entity>> landed = () -> all(Mannequin.class).stream()
                .filter(e -> !e.entityTags().contains(PortalDrop.FLYING) && e.getY() < this.ground + 1.5).toList();
            this.t.command("solsmod-setting pearl-drop-replace-npcs true");
            try {
                this.t.command(in(this.dim) + "tp PearlA -30.5 " + this.ground + " 30.5");
                sleep(500);
                this.t.onServer(() -> place(this.level, block, spots.size() - 1, spots).toggle(this.thrower.uuid()));
                java.util.Set<java.util.UUID> first = new java.util.HashSet<>();
                boolean again = false;
                double[] high = {0.0};
                int most = 0;
                for (int i = 0; i < 60 && !again; i++) {
                    power(this.level, power, i % 2 == 0);
                    for (int k = 0; k < 10 && !again; k++) {
                        sleep(50);
                        List<Entity> down = this.t.fromServer(landed);
                        most = Math.max(most, down.size());
                        double y = this.t.fromServer(() -> this.t.player(this.thrower).getY());
                        high[0] = Math.max(high[0], y);
                        // (a test client doesn't fall by itself: PearlA only counts as down after 10 seconds)
                        if (down.size() == spots.size() - 1) {
                            if (first.isEmpty()) {
                                down.forEach(e -> first.add(e.getUUID()));
                            } else {
                                again = down.stream().noneMatch(e -> first.contains(e.getUUID()));
                            }
                        }
                    }
                }
                check(high[0] > this.ground + 5.0, "PearlA should come out of a portal too");
                check(!first.isEmpty(), "with a clock on only " + most + " of " + (spots.size() - 1) + " NPCs landed");
                check(again, "the clock should drop again once they've landed");
            } finally {
                power(this.level, power, false);
                this.t.waitFor("the portals to vanish", () -> portalBlocks() == 0);
                sleep(4000);
                this.t.command("solsmod-setting pearl-drop-replace-npcs false");
                this.t.onServer(() -> {
                    all(Mannequin.class).forEach(Entity::discard);
                    this.level.setBlockAndUpdate(block, Blocks.AIR.defaultBlockState());
                });
            }
        }

        void redstoneInNether() {
            ServerLevel nether = this.t.server.getLevel(net.minecraft.world.level.Level.NETHER);
            BlockPos block = new BlockPos(8, 60, 8);
            String in = "execute in minecraft:the_nether run ";
            this.t.command(in + "forceload add -16 -16 32 32");
            this.t.waitFor("the nether's chunks", () -> BlockPos.betweenClosedStream(-1, 60, -1, 1, 60, 1).allMatch(c -> nether.isPositionEntityTicking(c.multiply(16).atY(60))));
            // a floor with a strip of lava in it and a lake of lava around it, in a cave: over lava they land beside it
            this.t.command(in + "fill -16 58 -16 32 58 32 minecraft:stone");
            // (with another cave right below it)
            this.t.command(in + "fill -16 54 -16 32 57 32 minecraft:air");
            this.t.command(in + "fill -16 53 -16 32 53 32 minecraft:stone");
            this.t.command(in + "fill -16 71 -16 32 71 32 minecraft:stone");
            this.t.command(in + "fill -16 60 -16 32 70 32 minecraft:air");
            this.t.command(in + "fill -16 59 -16 32 59 32 minecraft:lava");
            this.t.command(in + "fill 0 59 0 16 59 16 minecraft:stone");
            this.t.command(in + "fill 11 59 4 12 59 12 minecraft:lava");
            List<Vec3> came = new ArrayList<>();
            ServerEntityEvents.ENTITY_LOAD.register((e, level) -> {
                if (e instanceof Mannequin && level == nether) {
                    came.add(e.position());
                }
            });
            java.util.function.Supplier<List<Mannequin>> npcs = () -> {
                List<Mannequin> found = new ArrayList<>();
                nether.getAllEntities().forEach(e -> {
                    if (e instanceof Mannequin m) {
                        found.add(m);
                    }
                });
                return found;
            };
            try {
                // (portals open somewhere else each time, so that's done a few times, also with a wall behind the lava that stops who flies over it, and a low ceiling)
                for (int round = 0; round < 10; round++) {
                    boolean portals = round > 0;
                    this.portal = portals;
                    this.t.onServer(came::clear);
                    this.t.command(in + "fill -16 60 -16 32 64 32 minecraft:air");
                    this.t.command(in + "fill -16 65 -16 32 70 32 minecraft:" + (round >= 7 ? "stone" : "air"));
                    if (round > 3 && round < 7) {
                        this.t.command(in + "fill 13 60 -16 13 70 32 minecraft:stone");
                    }
                    this.t.onServer(() -> place(nether, block, 20, List.of()));
                    power(nether, block.east(), true);
                    this.t.waitFor("all 20 NPCs to come", () -> npcs.get().size() == 20);
                    sleep(portals ? 4000 : 500);
                    List<Vec3> off = this.t.fromServer(() -> npcs.get().stream().map(Entity::position).filter(v -> v.y < 59.9 || v.y > 62.5).toList());
                    int alive = this.t.fromServer(() -> npcs.get().size());
                    check(alive == 20, "round " + round + ": only " + alive + " of 20 NPCs are alive, they came at " + came);
                    check(off.isEmpty(), "round " + round + (portals ? " (portal drop)" : "") + ": they should stand on the floor around the block (y 60), not at " + off + ", they came at " + came);
                    this.t.onServer(() -> {
                        npcs.get().forEach(Entity::discard);
                        nether.setBlockAndUpdate(block.east(), Blocks.AIR.defaultBlockState());
                        nether.setBlockAndUpdate(block, Blocks.AIR.defaultBlockState());
                    });
                }
                // a block in a low ceiling: they come out below it
                BlockPos ceiling = block.atY(64);
                this.t.command(in + "fill -16 64 -16 32 70 32 minecraft:stone");
                this.t.onServer(() -> place(nether, ceiling, 8, List.of()));
                power(nether, ceiling.west(), true);
                this.t.waitFor("the 8 NPCs under the ceiling to come", () -> npcs.get().size() == 8);
                sleep(4000);
                List<Vec3> under = this.t.fromServer(() -> npcs.get().stream().map(Entity::position).toList());
                check(under.size() == 8 && under.stream().allMatch(v -> v.y > 59.9 && v.y < 60.1), "under a low ceiling they should stand on the floor (y 60), not at " + under);
                this.t.onServer(() -> {
                    npcs.get().forEach(Entity::discard);
                    nether.setBlockAndUpdate(ceiling, Blocks.AIR.defaultBlockState());
                });
                this.t.command(in + "fill -16 60 -16 32 70 32 minecraft:air");
                // spots around lava, with their middle over it (and one spot too)
                this.portal = false;
                this.t.command(in + "fill 13 60 -16 13 70 32 minecraft:air");
                List<Long> spots = List.of(SpawnMap.pack(9, 8), SpawnMap.pack(14, 8), SpawnMap.pack(11, 2), SpawnMap.pack(12, 14), SpawnMap.pack(11, 8));
                this.t.onServer(() -> place(nether, block, 5, spots));
                power(nether, block.west(), true);
                this.t.waitFor("all 5 NPCs to come", () -> npcs.get().size() == 5);
                List<Vec3> at = this.t.fromServer(() -> npcs.get().stream().map(Entity::position).toList());
                check(at.stream().allMatch(v -> v.y > 59.9 && v.y < 62.5), "around lava they should stand on the floor (y 60), not at " + at);
                this.t.onServer(() -> {
                    npcs.get().forEach(Entity::discard);
                    nether.setBlockAndUpdate(block.west(), Blocks.AIR.defaultBlockState());
                    nether.setBlockAndUpdate(block, Blocks.AIR.defaultBlockState());
                });
                // on top of the roof they land up there
                BlockPos up = block.atY(128);
                this.t.onServer(() -> place(nether, up, 5, List.of()));
                power(nether, up.west(), true);
                this.t.waitFor("the 5 NPCs on the roof to come", () -> npcs.get().size() == 5);
                List<Vec3> top = this.t.fromServer(() -> npcs.get().stream().map(Entity::position).toList());
                this.t.onServer(() -> {
                    nether.setBlockAndUpdate(up.west(), Blocks.AIR.defaultBlockState());
                    nether.setBlockAndUpdate(up, Blocks.AIR.defaultBlockState());
                });
                check(top.stream().allMatch(v -> v.y > 127.9 && v.y < 131.0), "on the roof they should land on it (y 128), not at " + top);
            } finally {
                this.t.onServer(() -> npcs.get().forEach(Entity::discard));
                this.t.command(in + "forceload remove all");
            }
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

        void swarm() {
            BlockPos block = new BlockPos(8, this.ground, 14);
            BlockPos power = block.below();
            int people = 90;
            try {
                sleep(500);
                this.t.onServer(() -> place(this.level, block, people, List.of()).setPortalDrop(true));
                power(this.level, power, true);
                this.t.waitFor("the portals to open", () -> portalBlocks() > 0);
                // (each portal's six purple blocks, found by the middle of its bottom row)
                record Seen(BlockPos at, net.minecraft.core.Direction.Axis axis) {}
                List<Seen> seen = this.t.fromServer(() -> {
                    List<Seen> found = new ArrayList<>();
                    for (BlockPos at : BlockPos.betweenClosed(-64, this.ground, -58, 80, this.ground + 30, 86)) {
                        BlockState state = this.level.getBlockState(at);
                        if (state.is(Blocks.NETHER_PORTAL) && this.level.getBlockState(at.below()).is(Blocks.OBSIDIAN)) {
                            found.add(new Seen(at.immutable(), state.getValue(net.minecraft.world.level.block.NetherPortalBlock.AXIS)));
                        }
                    }
                    return found;
                });
                int portals = seen.size() / 2;
                check(portals >= 27, people + " people should get a swarm of about 30 portals, not " + portals);
                check(seen.stream().map(Seen::axis).distinct().count() == 1, "they should all face the same way");
                long hovering = seen.stream().filter(s -> s.at.getY() > this.ground + 1).count();
                check(hovering > seen.size() / 2, "most should hover, but only " + hovering / 2 + " of " + portals + " do");
                check(seen.stream().map(s -> s.at.getY()).distinct().count() > 2, "at different heights");
                check(seen.stream().anyMatch(s -> Math.hypot(s.at.getX() - 8, s.at.getZ() - 14) > 18), "spread wide over the area");
                this.t.waitFor("the portals to vanish", () -> portalBlocks() == 0);
                this.t.waitFor("all " + people + " to come down", () -> all(Mannequin.class).size() == people
                    && all(Mannequin.class).stream().noneMatch(e -> e.entityTags().contains(PortalDrop.FLYING)));
            } finally {
                power(this.level, power, false);
                this.t.onServer(() -> {
                    all(Mannequin.class).forEach(Entity::discard);
                    this.level.setBlockAndUpdate(block, Blocks.AIR.defaultBlockState());
                });
            }
        }

        void cleanFlight() {
            List<Long> spots = new ArrayList<>();
            for (int x = -6; x < 22; x++) {
                spots.add(SpawnMap.pack(x, 14));
                spots.add(SpawnMap.pack(x, 18));
            }
            java.util.Set<java.util.UUID> bumped = new java.util.HashSet<>();
            try {
                this.t.command("tp PearlA 8.5 " + this.ground + " 60.5 180 0");
                sleep(1000);
                this.t.onServer(() -> throwRod(spots));
                this.t.waitFor("everyone to come down", () -> {
                    all(Mannequin.class).stream().filter(e -> e.entityTags().contains(PortalDrop.FLYING) && e.horizontalCollision)
                        .forEach(e -> bumped.add(e.getUUID()));
                    return all(Mannequin.class).size() == spots.size() && all(Mannequin.class).stream().noneMatch(e -> e.entityTags().contains(PortalDrop.FLYING));
                });
                check(bumped.isEmpty(), bumped.size() + " of " + spots.size() + " flew into something on the way");
                this.t.waitFor("the portals to vanish", () -> portalBlocks() == 0);
            } finally {
                this.t.onServer(() -> all(Mannequin.class).forEach(Entity::discard));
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
