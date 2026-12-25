package dev.stone.solsmod.mixin;

import dev.stone.solsmod.SolsPolymer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.world.item.BlockItem;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Clicking a Solsmod block that opens or changes something: to a player without Solsmod it's a plain block, so their game
 * thinks they placed the block they hold and shows one less. Nothing changed for the server, so it would stay like that.
 */
@Mixin(ServerGamePacketListenerImpl.class)
public abstract class StandInClickMixin {
    @Shadow
    public ServerPlayer player;

    @Inject(method = "handleUseItemOn", at = @At("RETURN"))
    private void solsmod$showItemsAgain(ServerboundUseItemOnPacket packet, CallbackInfo ci) {
        if (!SolsPolymer.seesStandIns(this.player) || this.player.hasInfiniteMaterials() || !(this.player.getItemInHand(packet.getHand()).getItem() instanceof BlockItem)) {
            return;
        }
        var pos = packet.getHitResult().getBlockPos();
        if (this.player.level().isLoaded(pos) && SolsPolymer.isOurs(BuiltInRegistries.BLOCK.getKey(this.player.level().getBlockState(pos).getBlock()))) {
            this.player.containerMenu.sendAllDataToRemote();
        }
    }
}
