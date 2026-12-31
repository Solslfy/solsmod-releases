package dev.stone.solsmod.galaxy;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import net.minecraft.world.level.block.state.BlockState;
import org.joml.Vector3f;

/**
 * What something big in space looks like from outside: stretched vanilla blocks around one middle, in parts of its
 * radius, so vanilla players see it like everyone else. `full` is for close by, `far` for when it's small. A `ship` stands
 * upright and turns with its bow (at +z), a ball leans a little and turns around itself.
 */
record BallLook(List<Box> full, List<Box> far, boolean ship) {
    private BallLook(List<Box> full, List<Box> far) {
        this(full, far, false);
    }

    /** One stretched block: its middle and half its size, both in radiuses. */
    record Box(BlockState block, Vector3f middle, Vector3f half) {
    }

    /** Boxes whose corners all lie on a ball: together they're round from every side, with no two outer sides in the same plane. */
    private static final float[][] ROUND = {
        {0.577F, 0.577F, 0.577F},
        {0.72F, 0.49F, 0.49F}, {0.49F, 0.72F, 0.49F}, {0.49F, 0.49F, 0.72F},
        {0.86F, 0.36F, 0.36F}, {0.36F, 0.86F, 0.36F}, {0.36F, 0.36F, 0.86F},
        {0.7F, 0.7F, 0.14F}, {0.7F, 0.14F, 0.7F}, {0.14F, 0.7F, 0.7F},
        {0.97F, 0.17F, 0.17F}, {0.17F, 0.97F, 0.17F}, {0.17F, 0.17F, 0.97F}};
    private static final float[][] ROUGH = {{0.62F, 0.62F, 0.62F}, {0.9F, 0.42F, 0.42F}, {0.42F, 0.9F, 0.42F}, {0.42F, 0.42F, 0.9F}};

    /** Which of ROUND's boxes have the planet's second, third, ... land (0 is the first). */
    private static final int[] LANDS = {0, 0, 1, 2, 3, 1, 4, 0, 2, 5, 3, 1, 4};

    static final BallLook SUN = sun();
    static final BallLook STATION = station();
    private static final Map<String, BallLook> MADE = new HashMap<>();

    /** The ball of this planet: its lands, what's left when it was destroyed, and the bubble around it while something protects it. */
    static BallLook of(Planet p, boolean shielded) {
        if (p.destroyed) {
            return MADE.computeIfAbsent("rubble" + p.seed, k -> rubble(p.seed));
        }
        String bubble = shielded ? "light_blue_stained_glass" : p.generator != null ? "purple_stained_glass" : "";
        return MADE.computeIfAbsent(p.seed + " " + p.land + " " + p.type + bubble, k -> planet(p, bubble));
    }

    static void forget() {
        MADE.clear();
    }

    private static BallLook planet(Planet p, String bubble) {
        List<String> colors = new ArrayList<>();
        for (Land land : p.aliens != null ? p.aliens.lands(p.seed) : p.lands()) { // (six, also when some are the same)
            colors.add(color(land));
        }
        if (colors.isEmpty()) { // from when a planet was the same everywhere
            colors.addAll(List.of(color(p.type), color(p.type), color(p.type), "stone", color(p.type), "blue_concrete_powder"));
        }
        Random r = new Random(p.seed);
        List<Box> full = new ArrayList<>();
        for (int i = 0; i < ROUND.length; i++) {
            float shift = i == 0 ? 0 : 0.035F; // a little crooked, so its other side isn't the same
            full.add(box(colors.get(LANDS[i]), (r.nextFloat() - 0.5F) * shift, (r.nextFloat() - 0.5F) * shift, (r.nextFloat() - 0.5F) * shift, ROUND[i][0], ROUND[i][1], ROUND[i][2]));
        }
        // seas and patches of its other lands, just above the ground
        for (int i = 0; i < 4; i++) {
            int axis = i % 3;
            float side = r.nextBoolean() ? 1 : -1;
            float a = (r.nextFloat() - 0.5F) * 0.7F;
            float b = (r.nextFloat() - 0.5F) * 0.7F;
            float w = 0.12F + r.nextFloat() * 0.12F;
            float h = 0.10F + r.nextFloat() * 0.10F;
            float up = side * 0.8F;
            String block = i < 2 ? "blue_concrete_powder" : colors.get(2 + i);
            full.add(axis == 0 ? box(block, up, a * 0.5F, b * 0.5F, 0.075F, w, h) : axis == 1 ? box(block, a * 0.5F, up, b * 0.5F, w, 0.075F, h) : box(block, a * 0.5F, b * 0.5F, up, w, h, 0.075F));
        }
        List<Box> far = new ArrayList<>();
        for (int i = 0; i < ROUGH.length; i++) {
            far.add(box(colors.get(new int[]{0, 0, 1, 2}[i]), 0, 0, 0, ROUGH[i][0], ROUGH[i][1], ROUGH[i][2]));
        }
        if (!bubble.isEmpty()) {
            for (float[] b : ROUGH) {
                full.add(box(bubble, 0, 0, 0, b[0] * 1.3F, b[1] * 1.3F, b[2] * 1.3F));
            }
            far.add(box(bubble, 0, 0, 0, 0.85F, 0.85F, 0.85F));
        }
        return new BallLook(List.copyOf(full), List.copyOf(far));
    }

