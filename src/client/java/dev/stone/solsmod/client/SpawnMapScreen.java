package dev.stone.solsmod.client;

import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.systems.RenderSystem;
import dev.stone.solsmod.pearl.SpawnMap;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.util.Util;
import org.lwjgl.glfw.GLFW;

/**
 * The Pearl Drop's spawn map: a top-down map of the world around the Pearl Drop. Left click / drag paints spawn
 * spots, right click / drag erases, scroll zooms, middle drag (or WASD / arrow keys) moves the map.
 *
 * <p>The whole range is one texture (terrain with the picked spots on top) and the map draws the part in view, so
 * every zoom costs the same single draw a frame. Only 64x64 tiles that changed are sent to the graphics card.
 */
public class SpawnMapScreen extends Screen {
    /** A picked block: the old see-through pink (0xC0FF40FF) as it looked over the map's dark background. */
    private static final int PICKED = 0xFFC434C4;
    private static final int LOADING = 0xFF202020;
    private static final int OUTSIDE = 0xFF101010;
    /** Tiles asked for at once (nearest the middle first), so zooming out doesn't flood the server. */
    private static final int IN_FLIGHT = 16;
    /** The same for tiles that need new terrain, and for all tiles on a server without {@link SpawnMap.Ask}. */
    private static final int GENERATING = 2;
    private static final int IN_FLIGHT_OLD = 8;
    /** A tile that hasn't come back after this long is asked for again (new terrain can take a while to generate). */
    private static final long RETRY_MS = 30000;
    /** Changed tiles sent to the graphics card per frame at most; the rest wait for the next frame. */
    private static final int UPLOADS_PER_FRAME = 64;
    /** Tiles along each side of the texture: enough for the whole range wherever the Pearl Drop is in its tile. */
    private static final int GRID = 2 * SpawnMap.RANGE / SpawnMap.TILE + 1;
    private static final int TEXTURE = GRID * SpawnMap.TILE;
    private static final Identifier TEXTURE_ID = Identifier.fromNamespaceAndPath("solsmod", "spawn_map");
    private static final int[] SCALES = {1, 2, 3, 4, 6, 8, 12, 16};

    private final BlockPos block;
    private final Set<Long> spots;
    /** The block at the texture's top left corner. */
    private final int gridX;
    private final int gridZ;
    /** Each tile's colours, row by row; null until they arrive. */
    private final int[][] tiles = new int[GRID * GRID][];
    /** When each tile was asked for, 0 if it isn't on its way. */
    private final long[] asked = new long[GRID * GRID];
    /** Tiles without terrain yet: asked for last, a few at a time. */
    private final BitSet noTerrain = new BitSet(GRID * GRID);
    /** Tiles whose part of the texture is out of date (new colours or changed spots). */
    private final BitSet dirty = new BitSet(GRID * GRID);
    /** The map's texture; its own image is one tile big, used to send changed tiles. Null until drawn. */
    private DynamicTexture texture;
    /** Whether tiles in view are still on their way. */
    private boolean loading;
    private double cx;
    private double cz;
    private int scale = 3;
    private int dragButton = -1;
    private long lastPainted = Long.MIN_VALUE;
    /** Brush size: paints a square this many blocks wide (1-9). */
    private int brush = 1;
    private Button brushLabel;
    /** The lines above the map, and the ones on it while no spots are picked (set for the window's width). */
    private List<Component> help = List.of();
    private List<Component> noSpots = List.of();

    public SpawnMapScreen(SpawnMap.Open open) {
        super(Component.literal("Spawn map"));
        this.block = open.block();
        this.spots = new LinkedHashSet<>(open.spots());
        this.gridX = Math.floorDiv(this.block.getX() - SpawnMap.RANGE, SpawnMap.TILE) * SpawnMap.TILE;
        this.gridZ = Math.floorDiv(this.block.getZ() - SpawnMap.RANGE, SpawnMap.TILE) * SpawnMap.TILE;
        this.cx = this.block.getX() + 0.5;
        this.cz = this.block.getZ() + 0.5;
    }

    public BlockPos getBlock() {
        return this.block;
    }

    public void addTile(SpawnMap.Tile tile) {
        int i = this.tileAt(tile.x0(), tile.z0());
        if (i < 0) {
            return;
        }
        this.asked[i] = 0;
        if (tile.colors().isEmpty()) {
            this.noTerrain.set(i);
            return;
        }
        int[] c = new int[SpawnMap.TILE * SpawnMap.TILE];
        for (int p = 0; p < c.length && p < tile.colors().size(); p++) {
            c[p] = tile.colors().get(p);
        }
        this.tiles[i] = c;
        this.dirty.set(i);
    }

    // ------------------------------------------------------------------ layout

    private int mapLeft() {
        return 8;
    }

    private int mapTop() {
        return 14 + 10 * this.help.size();
    }

    private int mapRight() {
        return this.width - 8;
    }

