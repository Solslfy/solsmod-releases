package dev.stone.solsmod.pearl;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.Fluids;

/**
 * The spawn map for players without Solsmod: a chest menu whose top 5 rows are a top-down grid of the world
 * (each slot shows the block on top), with arrows to move, zoom and a Clear and Done button. Click a slot to pick
 * or unpick it; picked slots shine.
 */
public class SpawnGridMenu extends ChestMenu {
    private static final int COLS = 9;
    private static final int ROWS = 5;
    private static final int[] ZOOMS = {1, 2, 4, 8, 16};
    private static final int WEST = 45;
    private static final int NORTH = 46;
    private static final int SOUTH = 47;
    private static final int EAST = 48;
    private static final int ZOOM_IN = 49;
    private static final int ZOOM_OUT = 50;
    private static final int CLEAR = 51;
    private static final int INFO = 52;
    private static final int DONE = 53;

    private final SimpleContainer box;
    private final PearlDropBlockEntity be;
    private final ServerLevel level;
    private final Set<Long> spots;
    private int cx;
    private int cz;
    private int zoom = 0;

    private SpawnGridMenu(int id, Inventory inv, SimpleContainer box, PearlDropBlockEntity be) {
        super(MenuType.GENERIC_9x6, id, inv, box, 6);
        this.box = box;
        this.be = be;
        this.level = (ServerLevel) be.getLevel();
        this.spots = new LinkedHashSet<>(be.getSpots());
        this.cx = be.getBlockPos().getX();
        this.cz = be.getBlockPos().getZ();
        this.draw();
    }

    public static void open(ServerPlayer player, PearlDropBlockEntity be) {
        player.openMenu(new SimpleMenuProvider((id, inv, p) -> new SpawnGridMenu(id, inv, new SimpleContainer(54), be),
            Component.literal("Spawn map (click to pick)")));
    }

    private int size() {
        return ZOOMS[this.zoom];
    }

    /** West/north corner block of a grid cell. */
    private int cellX(int col) {
        return this.cx + (col - COLS / 2) * this.size() - this.size() / 2;
    }

    private int cellZ(int row) {
        return this.cz + (row - ROWS / 2) * this.size() - this.size() / 2;
    }

    private List<Long> cellBlocks(int row, int col) {
        List<Long> out = new ArrayList<>();
        for (int dx = 0; dx < this.size(); dx++) {
            for (int dz = 0; dz < this.size(); dz++) {
                out.add(SpawnMap.pack(this.cellX(col) + dx, this.cellZ(row) + dz));
            }
        }
        return out;
    }

    private static ItemStack button(Item item, String name, String... lore) {
        ItemStack s = new ItemStack(item);
        s.set(DataComponents.CUSTOM_NAME, Component.literal(name).withStyle(s2 -> s2.withItalic(false).withColor(ChatFormatting.YELLOW)));
        List<Component> lines = new ArrayList<>();
        for (String l : lore) {
            lines.add(Component.literal(l).withStyle(s2 -> s2.withItalic(false).withColor(ChatFormatting.GRAY)));
        }
        s.set(DataComponents.LORE, new ItemLore(lines));
        return s;
    }

