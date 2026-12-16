package dev.stone.solsmod.client;

import dev.stone.solsmod.pearl.SpawnMap;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

/**
 * The Pearl Drop's spawn map: a top-down map of the world around the Pearl Drop. Left click / drag paints spawn
 * spots, right click / drag erases, scroll zooms, middle drag (or WASD / arrow keys) moves the map.
 */
public class SpawnMapScreen extends Screen {
    private static final int PICKED = 0xC0FF40FF;
    private static final int[] SCALES = {1, 2, 3, 4, 6, 8, 12, 16};

    private final BlockPos block;
    private final Set<Long> spots;
    private final Map<Long, int[]> tiles = new HashMap<>();
    private final Set<Long> asked = new HashSet<>();
    private double cx;
    private double cz;
    private int scale = 3;
    private int dragButton = -1;
    private long lastPainted = Long.MIN_VALUE;
    /** Brush size: paints a square this many blocks wide (1-9). */
    private int brush = 1;
    private Button brushLabel;

    public SpawnMapScreen(SpawnMap.Open open) {
        super(Component.literal("Spawn map"));
        this.block = open.block();
        this.spots = new LinkedHashSet<>(open.spots());
        this.cx = this.block.getX() + 0.5;
        this.cz = this.block.getZ() + 0.5;
    }

    public BlockPos getBlock() {
        return this.block;
    }

    public void addTile(SpawnMap.Tile tile) {
        int[] c = new int[SpawnMap.TILE * SpawnMap.TILE];
        for (int i = 0; i < c.length && i < tile.colors().size(); i++) {
            c[i] = tile.colors().get(i);
        }
        this.tiles.put(SpawnMap.pack(tile.x0(), tile.z0()), c);
    }

    // ------------------------------------------------------------------ layout

    private int mapLeft() {
        return 8;
    }

    private int mapTop() {
        return 24;
    }

    private int mapRight() {
        return this.width - 8;
    }

    private int mapBottom() {
        return this.height - 34;
    }

    private int px() {
        return SCALES[this.scale];
    }

    private double blockXAt(double sx) {
        return this.cx + (sx - (this.mapLeft() + this.mapRight()) / 2.0) / this.px();
    }

    private double blockZAt(double sy) {
        return this.cz + (sy - (this.mapTop() + this.mapBottom()) / 2.0) / this.px();
    }

    private boolean inMap(double x, double y) {
        return x >= this.mapLeft() && x < this.mapRight() && y >= this.mapTop() && y < this.mapBottom();
    }

    @Override
    protected void init() {
        int y = this.height - 26;
        this.addRenderableWidget(Button.builder(Component.literal("-"), b -> this.setBrush(this.brush - 1)).bounds(8, y, 20, 20).build());
        this.brushLabel = this.addRenderableWidget(Button.builder(Component.literal("Brush " + this.brush), b -> this.setBrush(this.brush % 9 + 1))
            .bounds(30, y, 56, 20).build());
        this.addRenderableWidget(Button.builder(Component.literal("+"), b -> this.setBrush(this.brush + 1)).bounds(88, y, 20, 20).build());
        this.addRenderableWidget(Button.builder(Component.literal("Clear Spots"), b -> this.spots.clear()).bounds(Math.max(112, this.width / 2 - 150), y, 98, 20).build());
        this.addRenderableWidget(Button.builder(Component.literal("Cancel"), b -> this.onClose()).bounds(Math.max(112, this.width / 2 - 150) + 102, y, 98, 20).build());
        this.addRenderableWidget(Button.builder(Component.literal("Save Spots"), b -> {
            ClientPlayNetworking.send(new SpawnMap.Save(this.block, new ArrayList<>(this.spots)));
            this.onClose();
        }).bounds(Math.max(112, this.width / 2 - 150) + 204, y, 98, 20).build());
    }

    // ------------------------------------------------------------------ map data

    private int color(int x, int z) {
        int tx = Math.floorDiv(x, SpawnMap.TILE) * SpawnMap.TILE;
        int tz = Math.floorDiv(z, SpawnMap.TILE) * SpawnMap.TILE;
        long key = SpawnMap.pack(tx, tz);
        int[] t = this.tiles.get(key);
        if (t == null) {
            if (Math.abs(tx + SpawnMap.TILE / 2 - this.block.getX()) <= SpawnMap.RANGE + SpawnMap.TILE
                && Math.abs(tz + SpawnMap.TILE / 2 - this.block.getZ()) <= SpawnMap.RANGE + SpawnMap.TILE && this.asked.add(key)) {
                ClientPlayNetworking.send(new SpawnMap.Request(this.block, tx, tz));
            }
            return 0xFF202020;
        }
        return t[(z - tz) * SpawnMap.TILE + (x - tx)];
    }

