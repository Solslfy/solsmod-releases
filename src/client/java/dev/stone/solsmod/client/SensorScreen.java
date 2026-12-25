package dev.stone.solsmod.client;

import dev.stone.solsmod.sensor.SensorPayloads;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;

public class SensorScreen extends Screen {
    private static final int GREEN = -11141291;
    private static final int GRAY = -6250336;
    private static final int LENS = -11141121;
    private static final String[] MODES = new String[]{"Any block", "Only these blocks", "Everything except these"};
    private final BlockPos pos;
    private Direction dir;
    private int mode;
    private List<Identifier> blocks;
    private final Map<Direction, Button> dirButtons = new EnumMap<>(Direction.class);
    private Button modeButton;
    private Button clearButton;
    private Button lockButton;
    private boolean locked;
    private static final String[] WHERE = new String[]{"ahead", "right", "behind", "left"};
    private static final String[] WHERE_TEXT = new String[]{"in front of you", "to your right", "behind you", "to your left"};

    public SensorScreen(SensorPayloads.Open data) {
        super(Component.literal("Block Sensor"));
        this.pos = data.pos();
        this.read(data);
    }

    public BlockPos getPos() {
        return this.pos;
    }

    private void read(SensorPayloads.Open data) {
        this.dir = Direction.from3DDataValue(data.dir());
        this.mode = data.mode();
        this.blocks = new ArrayList<>(data.blocks());
        this.locked = data.locked();
    }

    public void apply(SensorPayloads.Open data) {
        this.read(data);
        this.refresh();
    }

    private int top() {
        return this.height / 2 - 110;
    }

    private int dx() {
        return this.width / 2 - 105;
    }

    private Direction ahead() {
        LocalPlayer player = Minecraft.getInstance().player;
        return player == null ? Direction.NORTH : player.getDirection();
    }

    private int slot(Direction d) {
        Direction a = this.ahead();
        if (d == a) {
            return 0;
        } else if (d == a.getClockWise()) {
            return 1;
        } else {
            return d == a.getOpposite() ? 2 : 3;
        }
    }

    private int dy() {
        return this.top() + 66;
    }

    private int fx() {
        return this.width / 2 + 10;
    }

    @Override
    protected void init() {
        int cx = this.dx();
        int cy = this.dy();

        for (Direction d : new Direction[]{Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST}) {
            switch (this.slot(d)) {
                case 0:
                    this.dirButton(d, cx - 45, cy - 44, 90);
                    break;
                case 1:
                    this.dirButton(d, cx + 16, cy - 10, 88);
                    break;
                case 2:
                    this.dirButton(d, cx - 45, cy + 24, 90);
                    break;
                default:
                    this.dirButton(d, cx - 104, cy - 10, 88);
            }
        }

        this.dirButton(Direction.UP, cx - 82, cy + 56, 80);
        this.dirButton(Direction.DOWN, cx + 2, cy + 56, 80);
        Direction toward = this.towardSensor();
        this.addRenderableWidget(
            Button.builder(Component.literal("Point at me"), b -> this.sendDir(toward.getOpposite())).bounds(cx - 82, cy + 94, 80, 20).build()
        );
        this.addRenderableWidget(Button.builder(Component.literal("Point away"), b -> this.sendDir(toward)).bounds(cx + 2, cy + 94, 80, 20).build());
        int fx = this.fx();
        int y = this.top() + 32;
        this.modeButton = this.addRenderableWidget(
            Button.builder(Component.empty(), b -> this.sendFilter(0, (this.mode + 1) % 3)).bounds(fx, y, 180, 20).build()
        );
        this.addRenderableWidget(
            Button.builder(Component.literal("Choose blocks..."), b -> Minecraft.getInstance().gui.setScreen(new BlockPickerScreen(this)))
                .bounds(fx, y + 76, 90, 20)
                .build()
        );
        this.addRenderableWidget(Button.builder(Component.literal("Add held"), b -> this.sendFilter(1, 0)).bounds(fx + 92, y + 76, 50, 20).build());
        this.clearButton = this.addRenderableWidget(
            Button.builder(Component.literal("Clear"), b -> this.sendFilter(3, 0)).bounds(fx + 144, y + 76, 36, 20).build()
        );
        this.lockButton = this.addRenderableWidget(Button.builder(Component.empty(), b -> this.sendFilter(5, 0)).bounds(fx, this.top() + 156, 180, 20).build());
        this.addRenderableWidget(Button.builder(Component.literal("Done"), b -> this.onClose()).bounds(this.width / 2 - 50, this.top() + 198, 100, 20).build());
        this.refresh();
    }

