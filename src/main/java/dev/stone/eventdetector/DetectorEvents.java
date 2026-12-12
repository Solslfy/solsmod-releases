package dev.stone.eventdetector;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;

public final class DetectorEvents {
    public static void fire(MinecraftServer server, ItemStack stack, DetectorMode mode) {
        List<GlobalPos> links = stack.get(ModComponents.LINKED_DETECTORS);
        if (links != null && !links.isEmpty()) {
            for (GlobalPos link : links) {
                ServerLevel level = server.getLevel(link.dimension());
                BlockPos pos = link.pos();
                if (level != null && level.isLoaded(pos)) {
                    BlockState state = level.getBlockState(pos);
                    if (state.getBlock() instanceof EventDetectorBlock && state.getValue(EventDetectorBlock.MODE) == mode) {
                        EventDetectorBlock.activate(level, pos, state);
                    }
                }
            }
        }
    }

    public static boolean isLinked(ItemStack stack) {
        List<GlobalPos> links = stack.get(ModComponents.LINKED_DETECTORS);
        return links != null && !links.isEmpty();
    }

    private DetectorEvents() {
    }
}
