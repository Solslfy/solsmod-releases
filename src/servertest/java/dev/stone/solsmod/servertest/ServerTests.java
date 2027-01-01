package dev.stone.solsmod.servertest;

import dev.stone.solsmod.agent.CodeAgentTest;
import dev.stone.solsmod.galaxy.GalaxyTest;
import dev.stone.solsmod.galaxy.CrackerTest;
import dev.stone.solsmod.galaxy.SalvageTest;
import dev.stone.solsmod.galaxy.SpaceTest;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameType;

/**
 * Runs the server tests on a started server (./gradlew runServerTest) and closes it, with exit code 1 when any failed.
 * Tests run one after another on their own thread, in the order they're listed, on the same world.
 */
public final class ServerTests implements ModInitializer {
    public interface Test {
        void run(ServerTests t) throws Exception;
    }

    private static final Map<String, Test> TESTS = new LinkedHashMap<>();

    static {
        // add new tests here
        TESTS.put("Solsmod updater backups", dev.stone.solsmod.UpdaterTest::run);
        DropTest.register(TESTS);
        SpawnMapTest.register(TESTS);
        PearlDropLandTest.register(TESTS);
        SubSettingsTest.register(TESTS);
        PearlDropTest.register(TESTS);
        PearlDropBigTest.register(TESTS);
        DeathBanTest.register(TESTS);
        PearlDropRemoveTest.register(TESTS);
        HopperBlinkTest.register(TESTS);
        RestartDetectorTest.register(TESTS);
        CopycatLookTest.register(TESTS);
        StandInLookTest.register(TESTS);
        StandInUseTest.register(TESTS);
        WirelessViewTest.register(TESTS);
        CopycatPanelTest.register(TESTS);
        CopycatStairsWalkTest.register(TESTS);
        CopycatProtectTest.register(TESTS);
        NpcNameTagTest.register(TESTS);
        GalaxyTest.register(TESTS);
        dev.stone.solsmod.galaxy.AliensTest.register(TESTS);
        dev.stone.solsmod.galaxy.EmpireTest.register(TESTS);
        dev.stone.solsmod.galaxy.NuclearTest.register(TESTS);
        SpaceTest.register(TESTS);
        SalvageTest.register(TESTS);
        CrackerTest.register(TESTS);
        CodeAgentTest.register(TESTS);
        RankTest.register(TESTS);
        CommandNamesTest.register(TESTS);
        DisguiseTest.register(TESTS);
        VanishTest.register(TESTS);
        ModerationTest.register(TESTS);
        ChungieTest.register(TESTS);
    }

    public final MinecraftServer server;
    private final List<TestClient> clients = new CopyOnWriteArrayList<>();
    /** When the last test ended (or the first began): one that hangs is noticed, however many tests there are. */
    private volatile long lastDone = System.nanoTime();

    private ServerTests(MinecraftServer server) {
        this.server = server;
    }

    public ServerTests() {
        this(null);
    }

