package dev.stone.solsmod.guardian;

import com.zack858.orbitalstrikewemmbu.OrbitalStrikeWemmbuMod;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;
import java.util.Map.Entry;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffects;

public final class GuardianFatigue {
    private static final Map<UUID, Long> AFFECTED = new HashMap<>();

    static void gave(ServerPlayer p) {
        AFFECTED.put(p.getUUID(), p.level().getGameTime());
    }

    static void covered(ServerPlayer p, long time) {
        if (AFFECTED.containsKey(p.getUUID()) || p.hasEffect(MobEffects.MINING_FATIGUE)) {
            AFFECTED.put(p.getUUID(), time);
        }
    }

    public static void register() {
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (!AFFECTED.isEmpty()) {
                boolean on = OrbitalStrikeWemmbuMod.getConfig().isGuardianClearOnLeave();
                Iterator<Entry<UUID, Long>> it = AFFECTED.entrySet().iterator();

                while (it.hasNext()) {
                    Entry<UUID, Long> e = it.next();
                    ServerPlayer p = server.getPlayerList().getPlayer(e.getKey());
                    if (p != null && on) {
                        if (p.level().getGameTime() - e.getValue() > 1L) {
                            p.removeEffect(MobEffects.MINING_FATIGUE);
                            it.remove();
                        }
                    } else {
                        it.remove();
                    }
                }
            }
        });
    }

    private GuardianFatigue() {
    }
}
