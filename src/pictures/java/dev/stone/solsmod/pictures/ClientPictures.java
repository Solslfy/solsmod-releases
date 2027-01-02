package dev.stone.solsmod.pictures;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.screenshot.TestScreenshotOptions;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;

/** Joins the {@link SceneServer} with a real game client and takes the pictures. Nothing in here may need Solsmod: it also runs without. */
public class ClientPictures implements FabricClientGameTest {
    @Override
    public void runTest(ClientGameTestContext ctx) {
        String address = "127.0.0.1:25599";
        String name = System.getProperty("pictures.name", "mod");
        ctx.waitFor(c -> c.gui.screen() instanceof TitleScreen);
        ctx.runOnClient(c -> {
            ServerData data = new ServerData("pictures", address, ServerData.Type.OTHER);
            data.setResourcePackStatus(Boolean.getBoolean("pictures.nopack") ? ServerData.ServerPackStatus.DISABLED : ServerData.ServerPackStatus.ENABLED);
            ConnectScreen.startConnecting(c.gui.screen(), c, ServerAddress.parseString(address), data, false, null);
        });
        ctx.waitFor(c -> c.player != null && c.level != null, 1200);
        ctx.waitTicks(20);
        ctx.runOnClient(c -> c.player.connection.sendCommand("gamemode spectator"));
        ctx.waitTicks(100); // the resource pack loads, the server tells its things in chat
        ctx.runOnClient(c -> c.gui.hud.getChat().clearMessages(true));
        if (Boolean.getBoolean("pictures.f3")) {
            f3(ctx);
            return;
        }
        for (int i = 0; i < SceneServer.SETS.size(); i++) {
            int z = i * SceneServer.APART;
            look(ctx, name + "-" + i + "-front", 5.5, -56.5, z + 7.5, 180, 32);
            look(ctx, name + "-" + i + "-corner", 13.5, -56.5, z + 6, 122, 30);
            look(ctx, name + "-" + i + "-back", 5.5, -56.5, z - 8, 0, 25);
        }
        ctx.runOnClient(c -> c.disconnectFromWorld(net.minecraft.network.chat.Component.empty()));
        ctx.waitFor(c -> c.level == null);
        ctx.setScreen(TitleScreen::new);
    }

    /** -Pf3: the F3 screen, compact (Solsmod's default) and full, with the FPS graph. */
    private static void f3(ClientGameTestContext ctx) {
        ctx.runOnClient(c -> c.player.connection.sendCommand("tp @s 5.5 -58 -8 30 20"));
        ctx.waitTicks(20);
        ctx.runOnClient(c -> c.debugEntries.setOverlayVisible(true));
        ctx.waitTicks(10); // the one-time tip shows in chat
        ctx.takeScreenshot(TestScreenshotOptions.of("f3-tip").disableCounterPrefix().withSize(1280, 720));
        printConfig("after first F3");
        ctx.runOnClient(c -> c.gui.hud.getChat().clearMessages(true));
        ctx.runOnClient(c -> c.gui.hud.getDebugOverlay().toggleFpsCharts());
        ctx.waitTicks(60); // the graph fills up
        ctx.takeScreenshot(TestScreenshotOptions.of("f3-compact").disableCounterPrefix().withSize(1280, 720));
        // Every other chart, small: the profiler pie (drawn on its own), then bandwidth + ping.
        ctx.runOnClient(c -> c.gui.hud.getDebugOverlay().toggleProfilerChart());
        ctx.waitTicks(60);
        ctx.takeScreenshot(TestScreenshotOptions.of("f3-compact-pie").disableCounterPrefix().withSize(1280, 720));
        ctx.runOnClient(c -> c.gui.hud.getDebugOverlay().toggleNetworkCharts());
        ctx.waitTicks(60);
        ctx.takeScreenshot(TestScreenshotOptions.of("f3-compact-network").disableCounterPrefix().withSize(1280, 720));
        ctx.runOnClient(c -> c.player.connection.sendCommand("solsmod-f3 off"));
        ctx.waitTicks(10);
        ctx.runOnClient(c -> c.gui.hud.getChat().clearMessages(true));
        ctx.waitTicks(2);
        ctx.takeScreenshot(TestScreenshotOptions.of("f3-full-pie-network").disableCounterPrefix().withSize(1280, 720));
        ctx.runOnClient(c -> c.gui.hud.getDebugOverlay().toggleFpsCharts());
        ctx.waitTicks(10);
        printConfig("after off");
        ctx.runOnClient(c -> c.gui.hud.getChat().clearMessages(true));
        ctx.waitTicks(2);
        ctx.takeScreenshot(TestScreenshotOptions.of("f3-full").disableCounterPrefix().withSize(1280, 720));
        ctx.runOnClient(c -> c.player.connection.sendCommand("solsmod-f3 on"));
        ctx.waitTicks(10);
        printConfig("after on");
        ctx.takeScreenshot(TestScreenshotOptions.of("f3-on-again").disableCounterPrefix().withSize(1280, 720));
        ctx.runOnClient(c -> c.debugEntries.setOverlayVisible(false));
        ctx.runOnClient(c -> c.gui.hud.getChat().clearMessages(true));
        ctx.waitTicks(5);
        ctx.takeScreenshot(TestScreenshotOptions.of("f3-closed").disableCounterPrefix().withSize(1280, 720));
        ctx.runOnClient(c -> c.disconnectFromWorld(net.minecraft.network.chat.Component.empty()));
        ctx.waitFor(c -> c.level == null);
        ctx.setScreen(TitleScreen::new);
    }

    private static void printConfig(String when) {
        try {
            java.nio.file.Path f = net.fabricmc.loader.api.FabricLoader.getInstance().getConfigDir().resolve("solsmod-client.json");
            System.out.println("PICTURES F3 " + when + ": " + (java.nio.file.Files.exists(f) ? java.nio.file.Files.readString(f) : "(no file)"));
        } catch (Exception e) {
            System.out.println("PICTURES F3 " + when + ": " + e);
        }
    }

    private static void look(ClientGameTestContext ctx, String name, double x, double y, double z, int yaw, int pitch) {
        ctx.runOnClient(c -> c.player.connection.sendCommand("tp @s " + x + " " + (y - 1.62) + " " + z + " " + yaw + " " + pitch));
        ctx.waitTicks(20);
        ctx.runOnClient(c -> c.gui.hud.getChat().clearMessages(true));
        ctx.waitTicks(2);
        ctx.takeScreenshot(TestScreenshotOptions.of(name).disableCounterPrefix().withSize(1280, 720));
    }
}
