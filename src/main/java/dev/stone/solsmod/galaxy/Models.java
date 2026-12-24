package dev.stone.solsmod.galaxy;

import com.mojang.math.Transformation;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.level.block.state.BlockState;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * What machines, vehicles and the fleet look like: vanilla blocks as display entities, stretched and turned, so
 * everyone sees them. The nose points to +z, y is up from the ground, and sizes are in blocks.
 */
final class Models {
    /** One stretched block: its middle, its size and how it's turned (degrees). `head` parts turn with a turret's aim. */
    record Part(String block, float x, float y, float z, float w, float h, float d, float yaw, float pitch, float roll, boolean head) {
        Part mirrored() {
            return new Part(this.block, -this.x, this.y, this.z, this.w, this.h, this.d, -this.yaw, this.pitch, -this.roll, this.head);
        }

        Part turning() {
            return new Part(this.block, this.x, this.y, this.z, this.w, this.h, this.d, this.yaw, this.pitch, this.roll, true);
        }
    }

    private static Part box(String block, double x, double y, double z, double w, double h, double d) {
        return new Part(block, (float) x, (float) y, (float) z, (float) w, (float) h, (float) d, 0, 0, 0, false);
    }

    private static Part turned(String block, double x, double y, double z, double w, double h, double d, double yaw, double pitch, double roll) {
        return new Part(block, (float) x, (float) y, (float) z, (float) w, (float) h, (float) d, (float) yaw, (float) pitch, (float) roll, false);
    }

    /** The same part on both sides. */
    private static void pair(List<Part> to, Part p) {
        to.add(p);
        to.add(p.mirrored());
    }

    static List<Part> buggy() {
        List<Part> m = new ArrayList<>();
        m.add(box("gray_concrete", 0, 0.55, 0, 1.3, 0.2, 2.6));
        m.add(box("orange_concrete", 0, 0.8, 1.05, 1.1, 0.35, 0.7));
        m.add(box("orange_concrete", 0, 0.85, -1.0, 1.2, 0.5, 0.6));
        m.add(box("iron_bars", 0, 1.6, -0.75, 1.2, 1.1, 0.1));
        m.add(box("black_concrete", 0, 0.75, -0.55, 1.0, 0.7, 0.15));
        pair(m, box("black_concrete", 0.85, 0.38, 0.95, 0.35, 0.76, 0.76));
        pair(m, box("black_concrete", 0.85, 0.38, -0.95, 0.35, 0.76, 0.76));
        pair(m, box("light_gray_concrete", 0.95, 0.38, 0.95, 0.2, 0.3, 0.3));
        pair(m, box("light_gray_concrete", 0.95, 0.38, -0.95, 0.2, 0.3, 0.3));
        pair(m, box("sea_lantern", 0.4, 0.82, 1.42, 0.2, 0.16, 0.06));
        return m;
    }

    static List<Part> tank() {
        List<Part> m = new ArrayList<>();
        pair(m, box("black_concrete", 1.15, 0.5, 0, 0.6, 1.0, 4.0));
        pair(m, box("gray_concrete", 1.15, 1.03, 0, 0.7, 0.12, 4.1));
        m.add(box("green_terracotta", 0, 0.8, 0, 1.8, 0.9, 3.8));
        m.add(turned("green_terracotta", 0, 1.0, 1.85, 1.8, 0.7, 0.5, 0, 35, 0));
        m.add(box("green_terracotta", 0, 1.6, -0.3, 1.7, 0.75, 2.0));
        m.add(box("gray_concrete", 0, 2.02, -0.6, 0.8, 0.12, 0.8));
        m.add(box("gray_concrete", 0, 1.6, 1.9, 0.26, 0.26, 2.6));
        m.add(box("black_concrete", 0, 1.6, 3.2, 0.38, 0.38, 0.4));
        m.add(box("redstone_block", 0.6, 1.75, 0.72, 0.18, 0.12, 0.06));
        return m;
    }

