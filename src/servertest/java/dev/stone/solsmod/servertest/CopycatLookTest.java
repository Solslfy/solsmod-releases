package dev.stone.solsmod.servertest;

import static dev.stone.solsmod.servertest.ServerTests.check;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.stone.solsmod.SolsMod;
import dev.stone.solsmod.copycat.CopycatPanelBlock;
import dev.stone.solsmod.copycat.CopycatTrapdoorBlockEntity;
import eu.pb4.polymer.resourcepack.api.PolymerResourcePackUtils;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** Copycat stairs and trapdoors for players on another version (or without Solsmod): the copied block, never oak (or anything else) under it. */
final class CopycatLookTest {
    /** How far in front of the oak the copied block has to be. Closer than this they flicker through each other. */
    private static final double IN_FRONT = 0.008;

    static void register(Map<String, ServerTests.Test> tests) {
        // stone bricks and quartz blocks have their own stairs, obsidian doesn't, and bamboo stairs are made of bamboo planks
        // a crafting table isn't the same on every side, grass has two layers in the colour of the biome, and an observer isn't in the pack
        for (Block copied : List.of(Blocks.STONE_BRICKS, Blocks.QUARTZ_BLOCK, Blocks.OBSIDIAN, Blocks.BAMBOO_BLOCK, Blocks.GLASS, Blocks.CRAFTING_TABLE, Blocks.GRASS_BLOCK, Blocks.OBSERVER)) {
            tests.put("copycat: the stand-in never shows through " + copied.getName().getString(), t -> covers(t, copied.defaultBlockState(), true));
        }
        tests.put("copycat: the stand-in never shows through Obsidian without the resource pack", t -> covers(t, Blocks.OBSIDIAN.defaultBlockState(), false));
        tests.put("copycat: every block has its real textures in the pack", CopycatLookTest::everyBlock);
        tests.put("copycat: no holes in the ground behind glass stairs", CopycatLookTest::behindGlass);
        tests.put("copycat: one that copies nothing isn't oak", t -> covers(t, null, true));
        tests.put("copycat: one that copies nothing isn't oak without the resource pack", t -> covers(t, null, false));
    }

    /** @param copied what they all copy, null for nothing */
    private static void covers(ServerTests t, BlockState copied, boolean pack) {
        TestClient c = t.join("Copycat", pack);
        t.safe(c);
        ServerLevel level = t.fromServer(() -> t.player(c).level());
        BlockPos start = t.fromServer(() -> t.player(c).blockPosition().offset(-8, 6, -8));
        Map<BlockPos, BlockState> placed = new LinkedHashMap<>();
        t.onServer(() -> {
            for (Block block : List.of(SolsMod.COPYCAT_STAIRS, SolsMod.COPYCAT_TRAPDOOR)) {
                for (BlockState state : block.getStateDefinition().getPossibleStates()) {
                    int i = placed.size();
                    BlockPos pos = start.offset(i % 9 * 2, i / 81 * 2, i / 9 % 9 * 2);
                    placed.put(pos, state);
                    level.setBlock(pos, state, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
                    ((CopycatTrapdoorBlockEntity)level.getBlockEntity(pos)).setCopied(copied);
                }
            }
        });
        try {
            looksRight(t, c, pack, placed, copied, "after placing them");
            // like clicking one: the server sends the block again
            t.onServer(() -> placed.forEach((pos, state) -> level.sendBlockUpdated(pos, state, state, Block.UPDATE_ALL)));
            looksRight(t, c, pack, placed, copied, "after the server sent them again");
            // someone who gets them with the chunk instead of as a change
            TestClient later = t.join("Copycat2", pack);
            t.safe(later);
            looksRight(t, later, pack, placed, copied, "for someone who joined later");
            // the material changes and nothing else
            BlockState other = copied == null ? Blocks.OBSIDIAN.defaultBlockState() : null;
            t.onServer(() -> placed.keySet().forEach(pos -> ((CopycatTrapdoorBlockEntity)level.getBlockEntity(pos)).setCopied(other)));
            looksRight(t, c, pack, placed, other, "after what they copy changed");
        } finally {
            t.onServer(() -> placed.keySet().forEach(pos -> level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS)));
        }
    }

