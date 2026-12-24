package dev.stone.solsmod.galaxy;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/** /galaxy for players, and /solsmod-sub galaxy <name> for ops. */
public final class GalaxyCommands {
    private interface Does {
        int run(ServerPlayer p, Galaxy g, Civ c);
    }

    static void register() {
        CommandRegistrationCallback.EVENT.register((d, ctx, env) -> d.register(Commands.literal("galaxy")
            .executes(c -> here(c, (p, g, civ) -> {
                GalaxyMenu.open(p, g, false);
                return 1;
            }))
            .then(Commands.literal("map").executes(c -> here(c, (p, g, civ) -> {
                GalaxyMenu.open(p, g, true);
                return 1;
            })))
            .then(Commands.literal("friends").executes(c -> here(c, GalaxyCommands::friends)))
            .then(Commands.literal("friend").then(Commands.argument("player", StringArgumentType.word())
                .suggests((c, b) -> SharedSuggestionProvider.suggest(c.getSource().getOnlinePlayerNames(), b))
                .executes(c -> here(c, (p, g, civ) -> friend(p, g, civ, StringArgumentType.getString(c, "player"))))))
            .then(Commands.literal("rename").then(Commands.argument("name", StringArgumentType.greedyString())
                .executes(c -> here(c, (p, g, civ) -> rename(p, g, civ, StringArgumentType.getString(c, "name"))))))
            .then(Commands.literal("shield").then(Commands.literal("off").executes(c -> here(c, (p, g, civ) -> {
                if (civ.shield <= 0) {
                    Galaxy.say(p, "Your shield is already gone", ChatFormatting.GRAY);
                    return 0;
                }
                civ.shield = 0;
                g.changed();
                Galaxy.say(p, "Your shield is off for good: anyone can land on your planet now", ChatFormatting.YELLOW);
                return 1;
            }))))
            .then(Commands.literal("giveup")
                .executes(c -> here(c, (p, g, civ) -> {
                    Galaxy.say(p, "Stranded? This kills you, so you drop what you carry and wake up at home. Type /galaxy giveup confirm", ChatFormatting.YELLOW);
                    return 1;
                }))
                .then(Commands.literal("confirm").executes(c -> here(c, (p, g, civ) -> {
                    p.stopRiding();
                    p.kill(p.level());
                    return 1;
                }))))));
    }

    private static int here(CommandContext<CommandSourceStack> c, Does what) throws CommandSyntaxException {
        ServerPlayer p = c.getSource().getPlayerOrException();
        Galaxy g = Galaxy.of(p.level());
        if (g == null) {
            List<String> names = Galaxy.all().stream().map(x -> x.name).toList();
            c.getSource().sendFailure(Component.literal(names.isEmpty() ? "There's no galaxy here yet. Ops make one with /solsmod-sub create <name> galaxy"
                : "You're not in a galaxy. Join one with /solsmod-sub join " + String.join(" or ", names)));
            return 0;
        }
        Civ civ = g.civ(p);
        if (g.home(civ) == null) {
            c.getSource().sendFailure(Component.literal("Your planet is still being made, try again in a moment"));
            return 0;
        }
        return what.run(p, g, civ);
    }

    private static int friends(ServerPlayer p, Galaxy g, Civ civ) {
        List<String> names = new ArrayList<>();
        civ.friends.forEach(id -> names.add(g.civ(id) == null ? "?" : g.civ(id).name));
        Galaxy.say(p, names.isEmpty() ? "You have no friends here yet. /galaxy friend <player> lets someone through your shield and past your turrets"
            : "Friends (your shield and turrets let them through): " + String.join(", ", names), ChatFormatting.GRAY);
        return 1;
    }

    private static int friend(ServerPlayer p, Galaxy g, Civ civ, String name) {
        Civ other = g.civs().stream().filter(x -> x.name.equalsIgnoreCase(name)).findFirst().orElse(null);
        if (other == null) {
            Galaxy.say(p, name + " has never been in this galaxy", ChatFormatting.RED);
            return 0;
        }
        if (other == civ) {
            Galaxy.say(p, "That's you", ChatFormatting.RED);
            return 0;
        }
        boolean added = civ.friends.add(other.id);
        if (!added) {
            civ.friends.remove(other.id);
        }
        g.changed();
        Galaxy.say(p, added ? other.name + " can visit your planets now: your shield and turrets let them through. Same command again to undo it"
            : other.name + " isn't your friend here any more: your turrets shoot at them again", added ? ChatFormatting.GREEN : ChatFormatting.YELLOW);
        ServerPlayer them = g.online(other.id);
        if (them != null) {
            Galaxy.say(them, added ? civ.name + " lets you visit their planets" : civ.name + " doesn't let you visit any more: stay out of range of their turrets", added ? ChatFormatting.GREEN : ChatFormatting.RED);
        }
        return 1;
    }