    private int mapBottom() {
        return this.height - 40; // the status line is between the map and the buttons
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

    /** These two on one line, or on a line each when the window is too narrow for that. */
    private List<Component> fit(String first, String between, String second) {
        String both = first + between + second;
        return this.font.width(both) <= this.width - 24 ? List.of(Component.literal(both)) : List.of(Component.literal(first), Component.literal(second));
    }

    @Override
    protected void init() {
        this.help = this.fit("Left: pick   Right: erase   Scroll: zoom", "   ", "Middle drag / WASD: move   [ ]: brush");
        this.noSpots = this.fit("No spots picked: pearls land where you aim,", " ", "or around the block with redstone");
        int y = this.height - 26;
        // (narrower on a small window, or Save would be off the screen)
        int x = Math.max(112, this.width / 2 - 150);
        int w = Math.min(98, (this.width - 8 - x - 8) / 3);
        this.addRenderableWidget(Button.builder(Component.literal("-"), b -> this.setBrush(this.brush - 1)).bounds(8, y, 20, 20).build());
        this.brushLabel = this.addRenderableWidget(Button.builder(Component.literal("Brush " + this.brush), b -> this.setBrush(this.brush % 9 + 1))
            .bounds(30, y, 56, 20).build());
        this.addRenderableWidget(Button.builder(Component.literal("+"), b -> this.setBrush(this.brush + 1)).bounds(88, y, 20, 20).build());
        this.addRenderableWidget(Button.builder(Component.literal("Clear Spots"), b -> {
            this.spots.clear();
            this.dirty.set(0, GRID * GRID);
        }).bounds(x, y, w, 20).build());
        this.addRenderableWidget(Button.builder(Component.literal("Cancel"), b -> this.onClose()).bounds(x + w + 4, y, w, 20).build());
        this.addRenderableWidget(Button.builder(Component.literal("Save Spots"), b -> {
            ClientPlayNetworking.send(new SpawnMap.Save(this.block, new ArrayList<>(this.spots)));
            this.onClose();
        }).bounds(x + 2 * (w + 4), y, w, 20).build());
    }

    // ------------------------------------------------------------------ map data

    /** The number of the tile this block is in, or -1 if the map doesn't reach it. */
    private int tileAt(int x, int z) {
        int tx = Math.floorDiv(x - this.gridX, SpawnMap.TILE);
        int tz = Math.floorDiv(z - this.gridZ, SpawnMap.TILE);
        return tx < 0 || tz < 0 || tx >= GRID || tz >= GRID ? -1 : tz * GRID + tx;
    }

    private int tileX(int i) {
        return this.gridX + i % GRID * SpawnMap.TILE;
    }

    private int tileZ(int i) {
        return this.gridZ + i / GRID * SpawnMap.TILE;
    }

    /**
     * Asks for the missing tiles in view, nearest the middle first, a few at a time. Explored land comes first, tiles
     * that need new terrain after that.
     */
    private void requestTiles(int x0, int x1, int z0, int z1) {
        long now = Util.getMillis();
        boolean canAsk = ClientPlayNetworking.canSend(SpawnMap.Ask.TYPE);
        int room = canAsk ? IN_FLIGHT : IN_FLIGHT_OLD;
        int roomNew = GENERATING;
        List<Integer> want = new ArrayList<>();
        List<Integer> wantNew = new ArrayList<>();
        this.loading = false;
        for (int i = 0; i < this.tiles.length; i++) {
            if (this.asked[i] != 0 && now - this.asked[i] >= RETRY_MS) {
                this.asked[i] = 0;
            }
            boolean inView = this.tiles[i] == null && this.tileX(i) <= x1 && this.tileX(i) + SpawnMap.TILE > x0
                && this.tileZ(i) <= z1 && this.tileZ(i) + SpawnMap.TILE > z0
                // the texture's last row and column can be all out of range
                && this.tileX(i) <= this.block.getX() + SpawnMap.RANGE && this.tileZ(i) <= this.block.getZ() + SpawnMap.RANGE;
            this.loading |= inView;
            if (this.asked[i] != 0) {
                if (this.noTerrain.get(i)) {
                    roomNew--;
                } else {
                    room--;
                }
            } else if (inView) {
                (this.noTerrain.get(i) ? wantNew : want).add(i);
            }
        }
        this.request(want, room, false, canAsk, now);
        if (want.isEmpty()) {
            this.request(wantNew, roomNew, true, canAsk, now);
        }
    }

    private void request(List<Integer> want, int room, boolean generate, boolean canAsk, long now) {
        if (room <= 0 || want.isEmpty()) {
            return;
        }
        double half = SpawnMap.TILE / 2.0;
        want.sort(Comparator.comparingDouble(i -> Math.hypot(this.tileX(i) + half - this.cx, this.tileZ(i) + half - this.cz)));
        for (int i : want.subList(0, Math.min(room, want.size()))) {
            ClientPlayNetworking.send(canAsk ? new SpawnMap.Ask(this.block, this.tileX(i), this.tileZ(i), generate)
                : new SpawnMap.Request(this.block, this.tileX(i), this.tileZ(i)));
            this.asked[i] = now;
        }
    }

    /** Makes the texture the first time, and brings changed tiles up to date. */
    private void updateTexture() {
        if (this.texture == null) {
            this.texture = new DynamicTexture(() -> "Solsmod spawn map", TEXTURE, TEXTURE, false);
            this.texture.getPixels().fillRect(0, 0, TEXTURE, TEXTURE, OUTSIDE);
            int x0 = this.block.getX() - SpawnMap.RANGE - this.gridX;
            int z0 = this.block.getZ() - SpawnMap.RANGE - this.gridZ;
            this.texture.getPixels().fillRect(x0, z0, 2 * SpawnMap.RANGE + 1, 2 * SpawnMap.RANGE + 1, LOADING);
            this.texture.upload();
            // from here on only single tiles are sent, so the big image can go
            this.texture.setPixels(new NativeImage(SpawnMap.TILE, SpawnMap.TILE, false));
            this.minecraft.getTextureManager().register(TEXTURE_ID, this.texture);
            for (int i = 0; i < this.tiles.length; i++) {
                this.dirty.set(i, this.tiles[i] != null);
            }
            for (long spot : this.spots) {
                this.spotChanged(SpawnMap.x(spot), SpawnMap.z(spot));
            }
        }
        NativeImage img = this.texture.getPixels();
        int left = UPLOADS_PER_FRAME;
        for (int i = this.dirty.nextSetBit(0); i >= 0 && left > 0; i = this.dirty.nextSetBit(i + 1), left--) {
            int[] c = this.tiles[i];
            for (int dz = 0; dz < SpawnMap.TILE; dz++) {
                for (int dx = 0; dx < SpawnMap.TILE; dx++) {
                    img.setPixel(dx, dz, this.shade(this.tileX(i) + dx, this.tileZ(i) + dz, c == null ? LOADING : c[dz * SpawnMap.TILE + dx]));
                }
            }
            RenderSystem.getDevice().createCommandEncoder()
                .writeToTexture(this.texture.getTexture(), img, 0, 0, i % GRID * SpawnMap.TILE, i / GRID * SpawnMap.TILE);
            this.dirty.clear(i);
        }
    }

    private void spotChanged(int x, int z) {
        int i = this.tileAt(x, z);
        if (i >= 0) {
            this.dirty.set(i);
        }
    }

    @Override
    public void removed() {
        if (this.texture != null) {
            this.minecraft.getTextureManager().release(TEXTURE_ID);
            this.texture = null;
        }
        super.removed();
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
        boolean changed;
        if (add) {
            changed = this.spots.add(SpawnMap.pack(x, z));
        } else {
            changed = this.spots.remove(SpawnMap.pack(x, z));
        }
        if (changed) {
            this.spotChanged(x, z);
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
        this.requestTiles(x0, x1, z0, z1);
        this.updateTexture();
        // the part of the texture in view, cut to the map's frame
        int bx0 = Math.max(x0, this.gridX);
        int bz0 = Math.max(z0, this.gridZ);
        int w = Math.min(x1 + 1, this.gridX + TEXTURE) - bx0;
        int h = Math.min(z1 + 1, this.gridZ + TEXTURE) - bz0;
        if (w > 0 && h > 0) {
            g.enableScissor(l, t, r, b);
            g.blit(RenderPipelines.GUI_TEXTURED, TEXTURE_ID, (int) Math.floor(originX + bx0 * s), (int) Math.floor(originZ + bz0 * s),
                bx0 - this.gridX, bz0 - this.gridZ, w * s, h * s, w, h, TEXTURE, TEXTURE);
            g.disableScissor();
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
            int brushSize = this.brush * s;
            int x0b = Math.max(l, ox);
            int z0b = Math.max(t, oz);
            int x1b = Math.min(r, ox + brushSize);
            int z1b = Math.min(b, oz + brushSize);
            if (x1b > x0b && z1b > z0b) {
                g.outline(x0b, z0b, x1b - x0b, z1b - z0b, 0xC0FFFFFF);
            }
        }
        for (int i = 0; i < this.help.size(); i++) {
            g.centeredText(this.font, this.help.get(i), this.width / 2, 8 + 10 * i, 0xFFFFFFFF);
        }
        if (this.spots.isEmpty()) {
            g.fill(l, t, r, t + 5 + 10 * this.noSpots.size(), 0xC0000000);
            for (int i = 0; i < this.noSpots.size(); i++) {
                g.centeredText(this.font, this.noSpots.get(i), this.width / 2, t + 3 + 10 * i, 0xFFFFFFFF);
            }
        }
        String status = this.spots.size() + " spot" + (this.spots.size() == 1 ? "" : "s") + " picked";
        if (this.inMap(mouseX, mouseY)) {
            int bx = (int) Math.floor(this.blockXAt(mouseX));
            int bz = (int) Math.floor(this.blockZAt(mouseY));
            status += "   " + bx + ", " + bz + (this.inRange(bx, bz) ? "" : " (too far)");
        }
        if (this.loading) {
            status += "   loading map...";
        }
        g.text(this.font, Component.literal(status), l, b + 4, 0xFFC0C0C0);
    }

    private int shade(int x, int z, int terrain) {
        if (!this.inRange(x, z)) {
            return OUTSIDE;
        }
        return !this.spots.isEmpty() && this.spots.contains(SpawnMap.pack(x, z)) ? PICKED : terrain;
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
