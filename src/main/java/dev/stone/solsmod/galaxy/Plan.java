package dev.stone.solsmod.galaxy;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.state.BlockState;

/**
 * The rooms of a ship as blocks, drawn from code. x goes from -half to half (left to right when you look at the bow, which
 * is at +z), y up from 0. What isn't drawn stays empty.
 */
final class Plan {
    /** A line of text in the air. */
    record Label(double x, double y, double z, String text, int color) {
    }

    final int half;
    final int height;
    final int length;
    private final BlockState[] at;
    final List<Label> labels = new ArrayList<>();
    /** What can be clicked: a block, and what it does. */
    final Map<BlockPos, String> consoles = new LinkedHashMap<>();
    /** Places with a name: where people and things appear. */
    private final Map<String, List<BlockPos>> spots = new HashMap<>();

    Plan(int half, int height, int length) {
        this.half = half;
        this.height = height;
        this.length = length;
        this.at = new BlockState[(half * 2 + 1) * height * length];
    }

    private static final Map<String, BlockState> STATES = new HashMap<>();

    /** A vanilla block, like "stone_stairs[facing=north]". */
    static BlockState state(String text) {
        return STATES.computeIfAbsent(text, s -> {
            try {
                return BlockStateParser.parseForBlock(BuiltInRegistries.BLOCK, s, false).blockState();
            } catch (CommandSyntaxException e) {
                throw new IllegalArgumentException("No block like " + s, e);
            }
        });
    }

    private int index(int x, int y, int z) {
        return x < -this.half || x > this.half || y < 0 || y >= this.height || z < 0 || z >= this.length ? -1 : ((x + this.half) * this.height + y) * this.length + z;
    }

    /** The block there, or null for nothing. */
    BlockState at(int x, int y, int z) {
        int i = this.index(x, y, z);
        return i < 0 ? null : this.at[i];
    }

    void set(int x, int y, int z, String block) {
        int i = this.index(x, y, z);
        if (i < 0) {
            throw new IllegalArgumentException("Outside of the plan: " + x + " " + y + " " + z);
        }
        this.at[i] = block == null ? null : state(block);
    }

    void fill(int x0, int y0, int z0, int x1, int y1, int z1, String block) {
        for (int x = Math.min(x0, x1); x <= Math.max(x0, x1); x++) {
            for (int y = Math.min(y0, y1); y <= Math.max(y0, y1); y++) {
                for (int z = Math.min(z0, z1); z <= Math.max(z0, z1); z++) {
                    this.set(x, y, z, block);
                }
            }
        }
    }

    /** The same on the left and on the right. */
    void both(int x0, int y0, int z0, int x1, int y1, int z1, String block) {
        this.fill(x0, y0, z0, x1, y1, z1, block);
        this.fill(-x0, y0, z0, -x1, y1, z1, block);
    }

    /** Walls, a floor and a ceiling with nothing inside. The numbers are where those are. */
    void room(int x0, int y0, int z0, int x1, int y1, int z1, String wall, String floor, String ceiling) {
        this.fill(x0, y0, z0, x1, y1, z1, wall);
        this.fill(x0, y0, z0, x1, y0, z1, floor);
        this.fill(x0, y1, z0, x1, y1, z1, ceiling);
        this.fill(x0 + 1, y0 + 1, z0 + 1, x1 - 1, y1 - 1, z1 - 1, null);
    }

    void label(double x, double y, double z, String text, int color) {
        this.labels.add(new Label(x, y, z, text, color));
    }

    /** A desk to click: which way it's `facing` is where the person stands. */
    void console(int x, int y, int z, String facing, String what, String title, int color) {
        this.set(x, y, z, "lectern[facing=" + facing + "]");
        this.consoles.put(new BlockPos(x, y, z), what);
        this.label(x, y + 1.75, z, title, color);
    }

    /** Makes this block something to click. */
    void click(int x, int y, int z, String what) {
        this.consoles.put(new BlockPos(x, y, z), what);
    }

    void spot(String name, int x, int y, int z) {
        this.spots.computeIfAbsent(name, n -> new ArrayList<>()).add(new BlockPos(x, y, z));
    }

    List<BlockPos> spots(String name) {
        return this.spots.getOrDefault(name, List.of());
    }

    /** Its first place with this name. */
    BlockPos spot(String name) {
        return this.spots(name).getFirst();
    }
}
