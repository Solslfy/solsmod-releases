package dev.stone.solsmod.pearl;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.stone.solsmod.SolsMod;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtOps;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.LevelResource;

/**
 * What a portal drop's portals stand in place of, written to {@code world/solsmod/portal_drops/} before they're built:
 * after a crash the portals that were saved with the world are taken away and the blocks put back. The file goes once
 * the portals are gone and the world had time to save that.
 */
final class PortalBlocks {
    /** Ticks after the portals are gone until their file is: changed chunks are saved well within this. */
    private static final int KEEP = 600;
    /** How long a crashed drop waits for its world (a sub server) before it's given up: it was deleted. */
    private static final int WORLD_TIMEOUT = 1200;

    private record Cell(BlockPos pos, BlockState state) {
        static final Codec<Cell> CODEC = RecordCodecBuilder.create(i -> i.group(
            BlockPos.CODEC.fieldOf("pos").forGetter(Cell::pos),
            BlockState.CODEC.fieldOf("state").forGetter(Cell::state)
        ).apply(i, Cell::new));
    }

    private record Saved(String world, List<Cell> before, List<Cell> ground) {
        static final Codec<Saved> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.STRING.fieldOf("world").forGetter(Saved::world),
            Cell.CODEC.listOf().fieldOf("before").forGetter(Saved::before),
            Cell.CODEC.listOf().fieldOf("ground").forGetter(Saved::ground)
        ).apply(i, Saved::new));

        ResourceKey<Level> key() {
            return ResourceKey.create(Registries.DIMENSION, Identifier.parse(this.world));
        }
    }

    /** Files of portals that are gone, and the tick they can be deleted at. */
    private static final Map<Path, Integer> DONE = new LinkedHashMap<>();
    /** Portals a crash left behind, still to be taken away, and the tick they're given up at. */
    private static final Map<Path, Saved> LEFT = new LinkedHashMap<>();
    private static int giveUpAt;

    private static Path folder(MinecraftServer server) {
        return server.getWorldPath(LevelResource.ROOT).resolve("solsmod").resolve("portal_drops");
    }

    static Path file(MinecraftServer server) {
        return folder(server).resolve(UUID.randomUUID() + ".dat");
    }

    /** Writes it down now: call before the blocks change. */
    static void save(Path file, ServerLevel level, Map<BlockPos, BlockState> before, Map<BlockPos, BlockState> ground) {
        Saved saved = new Saved(level.dimension().identifier().toString(), cells(before), cells(ground));
        try {
            Files.createDirectories(file.getParent());
            Path half = file.resolveSibling(file.getFileName() + ".tmp");
            NbtIo.writeCompressed((CompoundTag) Saved.CODEC.encodeStart(NbtOps.INSTANCE, saved).getOrThrow(), half);
            Files.move(half, file, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException | RuntimeException e) {
            SolsMod.LOGGER.error("Couldn't save what a portal drop replaces: a crash now would leave its portals", e);
        }
    }

    private static List<Cell> cells(Map<BlockPos, BlockState> blocks) {
        return blocks.entrySet().stream().map(e -> new Cell(e.getKey(), e.getValue())).toList();
    }

    /** Takes portals away and puts back what was there (leaving what a player changed since). */
    static void putBack(ServerLevel level, Map<BlockPos, BlockState> before, Map<BlockPos, BlockState> ground) {
        List<BlockPos> order = new ArrayList<>(before.keySet());
        // portal blocks first, then the frames, so nothing pops or drops
        order.sort((a, b) -> Boolean.compare(!level.getBlockState(a).is(Blocks.NETHER_PORTAL), !level.getBlockState(b).is(Blocks.NETHER_PORTAL)));
        for (BlockPos q : order) {
            BlockState now = level.getBlockState(q);
            if (now.is(Blocks.NETHER_PORTAL) || now.is(Blocks.OBSIDIAN)) {
                level.setBlock(q, before.get(q), 18);
            }
        }
        for (Map.Entry<BlockPos, BlockState> g : ground.entrySet()) {
            if (g.getValue().is(Blocks.GRASS_BLOCK) && level.getBlockState(g.getKey()).is(Blocks.DIRT)) {
                level.setBlock(g.getKey(), g.getValue(), 18);
            }
        }
        for (BlockPos q : order) {
            level.updateNeighborsAt(q, level.getBlockState(q).getBlock());
        }
    }

    /** The portals of this file are gone: it's deleted once the world had time to save that. */
    static void done(MinecraftServer server, Path file) {
        DONE.put(file, server.getTickCount() + KEEP);
    }

    static void delete(Path file) {
        try {
            Files.deleteIfExists(file);
        } catch (IOException e) {
            SolsMod.LOGGER.error("Couldn't delete a portal drop's file", e);
        }
    }

    /** The server started: files that are still there are from portals a crash left in the world. */
    static void load(MinecraftServer server) {
        giveUpAt = server.getTickCount() + WORLD_TIMEOUT;
        for (Path file : files(server)) {
            try {
                LEFT.put(file, read(file));
            } catch (IOException | RuntimeException e) {
                SolsMod.LOGGER.error("Couldn't read what a portal drop replaced: {}", file, e);
            }
        }
    }

    static void tick(MinecraftServer server) {
        LEFT.entrySet().removeIf(e -> {
            Saved saved = e.getValue();
            ServerLevel level = server.getLevel(saved.key());
            if (level == null) {
                if (server.getTickCount() < giveUpAt) {
                    return false;
                }
                delete(e.getKey()); // its sub server is gone
                return true;
            }
            Map<BlockPos, BlockState> before = new LinkedHashMap<>();
            Map<BlockPos, BlockState> ground = new LinkedHashMap<>();
            saved.before.forEach(c -> before.put(c.pos(), c.state()));
            saved.ground.forEach(c -> ground.put(c.pos(), c.state()));
            putBack(level, before, ground);
            done(server, e.getKey());
            SolsMod.LOGGER.info("Took away portals a crash left in {}", saved.world);
            return true;
        });
        DONE.entrySet().removeIf(e -> {
            if (server.getTickCount() < e.getValue()) {
                return false;
            }
            delete(e.getKey());
            return true;
        });
    }

    /** These worlds are put back from a backup: what portals replaced in them doesn't belong there any more. */
    static void forget(MinecraftServer server, Set<Identifier> worlds) {
        for (Path file : files(server)) {
            try {
                if (worlds.contains(Identifier.tryParse(read(file).world))) {
                    delete(file);
                }
            } catch (IOException | RuntimeException e) {
                SolsMod.LOGGER.error("Couldn't read what a portal drop replaced: {}", file, e);
            }
        }
    }

    /** The server stopped, so the worlds are saved: nothing left to put back. */
    static void stopped() {
        DONE.keySet().forEach(PortalBlocks::delete);
        DONE.clear();
        LEFT.clear();
    }

    private static Saved read(Path file) throws IOException {
        return Saved.CODEC.parse(NbtOps.INSTANCE, NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap())).getOrThrow();
    }

    private static List<Path> files(MinecraftServer server) {
        if (!Files.isDirectory(folder(server))) {
            return List.of();
        }
        try (Stream<Path> saved = Files.list(folder(server))) {
            return saved.filter(f -> f.toString().endsWith(".dat")).toList();
        } catch (IOException e) {
            SolsMod.LOGGER.error("Couldn't look for portals a crash left behind", e);
            return List.of();
        }
    }

    private PortalBlocks() {
    }
}
