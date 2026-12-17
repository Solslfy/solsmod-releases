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
        fire(server, stack, mode, null);
    }

    /**
     * `from` is where the item was used. A link to the overworld, nether or end made in a world that's now a Solsmod
     * sub server (an imported world) points at that sub server's own overworld, nether or end.
     */
    public static void fire(MinecraftServer server, ItemStack stack, DetectorMode mode, net.minecraft.world.level.Level from) {
        List<GlobalPos> links = stack.get(ModComponents.LINKED_DETECTORS);
        if (links != null && !links.isEmpty()) {
            for (GlobalPos link : links) {
                ServerLevel level = server.getLevel(from == null ? link.dimension() : dev.stone.solsmod.sub.SubServers.mapIntoGroup(link.dimension(), from));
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
