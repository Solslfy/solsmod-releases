package dev.stone.solsmod.servertest;

import static dev.stone.solsmod.servertest.ServerTests.check;

import dev.stone.solsmod.sub.Disguise;
import dev.stone.solsmod.sub.Ranks;
import dev.stone.solsmod.sub.SubServers;
import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.LevelBasedPermissionSet;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.storage.LevelResource;

/** /solsmod-rank: which rank shows for an op (tab list, tab order, above the head), and the game modes a rank can switch to. */
final class RankTest {
    static void register(Map<String, ServerTests.Test> tests) {
        tests.put("ranks: a rank above OP shows before OP", t -> {
            TestClient c = t.join("RankOp");
            t.command("op RankOp");
            shows(t, c, "[OP] RankOp", 30, "an op with no rank");

            t.command("solsmod-rank create vip gold");
            t.command("solsmod-rank RankOp vip");
            shows(t, c, "[OP] RankOp", 30, "a rank below OP");
            t.command("solsmod-rank edit vip layer 30");
            shows(t, c, "[OP] RankOp", 30, "a rank level with OP");
            t.command("solsmod-rank edit vip layer 35");
            shows(t, c, "[VIP] RankOp", 35, "a rank above OP");
            t.command("solsmod-rank edit op layer 50");
            shows(t, c, "[OP] RankOp", 50, "OP moved back above the rank");
            t.command("solsmod-rank edit op layer 30");
            shows(t, c, "[VIP] RankOp", 35, "OP moved back down");

            t.command("deop RankOp");
            shows(t, c, "[VIP] RankOp", 35, "no longer an op");
            t.command("op RankOp");
            shows(t, c, "[VIP] RankOp", 35, "opped again");

            t.command("solsmod-rank RankOp builder");
            shows(t, c, "[OP] RankOp", 30, "an op who is a Builder below OP");
            t.command("solsmod-rank edit builder layer 40");
            shows(t, c, "[BUILDER] RankOp", 40, "an op who is a Builder above OP");

            t.command("solsmod-rank edit builder layer 20");
            t.command("solsmod-rank RankOp none");
            shows(t, c, "[OP] RankOp", 30, "rank taken away");
            t.command("solsmod-rank delete vip");
            t.command("deop RankOp");
        });
        registerOffline(tests);
        registerModes(tests);
    }

