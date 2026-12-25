package dev.stone.solsmod.sorter;

import dev.stone.solsmod.SolsMod;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.InsideBlockEffectApplier;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.BlockBehaviour.Properties;
import net.minecraft.world.phys.BlockHitResult;

public class SorterHopperBlock extends HopperBlock {
    public SorterHopperBlock(Properties properties) {
        super(properties);
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new SorterHopperBlockEntity(pos, state);
    }

    @Override
    public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        return level.isClientSide() ? null : createTickerHelper(type, SolsMod.SORTER_HOPPER_BE, SorterHopperBlockEntity::serverTick);
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (!level.isClientSide() && level.getBlockEntity(pos) instanceof SorterHopperBlockEntity be && player instanceof ServerPlayer sp) {
            if (sp.isSecondaryUseActive()) {
                // sneak + right-click with an empty hand: the list. Solsmod players get the list screen, others a chest menu
                if (ServerPlayNetworking.canSend(sp, SorterPayloads.Open.TYPE)) {
                    ServerPlayNetworking.send(sp, SorterPayloads.Open.of(be));
                } else {
                    SorterListMenu.open(sp, be);
                }
            } else if (!dev.stone.solsmod.SolsPolymer.active() || hasEditButton(sp) && !be.hasCustomName()) {
                // (on a server their game knows a sorter by its title, so a renamed one gets no Edit list button there)
                player.openMenu(be); // the hopper screen, with an Edit list button
            } else {
                SorterVanillaMenu.open(sp, be); // a chest row with a Sorting list button
            }
        }

        return InteractionResult.SUCCESS;
    }

    @Override
    protected void entityInside(BlockState state, Level level, BlockPos pos, Entity entity, InsideBlockEffectApplier effects, boolean intersects) {
    }

    /** Solsmod 1.88.3 and newer add an Edit list button to the sorter's hopper screen; older versions don't. */
    static boolean hasEditButton(ServerPlayer sp) {
        if (!ServerPlayNetworking.canSend(sp, SorterPayloads.Open.TYPE)) {
            return false;
        }
        var tag = eu.pb4.polymer.networking.api.server.PolymerServerNetworking.getMetadata(sp.connection, dev.stone.solsmod.SolsPolymer.CLIENT_MARK,
            net.minecraft.nbt.StringTag.TYPE);
        return tag != null && dev.stone.solsmod.AutoUpdater.compare(tag.value(), "1.88.3") >= 0;
    }

    /** Sneak + right-click opens the sorting list even while holding something (the game skips blocks for that otherwise). */
    public static void registerSneakClick() {
        net.fabricmc.fabric.api.event.player.UseBlockCallback.EVENT.register((player, level, hand, hit) -> {
            if (!player.isSecondaryUseActive() || !level.getBlockState(hit.getBlockPos()).is(SolsMod.SORTER_HOPPER)) {
                return InteractionResult.PASS;
            }
            if (!level.isClientSide() && dev.stone.solsmod.sub.SubServers.interactBlocked(player, level, hit.getBlockPos())) {
                return InteractionResult.PASS; // protected here: the protection says no
            }
            if (player.getMainHandItem().isEmpty() && player.getOffhandItem().isEmpty()) {
                return InteractionResult.PASS; // the block's own empty-hand sneak-click does it
            }
            if (hand != net.minecraft.world.InteractionHand.MAIN_HAND) {
                return InteractionResult.SUCCESS;
            }
            if (player instanceof ServerPlayer sp && level.getBlockEntity(hit.getBlockPos()) instanceof SorterHopperBlockEntity be) {
                if (ServerPlayNetworking.canSend(sp, SorterPayloads.Open.TYPE)) {
                    ServerPlayNetworking.send(sp, SorterPayloads.Open.of(be));
                } else {
                    SorterListMenu.open(sp, be);
                }
            }
            return InteractionResult.SUCCESS;
        });
    }

    public static void openList(ServerPlayer player) {
        if (player.containerMenu instanceof SorterMenu menu && menu.be != null && !menu.be.isRemoved()) {
            SorterHopperBlockEntity be = menu.be;
            player.closeContainer();
            ServerPlayNetworking.send(player, SorterPayloads.Open.of(be));
        }
    }

    /** Puts an item on the list, or takes it off when it's on there. By name: numbers differ between Solsmod versions. */
    public static void pick(ServerPlayer player, BlockPos pos, net.minecraft.resources.Identifier item) {
        BuiltInRegistries.ITEM.getOptional(item).ifPresentOrElse(i -> filter(player, pos, 0, BuiltInRegistries.ITEM.getId(i)),
            () -> player.sendOverlayMessage(Component.literal("This server doesn't have that item").withStyle(ChatFormatting.RED)));
    }

    public static void filter(ServerPlayer player, BlockPos pos, int action, int value) {
        ServerLevel level = player.level();
        if (player.mayBuild() && !dev.stone.solsmod.sub.SubServers.interactBlocked(player, level, pos)
            && player.isWithinBlockInteractionRange(pos, 2.0) && level.getBlockEntity(pos) instanceof SorterHopperBlockEntity be) {
            if (action == 0) {
                Item item = BuiltInRegistries.ITEM.byId(value);
                if (item == null || item == Items.AIR) {
                    return;
                }

                if (!be.toggle(item)) {
                    player.sendOverlayMessage(Component.literal("The list is full (18 items)").withStyle(ChatFormatting.RED));
                }
            } else if (action == 1) {
                be.clearFilter();
            } else if (action == 2) {
                be.toggleDetail(value & 0xFF);
            } else if (action == 3) {
                ItemStack held = player.getMainHandItem();
                if (held.isEmpty()) {
                    player.sendOverlayMessage(Component.literal("Hold the item you want to add in your main hand").withStyle(ChatFormatting.RED));
                } else if (!be.add(held)) {
                    player.sendOverlayMessage(Component.literal("The list is full (18 items)").withStyle(ChatFormatting.RED));
                }
            } else {
                if (action != 4) {
                    return;
                }

                be.remove(value);
            }

            level.playSound(null, pos, SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.BLOCKS, 0.4F, 1.4F);
            ServerPlayNetworking.send(player, SorterPayloads.Open.of(be));
        }
    }
}
