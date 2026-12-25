package dev.stone.solsmod;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.mojang.serialization.JsonOps;
import dev.stone.solsmod.copycat.CopycatStairsBlock;
import dev.stone.solsmod.mixin.PolymerBlocksAccessor;
import eu.pb4.polymer.blocks.api.BlockModelType;
import eu.pb4.polymer.blocks.api.PolymerBlockModel;
import eu.pb4.polymer.blocks.api.PolymerBlockResourceUtils;
import eu.pb4.polymer.blocks.impl.DefaultModelData;
import eu.pb4.polymer.resourcepack.api.PolymerResourcePackUtils;
import eu.pb4.polymer.resourcepack.api.ResourcePackBuilder;
import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomModelData;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.Half;
import net.minecraft.world.level.block.state.properties.StairsShape;
import net.minecraft.world.phys.AABB;

/**
 * Copycat stairs and trapdoors in our resource pack, for players without Solsmod: the copied block's own textures, cut
 * to the copycat's shape. A display can only stretch a whole block into that shape, which squeezes its textures.
 * Every block has one item (solsmod:copycat/block) with a model for each shape, picked by the item's custom model data.
 */
final class CopycatModels {
    /** What a copycat that copies nothing looks like. */
    private static final String EMPTY = "empty";
    private static final String CUBE = "cube";
    /** How far (in pixels) the stairs are in front of the stand-in under them, so the two never flicker. */
    private static final float IN_FRONT = 0.15F;
    private static final Direction[] AROUND = {Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST};
    /** Each block's textures in the order of Direction: down, up, north, south, west, east (see tools/copycat-textures.py). */
    private static final Map<String, String[]> TEXTURES = new LinkedHashMap<>();
    private static final Map<BlockState, BlockState> INVISIBLE = new HashMap<>();

    /** @param stairs copycat stairs; @param trapdoor copycat trapdoor */
    static void init(Block stairs, Block trapdoor) {
        try (BufferedReader in = new BufferedReader(new InputStreamReader(
            CopycatModels.class.getResourceAsStream("/data/solsmod/copycat_textures.txt"), StandardCharsets.UTF_8))) {
            for (String line; (line = in.readLine()) != null; ) {
                String[] p = line.split(" ");
                Identifier id = p[0].equals("#") ? null : Identifier.withDefaultNamespace(p[0]);
                // other shapes can't be copied (CopycatPanelBlock.canCopy)
                if (id != null && BuiltInRegistries.BLOCK.containsKey(id)
                    && BuiltInRegistries.BLOCK.getValue(id).defaultBlockState().isCollisionShapeFullBlock(EmptyBlockGetter.INSTANCE, BlockPos.ZERO)) {
                    TEXTURES.put(p[0], sides(p));
                }
            }
        } catch (IOException e) {
            throw new IllegalStateException("couldn't read the copycat textures", e);
        }
        TEXTURES.put(EMPTY, sides(new String[]{EMPTY, "solsmod:block/copycat_panel"}));
        northStairs();
        for (BlockState st : stairs.getStateDefinition().getPossibleStates()) {
            BlockState hidden = PolymerBlockResourceUtils.requestEmpty(type(st));
            if (boxes(hidden).equals(boxes(st))) {
                INVISIBLE.put(st, hidden);
            }
        }
        for (BlockState st : trapdoor.getStateDefinition().getPossibleStates()) {
            BlockState hidden = st.getValue(BlockStateProperties.POWERED) ? null : trapdoor(st);
            if (hidden != null) {
                INVISIBLE.put(st, hidden);
                INVISIBLE.put(st.setValue(BlockStateProperties.POWERED, true), hidden);
            }
        }
        PolymerResourcePackUtils.RESOURCE_PACK_CREATION_EVENT.register(pack -> TEXTURES.keySet().forEach(name -> add(pack, name, stairs, trapdoor)));
    }

