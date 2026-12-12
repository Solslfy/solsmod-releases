package com.stone.wirelessredstone.client;

import com.stone.wirelessredstone.network.OpenScreenPayload;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.Gui;

public class WirelessRedstoneClient implements ClientModInitializer {
    @Override
    public void onInitializeClient() {
        ClientPlayNetworking.registerGlobalReceiver(OpenScreenPayload.TYPE, (payload, ctx) -> {
            Gui gui = ctx.client().gui;
            if (gui.screen() instanceof FrequencyScreen open && open.getPos().equals(payload.pos())) {
                open.apply(payload);
            } else {
                gui.setScreen(new FrequencyScreen(payload));
            }
        });
    }
}
