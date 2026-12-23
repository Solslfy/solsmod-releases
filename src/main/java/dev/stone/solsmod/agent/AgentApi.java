package dev.stone.solsmod.agent;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpRequest.BodyPublishers;
import java.net.http.HttpResponse.BodyHandlers;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;

/**
 * The code agent's website (/agent on SolsBot's dashboard), which this talks to as its own page does: the access code is
 * the cookie, checked with every request. Whoever has the code can use the code agent, so it only ever goes there.
 */
final class AgentApi {
    /** Its longest message. */
    static final int MAX_CHARS = 8000;
    private static final String COOKIE = "solsbot_agent_code";
    private static final HttpClient HTTP = HttpClient.newBuilder()
        .connectTimeout(Duration.ofSeconds(15L)).followRedirects(HttpClient.Redirect.NEVER).build();
    /** Only the server tests change it. */
    static URI site = URI.create("https://bot.solslfy.dev");

    /** Why something couldn't be done, as the sentence to show. `status` is 0 when no answer came. */
    static final class Refused extends RuntimeException {
        final int status;

        Refused(int status, String message) {
            super(message, null, false, false);
            this.status = status;
        }

        /** Nothing certain came back: what was sent may have got there all the same. */
        boolean unsure() {
            return this.status == 0 || this.status >= 500;
        }
    }

    /** Capitals, spaces and dashes don't matter, and nothing else is ever in a code (it goes into a header). */
    static String cleanCode(String typed) {
        return typed.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
    }

    static CompletableFuture<Void> check(String code) {
        return call(code, "tasks", null).thenApply(x -> null);
    }

    /** The id of the newest task, or "" when there's none; with `after`, the only one that's newer than it, or "". */
    static CompletableFuture<String> newest(String code, String after) {
        return call(code, "tasks", null).thenApply(o -> {
            List<String> ids = new ArrayList<>();
            o.getAsJsonArray("tasks").forEach(t -> ids.add(t.getAsJsonObject().get("id").getAsString()));
            // Discord's ids: longer or higher is later
            Comparator<String> byAge = Comparator.comparingInt(String::length).thenComparing(Comparator.naturalOrder());
            if (after == null) {
                return ids.stream().max(byAge).orElse("");
            }
            List<String> newer = ids.stream().filter(id -> byAge.compare(id, after) > 0).toList();
            return newer.size() == 1 ? newer.getFirst() : "";
        });
    }

    static CompletableFuture<JsonObject> read(String code, String task) {
        return call(code, "tasks/" + task, null);
    }

    /** Sends a new task; back with its id. */
    static CompletableFuture<String> start(String code, String text) {
        return call(code, "tasks", text(text)).thenApply(o -> o.get("id").getAsString());
    }

    static CompletableFuture<Void> reply(String code, String task, String text) {
        return call(code, "tasks/" + task + "/messages", text(text)).thenApply(x -> null);
    }

    static CompletableFuture<Void> pick(String code, String task, String question, int option) {
        JsonObject o = new JsonObject();
        o.addProperty("questionId", question);
        o.addProperty("option", option);
        return call(code, "tasks/" + task + "/messages", o).thenApply(x -> null);
    }

    static CompletableFuture<Void> stop(String code, String task) {
        return call(code, "tasks/" + task + "/stop", new JsonObject()).thenApply(x -> null);
    }

    private static JsonObject text(String text) {
        JsonObject o = new JsonObject();
        o.addProperty("text", text);
        return o;
    }

    /** GET without a body, POST with one. Fails with Refused only. */
    private static CompletableFuture<JsonObject> call(String code, String path, JsonObject body) {
        HttpRequest.Builder req = HttpRequest.newBuilder(site.resolve("/api/agent/" + path))
            .timeout(Duration.ofSeconds(body == null ? 20L : 60L))
            .header("Cookie", COOKIE + "=" + code)
            .header("User-Agent", "Solsmod")
            .header("Accept", "application/json");
        if (body != null) {
            req.header("Content-Type", "application/json").POST(BodyPublishers.ofString(body.toString()));
        }
        return HTTP.sendAsync(req.build(), BodyHandlers.ofString()).handle((res, e) -> {
            if (e != null) {
                throw new Refused(0, body == null
                    ? "The code agent's website isn't answering right now. Try again in a minute."
                    : "No answer from the code agent's website. It may still have got that, so wait a bit before you send it again.");
            }
            JsonObject o = object(res.body());
            if (res.statusCode() / 100 == 2) {
                return o;
            }
            String why = o.has("error") && o.get("error").isJsonPrimitive() ? o.get("error").getAsString() : "";
            // anything but its own sentence isn't for people, and its status says nothing: a 404 page while the website
            // restarts doesn't mean the task is gone
            throw why.contains(" ") ? new Refused(res.statusCode(), why)
                : new Refused(0, "The code agent's website has a problem right now. Try again in a minute.");
        });
    }

    private static JsonObject object(String body) {
        try {
            JsonElement e = JsonParser.parseString(body);
            return e.isJsonObject() ? e.getAsJsonObject() : new JsonObject();
        } catch (RuntimeException e) {
            return new JsonObject(); // nothing (204), or a web page from something in between
        }
    }

    static Refused refused(Throwable e) {
        while (e instanceof CompletionException && e.getCause() != null) {
            e = e.getCause();
        }
        return e instanceof Refused r ? r : new Refused(0, "The code agent's website answered with something Solsmod doesn't understand.");
    }

    private AgentApi() {
    }
}
