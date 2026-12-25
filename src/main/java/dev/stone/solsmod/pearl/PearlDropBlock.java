package dev.stone.solsmod.pearl;

import com.mojang.serialization.MapCodec;
import com.zack858.orbitalstrikewemmbu.OrbitalStrikeWemmbuMod;
import dev.stone.eventdetector.EventDetectorMod;
import dev.stone.solsmod.ItemSettingsSync;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder.Reference;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.BlockBehaviour.Properties;
import net.minecraft.world.level.redstone.Orientation;
import net.minecraft.world.phys.BlockHitResult;

public class PearlDropBlock extends Block implements EntityBlock {
    public static final MapCodec<PearlDropBlock> CODEC = simpleCodec(PearlDropBlock::new);

    public PearlDropBlock(Properties properties) {
        super(properties);
    }

    @Override
    protected MapCodec<? extends Block> codec() {
        return CODEC;
    }

    @Override
    public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new PearlDropBlockEntity(pos, state);
    }

    @Override
    public void setPlacedBy(Level level, BlockPos pos, BlockState state, LivingEntity by, ItemStack stack) {
        super.setPlacedBy(level, pos, state, by, stack);
        if (!level.isClientSide() && level.getBlockEntity(pos) instanceof PearlDropBlockEntity be) {
            be.signal(level.hasNeighborSignal(pos)); // put down next to a signal: only the next one drops
            if (by instanceof ServerPlayer) {
                be.setOwner(by.getUUID());
            }
        }
    }

    @Override
    protected void neighborChanged(BlockState state, Level level, BlockPos pos, Block block, Orientation orientation, boolean moved) {
        if (!level.isClientSide() && level.getBlockEntity(pos) instanceof PearlDropBlockEntity be && be.signal(level.hasNeighborSignal(pos))) {
            level.scheduleTick(pos, this, 1); // not in the middle of the redstone's own updates
        }
    }

    @Override
    protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        if (level.getBlockEntity(pos) instanceof PearlDropBlockEntity be) {
            PearlDrop.redstone(level, pos, be);
        }
    }

    @Override
    protected InteractionResult useItemOn(ItemStack stack, BlockState state, Level level, BlockPos pos, Player player, InteractionHand hand, BlockHitResult hit) {
        if (level.isClientSide()) {
            return InteractionResult.SUCCESS;
        } else if (!(player instanceof ServerPlayer sp && level.getBlockEntity(pos) instanceof PearlDropBlockEntity be)) {
            return InteractionResult.PASS;
        } else if (stack.is(Items.FISHING_ROD)) {
            if (!EventDetectorMod.isOp(sp)) {
                sp.sendOverlayMessage(Component.literal("Only ops can link a fishing rod to a Pearl Drop").withStyle(ChatFormatting.RED));
                return InteractionResult.SUCCESS_SERVER;
            } else {
                linkRod(stack, (ServerLevel)level, pos);
                sp.sendSystemMessage(
                    Component.literal(
                            OrbitalStrikeWemmbuMod.getConfig().isPearlDropDetectorRod()
                                ? "Fishing rod linked to this Pearl Drop. Cast it to drop everyone's pearls where you aim."
                                : "Fishing rod linked to this Pearl Drop. Pull it in to drop everyone's pearls where you aim."
                        )
                        .withStyle(ChatFormatting.LIGHT_PURPLE)
                );
                level.playSound(null, pos, SoundEvents.ENDER_EYE_LAUNCH, SoundSource.BLOCKS, 1.0F, 1.2F);
                return InteractionResult.SUCCESS_SERVER;
            }
        } else if (stack.is(Items.GOAT_HORN)) {
            if (!EventDetectorMod.isOp(sp)) {
                sp.sendOverlayMessage(Component.literal("Only ops can set NPC gear").withStyle(ChatFormatting.RED));
                return InteractionResult.SUCCESS_SERVER;
            } else {
                sp.openMenu(new SimpleMenuProvider((id, inv, p) -> NpcGearMenu.create(id, inv, be), Component.literal("NPC Gear")));
                return InteractionResult.SUCCESS_SERVER;
            }
        } else if (stack.is(Items.CONCRETE.red())) {
            this.removeNpcs(sp, be, stack);
            // a vanilla player's game thinks it placed the block, so show them their items again
            sp.containerMenu.sendAllDataToRemote();
            return InteractionResult.SUCCESS_SERVER;
        } else if (!stack.is(Items.TOTEM_OF_UNDYING)) {
            return this.toggle(sp, be, pos);
        } else if (!EventDetectorMod.isOp(sp)) {
            sp.sendOverlayMessage(Component.literal("Only ops can add NPCs to a Pearl Drop").withStyle(ChatFormatting.RED));
            return InteractionResult.SUCCESS_SERVER;
        } else {
            int count = OrbitalStrikeWemmbuMod.getConfig().getPearlDropNpcsPerClick();
            Component custom = stack.get(DataComponents.CUSTOM_NAME);
            String name = custom != null ? custom.getString().trim() : "";

            for (int i = 0; i < count; i++) {
                be.addNpc(name);
            }

            if (OrbitalStrikeWemmbuMod.getConfig().isPearlDropTotemSound()) {
                level.playSound(null, pos, SoundEvents.TOTEM_USE, SoundSource.BLOCKS, 0.5F, 1.2F);
            }

            String who = name.isEmpty() ? (count == 1 ? "1 NPC" : count + " NPCs") : (count == 1 ? "NPC " + name : count + " NPCs named " + name);
            sp.sendSystemMessage(
                Component.literal(
                        "Linked " + who + ". " + (count == 1 ? "It spawns" : "They spawn") + " where the pearls land (" + be.linkedCount() + " linked)"
                    )
                    .withStyle(ChatFormatting.LIGHT_PURPLE)
            );
            return InteractionResult.SUCCESS_SERVER;
        }
    }

    /** The totem the other way round: unlinks the NPCs added last, or the ones with the name of a renamed block. */
    private void removeNpcs(ServerPlayer sp, PearlDropBlockEntity be, ItemStack stack) {
        if (!EventDetectorMod.isOp(sp)) {
            sp.sendOverlayMessage(Component.literal("Only ops can remove NPCs from a Pearl Drop").withStyle(ChatFormatting.RED));
            return;
        }
        Component custom = stack.get(DataComponents.CUSTOM_NAME);
        String name = custom != null ? custom.getString().trim() : "";
        int removed = be.removeNpcs(OrbitalStrikeWemmbuMod.getConfig().getPearlDropNpcsPerClick(), name);
        if (removed == 0) {
            sp.sendOverlayMessage(Component.literal(name.isEmpty() ? "This Pearl Drop has no NPCs to remove" : "This Pearl Drop has no NPCs named " + name)
                .withStyle(ChatFormatting.RED));
            return;
        }
        sp.level().playSound(null, be.getBlockPos(), SoundEvents.ENDERMAN_TELEPORT, SoundSource.BLOCKS, 0.6F, 0.8F);
        String who = name.isEmpty() ? (removed == 1 ? "1 NPC" : removed + " NPCs") : (removed == 1 ? "NPC " + name : removed + " NPCs named " + name);
        sp.sendSystemMessage(Component.literal("Removed " + who + " from this Pearl Drop (" + be.linkedCount() + " linked)").withStyle(ChatFormatting.LIGHT_PURPLE));
    }

    @Override
    protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (level.isClientSide()) {
            return InteractionResult.SUCCESS;
        } else {
            return (InteractionResult)(player instanceof ServerPlayer sp && level.getBlockEntity(pos) instanceof PearlDropBlockEntity be
                ? this.toggle(sp, be, pos)
                : InteractionResult.PASS);
        }
    }

    private InteractionResult toggle(ServerPlayer player, PearlDropBlockEntity be, BlockPos pos) {
        boolean linked = be.toggle(player.getUUID());
        int n = be.linkedCount();
        player.sendOverlayMessage(
            Component.literal(linked ? "Linked to this Pearl Drop (" + n + " linked)" : "Unlinked from this Pearl Drop (" + n + " linked)")
                .withStyle(linked ? ChatFormatting.LIGHT_PURPLE : ChatFormatting.GRAY)
        );
        player.level()
            .playSound(null, pos, linked ? SoundEvents.ENDER_EYE_DEATH : SoundEvents.ENDERMAN_TELEPORT, SoundSource.BLOCKS, 0.6F, linked ? 1.4F : 0.8F);
        return InteractionResult.SUCCESS_SERVER;
    }

    public static void linkRod(ItemStack rod, ServerLevel level, BlockPos pos) {
        CompoundTag tag = rod.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        tag.putInt("pearl_drop_x", pos.getX());
        tag.putInt("pearl_drop_y", pos.getY());
        tag.putInt("pearl_drop_z", pos.getZ());
        tag.putString("pearl_drop_dim", level.dimension().identifier().toString());
        rod.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        Reference<Enchantment> curse = level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.VANISHING_CURSE);
        if (OrbitalStrikeWemmbuMod.getConfig().isRodVanishing()) {
            rod.enchant(curse, 1);
        } else {
            EnchantmentHelper.updateEnchantments(rod, m -> m.removeIf(h -> h.is(Enchantments.VANISHING_CURSE)));
        }

        if (OrbitalStrikeWemmbuMod.getConfig().isPearlDropDetectorRod() && rod.isDamageableItem()) {
            boolean unbreakable = OrbitalStrikeWemmbuMod.getConfig().isRodUnbreakable();
            ItemSettingsSync.stampUnbreakable(rod, unbreakable);
            rod.setDamageValue(unbreakable ? 0 : rod.getMaxDamage() - 1);
        }

        Component current = rod.get(DataComponents.CUSTOM_NAME);
        if (current == null || current.getString().startsWith("Pearl Drop Rod")) {
            rod.set(DataComponents.CUSTOM_NAME, PearlDrop.rodName(rod));
        }
    }
}