    /**
     * Polymer has 32 kinds of fire but only 31 names for them, so it puts the last one over straight stairs that face
     * north on a ceiling: you'd get fire, which you fall through. Gives those their stairs back, before anything asks for them.
     */
    private static void northStairs() {
        List<BlockState> spare = DefaultModelData.USABLE_STATES.get(BlockModelType.STAIRS_NORTH_TOP_STRAIGHT);
        if (spare.stream().allMatch(st -> st.is(Blocks.FIRE))) {
            BlockState shape = Blocks.OAK_STAIRS.defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH)
                .setValue(BlockStateProperties.HALF, Half.TOP);
            List<BlockState> waxed = new ArrayList<>();
            Blocks.CUT_COPPER_STAIRS.zipUnwaxedWaxed((unwaxed, w) -> waxed.add(w.withPropertiesOf(shape)));
            DefaultModelData.USABLE_STATES.put(BlockModelType.STAIRS_NORTH_TOP_STRAIGHT, waxed);
        }
    }

    /**
     * An invisible trapdoor that opens by hand. Polymer's own empty one is iron: a click does nothing to that, so the
     * player's game would go on and use what they hold as well (throw the pearl, place the torch). And it's turned like the
     * copycat, so what their game thinks it opens into, until the server says so, is one of these too.
     */
    private static BlockState trapdoor(BlockState copycat) {
        BlockState copper = Blocks.COPPER_TRAPDOOR.weathering().unaffected().withPropertiesOf(copycat);
        return PolymerBlocksAccessor.solsmod$creator().requestBlock(type(copycat), copper::equals,
            PolymerBlockModel.of(Identifier.fromNamespaceAndPath("polymer", "block/empty")));
    }

    private static List<AABB> boxes(BlockState st) {
        return st.getShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO).toAabbs();
    }

    private static String[] sides(String[] line) {
        String[] out = new String[6];
        for (int i = 0; i < 6; i++) {
            out[i] = line[line.length == 2 ? 1 : i + 1];
        }
        return out;
    }

    private static BlockModelType type(BlockState st) {
        boolean water = st.getValue(BlockStateProperties.WATERLOGGED);
        Direction facing = st.getValue(BlockStateProperties.HORIZONTAL_FACING);
        Half half = st.getValue(BlockStateProperties.HALF);
        if (st.getBlock() instanceof CopycatStairsBlock) {
            return BlockModelType.getStairs(facing, half, st.getValue(BlockStateProperties.STAIRS_SHAPE), water);
        }
        String side = st.getValue(BlockStateProperties.OPEN) ? facing.name() : half.name();
        return BlockModelType.valueOf("TRAPDOOR_" + side + (water ? "_WATERLOGGED" : ""));
    }

    private static String name(BlockState copied) {
        return copied == null ? EMPTY : BuiltInRegistries.BLOCK.getKey(copied.getBlock()).getPath();
    }

    /** Does our pack have this block (null for nothing) in this copycat's shape? The rest are stretched displays, like without the pack. */
    static boolean has(BlockState copied, BlockState copycat) {
        boolean vanilla = copied == null || BuiltInRegistries.BLOCK.getKey(copied.getBlock()).getNamespace().equals("minecraft");
        return vanilla && TEXTURES.containsKey(name(copied)) && (copied == null || !(copycat.getBlock() instanceof CopycatStairsBlock) || !hasOwnStairs(copied));
    }

    private static boolean hasOwnStairs(BlockState copied) {
        return SolsPolymer.stairsOf(copied, Blocks.OAK_STAIRS.defaultBlockState()) != null;
    }

    /** The copycat's shape without a look (with the resource pack), or null. */
    static BlockState invisible(BlockState copycat) {
        return INVISIBLE.get(copycat);
    }

    static Map<BlockState, BlockState> invisible() {
        return INVISIBLE;
    }

    /** Can you look through this block, so that a stand-in under it would show? */
    static boolean seeThrough(BlockState copied) {
        return copied != null && !copied.canOcclude();
    }

    // ---------------------------------------------------------------- shapes

    /** A copycat's shape, facing north, and how often it's turned to the right for the way this one faces. */
    record Shape(String name, int turns) {
        static Shape of(BlockState st) {
            Direction facing = st.getValue(BlockStateProperties.HORIZONTAL_FACING);
            int turns = Arrays.asList(AROUND).indexOf(facing);
            String half = st.getValue(BlockStateProperties.HALF) == Half.TOP ? "top" : "bottom";
            if (!(st.getBlock() instanceof CopycatStairsBlock)) {
                return st.getValue(BlockStateProperties.OPEN) ? new Shape("trapdoor_open", turns) : new Shape("trapdoor_" + half, 0);
            }
            StairsShape shape = st.getValue(BlockStateProperties.STAIRS_SHAPE);
            // a corner to the right is the one to the left, turned once more
            return switch (shape) {
                case STRAIGHT -> new Shape("stairs_" + half, turns);
                case OUTER_LEFT, OUTER_RIGHT -> new Shape("outer_" + half, (turns + (shape == StairsShape.OUTER_RIGHT ? 1 : 0)) % 4);
                case INNER_LEFT, INNER_RIGHT -> new Shape("inner_" + half, (turns + (shape == StairsShape.INNER_RIGHT ? 1 : 0)) % 4);
            };
        }
    }

    /** The boxes of every shape that has to be in the pack. */
    static Map<String, List<AABB>> shapes(Block stairs, Block trapdoor) {
        Map<String, List<AABB>> out = new LinkedHashMap<>();
        for (Block block : List.of(stairs, trapdoor)) {
            for (BlockState st : block.getStateDefinition().getPossibleStates()) {
                Shape shape = Shape.of(st);
                if (shape.turns() == 0) {
                    out.putIfAbsent(shape.name(), boxes(st));
                }
            }
        }
        return out;
    }

    /** Is this block the same from every side? If not, each way a copycat can face needs its own model. */
    private static boolean sameAround(String[] textures) {
        return Arrays.stream(AROUND).allMatch(d -> textures[d.ordinal()].equals(textures[Direction.NORTH.ordinal()]));
    }

    private static String model(String shape, int turns, String[] textures) {
        return turns == 0 || sameAround(textures) ? shape : shape + "_" + turns;
    }

    // ---------------------------------------------------------------- the item in a display

    /** The item that shows copied (null for nothing) in this copycat's shape. Turn it with {@link Shape#turns}. */
    static ItemStack item(BlockState copied, BlockState copycat, ServerLevel level, BlockPos pos) {
        String name = name(copied);
        Shape shape = Shape.of(copycat);
        String[] textures = TEXTURES.get(name);
        return item(name, model(shape.name(), shape.turns(), textures), tinted(textures) ? color(copied, level, pos) : null);
    }

    /**
     * The whole block, when a block display can't show it right: grass and leaves (always the same green there, not the
     * colour of the biome here), and a copycat that copies nothing (null). Null for all others.
     */
    static ItemStack cube(BlockState copied, ServerLevel level, BlockPos pos) {
        if (copied == null) {
            return item(EMPTY, CUBE, null);
        } else if (copied.getValueOrElse(BlockStateProperties.SNOWY, false)) {
            return null; // white sides, without a biome colour
        }
        return has(copied, SolsMod.COPYCAT_TRAPDOOR.defaultBlockState()) && tinted(TEXTURES.get(name(copied))) ? item(name(copied), CUBE, color(copied, level, pos)) : null;
    }

    private static ItemStack item(String name, String model, Integer color) {
        ItemStack out = new ItemStack(Items.STONE);
        out.set(DataComponents.ITEM_MODEL, Identifier.fromNamespaceAndPath("solsmod", "copycat/" + name));
        out.set(DataComponents.CUSTOM_MODEL_DATA, new CustomModelData(List.of(), List.of(), List.of(model), color == null ? List.of() : List.of(color)));
        return out;
    }

    private static boolean tinted(String[] textures) {
        return Arrays.stream(textures).anyMatch(t -> t.contains("*"));
    }

    private record Colors(int grass, int leaves) {
    }

    private static final Map<Biome, Colors> COLORS = new ConcurrentHashMap<>();

    /** What the game tints this block with here. The server doesn't have the biome colours, only what they're made from. */
    private static int color(BlockState copied, ServerLevel level, BlockPos pos) {
        if (copied.is(Blocks.SPRUCE_LEAVES)) {
            return 0x619961;
        } else if (copied.is(Blocks.BIRCH_LEAVES)) {
            return 0x80A755;
        } else if (copied.is(Blocks.MANGROVE_LEAVES)) {
            return 0x92C648;
        }
        Colors c = COLORS.computeIfAbsent(level.getBiome(pos).value(), biome -> {
            JsonObject json = Biome.NETWORK_CODEC.encodeStart(JsonOps.INSTANCE, biome).getOrThrow().getAsJsonObject();
            float warm = Math.clamp(biome.getBaseTemperature(), 0, 1);
            float wet = Math.clamp(json.get("downfall").getAsFloat(), 0, 1) * warm;
            var effects = biome.getSpecialEffects();
            int grass = effects.grassColorOverride().orElseGet(() -> blend(warm, wet, 0xBFB755, 0x47CD33, 0x80B497));
            grass = switch (effects.grassColorModifier()) {
                case NONE -> grass;
                case DARK_FOREST -> (grass & 0xFEFEFE) + 0x28340A >> 1;
                case SWAMP -> 0x6A7039;
            };
            return new Colors(grass, effects.foliageColorOverride().orElseGet(() -> blend(warm, wet, 0xAEA42A, 0x1ABF00, 0x60A17B)));
        });
        return copied.is(Blocks.GRASS_BLOCK) ? c.grass() : c.leaves();
    }

    /** The game's grass.png and foliage.png are three colours in the corners of a triangle: hot and dry, hot and wet, and cold. */
    private static int blend(float warm, float wet, int dryColor, int wetColor, int coldColor) {
        int out = 0;
        for (int shift = 0; shift <= 16; shift += 8) {
            out |= Math.round((dryColor >> shift & 255) * (warm - wet) + (wetColor >> shift & 255) * wet + (coldColor >> shift & 255) * (1 - warm)) << shift;
        }
        return out;
    }

    // ---------------------------------------------------------------- the pack

    private static void add(ResourcePackBuilder pack, String name, Block stairs, Block trapdoor) {
        String[] textures = TEXTURES.get(name);
        BlockState copied = name.equals(EMPTY) ? null : BuiltInRegistries.BLOCK.getValue(Identifier.withDefaultNamespace(name)).defaultBlockState();
        JsonArray cases = new JsonArray();
        Map<String, List<AABB>> shapes = shapes(stairs, trapdoor);
        if (tinted(textures) || copied == null) {
            shapes.put(CUBE, List.of(new AABB(0, 0, 0, 1, 1, 1)));
        }
        shapes.forEach((shape, boxes) -> {
            boolean isStairs = !shape.startsWith("trapdoor") && !shape.equals(CUBE);
            if (isStairs && copied != null && hasOwnStairs(copied)) {
                return;
            }
            // only stairs you can't look through have a stand-in under them that shows
            float grow = isStairs && !seeThrough(copied) ? IN_FRONT : 0;
            boolean turned = !sameAround(textures) && !shape.equals("trapdoor_top") && !shape.equals("trapdoor_bottom") && !shape.equals(CUBE);
            for (int turns = 0; turns < (turned ? 4 : 1); turns++) {
                String file = "copycat/" + name + "/" + model(shape, turns, textures);
                pack.addStringData("assets/solsmod/models/" + file + ".json", json(boxes, textures, turns, grow).toString());
                JsonObject model = new JsonObject();
                model.addProperty("type", "minecraft:model");
                model.addProperty("model", "solsmod:" + file);
                if (tinted(textures)) {
                    JsonObject tint = new JsonObject();
                    tint.addProperty("type", "minecraft:custom_model_data");
                    tint.addProperty("index", 0);
                    tint.addProperty("default", 0x91BD59);
                    JsonArray tints = new JsonArray();
                    tints.add(tint);
                    model.add("tints", tints);
                }
                JsonObject c = new JsonObject();
                c.addProperty("when", model(shape, turns, textures));
                c.add("model", model);
                cases.add(c);
            }
        });
        JsonObject select = new JsonObject();
        select.addProperty("type", "minecraft:select");
        select.addProperty("property", "minecraft:custom_model_data");
        select.addProperty("index", 0);
        select.add("cases", cases);
        JsonObject item = new JsonObject();
        item.add("model", select);
        pack.addStringData("assets/solsmod/items/copycat/" + name + ".json", item.toString());
    }

    /** One flat piece of a shape's outside: the side it's on, and its corners in pixels. */
    record Face(Direction side, float[] from, float[] to) {
    }

    /** The outside of these boxes, without the parts where they touch each other (you'd see those through glass). */
    static List<Face> faces(List<AABB> boxes) {
        List<Face> out = new ArrayList<>();
        if (boxes.size() == 1) {
            AABB b = boxes.getFirst();
            float[] from = {(float) b.minX * 16, (float) b.minY * 16, (float) b.minZ * 16};
            float[] to = {(float) b.maxX * 16, (float) b.maxY * 16, (float) b.maxZ * 16};
            for (Direction side : Direction.values()) {
                out.add(flat(side, from.clone(), to.clone()));
            }
            return out;
        }
        // stairs: which eighths of the block are filled
        for (Direction side : Direction.values()) {
            int axis = side.getAxis().ordinal();
            for (int layer = 0; layer < 2; layer++) {
                boolean[][] open = new boolean[2][2];
                for (int u = 0; u < 2; u++) {
                    for (int v = 0; v < 2; v++) {
                        int[] at = eighth(axis, layer, u, v);
                        int[] next = at.clone();
                        next[axis] += side.getAxisDirection().getStep();
                        open[u][v] = filled(boxes, at) && !filled(boxes, next);
                    }
                }
                if (open[0][0] && open[0][1] && open[1][0] && open[1][1]) {
                    out.add(part(side, axis, layer, 0, 0, 1, 1));
                    continue;
                }
                for (int u = 0; u < 2; u++) {
                    if (open[u][0] && open[u][1]) {
                        out.add(part(side, axis, layer, u, 0, u, 1));
                        open[u][0] = open[u][1] = false;
                    }
                }
                for (int v = 0; v < 2; v++) {
                    if (open[0][v] && open[1][v]) {
                        out.add(part(side, axis, layer, 0, v, 1, v));
                    } else if (open[0][v] || open[1][v]) {
                        int u = open[0][v] ? 0 : 1;
                        out.add(part(side, axis, layer, u, v, u, v));
                    }
                }
            }
        }
        return out;
    }

    private static int[] eighth(int axis, int layer, int u, int v) {
        return axis == 0 ? new int[]{layer, u, v} : axis == 1 ? new int[]{u, layer, v} : new int[]{u, v, layer};
    }

    private static boolean filled(List<AABB> boxes, int[] at) {
        return boxes.stream().anyMatch(b -> b.contains(at[0] * 0.5 + 0.25, at[1] * 0.5 + 0.25, at[2] * 0.5 + 0.25));
    }

    private static Face part(Direction side, int axis, int layer, int u0, int v0, int u1, int v1) {
        int[] a = eighth(axis, layer, u0, v0);
        int[] b = eighth(axis, layer, u1, v1);
        return flat(side, new float[]{a[0] * 8, a[1] * 8, a[2] * 8}, new float[]{b[0] * 8 + 8, b[1] * 8 + 8, b[2] * 8 + 8});
    }

    private static Face flat(Direction side, float[] from, float[] to) {
        int axis = side.getAxis().ordinal();
        if (side.getAxisDirection() == Direction.AxisDirection.POSITIVE) {
            from[axis] = to[axis];
        } else {
            to[axis] = from[axis];
        }
        return new Face(side, from, to);
    }

    private static JsonObject json(List<AABB> boxes, String[] textures, int turns, float grow) {
        JsonObject names = new JsonObject();
        Map<String, String> refs = new LinkedHashMap<>();
        JsonArray elements = new JsonArray();
        for (Face f : faces(boxes)) {
            Direction seen = f.side();
            for (int i = 0; i < turns && seen.getAxis().isHorizontal(); i++) {
                seen = seen.getClockWise();
            }
            for (String layer : textures[seen.ordinal()].split("\\+")) {
                String texture = layer.replace("*", "");
                String ref = refs.computeIfAbsent(texture, t -> {
                    String n = "t" + refs.size();
                    names.addProperty(n, t);
                    return n;
                });
                JsonObject face = new JsonObject();
                face.add("uv", array(uv(f)));
                face.addProperty("texture", "#" + ref);
                if (layer.startsWith("*")) {
                    face.addProperty("tintindex", 0);
                }
                JsonObject side = new JsonObject();
                side.add(f.side().getSerializedName(), face);
                float[] from = f.from().clone();
                float[] to = f.to().clone();
                int axis = f.side().getAxis().ordinal();
                for (int i = 0; i < 3; i++) {
                    // outwards, and as much longer, so there's no gap where two faces meet
                    from[i] += i == axis ? f.side().getAxisDirection().getStep() * grow : -grow;
                    to[i] += i == axis ? f.side().getAxisDirection().getStep() * grow : grow;
                }
                JsonObject element = new JsonObject();
                element.add("from", array(from));
                element.add("to", array(to));
                element.add("faces", side);
                elements.add(element);
            }
        }
        names.addProperty("particle", "#t0");
        JsonObject out = new JsonObject();
        out.add("textures", names);
        out.add("elements", elements);
        return out;
    }

    /** The part of the texture that's at this place on a full block. */
    private static float[] uv(Face f) {
        float[] a = f.from();
        float[] b = f.to();
        return switch (f.side()) {
            case DOWN -> new float[]{a[0], 16 - b[2], b[0], 16 - a[2]};
            case UP -> new float[]{a[0], a[2], b[0], b[2]};
            case NORTH -> new float[]{16 - b[0], 16 - b[1], 16 - a[0], 16 - a[1]};
            case SOUTH -> new float[]{a[0], 16 - b[1], b[0], 16 - a[1]};
            case WEST -> new float[]{a[2], 16 - b[1], b[2], 16 - a[1]};
            case EAST -> new float[]{16 - b[2], 16 - b[1], 16 - a[2], 16 - a[1]};
        };
    }

    private static JsonArray array(float[] values) {
        JsonArray out = new JsonArray();
        for (float v : values) {
            out.add(v);
        }
        return out;
    }

    private CopycatModels() {
    }
}
