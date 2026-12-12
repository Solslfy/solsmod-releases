package dev.stone.solsmod.pearl;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Map.Entry;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;

public final class Blueprint {
    private static final int MAX_BLOCKS = 250000;
    private final ServerLevel level;
    private final ServerPlayer player;
    private final Blueprint.Frame frame;
    private final NpcTemplates.Shape shape = new NpcTemplates.Shape();
    private final Map<Long, BlockState> local = new HashMap<>();
    private final List<String> problems = new ArrayList<>();
    private final Map<String, Blueprint.Pick> picks = new HashMap<>();
    private final HolderLookup<Block> lookup;
    private int minX = Integer.MAX_VALUE;
    private int minY = Integer.MAX_VALUE;
    private int minZ = Integer.MAX_VALUE;
    private int maxX = Integer.MIN_VALUE;
    private int maxY = Integer.MIN_VALUE;
    private int maxZ = Integer.MIN_VALUE;

    private Blueprint(ServerPlayer player, BlockPos origin, Direction facing) {
        this.player = player;
        this.level = player.level();
        this.frame = new Blueprint.Frame(origin, facing);
        this.lookup = this.level.registryAccess().lookupOrThrow(Registries.BLOCK);
    }

    public static String build(ServerPlayer player, JsonObject bp) {
        Direction facing = player.getDirection();
        if (bp.has("facing")) {
            Direction d = Direction.byName(bp.get("facing").getAsString().toLowerCase(Locale.ROOT));
            if (d != null && d.getAxis().isHorizontal()) {
                facing = d;
            }
        }

        JsonElement o = bp.get("origin");
        BlockPos origin;
        if (o != null && o.isJsonArray() && o.getAsJsonArray().size() == 3) {
            JsonArray a = o.getAsJsonArray();
            origin = new BlockPos(a.get(0).getAsInt(), a.get(1).getAsInt(), a.get(2).getAsInt());
        } else {
            boolean here = o != null && o.isJsonPrimitive() && o.getAsString().equalsIgnoreCase("here");
            int ahead = bp.has("distance") ? bp.get("distance").getAsInt() : 3;
            BlockPos base = here ? player.blockPosition() : player.blockPosition().relative(facing, ahead);
            int gy = NpcTemplates.groundY(player.level(), base.getX(), player.getBlockY(), base.getZ());
            origin = new BlockPos(base.getX(), gy, base.getZ());
        }

        Blueprint b = new Blueprint(player, origin, facing);
        JsonArray ops = bp.has("ops") && bp.get("ops").isJsonArray() ? bp.getAsJsonArray("ops") : new JsonArray();

        try {
            b.runOps(ops, Blueprint.Local.NONE);
        } catch (Blueprint.TooBig var11) {
            return "Blueprint NOT built: it has over 250000 blocks. Make it smaller or build it in parts.";
        }

        if (b.shape.blocks.isEmpty()) {
            return "Blueprint made no blocks. " + String.join("; ", b.problems);
        } else {
            boolean npc = bp.has("mode") && bp.get("mode").getAsString().equalsIgnoreCase("npc");
            StringBuilder out = new StringBuilder();
            if (npc) {
                String[] msg = new String[1];
                NpcBuild.queue(player, b.shape.tasks(), msg);
                out.append("Queued for the NPCs: ").append(msg[0]);
                if (bp.has("workers")) {
                    int w = bp.get("workers").getAsInt();
                    out.append(" Workers: ").append(NpcBrain.setWorkers(player, w)).append(" NPCs on it.");
                }
            } else {
                int n = NpcTemplateCommands.placeNow(b.level, player.getUUID(), b.shape);
                out.append("Built ").append(n).append(" blocks (the user can /solsmod-undo it).");
            }

            BlockPos w0 = b.frame.at(b.minX, b.minY, b.minZ);
            BlockPos w1 = b.frame.at(b.maxX, b.maxY, b.maxZ);
            out.append(
                String.format(
                    " Size %d wide (x) x %d tall (y) x %d deep (z). Local origin (0,0,0) = world %d %d %d; world box %d %d %d to %d %d %d.",
                    b.maxX - b.minX + 1,
                    b.maxY - b.minY + 1,
                    b.maxZ - b.minZ + 1,
                    origin.getX(),
                    origin.getY(),
                    origin.getZ(),
                    Math.min(w0.getX(), w1.getX()),
                    Math.min(w0.getY(), w1.getY()),
                    Math.min(w0.getZ(), w1.getZ()),
                    Math.max(w0.getX(), w1.getX()),
                    Math.max(w0.getY(), w1.getY()),
                    Math.max(w0.getZ(), w1.getZ())
                )
            );
            if (!b.problems.isEmpty()) {
                out.append("\nPROBLEMS (fix these): ").append(String.join("; ", b.problems.subList(0, Math.min(12, b.problems.size()))));
            }

            out.append('\n').append(b.views());
            return out.toString();
        }
    }

