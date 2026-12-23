package dev.stone.solsmod.pearl;

import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.PropertyMap;
import com.zack858.orbitalstrikewemmbu.OrbitalStrikeWemmbuMod;
import dev.stone.solsmod.mixin.PlayerInfoPacketAccessor;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoRemovePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket.Action;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket.Entry;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.decoration.Mannequin;
import net.minecraft.world.level.GameType;

/**
 * Setting npc-tab-list: every Solsmod NPC also shows in the Tab player list, like a real player (its name, its
 * skin's face, a believable ping). Entries come and go with the NPCs and are sent to players who join later too.
 */
public final class NpcTabList {
    /** The Tab list only has room for 80 names, and thousands more freeze players' games. */
    private static final int MOST = 500;
    /** NPC entity id -> its tab entry (with its own id, so it never clashes with the entity). */
    private static final Map<UUID, Entry> SHOWN = new HashMap<>();

    public static void register() {
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (server.getTickCount() % 20 == 0) {
                sync(server);
            }
        });
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            if (!SHOWN.isEmpty()) {
                handler.player.connection.send(add(new ArrayList<>(SHOWN.values())));
            }
        });
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents.SERVER_STOPPED.register(server -> SHOWN.clear());
    }

    private static void sync(MinecraftServer server) {
        boolean on = OrbitalStrikeWemmbuMod.getConfig().isNpcTabList();
        Map<UUID, Mannequin> now = new HashMap<>();
        if (on) {
            for (ServerLevel level : server.getAllLevels()) {
                for (Mannequin m : level.getEntities(EntityTypes.MANNEQUIN, n -> n.isAlive() && n.entityTags().contains("solsmod_npc"))) {
                    now.put(m.getUUID(), m);
                }
            }
        }
        List<UUID> gone = new ArrayList<>();
        SHOWN.entrySet().removeIf(e -> {
            Mannequin m = now.get(e.getKey());
            if (m == null || !nameOf(m).equals(e.getValue().profile().name())) { // died/left, or renamed: re-add below
                gone.add(e.getValue().profileId());
                return true;
            }
            return false;
        });
        List<Entry> added = new ArrayList<>();
        for (Mannequin m : now.values()) {
            if (SHOWN.size() < MOST && !SHOWN.containsKey(m.getUUID())) {
                Entry e = entryFor(m);
                SHOWN.put(m.getUUID(), e);
                added.add(e);
            }
        }
        if (!gone.isEmpty()) {
            server.getPlayerList().broadcastAll(new ClientboundPlayerInfoRemovePacket(gone));
        }
        if (!added.isEmpty()) {
            server.getPlayerList().broadcastAll(add(added));
        }
    }

    private static String nameOf(Mannequin m) {
        String n = m.getCustomName() == null ? "NPC" : m.getCustomName().getString();
        return n.length() > 16 ? n.substring(0, 16) : n;
    }

    private static Entry entryFor(Mannequin m) {
        String name = nameOf(m);
        PropertyMap skin = m.getProfile().partialProfile().properties(); // the skin it wears (copy-skin / named NPCs)
        UUID id = UUID.nameUUIDFromBytes(("solsmod-npc-tab:" + m.getUUID()).getBytes());
        GameProfile profile = new GameProfile(id, name, skin == null ? PropertyMap.EMPTY : skin);
        int ping = 15 + Math.floorMod(m.getUUID().hashCode(), 70);
        return new Entry(id, profile, true, ping, GameType.SURVIVAL, Component.literal(name), true, 0, null);
    }

    private static ClientboundPlayerInfoUpdatePacket add(List<Entry> entries) {
        ClientboundPlayerInfoUpdatePacket p = new ClientboundPlayerInfoUpdatePacket(
            EnumSet.of(Action.ADD_PLAYER, Action.UPDATE_LISTED, Action.UPDATE_LATENCY, Action.UPDATE_GAME_MODE, Action.UPDATE_DISPLAY_NAME, Action.UPDATE_HAT),
            List.<ServerPlayer>of()
        );
        ((PlayerInfoPacketAccessor) p).solsmod$setEntries(entries);
        return p;
    }

    private NpcTabList() {
    }
}
