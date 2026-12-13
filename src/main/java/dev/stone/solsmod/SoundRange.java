package dev.stone.solsmod;

import com.mojang.math.Transformation;
import dev.stone.solsmod.mixin.BlockDisplayInvoker;
import dev.stone.solsmod.mixin.DisplayInvoker;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Brightness;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix3f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * /solsmod-soundrange: toggles a see-through glass ball (plus a ring on the ground) showing how far every sound block near you can be heard
 * (note blocks 48, jukeboxes 64, bells 32, sculk shriekers 80) and how far sculk sensors hear vibrations (8 / 16).
 * Each kind has its own colour; the ring is drawn at the block's height, following the ground, and the sound block
 * itself glows. It refreshes every few seconds while on, so new/moved blocks show up.
 */
public final class SoundRange {
    public static final String TAG = "solsmod_soundrange";
    private static final int SCAN_RADIUS = 64; // look for sound blocks this far around you (sideways)
    private static final int SCAN_HEIGHT = 32;
    private static final int MAX_GHOSTS = 10000;
    private static final Map<UUID, Shown> SHOWN = new HashMap<>();
    private static boolean spawning;

    private record Kind(String name, int range, Block glass, int color, String what) {
    }

    private static Block glass(String color) {
        return net.minecraft.core.registries.BuiltInRegistries.BLOCK.getValue(net.minecraft.resources.Identifier.withDefaultNamespace(color + "_stained_glass"));
    }

    private static final Kind NOTE = new Kind("Note block", 48, glass("lime"), 0x55FF55, "heard");
    private static final Kind JUKEBOX = new Kind("Jukebox", 64, glass("purple"), 0xAA55FF, "heard");
    private static final Kind BELL = new Kind("Bell", 32, glass("yellow"), 0xFFDD33, "heard");
    private static final Kind SHRIEKER = new Kind("Sculk shrieker", 80, glass("light_blue"), 0x55CCFF, "heard");
    private static final Kind CALIBRATED = new Kind("Calibrated sculk sensor", 16, glass("orange"), 0xFF9933, "hears vibrations within");
    private static final Kind SENSOR = new Kind("Sculk sensor", 8, glass("cyan"), 0x33DDDD, "hears vibrations within");

    private static Kind kindOf(BlockState s) {
        if (s.is(Blocks.NOTE_BLOCK)) {
            return NOTE;
        } else if (s.is(Blocks.JUKEBOX)) {
            return JUKEBOX;
        } else if (s.is(Blocks.BELL)) {
            return BELL;
        } else if (s.is(Blocks.SCULK_SHRIEKER)) {
            return SHRIEKER;
        } else if (s.is(Blocks.CALIBRATED_SCULK_SENSOR)) {
            return CALIBRATED;
        } else if (s.is(Blocks.SCULK_SENSOR)) {
            return SENSOR;
        }
        return null;
    }

    private static final class Shown {
        final List<Entity> ghosts = new ArrayList<>();
        Map<BlockPos, Kind> blocks = new LinkedHashMap<>();
        int nextRefresh;
    }

