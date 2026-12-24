package dev.stone.solsmod.agent;

import static dev.stone.solsmod.servertest.ServerTests.check;
import static dev.stone.solsmod.servertest.ServerTests.sleep;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import dev.stone.solsmod.servertest.ServerTests;
import dev.stone.solsmod.servertest.TestClient;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.server.dialog.ActionButton;
import net.minecraft.server.dialog.MultiActionDialog;
import net.minecraft.server.dialog.action.CustomAll;
import net.minecraft.server.dialog.input.TextInput;

/** /agent against a stand-in for the code agent's website that answers like the real one (SolsBot, routes/agent-site.ts). */
public final class CodeAgentTest {
    private static final String CODE = "k7mq-2xpd-9rst-hjkm-4567-wxyz";
    private static final String CLEAN = "k7mq2xpd9rsthjkm4567wxyz";

    public static void register(Map<String, ServerTests.Test> tests) {
        tests.put("code agent: only Solslfy can use it, and nobody in their name", t -> with(t, CodeAgentTest::onlyOwner));
        tests.put("code agent: the access code is typed in a window and checked", t -> with(t, CodeAgentTest::accessCode));
        tests.put("code agent: a whole conversation", t -> with(t, CodeAgentTest::conversation));
        tests.put("code agent: nothing is lost, doubled or repeated when answers go missing", t -> with(t, CodeAgentTest::missingAnswers));
        tests.put("code agent: a restart while messages are being sent", t -> with(t, CodeAgentTest::restartWhileSending));
        tests.put("code agent: a task that never got there is sent again only once", t -> with(t, CodeAgentTest::sentAgain));
        tests.put("code agent: the code stops working while it looks for a task", t -> with(t, CodeAgentTest::codeGoneWhileLooking));
        tests.put("code agent: carries on after leaving, a restart and website trouble", t -> with(t, CodeAgentTest::carriesOn));
    }

    private interface Run {
        void run(ServerTests t, Site site, TestClient sols) throws Exception;
    }

    private static void with(ServerTests t, Run run) throws Exception {
        Site site = new Site();
        URI real = AgentApi.site;
        try {
            TestClient sols = t.join("AgentSols");
            t.onServer(() -> {
                AgentApi.site = URI.create("http://127.0.0.1:" + site.http.getAddress().getPort());
                CodeAgent.owner = sols.uuid();
                delete();
                CodeAgent.load();
                t.server.getCommands().sendCommands(t.player(sols));
            });
            run.run(t, site, sols);
        } finally {
            site.http.stop(0);
            t.onServer(() -> {
                AgentApi.site = real;
                CodeAgent.owner = CodeAgent.SOLSLFY;
                delete();
                CodeAgent.load();
            });
        }
    }

