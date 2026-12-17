package dev.stone.solsmod.sub;

import com.mojang.math.Transformation;
import eu.pb4.polymer.virtualentity.api.ElementHolder;
import eu.pb4.polymer.virtualentity.api.attachment.ManualAttachment;
import eu.pb4.polymer.virtualentity.api.elements.BlockDisplayElement;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Brightness;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * /spawnzone (ops and Builders): shows the edge of the sub server's spawn protection as a glowing glass ring on the
 * ground, like the sound range ring. Only the player who turned it on sees it (virtual entities sent just to them).
 */
final class SpawnZone {
    private static final int MAX_PIECES = 1500;
    private static final Map<UUID, View> VIEWS = new HashMap<>();

    private static final class View {
        ElementHolder holder;
        String sub = "";
        int radius = -1;
        BlockPos builtAt = BlockPos.ZERO;
        int loadedChunks = -1;
    }

    static int toggle(ServerPlayer p) {
        if (!SubServers.protectionExempt(p)) {
            p.sendSystemMessage(Component.literal("Only ops and Builders can show the spawn zone").withStyle(ChatFormatting.RED));
            return 0;
        }
        View v = VIEWS.remove(p.getUUID());
        if (v != null) {
            clear(v);
            p.sendSystemMessage(Component.literal("Spawn zone hidden").withStyle(ChatFormatting.GRAY));
            return 1;
        }
        VIEWS.put(p.getUUID(), new View());
        SubServers.Sub sub = SubServers.sub(SubServers.groupOf(p.level()));
        if (sub == null || sub.protect <= 0) {
            p.sendSystemMessage(Component.literal("Spawn zone shown in sub servers with spawn protection (none here). Run /spawnzone again to hide it.")
                .withStyle(ChatFormatting.GRAY));
        } else {
            p.sendSystemMessage(Component.literal("Showing " + sub.name + "'s spawn protection (" + sub.protect + " blocks around spawn). Run /spawnzone again to hide it.")
                .withStyle(ChatFormatting.GREEN));
        }
        tick(p.level().getServer(), p, VIEWS.get(p.getUUID()));
        return 1;
    }

    static void tickAll(MinecraftServer server) {
        if (VIEWS.isEmpty() || server.getTickCount() % 40 != 0) {
            return;
        }
        for (var it = VIEWS.entrySet().iterator(); it.hasNext(); ) {
            var e = it.next();
            ServerPlayer p = server.getPlayerList().getPlayer(e.getKey());
            if (p == null) {
                clear(e.getValue());
                it.remove();
                continue;
            }
            tick(server, p, e.getValue());
        }
    }

    private static void clear(View v) {
        if (v.holder != null) {
            v.holder.destroy();
            v.holder = null;
        }
        v.radius = -1;
    }

    private static void tick(MinecraftServer server, ServerPlayer p, View v) {
        SubServers.Sub sub = SubServers.sub(SubServers.groupOf(p.level()));
        boolean here = sub != null && sub.protect > 0 && sub.over != null && p.level().dimension().equals(sub.over.getRegistryKey());
        if (!here) {
            clear(v);
            return;
        }
        ServerLevel level = p.level();
        int loaded = countLoaded(level, sub);
        // rebuild when the zone changed, when you moved a good way, or when more of the ring has loaded
        if (v.holder != null && v.sub.equals(sub.name) && v.radius == sub.protect && v.loadedChunks == loaded
            && v.builtAt.distManhattan(p.blockPosition()) < 32) {
            return;
        }
        clear(v);
        v.sub = sub.name;
        v.radius = sub.protect;
        v.builtAt = p.blockPosition();
        v.loadedChunks = loaded;
        BlockPos c = sub.spawn;
        ElementHolder holder = new ElementHolder();
        double r = sub.protect + 0.5;
        double circumference = 2 * Math.PI * r;
        int pieces = (int) Math.min(MAX_PIECES, Math.ceil(circumference));
        double step = circumference / pieces;
        int added = 0;
        for (int i = 0; i < pieces; i++) {
            double a = i * 2 * Math.PI / pieces;
            double x = c.getX() + 0.5 + Math.cos(a) * r;
            double z = c.getZ() + 0.5 + Math.sin(a) * r;
            int bx = (int) Math.floor(x);
            int bz = (int) Math.floor(z);
            if (level.getChunkSource().getChunkNow(bx >> 4, bz >> 4) == null) {
                continue;
            }
            int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, bx, bz);
            BlockDisplayElement el = new BlockDisplayElement(net.minecraft.core.registries.BuiltInRegistries.BLOCK.getValue(net.minecraft.resources.Identifier.withDefaultNamespace("red_stained_glass")).defaultBlockState());
            // a flat glass tile along the circle, lying on the ground
            float len = (float) (step * 1.05);
            Quaternionf rot = new Quaternionf().rotateY((float) (-a - Math.PI / 2));
            Vector3f offset = rot.transform(new Vector3f(-len / 2, 0.0F, -0.5F), new Vector3f());
            el.setTransformation(new Transformation(offset, rot, new Vector3f(len, 0.35F, 1.0F), null));
            el.setBrightness(new Brightness(15, 15));
            el.setViewRange(4.0F);
            el.setGlowColorOverride(0xFF5555);
            el.setGlowing(true);
            el.setOffset(new Vec3(x - c.getX(), y + 0.02 - c.getY(), z - c.getZ()));
            holder.addElement(el);
            added++;
        }
        if (added == 0) {
            return;
        }
        new ManualAttachment(holder, level, () -> Vec3.atLowerCornerOf(c));
        holder.startWatching(p);
        v.holder = holder;
    }

    /** How many of the chunks under the ring are loaded (to notice when more of it can be drawn). */
    private static int countLoaded(ServerLevel level, SubServers.Sub sub) {
        int n = 0;
        int r = sub.protect;
        int samples = 64;
        for (int i = 0; i < samples; i++) {
            double a = i * 2 * Math.PI / samples;
            int x = sub.spawn.getX() + (int) Math.round(Math.cos(a) * r);
            int z = sub.spawn.getZ() + (int) Math.round(Math.sin(a) * r);
            if (level.getChunkSource().getChunkNow(x >> 4, z >> 4) != null) {
                n++;
            }
        }
        return n;
    }

    static void forget(UUID id) {
        View v = VIEWS.remove(id);
        if (v != null) {
            clear(v);
        }
    }

    private SpawnZone() {
    }
}
