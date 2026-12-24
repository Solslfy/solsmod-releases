package dev.stone.solsmod.copycat;

import com.mojang.serialization.MapCodec;
import dev.stone.solsmod.SolsPolymer;
import java.util.EnumMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.BlockBehaviour.Properties;
import net.minecraft.world.level.block.state.StateDefinition.Builder;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.pathfinder.PathComputationType;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

public class CopycatPanelBlock extends Block implements EntityBlock {
    public static final MapCodec<CopycatPanelBlock> CODEC = simpleCodec(CopycatPanelBlock::new);
    public static final Map<Direction, BooleanProperty> SIDE = new EnumMap<>(Direction.class);
    public static final Map<Direction, BooleanProperty> COPIED = new EnumMap<>(Direction.class);
    private static final Map<Direction, VoxelShape> SHAPE = new EnumMap<>(Direction.class);
    /** How thick a panel is, in pixels. */
    public static final double T = 0.25;

    public CopycatPanelBlock(Properties properties) {
        super(properties);
        BlockState def = this.stateDefinition.any();

        for (Direction d : Direction.values()) {
            def = def.setValue(SIDE.get(d), d == Direction.DOWN).setValue(COPIED.get(d), false);
        }

        this.registerDefaultState(def);
    }

    @Override
    protected MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(Builder<Block, BlockState> builder) {
        for (Direction d : Direction.values()) {
            builder.add(SIDE.get(d), COPIED.get(d));
        }
    }

    public static boolean has(BlockState state, Direction side) {
        return state.getValue(SIDE.get(side));
    }

    public static int count(BlockState state) {
        int n = 0;

        for (Direction d : Direction.values()) {
            if (has(state, d)) {
                n++;
            }
        }

        return n;
    }

    private static Direction placeSide(BlockPlaceContext ctx, BlockState existing) {
        Direction clicked = ctx.getClickedFace().getOpposite();
        return existing != null && has(existing, clicked) ? null : clicked;
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        BlockState existing = ctx.getLevel().getBlockState(ctx.getClickedPos());
        if (existing.getBlock() instanceof CopycatPanelBlock) {
            Direction side = placeSide(ctx, existing);
            return side == null ? null : existing.setValue(SIDE.get(side), true).setValue(COPIED.get(side), false);
        } else {
            BlockState state = this.defaultBlockState().setValue(SIDE.get(Direction.DOWN), false);
            return state.setValue(SIDE.get(ctx.getClickedFace().getOpposite()), true);
        }
    }

    @Override
    protected boolean canBeReplaced(BlockState state, BlockPlaceContext ctx) {
        return ctx.getItemInHand().getItem() instanceof BlockItem bi && bi.getBlock() == this && count(state) < 6 && placeSide(ctx, state) != null;
    }

