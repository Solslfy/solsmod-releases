package dev.stone.solsmod.client;

import java.util.function.Predicate;
import net.fabricmc.fabric.api.client.model.loading.v1.wrapper.WrapperBlockStateModel;
import net.fabricmc.fabric.api.client.renderer.v1.mesh.QuadEmitter;
import net.minecraft.client.Minecraft;
import net.minecraft.client.color.block.BlockColors;
import net.minecraft.client.color.block.BlockTintSource;
import net.minecraft.client.renderer.block.BlockAndTintGetter;
import net.minecraft.client.renderer.block.dispatch.BlockStateModel;
import net.minecraft.client.resources.model.sprite.Material.Baked;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;

public class CopycatTrapdoorModel extends WrapperBlockStateModel {
    public CopycatTrapdoorModel(BlockStateModel wrapped) {
        super(wrapped);
    }

    private static BlockState copied(BlockAndTintGetter view, BlockPos pos) {
        return view.getBlockEntityRenderData(pos) instanceof BlockState s ? s : null;
    }

    @Override
    public void emitQuads(QuadEmitter emitter, BlockAndTintGetter view, BlockPos pos, BlockState state, RandomSource random, Predicate<Direction> cullTest) {
        BlockState copy = copied(view, pos);
        if (copy == null) {
            super.emitQuads(emitter, view, pos, state, random, cullTest);
        } else {
            BlockColors colors = Minecraft.getInstance().getBlockColors();
            BlockStateModel model = Minecraft.getInstance().getModelManager().getBlockStateModelSet().get(copy);
            int glow = copy.getLightEmission();
            int[] iris = IrisCompat.begin(emitter, copy);

            try {
                for (AABB box : state.getShape(view, pos).toAabbs()) {
                    this.emitBox(emitter, view, pos, random, cullTest, copy, model, colors, glow, box);
                }
            } finally {
                IrisCompat.end(emitter, iris);
            }
        }
    }

    private void emitBox(
        QuadEmitter emitter,
        BlockAndTintGetter view,
        BlockPos pos,
        RandomSource random,
        Predicate<Direction> cullTest,
        BlockState copy,
        BlockStateModel model,
        BlockColors colors,
        int glow,
        AABB box
    ) {
        float x0 = (float)box.minX;
        float y0 = (float)box.minY;
        float z0 = (float)box.minZ;
        float x1 = (float)box.maxX;
        float y1 = (float)box.maxY;
        float z1 = (float)box.maxZ;
        emitter.pushTransform(
            quad -> {
                float[][] p = new float[4][3];
                float[][] uv = new float[4][2];

                for (int i = 0; i < 4; i++) {
                    p[i][0] = quad.posByIndex(i, 0);
                    p[i][1] = quad.posByIndex(i, 1);
                    p[i][2] = quad.posByIndex(i, 2);
                    uv[i][0] = quad.u(i);
                    uv[i][1] = quad.v(i);
                }

                float[] e1 = sub(p[1], p[0]);
                float[] e3 = sub(p[3], p[0]);
                float l1 = dot(e1, e1);
                float l3 = dot(e3, e3);

                for (int i = 0; i < 4; i++) {
                    float[] q = new float[]{clamp(p[i][0], x0, x1), clamp(p[i][1], y0, y1), clamp(p[i][2], z0, z1)};
                    quad.pos(i, q[0], q[1], q[2]);
                    if (l1 > 1.0E-6F && l3 > 1.0E-6F) {
                        float[] d = sub(q, p[0]);
                        float a = dot(d, e1) / l1;
                        float b = dot(d, e3) / l3;
                        quad.uv(
                            i,
                            uv[0][0] + a * (uv[1][0] - uv[0][0]) + b * (uv[3][0] - uv[0][0]),
                            uv[0][1] + a * (uv[1][1] - uv[0][1]) + b * (uv[3][1] - uv[0][1])
                        );
                    }
                }

                Direction cull = quad.cullFace();
                if (cull != null && !touches(cull, x0, y0, z0, x1, y1, z1)) {
                    quad.cullFace(null);
                }

                if (glow > 0) {
                    quad.minLightmap(glow << 4);
                }

                int tint = quad.tintIndex();
                if (tint >= 0) {
                    BlockTintSource src = colors.getTintSource(copy, tint);
                    if (src != null) {
                        quad.multiplyColor(src.colorInWorld(copy, view, pos));
                    }

                    quad.tintIndex(-1);
                }

                return true;
            }
        );
        Predicate<Direction> boxCull = d -> d == null ? cullTest.test(d) : touches(d, x0, y0, z0, x1, y1, z1) && cullTest.test(d);
        model.emitQuads(emitter, view, pos, copy, random, boxCull);
        emitter.popTransform();
    }

    private static boolean touches(Direction d, float x0, float y0, float z0, float x1, float y1, float z1) {
        return switch (d) {
            case DOWN -> y0 <= 0.0F;
            case UP -> y1 >= 1.0F;
            case NORTH -> z0 <= 0.0F;
            case SOUTH -> z1 >= 1.0F;
            case WEST -> x0 <= 0.0F;
            case EAST -> x1 >= 1.0F;
        };
    }

    private static float clamp(float v, float lo, float hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    private static float[] sub(float[] a, float[] b) {
        return new float[]{a[0] - b[0], a[1] - b[1], a[2] - b[2]};
    }

    private static float dot(float[] a, float[] b) {
        return a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
    }

    @Override
    public Object createGeometryKey(BlockAndTintGetter view, BlockPos pos, BlockState state, RandomSource random) {
        return null;
    }

    @Override
    public Baked particleMaterial(BlockAndTintGetter view, BlockPos pos, BlockState state) {
        BlockState copy = copied(view, pos);
        return copy != null
            ? Minecraft.getInstance().getModelManager().getBlockStateModelSet().getParticleMaterial(copy)
            : super.particleMaterial(view, pos, state);
    }
}
