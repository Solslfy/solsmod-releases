package dev.stone.solsmod.mixin;

import io.netty.channel.Channel;
import net.minecraft.network.Connection;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin({Connection.class})
public interface ConnectionAccessor {
    @Accessor("channel")
    void solsmod$setChannel(Channel var1);
}