    private void runOps(JsonArray ops, Blueprint.Local t) {
        for (JsonElement e : ops) {
            if (e.isJsonObject()) {
                JsonObject op = e.getAsJsonObject();
                String name = op.has("op") ? op.get("op").getAsString().toLowerCase(Locale.ROOT) : "?";

                try {
                    switch (name) {
                        case "box":
                        case "fill":
                            this.box(op, t);
                            break;
                        case "clear": {
                            int[] a = xyz(op, "from");
                            int[] b = xyz(op, "to");
                            this.fillBox(a, b, Blocks.AIR.defaultBlockState(), t);
                            break;
                        }
                        case "set":
                        case "block": {
                            int[] a = xyz(op, "at");
                            Blueprint.Pick p = this.pick(op);
                            this.put(a[0], a[1], a[2], p.at(a[0], a[1], a[2]), t);
                            break;
                        }
                        case "line":
                            this.line(op, t);
                            break;
                        case "cylinder":
                            this.cylinder(op, t);
                            break;
                        case "sphere":
                        case "dome":
                        case "ellipsoid":
                            this.sphere(op, t, name.equals("dome"));
                            break;
                        case "cone":
                            this.cone(op, t);
                            break;
                        case "roof":
                            this.roof(op, t);
                            break;
                        case "layers":
                            this.layers(op, t);
                            break;
                        case "pixels":
                            this.pixels(op, t);
                            break;
                        case "door":
                            this.door(op, t);
                            break;
                        case "tree":
                            this.tree(op, t);
                            break;
                        case "mirror":
                            String axis = op.has("axis") ? op.get("axis").getAsString() : "x";
                            double at = op.has("at") ? op.get("at").getAsDouble() : 0.0;
                            JsonArray inner = op.getAsJsonArray("ops");
                            this.runOps(inner, t);
                            this.runOps(inner, t.then(Blueprint.Local.flip(axis.equalsIgnoreCase("z"), (int)Math.round(at * 2.0))));
                            break;
                        case "repeat":
                            int n = Math.min(200, op.has("count") ? op.get("count").getAsInt() : 1);
                            int[] step = xyz(op, "step");

                            for (int i = 0; i < n; i++) {
                                this.runOps(op.getAsJsonArray("ops"), t.then(Blueprint.Local.shift(step[0] * i, step[1] * i, step[2] * i)));
                            }
                            break;
                        case "template":
                            this.template(op, t);
                            break;
                        default:
                            this.problems.add("unknown op '" + name + "'");
                    }
                } catch (Blueprint.TooBig var13) {
                    throw var13;
                } catch (Exception var14) {
                    this.problems.add(name + ": " + (var14.getMessage() == null ? var14.getClass().getSimpleName() : var14.getMessage()));
                }
            }
        }
    }

    private void put(int x, int y, int z, BlockState s, Blueprint.Local t) {
        int[] p = t.apply(x, y, z);
        s = t.state(s);
        if (this.shape.blocks.size() > 250000) {
            throw new Blueprint.TooBig();
        } else {
            this.minX = Math.min(this.minX, p[0]);
            this.minY = Math.min(this.minY, p[1]);
            this.minZ = Math.min(this.minZ, p[2]);
            this.maxX = Math.max(this.maxX, p[0]);
            this.maxY = Math.max(this.maxY, p[1]);
            this.maxZ = Math.max(this.maxZ, p[2]);
            this.local.put(BlockPos.asLong(p[0], p[1], p[2]), s);
            this.shape.set(this.frame.at(p[0], p[1], p[2]), this.frame.state(s));
        }
    }

    private static int[] xyz(JsonObject op, String key) {
        JsonArray a = op.getAsJsonArray(key);
        if (a != null && a.size() >= 3) {
            return new int[]{(int)Math.round(a.get(0).getAsDouble()), (int)Math.round(a.get(1).getAsDouble()), (int)Math.round(a.get(2).getAsDouble())};
        } else {
            throw new IllegalArgumentException("'" + key + "' needs [x,y,z]");
        }
    }

    private static int num(JsonObject op, String key, int def) {
        return op.has(key) ? (int)Math.round(op.get(key).getAsDouble()) : def;
    }

    private static boolean flag(JsonObject op, String key) {
        return op.has(key) && op.get(key).isJsonPrimitive() && op.get(key).getAsBoolean();
    }

    private Blueprint.Pick pick(JsonObject op) {
        if (!op.has("block")) {
            throw new IllegalArgumentException("missing 'block'");
        } else {
            return this.pick(op.get("block").getAsString());
        }
    }

    private Blueprint.Pick pick(String spec) {
        Blueprint.Pick cached = this.picks.get(spec);
        if (cached != null) {
            return cached;
        } else {
            List<BlockState> states = new ArrayList<>();
            List<Integer> weights = new ArrayList<>();
            int total = 0;
            List<String> parts = new ArrayList<>();
            int depth = 0;
            int start = 0;

            for (int i = 0; i < spec.length(); i++) {
                char ch = spec.charAt(i);
                if (ch == '[') {
                    depth++;
                } else if (ch == ']') {
                    depth--;
                } else if (ch == ',' && depth == 0) {
                    parts.add(spec.substring(start, i));
                    start = i + 1;
                }
            }

            parts.add(spec.substring(start));

            for (String part : parts) {
                part = part.strip();
                int w = 1;
                int star = part.lastIndexOf(42);
                if (star > part.lastIndexOf(93) && star > 0) {
                    try {
                        w = Math.max(1, Integer.parseInt(part.substring(star + 1).strip()));
                    } catch (NumberFormatException var14) {
                    }

                    part = part.substring(0, star).strip();
                }

                BlockState s = this.parseBlock(part);
                if (s != null) {
                    states.add(s);
                    weights.add(w);
                    total += w;
                }
            }

            if (states.isEmpty()) {
                throw new IllegalArgumentException("unknown block '" + spec + "'");
            } else {
                Blueprint.Pick p = new Blueprint.Pick(states, weights, total);
                this.picks.put(spec, p);
                return p;
            }
        }
    }