    private boolean inRange(int x, int z) {
        return Math.abs(x - this.block.getX()) <= SpawnMap.RANGE && Math.abs(z - this.block.getZ()) <= SpawnMap.RANGE;
    }

    // ------------------------------------------------------------------ input

    private void paint(double sx, double sy, boolean add) {
        int bx = (int) Math.floor(this.blockXAt(sx));
        int bz = (int) Math.floor(this.blockZAt(sy));
        long here = SpawnMap.pack(bx, bz);
        if (this.lastPainted != Long.MIN_VALUE) {
            // fill the gap since the last mouse position, so fast drags make solid lines
            int x0 = SpawnMap.x(this.lastPainted);
            int z0 = SpawnMap.z(this.lastPainted);
            int steps = Math.max(Math.abs(bx - x0), Math.abs(bz - z0));
            for (int i = 1; i <= steps; i++) {
                this.set(x0 + Math.round((bx - x0) * (float) i / steps), z0 + Math.round((bz - z0) * (float) i / steps), add);
            }
        }
        this.set(bx, bz, add);
        this.lastPainted = here;
    }

    private void setBrush(int size) {
        this.brush = Math.max(1, Math.min(9, size));
        if (this.brushLabel != null) {
            this.brushLabel.setMessage(Component.literal("Brush " + this.brush));
        }
    }

    /** The whole brush square around a block. */
    private void set(int x, int z, boolean add) {
        int lo = -(this.brush - 1) / 2;
        for (int dx = lo; dx < lo + this.brush; dx++) {
            for (int dz = lo; dz < lo + this.brush; dz++) {
                this.setOne(x + dx, z + dz, add);
            }
        }
    }

