package dev.stone.solsmod.pearl;

import it.unimi.dsi.fastutil.ints.IntArrayList;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Queue;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownEnderpearl;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.levelgen.Heightmap.Types;
import net.minecraft.world.phys.Vec3;

/**
 * The pearls players see for the NPCs of a big drop that land without one of their own. They're only on the screens of
 * the players near them: the server says once where a pearl starts and how fast, the game flies it, and it's gone again
 * when its NPC lands.
 */
final class PearlRain {
    /** How long they fall. */
    static final int TICKS = 30;
    /** They start this high above their spot, and up to this far to the drop's middle: like its own pearls they open up on the way. */
    private static final double RISE = 45.0;
    private static final double RUN = 20.0;
    /** Players this near to a chunk see its pearls (the game itself draws them up to 64 blocks away, Solsmod farther). */
    private static final double SEEN = 96.0;
    /** At most this many for a chunk: with an NPC on every block, more would only cost frames. */
    private static final int A_CHUNK = 48;
    private static final Queue<Gone> FALLING = new ArrayDeque<>();

    private record Gone(int tick, List<ServerGamePacketListenerImpl> seenBy, IntArrayList pearls) {
    }

    /** The players who see NPCs land in this chunk. */
    static List<ServerGamePacketListenerImpl> seenBy(ServerLevel level, ChunkPos chunk) {
        List<ServerGamePacketListenerImpl> near = new ArrayList<>();
        for (ServerPlayer p : level.players()) {
            // (in a crowd they're only sent the nearest NPCs: no pearls for the others)
            if (Math.hypot(chunk.getMiddleBlockX() - p.getX(), chunk.getMiddleBlockZ() - p.getZ()) <= Math.min(SEEN, NpcCrowd.view(p) + 12.0)
                && level.getChunkSource().chunkMap.isChunkTracked(p, chunk.x(), chunk.z())) {
                near.add(p.connection);
            }
        }
        return near;
    }

    /** Shows these players pearls coming down on these places of one chunk (which is loaded), as {x, z}. */
    static void show(ServerLevel level, BigDrop.Middle middle, List<ServerGamePacketListenerImpl> seenBy, List<double[]> places) {
        IntArrayList pearls = new IntArrayList();
        List<Packet<? super ClientGamePacketListener>> packets = new ArrayList<>();
        int shown = Math.min(places.size(), A_CHUNK);
        for (int k = 0; k < shown; k++) {
            double[] place = places.get((int) ((long) k * places.size() / shown));
            // the game doesn't know these are a drop's pearls: on its screen leaves stop them, so they end on top
            Vec3 aim = PearlDrop.underRoof(level, middle.near()) ? PearlDrop.spot(level, place[0], place[1], middle)
                : new Vec3(place[0], level.getHeight(Types.MOTION_BLOCKING, (int) Math.floor(place[0]), (int) Math.floor(place[1])), place[1]);
            if (aim == null || aim.y <= level.getMinY()) {
                continue; // the void, or lava: nobody lands there
            }
            Vec3 in = new Vec3(middle.x() - aim.x, 0.0, middle.z() - aim.z);
            double top = PearlDrop.freeAbove(level, aim, aim.y + RISE);
            Vec3 at = aim.add(in.scale(Math.min(0.75, RUN / Math.max(1.0, in.length())))).with(net.minecraft.core.Direction.Axis.Y, top);
            if (!loaded(level, at, aim) || !PearlDrop.reaches(level, at, aim, TICKS, false)) {
                at = new Vec3(aim.x, top, aim.z); // straight down: nothing is above its spot
            }
            ThrownEnderpearl pearl = new ThrownEnderpearl(EntityTypes.ENDER_PEARL, level); // (for its number, it's never in the world)
            packets.add(new ClientboundAddEntityPacket(
                pearl.getId(), pearl.getUUID(), at.x, at.y, at.z, 0.0F, 0.0F, EntityTypes.ENDER_PEARL, 0, PearlDrop.velocity(at, aim, TICKS), 0.0));
            pearls.add(pearl.getId());
        }
        if (!pearls.isEmpty()) {
            ClientboundBundlePacket all = new ClientboundBundlePacket(packets);
            seenBy.forEach(p -> p.send(all));
            // just before they reach the ground, where the game would make a cloud of particles for each of them
            FALLING.add(new Gone(level.getServer().getTickCount() + TICKS - 1, seenBy, pearls));
        }
    }

    /** Whether every chunk between these two is there: looking at blocks in another one would load it, with the server waiting. */
    private static boolean loaded(ServerLevel level, Vec3 a, Vec3 b) {
        for (int x = (int) Math.floor(Math.min(a.x, b.x)) >> 4; x <= (int) Math.floor(Math.max(a.x, b.x)) >> 4; x++) {
            for (int z = (int) Math.floor(Math.min(a.z, b.z)) >> 4; z <= (int) Math.floor(Math.max(a.z, b.z)) >> 4; z++) {
                if (level.getChunkSource().getChunkNow(x, z) == null) {
                    return false;
                }
            }
        }
        return true;
    }

    /** Takes the pearls that are down off the screens. */
    static void tick(int now) {
        while (!FALLING.isEmpty() && FALLING.peek().tick <= now) {
            Gone gone = FALLING.poll();
            ClientboundRemoveEntitiesPacket packet = new ClientboundRemoveEntitiesPacket(gone.pearls);
            gone.seenBy.forEach(p -> p.send(packet));
        }
    }

    static void clear() {
        FALLING.clear();
    }

    private PearlRain() {
    }
}