    private BlockState parseBlock(String s) {
        s = s.strip().toLowerCase(Locale.ROOT);
        if (s.startsWith("minecraft:")) {
            s = s.substring(10);
        }

        int br = s.indexOf(91);
        if (br > 0) {
            String props = s.substring(br).replace("=front", "=north").replace("=back", "=south").replace("=right", "=east").replace("=left", "=west");
            s = s.substring(0, br) + props;
        }

        try {
            BlockState st = BlockStateParser.parseForBlock(this.lookup, s, false).blockState();
            if (st.hasProperty(BlockStateProperties.PERSISTENT)) {
                st = st.setValue(BlockStateProperties.PERSISTENT, true);
            }

            return st;
        } catch (Exception var4) {
            this.problems.add("unknown block '" + s + "'");
            return null;
        }
    }

    private void fillBox(int[] a, int[] b, BlockState s, Blueprint.Local t) {
        for (int x = Math.min(a[0], b[0]); x <= Math.max(a[0], b[0]); x++) {
            for (int y = Math.min(a[1], b[1]); y <= Math.max(a[1], b[1]); y++) {
                for (int z = Math.min(a[2], b[2]); z <= Math.max(a[2], b[2]); z++) {
                    this.put(x, y, z, s, t);
                }
            }
        }
    }

    private void box(JsonObject op, Blueprint.Local t) {
        int[] a = xyz(op, "from");
        int[] b = xyz(op, "to");
        Blueprint.Pick p = this.pick(op);
        boolean hollow = flag(op, "hollow");
        boolean walls = flag(op, "walls");
        boolean edges = flag(op, "frame");
        int x0 = Math.min(a[0], b[0]);
        int x1 = Math.max(a[0], b[0]);
        int y0 = Math.min(a[1], b[1]);
        int y1 = Math.max(a[1], b[1]);
        int z0 = Math.min(a[2], b[2]);
        int z1 = Math.max(a[2], b[2]);

        for (int x = x0; x <= x1; x++) {
            for (int y = y0; y <= y1; y++) {
                for (int z = z0; z <= z1; z++) {
                    boolean ex = x == x0 || x == x1;
                    boolean ey = y == y0 || y == y1;
                    boolean ez = z == z0 || z == z1;
                    boolean on;
                    if (edges) {
                        on = (ex ? 1 : 0) + (ey ? 1 : 0) + (ez ? 1 : 0) >= 2;
                    } else if (walls) {
                        on = ex || ez;
                    } else if (hollow) {
                        on = ex || ey || ez;
                    } else {
                        on = true;
                    }

                    if (on) {
                        this.put(x, y, z, p.at(x, y, z), t);
                    } else if (hollow) {
                        this.put(x, y, z, Blocks.AIR.defaultBlockState(), t);
                    }
                }
            }
        }
    }

    private void line(JsonObject op, Blueprint.Local t) {
        int[] a = xyz(op, "from");
        int[] b = xyz(op, "to");
        Blueprint.Pick p = this.pick(op);
        int w = Math.max(1, num(op, "width", 1));
        int n = Math.max(Math.abs(b[0] - a[0]), Math.max(Math.abs(b[1] - a[1]), Math.abs(b[2] - a[2])));

        for (int i = 0; i <= n; i++) {
            double f = n == 0 ? 0.0 : (double)i / n;
            int x = (int)Math.round(a[0] + (b[0] - a[0]) * f);
            int y = (int)Math.round(a[1] + (b[1] - a[1]) * f);
            int z = (int)Math.round(a[2] + (b[2] - a[2]) * f);

            for (int ox = -(w - 1) / 2; ox <= w / 2; ox++) {
                for (int oz = -(w - 1) / 2; oz <= w / 2; oz++) {
                    this.put(x + ox, y, z + oz, p.at(x + ox, y, z + oz), t);
                }
            }
        }
    }

    private void cylinder(JsonObject op, Blueprint.Local t) {
        int[] c = xyz(op, "center");
        double r = op.has("radius") ? op.get("radius").getAsDouble() : 3.0;
        int h = Math.max(1, num(op, "height", 5));
        Blueprint.Pick p = this.pick(op);
        boolean hollow = flag(op, "hollow");
        String axis = op.has("axis") ? op.get("axis").getAsString() : "y";
        int R = (int)Math.ceil(r);

        for (int i = -R; i <= R; i++) {
            for (int j = -R; j <= R; j++) {
                double d = Math.sqrt(i * i + j * j);
                if (!(d > r + 0.3)) {
                    boolean shell = d > r - 0.7;

                    for (int k = 0; k < h; k++) {
                        int x;
                        int y;
                        int z;
                        switch (axis) {
                            case "x":
                                x = c[0] + k;
                                y = c[1] + i;
                                z = c[2] + j;
                                break;
                            case "z":
                                x = c[0] + i;
                                y = c[1] + j;
                                z = c[2] + k;
                                break;
                            default:
                                x = c[0] + i;
                                y = c[1] + k;
                                z = c[2] + j;
                        }

                        if (hollow && !shell) {
                            this.put(x, y, z, Blocks.AIR.defaultBlockState(), t);
                        } else {
                            this.put(x, y, z, p.at(x, y, z), t);
                        }
                    }
                }
            }
        }
    }

