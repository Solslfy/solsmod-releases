package dev.stone.solsmod.client;

import it.unimi.dsi.fastutil.objects.Object2IntMap;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import net.minecraft.world.level.block.state.BlockState;

final class IrisCompat {
    private static boolean tried;
    private static Field outerField;
    private static Field blockIdField;
    private static Field emissionField;
    private static Object settings;
    private static Method getIds;
    private static Method unwrap;
    private static Class<?> wrapperClass;

    private static Object real(Object emitter) throws Exception {
        return wrapperClass != null && wrapperClass.isInstance(emitter) ? unwrap.invoke(emitter) : emitter;
    }

    private static void init(Object emitter) {
        tried = true;

        try {
            for (Method m : emitter.getClass().getMethods()) {
                if (m.getName().equals("getOriginal") && m.getParameterCount() == 0 && m.getReturnType().getName().endsWith("MutableQuadViewImpl")) {
                    unwrap = m;
                    wrapperClass = emitter.getClass();
                    emitter = m.invoke(emitter);
                    break;
                }
            }

            Class<?> emitterClass = emitter.getClass();

            for (Class<?> c = emitterClass; c != null && outerField == null; c = c.getSuperclass()) {
                for (Field f : c.getDeclaredFields()) {
                    if (f.getName().startsWith("this$")) {
                        f.setAccessible(true);
                        outerField = f;
                        break;
                    }
                }
            }

            if (outerField == null) {
                return;
            }

            Class<?> wrs = Class.forName("net.irisshaders.iris.shaderpack.materialmap.WorldRenderingSettings");
            settings = wrs.getField("INSTANCE").get(null);
            getIds = wrs.getMethod("getBlockStateIds");
        } catch (Throwable var7) {
            outerField = null;
        }
    }

    private static Field blockIdField(Object ctx) {
        if (blockIdField == null) {
            for (Class<?> c = ctx.getClass(); c != null && blockIdField == null; c = c.getSuperclass()) {
                try {
                    Field f = c.getDeclaredField("blockId");
                    if (f.getType() == int.class) {
                        f.setAccessible(true);
                        blockIdField = f;
                    }
                } catch (NoSuchFieldException var4) {
                }
            }

            for (Class<?> c = ctx.getClass(); c != null && emissionField == null; c = c.getSuperclass()) {
                try {
                    Field f = c.getDeclaredField("lightEmission");
                    if (f.getType() == byte.class) {
                        f.setAccessible(true);
                        emissionField = f;
                    }
                } catch (NoSuchFieldException var3) {
                }
            }
        }

        return blockIdField;
    }

    static int[] begin(Object emitter, BlockState look) {
        try {
            if (!tried) {
                init(emitter);
            }

            if (outerField == null) {
                return null;
            } else {
                Object inner = real(emitter);
                if (!outerField.getDeclaringClass().isInstance(inner)) {
                    return null;
                } else if (getIds.invoke(settings) instanceof Object2IntMap<?> map) {
                    int id = map.getInt(look);
                    Object ctx = outerField.get(inner);
                    Field f = blockIdField(ctx);
                    if (f == null) {
                        return null;
                    } else {
                        int old = f.getInt(ctx);
                        f.setInt(ctx, id);
                        int oldEmission = Integer.MIN_VALUE;
                        if (emissionField != null) {
                            oldEmission = emissionField.getByte(ctx);
                            emissionField.setByte(ctx, (byte)look.getLightEmission());
                        }

                        return new int[]{old, oldEmission};
                    }
                } else {
                    return null;
                }
            }
        } catch (Throwable var10) {
            return null;
        }
    }

    static void end(Object emitter, int[] token) {
        if (token != null) {
            try {
                Object ctx = outerField.get(real(emitter));
                blockIdField.setInt(ctx, token[0]);
                if (token[1] != Integer.MIN_VALUE) {
                    emissionField.setByte(ctx, (byte)token[1]);
                }
            } catch (Throwable var3) {
            }
        }
    }

    private IrisCompat() {
    }
}