    private static void registerOffline(Map<String, ServerTests.Test> tests) {
        tests.put("ranks: of players who are offline", t -> {
            TestClient away = t.join("RankAway");
            t.leave(away);
            TestClient op = t.join("RankOp2");
            t.command("op RankOp2");
            t.command("solsmod-rank create vip2 gold");

            check(suggests(t, op, "solsmod-rank Ranka").contains("RankAway"), "an offline player isn't suggested: " + suggests(t, op, "solsmod-rank "));
            check(suggests(t, op, "solsmod-rank rankop").contains("RankOp2"), "an online player isn't suggested");
            says(t, op, "solsmod-rank rankaway", "RankAway has no rank");
            says(t, op, "solsmod-rank rankaway vip2", "RankAway is now [VIP2]. They're offline");
            says(t, op, "solsmod-rank RankAway", "RankAway has the rank vip2");
            away = t.join("RankAway");
            shows(t, away, "[VIP2] RankAway", 10, "ranked while offline");
            t.leave(away);
            says(t, op, "solsmod-rank RankAway builder", "RankAway is now builder. They're offline");
            says(t, op, "solsmod-rank RankAway none", "RankAway is now unranked. They're offline");
            TestClient back = t.join("RankAway");
            ServerTests.sleep(1500);
            check(t.fromServer(() -> t.player(back).getTabListDisplayName() == null), "still has a rank that was taken away while they were offline");
            t.leave(back);

            // someone who never joined can have one ready
            says(t, op, "solsmod-rank RankNew vip2", "Nobody called that has joined yet");
            shows(t, t.join("RankNew"), "[VIP2] RankNew", 10, "ranked before they ever joined");

            // an op can't take the Owner's rank away, online or offline; the console (or the Owner) can
            t.command("solsmod-rank RankAway owner");
            says(t, op, "solsmod-rank RankAway none", "Only the Owner can change the Owner's rank");
            says(t, op, "solsmod-rank RankAway vip2", "Only the Owner can change the Owner's rank");
            // not by running it as something or someone else either, nor to become the Owner
            TestClient owner = t.join("RankAway");
            t.command("execute at RankOp2 run summon cow ~ ~ ~ {NoAI:1b,Tags:[\"rankcow\"]}");
            String no = "Only the Owner can";
            says(t, op, "execute as @e[tag=rankcow,limit=1] run solsmod-rank RankAway none", no);
            says(t, op, "execute as RankAway run solsmod-rank RankAway none", no);
            says(t, op, "execute as RankAway run solsmod-rank RankOp2 owner", no);
            says(t, op, "execute as RankAway run solsmod-rank create mine gold", no);
            // a sign says it's from whoever clicked it, and the assistant runs things for whoever asked, both with an op's powers or more
            t.onServer(() -> {
                var clicked = t.player(owner).createCommandSourceStack().withPermission(LevelBasedPermissionSet.OWNER);
                t.server.getCommands().performPrefixedCommand(clicked.withSource(CommandSource.NULL), "solsmod-rank RankOp2 owner");
                t.server.getCommands().performPrefixedCommand(t.player(op).createCommandSourceStack().withPermission(LevelBasedPermissionSet.OWNER)
                    .withSource(new Assisted(t.player(op))), "execute as RankAway run solsmod-rank RankOp2 owner");
            });
            says(t, op, "solsmod-rank RankOp2", "RankOp2 is an op");
            // the Owner can, also through /execute
            t.command("op RankAway");
            says(t, owner, "execute as @e[tag=rankcow,limit=1] run solsmod-rank RankOp2 vip2", "RankOp2 is now [VIP2]");
            says(t, owner, "solsmod-rank RankOp2 none", "RankOp2 is now unranked");
            t.command("deop RankAway");
            t.command("kill @e[tag=rankcow]");
            t.leave(owner);
            says(t, op, "solsmod-rank RankAway", "RankAway has the rank owner");
            says(t, op, "solsmod-rank RankAway nothing", "Rank must be");
            t.command("solsmod-rank RankAway none");
            says(t, op, "solsmod-rank RankAway", "RankAway has no rank");
            t.command("solsmod-rank RankNew none");
            t.command("solsmod-rank delete vip2");
            t.command("deop RankOp2");
        });
    }

    /** Like the assistant's commands. */
    private record Assisted(ServerPlayer player) implements Disguise.RunFor {
        @Override
        public void sendSystemMessage(Component said) {
        }

        @Override
        public boolean acceptsSuccess() {
            return true;
        }

        @Override
        public boolean acceptsFailure() {
            return true;
        }

        @Override
        public boolean shouldInformAdmins() {
            return false;
        }
    }

    private static void says(ServerTests t, TestClient c, String command, String answer) {
        c.chat().clear();
        c.command(command);
        for (int i = 0; i < 100 && !c.wasTold(answer); i++) {
            ServerTests.sleep(50);
        }
        check(c.wasTold(answer), "/" + command + " says " + c.chat().stream().map(Component::getString).toList() + " instead of " + answer);
    }

    private static java.util.List<String> suggests(ServerTests t, TestClient c, String typed) {
        return t.fromServer(() -> {
            var commands = t.server.getCommands().getDispatcher();
            return commands.getCompletionSuggestions(commands.parse(typed, t.player(c).createCommandSourceStack())).join()
                .getList().stream().map(com.mojang.brigadier.suggestion.Suggestion::getText).toList();
        });
    }

