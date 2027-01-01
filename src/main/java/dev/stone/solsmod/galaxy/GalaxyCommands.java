package dev.stone.solsmod.galaxy;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import dev.stone.solsmod.sub.Disguise;
import dev.stone.solsmod.sub.Moderation;
import dev.stone.solsmod.sub.Ranks;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/** (c) Solslfy, bot.solslfy.dev (see LICENSE-GALAXY.md). /galaxy for players, and /solsmod-sub galaxy <name> for ops. */
public final class GalaxyCommands {
    private interface Does {
        int run(ServerPlayer p, Galaxy g, Civ c);
    }

    static void register() {
        CommandRegistrationCallback.EVENT.register((d, ctx, env) -> d.register(Commands.literal("galaxy")
            .executes(c -> here(c, (p, g, civ) -> {
                GalaxyMenu.open(p, g, GalaxyMenu.Page.MAIN);
                return 1;
            }))
            .then(Commands.literal("map").executes(c -> here(c, (p, g, civ) -> {
                GalaxyMenu.open(p, g, GalaxyMenu.Page.MAP);
                return 1;
            })))
            .then(Commands.literal("station").executes(c -> here(c, Orbital::course)))
            .then(Commands.literal("kits").executes(c -> here(c, (p, g, civ) -> {
                Kit.open(p, g);
                return 1;
            })))
            .then(Commands.literal("armor").executes(c -> here(c, (p, g, civ) -> {
                Suit.open(p);
                return 1;
            })))
            .then(Commands.literal("visitors").executes(c -> here(c, (p, g, civ) -> {
                GalaxyMenu.open(p, g, GalaxyMenu.Page.VISITORS);
                return 1;
            })))
            .then(Commands.literal("aliens").executes(c -> here(c, (p, g, civ) -> {
                AliensMenu.open(p, g, null);
                return 1;
            })))
            .then(Commands.literal("empire").executes(c -> here(c, (p, g, civ) -> {
                EmpireMenu.open(p, g);
                return 1;
            })))
            .then(vassal())
            .then(Commands.literal("mod").requires(s -> Moderation.may(s, Ranks.Perm.GALAXY_MOD)).executes(c -> here(c, (p, g, civ) -> {
                GalaxyMenu.open(p, g, GalaxyMenu.Page.MOD);
                return 1;
            })))
            .then(Commands.literal("open")
                .then(Commands.literal("on").executes(c -> here(c, (p, g, civ) -> open(p, g, civ, true))))
                .then(Commands.literal("off").executes(c -> here(c, (p, g, civ) -> open(p, g, civ, false)))))
            .then(Commands.literal("helper").then(Commands.argument("player", StringArgumentType.word())
                .suggests((c, b) -> SharedSuggestionProvider.suggest(Disguise.shownNames(c.getSource()), b))
                .executes(c -> here(c, (p, g, civ) -> helper(p, g, civ, find(p, g, StringArgumentType.getString(c, "player")))))))
            .then(Commands.literal("salvage").executes(c -> here(c, GalaxyCommands::salvage)))
            .then(Commands.literal("scanner").executes(c -> here(c, (p, g, civ) -> {
                CrackerMenu.Scanner.open(p, g);
                return 1;
            })))
            .then(Commands.literal("cracker").executes(c -> here(c, GalaxyCommands::cracker))
                .then(Commands.literal("name").then(Commands.argument("name", StringArgumentType.greedyString())
                    .executes(c -> here(c, (p, g, civ) -> nameShip(p, g, StringArgumentType.getString(c, "name")))))))
            .then(Commands.literal("friends").executes(c -> here(c, GalaxyCommands::friends)))
            .then(Commands.literal("friend").then(Commands.argument("player", StringArgumentType.word())
                .suggests((c, b) -> SharedSuggestionProvider.suggest(Disguise.shownNames(c.getSource()), b))
                .executes(c -> here(c, (p, g, civ) -> friend(p, g, civ, find(p, g, StringArgumentType.getString(c, "player")))))
                .then(Commands.argument("owner", StringArgumentType.word())
                    .suggests((c, b) -> SharedSuggestionProvider.suggest(Disguise.shownNames(c.getSource()), b))
                    .executes(c -> here(c, (p, g, civ) -> {
                        Civ owner = find(p, g, StringArgumentType.getString(c, "owner"));
                        return owner == null ? 0 : friend(p, g, owner, find(p, g, StringArgumentType.getString(c, "player")));
                    })))))
            .then(Commands.literal("rename").then(Commands.argument("name", StringArgumentType.greedyString())
                .executes(c -> here(c, (p, g, civ) -> rename(p, g, civ, StringArgumentType.getString(c, "name"))))))
            .then(Commands.literal("shield").then(Commands.literal("off").executes(c -> here(c, (p, g, civ) -> {
                if (g.forever(civ)) {
                    Galaxy.say(p, "Your shield is always on: only an op can turn it off. /galaxy open on lets everyone visit", ChatFormatting.RED);
                    return 0;
                }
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
                    String no = g.cantGiveUp(p, civ);
                    if (no != null) {
                        Galaxy.say(p, no, ChatFormatting.RED);
                        return 0;
                    }
                    Galaxy.say(p, "Start over? " + g.home(civ).name + " is made new again. Everything you built there, your station and ships in space, everything you carry, your ender chest, experience and age are gone for good. Only the kits you bought stay yours. Type /galaxy giveup confirm", ChatFormatting.RED);
                    Galaxy.say(p, "Only stranded? /galaxy stuck gets you home and your planet stays as it is", ChatFormatting.YELLOW);
                    return 1;
                }))
                .then(Commands.literal("confirm").executes(c -> here(c, (p, g, civ) -> g.giveUp(p, civ) ? 1 : 0))))
            .then(Commands.literal("stuck")
                .executes(c -> here(c, (p, g, civ) -> {
                    if (onFootInSpace(p, g)) {
                        return home(p, g, civ);
                    }
                    Galaxy.say(p, "Stranded? This kills you, so you drop what you carry and wake up at home. Your planet stays as it is. Type /galaxy stuck confirm", ChatFormatting.YELLOW);
                    return 1;
                }))
                .then(Commands.literal("confirm").executes(c -> here(c, (p, g, civ) -> {
                    if (onFootInSpace(p, g)) {
                        return home(p, g, civ);
                    }
                    p.stopRiding();
                    p.kill(p.level());
                    return 1;
                }))))));
    }

    /** On a station without a ship: there's no other way off it, so that costs nothing. */
    private static boolean onFootInSpace(ServerPlayer p, Galaxy g) {
        return p.level() == g.space.level() && Rig.under(p) == null && g.space.orbital(p.position()) != null;
    }

    private static int home(ServerPlayer p, Galaxy g, Civ civ) {
        g.toHome(p, civ);
        Galaxy.say(p, "You're home again", ChatFormatting.GREEN);
        return 1;
    }

    /** /galaxy vassal: everything about serving an empire. The buttons in chat and the Empire page do the same. */
    private static LiteralArgumentBuilder<CommandSourceStack> vassal() {
        return Commands.literal("vassal")
            .then(Commands.literal("ask").then(Commands.argument("player", StringArgumentType.word())
                .suggests((c, b) -> SharedSuggestionProvider.suggest(Disguise.shownNames(c.getSource()), b))
                .executes(c -> here(c, (p, g, civ) -> g.empires.ask(p, civ, find(p, g, StringArgumentType.getString(c, "player"))) ? 1 : 0))))
            .then(Commands.literal("release").then(Commands.argument("player", StringArgumentType.word())
                .suggests((c, b) -> SharedSuggestionProvider.suggest(Disguise.shownNames(c.getSource()), b))
                .executes(c -> here(c, (p, g, civ) -> g.empires.release(p, civ, find(p, g, StringArgumentType.getString(c, "player"))) ? 1 : 0))))
            .then(Commands.literal("accept").executes(c -> here(c, (p, g, civ) -> g.empires.answer(p, civ, true, 0) ? 1 : 0))
                .then(Commands.argument("offer", IntegerArgumentType.integer(1)).executes(c -> here(c, (p, g, civ) -> g.empires.answer(p, civ, true, IntegerArgumentType.getInteger(c, "offer")) ? 1 : 0))))
            .then(Commands.literal("refuse").executes(c -> here(c, (p, g, civ) -> g.empires.answer(p, civ, false, 0) ? 1 : 0))
                .then(Commands.argument("offer", IntegerArgumentType.integer(1)).executes(c -> here(c, (p, g, civ) -> g.empires.answer(p, civ, false, IntegerArgumentType.getInteger(c, "offer")) ? 1 : 0))))
            .then(Commands.literal("submit").executes(c -> here(c, (p, g, civ) -> g.empires.submit(p, civ) ? 1 : 0)))
            .then(Commands.literal("spare").executes(c -> here(c, (p, g, civ) -> g.empires.spare(p, civ) ? 1 : 0)))
            .then(Commands.literal("leave").executes(c -> here(c, (p, g, civ) -> g.empires.leave(p, civ) ? 1 : 0)));
    }

    private static int here(CommandContext<CommandSourceStack> c, Does what) throws CommandSyntaxException {
        ServerPlayer p = c.getSource().getPlayerOrException();
        Galaxy g = Galaxy.around(p.level());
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

    /** What they collected without a ship to keep it in: with a Planet Cracker of before they were ships, or one that's gone. */
    private static int salvage(ServerPlayer p, Galaxy g, Civ civ) {
        java.util.function.Supplier<List<Haul>> mine = () -> g.hauls.stream().filter(h -> h.ship < 0 && h.owner.equals(civ.id)).toList();
        HoldMenu.open(p, g, mine, () -> Galaxy.around(p.level()) == g ? null : "You left the galaxy");
        return 1;
    }

    /** The page of their own Planet Cracker, or else of the first one they're in the crew of. */
    private static int cracker(ServerPlayer p, Galaxy g, Civ civ) {
        Cracker ship = g.vessels.of(civ.id);
        ship = ship != null ? ship : g.vessels.crackers().stream().filter(x -> x.crewed(civ.id)).findFirst().orElse(null);
        if (ship == null) {
            Galaxy.say(p, "You have no Planet Cracker, and you're in nobody's crew. Build its frame in the workshop (/galaxy) and use it out in space", ChatFormatting.YELLOW);
            return 0;
        }
        CrackerMenu.main(p, ship);
        return 1;
    }

    private static int nameShip(ServerPlayer p, Galaxy g, String name) {
        Cracker ship = g.vessels.of(p.getUUID());
        String clean = name.trim().replaceAll("\\s+", " ");
        String no = ship == null ? "You have no Planet Cracker of your own" : !clean.matches("[\\p{L}\\p{N} '_-]{2,24}") ? "Use 2 to 24 letters, numbers, spaces or -" : null;
        if (no != null) {
            Galaxy.say(p, no, ChatFormatting.RED);
            return 0;
        }
        ship.name = clean;
        g.changed();
        Galaxy.say(p, "Your ship is called " + ship.title() + " now", ChatFormatting.GREEN);
        return 1;
    }

    private static int friends(ServerPlayer p, Galaxy g, Civ civ) {
        List<String> names = new ArrayList<>();
        civ.friends.forEach(id -> names.add((g.civ(id) == null ? "?" : g.civ(id).name()) + (civ.helpers.contains(id) ? " (can let others visit)" : "")));
        Galaxy.say(p, civ.open ? "Your planets are open: everyone can visit. /galaxy open off closes them" : names.isEmpty()
            ? "Nobody can visit your planets yet. /galaxy visitors shows everyone you can let in" : "Your planets are closed to everyone but your visitors", ChatFormatting.GRAY);
        if (!names.isEmpty()) {
            Galaxy.say(p, "Visitors (your shield and turrets let them through, and they can build): " + String.join(", ", names), ChatFormatting.GRAY);
        }
        return 1;
    }

    private static Civ find(ServerPlayer p, Galaxy g, String name) {
        Civ other = called(p.createCommandSourceStack(), g, name);
        if (other == null) {
            Galaxy.say(p, name + " has never been in this galaxy", ChatFormatting.RED);
        }
        return other;
    }

    /**
     * Who has this name in the galaxy, online or not, as in every command: the one it really belongs to, else whoever is
     * disguised as it. A disguised player's real name only finds them for who may know it.
     */
    private static Civ called(CommandSourceStack source, Galaxy g, String name) {
        ServerPlayer online = Disguise.find(source, name);
        Civ civ = online == null ? null : g.civ(online.getUUID());
        if (civ != null) {
            return civ;
        }
        boolean knows = Disguise.allowed(source);
        return g.civs().stream().filter(x -> x.realName.equalsIgnoreCase(name) && (knows || Disguise.nameOf(x.id) == null)).findFirst()
            .or(() -> g.civs().stream().filter(x -> x.name().equalsIgnoreCase(name) && !Disguise.onlyRealNames(source)).findFirst()).orElse(null);
    }

    /** Can this player choose who visits these planets: their own, or those of someone who made them a helper? */
    static boolean manages(ServerPlayer p, Civ owner) {
        return owner.id.equals(p.getUUID()) || owner.friends.contains(p.getUUID()) && owner.helpers.contains(p.getUUID());
    }

    /** Lets someone visit the owner's planets, or stops it. The owner and their helpers can do that. */
    static int friend(ServerPlayer p, Galaxy g, Civ owner, Civ other) {
        if (owner == null || other == null) {
            return 0;
        }
        boolean mine = owner.id.equals(p.getUUID());
        String no = !manages(p, owner) ? owner.name() + " hasn't let you choose their visitors" : other == owner ? mine ? "That's you" : "They live there"
            : !mine && other.id.equals(p.getUUID()) ? "That's you" : !mine && owner.helpers.contains(other.id) ? "Only " + owner.name() + " can change that for " + other.name() : null;
        if (no != null) {
            Galaxy.say(p, no, ChatFormatting.RED);
            return 0;
        }
        boolean added = owner.friends.add(other.id);
        if (!added) {
            owner.friends.remove(other.id);
            owner.helpers.remove(other.id);
        }
        g.changed();
        String whose = mine ? "your" : owner.name() + "'s";
        Galaxy.say(p, added ? other.name() + " can visit " + whose + " planets now, and build and open chests there too: the shield and turrets let them through. Do the same again to undo it"
            : other.name() + " can't visit " + whose + " planets any more: the turrets shoot at them again", added ? ChatFormatting.GREEN : ChatFormatting.YELLOW);
        ServerPlayer them = g.online(other.id);
        if (them != null) {
            Galaxy.say(them, added ? "You can visit " + owner.name() + "'s planets now" : owner.name() + "'s planets are closed to you now: stay out of range of their turrets", added ? ChatFormatting.GREEN : ChatFormatting.RED);
        }
        ServerPlayer boss = mine ? null : g.online(owner.id);
        if (boss != null) {
            Galaxy.say(boss, Disguise.shownName(p) + (added ? " let " + other.name() + " visit your planets" : " stopped " + other.name() + " from visiting your planets"), ChatFormatting.YELLOW);
        }
        return 1;
    }

    /** Lets a friend choose visitors too, or stops it. Only the owner can. */
    static int helper(ServerPlayer p, Galaxy g, Civ owner, Civ other) {
        if (other == null) {
            return 0;
        }
        if (other == owner) {
            Galaxy.say(p, "That's you", ChatFormatting.RED);
            return 0;
        }
        boolean added = owner.helpers.add(other.id);
        if (added) {
            owner.friends.add(other.id);
        } else {
            owner.helpers.remove(other.id);
        }
        g.changed();
        Galaxy.say(p, added ? other.name() + " can visit your planets, and let others visit and build there too" : other.name() + " can still visit, but can't let others in any more", added ? ChatFormatting.GREEN : ChatFormatting.YELLOW);
        ServerPlayer them = g.online(other.id);
        if (them != null) {
            Galaxy.say(them, added ? "You can choose who visits " + owner.name() + "'s planets now: /galaxy visitors" : "You can't choose who visits " + owner.name() + "'s planets any more", added ? ChatFormatting.GREEN : ChatFormatting.YELLOW);
        }
        return 1;
    }

    static int open(ServerPlayer p, Galaxy g, Civ owner, boolean open) {
        owner.open = open;
        g.changed();
        Galaxy.say(p, open ? "Everyone can visit your planets now. While your shield is up they can't break, build or hurt anything there" : "Only the visitors you chose can visit your planets now", open ? ChatFormatting.GREEN : ChatFormatting.YELLOW);
        return 1;
    }

    private static int rename(ServerPlayer p, Galaxy g, Civ civ, String name) {
        Planet here = g.on(p);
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
                    return SharedSuggestionProvider.suggest(g == null ? List.<String>of() : g.civs().stream().map(x -> x.realName).toList(), b);
                })
                .executes(c -> shield(c, ASK))
                .then(Commands.literal("forever").executes(c -> shield(c, FOREVER)))
                .then(Commands.literal("off").executes(c -> shield(c, 0)))
                .then(Commands.argument("minutes", IntegerArgumentType.integer(1, 10080))
                    .executes(c -> shield(c, IntegerArgumentType.getInteger(c, "minutes"))))))
            .then(Commands.literal("shieldrank").then(Commands.argument("rank", StringArgumentType.word())
                .suggests((c, b) -> {
                    Galaxy g = Galaxy.named(StringArgumentType.getString(c, "name"));
                    java.util.Set<String> ranks = new java.util.LinkedHashSet<>(Ranks.ids());
                    ranks.addAll(g == null ? List.of() : g.shieldRanks);
                    return SharedSuggestionProvider.suggest(ranks, b);
                })
                .then(Commands.literal("on").executes(c -> shieldRank(c, true)))
                .then(Commands.literal("off").executes(c -> shieldRank(c, false)))))
            .then(Commands.literal("protection").then(Commands.argument("minutes", IntegerArgumentType.integer(0, 10080))
                .executes(c -> op(c, g -> g.protect(IntegerArgumentType.getInteger(c, "minutes"))))))
            .then(Commands.literal("collisions")
                .then(Commands.literal("on").executes(c -> op(c, g -> collisions(g, Collision.HOURS))))
                .then(Commands.literal("off").executes(c -> op(c, g -> collisions(g, 0))))
                .then(Commands.argument("hours", com.mojang.brigadier.arguments.DoubleArgumentType.doubleArg(0.1, 1000))
                    .executes(c -> op(c, g -> collisions(g, com.mojang.brigadier.arguments.DoubleArgumentType.getDouble(c, "hours")))))
                .then(Commands.literal("start").executes(c -> collide(c, null, null))
                    .then(planet("planet").executes(c -> collide(c, StringArgumentType.getString(c, "planet"), null))
                        .then(planet("other").executes(c -> collide(c, StringArgumentType.getString(c, "planet"), StringArgumentType.getString(c, "other")))))))
            .then(Commands.literal("offlineraids")
                .then(Commands.literal("on").executes(c -> op(c, g -> offlineRaids(g, true))))
                .then(Commands.literal("off").executes(c -> op(c, g -> offlineRaids(g, false)))))
            .then(Commands.literal("crackers")
                .then(Commands.literal("on").executes(c -> op(c, g -> crackers(g, true))))
                .then(Commands.literal("off").executes(c -> op(c, g -> crackers(g, false)))))
            .then(Commands.literal("aliens")
                .then(Commands.literal("on").executes(c -> op(c, g -> aliens(g, true))))
                .then(Commands.literal("off").executes(c -> op(c, g -> aliens(g, false)))))
            .then(Commands.literal("alienraids")
                .then(Commands.literal("on").executes(c -> op(c, g -> alienRaids(g, true))))
                .then(Commands.literal("off").executes(c -> op(c, g -> alienRaids(g, false)))))
            .then(Commands.literal("nukes")
                .then(Commands.literal("on").executes(c -> op(c, g -> nukes(g, true))))
                .then(Commands.literal("off").executes(c -> op(c, g -> nukes(g, false))))));
    }

    private static String crackers(Galaxy g, boolean on) {
        g.cracking = on;
        g.changed();
        return "";
    }

    private static String collisions(Galaxy g, double hours) {
        return g.space.collision.every(hours);
    }

    private static com.mojang.brigadier.builder.RequiredArgumentBuilder<CommandSourceStack, String> planet(String argument) {
        return Commands.argument(argument, StringArgumentType.string()).suggests((c, b) -> {
            Galaxy g = Galaxy.named(StringArgumentType.getString(c, "name"));
            return SharedSuggestionProvider.suggest(g == null ? List.<String>of() : g.planets().stream().filter(p -> !p.destroyed).map(p -> p.name.matches("[A-Za-z0-9_-]+") ? p.name : "\"" + p.name + "\"").toList(), b);
        });
    }

    /** Sends these two planets at each other, or any two when they aren't named. */
    private static int collide(CommandContext<CommandSourceStack> c, String one, String two) {
        Galaxy g = named(c);
        if (g == null) {
            return 0;
        }
        Planet[] found = new Planet[2];
        String no = null;
        for (int i = 0; i < 2 && no == null; i++) {
            String name = i == 0 ? one : two;
            found[i] = name == null ? null : g.planets().stream().filter(p -> p.name.equalsIgnoreCase(name)).findFirst().orElse(null);
            no = name != null && found[i] == null ? "There's no planet called " + name + " in " + g.name : null;
        }
        no = no != null ? no : one != null && found[0] == found[1] ? "Name two different planets" : g.space.collision.start(found[0], found[1]);
        if (no != null) {
            c.getSource().sendFailure(Component.literal(no));
            return 0;
        }
        c.getSource().sendSuccess(() -> Component.literal(g.space.collision.about()).withStyle(ChatFormatting.GOLD), true);
        return 1;
    }

    private static String offlineRaids(Galaxy g, boolean on) {
        g.offlineRaids = on;
        g.changed();
        return "";
    }

    private static String aliens(Galaxy g, boolean on) {
        g.aliens.on = on;
        g.changed();
        return "";
    }

    private static String alienRaids(Galaxy g, boolean on) {
        g.aliens.raidsOn = on;
        g.changed();
        return "";
    }

    private static String nukes(Galaxy g, boolean on) {
        g.nuclear.allow(on);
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

    /** Turns the shields that are always on for everyone with this rank on or off. */
    private static int shieldRank(CommandContext<CommandSourceStack> c, boolean on) {
        Galaxy g = named(c);
        if (g == null) {
            return 0;
        }
        String rank = StringArgumentType.getString(c, "rank").toLowerCase(java.util.Locale.ROOT);
        // one that's still listed can always be taken off, also when the rank is gone (a galaxy from a backup can have those)
        boolean gone = !Ranks.ids().contains(rank) && (on || !g.shieldRanks.contains(rank));
        String no = gone ? "No rank called " + rank + ". Ranks: " + String.join(", ", Ranks.ids())
            : on == g.shieldRanks.contains(rank) ? "Shields of the rank " + rank + (on ? " are already always on in " : " aren't always on in ") + g.name : null;
        if (no != null) {
            c.getSource().sendFailure(Component.literal(no));
            return 0;
        }
        if (on) {
            g.shieldRanks.add(rank);
        } else {
            g.shieldRanks.remove(rank);
        }
        g.changed();
        g.civs().forEach(g::tellForever);
        c.getSource().sendSuccess(() -> Component.literal(on ? "Shields of everyone with the rank " + rank + " are always on in " + g.name + " now. Undo it with shieldrank " + rank + " off"
            : "Shields of the rank " + rank + " aren't always on in " + g.name + " any more: they're as they were before").withStyle(ChatFormatting.GOLD), true);
        return 1;
    }

    private static final int ASK = -1;
    private static final int FOREVER = -2;

    /** Someone's shield: how long it lasts (ASK), always on (FOREVER), off (0) or this many minutes of playing from now. */
    private static int shield(CommandContext<CommandSourceStack> c, int minutes) {
        Galaxy g = named(c);
        if (g == null) {
            return 0;
        }
        String who = StringArgumentType.getString(c, "player");
        Civ civ = called(c.getSource(), g, who);
        Planet home = civ == null ? null : g.home(civ);
        String rank = civ == null ? null : g.shieldRank(civ);
        String no = civ == null ? who + " has never been in " + g.name
            : home == null ? civ.realName + " has no planet right now: they get a new one, with a new shield, when they're back in " + g.name
            : minutes >= 0 && rank != null ? civ.realName + "'s shield is always on because of their rank " + rank + ". Turn that off first with shieldrank " + rank + " off"
            : minutes == FOREVER && civ.forever ? civ.realName + "'s shield is already always on"
            : minutes == 0 && civ.shield <= 0 && !civ.forever ? civ.realName + " has no shield"
            : (minutes > 0 || minutes == FOREVER) && g.invasionOf(home) != null ? home.name + " is under attack right now: try again when that's over" : null;
        if (no != null) {
            c.getSource().sendFailure(Component.literal(no));
            return 0;
        }
        if (minutes >= 0) {
            g.setShield(civ, minutes);
        } else if (minutes == FOREVER) {
            g.setForever(civ);
        }
        String text = minutes == 0 ? civ.realName + "'s shield is off: anyone can land on " + home.name + " and invade it now"
            : minutes == FOREVER ? civ.realName + "'s shield is always on now: nobody can take it down until an op does with shield " + civ.realName + " off"
            : g.forever(civ) ? civ.realName + "'s shield is always on" + (rank != null ? " because of their rank " + rank : "")
            : civ.shield > 0 ? civ.realName + "'s shield lasts " + Galaxy.minutes(civ.shield) + " of playing from now" : civ.realName + " has no shield";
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
            + g.protection + " minutes of playing (protection <minutes>; for one player: shield <player> off|forever|<minutes>)." + more + always(g) + " Planets can " + (g.offlineRaids ? "also" : "not") + " be invaded while their owner is away (offlineraids on|off). Planet Crackers can" + (g.cracking ? "" : "'t") + " destroy planets (crackers on|off). Nuclear missiles are "
            + (g.nuclear.nukes ? "on: they and reactors that melt down leave craters and radiation" : "off, and reactors only stop when they overheat") + " (nukes on|off). "
            + (g.aliens.on ? "Aliens live here, " + (g.aliens.raidsOn ? "and raid players who are at war with them (alienraids on|off)." : "but never raid anyone (alienraids on|off).") + " aliens off sends them away." : "The aliens are turned off (aliens on|off).") + " " + g.space.collision.about();
        c.getSource().sendSuccess(() -> Component.literal(text).withStyle(ChatFormatting.GOLD), false);
        return 1;
    }

    /** Whose shields are always on. */
    private static String always(Galaxy g) {
        List<String> who = new ArrayList<>(g.shieldRanks.stream().map(r -> "rank " + r + (Ranks.ids().contains(r) ? "" : " (deleted)")).toList());
        g.civs().stream().filter(x -> x.forever).forEach(x -> who.add(x.realName));
        return " Shields that are always on: " + (who.isEmpty() ? "none" : String.join(", ", who)) + " (shield <player> forever, or shieldrank <rank> on|off).";
    }

    private GalaxyCommands() {
    }
}