    private static void delete() {
        try {
            Files.deleteIfExists(CodeAgent.FILE);
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void onlyOwner(ServerTests t, Site site, TestClient sols) throws Exception {
        connect(t, sols);
        TestClient op = t.join("AgentOp");
        t.command("op AgentOp");
        t.command("op AgentSols");

        op.command("agent do something bad");
        op.command("agent");
        op.command("execute as AgentSols run agent do something bad");
        op.command("execute as AgentSols run agent-new do something bad");
        t.command("execute as AgentSols run agent do something bad");
        // even with the key of a real button
        op.click(button(t, sols, "Send", "do something bad"));
        // a button another op made for Solslfy to click
        CompoundTag fake = new CompoundTag();
        fake.putString("key", "");
        fake.putString("do", "new");
        fake.putString("text", "do something bad");
        sols.click(new ClickEvent.Custom(CodeAgent.CLICK, Optional.of(fake)));
        sleep(1500);
        check(site.said.isEmpty(), "someone else got through to the code agent: " + site.said);
        check(op.dialog() == null, "the op got the code agent's window");
        check(!has(op, "[Code agent]"), "the op saw the code agent's messages");
        check(t.fromServer(() -> {
            var root = t.server.getCommands().getDispatcher().getRoot();
            return List.of("agent", "agent-new", "agent-stop").stream().noneMatch(n -> root.getChild(n).canUse(t.player(op).createCommandSourceStack()))
                && root.getChild("agent").canUse(t.player(sols).createCommandSourceStack());
        }), "the wrong players have the commands");

        op.command("help");
        t.waitFor("the op's /help", () -> has(op, "For Minecraft commands"));
        check(!has(op, "/agent"), "/help tells others about /agent");
        sols.command("help");
        t.waitFor("/agent in Solslfy's /help", () -> has(sols, "/agent-new - "));
        t.command("deop AgentOp");
        t.command("deop AgentSols");

        // the real account is the only one it's for
        t.onServer(() -> CodeAgent.owner = CodeAgent.SOLSLFY);
        sols.command("agent hello");
        sleep(700);
        check(site.said.isEmpty(), "an account with another id could use it");
    }

    private static void accessCode(ServerTests t, Site site, TestClient sols) throws Exception {
        sols.command("agent build a castle game");
        t.waitFor("the window that asks for the code", () -> sols.dialog() != null);
        check(input(sols).label().getString().equals("Access code"), "it didn't ask for the code first");

        sols.click(button(t, sols, "Connect", "  "));
        t.waitFor("a hint that nothing was typed", () -> has(sols, "Type your access code first"));
        sols.command("agent");
        t.waitFor("the window again", () -> sols.dialog() != null);
        sols.click(button(t, sols, "Connect", "wrong code"));
        t.waitFor("why the code doesn't work", () -> has(sols, "That code doesn't work"));
        check(saved().get("code").getAsString().isEmpty(), "a wrong code was saved");

        sols.command("agent");
        t.waitFor("the window after a wrong code", () -> sols.dialog() != null);
        sols.click(button(t, sols, "Connect", " K7MQ 2xpd-9rst-hjkm-4567-wxyz\r\n"));
        t.waitFor("being connected", () -> has(sols, "Connected to your code agent"));
        t.waitFor("the window with the message from before", () -> sols.dialog() != null);
        check(input(sols).initial().equals("build a castle game"), "what was typed before the code is gone");
        check(site.said.isEmpty(), "it was sent without pressing Send");
        check(saved().get("code").getAsString().equals(CLEAN), "the code wasn't saved");
        check(!t.server.isDedicatedServer() || !System.getProperty("os.name").equals("Linux")
            || Files.getPosixFilePermissions(CodeAgent.FILE).size() == 2, "others on the machine can read the code");
        sols.click(button(t, sols, "Send", input(sols).initial()));
        t.waitFor("the task", () -> site.said.contains("new: build a castle game"));

        // turned off or replaced in the Admin Panel
        site.code = "another";
        t.waitFor("being told that the code stopped working", () -> count(sols, "That code doesn't work") == 2);
        sleep(1000);
        check(saved().get("code").getAsString().isEmpty(), "a code that doesn't work was kept");
        check(count(sols, "That code doesn't work") == 2, "it kept saying that the code doesn't work");
        sols.command("agent");
        t.waitFor("being asked for a new code", () -> sols.dialog() != null && input(sols).label().getString().equals("Access code"));
    }

    private static void conversation(ServerTests t, Site site, TestClient sols) throws Exception {
        connect(t, sols);
        TestClient other = t.join("AgentOther");
        sols.command("agent-stop");
        t.waitFor("nothing to stop", () -> has(sols, "It isn't working on anything from here."));

        // two at once: one task, in order
        site.slow = 400;
        sols.command("agent make pearls faster");
        sols.command("agent and louder");
        t.waitFor("both messages", () -> site.said.size() == 2);
        check(site.said.equals(List.of("new: make pearls faster", "T1: and louder")), "two quick messages: " + site.said);
        site.slow = 0;

        site.task("T1").message("agent", "**Done**, PR `#12` is open: https://github.com/a/b/pull/12.", "2026-01-01T00:00:00Z");
        t.waitFor("its answer", () -> has(sols, "[Code agent] Done, PR #12 is open: https://github.com/a/b/pull/12."));
        Component answer = last(sols, "PR #12 is open");
        check(style(answer, "Done").isBold(), "bold text isn't bold");
        check(style(answer, "#12").getClickEvent() instanceof ClickEvent.CopyToClipboard c && c.value().equals("#12"), "code can't be copied");
        check(style(answer, "https://github.com/a/b/pull/12").getClickEvent() instanceof ClickEvent.OpenUrl u
            && u.uri().toString().equals("https://github.com/a/b/pull/12"), "the link doesn't open");
        // the last thing it wrote while working is its answer too
        site.task("T1").message("agent", "**Done**, PR `#12` is open: https://github.com/a/b/pull/12.", "2026-01-01T00:00:09Z");

        // a question with options
        site.task("T1").ask("q1", "Which colour?", "Red", "Blue");
        t.waitFor("its question", () -> has(sols, "Which colour?"));
        check(count(sols, "PR #12 is open") == 1, "the same answer was shown twice");
        Component question = last(sols, "Which colour?");
        check(question.getString().contains("1. Red\n2. Blue"), "the options are missing: " + question.getString());
        ClickEvent.Custom blue = (ClickEvent.Custom)style(question, "2. Blue").getClickEvent();
        sols.click(blue);
        t.waitFor("the picked option", () -> site.said.contains("T1 picked 1 of q1"));
        t.waitFor("that it's answered", () -> has(sols, "Answered."));
        sols.click(blue);
        t.waitFor("that it was answered before", () -> has(sols, "That question was already answered."));
        site.task("T1").message("agent", "Blue it is.", "2026-01-01T00:01:00Z");
        t.waitFor("the next answer", () -> has(sols, "Blue it is."));
        check(count(sols, "Which colour?") == 1, "the question was shown again once it was answered");

        // the window: what it's doing, and a message with several lines
        site.task("T1").working(40, "Running tests");
        window(t, sols, "Working on it (40%: Running tests)");
        check(sols.dialog().common().body().toString().contains("Name of T1"), "the window doesn't say which task it is");
        String lines = "first line\nsecond \"line\" \u00e9 " + "x".repeat(5000);
        sols.click(button(t, sols, "Send", lines));
        t.waitFor("the message with several lines", () -> site.said.contains("T1: " + lines));
        sols.command("agent");
        t.waitFor("the window", () -> sols.dialog() != null);
        sols.click(button(t, sols, "Stop it", ""));
        t.waitFor("being stopped", () -> site.said.contains("T1 stopped"));
        sols.command("agent-stop");
        t.waitFor("nothing left to stop", () -> has(sols, "It isn't working on anything right now."));

        // a new task: the old one's question and answers are over
        sols.command("agent-new something else");
        t.waitFor("the second task", () -> site.said.contains("new: something else"));
        sols.click(blue);
        t.waitFor("the old question to be over", () -> has(sols, "That question is from an earlier task."));
        site.task("T2").message("agent", "y".repeat(3000), "2026-01-01T00:02:00Z");
        t.waitFor("a long answer to be cut", () -> has(sols, "yyy... Read the rest"));
        // closed: the next message is a new task
        site.task("T2").status("closed");
        window(t, sols, "Tell it what to build");
        sols.command("agent third thing");
        t.waitFor("the third task", () -> site.said.contains("new: third thing"));
        check(!has(other, "[Code agent]"), "someone else saw the conversation");
    }

    private static void missingAnswers(ServerTests t, Site site, TestClient sols) throws Exception {
        connect(t, sols);
        // the task got there, the answer about it didn't
        site.lose = true;
        sols.command("agent build a shop");
        t.waitFor("the task to be found after all", () -> has(sols, "Sent. It answers here"));
        check(!has(sols, "Your message is kept"), "it offered to send a task again that got there");
        sols.command("agent with a roof");
        t.waitFor("the message to be found after all", () -> has(sols, "Sent to this task."));
        site.lose = false;
        check(site.said.equals(List.of("new: build a shop", "T1: with a roof")), "sent more than once: " + site.said);

        // what it wrote before a question comes back with another time once it asked
        site.task("T1").message("agent", "I looked at the shop.", "2026-01-01T00:00:00Z");
        t.waitFor("what it wrote", () -> has(sols, "I looked at the shop."));
        site.task("T1").ask("q1", "How big?", "Small", "Huge");
        t.waitFor("its question", () -> has(sols, "How big?"));
        site.task("T1").replace("I looked at the shop.", "2026-01-01T00:00:05Z");
        int reads = site.reads;
        t.waitFor("the task to be read again", () -> site.reads > reads + 1);
        check(count(sols, "I looked at the shop.") == 1, "what it wrote before the question was shown again");

        // the website goes away right after it got a new task: found again later, also after a restart
        site.lose = true;
        site.brokenAfterSend = true;
        sols.command("agent-new build a pool");
        t.waitFor("that it'll look later", () -> has(sols, "I'll look whether it got that"));
        t.onServer(() -> CodeAgent.load());
        site.lose = site.brokenAfterSend = site.broken = false;
        t.waitFor("the task to be found once it's back", () -> has(sols, "It did get your last task"));
        site.task("T2").message("agent", "The pool is ready.", "2026-01-01T00:01:00Z");
        t.waitFor("the found task's answer", () -> has(sols, "The pool is ready."));
        check(inWindow(sols).isEmpty(), "a task that got there was kept to send again");

        // sent again from the window before it knew: still only once
        site.lose = true;
        site.brokenAfterSend = true;
        sols.command("agent-new build a zoo");
        t.waitFor("that it'll look later again", () -> count(sols, "I'll look whether it got that") == 2);
        ClickEvent.Custom again = button(t, sols, "Send as a new task", "build a zoo");
        site.lose = site.brokenAfterSend = site.broken = false;
        sols.click(again);
        t.waitFor("the zoo to be found", () -> count(sols, "It did get your last task") == 2);
        sleep(1000);
        check(site.said.stream().filter(s -> s.contains("zoo")).count() == 1, "the zoo was sent twice: " + site.said);

        // the same, sent again while it's already looking
        site.lose = site.brokenAfterSend = true;
        sols.command("agent-new build a gym");
        t.waitFor("that it'll look for the gym", () -> count(sols, "I'll look whether it got that") == 3);
        site.holdReads = true;
        site.lose = site.brokenAfterSend = site.broken = false;
        t.waitFor("it to look for the gym", () -> site.heldReads > 0);
        sols.command("agent-new build a gym");
        sleep(500);
        site.holdReads = false;
        t.waitFor("the gym to be found", () -> count(sols, "It did get your last task") == 3);
        sleep(2000);
        check(site.said.stream().filter(s -> s.contains("gym")).count() == 1, "the gym was sent twice: " + site.said);

        // two that couldn't be sent are both kept
        site.broken = true;
        sols.command("agent one");
        sols.command("agent two");
        t.waitFor("both to be kept", () -> count(sols, "Your message is kept") == 2);
        site.broken = false;
        sols.command("agent three");
        t.waitFor("the next message", () -> site.said.contains("T4: three"));
        sols.command("agent");
        t.waitFor("the window with both", () -> sols.dialog() != null);
        check(input(sols).initial().equals("one\n\ntwo"), "kept: " + input(sols).initial());
        sols.click(button(t, sols, "Send", input(sols).initial()));
        t.waitFor("both to be sent", () -> site.said.contains("T4: one\n\ntwo"));
        sols.command("agent");
        t.waitFor("the window after that", () -> sols.dialog() != null);
        check(input(sols).initial().isEmpty(), "what was sent is still in the window");
    }

    private static void restartWhileSending(ServerTests t, Site site, TestClient sols) throws Exception {
        connect(t, sols);
        // the server stops while one is on its way (it never gets there) and another waits for it
        site.hold = site.drop = true;
        sols.command("agent-new build a barn");
        sols.command("agent paint it red");
        t.waitFor("the first one to be on its way", () -> site.held == 1);
        sleep(300);
        t.onServer(CodeAgent::load); // what a restart does
        site.hold = false;
        t.waitFor("that the barn never got there", () -> has(sols, "It didn't get your last task: /agent opens it again."));
        check(site.said.isEmpty(), "it was sent by itself after the restart: " + site.said);
        site.drop = false;
        check(inWindow(sols).equals("build a barn\n\npaint it red"), "kept over the restart: " + inWindow(sols));
        sols.click(button(t, sols, "Send", "build a barn"));
        t.waitFor("the barn", () -> site.said.equals(List.of("new: build a barn")) && has(sols, "Sent. "));

        // this time it does get there, only the answer about it doesn't come before the restart
        site.hold = true;
        sols.command("agent make it blue");
        sols.command("agent and taller");
        t.waitFor("the message to be there", () -> site.said.contains("T1: make it blue"));
        sleep(300);
        t.onServer(CodeAgent::load);
        site.hold = false;
        t.waitFor("the message to be found", () -> has(sols, "It did get your last message"));
        check(inWindow(sols).equals("and taller"), "only what waited should be kept: " + inWindow(sols));
        check(site.said.size() == 2, "sent twice: " + site.said);

        // an answer to its question, typed as a number, which the website shows as the option
        site.task("T1").ask("q1", "Which roof?", "Flat", "Round");
        t.waitFor("its question", () -> has(sols, "Which roof?"));
        site.lose = true;
        sols.command("agent 2");
        t.waitFor("the answer to be found", () -> has(sols, "Sent to this task."));
        site.lose = false;
        check(site.said.size() == 3, "the answer was sent twice: " + site.said);
        // joining again with a question still open: it's asked again
        site.task("T1").ask("q2", "Which door?", "Oak", "Iron");
        t.waitFor("the next question", () -> has(sols, "Which door?"));
        t.leave(sols);
        TestClient back = t.join("AgentSols");
        t.waitFor("the open question again", () -> has(back, "Which door?"));
        check(!has(back, "Which roof?"), "an answered question was asked again");
        check(has(back, "There's a message that wasn't sent"), "it doesn't say that something wasn't sent");
    }

    private static void sentAgain(ServerTests t, Site site, TestClient sols) throws Exception {
        connect(t, sols);
        site.drop = site.brokenAfterSend = true;
        sols.command("agent-new build a mill");
        t.waitFor("that it'll look later", () -> has(sols, "I'll look whether it got that"));
        site.drop = site.brokenAfterSend = site.broken = false;
        sols.command("agent-new build a mill");
        t.waitFor("the mill", () -> site.said.contains("new: build a mill") && has(sols, "Sent. "));
        check(!has(sols, "opens it again"), "it offered to send again what was being sent");
        check(inWindow(sols).isEmpty(), "what was sent is still in the window: " + inWindow(sols));
        check(site.said.size() == 1, "sent twice: " + site.said);

        // typed again while it's already looking
        site.drop = site.brokenAfterSend = true;
        sols.command("agent-new build a barn");
        t.waitFor("that it'll look for the barn", () -> count(sols, "I'll look whether it got that") == 2);
        int before = site.heldReads;
        site.holdReads = true;
        site.drop = site.brokenAfterSend = site.broken = false;
        t.waitFor("it to look for the barn", () -> site.heldReads > before);
        sols.command("agent-new build a barn");
        sleep(500);
        site.holdReads = false;
        t.waitFor("the barn", () -> site.said.contains("new: build a barn") && count(sols, "Sent. ") == 2);
        check(!has(sols, "opens it again"), "it offered to open again what was already being sent again");
        check(inWindow(sols).isEmpty(), "what was sent while it looked is still in the window: " + inWindow(sols));
        check(site.said.size() == 2, "the barn was sent twice: " + site.said);

        // the same when it's clear that it didn't get there
        site.broken = true;
        sols.command("agent with sails");
        t.waitFor("that it's kept", () -> has(sols, "Your message is kept"));
        site.broken = false;
        sols.command("agent with sails");
        t.waitFor("the message", () -> has(sols, "Sent to this task."));
        check(inWindow(sols).isEmpty(), "what was typed again is still in the window: " + inWindow(sols));

        // more than fits in one window: the rest comes in the next one
        String a = "a".repeat(5000);
        String b = "b".repeat(5000);
        site.broken = true;
        sols.click(button(t, sols, "Send", a));
        sols.click(button(t, sols, "Send", b));
        t.waitFor("both to be kept", () -> count(sols, "Your message is kept") == 3);
        site.broken = false;
        check(inWindow(sols).equals(a), "the first window doesn't have the first message");
        sols.click(button(t, sols, "Send", a));
        t.waitFor("the first", () -> site.said.contains("T2: " + a));
        check(inWindow(sols).equals(b), "the second message is gone");
    }

    private static void codeGoneWhileLooking(ServerTests t, Site site, TestClient sols) throws Exception {
        connect(t, sols);
        site.lose = site.brokenAfterSend = true;
        sols.command("agent-new build a dock");
        t.waitFor("that it'll look later", () -> has(sols, "I'll look whether it got that"));
        site.code = "another";
        site.lose = site.brokenAfterSend = site.broken = false;
        t.waitFor("being told that the code stopped working", () -> has(sols, "That code doesn't work"));
        sols.command("agent");
        t.waitFor("being asked for a new code", () -> sols.dialog() != null && input(sols).label().getString().equals("Access code"));
        sols.click(button(t, sols, "Connect", "another"));
        t.waitFor("the dock to be found with the new code", () -> has(sols, "It did get your last task"));
        check(site.said.equals(List.of("new: build a dock")), "sent twice: " + site.said);
    }

    private static void carriesOn(ServerTests t, Site site, TestClient first) throws Exception {
        connect(t, first);
        first.command("agent fix the lobby");
        t.waitFor("the task", () -> site.said.size() == 1 && has(first, "Sent. "));
        site.task("T1").message("agent", "Looking at it.", "2026-01-01T00:00:00Z");
        t.waitFor("its first answer", () -> has(first, "Looking at it."));
        t.leave(first);
        site.task("T1").message("agent", "Fixed while you were away.", "2026-01-01T00:01:00Z");
        site.task("T1").ask("q9", "Publish it?");
        int reads = site.reads;
        sleep(5000);
        check(site.reads <= reads + 1, "it kept asking the website with Solslfy offline");
        t.onServer(CodeAgent::load); // what a restart does

        TestClient sols = t.join("AgentSols");
        t.waitFor("what it said meanwhile", () -> has(sols, "Fixed while you were away.") && has(sols, "Publish it?"));
        check(!has(sols, "Looking at it."), "an answer from before the restart was shown again");
        check(last(sols, "Publish it?").getString().contains("Answer with /agent <your answer>"), "it doesn't say how to answer");

        // the website is down for a moment (it's updating): nothing is lost, and the message is kept
        site.broken = true;
        sleep(11000);
        sols.command("agent yes please");
        t.waitFor("that it couldn't be sent", () -> has(sols, "The code agent's website has a problem right now."));
        t.waitFor("that it's kept", () -> has(sols, "Your message is kept"));
        site.broken = false;
        sols.command("agent");
        t.waitFor("the window with the message", () -> sols.dialog() != null && input(sols).initial().equals("yes please"));
        sols.click(button(t, sols, "Send", input(sols).initial()));
        t.waitFor("the message in the same task", () -> site.said.contains("T1: yes please"));

        // its thread was deleted
        site.tasks.remove("T1");
        t.waitFor("that the task is gone", () -> has(sols, "This task isn't here any more."));
        sols.command("agent start over");
        t.waitFor("a new task instead", () -> site.said.contains("new: start over"));
        check(count(sols, "This task isn't here any more.") == 1, "it kept saying that the task is gone");
    }

    // the player's side

    private static void connect(ServerTests t, TestClient sols) {
        sols.command("agent");
        t.waitFor("the window that asks for the code", () -> sols.dialog() != null);
        sols.click(button(t, sols, "Connect", CODE));
        t.waitFor("being connected", () -> has(sols, "Connected to your code agent"));
    }

    /** What /agent has in its box now. */
    private static String inWindow(TestClient c) {
        c.command("agent");
        sleep(1000);
        check(c.dialog() != null, "/agent doesn't open its window");
        return input(c).initial();
    }

    private static TextInput input(TestClient c) {
        return (TextInput)c.dialog().common().inputs().getFirst().control();
    }

    /** What the real client sends for this button of the open window, with this text typed in it. */
    private static ClickEvent.Custom button(ServerTests t, TestClient c, String label, String typed) {
        if (c.dialog() == null) {
            c.command("agent");
            t.waitFor("the window", () -> c.dialog() != null);
        }
        for (ActionButton b : ((MultiActionDialog)c.dialog()).actions()) {
            if (b.button().label().getString().equals(label)) {
                CustomAll action = (CustomAll)b.action().orElseThrow();
                CompoundTag payload = action.additions().orElseThrow().copy();
                payload.putString(c.dialog().common().inputs().getFirst().key(), typed);
                return new ClickEvent.Custom(action.id(), Optional.of(payload));
            }
        }
        throw new AssertionError("no button \"" + label + "\" in the window");
    }

    /** Opens the window until it says this, once a second (faster is kicked for spamming). */
    private static void window(ServerTests t, TestClient c, String text) {
        for (int i = 0; c.dialog() == null || !c.dialog().common().body().toString().contains(text); i++) {
            check(i < 30, "the window never said \"" + text + "\"");
            c.command("agent");
            sleep(1000);
        }
    }

    private static boolean has(TestClient c, String text) {
        return count(c, text) > 0;
    }

    private static long count(TestClient c, String text) {
        return c.chat().stream().filter(m -> m.getString().contains(text)).count();
    }

    private static Component last(TestClient c, String text) {
        return c.chat().stream().filter(m -> m.getString().contains(text)).reduce((a, b) -> b).orElseThrow();
    }

    /** The style of the part that says exactly this. */
    private static Style style(Component message, String part) {
        return message.visit((style, text) -> text.strip().equals(part) ? Optional.of(style) : Optional.empty(), Style.EMPTY)
            .orElseThrow(() -> new AssertionError("\"" + part + "\" isn't a part of \"" + message.getString() + "\""));
    }

    private static JsonObject saved() throws IOException {
        return JsonParser.parseString(Files.readString(CodeAgent.FILE)).getAsJsonObject();
    }

    /** The code agent's website. */
    private static final class Site {
        private static final String LOST = "{\"error\":\"SolsBot isn't answering right now. Try again in a minute.\"}";
        final HttpServer http = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        final Map<String, Task> tasks = new ConcurrentHashMap<>();
        final List<String> said = new CopyOnWriteArrayList<>();
        volatile String code = CLEAN;
        volatile boolean broken;
        /** Does what it's asked, but the answer about it gets lost. */
        volatile boolean lose;
        volatile boolean brokenAfterSend;
        /** Never gets what's sent. */
        volatile boolean drop;
        /** Doesn't answer about what's sent for now. */
        volatile boolean hold;
        volatile int held;
        /** Doesn't answer what's asked (instead of sent) for now. */
        volatile boolean holdReads;
        volatile int heldReads;
        volatile int slow;
        volatile int reads;

        Site() throws IOException {
            this.http.createContext("/", x -> {
                try {
                    answer(x);
                } catch (RuntimeException e) {
                    send(x, 500, "{\"error\":\"internal\"}");
                }
            });
            this.http.setExecutor(Executors.newCachedThreadPool(r -> {
                Thread thread = new Thread(r, "Code agent test website");
                thread.setDaemon(true);
                return thread;
            }));
            this.http.start();
        }

        Task task(String id) {
            return this.tasks.get(id);
        }

        private void hold() {
            this.held++;
            while (this.hold) {
                sleep(50);
            }
        }

        private void answer(HttpExchange x) throws IOException {
            String body = new String(x.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            if (this.broken) {
                send(x, 404, "<html>Not found</html>");
                return;
            }
            if (!("solsbot_agent_code=" + this.code).equals(x.getRequestHeaders().getFirst("Cookie"))) {
                send(x, 401, "{\"error\":\"That code doesn't work. Check it, or make a new one in the Admin Panel under Code agent.\"}");
                return;
            }
            String[] path = x.getRequestURI().getPath().substring("/api/agent/tasks".length()).split("/");
            boolean post = x.getRequestMethod().equals("POST");
            while (!post && this.holdReads) {
                this.heldReads++;
                sleep(50);
            }
            if (post && this.drop) {
                hold();
                this.broken = this.brokenAfterSend;
                send(x, 502, LOST);
                return;
            }
            if (path.length < 2) {
                if (post) {
                    String text = JsonParser.parseString(body).getAsJsonObject().get("text").getAsString();
                    sleep(this.slow);
                    String id = "T" + (this.said.stream().filter(s -> s.startsWith("new: ")).count() + 1);
                    this.tasks.put(id, new Task(id));
                    this.task(id).message("you", text, null);
                    this.said.add("new: " + text);
                    hold();
                    this.broken = this.brokenAfterSend;
                    if (this.lose) {
                        send(x, 502, LOST);
                        return;
                    }
                    send(x, 201, "{\"id\":\"" + id + "\"}");
                } else {
                    JsonArray list = new JsonArray();
                    this.tasks.values().forEach(k -> list.add(JsonParser.parseString(k.json())));
                    JsonObject all = new JsonObject();
                    all.add("tasks", list);
                    send(x, 200, all.toString());
                }
                return;
            }
            Task task = this.tasks.get(path[1]);
            if (task == null) {
                send(x, 404, "{\"error\":\"This task isn't here any more. Send a new one.\"}");
            } else if (path.length == 2) {
                this.reads++;
                send(x, 200, task.json());
            } else if (path[2].equals("stop")) {
                if (!task.json().contains("\"status\":\"working\"")) {
                    send(x, 409, "{\"error\":\"It isn't working on anything right now.\"}");
                    return;
                }
                task.status("idle");
                this.said.add(path[1] + " stopped");
                send(x, 204, null);
            } else {
                JsonObject o = JsonParser.parseString(body).getAsJsonObject();
                if (o.has("option")) {
                    if (!task.answer(o.get("questionId").getAsString())) {
                        send(x, 409, "{\"error\":\"That question was already answered.\"}");
                        return;
                    }
                    this.said.add(path[1] + " picked " + o.get("option").getAsInt() + " of " + o.get("questionId").getAsString());
                } else {
                    task.message("you", task.answerWith(o.get("text").getAsString()), null);
                    this.said.add(path[1] + ": " + o.get("text").getAsString());
                    hold();
                    if (this.lose) {
                        send(x, 502, LOST);
                        return;
                    }
                }
                send(x, 204, null);
            }
        }

        private static void send(HttpExchange x, int status, String body) throws IOException {
            byte[] bytes = body == null ? new byte[0] : body.getBytes(StandardCharsets.UTF_8);
            x.sendResponseHeaders(status, body == null ? -1 : bytes.length);
            if (body != null) {
                x.getResponseBody().write(bytes);
            }
            x.close();
        }
    }

    private static final class Task {
        private final JsonObject json = new JsonObject();

        Task(String id) {
            this.json.addProperty("id", id);
            this.json.addProperty("title", "Name of " + id);
            this.json.addProperty("status", "working");
            this.json.addProperty("url", "https://discord.com/channels/1/2");
            this.json.add("messages", new JsonArray());
            this.json.add("live", null);
            this.json.add("question", null);
        }

        synchronized String json() {
            return this.json.toString();
        }

        synchronized void status(String status) {
            this.json.addProperty("status", status);
        }

        synchronized void message(String from, String text, String at) {
            JsonObject m = new JsonObject();
            m.addProperty("from", from);
            m.addProperty("text", text);
            m.addProperty("at", at);
            this.json.getAsJsonArray("messages").add(m);
        }

        /** The same words, now with another time. */
        synchronized void replace(String text, String at) {
            for (var m : this.json.getAsJsonArray("messages")) {
                if (m.getAsJsonObject().get("text").getAsString().equals(text)) {
                    m.getAsJsonObject().addProperty("at", at);
                }
            }
        }

        synchronized void ask(String id, String text, String... options) {
            JsonObject q = new JsonObject();
            q.addProperty("id", id);
            q.addProperty("text", text);
            q.add("plan", new JsonArray());
            JsonArray all = new JsonArray();
            List.of(options).forEach(all::add);
            q.add("options", all);
            this.json.add("question", q);
            status("waiting");
        }

        synchronized boolean answer(String id) {
            if (!this.json.get("question").isJsonObject() || !this.json.getAsJsonObject("question").get("id").getAsString().equals(id)) {
                return false;
            }
            // once it's answered, it's part of the conversation
            message("agent", this.json.getAsJsonObject("question").get("text").getAsString(), null);
            this.json.add("question", null);
            status("working");
            return true;
        }

        /** What's typed while it asks something is the answer: the number of an option counts as that option. */
        synchronized String answerWith(String text) {
            if (!this.json.get("question").isJsonObject()) {
                return text;
            }
            JsonObject q = this.json.getAsJsonObject("question");
            JsonArray options = q.getAsJsonArray("options");
            answer(q.get("id").getAsString());
            return text.matches("[1-9]") && Integer.parseInt(text) <= options.size() ? options.get(Integer.parseInt(text) - 1).getAsString() : text;
        }

        synchronized void working(int percent, String now) {
            JsonObject progress = new JsonObject();
            progress.addProperty("percent", percent);
            progress.addProperty("now", now);
            JsonObject live = new JsonObject();
            live.add("waiting", null);
            live.add("progress", progress);
            this.json.add("live", live);
            status("working");
        }
    }

    private CodeAgentTest() {
    }
}
