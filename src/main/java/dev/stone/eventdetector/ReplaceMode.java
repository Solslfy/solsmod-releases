package dev.stone.eventdetector;

import dev.stone.eventdetector.net.Payloads;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.Containers;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;

public final class ReplaceMode {
    private static final Set<UUID> ENABLED = new HashSet<>();
    public static volatile boolean clientEnabled = false;

    public static boolean toggle(ServerPlayer player) {
        boolean on = !ENABLED.remove(player.getUUID());
        if (on) {
            ENABLED.add(player.getUUID());
        }

        sync(player);
        return on;
    }

    public static void sync(ServerPlayer player) {
        if (ServerPlayNetworking.canSend(player, Payloads.ReplaceModeSync.TYPE)) {
            ServerPlayNetworking.send(player, new Payloads.ReplaceModeSync(ENABLED.contains(player.getUUID())));
        }
    }

    public static InteractionResult onUseBlock(Player player, Level level, InteractionHand hand, BlockHitResult hit) {
        ItemStack stack = player.getItemInHand(hand);
        if (!(stack.getItem() instanceof BlockItem blockItem && !player.isSpectator())) {
            return InteractionResult.PASS;
        } else if (level.isClientSide()) {
            return (InteractionResult)(clientEnabled ? InteractionResult.SUCCESS : InteractionResult.PASS);
        } else if (!(player instanceof ServerPlayer serverPlayer && ENABLED.contains(player.getUUID()))) {
            return InteractionResult.PASS;
        } else if (!EventDetectorMod.isOp(serverPlayer)) {
            ENABLED.remove(player.getUUID());
            sync(serverPlayer);
            return InteractionResult.PASS;
        } else {
            BlockPos pos = hit.getBlockPos();
            BlockState old = level.getBlockState(pos);
            if (!old.isAir() && level.mayInteract(player, pos)) {
                if (level.getBlockEntity(pos) instanceof Container container) {
                    Containers.dropContents(level, pos, container);
                    container.clearContent();
                }

                level.setBlock(pos, Blocks.AIR.defaultBlockState(), 306);
                BlockHitResult target = new BlockHitResult(hit.getLocation(), hit.getDirection(), pos, false);
                InteractionResult result = blockItem.place(new BlockPlaceContext(player, hand, stack, target));
                if (!result.consumesAction()) {
                    level.setBlock(pos, old, 3);
                    return InteractionResult.FAIL;
                } else {
                    return result;
                }
            } else {
                return InteractionResult.PASS;
            }
        }
    }

    public static void clearAll() {
        ENABLED.clear();
    }

    private ReplaceMode() {
    }
}
