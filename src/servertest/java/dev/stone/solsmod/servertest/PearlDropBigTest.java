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
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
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
                Set<String> names = t.fromServer(() -> new HashSet<>(b.npcs().stream().map(n -> n.getCustomName().getString()).toList()));
                check(names.size() == ALL && names.contains("NPC 1") && names.contains("NPC " + ALL), "every NPC should have its own number, there are " + names.size() + " names");
                t.waitFor("nearly everyone to rest", () -> b.resting() >= ALL * 0.95);
                int limit = SEEN;
                t.waitFor("PearlB to see only the nearest NPCs", () -> b.watcher.sees("mannequin") <= limit && b.watcher.sees("mannequin") > limit * 0.8);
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
            } finally {
                b.clear();
            }
        });
        tests.put("big pearl drop: a resting NPC falls, gets hurt, moves and dresses", t -> {
            Big b = new Big(t);
            try {
                b.pull();
                b.landed(ALL);
                t.waitFor("everyone to rest", () -> b.resting() >= ALL * 0.95);
                List<Mannequin> r = t.fromServer(() -> b.npcs().stream().filter(m -> ((NpcCrowd.Member)m).solsmod$resting()).limit(4).toList());
                float health = r.get(1).getHealth();
                Vec3 at = r.get(2).position();
                double y = r.get(0).getY();
                int ticks = r.get(3).tickCount;
                t.onServer(() -> {
                    b.level.setBlockAndUpdate(r.get(0).blockPosition().below(), Blocks.AIR.defaultBlockState());
                    r.get(1).hurtServer(b.level, b.level.damageSources().generic(), 4.0F);
                    r.get(2).push(0.0, 0.8, 0.0);
                    r.get(3).setItemSlot(EquipmentSlot.HEAD, new ItemStack(Items.DIAMOND_HELMET));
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
                b.pull();
                t.waitFor("some to land", () -> b.npcs().size() > 700);
                // a crash: only what was written down when it was thrown is there
                t.onServer(() -> {
                    try {
                        var landing = big().getDeclaredField("LANDING");
                        landing.setAccessible(true);
                        ((List<?>)landing.get(null)).clear();
                    } catch (ReflectiveOperationException e) {
                        throw new AssertionError(e);
                    }
                    call("carryOn", t.server);
                });
                t.waitFor("some more to land", () -> b.npcs().size() > 1000);
                t.onServer(() -> {
                    call("stop", t.server);
                    call("carryOn", t.server);
                });
                b.landed(ALL);
                sleep(1000);
                Set<String> slots = new HashSet<>();
                t.onServer(() -> b.npcs().forEach(m -> m.entityTags().stream().filter(tag -> tag.startsWith(PearlDrop.NPC_PREFIX)).forEach(slots::add)));
                int now = t.fromServer(() -> b.npcs().size());
                check(now == ALL && slots.size() == ALL, "there should be " + ALL + " NPCs, not " + now + " (" + slots.size() + " different ones)");
                b.oneOnEachSpot();
            } finally {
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
                t.waitFor("some of the third throw to land", () -> b.pearls() == 0 && b.npcs().size() > 650 && b.npcs().size() < ALL);
                t.command("npc-kill");
                sleep(2000);
                int left = t.fromServer(() -> b.npcs().size());
                check(left == 0, left + " NPCs are there after npc-kill");
            } finally {
                t.command("solsmod-setting pearl-drop-replace-npcs false");
                b.clear();
            }
        });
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

        void landed(int count) {
            this.t.waitFor("all " + count + " NPCs to land", () -> {
                this.mostPearls = Math.max(this.mostPearls, this.pearls());
                return this.pearls() == 0 && this.npcs().size() >= count;
            });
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
