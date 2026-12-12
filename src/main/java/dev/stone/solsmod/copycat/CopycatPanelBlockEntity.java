package dev.stone.solsmod.copycat;

import com.mojang.serialization.Codec;
import dev.stone.solsmod.SolsMod;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.fabricmc.fabric.api.blockgetter.v2.RenderDataBlockEntity;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup.Provider;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Containers;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import org.jspecify.annotations.Nullable;

public class CopycatPanelBlockEntity extends BlockEntity implements RenderDataBlockEntity {
    private static final Codec<Map<String, BlockState>> SIDES_CODEC = Codec.unboundedMap(Codec.STRING, BlockState.CODEC);
    private final Map<Direction, BlockState> copied = new EnumMap<>(Direction.class);
    @Nullable
    private BlockState legacy;
    private static final List<Object[]> LEGACY_FIXES = new ArrayList<>();

    public CopycatPanelBlockEntity(BlockPos pos, BlockState state) {
        super(SolsMod.COPYCAT_PANEL_BE, pos, state);
    }

    @Nullable
    public BlockState getCopied(Direction side) {
        return this.copied.get(side);
    }

    public void setCopied(Direction side, @Nullable BlockState state) {
        if (state == null) {
            this.copied.remove(side);
        } else {
            this.copied.put(side, state);
        }

        this.setChanged();
    }

    @Override
    protected void loadAdditional(ValueInput input) {
        super.loadAdditional(input);
        this.copied.clear();
        input.<Map<String, BlockState>>read("sides", SIDES_CODEC).orElse(Map.of()).forEach((k, v) -> {
            Direction d = Direction.byName(k);
            if (d != null) {
                this.copied.put(d, v);
            }
        });
        if (this.copied.isEmpty()) {
            this.legacy = input.<BlockState>read("copied", BlockState.CODEC).orElse(null);
            if (this.legacy != null) {
                this.copied.put(Direction.DOWN, this.legacy);
            }
        }

        if (this.level != null && this.level.isClientSide()) {
            this.level.sendBlockUpdated(this.worldPosition, this.getBlockState(), this.getBlockState(), 8);
        }
    }

    @Override
    public void setLevel(Level level) {
        super.setLevel(level);
        if (this.legacy != null && level instanceof ServerLevel sl) {
            this.legacy = null;
            synchronized (LEGACY_FIXES) {
                LEGACY_FIXES.add(new Object[]{sl, this.worldPosition, 0});
            }
        }
    }

    public static void processLegacyFixes() {
        List<Object[]> todo;
        synchronized (LEGACY_FIXES) {
            if (LEGACY_FIXES.isEmpty()) {
                return;
            }

            todo = new ArrayList<>(LEGACY_FIXES);
            LEGACY_FIXES.clear();
        }

        for (Object[] fix : todo) {
            ServerLevel level = (ServerLevel)fix[0];
            BlockPos pos = (BlockPos)fix[1];
            int tries = (Integer)fix[2];
            LevelChunk chunk = level.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
            if (chunk == null) {
                if (tries < 200) {
                    synchronized (LEGACY_FIXES) {
                        LEGACY_FIXES.add(new Object[]{level, pos, tries + 1});
                    }
                }
            } else {
                BlockState state = chunk.getBlockState(pos);
                if (state.getBlock() instanceof CopycatPanelBlock) {
                    level.setBlock(
                        pos, state.setValue(CopycatPanelBlock.SIDE.get(Direction.DOWN), true).setValue(CopycatPanelBlock.COPIED.get(Direction.DOWN), true), 18
                    );
                }
            }
        }
    }

    @Override
    protected void saveAdditional(ValueOutput output) {
        super.saveAdditional(output);
        Map<String, BlockState> sides = new HashMap<>();
        this.copied.forEach((d, s) -> sides.put(d.getSerializedName(), s));
        output.store("sides", SIDES_CODEC, sides);
    }

    @Override
    public Object getRenderData() {
        return this.copied.isEmpty() ? null : new EnumMap<>(this.copied);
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
        if (this.level != null) {
            for (BlockState c : this.copied.values()) {
                Containers.dropItemStack(this.level, pos.getX(), pos.getY(), pos.getZ(), new ItemStack(c.getBlock()));
            }

            this.copied.clear();
            if (state.getBlock() instanceof CopycatPanelBlock) {
                int extra = CopycatPanelBlock.count(state) - 1;
                if (extra > 0) {
                    Containers.dropItemStack(this.level, pos.getX(), pos.getY(), pos.getZ(), new ItemStack(state.getBlock(), extra));
                }
            }
        }
    }
}
