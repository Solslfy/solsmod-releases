package dev.stone.solsmod.sub;

import java.util.HashMap;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.phys.Vec3;

/** Random teleport in a sub server's overworld: /rtp, and the first-join RTP that becomes your spawn there. */
final class SubRtp {
    static final int COOLDOWN_SECONDS = 30;
    private static final int TRIES = 12;
    private static final Map<UUID, Long> LAST_USE = new HashMap<>();
    private static final java.util.Set<UUID> SEARCHING = new java.util.HashSet<>();
    private static final Random RANDOM = new Random();

    /** The /rtp command. */
    static int command(ServerPlayer p) {
        String g = SubServers.groupOf(p.level());
        SubServers.Sub sub = g.equals(SubServers.LOBBY) ? null : SubServers.sub(g);
        if (sub == null || sub.over == null) {
            p.sendSystemMessage(Component.literal("/rtp only works in a sub server").withStyle(ChatFormatting.RED));
            return 0;
        }
        String no = dev.stone.solsmod.galaxy.Galaxy.noTeleport(p);
        if (no != null) {
            p.sendSystemMessage(Component.literal(no).withStyle(ChatFormatting.RED));
            return 0;
        }
        if (!sub.rtp) {
            p.sendSystemMessage(Component.literal("RTP is turned off in " + sub.name).withStyle(ChatFormatting.RED));
            return 0;
        }
        long left = Ranks.has(p, Ranks.Perm.NO_RTP_COOLDOWN) ? 0 : LAST_USE.getOrDefault(p.getUUID(), 0L) + COOLDOWN_SECONDS * 1000L - System.currentTimeMillis();
        if (left > 0) {
            p.sendSystemMessage(Component.literal("You can /rtp again in " + ((left + 999) / 1000) + "s").withStyle(ChatFormatting.RED));
            return 0;
        }
        if (SEARCHING.contains(p.getUUID())) {
            p.sendSystemMessage(Component.literal("Still looking for a spot...").withStyle(ChatFormatting.GRAY));
            return 0;
        }
        LAST_USE.put(p.getUUID(), System.currentTimeMillis());
        start(p, sub, false);
        return 1;
    }

    /** Looks for a safe spot (loading chunks without freezing the server), then sends the player there. */
    static void start(ServerPlayer p, SubServers.Sub sub, boolean firstJoin) {
        SEARCHING.add(p.getUUID());
        p.sendSystemMessage(Component.literal(firstJoin ? "Finding you a random spawn spot..." : "Finding a random spot...").withStyle(ChatFormatting.GRAY));
        attempt(p, sub, firstJoin, 0);
    }

    private static void attempt(ServerPlayer p, SubServers.Sub sub, boolean firstJoin, int tries) {
        ServerLevel level = sub.over.asLevel();
        if (tries >= TRIES * 5 || sub.type.equals("void") || sub.type.equals("galaxy")) {
            SEARCHING.remove(p.getUUID());
            LAST_USE.remove(p.getUUID());
            p.sendSystemMessage(Component.literal("Couldn't find a safe spot, try again").withStyle(ChatFormatting.RED));
            return;
        }
        int r = Math.max(16, sub.rtpRadius);
        int x = sub.spawn.getX() + RANDOM.nextInt(r * 2 + 1) - r;
        int z = sub.spawn.getZ() + RANDOM.nextInt(r * 2 + 1) - r;
        if (!level.getWorldBorder().isWithinBounds(new BlockPos(x, 0, z))) {
            attempt(p, sub, firstJoin, tries + 1);
            return;
        }
        // skip oceans and rivers before generating anything (most failed tries are water)
        var biome = level.getUncachedNoiseBiome(x >> 2, 64 >> 2, z >> 2);
        if (biome.is(net.minecraft.tags.BiomeTags.IS_OCEAN) || biome.is(net.minecraft.tags.BiomeTags.IS_DEEP_OCEAN) || biome.is(net.minecraft.tags.BiomeTags.IS_RIVER)) {
            if (tries < TRIES * 4) {
                attempt(p, sub, firstJoin, tries + 1);
                return;
            }
        }
        ChunkPos cp = new ChunkPos(x >> 4, z >> 4);
        level.getChunkSource().addTicketAndLoadWithRadius(TicketType.PORTAL, cp, 1).thenRunAsync(() -> {
            if (p.isRemoved() || Freeze.is(p) || !SubServers.groupOf(p.level()).equals(sub.name)) {
                SEARCHING.remove(p.getUUID());
                return;
            }
            BlockPos spot = safeAt(level, x, z);
            if (spot == null) {
                attempt(p, sub, firstJoin, tries + 1);
                return;
            }
            SEARCHING.remove(p.getUUID());
            float yaw = RANDOM.nextFloat() * 360.0F - 180.0F;
            Teleports.rememberBack(p);
            p.teleport(new TeleportTransition(level, Vec3.atBottomCenterOf(spot), Vec3.ZERO, yaw, 0.0F, TeleportTransition.DO_NOTHING));
            p.resetFallDistance();
            if (firstJoin) {
                sub.homes.put(p.getUUID(), spot);
                p.setRespawnPosition(new ServerPlayer.RespawnConfig(
                    net.minecraft.world.level.storage.LevelData.RespawnData.of(level.dimension(), spot, yaw, 0.0F), true), false);
                SubServers.save();
                p.sendSystemMessage(Component.literal("This is your spawn in " + sub.name + " (" + spot.getX() + ", " + spot.getY() + ", " + spot.getZ() + ")")
                    .withStyle(ChatFormatting.GREEN));
            } else {
                p.sendSystemMessage(Component.literal("Teleported to " + spot.getX() + ", " + spot.getY() + ", " + spot.getZ()).withStyle(ChatFormatting.GREEN));
            }
        }, level.getServer());
    }

    /** The top block at x, z if it's safe to stand on, else null. */
    static BlockPos safeAt(ServerLevel level, int x, int z) {
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
        if (y <= level.getMinY() + 1 || y >= level.getMaxY() - 2) {
            return null;
        }
        BlockPos feet = new BlockPos(x, y, z);
        BlockPos ground = feet.below();
        BlockState g = level.getBlockState(ground);
        if (!g.getFluidState().isEmpty() || !g.isFaceSturdy(level, ground, net.minecraft.core.Direction.UP)
            || g.is(Blocks.MAGMA_BLOCK) || g.is(Blocks.CACTUS) || g.is(Blocks.POWDER_SNOW) || g.is(BlockTags.FIRE) || g.is(BlockTags.CAMPFIRES)) {
            return null;
        }
        for (BlockPos b : new BlockPos[] {feet, feet.above()}) {
            BlockState s = level.getBlockState(b);
            if (!s.getFluidState().isEmpty() || !s.getCollisionShape(level, b).isEmpty() || s.is(BlockTags.FIRE) || s.is(Blocks.SWEET_BERRY_BUSH)
                || s.is(Blocks.POWDER_SNOW)) {
                return null;
            }
        }
        return feet;
    }

    private SubRtp() {
    }
}
