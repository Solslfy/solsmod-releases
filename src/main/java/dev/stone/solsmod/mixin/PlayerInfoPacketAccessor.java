package dev.stone.solsmod.mixin;

import java.util.List;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket.Entry;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Mutable;
import org.spongepowered.asm.mixin.gen.Accessor;

@Mixin({ClientboundPlayerInfoUpdatePacket.class})
public interface PlayerInfoPacketAccessor {
    @Mutable
    @Accessor("entries")
    void solsmod$setEntries(List<Entry> var1);
}
