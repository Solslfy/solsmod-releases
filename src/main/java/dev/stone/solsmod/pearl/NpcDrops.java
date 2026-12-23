package dev.stone.solsmod.pearl;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.datafix.DataFixTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownEnderpearl;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;

/**
 * Which throws' NPCs are gone. A big drop's NPCs can be in chunks that aren't loaded when they're replaced
 * (pearl-drop-replace-npcs) or removed (/npc-kill): those are removed when their chunk loads. Every world keeps this
 * with its own files, so a world restored from a backup (or imported) has the NPCs it had then.
 */
public class NpcDrops extends SavedData {
    /** On a drop's pearls and NPCs: when it was thrown (milliseconds), which is also its name. */
    public static final String DROP_PREFIX = "solsmod_pd_drop:";
    private static final String ALL = "*";
    private static final Codec<NpcDrops> CODEC = RecordCodecBuilder.create(i -> i.group(
        Codec.unboundedMap(Codec.STRING, Codec.LONG).fieldOf("gone").forGetter(d -> d.gone),
        Codec.LONG.listOf().optionalFieldOf("void_pearls", List.of()).forGetter(d -> List.copyOf(d.voidPearls))
    ).apply(i, NpcDrops::new));
    private static final SavedDataType<NpcDrops> TYPE = new SavedDataType<>(
        Identifier.fromNamespaceAndPath("solsmod", "npc_drops"), NpcDrops::new, CODEC, DataFixTypes.SAVED_DATA_COMMAND_STORAGE
    );
    /** Pearl Drop block tag (or ALL) -> NPCs of throws before this are gone. */
    private final Map<String, Long> gone = new HashMap<>();
    /** Throws that landed everyone after a crash: a pearl of theirs that was saved before it doesn't count any more. */
    private final Set<Long> voidPearls = new HashSet<>();
    private static long last;

    public NpcDrops() {
    }

    private NpcDrops(Map<String, Long> gone, List<Long> voidPearls) {
        this.gone.putAll(gone);
        this.voidPearls.addAll(voidPearls);
    }

    /** A new throw's id: later throws always have a higher one, even if the server's clock went back. */
    static long next(MinecraftServer server) {
        last = Math.max(last + 1L, System.currentTimeMillis());
        for (ServerLevel level : server.getAllLevels()) {
            NpcDrops d = level.getDataStorage().get(TYPE);
            if (d != null) {
                for (long id : d.gone.values()) {
                    last = Math.max(last, id + 1L);
                }
            }
        }
        return last;
    }

    /** The NPCs of every throw so far of this block (null: of every block) are gone. */
    static void allGone(MinecraftServer server, String blockTag) {
        long id = next(server);
        for (ServerLevel level : server.getAllLevels()) {
            NpcDrops d = level.getDataStorage().computeIfAbsent(TYPE);
            d.gone.put(blockTag == null ? ALL : blockTag, id);
            d.setDirty();
            d.saveNow(level);
        }
    }

    /** Right away, not with the next autosave: after a crash before that, the old NPCs would be back. */
    private void saveNow(ServerLevel level) {
        if (!level.noSave) {
            level.getDataStorage().scheduleSave();
        }
    }

    /** Every NPC of this throw lands without a pearl after all: the pearls it still has here are removed, also when they load later. */
    static void voidPearls(ServerLevel level, long drop) {
        NpcDrops d = level.getDataStorage().computeIfAbsent(TYPE);
        d.voidPearls.add(drop);
        d.setDirty();
        for (Entity e : level.getAllEntities()) {
            if (e instanceof ThrownEnderpearl pearl) {
                pearlLoaded(level, pearl);
            }
        }
    }

    static void pearlLoaded(ServerLevel level, ThrownEnderpearl pearl) {
        NpcDrops d = level.getDataStorage().get(TYPE);
        if (d != null && !d.voidPearls.isEmpty() && d.voidPearls.stream().anyMatch(drop -> pearl.entityTags().contains(DROP_PREFIX + drop))) {
            NpcCrowd.removeSoon(pearl);
        }
    }

    /** An NPC's chunk loaded: removes it if its throw's NPCs are gone. */
    static void loaded(ServerLevel level, Entity npc) {
        long drop = 0L;
        String block = null;
        for (String t : npc.entityTags()) {
            if (t.startsWith(DROP_PREFIX)) {
                try {
                    drop = Long.parseLong(t.substring(DROP_PREFIX.length()));
                } catch (NumberFormatException e) {
                    return;
                }
            } else if (t.startsWith(PearlDrop.BLOCK_PREFIX)) {
                block = t;
            }
        }
        if (drop == 0L) {
            return;
        }
        NpcDrops d = level.getDataStorage().get(TYPE);
        boolean gone = d != null && drop < Math.max(d.gone.getOrDefault(ALL, 0L), block == null ? 0L : d.gone.getOrDefault(block, 0L));
        if (gone || !BigDrop.loaded(drop, npc)) {
            NpcCrowd.removeSoon(npc);
        }
    }
}