    @Override
    protected VoxelShape getCollisionShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        // what a dispenser or dropper shoots goes through panels
        if (ctx instanceof net.minecraft.world.phys.shapes.EntityCollisionContext ec && PanelPass.passes(ec.getEntity())) {
            return Shapes.empty();
        }
        // Polymer does this for players themselves; a boat or horse they steer moves on their screen first too
        if (ctx instanceof net.minecraft.world.phys.shapes.EntityCollisionContext ec && !(ec.getEntity() instanceof ServerPlayer)) {
            ServerPlayer mover = PanelWalls.mover(ec.getEntity());
            if (mover != null) {
                return SolsPolymer.standIn(state, mover).getCollisionShape(level, pos, ctx);
            }
        }
        return this.getShape(state, level, pos, ctx);
    }

    @Override
    protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        VoxelShape shape = Shapes.empty();

        for (Direction d : Direction.values()) {
            if (has(state, d)) {
                shape = Shapes.or(shape, SHAPE.get(d));
            }
        }

        return shape.isEmpty() ? SHAPE.get(Direction.DOWN) : shape;
    }

    public static Direction sideAt(BlockState state, BlockPos pos, Vec3 hit, Direction hitFace) {
        Vec3 local = hit.subtract(pos.getX(), pos.getY(), pos.getZ());
        Direction best = null;
        double bestDist = Double.MAX_VALUE;

        for (Direction d : Direction.values()) {
            if (has(state, d)) {
                double dist = switch (d) {
                    case DOWN -> local.y;
                    case UP -> 1.0 - local.y;
                    case NORTH -> local.z;
                    case SOUTH -> 1.0 - local.z;
                    case WEST -> local.x;
                    case EAST -> 1.0 - local.x;
                };
                if (d == hitFace.getOpposite()) {
                    dist -= 0.001;
                }

                if (dist < bestDist) {
                    bestDist = dist;
                    best = d;
                }
            }
        }

        return best;
    }

    @Override
    protected boolean isPathfindable(BlockState state, PathComputationType type) {
        return false;
    }

    @Override
    protected float getShadeBrightness(BlockState state, BlockGetter level, BlockPos pos) {
        return 1.0F;
    }

    @Override
    protected boolean propagatesSkylightDown(BlockState state) {
        return true;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new CopycatPanelBlockEntity(pos, state);
    }

    public static boolean canCopy(BlockState copy, Level level, BlockPos pos) {
        Block block = copy.getBlock();
        return !(block instanceof EntityBlock)
            && !(block instanceof CopycatPanelBlock)
            && copy.getRenderShape() == RenderShape.MODEL
            && copy.isCollisionShapeFullBlock(level, pos);
    }

    @Override
    protected InteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
        if (stack.getItem() instanceof BlockItem blockItem && !(blockItem.getBlock() instanceof CopycatPanelBlock)) {
            BlockState copy = blockItem.getBlock().defaultBlockState();
            if (!canCopy(copy, level, pos)) {
                return InteractionResult.TRY_WITH_EMPTY_HAND;
            } else if (level.getBlockEntity(pos) instanceof CopycatPanelBlockEntity be) {
                Direction side = sideAt(state, pos, hit.getLocation(), hit.getDirection());
                if (side == null) {
                    return InteractionResult.PASS;
                } else {
                    BlockState old = be.getCopied(side);
                    if (old != null) {
                        return InteractionResult.TRY_WITH_EMPTY_HAND;
                    } else if (level.isClientSide()) {
                        return InteractionResult.SUCCESS;
                    } else {
                        boolean creative = player.getAbilities().instabuild;
                        be.setCopied(side, copy);
                        level.setBlock(pos, state.setValue(COPIED.get(side), true), 3);
                        if (!creative) {
                            stack.shrink(1);
                        }

                        SoundType sound = copy.getSoundType();
                        level.playSound(null, pos, sound.getPlaceSound(), SoundSource.BLOCKS, (sound.getVolume() + 1.0F) / 2.0F, sound.getPitch() * 0.8F);
                        return InteractionResult.SUCCESS_SERVER;
                    }
                }
            } else {
                return InteractionResult.PASS;
            }
        } else {
            return InteractionResult.TRY_WITH_EMPTY_HAND;
        }
    }

    public static boolean breakOne(Level level, BlockPos pos, BlockState state, Player player) {
        if (count(state) <= 1) {
            return false;
        } else if (player.pick(player.blockInteractionRange() + 1.0, 1.0F, false) instanceof BlockHitResult bh && bh.getBlockPos().equals(pos)) {
            Direction side = sideAt(state, pos, bh.getLocation(), bh.getDirection());
            if (side == null) {
                return false;
            } else {
                boolean creative = player.getAbilities().instabuild;
                if (level.getBlockEntity(pos) instanceof CopycatPanelBlockEntity be) {
                    BlockState copied = be.getCopied(side);
                    be.setCopied(side, null);
                    if (!creative) {
                        Block.popResource(level, pos, new ItemStack(state.getBlock()));
                        if (copied != null) {
                            Block.popResource(level, pos, new ItemStack(copied.getBlock()));
                        }
                    }
                }

                level.setBlock(pos, state.setValue(SIDE.get(side), false).setValue(COPIED.get(side), false), 3);
                SoundType sound = state.getSoundType();
                level.playSound(null, pos, sound.getBreakSound(), SoundSource.BLOCKS, (sound.getVolume() + 1.0F) / 2.0F, sound.getPitch() * 0.8F);
                return true;
            }
        } else {
            return false;
        }
    }

    static {
        for (Direction d : Direction.values()) {
            SIDE.put(d, BooleanProperty.create(d.getSerializedName()));
            COPIED.put(d, BooleanProperty.create(d.getSerializedName() + "_copied"));
        }

        SHAPE.put(Direction.DOWN, Block.box(0.0, 0.0, 0.0, 16.0, 0.25, 16.0));
        SHAPE.put(Direction.UP, Block.box(0.0, 15.75, 0.0, 16.0, 16.0, 16.0));
        SHAPE.put(Direction.NORTH, Block.box(0.0, 0.0, 0.0, 16.0, 16.0, 0.25));
        SHAPE.put(Direction.SOUTH, Block.box(0.0, 0.0, 15.75, 16.0, 16.0, 16.0));
        SHAPE.put(Direction.WEST, Block.box(0.0, 0.0, 0.0, 0.25, 16.0, 16.0));
        SHAPE.put(Direction.EAST, Block.box(15.75, 0.0, 0.0, 16.0, 16.0, 16.0));
    }
}
