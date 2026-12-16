package dev.stone.solsmod.client.skin;

import com.mojang.blaze3d.platform.NativeImage;
import dev.stone.solsmod.SkinRefresh;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.PlayerSkinWidget;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.core.ClientAsset;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.entity.player.PlayerModelType;
import net.minecraft.world.entity.player.PlayerSkin;
import org.lwjgl.PointerBuffer;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.util.tinyfd.TinyFileDialogs;

/**
 * The skin changer (from the pause menu). Pick a skin by username, from a PNG file (Browse or drop it on the
 * screen) or from your saved skins, see it on a 3D preview, then Apply: it changes your Minecraft account's skin,
 * so it shows on every server and in singleplayer.
 */
public class SkinScreen extends Screen {
    private static final int ROWS = 7;
    private static int previewCounter;

    private final Screen parent;
    private EditBox username;
    private Button armsButton;
    private Button applyButton;
    private MojangSkins.Skin chosen;
    private String chosenName = "";
    private PlayerSkin preview;
    private Identifier previewTexture;
    private Component status = Component.literal("Look up a player, pick a PNG file or a saved skin, then Apply Skin");
    private int statusColor = 0xFFC0C0C0;
    private int page;
    private boolean busy;
    private boolean libraryEmpty;
    private SkinLibrary.Entry selected;
    private EditBox renameBox;

    public SkinScreen(Screen parent) {
        super(Component.literal("Change Skin"));
        this.parent = parent;
        Minecraft mc = Minecraft.getInstance();
        this.preview = mc.getSkinManager().createLookup(mc.getGameProfile(), false).get();
    }

    private int left() {
        return Math.max(4, (this.width - 450) / 2);
    }

    private int mid() {
        return this.left() + 116;
    }

    private int libX() {
        return this.mid() + 186;
    }

    @Override
    protected void init() {
        int mx = this.mid();
        this.addRenderableWidget(new PlayerSkinWidget(90, 135, this.minecraft.getEntityModels(), () -> this.preview)).setPosition(this.left() + 10, 30);
        this.armsButton = this.addRenderableWidget(Button.builder(this.armsLabel(), b -> {
            if (this.chosen != null) {
                this.chosen = new MojangSkins.Skin(this.chosen.png(), !this.chosen.slim(), this.chosen.url());
                this.showPreview();
            }
            b.setMessage(this.armsLabel());
        }).bounds(this.left() + 5, 170, 100, 20).build());

        String typed = this.username != null ? this.username.getValue() : "";
        this.username = this.addRenderableWidget(new EditBox(this.font, mx, 42, 112, 20, Component.literal("Username")));
        this.username.setMaxLength(16);
        this.username.setValue(typed);
        this.username.setHint(Component.literal("e.g. Notch"));
        this.addRenderableWidget(Button.builder(Component.literal("Look Up"), b -> this.lookUp()).bounds(mx + 116, 42, 60, 20).build());
        this.addRenderableWidget(Button.builder(Component.literal("Browse File..."), b -> this.browse()).bounds(mx, 70, 176, 20).build());
        this.addRenderableWidget(Button.builder(Component.literal("Use My Current Skin"), b -> this.useMine()).bounds(mx, 94, 176, 20).build());
        this.addRenderableWidget(Button.builder(Component.literal("Save to Library"), b -> this.saveToLibrary()).bounds(mx, 118, 176, 20).build());
        this.applyButton = this.addRenderableWidget(Button.builder(Component.literal("Apply Skin"), b -> this.apply()).bounds(mx, 150, 176, 20).build());
        this.addRenderableWidget(Button.builder(Component.literal("Done"), b -> this.onClose()).bounds(this.width / 2 - 75, this.height - 26, 150, 20).build());
        this.buildLibrary();
    }

