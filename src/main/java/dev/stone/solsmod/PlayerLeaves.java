package dev.stone.solsmod;

import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.EventFactory;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;

/**
 * Someone leaves the server, right before the game saves them and takes them out of the world. Use this one instead of
 * `ServerPlayConnectionEvents.DISCONNECT`: when it's the player's game that closes the connection, Fabric calls that on the
 * network's thread, while the server is in the middle of a tick. Changing the world there breaks its lists.
 */
public interface PlayerLeaves {
    Event<PlayerLeaves> EVENT = EventFactory.createArrayBacked(PlayerLeaves.class, all -> (handler, server) -> {
        for (PlayerLeaves one : all) {
            one.leaves(handler, server);
        }
    });

    /** Always on the server's thread. */
    void leaves(ServerGamePacketListenerImpl handler, MinecraftServer server);
}
