package dev.stone.solsmod.pearl;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.IntBinaryOperator;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.ChatFormatting;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.util.SimpleBitStorage;
import net.minecraft.util.Util;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.chunk.status.ChunkStatus;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.material.MapColor;

/**
 * The Pearl Drop's spawn map: pick blocks on a top-down map of the world and every pearl (players and NPCs) lands
 * on those blocks instead of where the rod is aimed. Solsmod players get a real map screen; everyone else gets a
 * chest-menu grid (see {@link SpawnGridMenu}).
 */
public final class SpawnMap {
    public static final int TILE = 64;
    /** How far from the Pearl Drop block the map can be looked at / picked. */
    public static final int RANGE = 1024;
    public static final int MAX_SPOTS = 4096;
    /** Tiles read for one player at once; more wait in line, so other chunk loading isn't held up. */
    private static final int READS = 4;
    /** Tiles one player can have waiting: the whole range is about 1100, so this only stops a broken client. */
    private static final int MAX_WAITING = 2048;
    /** New terrain only starts generating while ticks are faster than this... */
    private static final float BUSY_MS = 40.0F;
    /** ...or this many ticks after the last tile, so a busy server still gets there. */
    private static final int BUSY_WAIT_TICKS = 100;
    /** A tile whose terrain takes longer than this is given up (the map asks again). */
    private static final int GENERATE_SECONDS = 60;
    /** What each player's map is waiting for (server thread only). */
    private static final Map<UUID, Reads> READING = new HashMap<>();
    /** Tiles waiting for new terrain, one at a time for the whole server (server thread only). */
    private static final LinkedHashSet<NewTerrain> TO_GENERATE = new LinkedHashSet<>();
    /** The tile whose terrain is generating now, or null. */
    private static NewTerrain generating;
    private static int sinceGenerated;
    /**
     * Keeps a map tile's chunks loading until its colours are read: loading only (nothing ticks), not saved, and
     * gone after 5 minutes even if something goes wrong.
     */
    private static final net.minecraft.server.level.TicketType TICKET = net.minecraft.core.Registry.register(
        net.minecraft.core.registries.BuiltInRegistries.TICKET_TYPE, Identifier.fromNamespaceAndPath("solsmod", "spawn_map"),
        new net.minecraft.server.level.TicketType(6000L, net.minecraft.server.level.TicketType.FLAG_LOADING));

    public static long pack(int x, int z) {
        return ((long) x << 32) | (z & 0xFFFFFFFFL);
    }

    public static int x(long p) {
        return (int) (p >> 32);
    }

    public static int z(long p) {
        return (int) p;
    }

    // ------------------------------------------------------------------ payloads

