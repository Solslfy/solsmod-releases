package dev.stone.solsmod.client;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

public class BlockPickerScreen extends Screen {
    private static final int COLS = 9;
    private static final int ROWS = 6;
    private static final int SLOT = 18;
    private final SensorScreen parent;
    private final List<Block> all = new ArrayList<>();
    private List<Block> shown = new ArrayList<>();
    private EditBox search;
    private int scroll;

    public BlockPickerScreen(SensorScreen parent) {
        super(Component.literal("Choose blocks to detect"));
        this.parent = parent;
        this.all.add(Blocks.WATER);
        this.all.add(Blocks.LAVA);

        for (Item item : BuiltInRegistries.ITEM) {
            if (item instanceof BlockItem bi && !bi.getBlock().defaultBlockState().isAir() && !this.all.contains(bi.getBlock())) {
                this.all.add(bi.getBlock());
            }
        }

        this.shown = this.all;
    }

    public SensorScreen parent() {
        return this.parent;
    }

    private int left() {
        return this.width / 2 - 81;
    }

    private int top() {
        return this.height / 2 - 70;
    }

    @Override
    protected void init() {
        this.search = new EditBox(this.font, this.left(), this.top() - 24, 162, 18, Component.literal("Search"));
        this.search.setHint(Component.literal("Search blocks..."));
        this.search.setResponder(text -> this.filter());
        this.addRenderableWidget(this.search);
        this.addRenderableWidget(
            Button.builder(Component.literal("Done"), b -> Minecraft.getInstance().gui.setScreen(this.parent))
                .bounds(this.width / 2 - 50, this.top() + 108 + 30, 100, 20)
                .build()
        );
        this.setInitialFocus(this.search);
        this.filter();
    }

    private void filter() {
        String q = this.search == null ? "" : this.search.getValue().trim().toLowerCase();
        if (q.isEmpty()) {
            this.shown = this.all;
        } else {
            List<Block> out = new ArrayList<>();

            for (Block b : this.all) {
                if (b.getName().getString().toLowerCase().contains(q) || BuiltInRegistries.BLOCK.getKey(b).getPath().contains(q.replace(' ', '_'))) {
                    out.add(b);
                }
            }

            this.shown = out;
        }

        this.scroll = 0;
    }

    private int maxScroll() {
        return Math.max(0, (this.shown.size() + 9 - 1) / 9 - 6);
    }

    private static ItemStack icon(Block b) {
        if (b == Blocks.WATER) {
            return new ItemStack(Items.WATER_BUCKET);
        } else if (b == Blocks.LAVA) {
            return new ItemStack(Items.LAVA_BUCKET);
        } else {
            ItemStack s = new ItemStack(b.asItem());
            return s.isEmpty() ? new ItemStack(Items.BARRIER) : s;
        }
    }

    private Block at(double mx, double my) {
        int col = (int)Math.floor((mx - this.left()) / 18.0);
        int row = (int)Math.floor((my - this.top()) / 18.0);
        if (col >= 0 && col < 9 && row >= 0 && row < 6) {
            int i = (row + this.scroll) * 9 + col;
            return i < this.shown.size() ? this.shown.get(i) : null;
        } else {
            return null;
        }
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        Block b = this.at(event.x(), event.y());
        if (b != null) {
            this.parent.sendFilter(4, BuiltInRegistries.BLOCK.getId(b));
            return true;
        } else {
            return super.mouseClicked(event, doubleClick);
        }
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double dx, double dy) {
        this.scroll = Math.max(0, Math.min(this.maxScroll(), this.scroll - (int)Math.signum(dy)));
        return true;
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        super.extractRenderState(g, mouseX, mouseY, delta);
        int left = this.left();
        int top = this.top();
        g.centeredText(this.font, this.title, this.width / 2, top - 38, -1);
        g.fill(left - 4, top - 4, left + 162 + 4, top + 108 + 4, -3750202);
        HashSet<Identifier> onList = new HashSet<>(this.parent.blocks());

        for (int r = 0; r < 6; r++) {
            for (int c = 0; c < 9; c++) {
                int x = left + c * 18;
                int y = top + r * 18;
                g.fill(x, y, x + 18, y + 18, -7631989);
                g.fill(x + 1, y + 1, x + 18 - 1, y + 18 - 1, -13158601);
                int i = (r + this.scroll) * 9 + c;
                if (i < this.shown.size()) {
                    Block b = this.shown.get(i);
                    g.item(icon(b), x + 1, y + 1);
                    if (onList.contains(BuiltInRegistries.BLOCK.getKey(b))) {
                        g.outline(x, y, 18, 18, -11141291);
                    }
                }
            }
        }

        int max = this.maxScroll();
        int barX = left + 162 + 6;
        int barH = 108;
        g.fill(barX, top, barX + 6, top + barH, -11184811);
        int knob = max == 0 ? 0 : (barH - 15) * this.scroll / max;
        g.fill(barX, top + knob, barX + 6, top + knob + 15, -2236963);
        Block hover = this.at(mouseX, mouseY);
        int count = this.parent.blocks().size();
        String status = count + "/9 on the list";
        if (hover != null) {
            boolean listed = onList.contains(BuiltInRegistries.BLOCK.getKey(hover));
            status = hover.getName().getString() + (listed ? "  (click to remove)" : "  (click to add)");
        }

        g.centeredText(this.font, Component.literal(status), this.width / 2, top + 108 + 12, hover != null ? -128 : -6250336);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
