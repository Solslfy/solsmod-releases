package dev.stone.solsmod.pictures;

import net.fabricmc.fabric.api.client.gametest.v1.FabricClientGameTest;
import net.fabricmc.fabric.api.client.gametest.v1.context.ClientGameTestContext;
import net.fabricmc.fabric.api.client.gametest.v1.screenshot.TestScreenshotOptions;
import java.util.List;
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
        ctx.runOnClient(c -> c.player.connection.sendCommand("scene front")); // into the galaxy
        ctx.waitTicks(200);
        ctx.runOnClient(c -> c.player.connection.sendCommand("gamemode spectator"));
        ctx.waitTicks(10);
        for (String n : List.of("front", "side", "back", "far", "charging", "beam", "hangar", "corridor", "engineering", "hold", "weapon", "defense", "quarters", "bridge", "helm", "window",
            "wreck0", "wreck1", "wreck2", "inside0", "inside1", "inside2")) {
            ctx.runOnClient(c -> c.player.connection.sendCommand("scene " + n));
            ctx.waitTicks(n.equals("front") || n.equals("hangar") ? 160 : n.equals("beam") ? 35 : 60);
            ctx.runOnClient(c -> c.gui.hud.getChat().clearMessages(true));
            ctx.waitTicks(2);
            ctx.takeScreenshot(TestScreenshotOptions.of(name + "-" + n).disableCounterPrefix().withSize(1280, 720));
        }
        ctx.runOnClient(c -> c.disconnectFromWorld(net.minecraft.network.chat.Component.empty()));
        ctx.waitFor(c -> c.level == null);
        ctx.setScreen(TitleScreen::new);
    }

    private static void look(ClientGameTestContext ctx, String name, double x, double y, double z, int yaw, int pitch) {
        ctx.runOnClient(c -> c.player.connection.sendCommand("tp @s " + x + " " + (y - 1.62) + " " + z + " " + yaw + " " + pitch));
        ctx.waitTicks(20);
        ctx.runOnClient(c -> c.gui.hud.getChat().clearMessages(true));
        ctx.waitTicks(2);
        ctx.takeScreenshot(TestScreenshotOptions.of(name).disableCounterPrefix().withSize(1280, 720));
    }
}
