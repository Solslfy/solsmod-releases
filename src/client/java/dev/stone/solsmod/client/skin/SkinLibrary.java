package dev.stone.solsmod.client.skin;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.stone.solsmod.SolsMod;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;
import net.fabricmc.loader.api.FabricLoader;

/** Saved skins: a folder of PNGs (plus a small file saying slim or classic) in .minecraft/solsmod-skins. */
public final class SkinLibrary {
    public record Entry(String name, Path png, boolean slim, String url) {
    }

    public static Path dir() {
        return FabricLoader.getInstance().getGameDir().resolve("solsmod-skins");
    }

    public static List<Entry> list() {
        List<Entry> out = new ArrayList<>();
        if (!Files.isDirectory(dir())) {
            return out;
        }
        try (Stream<Path> files = Files.list(dir())) {
            files.filter(p -> p.getFileName().toString().toLowerCase().endsWith(".png")).sorted(Comparator.comparing(p -> p.getFileName().toString().toLowerCase()))
                .forEach(p -> {
                    String file = p.getFileName().toString();
                    String name = file.substring(0, file.length() - 4);
                    boolean slim = false;
                    String url = null;
                    Path meta = p.resolveSibling(name + ".json");
                    if (Files.exists(meta)) {
                        try {
                            JsonObject j = JsonParser.parseString(Files.readString(meta)).getAsJsonObject();
                            slim = j.has("slim") && j.get("slim").getAsBoolean();
                            url = j.has("url") ? j.get("url").getAsString() : null;
                        } catch (IOException | RuntimeException ignored) {
                        }
                    }
                    out.add(new Entry(name, p, slim, url));
                });
        } catch (IOException e) {
            SolsMod.LOGGER.warn("Couldn't read saved skins: {}", e.toString());
        }
        return out;
    }

    /** File-safe version of a name. */
    public static String clean(String name) {
        String s = name.replaceAll("[^A-Za-z0-9 _.-]", "").trim();
        return s.isEmpty() ? "skin" : s.length() > 40 ? s.substring(0, 40) : s;
    }

    public static void save(String name, MojangSkins.Skin skin) throws IOException {
        Files.createDirectories(dir());
        String n = clean(name);
        Files.write(dir().resolve(n + ".png"), skin.png());
        JsonObject j = new JsonObject();
        j.addProperty("slim", skin.slim());
        if (skin.url() != null) {
            j.addProperty("url", skin.url());
        }
        Files.writeString(dir().resolve(n + ".json"), j.toString());
    }

    public static MojangSkins.Skin load(Entry e) throws IOException {
        return new MojangSkins.Skin(Files.readAllBytes(e.png()), e.slim(), e.url());
    }

    /** Renames a saved skin. Returns the new file name it got. */
    public static String rename(Entry e, String newName) throws IOException {
        String n = clean(newName);
        Path png = dir().resolve(n + ".png");
        if (Files.exists(png) && !png.equals(e.png())) {
            throw new IOException("there's already a saved skin called " + n);
        }
        Files.move(e.png(), png, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        Path meta = e.png().resolveSibling(e.name() + ".json");
        if (Files.exists(meta)) {
            Files.move(meta, dir().resolve(n + ".json"), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        }
        return n;
    }

    public static void delete(Entry e) throws IOException {
        Files.deleteIfExists(e.png());
        Files.deleteIfExists(e.png().resolveSibling(e.name() + ".json"));
    }

    private SkinLibrary() {
    }
}
