package dev.stone.solsmod.galaxy;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoorHingeSide;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;

/** A planet with a little house to start in, near where people land. */
abstract class HomeShape extends PlanetShape {
    /** Everything that isn't plain ground, relative to the planet's middle: plants, water, the house. */
    final Long2ObjectOpenHashMap<BlockState> extras = new Long2ObjectOpenHashMap<>();
    private final Map<BlockPos, CompoundTag> chests = new HashMap<>();
    /** What the ground is made of where the house stands. */
    BlockState ground;
    int houseX;
    int houseY;

    /** The ground's height in this column, relative to the planet's middle. */
    abstract int topOf(int x, int z);

    final void put(int x, int y, int z, BlockState s) {
        this.extras.put(BlockPos.asLong(x, y, z), s);
    }

    /** The plain house of before 1.97.1, which planets that already had one keep. */
    final void house(PlanetType type) {
        BlockState planks = PlanetType.block(type.wood + "_planks");
        BlockState log = PlanetType.block(type.wood + "_log");
        BlockState stairs = PlanetType.block(type.wood + "_stairs");
        BlockState pane = PlanetType.block("glass_pane");
        int f = this.houseY;
        for (int x = -3; x <= 3; x++) {
            for (int z = -3; z <= 3; z++) {
                boolean corner = Math.abs(x) == 3 && Math.abs(z) == 3;
                boolean wall = Math.abs(x) == 3 || Math.abs(z) == 3;
                this.home(x, f, z, corner ? log : planks);
                for (int y = 1; wall && y <= 3; y++) {
                    this.home(x, f + y, z, corner ? log : planks);
                }
                if (Math.abs(x) == 3) {
                    for (int y = 4; y <= 6 - Math.abs(z); y++) {
                        this.home(x, f + y, z, planks); // the gable
                    }
                }
            }
        }
        for (int x = -4; x <= 4; x++) {
            for (int i = 0; i < 4; i++) {
                this.home(x, f + 3 + i, i - 4, stairs.setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.SOUTH));
                this.home(x, f + 3 + i, 4 - i, stairs.setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH));
            }
            this.home(x, f + 7, 0, planks);
        }
        for (int i = -1; i <= 1; i++) {
            BlockState along = pane.setValue(BlockStateProperties.EAST, true).setValue(BlockStateProperties.WEST, true);
            this.home(i, f + 2, -3, along);
            this.home(i, f + 2, 3, along);
            this.home(3, f + 2, i, pane.setValue(BlockStateProperties.NORTH, true).setValue(BlockStateProperties.SOUTH, true));
        }
        BlockState door = PlanetType.block(type.wood + "_door").setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.EAST).setValue(BlockStateProperties.DOOR_HINGE, DoorHingeSide.LEFT);
        this.home(-3, f + 1, 0, door.setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.LOWER));
        this.home(-3, f + 2, 0, door.setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.UPPER));
        BlockState torch = Blocks.WALL_TORCH.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.WEST);
        this.home(-4, f + 2, -1, torch);
        this.home(-4, f + 2, 1, torch);
        this.home(0, f + 6, 0, Blocks.LANTERN.defaultBlockState().setValue(BlockStateProperties.HANGING, true));
        BlockState bed = PlanetType.block("red_bed").setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.EAST);
        this.home(1, f + 1, -2, bed.setValue(BlockStateProperties.BED_PART, BedPart.FOOT));
        this.home(2, f + 1, -2, bed.setValue(BlockStateProperties.BED_PART, BedPart.HEAD));
        this.home(2, f + 1, 0, Blocks.CRAFTING_TABLE.defaultBlockState());
        this.home(2, f + 1, 1, Blocks.FURNACE.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.WEST));
        this.home(2, f + 1, 2, Blocks.CHEST.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.WEST));
        this.fill(f, type);
    }

    /** What a cottage is built of: its walls, the beams in its corners, its roof (stairs, slab and full block) and the stone under it. */
    private record Style(String wall, String beam, String roof, String ridge, String stone) {
        static Style of(PlanetType type) {
            return switch (type) {
                case TERRA -> new Style("oak_planks", "stripped_oak_log", "dark_oak", "dark_oak_planks", "cobblestone");
                case FOREST -> new Style("birch_planks", "dark_oak_log", "dark_oak", "dark_oak_planks", "stone_bricks");
                case TAIGA -> new Style("spruce_planks", "spruce_log", "deepslate_tile", "deepslate_tiles", "cobblestone");
                case ICE -> new Style("spruce_planks", "stripped_spruce_log", "dark_prismarine", "dark_prismarine", "stone_bricks");
                case DESERT -> new Style("smooth_sandstone", "stripped_acacia_log", "acacia", "acacia_planks", "cut_sandstone");
                case SAVANNA -> new Style("acacia_planks", "acacia_log", "spruce", "spruce_planks", "cobblestone");
                case JUNGLE -> new Style("jungle_planks", "stripped_jungle_log", "mangrove", "mangrove_planks", "mossy_cobblestone");
                case BLOSSOM -> new Style("white_terracotta", "cherry_log", "cherry", "cherry_planks", "stone_bricks");
            };
        }
    }

    /**
     * A cottage with a porch, a chimney that smokes and a path to where people land. Inside: a bed, a furnace, a workbench and
     * a chest. Nothing gets updated when a planet is made, so panes are told here what they join.
     */
    final void cottage(PlanetType type) {
        Style style = Style.of(type);
        BlockState wall = PlanetType.block(style.wall);
        BlockState beam = PlanetType.block(style.beam);
        BlockState stone = PlanetType.block(style.stone);
        BlockState floor = PlanetType.block(type.wood + "_planks");
        BlockState stairs = PlanetType.block(style.roof + "_stairs");
        BlockState slab = PlanetType.block(style.roof + "_slab");
        BlockState ridge = PlanetType.block(style.ridge);
        BlockState fence = PlanetType.block(type.wood + "_fence");
        BlockState hedge = PlanetType.block(type.wood + "_leaves").setValue(BlockStateProperties.PERSISTENT, true);
        BlockState shutter = PlanetType.block(type.wood + "_trapdoor").setValue(BlockStateProperties.OPEN, true);
        BlockState pane = PlanetType.block("glass_pane");
        BlockState front = pane.setValue(BlockStateProperties.NORTH, true).setValue(BlockStateProperties.SOUTH, true);
        BlockState side = pane.setValue(BlockStateProperties.EAST, true).setValue(BlockStateProperties.WEST, true);
        int f = this.houseY;

        // the floor on a stone footing, then the walls with a beam in every corner
        for (int x = -3; x <= 3; x++) {
            for (int z = -3; z <= 3; z++) {
                boolean outer = Math.abs(x) == 3 || Math.abs(z) == 3;
                boolean corner = Math.abs(x) == 3 && Math.abs(z) == 3;
                this.home(x, f, z, outer ? stone : floor);
                for (int y = 1; outer && y <= 4; y++) {
                    this.home(x, f + y, z, corner ? beam : y == 1 ? stone : wall);
                }
                if (Math.abs(x) == 3) {
                    for (int y = 5; y <= 7 - Math.abs(z); y++) {
                        this.home(x, f + y, z, wall); // the gable
                    }
                }
            }
        }
        // the roof, over the walls by one block all round
        for (int x = -4; x <= 4; x++) {
            for (int i = 0; i < 4; i++) {
                this.home(x, f + 4 + i, i - 4, stairs.setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.SOUTH));
                this.home(x, f + 4 + i, 4 - i, stairs.setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH));
            }
            this.home(x, f + 8, 0, ridge);
        }
        // windows: three wide and two high with shutters and a hedge on both sides, small ones front and back and one up in the front gable
        for (int z : new int[] {-3, 3}) {
            Direction out = z < 0 ? Direction.NORTH : Direction.SOUTH;
            for (int x = -1; x <= 1; x++) {
                this.home(x, f + 2, z, side);
                this.home(x, f + 3, z, side);
                this.home(x, f, z + out.getStepZ(), this.ground);
                this.home(x, f + 1, z + out.getStepZ(), hedge);
            }
            for (int x : new int[] {-2, 2}) {
                this.home(x, f + 2, z + out.getStepZ(), shutter.setValue(BlockStateProperties.HORIZONTAL_FACING, out));
                this.home(x, f + 3, z + out.getStepZ(), shutter.setValue(BlockStateProperties.HORIZONTAL_FACING, out));
            }
        }
        for (int x : new int[] {-3, 3}) {
            this.home(x, f + 2, -2, front);
            this.home(x, f + 2, 2, front);
        }
        this.home(-3, f + 6, 0, front); // only in the front gable: the chimney is against the back one
        // the porch
        for (int z = -2; z <= 2; z++) {
            for (int x = -5; x <= -4; x++) {
                this.home(x, f, z, floor);
                this.home(x, f + 3, z, slab);
            }
        }
        for (int z : new int[] {-2, 2}) {
            this.home(-5, f + 1, z, fence);
            this.home(-5, f + 2, z, fence);
            this.home(-4, f + 2, z, Blocks.LANTERN.defaultBlockState().setValue(BlockStateProperties.HANGING, true));
        }
        // the chimney at the back, wider at the bottom, with a fire on top for the smoke
        for (int y = 1; y <= 9; y++) {
            this.home(4, f + y, 0, stone);
        }
        for (int z = -1; z <= 1; z++) {
            this.home(4, f, z, stone);
            this.home(4, f + 1, z, stone);
        }
        this.home(4, f + 10, 0, Blocks.CAMPFIRE.defaultBlockState());

        BlockState door = PlanetType.block(type.wood + "_door").setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.EAST).setValue(BlockStateProperties.DOOR_HINGE, DoorHingeSide.LEFT);
        this.home(-3, f + 1, 0, door.setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.LOWER));
        this.home(-3, f + 2, 0, door.setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.UPPER));
        BlockState torch = Blocks.WALL_TORCH.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.WEST);
        this.home(-4, f + 2, -1, torch);
        this.home(-4, f + 2, 1, torch);

        // inside: a beam with a lantern under it, a rug, the bed, and along the back what they work with
        for (int z = -2; z <= 2; z++) {
            this.home(0, f + 4, z, beam.setValue(BlockStateProperties.AXIS, Direction.Axis.Z));
        }
        this.home(0, f + 3, 0, Blocks.LANTERN.defaultBlockState().setValue(BlockStateProperties.HANGING, true));
        BlockState rug = PlanetType.block("red_carpet");
        for (int x = -2; x <= 0; x++) {
            for (int z = -1; z <= 0; z++) {
                this.home(x, f + 1, z, rug);
            }
        }
        BlockState bed = PlanetType.block("red_bed").setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.EAST);
        this.home(1, f + 1, -2, bed.setValue(BlockStateProperties.BED_PART, BedPart.FOOT));
        this.home(2, f + 1, -2, bed.setValue(BlockStateProperties.BED_PART, BedPart.HEAD));
        this.home(2, f + 1, 0, Blocks.FURNACE.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.WEST));
        this.home(2, f + 1, 1, Blocks.CRAFTING_TABLE.defaultBlockState());
        this.home(2, f + 1, 2, Blocks.CHEST.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.WEST));
        this.home(-2, f + 1, 2, Blocks.BOOKSHELF.defaultBlockState());
        this.home(-2, f + 2, 2, Blocks.POTTED_POPPY.defaultBlockState());
        this.fill(f, type);

        // the path to where people land, following the ground
        BlockState path = PlanetType.block(type == PlanetType.DESERT ? "smooth_sandstone" : "dirt_path");
        for (int x = this.houseX - 6; x >= this.houseX - 10; x--) {
            int top = this.topOf(x, 0);
            this.extras.remove(BlockPos.asLong(x, top + 1, 0)); // grass or a flower that grew there
            this.put(x, top, 0, path);
        }
    }

    /** What's in the chest that stands here. */
    final void chest(BlockPos at, Object... things) {
        CompoundTag chest = new CompoundTag();
        chest.putString("id", "minecraft:chest");
        chest.put("Items", items(things));
        this.chests.put(at, chest);
    }

    /** The starter things in the chest. */
    private void fill(int f, PlanetType type) {
        this.chest(new BlockPos(this.houseX + 2, f + 1, 2),
            "bread", 16, "apple", 8, "carrot", 6, "potato", 6, type.wood + "_sapling", 6, "bone_meal", 16, "torch", 32, "bucket", 1, "sand", 32, "leather", 8, "stone_sword", 1);
    }

    private void home(int x, int y, int z, BlockState s) {
        this.put(this.houseX + x, y, z, s);
    }

    private static ListTag items(Object... idsAndCounts) {
        ListTag list = new ListTag();
        for (int i = 0; i < idsAndCounts.length; i += 2) {
            CompoundTag t = new CompoundTag();
            t.putByte("Slot", (byte) (i / 2));
            t.putString("id", "minecraft:" + idsAndCounts[i]);
            t.putInt("count", (Integer) idsAndCounts[i + 1]);
            list.add(t);
        }
        return list;
    }

    @Override
    CompoundTag inside(BlockPos relative) {
        CompoundTag t = this.chests.get(relative);
        return t == null ? null : t.copy();
    }
}
