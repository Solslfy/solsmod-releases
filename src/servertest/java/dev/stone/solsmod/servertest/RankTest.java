package dev.stone.solsmod.servertest;

import static dev.stone.solsmod.servertest.ServerTests.check;

import java.util.Map;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

/** /solsmod-rank: an op with a rank above OP shows that rank (tab list, tab order, above the head); below OP they show OP. */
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
