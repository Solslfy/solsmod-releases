package dev.stone.solsmod.servertest;

import static dev.stone.solsmod.servertest.ServerTests.check;
import static dev.stone.solsmod.servertest.ServerTests.sleep;

import dev.stone.solsmod.SolsMod;
import dev.stone.solsmod.pearl.NpcCrowd;
import dev.stone.solsmod.pearl.PearlDrop;
import dev.stone.solsmod.pearl.PearlDropBlockEntity;
import dev.stone.solsmod.pearl.SpawnMap;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.decoration.Mannequin;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownEnderpearl;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap.Types;
import net.minecraft.world.phys.Vec3;

/**
 * Drops too big for a pearl each (100,000 of them froze the server): most NPCs land without one, a few at a time, and
 * NPCs that only stand there cost nothing until something happens to them.
 */
final class PearlDropBigTest {
    private static final int SIDE = 40;
    private static final int ALL = SIDE * SIDE;
    private static final int SEEN = 500;
    private static final BlockPos MIDDLE = new BlockPos(8, 0, 14);

    static void register(Map<String, ServerTests.Test> tests) {
        tests.put("big pearl drop lands everyone and lets them rest", t -> {
            Big b = new Big(t);
            try {
                b.pull();
                b.landed(ALL);
                check(b.mostPearls > 0 && b.mostPearls <= 600, "at most 600 pearls should fly at once, not " + b.mostPearls);
                b.oneOnEachSpot();
                // the ones without a pearl of their own don't come out of nowhere
                check(b.watcher.pearlsSeen() >= 800, "PearlB should also see pearls for the NPCs that land without one, but saw " + b.watcher.pearlsSeen());
                t.waitFor("the pearls to be gone from PearlB's screen", () -> b.watcher.sees("ender_pearl") == 0);
                Set<String> names = t.fromServer(() -> new HashSet<>(b.npcs().stream().map(n -> n.getCustomName().getString()).toList()));
                check(names.size() == ALL && names.contains("NPC 1") && names.contains("NPC " + ALL), "every NPC should have its own number, there are " + names.size() + " names");
                t.waitFor("nearly everyone to rest", () -> b.resting() >= ALL * 0.95);
                int limit = SEEN;
                try {
                    t.waitFor("PearlB to see only the nearest NPCs", () -> b.watcher.sees("mannequin") <= limit && b.watcher.sees("mannequin") > limit * 0.8);
                } catch (AssertionError e) {
                    throw new AssertionError(e.getMessage() + ": they see " + b.watcher.sees("mannequin") + ", " + t.fromServer(() -> b.sent()));
                }
                // somewhere else in the crowd: the ones that rest there come into view
                t.command("tp PearlB " + (MIDDLE.getX() - 18) + " " + b.ground + " " + (MIDDLE.getZ() - 18));
                sleep(1500);
                t.onServer(() -> {
                    double[] far = {0.0};
                    int[] n = {0};
                    b.level.getChunkSource().chunkMap.forEachEntityTrackedBy(t.player(b.watcher), e -> {
                        if (e instanceof Mannequin) {
                            n[0]++;
                            far[0] = Math.max(far[0], Math.hypot(e.getX() - t.player(b.watcher).getX(), e.getZ() - t.player(b.watcher).getZ()));
                        }
                    });
                    long near = b.npcs().stream().filter(m -> Math.hypot(m.getX() - t.player(b.watcher).getX(), m.getZ() - t.player(b.watcher).getZ()) <= far[0]).count();
                    check(n[0] > limit * 0.8 && n[0] <= limit && near == n[0], "PearlB should be sent all " + near + " NPCs within " + far[0] + " blocks, not " + n[0]);
                });
                // far away: the resting ones they left behind have to go too
                t.command("tp PearlB 400 " + b.ground + " 400");
                t.waitFor("PearlB to see no NPC from far away", () -> b.watcher.sees("mannequin") == 0);
            } finally {
                b.clear();
            }
        });
        tests.put("npc view limit: NPCs exactly at the edge don't go over it", t -> {
            TestClient c = t.join("PearlB");
            t.safe(c);
            List<Mannequin> made = new ArrayList<>();
            t.command("solsmod-setting npc-view-limit 100");
            try {
                t.command("tp PearlB 8.5 -60 14.5");
                sleep(1000);
                int sent = t.fromServer(() -> {
                    ServerPlayer p = t.player(c);
                    // 90 close by, and 20 more exactly 10 blocks away
                    for (int i = 0; i < 110; i++) {
                        Mannequin m = new Mannequin(EntityTypes.MANNEQUIN, p.level());
                        m.setPos(p.getX() + (i < 90 ? 5 : 10), p.getY(), p.getZ());
                        m.addTag(PearlDrop.NPC_TAG);
                        p.level().addFreshEntity(m);
                        made.add(m);
                    }
                    try {
                        var sight = NpcCrowd.class.getDeclaredMethod("sight", ServerPlayer.class);
                        sight.setAccessible(true);
                        Object seen = sight.invoke(null, p);
                        var view = seen.getClass().getDeclaredMethod("view");
                        view.setAccessible(true);
                        double v = (double)view.invoke(seen);
                        // how the game decides who's sent what
                        return (int)made.stream().filter(m -> Math.pow(m.getX() - p.getX(), 2) + Math.pow(m.getZ() - p.getZ(), 2) <= v * v).count();
                    } catch (ReflectiveOperationException e) {
                        throw new AssertionError(e);
                    }
                });
                check(sent == 90, "with a limit of 100 the 90 close ones should be sent, not " + sent);
            } finally {
                t.command("solsmod-setting npc-view-limit 2000");
                t.onServer(() -> made.forEach(Entity::discard));
            }
        });
        tests.put("npc view limit: it holds when the game asks before the crowd's first look", t -> {
            TestClient c = t.join("PearlB");
            t.safe(c);
            List<Mannequin> made = new ArrayList<>();
            t.command("solsmod-setting npc-view-limit 2000");
            try {
                t.command("tp PearlB 8.5 -60 14.5");
                sleep(1000);
                t.onServer(() -> {
                    ServerPlayer p = t.player(c);
                    for (int i = 0; i < 600; i++) {
                        Mannequin m = new Mannequin(EntityTypes.MANNEQUIN, p.level());
                        // all within 30 blocks: further ones are not sent to anyone
                        m.setPos(p.getX() - 15 + i % 30, p.getY(), p.getZ() + 6 + i / 30);
                        m.addTag(PearlDrop.NPC_TAG);
                        p.level().addFreshEntity(m);
                        made.add(m);
                    }
                });
                try {
                    t.waitFor("nearly all of them to rest, and to be seen", () -> c.sees("mannequin") > 590
                        && made.stream().filter(m -> ((NpcCrowd.Member)m).solsmod$resting()).count() > 590);
                } catch (AssertionError e) {
                    throw new AssertionError(e.getMessage() + ": they see " + c.sees("mannequin") + ", "
                        + t.fromServer(() -> made.stream().filter(m -> ((NpcCrowd.Member)m).solsmod$resting()).count()) + " rest");
                }
                sleep(1000);
                // the crowd has no look of them yet, and the game asks first
                t.onServer(() -> {
                    t.server.getCommands().performPrefixedCommand(t.server.createCommandSourceStack(), "solsmod-setting npc-view-limit 100");
                    try {
                        var sights = NpcCrowd.class.getDeclaredField("SIGHTS");
                        sights.setAccessible(true);
                        ((Map<?, ?>)sights.get(null)).remove(c.uuid());
                    } catch (ReflectiveOperationException e) {
                        throw new AssertionError(e);
                    }
                    NpcCrowd.viewRange(made.get(0), t.player(c), 512);
                });
                t.waitFor("only the nearest 100 to be seen", () -> c.sees("mannequin") <= 100);
            } finally {
                t.command("solsmod-setting npc-view-limit 2000");
                t.onServer(() -> made.forEach(Entity::discard));
            }
        });
        tests.put("big pearl drop: a resting NPC falls, gets hurt, moves and dresses", t -> {
            Big b = new Big(t);
            try {
                b.pull();
                b.landed(ALL);
                t.waitFor("everyone to rest", () -> b.resting() >= ALL * 0.95);
                // hurt while it rests, in a world where NPCs heal: rests on, and has healed when it gets up again
                t.command("solsmod-setting npc-smart-shield true");
                // (out of reach of both players: the nearest ones keep their shields ready)
                Mannequin hurt = t.fromServer(() -> b.npcs().stream().max(java.util.Comparator.comparingDouble(m ->
                    Math.min(m.distanceToSqr(t.player(b.watcher)), m.distanceToSqr(t.player(b.thrower))))).get());
                t.onServer(() -> hurt.setHealth(10.0F));
                t.waitFor("the hurt NPC to rest again", () -> ((NpcCrowd.Member)hurt).solsmod$resting());
                sleep(9000);
                t.onServer(() -> ((NpcCrowd.Member)hurt).solsmod$happened());
                check(hurt.getHealth() >= 11.0F, "an NPC should heal while it rests, it has " + hurt.getHealth());
                t.command("solsmod-setting npc-smart-shield false");
                List<Mannequin> r = t.fromServer(() -> b.npcs().stream().filter(m -> ((NpcCrowd.Member)m).solsmod$resting()).limit(6).collect(java.util.stream.Collectors.toCollection(ArrayList::new)));
                // (with shields on they moved a little, and one that stands across two blocks doesn't fall when one of them is gone)
                r.removeFirst();
                r.addFirst(t.fromServer(() -> b.npcs().stream().filter(m -> ((NpcCrowd.Member)m).solsmod$resting() && onOneBlock(m) && !r.contains(m)).findFirst().get()));
                float health = r.get(1).getHealth();
                Vec3 at = r.get(2).position();
                double y = r.get(0).getY();
                int ticks = r.get(3).tickCount;
                t.onServer(() -> {
                    b.level.setBlockAndUpdate(r.get(0).blockPosition().below(), Blocks.AIR.defaultBlockState());
                    r.get(1).hurtServer(b.level, b.level.damageSources().generic(), 4.0F);
                    r.get(2).push(0.0, 0.8, 0.0);
                    r.get(3).setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.DIAMOND_HELMET));
                    check(r.get(4).startRiding(r.get(5)), "an NPC should be able to ride another");
                });
                double[] top = {at.y};
                t.waitFor("the NPC without ground to fall", () -> {
                    top[0] = Math.max(top[0], r.get(2).getY());
                    return r.get(0).getY() <= y - 0.9;
                });
                t.waitFor("the pushed NPC to fly up and land", () -> {
                    top[0] = Math.max(top[0], r.get(2).getY());
                    return top[0] > at.y + 0.5 && r.get(2).onGround();
                });
                check(r.get(1).getHealth() < health, "the hit NPC should be hurt");
                t.waitFor("the dressed NPC to tick", () -> r.get(3).tickCount > ticks);
                t.waitFor("the riding NPC to sit on the other", () -> r.get(4).getVehicle() == r.get(5) && r.get(4).getY() > r.get(5).getY() + 0.5);
                // few enough again: everyone ticks as they always did
                t.onServer(() -> b.npcs().stream().skip(100).forEach(Entity::discard));
                t.waitFor("everyone left to get up", () -> b.resting() == 0);
                Mannequin one = t.fromServer(() -> b.npcs().getFirst());
                int was = one.tickCount;
                sleep(1000);
                check(one.tickCount > was + 5, "an NPC should tick all the time again, it did " + (one.tickCount - was) + " times in a second");
            } finally {
                b.clear();
            }
        });
        tests.put("big pearl drop: what's still landing survives a crash and a restart", t -> {
            Big b = new Big(t);
            try {
                t.onServer(() -> b.level.noSave = true); // no autosave in between
                b.pull();
                t.waitFor("the first ones to land, with pearls still in the air", () -> b.pearls() > 0 && b.npcs().size() > 100);
                // the server crashes: nobody was in the world's files yet
                Set<String> pearl = t.fromServer(() -> Set.copyOf(b.first(ThrownEnderpearl.class).entityTags()));
                t.onServer(() -> b.crash(m -> false));
                t.waitFor("some to land again", () -> b.npcs().size() > 700);
                // and again: half of them were
                t.onServer(() -> b.crash(m -> m.getId() % 2 == 0));
                t.waitFor("some more to land", () -> b.npcs().size() > 1000);
                Set<Entity> saved = new HashSet<>();
                t.onServer(() -> {
                    call("stop", t.server);
                    saved.addAll(b.npcs()); // a normal stop saves the world too
                    call("carryOn", t.server);
                });
                b.landed(ALL);
                sleep(1000);
                Set<String> slots = new HashSet<>();
                t.onServer(() -> b.npcs().forEach(m -> m.entityTags().stream().filter(tag -> tag.startsWith(PearlDrop.NPC_PREFIX)).forEach(slots::add)));
                int now = t.fromServer(() -> b.npcs().size());
                check(now == ALL && slots.size() == ALL, "there should be " + ALL + " NPCs, not " + now + " (" + slots.size() + " different ones)");
                b.oneOnEachSpot();
                // a pearl from before the crash loads after all: its NPC is there already
                t.onServer(() -> {
                    ThrownEnderpearl old = new ThrownEnderpearl(EntityTypes.ENDER_PEARL, b.level);
                    old.setPos(8.5, b.ground + 20.0, 14.5);
                    pearl.forEach(old::addTag);
                    b.level.addFreshEntity(old);
                });
                sleep(3000);
                check(t.fromServer(() -> b.npcs().size()) == ALL && t.fromServer(b::pearls) == 0, "a pearl from before the crash landed another NPC");
                // everyone landed, and it crashes before the world is saved again
                check(saved.size() < ALL, "the restart should be in the middle of the drop");
                t.onServer(() -> b.crash(saved::contains));
                b.landed(ALL);
                t.onServer(() -> b.level.noSave = false);
                t.command("save-all");
                t.waitFor("the drop to be done once the world is saved", () -> b.savedDrops() == 0);
                t.onServer(() -> b.crash(m -> true));
                check(!t.fromServer(PearlDropBigTest::landing), "a drop that's saved with the world shouldn't land again");
            } finally {
                t.onServer(() -> b.level.noSave = false);
                b.clear();
            }
        });
        tests.put("big pearl drop: a crash right after a replace doesn't bring the old NPCs back", t -> {
            Big b = new Big(t);
            t.command("solsmod-setting pearl-drop-replace-npcs true");
            try {
                b.pull();
                b.landed(ALL);
                List<Set<String>> old = t.fromServer(() -> b.npcs().stream().limit(5).map(m -> Set.copyOf(m.entityTags())).toList());
                t.command("save-all");
                b.pull();
                t.waitFor("the new ones to start landing", () -> landing() && b.pearls() > 0 && !b.npcs().isEmpty());
                sleep(1000);
                t.onServer(() -> {
                    b.crash(m -> false);
                    b.readNpcDropsAgain();
                    // the old ones are still in the world's files
                    for (Set<String> tags : old) {
                        Mannequin npc = new Mannequin(EntityTypes.MANNEQUIN, b.level);
                        npc.setPos(8.5, b.ground, 14.5);
                        tags.forEach(npc::addTag);
                        b.level.addFreshEntity(npc);
                    }
                });
                b.landed(ALL);
                sleep(1000);
                int now = t.fromServer(() -> b.npcs().size());
                long back = t.fromServer(() -> b.npcs().stream().filter(m -> old.contains(Set.copyOf(m.entityTags()))).count());
                check(now == ALL && back == 0, "there should be the new throw's " + ALL + " NPCs, not " + now + " (" + back + " old ones)");
            } finally {
                t.command("solsmod-setting pearl-drop-replace-npcs false");
                b.clear();
            }
        });
        tests.put("big pearl drop: the next throw replaces it, and npc-kill stops it", t -> {
            Big b = new Big(t);
            t.command("solsmod-setting pearl-drop-replace-npcs true");
            try {
                b.pull();
                t.waitFor("some to land", () -> b.npcs().size() > 700);
                b.pull();
                sleep(500);
                b.landed(ALL);
                sleep(1000);
                int now = t.fromServer(() -> b.npcs().size());
                check(now == ALL, "only the second throw's " + ALL + " NPCs should be there, not " + now);
                b.oneOnEachSpot();
                b.pull();
                // the first ones just landed, with other pearls still in the air and most without one still to come
                t.waitFor("the third throw to start landing", () -> landing() && b.pearls() > 0 && !b.npcs().isEmpty() && b.npcs().size() < ALL);
                t.command("npc-kill");
                sleep(2000);
                t.waitFor("the last pearls to land", () -> b.pearls() == 0);
                int left = t.fromServer(() -> b.npcs().size());
                check(left == 0, left + " NPCs are there after npc-kill");

                // a backup of another world is put back: carries on. Of this world: the rest doesn't land in it
                b.pull();
                t.waitFor("the fourth throw to start landing", () -> landing() && !b.npcs().isEmpty());
                t.onServer(() -> {
                    call("stop", t.server);
                    PearlDrop.restored(t.server, Set.of(net.minecraft.world.level.Level.NETHER.identifier()));
                    call("carryOn", t.server);
                    check(landing(), "a restored nether shouldn't stop a drop in the overworld");
                    call("stop", t.server);
                    PearlDrop.restored(t.server, Set.of(net.minecraft.world.level.Level.OVERWORLD.identifier()));
                    call("carryOn", t.server);
                    check(!landing(), "a drop shouldn't carry on in a restored world");
                });
            } finally {
                t.command("solsmod-setting pearl-drop-replace-npcs false");
                b.clear();
            }
        });
        tests.put("big pearl drop: two throws at once onto ground nobody is near", t -> {
            Big b = new Big(t);
            BlockPos far = new BlockPos(1000, b.ground, 1000);
            String area = (far.getX() - 24) + " " + (far.getZ() - 24) + " " + (far.getX() + 24) + " " + (far.getZ() + 24);
            int view = t.server.getPlayerList().getViewDistance();
            int ticking = t.server.getPlayerList().getSimulationDistance();
            try {
                b.spotsAround(far);
                b.pull();
                b.pull();
                t.waitFor("both to land", () -> !landing());
                t.command("forceload add " + area);
                b.landed(2 * ALL);
                sleep(1000);
                int now = t.fromServer(() -> b.npcs().size());
                check(now == 2 * ALL, "there should be " + 2 * ALL + " NPCs, not " + now);

                // seen from so far away that they don't tick: they rest too, and catch up once someone comes near
                t.onServer(() -> {
                    t.server.getPlayerList().setViewDistance(8);
                    t.server.getPlayerList().setSimulationDistance(2);
                });
                t.command("tp PearlB " + (far.getX() - 85) + " " + b.ground + " " + far.getZ());
                t.command("forceload remove " + area);
                t.waitFor("NPCs PearlB sees but that don't tick", () -> b.farAway().size() > 500);
                t.waitFor("those to rest", () -> b.farAway().stream().filter(m -> ((NpcCrowd.Member)m).solsmod$resting()).count() >= b.farAway().size() * 0.95);
                Mannequin one = t.fromServer(() -> b.farAway().stream().filter(PearlDropBigTest::onOneBlock).findFirst().get());
                double y = one.getY();
                t.onServer(() -> b.level.setBlockAndUpdate(one.blockPosition().below(), Blocks.AIR.defaultBlockState()));
                sleep(4000);
                check(one.getY() == y, "an NPC this far away shouldn't tick");
                t.command("tp PearlB " + one.getBlockX() + " " + b.ground + " " + (one.getBlockZ() - 3));
                t.waitFor("the NPC without ground to fall once PearlB is near", () -> one.getY() <= y - 0.9);

                // removed while they're not loaded
                t.command("tp PearlB 8.5 " + b.ground + " 14.5");
                t.waitFor("the NPCs to unload", () -> b.npcs().isEmpty());
                t.command("npc-kill");
                t.command("forceload add " + area);
                t.waitFor("all of the chunks", () -> net.minecraft.world.level.ChunkPos.rangeClosed(net.minecraft.world.level.ChunkPos.containing(far.offset(-24, 0, -24)), net.minecraft.world.level.ChunkPos.containing(far.offset(24, 0, 24)))
                    .allMatch(c -> b.level.areEntitiesLoaded(c.pack())));
                // they leave a few per tick, as many as there's time for: on a busy machine that takes a while
                long since = System.currentTimeMillis();
                int first = t.fromServer(() -> b.npcs().size());
                t.waitFor("the NPCs that npc-kill removed to go once they load", () -> b.npcs().isEmpty());
                System.out.println("SOLSTEST " + first + " NPCs still had to go, that took " + (System.currentTimeMillis() - since) + " ms");
                sleep(1000);
                int left = t.fromServer(() -> b.npcs().size());
                check(left == 0, left + " NPCs came back after npc-kill");
            } finally {
                t.onServer(() -> {
                    t.server.getPlayerList().setViewDistance(view);
                    t.server.getPlayerList().setSimulationDistance(ticking);
                });
                t.command("forceload remove " + area);
                b.clear();
            }
        });
        tests.put("big pearl drop: linked players land on spots far from each other", t -> {
            Big b = new Big(t);
            try {
                List<Vec3> spots = List.of(new Vec3(600.5, 0, 0.5), new Vec3(-600.5, 0, 0.5));
                t.onServer(() -> {
                    PearlDropBlockEntity be = (PearlDropBlockEntity)b.level.getBlockEntity(b.block);
                    be.getMembers().add(t.player(b.thrower).getUUID());
                    be.getMembers().add(t.player(b.watcher).getUUID());
                    be.setFillSpots(false);
                    be.setNpcCount(0, "");
                    be.setSpots(new ArrayList<>(spots.stream().map(s -> SpawnMap.pack((int)Math.floor(s.x), (int)Math.floor(s.z))).toList()));
                });
                int before = t.fromServer(() -> b.level.getChunkSource().getLoadedChunksCount());
                b.pull();
                int[] most = {0};
                t.waitFor("both players to land on their own spot", () -> {
                    most[0] = Math.max(most[0], b.level.getChunkSource().getLoadedChunksCount());
                    return spots.stream().allMatch(s -> List.of(b.thrower, b.watcher).stream().anyMatch(c -> Math.hypot(t.player(c).getX() - s.x, t.player(c).getZ() - s.z) < 3.0));
                });
                check(most[0] < before + 2500, "the drop loaded " + (most[0] - before) + " chunks");
            } finally {
                b.clear();
            }
        });
    }

    /** Does it fall when the block under its middle is gone? */
    private static boolean onOneBlock(Entity e) {
        var box = e.getBoundingBox();
        return Math.floor(box.minX) == Math.floor(box.maxX) && Math.floor(box.minZ) == Math.floor(box.maxZ);
    }

    private static boolean landing() {
        return !((List<?>)field(PearlDropBigTest::big, "LANDING", null)).isEmpty();
    }

    private interface Owner {
        Class<?> get() throws ReflectiveOperationException;
    }

    private static Object field(Owner owner, String name, Object of) {
        try {
            var field = owner.get().getDeclaredField(name);
            field.setAccessible(true);
            return field.get(of);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static Class<?> big() throws ReflectiveOperationException {
        return Class.forName("dev.stone.solsmod.pearl.BigDrop");
    }

    private static void call(String method, MinecraftServer server) {
        try {
            Method m = big().getDeclaredMethod(method, MinecraftServer.class);
            m.setAccessible(true);
            m.invoke(null, server);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    private static final class Big {
        final ServerTests t;
        final TestClient thrower;
        final TestClient watcher;
        final ServerLevel level;
        final int ground;
        final BlockPos block;
        final List<Long> spots = new ArrayList<>();
        int mostPearls;

        Big(ServerTests t) {
            this.t = t;
            this.thrower = t.join("PearlA");
            this.watcher = t.join("PearlB");
            t.safe(this.thrower);
            t.safe(this.watcher);
            this.level = t.server.overworld();
            t.command("solsmod-setting npc-view-limit " + SEEN);
            t.command("forceload add -40 -40 60 80");
            t.waitFor("the chunks", () -> this.level.isPositionEntityTicking(MIDDLE) && this.level.isPositionEntityTicking(new BlockPos(-20, 0, 40)));
            t.command("fill -30 99 -30 40 104 40 minecraft:air");
            this.ground = t.fromServer(() -> this.level.getHeight(Types.MOTION_BLOCKING_NO_LEAVES, 8, 14));
            t.command("tp PearlA 8.5 " + this.ground + " 60.5 180 0");
            t.command("tp PearlB 8.5 " + this.ground + " 14.5");
            for (int x = 0; x < SIDE; x++) {
                for (int z = 0; z < SIDE; z++) {
                    this.spots.add(SpawnMap.pack(MIDDLE.getX() - SIDE / 2 + x, MIDDLE.getZ() - SIDE / 2 + z));
                }
            }
            this.block = new BlockPos(-35, this.ground, 8);
            t.onServer(() -> {
                this.level.setBlockAndUpdate(this.block, SolsMod.PEARL_DROP.defaultBlockState());
                PearlDropBlockEntity be = (PearlDropBlockEntity)this.level.getBlockEntity(this.block);
                be.setNpcCount(1, "");
                be.setFillSpots(true); // the other NPCs are copies, one for every spot
                be.setSpots(new ArrayList<>(this.spots));
            });
            sleep(1000);
        }

        void pull() {
            this.t.onServer(() -> {
                CompoundTag tag = new CompoundTag();
                tag.putString("pearl_drop_dim", "minecraft:overworld");
                tag.putInt("pearl_drop_x", this.block.getX());
                tag.putInt("pearl_drop_y", this.block.getY());
                tag.putInt("pearl_drop_z", this.block.getZ());
                ItemStack rod = new ItemStack(Items.FISHING_ROD);
                rod.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
                PearlDrop.pull(this.t.player(this.thrower), rod);
            });
        }

        Entity first(Class<? extends Entity> type) {
            for (Entity e : this.level.getAllEntities()) {
                if (type.isInstance(e)) {
                    return e;
                }
            }
            throw new AssertionError("no " + type.getSimpleName());
        }

        /** The server crashes and starts again: everything it only had in memory is gone, also the pearls and NPCs that weren't saved. */
        void crash(Predicate<Mannequin> saved) {
            ((List<?>)field(PearlDropBigTest::big, "LANDING", null)).clear();
            ((List<?>)field(PearlDropBigTest::big, "DONE", null)).clear();
            ((List<?>)field(PearlDropBigTest::big, "THROWING", null)).clear();
            ((Map<?, ?>)field(PearlDropBigTest::big, "HELD", null)).clear();
            for (Entity e : com.google.common.collect.Lists.newArrayList(this.level.getAllEntities())) {
                if (e instanceof ThrownEnderpearl || e instanceof Mannequin m && !saved.test(m)) {
                    e.discard();
                }
            }
            call("carryOn", this.t.server);
        }

        /** Forgets which NPCs are gone, like a crash: it's read from the world's files the next time. */
        void readNpcDropsAgain() {
            Object type = field(() -> Class.forName("dev.stone.solsmod.pearl.NpcDrops"), "TYPE", null);
            ((Map<?, ?>)field(() -> net.minecraft.world.level.storage.SavedDataStorage.class, "cache", this.level.getDataStorage())).remove(type);
        }

        /** Drops that would carry on after a crash. */
        int savedDrops() {
            String[] files = this.t.server.getWorldPath(net.minecraft.world.level.storage.LevelResource.ROOT).resolve("solsmod/pearl_drops").toFile().list((dir, name) -> name.endsWith(".dat"));
            return files == null ? 0 : files.length;
        }

        /** The same picked spots, around another place. */
        void spotsAround(BlockPos middle) {
            this.t.onServer(() -> ((PearlDropBlockEntity)this.level.getBlockEntity(this.block)).setSpots(new ArrayList<>(this.spots.stream()
                .map(s -> SpawnMap.pack(SpawnMap.x(s) - MIDDLE.getX() + middle.getX(), SpawnMap.z(s) - MIDDLE.getZ() + middle.getZ())).toList())));
        }

        /** NPCs that are loaded, in chunks that don't tick. */
        List<Mannequin> farAway() {
            return this.npcs().stream().filter(m -> !this.level.isPositionEntityTicking(m.blockPosition())).toList();
        }

        void landed(int count) {
            int[] now = {0};
            try {
                this.t.waitFor("all " + count + " NPCs to land", () -> {
                    this.mostPearls = Math.max(this.mostPearls, this.pearls());
                    now[0] = this.npcs().size();
                    return this.pearls() == 0 && now[0] >= count;
                });
            } catch (AssertionError e) {
                throw new AssertionError(e.getMessage() + ": there are " + now[0] + ", and " + this.pearls() + " pearls, " + (landing() ? "still landing" : "done"));
            }
        }

        void oneOnEachSpot() {
            int covered = this.t.fromServer(() -> {
                Set<Long> under = new HashSet<>();
                for (Mannequin m : this.npcs()) {
                    if (m.getY() < this.ground + 0.1) {
                        under.add(SpawnMap.pack(m.getBlockX(), m.getBlockZ()));
                    }
                }
                return (int)this.spots.stream().filter(under::contains).count();
            });
            // (a pearl can end up a block off)
            check(covered >= ALL * 0.9, "only " + covered + " of " + ALL + " spots have an NPC on the ground");
        }

        int pearls() {
            int n = 0;
            for (Entity e : this.level.getAllEntities()) {
                if (e instanceof ThrownEnderpearl) {
                    n++;
                }
            }
            return n;
        }

        List<Mannequin> npcs() {
            List<Mannequin> found = new ArrayList<>();
            for (Entity e : this.level.getAllEntities()) {
                if (e instanceof Mannequin m && m.entityTags().contains(PearlDrop.NPC_TAG)) {
                    found.add(m);
                }
            }
            return found;
        }

        /** What the server sends PearlB. */
        String sent() {
            int[] n = {0, 0};
            var map = this.level.getChunkSource().chunkMap;
            map.forEachEntityTrackedBy(this.t.player(this.watcher), e -> n[0] += e instanceof Mannequin ? 1 : 0);
            this.npcs().forEach(m -> n[1] += map.isChunkTracked(this.t.player(this.watcher), m.chunkPosition().x(), m.chunkPosition().z()) ? 1 : 0);
            return n[0] + " are sent to them, " + n[1] + " are in chunks they have, they're at " + this.t.player(this.watcher).position();
        }

        long resting() {
            return this.npcs().stream().filter(m -> ((NpcCrowd.Member)m).solsmod$resting()).count();
        }

        void clear() {
            this.t.command("npc-kill");
            this.t.command("solsmod-setting npc-view-limit 2000");
            this.t.waitFor("the NPCs to go", () -> this.npcs().isEmpty());
            this.t.onServer(() -> {
                for (Entity e : com.google.common.collect.Lists.newArrayList(this.level.getAllEntities())) {
                    if (e instanceof ThrownEnderpearl) {
                        e.discard();
                    }
                }
            });
            this.t.command("forceload remove -40 -40 60 80");
        }
    }

    private PearlDropBigTest() {
    }
}