    static List<Part> fighter() {
        List<Part> m = new ArrayList<>();
        m.add(box("light_gray_concrete", 0, 0.9, 0.2, 0.9, 0.7, 3.8));
        m.add(box("white_concrete", 0, 0.85, 2.7, 0.65, 0.5, 1.4));
        m.add(box("red_concrete", 0, 0.82, 3.6, 0.4, 0.34, 0.6));
        m.add(box("light_blue_stained_glass", 0, 1.5, 1.1, 0.75, 0.6, 1.0));
        m.add(box("gray_concrete", 0, 1.4, -0.7, 0.7, 0.5, 2.0));
        // four wings in an X, each with an engine and a long gun
        for (int side = -1; side <= 1; side += 2) {
            for (int up = -1; up <= 1; up += 2) {
                double tilt = side * up * 18;
                m.add(turned("light_gray_concrete", side * 1.7, 0.95 + up * 0.42, -0.9, 2.7, 0.12, 1.3, 0, 0, tilt));
                m.add(turned("red_concrete", side * 2.2, 0.95 + up * 0.6, -0.9, 0.5, 0.16, 1.34, 0, 0, tilt));
                m.add(box("gray_concrete", side * 3.0, 0.95 + up * 0.85, -0.2, 0.2, 0.2, 2.9));
                m.add(box("redstone_block", side * 3.0, 0.95 + up * 0.85, 1.3, 0.12, 0.12, 0.3));
                m.add(box("gray_concrete", side * 0.75, 0.95 + up * 0.38, -1.4, 0.5, 0.5, 1.6));
                m.add(box("shroomlight", side * 0.75, 0.95 + up * 0.38, -2.25, 0.34, 0.34, 0.14));
            }
        }
        return m;
    }

    static List<Part> dropship() {
        List<Part> m = new ArrayList<>();
        m.add(box("gray_concrete", 0, 1.3, -0.3, 2.8, 1.0, 6.4));
        m.add(box("light_gray_concrete", 0, 0.75, -0.3, 2.2, 0.3, 5.6));
        m.add(box("gray_concrete", 0, 2.6, -1.6, 2.6, 0.2, 3.6));
        pair(m, box("light_gray_concrete", 1.3, 2.1, -1.6, 0.15, 1.0, 3.6));
        m.add(turned("light_blue_stained_glass", 0, 2.2, 2.0, 2.0, 1.1, 0.14, 0, -35, 0));
        m.add(turned("light_gray_concrete", 0, 1.35, 3.3, 2.4, 0.8, 1.5, 0, 18, 0));
        m.add(box("red_concrete", 0, 1.84, 2.6, 2.82, 0.12, 0.5));
        pair(m, turned("gray_concrete", 2.8, 1.8, -1.2, 3.2, 0.2, 2.2, 0, 0, 10));
        pair(m, box("light_gray_concrete", 3.9, 2.0, -1.2, 1.0, 1.0, 2.8));
        pair(m, box("black_concrete", 3.9, 2.0, 0.25, 0.8, 0.8, 0.14));
        pair(m, box("shroomlight", 3.9, 2.0, -2.65, 0.75, 0.75, 0.14));
        pair(m, turned("gray_concrete", 0.9, 3.1, -3.2, 0.16, 1.3, 1.1, 0, -20, -14));
        m.add(box("shroomlight", 0, 1.4, -3.55, 1.6, 0.5, 0.12));
        pair(m, box("black_concrete", 1.0, 0.3, 1.6, 0.25, 0.6, 0.4));
        pair(m, box("black_concrete", 1.0, 0.3, -2.4, 0.25, 0.6, 0.4));
        return m;
    }

