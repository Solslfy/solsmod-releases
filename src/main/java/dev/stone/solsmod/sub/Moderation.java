package dev.stone.solsmod.sub;

import dev.stone.solsmod.PlayerLeaves;
import com.mojang.brigadier.Command;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.ParseResults;
import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.mojang.brigadier.tree.CommandNode;
import dev.stone.solsmod.SolsMod;
import dev.stone.solsmod.assistant.AssistantPlayer;
import dev.stone.solsmod.mixin.CommandSourceAccessor;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.message.v1.ServerMessageEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.GameProfileArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.protocol.game.ClientboundSetSubtitleTextPacket;
import net.minecraft.network.protocol.game.ClientboundSetTitleTextPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.server.players.NameAndId;
import net.minecraft.server.players.UserBanListEntry;
import net.minecraft.server.rcon.RconConsoleSource;
import net.minecraft.tags.DamageTypeTags;

/**
 * Moderation: /kick, /ban, /mute, /warn, /freeze, /invsee, their opposites, /history and /staffchat. Ops can use all of
 * it, other players what the rank the Owner made gives them (Ranks.Perm). Nobody can do any of it to someone above them:
 * see refuse(). Staff online are told what's done, and it's all in the player's /history.
 */
public final class Moderation {
    private static final Pattern NAME = Pattern.compile("[A-Za-z0-9_]{1,16}");
    private static final Pattern LENGTH = Pattern.compile("(\\d{1,6})(mo|[smhdwy])");
    private static final List<String> LENGTHS = List.of("10m", "1h", "1d", "7d", "30d");
    private static final long LONGEST = 3650L * 86_400_000L;
    /** What a muted player can't use, and the only commands of a frozen one. */
    private static final Set<String> TALK = Set.of("msg", "tell", "w", "teammsg", "tm", "me", "say", "staffchat", "sc");
    private static final Set<String> FROZEN_MAY = Set.of("msg", "tell", "w", "help");
    private static final int REASON = 200;
    private static final int PAGE = 8;
    private static final SimpleCommandExceptionType NOT_PUBLISHED = new SimpleCommandExceptionType(Component.translatable("commands.kick.singleplayer.failed"));

    /** Somebody a command is for. `typed` is what whoever typed it calls them: it never tells them more than they knew. */
    private record Who(NameAndId id, String typed) {
    }

    /** What was typed after the player: how long (0: for good) and why. */
    private record Terms(long lasts, String reason) {
    }

    // ------------------------------------------------------------------ who may do what

    /** The permission level an op needs for this: the same as the game asks for its own commands. */
    private static boolean op(CommandSourceStack s, Ranks.Perm perm) {
        return s.permissions().hasPermission(perm == Ranks.Perm.KICK || perm == Ranks.Perm.BAN ? Permissions.COMMANDS_ADMIN : Permissions.COMMANDS_GAMEMASTER);
    }

    /** By their own rank only counts for whoever really typed it: not a sign they clicked, or an /execute as them. */
    public static boolean may(CommandSourceStack s, Ranks.Perm perm) {
        if (op(s, perm)) {
            return true;
        }
        ServerPlayer p = Disguise.unknown(s) ? null : Disguise.typedBy(s);
        return p != null && Ranks.given(p, perm);
    }

    /** Anyone who can moderate somehow. */
    static boolean staff(CommandSourceStack s) {
        for (Ranks.Perm perm : Ranks.Perm.values()) {
            if (perm.staff && may(s, perm)) {
                return true;
            }
        }
        return false;
    }