    private static void registerModes(Map<String, ServerTests.Test> tests) {
        tests.put("ranks: only the game modes picked for a rank", t -> {
            List<String> all = List.of("adventure", "creative", "spectator", "survival");
            TestClient c = t.join("RankModes");
            t.command("solsmod-rank create modes gold");
            t.command("solsmod-rank RankModes modes");
            check(!canUse(t, c), "a rank without the permission has /gamemode");
            mode(t, c, GameType.ADVENTURE);
            c.command("gamemode creative");
            ServerTests.sleep(1000);
            check(t.fromServer(() -> t.player(c).gameMode()) == GameType.ADVENTURE, "a rank without the permission switched");

            // the old on/off permission is still every mode
            t.command("solsmod-rank edit modes perm gamemode on");
            t.waitFor("/gamemode to be suggested", () -> c.knowsCommand("gamemode"));
            check(offered(t, c).equals(all), "perm gamemode on didn't offer every mode: " + offered(t, c));
            for (GameType m : GameType.values()) {
                switches(t, c, m);
            }

            check(console(t, "solsmod-rank edit modes gamemodes Survival, spectator").contains("can only switch to survival, spectator"), "no answer to picking modes");
            check(offered(t, c).equals(List.of("spectator", "survival")), "offered " + offered(t, c));
            switches(t, c, GameType.SURVIVAL);
            refused(t, c, GameType.CREATIVE, "Your rank can't switch to creative, only to survival, spectator");
            refused(t, c, GameType.ADVENTURE, "Your rank can't switch to adventure, only to survival, spectator");
            switches(t, c, GameType.SPECTATOR);
            c.command("gamemode survival RankModes"); // with a name it's for ops only
            ServerTests.sleep(1000);
            check(t.fromServer(() -> t.player(c).gameMode()) == GameType.SPECTATOR, "a rank used /gamemode with a name");
            check(console(t, "solsmod-rank list").contains("(only survival, spectator)"), "the list doesn't say which modes");
            check(console(t, "solsmod-rank edit modes gamemodes").contains("can only switch to survival, spectator"), "gamemodes alone doesn't say which modes");

            // after a restart
            reload(t);
            t.command("solsmod-rank edit modes bold on");
            check(offered(t, c).equals(List.of("spectator", "survival")), "after loading: offered " + offered(t, c));
            refused(t, c, GameType.CREATIVE, "Your rank can't switch to creative");

            // wrong input changes nothing
            check(console(t, "solsmod-rank edit modes gamemodes creative flying").contains("No game mode called flying"), "a wrong mode was taken");
            check(console(t, "solsmod-rank edit modes gamemodes ,").contains("Use all, none or any of"), "no modes were taken");
            check(console(t, "solsmod-rank edit nope gamemodes all").contains("No rank called nope"), "a rank that isn't there was taken");
            check(console(t, "solsmod-rank edit op gamemodes survival").contains("Owner and OP can always"), "OP was limited");
            check(offered(t, c).equals(List.of("spectator", "survival")), "wrong input changed it: " + offered(t, c));
            c.command("solsmod-rank edit modes gamemodes all");
            ServerTests.sleep(1000);
            check(offered(t, c).equals(List.of("spectator", "survival")), "a player changed their own rank");

            check(console(t, "solsmod-rank edit modes gamemodes creative").contains("not back to survival"), "no word about survival");
            check(console(t, "solsmod-rank edit modes gamemodes none").contains("can't use /gamemode"), "no answer to none");
            check(!canUse(t, c), "none left them /gamemode");
            t.waitFor("/gamemode to be gone", () -> !c.knowsCommand("gamemode"));
            check(console(t, "solsmod-rank edit modes gamemodes all").contains("every game mode"), "no answer to all");
            check(offered(t, c).equals(all), "all offers " + offered(t, c));
            switches(t, c, GameType.CREATIVE);

            // an op with a limited rank isn't limited, and still changes others
            t.command("solsmod-rank edit modes gamemodes survival");
            t.command("op RankModes");
            switches(t, c, GameType.ADVENTURE);
            c.command("gamemode creative RankModes");
            t.waitFor("an op's /gamemode with a name", () -> t.player(c).gameMode() == GameType.CREATIVE);
            t.command("deop RankModes");
            refused(t, c, GameType.ADVENTURE, "Your rank can't switch to adventure");
            t.command("execute as RankModes run gamemode adventure");
            check(t.fromServer(() -> t.player(c).gameMode()) == GameType.ADVENTURE, "the console couldn't switch them");

            // builders can be limited too
            t.command("solsmod-rank RankModes builder");
            check(offered(t, c).equals(all), "a builder is offered " + offered(t, c));
            t.command("solsmod-rank edit builder gamemodes creative survival");
            switches(t, c, GameType.CREATIVE);
            refused(t, c, GameType.SPECTATOR, "Your rank can't switch to spectator, only to survival, creative");
            reload(t);
            check(offered(t, c).equals(List.of("creative", "survival")), "a builder after loading: " + offered(t, c));
            t.command("solsmod-rank edit builder gamemodes none");
            reload(t);
            check(!canUse(t, c), "a builder with none has /gamemode after loading");

            // ranks saved before there were game modes keep every mode
            t.command("solsmod-rank edit builder gamemodes survival");
            t.command("solsmod-rank RankModes modes");
            t.onServer(() -> {
                try {
                    Path file = t.server.getWorldPath(LevelResource.ROOT).resolve("solsmod").resolve("ranks.dat");
                    CompoundTag saved = NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap());
                    saved.getCompoundOrEmpty("custom_ranks").getCompoundOrEmpty("modes").remove("gamemodes");
                    saved.getCompoundOrEmpty("custom_builtin").getCompoundOrEmpty("BUILDER").remove("gamemodes");
                    saved.getCompoundOrEmpty("custom_builtin").getCompoundOrEmpty("BUILDER").remove("gamemode");
                    NbtIo.writeCompressed(saved, file);
                } catch (IOException e) {
                    throw new IllegalStateException(e);
                }
            });
            reload(t);
            check(offered(t, c).equals(all), "a rank from before offers " + offered(t, c));
            t.command("solsmod-rank RankModes builder");
            check(offered(t, c).equals(all), "a builder from before is offered " + offered(t, c));

            t.command("solsmod-rank RankModes none");
            check(!canUse(t, c), "someone unranked has /gamemode");
            t.command("solsmod-rank delete modes");
        });

