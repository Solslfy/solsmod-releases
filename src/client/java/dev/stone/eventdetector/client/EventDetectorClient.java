package dev.stone.eventdetector.client;

import com.mojang.blaze3d.platform.InputConstants.Type;
import dev.stone.eventdetector.EventDetectorBlock;
import dev.stone.eventdetector.EventDetectorMod;
import dev.stone.eventdetector.ReplaceMode;
import dev.stone.eventdetector.net.Payloads;
import dev.stone.solsmod.client.SolsModClient;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.KeyMapping.Category;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

public class EventDetectorClient implements ClientModInitializer {
    public static final Category CATEGORY = Category.register(EventDetectorMod.id("main"));
    public static final KeyMapping OPEN_SETTINGS = KeyMappingHelper.registerKeyMapping(
        new KeyMapping("key.eventdetector.open_settings", Type.KEYSYM, 73, CATEGORY)
    );

    @Override
    public void onInitializeClient() {
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (OPEN_SETTINGS.consumeClick()) {
                onSettingsKey(client);
            }
        });
        ClientPlayNetworking.registerGlobalReceiver(
            Payloads.OpenSettings.TYPE, (payload, context) -> context.client().gui.setScreen(new DetectorSettingsScreen(payload.pos(), payload.mode()))
        );
        ClientPlayNetworking.registerGlobalReceiver(Payloads.ReplaceModeSync.TYPE, (payload, context) -> ReplaceMode.clientEnabled = payload.enabled());
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> ReplaceMode.clientEnabled = false);
    }

    private static void onSettingsKey(Minecraft client) {
        if (client.player != null && client.level != null) {
            HitResult hit = client.hitResult;
            if (hit instanceof BlockHitResult blockHit
                && hit.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK
                && ClientPlayNetworking.canSend(Payloads.OpenSettingsRequest.TYPE)
                // on a server with another version it's a plain block here: the server knows if it's a detector
                && (!SolsModClient.serverSharesOurs() || client.level.getBlockState(blockHit.getBlockPos()).getBlock() instanceof EventDetectorBlock)) {
                ClientPlayNetworking.send(new Payloads.OpenSettingsRequest(blockHit.getBlockPos()));
            }
        }
    }
}
