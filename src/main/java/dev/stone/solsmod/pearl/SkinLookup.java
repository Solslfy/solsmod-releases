package dev.stone.solsmod.pearl;

import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.Property;
import java.util.concurrent.CompletableFuture;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Util;

/** Looks up any Minecraft player's skin by name for a Pearl Drop's "Copy skin" setting. */
public final class SkinLookup {
    public static void pick(ServerPlayer who, PearlDropBlockEntity block, String name, Runnable then) {
        MinecraftServer server = who.level().getServer();
        if (name.isBlank()) {
            block.setSkin(null, null);
            block.setSkinSnapshot(null, null);
            who.sendSystemMessage(Component.literal("Copy skin turned off").withStyle(ChatFormatting.GRAY));
            then.run();
            return;
        }
        ServerPlayer online = server.getPlayerList().getPlayerByName(name);
        if (online != null) {
            save(who, block, online.getGameProfile());
            then.run();
            return;
        }
        who.sendSystemMessage(Component.literal("Looking up " + name + "'s skin...").withStyle(ChatFormatting.GRAY));
        CompletableFuture.supplyAsync(() -> {
            try {
                var found = server.services().profileResolver().fetchByName(name);
                if (found.isEmpty()) {
                    return null;
                }
                var full = server.services().sessionService().fetchProfile(found.get().id(), true);
                return full != null && full.profile() != null ? full.profile() : found.get();
            } catch (Exception e) {
                return null;
            }
        }, Util.backgroundExecutor()).thenAccept(profile -> server.execute(() -> {
            if (profile == null) {
                who.sendSystemMessage(Component.literal("Couldn't find a Minecraft player named " + name).withStyle(ChatFormatting.RED));
            } else {
                save(who, block, profile);
            }
            then.run();
        }));
    }

    /** Looks up a Minecraft account by name (with its skin), off the server thread; `done` runs on the server thread (null = not found). */
    public static void fetch(MinecraftServer server, String name, java.util.function.Consumer<GameProfile> done) {
        ServerPlayer online = server.getPlayerList().getPlayerByName(name);
        if (online != null) {
            done.accept(online.getGameProfile());
            return;
        }
        CompletableFuture.supplyAsync(() -> {
            try {
                var found = server.services().profileResolver().fetchByName(name);
                if (found.isEmpty()) {
                    return null;
                }
                var full = server.services().sessionService().fetchProfile(found.get().id(), true);
                return full != null && full.profile() != null ? full.profile() : found.get();
            } catch (Exception e) {
                return null;
            }
        }, Util.backgroundExecutor()).thenAccept(p -> server.execute(() -> done.accept(p)));
    }

    private static void save(ServerPlayer who, PearlDropBlockEntity block, GameProfile profile) {
        block.setSkin(profile.id(), profile.name());
        Property tex = profile.properties().get("textures").stream().findFirst().orElse(null);
        block.setSkinSnapshot(tex == null ? null : tex.value(), tex == null ? null : tex.signature());
        who.sendSystemMessage(Component.literal("NPCs will wear " + profile.name() + "'s skin").withStyle(ChatFormatting.LIGHT_PURPLE));
    }

    private SkinLookup() {
    }
}
