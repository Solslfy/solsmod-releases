package com.stone.wirelessredstone.client;

import com.stone.wirelessredstone.FrequencyData;
import com.stone.wirelessredstone.network.ConfigurePayload;
import com.stone.wirelessredstone.network.OpenScreenPayload;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;

public class FrequencyScreen extends Screen {
    private static final int WHITE = -1;
    private static final int GRAY = -6250336;
    private static final int RED = -43691;
    private final BlockPos pos;
    private int frequency;
    private boolean receiver;
    private int lastFrequency;
    private EditBox input;
    private Button setButton;
    private Button lastButton;
    private Button modeButton;

    public FrequencyScreen(OpenScreenPayload data) {
        super(Component.literal("Wireless Redstone Block"));
        this.pos = data.pos();
        this.apply(data);
    }

    public BlockPos getPos() {
        return this.pos;
    }

    public void apply(OpenScreenPayload data) {
        this.frequency = data.frequency();
        this.receiver = data.receiver();
        this.lastFrequency = data.lastFrequency();
        if (this.input != null) {
            this.input.setValue(this.frequency > 0 ? Integer.toString(this.frequency) : "");
            this.refreshButtons();
        }
    }

    @Override
    protected void init() {
        int cx = this.width / 2;
        int y = this.height / 2 - 55;
        this.input = new EditBox(this.font, cx - 75, y + 30, 100, 20, Component.literal("Frequency"));
        this.input.setMaxLength(4);
        this.input.setHint(Component.literal("1-9999"));
        this.input.setValue(this.frequency > 0 ? Integer.toString(this.frequency) : "");
        this.input.setResponder(s -> {
            String digits = s.replaceAll("[^0-9]", "");
            if (!digits.equals(s)) {
                this.input.setValue(digits);
            }

            this.refreshButtons();
        });
        this.addRenderableWidget(this.input);
        this.setButton = this.addRenderableWidget(Button.builder(Component.literal("Set"), b -> this.submit()).bounds(cx + 29, y + 30, 46, 20).build());
        this.addRenderableWidget(Button.builder(Component.literal("Unique Frequency"), b -> this.send(1, 0)).bounds(cx - 75, y + 56, 150, 20).build());
        this.lastButton = this.addRenderableWidget(Button.builder(Component.empty(), b -> this.send(2, 0)).bounds(cx - 75, y + 80, 150, 20).build());
        this.modeButton = this.addRenderableWidget(
            Button.builder(Component.empty(), b -> this.send(3, this.receiver ? 0 : 1)).bounds(cx - 75, y + 104, 150, 20).build()
        );
        this.addRenderableWidget(Button.builder(Component.literal("Done"), b -> this.onClose()).bounds(cx - 75, y + 132, 150, 20).build());
        this.setInitialFocus(this.input);
        this.refreshButtons();
    }

    private void refreshButtons() {
        if (this.setButton != null) {
            this.setButton.active = this.parsedInput() > 0;
            this.lastButton.setMessage(Component.literal(this.lastFrequency > 0 ? "Last Frequency (" + this.lastFrequency + ")" : "Last Frequency (none)"));
            this.lastButton.active = this.lastFrequency > 0 && this.lastFrequency != this.frequency;
            this.modeButton.setMessage(Component.literal("Mode: " + (this.receiver ? "Receiver" : "Transmitter")));
        }
    }

    private int parsedInput() {
        try {
            int f = Integer.parseInt(this.input.getValue());
            return FrequencyData.isValid(f) ? f : 0;
        } catch (NumberFormatException var2) {
            return 0;
        }
    }

    private void submit() {
        int f = this.parsedInput();
        if (f > 0) {
            this.send(0, f);
        }
    }

    private void send(int action, int value) {
        ClientPlayNetworking.send(new ConfigurePayload(this.pos, action, value));
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (event.isConfirmation() && this.input.isFocused()) {
            this.submit();
            return true;
        } else {
            return super.keyPressed(event);
        }
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        super.extractRenderState(g, mouseX, mouseY, delta);
        int cx = this.width / 2;
        int y = this.height / 2 - 55;
        g.centeredText(this.font, this.title, cx, y, -1);
        Component current = this.frequency > 0 ? Component.literal("Current frequency: " + this.frequency) : Component.literal("No frequency set");
        g.centeredText(this.font, current, cx, y + 15, this.frequency > 0 ? -6250336 : -43691);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
