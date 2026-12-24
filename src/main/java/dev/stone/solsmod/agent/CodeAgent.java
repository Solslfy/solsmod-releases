package dev.stone.solsmod.agent;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.zack858.orbitalstrikewemmbu.OrbitalStrikeWemmbuMod;
import dev.stone.solsmod.mixin.CommandSourceAccessor;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.Holder;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.dialog.ActionButton;
import net.minecraft.server.dialog.CommonButtonData;
import net.minecraft.server.dialog.CommonDialogData;
import net.minecraft.server.dialog.DialogAction;
import net.minecraft.server.dialog.Input;
import net.minecraft.server.dialog.MultiActionDialog;
import net.minecraft.server.dialog.action.CustomAll;
import net.minecraft.server.dialog.body.DialogBody;
import net.minecraft.server.dialog.body.PlainMessage;
import net.minecraft.server.dialog.input.TextInput;
import net.minecraft.server.level.ServerPlayer;

/**
 * Talking to the owner's code agent from the game (/agent): it sends tasks to the code agent's website (AgentApi) and
 * says its answers and questions in the owner's chat. Only for the Minecraft account Solslfy: nobody else has the
 * commands, and nobody (ops, /execute as, command blocks, signs, the AI assistant) can use them in their name.
 *
 * The access code is typed in a window, never in chat, and saved with the current task in config/solsmod-agent.json, so
 * a restart (the code agent updating this very mod) carries on with it. Everything here runs on the server's thread.
 */
public final class CodeAgent {
    /** The Minecraft account Solslfy. Its id, not its name: names can be changed, and typed on a server without logins. */
    static final UUID SOLSLFY = UUID.fromString("20e5eeb7-b5e7-47d1-a8b9-87d81de21f5f");
    public static final Identifier CLICK = Identifier.fromNamespaceAndPath("solsmod", "code_agent");
    static final Path FILE = FabricLoader.getInstance().getConfigDir().resolve("solsmod-agent.json");
    /** The longest answer shown in chat, the rest is a click away. */
    private static final int MAX_SHOWN = 2000;
    private static final long WORKING_MS = 4000L;
    private static final long QUIET_MS = 10000L;
    private static final int WIDTH = 320;
    /** Only the server tests change it. */
    static UUID owner = SOLSLFY;

    // saved
    private static String code = "";
    /** Goes along with every button, so only windows and messages made here work, not ones another op makes. */
    private static String buttons = "";
    private static String task = "";
    private static String title = "";
    private static String status = "";
    /** The task's answers and questions that were already shown: which message, and what it said. */
    private static final Map<String, String> SEEN = new LinkedHashMap<>();
    /** What couldn't be sent, for the next window. */
    private static final List<String> DRAFTS = new ArrayList<>();
    /** What's still to be sent. After a restart it's for the next window too. */
    private static final List<Message> WAITING = new ArrayList<>();
    /** What was sent and has no answer yet: it may have got there, so it's looked up before it's ever sent again. */
    private static Unsure unsure;

    /** The last one of those that had got there after all. */
    private static Unsure found;

    /** Something Solslfy wrote. Not a record: the same words twice are two messages. */
    private static final class Message {
        final String text;

        Message(String text) {
            this.text = text;
        }
    }

    /**
     * How to find out whether a message got there. A new task (`task` is ""): one that's newer than `newest` starts with it.
     * Else the task has `shown` (how the website shows it) more than `times` times now.
     */
    private record Unsure(String text, String task, String newest, String shown, int times) {
    }

    private static String nowDoing = "";
    private static String lastShown = "";
    /** Solslfy just joined: a question that's still open is asked again, the one from before may be gone from their chat. */
    private static boolean askAgain;
    /** They still have to hear that something wasn't sent. */
    private static boolean remind;
    /** Counts the times this started: what was still on its way from before is dropped. */
    private static int life;
    /** The server this belongs to: an answer that comes after it closed (or in the next world) is dropped. */
    private static volatile MinecraftServer current;
    /** One thing is sent at a time, so two quick messages land in one task in the right order. */
    private static CompletableFuture<?> sending = CompletableFuture.completedFuture(null);
    private static boolean reading;
    private static long nextRead;

