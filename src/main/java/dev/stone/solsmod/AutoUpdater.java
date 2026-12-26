package dev.stone.solsmod;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.InputStream;
import java.lang.ProcessBuilder.Redirect;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpResponse.BodyHandlers;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.Base64;
import java.util.HexFormat;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import net.fabricmc.api.EnvType;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.ModContainer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class AutoUpdater {
    private static final Logger LOG = LoggerFactory.getLogger("Solsmod");
    public static final String REPO = "Solslfy/solsmod-releases";
    private static final String RAW = "https://raw.githubusercontent.com/Solslfy/solsmod-releases/main/";
    private static final long CHECK_EVERY_MS = 180000L;
    private static volatile Path pendingJar;
    private static volatile Path currentJar;
    public static volatile String pendingVersion;
    private static volatile boolean closing;

    public static void start() {
        Path jar = runningJar();
        if (jar == null) {
            LOG.info("[auto-update] Not running from a jar (dev environment), skipping");
        } else {
            currentJar = jar;
            archiveDisabled(jar.getParent());
            cleanLeftovers(jar);
            Runtime.getRuntime().addShutdownHook(new Thread(AutoUpdater::onClose, "Solsmod auto-update install"));
            Thread t = new Thread(() -> {
                while (!closing) {
                    check(15, 60);

                    try {
                        Thread.sleep(180000L);
                    } catch (InterruptedException var1x) {
                        return;
                    }
                }
            }, "Solsmod auto-update");
            t.setDaemon(true);
            t.start();
        }
    }

    /**
     * Game launch: only checks and downloads (no more surprise restart while the game is starting). When you join a
     * world you get an [Update now] button instead, and anything not installed by then installs when the game closes.
     */
    public static void preLaunch() {
        try {
            if (FabricLoader.getInstance().getEnvironmentType() != EnvType.CLIENT) {
                return;
            }

            Path jar = runningJar();
            if (jar == null) {
                return;
            }

            currentJar = jar;
            check(3, 25);
        } catch (Throwable var3) {
            LOG.info("[auto-update] Pre-launch update check failed: {}", var3.toString());
        }
    }

    /** Called (once, on the game thread's request) after an update finished downloading. */
    public static volatile Runnable onReady;
    private static volatile boolean restarting;

    /** Checks for an update right now, in the background (used when you join a world). */
    public static java.util.concurrent.CompletableFuture<Void> checkSoon() {
        return java.util.concurrent.CompletableFuture.runAsync(() -> check(5, 90), r -> {
            Thread t = new Thread(r, "Solsmod update check");
            t.setDaemon(true);
            t.start();
        });
    }

    /** Whether this system can restart Minecraft by itself (Windows and Linux; not macOS). */
    public static boolean canRestart() {
        return currentJar != null
            && (System.getProperty("os.name", "").toLowerCase().contains("win") || Files.isReadable(Path.of("/proc/self/cmdline")));
    }

    /**
     * Installs the downloaded update by restarting Minecraft into it, with extra launch arguments (e.g.
     * --quickPlaySingleplayer world) so you land back where you were. The caller must then quit the game normally;
     * the helper waits for that, swaps the jar and starts Minecraft again.
     */
    public static boolean restartNow(java.util.List<String> extraArgs) {
        Path next = pendingJar;
        Path old = currentJar;
        if (next == null || old == null || !Files.exists(next)) {
            return false;
        }
        try {
            if (restartInto(next, old, extraArgs)) {
                restarting = true;
                LOG.info("[auto-update] Restarting Minecraft to load Solsmod {}", pendingVersion);
                return true;
            }
        } catch (Exception e) {
            LOG.warn("[auto-update] Couldn't restart into the update: {}", e.toString());
        }
        return false;
    }

    // Keep backups separate from the staging folder that cleanLeftovers prunes.
    static Path backupPath(Path disabled) throws java.io.IOException {
        Path dir = Files.createDirectories(disabled.resolveSibling("solsmod-disabled"));
        String name = disabled.getFileName().toString();
        Path dest = dir.resolve(name);
        for (int i = 2; Files.exists(dest, java.nio.file.LinkOption.NOFOLLOW_LINKS); i++) {
            dest = dir.resolve(i + "-" + name);
        }
        return dest;
    }

    static void archiveDisabled(Path mods) {
        Pattern release = Pattern.compile("Solsmod-26\\.2-fabric-\\d+(?:\\.\\d+)*\\.jar\\.disabled", Pattern.CASE_INSENSITIVE);
        try (Stream<Path> files = Files.list(mods)) {
            for (Path file : files.toList()) {
                if (!release.matcher(file.getFileName().toString()).matches()
                    || !Files.isRegularFile(file, java.nio.file.LinkOption.NOFOLLOW_LINKS)) continue;
                try {
                    Files.move(file, backupPath(file));
                } catch (java.io.IOException e) {
                    LOG.warn("[auto-update] Couldn't archive {}: {}", file, e.toString());
                }
            }
        } catch (java.io.IOException e) {
            LOG.warn("[auto-update] Couldn't list {}: {}", mods, e.toString());
        }
    }

    private static String windowsSwap(Path old, Path disabled, Path next, Path target) {
        return String.join("\n",
            "$ok = $false",
            "for ($i = 0; $i -lt 60; $i++) { try { Move-Item -LiteralPath " + ps(old)
                + " -Destination " + ps(disabled)
                + " -ErrorAction Stop; $ok = $true; break } catch { Start-Sleep -Milliseconds 500 } }",
            "if ($ok) { try { Move-Item -LiteralPath " + ps(next) + " -Destination " + ps(target)
                + " -Force -ErrorAction Stop } catch { Move-Item -LiteralPath " + ps(disabled)
                + " -Destination " + ps(old) + " } }");
    }

    private static boolean restartInto(Path next, Path old, java.util.List<String> extra) throws Exception {
        long pid = ProcessHandle.current().pid();
        Path target = old.getParent().resolve(next.getFileName());
        Path disabled = backupPath(old.resolveSibling(old.getFileName() + ".disabled"));
        String workDir = System.getProperty("user.dir");
        if (System.getProperty("os.name", "").toLowerCase().contains("win")) {
            String script = String.join(
                "\n",
                "$p = " + pid,
                "$cl = (Get-CimInstance Win32_Process -Filter \"ProcessId=$p\").CommandLine",
                "Wait-Process -Id $p -ErrorAction SilentlyContinue",
                "Start-Sleep -Milliseconds 500",
                windowsSwap(old, disabled, next, target),
                "if ($cl) {",
                "  if ($cl.StartsWith('\"')) { $e = $cl.IndexOf('\"', 1); $exe = $cl.Substring(1, $e - 1); $rest = $cl.Substring($e + 1).TrimStart() }",
                "  else { $e = $cl.IndexOf(' '); $exe = $cl.Substring(0, $e); $rest = $cl.Substring($e + 1) }",
                "  $rest = [regex]::Replace($rest, '\\s--quickPlay\\w+\\s+(\"[^\"]*\"|\\S+)', '')",
                "  $rest = $rest + " + ps(winArgs(extra)),
                "  $psi = New-Object System.Diagnostics.ProcessStartInfo $exe, $rest",
                "  $psi.WorkingDirectory = " + ps(Path.of(workDir)),
                "  $psi.UseShellExecute = $false",
                "  [System.Diagnostics.Process]::Start($psi) | Out-Null",
                "}"
            );
            String encoded = Base64.getEncoder().encodeToString(script.getBytes(StandardCharsets.UTF_16LE));
            new ProcessBuilder(
                    "cmd.exe",
                    "/c",
                    "start",
                    "\"\"",
                    "/min",
                    "powershell.exe",
                    "-NoProfile",
                    "-ExecutionPolicy",
                    "Bypass",
                    "-WindowStyle",
                    "Hidden",
                    "-EncodedCommand",
                    encoded
                )
                .start();
            return true;
        } else {
            Path cmdline = Path.of("/proc/self/cmdline");
            if (!Files.isReadable(cmdline)) {
                return false;
            } else {
                String[] args = new String(Files.readAllBytes(cmdline), StandardCharsets.UTF_8).split("\u0000");
                StringBuilder cmd = new StringBuilder();

                for (int i = 0; i < args.length; i++) {
                    if (args[i].startsWith("--quickPlay")) {
                        i++; // drop an old quick play target and its value
                        continue;
                    }
                    cmd.append(sh(args[i])).append(' ');
                }
                for (String a : extra) {
                    cmd.append(sh(a)).append(' ');
                }

                String script = "while kill -0 "
                    + pid
                    + " 2>/dev/null; do sleep 0.3; done; mv -f "
                    + sh(old.toString())
                    + " "
                    + sh(disabled.toString())
                    + " && { mv -f "
                    + sh(next.toString())
                    + " "
                    + sh(target.toString())
                    + " || mv "
                    + sh(disabled.toString())
                    + " "
                    + sh(old.toString())
                    + "; }; cd "
                    + sh(workDir)
                    + " && exec "
                    + cmd;
                new ProcessBuilder("setsid", "sh", "-c", script).redirectOutput(Redirect.DISCARD).redirectError(Redirect.DISCARD).start();
                return true;
            }
        }
    }

    /** Extra arguments as Windows command-line text (each one quoted), with a leading space. */
    private static String winArgs(java.util.List<String> extra) {
        StringBuilder b = new StringBuilder();
        for (String a : extra) {
            b.append(" \"").append(a.replace("\"", "\\\"")).append('"');
        }
        return b.toString();
    }

    private static String ps(String s) {
        return "'" + s.replace("'", "''") + "'";
    }

    private static String ps(Path p) {
        return "'" + p.toString().replace("'", "''") + "'";
    }

    private static String sh(String s) {
        return "'" + s.replace("'", "'\\''") + "'";
    }

    private static void cleanLeftovers(Path jar) {
        try (Stream<Path> files = Files.list(jar.getParent().resolve("solsmod-update"))) {
            String current = currentVersion();

            for (Path f : files.toList()) {
                String n = f.getFileName().toString();
                Matcher m = Pattern.compile("-(\\d+(?:\\.\\d+)*)\\.jar(?:\\.part)?$").matcher(n);
                if (n.endsWith(".part")
                    || n.startsWith("restarted-") && n.endsWith(".txt") && Files.getLastModifiedTime(f).toMillis() < System.currentTimeMillis() - 3600000L
                    || m.find() && compare(m.group(1), current) <= 0) {
                    Files.deleteIfExists(f);
                }
            }
        } catch (Exception var9) {
        }
    }

    private static Path runningJar() {
        ModContainer mod = FabricLoader.getInstance().getModContainer("solsmod").orElse(null);
        if (mod == null) {
            return null;
        } else {
            Path jar = mod.getOrigin().getPaths().get(0);
            return Files.isRegularFile(jar) && jar.toString().endsWith(".jar") ? jar : null;
        }
    }

    public static String currentVersion() {
        return FabricLoader.getInstance().getModContainer("solsmod").map(m -> m.getMetadata().getVersion().getFriendlyString()).orElse("0");
    }

    private static void onClose() {
        closing = true;
        if (restarting) {
            return; // the restart helper is swapping the jar
        }
        check(4, 20);
        install();
    }

    private static synchronized void check(int connectSeconds, int downloadSeconds) {
        try {
            Path jar = currentJar;
            if (jar == null) {
                return;
            }

            String current = currentVersion();
            HttpClient http = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(connectSeconds))
                .followRedirects(java.net.http.HttpClient.Redirect.NORMAL)
                .build();
            HttpRequest req = HttpRequest.newBuilder(
                    URI.create("https://raw.githubusercontent.com/Solslfy/solsmod-releases/main/latest.json?t=" + System.currentTimeMillis())
                )
                .header("User-Agent", "Solsmod-updater")
                .header("Cache-Control", "no-cache")
                .timeout(Duration.ofSeconds(connectSeconds + 5))
                .build();
            HttpResponse<String> res = http.send(req, BodyHandlers.ofString());
            if (res.statusCode() != 200) {
                LOG.info("[auto-update] Couldn't check for updates (HTTP {})", res.statusCode());
                return;
            }

            JsonObject info = JsonParser.parseString(res.body()).getAsJsonObject();
            String latest = info.get("version").getAsString();
            if (compare(latest, current) <= 0) {
                LOG.info("[auto-update] Solsmod {} is up to date (latest {})", current, latest);
                return;
            }

            if (pendingVersion != null && compare(latest, pendingVersion) <= 0) {
                return;
            }

            String file = info.get("file").getAsString();
            String name = file.substring(file.lastIndexOf(47) + 1);
            if (!name.startsWith("Solsmod-") || !name.endsWith(".jar")) {
                LOG.warn("[auto-update] latest.json points at an unexpected file, ignoring it");
                return;
            }

            String sha = info.has("sha256") ? info.get("sha256").getAsString() : null;
            if (sha == null) {
                LOG.warn("[auto-update] latest.json has no checksum, ignoring the update");
                return;
            }

            Path dir = jar.getParent().resolve("solsmod-update");
            Files.createDirectories(dir);
            Path tmp = dir.resolve(name + ".part");
            HttpRequest dl = HttpRequest.newBuilder(URI.create("https://raw.githubusercontent.com/Solslfy/solsmod-releases/main/" + file))
                .header("User-Agent", "Solsmod-updater")
                .timeout(Duration.ofSeconds(downloadSeconds))
                .build();
            HttpResponse<InputStream> body = http.send(dl, BodyHandlers.ofInputStream());
            if (body.statusCode() != 200) {
                LOG.warn("[auto-update] Download failed (HTTP {})", body.statusCode());
                return;
            }

            try (InputStream in = body.body()) {
                Files.copy(in, tmp, StandardCopyOption.REPLACE_EXISTING);
            }

            String got = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(tmp)));
            if (!got.equalsIgnoreCase(sha)) {
                Files.deleteIfExists(tmp);
                LOG.warn("[auto-update] Downloaded jar didn't match the checksum in latest.json, ignoring it");
                return;
            }

            Path ready = dir.resolve(name);
            Files.move(tmp, ready, StandardCopyOption.REPLACE_EXISTING);
            Path older = pendingJar;
            pendingJar = ready;
            pendingVersion = latest;
            if (older != null && !older.equals(ready)) {
                Files.deleteIfExists(older);
            }

            LOG.info("[auto-update] Downloaded Solsmod {} (you have {}). It will be installed when the game closes.", latest, current);
            Runnable notify = onReady;
            if (notify != null && !closing) {
                notify.run();
            }
        } catch (Exception var21) {
            LOG.info("[auto-update] Update check failed: {}", var21.toString());
        }
    }

    private static void install() {
        Path next = pendingJar;
        Path old = currentJar;
        if (next != null && old != null) {
            Path target = old.getParent().resolve(next.getFileName());
            try {
                Path disabled = backupPath(old.resolveSibling(old.getFileName() + ".disabled"));
                if (System.getProperty("os.name", "").toLowerCase().contains("win")) {
                    long pid = ProcessHandle.current().pid();
                    String script = String.join(
                        "\n",
                        "Wait-Process -Id " + pid + " -ErrorAction SilentlyContinue",
                        windowsSwap(old, disabled, next, target)
                    );
                    String encoded = Base64.getEncoder().encodeToString(script.getBytes(StandardCharsets.UTF_16LE));
                    new ProcessBuilder(
                            "cmd.exe",
                            "/c",
                            "start",
                            "\"\"",
                            "/min",
                            "powershell.exe",
                            "-NoProfile",
                            "-ExecutionPolicy",
                            "Bypass",
                            "-WindowStyle",
                            "Hidden",
                            "-EncodedCommand",
                            encoded
                        )
                        .start();
                } else {
                    swap(old, disabled, next, target);
                }
            } catch (Exception var8) {
                System.err.println("[Solsmod auto-update] Install failed: " + var8);
            }
        }
    }

    static void swap(Path old, Path disabled, Path next, Path target) throws java.io.IOException {
        Files.move(old, disabled);
        try {
            Files.move(next, target, StandardCopyOption.REPLACE_EXISTING);
        } catch (java.io.IOException e) {
            Files.move(disabled, old);
            throw e;
        }
    }

    public static int compare(String a, String b) {
        String[] x = a.split("[.+-]");
        String[] y = b.split("[.+-]");

        for (int i = 0; i < Math.max(x.length, y.length); i++) {
            int p = i < x.length ? parse(x[i]) : 0;
            int q = i < y.length ? parse(y[i]) : 0;
            if (p != q) {
                return Integer.compare(p, q);
            }
        }

        return 0;
    }

    private static int parse(String s) {
        try {
            return Integer.parseInt(s.replaceAll("\\D", ""));
        } catch (NumberFormatException var2) {
            return 0;
        }
    }

    private AutoUpdater() {
    }
}
