package dev.stone.solsmod.client;

import dev.stone.solsmod.sub.WorldTransfer;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

/** Pick one of your world exports and upload it to the server as a sub server. */
public class ImportScreen extends Screen {
    private static final int PER_TICK = 8;

    private final String name;
    private final List<Path> exports = new ArrayList<>();
    private InputStream reading;
    private long size;
    private long sent;
    private boolean uploading;
    private boolean done;
    private String status = "Pick a world export (make one with /solsmod-world-export in that world)";
    private int statusColor = 0xFFC0C0C0;

    public ImportScreen(String name) {
        super(Component.literal("Import a world as sub server " + name));
        this.name = name;
        try (Stream<Path> files = Files.list(WorldTransfer.exportDir())) {
            files.filter(p -> p.getFileName().toString().toLowerCase().endsWith(".zip"))
                .sorted(Comparator.comparing((Path p) -> p.toFile().lastModified()).reversed())
                .forEach(this.exports::add);
        } catch (IOException e) {
            this.status = "No exports yet. Open the world you want and run /solsmod-world-export";
        }
        if (this.exports.isEmpty()) {
            this.status = "No exports yet. Open the world you want and run /solsmod-world-export";
        }
    }

    @Override
    protected void init() {
        int w = Math.min(300, this.width - 20);
        int x = (this.width - w) / 2;
        if (!this.uploading && !this.done) {
            for (int i = 0; i < Math.min(8, this.exports.size()); i++) {
                Path p = this.exports.get(i);
                long mb = Math.max(1, p.toFile().length() / (1024 * 1024));
                String label = p.getFileName().toString().replaceAll("\\.zip$", "") + "  (" + mb + " MB)";
                this.addRenderableWidget(Button.builder(Component.literal(label), b -> this.upload(p)).bounds(x, 40 + i * 22, w, 20).build());
            }
        }
        this.addRenderableWidget(Button.builder(Component.literal(this.uploading ? "Cancel" : "Done"), b -> this.onClose())
            .bounds(this.width / 2 - 75, this.height - 28, 150, 20).build());
    }

    private void upload(Path p) {
        try {
            this.size = Files.size(p);
            this.reading = Files.newInputStream(p);
            this.sent = 0;
            this.uploading = true;
            ClientPlayNetworking.send(new WorldTransfer.Start(this.name, this.size));
            this.say("Uploading " + p.getFileName() + "...", 0xFFC0C0C0);
            this.rebuildWidgets();
        } catch (IOException e) {
            this.say("Couldn't read that file: " + e.getMessage(), 0xFFFF5555);
        }
    }

    private void say(String text, int color) {
        this.status = text;
        this.statusColor = color;
    }

    /** From the server. */
    public void status(WorldTransfer.Status s) {
        this.say(s.text(), s.ok() ? (s.done() ? 0xFF55FF55 : 0xFFC0C0C0) : 0xFFFF5555);
        if (s.done()) {
            this.stop();
            this.done = true;
            this.rebuildWidgets();
        }
    }

    @Override
    public void tick() {
        if (!this.uploading || this.reading == null) {
            return;
        }
        try {
            for (int i = 0; i < PER_TICK && this.sent < this.size; i++) {
                byte[] buf = this.reading.readNBytes((int) Math.min(WorldTransfer.PIECE, this.size - this.sent));
                if (buf.length == 0) {
                    break;
                }
                ClientPlayNetworking.send(new WorldTransfer.Piece(buf));
                this.sent += buf.length;
            }
            if (this.sent >= this.size) {
                this.reading.close();
                this.reading = null;
            }
        } catch (IOException e) {
            this.say("Couldn't read the file: " + e.getMessage(), 0xFFFF5555);
            this.cancelUpload();
        }
    }

    private void stop() {
        this.uploading = false;
        if (this.reading != null) {
            try {
                this.reading.close();
            } catch (IOException ignored) {
            }
            this.reading = null;
        }
    }

    private void cancelUpload() {
        if (this.uploading) {
            ClientPlayNetworking.send(new WorldTransfer.Piece(new byte[0]));
        }
        this.stop();
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        super.extractRenderState(g, mouseX, mouseY, delta);
        g.centeredText(this.font, this.title, this.width / 2, 12, 0xFFFFFFFF);
        g.centeredText(this.font, Component.literal(this.status), this.width / 2, this.height - 58, this.statusColor);
        if (this.uploading && this.size > 0) {
            int w = Math.min(300, this.width - 20);
            int x = (this.width - w) / 2;
            int y = this.height / 2;
            g.fill(x - 1, y - 1, x + w + 1, y + 11, 0xFF8B8B8B);
            g.fill(x, y, x + w, y + 10, 0xFF202020);
            g.fill(x, y, x + (int) (w * this.sent / this.size), y + 10, 0xFF55FF55);
            g.centeredText(this.font, Component.literal(this.sent * 100 / this.size + "% sent"), this.width / 2, y + 14, 0xFFC0C0C0);
        }
    }

    @Override
    public void onClose() {
        this.cancelUpload();
        super.onClose();
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
