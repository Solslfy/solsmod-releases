package dev.stone.solsmod.copycat;

import java.util.Map;
import java.util.WeakHashMap;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerEntityEvents;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.projectile.Projectile;

/**
 * Items and projectiles shot out of a dispenser or dropper fly through copycat panels for a few seconds, so a panel can
 * cover a dispenser's face without getting in the way.
 */
public final class PanelPass {
    private static final int TICKS = 60;
    private static final Map<Entity, Long> PASSING = new WeakHashMap<>();
    /** Set while a dispenser or dropper is firing. */
    public static int dispensing;

    public static void register() {
        ServerEntityEvents.ENTITY_LOAD.register((entity, level) -> {
            if (dispensing > 0 && (entity instanceof ItemEntity || entity instanceof Projectile)) {
                PASSING.put(entity, level.getGameTime() + TICKS);
            }
        });
    }

    static boolean passes(Entity e) {
        if (e == null || e.level().isClientSide()) {
            return false;
        }
        Long until = PASSING.get(e);
        if (until == null) {
            return false;
        }
        if (e.level().getGameTime() > until) {
            PASSING.remove(e);
            return false;
        }
        return true;
    }

    private PanelPass() {
    }
}
