package dev.stone.solsmod.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.stone.solsmod.sub.Vanish;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.trialspawner.PlayerDetector;
import net.minecraft.world.level.block.entity.trialspawner.TrialSpawnerStateData;
import net.minecraft.world.level.block.entity.vault.VaultSharedData;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;

/** Neither do trial spawners and vaults. */
@Mixin({TrialSpawnerStateData.class, VaultSharedData.class})
public abstract class VanishTrialMixin {
    @WrapOperation(method = {"tryDetectPlayers", "updateConnectedPlayersWithinRange"}, at = @At(value = "INVOKE",
        target = "Lnet/minecraft/world/level/block/entity/trialspawner/PlayerDetector;detect(Lnet/minecraft/server/level/ServerLevel;"
            + "Lnet/minecraft/world/level/block/entity/trialspawner/PlayerDetector$EntitySelector;Lnet/minecraft/core/BlockPos;DZ)Ljava/util/List;"))
    private List<UUID> solsmod$seenPlayers(PlayerDetector detector, ServerLevel level, PlayerDetector.EntitySelector from, BlockPos pos, double range,
        boolean inSight, Operation<List<UUID>> original) {
        return Vanish.seenIds(original.call(detector, level, from, pos, range, inSight));
    }
}
