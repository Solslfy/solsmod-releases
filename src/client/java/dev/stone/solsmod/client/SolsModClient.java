package dev.stone.solsmod.client;

import dev.stone.solsmod.SolsMod;
import dev.stone.solsmod.copycat.CopycatPanelBlock;
import dev.stone.solsmod.copycat.CopycatStairsBlock;
import dev.stone.solsmod.copycat.CopycatTrapdoorBlock;
import dev.stone.solsmod.sensor.SensorPayloads;
import dev.stone.solsmod.sorter.SorterPayloads;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.model.loading.v1.ModelLoadingPlugin;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.screens.MenuScreens;
import net.minecraft.client.gui.screens.inventory.ContainerScreen;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;

public class SolsModClient implements ClientModInitializer {
    /**
     * Does the world we're in have the same Solsmod blocks and items as this game? Not on a server without Solsmod or with another
     * version of it: sending it one of our items there disconnects us, or gives a different item.
     */
    public static boolean serverSharesOurs() {
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
        if (mc.hasSingleplayerServer() || mc.getConnection() == null) {
            return true;
        }
        if (eu.pb4.polymer.networking.api.client.PolymerClientNetworking.getMetadata(dev.stone.solsmod.SolsPolymer.CLIENT_MARK, net.minecraft.nbt.StringTag.TYPE) == null) {
            // Solsmod from before 1.99.2 doesn't say, and doesn't offer its own look-alikes to us: ours are all there is until it updates
            return ClientPlayNetworking.canSend(SorterPayloads.Filter.TYPE);
        }
        return dev.stone.solsmod.SolsPolymer.sharesOurs(id -> eu.pb4.polymer.networking.api.client.PolymerClientNetworking.getMetadata(id, net.minecraft.nbt.StringTag.TYPE));
    }

