package com.zack858.orbitalstrikewemmbu;

import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.message.v1.ServerMessageEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

public class ProximityMessages {
    private static boolean isProximityMessage(Component message) {
        if (!(message.getContents() instanceof TranslatableContents tc)) {
            return false;
        } else {
            String key = tc.getKey();
            return key.startsWith("multiplayer.player.joined") || key.equals("multiplayer.player.left") || key.startsWith("death.");
        }
    }

    public static void registerEventHandlers() {
        ServerMessageEvents.ALLOW_GAME_MESSAGE
            .register((server, message, overlay) -> !OrbitalStrikeWemmbuMod.getConfig().isProximityMessagesEnabled() || !isProximityMessage(message));
        ServerPlayConnectionEvents.JOIN
            .register(
                (handler, sender, server) -> {
                    OrbitalStrikeConfig config = OrbitalStrikeWemmbuMod.getConfig();
                    if (config.isProximityMessagesEnabled()) {
                        ServerPlayer player = handler.getPlayer();
                        Vec3 joinPos = new Vec3(player.getX(), player.getY(), player.getZ());
                        ServerLevel playerWorld = player.level();

                        for (ServerPlayer other : server.getPlayerList().getPlayers()) {
                            if (!other.equals(player) && other.level().equals(playerWorld)) {
                                Vec3 otherPos = new Vec3(other.getX(), other.getY(), other.getZ());
                                if (otherPos.distanceTo(joinPos) <= config.getProximityRange()) {
                                    other.sendSystemMessage(
                                        Component.translatable("multiplayer.player.joined", player.getDisplayName()).withStyle(ChatFormatting.YELLOW)
                                    );
                                }
                            }
                        }
                    }
                }
            );
        ServerPlayConnectionEvents.DISCONNECT
            .register(
                (handler, server) -> {
                    OrbitalStrikeConfig config = OrbitalStrikeWemmbuMod.getConfig();
                    if (config.isProximityMessagesEnabled()) {
                        ServerPlayer player = handler.getPlayer();
                        Vec3 quitPos = new Vec3(player.getX(), player.getY(), player.getZ());
                        ServerLevel playerWorld = player.level();

                        for (ServerPlayer other : server.getPlayerList().getPlayers()) {
                            if (!other.equals(player) && other.level().equals(playerWorld)) {
                                Vec3 otherPos = new Vec3(other.getX(), other.getY(), other.getZ());
                                if (otherPos.distanceTo(quitPos) <= config.getProximityRange()) {
                                    other.sendSystemMessage(
                                        Component.translatable("multiplayer.player.left", player.getDisplayName()).withStyle(ChatFormatting.YELLOW)
                                    );
                                }
                            }
                        }
                    }
                }
            );
        ServerLivingEntityEvents.AFTER_DEATH.register((entity, damageSource) -> {
            if (entity instanceof ServerPlayer deadPlayer) {
                OrbitalStrikeConfig config = OrbitalStrikeWemmbuMod.getConfig();
                if (config.isProximityMessagesEnabled()) {
                    Vec3 deathPos = new Vec3(deadPlayer.getX(), deadPlayer.getY(), deadPlayer.getZ());
                    ServerLevel playerWorld = deadPlayer.level();
                    Component deathMessage = deadPlayer.getCombatTracker().getDeathMessage();

                    for (ServerPlayer other : playerWorld.getServer().getPlayerList().getPlayers()) {
                        if (other.level().equals(playerWorld)) {
                            Vec3 otherPos = new Vec3(other.getX(), other.getY(), other.getZ());
                            if (otherPos.distanceTo(deathPos) <= config.getProximityRange()) {
                                other.sendSystemMessage(deathMessage);
                            }
                        }
                    }
                }
            }
        });
    }
}
