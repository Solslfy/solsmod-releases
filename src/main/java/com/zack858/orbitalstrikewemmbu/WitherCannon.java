package com.zack858.orbitalstrikewemmbu;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.Map.Entry;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.projectile.hurtingprojectile.WitherSkull;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

public final class WitherCannon {
    public static final int INTERVAL_TICKS = 40;
    private static final List<WitherCannon.Cannon> CANNONS = new ArrayList<>();
    private static int nextId = 1;
    private static final Map<ResourceKey<Level>, Map<Long, Long>> FORCED = new HashMap<>();
    private static MinecraftServer currentServer;
    private static final List<WitherCannon.TrackedSkull> SKULLS = new ArrayList<>();
    public static final int SKULL_LIFETIME_TICKS = 400;
    public static final String SKULL_TAG = "solsmod_wither_shot";
    private static final Set<UUID> LIVE_IDS = new HashSet<>();

    public static void track(WitherSkull skull, long now) {
        skull.addTag("solsmod_wither_shot");
        SKULLS.add(new WitherCannon.TrackedSkull(skull, now));
        LIVE_IDS.add(skull.getUUID());
    }

    public static void untrack(WitherSkull skull) {
        LIVE_IDS.remove(skull.getUUID());
        SKULLS.removeIf(t -> t.skull() == skull);
    }

    public static void register() {
        ServerTickEvents.END_SERVER_TICK.register(WitherCannon::tick);
        ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> {
            if (entity instanceof WitherSkull && entity.entityTags().contains("solsmod_wither_shot") && !LIVE_IDS.contains(entity.getUUID())) {
                entity.discard();
            }
        });
        ServerLifecycleEvents.SERVER_STARTED.register(server -> currentServer = server);
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            CANNONS.clear();

            for (WitherCannon.TrackedSkull t : SKULLS) {
                if (!t.skull().isRemoved()) {
                    t.skull().discard();
                }
            }

            SKULLS.clear();
            LIVE_IDS.clear();
            releaseAll(server);
        });
    }

    public static int start(ServerLevel level, int x, int y, int z, int shots, int size, Vec3 travel) {
        WitherCannon.Cannon c = new WitherCannon.Cannon(
            nextId++, level.dimension(), x, y, z, size, shots <= 0 ? -1 : shots, level.getServer().getTickCount(), travel
        );
        CANNONS.add(c);
        return c.id();
    }

    public static int stopAll() {
        int n = CANNONS.size();
        CANNONS.clear();
        return n;
    }

    public static int activeCount() {
        return CANNONS.size();
    }

    private static void tick(MinecraftServer server) {
        long now = server.getTickCount();
        List<WitherCannon.Cannon> updated = new ArrayList<>();
        Iterator<WitherCannon.Cannon> it = CANNONS.iterator();

        while (it.hasNext()) {
            WitherCannon.Cannon c = it.next();
            if (now >= c.nextShot()) {
                it.remove();
                ServerLevel level = server.getLevel(c.dimension());
                if (level != null) {
                    OrbitalStrikeLogic.summonWitherNuke(level, c.x(), c.y(), c.z(), c.size(), c.travel());
                    int left = c.shotsLeft() < 0 ? -1 : c.shotsLeft() - 1;
                    if (left != 0) {
                        updated.add(new WitherCannon.Cannon(c.id(), c.dimension(), c.x(), c.y(), c.z(), c.size(), left, c.nextShot() + 40L, c.travel()));
                    }
                }
            }
        }

        CANNONS.addAll(updated);
        if (now % 20L == 0L && !SKULLS.isEmpty()) {
            SKULLS.removeIf(t -> {
                if (t.skull().isRemoved()) {
                    LIVE_IDS.remove(t.skull().getUUID());
                    return true;
                } else if (now - t.born() > 400L) {
                    t.skull().discard();
                    LIVE_IDS.remove(t.skull().getUUID());
                    return true;
                } else {
                    return false;
                }
            });
        }

        releaseExpired(server, now);
    }

    public static void keepLoaded(ServerLevel level, int x, int z, double radius, int ticks) {
        long until = level.getServer().getTickCount() + ticks;
        Map<Long, Long> mine = FORCED.computeIfAbsent(level.dimension(), k -> new HashMap<>());
        int minCx = (int)Math.floor((x - radius) / 16.0);
        int maxCx = (int)Math.floor((x + radius) / 16.0);
        int minCz = (int)Math.floor((z - radius) / 16.0);
        int maxCz = (int)Math.floor((z + radius) / 16.0);

        for (int cx = minCx; cx <= maxCx; cx++) {
            for (int cz = minCz; cz <= maxCz; cz++) {
                long key = ChunkPos.pack(cx, cz);
                if (mine.containsKey(key)) {
                    mine.put(key, Math.max(mine.get(key), until));
                } else if (!level.getForceLoadedChunks().contains(key)) {
                    level.setChunkForced(cx, cz, true);
                    mine.put(key, until);
                }
            }
        }
    }

    private static void releaseExpired(MinecraftServer server, long now) {
        for (Entry<ResourceKey<Level>, Map<Long, Long>> entry : FORCED.entrySet()) {
            ServerLevel level = server.getLevel(entry.getKey());
            entry.getValue().entrySet().removeIf(e -> {
                if (now < e.getValue()) {
                    return false;
                } else {
                    if (level != null) {
                        level.setChunkForced(ChunkPos.getX(e.getKey()), ChunkPos.getZ(e.getKey()), false);
                    }

                    return true;
                }
            });
        }
    }

    private static void releaseAll(MinecraftServer server) {
        for (Entry<ResourceKey<Level>, Map<Long, Long>> entry : FORCED.entrySet()) {
            ServerLevel level = server.getLevel(entry.getKey());
            if (level != null) {
                for (long key : entry.getValue().keySet()) {
                    level.setChunkForced(ChunkPos.getX(key), ChunkPos.getZ(key), false);
                }
            }
        }

        FORCED.clear();
    }

    private WitherCannon() {
    }

    public record Cannon(int id, ResourceKey<Level> dimension, int x, int y, int z, int size, int shotsLeft, long nextShot, Vec3 travel) {
    }

    private record TrackedSkull(WitherSkull skull, long born) {
    }
}