    private void setOne(int x, int z, boolean add) {
        if (!this.inRange(x, z)) {
            return;
        }
        if (add) {
            if (this.spots.size() < SpawnMap.MAX_SPOTS) {
                this.spots.add(SpawnMap.pack(x, z));
            }
        } else {
            this.spots.remove(SpawnMap.pack(x, z));
        }
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        if (this.inMap(event.x(), event.y())) {
            this.dragButton = event.button();
            this.lastPainted = Long.MIN_VALUE;
            if (event.button() == 0 || event.button() == 1) {
                this.paint(event.x(), event.y(), event.button() == 0);
            }
            return true;
        }
        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public boolean mouseDragged(MouseButtonEvent event, double dx, double dy) {
        if (this.dragButton == 2) {
            this.cx -= dx / this.px();
            this.cz -= dy / this.px();
            this.clampView();
            return true;
        }
        if ((this.dragButton == 0 || this.dragButton == 1) && this.inMap(event.x(), event.y())) {
            this.paint(event.x(), event.y(), this.dragButton == 0);
            return true;
        }
        return super.mouseDragged(event, dx, dy);
    }

    @Override
    public boolean mouseReleased(MouseButtonEvent event) {
        this.dragButton = -1;
        this.lastPainted = Long.MIN_VALUE;
        return super.mouseReleased(event);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double dx, double dy) {
        double bx = this.blockXAt(mx);
        double bz = this.blockZAt(my);
        int next = Math.max(0, Math.min(SCALES.length - 1, this.scale + (dy > 0 ? 1 : dy < 0 ? -1 : 0)));
        if (next != this.scale) {
            this.scale = next;
            // keep the block under the mouse where it is
            this.cx = bx - (mx - (this.mapLeft() + this.mapRight()) / 2.0) / this.px();
            this.cz = bz - (my - (this.mapTop() + this.mapBottom()) / 2.0) / this.px();
            this.clampView();
        }
        return true;
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        double step = 48.0 / this.px();
        int k = event.input();
        if (k == GLFW.GLFW_KEY_LEFT_BRACKET || k == GLFW.GLFW_KEY_MINUS) {
            this.setBrush(this.brush - 1);
            return true;
        }
        if (k == GLFW.GLFW_KEY_RIGHT_BRACKET || k == GLFW.GLFW_KEY_EQUAL) {
            this.setBrush(this.brush + 1);
            return true;
        }
        if (k == GLFW.GLFW_KEY_W || k == GLFW.GLFW_KEY_UP) {
            this.cz -= step;
        } else if (k == GLFW.GLFW_KEY_S || k == GLFW.GLFW_KEY_DOWN) {
            this.cz += step;
        } else if (k == GLFW.GLFW_KEY_A || k == GLFW.GLFW_KEY_LEFT) {
            this.cx -= step;
        } else if (k == GLFW.GLFW_KEY_D || k == GLFW.GLFW_KEY_RIGHT) {
            this.cx += step;
        } else {
            return super.keyPressed(event);
        }
        this.clampView();
        return true;
    }

    private void clampView() {
        this.cx = Math.max(this.block.getX() - SpawnMap.RANGE, Math.min(this.block.getX() + SpawnMap.RANGE, this.cx));
        this.cz = Math.max(this.block.getZ() - SpawnMap.RANGE, Math.min(this.block.getZ() + SpawnMap.RANGE, this.cz));
    }

    // ------------------------------------------------------------------ drawing

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        super.extractRenderState(g, mouseX, mouseY, delta);
        int l = this.mapLeft();
        int t = this.mapTop();
        int r = this.mapRight();
        int b = this.mapBottom();
        int s = this.px();
        g.fill(l - 1, t - 1, r + 1, b + 1, 0xFF8B8B8B);
        g.fill(l, t, r, b, 0xFF101010);

        int x0 = (int) Math.floor(this.blockXAt(l));
        int x1 = (int) Math.floor(this.blockXAt(r - 1));
        int z0 = (int) Math.floor(this.blockZAt(t));
        int z1 = (int) Math.floor(this.blockZAt(b - 1));
        double originX = (l + r) / 2.0 - this.cx * s;
        double originZ = (t + b) / 2.0 - this.cz * s;
        for (int z = z0; z <= z1; z++) {
            int sy0 = Math.max(t, (int) Math.floor(originZ + z * s));
            int sy1 = Math.min(b, (int) Math.floor(originZ + (z + 1) * s));
            if (sy1 <= sy0) {
                continue;
            }
            // one rectangle per run of same-coloured blocks in the row
            int runStart = x0;
            int runColor = this.shade(x0, z);
            for (int x = x0 + 1; x <= x1 + 1; x++) {
                int c = x <= x1 ? this.shade(x, z) : 0;
                if (x > x1 || c != runColor) {
                    int sx0 = Math.max(l, (int) Math.floor(originX + runStart * s));
                    int sx1 = Math.min(r, (int) Math.floor(originX + x * s));
                    if (sx1 > sx0) {
                        g.fill(sx0, sy0, sx1, sy1, runColor);
                    }
                    runStart = x;
                    runColor = c;
                }
            }
        }

        // the Pearl Drop block
        int hx = (int) Math.floor(originX + this.block.getX() * s);
        int hz = (int) Math.floor(originZ + this.block.getZ() * s);
        if (hx + s > l && hx < r && hz + s > t && hz < b) {
            int m = Math.max(2, s);
            g.outline(hx - (m - s) / 2 - 1, hz - (m - s) / 2 - 1, m + 2, m + 2, 0xFFFFFFFF);
        }

        if (this.inMap(mouseX, mouseY)) {
            int lo = -(this.brush - 1) / 2;
            int bx = (int) Math.floor(this.blockXAt(mouseX)) + lo;
            int bz = (int) Math.floor(this.blockZAt(mouseY)) + lo;
            int ox = (int) Math.floor(originX + bx * s);
            int oz = (int) Math.floor(originZ + bz * s);
            int size = this.brush * s;
            int x0b = Math.max(l, ox);
            int z0b = Math.max(t, oz);
            int x1b = Math.min(r, ox + size);
            int z1b = Math.min(b, oz + size);
            if (x1b > x0b && z1b > z0b) {
                g.outline(x0b, z0b, x1b - x0b, z1b - z0b, 0xC0FFFFFF);
            }
        }
        g.centeredText(this.font, Component.literal("Left: pick   Right: erase   Scroll: zoom   Middle drag / WASD: move   [ ]: brush"),
            this.width / 2, 8, 0xFFFFFFFF);
        String status = this.spots.size() + " spot" + (this.spots.size() == 1 ? "" : "s") + " picked";
        if (this.inMap(mouseX, mouseY)) {
            int bx = (int) Math.floor(this.blockXAt(mouseX));
            int bz = (int) Math.floor(this.blockZAt(mouseY));
            status += "   " + bx + ", " + bz + (this.inRange(bx, bz) ? "" : " (too far)");
        }
        if (this.spots.isEmpty()) {
            status += "   (no spots: pearls land where you aim)";
        }
        g.text(this.font, Component.literal(status), 112, b + 3, 0xFFC0C0C0);
    }

    private int shade(int x, int z) {
        if (!this.inRange(x, z)) {
            return 0xFF101010;
        }
        if (this.spots.contains(SpawnMap.pack(x, z))) {
            return PICKED;
        }
        return this.color(x, z);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