    @Override
    public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(s -> {
            Thread t = new Thread(() -> new ServerTests(s).runAll(), "Solsmod server tests");
            t.setDaemon(true);
            t.start();
        });
    }

    private void runAll() {
        Thread limit = new Thread(() -> {
            while (System.nanoTime() - this.lastDone < 5 * 60 * 1_000_000_000L) {
                sleep(1000);
            }
            System.out.println("SOLSTEST STOPPED: one test took over 5 minutes");
            System.out.flush();
            Runtime.getRuntime().halt(1); // never stays running when something hangs
        }, "Server test time limit");
        limit.setDaemon(true);
        limit.start();

        // Gradle was killed: nobody reads the result any more, and a server left behind holds a gigabyte the next run waits for
        ProcessHandle.current().parent().ifPresent(gradle -> gradle.onExit().thenRun(() -> Runtime.getRuntime().halt(1)));

        Thread ticker = new Thread(() -> {
            while (true) {
                this.clients.forEach(TestClient::tick);
                sleep(50);
            }
        }, "Test client ticks");
        ticker.setDaemon(true);
        ticker.start();

        // at night creepers blew up the ground the players stand on, and they were kicked for floating
        command("gamerule spawn_monsters false");

        String only = System.getProperty("solstest.only", "");
        int ran = 0;
        List<String> failed = new ArrayList<>();
        for (var test : TESTS.entrySet()) {
            if (Arrays.stream(only.split(",", -1)).noneMatch(test.getKey()::contains)) {
                continue;
            }
            ran++;
            try {
                test.getValue().run(this);
                System.out.println("SOLSTEST PASS " + test.getKey());
            } catch (Throwable e) {
                failed.add(test.getKey());
                System.out.println("SOLSTEST FAIL " + test.getKey() + ": " + (e instanceof AssertionError ? e.getMessage() : e));
                if (!(e instanceof AssertionError)) {
                    e.printStackTrace(System.out);
                }
            } finally {
                this.clients.forEach(TestClient::leave);
                sleep(500);
                this.clients.clear();
                // the death ban tests turn the server's on, and then whoever a later test kills is banned
                onServer(() -> com.zack858.orbitalstrikewemmbu.OrbitalStrikeWemmbuMod.mainConfig().setDeathBanEnabled(false));
                this.lastDone = System.nanoTime();
            }
        }
        System.out.println("SOLSTEST DONE " + (ran - failed.size()) + " of " + ran + " passed" + (failed.isEmpty() ? "" : ", failed: " + failed));
        System.out.flush();
        if (failed.isEmpty() && ran > 0) {
            try {
                Files.createFile(Path.of("passed")); // the Gradle task looks for it
            } catch (IOException e) {
                e.printStackTrace(System.out);
            }
        }
        this.server.halt(true);
        Runtime.getRuntime().halt(failed.isEmpty() && ran > 0 ? 0 : 1);
    }

    /** A new player joins; back once they're in the world and the server has put them at the lobby's spawn. */
    public TestClient join(String name) {
        return join(name, true);
    }

    /** The same for a player who says no to the resource pack. */
    public TestClient join(String name, boolean takesPack) {
        TestClient c = new TestClient(this.server, name, takesPack);
        this.clients.add(c);
        waitFor(name + " to join", () -> {
            check(c.disconnected() == null, name + " couldn't join: " + c.disconnected());
            return c.inGame() && player(c) != null && player(c).connection.hasClientLoaded();
        });
        int loaded = fromServer(this.server::getTickCount);
        waitFor(name + " to be moved to the lobby", () -> this.server.getTickCount() > loaded + 1);
        return c;
    }

    /** Nothing in the world can kill them (a slime did once, and whoever dies in a sub server is still dead there in the next test). */
    public void safe(TestClient c) {
        onServer(() -> player(c).setGameMode(GameType.CREATIVE));
    }

    public void leave(TestClient c) {
        c.leave();
        waitFor(c.name + " to leave", () -> player(c) == null);
        this.clients.remove(c);
    }

    /** The server's side of a test client. A new object after every death, so don't keep it. */
    public ServerPlayer player(TestClient c) {
        return this.server.getPlayerList().getPlayer(c.uuid());
    }

    /** Where they are for the server and in their own game, and whether the world around them runs: for what a failed test says. */
    public String where(TestClient c) {
        return fromServer(() -> {
            ServerPlayer p = player(c);
            if (p == null) {
                return c.name + " is gone (" + c.disconnected() + ")";
            }
            var chunks = p.level().getChunkSource();
            String tickets;
            try {
                var field = chunks.getClass().getDeclaredField("ticketStorage");
                field.setAccessible(true);
                tickets = ((net.minecraft.world.level.TicketStorage) field.get(chunks)).getTickets(p.chunkPosition().pack()).toString();
            } catch (ReflectiveOperationException e) {
                tickets = "?";
            }
            return c.name + " is in " + p.level().dimension().identifier() + " at " + p.position() + (p.isDeadOrDying() ? ", dead" : "") + (p.isSpectator() ? ", watching" : "") + ", in their game at " + c.position()
                + ", their chunk " + p.chunkPosition() + " (last " + p.getLastSectionPos() + ") " + (p.level().isPositionEntityTicking(p.blockPosition()) ? "runs" : "stands still") + ", tickets " + tickets
                + ", " + chunks.getChunkDebugData(p.chunkPosition()) + ", tick " + this.server.getTickCount();
        });
    }

    /** Runs a command from the console. */
    public void command(String command) {
        onServer(() -> this.server.getCommands().performPrefixedCommand(this.server.createCommandSourceStack(), command));
    }

    public void onServer(Runnable r) {
        this.server.executeBlocking(r);
    }

    public <T> T fromServer(Supplier<T> s) {
        // a waitFor check already runs on the server's thread, waiting for it there would never end
        return this.server.isSameThread() ? s.get() : this.server.submit(s).join();
    }

    public void waitFor(String what, BooleanSupplier done) {
        long until = System.currentTimeMillis() + 60000;
        while (!fromServer(done::getAsBoolean)) {
            check(System.currentTimeMillis() < until, "waited a minute for " + what);
            sleep(50);
        }
    }

    public static void check(boolean ok, String otherwise) {
        if (!ok) {
            throw new AssertionError(otherwise);
        }
    }

    public static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
    }
}