    private void sphere(JsonObject op, Blueprint.Local t, boolean dome) {
        int[] c = xyz(op, "center");
        double rx;
        double ry;
        double rz;
        if (op.has("radii")) {
            JsonArray a = op.getAsJsonArray("radii");
            rx = a.get(0).getAsDouble();
            ry = a.get(1).getAsDouble();
            rz = a.get(2).getAsDouble();
        } else {
            rx = ry = rz = op.has("radius") ? op.get("radius").getAsDouble() : 4.0;
        }

        String half = op.has("half") ? op.get("half").getAsString() : (dome ? "top" : "all");
        Blueprint.Pick p = this.pick(op);
        boolean hollow = flag(op, "hollow");
        int X = (int)Math.ceil(rx);
        int Y = (int)Math.ceil(ry);
        int Z = (int)Math.ceil(rz);

        for (int i = -X; i <= X; i++) {
            for (int j = -Y; j <= Y; j++) {
                if ((!half.equals("top") || j >= 0) && (!half.equals("bottom") || j <= 0)) {
                    for (int k = -Z; k <= Z; k++) {
                        double d = i * i / ((rx + 0.5) * (rx + 0.5)) + j * j / ((ry + 0.5) * (ry + 0.5)) + k * k / ((rz + 0.5) * (rz + 0.5));
                        if (!(d > 1.0)) {
                            double inner = i * i / Math.max(0.25, (rx - 0.5) * (rx - 0.5))
                                + j * j / Math.max(0.25, (ry - 0.5) * (ry - 0.5))
                                + k * k / Math.max(0.25, (rz - 0.5) * (rz - 0.5));
                            boolean shell = inner > 1.0;
                            int x = c[0] + i;
                            int y = c[1] + j;
                            int z = c[2] + k;
                            if (hollow && !shell) {
                                this.put(x, y, z, Blocks.AIR.defaultBlockState(), t);
                            } else {
                                this.put(x, y, z, p.at(x, y, z), t);
                            }
                        }
                    }
                }
            }
        }
    }

    private void cone(JsonObject op, Blueprint.Local t) {
        int[] c = xyz(op, "center");
        double r = op.has("radius") ? op.get("radius").getAsDouble() : 3.0;
        int h = Math.max(1, num(op, "height", 6));
        Blueprint.Pick p = this.pick(op);
        boolean hollow = flag(op, "hollow");

        for (int k = 0; k < h; k++) {
            double rk = r * (1.0 - (double)k / h);
            int R = (int)Math.ceil(rk);

            for (int i = -R; i <= R; i++) {
                for (int j = -R; j <= R; j++) {
                    double d = Math.sqrt(i * i + j * j);
                    if (!(d > rk + 0.3)) {
                        int x = c[0] + i;
                        int y = c[1] + k;
                        int z = c[2] + j;
                        if (!hollow || d > rk - 1.0) {
                            this.put(x, y, z, p.at(x, y, z), t);
                        }
                    }
                }
            }
        }
    }

