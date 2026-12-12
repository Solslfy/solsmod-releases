package dev.stone.solsmod.copycat;

import dev.stone.solsmod.SolsMod;
import net.fabricmc.fabric.api.blockgetter.v2.RenderDataBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup.Provider;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.Containers;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import org.jspecify.annotations.Nullable;

public class CopycatTrapdoorBlockEntity extends BlockEntity implements RenderDataBlockEntity {
    @Nullable
    private BlockState copied;

    public CopycatTrapdoorBlockEntity(BlockPos pos, BlockState state) {
        super(SolsMod.COPYCAT_TRAPDOOR_BE, pos, state);
    }

    protected CopycatTrapdoorBlockEntity(BlockEntityType<?> type, BlockPos pos, BlockState state) {
        super(type, pos, state);
    }

    @Nullable
    public BlockState getCopied() {
        return this.copied;
    }

    public void setCopied(@Nullable BlockState state) {
        this.copied = state;
        this.setChanged();
    }

    @Override
    protected void loadAdditional(ValueInput input) {
        super.loadAdditional(input);
        this.copied = input.<BlockState>read("copied", BlockState.CODEC).orElse(null);
        if (this.level != null && this.level.isClientSide()) {
            this.level.sendBlockUpdated(this.worldPosition, this.getBlockState(), this.getBlockState(), 8);
        }
    }

    @Override
    protected void saveAdditional(ValueOutput output) {
        super.saveAdditional(output);
        if (this.copied != null) {
            output.store("copied", BlockState.CODEC, this.copied);
        }
    }

    @Override
    public Object getRenderData() {
        return this.copied;
    }

    @Override
    public Packet<ClientGamePacketListener> getUpdatePacket() {
        return ClientboundBlockEntityDataPacket.create(this);
    }

    @Override
    public CompoundTag getUpdateTag(Provider registries) {
        return this.saveCustomOnly(registries);
    }

    @Override
    public void preRemoveSideEffects(BlockPos pos, BlockState state) {
        if (this.level != null && this.copied != null) {
            Containers.dropItemStack(this.level, pos.getX(), pos.getY(), pos.getZ(), new ItemStack(this.copied.getBlock()));
            this.copied = null;
        }
    }
}
