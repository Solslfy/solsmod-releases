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
    private static String draft = "";
    /** While a new task is being sent: the newest task before it, or "-" when there was none. If no answer came, that finds it. */
    private static String starting = "";
    /** What that new task says. */
    private static String startingText = "";

    private static String nowDoing = "";
    private static String lastShown = "";
    /** How many messages of Solslfy's the task had when it was last read. */
    private static int mine;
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
        show(p, "Code agent", body, new Input("text", new TextInput(WIDTH, Component.literal(going ? "Your message" : "What do you want done?"), true, draft,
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
                if (tag.getStringOr("draft", "").equals(key(draft))) {
                    draft = ""; // it was in this window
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
            if (!draft.isEmpty() && now != null) {
                open(now); // what they wanted to say before it asked for the code
            }
        }, e -> tell(server, Component.literal(e.getMessage()).withStyle(ChatFormatting.RED)
            .append(Component.literal(" Try again: /agent").withStyle(ChatFormatting.GRAY))));
    }

    /** Sends a message to the current task, or as a new one when there's none. */
    private static int say(ServerPlayer p, String typed, boolean asNew) {
        MinecraftServer server = p.level().getServer();
        String text = typed.strip();
        if (text.isEmpty() || text.length() > AgentApi.MAX_CHARS) {
            tell(server, Component.literal(text.isEmpty() ? "Type a message first: /agent <message>" : "That's too long for one message.").withStyle(ChatFormatting.RED));
            return 0;
        }
        if (code.isEmpty()) {
            keep(text);
            askCode(p);
            return 0;
        }
        // decided when it's its turn: the message before it may have started the task
        boolean[] started = new boolean[1];
        inOrder(server, () -> {
            String before = task;
            boolean again = !starting.isEmpty() && text.equals(startingText);
            return settle(server).thenComposeAsync(x -> {
                if (again && !task.equals(before)) {
                    return CompletableFuture.completedFuture(null); // it had got there after all
                }
                started[0] = asNew || !continues();
                return started[0] ? start(server, text) : reply(server, text);
            }, on(server));
        }, () -> {
            lastShown = "";
            status = "working";
            save();
            nextRead = System.currentTimeMillis() + 1500L;
            tell(server, started[0]
                ? Component.literal("Sent. It answers here when it's done or has a question.").withStyle(ChatFormatting.GREEN)
                : Component.literal("Sent to this task. ").withStyle(ChatFormatting.GREEN)
                    .append(Component.literal("Something new? /agent-new <task>").withStyle(ChatFormatting.GRAY)));
        }, e -> {
            boolean kept = keep(text);
            refused(server, e);
            tell(server, Component.literal(!starting.isEmpty() && text.equals(startingText) ? "I'll look whether it got that once the website is back."
                : kept ? "Your message is kept: /agent opens it again." : "There's no room to keep this message too, so send it again later.").withStyle(ChatFormatting.GRAY));
        });
        return 1;
    }

    /** Keeps what couldn't be sent, together with what's already there. */
    private static boolean keep(String text) {
        String all = draft.isEmpty() ? text : draft + "\n\n" + text;
        if (all.length() > AgentApi.MAX_CHARS) {
            return false;
        }
        draft = all;
        save();
        return true;
    }

    /** Sends a new task. When no clear answer comes, it looks whether the task is there after all, so it isn't lost or sent twice. */
    private static CompletableFuture<Void> start(MinecraftServer server, String text) {
        String with = code;
        return AgentApi.newest(with, null).thenComposeAsync(before -> {
            starting = before.isEmpty() ? "-" : before;
            startingText = text;
            save();
            return AgentApi.start(with, text);
        }, on(server)).handleAsync((id, e) -> {
            if (e == null) {
                begin(id);
                return CompletableFuture.completedFuture(id);
            }
            AgentApi.Refused r = AgentApi.refused(e);
            if (!r.unsure() || starting.isEmpty()) {
                starting = "";
                return CompletableFuture.<String>failedFuture(r);
            }
            return find(server).thenApply(found -> {
                if (found.isEmpty()) {
                    throw r;
                }
                return found;
            });
        }, on(server)).thenCompose(f -> f).thenApply(id -> null);
    }

    /** The task that was being sent when no answer came, which it goes on with; "" when it never got there. */
    private static CompletableFuture<String> find(MinecraftServer server) {
        String with = code;
        String after = starting.equals("-") ? "" : starting;
        return CompletableFuture.supplyAsync(() -> AgentApi.newest(with, after), CompletableFuture.delayedExecutor(3L, TimeUnit.SECONDS))
            .thenCompose(f -> f).thenApplyAsync(id -> {
                starting = "";
                if (!id.isEmpty()) {
                    begin(id);
                }
                save();
                return id;
            }, on(server));
    }

    /** Finds out about a new task that got no answer, before anything else is sent. */
    private static CompletableFuture<Void> settle(MinecraftServer server) {
        return starting.isEmpty() ? CompletableFuture.completedFuture(null) : find(server).thenAcceptAsync(id -> {
            if (id.isEmpty()) {
                if (!draft.contains(startingText)) {
                    keep(startingText); // the server stopped before it knew
                }
                tell(server, Component.literal("It didn't get your last task: /agent opens it again.").withStyle(ChatFormatting.YELLOW));
            } else {
                draft = draft.replace(startingText, "").strip();
                status = "working";
                save();
                tell(server, Component.literal("It did get your last task, and answers here.").withStyle(ChatFormatting.GREEN));
            }
        }, on(server));
    }

    /** From here on this is the task. */
    private static void begin(String id) {
        starting = "";
        task = id;
        title = "";
        nowDoing = "";
        lastShown = "";
        mine = 0;
        SEEN.clear();
        save();
    }

    /** Sends a message to the task. When no clear answer comes, it looks whether the message is there after all. */
    private static CompletableFuture<Void> reply(MinecraftServer server, String text) {
        String with = code;
        String to = task;
        int before = mine;
        return AgentApi.reply(with, to, text).handleAsync((x, e) -> {
            AgentApi.Refused r = e == null ? null : AgentApi.refused(e);
            if (r == null || !r.unsure()) {
                return r == null ? CompletableFuture.<Void>completedFuture(null) : CompletableFuture.<Void>failedFuture(r);
            }
            return CompletableFuture.supplyAsync(() -> AgentApi.read(with, to), CompletableFuture.delayedExecutor(3L, TimeUnit.SECONDS))
                .thenCompose(f -> f).<Void>handle((t, no) -> {
                    List<String> said = no == null ? said(t) : List.of();
                    if (said.size() > before && said.getLast().equals(text)) {
                        return null;
                    }
                    throw r;
                });
        }, on(server)).thenCompose(f -> f);
    }

    /** What Solslfy said in a task. */
    private static List<String> said(JsonObject t) {
        List<String> said = new ArrayList<>();
        for (JsonElement e : array(t, "messages")) {
            if (string(e.getAsJsonObject(), "from").equals("you")) {
                said.add(string(e.getAsJsonObject(), "text").strip());
            }
        }
        return said;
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
        return r -> server.execute(() -> {
            if (server == current) {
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
        if (reading || now < nextRead || code.isEmpty() || player(server) == null) {
            return;
        }
        if (!starting.isEmpty()) {
            if (sending.isDone()) {
                nextRead = now + QUIET_MS;
                inOrder(server, () -> settle(server), () -> nextRead = 0L, e -> {
                }); // the website is still away: again in a bit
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
        mine = said(t).size();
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
            if (!SEEN.containsKey(id)) {
                ask(server, q);
            }
        }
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
        tag.putString("draft", key(draft));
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
        draft = string(o, "draft");
        starting = string(o, "starting");
        startingText = string(o, "starting_text");
        mine = 0;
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
        o.addProperty("draft", draft);
        o.addProperty("starting", starting);
        o.addProperty("starting_text", starting.isEmpty() ? "" : startingText);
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