    private static int rename(ServerPlayer p, Galaxy g, Civ civ, String name) {
        Planet here = g.planetAt(p.position());
        if (here == null || !civ.id.equals(here.owner)) {
            Galaxy.say(p, "Stand on a planet of yours to rename it", ChatFormatting.RED);
            return 0;
        }
        String clean = name.trim().replaceAll("\\s+", " ");
        if (!clean.matches("[\\p{L}\\p{N} '_-]{2,24}")) {
            Galaxy.say(p, "Use 2 to 24 letters, numbers, spaces or -", ChatFormatting.RED);
            return 0;
        }
        if (g.planets().stream().anyMatch(x -> x != here && x.name.equalsIgnoreCase(clean))) {
            Galaxy.say(p, "There's already a planet called " + clean, ChatFormatting.RED);
            return 0;
        }
        String was = here.name;
        here.name = clean;
        g.changed();
        Galaxy.say(p, was + " is called " + clean + " now", ChatFormatting.GREEN);
        return 1;
    }

    // ------------------------------------------------------------------ ops

    /** The part after /solsmod-sub. */
    public static LiteralArgumentBuilder<CommandSourceStack> ops() {
        return Commands.literal("galaxy").then(Commands.argument("name", StringArgumentType.word())
            .suggests((c, b) -> SharedSuggestionProvider.suggest(Galaxy.all().stream().map(g -> g.name), b))
            .executes(c -> op(c, g -> ""))
            .then(Commands.literal("shield").then(Commands.argument("player", StringArgumentType.word())
                .suggests((c, b) -> {
                    Galaxy g = Galaxy.named(StringArgumentType.getString(c, "name"));
                    return SharedSuggestionProvider.suggest(g == null ? List.<String>of() : g.civs().stream().map(x -> x.name).toList(), b);
                })
                .executes(c -> shield(c, -1))
                .then(Commands.literal("off").executes(c -> shield(c, 0)))
                .then(Commands.argument("minutes", IntegerArgumentType.integer(1, 10080))
                    .executes(c -> shield(c, IntegerArgumentType.getInteger(c, "minutes"))))))
            .then(Commands.literal("protection").then(Commands.argument("minutes", IntegerArgumentType.integer(0, 10080))
                .executes(c -> op(c, g -> g.protect(IntegerArgumentType.getInteger(c, "minutes"))))))
            .then(Commands.literal("offlineraids")
                .then(Commands.literal("on").executes(c -> op(c, g -> offlineRaids(g, true))))
                .then(Commands.literal("off").executes(c -> op(c, g -> offlineRaids(g, false))))));
    }

    private static String offlineRaids(Galaxy g, boolean on) {
        g.offlineRaids = on;
        g.changed();
        return "";
    }

    /** The galaxy the command names, or null (and it says so). */
    private static Galaxy named(CommandContext<CommandSourceStack> c) {
        String name = StringArgumentType.getString(c, "name");
        Galaxy g = Galaxy.named(name);
        if (g == null) {
            c.getSource().sendFailure(Component.literal("There's no galaxy called " + name + ". Make one with /solsmod-sub create " + name + " galaxy"));
        }
        return g;
    }

    /** Someone's shield: how long it lasts (minutes -1), off (0) or this many minutes of playing from now. */
    private static int shield(CommandContext<CommandSourceStack> c, int minutes) {
        Galaxy g = named(c);
        if (g == null) {
            return 0;
        }
        String who = StringArgumentType.getString(c, "player");
        Civ civ = g.civs().stream().filter(x -> x.name.equalsIgnoreCase(who)).findFirst().orElse(null);
        Planet home = civ == null ? null : g.home(civ);
        String no = civ == null ? who + " has never been in " + g.name
            : home == null ? civ.name + " has no planet right now: they get a new one, with a new shield, when they're back in " + g.name
            : minutes == 0 && civ.shield <= 0 ? civ.name + " has no shield"
            : minutes > 0 && g.invasionOf(home) != null ? home.name + " is under attack right now: try again when that's over" : null;
        if (no != null) {
            c.getSource().sendFailure(Component.literal(no));
            return 0;
        }
        if (minutes >= 0) {
            g.setShield(civ, minutes);
        }
        String text = minutes == 0 ? civ.name + "'s shield is off: anyone can land on " + home.name + " and invade it now"
            : civ.shield > 0 ? civ.name + "'s shield lasts " + Galaxy.minutes(civ.shield) + " of playing from now" : civ.name + " has no shield";
        c.getSource().sendSuccess(() -> Component.literal(text).withStyle(ChatFormatting.GOLD), false);
        return 1;
    }

    /** Changes something (and says what else there is to say about it), then shows the galaxy's settings. */
    private static int op(CommandContext<CommandSourceStack> c, java.util.function.Function<Galaxy, String> change) {
        Galaxy g = named(c);
        if (g == null) {
            return 0;
        }
        String more = change.apply(g);
        long planets = g.planets().stream().filter(p -> !p.destroyed).count();
        String text = g.name + ": " + g.civs().size() + " players, " + planets + " planets, " + g.invasions.size() + " attacks going on. New players are shielded for "
            + g.protection + " minutes of playing (protection <minutes>; for one player: shield <player> off|<minutes>)." + more + " Planets can " + (g.offlineRaids ? "also" : "not") + " be invaded while their owner is away (offlineraids on|off).";
        c.getSource().sendSuccess(() -> Component.literal(text).withStyle(ChatFormatting.GOLD), false);
        return 1;
    }

    private GalaxyCommands() {
    }
}
