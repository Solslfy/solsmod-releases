package dev.stone.eventdetector;

import com.mojang.serialization.MapCodec;
import com.zack858.orbitalstrikewemmbu.OrbitalStrikeWemmbuMod;
import dev.stone.solsmod.ItemSettingsSync;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.BlockBehaviour.Properties;
import net.minecraft.world.level.block.state.StateDefinition.Builder;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.phys.BlockHitResult;

public class EventDetectorBlock extends Block implements EntityBlock {
    public static final MapCodec<EventDetectorBlock> CODEC = simpleCodec(EventDetectorBlock::new);
    public static final EnumProperty<DetectorMode> MODE = EnumProperty.create("mode", DetectorMode.class);
    public static final BooleanProperty POWERED = BlockStateProperties.POWERED;

    public EventDetectorBlock(Properties properties) {
        super(properties);
        this.registerDefaultState(this.stateDefinition.any().setValue(MODE, DetectorMode.NONE).setValue(POWERED, false));
    }

    @Override
    protected MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override
    protected void createBlockStateDefinition(Builder<Block, BlockState> builder) {
        builder.add(MODE, POWERED);
    }

    @Override
    protected InteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
        DetectorMode mode = DetectorMode.forStack(stack);
        if (mode == DetectorMode.NONE) {
            return InteractionResult.TRY_WITH_EMPTY_HAND;
        } else if (!(level instanceof ServerLevel serverLevel && player instanceof ServerPlayer serverPlayer)) {
            return InteractionResult.SUCCESS;
        } else if (!EventDetectorMod.isOp(serverPlayer)) {
            serverPlayer.sendOverlayMessage(Component.literal("Only operators can link items to an Event Detector.").withStyle(ChatFormatting.RED));
            return InteractionResult.FAIL;
        } else {
            GlobalPos here = GlobalPos.of(level.dimension(), pos.immutable());
            List<GlobalPos> links = new ArrayList<>(stack.getOrDefault(ModComponents.LINKED_DETECTORS, List.of()));
            boolean alreadyLinked = links.contains(here);
            if (!alreadyLinked) {
                links.add(here);
                stack.set(ModComponents.LINKED_DETECTORS, List.copyOf(links));
            }

            if (DetectorSettings.get(serverLevel.getServer()).vanishing()) {
                stack.enchant(serverLevel.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.VANISHING_CURSE), 1);
            }

            if (!DetectorSettings.get(serverLevel.getServer()).vanishing()) {
                EnchantmentHelper.updateEnchantments(stack, m -> m.removeIf(h -> h.is(Enchantments.VANISHING_CURSE)));
            }

            if (mode == DetectorMode.FISHING_ROD && stack.isDamageableItem()) {
                boolean unbreakable = OrbitalStrikeWemmbuMod.getConfig().isRodUnbreakable();
                ItemSettingsSync.stampUnbreakable(stack, unbreakable);
                stack.setDamageValue(unbreakable ? 0 : stack.getMaxDamage() - 1);
            }

            if (state.getValue(MODE) != mode) {
                level.setBlock(pos, state.setValue(MODE, mode), 3);
            }

            level.playSound(null, pos, SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.BLOCKS, 0.6F, 1.2F);
            serverPlayer.sendOverlayMessage(
                Component.literal(
                        alreadyLinked
                            ? mode.displayName() + " is already linked to this detector."
                            : "Linked " + mode.displayName() + " to this Event Detector."
                    )
                    .withStyle(ChatFormatting.GREEN)
            );
            return InteractionResult.SUCCESS_SERVER;
        }
    }

    /** An op whose game shows a plain block here has no settings key for it: an empty hand opens them. */
    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!(player instanceof ServerPlayer sp) || !sp.getMainHandItem().isEmpty() || !dev.stone.solsmod.SolsPolymer.seesStandIns(sp) || !EventDetectorMod.isOp(sp)) {
            return InteractionResult.PASS;
        }
        EventDetectorMod.openSettings(sp, pos);
        return InteractionResult.SUCCESS_SERVER;
    }

    public static void activate(ServerLevel level, BlockPos pos, BlockState state) {
        int ticks = DetectorSettings.get(level.getServer()).pulseTicks();
        if (level.getBlockEntity(pos) instanceof EventDetectorBlockEntity be) {
            if (be.isBlinking()) {
                be.restartPulse(level.getGameTime(), ticks);
            } else if (state.getValue(POWERED) && !OrbitalStrikeWemmbuMod.getConfig().isDetectorBlink()) {
                be.startPulse(level.getGameTime(), ticks);
            } else if (state.getValue(POWERED)) {
                be.restartPulse(level.getGameTime(), ticks);
                turnOff(level, pos, state);
            } else {
                be.startPulse(level.getGameTime(), ticks);
                turnOn(level, pos, state);
            }
        }
    }

    public static void turnOn(Level level, BlockPos pos, BlockState state) {
        level.setBlock(pos, state.setValue(POWERED, true), 3);
        updateAround(level, pos, state.getBlock());
    }

    public static void turnOff(Level level, BlockPos pos, BlockState state) {
        level.setBlock(pos, state.setValue(POWERED, false), 3);
        updateAround(level, pos, state.getBlock());
    }

    private static void updateAround(Level level, BlockPos pos, Block block) {
        level.updateNeighborsAt(pos, block);

        for (Direction dir : Direction.values()) {
            level.updateNeighborsAt(pos.relative(dir), block);
        }
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new EventDetectorBlockEntity(pos, state);
    }

    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        return !level.isClientSide() && type == EventDetectorMod.EVENT_DETECTOR_BLOCK_ENTITY
            ? (lvl, pos, st, be) -> EventDetectorBlockEntity.serverTick(lvl, pos, st, (EventDetectorBlockEntity)be)
            : null;
    }

    @Override
    protected void affectNeighborsAfterRemoval(BlockState state, ServerLevel level, BlockPos pos, boolean movedByPiston) {
        if (state.getValue(POWERED)) {
            updateAround(level, pos, this);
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
        return state.getValue(POWERED) ? 15 : 0;
    }
}