    private static BallLook rubble(long seed) {
        Random r = new Random(seed);
        String[] rocks = {"cobbled_deepslate", "magma_block", "blackstone", "netherrack", "cobbled_deepslate", "tuff"};
        List<Box> all = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            double turn = i * Math.PI * (3 - Math.sqrt(5));
            double y = 1 - (i + 0.5) * 2 / 12;
            double out = 0.35 + r.nextDouble() * 0.6;
            double flat = Math.sqrt(1 - y * y) * out;
            float size = 0.09F + r.nextFloat() * 0.17F;
            all.add(box(rocks[i % rocks.length], (float) (Math.cos(turn) * flat), (float) (y * out), (float) (Math.sin(turn) * flat), size, size * (0.6F + r.nextFloat() * 0.6F), size * (0.6F + r.nextFloat() * 0.6F)));
        }
        return new BallLook(List.copyOf(all), List.copyOf(all.subList(0, 5)));
    }

    private static BallLook sun() {
        List<Box> full = new ArrayList<>();
        for (int i = 0; i < ROUND.length; i++) {
            full.add(box(i == 0 || i > 9 ? "shroomlight" : i > 6 ? "yellow_concrete_powder" : "glowstone", 0, 0, 0, ROUND[i][0], ROUND[i][1], ROUND[i][2]));
        }
        for (float[] b : ROUGH) {
            full.add(box("orange_stained_glass", 0, 0, 0, b[0] * 1.2F, b[1] * 1.2F, b[2] * 1.2F));
        }
        List<Box> far = new ArrayList<>();
        for (float[] b : ROUGH) {
            far.add(box("shroomlight", 0, 0, 0, b[0], b[1], b[2]));
        }
        far.add(box("orange_stained_glass", 0, 0, 0, 0.8F, 0.8F, 0.8F));
        return new BallLook(List.copyOf(full), List.copyOf(far));
    }

    private static BallLook station() {
        List<Box> all = List.of(box("smooth_stone", 0, 0, 0, 0.8F, 0.07F, 0.8F), box("light_gray_concrete", 0, -0.12F, 0, 0.55F, 0.08F, 0.55F), box("sea_lantern", 0, 0.08F, 0, 0.3F, 0.03F, 0.3F),
            box("white_concrete", 0, 0.35F, 0, 0.12F, 0.3F, 0.12F), box("light_blue_stained_glass", 0, 0.6F, 0, 0.25F, 0.1F, 0.25F), box("sea_lantern", 0, 0.8F, 0, 0.04F, 0.14F, 0.04F),
            box("iron_block", 0, 0.3F, 0, 1.0F, 0.02F, 0.03F), box("blue_concrete", 1.15F, 0.3F, 0, 0.3F, 0.015F, 0.3F), box("blue_concrete", -1.15F, 0.3F, 0, 0.3F, 0.015F, 0.3F));
        return new BallLook(all, List.of(all.get(0), all.get(3), all.get(4), all.get(7), all.get(8)));
    }

    private static Box box(String block, float x, float y, float z, float hx, float hy, float hz) {
        return new Box(PlanetType.block(block), new Vector3f(x, y, z), new Vector3f(hx, hy, hz));
    }

    /** A block with the same picture on every side that looks like this land from far away. */
    private static String color(Land land) {
        return switch (land) {
            case PLAINS -> "lime_terracotta";
            case MEADOW -> "lime_concrete_powder";
            case FLOWERS -> "magenta_terracotta";
            case WOODS -> "green_concrete_powder";
            case BIRCHES -> "lime_wool";
            case DARK_WOODS -> "green_terracotta";
            case PINES -> "green_wool";
            case GIANT_PINES -> "brown_terracotta";
            case SNOW -> "snow_block";
            case SNOWY_PINES -> "white_concrete_powder";
            case ICE_SPIKES -> "packed_ice";
            case PEAKS -> "stone";
            case CRAGS -> "granite";
            case DUNES -> "sand";
            case OASIS -> "cyan_terracotta";
            case MESA -> "terracotta";
            case SAVANNA -> "yellow_terracotta";
            case JUNGLE -> "moss_block";
            case BAMBOO -> "lime_concrete_powder";
            case SWAMP -> "mud";
            case CHERRIES -> "pink_concrete_powder";
            case SHROOMS -> "purple_terracotta";
            case SPORE_VALE -> "warped_nylium";
            case SPORE_PEAKS -> "cyan_terracotta";
            case SPORE_WOODS -> "warped_wart_block";
            case SPORE_MARSH -> "purple_terracotta";
            case CRYSTAL_MEADOW -> "magenta_concrete_powder";
            case CRYSTAL_PEAKS -> "calcite";
            case CRYSTAL_GROVE -> "amethyst_block";
            case CRYSTAL_FIELDS -> "pink_wool";
            case EMBER_PLAIN -> "orange_terracotta";
            case EMBER_PEAKS -> "blackstone";
            case EMBER_WOODS -> "red_terracotta";
            case EMBER_BADLANDS -> "red_sand";
        };
    }

    private static String color(PlanetType type) {
        return switch (type) {
            case TERRA -> "lime_terracotta";
            case FOREST -> "green_concrete_powder";
            case TAIGA -> "green_wool";
            case ICE -> "snow_block";
            case DESERT -> "sand";
            case SAVANNA -> "yellow_terracotta";
            case JUNGLE -> "moss_block";
            case BLOSSOM -> "pink_concrete_powder";
        };
    }
}
