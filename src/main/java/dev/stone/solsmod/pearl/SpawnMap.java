package dev.stone.solsmod.pearl;

import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.state.BlockState;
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
    /** Tiles one player can have loading at once (the map asks for 8); more wait in line, so the server keeps up. */
    static final int MAX_LOADING = 16;
    /** Tiles each player has loading right now (server thread only). */
    private static final java.util.Map<java.util.UUID, Integer> LOADING = new java.util.HashMap<>();
    /** Tiles each player asked for while MAX_LOADING were loading (server thread only). */
    private static final java.util.Map<java.util.UUID, java.util.LinkedHashMap<Long, ServerLevel>> WAITING = new java.util.HashMap<>();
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

    /** Server -> client: the colours of a 64x64 piece of the map (ARGB per block, row by row). */
    public record Tile(int x0, int z0, List<Integer> colors) implements CustomPacketPayload {
        public static final Type<Tile> TYPE = new Type<>(Identifier.fromNamespaceAndPath("solsmod", "spawn_map_tile"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Tile> CODEC = StreamCodec.composite(
            ByteBufCodecs.VAR_INT, Tile::x0, ByteBufCodecs.VAR_INT, Tile::z0, ByteBufCodecs.INT.apply(ByteBufCodecs.list()), Tile::colors, Tile::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Client -> server: send me the tile starting at x0, z0. */
    public record Request(BlockPos block, int x0, int z0) implements CustomPacketPayload {
        public static final Type<Request> TYPE = new Type<>(Identifier.fromNamespaceAndPath("solsmod", "spawn_map_request"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Request> CODEC = StreamCodec.composite(
            BlockPos.STREAM_CODEC, Request::block, ByteBufCodecs.VAR_INT, Request::x0, ByteBufCodecs.VAR_INT, Request::z0, Request::new);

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
        PayloadTypeRegistry.serverboundPlay().register(Save.TYPE, Save.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(Request.TYPE, (p, ctx) -> {
            PearlDropBlockEntity be = blockFor(ctx.player(), p.block());
            if (be == null || Math.abs(p.x0() + TILE / 2 - p.block().getX()) > RANGE + TILE || Math.abs(p.z0() + TILE / 2 - p.block().getZ()) > RANGE + TILE
                || Math.floorMod(p.x0(), TILE) != 0 || Math.floorMod(p.z0(), TILE) != 0) {
                return;
            }
            if (LOADING.getOrDefault(ctx.player().getUUID(), 0) >= MAX_LOADING) {
                // the whole range is about 1100 tiles, so this only stops a broken client
                var line = WAITING.computeIfAbsent(ctx.player().getUUID(), k -> new java.util.LinkedHashMap<>());
                if (line.size() < 2048) {
                    line.putIfAbsent(pack(p.x0(), p.z0()), (ServerLevel) be.getLevel());
                }
                return;
            }
            sendTile(ctx.player(), (ServerLevel) be.getLevel(), p.x0(), p.z0());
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

    /**
     * Loads (or generates) the tile's chunks without waiting for them, then sends its colours. Each chunk gets a
     * load-only ticket (no mobs or redstone run there) that's taken off once the colours are read.
     */
    private static void sendTile(ServerPlayer player, ServerLevel level, int x0, int z0) {
        java.util.UUID id = player.getUUID();
        LOADING.merge(id, 1, Integer::sum);
        java.util.Map<Long, java.util.concurrent.CompletableFuture<?>> futures = new java.util.LinkedHashMap<>();
        for (int cx = x0 >> 4; cx <= (x0 + TILE - 1) >> 4; cx++) {
            for (int cz = z0 >> 4; cz <= (z0 + TILE - 1) >> 4; cz++) {
                futures.put(net.minecraft.world.level.ChunkPos.pack(cx, cz),
                    level.getChunkSource().addTicketAndLoadWithRadius(TICKET, new net.minecraft.world.level.ChunkPos(cx, cz), 0));
            }
        }
        java.util.concurrent.CompletableFuture.allOf(futures.values().toArray(new java.util.concurrent.CompletableFuture[0]))
            .handleAsync((done, error) -> {
                LOADING.computeIfPresent(id, (k, n) -> n > 1 ? n - 1 : null);
                java.util.Map<Long, net.minecraft.world.level.chunk.ChunkAccess> chunks = new java.util.HashMap<>();
                futures.forEach((k, f) -> {
                    // a chunk that failed to load stays black instead of losing the whole tile
                    Object r = f.isCompletedExceptionally() ? null : f.join();
                    // the ticket's future holds the list of chunks it loaded (just this one, radius 0)
                    if (r instanceof net.minecraft.server.level.ChunkResult<?> res && res.orElse(null) instanceof List<?> list
                        && !list.isEmpty() && list.get(0) instanceof net.minecraft.world.level.chunk.ChunkAccess c) {
                        chunks.put(k, c);
                    }
                });
                try {
                    if (!player.hasDisconnected()) {
                        ServerPlayNetworking.send(player, new Tile(x0, z0, colors(level, chunks, x0, z0)));
                    }
                } finally {
                    futures.keySet().forEach(k -> level.getChunkSource().removeTicketWithRadius(TICKET, net.minecraft.world.level.ChunkPos.unpack(k), 0));
                    startWaiting(level.getServer(), id);
                }
                return null;
            }, level.getServer());
    }

    /** Starts the next tile the player has waiting, if they're still online. */
    private static void startWaiting(net.minecraft.server.MinecraftServer server, java.util.UUID id) {
        var line = WAITING.get(id);
        ServerPlayer player = server.getPlayerList().getPlayer(id);
        if (line == null || player == null || line.isEmpty()) {
            WAITING.remove(id);
            return;
        }
        var next = line.pollFirstEntry();
        sendTile(player, next.getValue(), x(next.getKey()), z(next.getKey()));
    }

    /** Map colours like a vanilla map: the top block's map colour, shaded by the height difference to the north. */
    static List<Integer> colors(ServerLevel level, java.util.Map<Long, net.minecraft.world.level.chunk.ChunkAccess> chunks, int x0, int z0) {
        List<Integer> out = new ArrayList<>(TILE * TILE);
        int[] north = new int[TILE];
        for (int dx = 0; dx < TILE; dx++) {
            var c = chunks.get(net.minecraft.world.level.ChunkPos.pack((x0 + dx) >> 4, z0 >> 4));
            north[dx] = c == null ? 0 : c.getHeight(Heightmap.Types.WORLD_SURFACE, (x0 + dx) & 15, z0 & 15) + 1;
        }
        for (int dz = 0; dz < TILE; dz++) {
            for (int dx = 0; dx < TILE; dx++) {
                int x = x0 + dx;
                int z = z0 + dz;
                var chunk = chunks.get(net.minecraft.world.level.ChunkPos.pack(x >> 4, z >> 4));
                if (chunk == null) {
                    out.add(0xFF000000);
                    continue;
                }
                int h = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, x & 15, z & 15) + 1;
                BlockPos top = new BlockPos(x, h - 1, z);
                BlockState st = chunk.getBlockState(top);
                MapColor c = st.getMapColor(level, top);
                MapColor.Brightness b;
                if (c == MapColor.WATER) {
                    int depth = 0;
                    BlockPos p = top;
                    while (depth < 12 && chunk.getBlockState(p).getMapColor(level, p) == MapColor.WATER) {
                        p = p.below();
                        depth++;
                    }
                    b = depth > 7 ? MapColor.Brightness.LOW : depth > 3 ? MapColor.Brightness.NORMAL : MapColor.Brightness.HIGH;
                } else {
                    b = h > north[dx] ? MapColor.Brightness.HIGH : h < north[dx] ? MapColor.Brightness.LOW : MapColor.Brightness.NORMAL;
                }
                north[dx] = h;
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
