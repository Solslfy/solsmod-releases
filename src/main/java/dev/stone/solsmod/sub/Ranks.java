package dev.stone.solsmod.sub;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.mojang.brigadier.tree.ArgumentCommandNode;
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
import net.minecraft.commands.arguments.GameModeArgument;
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
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.storage.LevelResource;

/**
 * Ranks: Owner, OP (everyone opped, automatically) and Builder (can build in the lobby and use /gamemode on
 * themselves), and the ones the Owner makes, with what each may do (Perm), like the commands in Moderation. The Owner also picks
 * which game modes a rank can switch to.
 * The rank shows before the name in chat and the tab list, and the tab list is sorted by rank.
 * An op with a rank whose layer is above OP's shows that rank instead of OP.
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
    private static final Map<UUID, String> SHOWN = new HashMap<>();

    /** What a rank can let you do. Ops and the Owner can do all of it; Builders the first three (the Owner can limit their game modes). The staff ones are for Moderation. */
    public enum Perm {
        LOBBY_BUILD("lobby_build", "build in the lobby"),
        GAMEMODE("gamemode", "use /gamemode on themselves"),
        SPAWN_BYPASS("spawn_bypass", "build in spawn protection and use /spawnzone"),
        NO_RTP_COOLDOWN("no_rtp_cooldown", "use /rtp with no cooldown"),
        DISGUISE("disguise", "use /disguise on themselves"),
        VANISH("vanish", "use /vanish"),
        TELEPORT("teleport", "use /tp to go to a player"),
        KICK("kick", "kick players", true),
        BAN("ban", "ban and unban players", true),
        MUTE("mute", "mute and unmute players", true),
        WARN("warn", "warn players", true),
        FREEZE("freeze", "freeze and unfreeze players", true),
        INVSEE("invsee", "look in inventories and ender chests", true),
        GALAXY_MOD("galaxy_mod", "moderate galaxies (/galaxy mod: go to any planet)", true);

        final String id;
        final String what;
        /** Moderation: it also lets them see staff messages, /staffchat and /history, and lower staff can't moderate them. */
        final boolean staff;

        Perm(String id, String what) {
            this(id, what, false);
        }

        Perm(String id, String what, boolean staff) {
            this.id = id;
            this.what = what;
            this.staff = staff;
        }

        static Perm byId(String id) {
            for (Perm p : values()) {
                if (p.id.equalsIgnoreCase(id)) {
                    return p;
                }
            }
            return null;
        }
    }

    /** A rank the Owner made: its tag, colour, bold, and what it lets you do. */
    static final class Custom {
        final String id;
        String tag;
        ChatFormatting color = ChatFormatting.AQUA;
        boolean bold;
        final java.util.EnumSet<Perm> perms = java.util.EnumSet.noneOf(Perm.class);

        /** The game modes /gamemode gives them, when they have GAMEMODE. */
        final java.util.EnumSet<GameType> modes = java.util.EnumSet.allOf(GameType.class);

        /** An edit starts from what players can use now, not the choices remembered by the on/off switch. */
        EnumSet<GameType> activeModes() {
            return this.perms.contains(Perm.GAMEMODE) ? this.modes.clone() : EnumSet.noneOf(GameType.class);
        }

        void setModes(EnumSet<GameType> selected) {
            if (selected.isEmpty()) {
                this.perms.remove(Perm.GAMEMODE);
                return;
            }
            this.modes.clear();
            this.modes.addAll(selected);
            this.perms.add(Perm.GAMEMODE);
        }

        /** Where the rank sits in the tab list: higher layers are listed first. */
        int layer = 10;

        Custom(String id) {
            this.id = id;
            this.tag = id.toUpperCase(java.util.Locale.ROOT);
        }

        Custom(String id, ChatFormatting color, int layer) {
            this(id);
            this.color = color;
            this.layer = layer;
        }
    }

    /** How Owner, OP and Builder look (color, bold) and their layer. Their tags and permissions stay fixed, except Builder's game modes. */
    private static final Map<Rank, Custom> BUILTIN = new java.util.EnumMap<>(Rank.class);

    private static void builtinDefaults() {
        BUILTIN.put(Rank.OWNER, new Custom("owner", ChatFormatting.GOLD, 40));
        BUILTIN.put(Rank.OP, new Custom("op", ChatFormatting.RED, 30));
        BUILTIN.put(Rank.BUILDER, new Custom("builder", ChatFormatting.DARK_GREEN, 20));
        BUILTIN.get(Rank.BUILDER).perms.addAll(List.of(Perm.LOBBY_BUILD, Perm.GAMEMODE, Perm.SPAWN_BYPASS));
    }

    static {
        builtinDefaults();
    }

    private static final Map<String, Custom> CUSTOM = new java.util.LinkedHashMap<>();
    private static final Map<UUID, String> CUSTOM_SET = new HashMap<>();

    /** The custom rank this player has (shows unless they're the Owner, or an op and it isn't above OP), or null. */
    static Custom customOf(ServerPlayer p) {
        String id = CUSTOM_SET.get(p.getUUID());
        return id == null ? null : CUSTOM.get(id);
    }

    /** Can this player do this? Ops and the Owner always can; Builders can build and use /gamemode. */
    public static boolean has(ServerPlayer p, Perm perm) {
        Rank r = of(p);
        if (r == Rank.OP || r == Rank.OWNER || p.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER)) {
            return true;
        }
        return r == Rank.BUILDER ? BUILTIN.get(r).perms.contains(perm) : given(p, perm);
    }

    /** Is this from their rank, without looking at whether they're an op? The Owner has everything. */
    static boolean given(ServerPlayer p, Perm perm) {
        Custom c = customOf(p);
        return of(p) == Rank.OWNER || c != null && c.perms.contains(perm);
    }

    static boolean isOwner(NameAndId who) {
        return SET.get(who.id()) == Rank.OWNER;
    }

    /** The names of every rank: owner, op, builder and the made ones. */
    public static List<String> ids() {
        List<String> all = new java.util.ArrayList<>(List.of("owner", "op", "builder"));
        all.addAll(CUSTOM.keySet());
        return all;
    }

    /** Does this account have this rank, also while offline and when another one shows? */
    public static boolean hasRank(NameAndId who, String id) {
        return switch (id) {
            case "owner" -> isOwner(who);
            case "op" -> server != null && server.getPlayerList().isOp(who);
            case "builder" -> SET.get(who.id()) == Rank.BUILDER;
            default -> id.equals(CUSTOM_SET.get(who.id()));
        };
    }

    /** How high up the staff this player is (their rank's layer), or 0 for no staff. */
    static int staffLayer(UUID id) {
        Custom c = CUSTOM.get(CUSTOM_SET.getOrDefault(id, ""));
        return c != null && c.perms.stream().anyMatch(perm -> perm.staff) ? c.layer : 0;
    }

    /** The game modes /gamemode gives whoever runs it: all of them for ops, the Owner and the console, else what their rank allows. */
    private static EnumSet<GameType> modesOf(CommandSourceStack s) {
        ServerPlayer p = s.getPlayer();
        if (p == null || s.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER) || of(p) == Rank.OP || of(p) == Rank.OWNER) {
            return EnumSet.allOf(GameType.class);
        }
        Custom c = of(p) == Rank.BUILDER ? BUILTIN.get(Rank.BUILDER) : customOf(p);
        return c == null || !c.perms.contains(Perm.GAMEMODE) ? EnumSet.noneOf(GameType.class) : c.modes;
    }

    static String names(java.util.Collection<GameType> modes) {
        return String.join(", ", modes.stream().map(GameType::getName).toList());
    }

    /** Reads the saved game modes. Ranks from before 1.95.0 have none saved: they keep all of them. */
    private static void loadModes(Custom c, CompoundTag d) {
        d.getString("gamemodes").ifPresent(saved -> {
            c.modes.clear();
            for (GameType m : GameType.values()) {
                if (List.of(saved.split(",")).contains(m.getName())) {
                    c.modes.add(m);
                }
            }
        });
    }

    private static void saveModes(Custom c, CompoundTag d) {
        d.putString("gamemodes", String.join(",", c.modes.stream().map(GameType::getName).toList()));
    }
    private static MinecraftServer server;

    /**
     * True for the server a Flashback replay is played on. It shows ranks the way they were recorded, so ours must stay
     * out of it: everyone there would count as unranked, and that replaced the recorded tab list names.
     */
    private static boolean isReplay(MinecraftServer s) {
        return s != null && s.getClass().getName().startsWith("com.moulberry.flashback.");
    }

    public static Rank of(ServerPlayer p) {
        if (isReplay(p.level().getServer())) {
            return Rank.NONE;
        }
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

    /** The custom rank that shows for this player: only when they have no built-in rank and aren't disguised. */
    private static Custom shownCustom(ServerPlayer p) {
        return shown(p) == Rank.NONE && (Disguise.nameOf(p) == null || Disguise.keepsRank(p)) ? customOf(p) : null;
    }

    /** Changes when anything about how this player's rank looks changes (to know when to re-send it). */
    private static String shownKey(ServerPlayer p) {
        Custom c = look(p);
        return shown(p).name() + (c == null ? "" : "/" + c.id + "/" + c.tag + "/" + c.color.name() + "/" + c.bold + "/" + c.perms + "/" + c.layer);
    }

    /** The rank tag the way most servers show it: "[OWNER] Name", tag and name in the rank's colour. Null for no rank. */
    public static MutableComponent decorate(ServerPlayer p, Component name) {
        return switch (shown(p)) {
            case OWNER, OP, BUILDER -> styled(BUILTIN.get(shown(p)), name);
            case NONE -> {
                Custom c = shownCustom(p);
                yield c == null ? null : styled(c, name);
            }
        };
    }

    private static MutableComponent styled(Custom c, Component name) {
        MutableComponent tag = Component.literal("[" + c.tag + "] ").withStyle(c.color);
        if (c.bold) {
            tag = tag.withStyle(ChatFormatting.BOLD);
        }
        return Component.empty().append(tag).append(name.copy().withStyle(c.color));
    }

    /** The same with the rank they really have, also while disguised: only for who may know who they are. */
    static MutableComponent decorateReal(ServerPlayer p, Component name) {
        Rank r = real(p);
        Custom c = r == Rank.NONE ? customOf(p) : BUILTIN.get(r);
        return c == null ? null : styled(c, name);
    }

    /** The look (and layer) of whatever rank shows for this player, or null for none. */
    private static Custom look(ServerPlayer p) {
        Rank r = shown(p);
        return r == Rank.NONE ? shownCustom(p) : BUILTIN.get(r);
    }

    public static int tabOrder(ServerPlayer p) {
        // each rank's layer (Owner 40, OP 30, Builder 20, made ranks 10 unless changed); no rank is 0
        Custom c = look(p);
        return c == null ? 0 : Math.max(1, c.layer);
    }

    /**
     * The built-in rank others see: none while disguised, or when the rank that shows is one the Owner made
     * (permissions still follow the real rank).
     */
    static Rank shown(ServerPlayer p) {
        if (Disguise.nameOf(p) != null && !Disguise.keepsRank(p)) {
            return Rank.NONE;
        }
        return real(p);
    }

    /** The rank that shows for them when they aren't disguised. */
    private static Rank real(ServerPlayer p) {
        Rank r = of(p);
        if (r == Rank.OP) {
            // a rank they were given shows instead of OP when its layer is above OP's
            if (SET.get(p.getUUID()) == Rank.BUILDER && aboveOp(BUILTIN.get(Rank.BUILDER))) {
                return Rank.BUILDER;
            }
            if (aboveOp(customOf(p))) {
                return Rank.NONE;
            }
        }
        return r;
    }

    private static boolean aboveOp(Custom c) {
        return c != null && c.layer > BUILTIN.get(Rank.OP).layer;
    }

    /** Takes a (former disguise) name out of any rank team. */
    static void forgetTeamEntry(String name) {
        var t = server.getScoreboard().getPlayersTeam(name);
        if (t != null && t.getName().startsWith("solsmod_rank_")) {
            server.getScoreboard().removePlayerFromTeam(name, t);
        }
    }

    /** Re-sends this player's tab name and order now (after a disguise change). */
    static void forceRefresh(ServerPlayer p) {
        nameTag(p, shown(p));
        SHOWN.put(p.getUUID(), shownKey(p));
        server.getPlayerList().broadcastAll(new ClientboundPlayerInfoUpdatePacket(
            EnumSet.of(ClientboundPlayerInfoUpdatePacket.Action.UPDATE_DISPLAY_NAME, ClientboundPlayerInfoUpdatePacket.Action.UPDATE_LIST_ORDER), List.of(p)));
    }

    private static Path file() {
        return server.getWorldPath(LevelResource.ROOT).resolve("solsmod").resolve("ranks.dat");
    }

    private static void load() {
        SET.clear();
        SHOWN.clear();
        CUSTOM.clear();
        CUSTOM_SET.clear();
        builtinDefaults();
        if (!Files.exists(file())) {
            return;
        }
        try {
            CompoundTag t = NbtIo.readCompressed(file(), NbtAccounter.unlimitedHeap());
            for (String k : t.keySet()) {
                if (k.startsWith("custom_")) {
                    continue;
                }
                try {
                    SET.put(UUID.fromString(k), Rank.valueOf(t.getStringOr(k, "NONE")));
                } catch (IllegalArgumentException ignored) {
                }
            }
            CompoundTag defs = t.getCompoundOrEmpty("custom_ranks");
            for (String id : defs.keySet()) {
                CompoundTag d = defs.getCompoundOrEmpty(id);
                Custom c = new Custom(id);
                c.tag = d.getStringOr("tag", c.tag);
                ChatFormatting col = colorByName(d.getStringOr("color", "aqua"));
                c.color = col != null ? col : ChatFormatting.AQUA;
                c.bold = d.getBooleanOr("bold", false);
                c.layer = d.getIntOr("layer", 10);
                for (String perm : d.getStringOr("perms", "").split(",")) {
                    Perm pm = Perm.byId(perm);
                    if (pm != null) {
                        c.perms.add(pm);
                    }
                }
                loadModes(c, d);
                CUSTOM.put(id, c);
            }
            CompoundTag built = t.getCompoundOrEmpty("custom_builtin");
            for (Rank rk : BUILTIN.keySet()) {
                CompoundTag d = built.getCompoundOrEmpty(rk.name());
                Custom c = BUILTIN.get(rk);
                ChatFormatting col = colorByName(d.getStringOr("color", ""));
                if (col != null) {
                    c.color = col;
                }
                c.bold = d.getBooleanOr("bold", c.bold);
                c.layer = d.getIntOr("layer", c.layer);
                if (rk == Rank.BUILDER) {
                    loadModes(c, d);
                    if (!d.getBooleanOr("gamemode", true)) {
                        c.perms.remove(Perm.GAMEMODE);
                    }
                }
            }
            CompoundTag who = t.getCompoundOrEmpty("custom_players");
            for (String k : who.keySet()) {
                try {
                    String id = who.getStringOr(k, "");
                    if (CUSTOM.containsKey(id)) {
                        CUSTOM_SET.put(UUID.fromString(k), id);
                    }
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
        CompoundTag defs = new CompoundTag();
        CUSTOM.forEach((id, c) -> {
            CompoundTag d = new CompoundTag();
            d.putString("tag", c.tag);
            d.putString("color", c.color.name().toLowerCase(java.util.Locale.ROOT));
            d.putBoolean("bold", c.bold);
            d.putString("perms", String.join(",", c.perms.stream().map(pm -> pm.id).toList()));
            d.putInt("layer", c.layer);
            saveModes(c, d);
            defs.put(id, d);
        });
        CompoundTag built = new CompoundTag();
        BUILTIN.forEach((rk, c) -> {
            CompoundTag d = new CompoundTag();
            d.putString("color", c.color.name().toLowerCase(java.util.Locale.ROOT));
            d.putBoolean("bold", c.bold);
            d.putInt("layer", c.layer);
            if (rk == Rank.BUILDER) {
                saveModes(c, d);
                d.putBoolean("gamemode", c.perms.contains(Perm.GAMEMODE));
            }
            built.put(rk.name(), d);
        });
        t.put("custom_builtin", built);
        t.put("custom_ranks", defs);
        CompoundTag who = new CompoundTag();
        CUSTOM_SET.forEach((id, r) -> who.putString(id.toString(), r));
        t.put("custom_players", who);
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
        // players see a disguised player under the disguise name, so that's the name in the rank team
        String disguise = Disguise.nameOf(p);
        if (disguise != null) {
            forgetTeamEntry(p.getScoreboardName());
        }
        String name = disguise != null ? disguise : p.getScoreboardName();
        var current = board.getPlayersTeam(name);
        Custom custom = r == Rank.NONE ? shownCustom(p) : null;
        if (r == Rank.NONE && custom == null) {
            if (current != null && current.getName().startsWith("solsmod_rank_")) {
                board.removePlayerFromTeam(name, current);
            }
            return;
        }
        String teamName = custom != null ? "solsmod_rank_c_" + custom.id : "solsmod_rank_" + r.name().toLowerCase(java.util.Locale.ROOT);
        var team = board.getPlayerTeam(teamName);
        if (team == null) {
            team = board.addPlayerTeam(teamName);
        }
        Custom style = custom != null ? custom : BUILTIN.get(r);
        MutableComponent prefix = Component.literal("[" + style.tag + "] ").withStyle(style.color);
        if (style.bold) {
            prefix = prefix.withStyle(ChatFormatting.BOLD);
        }
        if (!prefix.equals(team.getPlayerPrefix())) {
            team.setPlayerPrefix(prefix);
        }
        var teamColor = teamColorOf(style.color);
        if (!teamColor.equals(team.getColor())) {
            team.setColor(teamColor);
        }
        if (current != team) {
            board.addPlayerToTeam(name, team);
        }
    }

    static final List<String> COLORS = List.of("black", "dark_blue", "dark_green", "dark_aqua", "dark_red", "dark_purple", "gold", "gray",
        "dark_gray", "blue", "green", "aqua", "red", "light_purple", "yellow", "white");

    static ChatFormatting colorByName(String n) {
        if (!COLORS.contains(n.toLowerCase(java.util.Locale.ROOT))) {
            return null;
        }
        return ChatFormatting.valueOf(n.toUpperCase(java.util.Locale.ROOT));
    }

    private static java.util.Optional<net.minecraft.world.scores.TeamColor> teamColorOf(ChatFormatting f) {
        for (var tc : net.minecraft.world.scores.TeamColor.values()) {
            if (tc.name().equalsIgnoreCase(f.name())) {
                return java.util.Optional.of(tc);
            }
        }
        return java.util.Optional.empty();
    }

    /** Sends new tab names/order (and command lists, for /gamemode) to everyone whose rank changed. */
    private static void refresh() {
        List<ServerPlayer> changed = new java.util.ArrayList<>();
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            Rank r = shown(p);
            nameTag(p, r);
            String key = shownKey(p);
            if (!key.equals(SHOWN.put(p.getUUID(), key))) {
                changed.add(p);
                server.getCommands().sendCommands(p);
            }
        }
        if (!changed.isEmpty()) {
            server.getPlayerList().broadcastAll(new ClientboundPlayerInfoUpdatePacket(
                EnumSet.of(ClientboundPlayerInfoUpdatePacket.Action.UPDATE_DISPLAY_NAME, ClientboundPlayerInfoUpdatePacket.Action.UPDATE_LIST_ORDER), changed));
        }
    }

    /** After the commands of the game and everything else are there. */
    static final Identifier LATE = Identifier.fromNamespaceAndPath("solsmod", "ranks_late");

    public static void register() {
        ServerLifecycleEvents.SERVER_STARTED.register(s -> {
            server = s;
            knownUntil = 0;
            load();
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(s -> {
            server = null;
            SET.clear();
            SHOWN.clear();
        });
        ServerTickEvents.END_SERVER_TICK.register(s -> {
            if (s.getTickCount() % 20 == 0 && server != null && !isReplay(s)) {
                refresh(); // also picks up /op and /deop
            }
        });

        CommandRegistrationCallback.EVENT.addPhaseOrdering(Event.DEFAULT_PHASE, LATE);
        CommandRegistrationCallback.EVENT.register(LATE, (d, ctx, env) -> {
            commands(d);
            builderGamemode(d);
        });
    }

    /** The Owner (or the console). Until someone is made the Owner, ops count, so the server can be set up. */
    private static boolean owner(CommandSourceStack s) {
        if (Disguise.unknown(s)) {
            return false;
        }
        // whoever typed it: an op's /execute as the Owner isn't the Owner
        ServerPlayer p = Disguise.typedBy(s);
        if (p == null) {
            return s.permissions().hasPermission(Permissions.COMMANDS_OWNER);
        }
        if (of(p) == Rank.OWNER) {
            return true;
        }
        return !SET.containsValue(Rank.OWNER) && s.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER);
    }

    /** Can this player make and change ranks (the rank menu checks this on every click)? */
    static boolean canEdit(ServerPlayer p) {
        return server != null && owner(p.createCommandSourceStack());
    }

    /** Every rank, the way the tab list orders them: highest layer first (ties keep Owner, OP, Builder, then made ranks). */
    static List<Custom> ordered() {
        List<Custom> all = new java.util.ArrayList<>();
        all.add(BUILTIN.get(Rank.OWNER));
        all.add(BUILTIN.get(Rank.OP));
        all.add(BUILTIN.get(Rank.BUILDER));
        all.addAll(CUSTOM.values());
        all.sort((a, b) -> Integer.compare(b.layer, a.layer));
        return all;
    }

    /** Gives the ranks layers in this order (first = top of the tab list), saves and re-sends everyone's tab order. */
    static void reorder(List<Custom> order) {
        for (int i = 0; i < order.size(); i++) {
            order.get(i).layer = Math.min(999, (order.size() - i) * 10);
        }
        changed();
    }

    /** Saves the ranks and re-sends everyone's tag, color and tab order now. */
    static void changed() {
        save();
        SHOWN.clear();
        refresh();
        RankMenu.redraw(server);
    }

    /** Names of the players who have this rank (OP: everyone opped). */
    static List<String> members(Custom r) {
        if (server == null) {
            return List.of();
        }
        if (r == BUILTIN.get(Rank.OP)) {
            return java.util.Arrays.stream(server.getPlayerList().getOpNames()).distinct().sorted(String.CASE_INSENSITIVE_ORDER).toList();
        }
        List<UUID> ids = new java.util.ArrayList<>();
        if (builtin(r)) {
            Rank want = r == BUILTIN.get(Rank.OWNER) ? Rank.OWNER : Rank.BUILDER;
            SET.forEach((id, rank) -> {
                if (rank == want) {
                    ids.add(id);
                }
            });
        } else {
            CUSTOM_SET.forEach((id, rank) -> {
                if (rank.equals(r.id)) {
                    ids.add(id);
                }
            });
        }
        List<String> names = new java.util.ArrayList<>();
        for (UUID id : ids) {
            ServerPlayer online = server.getPlayerList().getPlayer(id);
            names.add(online != null ? online.getGameProfile().name()
                : server.services().nameToIdCache().get(id).map(NameAndId::name).orElse(id.toString().substring(0, 8)));
        }
        names.sort(String.CASE_INSENSITIVE_ORDER);
        return names;
    }

    /** Says why when someone who isn't the Owner tries to make or change a rank. */
    private static boolean notOwner(com.mojang.brigadier.context.CommandContext<CommandSourceStack> c) {
        if (owner(c.getSource())) {
            return false;
        }
        c.getSource().sendFailure(Component.literal("Only the Owner can make or change ranks"));
        return true;
    }

    private static int makeRank(com.mojang.brigadier.context.CommandContext<CommandSourceStack> c, String colorName, boolean bold) {
        if (notOwner(c)) {
            return 0;
        }
        String id = StringArgumentType.getString(c, "rank").toLowerCase(java.util.Locale.ROOT);
        ChatFormatting col = colorByName(colorName);
        if (!id.matches("[a-z0-9_]{1,16}") || List.of("owner", "op", "builder", "none", "create", "delete", "list", "edit", "order", "perms").contains(id)) {
            c.getSource().sendFailure(Component.literal("A rank name is 1 to 16 letters, numbers or _ (and not a built-in rank)"));
            return 0;
        }
        if (col == null) {
            c.getSource().sendFailure(Component.literal("Colors: " + String.join(", ", COLORS)));
            return 0;
        }
        if (CUSTOM.containsKey(id)) {
            c.getSource().sendFailure(Component.literal("There's already a rank called " + id + " (change it with /solsmod-rank edit " + id + ")"));
            return 0;
        }
        Custom r = new Custom(id);
        r.color = col;
        r.bold = bold;
        CUSTOM.put(id, r);
        dev.stone.solsmod.galaxy.Galaxy.rankDeleted(id); // a galaxy from a backup can still list an older rank with this name
        return ok(c, "Made the rank " + describe(r) + ". Give it with /solsmod-rank <player> " + id + ", pick what it can do with /solsmod-rank perms " + id);
    }

    private static final com.mojang.brigadier.suggestion.SuggestionProvider<CommandSourceStack> CUSTOM_IDS =
        (c, b) -> SharedSuggestionProvider.suggest(CUSTOM.keySet(), b);
    private static final com.mojang.brigadier.suggestion.SuggestionProvider<CommandSourceStack> ALL_IDS = (c, b) -> SharedSuggestionProvider.suggest(ids(), b);

    private static int ok(com.mojang.brigadier.context.CommandContext<CommandSourceStack> c, String text) {
        save();
        SHOWN.clear(); // re-send everyone's tag, color and tab order
        refresh();
        RankMenu.redraw(server);
        c.getSource().sendSuccess(() -> Component.literal(text).withStyle(ChatFormatting.GREEN), true);
        return 1;
    }

    private static Custom customArg(com.mojang.brigadier.context.CommandContext<CommandSourceStack> c) {
        if (notOwner(c)) {
            return null;
        }
        String n = StringArgumentType.getString(c, "rank").toLowerCase(java.util.Locale.ROOT);
        Custom r = CUSTOM.get(n);
        if (r == null) {
            for (Custom b : BUILTIN.values()) {
                if (b.id.equals(n)) {
                    r = b;
                }
            }
        }
        if (r == null) {
            c.getSource().sendFailure(Component.literal("No rank called " + StringArgumentType.getString(c, "rank") + ". /solsmod-rank list shows them."));
        }
        return r;
    }

    static boolean builtin(Custom r) {
        return BUILTIN.containsValue(r);
    }

    static boolean editableModes(Custom r) {
        return !builtin(r) || r == BUILTIN.get(Rank.BUILDER);
    }

    static String describe(Custom r) {
        return "[" + r.tag + "] " + r.id + ": " + r.color.name().toLowerCase(java.util.Locale.ROOT) + (r.bold ? ", bold" : "") + ", layer " + r.layer
            + (builtin(r) ? "" : r.perms.isEmpty() ? ", no extra permissions" : ", can " + can(r));
    }

    /** What a rank lets you do, with the game modes when it isn't all of them. */
    private static String can(Custom r) {
        return String.join(", ", r.perms.stream()
            .map(pm -> pm == Perm.GAMEMODE && r.modes.size() < GameType.values().length ? pm.what + " (only " + names(r.modes) + ")" : pm.what).toList());
    }

    private static void commands(CommandDispatcher<CommandSourceStack> d) {
        d.register(Commands.literal("solsmod-rank")
            .requires(s -> s.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER) || owner(s))
            // making and changing ranks: the Owner only
            .then(Commands.literal("create")
                .executes(c -> {
                    c.getSource().sendFailure(Component.literal("Use /solsmod-rank create <name> [color] [bold], e.g. /solsmod-rank create vip gold"));
                    return 0;
                })
                .then(Commands.argument("rank", StringArgumentType.word())
                    .executes(c -> makeRank(c, "aqua", false))
                    .then(Commands.argument("color", StringArgumentType.word()).suggests((c, b) -> SharedSuggestionProvider.suggest(COLORS, b))
                        .executes(c -> makeRank(c, StringArgumentType.getString(c, "color"), false))
                        .then(Commands.literal("bold").executes(c -> makeRank(c, StringArgumentType.getString(c, "color"), true))))))
            .then(Commands.literal("delete")
                .then(Commands.argument("rank", StringArgumentType.word()).suggests(CUSTOM_IDS).executes(c -> {
                    Custom r = customArg(c);
                    if (r == null) {
                        return 0;
                    }
                    CUSTOM.remove(r.id);
                    CUSTOM_SET.values().removeIf(r.id::equals);
                    dev.stone.solsmod.galaxy.Galaxy.rankDeleted(r.id);
                    var team = server.getScoreboard().getPlayerTeam("solsmod_rank_c_" + r.id);
                    if (team != null) {
                        server.getScoreboard().removePlayerTeam(team);
                    }
                    return ok(c, "Deleted the rank " + r.id + " (everyone who had it has no rank now)");
                })))
            .then(Commands.literal("order").executes(c -> {
                ServerPlayer p = c.getSource().getPlayer();
                if (p == null) {
                    c.getSource().sendFailure(Component.literal("Open the rank menu in game (/solsmod-rank list shows the order here)"));
                    return 0;
                }
                if (notOwner(c)) {
                    return 0;
                }
                RankMenu.open(p);
                return 1;
            }))
            .then(Commands.literal("perms")
                .then(Commands.argument("rank", StringArgumentType.word()).suggests((c, b) ->
                    SharedSuggestionProvider.suggest(ordered().stream().filter(Ranks::editableModes).map(r -> r.id), b)).executes(c -> {
                    Custom r = customArg(c);
                    if (r == null) {
                        return 0;
                    }
                    if (!editableModes(r)) {
                        c.getSource().sendFailure(Component.literal(FIXED));
                        return 0;
                    }
                    ServerPlayer p = c.getSource().getPlayer();
                    if (p == null) {
                        c.getSource().sendSuccess(() -> Component.literal(builtin(r)
                            ? modesText(r) + ". Change it with /solsmod-rank edit builder gamemodes"
                            : describe(r) + ". Change it with /solsmod-rank edit " + r.id + " perm").withStyle(ChatFormatting.GRAY), false);
                        return 1;
                    }
                    RankMenu.PermMenu.open(p, r.id);
                    return 1;
                })))
            .then(Commands.literal("list").executes(c -> {
                StringBuilder sb = new StringBuilder("Ranks (highest layer first in the tab list):");
                sb.append("\n ").append(describe(BUILTIN.get(Rank.OWNER))).append(" (everything)");
                sb.append("\n ").append(describe(BUILTIN.get(Rank.OP))).append(" (everyone opped, everything)");
                sb.append("\n ").append(describe(BUILTIN.get(Rank.BUILDER))).append(", can ").append(can(BUILTIN.get(Rank.BUILDER)));
                for (Custom r : CUSTOM.values()) {
                    long n = CUSTOM_SET.values().stream().filter(r.id::equals).count();
                    sb.append("\n ").append(describe(r)).append(" (").append(n).append(n == 1 ? " player)" : " players)");
                }
                sb.append("\nPermissions: ").append(String.join(", ", permNames())).append(" (moderation is everything staff need)");
                c.getSource().sendSuccess(() -> Component.literal(sb.toString()).withStyle(ChatFormatting.GRAY), false);
                return 1;
            }))
            .then(Commands.literal("edit")
                .then(Commands.argument("rank", StringArgumentType.word()).suggests(ALL_IDS)
                    .then(Commands.literal("layer").then(Commands.argument("layer", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1, 999)).executes(c -> {
                        Custom r = customArg(c);
                        if (r == null) {
                            return 0;
                        }
                        r.layer = com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(c, "layer");
                        return ok(c, describe(r) + " (higher layers are listed first in the tab list)");
                    })))
                    .then(Commands.literal("tag").then(Commands.argument("text", StringArgumentType.greedyString()).executes(c -> {
                        Custom r = customArg(c);
                        if (r == null) {
                            return 0;
                        }
                        if (builtin(r)) {
                            c.getSource().sendFailure(Component.literal("Owner, OP and Builder keep their tags; you can change their color, bold and layer"));
                            return 0;
                        }
                        String t = StringArgumentType.getString(c, "text").trim();
                        if (t.isEmpty() || t.length() > 16) {
                            c.getSource().sendFailure(Component.literal("A tag is 1 to 16 characters"));
                            return 0;
                        }
                        r.tag = t;
                        return ok(c, describe(r));
                    })))
                    .then(Commands.literal("color").then(Commands.argument("color", StringArgumentType.word())
                        .suggests((c, b) -> SharedSuggestionProvider.suggest(COLORS, b)).executes(c -> {
                            Custom r = customArg(c);
                            ChatFormatting col = colorByName(StringArgumentType.getString(c, "color"));
                            if (r == null || col == null) {
                                if (col == null) {
                                    c.getSource().sendFailure(Component.literal("Colors: " + String.join(", ", COLORS)));
                                }
                                return 0;
                            }
                            r.color = col;
                            return ok(c, describe(r));
                        })))
                    .then(Commands.literal("bold")
                        .then(Commands.literal("on").executes(c -> bold(c, true)))
                        .then(Commands.literal("off").executes(c -> bold(c, false))))
                    .then(Commands.literal("perm").then(Commands.argument("perm", StringArgumentType.word())
                        .suggests((c, b) -> SharedSuggestionProvider.suggest(permNames(), b))
                        .then(Commands.literal("on").executes(c -> perm(c, true)))
                        .then(Commands.literal("off").executes(c -> perm(c, false)))))
                    .then(Commands.literal("gamemodes")
                        .executes(c -> {
                            Custom r = customArg(c);
                            if (r == null) {
                                return 0;
                            }
                            c.getSource().sendSuccess(() -> Component.literal(modesText(r)).withStyle(ChatFormatting.GREEN), false);
                            return 1;
                        })
                        .then(Commands.argument("modes", StringArgumentType.greedyString()).suggests(MODES).executes(Ranks::gamemodes)))))
            // giving ranks
            .then(Commands.argument("player", StringArgumentType.word())
                .suggests((c, b) -> SharedSuggestionProvider.suggest(knownNames(), b))
                .executes(c -> tell(c.getSource(), StringArgumentType.getString(c, "player")))
                .then(Commands.argument("rank", StringArgumentType.word())
                    .suggests((c, b) -> {
                        List<String> all = new java.util.ArrayList<>(List.of("owner", "builder", "none"));
                        all.addAll(CUSTOM.keySet());
                        return SharedSuggestionProvider.suggest(all, b);
                    })
                    .executes(c -> give(c, StringArgumentType.getString(c, "player"), StringArgumentType.getString(c, "rank").toLowerCase(java.util.Locale.ROOT))))));
    }

    /** Gives a player a rank, whether they're online or not. */
    private static int give(com.mojang.brigadier.context.CommandContext<CommandSourceStack> c, String name, String rank) {
        CommandSourceStack source = c.getSource();
        Rank r = switch (rank) {
            case "owner" -> Rank.OWNER;
            case "builder" -> Rank.BUILDER;
            case "none" -> Rank.NONE;
            default -> null;
        };
        Custom custom = r == null ? CUSTOM.get(rank) : null;
        if (r == null && custom == null) {
            source.sendFailure(Component.literal("Rank must be owner, builder, none or one you made (/solsmod-rank list). OP is automatic for ops."));
            return 0;
        }
        if (r == Rank.OWNER && !owner(source)) {
            source.sendFailure(Component.literal("Only the Owner can make someone the Owner"));
            return 0;
        }
        if (r != Rank.NONE && Disguise.onlyDisguise(source, name)) {
            return 0;
        }
        NameAndId who = account(source, name);
        if (who == null) {
            return 0;
        }
        if (SET.get(who.id()) == Rank.OWNER && r != Rank.OWNER && !owner(source)) {
            source.sendFailure(Component.literal("Only the Owner can change the Owner's rank"));
            return 0;
        }
        SET.remove(who.id());
        CUSTOM_SET.remove(who.id());
        if (custom != null) {
            CUSTOM_SET.put(who.id(), custom.id);
        } else if (r != Rank.NONE) {
            SET.put(who.id(), r);
        }
        Custom given = custom != null ? custom : BUILTIN.get(r);
        boolean staysOp = r != Rank.OWNER && given != null && !aboveOp(given) && server.getPlayerList().isOp(who);
        return ok(c, who.name() + " is now " + (custom != null ? "[" + custom.tag + "]" : r == Rank.NONE ? "unranked" : r.name().toLowerCase(java.util.Locale.ROOT))
            + (staysOp ? " (they show OP until this rank is above OP: /solsmod-rank order)" : "")
            + (seenOnline(source, who.id()) ? "" : joined(who.id()) ? ". They're offline: it shows when they're back"
                : ". Nobody called that has joined yet: they have it when they do"));
    }

    /** Says which rank a player has, whether they're online or not. */
    private static int tell(CommandSourceStack source, String name) {
        if (Disguise.onlyDisguise(source, name)) {
            return 0;
        }
        NameAndId who = account(source, name);
        if (who == null) {
            return 0;
        }
        Custom own = SET.containsKey(who.id()) ? BUILTIN.get(SET.get(who.id())) : CUSTOM.get(CUSTOM_SET.getOrDefault(who.id(), ""));
        boolean op = server.getPlayerList().isOp(who);
        String has = own == null ? op ? "is an op" : "has no rank" : "has the rank " + own.id + (op && own.id.equals("owner") ? "" : op ? " and is an op" : "");
        source.sendSuccess(() -> Component.literal(who.name() + " " + has + ". Change it with /solsmod-rank " + who.name() + " <rank>").withStyle(ChatFormatting.GRAY), false);
        return 1;
    }

    /** The account with this name: online, seen here before, or one that never joined. Null (and it says so) when there's none. */
    static NameAndId account(CommandSourceStack source, String name) {
        ServerPlayer p = server.getPlayerList().getPlayerByName(name);
        NameAndId who = p != null ? new NameAndId(p.getGameProfile()) : server.services().nameToIdCache().get(name).orElse(null);
        if (!server.usesAuthentication() && (who == null || !joined(who.id()))) {
            // without real accounts who someone is comes from their exact name, and the game looked it up in lower case
            who = NameAndId.createOffline(name);
        }
        if (who == null) {
            source.sendFailure(Component.literal("There's no player called " + name));
        }
        return who;
    }

    /** Online, as far as whoever typed the command may know. */
    private static boolean seenOnline(CommandSourceStack source, UUID id) {
        ServerPlayer p = server.getPlayerList().getPlayer(id);
        return p != null && !Vanish.hiddenFrom(source, p);
    }

    private static boolean joined(UUID id) {
        return server.getPlayerList().getPlayer(id) != null || Files.exists(server.getWorldPath(LevelResource.PLAYER_DATA_DIR).resolve(id + ".dat"));
    }

    private static List<String> known = List.of();
    private static long knownUntil;

    /** The real names of everyone who ever joined, online or not (so it says nothing about who's vanished or disguised). */
    static List<String> knownNames() {
        java.util.TreeSet<String> names = new java.util.TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (joinedByThemselves(p)) {
                names.add(p.getGameProfile().name());
            }
        }
        // it's asked for on every letter typed: look at the saved players at most every 10 seconds
        if (System.currentTimeMillis() > knownUntil) {
            known = savedNames();
            knownUntil = System.currentTimeMillis() + 10_000;
        }
        names.addAll(known);
        return List.copyOf(names);
    }

    /** Not a player the server made up, like the assistant. */
    private static boolean joinedByThemselves(ServerPlayer p) {
        return !(p instanceof dev.stone.solsmod.assistant.AssistantPlayer);
    }

    private static List<String> savedNames() {
        List<String> names = new java.util.ArrayList<>();
        try (var files = Files.list(server.getWorldPath(LevelResource.PLAYER_DATA_DIR))) {
            files.map(f -> f.getFileName().toString()).filter(f -> f.endsWith(".dat")).forEach(f -> {
                try {
                    server.services().nameToIdCache().get(UUID.fromString(f.substring(0, f.length() - 4))).ifPresent(n -> names.add(n.name()));
                } catch (IllegalArgumentException ignored) {
                }
            });
        } catch (IOException e) {
            SolsMod.LOGGER.warn("Couldn't list who has joined: {}", e.toString());
        }
        return names;
    }

    private static int bold(com.mojang.brigadier.context.CommandContext<CommandSourceStack> c, boolean on) {
        Custom r = customArg(c);
        if (r == null) {
            return 0;
        }
        r.bold = on;
        return ok(c, describe(r));
    }

    private static final String FIXED = "Owner and OP can do everything, and Builder's permissions are fixed (only its game modes aren't: /solsmod-rank edit builder gamemodes). Make your own rank for other permission sets.";
    /** Everything staff need, in one go: the staff permissions and /tp. */
    static final java.util.Set<Perm> MODERATION = EnumSet.of(Perm.TELEPORT, Perm.KICK, Perm.BAN, Perm.MUTE, Perm.WARN, Perm.FREEZE, Perm.INVSEE, Perm.GALAXY_MOD);

    private static List<String> permNames() {
        List<String> names = new java.util.ArrayList<>(List.of("moderation"));
        for (Perm pm : Perm.values()) {
            names.add(pm.id);
        }
        return names;
    }

    private static int perm(com.mojang.brigadier.context.CommandContext<CommandSourceStack> c, boolean on) {
        Custom r = customArg(c);
        String typed = StringArgumentType.getString(c, "perm");
        Perm pm = Perm.byId(typed);
        java.util.Set<Perm> which = typed.equalsIgnoreCase("moderation") ? MODERATION : pm == null ? java.util.Set.of() : java.util.Set.of(pm);
        if (r == null || which.isEmpty()) {
            if (which.isEmpty()) {
                c.getSource().sendFailure(Component.literal("Permissions: " + String.join(", ", permNames())));
            }
            return 0;
        }
        if (builtin(r)) {
            c.getSource().sendFailure(Component.literal(FIXED));
            return 0;
        }
        if (on) {
            r.perms.addAll(which);
        } else {
            r.perms.removeAll(which);
        }
        return ok(c, describe(r));
    }

    /** Suggests the game modes that aren't typed yet, one after the other, and editing options as the first word. */
    private static final SuggestionProvider<CommandSourceStack> MODES = (c, b) -> {
        String typed = b.getRemaining();
        int word = Math.max(typed.lastIndexOf(' '), typed.lastIndexOf(',')) + 1;
        List<String> before = List.of(typed.substring(0, word).toLowerCase(java.util.Locale.ROOT).split("[ ,]+"));
        List<String> left = new java.util.ArrayList<>();
        for (GameType m : GameType.values()) {
            if (!before.contains(m.getName())) {
                left.add(m.getName());
            }
        }
        if (word == 0) {
            left.add("add");
            left.add("remove");
            left.add("all");
            left.add("none");
        } else if (before.contains("all") || before.contains("none")) {
            left.clear();
        } else if (before.equals(List.of("add")) || before.equals(List.of("remove"))) {
            left.add("all");
        }
        return SharedSuggestionProvider.suggest(left, b.createOffset(b.getStart() + word));
    };

    private static String modesText(Custom r) {
        String who = "[" + r.tag + "] " + r.id;
        if (!editableModes(r)) {
            return who + " can switch to every game mode";
        }
        if (!r.perms.contains(Perm.GAMEMODE)) {
            return who + " can't use /gamemode";
        }
        if (r.modes.size() == GameType.values().length) {
            return who + " can switch to every game mode";
        }
        return who + " can only switch to " + names(r.modes)
            + (r.modes.contains(GameType.SURVIVAL) ? "" : " (not back to survival: add survival if they should)");
    }

    /** /solsmod-rank edit <rank> gamemodes all|none|[add|remove] <modes>: which game modes /gamemode gives the rank. */
    private static int gamemodes(com.mojang.brigadier.context.CommandContext<CommandSourceStack> c) {
        Custom r = customArg(c);
        if (r == null) {
            return 0;
        }
        if (!editableModes(r)) {
            c.getSource().sendFailure(Component.literal("Owner and OP can always switch to every game mode"));
            return 0;
        }
        String typed = StringArgumentType.getString(c, "modes").trim().toLowerCase(java.util.Locale.ROOT);
        EnumSet<GameType> modes = EnumSet.noneOf(GameType.class);
        if (typed.equals("all")) {
            modes = EnumSet.allOf(GameType.class);
        } else if (!typed.equals("none")) {
            String[] words = typed.split("[ ,]+");
            boolean add = words.length > 0 && words[0].equals("add");
            boolean remove = words.length > 0 && words[0].equals("remove");
            for (int i = add || remove ? 1 : 0; i < words.length; i++) {
                String word = words[i];
                if (word.equals("all") && (add || remove)) {
                    modes.addAll(EnumSet.allOf(GameType.class));
                    continue;
                }
                GameType m = GameType.byName(word, null);
                if (m == null && !word.isEmpty()) {
                    c.getSource().sendFailure(Component.literal("No game mode called " + word + (add || remove ? ". Use all or any of: " : ". Use all, none or any of: ")
                        + names(EnumSet.allOf(GameType.class)) + ", e.g. /solsmod-rank edit " + r.id + " gamemodes " + (add ? "add " : remove ? "remove " : "") + "survival creative"));
                    return 0;
                }
                if (m != null) {
                    modes.add(m);
                }
            }
            if (modes.isEmpty()) {
                c.getSource().sendFailure(Component.literal("Use all, none or any of: " + names(EnumSet.allOf(GameType.class))
                    + ". To change just some, use add <modes> or remove <modes>."));
                return 0;
            }
            if (add) {
                modes.addAll(r.activeModes());
            } else if (remove) {
                EnumSet<GameType> remaining = r.activeModes();
                remaining.removeAll(modes);
                modes = remaining;
            }
        }
        r.setModes(modes);
        return ok(c, modesText(r));
    }

    /** Changes who can use a part of a command that's already there. */
    @SuppressWarnings("unchecked")
    static void require(CommandNode<CommandSourceStack> node, java.util.function.UnaryOperator<Predicate<CommandSourceStack>> change) throws ReflectiveOperationException {
        Field f = CommandNode.class.getDeclaredField("requirement");
        f.setAccessible(true);
        f.set(node, change.apply((Predicate<CommandSourceStack>) f.get(node)));
    }

    /** Builders and ranks that may can use /gamemode on themselves (not on others), for the game modes their rank has. */
    private static void builderGamemode(CommandDispatcher<CommandSourceStack> d) {
        CommandNode<CommandSourceStack> gm = d.getRoot().getChild("gamemode");
        if (gm == null) {
            return;
        }
        Predicate<CommandSourceStack> builder = s -> s.getPlayer() != null && has(s.getPlayer(), Perm.GAMEMODE);
        Predicate<CommandSourceStack> op = s -> s.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER);
        try {
            for (CommandNode<CommandSourceStack> mode : gm.getChildren()) {
                for (CommandNode<CommandSourceStack> target : mode.getChildren()) {
                    require(target, was -> was.and(op)); // others: ops only
                }
                onlyTheirModes(mode);
            }
            require(gm, was -> was.or(builder)); // last: if a limit above couldn't be set, only ops have the command
        } catch (ReflectiveOperationException | RuntimeException e) {
            SolsMod.LOGGER.warn("Couldn't let builders use /gamemode: {}", e.toString());
        }
    }

    /** Makes /gamemode's <gamemode> suggest and take only the game modes modesOf says. */
    private static void onlyTheirModes(CommandNode<CommandSourceStack> mode) throws ReflectiveOperationException {
        Field suggestions = ArgumentCommandNode.class.getDeclaredField("customSuggestions");
        suggestions.setAccessible(true);
        suggestions.set(mode, (SuggestionProvider<CommandSourceStack>) (c, b) ->
            SharedSuggestionProvider.suggest(modesOf(c.getSource()).stream().map(GameType::getName), b));
        Command<CommandSourceStack> vanilla = mode.getCommand();
        Field command = CommandNode.class.getDeclaredField("command");
        command.setAccessible(true);
        command.set(mode, (Command<CommandSourceStack>) c -> {
            EnumSet<GameType> can = modesOf(c.getSource());
            GameType wanted = GameModeArgument.getGameMode(c, mode.getName());
            if (!can.contains(wanted)) {
                c.getSource().sendFailure(Component.literal("Your rank can't switch to " + wanted.getName()
                    + (can.isEmpty() ? "" : ", only to " + names(can))));
                return 0;
            }
            return vanilla.run(c);
        });
    }

    private Ranks() {
    }
}
