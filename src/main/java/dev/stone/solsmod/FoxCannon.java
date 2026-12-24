package dev.stone.solsmod;

import dev.stone.solsmod.pearl.NpcCrowd;
import dev.stone.solsmod.sub.Disguise;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.util.Mth;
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
    /** Tag on wolves from the Orbital Wolf rod. */
    public static final String WOLF_TAG = "solsmod_wolf";

    /** A fox or wolf from an Orbital rod. */
    public static boolean isPack(Entity e) {
        return (e instanceof Fox && e.entityTags().contains(TAG))
            || (e instanceof net.minecraft.world.entity.animal.wolf.Wolf && e.entityTags().contains(WOLF_TAG));
    }

    public static void register() {
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            for (ServerLevel level : server.getAllLevels()) {
                tick(level);
            }
        });
        // never hurt the owner, the owner's NPCs/Assistant, or another fox of the pack
        ServerLivingEntityEvents.ALLOW_DAMAGE.register((victim, source, amount) -> {
            // cannon wolves and foxes never die from entity cramming
            if (source.is(net.minecraft.world.damagesource.DamageTypes.CRAMMING) && isPack(victim)) {
                return false;
            }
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
            fox.setCustomName(Component.literal(Disguise.shownName(player) + "'s Fox"));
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
        if (level.getGameTime() % 5 == 0) {
            spread(level);
        }
        if (level.getGameTime() % 10 != 0) {
            return;
        }
        java.util.Map<UUID, java.util.Optional<Mob>> attackers = new java.util.HashMap<>();
        for (Fox fox : NpcCrowd.mobs(level, EntityTypes.FOX, f -> f.isAlive() && f.entityTags().contains(TAG))) {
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
                // one search per owner per check, shared by the whole pack (was one per fox)
                java.util.Optional<Mob> attacker = attackers.computeIfAbsent(owner.getUUID(), k -> {
                    for (Mob m : level.getEntitiesOfClass(Mob.class, owner.getBoundingBox().inflate(16), m -> m instanceof Enemy && m.isAlive())) {
                        if (m.getTarget() == owner) {
                            return java.util.Optional.of(m);
                        }
                    }
                    return java.util.Optional.empty();
                });
                if (attacker.isPresent()) {
                    want = attacker.get();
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
                    Vec3 p = owner.position().add((fox.getRandom().nextDouble() - 0.5) * 8, 0, (fox.getRandom().nextDouble() - 0.5) * 8);
                    fox.teleportTo(p.x, owner.getY(), p.z);
                    fox.getNavigation().stop();
                    fox.setTarget(null);
                } else if (d > 8) {
                    // each fox heads for its own spot around the owner, so the pack doesn't pile up on one block
                    long h = fox.getUUID().getLeastSignificantBits();
                    double a = (h & 0xFFFF) / 65536.0 * Math.PI * 2;
                    double r = 2.0 + ((h >>> 16) & 0xFF) / 255.0 * 4.0;
                    fox.getNavigation().moveTo(owner.getX() + Math.cos(a) * r, owner.getY(), owner.getZ() + Math.sin(a) * r, 1.5);
                }
                fox.setSitting(false);
            }
        }
    }

    /**
     * Four times a second: cannon wolves/foxes that are bunched up on the same spot get nudged apart (away from
     * the others), so they never pile into one block. Crowded ones also walk to a free spot nearby.
     */
    private static void spread(ServerLevel level) {
        // only the cannon animals, bucketed into 1x1 cells, so finding neighbours doesn't query the world per animal
        List<Mob> pack = new ArrayList<>();
        pack.addAll(NpcCrowd.mobs(level, EntityTypes.FOX, f -> f.isAlive() && f.entityTags().contains(TAG) && !f.isPassenger()));
        pack.addAll(NpcCrowd.mobs(level, EntityTypes.WOLF, w -> w.isAlive() && w.entityTags().contains(WOLF_TAG) && !w.isPassenger()));
        if (pack.size() < 3) {
            return;
        }
        Long2ObjectOpenHashMap<List<Mob>> cells = new Long2ObjectOpenHashMap<>();
        for (Mob m : pack) {
            cells.computeIfAbsent(cell(Mth.floor(m.getX()), Mth.floor(m.getZ())), k -> new ArrayList<>(4)).add(m);
        }
        List<Mob> near = new ArrayList<>();
        for (Mob mob : pack) {
            near.clear();
            int cx = Mth.floor(mob.getX());
            int cz = Mth.floor(mob.getZ());
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    List<Mob> list = cells.get(cell(cx + dx, cz + dz));
                    if (list == null) {
                        continue;
                    }
                    for (Mob o : list) {
                        // same test as before: bounding boxes within 0.3 sideways / 0.2 up and down
                        if (o != mob && o.getBoundingBox().intersects(mob.getBoundingBox().inflate(0.3, 0.2, 0.3))) {
                            near.add(o);
                        }
                    }
                }
            }
            if (near.size() < 2) {
                continue;
            }
            double dx = 0, dz = 0;
            for (Mob o : near) {
                double ox = mob.getX() - o.getX(), oz = mob.getZ() - o.getZ();
                double len = Math.sqrt(ox * ox + oz * oz);
                if (len < 0.05) { // exactly on top of each other: pick a random way out
                    double a = mob.getRandom().nextDouble() * Math.PI * 2;
                    ox = Math.cos(a);
                    oz = Math.sin(a);
                    len = 1;
                }
                dx += ox / len;
                dz += oz / len;
            }
            double len = Math.sqrt(dx * dx + dz * dz);
            if (len < 1.0E-4) {
                double a = mob.getRandom().nextDouble() * Math.PI * 2;
                dx = Math.cos(a);
                dz = Math.sin(a);
                len = 1;
            }
            dx /= len;
            dz /= len;
            double push = Math.min(0.3, 0.08 + 0.03 * near.size());
            Vec3 v = mob.getDeltaMovement();
            mob.setDeltaMovement(v.x + dx * push, v.y, v.z + dz * push);
            mob.hurtMarked = true;
            // a real pile (4+ on one spot) and not fighting: walk out of it
            if (near.size() >= 3 && mob.getTarget() == null && mob.onGround()) {
                double step = 1.5 + mob.getRandom().nextDouble() * 2.0;
                mob.getNavigation().moveTo(mob.getX() + dx * step, mob.getY(), mob.getZ() + dz * step, 1.2);
            }
        }
    }

    private static long cell(int x, int z) {
        return ((long) x & 0xFFFFFFFFL) | ((long) z << 32);
    }

    private FoxCannon() {
    }
}
