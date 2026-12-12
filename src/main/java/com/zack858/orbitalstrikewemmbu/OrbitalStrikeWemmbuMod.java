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
    public static final Timer DELAYS = new Timer("Solsmod-delays", true);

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

    public static OrbitalStrikeConfig getConfig() {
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