    private void buildLibrary() {
        int x = this.libX();
        int w = Math.max(70, Math.min(150, this.width - x - 4));
        List<SkinLibrary.Entry> all = SkinLibrary.list();
        this.libraryEmpty = all.isEmpty();
        int pages = Math.max(1, (all.size() + ROWS - 1) / ROWS);
        this.page = Math.max(0, Math.min(this.page, pages - 1));
        for (int i = 0; i < ROWS; i++) {
            int idx = this.page * ROWS + i;
            if (idx >= all.size()) {
                break;
            }
            SkinLibrary.Entry e = all.get(idx);
            int y = 42 + i * 22;
            this.addRenderableWidget(Button.builder(Component.literal(e.name()), b -> this.pick(e)).bounds(x, y, w - 22, 20).build());
            this.addRenderableWidget(Button.builder(Component.literal("x"), b -> {
                try {
                    if (this.selected != null && this.selected.name().equals(e.name())) {
                        this.selected = null;
                    }
                    SkinLibrary.delete(e);
                    this.say("Deleted " + e.name() + " from your saved skins", 0xFFC0C0C0);
                } catch (IOException ex) {
                    this.say("Couldn't delete it: " + ex.getMessage(), 0xFFFF5555);
                }
                this.rebuildWidgets();
            }).bounds(x + w - 20, y, 20, 20).build());
        }
        int below = 42 + ROWS * 22 + (pages > 1 ? 24 : 0);
        if (this.selected != null) {
            // rename the saved skin you picked
            String typed = this.renameBox != null ? this.renameBox.getValue() : this.selected.name();
            this.renameBox = this.addRenderableWidget(new EditBox(this.font, x, below, w - 52, 20, Component.literal("New name")));
            this.renameBox.setMaxLength(40);
            this.renameBox.setValue(typed);
            this.addRenderableWidget(Button.builder(Component.literal("Rename"), b -> this.rename()).bounds(x + w - 50, below, 50, 20).build());
        } else {
            this.renameBox = null;
        }
        if (pages > 1) {
            int y = 42 + ROWS * 22;
            this.addRenderableWidget(Button.builder(Component.literal("<"), b -> {
                this.page--;
                this.rebuildWidgets();
            }).bounds(x, y, 20, 20).build()).active = this.page > 0;
            this.addRenderableWidget(Button.builder(Component.literal(">"), b -> {
                this.page++;
                this.rebuildWidgets();
            }).bounds(x + w - 20, y, 20, 20).build()).active = this.page < pages - 1;
        }
    }

    private Component armsLabel() {
        boolean slim = this.chosen != null ? this.chosen.slim() : this.preview.model() == PlayerModelType.SLIM;
        return Component.literal("Arms: " + (slim ? "Slim" : "Classic"));
    }

    private void say(String text, int color) {
        this.status = Component.literal(text);
        this.statusColor = color;
    }

    // ------------------------------------------------------------------ picking a skin

    private void choose(MojangSkins.Skin skin, String name) {
        this.chosen = skin;
        this.chosenName = name;
        this.showPreview();
        this.armsButton.setMessage(this.armsLabel());
    }

    private void showPreview() {
        try {
            NativeImage img = NativeImage.read(this.chosen.png());
            if (img.getWidth() == 64 && img.getHeight() == 32) {
                img = legacy(img);
            }
            Identifier id = Identifier.fromNamespaceAndPath("solsmod", "skin_preview_" + previewCounter++);
            this.minecraft.getTextureManager().register(id, new DynamicTexture(() -> "Solsmod skin preview", img));
            if (this.previewTexture != null) {
                this.minecraft.getTextureManager().release(this.previewTexture);
            }
            this.previewTexture = id;
            this.preview = PlayerSkin.insecure(new ClientAsset.ResourceTexture(id, id), null, null,
                this.chosen.slim() ? PlayerModelType.SLIM : PlayerModelType.WIDE);
        } catch (IOException | RuntimeException e) {
            this.say("That picture isn't a skin: " + e.getMessage(), 0xFFFF5555);
        }
    }

