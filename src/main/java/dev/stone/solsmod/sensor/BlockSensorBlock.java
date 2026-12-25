package dev.stone.solsmod.sensor;

import com.mojang.serialization.MapCodec;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.ScheduledTickAccess;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.BlockBehaviour.Properties;
import net.minecraft.world.level.block.state.StateDefinition.Builder;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.phys.BlockHitResult;

public class BlockSensorBlock extends Block implements EntityBlock {
    public static final MapCodec<BlockSensorBlock> CODEC = simpleCodec(BlockSensorBlock::new);
    public static final EnumProperty<Direction> FACING = BlockStateProperties.FACING;
    public static final BooleanProperty POWERED = BlockStateProperties.POWERED;
    public static final BooleanProperty LOCKED = BooleanProperty.create("locked");

    public BlockSensorBlock(Properties properties) {
        super(properties);
        this.registerDefaultState(this.stateDefinition.any().setValue(FACING, Direction.NORTH).setValue(POWERED, false).setValue(LOCKED, false));
    }

    @Override
    protected MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(Builder<Block, BlockState> builder) {
        builder.add(FACING, POWERED, LOCKED);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        return this.defaultBlockState().setValue(FACING, ctx.getClickedFace().getOpposite());
    }

    public static boolean sees(BlockGetter level, BlockPos pos, Direction facing) {
        BlockState seen = level.getBlockState(pos.relative(facing));
        return level.getBlockEntity(pos) instanceof BlockSensorBlockEntity be ? be.matches(seen) : !seen.isAir();
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new BlockSensorBlockEntity(pos, state);
    }

    @Override
    protected void onPlace(BlockState state, Level level, BlockPos pos, BlockState old, boolean moved) {
        if (!level.isClientSide() && !old.is(this)) {
            BlockSensorBlockEntity.landed(level, pos);
            level.scheduleTick(pos, this, 1);
        }
    }

    @Override
    protected BlockState updateShape(
        BlockState state,
        LevelReader level,
        ScheduledTickAccess ticks,
        BlockPos pos,
        Direction dir,
        BlockPos neighborPos,
        BlockState neighbor,
        RandomSource random
    ) {
        if (dir == state.getValue(FACING)) {
            ticks.scheduleTick(pos, this, 1);
        }

        return state;
    }

