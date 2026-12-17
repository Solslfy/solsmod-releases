package dev.stone.solsmod.sub;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.tree.CommandNode;
import dev.stone.solsmod.SolsMod;
import java.io.IOException;
import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.server.players.NameAndId;
import net.minecraft.world.level.storage.LevelResource;

/**
 * Ranks: Owner, OP (everyone opped, automatically) and Builder (can build in the lobby and use /gamemode on
 * themselves). The rank shows before the name in chat and the tab list, and the tab list is sorted by rank.
 */
public final class Ranks {
    public enum Rank {
        NONE(0), BUILDER(1), OP(2), OWNER(3);

        final int order;

        Rank(int order) {
            this.order = order;
        }
    }

    private static final Map<UUID, Rank> SET = new HashMap<>();
    private static final Map<UUID, Rank> SHOWN = new HashMap<>();
    private static MinecraftServer server;

    public static Rank of(ServerPlayer p) {
        Rank set = SET.getOrDefault(p.getUUID(), Rank.NONE);
        if (set == Rank.OWNER) {
            return set;
        }
        if (p.level().getServer() != null && p.level().getServer().getPlayerList().isOp(new NameAndId(p.getGameProfile()))) {
            return Rank.OP;
        }
        return set;
    }

    public static boolean isBuilder(ServerPlayer p) {
        return SET.get(p.getUUID()) == Rank.BUILDER;
    }

    /** The rank tag the way most servers show it: "[OWNER] Name", tag and name in the rank's colour. Null for no rank. */
    public static MutableComponent decorate(ServerPlayer p, Component name) {
        return switch (shown(p)) {
            case OWNER -> tag("OWNER", ChatFormatting.GOLD, name);
            case OP -> tag("OP", ChatFormatting.RED, name);
            case BUILDER -> tag("BUILDER", ChatFormatting.DARK_GREEN, name);
            case NONE -> null;
        };
    }

    private static MutableComponent tag(String rank, ChatFormatting color, Component name) {
        return Component.empty().append(Component.literal("[" + rank + "] ").withStyle(color))
            .append(name.copy().withStyle(color));
    }

    public static int tabOrder(ServerPlayer p) {
        return shown(p).order;
    }

    /** The rank others see: none while disguised (permissions still follow the real rank). */
    static Rank shown(ServerPlayer p) {
        return Disguise.nameOf(p) != null ? Rank.NONE : of(p);
    }

    /** Re-sends this player's tab name and order now (after a disguise change). */
    static void forceRefresh(ServerPlayer p) {
        nameTag(p, shown(p));
        SHOWN.put(p.getUUID(), shown(p));
        server.getPlayerList().broadcastAll(new ClientboundPlayerInfoUpdatePacket(
            EnumSet.of(ClientboundPlayerInfoUpdatePacket.Action.UPDATE_DISPLAY_NAME, ClientboundPlayerInfoUpdatePacket.Action.UPDATE_LIST_ORDER), List.of(p)));
    }

    private static Path file() {
        return server.getWorldPath(LevelResource.ROOT).resolve("solsmod").resolve("ranks.dat");
    }

    private static void load() {
        SET.clear();
        SHOWN.clear();
        if (!Files.exists(file())) {
            return;
        }
        try {
            CompoundTag t = NbtIo.readCompressed(file(), NbtAccounter.unlimitedHeap());
            for (String k : t.keySet()) {
                try {
                    SET.put(UUID.fromString(k), Rank.valueOf(t.getStringOr(k, "NONE")));
                } catch (IllegalArgumentException ignored) {
                }
            }
        } catch (IOException e) {
            SolsMod.LOGGER.error("Couldn't read ranks", e);
        }
    }

    private static void save() {
        CompoundTag t = new CompoundTag();
        SET.forEach((id, r) -> t.putString(id.toString(), r.name()));
        try {
            Files.createDirectories(file().getParent());
            NbtIo.writeCompressed(t, file());
        } catch (IOException e) {
            SolsMod.LOGGER.error("Couldn't save ranks", e);
        }
    }

    /** A scoreboard team per rank, so the tag also shows above the player's head: "[OWNER] Stone". */
    private static void nameTag(ServerPlayer p, Rank r) {
        var board = server.getScoreboard();
        String name = p.getScoreboardName();
        var current = board.getPlayersTeam(name);
        if (r == Rank.NONE) {
            if (current != null && current.getName().startsWith("solsmod_rank_")) {
                board.removePlayerFromTeam(name, current);
            }
            return;
        }
        String teamName = "solsmod_rank_" + r.name().toLowerCase(java.util.Locale.ROOT);
        var team = board.getPlayerTeam(teamName);
        if (team == null) {
            team = board.addPlayerTeam(teamName);
        }
        ChatFormatting color = r == Rank.OWNER ? ChatFormatting.GOLD : r == Rank.OP ? ChatFormatting.RED : ChatFormatting.DARK_GREEN;
        Component prefix = Component.literal("[" + r.name() + "] ").withStyle(color);
        if (!prefix.equals(team.getPlayerPrefix())) {
            team.setPlayerPrefix(prefix);
        }
        var teamColor = java.util.Optional.of(r == Rank.OWNER ? net.minecraft.world.scores.TeamColor.GOLD
            : r == Rank.OP ? net.minecraft.world.scores.TeamColor.RED : net.minecraft.world.scores.TeamColor.DARK_GREEN);
        if (!teamColor.equals(team.getColor())) {
            team.setColor(teamColor);
        }
        if (current != team) {
            board.addPlayerToTeam(name, team);
        }
    }