        tests.put("ranks: add and remove several modes without replacing the others", t -> {
            TestClient c = t.join("RankChanges");
            t.command("solsmod-rank create changes gold");
            t.command("solsmod-rank RankChanges changes");
            String edit = "solsmod-rank edit changes gamemodes ";
            check(console(t, edit + "add survival").contains("only switch to survival"), "add didn't start from no permissions");
            t.command(edit + "add Survival, spectator creative");
            check(offered(t, c).equals(List.of("creative", "spectator", "survival")), "add offered " + offered(t, c));
            check(console(t, edit + "remove creative flying").contains("No game mode called flying"), "bad mode accepted");
            check(console(t, edit + "remove").contains("remove <modes>"), "missing modes accepted");
            reload(t);
            check(offered(t, c).equals(List.of("creative", "spectator", "survival")), "bad edit changed the saved modes");
            t.command(edit + "remove spectator, creative");
            check(offered(t, c).equals(List.of("survival")), "remove also took survival");
            t.command(edit + "remove survival");
            check(!canUse(t, c), "removing the last mode left /gamemode on");
            t.command(edit + "remove spectator");
            check(!canUse(t, c), "removing a mode turned /gamemode back on");
            t.command(edit + "add adventure");
            check(offered(t, c).equals(List.of("adventure")), "add restored old modes");
            check(console(t, edit + "add all").contains("every game mode"), "add all refused");
            check(offered(t, c).equals(List.of("adventure", "creative", "spectator", "survival")), "add all offered " + offered(t, c));
            check(console(t, edit + "add flying").contains("gamemodes add survival creative"), "the example would replace the list");
            t.command(edit + "remove all");
            check(!canUse(t, c), "remove all left /gamemode on");
            t.command("solsmod-rank delete changes");
        });