    /** A small sister of the fleet's cruisers: a wedge with a bridge at the back. */
    static List<Part> battleship() {
        List<Part> m = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            double wide = 7.4 - i * 1.15;
            double z = -5.2 + i * 2.2;
            m.add(box("light_gray_concrete", 0, 1.3, z, wide, 1.0 - i * 0.06, 2.22));
            m.add(box("gray_concrete", 0, 0.65, z, wide * 0.7, 0.6, 2.2));
        }
        m.add(box("gray_concrete", 0, 1.95, -2.6, 3.2, 0.5, 5.4));
        m.add(box("light_gray_concrete", 0, 2.75, -4.4, 2.4, 1.2, 2.2));
        m.add(box("light_blue_stained_glass", 0, 3.0, -3.2, 2.0, 0.5, 0.3));
        m.add(box("light_gray_concrete", 0, 3.7, -4.7, 3.4, 0.5, 1.0));
        m.add(box("sea_lantern", 0, 3.7, -4.17, 2.8, 0.14, 0.08));
        pair(m, box("black_concrete", 1.7, 2.0, 0.6, 0.7, 0.5, 1.4));
        pair(m, box("gray_concrete", 1.7, 2.05, 2.2, 0.2, 0.2, 2.2));
        pair(m, box("redstone_block", 1.7, 2.05, 3.35, 0.14, 0.14, 0.2));
        pair(m, box("gray_concrete", 2.0, 1.2, -6.5, 1.5, 1.2, 0.8));
        pair(m, box("shroomlight", 2.0, 1.2, -6.95, 1.1, 0.8, 0.14));
        m.add(box("shroomlight", 0, 1.2, -6.4, 1.2, 0.7, 0.14));
        return m;
    }

    static List<Part> quantumDrill() {
        List<Part> m = new ArrayList<>();
        for (int x = -1; x <= 1; x += 2) {
            for (int z = -1; z <= 1; z += 2) {
                m.add(turned("cyan_concrete", x * 0.62, 1.2, z * 0.62, 0.16, 2.6, 0.16, 0, -z * 14, x * 14));
            }
        }
        m.add(box("black_concrete", 0, 2.4, 0, 0.9, 0.5, 0.9));
        m.add(box("gray_concrete", 0, 1.2, 0, 1.3, 0.12, 1.3));
        m.add(box("sea_lantern", 0, 1.3, 0, 0.26, 2.2, 0.26));
        m.add(box("black_concrete", 0, 0.3, 0, 0.5, 0.6, 0.5));
        m.add(box("sea_lantern", 0, 2.75, 0, 0.3, 0.2, 0.3));
        return m;
    }

    /** A bright core between two rings on a heavy foot. */
    static List<Part> generator() {
        List<Part> m = new ArrayList<>();
        m.add(box("gray_concrete", 0, 0.15, 0, 1.9, 0.3, 1.9));
        m.add(box("black_concrete", 0, 0.5, 0, 1.3, 0.4, 1.3));
        m.add(box("sea_lantern", 0, 1.6, 0, 0.6, 1.8, 0.6));
        m.add(box("light_blue_stained_glass", 0, 1.6, 0, 0.9, 1.7, 0.9));
        pair(m, box("light_gray_concrete", 0.75, 1.6, 0, 0.2, 2.4, 0.4));
        m.add(box("light_gray_concrete", 0, 1.6, 0.75, 0.4, 2.4, 0.2));
        m.add(box("light_gray_concrete", 0, 1.6, -0.75, 0.4, 2.4, 0.2));
        m.add(box("gray_concrete", 0, 2.75, 0, 1.6, 0.3, 1.6));
        m.add(box("cyan_concrete", 0, 2.95, 0, 0.5, 0.12, 0.5));
        return m;
    }

    static List<Part> forge() {
        List<Part> m = new ArrayList<>();
        m.add(box("obsidian", 0, 0.2, 0, 1.9, 0.4, 1.9));
        m.add(box("black_concrete", 0, 0.65, 0, 1.4, 0.5, 1.4));
        m.add(turned("amethyst_block", 0, 1.35, 0, 0.7, 0.7, 0.7, 45, 35, 0));
        for (int x = -1; x <= 1; x += 2) {
            for (int z = -1; z <= 1; z += 2) {
                m.add(box("gold_block", x * 0.72, 1.3, z * 0.72, 0.2, 1.8, 0.2));
            }
        }
        m.add(box("black_concrete", 0, 2.2, 0, 1.7, 0.2, 1.7));
        m.add(box("magma_block", 0, 2.06, 0, 0.6, 0.12, 0.6));
        return m;
    }

    static List<Part> drill() {
        List<Part> m = new ArrayList<>();
        for (int x = -1; x <= 1; x += 2) {
            for (int z = -1; z <= 1; z += 2) {
                m.add(turned("yellow_concrete", x * 0.62, 1.2, z * 0.62, 0.16, 2.6, 0.16, 0, -z * 14, x * 14));
            }
        }
        m.add(box("gray_concrete", 0, 2.4, 0, 0.9, 0.5, 0.9));
        m.add(box("black_concrete", 0, 1.2, 0, 1.3, 0.12, 1.3));
        m.add(box("iron_block", 0, 1.3, 0, 0.3, 2.2, 0.3));
        m.add(box("gray_concrete", 0, 0.3, 0, 0.5, 0.6, 0.5));
        m.add(box("shroomlight", 0, 2.75, 0, 0.2, 0.2, 0.2));
        return m;
    }

    static List<Part> refinery() {
        List<Part> m = new ArrayList<>();
        m.add(box("gray_concrete", 0, 0.15, 0, 1.9, 0.3, 1.5));
        m.add(box("blast_furnace", -0.35, 0.85, 0, 1.1, 1.1, 1.1));
        m.add(box("light_gray_concrete", 0.6, 1.1, 0, 0.55, 1.7, 0.55));
        m.add(box("gray_concrete", 0.6, 2.2, 0, 0.3, 0.6, 0.3));
        m.add(box("copper_block", 0.2, 1.55, 0, 0.7, 0.16, 0.16));
        m.add(box("magma_block", -0.35, 0.7, 0.54, 0.5, 0.4, 0.08));
        return m;
    }

    static List<Part> turret() {
        List<Part> m = new ArrayList<>();
        m.add(box("gray_concrete", 0, 0.12, 0, 1.3, 0.24, 1.3));
        m.add(box("black_concrete", 0, 0.7, 0, 0.45, 1.0, 0.45));
        m.add(box("light_gray_concrete", 0, 1.45, -0.1, 0.8, 0.6, 0.95).turning());
        m.add(box("gray_concrete", 0, 1.78, -0.1, 0.5, 0.1, 0.6).turning());
        m.add(box("black_concrete", 0.24, 1.42, 0.85, 0.14, 0.14, 1.1).turning());
        m.add(box("black_concrete", -0.24, 1.42, 0.85, 0.14, 0.14, 1.1).turning());
        m.add(box("redstone_block", 0, 1.55, 0.38, 0.2, 0.12, 0.06).turning());
        return m;
    }

    /** A black spike like an occupying army's tower, with a red eye. */
    static List<Part> beacon() {
        List<Part> m = new ArrayList<>();
        m.add(box("black_concrete", 0, 0.2, 0, 2.2, 0.4, 2.2));
        m.add(box("gray_concrete", 0, 0.6, 0, 1.6, 0.5, 1.6));
        m.add(box("black_concrete", 0, 2.6, 0, 0.9, 4.0, 0.9));
        m.add(turned("gray_concrete", 0, 2.9, 0, 0.5, 5.2, 1.1, 45, 0, 0));
        m.add(box("black_concrete", 0, 5.4, 0, 0.45, 1.8, 0.45));
        m.add(box("redstone_block", 0, 3.6, 0, 1.0, 0.35, 1.0));
        m.add(box("redstone_block", 0, 6.4, 0, 0.3, 0.3, 0.3));
        for (int i = 0; i < 4; i++) {
            double a = Math.PI / 2 * i;
            m.add(turned("gray_concrete", Math.sin(a) * 1.1, 0.8, Math.cos(a) * 1.1, 0.3, 1.8, 0.3, 90 * i, -25, 0));
        }
        return m;
    }

    /** A ring with a drill of light in it, pointing down at the planet. */
    static List<Part> cracker() {
        List<Part> m = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            double a = Math.PI / 4 * i;
            m.add(turned(i % 2 == 0 ? "black_concrete" : "gray_concrete", Math.sin(a) * 4.2, 4, Math.cos(a) * 4.2, 3.6, 1.2, 1.0, 45 * i, 0, 0));
            if (i % 2 == 0) {
                m.add(turned("gray_concrete", Math.sin(a) * 2.2, 4.4, Math.cos(a) * 2.2, 0.5, 0.5, 3.6, 45 * i, 0, 0));
            }
        }
        m.add(box("obsidian", 0, 4.6, 0, 1.8, 3.4, 1.8));
        m.add(box("magma_block", 0, 2.6, 0, 1.2, 1.2, 1.2));
        m.add(box("shroomlight", 0, 1.6, 0, 0.6, 1.2, 0.6));
        return m;
    }

    /** A warship of the invasion fleet: a 46 block long wedge with a bridge on top. */
    static List<Part> cruiser() {
        List<Part> m = new ArrayList<>();
        int steps = 9;
        for (int i = 0; i < steps; i++) {
            double wide = 24.0 - i * 2.6;
            double z = -18 + i * 5;
            m.add(box("light_gray_concrete", 0, 0, z, wide, 2.4 - i * 0.12, 5.02));
            m.add(box("gray_concrete", 0, -1.4, z, wide * 0.7, 1.2, 5.0));
            m.add(box("stone", 0, 1.6, z, wide * 0.55, 1.4 - i * 0.1, 5.0));
        }
        m.add(box("light_gray_concrete", 0, 4, -14, 8, 4, 9));
        m.add(box("gray_concrete", 0, 7.4, -16, 3, 3.4, 3));
        m.add(box("light_gray_concrete", 0, 9.6, -16, 9, 1.8, 3));
        m.add(box("sea_lantern", 0, 9.7, -14.45, 7.5, 0.3, 0.14));
        for (int x = -1; x <= 1; x++) {
            m.add(box("gray_concrete", x * 6.5, 0.2, -21.3, 4, 3.4, 1.8));
            m.add(box("beacon", x * 6.5, 0.2, -22.4, 2.8, 2.4, 0.5));
        }
        m.add(box("redstone_block", 0, -2.1, 4, 1.4, 0.4, 12));
        pair(m, box("black_concrete", 5, 1.9, 2, 1.2, 1.0, 3.2));
        return m;
    }

    static List<Part> pod() {
        List<Part> m = new ArrayList<>();
        m.add(box("black_concrete", 0, 1.3, 0, 1.4, 2.6, 1.4));
        m.add(box("gray_concrete", 0, 2.8, 0, 1.0, 0.5, 1.0));
        m.add(box("redstone_block", 0, 1.9, 0, 1.46, 0.2, 1.46));
        pair(m, box("gray_concrete", 0.85, 0.5, 0, 0.2, 1.2, 0.8));
        return m;
    }

    static List<Part> rocket() {
        return List.of(box("gray_concrete", 0, 0, 0, 0.16, 0.16, 0.7), box("red_concrete", 0, 0, 0.42, 0.12, 0.12, 0.16));
    }

    static List<Part> grenade() {
        return List.of(box("green_concrete", 0, 0, 0, 0.24, 0.24, 0.24), box("redstone_block", 0, 0.14, 0, 0.08, 0.08, 0.08));
    }

    static List<Part> bomb() {
        return List.of(box("black_concrete", 0, 0, 0, 0.5, 1.0, 0.5), box("redstone_block", 0, -0.55, 0, 0.3, 0.14, 0.3));
    }

    private static final java.util.Map<String, BlockState> BLOCKS = new java.util.HashMap<>();

    /** A display entity for one part, not in the world yet. `lift` is how high the entity itself sits above the model's ground. */
    static Display.BlockDisplay display(ServerLevel level, Part p, double lift, float range) {
        Display.BlockDisplay d = EntityTypes.BLOCK_DISPLAY.create(level, EntitySpawnReason.COMMAND);
        d.setBlockState(BLOCKS.computeIfAbsent(p.block(), PlanetType::block));
        d.setTransformation(transform(p, lift));
        d.setViewRange(range);
        return d;
    }

    static Transformation transform(Part p, double lift) {
        Quaternionf turn = new Quaternionf().rotationYXZ((float) Math.toRadians(p.yaw()), (float) Math.toRadians(p.pitch()), (float) Math.toRadians(p.roll()));
        // a block is drawn from its corner: move it so its middle ends up at the part's middle, also when turned
        Vector3f corner = turn.transform(new Vector3f(-p.w() / 2, -p.h() / 2, -p.d() / 2)).add(p.x(), (float) (p.y() - lift), p.z());
        return new Transformation(corner, turn, new Vector3f(p.w(), p.h(), p.d()), new Quaternionf());
    }

    private Models() {
    }
}
