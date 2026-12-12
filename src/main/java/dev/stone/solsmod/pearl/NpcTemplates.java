package dev.stone.solsmod.pearl;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.BlockPos.MutableBlockPos;
import net.minecraft.core.Direction.Axis;
import net.minecraft.core.Direction.Plane;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.level.block.state.properties.SlabType;

final class NpcTemplates {
    static final String[] WOODS = new String[]{"oak", "spruce", "birch", "jungle", "acacia", "dark_oak", "mangrove", "cherry", "pale_oak", "crimson", "warped"};
    static final String[] STONES = new String[]{
        "stone_bricks",
        "cobblestone",
        "deepslate_bricks",
        "polished_blackstone_bricks",
        "bricks",
        "sandstone",
        "mud_bricks",
        "nether_bricks",
        "end_stone_bricks",
        "tuff_bricks"
    };

    static BlockState block(String id) {
        return BuiltInRegistries.BLOCK.getOptional(Identifier.withDefaultNamespace(id)).map(Block::defaultBlockState).orElse(null);
    }

    private static int roll(int x, int y, int z) {
        long h = x * 3129871L ^ z * 116129781L ^ y * 9123L;
        h = h * h * 42317861L + h * 11L;
        return Math.floorMod(h >> 16, 100);
    }

    private static BlockState stone(String kind, int x, int y, int z) {
        int r = roll(x, y, z);

        String alt = switch (kind) {
            case "stone_bricks" -> r < 12 ? "mossy_stone_bricks" : (r < 22 ? "cracked_stone_bricks" : null);
            case "cobblestone" -> r < 18 ? "mossy_cobblestone" : null;
            case "deepslate_bricks" -> r < 15 ? "cracked_deepslate_bricks" : null;
            case "polished_blackstone_bricks" -> r < 15 ? "cracked_polished_blackstone_bricks" : null;
            case "nether_bricks" -> r < 12 ? "cracked_nether_bricks" : null;
            default -> null;
        };
        BlockState s = alt == null ? null : block(alt);
        return s != null ? s : block(kind);
    }

    private static BlockState with(BlockState s, Property<Direction> p, Direction d) {
        return s.hasProperty(p) ? s.setValue(p, d) : s;
    }

    static Direction sideToward(double px, double pz, double cx, double cz, double w, double d) {
        double dx = px - cx;
        double dz = pz - cz;
        return Math.abs(dx) / Math.max(1.0, w) > Math.abs(dz) / Math.max(1.0, d)
            ? (dx > 0.0 ? Direction.EAST : Direction.WEST)
            : (dz > 0.0 ? Direction.SOUTH : Direction.NORTH);
    }