    @Override
    protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        refresh(level, pos, state);
    }

    public static void refresh(Level level, BlockPos pos, BlockState state) {
        boolean on = sees(level, pos, state.getValue(FACING));
        if (on != state.getValue(POWERED)) {
            level.setBlock(pos, state.setValue(POWERED, on), 3);
            level.updateNeighborsAt(pos, state.getBlock());
        }
    }

    @Override
    protected InteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
        if (!stack.is(Items.GOAT_HORN)) {
            return InteractionResult.TRY_WITH_EMPTY_HAND;
        } else if (level.isClientSide()) {
            return InteractionResult.SUCCESS;
        } else if (!player.mayBuild()) {
            return InteractionResult.FAIL;
        } else {
            Direction d = hit.getDirection();
            if (state.getValue(FACING) != d) {
                state = state.setValue(FACING, d);
                level.setBlock(pos, state, 3);
                refresh(level, pos, state);
            }

            level.playSound(null, pos, SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.BLOCKS, 0.4F, 1.4F);
            player.sendOverlayMessage(Component.literal("Block Sensor now watches its " + d.getSerializedName() + " side").withStyle(ChatFormatting.AQUA));
            return InteractionResult.SUCCESS_SERVER;
        }
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level.isClientSide()) {
            return InteractionResult.SUCCESS;
        } else {
            if (player instanceof ServerPlayer sp) {
                if (ServerPlayNetworking.canSend(sp, SensorPayloads.Open.TYPE)) {
                    ServerPlayNetworking.send(sp, SensorPayloads.Open.of(level, pos));
                } else {
                    SensorMenu.open(sp, pos);
                }
            }

            return InteractionResult.SUCCESS_SERVER;
        }
    }

    public static void setFacing(ServerPlayer player, BlockPos pos, int dir) {
        ServerLevel level = player.level();
        BlockState state = level.getBlockState(pos);
        if (state.getBlock() instanceof BlockSensorBlock && dir >= 0 && dir <= 5 && player.mayBuild()
            && !dev.stone.solsmod.sub.SubServers.interactBlocked(player, level, pos)
            && player.isWithinBlockInteractionRange(pos, 2.0)) {
            Direction d = Direction.from3DDataValue(dir);
            if (state.getValue(FACING) != d) {
                state = state.setValue(FACING, d);
                level.setBlock(pos, state, 3);
                level.playSound(null, pos, SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.BLOCKS, 0.4F, 1.4F);
                refresh(level, pos, state);
            }

            showAgain(player, pos);
        }
    }

    /** Solsmod's own screen shows what changed; the chest menu draws itself again. */
    private static void showAgain(ServerPlayer player, BlockPos pos) {
        if (ServerPlayNetworking.canSend(player, SensorPayloads.Open.TYPE)) {
            ServerPlayNetworking.send(player, SensorPayloads.Open.of(player.level(), pos));
        }
    }

    /** The block that this item adds to the list, or null. */
    static Block listed(ItemStack stack) {
        return stack.getItem() instanceof BlockItem bi ? bi.getBlock()
            : stack.is(Items.WATER_BUCKET) ? Blocks.WATER : stack.is(Items.LAVA_BUCKET) ? Blocks.LAVA : null;
    }

    /** Puts a block on the list, or takes it off when it's on there. By name: numbers differ between Solsmod versions. */
    public static void pick(ServerPlayer player, BlockPos pos, Identifier block) {
        BuiltInRegistries.BLOCK.getOptional(block).ifPresentOrElse(b -> filter(player, pos, 4, BuiltInRegistries.BLOCK.getId(b)),
            () -> player.sendOverlayMessage(Component.literal("This server doesn't have that block").withStyle(ChatFormatting.RED)));
    }

    public static void filter(ServerPlayer player, BlockPos pos, int action, int value) {
        ServerLevel level = player.level();
        BlockState state = level.getBlockState(pos);
        if (state.getBlock() instanceof BlockSensorBlock
            && player.mayBuild()
            && !dev.stone.solsmod.sub.SubServers.interactBlocked(player, level, pos)
            && player.isWithinBlockInteractionRange(pos, 2.0)
            && level.getBlockEntity(pos) instanceof BlockSensorBlockEntity be) {
            switch (action) {
                case 0:
                    be.setMode(value);
                    break;
                case 1:
                    Block b = listed(player.getMainHandItem());
                    if (b == null) {
                        player.sendOverlayMessage(Component.literal("Hold a block (or a water/lava bucket) to add it").withStyle(ChatFormatting.RED));
                    } else if (!be.add(b)) {
                        player.sendOverlayMessage(
                            Component.literal(be.blocks().contains(b) ? "That block is already on the list" : "The list is full (9 blocks)")
                                .withStyle(ChatFormatting.RED)
                        );
                    } else if (be.mode() == 0) {
                        be.setMode(1);
                    }
                    break;
                case 2:
                    be.remove(value);
                    break;
                case 3:
                    be.clear();
                    break;
                case 4:
                    Block bx = BuiltInRegistries.BLOCK.byId(value);
                    if (bx == null || bx.defaultBlockState().isAir()) {
                        return;
                    }

                    int at = be.blocks().indexOf(bx);
                    if (at >= 0) {
                        be.remove(at);
                    } else if (!be.add(bx)) {
                        player.sendOverlayMessage(Component.literal("The list is full (9 blocks)").withStyle(ChatFormatting.RED));
                    } else if (be.mode() == 0) {
                        be.setMode(1);
                    }
                    break;
                case 5:
                    state = state.cycle(LOCKED);
                    level.setBlock(pos, state, 3);
                    break;
                default:
                    return;
            }

            level.playSound(null, pos, SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.BLOCKS, 0.4F, 1.4F);
            refresh(level, pos, state);
            showAgain(player, pos);
        }
    }

    @Override
    protected boolean isSignalSource(BlockState state) {
        return true;
    }

    @Override
    protected int getSignal(BlockState state, BlockGetter level, BlockPos pos, Direction direction) {
        return state.getValue(POWERED) ? 15 : 0;
    }

    @Override
    protected int getDirectSignal(BlockState state, BlockGetter level, BlockPos pos, Direction direction) {
        return this.getSignal(state, level, pos, direction);
    }
}
