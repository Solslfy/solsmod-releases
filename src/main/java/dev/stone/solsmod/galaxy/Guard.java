package dev.stone.solsmod.galaxy;

import dev.stone.solsmod.sub.Vanish;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.skeleton.Skeleton;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

/**
 * A droid that guards a ship from the inside. They're only there while someone is: how many a wreck still has is in its
 * own file. Whom they shoot is up to the ship.
 */
final class Guard {
    /** Every droid there is, with the ship it guards. */
    private static final Map<Mob, Vessel> ALL = new HashMap<>();

    static List<Mob> of(Vessel v) {
        return ALL.entrySet().stream().filter(e -> e.getValue() == v && e.getKey().isAlive() && !e.getKey().isRemoved()).map(Map.Entry::getKey).toList();
    }

    static void unloaded(Entity e) {
        ALL.remove(e);
    }

    static void died(Entity e) {
        if (e instanceof Mob m && ALL.get(m) instanceof Wreck w) {
            w.droidDown();
        }
    }

    static void clearAll() {
        ALL.clear();
    }

    static Mob appear(Vessel v, BlockPos spot, String name, float health) {
        ServerLevel level = v.level();
        Skeleton t = EntityTypes.SKELETON.create(level, EntitySpawnReason.MOB_SUMMONED);
        Vec3 at = v.at(spot);
        t.snapTo(at.x, at.y, at.z, level.getRandom().nextFloat() * 360, 0);
        t.setPersistenceRequired();
        t.setSilent(true);
        t.setCanPickUpLoot(false);
        Object[][] worn = {{EquipmentSlot.HEAD, Items.COPPER_HELMET}, {EquipmentSlot.CHEST, Items.COPPER_CHESTPLATE}, {EquipmentSlot.LEGS, Items.COPPER_LEGGINGS}, {EquipmentSlot.FEET, Items.COPPER_BOOTS}};
        for (Object[] w : worn) {
            ItemStack s = new ItemStack((Item) w[1]);
            s.set(DataComponents.ATTRIBUTE_MODIFIERS, net.minecraft.world.item.component.ItemAttributeModifiers.EMPTY);
            t.setItemSlot((EquipmentSlot) w[0], s);
        }
        ItemStack gun = Gear.RIFLE.stack();
        gun.set(DataComponents.ITEM_MODEL, net.minecraft.resources.Identifier.fromNamespaceAndPath("solsmod", "galaxy/trooper_rifle"));
        t.setItemSlot(EquipmentSlot.MAINHAND, gun);
        for (EquipmentSlot slot : EquipmentSlot.values()) {
            t.setDropChance(slot, 0.0F);
        }
        t.getAttribute(Attributes.MAX_HEALTH).setBaseValue(health);
        t.getAttribute(Attributes.MOVEMENT_SPEED).setBaseValue(0.24);
        t.getAttribute(Attributes.FOLLOW_RANGE).setBaseValue(40);
        t.setHealth(health);
        t.setCustomName(Component.literal(name).withStyle(ChatFormatting.GOLD));
        t.removeAllGoals(g -> true);
        ALL.put(t, v);
        Rig.addTemp(level, t);
        return t;
    }

    /** A droid's shots go past the other droids, and past the crew of the ship it guards. */
    static boolean friendly(Entity shooter, Entity target) {
        Vessel v = shooter instanceof Mob m ? ALL.get(m) : null;
        return v != null && (target instanceof Mob other && ALL.containsKey(other) || target instanceof ServerPlayer p && v instanceof Cracker c && !c.intruder(p));
    }

    /** What the droids of a ship do now, every 5 ticks: shoot who they see, go after who they don't. */
    static void command(Vessel v, List<ServerPlayer> enemies, float damage) {
        List<ServerPlayer> alive = enemies.stream().filter(p -> p.isAlive() && !Vanish.is(p)).toList();
        ServerLevel level = v.level();
        for (Mob t : of(v)) {
            ServerPlayer target = null;
            double best = Double.MAX_VALUE;
            for (ServerPlayer p : alive) {
                double d = p.distanceToSqr(t) * (t.hasLineOfSight(p) ? 1 : 6);
                if (d < best) {
                    best = d;
                    target = p;
                }
            }
            boolean sees = target != null && t.hasLineOfSight(target) && target.distanceTo(t) < 26;
            t.setAggressive(sees);
            if (target == null) {
                continue;
            }
            Vec3 eye = t.getEyePosition();
            Vec3 aim = target.getEyePosition().subtract(0, 0.4, 0);
            t.getLookControl().setLookAt(aim.x, aim.y, aim.z, 60, 60);
            if (sees) {
                if (aim.distanceTo(eye) < 9) {
                    t.getNavigation().stop();
                }
                if ((v.age / 5 + t.getId()) % 6 == 0) {
                    Vec3 dir = Arms.spread(aim.subtract(eye).normalize(), 0.05, level.getRandom());
                    Arms.shoot(level, t, eye, eye.add(dir.scale(0.9)).add(0, -0.25, 0), dir, 32, damage, Arms.YELLOW);
                    level.playSound(null, eye.x, eye.y, eye.z, SoundEvents.FIREWORK_ROCKET_BLAST, SoundSource.HOSTILE, 1.0F, 1.6F);
                    t.swing(InteractionHand.MAIN_HAND);
                }
            }
            if (v.age % 20 == 0 && (!sees || aim.distanceTo(eye) > 10)) {
                t.getNavigation().moveTo(target.getX(), target.getY(), target.getZ(), 1.0);
            }
        }
    }

    private Guard() {
    }
}