    static String house(NpcTemplates.Shape b, BlockPos o, int w, int d, String wood, int floors, double px, double pz) {
        boolean nether = wood.equals("crimson") || wood.equals("warped");
        BlockState planks = block(wood + "_planks");
        BlockState log = block(wood + (nether ? "_stem" : "_log"));
        BlockState stairs = block(wood + "_stairs");
        BlockState slab = block(wood + "_slab");
        BlockState door = block(wood + "_door");
        BlockState trapdoor = block(wood + "_trapdoor");
        if (planks != null && log != null && stairs != null && slab != null && door != null) {
            int x0 = o.getX();
            int y0 = o.getY();
            int z0 = o.getZ();
            int x1 = x0 + w - 1;
            int z1 = z0 + d - 1;
            int h = 4 * floors;
            Direction side = sideToward(px, pz, (x0 + x1) / 2.0, (z0 + z1) / 2.0, w, d);
            int dx = side == Direction.EAST ? x1 : (side == Direction.WEST ? x0 : (x0 + x1) / 2);
            int dz = side == Direction.SOUTH ? z1 : (side == Direction.NORTH ? z0 : (z0 + z1) / 2);
            BlockPos doorPos = new BlockPos(dx, y0 + 1, dz);
            BlockState glass = Blocks.GLASS_PANE.defaultBlockState();
            BlockPos ladder = new BlockPos(x0 + 1, 0, z1 - 1);
            if (ladder.getX() == dx && Math.abs(ladder.getZ() - dz) <= 1) {
                ladder = new BlockPos(x1 - 1, 0, z1 - 1);
            }

            for (int x = x0; x <= x1; x++) {
                for (int z = z0; z <= z1; z++) {
                    boolean edge = x == x0 || x == x1 || z == z0 || z == z1;
                    boolean corner = (x == x0 || x == x1) && (z == z0 || z == z1);
                    b.set(x, y0, z, edge ? stone("cobblestone", x, y0, z) : planks);

                    for (int y = y0 + 1; y <= y0 + h; y++) {
                        int level = (y - y0 - 1) / 4;
                        int inFloor = (y - y0 - 1) % 4;
                        if (!edge) {
                            boolean ceiling = inFloor == 3 && level < floors - 1;
                            b.set(x, y, z, ceiling ? planks : Blocks.AIR.defaultBlockState());
                        } else if (corner) {
                            b.set(x, y, z, log);
                        } else if (inFloor == 3) {
                            b.set(
                                x,
                                y,
                                z,
                                !log.hasProperty(BlockStateProperties.AXIS)
                                    ? log
                                    : log.setValue(BlockStateProperties.AXIS, z != z0 && z != z1 ? Axis.Z : Axis.X)
                            );
                        } else {
                            int along = x != x0 && x != x1 ? x - x0 : z - z0;
                            int len = x != x0 && x != x1 ? w : d;
                            boolean nearDoor = level == 0 && Math.abs(x - dx) + Math.abs(z - dz) <= 1;
                            boolean window = (inFloor == 1 || inFloor == 2) && along >= 2 && along <= len - 3 && along % 2 == 0 && !nearDoor;
                            b.set(x, y, z, window ? glass : planks);
                        }
                    }
                }
            }

            for (int yx = y0 + 1; yx < y0 + h; yx++) {
                b.set(ladder.getX(), yx, ladder.getZ(), Blocks.LADDER.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH));
            }

            BlockState lower = door.setValue(BlockStateProperties.HORIZONTAL_FACING, side.getOpposite())
                .setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.LOWER);
            b.set(doorPos, lower);
            b.set(doorPos.above(), lower.setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.UPPER));
            Direction cw = side.getClockWise();
            b.set(doorPos.relative(side).relative(cw).above(), Blocks.WALL_TORCH.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, side));
            b.set(
                doorPos.relative(side).relative(cw.getOpposite()).above(),
                Blocks.WALL_TORCH.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, side)
            );

            for (int i = 1; i <= 3; i++) {
                b.set(doorPos.below().relative(side, i), Blocks.DIRT_PATH.defaultBlockState());
            }

            int top = y0 + h;
            boolean alongX = w >= d;
            int a0 = alongX ? z0 : x0;
            int a1 = alongX ? z1 : x1;
            int b0 = (alongX ? x0 : z0) - 1;
            int b1 = (alongX ? x1 : z1) + 1;
            Direction up1 = alongX ? Direction.SOUTH : Direction.EAST;
            int k = 0;

            while (true) {
                int lo = a0 - 1 + k;
                int hi = a1 + 1 - k;
                int yx = top + 1 + k;
                if (lo > hi) {
                    k = y0 + 1;
                    b.set(x1 - 1, k, z0 + 1, Blocks.CRAFTING_TABLE.defaultBlockState());
                    b.set(x1 - 2, k, z0 + 1, with(Blocks.FURNACE.defaultBlockState(), BlockStateProperties.HORIZONTAL_FACING, Direction.SOUTH));
                    b.set(x0 + 1, k, z0 + 1, with(Blocks.CHEST.defaultBlockState(), BlockStateProperties.HORIZONTAL_FACING, Direction.SOUTH));
                    if (d >= 6 && w >= 6 && block("red_bed") != null) {
                        BlockState bed = block("red_bed").setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.SOUTH);
                        hi = ladder.getX() == x1 - 1 ? x1 - 2 : x1 - 1;
                        b.set(hi, k, z1 - 2, bed.setValue(BlockStateProperties.BED_PART, BedPart.FOOT));
                        b.set(hi, k, z1 - 1, bed.setValue(BlockStateProperties.BED_PART, BedPart.HEAD));
                    }

                    b.set((x0 + x1) / 2, k + 2, (z0 + z1) / 2, Blocks.LANTERN.defaultBlockState().setValue(BlockStateProperties.HANGING, true));

                    for (int f = 1; f < floors; f++) {
                        hi = y0 + 1 + 4 * f;

                        for (int x = x0 + 2; x <= x1 - 2; x++) {
                            b.set(x, hi, z0 + 1, Blocks.BOOKSHELF.defaultBlockState());
                        }

                        b.set(x1 - 1, hi, z1 - 1, with(Blocks.CHEST.defaultBlockState(), BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH));
                        b.set((x0 + x1) / 2, hi + 2, (z0 + z1) / 2, Blocks.LANTERN.defaultBlockState().setValue(BlockStateProperties.HANGING, true));
                    }

                    return null;
                }

                for (int c = b0; c <= b1; c++) {
                    if (lo == hi) {
                        b.set(alongX ? new BlockPos(c, yx, lo) : new BlockPos(lo, yx, c), slab);
                    } else {
                        b.set(alongX ? new BlockPos(c, yx, lo) : new BlockPos(lo, yx, c), stairs.setValue(BlockStateProperties.HORIZONTAL_FACING, up1));
                        b.set(
                            alongX ? new BlockPos(c, yx, hi) : new BlockPos(hi, yx, c),
                            stairs.setValue(BlockStateProperties.HORIZONTAL_FACING, up1.getOpposite())
                        );
                    }
                }

                for (int a = lo + 1; a <= hi - 1; a++) {
                    for (int e : new int[]{b0 + 1, b1 - 1}) {
                        BlockPos g = alongX ? new BlockPos(e, yx, a) : new BlockPos(a, yx, e);
                        boolean gableWindow = k == 1 && Math.abs(a - (lo + hi) / 2) == 0 && hi - lo >= 4;
                        b.set(g, gableWindow ? glass : planks);
                    }
                }

                k++;
            }
        } else {
            return "Unknown wood. Use one of: " + String.join(", ", WOODS);
        }
    }

    static String tower(NpcTemplates.Shape b, BlockPos c, int r, int height, String kind, double px, double pz) {
        if (block(kind) == null) {
            return "Unknown stone. Use one of: " + String.join(", ", STONES);
        } else {
            int cx = c.getX();
            int y0 = c.getY();
            int cz = c.getZ();
            int top = y0 + height;
            Direction side = sideToward(px, pz, cx, cz, 1.0, 1.0);
            BlockPos doorAt = new BlockPos(cx, y0 + 1, cz).relative(side, r);
            BlockPos ladder = new BlockPos(cx, 0, cz).relative(side.getOpposite(), r - 1);
            Direction ladderFacing = side;

            for (int x = -r - 1; x <= r + 1; x++) {
                for (int z = -r - 1; z <= r + 1; z++) {
                    double dist = Math.sqrt(x * x + z * z);
                    int X = cx + x;
                    int Z = cz + z;
                    boolean inside = dist <= r - 0.5;
                    boolean wall = !inside && dist <= r + 0.5;
                    boolean rim = !inside && !wall && dist <= r + 1.5;
                    if (inside || wall) {
                        b.set(X, y0, Z, stone(kind, X, y0, Z));
                    }

                    for (int y = y0 + 1; y <= top; y++) {
                        if (wall) {
                            b.set(X, y, Z, stone(kind, X, y, Z));
                        } else if (inside) {
                            boolean floorLine = (y - y0) % 5 == 0;
                            boolean hole = X == ladder.getX() && Z == ladder.getZ();
                            b.set(X, y, Z, floorLine && !hole ? block(kind) : Blocks.AIR.defaultBlockState());
                        }
                    }

                    if (inside || wall || rim) {
                        boolean hole = X == ladder.getX() && Z == ladder.getZ();
                        b.set(X, top + 1, Z, hole ? Blocks.AIR.defaultBlockState() : stone(kind, X, top + 1, Z));
                    }

                    if (rim) {
                        double ang = Math.atan2(z, x);
                        int seg = (int)Math.floor((ang + Math.PI) / (Math.PI / Math.max(6, r * 3)));
                        if (seg % 2 == 0) {
                            b.set(X, top + 2, Z, stone(kind, X, top + 2, Z));
                        }
                    }
                }
            }

            for (int yx = y0 + 1; yx <= top + 1; yx++) {
                b.set(ladder.getX(), yx, ladder.getZ(), Blocks.LADDER.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, ladderFacing));
            }

            for (int yx = y0 + 2; yx < top; yx += 5) {
                for (Direction dd : Plane.HORIZONTAL) {
                    if (dd != side.getOpposite()) {
                        BlockPos sl = new BlockPos(cx, yx, cz).relative(dd, r);
                        if (dd != side || yx >= y0 + 4) {
                            b.set(sl, Blocks.AIR.defaultBlockState());
                            b.set(sl.above(), Blocks.AIR.defaultBlockState());
                        }
                    }
                }

                b.set(new BlockPos(cx, yx - 1, cz).relative(side.getClockWise(), r - 1), Blocks.LANTERN.defaultBlockState());
            }

            BlockState door = Blocks.SPRUCE_DOOR.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, side.getOpposite());
            b.set(doorAt, door.setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.LOWER));
            b.set(doorAt.above(), door.setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.UPPER));

            for (Direction ddx : Plane.HORIZONTAL) {
                BlockPos lp = new BlockPos(cx, top + 2, cz).relative(ddx, r + 1);
                if (b.blocks.containsKey(lp) && !b.blocks.get(lp).isAir()) {
                    b.set(lp.above(), Blocks.LANTERN.defaultBlockState());
                }
            }

            return null;
        }
    }

    static String wall(NpcTemplates.Shape b, BlockPos a, BlockPos e, int h, String kind, Level level) {
        if (block(kind) == null) {
            return "Unknown stone. Use one of: " + String.join(", ", STONES);
        } else {
            int dx = e.getX() - a.getX();
            int dz = e.getZ() - a.getZ();
            int n = Math.max(Math.abs(dx), Math.abs(dz));
            if (n > 160) {
                return "Too long (max 160 blocks per wall; build it in parts)";
            } else {
                boolean alongX = Math.abs(dx) >= Math.abs(dz);
                int y0 = a.getY();

                for (int i = 0; i <= n; i++) {
                    int x = a.getX() + (n == 0 ? 0 : Math.round((float)dx * i / n));
                    int z = a.getZ() + (n == 0 ? 0 : Math.round((float)dz * i / n));

                    for (int t = -1; t <= 1; t++) {
                        int X = alongX ? x : x + t;
                        int Z = alongX ? z + t : z;
                        int y = y0 - 1;

                        for (int k = 0; k < 8; k++) {
                            BlockPos q = new BlockPos(X, y, Z);
                            if (!level.getBlockState(q).canBeReplaced()) {
                                break;
                            }

                            b.set(q, stone(kind, X, y, Z));
                            y--;
                        }

                        for (int yx = y0; yx < y0 + h; yx++) {
                            b.set(X, yx, Z, stone(kind, X, yx, Z));
                        }

                        if (t != 0 && i % 2 == 0) {
                            b.set(X, y0 + h, Z, stone(kind, X, y0 + h, Z));
                        }

                        if (t != 0 && i % 8 == 4) {
                            b.set(X, y0 + h + 1, Z, Blocks.LANTERN.defaultBlockState());
                        }
                    }
                }

                return null;
            }
        }
    }

    static String farm(NpcTemplates.Shape b, BlockPos o, int w, int d, double px, double pz) {
        int x0 = o.getX();
        int y0 = o.getY();
        int z0 = o.getZ();
        int x1 = x0 + w - 1;
        int z1 = z0 + d - 1;
        Direction side = sideToward(px, pz, (x0 + x1) / 2.0, (z0 + z1) / 2.0, w, d);
        int gx = side == Direction.EAST ? x1 : (side == Direction.WEST ? x0 : (x0 + x1) / 2);
        int gz = side == Direction.SOUTH ? z1 : (side == Direction.NORTH ? z0 : (z0 + z1) / 2);
        BlockState[] crops = new BlockState[]{
            Blocks.WHEAT.defaultBlockState(), Blocks.CARROTS.defaultBlockState(), Blocks.POTATOES.defaultBlockState(), Blocks.BEETROOTS.defaultBlockState()
        };
        boolean rowsAlongX = w >= d;

        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
                boolean edge = x == x0 || x == x1 || z == z0 || z == z1;
                if (edge) {
                    b.set(x, y0, z, Blocks.DIRT.defaultBlockState());
                    boolean gate = x == gx && z == gz;
                    b.set(
                        x,
                        y0 + 1,
                        z,
                        gate
                            ? Blocks.OAK_FENCE_GATE.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, side)
                            : Blocks.OAK_FENCE.defaultBlockState()
                    );
                    boolean corner = (x == x0 || x == x1) && (z == z0 || z == z1);
                    if (corner) {
                        b.set(x, y0 + 2, z, Blocks.LANTERN.defaultBlockState());
                    }
                } else {
                    int across = rowsAlongX ? z - z0 : x - x0;
                    boolean water = across % 5 == 0 && across > 0 && across < (rowsAlongX ? d : w) - 1
                        || (rowsAlongX ? d : w) <= 7 && across == (rowsAlongX ? d : w) / 2;
                    if (water) {
                        b.set(x, y0, z, Blocks.WATER.defaultBlockState());
                        b.set(x, y0 + 1, z, Blocks.AIR.defaultBlockState());
                    } else {
                        b.set(x, y0, z, Blocks.FARMLAND.defaultBlockState());
                        b.set(x, y0 + 1, z, crops[across / 2 % crops.length]);
                    }
                }
            }
        }

        BlockPos in = new BlockPos(gx, y0 + 1, gz).relative(side.getOpposite()).relative(side.getClockWise());
        b.set(in, Blocks.COMPOSTER.defaultBlockState());
        b.set(in.below(), Blocks.DIRT.defaultBlockState());
        return null;
    }

    static String bridge(NpcTemplates.Shape b, BlockPos a, BlockPos e, String wood, Level level) {
        boolean nether = wood.equals("crimson") || wood.equals("warped");
        BlockState planks = block(wood + "_planks");
        BlockState log = block(wood + (nether ? "_stem" : "_log"));
        BlockState fence = block(wood + "_fence");
        if (planks != null && fence != null) {
            int dx = e.getX() - a.getX();
            int dz = e.getZ() - a.getZ();
            int n = Math.max(Math.abs(dx), Math.abs(dz));
            if (n > 200) {
                return "Too long (max 200 blocks)";
            } else {
                boolean alongX = Math.abs(dx) >= Math.abs(dz);
                int y = a.getY();

                for (int i = 0; i <= n; i++) {
                    int x = a.getX() + (n == 0 ? 0 : Math.round((float)dx * i / n));
                    int z = a.getZ() + (n == 0 ? 0 : Math.round((float)dz * i / n));

                    for (int t = -2; t <= 2; t++) {
                        int X = alongX ? x : x + t;
                        int Z = alongX ? z + t : z;
                        if (Math.abs(t) > 1) {
                            b.set(X, y, Z, planks);
                            b.set(X, y + 1, Z, fence);
                            if (i % 6 == 3) {
                                b.set(X, y + 2, Z, Blocks.LANTERN.defaultBlockState());
                            }

                            if (i % 8 == 0 && log != null) {
                                for (int k = 1; k <= 30; k++) {
                                    BlockPos q = new BlockPos(X, y - k, Z);
                                    BlockState st = level.getBlockState(q);
                                    if (!st.canBeReplaced() && st.getFluidState().isEmpty()) {
                                        break;
                                    }

                                    b.set(q, log);
                                }
                            }
                        } else {
                            b.set(X, y, Z, t == 0 && log != null ? log.setValue(BlockStateProperties.AXIS, alongX ? Axis.X : Axis.Z) : planks);
                            b.set(X, y + 1, Z, Blocks.AIR.defaultBlockState());
                            b.set(X, y + 2, Z, Blocks.AIR.defaultBlockState());
                        }
                    }
                }

                return null;
            }
        } else {
            return "Unknown wood. Use one of: " + String.join(", ", WOODS);
        }
    }

    static int groundY(Level level, int x, int y, int z) {
        MutableBlockPos m = new MutableBlockPos(x, y + 12, z);

        for (int i = 0; i < 36; i++) {
            BlockState st = level.getBlockState(m);
            if ((!st.canBeReplaced() || !st.getFluidState().isEmpty()) && !st.is(BlockTags.LEAVES) && !st.is(BlockTags.LOGS)) {
                return m.getY();
            }

            m.move(0, -1, 0);
        }

        return y;
    }

    private static BlockPos lerp(BlockPos a, BlockPos e, int i, int n) {
        return new BlockPos(
            a.getX() + (n == 0 ? 0 : Math.round((float)(e.getX() - a.getX()) * i / n)),
            a.getY(),
            a.getZ() + (n == 0 ? 0 : Math.round((float)(e.getZ() - a.getZ()) * i / n))
        );
    }

    static String stoneBridge(NpcTemplates.Shape b, BlockPos a, BlockPos e, String kind, Level level) {
        if (block(kind) == null) {
            return "Unknown stone. Use one of: " + String.join(", ", STONES);
        } else {
            String wallId = switch (kind) {
                case "stone_bricks" -> "stone_brick_wall";
                case "deepslate_bricks" -> "deepslate_brick_wall";
                case "polished_blackstone_bricks" -> "polished_blackstone_brick_wall";
                case "bricks" -> "brick_wall";
                case "mud_bricks" -> "mud_brick_wall";
                case "nether_bricks" -> "nether_brick_wall";
                case "end_stone_bricks" -> "end_stone_brick_wall";
                case "tuff_bricks" -> "tuff_brick_wall";
                case "sandstone" -> "sandstone_wall";
                default -> "cobblestone_wall";
            };
            BlockState rail = block(wallId) != null ? block(wallId) : Blocks.COBBLESTONE_WALL.defaultBlockState();
            int dx = e.getX() - a.getX();
            int dz = e.getZ() - a.getZ();
            int n = Math.max(Math.abs(dx), Math.abs(dz));
            if (n > 200) {
                return "Too long (max 200 blocks)";
            } else {
                boolean alongX = Math.abs(dx) >= Math.abs(dz);
                int rise = Math.max(1, Math.min(6, n / 7));

                for (int i = 0; i <= n; i++) {
                    BlockPos c = lerp(a, e, i, n);
                    int up = (int)Math.round(rise * Math.sin(Math.PI * i / Math.max(1, n)));
                    int y = a.getY() + up;

                    for (int t = -2; t <= 2; t++) {
                        int X = alongX ? c.getX() : c.getX() + t;
                        int Z = alongX ? c.getZ() + t : c.getZ();
                        b.set(X, y, Z, stone(kind, X, y, Z));
                        b.set(X, y - 1, Z, stone(kind, X, y - 1, Z));
                        if (Math.abs(t) == 2) {
                            b.set(X, y + 1, Z, rail);
                            if (i % 6 == 3) {
                                b.set(X, y + 2, Z, Blocks.LANTERN.defaultBlockState());
                            }
                        } else {
                            b.set(X, y + 1, Z, Blocks.AIR.defaultBlockState());
                            b.set(X, y + 2, Z, Blocks.AIR.defaultBlockState());
                        }

                        if (i <= 1 || i >= n - 1) {
                            for (int k = 2; k <= 24; k++) {
                                BlockPos q = new BlockPos(X, y - k, Z);
                                BlockState st = level.getBlockState(q);
                                if (!st.canBeReplaced() && st.getFluidState().isEmpty()) {
                                    break;
                                }

                                b.set(q, stone(kind, X, y - k, Z));
                            }
                        }
                    }
                }

                return null;
            }
        }
    }

    static String well(NpcTemplates.Shape b, BlockPos c) {
        int x = c.getX();
        int y = c.getY();
        int z = c.getZ();

        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                boolean rim = Math.abs(dx) == 2 || Math.abs(dz) == 2;
                if (rim) {
                    b.set(x + dx, y, z + dz, stone("cobblestone", x + dx, y, z + dz));
                    b.set(x + dx, y + 1, z + dz, stone("cobblestone", x + dx, y + 1, z + dz));
                } else {
                    for (int k = 0; k <= 3; k++) {
                        b.set(x + dx, y - k, z + dz, Blocks.WATER.defaultBlockState());
                    }

                    b.set(x + dx, y - 4, z + dz, Blocks.COBBLESTONE.defaultBlockState());
                    b.set(x + dx, y + 1, z + dz, Blocks.AIR.defaultBlockState());
                }

                if (Math.abs(dx) == 2 && Math.abs(dz) == 2) {
                    b.set(x + dx, y + 2, z + dz, Blocks.OAK_FENCE.defaultBlockState());
                    b.set(x + dx, y + 3, z + dz, Blocks.OAK_FENCE.defaultBlockState());
                }

                b.set(x + dx, y + 4, z + dz, Blocks.SPRUCE_SLAB.defaultBlockState());
            }
        }

        b.set(x, y + 5, z, Blocks.SPRUCE_PLANKS.defaultBlockState());
        b.set(x, y + 3, z, Blocks.LANTERN.defaultBlockState().setValue(BlockStateProperties.HANGING, true));
        return null;
    }

    static String fountain(NpcTemplates.Shape b, BlockPos c, int r, String kind) {
        if (block(kind) == null) {
            return "Unknown stone. Use one of: " + String.join(", ", STONES);
        } else {
            int x = c.getX();
            int y = c.getY();
            int z = c.getZ();

            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    double d = Math.sqrt(dx * dx + dz * dz);
                    if (!(d > r + 0.5)) {
                        b.set(x + dx, y, z + dz, stone(kind, x + dx, y, z + dz));
                        if (d > r - 0.5) {
                            b.set(x + dx, y + 1, z + dz, stone(kind, x + dx, y + 1, z + dz));
                        } else if (dx != 0 || dz != 0) {
                            b.set(x + dx, y + 1, z + dz, Blocks.WATER.defaultBlockState());
                        }
                    }
                }
            }

            for (int k = 1; k <= 3; k++) {
                b.set(x, y + k, z, stone(kind, x, y + k, z));
            }

            b.set(x, y + 4, z, Blocks.WATER.defaultBlockState());

            for (Direction d : Plane.HORIZONTAL) {
                b.set(new BlockPos(x, y + 1, z).relative(d, r + 1), Blocks.LANTERN.defaultBlockState());
            }

            return null;
        }
    }

    static void lamp(NpcTemplates.Shape b, BlockPos g) {
        b.set(g.above(1), Blocks.COBBLESTONE_WALL.defaultBlockState());
        b.set(g.above(2), Blocks.SPRUCE_FENCE.defaultBlockState());
        b.set(g.above(3), Blocks.SPRUCE_FENCE.defaultBlockState());
        b.set(g.above(4), Blocks.LANTERN.defaultBlockState());
    }

    static String road(NpcTemplates.Shape b, BlockPos a, BlockPos e, Level level, boolean lamps) {
        int n = Math.max(Math.abs(e.getX() - a.getX()), Math.abs(e.getZ() - a.getZ()));
        if (n > 300) {
            return "Too long (max 300 blocks)";
        } else {
            boolean alongX = Math.abs(e.getX() - a.getX()) >= Math.abs(e.getZ() - a.getZ());
            int y = a.getY();

            for (int i = 0; i <= n; i++) {
                BlockPos c = lerp(a, e, i, n);

                for (int t = -1; t <= 1; t++) {
                    int X = alongX ? c.getX() : c.getX() + t;
                    int Z = alongX ? c.getZ() + t : c.getZ();
                    int gy = groundY(level, X, y, Z);
                    BlockState st = level.getBlockState(new BlockPos(X, gy, Z));
                    b.set(
                        X,
                        gy,
                        Z,
                        !st.getFluidState().isEmpty()
                            ? Blocks.SPRUCE_PLANKS.defaultBlockState()
                            : (t != 0 && roll(X, gy, Z) >= 70 ? Blocks.COARSE_DIRT.defaultBlockState() : Blocks.DIRT_PATH.defaultBlockState())
                    );
                    b.set(X, gy + 1, Z, Blocks.AIR.defaultBlockState());
                    b.set(X, gy + 2, Z, Blocks.AIR.defaultBlockState());
                    y = t == 0 ? gy : y;
                }

                if (lamps && i % 12 == 6) {
                    int X = alongX ? c.getX() : c.getX() + 2;
                    int Z = alongX ? c.getZ() + 2 : c.getZ();
                    lamp(b, new BlockPos(X, groundY(level, X, y, Z), Z));
                }
            }

            return null;
        }
    }

    static String dock(NpcTemplates.Shape b, BlockPos a, BlockPos e, Level level) {
        int n = Math.max(Math.abs(e.getX() - a.getX()), Math.abs(e.getZ() - a.getZ()));
        if (n > 120) {
            return "Too long (max 120 blocks)";
        } else {
            boolean alongX = Math.abs(e.getX() - a.getX()) >= Math.abs(e.getZ() - a.getZ());
            int y = a.getY();

            for (int i = 0; i <= n; i++) {
                BlockPos c = lerp(a, e, i, n);

                for (int t = -1; t <= 1; t++) {
                    int X = alongX ? c.getX() : c.getX() + t;
                    int Z = alongX ? c.getZ() + t : c.getZ();
                    b.set(X, y, Z, Blocks.SPRUCE_PLANKS.defaultBlockState());
                    b.set(X, y + 1, Z, Math.abs(t) == 1 && i > 0 ? Blocks.SPRUCE_FENCE.defaultBlockState() : Blocks.AIR.defaultBlockState());
                    if (Math.abs(t) == 1 && i % 4 == 0) {
                        for (int k = 1; k <= 20; k++) {
                            BlockPos q = new BlockPos(X, y - k, Z);
                            BlockState st = level.getBlockState(q);
                            if (!st.canBeReplaced() && st.getFluidState().isEmpty()) {
                                break;
                            }

                            b.set(q, Blocks.SPRUCE_LOG.defaultBlockState());
                        }

                        if (i > 0) {
                            b.set(X, y + 2, Z, Blocks.LANTERN.defaultBlockState());
                        }
                    }
                }
            }

            BlockPos end = lerp(a, e, n, n);

            for (int dx = -2; dx <= 2; dx++) {
                for (int dz = -2; dz <= 2; dz++) {
                    b.set(end.getX() + dx, y, end.getZ() + dz, Blocks.SPRUCE_PLANKS.defaultBlockState());
                }
            }

            return null;
        }
    }

    static String greenhouse(NpcTemplates.Shape b, BlockPos o, int w, int d, double px, double pz) {
        int x0 = o.getX();
        int y0 = o.getY();
        int z0 = o.getZ();
        int x1 = x0 + w - 1;
        int z1 = z0 + d - 1;
        int h = 5;
        Direction side = sideToward(px, pz, (x0 + x1) / 2.0, (z0 + z1) / 2.0, w, d);
        int dx = side == Direction.EAST ? x1 : (side == Direction.WEST ? x0 : (x0 + x1) / 2);
        int dz = side == Direction.SOUTH ? z1 : (side == Direction.NORTH ? z0 : (z0 + z1) / 2);
        BlockState[] crops = new BlockState[]{
            Blocks.WHEAT.defaultBlockState(), Blocks.CARROTS.defaultBlockState(), Blocks.POTATOES.defaultBlockState(), Blocks.BEETROOTS.defaultBlockState()
        };

        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
                boolean edge = x == x0 || x == x1 || z == z0 || z == z1;
                boolean corner = (x == x0 || x == x1) && (z == z0 || z == z1);
                if (edge) {
                    b.set(x, y0, z, stone("stone_bricks", x, y0, z));

                    for (int y = y0 + 1; y <= y0 + h; y++) {
                        b.set(x, y, z, !corner && y != y0 + h ? Blocks.GLASS.defaultBlockState() : stone("stone_bricks", x, y, z));
                    }
                } else {
                    boolean water = z - z0 == d / 2;
                    b.set(x, y0, z, water ? Blocks.WATER.defaultBlockState() : Blocks.FARMLAND.defaultBlockState());
                    b.set(x, y0 + 1, z, water ? Blocks.AIR.defaultBlockState() : crops[(x - x0) / 2 % crops.length]);

                    for (int y = y0 + 2; y < y0 + h; y++) {
                        b.set(x, y, z, Blocks.AIR.defaultBlockState());
                    }

                    b.set(x, y0 + h, z, Blocks.GLASS.defaultBlockState());
                }
            }
        }

        BlockState door = Blocks.OAK_DOOR.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, side.getOpposite());
        b.set(dx, y0 + 1, dz, door.setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.LOWER));
        b.set(dx, y0 + 2, dz, door.setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.UPPER));
        BlockPos in = new BlockPos(dx, y0, dz).relative(side.getOpposite());
        b.set(in, Blocks.STONE_BRICKS.defaultBlockState());
        b.set(in.above(), Blocks.AIR.defaultBlockState());
        b.set((x0 + x1) / 2, y0 + h - 1, (z0 + z1) / 2, Blocks.LANTERN.defaultBlockState().setValue(BlockStateProperties.HANGING, true));
        return null;
    }

    static String watchtower(NpcTemplates.Shape b, BlockPos c, int height) {
        int x = c.getX();
        int y = c.getY();
        int z = c.getZ();
        int top = y + height;

        for (int dx : new int[]{-2, 2}) {
            for (int dz : new int[]{-2, 2}) {
                for (int k = 1; k <= height + 4; k++) {
                    b.set(x + dx, y + k, z + dz, k <= height ? Blocks.SPRUCE_LOG.defaultBlockState() : Blocks.SPRUCE_FENCE.defaultBlockState());
                }
            }
        }

        for (int k = 5; k < height; k += 5) {
            for (int t = -1; t <= 1; t++) {
                b.set(x + t, y + k, z - 2, Blocks.SPRUCE_PLANKS.defaultBlockState());
                b.set(x + t, y + k, z + 2, Blocks.SPRUCE_PLANKS.defaultBlockState());
                b.set(x - 2, y + k, z + t, Blocks.SPRUCE_PLANKS.defaultBlockState());
                b.set(x + 2, y + k, z + t, Blocks.SPRUCE_PLANKS.defaultBlockState());
            }
        }

        for (int dx = -3; dx <= 3; dx++) {
            for (int dz = -3; dz <= 3; dz++) {
                b.set(x + dx, top, z + dz, Blocks.SPRUCE_PLANKS.defaultBlockState());
                if (Math.abs(dx) == 3 || Math.abs(dz) == 3) {
                    b.set(x + dx, top + 1, z + dz, Blocks.SPRUCE_FENCE.defaultBlockState());
                }

                b.set(x + dx, top + 4, z + dz, Blocks.SPRUCE_SLAB.defaultBlockState());
            }
        }

        for (int k = 1; k <= height; k++) {
            b.set(x, y + k, z + 1, Blocks.SPRUCE_PLANKS.defaultBlockState());
            b.set(x, y + k, z, Blocks.LADDER.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH));
        }

        b.set(x, top + 1, z + 1, Blocks.AIR.defaultBlockState());

        for (int dx : new int[]{-2, 2}) {
            b.set(x + dx, top + 3, z, Blocks.LANTERN.defaultBlockState().setValue(BlockStateProperties.HANGING, true));
        }

        return null;
    }

    static String castle(NpcTemplates.Shape b, BlockPos c, int size, String kind, Level level, double px, double pz) {
        if (block(kind) == null) {
            return "Unknown stone. Use one of: " + String.join(", ", STONES);
        } else {
            int half = size / 2;
            int r = Math.max(3, Math.min(5, size / 10));
            int wallH = 7;
            int towerH = 13;
            int y = c.getY();
            int[][] corners = new int[][]{{-half, -half}, {half, -half}, {half, half}, {-half, half}};
            NpcTemplates.Shape walls = new NpcTemplates.Shape();

            for (int i = 0; i < 4; i++) {
                int[] p = corners[i];
                int[] q = corners[(i + 1) % 4];
                wall(walls, new BlockPos(c.getX() + p[0], y + 1, c.getZ() + p[1]), new BlockPos(c.getX() + q[0], y + 1, c.getZ() + q[1]), wallH, kind, level);
            }

            b.blocks.putAll(walls.blocks);
            Direction side = sideToward(px, pz, c.getX(), c.getZ(), 1.0, 1.0);
            BlockPos gate = new BlockPos(c.getX(), y + 1, c.getZ()).relative(side, half);
            Direction along = side.getClockWise();

            for (int t = -1; t <= 1; t++) {
                for (int k = 0; k < 4; k++) {
                    for (int dd = -1; dd <= 1; dd++) {
                        b.set(gate.relative(along, t).relative(side, dd).above(k), Blocks.AIR.defaultBlockState());
                    }
                }
            }

            b.set(gate.relative(along, 2).relative(side, 2).above(1), Blocks.LANTERN.defaultBlockState());
            b.set(gate.relative(along, -2).relative(side, 2).above(1), Blocks.LANTERN.defaultBlockState());

            for (int[] p : corners) {
                tower(b, new BlockPos(c.getX() + p[0], y, c.getZ() + p[1]), r, towerH, kind, c.getX(), c.getZ());
            }

            int kw = Math.max(7, Math.min(13, size / 3));
            int kd = Math.max(7, Math.min(11, size / 4));
            house(b, new BlockPos(c.getX() - kw / 2, y, c.getZ() - kd / 2), kw, kd, "dark_oak", 2, gate.getX(), gate.getZ());
            return null;
        }
    }

    static String village(NpcTemplates.Shape b, BlockPos c, int houses, Level level) {
        String[] woods = new String[]{"spruce", "oak", "birch", "dark_oak", "acacia", "cherry"};
        well(b, c);
        double ring = 14.0 + houses * 1.5;

        for (int i = 0; i < houses; i++) {
            double ang = (Math.PI * 2) * i / houses;
            int hx = c.getX() + (int)Math.round(Math.cos(ang) * ring);
            int hz = c.getZ() + (int)Math.round(Math.sin(ang) * ring);
            int w = 7 + i % 3 * 2;
            int d = 7 + (i + 1) % 2 * 2;
            int gy = groundY(level, hx, c.getY(), hz);
            road(b, new BlockPos(c.getX(), c.getY(), c.getZ()), new BlockPos(hx, c.getY(), hz), level, i % 2 == 0);
            house(b, new BlockPos(hx - w / 2, gy, hz - d / 2), w, d, woods[i % woods.length], 1 + (i % 3 == 2 ? 1 : 0), c.getX(), c.getZ());
        }

        farm(b, new BlockPos(c.getX() + 4, groundY(level, c.getX() + 7, c.getY(), c.getZ() + 7), c.getZ() + 4), 7, 7, c.getX(), c.getZ());
        lamp(b, new BlockPos(c.getX() - 3, groundY(level, c.getX() - 3, c.getY(), c.getZ() - 3), c.getZ() - 3));
        return null;
    }

    static String portal(NpcTemplates.Shape b, BlockPos o, int w, int h, double px, double pz) {
        boolean alongX = Math.abs(pz - o.getZ()) >= Math.abs(px - o.getX());
        int y0 = o.getY() + 1;

        for (int a = 0; a <= w + 1; a++) {
            for (int k = 0; k <= h + 1; k++) {
                BlockPos q = alongX ? new BlockPos(o.getX() + a, y0 + k, o.getZ()) : new BlockPos(o.getX(), y0 + k, o.getZ() + a);
                boolean frame = a == 0 || a == w + 1 || k == 0 || k == h + 1;
                b.set(q, frame ? Blocks.OBSIDIAN.defaultBlockState() : Blocks.AIR.defaultBlockState());
            }
        }

        BlockPos fire = alongX ? new BlockPos(o.getX() + 1, y0 + 1, o.getZ()) : new BlockPos(o.getX(), y0 + 1, o.getZ() + 1);
        b.set(fire, Blocks.FIRE.defaultBlockState());
        return null;
    }

    static String elevator(NpcTemplates.Shape b, BlockPos g, int height) {
        int x = g.getX();
        int y = g.getY();
        int z = g.getZ();
        int top = y + height;
        BlockState glass = Blocks.GLASS.defaultBlockState();

        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                b.set(x + dx, y, z + dz, Blocks.STONE_BRICKS.defaultBlockState());

                for (int k = 1; k <= height + 2; k++) {
                    if (dx != 0 || dz != 0) {
                        b.set(x + dx, y + k, z + dz, glass);
                    }
                }
            }
        }

        b.set(x, y, z, Blocks.SOUL_SAND.defaultBlockState());
        BlockState bubbles = Blocks.BUBBLE_COLUMN.defaultBlockState().setValue(BlockStateProperties.DRAG, false);

        for (int kx = 1; kx <= height; kx++) {
            b.set(x, y + kx, z, bubbles);
        }

        b.set(x, top + 1, z, Blocks.AIR.defaultBlockState());
        b.set(x, top + 2, z, Blocks.AIR.defaultBlockState());
        BlockState door = Blocks.OAK_DOOR.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.SOUTH);
        b.set(x, y + 1, z - 1, door.setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.LOWER));
        b.set(x, y + 2, z - 1, door.setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.UPPER));
        b.set(x, y, z - 2, Blocks.STONE_BRICKS.defaultBlockState());
        b.set(x, top + 1, z + 1, Blocks.AIR.defaultBlockState());
        b.set(x, top + 2, z + 1, Blocks.AIR.defaultBlockState());

        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = 2; dz <= 3; dz++) {
                b.set(x + dx, top, z + dz, Blocks.STONE_BRICK_SLAB.defaultBlockState().setValue(BlockStateProperties.SLAB_TYPE, SlabType.TOP));
            }
        }

        b.set(x, top, z + 1, Blocks.STONE_BRICKS.defaultBlockState());
        return null;
    }

    private NpcTemplates() {
    }

    static final class Shape {
        final Map<BlockPos, BlockState> blocks = new LinkedHashMap<>();

        void set(int x, int y, int z, BlockState s) {
            this.set(new BlockPos(x, y, z), s);
        }

        void set(BlockPos p, BlockState s) {
            if (s != null) {
                this.blocks.remove(p);
                this.blocks.put(p.immutable(), s);
            }
        }

        void fill(int x0, int y0, int z0, int x1, int y1, int z1, BlockState s) {
            for (int y = Math.min(y0, y1); y <= Math.max(y0, y1); y++) {
                for (int x = Math.min(x0, x1); x <= Math.max(x0, x1); x++) {
                    for (int z = Math.min(z0, z1); z <= Math.max(z0, z1); z++) {
                        this.set(x, y, z, s);
                    }
                }
            }
        }

        List<NpcBuild.Task> tasks() {
            List<NpcBuild.Task> out = new ArrayList<>();
            this.blocks.forEach((p, s) -> out.add(new NpcBuild.Task(p, s)));
            return out;
        }
    }
}
