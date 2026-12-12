package dev.stone.solsmod.client;

import dev.stone.solsmod.sorter.SorterPayloads;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.inventory.HopperScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.HopperMenu;

public class SorterHopperScreen extends HopperScreen {
    public SorterHopperScreen(HopperMenu menu, Inventory inv, Component title) {
        super(menu, inv, title);
    }

    @Override
    protected void init() {
        super.init();
        this.addRenderableWidget(
            Button.builder(Component.literal("Edit list"), b -> ClientPlayNetworking.send(new SorterPayloads.OpenList()))
                .bounds(this.leftPos + this.imageWidth - 62, this.topPos + 3, 58, 14)
                .build()
        );
    }
}
