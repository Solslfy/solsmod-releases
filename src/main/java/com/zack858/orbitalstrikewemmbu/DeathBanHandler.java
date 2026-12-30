package com.zack858.orbitalstrikewemmbu;

import dev.stone.solsmod.PlayerLeaves;
import com.mojang.authlib.GameProfile;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TimerTask;
import java.util.UUID;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.NameAndId;
import net.minecraft.server.players.UserBanListEntry;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

public class DeathBanHandler {
    private static final Map<UUID, Integer> deathCounts = new HashMap<>();
    private static final Map<UUID, DeathBanHandler.DeathSpot> lastSafeGround = new HashMap<>();
    private static final List<UUID> pendingRevives = new ArrayList<>();

    public static void registerEventHandlers() {
        ServerTickEvents.END_SERVER_TICK
            .register(
                server -> {
                    if (server.getTickCount() % 10 == 0) {
                        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                            if (player.onGround()
                                && !player.isSpectator()
                                && !player.isDeadOrDying()
                                && !player.isInLava()
                                && isSafeStandingSpot(player.level(), player.position())) {
                                lastSafeGround.put(
                                    player.getUUID(),
                                    new DeathBanHandler.DeathSpot(player.level().dimension(), player.position(), player.getYRot(), player.getXRot())
                                );
                            }
                        }
                    }
                }
            );
        PlayerLeaves.EVENT.register((handler, server) -> lastSafeGround.remove(handler.getPlayer().getUUID()));
        ServerLivingEntityEvents.AFTER_DEATH.register((entity, damageSource) -> {
            if (entity instanceof ServerPlayer player) {
                // the settings of the world they died in, also when something outside it killed them (/kill from the console)
                String before = dev.stone.solsmod.sub.SubSettings.enter(player.level());
                try {
                    handlePlayerDeath(player, damageSource);
                } finally {
                    dev.stone.solsmod.sub.SubSettings.restore(before);
                }
            }
        });
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            ServerPlayer player = handler.getPlayer();
            if (shouldRevive(player) && !player.isDeadOrDying()) {
                pendingRevives.add(player.getUUID());
            }
        });
        ServerPlayerEvents.AFTER_RESPAWN.register((oldPlayer, newPlayer, alive) -> {
            if (shouldRevive(newPlayer)) {
                pendingRevives.add(newPlayer.getUUID());
            }
        });
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (!pendingRevives.isEmpty()) {
                List<UUID> todo = new ArrayList<>(pendingRevives);
                pendingRevives.clear();

                for (UUID id : todo) {
                    ServerPlayer player = server.getPlayerList().getPlayer(id);
                    if (player != null) {
                        revive(player);
                    }
                }
            }
        });
    }

    public static Holder<SoundEvent> findSound(String name) {
        Identifier id = Identifier.tryParse(name.trim().toLowerCase());
        return id == null ? null : BuiltInRegistries.SOUND_EVENT.get(id).map(h -> (Holder<SoundEvent>)h).orElse(null);
    }

    public static void playDeathSound(Entity player) {
        OrbitalStrikeConfig config = OrbitalStrikeWemmbuMod.getConfig();
        if (config.isDeathSoundEnabled() && !dev.stone.solsmod.sub.Vanish.is(player)) {
            Holder<SoundEvent> sound = findSound(config.getDeathSound());
            if (sound == null) {
                OrbitalStrikeWemmbuMod.LOGGER.warn("Unknown death sound '" + config.getDeathSound() + "', using minecraft:entity.wither.spawn");
                sound = BuiltInRegistries.SOUND_EVENT.wrapAsHolder(SoundEvents.WITHER_SPAWN);
            }

            ServerLevel world = (ServerLevel)player.level();
            Vec3 deathPos = player.position();

            for (ServerPlayer nearbyPlayer : world.players()) {
                if (nearbyPlayer.position().distanceTo(deathPos) <= config.getProximityRange()) {
                    nearbyPlayer.connection
                        .send(
                            new ClientboundSoundPacket(
                                sound,
                                SoundSource.MASTER,
                                nearbyPlayer.getX(),
                                nearbyPlayer.getY(),
                                nearbyPlayer.getZ(),
                                1.0F,
                                1.0F,
                                world.getRandom().nextLong()
                            )
                        );
                }
            }
        }
    }

    public static boolean isSafeStandingSpot(ServerLevel level, Vec3 pos) {
        if (pos.y <= level.getMinY()) {
            return false;
        } else {
            AABB body = bodyAt(pos);
            if (level.noCollision(body) && !touchesLava(level, body)) {
                AABB floor = new AABB(pos.x - 0.3, pos.y - 0.1, pos.z - 0.3, pos.x + 0.3, pos.y, pos.z + 0.3);
                if (level.noCollision(floor)) {
                    return false;
                } else {
                    BlockState under = level.getBlockState(BlockPos.containing(pos.x, pos.y - 0.05, pos.z));
                    return !under.is(Blocks.MAGMA_BLOCK)
                        && !under.is(BlockTags.FIRE)
                        && !under.is(BlockTags.CAMPFIRES)
                        && !under.getFluidState().is(FluidTags.LAVA);
                }
            } else {
                return false;
            }
        }
    }

    private static AABB bodyAt(Vec3 pos) {
        return new AABB(pos.x - 0.3, pos.y + 0.01, pos.z - 0.3, pos.x + 0.3, pos.y + 1.8, pos.z + 0.3);
    }

    private static boolean touchesLava(ServerLevel level, AABB box) {
        for (BlockPos p : BlockPos.betweenClosed(BlockPos.containing(box.minX, box.minY - 0.5, box.minZ), BlockPos.containing(box.maxX, box.maxY, box.maxZ))) {
            if (level.getBlockState(p).getFluidState().is(FluidTags.LAVA)) {
                return true;
            }
        }

        return false;
    }

    public static boolean isUnsafeDeath(ServerPlayer player, DamageSource source) {
        ServerLevel level = player.level();
        if (!source.is(DamageTypes.FELL_OUT_OF_WORLD) && !(player.getY() < level.getMinY())) {
            AABB body = bodyAt(player.position()).deflate(0.05);
            return !source.is(DamageTypes.LAVA) && !player.isInLava() && !touchesLava(level, body)
                ? source.is(DamageTypes.IN_WALL) || !level.noCollision(body)
                : true;
        } else {
            return true;
        }
    }

    private static boolean shouldRevive(ServerPlayer player) {
        return OrbitalStrikeWemmbuMod.getConfig().isReviveBan() && DeathSpotData.get(player.level().getServer()).has(player.getUUID());
    }

    private static void revive(ServerPlayer player) {
        if (!player.isDeadOrDying()) {
            DeathBanHandler.DeathSpot spot = DeathSpotData.get(player.level().getServer()).remove(player.getUUID());
            if (spot != null) {
                ServerLevel level = player.level().getServer().getLevel(spot.dimension());
                if (level == null) {
                    level = player.level().getServer().overworld();
                }

                if (player.gameMode.getGameModeForPlayer() == GameType.SPECTATOR) {
                    player.setGameMode(GameType.SURVIVAL);
                }

                if (!isSafeStandingSpot(level, spot.pos())) {
                    player.sendSystemMessage(
                        Component.literal("Your revive spot isn't safe anymore, so you respawned normally.").withStyle(ChatFormatting.YELLOW)
                    );
                } else {
                    player.teleportTo(level, spot.pos().x, spot.pos().y, spot.pos().z, Set.of(), spot.yRot(), spot.xRot(), true);
                    player.sendSystemMessage(Component.literal("You have been revived!").withStyle(ChatFormatting.GREEN));
                }
            }
        }
    }

    private static void handlePlayerDeath(final ServerPlayer player, DamageSource damageSource) {
        final OrbitalStrikeConfig config = OrbitalStrikeWemmbuMod.getConfig();
        playDeathSound(player);
        if (config.isDeathBanEnabled()) {
            final UUID playerUUID = player.getUUID();
            final String playerName = player.getName().getString();
            Vec3 deathPos = new Vec3(player.getX(), player.getY(), player.getZ());
            final ServerLevel world = player.level();
            int deaths = deathCounts.getOrDefault(playerUUID, 0) + 1;
            deathCounts.put(playerUUID, deaths);
            OrbitalStrikeWemmbuMod.LOGGER.info("Player " + playerName + " has died " + deaths + " time(s). Deaths until ban: " + config.getDeathsUntilBan());
            if (deaths < config.getDeathsUntilBan()) {
                player.sendSystemMessage(
                    Component.literal("You have died " + deaths + " time(s). " + (config.getDeathsUntilBan() - deaths) + " more death(s) until ban!")
                        .withStyle(ChatFormatting.RED)
                );
            } else if (dev.stone.solsmod.sub.SubServers.deathBanToLobby(player)) {
                // in a sub server: locked out of it and back to the lobby instead of a server ban
                deathCounts.remove(playerUUID);
            } else {
                DeathBanHandler.DeathSpot spot = new DeathBanHandler.DeathSpot(world.dimension(), deathPos, player.getYRot(), player.getXRot());
                if (isUnsafeDeath(player, damageSource)) {
                    spot = lastSafeGround.get(playerUUID);
                    OrbitalStrikeWemmbuMod.LOGGER
                        .info("Player " + playerName + " died somewhere unsafe; revive point: " + (spot == null ? "normal respawn" : spot.pos()));
                }

                if (spot != null) {
                    DeathSpotData.get(world.getServer()).put(playerUUID, spot);
                } else {
                    DeathSpotData.get(world.getServer()).remove(playerUUID);
                }

                String banDurationStr = config.getBanDuration();
                final long durationMs = config.parseBanDurationToMillis(banDurationStr);
                final String formattedDuration = config.formatBanDuration(banDurationStr);
                if (banDurationStr.equals("-2")) {
                    OrbitalStrikeWemmbuMod.LOGGER.info("Player " + playerName + " will be kicked (no ban)");
                    OrbitalStrikeWemmbuMod.DELAYS.schedule(new TimerTask() {
                        @Override
                        public void run() {
                            world.getServer().execute(() -> {
                                String kickMessage = "You Died! You have been kicked.";
                                player.connection.disconnect(Component.literal(kickMessage));
                                DeathBanHandler.deathCounts.remove(playerUUID);
                                OrbitalStrikeWemmbuMod.LOGGER.info("Player " + playerName + " has been kicked");
                            });
                        }
                    }, config.getBanDelay() * 1000L);
                } else {
                    OrbitalStrikeWemmbuMod.LOGGER.info("Player " + playerName + " will be banned");
                    OrbitalStrikeWemmbuMod.DELAYS
                        .schedule(
                            new TimerTask() {
                                @Override
                                public void run() {
                                    world.getServer()
                                        .execute(
                                            () -> {
                                                String kickMessage = config.getBanMessage().replace("%death.ban.duration%", formattedDuration);
                                                player.connection.disconnect(Component.literal(kickMessage));
                                                Date expiryDate = null;
                                                if (durationMs > 0L) {
                                                    expiryDate = Date.from(Instant.now().plusMillis(durationMs));
                                                }

                                                GameProfile profile = player.getGameProfile();
                                                NameAndId configEntry = new NameAndId(profile);
                                                world.getServer()
                                                    .getPlayerList()
                                                    .getBans()
                                                    .add(new UserBanListEntry(configEntry, new Date(), "Server", expiryDate, kickMessage));
                                                DeathBanHandler.deathCounts.remove(playerUUID);
                                                if (durationMs > 0L) {
                                                    OrbitalStrikeWemmbuMod.LOGGER.info("Player " + playerName + " has been banned for " + formattedDuration);
                                                } else {
                                                    OrbitalStrikeWemmbuMod.LOGGER.info("Player " + playerName + " has been permanently banned");
                                                }
                                            }
                                        );
                                }
                            },
                            config.getBanDelay() * 1000L
                        );
                }
            }
        }
    }

    public static Map<UUID, Integer> getDeathCounts() {
        return deathCounts;
    }

    public record DeathSpot(ResourceKey<Level> dimension, Vec3 pos, float yRot, float xRot) {
    }
}
