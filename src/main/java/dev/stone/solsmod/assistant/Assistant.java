package dev.stone.solsmod.assistant;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.authlib.GameProfile;
import com.zack858.orbitalstrikewemmbu.OrbitalStrikeWemmbuMod;
import dev.stone.solsmod.SolsLog;
import dev.stone.solsmod.pearl.Blueprint;
import dev.stone.solsmod.pearl.NpcBrain;
import dev.stone.solsmod.sub.Disguise;
import dev.stone.solsmod.sub.Vanish;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.regex.Pattern;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.message.v1.ServerMessageEvents;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.DisconnectionDetails;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.permissions.LevelBasedPermissionSet;
import net.minecraft.world.entity.Entity.RemovalReason;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.Mannequin;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult.Type;

public final class Assistant {
    public static final String TAG = "solsmod_assistant";
    public static final String NAME = "Assistant";
    public static final UUID ID = UUID.nameUUIDFromBytes("solsmod:assistant".getBytes(StandardCharsets.UTF_8));
    private static final int MAX_HISTORY = 24;
    private static final int MAX_ROUNDS = 6;
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15L)).build();
    private static final List<JsonObject> HISTORY = new ArrayList<>();
    private static CompletableFuture<?> busy = CompletableFuture.completedFuture(null);
    private static AssistantPlayer player;
    private static int buildTurns;
    private static final Pattern BUILD = Pattern.compile(
        "\\b(build|built|make|construct|create|design|redo|rebuild|remodel|decorate|statue|sculpture|house|home|mansion|castle|tower|base|city|town|village|bridge|ship|boat|temple|palace|church|cathedral|shop|store|skyscraper|apartment|cabin|hut|pyramid|monument|pixel ?art|structure|farm|garden|park|arena|stadium|wall|gate|portal|elevator|redstone|door|interior|roof|platform|pool|fountain|dome|lighthouse|windmill|barn|dragon|giant|landscape|terrain|road)s?\\b",
        2
    );
    private static final String RESPOND_TOOL = "[{\"type\":\"function\",\"function\":{\"name\":\"respond\",\"description\":\"Your reply to the user: what to say, commands to run, and blueprints to build.\",\n  \"parameters\":{\"type\":\"object\",\"properties\":{\n    \"say\":{\"type\":\"string\",\"description\":\"Short friendly chat message\"},\n    \"commands\":{\"type\":\"array\",\"items\":{\"type\":\"string\"},\"description\":\"Commands to run (no slash), may be empty\"},\n    \"blueprint\":{\"type\":\"object\",\"description\":\"A build blueprint: {origin, distance, facing, mode, ops:[...]} as described in BUILD MODE\"},\n    \"blueprints\":{\"type\":\"array\",\"items\":{\"type\":\"object\"},\"description\":\"Several blueprints (big projects in parts)\"}},\n  \"required\":[\"say\",\"commands\"]}}}]\n";
    private static final List<String> FALLBACKS = List.of("deepseek/deepseek-chat-v3.1", "deepseek/deepseek-v3.2", "deepseek/deepseek-chat-v3-0324");

    public static void register() {
        ServerMessageEvents.CHAT_MESSAGE.register((message, sender, params) -> {
            if (enabled() && !(sender instanceof AssistantPlayer)) {
                onChat(sender, message.signedContent());
            }
        });
        ServerTickEvents.END_SERVER_TICK.register(Assistant::tick);
        ServerEntityEvents.ENTITY_LOAD.register((e, level) -> {
            if (!(e instanceof ServerPlayer) && (e.getUUID().equals(ID) || e.entityTags().contains("solsmod_assistant"))) {
                e.discard();
            }
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            if (player != null) {
                leave(server);
            }
        });
    }

    public static boolean enabled() {
        return OrbitalStrikeWemmbuMod.getConfig().isAssistantEnabled();
    }

    public static ServerPlayer current() {
        return player != null && !player.isRemoved() && player.isAlive() ? player : null;
    }

    static void sayLater(MinecraftServer server, String text) {
        if (text != null && !text.isBlank()) {
            server.execute(() -> say(server, text));
        }
    }

    public static boolean isAssistant(Entity e) {
        return e instanceof AssistantPlayer;
    }

    private static void tick(MinecraftServer server) {
        if (server.getTickCount() % 20 == 0) {
            if (!enabled()) {
                if (player != null) {
                    leave(server);
                }
            } else {
                ServerPlayer owner = owner(server);
                if (owner != null) {
                    if (player == null || player.isRemoved() || server.getPlayerList().getPlayer(ID) == null) {
                        join(server, owner);
                    } else if (player.isDeadOrDying()) {
                        player = (AssistantPlayer)server.getPlayerList().respawn(player, false, RemovalReason.KILLED);
                        NpcBrain.track(player, owner.getUUID());
                    } else if (player.level() == owner.level() && !(player.distanceTo(owner) > 400.0F)) {
                        AssistantActions.fightTick(owner);
                    } else {
                        comeTo(owner);
                    }
                } else if (player != null && server.getPlayerList().getPlayers().stream().anyMatch(Vanish::is)) {
                    leave(server); // only vanished players are on
                }
            }
        }
    }

    public static ServerPlayer owner(MinecraftServer server) {
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (!(p instanceof AssistantPlayer) && !Vanish.is(p)) { // it would show others where a vanished player is
                return p;
            }
        }

        return null;
    }

    private static void join(MinecraftServer server, ServerPlayer owner) {
        for (ServerLevel level : server.getAllLevels()) {
            Entity old = level.getEntity(ID);
            if (old != null && !(old instanceof ServerPlayer)) {
                old.discard();
            }
        }

        GameProfile profile = new GameProfile(ID, "Assistant");
        AssistantPlayer p = new AssistantPlayer(server, owner.level(), profile);
        CommonListenerCookie cookie = CommonListenerCookie.createInitial(profile, false);
        server.getPlayerList().placeNewPlayer(new AssistantPlayer.FakeConnection(), p, cookie);
        p.setGameMode(GameType.SURVIVAL);
        p.getAbilities().invulnerable = true;
        p.onUpdateAbilities();
        player = p;
        comeTo(owner);
        NpcBrain.track(p, owner.getUUID());
    }

    private static void leave(MinecraftServer server) {
        AssistantPlayer p = player;
        player = null;
        NpcBrain.untrack(p);
        if (!p.isRemoved()) {
            p.connection.onDisconnect(new DisconnectionDetails(Component.literal("Assistant turned off")));
        }
    }

    public static void comeTo(ServerPlayer target) {
        if (player != null) {
            player.teleportTo(target.level(), target.getX(), target.getY(), target.getZ(), Set.of(), target.getYRot(), 0.0F, true);
        }
    }

    private static void say(MinecraftServer server, String text) {
        for (String line : text.split("\n")) {
            if (!line.isBlank()) {
                server.getPlayerList().broadcastSystemMessage(Component.literal("<Assistant> " + line.strip()), false);
            }
        }
    }

    private static void onChat(ServerPlayer sender, String text) {
        MinecraftServer server = sender.level().getServer();
        String key = OrbitalStrikeWemmbuMod.getConfig().getAssistantKey();
        if (key != null && !key.isBlank()) {
            SolsLog.event("assistant", "heard " + sender.getGameProfile().name() + ": " + text);
            JsonObject user = msg("user", Disguise.shownName(sender) + ": " + text + "\n\n[state] " + state(sender));
            busy = busy.<Object>handle((r, e) -> null).thenCompose(x -> converse(server, sender.getUUID(), user, key, 0, false));
        } else {
            server.execute(() -> say(server, "I need an OpenRouter key first: put it in config/carpetfix.json as \"assistant_key\"."));
        }
    }

    static boolean isBuildRequest(String text) {
        return BUILD.matcher(text).find();
    }

    private static CompletableFuture<Void> converse(MinecraftServer server, UUID playerId, JsonObject input, String key, int round) {
        return converse(server, playerId, input, key, round, false);
    }

    private static CompletableFuture<Void> converse(MinecraftServer server, UUID playerId, JsonObject input, String key, int round, boolean build) {
        synchronized (HISTORY) {
            HISTORY.add(input);

            while (HISTORY.size() > 24) {
                HISTORY.remove(0);
            }
        }

        return ask(key, build)
            .thenCompose(
                reply -> {
                    if (!build && reply.build) {
                        synchronized (HISTORY) {
                            HISTORY.remove(input);
                        }

                        server.execute(() -> say(server, "(designing your build, this takes about a minute...)"));
                        return converse(server, playerId, input, key, round, true);
                    } else {
                        CompletableFuture<Void> done = new CompletableFuture<>();
                        server.execute(
                            () -> {
                                try {
                                    synchronized (HISTORY) {
                                        HISTORY.add(msg("assistant", reply.raw));
                                    }

                                    SolsLog.event("assistant", "round " + (round + 1) + " said \"" + reply.say + "\", commands " + reply.commands);
                                    if (reply.say != null && !reply.say.isBlank()) {
                                        say(server, reply.say);
                                    }

                                    ServerPlayer player = server.getPlayerList().getPlayer(playerId);
                                    if (reply.commands.isEmpty() && reply.blueprints.isEmpty() || player == null) {
                                        done.complete(null);
                                        return;
                                    }

                                    StringBuilder results = new StringBuilder("[results]\n");

                                    for (String cmd : reply.commands) {
                                        results.append(run(server, player, cmd)).append('\n');
                                    }

                                    for (JsonObject bp : reply.blueprints) {
                                        String r;
                                        try {
                                            r = Blueprint.build(player, bp);
                                        } catch (Exception var15) {
                                            r = "Blueprint failed: " + var15;
                                        }

                                        OrbitalStrikeWemmbuMod.LOGGER.info("[assistant] blueprint -> {}", r.length() > 300 ? r.substring(0, 300) + "..." : r);
                                        results.append("[blueprint result]\n").append(r).append('\n');
                                    }

                                    if (round + 1 >= 6) {
                                        synchronized (HISTORY) {
                                            HISTORY.add(msg("user", results.toString()));
                                        }

                                        done.complete(null);
                                        return;
                                    }

                                    converse(
                                            server,
                                            playerId,
                                            msg(
                                                "user",
                                                results
                                                    + "\n[state] "
                                                    + state(player)
                                                    + (
                                                        reply.blueprints.isEmpty()
                                                            ? ""
                                                            : "\nCheck the views against what the user asked for. If something is wrong or ugly (missing parts, wrong proportions, floating bits, wrong facing), fix it with another blueprint (use the same origin numbers from the result so it lines up, and only the ops that change). If it looks right, finish."
                                                    )
                                                    + "\nIf something failed, fix it with new commands. If everything worked, reply with no commands (say can be empty)."
                                            ),
                                            key,
                                            round + 1,
                                            build
                                        )
                                        .whenComplete((v, e) -> done.complete(null));
                                } catch (Exception var17) {
                                    OrbitalStrikeWemmbuMod.LOGGER.warn("[assistant] {}", var17.toString());
                                    done.complete(null);
                                }
                            }
                        );
                        return done;
                    }
                }
            )
            .exceptionally(
                e -> {
                    String m = rootMessage(e);
                    server.execute(
                        () -> say(
                            server,
                            m.startsWith("HTTP 429")
                                ? "(the AI is busy right now, try again in a moment)"
                                : "(couldn't reach OpenRouter: " + (m.length() > 120 ? m.substring(0, 120) + "..." : m) + ")"
                        )
                    );
                    return null;
                }
            );
    }

    private static String run(MinecraftServer server, final ServerPlayer player, String cmd) {
        String c = cmd.strip();
        if (c.startsWith("/")) {
            c = c.substring(1);
        }

        final List<String> out = new ArrayList<>();
        String root = c.split(" ", 2)[0].toLowerCase(Locale.ROOT);
        final boolean show = root.startsWith("npc-") || root.startsWith("solsmod-") || root.equals("give") || root.equals("withercannon");
        CommandSource capture = new dev.stone.solsmod.sub.Disguise.RunFor() {
            @Override
            public ServerPlayer player() {
                return player;
            }

            @Override
            public void sendSystemMessage(Component component) {
                out.add(component.getString());
                if (show) {
                    player.sendSystemMessage(component);
                }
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
        CommandSourceStack src = player.createCommandSourceStack().withSource(capture).withPermission(LevelBasedPermissionSet.OWNER);

        try {
            server.getCommands().performPrefixedCommand(src, c);
        } catch (Exception var10) {
            out.add("error: " + var10.getMessage());
        }

        OrbitalStrikeWemmbuMod.LOGGER.info("[assistant] /{} -> {}", c, out);
        return "/" + c + " -> " + (out.isEmpty() ? "(no output)" : String.join(" | ", out));
    }

    private static String state(ServerPlayer p) {
        StringBuilder inv = new StringBuilder();

        for (int i = 0; i < p.getInventory().getContainerSize(); i++) {
            ItemStack st = p.getInventory().getItem(i);
            if (!st.isEmpty()) {
                if (inv.length() > 0) {
                    inv.append(", ");
                }

                inv.append(st.getCount()).append('x').append(BuiltInRegistries.ITEM.getKey(st.getItem()).getPath());
            }
        }

        int npcs = p.level()
            .getEntitiesOfClass(Mannequin.class, p.getBoundingBox().inflate(96.0), m -> m.entityTags().contains("solsmod_pd_owner:" + p.getUUID()))
            .size();
        StringBuilder mine = new StringBuilder();
        ServerPlayer me = current();
        if (me != null) {
            for (int ix = 0; ix < me.getInventory().getContainerSize(); ix++) {
                ItemStack st = me.getInventory().getItem(ix);
                if (!st.isEmpty()) {
                    if (mine.length() > 0) {
                        mine.append(", ");
                    }

                    mine.append(st.getCount()).append('x').append(st.getHoverName().getString());
                }
            }
        }

        return stateLine(p)
            + " facing="
            + p.getDirection().getName()
            + " npcsNearby="
            + npcs
            + " inventory=["
            + (inv.length() > 600 ? inv.substring(0, 600) + "..." : inv)
            + "] yourInventory=["
            + (mine.length() > 400 ? mine.substring(0, 400) + "..." : mine)
            + "]";
    }

    private static String stateLine(ServerPlayer p) {
        return String.format(
            "player=%s pos=%d %d %d dim=%s gamemode=%s health=%.0f holding=%s lookingAt=%s",
            Disguise.shownName(p), // it answers in the chat everyone reads
            p.getBlockX(),
            p.getBlockY(),
            p.getBlockZ(),
            p.level().dimension().identifier(),
            p.gameMode.getGameModeForPlayer().getName(),
            p.getHealth(),
            p.getMainHandItem().isEmpty() ? "nothing" : p.getMainHandItem().getHoverName().getString(),
            p.pick(64.0, 1.0F, false) instanceof BlockHitResult b && b.getType() != Type.MISS ? b.getBlockPos().toShortString() : "air"
        );
    }

    private static JsonObject msg(String role, String content) {
        JsonObject o = new JsonObject();
        o.addProperty("role", role);
        o.addProperty("content", content);
        return o;
    }

    private static CompletableFuture<Assistant.Reply> ask(String key, boolean build) {
        List<String> models = new ArrayList<>();
        if (build) {
            models.add(OrbitalStrikeWemmbuMod.getConfig().getAssistantBuildModel());

            for (String m : List.of("anthropic/claude-sonnet-5.5", "anthropic/claude-sonnet-5")) {
                if (!models.contains(m)) {
                    models.add(m);
                }
            }
        }

        models.add(OrbitalStrikeWemmbuMod.getConfig().getAssistantModel());

        for (String mx : FALLBACKS) {
            if (!models.contains(mx)) {
                models.add(mx);
            }
        }

        return askWith(key, models, 0, build);
    }

    private static CompletableFuture<Assistant.Reply> askWith(String key, List<String> models, int i, boolean build) {
        return askModel(key, models.get(i), build)
            .handle(
                (r, e) -> {
                    if (e == null) {
                        return CompletableFuture.completedFuture(r);
                    } else {
                        String m = rootMessage(e);
                        boolean retry = m.contains("reset")
                            || m.contains("EOF")
                            || m.contains("closed")
                            || m.startsWith("HTTP 429")
                            || m.startsWith("HTTP 5")
                            || m.startsWith("HTTP 408")
                            || m.startsWith("HTTP 404")
                            || m.startsWith("HTTP 400")
                            || m.startsWith("HTTP 402")
                            || m.contains("timed out");
                        if (retry && i + 1 < models.size()) {
                            OrbitalStrikeWemmbuMod.LOGGER
                                .info(
                                    "[assistant] {} busy ({}), trying {}",
                                    new Object[]{models.get(i), m.length() > 40 ? m.substring(0, 40) : m, models.get(i + 1)}
                                );
                            return askWith(key, models, i + 1, build);
                        } else {
                            return CompletableFuture.failedFuture(e);
                        }
                    }
                }
            )
            .thenCompose(f -> (CompletionStage<Assistant.Reply>)f);
    }

    private static CompletableFuture<Assistant.Reply> askModel(String key, String model, boolean build) {
        JsonObject body = new JsonObject();
        body.addProperty("model", model);
        JsonArray messages = new JsonArray();
        messages.add(msg("system", build ? AssistantPrompt.system() + AssistantPrompt.builder() : AssistantPrompt.system()));
        synchronized (HISTORY) {
            HISTORY.forEach(messages::add);
        }

        body.add("messages", messages);
        if (model.startsWith("deepseek") || model.startsWith("openai")) {
            JsonObject format = new JsonObject();
            format.addProperty("type", "json_object");
            body.add("response_format", format);
        }

        body.addProperty("temperature", build ? 0.5 : 0.3);
        if (build) {
            body.addProperty("max_tokens", 48000);
            body.add(
                "tools",
                JsonParser.parseString(
                        "[{\"type\":\"function\",\"function\":{\"name\":\"respond\",\"description\":\"Your reply to the user: what to say, commands to run, and blueprints to build.\",\n  \"parameters\":{\"type\":\"object\",\"properties\":{\n    \"say\":{\"type\":\"string\",\"description\":\"Short friendly chat message\"},\n    \"commands\":{\"type\":\"array\",\"items\":{\"type\":\"string\"},\"description\":\"Commands to run (no slash), may be empty\"},\n    \"blueprint\":{\"type\":\"object\",\"description\":\"A build blueprint: {origin, distance, facing, mode, ops:[...]} as described in BUILD MODE\"},\n    \"blueprints\":{\"type\":\"array\",\"items\":{\"type\":\"object\"},\"description\":\"Several blueprints (big projects in parts)\"}},\n  \"required\":[\"say\",\"commands\"]}}}]\n"
                    )
                    .getAsJsonArray()
            );
            body.addProperty("tool_choice", "auto");
            JsonObject reasoning = new JsonObject();
            reasoning.addProperty("effort", "low");
            body.add("reasoning", reasoning);
        }

        JsonObject provider = new JsonObject();
        provider.addProperty("allow_fallbacks", true);
        if (!build) {
            provider.addProperty("sort", "throughput");
        }

        body.add("provider", provider);
        HttpRequest req = HttpRequest.newBuilder(URI.create("https://openrouter.ai/api/v1/chat/completions"))
            .timeout(Duration.ofSeconds(build ? 420L : 90L))
            .header("Authorization", "Bearer " + key)
            .header("Content-Type", "application/json")
            .header("X-Title", "Solsmod Assistant")
            .POST(BodyPublishers.ofString(body.toString()))
            .build();
        return HTTP.sendAsync(req, BodyHandlers.ofString())
            .thenApply(
                res -> {
                    if (res.statusCode() != 200) {
                        throw new RuntimeException("HTTP " + res.statusCode() + " " + res.body().substring(0, Math.min(200, res.body().length())));
                    } else {
                        JsonObject json = JsonParser.parseString(res.body()).getAsJsonObject();
                        JsonObject choice = json.getAsJsonArray("choices").get(0).getAsJsonObject();
                        if (choice.has("finish_reason")
                            && !choice.get("finish_reason").isJsonNull()
                            && choice.get("finish_reason").getAsString().equals("length")) {
                            throw new RuntimeException("HTTP 502 reply cut off (too long) from " + model);
                        } else {
                            JsonObject message = choice.getAsJsonObject("message");
                            String content = message.has("content") && !message.get("content").isJsonNull() ? message.get("content").getAsString() : "";
                            if (message.has("tool_calls") && message.get("tool_calls").isJsonArray() && !message.getAsJsonArray("tool_calls").isEmpty()) {
                                content = message.getAsJsonArray("tool_calls")
                                    .get(0)
                                    .getAsJsonObject()
                                    .getAsJsonObject("function")
                                    .get("arguments")
                                    .getAsString();
                            }

                            Assistant.Reply r = parse(content);
                            if (r.blueprints.isEmpty()
                                && r.commands.isEmpty()
                                && (
                                    content.isBlank()
                                        || content.contains("<invoke")
                                        || content.contains("_placeholder")
                                        || content.strip().startsWith("{") && !r.raw.isEmpty() && r.say.equals(content)
                                )) {
                                OrbitalStrikeWemmbuMod.LOGGER
                                    .warn("[assistant] {} sent a broken reply: {}", model, content.length() > 400 ? content.substring(0, 400) : content);
                                throw new RuntimeException("HTTP 502 broken reply from " + model);
                            } else {
                                return r;
                            }
                        }
                    }
                }
            );
    }

    static Assistant.Reply parse(String content) {
        String s = content.strip();
        if (s.startsWith("```")) {
            s = s.replaceAll("^```[a-zA-Z]*\\s*", "").replaceAll("```\\s*$", "");
        }

        int a = s.indexOf(123);
        int b = s.lastIndexOf(125);
        if (a > 0 && b > a) {
            s = s.substring(a, b + 1);
        }

        try {
            JsonObject o = JsonParser.parseString(s).getAsJsonObject();
            String say = o.has("say") && !o.get("say").isJsonNull() ? o.get("say").getAsString() : "";
            List<String> cmds = new ArrayList<>();
            if (o.has("commands") && o.get("commands").isJsonArray()) {
                for (JsonElement e : o.getAsJsonArray("commands")) {
                    if (e.isJsonPrimitive() && !e.getAsString().isBlank()) {
                        cmds.add(e.getAsString());
                    }
                }
            }

            List<JsonObject> bps = new ArrayList<>();
            if (o.has("blueprint") && o.get("blueprint").isJsonObject()) {
                bps.add(o.getAsJsonObject("blueprint"));
            }

            if (o.has("blueprints") && o.get("blueprints").isJsonArray()) {
                for (JsonElement ex : o.getAsJsonArray("blueprints")) {
                    if (ex.isJsonObject()) {
                        bps.add(ex.getAsJsonObject());
                    }
                }
            }

            boolean wantsBuilder = o.has("build") && o.get("build").isJsonPrimitive() && o.get("build").getAsBoolean();
            return new Assistant.Reply(content, say, cmds, bps, wantsBuilder);
        } catch (Exception var10) {
            return new Assistant.Reply(content, content, List.of(), List.of());
        }
    }

    private static String rootMessage(Throwable e) {
        while (e.getCause() != null) {
            e = e.getCause();
        }

        return e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
    }

    private Assistant() {
    }

    private record Reply(String raw, String say, List<String> commands, List<JsonObject> blueprints, boolean build) {
        Reply(String raw, String say, List<String> commands, List<JsonObject> blueprints) {
            this(raw, say, commands, blueprints, false);
        }
    }
}
