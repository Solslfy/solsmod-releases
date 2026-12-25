package dev.stone.solsmod.sub;

import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/**
 * /tpa, /tpahere, /tpaccept, /tpdeny, /tpacancel, /tpatoggle, /back and /spawn. Teleports stay inside the world you're
 * in (the lobby, or one sub server with its nether and end), wait 3 seconds (moving cancels), and requests run out after
 * 60 seconds.
 */
public final class Teleports {
    private static final int WARMUP = 60;
    private static final int EXPIRE = 20 * 60;

    /** A request: `from` wants to go to `to` (or, with here, wants `to` to come to them). */
    private record Request(UUID from, String name, UUID to, boolean here, long expires) {
    }

    private record Warmup(Vec3 from, long until, Runnable go, String what) {
    }

    /** Requests waiting for each player, oldest first. */
    private static final Map<UUID, LinkedHashMap<UUID, Request>> WAITING = new HashMap<>();
    private static final Set<UUID> BLOCKED = new HashSet<>();
    private static final Map<UUID, SubServers.Spot> BACK = new HashMap<>();
    private static final Map<UUID, Warmup> WARMING = new HashMap<>();

    /** Remembers where a player is, for /back (call before teleporting them). */
    static void rememberBack(ServerPlayer p) {
        rememberBack(p, SubServers.here(p));
    }

    static void rememberBack(ServerPlayer p, SubServers.Spot was) {
        BACK.put(p.getUUID(), was);
    }

