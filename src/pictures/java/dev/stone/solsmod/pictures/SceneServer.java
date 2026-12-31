package dev.stone.solsmod.pictures;

import dev.stone.solsmod.SolsMod;
import dev.stone.solsmod.copycat.CopycatPanelBlock;
import dev.stone.solsmod.copycat.CopycatPanelBlockEntity;
import dev.stone.solsmod.copycat.CopycatTrapdoorBlockEntity;
import java.util.List;
import net.fabricmc.api.DedicatedServerModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.block.state.properties.StairsShape;

/** The world the pictures are taken in: every kind of copycat, of all sorts of blocks. */
public class SceneServer implements DedicatedServerModInitializer {
    /** Each picture's blocks: copycats of these stand next to each other. "air" copies nothing. */
    static final List<List<String>> SETS = List.of(
        List.of("stone_bricks", "oak_planks", "obsidian"), List.of("glass", "oak_log", "grass_block"),
        List.of("oak_leaves", "cherry_leaves", "air"), List.of("red_stained_glass", "crafting_table", "bookshelf"));
    static final int APART = 20;
    private static final int GROUND = -60;

    @Override
    public void onInitializeServer() {
        dev.stone.solsmod.galaxy.CrackerScene.register();
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents.END_SERVER_TICK.register(s -> dev.stone.solsmod.galaxy.CrackerScene.tick());
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            command(server, "time set 5000");
            command(server, "gamerule minecraft:advance_time false");
            command(server, "gamerule minecraft:spawn_mobs false");
            dev.stone.solsmod.galaxy.CrackerScene.start(server);
            SolsMod.LOGGER.info("PICTURES ready");
        });
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> server.execute(() ->
            command(server, "op " + handler.player.getScoreboardName())));
    }

    private static void command(MinecraftServer server, String command) {
        server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), command);
    }

    private static void put(ServerLevel level, BlockPos pos, BlockState state, BlockState copy) {
        level.setBlock(pos, state, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        if (level.getBlockEntity(pos) instanceof CopycatTrapdoorBlockEntity be && !copy.isAir()) {
            be.setCopied(copy);
            level.sendBlockUpdated(pos, state, state, 3);
        }
    }

    private static void panel(ServerLevel level, BlockPos pos, BlockState copy, Direction... sides) {
        BlockState state = SolsMod.COPYCAT_PANEL.defaultBlockState();
        for (Direction d : Direction.values()) {
            boolean on = List.of(sides).contains(d);
            state = state.setValue(CopycatPanelBlock.SIDE.get(d), on).setValue(CopycatPanelBlock.COPIED.get(d), on && !copy.isAir());
        }
        level.setBlock(pos, state, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        if (level.getBlockEntity(pos) instanceof CopycatPanelBlockEntity be && !copy.isAir()) {
            for (Direction d : sides) {
                be.setCopied(d, copy);
            }
            level.sendBlockUpdated(pos, state, state, 3);
        }
    }

    private static BlockState stairs(Direction d, Half half, StairsShape shape) {
        return SolsMod.COPYCAT_STAIRS.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, d)
            .setValue(BlockStateProperties.HALF, half).setValue(BlockStateProperties.STAIRS_SHAPE, shape);
    }

    private static BlockState door(Direction d, Half half, boolean open) {
        return SolsMod.COPYCAT_TRAPDOOR.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, d)
            .setValue(BlockStateProperties.HALF, half).setValue(BlockStateProperties.OPEN, open);
    }

    private static void build(ServerLevel level, List<String> blocks, int z) {
        for (int i = 0; i < blocks.size(); i++) {
            BlockState copy = BuiltInRegistries.BLOCK.getValue(Identifier.withDefaultNamespace(blocks.get(i))).defaultBlockState();
            BlockState full = copy.isAir() ? Blocks.STONE.defaultBlockState() : copy;
            BlockPos at = new BlockPos(i * 4, GROUND, z);
            // a flight of stairs with a corner, up to a wall of the block itself with stairs under its top
            put(level, at, stairs(Direction.NORTH, Half.BOTTOM, StairsShape.STRAIGHT), copy);
            put(level, at.east(), stairs(Direction.NORTH, Half.BOTTOM, StairsShape.STRAIGHT), copy);
            put(level, at.east(2), stairs(Direction.NORTH, Half.BOTTOM, StairsShape.OUTER_LEFT), copy);
            put(level, at.offset(2, 0, -1), stairs(Direction.WEST, Half.BOTTOM, StairsShape.STRAIGHT), copy);
            for (int x = 0; x < 3; x++) {
                for (int y = 0; y < 4; y++) {
                    put(level, at.offset(x, y, -2), full, copy);
                }
                put(level, at.offset(x, 3, -1), stairs(Direction.NORTH, Half.TOP, x == 2 ? StairsShape.OUTER_LEFT : StairsShape.STRAIGHT), copy);
            }
            for (int x = 0; x < 2; x++) {
                put(level, at.offset(x, 0, -1), full, copy);
                put(level, at.offset(x, 1, -1), stairs(Direction.NORTH, Half.BOTTOM, StairsShape.STRAIGHT), copy);
            }
            // trapdoors: closed low, closed high, open
            put(level, at.offset(0, 0, 2), door(Direction.NORTH, Half.BOTTOM, false), copy);
            put(level, at.offset(1, 0, 2), door(Direction.NORTH, Half.TOP, false), copy);
            put(level, at.offset(2, 0, 2), door(Direction.NORTH, Half.BOTTOM, true), copy);
            // and on the back of the wall: open against it, and stairs that face it
            put(level, at.offset(0, 1, -3), door(Direction.NORTH, Half.BOTTOM, true), copy);
            put(level, at.offset(2, 1, -3), stairs(Direction.SOUTH, Half.TOP, StairsShape.STRAIGHT), copy);
            put(level, at.offset(2, 0, -3), stairs(Direction.SOUTH, Half.BOTTOM, StairsShape.INNER_LEFT), copy);
            // panels: floor, one wall, floor with two walls
            panel(level, at.offset(0, 0, 4), copy, Direction.DOWN);
            panel(level, at.offset(1, 0, 4), copy, Direction.NORTH);
            panel(level, at.offset(2, 0, 4), copy, Direction.DOWN, Direction.NORTH, Direction.EAST);
        }
    }
}