    public static void register() {
        CommandRegistrationCallback.EVENT.register((d, ctx, env) -> {
            d.register(Commands.literal("agent").requires(CodeAgent::isOwner)
                .executes(c -> open(c.getSource().getPlayerOrException()))
                .then(Commands.argument("message", StringArgumentType.greedyString())
                    .executes(c -> say(c.getSource().getPlayerOrException(), StringArgumentType.getString(c, "message"), false))));
            d.register(Commands.literal("agent-new").requires(CodeAgent::isOwner)
                .then(Commands.argument("task", StringArgumentType.greedyString())
                    .executes(c -> say(c.getSource().getPlayerOrException(), StringArgumentType.getString(c, "task"), true))));
            d.register(Commands.literal("agent-stop").requires(CodeAgent::isOwner)
                .executes(c -> stop(c.getSource().getPlayerOrException())));
        });
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            current = server;
            load();
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            // a message that's on its way still gets its answer
            long until = System.currentTimeMillis() + 5000L;
            server.managedBlock(() -> sending.isDone() || System.currentTimeMillis() > until);
            current = null;
        });
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            if (handler.getPlayer().getUUID().equals(owner)) {
                nextRead = System.currentTimeMillis() + 3000L; // what it said meanwhile
                askAgain = true;
                remind = true;
            }
        });
        ServerTickEvents.END_SERVER_TICK.register(CodeAgent::tick);
    }

    /** Solslfy themselves typed this (or clicked it): not someone running a command as them. */
    static boolean isOwner(CommandSourceStack source) {
        ServerPlayer p = source.getPlayer();
        return p != null && p.getUUID().equals(owner) && ((CommandSourceAccessor)source).solsmod$source() == p.commandSource();
    }

    // what the player does

    private static int open(ServerPlayer p) {
        if (code.isEmpty()) {
            askCode(p);
            return 1;
        }
        List<DialogBody> body = new ArrayList<>();
        List<ActionButton> actions = new ArrayList<>();
        boolean going = continues();
        if (going) {
            body.add(line(Component.literal(title.isEmpty() ? "Your task" : title).withStyle(ChatFormatting.GOLD)));
            body.add(line(Component.literal(statusText()).withStyle(ChatFormatting.GRAY)));
            if (!lastShown.isEmpty()) {
                body.add(line(AgentText.of(lastShown.length() > 400 ? lastShown.substring(0, 400) + "..." : lastShown)));
            }
            actions.add(button("Send", null, "send"));
            actions.add(button("Send as a new task", "Leaves this task as it is and starts another one", "new"));
            if (working()) {
                actions.add(button("Stop it", "Stops what it's doing now", "stop"));
            }
        } else {
            body.add(line(Component.literal("Tell it what to build, change or fix. It answers in your chat.").withStyle(ChatFormatting.GRAY)));
            actions.add(button("Send", null, "new"));
        }
        for (int i = 0; i < actions.size(); i++) {
            actions.set(i, withDraft(actions.get(i)));
        }
        actions.add(button("Access code", "Change the code this server uses", "code"));
        show(p, "Code agent", body, new Input("text", new TextInput(WIDTH, Component.literal(going ? "Your message" : "What do you want done?"), true, draft(),
            AgentApi.MAX_CHARS, Optional.of(new TextInput.MultilineOptions(Optional.empty(), Optional.of(100))))), actions);
        return 1;
    }

    private static void askCode(ServerPlayer p) {
        show(p, "Code agent: access code", List.of(
            line(Component.literal("Make one in SolsBot's Admin Panel: Code agent, Website.").withStyle(ChatFormatting.GRAY)),
            line(Component.literal("It's saved on this server, and whoever has it can use your code agent. Only type it on your own server.").withStyle(ChatFormatting.YELLOW))
        ), new Input("text", new TextInput(WIDTH, Component.literal("Access code"), true, "", 200, Optional.empty())), List.of(button("Connect", null, "connect")));
    }

    /** A button of one of the windows, or an answer to a question in chat. */
    public static void clicked(ServerPlayer p, Tag payload) {
        if (!p.getUUID().equals(owner) || !(payload instanceof CompoundTag tag) || buttons.isEmpty() || !buttons.equals(tag.getStringOr("key", ""))) {
            return;
        }
        String text = tag.getStringOr("text", "");
        switch (tag.getStringOr("do", "")) {
            case "send", "new" -> {
                String draft = draft();
                if (!draft.isEmpty() && canSend(text) && tag.getStringOr("draft", "").equals(key(draft))) {
                    DRAFTS.subList(0, inWindow()).clear(); // they were in this window
                }
                say(p, text, tag.getStringOr("do", "").equals("new"));
            }
            case "stop" -> stop(p);
            case "code" -> askCode(p);
            case "connect" -> connect(p, text);
            case "pick" -> pick(p, tag.getStringOr("task", ""), tag.getStringOr("question", ""), tag.getIntOr("option", -1));
            default -> {
            }
        }
    }

    private static void connect(ServerPlayer p, String typed) {
        String c = AgentApi.cleanCode(typed);
        if (c.isEmpty()) {
            tell(p.level().getServer(), Component.literal("Type your access code first: /agent").withStyle(ChatFormatting.RED));
            return;
        }
        MinecraftServer server = p.level().getServer();
        inOrder(server, () -> AgentApi.check(c), () -> {
            code = c;
            save();
            nextRead = 0L;
            tell(server, Component.literal("Connected to your code agent. Tell it something: /agent <message>").withStyle(ChatFormatting.GREEN));
            ServerPlayer now = player(server);
            if (!DRAFTS.isEmpty() && now != null) {
                open(now); // what they wanted to say before it asked for the code
            }
        }, e -> tell(server, Component.literal(e.getMessage()).withStyle(ChatFormatting.RED)
            .append(Component.literal(" Try again: /agent").withStyle(ChatFormatting.GRAY))));
    }

    /** Sends a message to the current task, or as a new one when there's none. */
    private static int say(ServerPlayer p, String typed, boolean asNew) {
        MinecraftServer server = p.level().getServer();
        String text = typed.strip();
        if (!canSend(text)) {
            tell(server, Component.literal(text.isEmpty() ? "Type a message first: /agent <message>" : "That's too long for one message.").withStyle(ChatFormatting.RED));
            return 0;
        }
        if (code.isEmpty()) {
            keep(text);
            save();
            askCode(p);
            return 0;
        }
        Message m = new Message(text);
        WAITING.add(m);
        save();
        // decided when it's its turn: the message before it may have started the task
        boolean[] started = new boolean[1];
        boolean[] hadIt = new boolean[1];
        // sent again before it's known whether it got there. It may be looking for it already, so this is about that one
        Unsure same = unsure != null && unsure.text.equals(text) ? unsure : null;
        inOrder(server, () -> settle(server).thenComposeAsync(x -> {
            hadIt[0] = same != null && same == found;
            started[0] = asNew || !continues();
            return hadIt[0] ? CompletableFuture.completedFuture(null) : started[0] ? start(server, m) : reply(server, m);
        }, on(server)), () -> {
            WAITING.remove(m);
            DRAFTS.remove(text); // typed again instead of opening the window
            lastShown = "";
            status = "working";
            save();
            nextRead = System.currentTimeMillis() + 1500L;
            if (!hadIt[0]) {
                tell(server, started[0]
                    ? Component.literal("Sent. It answers here when it's done or has a question.").withStyle(ChatFormatting.GREEN)
                    : Component.literal("Sent to this task. ").withStyle(ChatFormatting.GREEN)
                        .append(Component.literal("Something new? /agent-new <task>").withStyle(ChatFormatting.GRAY)));
            }
        }, e -> {
            boolean look = unsure != null && unsure.text.equals(text);
            WAITING.remove(m);
            if (!look) {
                keep(text);
            }
            save();
            refused(server, e);
            tell(server, Component.literal(!look ? "Your message is kept: /agent opens it again."
                : code.isEmpty() ? "Connect again with /agent, then I'll look whether it got that."
                : "I'll look whether it got that once the website is back.").withStyle(ChatFormatting.GRAY));
        });
        return 1;
    }

    private static boolean canSend(String text) {
        return !text.isBlank() && text.strip().length() <= AgentApi.MAX_CHARS;
    }

    /** Keeps what couldn't be sent for the next window. */
    private static void keep(String text) {
        if (!DRAFTS.contains(text)) {
            DRAFTS.add(text);
        }
    }

    /** How many of the kept messages fit in one window. The rest come in the next one. */
    private static int inWindow() {
        int n = 0;
        int length = 0;
        for (String d : DRAFTS) {
            length += d.length() + (n == 0 ? 0 : 2);
            if (length > AgentApi.MAX_CHARS) {
                break;
            }
            n++;
        }
        return n;
    }

    private static String draft() {
        return String.join("\n\n", DRAFTS.subList(0, inWindow()));
    }

    private static CompletableFuture<Void> start(MinecraftServer server, Message m) {
        String with = code;
        return AgentApi.since(with, "").thenComposeAsync(all -> {
            onItsWay(m, new Unsure(m.text, "", all.isEmpty() ? "" : all.getLast(), m.text, 0));
            return answered(server, m, AgentApi.start(with, m.text));
        }, on(server));
    }

    private static CompletableFuture<Void> reply(MinecraftServer server, Message m) {
        String with = code;
        String to = task;
        return AgentApi.read(with, to).thenComposeAsync(t -> {
            String shown = shown(t, m.text);
            onItsWay(m, new Unsure(m.text, to, "", shown, times(t, shown)));
            return answered(server, m, AgentApi.reply(with, to, m.text).thenApply(x -> to));
        }, on(server));
    }

    /** Saved before it's sent, so a restart from here on finds out what became of it. */
    private static void onItsWay(Message m, Unsure u) {
        WAITING.remove(m);
        unsure = u;
        save();
    }

    /** Takes the answer about a message (its task's id). When no clear one comes, it looks whether the message is there after all. */
    private static CompletableFuture<Void> answered(MinecraftServer server, Message m, CompletableFuture<String> answer) {
        return answer.handleAsync((id, e) -> {
            if (e == null) {
                arrived(id);
                return CompletableFuture.<Void>completedFuture(null);
            }
            AgentApi.Refused r = AgentApi.refused(e);
            if (!r.unsure()) {
                notArrived(m);
                return CompletableFuture.<Void>failedFuture(r);
            }
            return lookUp().thenAcceptAsync(in -> {
                if (in.isEmpty()) {
                    notArrived(m);
                    throw r;
                }
                arrived(in);
            }, on(server));
        }, on(server)).thenCompose(f -> f);
    }

    private static void arrived(String in) {
        unsure = null;
        if (!in.equals(task)) {
            begin(in);
        }
        save();
    }

    private static void notArrived(Message m) {
        unsure = null;
        WAITING.addFirst(m);
        save();
    }

    /** The id of the task that has the message there's no answer about, or "" when it never got there. */
    private static CompletableFuture<String> lookUp() {
        Unsure u = unsure;
        String with = code;
        // a moment later: it can still be on its way
        return CompletableFuture.supplyAsync(() -> u.task.isEmpty()
            ? AgentApi.since(with, u.newest).thenCompose(ids -> firstWith(with, ids, u))
            : firstWith(with, List.of(u.task), u), CompletableFuture.delayedExecutor(3L, TimeUnit.SECONDS)).thenCompose(f -> f);
    }

    private static CompletableFuture<String> firstWith(String with, List<String> ids, Unsure u) {
        if (ids.isEmpty()) {
            return CompletableFuture.completedFuture("");
        }
        return AgentApi.read(with, ids.getFirst()).handle((t, e) -> {
            if (e != null && AgentApi.refused(e).status != 404) { // 404: deleted
                return CompletableFuture.<String>failedFuture(e);
            }
            return e == null && times(t, u.shown) > u.times ? CompletableFuture.completedFuture(ids.getFirst())
                : firstWith(with, ids.subList(1, ids.size()), u);
        }).thenCompose(f -> f);
    }

    /**
     * Finds out about a message that got no answer, before anything else is sent. When it didn't get there it's kept, unless
     * Solslfy typed it again meanwhile: then it's already waiting to be sent.
     */
    private static CompletableFuture<Void> settle(MinecraftServer server) {
        Unsure u = unsure;
        return u == null ? CompletableFuture.completedFuture(null) : lookUp().thenAcceptAsync(in -> {
            String what = u.task.isEmpty() ? "task" : "message";
            if (!in.isEmpty()) {
                found = u;
                DRAFTS.remove(u.text);
                arrived(in);
                status = "working";
                tell(server, Component.literal("It did get your last " + what + ", and answers here.").withStyle(ChatFormatting.GREEN));
            } else {
                unsure = null;
                if (WAITING.stream().noneMatch(m -> m.text.equals(u.text))) {
                    DRAFTS.remove(u.text);
                    DRAFTS.addFirst(u.text); // it came before what was kept since
                    tell(server, Component.literal("It didn't get your last " + what + ": /agent opens it again.").withStyle(ChatFormatting.YELLOW));
                }
            }
            save();
        }, on(server));
    }

    /** How the website shows a message: an answer typed as the number of an option is that option there. */
    private static String shown(JsonObject t, String text) {
        if (t.has("question") && t.get("question").isJsonObject()) {
            JsonArray options = array(t.getAsJsonObject("question"), "options");
            String number = text.replaceAll("[.)]$", "");
            for (int i = 0; i < options.size(); i++) {
                String option = options.get(i).getAsString();
                if (number.equals(String.valueOf(i + 1)) || option.equalsIgnoreCase(text)) {
                    return option;
                }
            }
        }
        return text;
    }

    /** How many times Solslfy said this in a task. */
    private static int times(JsonObject t, String text) {
        int n = 0;
        for (JsonElement e : array(t, "messages")) {
            JsonObject m = e.getAsJsonObject();
            if (string(m, "from").equals("you") && string(m, "text").strip().equals(text.strip())) {
                n++;
            }
        }
        return n;
    }

    /** From here on this is the task. */
    private static void begin(String id) {
        task = id;
        title = "";
        nowDoing = "";
        lastShown = "";
        SEEN.clear();
    }

    private static void pick(ServerPlayer p, String of, String question, int option) {
        MinecraftServer server = p.level().getServer();
        if (code.isEmpty() || !of.equals(task)) {
            tell(server, Component.literal("That question is from an earlier task.").withStyle(ChatFormatting.RED));
            return;
        }
        inOrder(server, () -> AgentApi.pick(code, of, question, option), () -> {
            lastShown = "";
            status = "working";
            nextRead = System.currentTimeMillis() + 1500L;
            tell(server, Component.literal("Answered.").withStyle(ChatFormatting.GREEN));
        }, e -> refused(server, e));
    }

    private static int stop(ServerPlayer p) {
        MinecraftServer server = p.level().getServer();
        if (code.isEmpty()) {
            askCode(p);
            return 0;
        }
        inOrder(server, () -> task.isEmpty()
            ? CompletableFuture.<Void>failedFuture(new AgentApi.Refused(409, "It isn't working on anything from here."))
            : AgentApi.stop(code, task), () -> {
            nextRead = System.currentTimeMillis() + 1500L;
            tell(server, Component.literal("Stopping it.").withStyle(ChatFormatting.YELLOW));
        }, e -> refused(server, e));
        return 1;
    }

    private interface Then<T> {
        void run(T result);
    }

    /** Sends something once everything before it is through, and takes the answer on the server's thread. */
    private static void inOrder(MinecraftServer server, Supplier<CompletableFuture<Void>> send, Runnable ok, Then<AgentApi.Refused> failed) {
        sending = sending.handle((r, e) -> null).thenComposeAsync(x -> send.get(), on(server)).handleAsync((r, e) -> {
            if (e == null) {
                ok.run();
            } else {
                failed.run(AgentApi.refused(e));
            }
            return null;
        }, on(server));
    }

    /** The server's thread, as long as it's running: after that its answers would come in on any thread. */
    private static Executor on(MinecraftServer server) {
        int now = life;
        return r -> server.execute(() -> {
            if (server == current && now == life) {
                r.run();
            }
        });
    }

    /** Says why something didn't work, and forgets a code or task that's gone. */
    private static void refused(MinecraftServer server, AgentApi.Refused e) {
        tell(server, Component.literal(e.getMessage()).withStyle(ChatFormatting.RED));
        if (e.status == 401) {
            code = "";
            save();
        } else if (e.status == 404) {
            task = "";
            save();
        }
    }

    // what the code agent says

    private static void tick(MinecraftServer server) {
        long now = System.currentTimeMillis();
        if (reading || now < nextRead || player(server) == null) {
            return;
        }
        if (remind && !DRAFTS.isEmpty()) {
            tell(server, Component.literal("There's a message that wasn't sent: /agent opens it.").withStyle(ChatFormatting.YELLOW));
        }
        remind = false;
        if (code.isEmpty()) {
            return;
        }
        if (unsure != null) {
            if (sending.isDone()) {
                nextRead = now + QUIET_MS;
                inOrder(server, () -> settle(server), () -> nextRead = 0L, e -> {
                    if (e.status == 401) {
                        refused(server, e);
                    } // else the website is still away: again in a bit
                });
            }
            return;
        }
        if (task.isEmpty()) {
            return;
        }
        reading = true;
        nextRead = now + QUIET_MS; // sooner while it's working, or once something is sent meanwhile
        String of = task;
        String with = code;
        AgentApi.read(with, of).handleAsync((t, e) -> {
            reading = false;
            if (!of.equals(task) || !with.equals(code)) {
                nextRead = 0L; // another task or code since
            } else if (e != null) {
                AgentApi.Refused r = AgentApi.refused(e);
                if (r.status == 401 || r.status == 404) {
                    refused(server, r);
                } // anything else passes: it's asked again soon
            } else if (player(server) != null) {
                try {
                    update(server, t);
                } catch (RuntimeException ex) {
                    OrbitalStrikeWemmbuMod.LOGGER.warn("[code agent] couldn't read its answer: {}", ex.toString());
                }
                if (working()) {
                    nextRead = System.currentTimeMillis() + WORKING_MS;
                }
            }
            return null;
        }, on(server));
    }

    /** Shows what's new in the task as the website has it now. */
    private static void update(MinecraftServer server, JsonObject t) {
        title = string(t, "title");
        status = string(t, "status");
        nowDoing = doing(t);
        String url = string(t, "url");
        List<JsonObject> answers = new ArrayList<>();
        Map<String, String> all = new LinkedHashMap<>();
        for (JsonElement e : array(t, "messages")) {
            JsonObject m = e.getAsJsonObject();
            if (string(m, "from").equals("agent") && !string(m, "text").isBlank()) {
                answers.add(m);
                all.put(messageKey(m), key(string(m, "text").strip()));
            }
        }
        // shown before, but not there any more: what it wrote while it worked comes back as its answer, with another time
        List<String> moved = new ArrayList<>();
        SEEN.forEach((message, text) -> {
            if (!all.containsKey(message)) {
                moved.add(text);
            }
        });
        for (JsonObject m : answers) {
            String text = string(m, "text").strip();
            if (SEEN.containsKey(messageKey(m)) || moved.remove(key(text)) || text.equals(lastShown)) {
                continue;
            }
            lastShown = text;
            MutableComponent said = AgentText.of(text.length() > MAX_SHOWN ? text.substring(0, MAX_SHOWN) + "... " : text);
            if (text.length() > MAX_SHOWN) {
                said.append(Component.literal("Read the rest").withStyle(AgentText.link(url)));
            }
            tell(server, said);
        }
        if (t.has("question") && t.get("question").isJsonObject()) {
            // once it's answered it's one of the messages, so it counts as moved then
            JsonObject q = t.getAsJsonObject("question");
            String id = key("question " + string(q, "id"));
            all.put(id, key(string(q, "text").strip()));
            if (askAgain || !SEEN.containsKey(id)) {
                ask(server, q);
            }
        }
        askAgain = false;
        SEEN.clear();
        SEEN.putAll(all);
        save();
    }

    private static String messageKey(JsonObject m) {
        return key(string(m, "at") + "|" + string(m, "text").strip());
    }

    private static void ask(MinecraftServer server, JsonObject q) {
        String text = string(q, "text").strip();
        lastShown = text;
        MutableComponent all = AgentText.of(text);
        for (JsonElement e : array(q, "plan")) {
            all.append(Component.literal("\n  ")).append(AgentText.of(e.getAsString()).withStyle(ChatFormatting.GRAY));
        }
        JsonArray options = array(q, "options");
        for (int i = 0; i < options.size(); i++) {
            CompoundTag answer = payload("pick");
            answer.putString("task", task);
            answer.putString("question", string(q, "id"));
            answer.putInt("option", i);
            all.append(Component.literal("\n" + (i + 1) + ". " + options.get(i).getAsString()).withStyle(s -> s.withColor(ChatFormatting.AQUA)
                .withClickEvent(new ClickEvent.Custom(CLICK, Optional.of(answer)))
                .withHoverEvent(new HoverEvent.ShowText(Component.literal("Click to pick this")))));
        }
        all.append(Component.literal(options.isEmpty() ? "\nAnswer with /agent <your answer>" : "\nClick one, or answer with /agent <your answer>").withStyle(ChatFormatting.GRAY));
        tell(server, all);
    }

    private static String doing(JsonObject t) {
        if (!t.has("live") || !t.get("live").isJsonObject()) {
            return "";
        }
        JsonObject live = t.getAsJsonObject("live");
        if (!string(live, "waiting").isEmpty()) {
            return string(live, "waiting");
        }
        if (!live.has("progress") || !live.get("progress").isJsonObject()) {
            return "";
        }
        JsonObject progress = live.getAsJsonObject("progress");
        String now = string(progress, "now");
        return progress.get("percent").getAsInt() + "%" + (now.isEmpty() ? "" : ": " + now);
    }

    // shared bits

    /** Is there a task for the next message to go to? */
    private static boolean continues() {
        return !task.isEmpty() && !status.equals("closed");
    }

    private static boolean working() {
        return switch (status) {
            case "queued", "working", "reviewing", "deploying" -> true;
            default -> false;
        };
    }

    private static String statusText() {
        String s = switch (status) {
            case "queued" -> "Waiting in line";
            case "waiting" -> "Waiting for your answer";
            case "limited" -> "At its usage limit";
            case "reviewing" -> "Its change is being reviewed";
            case "deploying" -> "Its change is going live";
            case "idle" -> "Finished";
            default -> "Working on it";
        };
        return nowDoing.isEmpty() ? s : s + " (" + nowDoing + ")";
    }

    private static ServerPlayer player(MinecraftServer server) {
        return server.getPlayerList().getPlayer(owner);
    }

    /** Only to Solslfy, and only while they're on. */
    private static void tell(MinecraftServer server, Component text) {
        ServerPlayer p = player(server);
        if (p != null) {
            p.sendSystemMessage(Component.literal("[Code agent] ").withStyle(ChatFormatting.GOLD).append(text));
        }
    }

    private static CompoundTag payload(String what) {
        CompoundTag tag = new CompoundTag();
        tag.putString("key", buttons);
        tag.putString("do", what);
        return tag;
    }

    private static ActionButton button(String label, String tip, String what) {
        return new ActionButton(new CommonButtonData(Component.literal(label), Optional.ofNullable(tip).map(Component::literal), 150),
            Optional.of(new CustomAll(CLICK, Optional.of(payload(what)))));
    }

    /** Says which kept message its window has, so that one is forgotten once it's sent. */
    private static ActionButton withDraft(ActionButton b) {
        CustomAll action = (CustomAll)b.action().orElseThrow();
        CompoundTag tag = action.additions().orElseThrow().copy();
        tag.putString("draft", key(draft()));
        return new ActionButton(b.button(), Optional.of(new CustomAll(action.id(), Optional.of(tag))));
    }

    private static DialogBody line(Component text) {
        return new PlainMessage(text, WIDTH);
    }

    private static void show(ServerPlayer p, String title, List<DialogBody> body, Input input, List<ActionButton> actions) {
        CommonDialogData common = new CommonDialogData(Component.literal(title), Optional.empty(), true, false, DialogAction.CLOSE, body, List.of(input));
        ActionButton close = new ActionButton(new CommonButtonData(Component.literal("Close"), 150), Optional.empty());
        p.openDialog(Holder.direct(new MultiActionDialog(common, actions, Optional.of(close), 2)));
    }

    private static String key(String text) {
        return UUID.nameUUIDFromBytes(text.getBytes(StandardCharsets.UTF_8)).toString();
    }

    private static String string(JsonObject o, String name) {
        return o.has(name) && o.get(name).isJsonPrimitive() ? o.get(name).getAsString() : "";
    }

    private static JsonArray array(JsonObject o, String name) {
        return o.has(name) && o.get(name).isJsonArray() ? o.getAsJsonArray(name) : new JsonArray();
    }

    // config/solsmod-agent.json

    static void load() {
        JsonObject o = new JsonObject();
        try {
            o = JsonParser.parseString(Files.readString(FILE)).getAsJsonObject();
        } catch (NoSuchFileException e) {
            // never used here
        } catch (IOException | RuntimeException e) {
            OrbitalStrikeWemmbuMod.LOGGER.warn("[code agent] couldn't read {}, starting without it", FILE.getFileName());
        }
        code = AgentApi.cleanCode(string(o, "code"));
        buttons = string(o, "buttons").isEmpty() ? UUID.randomUUID().toString() : string(o, "buttons");
        task = string(o, "task");
        title = string(o, "title");
        status = string(o, "status");
        SEEN.clear();
        if (o.has("seen") && o.get("seen").isJsonObject()) {
            o.getAsJsonObject("seen").entrySet().forEach(e -> SEEN.put(e.getKey(), e.getValue().getAsString()));
        }
        DRAFTS.clear();
        array(o, "drafts").forEach(e -> DRAFTS.add(e.getAsString()));
        array(o, "waiting").forEach(e -> keep(e.getAsString())); // a restart came before they were sent
        WAITING.clear();
        unsure = null;
        found = null;
        if (o.has("unsure") && o.get("unsure").isJsonObject()) {
            JsonObject u = o.getAsJsonObject("unsure");
            unsure = new Unsure(string(u, "text"), string(u, "task"), string(u, "newest"), string(u, "shown"), u.get("times").getAsInt());
        }
        life++;
        remind = true;
        nowDoing = "";
        lastShown = "";
        sending = CompletableFuture.completedFuture(null);
        reading = false;
        nextRead = 0L;
        saved = "";
    }

    private static String saved = "";

    private static void save() {
        JsonObject o = new JsonObject();
        o.addProperty("code", code);
        o.addProperty("buttons", buttons);
        o.addProperty("task", task);
        o.addProperty("title", title);
        o.addProperty("status", status);
        JsonArray drafts = new JsonArray();
        DRAFTS.forEach(drafts::add);
        o.add("drafts", drafts);
        JsonArray waiting = new JsonArray();
        WAITING.forEach(m -> waiting.add(m.text));
        o.add("waiting", waiting);
        if (unsure != null) {
            JsonObject u = new JsonObject();
            u.addProperty("text", unsure.text);
            u.addProperty("task", unsure.task);
            u.addProperty("newest", unsure.newest);
            u.addProperty("shown", unsure.shown);
            u.addProperty("times", unsure.times);
            o.add("unsure", u);
        }
        JsonObject seen = new JsonObject();
        SEEN.forEach(seen::addProperty);
        o.add("seen", seen);
        String json = o.toString();
        if (json.equals(saved)) {
            return;
        }
        Path next = FILE.resolveSibling(FILE.getFileName() + ".new");
        try {
            Files.createDirectories(FILE.getParent());
            Files.deleteIfExists(next);
            try {
                // the code in it is a password: only for the server's own account, from the start
                Files.createFile(next, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
            } catch (UnsupportedOperationException e) {
                Files.createFile(next); // Windows
            }
            Files.writeString(next, json);
            Files.move(next, FILE, StandardCopyOption.REPLACE_EXISTING);
            saved = json;
        } catch (IOException e) {
            OrbitalStrikeWemmbuMod.LOGGER.warn("[code agent] couldn't save {}: {}", FILE.getFileName(), e.toString());
        }
    }

    private CodeAgent() {
    }
}