    private Item shown(int x, int z) {
        if (this.level.getChunkSource().getChunkNow(x >> 4, z >> 4) == null) {
            return Items.COBWEB; // not loaded right now (don't freeze the server generating it)
        }
        int h = this.level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE, x, z);
        BlockPos top = new BlockPos(x, h - 1, z);
        BlockState st = this.level.getBlockState(top);
        if (st.getFluidState().is(Fluids.WATER) || st.getFluidState().is(Fluids.FLOWING_WATER)) {
            return Items.WATER_BUCKET;
        }
        if (st.getFluidState().is(Fluids.LAVA) || st.getFluidState().is(Fluids.FLOWING_LAVA)) {
            return Items.LAVA_BUCKET;
        }
        Item item = st.getBlock().asItem();
        return item == Items.AIR ? Items.GLASS : item;
    }

    private void draw() {
        BlockPos home = this.be.getBlockPos();
        for (int row = 0; row < ROWS; row++) {
            for (int col = 0; col < COLS; col++) {
                int x = this.cellX(col) + this.size() / 2;
                int z = this.cellZ(row) + this.size() / 2;
                List<Long> blocks = this.cellBlocks(row, col);
                long picked = blocks.stream().filter(this.spots::contains).count();
                boolean isHome = home.getX() >= this.cellX(col) && home.getX() < this.cellX(col) + this.size()
                    && home.getZ() >= this.cellZ(row) && home.getZ() < this.cellZ(row) + this.size();
                ItemStack s = new ItemStack(isHome ? Items.CRYING_OBSIDIAN : this.shown(x, z));
                String where = this.size() == 1 ? x + ", " + z
                    : this.cellX(col) + ", " + this.cellZ(row) + " (" + this.size() + "x" + this.size() + ")";
                s.set(DataComponents.CUSTOM_NAME, Component.literal(picked > 0 ? "Spawn spot " + where : where)
                    .withStyle(st -> st.withItalic(false).withColor(picked > 0 ? ChatFormatting.LIGHT_PURPLE : ChatFormatting.WHITE)));
                List<Component> lore = new ArrayList<>();
                if (isHome) {
                    lore.add(Component.literal("The Pearl Drop block").withStyle(st -> st.withItalic(false).withColor(ChatFormatting.GRAY)));
                }
                if (picked > 0 && picked < blocks.size()) {
                    lore.add(Component.literal(picked + " of " + blocks.size() + " blocks picked").withStyle(st -> st.withItalic(false).withColor(ChatFormatting.GRAY)));
                }
                lore.add(Component.literal(picked == blocks.size() ? "Click to unpick" : "Click to pick").withStyle(st -> st.withItalic(false).withColor(ChatFormatting.GRAY)));
                s.set(DataComponents.LORE, new ItemLore(lore));
                if (picked > 0) {
                    s.set(DataComponents.ENCHANTMENT_GLINT_OVERRIDE, true);
                }
                this.box.setItem(row * COLS + col, s);
            }
        }
        int step = this.size() * 4;
        this.box.setItem(WEST, button(Items.ARROW, "Move west", step + " blocks"));
        this.box.setItem(NORTH, button(Items.ARROW, "Move north", step + " blocks"));
        this.box.setItem(SOUTH, button(Items.ARROW, "Move south", step + " blocks"));
        this.box.setItem(EAST, button(Items.ARROW, "Move east", step + " blocks"));
        this.box.setItem(ZOOM_IN, button(Items.SPYGLASS, "Zoom in", "Each slot is " + this.size() + "x" + this.size() + " blocks"));
        this.box.setItem(ZOOM_OUT, button(Items.MAP, "Zoom out", "Each slot is " + this.size() + "x" + this.size() + " blocks"));
        this.box.setItem(CLEAR, button(Items.BARRIER, "Clear spots", "Pearls land where you aim again"));
        this.box.setItem(INFO, button(Items.ENDER_PEARL, this.spots.size() + " spawn spot" + (this.spots.size() == 1 ? "" : "s"),
            "Every pearl lands on a picked block,", "spread evenly over them.", "No spots = where you aim the rod."));
        this.box.setItem(DONE, button(Items.EMERALD, "Done", "Back to NPC Gear"));
        this.broadcastChanges();
    }

    private void save() {
        this.be.setSpots(new ArrayList<>(this.spots));
    }

    @Override
    public void clicked(int slotId, int button, ContainerInput input, Player player) {
        if (slotId < 0 || slotId >= 54 || input != ContainerInput.PICKUP) {
            return; // the player's own inventory, shift/number keys, double clicks: nothing moves
        }
        int step = this.size() * 4;
        if (slotId < ROWS * COLS) {
            List<Long> blocks = this.cellBlocks(slotId / COLS, slotId % COLS);
            if (this.spots.containsAll(blocks)) {
                blocks.forEach(this.spots::remove);
            } else {
                for (long b : blocks) {
                    if (this.spots.size() >= SpawnMap.MAX_SPOTS) {
                        break;
                    }
                    this.spots.add(b);
                }
            }
            this.save();
        } else if (slotId == WEST) {
            this.cx -= step;
        } else if (slotId == EAST) {
            this.cx += step;
        } else if (slotId == NORTH) {
            this.cz -= step;
        } else if (slotId == SOUTH) {
            this.cz += step;
        } else if (slotId == ZOOM_IN) {
            this.zoom = Math.max(0, this.zoom - 1);
        } else if (slotId == ZOOM_OUT) {
            this.zoom = Math.min(ZOOMS.length - 1, this.zoom + 1);
        } else if (slotId == CLEAR) {
            this.spots.clear();
            this.save();
        } else if (slotId == DONE && player instanceof ServerPlayer sp) {
            NpcGearMenu.reopen(sp, this.be);
            return;
        } else {
            return;
        }
        BlockPos home = this.be.getBlockPos();
        this.cx = Math.max(home.getX() - SpawnMap.RANGE, Math.min(home.getX() + SpawnMap.RANGE, this.cx));
        this.cz = Math.max(home.getZ() - SpawnMap.RANGE, Math.min(home.getZ() + SpawnMap.RANGE, this.cz));
        player.level().playSound(null, player.blockPosition(), SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.PLAYERS, 0.4F, 1.0F);
        this.draw();
    }

    @Override
    public ItemStack quickMoveStack(Player player, int slot) {
        return ItemStack.EMPTY;
    }

    @Override
    public boolean stillValid(Player player) {
        return !this.be.isRemoved();
    }

    @Override
    public void removed(Player player) {
        this.box.clearContent();
        super.removed(player);
    }
}
