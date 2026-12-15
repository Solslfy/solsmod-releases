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

    /** Loads (or generates) the tile's chunks off the main thread, then sends its colours. */
    private static void sendTile(ServerPlayer player, ServerLevel level, int x0, int z0) {
        java.util.Map<Long, java.util.concurrent.CompletableFuture<?>> futures = new java.util.LinkedHashMap<>();
        for (int cx = x0 >> 4; cx <= (x0 + TILE - 1) >> 4; cx++) {
            for (int cz = z0 >> 4; cz <= (z0 + TILE - 1) >> 4; cz++) {
                futures.put(net.minecraft.world.level.ChunkPos.pack(cx, cz),
                    level.getChunkSource().getChunkFuture(cx, cz, net.minecraft.world.level.chunk.status.ChunkStatus.FULL, true));
            }
        }
        java.util.concurrent.CompletableFuture.allOf(futures.values().toArray(new java.util.concurrent.CompletableFuture[0]))
            .thenRunAsync(() -> {
                java.util.Map<Long, net.minecraft.world.level.chunk.ChunkAccess> chunks = new java.util.HashMap<>();
                futures.forEach((k, f) -> {
                    Object r = f.join();
                    if (r instanceof net.minecraft.server.level.ChunkResult<?> res && res.orElse(null) instanceof net.minecraft.world.level.chunk.ChunkAccess c) {
                        chunks.put(k, c);
                    }
                });
                if (!player.hasDisconnected()) {
                    ServerPlayNetworking.send(player, new Tile(x0, z0, colors(level, chunks, x0, z0)));
                }
            }, level.getServer());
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