    private void roof(JsonObject op, Blueprint.Local t) {
        int[] a = xyz(op, "from");
        int[] b = xyz(op, "to");
        String mat = op.has("material") ? op.get("material").getAsString() : "oak";
        String stairsId = op.has("stairs") ? op.get("stairs").getAsString() : this.stairsFor(mat);
        String slabId = op.has("slab") ? op.get("slab").getAsString() : this.slabFor(mat);
        String fillId = op.has("fill") ? op.get("fill").getAsString() : this.fillFor(mat);
        BlockState stairs = this.parseBlock(stairsId);
        BlockState slab = this.parseBlock(slabId);
        Blueprint.Pick fill = this.pick(op.has("gable") ? op.get("gable").getAsString() : fillId);
        if (stairs != null && slab != null) {
            int oh = num(op, "overhang", 1);
            String style = op.has("style") ? op.get("style").getAsString().toLowerCase(Locale.ROOT) : "gable";
            int x0 = Math.min(a[0], b[0]) - oh;
            int x1 = Math.max(a[0], b[0]) + oh;
            int z0 = Math.min(a[2], b[2]) - oh;
            int z1 = Math.max(a[2], b[2]) + oh;
            int y = Math.min(a[1], b[1]);
            boolean ridgeX = op.has("ridge") ? op.get("ridge").getAsString().equalsIgnoreCase("x") : x1 - x0 >= z1 - z0;
            BlockState toBack = stairs.setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.SOUTH);
            BlockState toFront = stairs.setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH);
            BlockState toRight = stairs.setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.EAST);
            BlockState toLeft = stairs.setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.WEST);
            label301:
            switch (style) {
                case "flat":
                    for (int x = x0; x <= x1; x++) {
                        for (int z = z0; z <= z1; z++) {
                            boolean edge = x == x0 || x == x1 || z == z0 || z == z1;
                            this.put(x, y, z, edge ? fill.at(x, y, z) : slab, t);
                        }
                    }
                    break;
                case "shed":
                    for (int k = 0; z0 + k <= z1; k++) {
                        for (int x = x0; x <= x1; x++) {
                            this.put(x, y + k, z0 + k, toBack, t);

                            for (int below = y; below < y + k; below++) {
                                if (x == x0 + oh || x == x1 - oh) {
                                    this.put(x, below, z0 + k, fill.at(x, below, z0 + k), t);
                                }
                            }
                        }
                    }
                    break;
                case "hip":
                case "pyramid":
                    int k = 0;

                    while (true) {
                        int ax = x0 + k;
                        int bx = x1 - k;
                        int az = z0 + k;
                        int bz = z1 - k;
                        if (ax > bx || az > bz) {
                            return;
                        }

                        int yy = y + k;
                        if (ax == bx || az == bz) {
                            for (int x = ax; x <= bx; x++) {
                                for (int z = az; z <= bz; z++) {
                                    this.put(x, yy, z, slab, t);
                                }
                            }
                            break label301;
                        }

                        for (int x = ax; x <= bx; x++) {
                            this.put(x, yy, az, toBack, t);
                            this.put(x, yy, bz, toFront, t);
                        }

                        for (int z = az + 1; z <= bz - 1; z++) {
                            this.put(ax, yy, z, toRight, t);
                            this.put(bx, yy, z, toLeft, t);
                        }

                        k++;
                    }
                default:
                    int lo = ridgeX ? z0 : x0;
                    int hi = ridgeX ? z1 : x1;
                    int c0 = ridgeX ? x0 : z0;
                    int c1 = ridgeX ? x1 : z1;
                    int kk = 0;

                    while (true) {
                        int l = lo + kk;
                        int h = hi - kk;
                        int yy = y + kk;
                        if (l > h) {
                            break;
                        }

                        for (int c = c0; c <= c1; c++) {
                            if (l == h) {
                                this.put(ridgeX ? c : l, yy, ridgeX ? l : c, slab, t);
                            } else {
                                this.put(ridgeX ? c : l, yy, ridgeX ? l : c, ridgeX ? toBack : toRight, t);
                                this.put(ridgeX ? c : h, yy, ridgeX ? h : c, ridgeX ? toFront : toLeft, t);
                            }
                        }

                        for (int m = l + 1; m <= h - 1; m++) {
                            for (int e : new int[]{c0 + oh, c1 - oh}) {
                                this.put(ridgeX ? e : m, yy, ridgeX ? m : e, fill.at(e, yy, m), t);
                            }
                        }

                        kk++;
                    }
            }
        }
    }

    private static String woodOf(String mat) {
        return mat.replace("_planks", "").replace("_stairs", "").replace("_slab", "");
    }

    private String stairsFor(String mat) {
        String m = woodOf(mat);
        String[] tries = new String[]{m + "_stairs", m.replace("bricks", "brick") + "_stairs", m + "_brick_stairs"};

        for (String s : tries) {
            if (BuiltInRegistries.BLOCK.containsKey(Identifier.withDefaultNamespace(s))) {
                return s;
            }
        }

        return "oak_stairs";
    }

    private String slabFor(String mat) {
        String m = woodOf(mat);
        String[] tries = new String[]{m + "_slab", m.replace("bricks", "brick") + "_slab", m + "_brick_slab"};

        for (String s : tries) {
            if (BuiltInRegistries.BLOCK.containsKey(Identifier.withDefaultNamespace(s))) {
                return s;
            }
        }

        return "oak_slab";
    }

    private String fillFor(String mat) {
        String m = woodOf(mat);
        String[] tries = new String[]{m + "_planks", m, m + "s"};

        for (String s : tries) {
            if (BuiltInRegistries.BLOCK.containsKey(Identifier.withDefaultNamespace(s))) {
                return s;
            }
        }

        return "oak_planks";
    }

    private void layers(JsonObject op, Blueprint.Local t) {
        int[] a = xyz(op, "at");
        Map<Character, Blueprint.Pick> pal = this.palette(op);
        JsonArray ls = op.getAsJsonArray("layers");

        for (int l = 0; l < ls.size(); l++) {
            JsonArray rows = ls.get(l).getAsJsonArray();

            for (int r = 0; r < rows.size(); r++) {
                String row = rows.get(r).getAsString();

                for (int ci = 0; ci < row.length(); ci++) {
                    char ch = row.charAt(ci);
                    int x = a[0] + ci;
                    int y = a[1] + l;
                    int z = a[2] + r;
                    BlockState s = this.charState(ch, pal, x, y, z);
                    if (s != null) {
                        this.put(x, y, z, s, t);
                    }
                }
            }
        }
    }

    private void pixels(JsonObject op, Blueprint.Local t) {
        int[] a = xyz(op, "at");
        Map<Character, Blueprint.Pick> pal = this.palette(op);
        JsonArray rows = op.getAsJsonArray("rows");
        boolean side = op.has("plane") && op.get("plane").getAsString().equalsIgnoreCase("z");
        int n = rows.size();

        for (int r = 0; r < n; r++) {
            String row = rows.get(r).getAsString();

            for (int ci = 0; ci < row.length(); ci++) {
                int x = side ? a[0] : a[0] + ci;
                int y = a[1] + (n - 1 - r);
                int z = side ? a[2] + ci : a[2];
                BlockState s = this.charState(row.charAt(ci), pal, x, y, z);
                if (s != null) {
                    this.put(x, y, z, s, t);
                }
            }
        }
    }

    private Map<Character, Blueprint.Pick> palette(JsonObject op) {
        Map<Character, Blueprint.Pick> pal = new HashMap<>();
        if (op.has("palette")) {
            for (Entry<String, JsonElement> e : op.getAsJsonObject("palette").entrySet()) {
                if (!e.getKey().isEmpty()) {
                    pal.put(e.getKey().charAt(0), this.pick(e.getValue().getAsString()));
                }
            }
        }

        return pal;
    }

    private BlockState charState(char ch, Map<Character, Blueprint.Pick> pal, int x, int y, int z) {
        if (ch == '.' || ch == ' ') {
            return null;
        } else if (ch == '_') {
            return Blocks.AIR.defaultBlockState();
        } else {
            Blueprint.Pick p = pal.get(ch);
            if (p == null) {
                this.problems.add("no palette entry for '" + ch + "'");
                pal.put(ch, new Blueprint.Pick(List.of(Blocks.STONE.defaultBlockState()), List.of(1), 1));
                return Blocks.STONE.defaultBlockState();
            } else {
                return p.at(x, y, z);
            }
        }
    }

    private void door(JsonObject op, Blueprint.Local t) {
        int[] a = xyz(op, "at");
        BlockState d = this.parseBlock(op.has("block") ? op.get("block").getAsString() : "oak_door");
        if (d != null && d.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)) {
            String f = op.has("facing") ? op.get("facing").getAsString() : "front";

            Direction dir = switch (f) {
                case "back", "south" -> Direction.SOUTH;
                case "left", "west" -> Direction.WEST;
                case "right", "east" -> Direction.EAST;
                default -> Direction.NORTH;
            };
            BlockState lower = d.setValue(BlockStateProperties.HORIZONTAL_FACING, dir.getOpposite())
                .setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.LOWER);
            this.put(a[0], a[1], a[2], lower, t);
            this.put(a[0], a[1] + 1, a[2], lower.setValue(BlockStateProperties.DOUBLE_BLOCK_HALF, DoubleBlockHalf.UPPER), t);
        } else {
            this.problems.add("door: not a door block");
        }
    }

    private void tree(JsonObject op, Blueprint.Local t) {
        int[] a = xyz(op, "at");
        String type = op.has("type") ? op.get("type").getAsString() : "oak";
        int h = Math.max(3, num(op, "height", type.equals("spruce") ? 9 : 6));
        BlockState log = this.parseBlock(type.equals("azalea") ? "oak_log" : type + "_log");
        BlockState leaves = this.parseBlock(type + "_leaves");
        if (log != null && leaves != null) {
            for (int k = 1; k <= h; k++) {
                this.put(a[0], a[1] + k, a[2], log, t);
            }

            if (type.equals("spruce") || type.equals("pale_oak") && h > 10) {
                for (int k = 2; k <= h + 1; k++) {
                    double r = Math.max(0.6, (h + 1 - k) * 0.45 + (k % 2 == 0 ? 0.6 : 0.0));
                    int R = (int)Math.ceil(r);

                    for (int i = -R; i <= R; i++) {
                        for (int j = -R; j <= R; j++) {
                            if ((i != 0 || j != 0 || k > h) && i * i + j * j <= r * r + 0.3) {
                                this.put(a[0] + i, a[1] + k, a[2] + j, leaves, t);
                            }
                        }
                    }
                }
            } else {
                double r = Math.max(2.0, h * 0.45);
                int cy = a[1] + h;
                int R = (int)Math.ceil(r);

                for (int i = -R; i <= R; i++) {
                    for (int jx = -R + 1; jx <= R; jx++) {
                        for (int k = -R; k <= R; k++) {
                            double d = Math.sqrt(i * i + jx * jx * 1.3 + k * k);
                            if (d <= r && (i != 0 || k != 0 || jx > 0)) {
                                int x = a[0] + i;
                                int y = cy + jx;
                                int z = a[2] + k;
                                long hash = x * 31L + y * 17L + z * 7L & 7L;
                                if (d < r - 0.8 || hash != 0L) {
                                    this.put(x, y, z, leaves, t);
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private void template(JsonObject op, Blueprint.Local t) {
        String name = op.get("name").getAsString().toLowerCase(Locale.ROOT);
        int[] a = xyz(op, "at");
        int[] la = t.apply(a[0], a[1], a[2]);
        BlockPos at = this.frame.at(la[0], la[1], la[2]);
        BlockPos to = null;
        if (op.has("to")) {
            int[] b = xyz(op, "to");
            int[] lb = t.apply(b[0], b[1], b[2]);
            to = this.frame.at(lb[0], lb[1], lb[2]);
        }

        String[] args = op.has("args") ? op.get("args").getAsString().trim().split("\\s+") : new String[0];
        NpcTemplates.Shape s = new NpcTemplates.Shape();
        double px = this.player.getX();
        double pz = this.player.getZ();

        String err = switch (name) {
            case "house" -> NpcTemplates.house(s, at, ai(args, 0, 7), ai(args, 1, 7), as(args, 2, "oak"), ai(args, 3, 1), px, pz);
            case "tower" -> NpcTemplates.tower(s, at, ai(args, 0, 3), ai(args, 1, 15), as(args, 2, "stone_bricks"), px, pz);
            case "watchtower" -> NpcTemplates.watchtower(s, at, ai(args, 0, 12));
            case "castle" -> NpcTemplates.castle(s, at, ai(args, 0, 30), as(args, 1, "stone_bricks"), this.level, px, pz);
            case "village" -> NpcTemplates.village(s, at, ai(args, 0, 5), this.level);
            case "farm" -> NpcTemplates.farm(s, at, ai(args, 0, 9), ai(args, 1, 9), px, pz);
            case "greenhouse" -> NpcTemplates.greenhouse(s, at, ai(args, 0, 9), ai(args, 1, 7), px, pz);
            case "well" -> NpcTemplates.well(s, at);
            case "fountain" -> NpcTemplates.fountain(s, at, ai(args, 0, 3), as(args, 1, "stone_bricks"));
            case "portal" -> NpcTemplates.portal(s, at, ai(args, 0, 2), ai(args, 1, 3), px, pz);
            case "lamp" -> {
                NpcTemplates.lamp(s, at);
                yield null;
            }
            case "elevator" -> NpcTemplates.elevator(s, at, ai(args, 0, 20));
            case "wall" -> to == null ? "wall needs \"to\"" : NpcTemplates.wall(s, at, to, ai(args, 0, 6), as(args, 1, "stone_bricks"), this.level);
            case "bridge" -> to == null
                ? "bridge needs \"to\""
                : (
                    Arrays.asList(NpcTemplates.WOODS).contains(as(args, 0, "oak"))
                        ? NpcTemplates.bridge(s, at, to, as(args, 0, "oak"), this.level)
                        : NpcTemplates.stoneBridge(s, at, to, as(args, 0, "stone_bricks"), this.level)
                );
            case "road" -> to == null ? "road needs \"to\"" : NpcTemplates.road(s, at, to, this.level, true);
            case "dock" -> to == null ? "dock needs \"to\"" : NpcTemplates.dock(s, at, to, this.level);
            default -> "unknown template '" + name + "'";
        };
        if (err != null) {
            this.problems.add("template " + name + ": " + err);
        } else {
            for (Entry<BlockPos, BlockState> e : s.blocks.entrySet()) {
                if (this.shape.blocks.size() > 250000) {
                    throw new Blueprint.TooBig();
                }

                this.shape.set(e.getKey(), e.getValue());
                BlockPos l = this.toLocal(e.getKey());
                this.local.put(BlockPos.asLong(l.getX(), l.getY(), l.getZ()), e.getValue());
                this.minX = Math.min(this.minX, l.getX());
                this.minY = Math.min(this.minY, l.getY());
                this.minZ = Math.min(this.minZ, l.getZ());
                this.maxX = Math.max(this.maxX, l.getX());
                this.maxY = Math.max(this.maxY, l.getY());
                this.maxZ = Math.max(this.maxZ, l.getZ());
            }
        }
    }

    private BlockPos toLocal(BlockPos world) {
        BlockPos rel = world.subtract(this.frame.origin);

        Rotation back = switch (this.frame.rot) {
            case CLOCKWISE_90 -> Rotation.COUNTERCLOCKWISE_90;
            case COUNTERCLOCKWISE_90 -> Rotation.CLOCKWISE_90;
            default -> this.frame.rot;
        };
        BlockPos r = rel.rotate(back);
        return new BlockPos(-r.getX(), r.getY(), r.getZ());
    }

    private static int ai(String[] a, int i, int def) {
        try {
            return i < a.length ? Integer.parseInt(a[i]) : def;
        } catch (NumberFormatException var4) {
            return def;
        }
    }

    private static String as(String[] a, int i, String def) {
        return i < a.length ? a[i].toLowerCase(Locale.ROOT) : def;
    }

    private String views() {
        Map<Block, Integer> counts = new HashMap<>();

        for (BlockState s : this.local.values()) {
            if (!s.isAir()) {
                counts.merge(s.getBlock(), 1, Integer::sum);
            }
        }

        List<Entry<Block, Integer>> top = new ArrayList<>(counts.entrySet());
        top.sort((xx, y) -> y.getValue() - (Integer)xx.getValue());
        Map<Block, Character> legend = new LinkedHashMap<>();
        String letters = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789";

        for (int i = 0; i < top.size() && i < letters.length(); i++) {
            legend.put(top.get(i).getKey(), letters.charAt(i));
        }

        StringBuilder sb = new StringBuilder("Legend: ");
        int shown = 0;

        for (Entry<Block, Character> e : legend.entrySet()) {
            if (shown++ > 0) {
                sb.append(", ");
            }

            sb.append(e.getValue()).append('=').append(BuiltInRegistries.BLOCK.getKey(e.getKey()).getPath()).append(" x").append(counts.get(e.getKey()));
        }

        int w = this.maxX - this.minX + 1;
        int h = this.maxY - this.minY + 1;
        int d = this.maxZ - this.minZ + 1;
        int step = Math.max(1, (int)Math.ceil(Math.max(w, Math.max(h, d)) / 48.0));
        if (step > 1) {
            sb.append("\n(views scaled: 1 letter = ").append(step).append(" blocks)");
        }

        sb.append("\nTOP VIEW (looking down; top row = farthest from player, '.' = empty):\n");

        for (int z = this.maxZ; z >= this.minZ; z -= step) {
            for (int x = this.minX; x <= this.maxX; x += step) {
                char c = '.';

                for (int y = this.maxY; y >= this.minY && c == '.'; y--) {
                    BlockState sx = this.local.get(BlockPos.asLong(x, y, z));
                    if (sx != null && !sx.isAir()) {
                        c = legend.getOrDefault(sx.getBlock(), '?');
                    }
                }

                sb.append(c);
            }

            sb.append('\n');
        }

        sb.append("FRONT VIEW (as the player sees it; top row = highest):\n");

        for (int yx = this.maxY; yx >= this.minY; yx -= step) {
            for (int x = this.minX; x <= this.maxX; x += step) {
                char c = '.';

                for (int z = this.minZ; z <= this.maxZ && c == '.'; z++) {
                    BlockState sx = this.local.get(BlockPos.asLong(x, yx, z));
                    if (sx != null && !sx.isAir()) {
                        c = legend.getOrDefault(sx.getBlock(), '?');
                    }
                }

                sb.append(c);
            }

            sb.append('\n');
        }

        sb.append("SIDE VIEW (from the right; left = near the player):\n");

        for (int yx = this.maxY; yx >= this.minY; yx -= step) {
            for (int zx = this.minZ; zx <= this.maxZ; zx += step) {
                char c = '.';

                for (int x = this.maxX; x >= this.minX && c == '.'; x--) {
                    BlockState sx = this.local.get(BlockPos.asLong(x, yx, zx));
                    if (sx != null && !sx.isAir()) {
                        c = legend.getOrDefault(sx.getBlock(), '?');
                    }
                }

                sb.append(c);
            }

            sb.append('\n');
        }

        String out = sb.toString();
        return out.length() > 12000 ? out.substring(0, 12000) + "\n...(views cut off)" : out;
    }

    private static final class Frame {
        final BlockPos origin;
        final Rotation rot;

        Frame(BlockPos origin, Direction facing) {
            this.origin = origin;

            this.rot = switch (facing) {
                case WEST -> Rotation.CLOCKWISE_90;
                case NORTH -> Rotation.CLOCKWISE_180;
                case EAST -> Rotation.COUNTERCLOCKWISE_90;
                default -> Rotation.NONE;
            };
        }

        BlockPos at(int x, int y, int z) {
            return this.origin.offset(new BlockPos(-x, y, z).rotate(this.rot));
        }

        BlockState state(BlockState s) {
            return s.mirror(Mirror.FRONT_BACK).rotate(this.rot);
        }
    }

    private interface Local {
        Blueprint.Local NONE = new Blueprint.Local() {
            @Override
            public int[] apply(int x, int y, int z) {
                return new int[]{x, y, z};
            }

            @Override
            public BlockState state(BlockState s) {
                return s;
            }
        };

        int[] apply(int var1, int var2, int var3);

        BlockState state(BlockState var1);

        default Blueprint.Local then(final Blueprint.Local inner) {
            final Blueprint.Local outer = this;
            return new Blueprint.Local() {
                {
                    Objects.requireNonNull(Local.this);
                }

                @Override
                public int[] apply(int x, int y, int z) {
                    int[] p = inner.apply(x, y, z);
                    return outer.apply(p[0], p[1], p[2]);
                }

                @Override
                public BlockState state(BlockState s) {
                    return outer.state(inner.state(s));
                }
            };
        }

        static Blueprint.Local shift(final int dx, final int dy, final int dz) {
            return new Blueprint.Local() {
                @Override
                public int[] apply(int x, int y, int z) {
                    return new int[]{x + dx, y + dy, z + dz};
                }

                @Override
                public BlockState state(BlockState s) {
                    return s;
                }
            };
        }

        static Blueprint.Local flip(final boolean zAxis, final int a2) {
            return new Blueprint.Local() {
                @Override
                public int[] apply(int x, int y, int z) {
                    return zAxis ? new int[]{x, y, a2 - z} : new int[]{a2 - x, y, z};
                }

                @Override
                public BlockState state(BlockState s) {
                    return s.mirror(zAxis ? Mirror.LEFT_RIGHT : Mirror.FRONT_BACK);
                }
            };
        }
    }

    private record Pick(List<BlockState> states, List<Integer> weights, int total) {
        BlockState at(int x, int y, int z) {
            if (this.states.size() == 1) {
                return this.states.get(0);
            } else {
                long h = x * 3129871L ^ z * 116129781L ^ y * 9123L;
                h = h * h * 42317861L + h * 11L;
                int r = Math.floorMod(h >> 16, this.total);

                for (int i = 0; i < this.states.size(); i++) {
                    r -= this.weights.get(i);
                    if (r < 0) {
                        return this.states.get(i);
                    }
                }

                return this.states.get(0);
            }
        }
    }

    private static final class TooBig extends RuntimeException {
    }
}