    private void dirButton(Direction d, int x, int y, int w) {
        Button b = Button.builder(Component.empty(), btn -> this.sendDir(d)).bounds(x, y, w, 20).build();
        this.dirButtons.put(d, this.addRenderableWidget(b));
    }

    private static String name(Direction d) {
        return switch (d) {
            case UP -> "Up ↑";
            case DOWN -> "Down ↓";
            default -> d.getSerializedName().substring(0, 1).toUpperCase() + d.getSerializedName().substring(1);
        };
    }

    private void refresh() {
        this.dirButtons.forEach((d, b) -> {
            String label = d.getAxis().isHorizontal() ? name(d) + " (" + WHERE[this.slot(d)] + ")" : name(d);
            b.setMessage(d == this.dir ? Component.literal("✔ " + label).withStyle(st -> st.withColor(5635925)) : Component.literal(label));
        });
        if (this.lockButton != null) {
            this.lockButton
                .setMessage(
                    this.locked
                        ? Component.literal("Locked: pistons can't move it").withStyle(s -> s.withColor(16744576))
                        : Component.literal("Pistons can move it (click to lock)")
                );
        }

        if (this.modeButton != null) {
            this.modeButton.setMessage(Component.literal("Detects: " + MODES[Math.max(0, Math.min(2, this.mode))]));
            this.clearButton.active = !this.blocks.isEmpty();
        }
    }

