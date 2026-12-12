package dev.stone.eventdetector.client;

import dev.stone.eventdetector.DetectorMode;
import dev.stone.eventdetector.net.Payloads;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

public class DetectorSettingsScreen extends Screen {
    private static final int BUTTON_WIDTH = 160;
    private static final int BUTTON_HEIGHT = 20;
    private static final int SPACING = 24;
    private final BlockPos pos;
    private DetectorMode mode;

    public DetectorSettingsScreen(BlockPos pos, int mode) {
        super(Component.literal("Event Detector Settings"));
        this.pos = pos;
        this.mode = DetectorMode.byId(mode);
    }

    @Override
    protected void init() {
        DetectorMode[] modes = DetectorMode.values();
        int top = this.height / 2 - modes.length * 24 / 2 + 10;
        int left = this.width / 2 - 80 + 12;

        for (int i = 0; i < modes.length; i++) {
            DetectorMode option = modes[i];
            this.addRenderableWidget(Button.builder(this.label(option), button -> this.select(option)).bounds(left, top + i * 24, 160, 20).build());
        }

        this.addRenderableWidget(
            Button.builder(Component.literal("Done"), button -> this.onClose()).bounds(this.width / 2 - 50, top + modes.length * 24 + 8, 100, 20).build()
        );
    }

    private Component label(DetectorMode option) {
        return Component.literal(option == this.mode ? "> " + option.displayName() + " <" : option.displayName());
    }

    private void select(DetectorMode option) {
        this.mode = option;
        ClientPlayNetworking.send(new Payloads.SetMode(this.pos, option.ordinal()));
        this.rebuildWidgets();
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float partialTick) {
        super.extractRenderState(graphics, mouseX, mouseY, partialTick);
        DetectorMode[] modes = DetectorMode.values();
        int top = this.height / 2 - modes.length * 24 / 2 + 10;
        int iconX = this.width / 2 - 80 - 12;
        graphics.centeredText(this.font, this.title, this.width / 2, top - 32, -1);
        graphics.centeredText(this.font, Component.literal("Mode: " + this.mode.displayName()), this.width / 2, top - 18, -5592406);

        for (int i = 0; i < modes.length; i++) {
            Item icon = modes[i].icon();
            if (icon != null) {
                graphics.item(new ItemStack(icon), iconX, top + i * 24 + 2);
            }
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
