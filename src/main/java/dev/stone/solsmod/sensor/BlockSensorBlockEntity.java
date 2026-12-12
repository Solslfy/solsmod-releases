package dev.stone.solsmod.sensor;

import com.mojang.serialization.Codec;
import dev.stone.solsmod.SolsMod;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;

public class BlockSensorBlockEntity extends BlockEntity {
    public static final int ANY = 0;
    public static final int ONLY = 1;
    public static final int EXCEPT = 2;
    public static final int MAX = 9;
    private static final Codec<List<Block>> LIST = BuiltInRegistries.BLOCK.byNameCodec().listOf();
    private int mode = 0;
    private final List<Block> blocks = new ArrayList<>();
    private static final Map<String, Object[]> CARRIED = new ConcurrentHashMap<>();

    public BlockSensorBlockEntity(BlockPos pos, BlockState state) {
        super(SolsMod.BLOCK_SENSOR_BE, pos, state);
    }

    private static String key(Level level, BlockPos pos) {
        return level.dimension().identifier() + "|" + pos.asLong();
    }

    public static void carry(Level level, BlockPos to, BlockSensorBlockEntity be) {
        CARRIED.put(key(level, to), new Object[]{be.mode, new ArrayList<>(be.blocks), System.currentTimeMillis()});
    }

    public static void landed(Level level, BlockPos pos) {
        CARRIED.values().removeIf(vx -> System.currentTimeMillis() - (Long)vx[2] > 10000L);
        Object[] v = CARRIED.remove(key(level, pos));
        if (v != null && level.getBlockEntity(pos) instanceof BlockSensorBlockEntity be) {
            be.mode = (Integer)v[0];
            be.blocks.clear();
            be.blocks.addAll((List)v[1]);
            be.setChanged();
        }
    }

    public int mode() {
        return this.mode;
    }

    public List<Block> blocks() {
        return this.blocks;
    }

    public void setMode(int mode) {
        this.mode = Math.max(0, Math.min(2, mode));
        this.setChanged();
    }

    public boolean add(Block b) {
        if (!this.blocks.contains(b) && this.blocks.size() < 9) {
            this.blocks.add(b);
            this.setChanged();
            return true;
        } else {
            return false;
        }
    }

    public void remove(int i) {
        if (i >= 0 && i < this.blocks.size()) {
            this.blocks.remove(i);
            this.setChanged();
        }
    }

    public void clear() {
        this.blocks.clear();
        this.setChanged();
    }

    public boolean matches(BlockState seen) {
        if (seen.isAir()) {
            return false;
        } else {
            return switch (this.mode) {
                case 1 -> this.blocks.contains(seen.getBlock());
                case 2 -> !this.blocks.contains(seen.getBlock());
                default -> true;
            };
        }
    }

    @Override
    protected void loadAdditional(ValueInput input) {
        super.loadAdditional(input);
        this.mode = input.getIntOr("mode", 0);
        this.blocks.clear();
        this.blocks.addAll(input.<List<Block>>read("blocks", LIST).orElse(List.of()));
    }

    @Override
    protected void saveAdditional(ValueOutput output) {
        super.saveAdditional(output);
        output.putInt("mode", this.mode);
        output.store("blocks", LIST, this.blocks);
    }
}
