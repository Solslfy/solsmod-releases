package dev.stone.solsmod;

import java.util.UUID;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.animal.fox.Fox;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.phys.Vec3;

/**
 * The Orbital Fox rod: launches a pack of foxes that fight for you like tamed wolves. Each one holds a maxed
 * netherite sword in its mouth (and actually hits with it), trusts its owner (never runs away from them), follows
 * them around, and attacks whatever the owner hits, whatever hurts the owner, and hostile mobs going after the
 * owner. They never hurt their owner, the owner's NPCs or each other.
 */
public final class FoxCannon {
    public static final String TAG = "solsmod_fox";
    public static final String OWNER_PREFIX = "solsmod_fox_owner:";

    public static void register() {
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            for (ServerLevel level : server.getAllLevels()) {
                tick(level);
            }
        });
        // never hurt the owner, the owner's NPCs/Assistant, or another fox of the pack
        ServerLivingEntityEvents.ALLOW_DAMAGE.register((victim, source, amount) -> {
            Entity attacker = source.getEntity();
            if (attacker instanceof Fox fox && fox.entityTags().contains(TAG)) {
                return !friendly(fox, victim);
            }
            return true;
        });
    }

    /** Launches the pack from the player, flying out in all directions (like the Wolf Cannon). */
    public static void summon(ServerPlayer player, int amount) {
        ServerLevel level = player.level();
        ItemStack sword = sword(level);
        for (int i = 0; i < amount; i++) {
            Fox fox = new Fox(EntityTypes.FOX, level);
            fox.setPos(player.getX(), player.getY(), player.getZ());
            fox.addTag(TAG);
            fox.addTag(OWNER_PREFIX + player.getUUID());
            ((dev.stone.solsmod.mixin.FoxTrustInvoker) fox).solsmod$trust(player);
            fox.setItemSlot(EquipmentSlot.MAINHAND, sword.copy());
            fox.setDropChance(EquipmentSlot.MAINHAND, 0.0F);
            fox.setPersistenceRequired();
            fox.setCustomName(Component.literal(player.getGameProfile().name() + "'s Fox"));
            fox.setCustomNameVisible(false);
            fox.addEffect(new MobEffectInstance(MobEffects.SPEED, 3600, 1, false, true));
            fox.addEffect(new MobEffectInstance(MobEffects.STRENGTH, 3600, 1, false, true));
            fox.addEffect(new MobEffectInstance(MobEffects.FIRE_RESISTANCE, 9600, 0, false, true));
            double angle = Math.random() * 2.0 * Math.PI;
            double pitch = (Math.random() - 0.5) * Math.PI * 0.5;
            double h = 0.8;
            fox.setDeltaMovement(Math.cos(angle) * Math.cos(pitch) * h, Math.sin(pitch) * 0.6 + 0.3, Math.sin(angle) * Math.cos(pitch) * h);
            level.addFreshEntity(fox);
        }
    }

    /** A maxed netherite sword: Sharpness V, Fire Aspect II, Looting III, Sweeping Edge III, Unbreaking III, Mending. */
    private static ItemStack sword(ServerLevel level) {
        ItemStack s = new ItemStack(Items.NETHERITE_SWORD);
        Registry<Enchantment> reg = level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT);
        s.enchant(reg.getOrThrow(Enchantments.SHARPNESS), 5);
        s.enchant(reg.getOrThrow(Enchantments.FIRE_ASPECT), 2);
        s.enchant(reg.getOrThrow(Enchantments.LOOTING), 3);
        s.enchant(reg.getOrThrow(Enchantments.SWEEPING_EDGE), 3);
        s.enchant(reg.getOrThrow(Enchantments.UNBREAKING), 3);
        s.enchant(reg.getOrThrow(Enchantments.MENDING), 1);
        return s;
    }

    static UUID ownerOf(Fox fox) {
        for (String t : fox.entityTags()) {
            if (t.startsWith(OWNER_PREFIX)) {
                try {
                    return UUID.fromString(t.substring(OWNER_PREFIX.length()));
                } catch (IllegalArgumentException ignored) {
                }
            }
        }
        return null;
    }

    /** The owner, their NPCs and Assistant, and other foxes of their pack. */
    private static boolean friendly(Fox fox, Entity e) {
        UUID owner = ownerOf(fox);
        if (owner == null || e == null) {
            return false;
        }
        if (e.getUUID().equals(owner) || dev.stone.solsmod.assistant.Assistant.isAssistant(e)) {
            return true;
        }
        if (e instanceof Fox other && other.entityTags().contains(OWNER_PREFIX + owner)) {
            return true;
        }
        return e.entityTags().contains(dev.stone.solsmod.pearl.PearlDrop.NPC_OWNER_PREFIX + owner);
    }

    /** Twice a second: pick targets like a tamed wolf, keep up with the owner, never go after friends. */
    private static void tick(ServerLevel level) {
        if (level.getGameTime() % 10 != 0) {
            return;
        }
        for (Entity e : level.getAllEntities()) {
            if (!(e instanceof Fox fox) || !fox.isAlive() || !fox.entityTags().contains(TAG)) {
                continue;
            }
            UUID id = ownerOf(fox);
            ServerPlayer owner = id == null ? null : level.getServer().getPlayerList().getPlayer(id);
            LivingEntity target = fox.getTarget();
            if (target != null && (!target.isAlive() || friendly(fox, target))) {
                fox.setTarget(null);
                target = null;
            }
            if (owner == null || owner.level() != level) {
                continue;
            }
            if (fox.isSleeping()) {
                ((dev.stone.solsmod.mixin.FoxTrustInvoker) fox).solsmod$setSleeping(false); // no naps on duty
            }
            // like a wolf: what the owner just hit, or what just hurt the owner, or a hostile coming for the owner
            LivingEntity want = null;
            LivingEntity hit = owner.getLastHurtMob();
            if (hit != null && hit.isAlive() && owner.tickCount - owner.getLastHurtMobTimestamp() < 200 && !friendly(fox, hit)) {
                want = hit;
            }
            LivingEntity by = owner.getLastHurtByMob();
            if (want == null && by != null && by.isAlive() && !friendly(fox, by)) {
                want = by;
            }
            if (want == null && target == null) {
                for (Mob m : level.getEntitiesOfClass(Mob.class, owner.getBoundingBox().inflate(16), m -> m instanceof Enemy && m.isAlive())) {
                    if (m.getTarget() == owner) {
                        want = m;
                        break;
                    }
                }
            }
            // no wandering off to hunt chickens/rabbits by itself: only animals its owner went after
            if (target != null && !(target instanceof Enemy) && !(target instanceof net.minecraft.world.entity.player.Player)
                && target != hit && target != by) {
                fox.setTarget(null);
                target = null;
            }
            if (want != null && want != target && fox.distanceTo(want) < 32) {
                fox.setTarget(want);
                target = want;
            }
            // keep up with the owner when not fighting (teleport back if far, like a wolf)
            double d = fox.distanceTo(owner);
            if (target == null || d > 40) {
                if (d > 40 && !owner.isFallFlying()) {
                    Vec3 p = owner.position().add((fox.getRandom().nextDouble() - 0.5) * 4, 0, (fox.getRandom().nextDouble() - 0.5) * 4);
                    fox.teleportTo(p.x, owner.getY(), p.z);
                    fox.getNavigation().stop();
                    fox.setTarget(null);
                } else if (d > 8) {
                    fox.getNavigation().moveTo(owner, 1.5);
                }
                fox.setSitting(false);
            }
        }
    }

    private FoxCannon() {
    }
}
