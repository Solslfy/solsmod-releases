package dev.stone.solsmod.servertest;

import static dev.stone.solsmod.servertest.ServerTests.check;

import dev.stone.solsmod.pearl.PearlDrop;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

/** A Pearl Drop NPC that lands on a slab, a stair or a ladder stands on it, not inside it. */
final class PearlDropLandTest {
    private static final String MAIN = "minecraft:overworld";

    static void register(Map<String, ServerTests.Test> tests) {
        tests.put("pearl drop lands on slabs, stairs and ladders, not inside them", t -> {
            String in = "execute in " + MAIN + " run ";
            t.command(in + "forceload add -6 -6 6 6");
            t.command(in + "fill -6 99 -6 6 99 6 minecraft:stone");
            t.command(in + "fill -6 100 -6 6 104 6 minecraft:air");
            t.command(in + "setblock 0 99 0 minecraft:stone");
            t.command(in + "setblock 0 100 0 minecraft:smooth_stone_slab[type=bottom]");
            t.command(in + "setblock 4 100 0 minecraft:stone_stairs[facing=east,half=bottom]");
            t.command(in + "setblock 8 99 0 minecraft:stone");
            t.command(in + "setblock 8 100 0 minecraft:ladder[facing=north]");
            // the chunk has to be loaded before the server can answer for it
            t.waitFor("the test blocks to load", () -> t.server.overworld().isLoaded(new BlockPos(0, 100, 0)));
            ServerLevel level = t.server.overworld();

            // a pearl that hits a slab's side is offset into it: the NPC is lifted onto the slab's top
            Vec3 slab = t.fromServer(() -> PearlDrop.onSurface(level, new Vec3(0.5, 100.2, 0.5)));
            check(slab.y == 100.5, "NPC on a slab should stand at y 100.5 but is at " + slab.y);

            // a pearl that stops a hair inside the ground: whoever stands there would sink into it
            Vec3 hair = t.fromServer(() -> PearlDrop.onSurface(level, new Vec3(-3.5, 99.9993, 0.5)));
            check(hair.y == 100.0, "NPC a hair inside the ground should stand at y 100 but is at " + hair.y);

            // a stair's lower step is 0.5 high, its upper step (on the east half) is 1.0
            Vec3 lowStep = t.fromServer(() -> PearlDrop.onSurface(level, new Vec3(4.25, 100.2, 0.5)));
            check(lowStep.y == 100.5, "NPC on a stair's low step should stand at y 100.5 but is at " + lowStep.y);
            Vec3 highStep = t.fromServer(() -> PearlDrop.onSurface(level, new Vec3(4.75, 100.2, 0.5)));
            check(highStep.y == 101.0, "NPC on a stair's high step should stand at y 101.0 but is at " + highStep.y);

            // a ladder is thin against its wall: the NPC stays where it landed
            Vec3 ladder = t.fromServer(() -> PearlDrop.onSurface(level, new Vec3(8.5, 100.0, 0.5)));
            check(ladder.y == 100.0, "NPC beside a ladder should stay at y 100 but is at " + ladder.y);
        });
    }

    private PearlDropLandTest() {
    }
}
