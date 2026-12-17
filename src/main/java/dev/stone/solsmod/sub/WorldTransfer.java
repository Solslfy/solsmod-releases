package dev.stone.solsmod.sub;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.stone.solsmod.SolsMod;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.util.Util;
import net.minecraft.world.level.storage.LevelResource;

/**
 * Moving a world into a sub server. /solsmod-world-export (in singleplayer or on a server) zips the world's
 * overworld, nether and end into .minecraft/solsmod-exports. On a Solsmod server, /solsmod-sub import <name> lets
 * an op pick one of their exports, uploads it over the connection and turns it into a sub server.
 */
public final class WorldTransfer {
    public static final int PIECE = 30000;
    public static final long MAX_SIZE = 2L * 1024 * 1024 * 1024;
    static final String[][] DIMS = {{"overworld", ""}, {"the_nether", "_nether"}, {"the_end", "_end"}};

    // ------------------------------------------------------------------ payloads

    /** Server -> client: pick an export to upload as sub server `name`. */
    public record Ask(String name) implements CustomPacketPayload {
        public static final Type<Ask> TYPE = new Type<>(Identifier.fromNamespaceAndPath("solsmod", "import_ask"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Ask> CODEC = StreamCodec.composite(ByteBufCodecs.STRING_UTF8, Ask::name, Ask::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Client -> server: here comes a file of `size` bytes for sub server `name`. */
    public record Start(String name, long size) implements CustomPacketPayload {
        public static final Type<Start> TYPE = new Type<>(Identifier.fromNamespaceAndPath("solsmod", "import_start"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Start> CODEC = StreamCodec.composite(
            ByteBufCodecs.STRING_UTF8, Start::name, ByteBufCodecs.VAR_LONG, Start::size, Start::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Client -> server: the next piece of the file (empty = cancel). */
    public record Piece(byte[] data) implements CustomPacketPayload {
        public static final Type<Piece> TYPE = new Type<>(Identifier.fromNamespaceAndPath("solsmod", "import_piece"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Piece> CODEC = StreamCodec.composite(ByteBufCodecs.BYTE_ARRAY, Piece::data, Piece::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    /** Server -> client: how it's going (shown on the import screen). done = finished or failed. */
    public record Status(String text, boolean ok, boolean done) implements CustomPacketPayload {
        public static final Type<Status> TYPE = new Type<>(Identifier.fromNamespaceAndPath("solsmod", "import_status"));
        public static final StreamCodec<RegistryFriendlyByteBuf, Status> CODEC = StreamCodec.composite(
            ByteBufCodecs.STRING_UTF8, Status::text, ByteBufCodecs.BOOL, Status::ok, ByteBufCodecs.BOOL, Status::done, Status::new);

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    private static final class Upload {
        final String name;
        final long size;
        final Path file;
        final OutputStream out;
        long got;
        int lastTenth;

        Upload(String name, long size, Path file) throws IOException {
            this.name = name;
            this.size = size;
            this.file = file;
            this.out = Files.newOutputStream(file, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
        }
    }

    private static final Map<UUID, Upload> UPLOADS = new HashMap<>();
    private static final Map<UUID, String> ASKED = new HashMap<>();

    public static void register() {
        PayloadTypeRegistry.clientboundPlay().register(Ask.TYPE, Ask.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(Status.TYPE, Status.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(Start.TYPE, Start.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(Piece.TYPE, Piece.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(Start.TYPE, (p, ctx) -> start(ctx.player(), p));
        ServerPlayNetworking.registerGlobalReceiver(Piece.TYPE, (p, ctx) -> piece(ctx.player(), p));
        ServerPlayConnectionEvents.DISCONNECT.register((h, s) -> cancel(h.getPlayer().getUUID()));
        ServerLifecycleEvents.SERVER_STOPPING.register(s -> List.copyOf(UPLOADS.keySet()).forEach(WorldTransfer::cancel));
        CommandRegistrationCallback.EVENT.register((d, ctx, env) -> d.register(Commands.literal("solsmod-world-export")
            .requires(s -> s.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER) || s.getServer() != null && s.getServer().isSingleplayer())
            .executes(c -> export(c.getSource()))));
    }

    private static void status(ServerPlayer p, String text, boolean ok, boolean done) {
        if (ServerPlayNetworking.canSend(p, Status.TYPE)) {
            ServerPlayNetworking.send(p, new Status(text, ok, done));
        }
        if (done) {
            p.sendSystemMessage(Component.literal(text).withStyle(ok ? ChatFormatting.GREEN : ChatFormatting.RED));
        }
    }

    // ------------------------------------------------------------------ export

    public static Path exportDir() {
        return FabricLoader.getInstance().getGameDir().resolve("solsmod-exports");
    }

    private static int export(CommandSourceStack source) {
        MinecraftServer server = source.getServer();
        server.saveEverything(true, true, true);
        Path world = server.getWorldPath(LevelResource.ROOT);
        String worldName = world.toAbsolutePath().normalize().getFileName().toString();
        String file = worldName.replaceAll("[^A-Za-z0-9 _.-]", "_") + " " + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH-mm")) + ".zip";
        BlockPos spawn = server.overworld().getRespawnData().pos();
        JsonObject info = new JsonObject();
        info.addProperty("name", worldName);
        info.addProperty("seed", server.overworld().getSeed());
        info.addProperty("spawn_x", spawn.getX());
        info.addProperty("spawn_y", spawn.getY());
        info.addProperty("spawn_z", spawn.getZ());
        // wireless redstone keeps its frequencies (and which transmitters are on) outside the world's chunks
        com.google.gson.JsonArray wireless = new com.google.gson.JsonArray();
        var freq = com.stone.wirelessredstone.FrequencyData.get(server);
        freq.blocksView().forEach((f, set) -> {
            for (var gp : set) {
                if (gp.dimension().identifier().getNamespace().equals("minecraft")) {
                    JsonObject w = new JsonObject();
                    w.addProperty("dim", gp.dimension().identifier().getPath());
                    w.addProperty("x", gp.pos().getX());
                    w.addProperty("y", gp.pos().getY());
                    w.addProperty("z", gp.pos().getZ());
                    w.addProperty("f", f);
                    var on = freq.activeView().get(f);
                    w.addProperty("on", on != null && on.contains(gp));
                    wireless.add(w);
                }
            }
        });
        info.add("wireless", wireless);
        // the world's Solsmod settings (/solsmod-setting): an imported world gets them as its own (never the assistant key)
        try {
            JsonObject settings = JsonParser.parseString(Files.readString(FabricLoader.getInstance().getConfigDir().resolve("carpetfix.json"))).getAsJsonObject();
            for (String k : settings.keySet().toArray(String[]::new)) {
                if (k.startsWith("assistant")) {
                    settings.remove(k);
                }
            }
            info.add("settings", settings);
        } catch (Exception ignored) {
        }
        source.sendSuccess(() -> Component.literal("Exporting " + worldName + "...").withStyle(ChatFormatting.GRAY), false);
        Util.ioPool().execute(() -> {
            try {
                Files.createDirectories(exportDir());
                Path out = exportDir().resolve(file);
                try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(out))) {
                    zip.putNextEntry(new ZipEntry("solsmod-export.json"));
                    zip.write(info.toString().getBytes(StandardCharsets.UTF_8));
                    zip.closeEntry();
                    for (String[] dim : DIMS) {
                        Path dir = world.resolve("dimensions").resolve("minecraft").resolve(dim[0]);
                        if (!Files.isDirectory(dir)) {
                            continue;
                        }
                        try (Stream<Path> files = Files.walk(dir)) {
                            for (Path f : (Iterable<Path>) files.filter(Files::isRegularFile)::iterator) {
                                String rel = dir.relativize(f).toString().replace('\\', '/');
                                if (rel.endsWith(".lock")) {
                                    continue;
                                }
                                zip.putNextEntry(new ZipEntry(dim[0] + "/" + rel));
                                Files.copy(f, zip);
                                zip.closeEntry();
                            }
                        }
                    }
                }
                long mb = Math.max(1, Files.size(out) / (1024 * 1024));
                server.execute(() -> source.sendSuccess(() -> Component.literal("Exported " + worldName + " (" + mb + " MB) to solsmod-exports. On a Solsmod server: /solsmod-sub import <name>")
                    .withStyle(ChatFormatting.GREEN), false));
            } catch (IOException e) {
                SolsMod.LOGGER.error("World export failed", e);
                server.execute(() -> source.sendFailure(Component.literal("Export failed: " + e.getMessage())));
            }
        });
        return 1;
    }

    // ------------------------------------------------------------------ import

    static boolean ask(ServerPlayer p, String name) {
        if (!ServerPlayNetworking.canSend(p, Ask.TYPE)) {
            p.sendSystemMessage(Component.literal("Importing needs Solsmod installed in your game (the world uploads from your computer)").withStyle(ChatFormatting.RED));
            return false;
        }
        ASKED.put(p.getUUID(), name);
        ServerPlayNetworking.send(p, new Ask(name));
        return true;
    }

    private static Path importDir(MinecraftServer s) {
        return s.getWorldPath(LevelResource.ROOT).resolve("solsmod").resolve("imports");
    }

    private static void start(ServerPlayer p, Start msg) {
        String name = ASKED.remove(p.getUUID());
        if (name == null || !name.equals(msg.name()) || !p.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER)) {
            status(p, "Run /solsmod-sub import <name> first", false, true);
            return;
        }
        if (msg.size() <= 0 || msg.size() > MAX_SIZE) {
            status(p, "That export is too big to upload (2 GB at most)", false, true);
            return;
        }
        String bad = SubServers.badName(name);
        if (bad != null) {
            status(p, bad, false, true);
            return;
        }
        cancel(p.getUUID());
        try {
            Files.createDirectories(importDir(p.level().getServer()));
            UPLOADS.put(p.getUUID(), new Upload(name, msg.size(), importDir(p.level().getServer()).resolve(p.getUUID() + ".zip")));
            status(p, "Uploading...", true, false);
        } catch (IOException e) {
            status(p, "Couldn't start the upload: " + e.getMessage(), false, true);
        }
    }

    private static void piece(ServerPlayer p, Piece msg) {
        Upload up = UPLOADS.get(p.getUUID());
        if (up == null) {
            return;
        }
        if (msg.data().length == 0) {
            cancel(p.getUUID());
            status(p, "Import cancelled", false, true);
            return;
        }
        try {
            up.out.write(msg.data());
            up.got += msg.data().length;
        } catch (IOException e) {
            cancel(p.getUUID());
            status(p, "Upload failed: " + e.getMessage(), false, true);
            return;
        }
        int tenth = (int) (up.got * 10 / up.size);
        if (tenth != up.lastTenth) {
            up.lastTenth = tenth;
            status(p, "Uploading... " + tenth * 10 + "%", true, false);
        }
        if (up.got >= up.size) {
            UPLOADS.remove(p.getUUID());
            try {
                up.out.close();
            } catch (IOException ignored) {
            }
            status(p, "Unpacking the world...", true, false);
            finish(p, up);
        }
    }

    private static void cancel(UUID id) {
        Upload up = UPLOADS.remove(id);
        if (up != null) {
            try {
                up.out.close();
                Files.deleteIfExists(up.file);
            } catch (IOException ignored) {
            }
        }
    }

    /** Unzips into the sub server's dimension folders (off the main thread), then opens it. */
    private static void finish(ServerPlayer p, Upload up) {
        MinecraftServer server = p.level().getServer();
        String name = up.name;
        Util.ioPool().execute(() -> {
            JsonObject info = null;
            boolean any = false;
            try (ZipInputStream zip = new ZipInputStream(Files.newInputStream(up.file))) {
                ZipEntry e;
                while ((e = zip.getNextEntry()) != null) {
                    if (e.isDirectory()) {
                        continue;
                    }
                    String n = e.getName().replace('\\', '/');
                    if (n.equals("solsmod-export.json")) {
                        info = JsonParser.parseString(new String(zip.readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
                        continue;
                    }
                    for (String[] dim : DIMS) {
                        if (n.startsWith(dim[0] + "/")) {
                            Path base = SubServers.dimensionDir(server, name, dim[1]).toAbsolutePath().normalize();
                            Path target = base.resolve(n.substring(dim[0].length() + 1)).normalize();
                            if (!target.startsWith(base)) {
                                break; // a path trying to escape the folder: skip it
                            }
                            Files.createDirectories(target.getParent());
                            try (OutputStream out = Files.newOutputStream(target)) {
                                copy(zip, out);
                            }
                            any = true;
                            break;
                        }
                    }
                }
            } catch (IOException | RuntimeException ex) {
                SolsMod.LOGGER.error("World import failed", ex);
                server.execute(() -> status(p, "That file isn't a Solsmod world export: " + ex.getMessage(), false, true));
                cleanup(server, up, name, true);
                return;
            } finally {
                try {
                    Files.deleteIfExists(up.file);
                } catch (IOException ignored) {
                }
            }
            if (info == null || !any) {
                server.execute(() -> status(p, "That file isn't a Solsmod world export (make one with /solsmod-world-export)", false, true));
                cleanup(server, up, name, true);
                return;
            }
            JsonObject i = info;
            server.execute(() -> {
                String bad = SubServers.badName(name);
                if (bad != null) {
                    status(p, bad, false, true);
                    return;
                }
                long seed = i.has("seed") ? i.get("seed").getAsLong() : 0L;
                BlockPos spawn = new BlockPos(i.has("spawn_x") ? i.get("spawn_x").getAsInt() : 0, i.has("spawn_y") ? i.get("spawn_y").getAsInt() : 64,
                    i.has("spawn_z") ? i.get("spawn_z").getAsInt() : 0);
                SubServers.addImported(name, seed, spawn);
                if (i.has("settings") && i.get("settings").isJsonObject()) {
                    SubSettings.makeOwn(name, i.getAsJsonObject("settings"));
                }
                if (i.has("wireless")) {
                    var freq = com.stone.wirelessredstone.FrequencyData.get(server);
                    for (var el : i.getAsJsonArray("wireless")) {
                        JsonObject w = el.getAsJsonObject();
                        String d = w.get("dim").getAsString();
                        String suffix = d.equals("the_nether") ? "_nether" : d.equals("the_end") ? "_end" : "";
                        var key = net.minecraft.resources.ResourceKey.create(net.minecraft.core.registries.Registries.DIMENSION,
                            net.minecraft.resources.Identifier.fromNamespaceAndPath("solsmod", "sub_" + name + suffix));
                        var gp = net.minecraft.core.GlobalPos.of(key, new BlockPos(w.get("x").getAsInt(), w.get("y").getAsInt(), w.get("z").getAsInt()));
                        int f = w.get("f").getAsInt();
                        freq.track(gp, f);
                        if (w.get("on").getAsBoolean()) {
                            freq.setTransmitting(gp, f, true);
                        }
                    }
                }
                String from = i.has("name") ? i.get("name").getAsString() : "the world";
                status(p, "Imported " + from + " as sub server " + name + ". Add a join NPC with /solsmod-sub npc " + name, true, true);
            });
        });
    }

    private static void cleanup(MinecraftServer server, Upload up, String name, boolean folders) {
        if (!folders) {
            return;
        }
        for (String[] dim : DIMS) {
            Path dir = SubServers.dimensionDir(server, name, dim[1]);
            if (Files.isDirectory(dir)) {
                try (Stream<Path> walk = Files.walk(dir)) {
                    walk.sorted(java.util.Comparator.reverseOrder()).forEach(f -> {
                        try {
                            Files.delete(f);
                        } catch (IOException ignored) {
                        }
                    });
                } catch (IOException ignored) {
                }
            }
        }
    }

    private static void copy(InputStream in, OutputStream out) throws IOException {
        byte[] buf = new byte[65536];
        int n;
        while ((n = in.read(buf)) > 0) {
            out.write(buf, 0, n);
        }
    }

    private WorldTransfer() {
    }
}
