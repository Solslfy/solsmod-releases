package dev.stone.solsmod.client.skin;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.authlib.GameProfile;
import com.mojang.authlib.minecraft.MinecraftProfileTexture;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Util;

/**
 * Talks to Mojang for the skin changer: looks up any player's skin, reads your own, and changes your account's skin
 * (the same thing the launcher does), so it shows on every server and in singleplayer.
 */
public final class MojangSkins {
    private static final String SKINS = "https://api.minecraftservices.com/minecraft/profile/skins";
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).followRedirects(HttpClient.Redirect.NORMAL).build();

    /** A skin picture and whether it uses slim (Alex) arms. `url` is set when it already lives on Mojang's servers. */
    public record Skin(byte[] png, boolean slim, String url) {
    }

    /** Any player's current skin, by username. */
    public static CompletableFuture<Skin> lookup(String name) {
        Minecraft mc = Minecraft.getInstance();
        return CompletableFuture.supplyAsync(() -> {
            UUID id = mc.services().profileResolver().fetchByName(name).map(GameProfile::id)
                .orElseThrow(() -> new IllegalStateException("No Minecraft player is called " + name));
            return skinOf(id);
        }, Util.nonCriticalIoPool());
    }

    /** Your own account's skin right now. */
    public static CompletableFuture<Skin> mine() {
        Minecraft mc = Minecraft.getInstance();
        return CompletableFuture.supplyAsync(() -> skinOf(mc.getUser().getProfileId()), Util.nonCriticalIoPool());
    }

    private static Skin skinOf(UUID id) {
        Minecraft mc = Minecraft.getInstance();
        var result = mc.services().sessionService().fetchProfile(id, false);
        if (result == null) {
            throw new IllegalStateException("Couldn't reach Mojang");
        }
        var textures = mc.services().sessionService().getTextures(result.profile());
        MinecraftProfileTexture skin = textures.skin();
        if (skin == null) {
            throw new IllegalStateException(result.profile().name() + " uses a default skin");
        }
        boolean slim = "slim".equals(skin.getMetadata("model"));
        return new Skin(download(skin.getUrl()), slim, skin.getUrl());
    }

    static byte[] download(String url) {
        try {
            HttpResponse<byte[]> r = HTTP.send(HttpRequest.newBuilder(URI.create(url.replace("http://", "https://"))).timeout(Duration.ofSeconds(20)).GET().build(),
                HttpResponse.BodyHandlers.ofByteArray());
            if (r.statusCode() != 200) {
                throw new IllegalStateException("Skin download failed (" + r.statusCode() + ")");
            }
            return r.body();
        } catch (IOException | InterruptedException e) {
            throw new IllegalStateException("Skin download failed: " + e.getMessage());
        }
    }

    /** Changes your account's skin. Uses the Mojang URL when there is one, else uploads the picture. */
    public static CompletableFuture<Void> apply(Skin skin) {
        String token = Minecraft.getInstance().getUser().getAccessToken();
        return CompletableFuture.runAsync(() -> {
            if (token == null || token.isBlank() || token.length() < 20) {
                throw new IllegalStateException("You need to be signed in with a Microsoft account to change your skin");
            }
            String variant = skin.slim() ? "slim" : "classic";
            HttpRequest req;
            // Mojang's firewall now blocks the "use this URL" form, so always upload the picture itself
            if (false) {
                JsonObject body = new JsonObject();
                body.addProperty("variant", variant);
                body.addProperty("url", skin.url());
                req = HttpRequest.newBuilder(URI.create(SKINS)).timeout(Duration.ofSeconds(30))
                    .header("Authorization", "Bearer " + token).header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body.toString())).build();
            } else {
                String boundary = "----solsmod" + System.nanoTime();
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] nl = "\r\n".getBytes(StandardCharsets.UTF_8);
                out.writeBytes(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"variant\"\r\n\r\n" + variant + "\r\n").getBytes(StandardCharsets.UTF_8));
                out.writeBytes(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"skin.png\"\r\nContent-Type: image/png\r\n\r\n")
                    .getBytes(StandardCharsets.UTF_8));
                out.writeBytes(skin.png());
                out.writeBytes(nl);
                out.writeBytes(("--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
                req = HttpRequest.newBuilder(URI.create(SKINS)).timeout(Duration.ofSeconds(30))
                    .header("Authorization", "Bearer " + token).header("Content-Type", "multipart/form-data; boundary=" + boundary)
                    .header("User-Agent", "Minecraft Solsmod")
                    .POST(HttpRequest.BodyPublishers.ofByteArray(out.toByteArray())).build();
            }
            try {
                HttpResponse<String> r = HTTP.send(req, HttpResponse.BodyHandlers.ofString());
                if (r.statusCode() == 401) {
                    throw new IllegalStateException("Mojang didn't accept your sign-in. Restart the game from the launcher and try again");
                }
                if (r.statusCode() == 429) {
                    throw new IllegalStateException("Too many skin changes. Wait a minute and try again");
                }
                if (r.statusCode() / 100 != 2) {
                    String msg = r.body().stripLeading().startsWith("<") ? "the request was blocked" : r.body();
                    try {
                        JsonObject j = JsonParser.parseString(r.body()).getAsJsonObject();
                        msg = j.has("errorMessage") ? j.get("errorMessage").getAsString() : j.has("error") ? j.get("error").getAsString() : msg;
                    } catch (RuntimeException ignored) {
                    }
                    throw new IllegalStateException("Mojang said no (" + r.statusCode() + "): " + msg);
                }
            } catch (IOException | InterruptedException e) {
                throw new IllegalStateException("Couldn't reach Mojang: " + e.getMessage());
            }
        }, Util.nonCriticalIoPool());
    }

    private MojangSkins() {
    }
}
