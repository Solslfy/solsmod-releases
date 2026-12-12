package dev.stone.solsmod.assistant;

import com.mojang.authlib.GameProfile;
import dev.stone.solsmod.mixin.ConnectionAccessor;
import io.netty.channel.ChannelFutureListener;
import io.netty.channel.embedded.EmbeddedChannel;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

public class AssistantPlayer extends ServerPlayer {
    public AssistantPlayer(MinecraftServer server, ServerLevel level, GameProfile profile) {
        super(server, level, profile, ClientInformation.createDefault());
    }

    @Override
    public void tick() {
        super.tick();
        this.doTick();
    }

    public static class FakeConnection extends net.minecraft.network.Connection {
        public FakeConnection() {
            super(PacketFlow.SERVERBOUND);
            ((ConnectionAccessor)this).solsmod$setChannel(new EmbeddedChannel());
        }

        @Override
        public boolean isConnected() {
            return true;
        }

        @Override
        public void send(Packet<?> packet, ChannelFutureListener listener) {
        }

        @Override
        public void send(Packet<?> packet, ChannelFutureListener listener, boolean flush) {
        }
    }
}
