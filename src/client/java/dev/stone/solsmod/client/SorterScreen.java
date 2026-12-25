package dev.stone.solsmod.client;

import dev.stone.solsmod.sorter.SorterHopperBlockEntity;
import dev.stone.solsmod.sorter.SorterPayloads;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

public class SorterScreen extends Screen {
    private static final int COLS = 9;
    private static final int ROWS = 6;
    private static final int SLOT = 18;
    private final BlockPos pos;
    private final List<Item> all = new ArrayList<>();
    private List<Item> shown;
    private final List<ItemStack> listed = new ArrayList<>();
    private int match;
    private final List<Button> detailButtons = new ArrayList<>();
    private EditBox search;
    private int scroll;
    private static final String[] TIPS = new String[]{
        "Counts: the item has to be the same kind as one on the list (a diamond sword only matches a diamond sword).\nIgnored: any kind of item matches, as long as the details that count match (e.g. anything named \"Keep\").",
        "Enchantments on the item, and the enchantments stored in enchanted books.",
        "The item's name from an anvil.",
        "Armor trim pattern and material.",
        "Banner patterns, and the base color of banners and shields.",
        "Which potion it is: potions, splash/lingering potions and tipped arrows.",
        "Dye color of leather armor, wolf armor and other dyed items.",
        "Everything else saved on the item that isn't one of the buttons above, for example: lore, book text and author, firework rocket/star effects, map number, items inside bundles and shulker boxes, goat horn sound, suspicious stew effects, player head skins, custom model data, unbreakable and attribute changes.\nDurability and the anvil repair cost never count."
    };

    public SorterScreen(SorterPayloads.Open data) {
        super(Component.literal("Sorter Hopper: items that go out the spout"));
        this.pos = data.pos();

        for (Item item : BuiltInRegistries.ITEM) {
            if (item != Items.AIR) {
                this.all.add(item);
            }
        }

        this.shown = this.all;
        this.apply(data);
    }

    public BlockPos getPos() {
        return this.pos;
    }

    public void apply(SorterPayloads.Open data) {
        this.listed.clear();
        this.listed.addAll(data.items());
        this.match = data.match();
        this.updateDetailLabels();
    }

    private Component detailLabel(int i) {
        if (i == 0) {
            boolean on = (this.match & 128) == 0;
            return Component.literal("Item type: " + (on ? "§acounts" : "§7ignored"));
        } else {
            boolean on = (this.match & 1 << i - 1) != 0;
            return Component.literal(SorterHopperBlockEntity.DETAIL_NAMES[i - 1] + ": " + (on ? "§acounts" : "§7ignored"));
        }
    }

    private void updateDetailLabels() {
        for (int i = 0; i < this.detailButtons.size(); i++) {
            this.detailButtons.get(i).setMessage(this.detailLabel(i));
        }
    }

    private int left() {
        return this.width / 2 - 81;
    }

    private int top() {
        return this.height / 2 - 52;
    }

    @Override
    protected void init() {
        this.search = new EditBox(this.font, this.left(), this.top() - 22, 162, 16, Component.literal("Search"));
        this.search.setHint(Component.literal("Search items..."));
        this.search.setResponder(text -> this.filter());
        this.addRenderableWidget(this.search);
        int by = this.top() + 108 + 22;
        this.addRenderableWidget(Button.builder(Component.literal("Clear list"), bx -> this.send(1, 0)).bounds(this.width / 2 - 104, by, 100, 20).build());
        this.detailButtons.clear();
        int colW = 118;
        int colX = this.left() - colW - 14;

        for (int i = 0; i <= SorterHopperBlockEntity.DETAIL_NAMES.length; i++) {
            int bit = i == 0 ? 128 : 1 << i - 1;
            Button b = Button.builder(this.detailLabel(i), x -> this.send(2, bit))
                .bounds(colX, this.top() - 16 + i * 16, colW, 15)
                .tooltip(Tooltip.create(Component.literal(TIPS[i])))
                .build();
            this.detailButtons.add(this.addRenderableWidget(b));
        }

        this.addRenderableWidget(
            Button.builder(Component.literal("Add held item"), bx -> this.send(3, 0)).bounds(this.left() + 162 + 18, this.top(), 100, 20).build()
        );
        this.addRenderableWidget(Button.builder(Component.literal("Done"), bx -> this.onClose()).bounds(this.width / 2 + 4, by, 100, 20).build());
        this.setInitialFocus(this.search);
        this.filter();
    }

