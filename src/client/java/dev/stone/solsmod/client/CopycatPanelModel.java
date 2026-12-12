package dev.stone.solsmod.client;

import dev.stone.solsmod.copycat.CopycatPanelBlock;
import java.util.Map;
import java.util.Map.Entry;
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

public class CopycatPanelModel extends WrapperBlockStateModel {
    public static final float D = 0.015625F;

    public CopycatPanelModel(BlockStateModel wrapped) {
        super(wrapped);
    }

    private static Map<Direction, BlockState> copied(BlockAndTintGetter view, BlockPos pos) {
        return (Map<Direction, BlockState>)(view.getBlockEntityRenderData(pos) instanceof Map<?, ?> m ? m : null);
    }

    @Override
    public void emitQuads(QuadEmitter emitter, BlockAndTintGetter view, BlockPos pos, BlockState state, RandomSource random, Predicate<Direction> cullTest) {
        super.emitQuads(emitter, view, pos, state, random, cullTest);
        Map<Direction, BlockState> sides = copied(view, pos);
        if (sides != null && state.getBlock() instanceof CopycatPanelBlock) {
            BlockColors colors = Minecraft.getInstance().getBlockColors();

            for (Entry<Direction, BlockState> e : sides.entrySet()) {
                Direction side = e.getKey();
                BlockState copy = e.getValue();
                if (CopycatPanelBlock.has(state, side)) {
                    BlockStateModel model = Minecraft.getInstance().getModelManager().getBlockStateModelSet().get(copy);
                    int glow = copy.getLightEmission();
                    emitter.pushTransform(quad -> {
                        for (int i = 0; i < 4; i++) {
                            float x = quad.posByIndex(i, 0);
                            float y = quad.posByIndex(i, 1);
                            float z = quad.posByIndex(i, 2);
                            switch (side) {
                                case DOWN:
                                    y *= 0.015625F;
                                    break;
                                case UP:
                                    y = 1.0F - (1.0F - y) * 0.015625F;
                                    break;
                                case SOUTH:
                                    z = 1.0F - (1.0F - z) * 0.015625F;
                                    break;
                                case NORTH:
                                    z *= 0.015625F;
                                    break;
                                case EAST:
                                    x = 1.0F - (1.0F - x) * 0.015625F;
                                    break;
                                case WEST:
                                    x *= 0.015625F;
                            }

                            quad.pos(i, x, y, z);
                        }

                        quad.cullFace(null);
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
                    });
                    int[] iris = IrisCompat.begin(emitter, copy);

                    try {
                        model.emitQuads(emitter, view, pos, copy, random, d -> false);
                    } finally {
                        IrisCompat.end(emitter, iris);
                    }

                    emitter.popTransform();
                }
            }
        }
    }

    @Override
    public Object createGeometryKey(BlockAndTintGetter view, BlockPos pos, BlockState state, RandomSource random) {
        return null;
    }

    @Override
    public Baked particleMaterial(BlockAndTintGetter view, BlockPos pos, BlockState state) {
        Map<Direction, BlockState> sides = copied(view, pos);
        return sides != null && !sides.isEmpty()
            ? Minecraft.getInstance().getModelManager().getBlockStateModelSet().getParticleMaterial(sides.values().iterator().next())
            : super.particleMaterial(view, pos, state);
    }
}
