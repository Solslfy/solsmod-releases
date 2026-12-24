package dev.stone.solsmod.pearl;

import dev.stone.solsmod.assistant.AssistantPlayer;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SyncedDataHolder;
import net.minecraft.network.syncher.SynchedEntityData.DataValue;
import net.minecraft.world.entity.decoration.Mannequin;

/**
 * NPC name tags are hidden behind floors and walls. The game only does that for a sneaking entity, so players are told
 * NPCs sneak. Only what's sent changes: on the server they don't, and they're drawn standing (that comes from the pose).
 * Vanilla also shows a sneaking one's name from half as far (32 blocks).
 */
public final class NpcNameTags {
    /** The number every entity's flags are sent under, and the sneaking one among them. */
    private static final int FLAGS = 0;
    private static final int SNEAKING = 2;

    public static boolean isNpc(SyncedDataHolder e) {
        return e instanceof AssistantPlayer
            || e instanceof Mannequin m && (m.entityTags().contains(PearlDrop.NPC_TAG) || m.entityTags().contains("solsmod_sub_npc"));
    }

    /**
     * These values with the sneaking flag on. With everything, a missing value means no flags are set, so it's added;
     * in a list of changes it means they didn't change.
     */
    public static List<DataValue<?>> sneaking(List<DataValue<?>> values, boolean everything) {
        if (values == null && !everything) {
            return null;
        }

        List<DataValue<?>> out = values == null ? new ArrayList<>() : new ArrayList<>(values);
        for (int i = 0; i < out.size(); i++) {
            if (out.get(i).id() == FLAGS) {
                out.set(i, flags((Byte)out.get(i).value()));
                return out;
            }
        }

        if (everything) {
            out.add(flags((byte)0));
        }

        return out;
    }

    private static DataValue<Byte> flags(byte flags) {
        return new DataValue<>(FLAGS, EntityDataSerializers.BYTE, (byte)(flags | SNEAKING));
    }

    private NpcNameTags() {
    }
}