    @Override
    public void onInitializeClient() {
        OwnNameTag.register();
        ClearLava.register();
        CompactF3.register();
        // tells a Solsmod server (Polymer) that this player has Solsmod: real blocks and items, no stand-ins
        eu.pb4.polymer.networking.api.client.PolymerClientNetworking.setClientMetadata(dev.stone.solsmod.SolsPolymer.CLIENT_MARK, net.minecraft.nbt.StringTag.valueOf(dev.stone.solsmod.SolsPolymer.version()));
        eu.pb4.polymer.networking.api.client.PolymerClientNetworking.setClientMetadata(dev.stone.solsmod.SolsPolymer.CLIENT_FINGERPRINT, net.minecraft.nbt.StringTag.valueOf(dev.stone.solsmod.SolsPolymer.fingerprint()));
        eu.pb4.polymer.networking.api.client.PolymerClientNetworking.setClientMetadata(dev.stone.solsmod.SolsPolymer.CLIENT_NUMBERS, net.minecraft.nbt.StringTag.valueOf(dev.stone.solsmod.SolsPolymer.numbers()));
        HotkeyProfiles.register();
        UpdateNotice.register();
        ClientPlayNetworking.registerGlobalReceiver(SensorPayloads.Open.TYPE, (payload, ctx) -> {
            Gui gui = ctx.client().gui;
            if (gui.screen() instanceof SensorScreen open && open.getPos().equals(payload.pos())) {
                open.apply(payload);
            } else if (gui.screen() instanceof BlockPickerScreen picker && picker.parent().getPos().equals(payload.pos())) {
                picker.parent().apply(payload);
            } else {
                gui.setScreen(new SensorScreen(payload));
            }
        });
        ClientPlayNetworking.registerGlobalReceiver(SorterPayloads.Open.TYPE, (payload, ctx) -> {
            if (ctx.client().gui.screen() instanceof SorterScreen open && open.getPos().equals(payload.pos())) {
                open.apply(payload);
            } else {
                ctx.client().gui.setScreen(new SorterScreen(payload));
            }
        });
        MenuScreens.register(SolsMod.SORTER_MENU, SorterHopperScreen::new);
        // on servers the sorter opens as a plain hopper screen: give it the Edit list button too
        net.fabricmc.fabric.api.client.screen.v1.ScreenEvents.AFTER_INIT.register((client, screen, w, h) -> {
            if (screen instanceof net.minecraft.client.gui.screens.inventory.HopperScreen hs && !(screen instanceof SorterHopperScreen)
                && hs.getTitle().getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents t
                && t.getKey().equals("block.solsmod.sorter_hopper")) {
                net.fabricmc.fabric.api.client.screen.v1.Screens.getWidgets(screen).add(
                    net.minecraft.client.gui.components.Button.builder(net.minecraft.network.chat.Component.literal("Edit list"),
                            b -> net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking.send(new SorterPayloads.OpenList()))
                        .bounds((w - 176) / 2 + 176 - 62, (h - 133) / 2 + 3, 58, 14).build());
            }
        });
        // skin changer button in the pause menu
        net.fabricmc.fabric.api.client.screen.v1.ScreenEvents.AFTER_INIT.register((mc, screen, w, h) -> {
            if (screen instanceof net.minecraft.client.gui.screens.PauseScreen pause && pause.showsPauseMenu()) {
                net.fabricmc.fabric.api.client.screen.v1.Screens.getWidgets(screen).add(net.minecraft.client.gui.components.Button.builder(
                    net.minecraft.network.chat.Component.literal("Change Skin"), b -> mc.gui.setScreen(new dev.stone.solsmod.client.skin.SkinScreen(screen)))
                    .bounds(4, 4, 90, 20).build());
                // the highlight starts on Disconnect
                for (Object n : net.fabricmc.fabric.api.client.screen.v1.Screens.getWidgets(screen).toArray()) {
                    if (n instanceof net.minecraft.client.gui.components.AbstractWidget w2
                        && w2.getMessage().getContents() instanceof net.minecraft.network.chat.contents.TranslatableContents tc
                        && (tc.getKey().equals("menu.disconnect") || tc.getKey().equals("menu.returnToMenu"))) {
                        screen.setFocused(w2);
                        break;
                    }
                }
            }
        });
        ClientPlayNetworking.registerGlobalReceiver(dev.stone.solsmod.sub.WorldTransfer.Ask.TYPE,
            (payload, ctx) -> ctx.client().gui.setScreen(new ImportScreen(payload.name())));
        ClientPlayNetworking.registerGlobalReceiver(dev.stone.solsmod.sub.WorldTransfer.Status.TYPE, (payload, ctx) -> {
            if (ctx.client().gui.screen() instanceof ImportScreen screen) {
                screen.status(payload);
            }
        });
        ClientPlayNetworking.registerGlobalReceiver(dev.stone.solsmod.pearl.SpawnMap.Open.TYPE,
            (payload, ctx) -> ctx.client().gui.setScreen(new SpawnMapScreen(payload)));
        ClientPlayNetworking.registerGlobalReceiver(dev.stone.solsmod.pearl.SpawnMap.Tile.TYPE, (payload, ctx) -> {
            if (ctx.client().gui.screen() instanceof SpawnMapScreen map) {
                map.addTile(payload);
            }
        });
        MenuScreens.register(SolsMod.NPC_GEAR_MENU, ContainerScreen::new);
        ModelLoadingPlugin.register(
            ctx -> ctx.modifyBlockModelAfterBake()
                .register(
                    (model, context) -> (BlockStateModel)(context.state().getBlock() instanceof CopycatPanelBlock
                        ? new CopycatPanelModel(model)
                        : (
                            !(context.state().getBlock() instanceof CopycatTrapdoorBlock) && !(context.state().getBlock() instanceof CopycatStairsBlock)
                                ? model
                                : new CopycatTrapdoorModel(model)
                        ))
                )
        );
    }
}