    public static void register() {
        CommandRegistrationCallback.EVENT.register((d, ctx, env) -> d.register(
            Commands.literal("solsmod-soundrange").executes(c -> {
                ServerPlayer p = c.getSource().getPlayerOrException();
                if (SHOWN.containsKey(p.getUUID())) {
                    hide(p.getUUID());
                    p.sendSystemMessage(Component.literal("Sound ranges hidden").withStyle(ChatFormatting.GRAY));
                } else {
                    Shown s = new Shown();
                    SHOWN.put(p.getUUID(), s);
                    refresh(p, s, true);
                }
                return 1;
            })
        ));
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (SHOWN.isEmpty()) {
                return;
            }
            for (UUID id : new ArrayList<>(SHOWN.keySet())) {
                ServerPlayer p = server.getPlayerList().getPlayer(id);
                Shown s = SHOWN.get(id);
                if (p == null) {
                    hide(id);
                } else if (--s.nextRefresh <= 0) {
                    refresh(p, s, false);
                }
            }
        });
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> hide(handler.player.getUUID()));
        // ghosts never outlive the session (e.g. after a crash they'd be saved in the world)
        ServerEntityEvents.ENTITY_LOAD.register((e, level) -> {
            if (!spawning && e instanceof Display && e.entityTags().contains(TAG) && !isLive(e)) {
                e.discard();
            }
        });
    }

    private static boolean isLive(Entity e) {
        for (Shown s : SHOWN.values()) {
            if (s.ghosts.contains(e)) {
                return true;
            }
        }
        return false;
    }

    private static void hide(UUID id) {
        Shown s = SHOWN.remove(id);
        if (s != null) {
            s.ghosts.forEach(Entity::discard);
            s.ghosts.clear();
        }
    }

    private static void refresh(ServerPlayer p, Shown s, boolean announce) {
        s.nextRefresh = 100;
        ServerLevel level = p.level();
        Map<BlockPos, Kind> found = scan(level, p.blockPosition());
        if (!announce && found.equals(s.blocks)) {
            return; // nothing changed
        }
        s.blocks = found;
        s.ghosts.forEach(Entity::discard);
        s.ghosts.clear();
        // nearest blocks first, so the limit cuts the far ones
        List<Map.Entry<BlockPos, Kind>> order = new ArrayList<>(found.entrySet());
        order.sort((a, b) -> Double.compare(a.getKey().distSqr(p.blockPosition()), b.getKey().distSqr(p.blockPosition())));
        Set<BlockPos> used = new LinkedHashSet<>();
        int shown = 0;
        for (Map.Entry<BlockPos, Kind> e : order) {
            if (s.ghosts.size() >= MAX_GHOSTS) {
                break;
            }
            Kind k = e.getValue();
            s.ghosts.add(ghost(level, e.getKey(), k, 1.04F, true)); // the sound block itself glows
            // the whole reach as a see-through ball of glass panels (about 1,800 per ball, bigger panels for bigger balls)
            for (Entity tile : ball(level, e.getKey(), k, MAX_GHOSTS - s.ghosts.size())) {
                s.ghosts.add(tile);
            }
            // plus where it meets the ground at the block's height
            for (BlockPos q : ring(level, e.getKey(), k.range())) {
                if (s.ghosts.size() >= MAX_GHOSTS) {
                    break;
                }
                if (used.add(q)) {
                    s.ghosts.add(ghost(level, q, k, 0.98F, false));
                }
            }
            shown++;
        }
        if (announce || shown != found.size()) {
            p.sendSystemMessage(summary(found, shown));
        }
    }

    private static Component summary(Map<BlockPos, Kind> found, int shown) {
        if (found.isEmpty()) {
            return Component.literal("No sound blocks within " + SCAN_RADIUS + " blocks. Run /solsmod-soundrange again to turn it off.").withStyle(ChatFormatting.GRAY);
        }
        Map<String, Kind> kinds = new LinkedHashMap<>();
        Map<String, Integer> counts = new LinkedHashMap<>();
        for (Kind k : found.values()) {
            kinds.putIfAbsent(k.name(), k);
            counts.merge(k.name(), 1, Integer::sum);
        }
        MutableComponent m = Component.literal("Showing sound ranges (run /solsmod-soundrange again to hide):").withStyle(ChatFormatting.LIGHT_PURPLE);
        for (Kind k : kinds.values()) {
            m.append(Component.literal("\n " + counts.get(k.name()) + "x " + k.name() + ": " + k.what() + " " + k.range() + " blocks")
                .withStyle(s -> s.withColor(k.color())));
        }
        if (shown < found.size()) {
            m.append(Component.literal("\n (only the nearest " + shown + " shown, too many to draw)").withStyle(ChatFormatting.GRAY));
        }
        return m;
    }

    /** Every sound block within SCAN_RADIUS sideways / SCAN_HEIGHT up and down (skips chunk sections without any). */
    private static Map<BlockPos, Kind> scan(ServerLevel level, BlockPos center) {
        Map<BlockPos, Kind> out = new LinkedHashMap<>();
        int minY = Math.max(level.getMinY(), center.getY() - SCAN_HEIGHT);
        int maxY = Math.min(level.getMaxY(), center.getY() + SCAN_HEIGHT);
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int cx = (center.getX() - SCAN_RADIUS) >> 4; cx <= (center.getX() + SCAN_RADIUS) >> 4; cx++) {
            for (int cz = (center.getZ() - SCAN_RADIUS) >> 4; cz <= (center.getZ() + SCAN_RADIUS) >> 4; cz++) {
                LevelChunk chunk = level.getChunkSource().getChunkNow(cx, cz);
                if (chunk == null) {
                    continue;
                }
                for (int sy = level.getSectionIndex(minY); sy <= level.getSectionIndex(maxY); sy++) {
                    LevelChunkSection sec = chunk.getSections()[sy];
                    if (sec.hasOnlyAir() || !sec.maybeHas(st -> kindOf(st) != null)) {
                        continue;
                    }
                    int baseY = level.getSectionYFromSectionIndex(sy) << 4;
                    for (int y = 0; y < 16; y++) {
                        for (int z = 0; z < 16; z++) {
                            for (int x = 0; x < 16; x++) {
                                BlockState st = sec.getBlockState(x, y, z);
                                Kind k = kindOf(st);
                                if (k != null) {
                                    m.set((cx << 4) + x, baseY + y, (cz << 4) + z);
                                    if (Math.abs(m.getX() - center.getX()) <= SCAN_RADIUS && Math.abs(m.getZ() - center.getZ()) <= SCAN_RADIUS
                                        && m.getY() >= minY && m.getY() <= maxY) {
                                        out.put(m.immutable(), k);
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        return out;
    }

    /**
     * The edge of the sound's reach at the block's own height: a circle of the given radius, each point moved up or
     * down (up to 8 blocks) to sit on the ground, so it follows hills instead of hiding inside them.
     */
    private static List<BlockPos> ring(ServerLevel level, BlockPos c, int r) {
        List<BlockPos> out = new ArrayList<>();
        Set<Long> seen = new java.util.HashSet<>();
        int steps = (int) Math.ceil(2 * Math.PI * r * 1.5);
        for (int i = 0; i < steps; i++) {
            double a = i * 2 * Math.PI / steps;
            int x = c.getX() + (int) Math.round(Math.cos(a) * r);
            int z = c.getZ() + (int) Math.round(Math.sin(a) * r);
            if (!seen.add(BlockPos.asLong(x, 0, z)) || level.getChunkSource().getChunkNow(x >> 4, z >> 4) == null) {
                continue;
            }
            out.add(onGround(level, x, c.getY(), z));
        }
        return out;
    }

    private static BlockPos onGround(ServerLevel level, int x, int y, int z) {
        BlockPos.MutableBlockPos m = new BlockPos.MutableBlockPos();
        for (int d = 0; d <= 8; d++) {
            for (int sign : d == 0 ? new int[]{1} : new int[]{1, -1}) {
                int yy = y + d * sign;
                m.set(x, yy, z);
                if (level.isOutsideBuildHeight(m)) {
                    continue;
                }
                BlockState here = level.getBlockState(m);
                BlockState below = level.getBlockState(m.below());
                if ((here.isAir() || here.canBeReplaced()) && !below.isAir() && below.getFluidState().isEmpty() && !below.canBeReplaced()) {
                    return m.immutable();
                }
            }
        }
        return new BlockPos(x, y, z); // in a solid area (underground): just show it at the block's height
    }

    /**
     * Glass panels covering a sphere of the kind's range around the block: latitude bands of panels about
     * range/12 blocks wide (at least 1), each turned to face the centre and lined up with the band.
     */
    private static List<Entity> ball(ServerLevel level, BlockPos c, Kind k, int budget) {
        List<Entity> out = new ArrayList<>();
        double r = k.range();
        double tile = Math.max(1.0, r / 12.0);
        Vec3 center = Vec3.atCenterOf(c);
        int bands = Math.max(2, (int) Math.round(Math.PI * r / tile));
        for (int b = 0; b <= bands && out.size() < budget; b++) {
            double theta = Math.PI * b / bands; // 0 = top, PI = bottom
            double ringR = r * Math.sin(theta);
            int around = b == 0 || b == bands ? 1 : Math.max(3, (int) Math.round(2 * Math.PI * ringR / tile));
            for (int i = 0; i < around && out.size() < budget; i++) {
                double phi = 2 * Math.PI * (i + (b % 2) * 0.5) / around;
                Vector3f n = new Vector3f((float) (Math.sin(theta) * Math.cos(phi)), (float) Math.cos(theta), (float) (Math.sin(theta) * Math.sin(phi)));
                Vec3 at = center.add(n.x * r, n.y * r, n.z * r);
                if (level.isOutsideBuildHeight(BlockPos.containing(at)) || level.getChunkSource().getChunkNow(Mth.floor(at.x) >> 4, Mth.floor(at.z) >> 4) == null) {
                    continue;
                }
                // panel axes: x along the band (east), y along the meridian, z = out from the centre
                Vector3f east = new Vector3f((float) -Math.sin(phi), 0, (float) Math.cos(phi));
                Vector3f north = new Vector3f(n).cross(east);
                if (north.lengthSquared() < 1.0E-6F) {
                    north.set(0, 0, 1);
                }
                north.normalize();
                Quaternionf rot = new Quaternionf().setFromNormalized(new Matrix3f(east, north, n));
                out.add(panel(level, at, rot, (float) (tile * 1.08), k));
            }
        }
        return out;
    }

    private static Entity panel(ServerLevel level, Vec3 at, Quaternionf rot, float w, Kind k) {
        Display.BlockDisplay d = new Display.BlockDisplay(EntityTypes.BLOCK_DISPLAY, level);
        ((BlockDisplayInvoker) d).solsmod$setBlockState(k.glass().defaultBlockState());
        float thick = 0.06F;
        // centre the w x w x thick panel on the point, then turn it to face outwards
        Vector3f offset = rot.transform(new Vector3f(-w / 2, -w / 2, -thick / 2), new Vector3f());
        ((DisplayInvoker) d).solsmod$setTransformation(new Transformation(offset, rot, new Vector3f(w, w, thick), null));
        ((DisplayInvoker) d).solsmod$setBrightness(new Brightness(15, 15));
        ((DisplayInvoker) d).solsmod$setViewRange(4.0F);
        d.setPos(at.x, at.y, at.z);
        d.addTag(TAG);
        spawning = true;
        try {
            level.addFreshEntity(d);
        } finally {
            spawning = false;
        }
        return d;
    }

    private static Entity ghost(ServerLevel level, BlockPos at, Kind k, float size, boolean source) {
        Display.BlockDisplay d = new Display.BlockDisplay(EntityTypes.BLOCK_DISPLAY, level);
        ((BlockDisplayInvoker) d).solsmod$setBlockState(k.glass().defaultBlockState());
        float off = (1.0F - size) / 2.0F;
        ((DisplayInvoker) d).solsmod$setTransformation(new Transformation(new Vector3f(off, off, off), null, new Vector3f(size, size, size), null));
        ((DisplayInvoker) d).solsmod$setBrightness(new Brightness(15, 15));
        ((DisplayInvoker) d).solsmod$setViewRange(4.0F); // visible from far away
        if (source) {
            ((DisplayInvoker) d).solsmod$setGlowColor(k.color());
            d.setGlowingTag(true);
        }
        d.setPos(at.getX(), at.getY(), at.getZ());
        d.addTag(TAG);
        spawning = true;
        try {
            level.addFreshEntity(d);
        } finally {
            spawning = false;
        }
        return d;
    }

    private SoundRange() {
    }
}
