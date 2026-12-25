package dev.stone.solsmod.mixin;

import eu.pb4.polymer.blocks.api.BlockResourceCreator;
import eu.pb4.polymer.blocks.api.PolymerBlockResourceUtils;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Polymer only hands out whichever vanilla state it likes; this one can be asked for a certain one. */
@Mixin(value = PolymerBlockResourceUtils.class, remap = false)
public interface PolymerBlocksAccessor {
    @Accessor(value = "CREATOR", remap = false)
    static BlockResourceCreator solsmod$creator() {
        throw new AssertionError();
    }
}