    private Direction towardSensor() {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) {
            return Direction.NORTH;
        } else {
            double ddx = this.pos.getX() + 0.5 - player.getX();
            double ddz = this.pos.getZ() + 0.5 - player.getZ();
            return Math.abs(ddx) > Math.abs(ddz) ? (ddx > 0.0 ? Direction.EAST : Direction.WEST) : (ddz > 0.0 ? Direction.SOUTH : Direction.NORTH);
        }
    }

    private void sendDir(Direction d) {
        ClientPlayNetworking.send(new SensorPayloads.SetDir(this.pos, d.get3DDataValue()));
    }

    public List<Identifier> blocks() {
        return this.blocks;
    }

    /** On the list, or off it. */
    void pick(Block b) {
        if (ClientPlayNetworking.canSend(SensorPayloads.Pick.TYPE)) {
            ClientPlayNetworking.send(new SensorPayloads.Pick(this.pos, BuiltInRegistries.BLOCK.getKey(b)));
        } else {
            this.sendFilter(4, BuiltInRegistries.BLOCK.getId(b)); // a server from before 1.99.2
        }
    }

    void sendFilter(int action, int value) {
        ClientPlayNetworking.send(new SensorPayloads.Filter(this.pos, action, value));
    }

    private int slotX(int i) {
        return this.fx() + i * 20;
    }

    private int slotY() {
        return this.top() + 76;
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        for (int i = 0; i < this.blocks.size(); i++) {
            int x = this.slotX(i);
            int y = this.slotY();
            if (event.x() >= x && event.x() < x + 18 && event.y() >= y && event.y() < y + 18) {
                this.sendFilter(2, i);
                return true;
            }
        }

        return super.mouseClicked(event, doubleClick);
    }

    @Override
    public void extractRenderState(GuiGraphicsExtractor g, int mouseX, int mouseY, float delta) {
        super.extractRenderState(g, mouseX, mouseY, delta);
        int top = this.top();
        g.centeredText(this.font, this.title, this.width / 2, top, -1);
        int cx = this.dx();
        int cy = this.dy();
        g.centeredText(this.font, Component.literal("Which side it looks at"), cx, top + 12, -6250336);
        int s = 12;
        g.fill(cx - s, cy - s, cx + s, cy + s, -7661030);
        g.outline(cx - s, cy - s, s * 2, s * 2, -1);
        if (this.dir.getAxis().isHorizontal()) {
            switch (this.slot(this.dir)) {
                case 0:
                    g.fill(cx - s, cy - s - 4, cx + s, cy - s, -11141121);
                    break;
                case 1:
                    g.fill(cx + s, cy - s, cx + s + 4, cy + s, -11141121);
                    break;
                case 2:
                    g.fill(cx - s, cy + s, cx + s, cy + s + 4, -11141121);
                    break;
                default:
                    g.fill(cx - s - 4, cy - s, cx - s, cy + s, -11141121);
            }
        } else {
            g.centeredText(this.font, Component.literal(this.dir == Direction.UP ? "↑" : "↓"), cx, cy - 4, -11141121);
        }

        g.centeredText(this.font, Component.literal("Top = the way you're looking"), cx, cy + 46, -6250336);
        LocalPlayer player = Minecraft.getInstance().player;
        if (player != null) {
            g.centeredText(this.font, Component.literal("Tip: click a side with a goat horn"), cx, cy + 82, -11141291);
        }

        g.centeredText(
            this.font,
            Component.literal("Now watching: " + name(this.dir) + (this.dir.getAxis().isHorizontal() ? " (" + WHERE_TEXT[this.slot(this.dir)] + ")" : "")),
            cx,
            cy + 118,
            -11141121
        );
        int fx = this.fx();
        int y = top + 18;
        g.text(this.font, "What it detects", fx, y, -6250336);
        g.text(this.font, "Pistons", fx, top + 144, -6250336);

        String help = switch (this.mode) {
            case 1 -> "Signal only for blocks on the list";
            case 2 -> "Signal for any block not on the list";
            default -> "Signal for any block (not air)";
        };
        g.text(this.font, help, fx, top + 58, -6250336);
        int sy = this.slotY();

        for (int i = 0; i < 9; i++) {
            int x = this.slotX(i);
            g.fill(x, sy, x + 18, sy + 18, -13158601);
            g.outline(x, sy, 18, 18, -7631989);
            if (i < this.blocks.size()) {
                Block b = BuiltInRegistries.BLOCK.getValue(this.blocks.get(i));
                ItemStack icon = new ItemStack(b.asItem());
                if (icon.isEmpty()) {
                    icon = b == Blocks.WATER
                        ? new ItemStack(Items.WATER_BUCKET)
                        : (b == Blocks.LAVA ? new ItemStack(Items.LAVA_BUCKET) : new ItemStack(Items.BARRIER));
                }

                g.item(icon, x + 1, sy + 1);
                if (mouseX >= x && mouseX < x + 18 && mouseY >= sy && mouseY < sy + 18) {
                    g.fill(x + 1, sy + 1, x + 17, sy + 17, -2130771968);
                    g.centeredText(this.font, Component.literal(b.getName().getString() + " (click to remove)"), fx + 90, sy + 56, -32640);
                }
            }
        }

        if (this.blocks.isEmpty()) {
            g.text(
                this.font, this.mode == 0 ? "No list needed for 'Any block'" : "Empty: click Choose blocks...", fx, sy + 22, this.mode == 0 ? -6250336 : -32640
            );
        } else {
            g.text(this.font, this.blocks.size() + "/9 blocks — click one to remove it", fx, sy + 22, -6250336);
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