        tests.put("ranks: pick multiple game modes in the permissions menu", t -> {
            TestClient editor = t.join("ModeEditor");
            TestClient c = t.join("ModeMember");
            t.command("solsmod-rank ModeEditor owner");
            t.command("solsmod-rank create picksui green");
            t.command("solsmod-rank ModeMember picksui");
            editor.command("solsmod-rank perms picksui");
            t.waitFor("permissions menu", () -> editor.menuName(20).equals("Survival: off"));
            editor.clickMenu(20);
            t.waitFor("only survival", () -> c.knowsCommand("gamemode") && offered(t, c).equals(List.of("survival")));
            editor.clickMenu(23);
            t.waitFor("two modes", () -> offered(t, c).equals(List.of("spectator", "survival"))
                && editor.menuName(20).equals("Survival: on") && editor.menuName(23).equals("Spectator: on")
                && editor.menuName(21).equals("Creative: off") && editor.menuName(22).equals("Adventure: off"));
            switches(t, c, GameType.SPECTATOR);
            refused(t, c, GameType.CREATIVE, "only to survival, spectator");
            switches(t, c, GameType.SURVIVAL);
            t.command("solsmod-rank edit picksui gamemodes add creative");
            t.waitFor("the open menu to show a change made elsewhere", () -> editor.menuName(21).equals("Creative: on"));
            editor.clickMenu(21);
            t.waitFor("creative removed again", () -> editor.menuName(21).equals("Creative: off"));
            reload(t);
            check(offered(t, c).equals(List.of("spectator", "survival")), "menu choices lost on reload");
            editor.clickMenu(23);
            t.waitFor("spectator removed", () -> offered(t, c).equals(List.of("survival")));
            editor.clickMenu(20);
            t.waitFor("no modes", () -> !c.knowsCommand("gamemode"));
            t.command("solsmod-rank ModeMember builder");
            t.command("solsmod-rank edit builder gamemodes none");
            int menu = editor.menu();
            editor.command("solsmod-rank perms builder");
            t.waitFor("Builder's modes", () -> editor.menu() != 0 && editor.menu() != menu && editor.menuName(21).equals("Creative: off"));
            check(editor.menuName(18).isEmpty(), "Builder shows all moderation");
            editor.clickMenu(18); // all moderation stays unavailable for Builder
            ServerTests.sleep(200);
            editor.clickMenu(21);
            t.waitFor("Builder gets creative", () -> offered(t, c).equals(List.of("creative")));
            editor.clickMenu(22);
            t.waitFor("Builder also gets adventure", () -> offered(t, c).equals(List.of("adventure", "creative")));
            check(!c.knowsCommand("ban"), "Builder gained moderation");
            t.command("solsmod-rank ModeEditor none");
            editor.clickMenu(20);
            t.waitFor("menu closed after losing access", () -> editor.menu() == 0);
            check(offered(t, c).equals(List.of("adventure", "creative")), "unauthorized click changed Builder");
            t.command("solsmod-rank edit builder gamemodes all");
            t.command("solsmod-rank ModeMember none");
            t.command("solsmod-rank delete picksui");
        });

        tests.put("ranks: added modes follow a player between worlds and after rejoining", t -> {
            t.command("solsmod-sub create rankplay flat");
            t.waitFor("rankplay", () -> SubServers.names().contains("rankplay"));
            TestClient c = t.join("RankTravel");
            t.command("solsmod-rank create travel");
            t.command("solsmod-rank RankTravel travel");
            t.command("solsmod-rank edit travel gamemodes survival");
            check(t.fromServer(() -> SubServers.join(t.player(c), "rankplay")), "couldn't join rankplay");
            t.command("solsmod-rank edit travel gamemodes add spectator");
            switches(t, c, GameType.SPECTATOR);
            t.command("execute in solsmod:sub_rankplay_nether run tp RankTravel 0 100 0");
            t.waitFor("the nether", () -> t.player(c).level().dimension().identifier().toString().equals("solsmod:sub_rankplay_nether"));
            refused(t, c, GameType.CREATIVE, "only to survival, spectator");
            t.command("kill RankTravel");
            t.waitFor("death", () -> t.player(c).isDeadOrDying());
            c.respawn();
            t.waitFor("respawn", () -> t.player(c).isAlive());
            List<String> both = List.of("spectator", "survival");
            check(offered(t, c).equals(both), "lost modes on respawn");
            t.onServer(() -> SubServers.toLobby(t.player(c)));
            check(offered(t, c).equals(both), "lost modes in the lobby");
            t.leave(c);
            TestClient back = t.join("RankTravel");
            check(offered(t, back).equals(both), "lost modes on rejoining");
            t.command("solsmod-rank delete travel");
        });