    /** Sends new tab names/order (and command lists, for /gamemode) to everyone whose rank changed. */
    private static void refresh() {
        List<ServerPlayer> changed = new java.util.ArrayList<>();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            Rank r = shown(p);
            nameTag(p, r);
            if (SHOWN.put(p.getUUID(), r) != r) {
                changed.add(p);
                server.getCommands().sendCommands(p);
            }
        }
        if (!changed.isEmpty()) {
            server.getPlayerList().broadcastAll(new ClientboundPlayerInfoUpdatePacket(
                EnumSet.of(ClientboundPlayerInfoUpdatePacket.Action.UPDATE_DISPLAY_NAME, ClientboundPlayerInfoUpdatePacket.Action.UPDATE_LIST_ORDER), changed));
        }
    }

    public static void register() {
        ServerLifecycleEvents.SERVER_STARTED.register(s -> {
            server = s;
            load();
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(s -> {
            server = null;
            SET.clear();
            SHOWN.clear();
        });
        ServerTickEvents.END_SERVER_TICK.register(s -> {
            if (s.getTickCount() % 20 == 0 && server != null) {
                refresh(); // also picks up /op and /deop
            }
        });

        Identifier late = Identifier.fromNamespaceAndPath("solsmod", "ranks_late");
        CommandRegistrationCallback.EVENT.addPhaseOrdering(Event.DEFAULT_PHASE, late);
        CommandRegistrationCallback.EVENT.register(late, (d, ctx, env) -> {
            commands(d);
            builderGamemode(d);
        });
    }

    private static void commands(CommandDispatcher<CommandSourceStack> d) {
        d.register(Commands.literal("solsmod-rank")
            .requires(s -> s.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER))
            .then(Commands.argument("player", StringArgumentType.word())
                .suggests((c, b) -> SharedSuggestionProvider.suggest(c.getSource().getOnlinePlayerNames(), b))
                .then(Commands.argument("rank", StringArgumentType.word())
                    .suggests((c, b) -> SharedSuggestionProvider.suggest(List.of("owner", "builder", "none"), b))
                    .executes(c -> {
                        String name = StringArgumentType.getString(c, "player");
                        String rank = StringArgumentType.getString(c, "rank").toLowerCase(java.util.Locale.ROOT);
                        Rank r = switch (rank) {
                            case "owner" -> Rank.OWNER;
                            case "builder" -> Rank.BUILDER;
                            case "none" -> Rank.NONE;
                            default -> null;
                        };
                        if (r == null) {
                            c.getSource().sendFailure(Component.literal("Rank must be owner, builder or none (OP is automatic for ops)"));
                            return 0;
                        }
                        ServerPlayer p = c.getSource().getServer().getPlayerList().getPlayerByName(name);
                        UUID id = p != null ? p.getUUID()
                            : c.getSource().getServer().services().nameToIdCache().get(name).map(NameAndId::id).orElse(null);
                        if (id == null) {
                            c.getSource().sendFailure(Component.literal("No player called " + name + " has joined this server"));
                            return 0;
                        }
                        if (r == Rank.NONE) {
                            SET.remove(id);
                        } else {
                            SET.put(id, r);
                        }
                        save();
                        refresh();
                        c.getSource().sendSuccess(() -> Component.literal(name + " is now " + (r == Rank.NONE ? "unranked" : r.name().toLowerCase(java.util.Locale.ROOT)))
                            .withStyle(ChatFormatting.GREEN), true);
                        return 1;
                    }))));
    }

    /** Builders can use /gamemode on themselves (not on others). */
    @SuppressWarnings("unchecked")
    private static void builderGamemode(CommandDispatcher<CommandSourceStack> d) {
        CommandNode<CommandSourceStack> gm = d.getRoot().getChild("gamemode");
        if (gm == null) {
            return;
        }
        Predicate<CommandSourceStack> builder = s -> s.getPlayer() != null && isBuilder(s.getPlayer());
        Predicate<CommandSourceStack> op = s -> s.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER);
        try {
            Field f = CommandNode.class.getDeclaredField("requirement");
            f.setAccessible(true);
            f.set(gm, ((Predicate<CommandSourceStack>) f.get(gm)).or(builder));
            for (CommandNode<CommandSourceStack> mode : gm.getChildren()) {
                for (CommandNode<CommandSourceStack> target : mode.getChildren()) {
                    f.set(target, ((Predicate<CommandSourceStack>) f.get(target)).and(op)); // others: ops only
                }
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            SolsMod.LOGGER.warn("Couldn't let builders use /gamemode: {}", e.toString());
        }
    }

    private Ranks() {
    }
}