    /** Why this can't be done to them, or null. The Owner and the console can do it to everyone, ops to everyone but the Owner. */
    private static String refuse(CommandSourceStack s, Who who) {
        CommandSource from = ((CommandSourceAccessor) s).solsmod$source();
        ServerPlayer by = Disguise.unknown(s) ? null : Disguise.typedBy(s);
        if (by != null && by.getUUID().equals(who.id().id())) {
            return "You can't do that to yourself";
        }
        int mine = by != null ? Ranks.of(by) == Ranks.Rank.OWNER ? 3 : s.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER) ? 2 : 1
            : from instanceof MinecraftServer || from instanceof RconConsoleSource ? 3 : 2;
        String no = null;
        if (Ranks.isOwner(who.id()) && mine < 3) {
            no = "You can't do that to the Owner";
        } else if (s.getServer().isSingleplayerOwner(who.id())) {
            no = "You can't do that to whoever's world this is"; // on LAN every guest can be an op
        } else if (mine == 1 && s.getServer().getPlayerList().isOp(who.id())) {
            no = "You can't do that to an op";
        } else if (mine == 1 && Ranks.staffLayer(who.id().id()) >= Ranks.staffLayer(by.getUUID())) {
            no = "You can't do that to staff whose rank is as high as yours";
        }
        // why would say something about who's behind a disguise
        return no != null && Disguise.nameOf(who.id().id()) != null && !Disguise.allowed(s) ? "You can't do that to " + who.typed() : no;
    }

    // ------------------------------------------------------------------ names

    /** What this viewer may know this player as. */
    static String nameFor(CommandSourceStack viewer, ServerPlayer p) {
        return nameFor(viewer, p.getUUID(), p.getGameProfile().name());
    }

    private static String nameFor(CommandSourceStack viewer, UUID id, String name) {
        String disguise = Disguise.nameOf(id);
        return disguise == null || Disguise.allowed(viewer) ? name : disguise;
    }

    /**
     * The same for whoever did something: always how they showed when they did it. Going by now would tell who is vanished
     * now, or put an old disguise and a real name next to each other.
     */
    private static String staffName(CommandSourceStack viewer, ModRecords.By by) {
        ServerPlayer me = viewer.getPlayer();
        if (me != null && me.getUUID().equals(by.id())) {
            return by.name();
        }
        if (by.vanished() && !Vanish.allowed(viewer)) {
            return "Staff";
        }
        return by.disguise() == null || Disguise.allowed(viewer) ? by.name() : by.disguise();
    }

    private static ModRecords.By by(CommandSourceStack s) {
        ServerPlayer p = Disguise.unknown(s) ? null : Disguise.typedBy(s);
        return p == null ? new ModRecords.By(null, "Server", null, false)
            : new ModRecords.By(p.getUUID(), p.getGameProfile().name(), Disguise.nameOf(p), Vanish.is(p));
    }

    // ------------------------------------------------------------------ what was typed

    /**
     * Who the command is for, online or not. A disguise's name is somebody else's account (Disguise.isOnlyDisguise): whoever
     * may look up the real name has to use that, and staff who can't mean the player they see.
     */
    private static List<Who> accounts(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        CommandSourceStack s = c.getSource();
        String typed = c.getNodes().stream().filter(n -> n.getNode().getName().equals("targets")).map(n -> n.getRange().get(c.getInput())).findFirst().orElse("");
        if (!NAME.matcher(typed).matches()) {
            return GameProfileArgument.getGameProfiles(c, "targets").stream().map(id -> new Who(id, id.name())).toList();
        }
        if (Disguise.allowed(s) || Disguise.onlyRealNames(s)) {
            if (Disguise.isOnlyDisguise(s.getServer(), typed)) {
                throw Disguise.ONLY_DISGUISE.create(Disguise.disguiseSpelling(s.getServer(), typed));
            }
            ServerPlayer p = Disguise.find(s, typed);
            if (p != null && !typed.equalsIgnoreCase(p.getGameProfile().name())) {
                s.sendSuccess(() -> Component.literal("This is about the account " + typed + ". The " + Disguise.disguiseSpelling(s.getServer(), typed) + " online is somebody's disguise: /realname shows who").withStyle(ChatFormatting.GRAY), false);
            }
        } else {
            ServerPlayer p = Disguise.find(s, typed);
            if (p != null) {
                return List.of(new Who(p.nameAndId(), Disguise.shownName(p))); // who they see, also when someone who's offline is really called that
            }
        }
        // someone they did something to before who has left since: they only know them by their disguise
        if (!Disguise.allowed(s) && !Disguise.onlyRealNames(s) && s.getServer().getPlayerList().getPlayerByName(typed) == null) {
            for (var e : ModRecords.all().entrySet()) {
                if (typed.equalsIgnoreCase(Disguise.nameOf(e.getKey())) && s.getServer().getPlayerList().getPlayer(e.getKey()) == null) {
                    return List.of(new Who(new NameAndId(e.getKey(), e.getValue().name), Disguise.nameOf(e.getKey())));
                }
            }
        }
        NameAndId id = Ranks.account(s, typed);
        return id == null ? List.of() : List.of(new Who(id, id.name()));
    }

    /** The players online the command is for. */
    private static List<Who> online(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        List<Who> found = EntityArgument.getPlayers(c, "targets").stream().filter(p -> !Vanish.hiddenFrom(c.getSource(), p))
            .map(p -> new Who(p.nameAndId(), nameFor(c.getSource(), p))).toList();
        if (found.isEmpty()) {
            throw EntityArgument.NO_PLAYERS_FOUND.create(); // as if they aren't here
        }
        return found;
    }

    private static String text(CommandContext<CommandSourceStack> c) {
        try {
            String t = StringArgumentType.getString(c, "text").trim();
            return t.length() > REASON ? t.substring(0, REASON) : t;
        } catch (IllegalArgumentException e) {
            return ""; // nothing typed after the player
        }
    }

    /** "7d griefing", "1d12h", "griefing" or nothing. Null (and it says why) when the length makes no sense. */
    private static Terms terms(CommandContext<CommandSourceStack> c, boolean needsLength) {
        String t = text(c);
        String word = t.split(" ", 2)[0];
        String rest = t.substring(word.length()).trim();
        String first = word.toLowerCase(Locale.ROOT);
        if (!needsLength && Set.of("permanent", "perm", "forever").contains(first)) {
            return new Terms(0, rest);
        }
        long lasts = length(first);
        if (lasts > LONGEST) {
            c.getSource().sendFailure(Component.literal("That's too long: 10y is the most. " + (needsLength ? "Use /ban without a time" : "Leave the time out") + " for good."));
            return null;
        }
        if (lasts > 0) {
            return new Terms(lasts, rest);
        }
        // "/ban Bob 7 griefing" shouldn't quietly be for good
        if (needsLength || lasts == 0 || first.matches("\\d+") && by(c.getSource()).id() != null) {
            c.getSource().sendFailure(Component.literal("How long? Use a time like 30m, 2h, 7d or 1mo, then the reason"));
            return null;
        }
        return new Terms(0, t);
    }

    /** Milliseconds, or -1 when it isn't a length. */
    static long length(String t) {
        Matcher m = LENGTH.matcher(t);
        long total = 0;
        int at = 0;
        while (m.find() && m.start() == at) {
            total += Long.parseLong(m.group(1)) * switch (m.group(2)) {
                case "s" -> 1000L;
                case "m" -> 60_000L;
                case "h" -> 3_600_000L;
                case "d" -> 86_400_000L;
                case "w" -> 7 * 86_400_000L;
                case "mo" -> 30 * 86_400_000L;
                default -> 365 * 86_400_000L;
            };
            at = m.end();
        }
        return at == 0 || at != t.length() ? -1 : total;
    }

    /** "7d", "1d 12h", "9m 58s": the two biggest parts. */
    static String say(long ms) {
        long s = Math.max(1, (ms + 999) / 1000);
        long[] parts = {s / 86400, s / 3600 % 24, s / 60 % 60, s % 60};
        String[] units = {"d", "h", "m", "s"};
        StringBuilder b = new StringBuilder();
        for (int i = 0, n = 0; i < 4 && n < 2; i++) {
            if (parts[i] > 0) {
                b.append(b.isEmpty() ? "" : " ").append(parts[i]).append(units[i]);
            }
            n += b.isEmpty() ? 0 : 1;
        }
        return b.toString();
    }

    private static String forHowLong(long lasts) {
        return lasts == 0 ? "" : " for " + say(lasts);
    }

    private static String why(String reason) {
        return reason.isEmpty() ? "" : ": " + reason;
    }

    // ------------------------------------------------------------------ telling people

    /** Keeps it in their history, and tells whoever did it and the other staff. "Muted" + " for 10m: spam". */
    private static void done(CommandSourceStack s, Who who, String what, long lasts, String reason) {
        String rest = forHowLong(lasts) + why(reason);
        ModRecords.By by = by(s);
        ModRecords.of(who.id()).add(new ModRecords.Entry(what, by, System.currentTimeMillis(), lasts, reason));
        ModRecords.save();
        s.sendSuccess(() -> Component.literal(what.substring(0, 1).toUpperCase(Locale.ROOT) + what.substring(1) + " " + who.typed() + rest).withStyle(ChatFormatting.GREEN), false);
        SolsMod.LOGGER.info("[Staff] {} {} {}{}", by.name(), what, who.id().name(), rest);
        tellStaff(s, by.id(), who.id().id(), v -> staffName(v, by) + " " + what + " " + nameFor(v, who.id().id(), who.id().name()) + rest);
    }

    private interface ForViewer {
        String text(CommandSourceStack viewer);
    }

    /** Tells the staff online something about a player, except those who may not know that this player is here. */
    private static void tellStaff(CommandSourceStack s, UUID except, UUID about, ForViewer text) {
        for (ServerPlayer p : s.getServer().getPlayerList().getPlayers()) {
            CommandSourceStack viewer = p.createCommandSourceStack();
            if (!p.getUUID().equals(except) && staff(viewer) && (!Vanish.is(about) || Vanish.allowed(viewer))) {
                p.sendSystemMessage(Component.literal("[Staff] ").withStyle(ChatFormatting.AQUA).append(Component.literal(text.text(viewer)).withStyle(ChatFormatting.GRAY)));
            }
        }
    }

    private static void tell(ServerPlayer p, String text, ChatFormatting color) {
        p.sendSystemMessage(Component.literal(text).withStyle(color));
    }

    private static ServerPlayer player(MinecraftServer server, Who who) {
        return server.getPlayerList().getPlayer(who.id().id());
    }

    // ------------------------------------------------------------------ the commands

    private interface Act {
        /** False when nothing was done, and it said why. */
        boolean on(Who who) throws CommandSyntaxException;
    }

    /** Does it to everyone the command is for who it may be done to. */
    private static int each(CommandSourceStack s, List<Who> all, Act act) throws CommandSyntaxException {
        int n = 0;
        for (Who who : all) {
            String no = refuse(s, who);
            if (no != null) {
                s.sendFailure(Component.literal(no + (all.size() > 1 ? " (" + who.typed() + ")" : "")));
            } else if (act.on(who)) {
                n++;
            }
        }
        if (n > 0) {
            ModRecords.save();
        }
        return n;
    }

    private static boolean no(CommandSourceStack s, String text) {
        s.sendFailure(Component.literal(text));
        return false;
    }

    private static int kick(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        CommandSourceStack s = c.getSource();
        if (!s.getServer().isPublished()) {
            throw NOT_PUBLISHED.create();
        }
        String reason = text(c);
        return each(s, online(c), who -> {
            ServerPlayer p = player(s.getServer(), who);
            if (p == null || s.getServer().isSingleplayerOwner(who.id())) {
                return no(s, "The owner of a LAN game can't be kicked");
            }
            p.connection.disconnect(reason.isEmpty() ? Component.translatable("multiplayer.disconnect.kicked") : Component.literal("You were kicked: " + reason));
            if (p instanceof AssistantPlayer) {
                s.sendSuccess(() -> Component.literal("Kicked " + who.typed()).withStyle(ChatFormatting.GREEN), false);
            } else {
                done(s, who, "kicked", 0, reason);
            }
            return true;
        });
    }

    private static int ban(CommandContext<CommandSourceStack> c, boolean needsLength) throws CommandSyntaxException {
        CommandSourceStack s = c.getSource();
        Terms t = terms(c, needsLength);
        if (t == null) {
            return 0;
        }
        return each(s, accounts(c), who -> {
            // on someone who's banned already it changes how long and why
            Date until = t.lasts() == 0 ? null : new Date(System.currentTimeMillis() + t.lasts());
            s.getServer().getPlayerList().getBans().add(new UserBanListEntry(who.id(), null, by(s).name(), until, t.reason().isEmpty() ? null : t.reason()));
            done(s, who, "banned", t.lasts(), t.reason());
            ServerPlayer p = player(s.getServer(), who);
            if (p != null) {
                p.connection.disconnect(Component.literal("You're banned from this server" + forHowLong(t.lasts()) + why(t.reason())));
            }
            return true;
        });
    }

    private static int unban(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        CommandSourceStack s = c.getSource();
        return each(s, accounts(c), who -> {
            if (!s.getServer().getPlayerList().getBans().isBanned(who.id())) {
                return no(s, who.typed() + " isn't banned from the server" + (s.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER)
                    ? " (a death ban from a sub server is lifted with /solsmod-sub unban)" : ""));
            }
            s.getServer().getPlayerList().getBans().remove(who.id());
            done(s, who, "unbanned", 0, "");
            return true;
        });
    }

    private static int mute(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        CommandSourceStack s = c.getSource();
        Terms t = terms(c, false);
        if (t == null) {
            return 0;
        }
        return each(s, accounts(c), who -> {
            ModRecords.Person r = ModRecords.of(who.id());
            r.mutedUntil = t.lasts() == 0 ? 0 : System.currentTimeMillis() + t.lasts();
            r.muteReason = t.reason();
            r.muted = true;
            done(s, who, "muted", t.lasts(), t.reason());
            ServerPlayer p = player(s.getServer(), who);
            if (p != null) {
                tell(p, "You were muted" + forHowLong(t.lasts()) + why(t.reason()), ChatFormatting.RED);
            }
            return true;
        });
    }

    private static int unmute(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        CommandSourceStack s = c.getSource();
        return each(s, accounts(c), who -> {
            if (muted(who.id().id()) == null) {
                return no(s, who.typed() + " isn't muted");
            }
            ModRecords.of(who.id()).muted = false;
            done(s, who, "unmuted", 0, "");
            ServerPlayer p = player(s.getServer(), who);
            if (p != null) {
                tell(p, "You can talk again", ChatFormatting.GREEN);
            }
            return true;
        });
    }

    private static int warn(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        CommandSourceStack s = c.getSource();
        String reason = text(c);
        if (reason.isEmpty()) {
            s.sendFailure(Component.literal("Say what the warning is for: /warn <player> <reason>"));
            return 0;
        }
        return each(s, accounts(c), who -> {
            done(s, who, "warned", 0, reason);
            ServerPlayer p = player(s.getServer(), who);
            if (p != null) {
                showWarning(p, reason);
            } else {
                ModRecords.of(who.id()).unseen++;
            }
            long n = ModRecords.of(who.id()).count("warned");
            s.sendSuccess(() -> Component.literal(who.typed() + " has " + n + (n == 1 ? " warning" : " warnings") + " now").withStyle(ChatFormatting.GRAY), false);
            return true;
        });
    }

    private static void showWarning(ServerPlayer p, String reason) {
        tell(p, "Staff warned you: " + reason, ChatFormatting.RED);
        p.connection.send(new ClientboundSetSubtitleTextPacket(Component.literal(reason).withStyle(ChatFormatting.YELLOW)));
        p.connection.send(new ClientboundSetTitleTextPacket(Component.literal("Warning").withStyle(ChatFormatting.RED)));
    }

    private static int unwarn(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        CommandSourceStack s = c.getSource();
        return each(s, accounts(c), who -> {
            ModRecords.Person r = ModRecords.get(who.id().id());
            if (r == null || r.count("warned") == 0) {
                return no(s, who.typed() + " has no warnings");
            }
            int last = r.history.size() - 1;
            while (!r.history.get(last).what().equals("warned")) {
                last--;
            }
            String reason = r.history.remove(last).reason();
            r.unseen = Math.max(0, r.unseen - 1); // the newest ones are the unseen ones
            long n = r.count("warned");
            s.sendSuccess(() -> Component.literal("Took back " + who.typed() + "'s last warning (" + reason + "). They have " + n + " now").withStyle(ChatFormatting.GREEN), false);
            SolsMod.LOGGER.info("[Staff] {} took back {}'s warning: {}", by(s).name(), who.id().name(), reason);
            tellStaff(s, by(s).id(), who.id().id(), v -> staffName(v, by(s)) + " took back " + nameFor(v, who.id().id(), who.id().name()) + "'s warning: " + reason);
            return true;
        });
    }

    private static int freeze(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        CommandSourceStack s = c.getSource();
        String reason = text(c);
        return each(s, online(c), who -> {
            ServerPlayer p = player(s.getServer(), who);
            if (p == null || p instanceof AssistantPlayer) {
                return no(s, who.typed() + " can't be frozen");
            }
            if (Freeze.is(p)) {
                return no(s, who.typed() + " is already frozen. /unfreeze " + who.typed() + " lets them go");
            }
            ModRecords.of(who.id()).frozen = true;
            Freeze.start(p);
            done(s, who, "froze", 0, reason);
            tell(p, "You're frozen" + why(reason) + ". Stay here, staff want to talk to you. You can still chat.", ChatFormatting.AQUA);
            return true;
        });
    }

    private static int unfreeze(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        CommandSourceStack s = c.getSource();
        return each(s, accounts(c), who -> {
            ModRecords.Person r = ModRecords.get(who.id().id());
            if (r == null || !r.frozen) {
                return no(s, who.typed() + " isn't frozen");
            }
            r.frozen = false;
            done(s, who, "unfroze", 0, "");
            ServerPlayer p = player(s.getServer(), who);
            if (p != null) {
                Freeze.stop(p);
                tell(p, "You can move again", ChatFormatting.GREEN);
            }
            return true;
        });
    }

    private static int invsee(CommandContext<CommandSourceStack> c, boolean ender) throws CommandSyntaxException {
        CommandSourceStack s = c.getSource();
        ServerPlayer me = s.getPlayerOrException();
        ServerPlayer p = EntityArgument.getPlayer(c, "target");
        if (Vanish.hiddenFrom(s, p)) {
            throw EntityArgument.NO_PLAYERS_FOUND.create();
        }
        String no = refuse(s, new Who(p.nameAndId(), nameFor(s, p)));
        if (no != null) {
            s.sendFailure(Component.literal(no));
            return 0;
        }
        InvSee.open(me, p, ender);
        return 1;
    }

    private static int history(CommandContext<CommandSourceStack> c, int page) throws CommandSyntaxException {
        CommandSourceStack s = c.getSource();
        List<Who> all = accounts(c);
        for (Who who : all) {
            history(s, who, page);
        }
        return all.size();
    }

    private static void history(CommandSourceStack s, Who who, int page) {
        long now = System.currentTimeMillis();
        ModRecords.Person r = ModRecords.get(who.id().id());
        List<String> is = new ArrayList<>();
        UserBanListEntry ban = s.getServer().getPlayerList().getBans().get(who.id());
        if (ban != null && !ban.hasExpired()) {
            is.add("banned" + (ban.getExpires() == null ? "" : " for " + say(ban.getExpires().getTime() - now) + " more"));
        }
        ModRecords.Person muted = muted(who.id().id());
        if (muted != null) {
            is.add("muted" + (muted.mutedUntil == 0 ? "" : " for " + say(muted.mutedUntil - now) + " more"));
        }
        if (r != null && r.frozen) {
            is.add("frozen");
        }
        long warnings = r == null ? 0 : r.count("warned");
        is.add(warnings == 0 ? "no warnings" : warnings + (warnings == 1 ? " warning" : " warnings"));
        MutableComponent text = Component.literal(who.typed()).withStyle(ChatFormatting.GOLD).append(Component.literal(": " + String.join(", ", is)).withStyle(ChatFormatting.YELLOW));
        int size = r == null ? 0 : r.history.size();
        int pages = Math.max(1, (size + PAGE - 1) / PAGE);
        int shown = Math.min(page, pages);
        for (int i = (shown - 1) * PAGE; i < Math.min(size, shown * PAGE); i++) {
            ModRecords.Entry e = r.history.get(size - 1 - i); // newest first
            text.append(Component.literal("\n " + say(now - e.at()) + " ago: " + e.what() + forHowLong(e.lasts()) + " by " + staffName(s, e.by()) + why(e.reason()))
                .withStyle(ChatFormatting.GRAY));
        }
        if (size == 0) {
            text.append(Component.literal("\n Nothing in their history").withStyle(ChatFormatting.GRAY));
        } else if (pages > 1) {
            text.append(Component.literal("\n Page " + shown + " of " + pages + (shown < pages ? ": /history " + who.typed() + " " + (shown + 1) + " for older" : "")).withStyle(ChatFormatting.DARK_GRAY));
        }
        s.sendSuccess(() -> text, false);
    }

    // A connection survives respawns and world changes, but not reconnects.
    private static final Set<ServerGamePacketListenerImpl> STAFF_CHAT = new HashSet<>();

    private static int toggleStaffChat(CommandContext<CommandSourceStack> c) {
        CommandSourceStack s = c.getSource();
        ServerPlayer p = s.getPlayer();
        if (p == null || ((CommandSourceAccessor) s).solsmod$source() != p.commandSource()) {
            s.sendFailure(Component.literal("Type /sc yourself in game to toggle staff chat"));
            return 0;
        }
        if (STAFF_CHAT.remove(p.connection)) {
            tell(p, "Staff chat off. Your messages are public again", ChatFormatting.GOLD);
        } else {
            STAFF_CHAT.add(p.connection);
            tell(p, "Staff chat on. Only staff see your chat until you type /sc again or reconnect", ChatFormatting.GREEN);
        }
        return 1;
    }

    private static boolean allowPublicChat(ServerPlayer p, String text) {
        if (!STAFF_CHAT.contains(p.connection)) {
            return Vanish.mayTalk(p) && mayTalk(p);
        }
        CommandSourceStack s = p.createCommandSourceStack();
        if (!staff(s)) {
            STAFF_CHAT.remove(p.connection);
            tell(p, "Not sent. You no longer have staff access. Your next message will be public", ChatFormatting.RED);
        } else if (mayTalk(p)) {
            staffChat(s, text);
        }
        return false;
    }

    private static int staffChat(CommandSourceStack s, String text) {
        ModRecords.By by = by(s);
        ServerPlayer from = by.id() == null ? null : s.getServer().getPlayerList().getPlayer(by.id());
        int got = 0;
        int missed = 0;
        for (ServerPlayer p : s.getServer().getPlayerList().getPlayers()) {
            CommandSourceStack viewer = p.createCommandSourceStack();
            if (!staff(viewer)) {
                continue;
            }
            if (from != null && Vanish.hiddenFrom(viewer, from)) {
                missed++;
                continue;
            }
            Component name = Component.literal(staffName(viewer, by));
            // the real name comes with the real rank, a disguise only with what everyone sees
            Component ranked = from == null ? null : name.getString().equals(by.name()) ? Ranks.decorateReal(from, name) : Ranks.decorate(from, name);
            p.sendSystemMessage(Component.literal("[Staff] ").withStyle(ChatFormatting.AQUA)
                .append(ranked == null ? name.copy().withStyle(ChatFormatting.WHITE) : ranked)
                .append(Component.literal(": ").withStyle(ChatFormatting.WHITE))
                .append(Component.literal(text).withStyle(ChatFormatting.AQUA)));
            got += p == from ? 0 : 1;
        }
        SolsMod.LOGGER.info("[Staff chat] {}: {}", by.name(), text);
        if (missed > 0) {
            int n = missed;
            s.sendSuccess(() -> Component.literal(n + " staff didn't get that: you're vanished, and they don't know you're here").withStyle(ChatFormatting.GRAY), false);
        } else if (got == 0) {
            s.sendSuccess(() -> Component.literal("No other staff are online right now").withStyle(ChatFormatting.GRAY), false);
        }
        return got;
    }

    // ------------------------------------------------------------------ mutes, and what muted and frozen players may do

    /** Their record while they're muted, else null. One that ran out ends here. */
    private static ModRecords.Person muted(UUID id) {
        ModRecords.Person r = ModRecords.get(id);
        return r != null && r.muted && (r.mutedUntil == 0 || System.currentTimeMillis() < r.mutedUntil) ? r : null;
    }

    private static boolean mayTalk(ServerPlayer p) {
        ModRecords.Person r = p == null ? null : muted(p.getUUID());
        if (r == null) {
            return true;
        }
        tell(p, "Not sent: you're muted" + (r.mutedUntil == 0 ? "" : " for " + say(r.mutedUntil - System.currentTimeMillis()) + " more") + why(r.muteReason), ChatFormatting.RED);
        return false;
    }

    /** For every command that's typed. */
    public static boolean mayRun(ParseResults<CommandSourceStack> command) {
        CommandSourceStack s = command.getContext().getSource();
        ServerPlayer p = s.getServer() == null ? null : Disguise.typedBy(s);
        if (p == null || ModRecords.get(p.getUUID()) == null) {
            return true;
        }
        var nodes = command.getContext().getNodes();
        String name = nodes.isEmpty() ? "" : nodes.getFirst().getNode().getName();
        if (Freeze.is(p) && !FROZEN_MAY.contains(name)) {
            tell(p, "You're frozen: you can only chat until staff let you go", ChatFormatting.RED);
            return false;
        }
        return !TALK.contains(name) || mayTalk(p);
    }

    private static void joined(ServerPlayer p) {
        ModRecords.Person r = ModRecords.get(p.getUUID());
        if (r == null) {
            return;
        }
        if (muted(p.getUUID()) != null) {
            tell(p, "You're muted" + (r.mutedUntil == 0 ? "" : " for " + say(r.mutedUntil - System.currentTimeMillis()) + " more") + why(r.muteReason), ChatFormatting.RED);
        }
        if (r.frozen) {
            tell(p, "You're still frozen. Stay here, staff want to talk to you. You can still chat.", ChatFormatting.AQUA);
            tellStaff(p.level().getServer().createCommandSourceStack(), p.getUUID(), p.getUUID(), v -> nameFor(v, p) + " is frozen and came back");
        }
        if (r.unseen > 0) {
            List<ModRecords.Entry> warnings = r.history.stream().filter(e -> e.what().equals("warned")).toList();
            for (ModRecords.Entry e : warnings.subList(Math.max(0, warnings.size() - r.unseen), warnings.size())) {
                showWarning(p, e.reason());
            }
            r.unseen = 0;
            ModRecords.save();
        }
    }

    private static void tick(MinecraftServer server) {
        for (ServerPlayer p : List.copyOf(server.getPlayerList().getPlayers())) {
            ModRecords.Person r = ModRecords.get(p.getUUID());
            if (r == null) {
                continue;
            }
            if (r.frozen) {
                Freeze.keep(p);
            }
            if (r.muted && muted(p.getUUID()) == null) {
                r.muted = false;
                ModRecords.save();
                tell(p, "You can talk again", ChatFormatting.GREEN);
            }
        }
    }

    // ------------------------------------------------------------------ setting it up

    public static void register() {
        ServerLifecycleEvents.SERVER_STARTING.register(ModRecords::load);
        CommandRegistrationCallback.EVENT.register((d, ctx, env) -> commands(d, env.includeDedicated));
        CommandRegistrationCallback.EVENT.register(Ranks.LATE, (d, ctx, env) -> teleport(d));
        ServerPlayConnectionEvents.JOIN.register((handler, sender, s) -> joined(handler.getPlayer()));
        PlayerLeaves.EVENT.register((handler, s) -> {
            STAFF_CHAT.remove(handler);
            ServerPlayer p = handler.getPlayer();
            if (Freeze.is(p) && s.isRunning() && !s.getPlayerList().getBans().isBanned(p.nameAndId())) {
                tellStaff(s.createCommandSourceStack(), p.getUUID(), p.getUUID(), v -> nameFor(v, p) + " left while frozen. They're still frozen when they come back");
            }
        });
        ServerTickEvents.END_SERVER_TICK.register(Moderation::tick);
        ServerMessageEvents.ALLOW_CHAT_MESSAGE.register((message, p, type) -> allowPublicChat(p, message.signedContent()));
        // /execute run say: the command itself is checked in mayRun
        ServerMessageEvents.ALLOW_COMMAND_MESSAGE.register((message, source, type) -> mayTalk(Disguise.typedBy(source)));
        // they can't run or fight back, so nothing hurts them (falling out of the world still does)
        ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) ->
            !(entity instanceof ServerPlayer p) || !Freeze.is(p) || source.is(DamageTypeTags.BYPASSES_INVULNERABILITY));
    }

    private static final SuggestionProvider<CommandSourceStack> EVERYONE = (c, b) -> {
        TreeSet<String> names = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        names.addAll(Disguise.shownNames(c.getSource()));
        names.addAll(Ranks.knownNames());
        return SharedSuggestionProvider.suggest(names, b);
    };
    private static final SuggestionProvider<CommandSourceStack> ONLINE = (c, b) -> SharedSuggestionProvider.suggest(Disguise.shownNames(c.getSource()), b);
    private static final SuggestionProvider<CommandSourceStack> TIMES = (c, b) -> SharedSuggestionProvider.suggest(LENGTHS, b);

    /** The names of everyone whose record says so. */
    private static SuggestionProvider<CommandSourceStack> those(java.util.function.BiPredicate<UUID, ModRecords.Person> which) {
        return (c, b) -> SharedSuggestionProvider.suggest(ModRecords.all().entrySet().stream().filter(e -> which.test(e.getKey(), e.getValue()))
            .map(e -> nameFor(c.getSource(), e.getKey(), e.getValue().name)), b);
    }

    /** /name <targets> [text] */
    private static void add(CommandDispatcher<CommandSourceStack> d, String name, Ranks.Perm perm, ArgumentType<?> targets,
        SuggestionProvider<CommandSourceStack> who, SuggestionProvider<CommandSourceStack> after, Command<CommandSourceStack> run) {
        var target = Commands.argument("targets", targets).suggests(who).executes(run);
        if (after != null) {
            target.then(Commands.argument("text", StringArgumentType.greedyString()).suggests(after).executes(run));
        }
        d.register(Commands.literal(name).requires(s -> perm == null ? staff(s) : may(s, perm)).then(target));
    }

    private static void commands(CommandDispatcher<CommandSourceStack> d, boolean dedicated) {
        SuggestionProvider<CommandSourceStack> nothing = (c, b) -> b.buildFuture();
        add(d, "kick", Ranks.Perm.KICK, EntityArgument.players(), ONLINE, nothing, Moderation::kick);
        if (dedicated) { // a singleplayer world has no ban list
            add(d, "ban", Ranks.Perm.BAN, GameProfileArgument.gameProfile(), EVERYONE, TIMES, c -> ban(c, false));
            add(d, "tempban", Ranks.Perm.BAN, GameProfileArgument.gameProfile(), EVERYONE, TIMES, c -> ban(c, true));
            SuggestionProvider<CommandSourceStack> banned = (c, b) -> SharedSuggestionProvider.suggest(c.getSource().getServer().getPlayerList().getBans().getEntries()
                .stream().map(UserBanListEntry::getUser).filter(java.util.Objects::nonNull).map(who -> nameFor(c.getSource(), who.id(), who.name())), b);
            add(d, "unban", Ranks.Perm.BAN, GameProfileArgument.gameProfile(), banned, null, Moderation::unban);
            add(d, "pardon", Ranks.Perm.BAN, GameProfileArgument.gameProfile(), banned, null, Moderation::unban);
        }
        add(d, "mute", Ranks.Perm.MUTE, GameProfileArgument.gameProfile(), EVERYONE, TIMES, Moderation::mute);
        add(d, "unmute", Ranks.Perm.MUTE, GameProfileArgument.gameProfile(), those((id, r) -> muted(id) != null), null, Moderation::unmute);
        add(d, "warn", Ranks.Perm.WARN, GameProfileArgument.gameProfile(), EVERYONE, nothing, Moderation::warn);
        add(d, "unwarn", Ranks.Perm.WARN, GameProfileArgument.gameProfile(), those((id, r) -> r.count("warned") > 0), null, Moderation::unwarn);
        add(d, "freeze", Ranks.Perm.FREEZE, EntityArgument.players(), ONLINE, nothing, Moderation::freeze);
        add(d, "unfreeze", Ranks.Perm.FREEZE, GameProfileArgument.gameProfile(), those((id, r) -> r.frozen), null, Moderation::unfreeze);
        d.register(Commands.literal("history").requires(Moderation::staff)
            .then(Commands.argument("targets", GameProfileArgument.gameProfile()).suggests(EVERYONE).executes(c -> history(c, 1))
                .then(Commands.argument("page", IntegerArgumentType.integer(1)).executes(c -> history(c, IntegerArgumentType.getInteger(c, "page"))))));
        d.register(Commands.literal("invsee").requires(s -> may(s, Ranks.Perm.INVSEE))
            .then(Commands.argument("target", EntityArgument.player()).suggests(ONLINE).executes(c -> invsee(c, false))
                .then(Commands.literal("enderchest").executes(c -> invsee(c, true)))));
        for (String name : List.of("staffchat", "sc")) {
            d.register(Commands.literal(name).requires(Moderation::staff)
                .executes(Moderation::toggleStaffChat)
                .then(Commands.argument("message", StringArgumentType.greedyString())
                    .executes(c -> staffChat(c.getSource(), StringArgumentType.getString(c, "message").trim()))));
        }
    }

    /** The game's own /tp <player>, for ranks that have it: only themselves, only to a player, and not into a sub server that's closed to them. */
    private static void teleport(CommandDispatcher<CommandSourceStack> d) {
        CommandNode<CommandSourceStack> tp = d.getRoot().getChild("teleport");
        CommandNode<CommandSourceStack> alias = d.getRoot().getChild("tp");
        CommandNode<CommandSourceStack> to = tp == null ? null : tp.getChild("destination");
        if (to == null || to.getCommand() == null || alias == null) {
            SolsMod.LOGGER.warn("Couldn't let ranks use /tp");
            return;
        }
        try {
            Command<CommandSourceStack> real = to.getCommand();
            for (CommandNode<CommandSourceStack> child : tp.getChildren()) {
                if (child != to) {
                    Ranks.require(child, was -> was.and(s -> op(s, Ranks.Perm.TELEPORT)));
                }
            }
            // adding a part that's already there only replaces what it runs
            tp.addChild(to.createBuilder().executes(c -> {
                CommandSourceStack s = c.getSource();
                ServerPlayer me = s.getPlayer();
                if (op(s, Ranks.Perm.TELEPORT) || me == null) {
                    return real.run(c);
                }
                var found = EntityArgument.getEntity(c, "destination");
                if (Vanish.hiddenFrom(s, found)) {
                    throw EntityArgument.NO_ENTITIES_FOUND.create();
                }
                if (!(found instanceof ServerPlayer p)) {
                    s.sendFailure(Component.literal("You can only teleport to players"));
                    return 0;
                }
                String no = SubServers.closedTo(me, SubServers.groupOf(p.level()));
                if (no != null) {
                    s.sendFailure(Component.literal(no));
                    return 0;
                }
                SubServers.Spot before = SubServers.here(me);
                int done = real.run(c);
                if (done > 0) {
                    Teleports.rememberBack(me, before);
                }
                return done;
            }).build());
            // last: if a limit above couldn't be set, only ops have the command
            Ranks.require(tp, was -> was.or(s -> may(s, Ranks.Perm.TELEPORT)));
            Ranks.require(alias, was -> was.or(s -> may(s, Ranks.Perm.TELEPORT)));
        } catch (ReflectiveOperationException | RuntimeException e) {
            SolsMod.LOGGER.warn("Couldn't let ranks use /tp: {}", e.toString());
        }
    }

    private Moderation() {
    }
}