    /** Old 64x32 skins: add the left arm and leg the way Minecraft does, and clear an all-black hat layer. */
    private static NativeImage legacy(NativeImage old) {
        NativeImage img = new NativeImage(64, 64, true);
        img.copyFrom(old);
        old.close();
        img.fillRect(0, 32, 64, 32, 0);
        img.copyRect(4, 16, 16, 32, 4, 4, true, false);
        img.copyRect(8, 16, 16, 32, 4, 4, true, false);
        img.copyRect(0, 20, 24, 32, 4, 12, true, false);
        img.copyRect(4, 20, 16, 32, 4, 12, true, false);
        img.copyRect(8, 20, 8, 32, 4, 12, true, false);
        img.copyRect(12, 20, 16, 32, 4, 12, true, false);
        img.copyRect(44, 16, -8, 32, 4, 4, true, false);
        img.copyRect(48, 16, -8, 32, 4, 4, true, false);
        img.copyRect(40, 20, 0, 32, 4, 12, true, false);
        img.copyRect(44, 20, -8, 32, 4, 12, true, false);
        img.copyRect(48, 20, -16, 32, 4, 12, true, false);
        img.copyRect(52, 20, -8, 32, 4, 12, true, false);
        // a hat layer with no see-through pixels is really "no hat"
        boolean solid = true;
        for (int x = 32; x < 64 && solid; x++) {
            for (int y = 0; y < 16; y++) {
                if (((img.getPixel(x, y) >>> 24) & 0xFF) < 128) {
                    solid = false;
                    break;
                }
            }
        }
        if (solid) {
            for (int x = 32; x < 64; x++) {
                for (int y = 0; y < 16; y++) {
                    img.setPixel(x, y, img.getPixel(x, y) & 0x00FFFFFF);
                }
            }
        }
        return img;
    }

    /** Checks a PNG is a skin (64x64, or the old 64x32). */
    private static String checkPng(byte[] png) {
        try (NativeImage img = NativeImage.read(png)) {
            if (img.getWidth() != 64 || (img.getHeight() != 64 && img.getHeight() != 32)) {
                return "Skins are 64x64 pixels (this one is " + img.getWidth() + "x" + img.getHeight() + ")";
            }
            return null;
        } catch (IOException | RuntimeException e) {
            return "That file isn't a PNG picture";
        }
    }

    private void lookUp() {
        String name = this.username.getValue().trim();
        if (name.isEmpty()) {
            this.say("Type a username first", 0xFFFF5555);
            return;
        }
        this.say("Looking up " + name + "...", 0xFFC0C0C0);
        MojangSkins.lookup(name).whenComplete((skin, err) -> this.minecraft.execute(() -> {
            if (err != null) {
                this.say(message(err), 0xFFFF5555);
            } else {
                this.unselect();
                this.choose(skin, name);
                this.say("Showing " + name + "'s skin. Apply Skin to wear it.", 0xFF55FF55);
            }
        }));
    }

    private void useMine() {
        this.say("Getting your current skin...", 0xFFC0C0C0);
        MojangSkins.mine().whenComplete((skin, err) -> this.minecraft.execute(() -> {
            if (err != null) {
                this.say(message(err), 0xFFFF5555);
            } else {
                this.unselect();
                this.choose(skin, this.minecraft.getUser().getName());
                this.say("This is your skin right now. Save it to the library to keep it.", 0xFF55FF55);
            }
        }));
    }

    private void browse() {
        Thread t = new Thread(() -> {
            String picked;
            try (MemoryStack stack = MemoryStack.stackPush()) {
                PointerBuffer filters = stack.mallocPointer(1);
                filters.put(stack.UTF8("*.png"));
                filters.flip();
                picked = TinyFileDialogs.tinyfd_openFileDialog("Pick a skin", System.getProperty("user.home") + "/", filters, "PNG skins", false);
            } catch (Throwable e) {
                picked = null;
                this.minecraft.execute(() -> this.say("Couldn't open the file picker. Drop the PNG on this screen instead.", 0xFFFF5555));
            }
            if (picked != null) {
                Path p = Path.of(picked);
                this.minecraft.execute(() -> this.loadFile(p));
            }
        }, "Solsmod skin picker");
        t.setDaemon(true);
        t.start();
    }

    @Override
    public void onFilesDrop(List<Path> files) {
        if (!files.isEmpty()) {
            this.loadFile(files.get(0));
        }
    }

    private void loadFile(Path p) {
        try {
            byte[] png = Files.readAllBytes(p);
            String bad = checkPng(png);
            if (bad != null) {
                this.say(bad, 0xFFFF5555);
                return;
            }
            String file = p.getFileName().toString();
            String name = file.toLowerCase().endsWith(".png") ? file.substring(0, file.length() - 4) : file;
            this.unselect();
                this.choose(new MojangSkins.Skin(png, this.chosen != null && this.chosen.slim(), null), name);
            this.say("Loaded " + file + ". Set the arms, then Apply Skin.", 0xFF55FF55);
        } catch (IOException e) {
            this.say("Couldn't read that file: " + e.getMessage(), 0xFFFF5555);
        }
    }