    private static void looksRight(ServerTests t, TestClient c, boolean pack, Map<BlockPos, BlockState> placed, BlockState copies, String when) {
        BlockState copied = copies == null ? Blocks.POLISHED_DEEPSLATE.defaultBlockState() : copies;
        Block stairs = copies == null ? Blocks.POLISHED_DEEPSLATE_STAIRS : copied.is(Blocks.STONE_BRICKS) ? Blocks.STONE_BRICK_STAIRS : copied.is(Blocks.QUARTZ_BLOCK) ? Blocks.QUARTZ_STAIRS : null;
        // first the server's turn to send what changed, then however long it takes to arrive: the chunk of someone who just joined can be late
        int sent = t.fromServer(t.server::getTickCount) + 30;
        t.waitFor("the server to send the copycats", () -> t.server.getTickCount() > sent);
        long until = System.currentTimeMillis() + 20000;
        List<String> wrong = wrong(t.server.overworld(), c, pack, placed, copies, stairs);
        while (!wrong.isEmpty() && System.currentTimeMillis() < until) {
            ServerTests.sleep(250);
            wrong = wrong(t.server.overworld(), c, pack, placed, copies, stairs);
        }
        check(wrong.isEmpty(), wrong.size() + " of " + placed.size() + " show the stand-in " + when + ", like " + (wrong.isEmpty() ? "" : wrong.getFirst()));
    }

    private static List<String> wrong(ServerLevel level, TestClient c, boolean pack, Map<BlockPos, BlockState> placed, BlockState copies, Block stairs) {
        List<String> wrong = new ArrayList<>();
        BlockState copied = copies == null ? Blocks.POLISHED_DEEPSLATE.defaultBlockState() : copies;
        boolean model = pack && !copied.is(Blocks.OBSERVER);
        placed.forEach((pos, state) -> {
            if (stairs != null && state.is(SolsMod.COPYCAT_STAIRS)) {
                // the real stairs in the world itself: nothing under them to flicker, from any distance
                String over = copies == null && pack ? model(c, pos, state, "empty", true) : c.itemDisplays(pos).isEmpty() ? null : "it has " + c.itemDisplays(pos);
                if (over != null) {
                    wrong.add(state + ": " + over);
                } else if (!stairs.withPropertiesOf(state).equals(c.blockInWorld(pos, level)) || !c.displays(pos).isEmpty()) {
                    wrong.add(state + " is " + c.blockInWorld(pos, level) + " with " + c.displays(pos).size() + " displays");
                }
                return;
            }
            BlockState standIn = c.blockInWorld(pos, level);
            if (model) {
                boolean hidden = state.is(SolsMod.COPYCAT_TRAPDOOR) || copied.is(Blocks.GLASS);
                String why = model(c, pos, state, copies == null ? "empty" : BuiltInRegistries.BLOCK.getKey(copies.getBlock()).getPath(), !hidden);
                if (state.is(SolsMod.COPYCAT_TRAPDOOR) && !opens(standIn, state)) {
                    wrong.add(state + " is " + standIn + ", which doesn't open like it");
                } else if (standIn == null || !boxes(standIn).equals(boxes(state)) || hidden != invisible(standIn) || !hidden && !likeIt(standIn, copied)) {
                    wrong.add(state + " is " + standIn);
                } else if (why != null || !c.displays(pos).isEmpty()) {
                    wrong.add(state + ": " + why + ", " + c.displays(pos));
                }
                return;
            }
            String shows = showsThrough(c, pos, boxes(state));
            if (standIn == null || !boxes(standIn).equals(boxes(state)) || !likeIt(standIn, copied) || !c.itemDisplays(pos).isEmpty()) {
                wrong.add(state + " is " + standIn);
            } else if (c.displays(pos).stream().anyMatch(d -> !d.block().equals(copied))) {
                wrong.add(state + " shows " + c.displays(pos));
            } else if (shows != null) {
                wrong.add(state + " at " + shows);
            } else if (c.displays(pos).stream().anyMatch(d -> d.viewRange() < 2.5F)) {
                wrong.add(state + " turns into the stand-in when you're a few chunks away");
            }
        });
        return wrong;
    }

    /**
     * Does a click open this stand-in in the player's own game, into one you can't see either? An iron trapdoor doesn't:
     * their game would also use the item they hold.
     */
    private static boolean opens(BlockState standIn, BlockState copycat) {
        return standIn != null && standIn.getBlock() instanceof net.minecraft.world.level.block.TrapDoorBlock && !standIn.is(Blocks.IRON_TRAPDOOR)
            && standIn.getBlock().withPropertiesOf(copycat.setValue(BlockStateProperties.POWERED, false)).equals(standIn) && invisible(standIn.cycle(BlockStateProperties.OPEN));
    }

    /** Is this one of the vanilla states that our pack doesn't draw? (Like copper trapdoors: Polymer sends those as the waxed ones, which look the same.) */
    private static boolean invisible(BlockState state) {
        return INVISIBLE.computeIfAbsent(state, CopycatLookTest::isEmpty);
    }