    /** Server -> client: open the map for this Pearl Drop with these picked spots. */
    public record Open(BlockPos block, List<Long> spots) implements CustomPacketPayload {
        public static final Type<Open> TYPE = new Type<>(Identifier.fromNamespaceAndPath("solsmod", "spawn_map_open"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Open> CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC, Open::block, ByteBufCodecs.VAR_LONG.apply(ByteBufCodecs.list()), Open::spots, Open::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Server -> client: the colours of a 64x64 piece of the map (ARGB per block, row by row); none = no terrain there yet. */
    public record Tile(int x0, int z0, List<Integer> colors) implements CustomPacketPayload {
        public static final Type<Tile> TYPE = new Type<>(Identifier.fromNamespaceAndPath("solsmod", "spawn_map_tile"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Tile> CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, Tile::x0, ByteBufCodecs.VAR_INT, Tile::z0, ByteBufCodecs.INT.apply(ByteBufCodecs.list()), Tile::colors, Tile::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Client -> server: send me the tile starting at x0, z0, however long it takes (Solsmod before 1.89.10). */
    public record Request(BlockPos block, int x0, int z0) implements CustomPacketPayload {
        public static final Type<Request> TYPE = new Type<>(Identifier.fromNamespaceAndPath("solsmod", "spawn_map_request"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Request> CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC, Request::block, ByteBufCodecs.VAR_INT, Request::x0, ByteBufCodecs.VAR_INT, Request::z0, Request::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /**
     * Client -> server: send me the tile starting at x0, z0. Without generate, a tile that has no terrain yet comes
     * back at once with no colours, so the map can fill in everything explored first.
     */
    public record Ask(BlockPos block, int x0, int z0, boolean generate) implements CustomPacketPayload {
        public static final Type<Ask> TYPE = new Type<>(Identifier.fromNamespaceAndPath("solsmod", "spawn_map_ask"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Ask> CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC, Ask::block, ByteBufCodecs.VAR_INT, Ask::x0, ByteBufCodecs.VAR_INT, Ask::z0, ByteBufCodecs.BOOL, Ask::generate, Ask::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Client -> server: save these spots on the Pearl Drop. */
    public record Save(BlockPos block, List<Long> spots) implements CustomPacketPayload {
        public static final Type<Save> TYPE = new Type<>(Identifier.fromNamespaceAndPath("solsmod", "spawn_map_save"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Save> CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC, Save::block, ByteBufCodecs.VAR_LONG.apply(ByteBufCodecs.list()), Save::spots, Save::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    public static void register() {
        PayloadTypeRegistry.clientboundPlay().register(Open.TYPE, Open.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(Tile.TYPE, Tile.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(Request.TYPE, Request.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(Ask.TYPE, Ask.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(Save.TYPE, Save.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(Request.TYPE, (p, ctx) -> ask(ctx.player(), p.block(), p.x0(), p.z0(), true));
        ServerPlayNetworking.registerGlobalReceiver(Ask.TYPE, (p, ctx) -> ask(ctx.player(), p.block(), p.x0(), p.z0(), p.generate()));
        ServerTickEvents.END_SERVER_TICK.register(SpawnMap::generateNext);
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            READING.clear();
            TO_GENERATE.clear();
            generating = null;
        });
        ServerPlayNetworking.registerGlobalReceiver(Save.TYPE, (p, ctx) -> {
            PearlDropBlockEntity be = blockFor(ctx.player(), p.block());
            if (be == null) {
                return;
            }
            List<Long> ok = new ArrayList<>();
            for (long s : p.spots()) {
                if (ok.size() < MAX_SPOTS && Math.abs(x(s) - p.block().getX()) <= RANGE && Math.abs(z(s) - p.block().getZ()) <= RANGE) {
                    ok.add(s);
                }
            }
            be.setSpots(ok);
            ctx.player().sendSystemMessage(Component.literal(ok.isEmpty()
                    ? "Spawn map cleared: pearls land where you aim again"
                    : "Saved " + ok.size() + " spawn spot" + (ok.size() == 1 ? "" : "s") + ": pearls land there")
                .withStyle(ChatFormatting.LIGHT_PURPLE));
        });
    }

    private static PearlDropBlockEntity blockFor(ServerPlayer player, BlockPos pos) {
        if (player.level().getBlockEntity(pos) instanceof PearlDropBlockEntity be && Math.abs(player.getX() - pos.getX()) < 128 && Math.abs(player.getZ() - pos.getZ()) < 128) {
            return be;
        }
        return null;
    }

    /** Opens the map: the real one for Solsmod players, the chest grid for everyone else. */
    public static void open(ServerPlayer player, PearlDropBlockEntity be) {
        if (ServerPlayNetworking.canSend(player, Open.TYPE)) {
            player.closeContainer();
            ServerPlayNetworking.send(player, new Open(be.getBlockPos(), be.getSpots()));
        } else {
            SpawnGridMenu.open(player, be);
        }
    }

    // ------------------------------------------------------------------ colours

    /** A 64x64 piece of a world, by its lowest x and z. */
    private record Area(ServerLevel level, int x0, int z0) {
    }

    private record NewTerrain(UUID player, Area area) {
    }

    /** One player's tiles: being read now, and waiting in line (with whether to generate missing terrain). */
    private static final class Reads {
        final Set<Area> now = new HashSet<>();
        final LinkedHashMap<Area, Boolean> line = new LinkedHashMap<>();
    }

    private static void ask(ServerPlayer player, BlockPos block, int x0, int z0, boolean generate) {
        PearlDropBlockEntity be = blockFor(player, block);
        if (be == null || Math.abs(x0 + TILE / 2 - block.getX()) > RANGE + TILE || Math.abs(z0 + TILE / 2 - block.getZ()) > RANGE + TILE
            || Math.floorMod(x0, TILE) != 0 || Math.floorMod(z0, TILE) != 0) {
            return;
        }
        ask(player, new Area((ServerLevel) be.getLevel(), x0, z0), generate);
    }

    private static void ask(ServerPlayer player, Area area, boolean generate) {
        NewTerrain terrain = new NewTerrain(player.getUUID(), area);
        Reads reads = READING.computeIfAbsent(player.getUUID(), k -> new Reads());
        // asked again while it's still on its way
        if (reads.now.contains(area) || TO_GENERATE.contains(terrain) || terrain.equals(generating)) {
            return;
        }
        if (reads.line.size() < MAX_WAITING) {
            reads.line.merge(area, generate, Boolean::logicalOr);
        }
        readNext(player.level().getServer(), player.getUUID());
    }

    /** Starts reading the player's next tiles, if they're still online. */
    private static void readNext(MinecraftServer server, UUID id) {
        Reads reads = READING.get(id);
        if (reads == null) {
            return;
        }
        ServerPlayer player = server.getPlayerList().getPlayer(id);
        if (player == null) {
            reads.line.clear();
        }
        while (reads.now.size() < READS && !reads.line.isEmpty()) {
            var next = reads.line.pollFirstEntry();
            read(player, next.getKey(), next.getValue());
        }
        if (reads.now.isEmpty()) {
            READING.remove(id);
        }
    }

    /**
     * Sends the tile from terrain that's already there: loaded chunks as they are now, the rest from the world's
     * files without loading them, away from the server thread. Reading a whole zoomed-out map this way costs the
     * server's ticks next to nothing.
     */
    private static void read(ServerPlayer player, Area area, boolean generate) {
        MinecraftServer server = area.level().getServer();
        UUID id = player.getUUID();
        READING.get(id).now.add(area);
        List<CompletableFuture<Column>> columns = new ArrayList<>();
        for (ChunkPos pos : chunks(area)) {
            LevelChunk loaded = area.level().getChunkSource().getChunkNow(pos.x(), pos.z());
            columns.add(loaded != null ? CompletableFuture.completedFuture(column(loaded))
                : area.level().getChunkSource().chunkMap.read(pos)
                    .thenApplyAsync(tag -> tag.map(t -> savedColumn(area.level(), t)).orElse(null), Util.backgroundExecutor()));
        }
        CompletableFuture.allOf(columns.toArray(new CompletableFuture[0]))
            // empty = some of it isn't there yet (or can't be read, then loading the chunk sorts it out)
            .thenApplyAsync(done -> columns.stream().anyMatch(c -> c.join() == null) ? List.<Integer>of()
                : colors(columns.stream().map(CompletableFuture::join).toArray(Column[]::new)), Util.backgroundExecutor())
            .exceptionally(error -> List.of())
            .thenAcceptAsync(colors -> {
                Reads reads = READING.get(id);
                if (reads != null) {
                    reads.now.remove(area);
                }
                if (colors.isEmpty() && generate) {
                    TO_GENERATE.add(new NewTerrain(id, area));
                } else if (!player.hasDisconnected()) {
                    ServerPlayNetworking.send(player, new Tile(area.x0(), area.z0(), colors));
                }
                readNext(server, id);
            }, server);
    }

    /** Starts the next tile that needs new terrain: one at a time, and only while the server keeps up. */
    private static void generateNext(MinecraftServer server) {
        sinceGenerated++;
        if (generating != null || TO_GENERATE.isEmpty() || server.getCurrentSmoothedTickTime() > BUSY_MS && sinceGenerated < BUSY_WAIT_TICKS) {
            return;
        }
        NewTerrain next = TO_GENERATE.removeFirst();
        ServerPlayer player = server.getPlayerList().getPlayer(next.player());
        // the player left, or the sub server closed
        if (player != null && server.getLevel(next.area().level().dimension()) == next.area().level()) {
            generate(player, next);
        }
    }

    /**
     * Generates the tile's chunks without waiting for them, then sends its colours. Each chunk gets a load-only
     * ticket (no mobs or redstone run there) that's taken off once the colours are read.
     */
    private static void generate(ServerPlayer player, NewTerrain terrain) {
        Area area = terrain.area();
        ServerLevel level = area.level();
        generating = terrain;
        List<ChunkPos> chunks = chunks(area);
        List<CompletableFuture<?>> futures = new ArrayList<>();
        for (ChunkPos pos : chunks) {
            futures.add(level.getChunkSource().addTicketAndLoadWithRadius(TICKET, pos, 0));
        }
        CompletableFuture.allOf(futures.toArray(new CompletableFuture[0]))
            .orTimeout(GENERATE_SECONDS, TimeUnit.SECONDS)
            .handleAsync((done, error) -> {
                try {
                    if (!player.hasDisconnected() && futures.stream().allMatch(CompletableFuture::isDone)) {
                        // a chunk that failed to load stays black instead of losing the whole tile
                        ServerPlayNetworking.send(player, new Tile(area.x0(), area.z0(), colors(chunks.stream().map(pos -> {
                            LevelChunk chunk = level.getChunkSource().getChunkNow(pos.x(), pos.z());
                            return chunk == null ? null : column(chunk);
                        }).toArray(Column[]::new))));
                    }
                } finally {
                    chunks.forEach(pos -> level.getChunkSource().removeTicketWithRadius(TICKET, pos, 0));
                    generating = null;
                    sinceGenerated = 0;
                }
                return null;
            }, level.getServer());
    }

    /** The area's chunks, row by row. */
    private static List<ChunkPos> chunks(Area area) {
        List<ChunkPos> out = new ArrayList<>();
        for (int dz = 0; dz < TILE; dz += 16) {
            for (int dx = 0; dx < TILE; dx += 16) {
                out.add(new ChunkPos(area.x0() + dx >> 4, area.z0() + dz >> 4));
            }
        }
        return out;
    }

    /** What the map needs of a chunk, per block row by row: height of the top block, its map colour, how deep its water is. */
    private record Column(int[] height, byte[] color, byte[] water) {
    }

    @FunctionalInterface
    private interface BlockAt {
        BlockState get(int x, int y, int z);
    }

    private static Column column(LevelChunk chunk) {
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        return column((x, z) -> chunk.getHeight(Heightmap.Types.WORLD_SURFACE, x, z), (x, y, z) -> chunk.getBlockState(pos.set(x, y, z)));
    }

    /** The same from a chunk as it's saved, or null if it isn't fully generated, or from an older Minecraft. */
    private static Column savedColumn(ServerLevel level, CompoundTag tag) {
        if (NbtUtils.getDataVersion(tag, -1) != SharedConstants.getCurrentVersion().dataVersion().version()
            || tag.read("Status", ChunkStatus.CODEC).orElse(ChunkStatus.EMPTY) != ChunkStatus.FULL) {
            return null;
        }
        long[] raw = tag.getCompoundOrEmpty("Heightmaps").getLongArray(Heightmap.Types.WORLD_SURFACE.getSerializationKey()).orElse(null);
        if (raw == null) {
            return null;
        }
        SimpleBitStorage heights = new SimpleBitStorage(Mth.ceillog2(level.getHeight() + 1), 256, raw);
        Map<Integer, CompoundTag> saved = new HashMap<>();
        tag.getListOrEmpty("sections").compoundStream().forEach(s -> s.getCompound("block_states").ifPresent(b -> saved.put((int) s.getByteOr("Y", (byte) 0), b)));
        // only the few sections the surface is in are unpacked
        Map<Integer, PalettedContainer<BlockState>> blocks = new HashMap<>();
        BlockState air = Blocks.AIR.defaultBlockState();
        return column((x, z) -> heights.get(x + z * 16) + level.getMinY() - 1, (x, y, z) -> {
            CompoundTag states = saved.get(y >> 4);
            return states == null ? air : blocks.computeIfAbsent(y >> 4, k -> level.palettedContainerFactory().blockStatesContainerCodec()
                .parse(NbtOps.INSTANCE, states).promotePartial(problem -> { }).getOrThrow()).get(x, y & 15, z);
        });
    }

    private static Column column(IntBinaryOperator top, BlockAt blocks) {
        Column out = new Column(new int[256], new byte[256], new byte[256]);
        for (int z = 0; z < 16; z++) {
            for (int x = 0; x < 16; x++) {
                int i = x + z * 16;
                int y = top.applyAsInt(x, z);
                MapColor c = color(blocks.get(x, y, z));
                out.height[i] = y;
                out.color[i] = (byte) c.id;
                while (c == MapColor.WATER && out.water[i] < 12 && color(blocks.get(x, y - out.water[i], z)) == MapColor.WATER) {
                    out.water[i]++;
                }
            }
        }
        return out;
    }

    private static MapColor color(BlockState state) {
        return state.getMapColor(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
    }

    /** Map colours like a vanilla map: the top block's map colour, shaded by the height difference to the north. */
    private static List<Integer> colors(Column[] columns) {
        List<Integer> out = new ArrayList<>(TILE * TILE);
        for (int z = 0; z < TILE; z++) {
            for (int x = 0; x < TILE; x++) {
                Column at = columns[(z >> 4) * (TILE >> 4) + (x >> 4)];
                if (at == null) {
                    out.add(0xFF000000);
                    continue;
                }
                int i = (x & 15) + (z & 15) * 16;
                MapColor c = MapColor.byId(at.color[i] & 0xFF);
                MapColor.Brightness b;
                if (c == MapColor.WATER) {
                    b = at.water[i] > 7 ? MapColor.Brightness.LOW : at.water[i] > 3 ? MapColor.Brightness.NORMAL : MapColor.Brightness.HIGH;
                } else {
                    Column north = z == 0 ? at : columns[(z - 1 >> 4) * (TILE >> 4) + (x >> 4)];
                    int diff = z == 0 || north == null ? 0 : at.height[i] - north.height[(x & 15) + (z - 1 & 15) * 16];
                    b = diff > 0 ? MapColor.Brightness.HIGH : diff < 0 ? MapColor.Brightness.LOW : MapColor.Brightness.NORMAL;
                }
                out.add(c == MapColor.NONE ? 0xFF000000 : c.calculateARGBColor(b) | 0xFF000000);
            }
        }
        return out;
    }

    static int height(ServerLevel level, int x, int z) {
        level.getChunk(x >> 4, z >> 4);
        return level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z);
    }

    private SpawnMap() {
    }
}
