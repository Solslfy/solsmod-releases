package dev.stone.solsmod.sorter;

import dev.stone.solsmod.SolsMod;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.HopperMenu;
import net.minecraft.world.inventory.MenuType;

public class SorterMenu extends HopperMenu {
    final SorterHopperBlockEntity be;

    public SorterMenu(int id, Inventory inv) {
        super(id, inv);
        this.be = null;
    }

    public SorterMenu(int id, Inventory inv, SorterHopperBlockEntity be) {
        super(id, inv, be);
        this.be = be;
    }

    @Override
    public MenuType<?> getType() {
        // on a Polymer server everyone gets the plain hopper screen (the filter screen opens separately)
        return dev.stone.solsmod.SolsPolymer.active() ? MenuType.HOPPER : SolsMod.SORTER_MENU;
    }
}
