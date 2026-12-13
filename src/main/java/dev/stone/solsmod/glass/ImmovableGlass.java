package dev.stone.solsmod.glass;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Function;
import net.minecraft.core.Direction;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.StainedGlassBlock;
import net.minecraft.world.level.block.TransparentBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.BlockBehaviour.Properties;
import net.minecraft.world.level.material.PushReaction;

public final class ImmovableGlass {
    public static final Map<String, Item> ITEMS = new LinkedHashMap<>();
    public static final Map<Block, Block> TWIN = new HashMap<>();

    private ImmovableGlass() {
    }

    static boolean seamless(Block self, Block twin, BlockState adj) {
        return adj.is(self) || adj.is(twin);
    }

    private static Properties props(Block copyOf, ResourceKey<Block> key) {
        return Properties.ofFullCopy(copyOf).setId(key).pushReaction(PushReaction.BLOCK);
    }

    private static void add(String id, Block twin, Function<ResourceKey<Block>, Block> make) {
        ResourceKey<Block> bk = ResourceKey.create(Registries.BLOCK, Identifier.fromNamespaceAndPath("solsmod", id));
        ResourceKey<Item> ik = ResourceKey.create(Registries.ITEM, Identifier.fromNamespaceAndPath("solsmod", id));
        Block b = Registry.register(BuiltInRegistries.BLOCK, bk, make.apply(bk));
        Item i = Registry.register(
            BuiltInRegistries.ITEM, ik, new BlockItem(b, new net.minecraft.world.item.Item.Properties().setId(ik).useBlockDescriptionPrefix())
        );
        ITEMS.put(id, i);
        if (twin != null) {
            TWIN.put(b, twin); // glass only: hides the seam between it and its vanilla twin
        }
    }

    public static void init() {
    }

    static {
        add("immovable_glass", Blocks.GLASS, k -> new ImmovableGlass.ClearGlass(props(Blocks.GLASS, k)));

        for (DyeColor c : DyeColor.values()) {
            Block vanilla = BuiltInRegistries.BLOCK.getValue(Identifier.withDefaultNamespace(c.getName() + "_stained_glass"));
            add("immovable_" + c.getName() + "_stained_glass", vanilla, k -> new ImmovableGlass.ColoredGlass(c, vanilla, props(vanilla, k)));
        }

        // solid blocks pistons can't push or pull (look and break exactly like the vanilla block)
        add("immovable_white_concrete", null, k -> new Block(props(BuiltInRegistries.BLOCK.getValue(Identifier.withDefaultNamespace("white_concrete")), k)));
        add("immovable_smooth_stone", null, k -> new Block(props(Blocks.SMOOTH_STONE, k)));
    }

    static class ClearGlass extends TransparentBlock {
        ClearGlass(Properties p) {
            super(p);
        }

        @Override
        protected boolean skipRendering(BlockState s, BlockState adj, Direction d) {
            return ImmovableGlass.seamless(this, Blocks.GLASS, adj) || super.skipRendering(s, adj, d);
        }
    }

    static class ColoredGlass extends StainedGlassBlock {
        private final Block twin;

        ColoredGlass(DyeColor c, Block twin, Properties p) {
            super(c, p);
            this.twin = twin;
        }

        @Override
        protected boolean skipRendering(BlockState s, BlockState adj, Direction d) {
            return ImmovableGlass.seamless(this, this.twin, adj) || super.skipRendering(s, adj, d);
        }
    }
}