        tests.put("ranks: the game modes suggested while picking them", t -> {
            t.command("solsmod-rank create picks gold");
            String edit = "solsmod-rank edit picks gamemodes ";
            check(suggestions(t, t.server.createCommandSourceStack(), edit).equals(List.of("add", "adventure", "all", "creative", "none", "remove", "spectator", "survival")), "the first word");
            check(suggestions(t, t.server.createCommandSourceStack(), edit + "survival cr").equals(List.of("creative")), "the second word");
            check(suggestions(t, t.server.createCommandSourceStack(), edit + "survival,creative ").equals(List.of("adventure", "spectator")), "the third word");
            check(suggestions(t, t.server.createCommandSourceStack(), edit + "add ").equals(List.of("adventure", "all", "creative", "spectator", "survival")), "right after add");
            check(suggestions(t, t.server.createCommandSourceStack(), edit + "add survival,cr").equals(List.of("creative")), "after add");
            check(suggestions(t, t.server.createCommandSourceStack(), edit + "remove spectator ").equals(List.of("adventure", "creative", "survival")), "after remove");
            check(suggestions(t, t.server.createCommandSourceStack(), edit + "all ").isEmpty(), "after all");
            t.command("solsmod-rank delete picks");
        });
    }

    private static void mode(ServerTests t, TestClient c, GameType mode) {
        t.onServer(() -> t.player(c).setGameMode(mode));
    }

    /** They type /gamemode and get it. */
    private static void switches(ServerTests t, TestClient c, GameType mode) {
        c.command("gamemode " + mode.getName());
        t.waitFor("/gamemode " + mode.getName(), () -> t.player(c).gameMode() == mode);
    }

    /** They type /gamemode, are told why not, and stay in the mode they're in. */
    private static void refused(ServerTests t, TestClient c, GameType mode, String why) {
        GameType before = t.fromServer(() -> t.player(c).gameMode());
        int told = c.chat().size();
        c.command("gamemode " + mode.getName());
        t.waitFor("\"" + why + "\"", () -> c.chat().stream().skip(told).anyMatch(m -> m.getString().contains(why)));
        check(t.fromServer(() -> t.player(c).gameMode()) == before, mode.getName() + " wasn't refused");
    }

    private static boolean canUse(ServerTests t, TestClient c) {
        return t.fromServer(() -> t.server.getCommands().getDispatcher().getRoot().getChild("gamemode").canUse(t.player(c).createCommandSourceStack()));
    }

    private static List<String> offered(ServerTests t, TestClient c) {
        return suggestions(t, t.fromServer(() -> t.player(c).createCommandSourceStack()), "gamemode ");
    }

    private static List<String> suggestions(ServerTests t, CommandSourceStack who, String command) {
        return t.fromServer(() -> {
            var dispatcher = t.server.getCommands().getDispatcher();
            return dispatcher.getCompletionSuggestions(dispatcher.parse(command, who)).join().getList().stream().map(s -> s.getText()).sorted().toList();
        });
    }

    /** Runs a command from the console and gives back what it answered. */
    private static String console(ServerTests t, String command) {
        StringBuilder said = new StringBuilder();
        CommandSource hears = new CommandSource() {
            @Override
            public void sendSystemMessage(Component m) {
                said.append(m.getString()).append('\n');
            }

            @Override
            public boolean acceptsSuccess() {
                return true;
            }

            @Override
            public boolean acceptsFailure() {
                return true;
            }

            @Override
            public boolean shouldInformAdmins() {
                return false;
            }
        };
        t.onServer(() -> t.server.getCommands().performPrefixedCommand(t.server.createCommandSourceStack().withSource(hears), command));
        return said.toString();
    }

    /** Reads the ranks from their file again, like a restart does. */
    private static void reload(ServerTests t) {
        t.onServer(() -> {
            try {
                Method load = Ranks.class.getDeclaredMethod("load");
                load.setAccessible(true);
                load.invoke(null);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }
        });
    }

    /** Waits until the player's tab name, tab order and the tag above their head all say this. */
    private static void shows(ServerTests t, TestClient c, String name, int layer, String when) {
        String tag = name.substring(0, name.indexOf(']') + 2);
        try {
            t.waitFor(when, () -> {
                ServerPlayer p = t.player(c);
                Component tab = p.getTabListDisplayName();
                var team = t.server.getScoreboard().getPlayersTeam(p.getScoreboardName());
                return tab != null && tab.getString().equals(name) && p.getTabListOrder() / 1000 == layer
                    && team != null && team.getPlayerPrefix().getString().equals(tag);
            });
        } catch (AssertionError e) {
            String got = t.fromServer(() -> {
                Component tab = t.player(c).getTabListDisplayName();
                return (tab == null ? "no rank" : tab.getString()) + ", order " + t.player(c).getTabListOrder();
            });
            check(false, when + ": expected " + name + " at layer " + layer + ", got " + got);
        }
    }
}
