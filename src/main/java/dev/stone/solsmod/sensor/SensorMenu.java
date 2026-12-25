package dev.stone.solsmod.sensor;

import dev.stone.solsmod.ClickMenu;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/** The Block Sensor's settings as a chest menu, for players without Solsmod: the side it watches, its list, what it detects and the piston lock. */
final class SensorMenu {
    private static final List<Direction> SIDES = List.of(Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST, Direction.UP, Direction.DOWN);
    private static final String[] DETECTS = {"any block", "only the blocks on the list", "blocks that aren't on the list"};

    static void open(ServerPlayer player, BlockPos pos) {
        ServerLevel level = player.level();
        ClickMenu.open(player, "Block Sensor", 3,
            () -> level.getBlockState(pos).getBlock() instanceof BlockSensorBlock && player.level() == level && player.isWithinBlockInteractionRange(pos, 2.0), menu -> {
                BlockState state = level.getBlockState(pos);
                if (!(level.getBlockEntity(pos) instanceof BlockSensorBlockEntity be)) {
                    return;
                }
                for (int i = 0; i < SIDES.size(); i++) {
                    Direction d = SIDES.get(i);
                    boolean on = state.getValue(BlockSensorBlock.FACING) == d;
                    String name = d.getSerializedName().substring(0, 1).toUpperCase() + d.getSerializedName().substring(1);
                    menu.button(i, on ? Items.ENDER_EYE : Items.ENDER_PEARL, on ? "Watches: " + name : name, on ? ChatFormatting.GREEN : ChatFormatting.WHITE,
                        () -> BlockSensorBlock.setFacing(player, pos, d.get3DDataValue()), on ? "It looks at this side" : "Click to look at this side",
                        d == player.getDirection() ? "That's the way you're looking" : "Tip: or click a side with a goat horn");
                }
                List<Block> list = be.blocks();
                for (int i = 0; i < BlockSensorBlockEntity.MAX; i++) {
                    int at = i;
                    if (i < list.size()) {
                        menu.button(9 + i, icon(list.get(i)), list.get(i).getName().getString(), ChatFormatting.AQUA,
                            () -> BlockSensorBlock.filter(player, pos, 2, at), "Click to take it off the list");
                    }
                }
                if (list.isEmpty()) {
                    menu.button(13, Items.PAPER, "The list is empty", ChatFormatting.GRAY, () -> {}, "Click a block in your inventory to add it");
                }
                menu.button(18, be.mode() == BlockSensorBlockEntity.ANY ? Items.SLIME_BALL : Items.WRITABLE_BOOK, "Detects " + DETECTS[Math.clamp(be.mode(), 0, 2)], ChatFormatting.GOLD,
                    () -> BlockSensorBlock.filter(player, pos, 0, (be.mode() + 1) % 3), "Click to change");
                menu.button(20, Items.CHEST, "Add a block", ChatFormatting.GREEN, () -> {}, "Click it in your inventory below", "Up to " + BlockSensorBlockEntity.MAX + ", you keep the item");
                menu.button(22, Items.LAVA_BUCKET, "Clear the list", ChatFormatting.RED, () -> BlockSensorBlock.filter(player, pos, 3, 0), list.size() + " of " + BlockSensorBlockEntity.MAX + " blocks");
                boolean locked = state.getValue(BlockSensorBlock.LOCKED);
                menu.button(24, locked ? Items.OBSIDIAN : Items.PISTON, locked ? "Locked: pistons can't move it" : "Pistons can move it", ChatFormatting.GOLD,
                    () -> BlockSensorBlock.filter(player, pos, 5, 0), locked ? "Click to unlock" : "Click to lock it");
                menu.closeButton(26);
                menu.yours(stack -> add(player, pos, be, stack));
            });
    }

    private static void add(ServerPlayer player, BlockPos pos, BlockSensorBlockEntity be, ItemStack stack) {
        Block block = BlockSensorBlock.listed(stack);
        String problem = block == null ? "That isn't a block (water and lava buckets work too)" : be.blocks().contains(block) ? "That block is already on the list" : null;
        if (problem != null) {
            player.sendOverlayMessage(Component.literal(problem).withStyle(ChatFormatting.RED));
            return;
        }
        BlockSensorBlock.filter(player, pos, 4, BuiltInRegistries.BLOCK.getId(block));
    }

    private static Item icon(Block block) {
        Item item = block == Blocks.WATER ? Items.WATER_BUCKET : block == Blocks.LAVA ? Items.LAVA_BUCKET : block.asItem();
        return item == Items.AIR ? Items.BARRIER : item;
    }

    private SensorMenu() {
    }
}
