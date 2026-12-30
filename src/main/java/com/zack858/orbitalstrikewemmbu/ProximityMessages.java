package com.zack858.orbitalstrikewemmbu;

import dev.stone.solsmod.PlayerLeaves;
import dev.stone.solsmod.sub.Vanish;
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

    /** With proximity messages on, tells the players near this one that they joined or left. */
    public static void tellNearby(ServerPlayer player, String message) {
        OrbitalStrikeConfig config = OrbitalStrikeWemmbuMod.getConfig();
        if (config.isProximityMessagesEnabled()) {
            for (ServerPlayer other : player.level().getServer().getPlayerList().getPlayers()) {
                if (other != player && other.level() == player.level() && other.position().distanceTo(player.position()) <= config.getProximityRange()) {
                    other.sendSystemMessage(Component.translatable(message, player.getDisplayName()).withStyle(ChatFormatting.YELLOW));
                }
            }
        }
    }

    public static void registerEventHandlers() {
        ServerMessageEvents.ALLOW_GAME_MESSAGE
            .register((server, message, overlay) -> !OrbitalStrikeWemmbuMod.getConfig().isProximityMessagesEnabled() || !isProximityMessage(message));
        // a vanished player already "left" when they vanished
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            if (!Vanish.is(handler.getPlayer())) {
                tellNearby(handler.getPlayer(), "multiplayer.player.joined");
            }
        });
        PlayerLeaves.EVENT.register((handler, server) -> {
            if (!Vanish.is(handler.getPlayer())) {
                tellNearby(handler.getPlayer(), "multiplayer.player.left");
            }
        });
        ServerLivingEntityEvents.AFTER_DEATH.register((entity, damageSource) -> {
            if (entity instanceof ServerPlayer deadPlayer && !Vanish.is(deadPlayer)) {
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