    public static void register() {
        CommandRegistrationCallback.EVENT.register((d, ctx, env) -> {
            var players = (com.mojang.brigadier.suggestion.SuggestionProvider<CommandSourceStack>) (c, b) ->
                SharedSuggestionProvider.suggest(Disguise.shownNames(c.getSource()), b);
            d.register(Commands.literal("tpa").then(Commands.argument("player", StringArgumentType.word()).suggests(players)
                .executes(c -> request(c, false))));
            d.register(Commands.literal("tpahere").then(Commands.argument("player", StringArgumentType.word()).suggests(players)
                .executes(c -> request(c, true))));
            d.register(Commands.literal("tpaccept").executes(c -> answer(c, null, true))
                .then(Commands.argument("player", StringArgumentType.word()).suggests(players)
                    .executes(c -> answer(c, StringArgumentType.getString(c, "player"), true))));
            d.register(Commands.literal("tpdeny").executes(c -> answer(c, null, false))
                .then(Commands.argument("player", StringArgumentType.word()).suggests(players)
                    .executes(c -> answer(c, StringArgumentType.getString(c, "player"), false))));
            d.register(Commands.literal("tpacancel").executes(Teleports::cancel));
            d.register(Commands.literal("tpatoggle").executes(c -> {
                ServerPlayer p = c.getSource().getPlayerOrException();
                boolean blocked = !BLOCKED.remove(p.getUUID());
                if (blocked) {
                    BLOCKED.add(p.getUUID());
                    WAITING.remove(p.getUUID());
                }
                p.sendSystemMessage(Component.literal(blocked ? "You won't get teleport requests now. /tpatoggle to get them again."
                    : "You get teleport requests again").withStyle(ChatFormatting.GREEN));
                return 1;
            }));
            d.register(Commands.literal("back").executes(Teleports::back));
            d.register(Commands.literal("spawn").executes(Teleports::spawn));
        });
        // where you died counts for /back
        ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
            if (entity instanceof ServerPlayer p) {
                rememberBack(p);
            }
        });
        ServerPlayConnectionEvents.DISCONNECT.register((h, s) -> {
            UUID id = h.getPlayer().getUUID();
            WAITING.remove(id);
            WARMING.remove(id);
            WAITING.values().forEach(m -> m.remove(id));
        });
        ServerTickEvents.END_SERVER_TICK.register(Teleports::tick);
    }

    // ------------------------------------------------------------------ requests

    private static ServerPlayer named(CommandContext<CommandSourceStack> c, String name) {
        ServerPlayer p = Disguise.find(c.getSource(), name);
        if (p == null) {
            c.getSource().sendFailure(Component.literal(name + " isn't online"));
        }
        return p;
    }

    private static MutableComponent button(String text, ChatFormatting color, String command, String hover) {
        return Component.literal("[" + text + "]").withStyle(s -> s.withColor(color).withBold(true)
            .withClickEvent(new ClickEvent.RunCommand(command)).withHoverEvent(new HoverEvent.ShowText(Component.literal(hover))));
    }

    private static int request(CommandContext<CommandSourceStack> c, boolean here) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer from = c.getSource().getPlayerOrException();
        String no = dev.stone.solsmod.galaxy.Galaxy.noTeleport(from);
        if (no != null) {
            c.getSource().sendFailure(Component.literal(no));
            return 0;
        }
        ServerPlayer to = named(c, StringArgumentType.getString(c, "player"));
        if (to == null) {
            return 0;
        }
        if (to == from) {
            c.getSource().sendFailure(Component.literal("That's you"));
            return 0;
        }
        String a = SubServers.groupOf(from.level());
        if (!a.equals(SubServers.groupOf(to.level()))) {
            c.getSource().sendFailure(Component.literal(Disguise.shownName(to) + " is in a different world (" + where(to) + "). You can only teleport to people in the same one."));
            return 0;
        }
        if (BLOCKED.contains(to.getUUID())) {
            c.getSource().sendFailure(Component.literal(Disguise.shownName(to) + " isn't taking teleport requests"));
            return 0;
        }
        String name = Disguise.shownName(from);
        // one request from you at a time
        WAITING.values().forEach(m -> m.remove(from.getUUID()));
        WAITING.computeIfAbsent(to.getUUID(), k -> new LinkedHashMap<>())
            .put(from.getUUID(), new Request(from.getUUID(), name, to.getUUID(), here, from.level().getServer().getTickCount() + EXPIRE));
        to.sendSystemMessage(Component.literal(here ? name + " wants you to teleport to them " : name + " wants to teleport to you ")
            .withStyle(ChatFormatting.YELLOW)
            .append(button("Accept", ChatFormatting.GREEN, "/tpaccept " + name, "Click to accept"))
            .append(Component.literal(" "))
            .append(button("Deny", ChatFormatting.RED, "/tpdeny " + name, "Click to deny"))
            .append(Component.literal(" (60s)").withStyle(ChatFormatting.GRAY)));
        from.sendSystemMessage(Component.literal("Asked " + Disguise.shownName(to) + (here ? " to come to you" : " if you can come")
            + ". It runs out in 60s. /tpacancel to take it back.").withStyle(ChatFormatting.GRAY));
        return 1;
    }

    private static String where(ServerPlayer p) {
        String g = SubServers.groupOf(p.level());
        return g.equals(SubServers.LOBBY) ? "the lobby" : g;
    }

    private static int answer(CommandContext<CommandSourceStack> c, String fromName, boolean accept) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer me = c.getSource().getPlayerOrException();
        String no = accept ? dev.stone.solsmod.galaxy.Galaxy.noTeleport(me) : null;
        if (no != null) {
            c.getSource().sendFailure(Component.literal(no));
            return 0;
        }
        MinecraftServer server = me.level().getServer();
        LinkedHashMap<UUID, Request> mine = WAITING.get(me.getUUID());
        if (mine != null) {
            mine.values().removeIf(r -> r.expires() < server.getTickCount());
        }
        if (mine == null || mine.isEmpty()) {
            c.getSource().sendFailure(Component.literal("You don't have any teleport requests"));
            return 0;
        }
        Request req;
        if (fromName == null) {
            req = null;
            for (Request r : mine.values()) {
                req = r; // the newest
            }
        } else {
            // the name they asked with, also when they changed their disguise since
            req = mine.values().stream().filter(r -> r.name().equalsIgnoreCase(fromName)).findFirst().orElse(null);
            ServerPlayer from = req != null ? null : named(c, fromName);
            if (from != null) {
                req = mine.get(from.getUUID());
            }
            if (from != null && req == null) {
                c.getSource().sendFailure(Component.literal(fromName + " hasn't asked you to teleport (or it ran out)"));
            }
        }
        if (req == null) {
            return 0;
        }
        mine.remove(req.from());
        ServerPlayer from = server.getPlayerList().getPlayer(req.from());
        if (from == null) {
            c.getSource().sendFailure(Component.literal("They left"));
            return 0;
        }
        if (!accept) {
            me.sendSystemMessage(Component.literal("Denied " + Disguise.shownName(from) + "'s request").withStyle(ChatFormatting.GRAY));
            from.sendSystemMessage(Component.literal(Disguise.shownName(me) + " said no to teleporting").withStyle(ChatFormatting.RED));
            return 1;
        }
        // the one who moves, and who they go to
        ServerPlayer mover = req.here() ? me : from;
        ServerPlayer target = req.here() ? from : me;
        me.sendSystemMessage(Component.literal("Accepted").withStyle(ChatFormatting.GREEN));
        if (mover != me) {
            from.sendSystemMessage(Component.literal(Disguise.shownName(me) + " accepted").withStyle(ChatFormatting.GREEN));
        }
        UUID targetId = target.getUUID();
        warmup(mover, "to " + Disguise.shownName(target), () -> {
            ServerPlayer t = server.getPlayerList().getPlayer(targetId);
            if (t == null || !SubServers.groupOf(t.level()).equals(SubServers.groupOf(mover.level()))) {
                mover.sendSystemMessage(Component.literal("Teleport cancelled: they're not in this world any more").withStyle(ChatFormatting.RED));
                return;
            }
            rememberBack(mover);
            SubServers.teleport(mover, SubServers.here(t));
        });
        return 1;
    }

    private static int cancel(CommandContext<CommandSourceStack> c) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer me = c.getSource().getPlayerOrException();
        boolean any = false;
        for (var m : WAITING.values()) {
            any |= m.remove(me.getUUID()) != null;
        }
        any |= WARMING.remove(me.getUUID()) != null;
        me.sendSystemMessage(Component.literal(any ? "Cancelled" : "You haven't asked anyone").withStyle(any ? ChatFormatting.GREEN : ChatFormatting.GRAY));
        return any ? 1 : 0;
    }

    // ------------------------------------------------------------------ /back and /spawn

    private static int back(CommandContext<CommandSourceStack> c) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer p = c.getSource().getPlayerOrException();
        String no = dev.stone.solsmod.galaxy.Galaxy.noTeleport(p);
        if (no != null) {
            c.getSource().sendFailure(Component.literal(no));
            return 0;
        }
        SubServers.Spot spot = BACK.get(p.getUUID());
        if (spot == null) {
            c.getSource().sendFailure(Component.literal("Nowhere to go back to yet (it remembers your last teleport or death)"));
            return 0;
        }
        if (!SubServers.groupOf(spot.dim()).equals(SubServers.groupOf(p.level()))) {
            c.getSource().sendFailure(Component.literal("That spot is in a different world"));
            return 0;
        }
        warmup(p, "back", () -> {
            SubServers.Spot was = SubServers.here(p);
            SubServers.teleport(p, spot);
            BACK.put(p.getUUID(), was); // /back again goes back again
        });
        return 1;
    }

    private static int spawn(CommandContext<CommandSourceStack> c) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer p = c.getSource().getPlayerOrException();
        String g = SubServers.groupOf(p.level());
        if (dev.stone.solsmod.galaxy.Galaxy.is(p.level())) {
            if (!dev.stone.solsmod.galaxy.Galaxy.onHomePlanet(p)) {
                c.getSource().sendFailure(Component.literal("/spawn only works on your home planet here: fly there (or /galaxy stuck when you're stranded)"));
                return 0;
            }
            warmup(p, "to the middle of your planet", () -> dev.stone.solsmod.galaxy.Galaxy.goHome(p));
            return 1;
        }
        warmup(p, "to spawn", () -> {
            if (!SubServers.groupOf(p.level()).equals(g)) {
                return;
            }
            rememberBack(p);
            SubServers.teleport(p, SubServers.spawnOf(g));
        });
        return 1;
    }

    // ------------------------------------------------------------------ the 3 second wait

    private static void warmup(ServerPlayer p, String what, Runnable go) {
        WARMING.put(p.getUUID(), new Warmup(p.position(), p.level().getServer().getTickCount() + WARMUP, go, what));
        p.sendSystemMessage(Component.literal("Teleporting " + what + " in 3 seconds, don't move").withStyle(ChatFormatting.GRAY));
    }

    private static void tick(MinecraftServer server) {
        int now = server.getTickCount();
        if (now % 100 == 0) {
            WAITING.values().forEach(m -> m.values().removeIf(r -> r.expires() < now));
            WAITING.values().removeIf(Map::isEmpty);
        }
        if (WARMING.isEmpty()) {
            return;
        }
        for (var it = WARMING.entrySet().iterator(); it.hasNext(); ) {
            var e = it.next();
            ServerPlayer p = server.getPlayerList().getPlayer(e.getKey());
            Warmup w = e.getValue();
            if (p == null || p.isDeadOrDying() || Freeze.is(p)) {
                it.remove();
                continue;
            }
            if (p.position().distanceToSqr(w.from()) > 0.25) {
                it.remove();
                p.sendSystemMessage(Component.literal("Teleport cancelled: you moved").withStyle(ChatFormatting.RED));
                continue;
            }
            long left = w.until() - now;
            if (left > 0) {
                if (left % 20 == 0) {
                    p.sendOverlayMessage(Component.literal("Teleporting in " + (left / 20) + "...").withStyle(ChatFormatting.YELLOW));
                }
                continue;
            }
            it.remove();
            w.go().run();
        }
    }

    private Teleports() {
    }
}
