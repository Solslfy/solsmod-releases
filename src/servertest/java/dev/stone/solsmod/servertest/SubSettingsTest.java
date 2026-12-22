package dev.stone.solsmod.servertest;

import static dev.stone.solsmod.servertest.ServerTests.check;

import com.mojang.brigadier.ParseResults;
import com.mojang.brigadier.suggestion.Suggestions;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;

/** /solsmod-sub: "all" changes every sub server, and copy gives one sub server another's settings. */
final class SubSettingsTest {
    static void register(Map<String, ServerTests.Test> tests) {
        tests.put("sub server settings: all and copy", t -> {
            t.command("solsmod-sub create setsa flat");
            t.command("solsmod-sub create setsb flat");

            check(run(t, "solsmod-sub create all flat").contains("\"all\" means every sub server, so it can't be a name"), "a sub server called all was allowed");
            check(run(t, "solsmod-sub rtp all off").contains("setsb RTP: /rtp off"), "rtp all didn't reach every sub server");
            check(run(t, "solsmod-sub rtp setsa radius 5000").contains("up to 5000 blocks"), "rtp radius didn't change");
            check(run(t, "solsmod-sub difficulty all hard").contains("setsb difficulty: hard"), "difficulty all didn't reach every sub server");
            check(run(t, "solsmod-sub gamemode all creative").contains("setsb game mode: creative"), "gamemode all didn't reach every sub server");
            check(run(t, "solsmod-sub lock setsa join rank op").contains("setsa join: OP+"), "lock rank didn't set");
            check(run(t, "solsmod-sub lock setsa join add Bob").contains("setsa join: OP+ or whitelist (bob)"), "lock add didn't set");
            check(run(t, "solsmod-sub lock setsb join add Carl").contains("setsb join: whitelist (carl)"), "lock add on the second sub server didn't set");

            List<String> names = suggestions(t, "solsmod-sub lock all join remove ");
            check(names.contains("bob") && names.contains("carl"), "lock all remove didn't suggest every whitelisted name: " + names);

            check(run(t, "solsmod-sub copy setsa setsa").contains("Pick a different sub server"), "copying a sub server onto itself was allowed");
            check(run(t, "solsmod-sub copy nope setsb").contains("There's no sub server called nope"), "copying from a missing sub server didn't say so");

            check(run(t, "solsmod-sub copy setsa setsb").contains("Copied setsa's settings to setsb"), "copy didn't say it copied");
            check(run(t, "solsmod-sub rtp setsb").contains("up to 5000 blocks"), "copy didn't copy the rtp radius");
            check(run(t, "solsmod-sub lock setsb").contains("setsb join: OP+ or whitelist (bob)"), "copy didn't copy the join lock (and replace setsb's own whitelist)");
            check(run(t, "solsmod-sub difficulty setsb").contains("setsb difficulty: hard"), "copy didn't copy the difficulty");
            check(run(t, "solsmod-sub gamemode setsb").contains("setsb game mode: creative"), "copy didn't copy the game mode");

            check(run(t, "solsmod-sub copy setsa all").contains("Copied setsa's settings to setsb"), "copy to all didn't copy to the other sub servers");
            check(run(t, "solsmod-sub settings all own").contains("setsb has its own Solsmod settings"), "settings all own didn't reach every sub server");
            check(run(t, "solsmod-sub settings setsa shared").contains("setsa uses the server's Solsmod settings"), "settings shared didn't apply");
            check(run(t, "solsmod-sub copy setsa setsb").contains("Copied setsa's settings to setsb"), "copy from a shared sub server didn't say it copied");
            check(run(t, "solsmod-sub settings setsb").contains("setsb uses the server's Solsmod settings"), "copying from a shared sub server didn't make the target shared");
        });
    }

    /** Runs a command as the console and returns what it printed, one line each. */
    private static String run(ServerTests t, String command) {
        return t.fromServer(() -> {
            List<String> out = new CopyOnWriteArrayList<>();
            CommandSource source = new CommandSource() {
                @Override
                public void sendSystemMessage(Component message) {
                    out.add(message.getString());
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
            t.server.getCommands().performPrefixedCommand(t.server.createCommandSourceStack().withSource(source), command);
            return String.join("\n", out);
        });
    }

    /** The names the lock command offers after `command` (the tab completion a player sees). */
    private static List<String> suggestions(ServerTests t, String command) {
        return t.fromServer(() -> {
            CommandSourceStack source = t.server.createCommandSourceStack();
            ParseResults<CommandSourceStack> parse = t.server.getCommands().getDispatcher().parse(command, source);
            Suggestions s = t.server.getCommands().getDispatcher().getCompletionSuggestions(parse).join();
            return s.getList().stream().map(x -> x.getText()).toList();
        });
    }
}
