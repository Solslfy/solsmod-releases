package dev.stone.eventdetector;

import net.minecraft.util.StringRepresentable;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import org.jspecify.annotations.Nullable;

public enum DetectorMode implements StringRepresentable {
    NONE("none", "None"),
    TOTEM("totem", "Totem of Undying"),
    GOAT_HORN("goat_horn", "Goat Horn"),
    FISHING_ROD("fishing_rod", "Fishing Rod");

    private final String serializedName;
    private final String displayName;

    private DetectorMode(String serializedName, String displayName) {
        this.serializedName = serializedName;
        this.displayName = displayName;
    }

    @Override
    public String getSerializedName() {
        return this.serializedName;
    }

    public String displayName() {
        return this.displayName;
    }

    @Nullable
    public Item icon() {
        return switch (this) {
            case NONE -> null;
            case TOTEM -> Items.TOTEM_OF_UNDYING;
            case GOAT_HORN -> Items.GOAT_HORN;
            case FISHING_ROD -> Items.FISHING_ROD;
        };
    }

    public static DetectorMode forStack(ItemStack stack) {
        if (stack.is(Items.TOTEM_OF_UNDYING)) {
            return TOTEM;
        } else if (stack.is(Items.GOAT_HORN)) {
            return GOAT_HORN;
        } else {
            return stack.is(Items.FISHING_ROD) ? FISHING_ROD : NONE;
        }
    }

    public static DetectorMode byId(int id) {
        DetectorMode[] values = values();
        return id >= 0 && id < values.length ? values[id] : NONE;
    }
}