    private void unselect() {
        if (this.selected != null) {
            this.selected = null;
            this.renameBox = null;
            this.rebuildWidgets();
        }
    }

    private void rename() {
        if (this.selected == null || this.renameBox == null || this.renameBox.getValue().isBlank()) {
            return;
        }
        try {
            String n = SkinLibrary.rename(this.selected, this.renameBox.getValue());
            this.say("Renamed " + this.selected.name() + " to " + n, 0xFF55FF55);
            this.chosenName = n;
            this.selected = SkinLibrary.list().stream().filter(x -> x.name().equals(n)).findFirst().orElse(null);
            this.renameBox = null;
        } catch (IOException ex) {
            this.say("Couldn't rename it: " + ex.getMessage(), 0xFFFF5555);
        }
        this.rebuildWidgets();
    }

    private void pick(SkinLibrary.Entry e) {
        this.selected = e;
        this.renameBox = null;
        this.rebuildWidgets();
        try {
            this.choose(SkinLibrary.load(e), e.name());
            this.say("Showing saved skin " + e.name() + ". Apply Skin to wear it.", 0xFF55FF55);
        } catch (IOException ex) {
            this.say("Couldn't read " + e.name() + ": " + ex.getMessage(), 0xFFFF5555);
        }
    }

    private void saveToLibrary() {
        if (this.chosen == null) {
            this.say("Pick a skin first", 0xFFFF5555);
            return;
        }
        try {
            SkinLibrary.save(this.chosenName, this.chosen);
            this.say("Saved as " + SkinLibrary.clean(this.chosenName), 0xFF55FF55);
            this.rebuildWidgets();
        } catch (IOException e) {
            this.say("Couldn't save it: " + e.getMessage(), 0xFFFF5555);
        }
    }

    private void apply() {
        if (this.chosen == null) {
            this.say("Pick a skin first", 0xFFFF5555);
            return;
        }
        if (this.busy) {
            return;
        }
        this.busy = true;
        this.applyButton.active = false;
        this.applyButton.setMessage(Component.literal("Applying..."));
        MojangSkins.Skin skin = this.chosen;
        MojangSkins.apply(skin).whenComplete((v, err) -> this.minecraft.execute(() -> {
            this.busy = false;
            this.applyButton.active = true;
            this.applyButton.setMessage(Component.literal("Apply Skin"));
            if (err != null) {
                this.say(message(err), 0xFFFF5555);
                return;
            }
            if (ClientPlayNetworking.canSend(SkinRefresh.TYPE)) {
                ClientPlayNetworking.send(new SkinRefresh());
                this.say("Skin changed! You'll see it here in a few seconds, and on every server.", 0xFF55FF55);
            } else {
                this.say("Skin changed! This server shows it after you rejoin; it's on every server from now on.", 0xFF55FF55);
            }
        }));
    }

    private static String message(Throwable err) {
        Throwable t = err;
        while (t.getCause() != null && (t.getMessage() == null || t instanceof java.util.concurrent.CompletionException)) {
            t = t.getCause();
        }
        return t.getMessage() == null ? t.toString() : t.getMessage();
    }

    // ------------------------------------------------------------------ drawing

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        super.extractRenderState(g, mouseX, mouseY, delta);
        g.centeredText(this.font, this.title, this.width / 2, 10, 0xFFFFFFFF);
        g.text(this.font, Component.literal("Username"), this.mid(), 31, 0xFFC0C0C0);
        g.text(this.font, Component.literal("Saved skins"), this.libX(), 31, 0xFFC0C0C0);
        if (this.libraryEmpty) {
            g.text(this.font, Component.literal("None saved yet"), this.libX(), 46, 0xFF808080);
        }
        g.centeredText(this.font, this.status, this.width / 2, this.height - 42, this.statusColor);
    }

    @Override
    public void removed() {
        if (this.previewTexture != null) {
            this.minecraft.getTextureManager().release(this.previewTexture);
        }
    }

    @Override
    public void onClose() {
        this.minecraft.gui.setScreen(this.parent);
    }
}
