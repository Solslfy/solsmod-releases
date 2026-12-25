package dev.stone.solsmod;

import eu.pb4.polymer.autohost.api.ResourcePackDataProvider;
import eu.pb4.polymer.autohost.impl.AutoHost;
import eu.pb4.polymer.resourcepack.api.PolymerResourcePackUtils;
import java.util.Optional;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.context.PacketContext;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.protocol.common.ClientboundResourcePackPushPacket;
import net.minecraft.server.MinecraftServer.ServerResourcePackInfo;
import net.minecraft.server.level.ServerPlayer;

/**
 * The server's resource pack has Solsmod's textures for players without the mod. Whoever says No to it once is never
 * asked again: their game remembers it and says no by itself, so Solsmod's blocks look different to them for good and
 * nothing says why. They're told in chat when they join, and /solsmod-textures (the button there) asks them again.
 */
final class TexturesHint {
    private static final String COMMAND = "solsmod-textures";
    private static final Component QUESTION = Component.literal("This shows Solsmod's blocks and items the way they really look. Without it, some look like other blocks.");

    static void register() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            // Polymer's own question says the server "might be unplayable" without it; one the owner wrote stays
            if (AutoHost.message != null && AutoHost.message.getString().startsWith("This server uses resource pack to enhance gameplay")) {
                AutoHost.message = QUESTION;
            }
        });
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            // the game asks before anyone is let in, so whoever doesn't have it by now said no (or it failed)
            if (needs(handler.getPlayer()) && pack(handler.getPlayer()) != null) {
                server.execute(() -> handler.getPlayer().sendSystemMessage(hint()));
            }
        });
        CommandRegistrationCallback.EVENT.register((d, ctx, env) -> {
            if (env.includeDedicated) {
                d.register(Commands.literal(COMMAND).requires(s -> s.getPlayer() != null).executes(c -> ask(c.getSource())));
            }
        });
    }

    private static Component hint() {
        return Component.literal("Some blocks look different to you because this server's textures are off. ").withStyle(ChatFormatting.GOLD)
            .append(Component.literal("[Turn them on]").withStyle(s -> s.withColor(ChatFormatting.GREEN).withBold(true)
                .withClickEvent(new ClickEvent.RunCommand("/" + COMMAND))
                .withHoverEvent(new HoverEvent.ShowText(Component.literal("Your game asks once more: press Proceed")))));
    }

    private static boolean needs(ServerPlayer p) {
        return SolsPolymer.active() && !SolsPolymer.hasSolsmodClient(p.connection) && !PolymerResourcePackUtils.hasMainPack(p.connection);
    }

    /** What this player's game needs to download the pack, or null when the server doesn't have it (yet). */
    private static ServerResourcePackInfo pack(ServerPlayer p) {
        ResourcePackDataProvider host = ResourcePackDataProvider.getActive();
        PacketContext context = p.connection.getPacketContext();
        if (host == null || !AutoHost.config.enabled || !host.isReady(context)) {
            return null;
        }
        return host.getProperties(context).stream().filter(i -> i.id().equals(PolymerResourcePackUtils.getMainUuid())).findFirst().orElse(null);
    }

    private static int ask(CommandSourceStack source) {
        ServerPlayer p = source.getPlayer();
        if (!needs(p)) {
            source.sendSuccess(() -> Component.literal("Your game has Solsmod's real textures, or is loading them right now").withStyle(ChatFormatting.GREEN), false);
            return 1;
        }
        ServerResourcePackInfo pack = pack(p);
        if (pack == null) {
            source.sendFailure(Component.literal("The textures aren't ready yet, try again in a minute"));
            return 0;
        }
        // "required" is the only way a game that remembers a No asks again. Its other button then leaves the server
        p.connection.send(new ClientboundResourcePackPushPacket(pack.id(), pack.url(), pack.hash(), true, Optional.of(QUESTION)));
        return 1;
    }

    private TexturesHint() {
    }
}
