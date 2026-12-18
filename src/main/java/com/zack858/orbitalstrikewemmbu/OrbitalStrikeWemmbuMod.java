package com.zack858.orbitalstrikewemmbu;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Timer;
import java.util.UUID;
import java.util.Map.Entry;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class OrbitalStrikeWemmbuMod implements ModInitializer {
    public static final Logger LOGGER = LoggerFactory.getLogger("Orbital Strike");
    private static final Map<UUID, Long> authorizations = new HashMap<>();
    private static final Map<UUID, Boolean> fishingRodCastState = new HashMap<>();
    private static final Map<UUID, Long> creativeModeTimestamps = new HashMap<>();
    private static OrbitalStrikeConfig config;
    /** Delayed actions. Each remembers the sub server it was started in, so its settings still apply when it fires. */
    public static final Timer DELAYS = new Timer("Solsmod-delays", true) {
        @Override
        public void schedule(java.util.TimerTask task, long delay) {
            String group = dev.stone.solsmod.sub.SubSettings.currentGroup();
            super.schedule(new java.util.TimerTask() {
                @Override
                public void run() {
                    dev.stone.solsmod.sub.SubSettings.CARRY.set(group);
                    try {
                        task.run();
                    } finally {
                        dev.stone.solsmod.sub.SubSettings.CARRY.remove();
                    }
                }

                @Override
                public boolean cancel() {
                    task.cancel();
                    return super.cancel();
                }
            }, delay);
        }
    };

    @Override
    public void onInitialize() {
        LOGGER.info("Orbital Strike enabled!");
        config = new OrbitalStrikeConfig();
        config.load();
        OrbitalStrikeRecipes.register();
        OrbitalStrikeCommands.register();
        WitherCannon.register();
        OrbitalItems.registerItemUsageHandler();
        PortalCannon.register();
        DeathBanHandler.registerEventHandlers();
        ProximityMessages.registerEventHandlers();
        ServerTickEvents.END_SERVER_TICK.register(server -> this.cleanupExpiredAuthorizations(server));
    }

    private void cleanupExpiredAuthorizations(MinecraftServer server) {
        long currentTime = System.currentTimeMillis();
        List<UUID> expired = new ArrayList<>();

        for (Entry<UUID, Long> entry : authorizations.entrySet()) {
            if (currentTime >= entry.getValue()) {
                expired.add(entry.getKey());
            }
        }

        if (!expired.isEmpty()) {
            expired.forEach(authorizations::remove);

            for (UUID id : expired) {
                ServerPlayer player = server.getPlayerList().getPlayer(id);
                if (player != null) {
                    server.getCommands().sendCommands(player);
                }
            }
        }
    }

    /**
     * The settings that apply right now: a sub server's own settings while the game is working on something in that
     * sub server (its worlds ticking, or a packet from a player in it), else the server's.
     */
    public static OrbitalStrikeConfig getConfig() {
        OrbitalStrikeConfig sub = dev.stone.solsmod.sub.SubSettings.current();
        return sub != null ? sub : config;
    }

    /** The server's own settings, whatever sub server is being worked on. */
    public static OrbitalStrikeConfig mainConfig() {
        return config;
    }

    public static Map<UUID, Long> getCreativeModeTimestamps() {
        return creativeModeTimestamps;
    }

    public static Map<UUID, Long> getAuthorizations() {
        return authorizations;
    }

    public static Map<UUID, Boolean> getFishingRodCastState() {
        return fishingRodCastState;
    }
}