    private static boolean isEmpty(BlockState state) {
        try {
            String name = BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath();
            JsonObject variants = json("assets/minecraft/blockstates/" + name + ".json").getAsJsonObject("variants");
            return variants.entrySet().stream().anyMatch(e -> e.getValue().toString().contains("empty")
                && java.util.Arrays.stream(e.getKey().split(",")).allMatch(p -> state.toString().contains(p)));
        } catch (AssertionError e) {
            return false; // the pack doesn't change this block
        }
    }

    private static ZipFile pack;

    /** A file of the resource pack that players get. */
    private static JsonObject json(String path) {
        try {
            if (pack == null) {
                pack = new ZipFile(PolymerResourcePackUtils.getMainPath().toFile());
            }
            ZipEntry e = pack.getEntry(path);
            check(e != null, "the pack doesn't have " + path);
            return JsonParser.parseString(new String(pack.getInputStream(e).readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static final Map<BlockState, Boolean> INVISIBLE = new java.util.HashMap<>();
    private static final Map<String, JsonObject> MODELS = new java.util.HashMap<>();

    /**
     * What's wrong with the item display of this copycat's model, or null: it has to be the outside of the copycat's shape,
     * a bit in front of a stand-in that shows, with the textures at their real size.
     */
    private static String model(TestClient c, BlockPos pos, BlockState state, String block, boolean inFront) {
        if (c.itemDisplays(pos).size() != 1) {
            return "it has " + c.itemDisplays(pos);
        }
        TestClient.ItemDisplay d = c.itemDisplays(pos).getFirst();
        if (!("solsmod:copycat/" + block).equals(String.valueOf(d.item().get(DataComponents.ITEM_MODEL))) || d.viewRange() < 2.5F
            || d.scale().distance(1, 1, 1) > 0.001F) {
            return d.toString();
        }
        String shape = d.item().get(DataComponents.CUSTOM_MODEL_DATA).getString(0);
        JsonObject model = MODELS.computeIfAbsent(block + "/" + shape, k -> json("assets/solsmod/models/copycat/" + k + ".json"));
        List<AABB> boxes = boxes(state);
        List<Object[]> faces = new ArrayList<>();
        for (JsonElement e : model.getAsJsonArray("elements")) {
            JsonObject o = e.getAsJsonObject();
            Vector3f from = corner(o.getAsJsonArray("from"));
            Vector3f to = corner(o.getAsJsonArray("to"));
            var face = o.getAsJsonObject("faces").entrySet().iterator().next();
            Direction side = Direction.byName(face.getKey());
            JsonArray uv = face.getValue().getAsJsonObject().getAsJsonArray("uv");
            Vector3f size = new Vector3f(to).sub(from);
            float wide = side.getAxis() == Direction.Axis.X ? size.z() : size.x();
            float high = side.getAxis() == Direction.Axis.Y ? size.z() : size.y();
            if (Math.abs(uv.get(2).getAsFloat() - uv.get(0).getAsFloat() - wide * 16) > 0.31F || Math.abs(uv.get(3).getAsFloat() - uv.get(1).getAsFloat() - high * 16) > 0.31F) {
                return "the texture is stretched: " + o;
            }
            // an item display shows its model turned around its middle by half a turn, and then the way it's turned itself
            Quaternionf turn = new Quaternionf(d.turn()).rotateY((float)Math.PI);
            Vector3f a = turn.transform(from.sub(0.5F, 0.5F, 0.5F)).add(0.5F, 0.5F, 0.5F);
            Vector3f b = turn.transform(to.sub(0.5F, 0.5F, 0.5F)).add(0.5F, 0.5F, 0.5F);
            faces.add(new Object[]{Direction.getApproximateNearest(new Vec3(turn.transform(new Vector3f(side.getUnitVec3f())))),
                new AABB(a.x(), a.y(), a.z(), b.x(), b.y(), b.z()).inflate(0.001)});
        }
        double front = inFront ? IN_FRONT : 0;
        for (AABB b : boxes) {
            for (Direction side : Direction.values()) {
                for (double u : new double[]{0.04, 0.27, 0.73, 0.96}) {
                    for (double v : new double[]{0.04, 0.27, 0.73, 0.96}) {
                        Vec3 p = new Vec3(side.getAxis() == Direction.Axis.X ? side.getStepX() > 0 ? b.maxX : b.minX : b.minX + u * b.getXsize(),
                            side.getAxis() == Direction.Axis.Y ? side.getStepY() > 0 ? b.maxY : b.minY : b.minY + (side.getAxis() == Direction.Axis.X ? u : v) * b.getYsize(),
                            side.getAxis() == Direction.Axis.Z ? side.getStepZ() > 0 ? b.maxZ : b.minZ : b.minZ + v * b.getZsize());
                        boolean outside = boxes.stream().noneMatch(o -> o.inflate(1.0E-4).contains(p.add(side.getUnitVec3().scale(0.002))));
                        // from right in front of it, is the first thing behind you the model?
                        AABB ray = new AABB(p.add(side.getUnitVec3().scale(front)), p.add(side.getUnitVec3().scale(0.0125)));
                        boolean covered = faces.stream().anyMatch(f -> f[0] == side && ((AABB)f[1]).intersects(ray.inflate(1.0E-5)));
                        if (outside != covered) {
                            return (outside ? "nothing is drawn at " : "a side that can't be seen is drawn at ") + p + " (" + side + "), " + shape;
                        }
                    }
                }
            }
        }
        return null;
    }

    private static Vector3f corner(JsonArray a) {
        return new Vector3f(a.get(0).getAsFloat(), a.get(1).getAsFloat(), a.get(2).getAsFloat()).div(16);
    }

    /** Whatever can be copied is in the pack, but for a few with turned or cut textures, which are still stretched. */
    private static void everyBlock(ServerTests t) {
        t.onServer(() -> {
            ServerLevel level = t.server.overworld();
            List<String> missing = new ArrayList<>();
            for (Block block : BuiltInRegistries.BLOCK) {
                String name = BuiltInRegistries.BLOCK.getKey(block).getPath();
                if (BuiltInRegistries.BLOCK.getKey(block).getNamespace().equals("minecraft") && block.asItem() instanceof net.minecraft.world.item.BlockItem
                    && CopycatPanelBlock.canCopy(block.defaultBlockState(), level, BlockPos.ZERO)
                    && !name.endsWith("_glazed_terracotta") && !List.of("observer", "piston", "sticky_piston", "dried_kelp_block", "mud_bricks", "chorus_flower").contains(name)) {
                    try {
                        JsonObject item = json("assets/solsmod/items/copycat/" + name + ".json");
                        for (JsonElement e : item.getAsJsonObject("model").getAsJsonArray("cases")) {
                            json("assets/solsmod/models/" + e.getAsJsonObject().getAsJsonObject("model").get("model").getAsString().replace("solsmod:", "") + ".json");
                        }
                    } catch (AssertionError | RuntimeException e) {
                        missing.add(name);
                    }
                }
            }
            for (Block leaves : List.of(Blocks.CHERRY_LEAVES, Blocks.PALE_OAK_LEAVES, Blocks.AZALEA_LEAVES, Blocks.OAK_LEAVES, Blocks.GRASS_BLOCK)) {
                String name = BuiltInRegistries.BLOCK.getKey(leaves).getPath();
                boolean tinted = json("assets/solsmod/items/copycat/" + name + ".json").toString().contains("tints");
                check(tinted == (leaves == Blocks.OAK_LEAVES || leaves == Blocks.GRASS_BLOCK), name + (tinted ? " has" : " doesn't have") + " the colour of the biome");
            }
            check(missing.isEmpty(), "run tools/copycat-textures.py again, these aren't in the pack: " + missing);
        });
    }

    /** Invisible stairs hide the side of the ground they're on. Through glass you'd look into the ground, so it's drawn again. */
    private static void behindGlass(ServerTests t) {
        TestClient c = t.join("GlassStairs", true);
        t.safe(c);
        ServerLevel level = t.fromServer(() -> t.player(c).level());
        BlockPos pos = t.fromServer(() -> t.player(c).blockPosition().offset(2, 6, 2));
        BlockState stairs = SolsMod.COPYCAT_STAIRS.defaultBlockState();
        Direction back = stairs.getValue(net.minecraft.world.level.block.StairBlock.FACING);
        t.onServer(() -> {
            level.setBlock(pos.below(), Blocks.STONE.defaultBlockState(), Block.UPDATE_CLIENTS);
            level.setBlock(pos.relative(back), Blocks.DIRT.defaultBlockState(), Block.UPDATE_CLIENTS);
            level.setBlock(pos.relative(back.getOpposite()), Blocks.DIRT.defaultBlockState(), Block.UPDATE_CLIENTS);
            level.setBlock(pos.above(), Blocks.GLASS.defaultBlockState(), Block.UPDATE_CLIENTS);
            level.setBlock(pos, stairs, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
            ((CopycatTrapdoorBlockEntity)level.getBlockEntity(pos)).setCopied(Blocks.GLASS.defaultBlockState());
        });
        try {
            t.waitFor("the ground and the wall behind the stairs", () -> drawnAt(c, pos).equals(Map.of(pos.below(), Blocks.STONE, pos.relative(back), Blocks.DIRT)));
            t.onServer(() -> level.setBlock(pos.below(), Blocks.GOLD_BLOCK.defaultBlockState(), Block.UPDATE_CLIENTS));
            t.waitFor("the new ground", () -> drawnAt(c, pos).equals(Map.of(pos.below(), Blocks.GOLD_BLOCK, pos.relative(back), Blocks.DIRT)));
            t.onServer(() -> level.setBlock(pos.below(), Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS));
            t.waitFor("the ground to be gone", () -> drawnAt(c, pos).equals(Map.of(pos.relative(back), Blocks.DIRT)));
        } finally {
            t.onServer(() -> BlockPos.betweenClosed(pos.offset(-1, -1, -1), pos.offset(1, 1, 1)).forEach(p -> level.setBlock(p, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS)));
        }
    }

    /** The whole blocks that this copycat's displays draw, and where. */
    private static Map<BlockPos, Block> drawnAt(TestClient c, BlockPos pos) {
        Map<BlockPos, Block> out = new java.util.HashMap<>();
        for (TestClient.BlockDisplay d : c.displays(pos)) {
            if (d.scale().x() < 0.99F || d.scale().x() >= 1) {
                return Map.of();
            }
            out.put(BlockPos.containing(d.pos().add(d.move().x() + 0.5, d.move().y() + 0.5, d.move().z() + 0.5)), d.block().getBlock());
        }
        return out;
    }

    /** A spot on the outside of the stand-in (drawn as these boxes) that no display is in front of, or null when it's all covered. */
    static String showsThrough(TestClient c, BlockPos pos, List<AABB> standIn) {
        List<AABB> shown = new ArrayList<>();
        for (TestClient.BlockDisplay d : c.displays(pos)) {
            Vec3 at = d.pos().subtract(Vec3.atLowerCornerOf(pos)).add(d.move().x(), d.move().y(), d.move().z());
            for (AABB b : boxes(d.block())) {
                shown.add(new AABB(b.minX * d.scale().x(), b.minY * d.scale().y(), b.minZ * d.scale().z(),
                    b.maxX * d.scale().x(), b.maxY * d.scale().y(), b.maxZ * d.scale().z()).move(at));
            }
        }
        for (AABB b : standIn) {
            for (Direction side : Direction.values()) {
                for (double u = 0.05; u < 1; u += 0.1) {
                    for (double v = 0.05; v < 1; v += 0.1) {
                        Vec3 p = switch (side.getAxis()) {
                            case X -> new Vec3(side == Direction.EAST ? b.maxX : b.minX, b.minY + u * b.getYsize(), b.minZ + v * b.getZsize());
                            case Y -> new Vec3(b.minX + u * b.getXsize(), side == Direction.UP ? b.maxY : b.minY, b.minZ + v * b.getZsize());
                            case Z -> new Vec3(b.minX + u * b.getXsize(), b.minY + v * b.getYsize(), side == Direction.SOUTH ? b.maxZ : b.minZ);
                        };
                        Vec3 front = p.add(side.getStepX() * IN_FRONT, side.getStepY() * IN_FRONT, side.getStepZ() * IN_FRONT);
                        if (standIn.stream().noneMatch(o -> o.contains(front)) && shown.stream().noneMatch(o -> o.contains(front))) {
                            return p + " (" + side + " side)";
                        }
                    }
                }
            }
        }
        return null;
    }

    /** Is the stand-in about as dark or light as what's copied? Never oak, unless that's closest: crafting tables are on the map in its colour. */
    private static boolean likeIt(BlockState standIn, BlockState copied) {
        int has = brightness(standIn);
        int want = copied.is(Blocks.GLASS) ? 255 : brightness(copied);
        return (copied.is(Blocks.CRAFTING_TABLE) || copied.is(Blocks.GRASS_BLOCK) || !standIn.is(Blocks.OAK_STAIRS) && !standIn.is(Blocks.OAK_TRAPDOOR)) && Math.abs(has - want) < 60;
    }

    private static int brightness(BlockState state) {
        int c = state.getBlock().defaultMapColor().col;
        return ((c >> 16 & 255) + (c >> 8 & 255) + (c & 255)) / 3;
    }

    private static List<AABB> boxes(BlockState state) {
        return state.getShape(EmptyBlockGetter.INSTANCE, BlockPos.ZERO).toAabbs();
    }

    private CopycatLookTest() {
    }
}