    private void send(int action, int value) {
        ClientPlayNetworking.send(new SorterPayloads.Filter(this.pos, action, value));
    }

    private void filter() {
        String q = this.search == null ? "" : this.search.getValue().trim().toLowerCase();
        if (q.isEmpty()) {
            this.shown = this.all;
        } else {
            List<Item> out = new ArrayList<>();

            for (Item it : this.all) {
                if (new ItemStack(it).getHoverName().getString().toLowerCase().contains(q)
                    || BuiltInRegistries.ITEM.getKey(it).getPath().contains(q.replace(' ', '_'))) {
                    out.add(it);
                }
            }

            this.shown = out;
        }

        this.scroll = 0;
    }

    private int maxScroll() {
        return Math.max(0, (this.shown.size() + 9 - 1) / 9 - 6);
    }

    private Item at(double mx, double my) {
        int col = (int)Math.floor((mx - this.left()) / 18.0);
        int row = (int)Math.floor((my - this.top()) / 18.0);
        if (col >= 0 && col < 9 && row >= 0 && row < 6) {
            int i = (row + this.scroll) * 9 + col;
            return i < this.shown.size() ? this.shown.get(i) : null;
        } else {
            return null;
        }
    }

    private int listedAt(double mx, double my) {
        int lx = this.width / 2 - this.listed.size() * 18 / 2;
        int ly = this.top() - 46;
        if (!(my < ly) && !(my >= ly + 18) && !(mx < lx)) {
            int i = (int)((mx - lx) / 18.0);
            return i < this.listed.size() ? i : -1;
        } else {
            return -1;
        }
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        Item it = this.at(event.x(), event.y());
        if (it != null) {
            if (ClientPlayNetworking.canSend(SorterPayloads.Pick.TYPE)) {
                ClientPlayNetworking.send(new SorterPayloads.Pick(this.pos, BuiltInRegistries.ITEM.getKey(it)));
            } else {
                this.send(0, BuiltInRegistries.ITEM.getId(it)); // a server from before 1.99.2
            }
            return true;
        } else {
            int li = this.listedAt(event.x(), event.y());
            if (li >= 0) {
                this.send(4, li);
                return true;
            } else {
                return super.mouseClicked(event, doubleClick);
            }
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
        g.centeredText(this.font, this.title, this.width / 2, top - 60, -1);
        int lx = this.width / 2 - this.listed.size() * 18 / 2;
        int ly = top - 46;
        if (this.listed.isEmpty()) {
            g.centeredText(this.font, Component.literal("(empty: everything falls out the bottom)"), this.width / 2, ly + 5, -6250336);
        }

        for (int i = 0; i < this.listed.size(); i++) {
            int x = lx + i * 18;
            g.fill(x, ly, x + 18, ly + 18, -11163051);
            g.fill(x + 1, ly + 1, x + 18 - 1, ly + 18 - 1, -13158601);
            g.item(this.listed.get(i), x + 1, ly + 1);
        }

        g.fill(left - 4, top - 4, left + 162 + 4, top + 108 + 4, -3750202);
        Set<Item> on = new HashSet<>();

        for (ItemStack st : this.listed) {
            on.add(st.getItem());
        }

        for (int r = 0; r < 6; r++) {
            for (int c = 0; c < 9; c++) {
                int x = left + c * 18;
                int y = top + r * 18;
                g.fill(x, y, x + 18, y + 18, -7631989);
                g.fill(x + 1, y + 1, x + 18 - 1, y + 18 - 1, -13158601);
                int i = (r + this.scroll) * 9 + c;
                if (i < this.shown.size()) {
                    Item it = this.shown.get(i);
                    g.item(new ItemStack(it), x + 1, y + 1);
                    if (on.contains(it)) {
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
        Item hover = this.at(mouseX, mouseY);
        int hl = this.listedAt(mouseX, mouseY);
        String status = this.listed.size() + "/18 on the list";
        if (hover != null) {
            status = new ItemStack(hover).getHoverName().getString() + (on.contains(hover) ? "  (click to remove)" : "  (click to add)");
        } else if (hl >= 0) {
            status = this.listed.get(hl).getHoverName().getString() + "  (click to remove)";
            hover = Items.AIR;
        }

        g.centeredText(this.font, Component.literal(status), this.width / 2, top + 108 + 9, hover != null ? -128 : -6250336);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
