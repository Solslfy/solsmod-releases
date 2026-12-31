package dev.stone.solsmod.galaxy;

import dev.stone.solsmod.sub.Vanish;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.Difficulty;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.OwnableEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.monster.skeleton.AbstractSkeleton;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.DyedItemColor;
import net.minecraft.world.item.component.ItemAttributeModifiers;
import net.minecraft.world.item.equipment.trim.ArmorTrim;
import net.minecraft.world.item.equipment.trim.TrimMaterials;
import net.minecraft.world.item.equipment.trim.TrimPatterns;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Someone who fights for a side: the aliens' guards and raiders, the friends they send, and an empire's soldiers. Each is a
 * vanilla mob with none of its own ideas, and never saved (`Rig.TEMP`): whoever sent it knows how many there are and makes them again.
 */
final class Fighter {
    enum Kind {
        /** Looks after an alien village, for the aliens or for whoever has their planet. */
        GUARD(30, 3),
        /** Sent at a player (`side`): by a people at war with them, or rebels on a planet of theirs. */
        RAIDER(24, 2),
        /** Sent to help a player (`side`) whose planet is invaded. */
        HELPER(32, 3),
        /** Of the empire of `side`. */
        SOLDIER(40, 4);

        final int health;
        final int damage;

        Kind(int health, int damage) {
            this.health = health;
            this.damage = damage;
        }
    }

    private static final Map<UUID, Fighter> ALL = new HashMap<>();
    /** Who fought with a player just now, and until when (server ticks) that player's soldiers go after them. */
    private static final Map<UUID, Map<UUID, Integer>> GRUDGES = new HashMap<>();
    private static final double RANGE = 30;

    final Galaxy galaxy;
    final Kind kind;
    final Planet planet;
    final People people;
    final UUID side;
    final Mob mob;
    /** What it stays around, and how far it goes from there. */
    Vec3 post;
    double leash = 24;
    /** Goes along with who it belongs to. */
    boolean follows;
    private final int color;
    private final Set<UUID> angered = new HashSet<>();
    private int age;
    /** The monsters around it, as it last looked. */
    private List<Mob> monsters = List.of();

    private Fighter(Galaxy galaxy, Kind kind, Planet planet, People people, UUID side, Mob mob, Vec3 post, int color) {
        this.galaxy = galaxy;
        this.kind = kind;
        this.planet = planet;
        this.people = people;
        this.side = side;
        this.mob = mob;
        this.post = post;
        this.color = color;
    }

    static Fighter of(Entity e) {
        return e == null ? null : ALL.get(e.getUUID());
    }

    static List<Fighter> all() {
        return List.copyOf(ALL.values());
    }

    static List<Fighter> on(Planet planet) {
        return ALL.values().stream().filter(f -> f.planet == planet).toList();
    }

    static void clearAll() {
        ALL.clear();
        GRUDGES.clear();
    }

    /** On Peaceful the game takes monsters away at once, and there's no fighting. */
    static boolean peaceful(ServerLevel level) {
        return level.getDifficulty() == Difficulty.PEACEFUL;
    }

    // ------------------------------------------------------------------ making one

    /** One of an alien people. */
    static Fighter alien(Galaxy g, Kind kind, Planet planet, People people, UUID side, Vec3 at, Vec3 post) {
        EntityType<? extends AbstractSkeleton> type = switch (people) {
            case SPORRI -> EntityTypes.BOGGED;
            case IRIDI -> EntityTypes.STRAY;
            case CINDARI -> EntityTypes.WITHER_SKELETON;
        };
        String name = people.title + switch (kind) {
            case RAIDER -> side != null && side.equals(planet.owner) && planet.town != null ? " rebel" : " raider";
            case HELPER -> " ally";
            default -> " guard";
        };
        return place(g, kind, planet, people, side, type, at, post, people.scale * (people == People.CINDARI ? 0.85F : 1), people.shots,
            Component.literal(name).withStyle(people.color), new ItemStack(BuiltInRegistries.ITEM.getValue(Identifier.withDefaultNamespace(people.hat))), null);
    }

    /** One of a player's empire: plate in its colour under a glass helmet. */
    static Fighter soldier(Galaxy g, Planet planet, Civ lord, Vec3 at, Vec3 post) {
        DyeColor dye = lord.empire.color;
        return place(g, Kind.SOLDIER, planet, null, lord.id, EntityTypes.SKELETON, at, post, 1, dye.getTextureDiffuseColor() & 0xFFFFFF,
            Component.literal(lord.empire.name + " soldier").withStyle(s -> s.withColor(dye.getTextColor())),
            new ItemStack(BuiltInRegistries.ITEM.getValue(Identifier.withDefaultNamespace(dye.getName() + "_stained_glass"))), dye);
    }

    private static Fighter place(Galaxy g, Kind kind, Planet planet, People people, UUID side, EntityType<? extends AbstractSkeleton> type, Vec3 at, Vec3 post, float scale, int color,
                                 Component name, ItemStack hat, DyeColor armor) {
        ServerLevel level = g.level();
        AbstractSkeleton m = type.create(level, EntitySpawnReason.MOB_SUMMONED);
        m.snapTo(at.x, at.y, at.z, level.getRandom().nextFloat() * 360, 0);
        m.setPersistenceRequired();
        m.setSilent(true);
        m.setCanPickUpLoot(false);
        m.setItemSlot(EquipmentSlot.HEAD, hat); // (it also keeps the sun off them)
        ItemStack gun = Gear.RIFLE.stack();
        gun.set(DataComponents.ITEM_MODEL, Identifier.fromNamespaceAndPath("solsmod", "galaxy/trooper_rifle"));
        m.setItemSlot(EquipmentSlot.MAINHAND, gun);
        if (armor != null) {
            var registries = level.registryAccess();
            ArmorTrim trim = new ArmorTrim(registries.lookupOrThrow(Registries.TRIM_MATERIAL).getOrThrow(TrimMaterials.IRON), registries.lookupOrThrow(Registries.TRIM_PATTERN).getOrThrow(TrimPatterns.BOLT));
            Object[][] worn = {{EquipmentSlot.CHEST, Items.LEATHER_CHESTPLATE}, {EquipmentSlot.LEGS, Items.LEATHER_LEGGINGS}, {EquipmentSlot.FEET, Items.LEATHER_BOOTS}};
            for (Object[] w : worn) {
                ItemStack s = new ItemStack((net.minecraft.world.item.Item) w[1]);
                s.set(DataComponents.DYED_COLOR, new DyedItemColor(color));
                s.set(DataComponents.TRIM, trim);
                s.set(DataComponents.ATTRIBUTE_MODIFIERS, ItemAttributeModifiers.EMPTY);
                m.setItemSlot((EquipmentSlot) w[0], s);
            }
        }
        for (EquipmentSlot slot : EquipmentSlot.values()) {
            m.setDropChance(slot, 0.0F);
        }
        m.getAttribute(Attributes.MAX_HEALTH).setBaseValue(kind.health);
        m.getAttribute(Attributes.MOVEMENT_SPEED).setBaseValue(0.27);
        m.getAttribute(Attributes.FOLLOW_RANGE).setBaseValue(48);
        m.getAttribute(Attributes.ARMOR).setBaseValue(6);
        m.getAttribute(Attributes.SCALE).setBaseValue(scale);
        m.setHealth(kind.health);
        m.setCustomName(name);
        m.removeAllGoals(goal -> true);
        Fighter f = new Fighter(g, kind, planet, people, side, m, post, color);
        ALL.put(m.getUUID(), f);
        Rig.addTemp(level, m);
        level.sendParticles(net.minecraft.core.particles.ParticleTypes.END_ROD, at.x, at.y + 1, at.z, 12, 0.3, 0.8, 0.3, 0.05);
        return f;
    }

    /** A spot on the ground near here where someone can stand, or null when there's none (yet). */
    static Vec3 near(ServerLevel level, Vec3 around, double from, double to) {
        for (int i = 0; i < 16; i++) {
            double a = level.getRandom().nextDouble() * Math.PI * 2;
            double d = from + level.getRandom().nextDouble() * (to - from);
            BlockPos at = BlockPos.containing(around.x + Math.cos(a) * d, around.y, around.z + Math.sin(a) * d);
            if (!level.isPositionEntityTicking(at)) {
                continue;
            }
            int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, at.getX(), at.getZ());
            BlockPos feet = at.atY(y);
            if (y > level.getMinY() + 1 && Math.abs(y - around.y) < 16 && level.getBlockState(feet).getFluidState().isEmpty() && level.getBlockState(feet.below()).getFluidState().isEmpty()) {
                return Vec3.atBottomCenterOf(feet);
            }
        }
        return null;
    }

    /** Takes it away again: it left, and isn't dead. */
    void leave() {
        ALL.remove(this.mob.getUUID());
        if (!this.mob.isRemoved() && this.galaxy.level() != null) {
            this.galaxy.level().sendParticles(net.minecraft.core.particles.ParticleTypes.CLOUD, this.mob.getX(), this.mob.getY(1), this.mob.getZ(), 8, 0.3, 0.6, 0.3, 0.02);
        }
        this.mob.discard();
    }

    // ------------------------------------------------------------------ who's an enemy

    /** Does it fight this one? */
    boolean foe(Entity e) {
        if (e == null || e == this.mob || !e.isAlive() || e.isRemoved()) {
            return false;
        }
        Fighter f = of(e);
        if (f != null) {
            return f.galaxy == this.galaxy && (this.against(f) || f.against(this));
        }
        if (Invasion.isTrooper(e)) {
            UUID who = Invasion.sentBy(this.galaxy, e);
            return who != null && this.fights(who, null);
        }
        if (e instanceof ServerPlayer p) {
            return !p.isCreative() && !p.isSpectator() && !Vanish.is(p) && this.fights(p.getUUID(), p);
        }
        return e instanceof Enemy && this.kind != Kind.RAIDER;
    }

    private boolean against(Fighter f) {
        return switch (f.kind) {
            case RAIDER -> switch (this.kind) {
                case RAIDER -> false;
                case GUARD -> f.side.equals(this.planet.owner);
                case HELPER -> f.side.equals(this.side);
                case SOLDIER -> f.side.equals(this.side) || this.galaxy.empires.rules(this.side, this.planet); // (also on a vassal's planet)
            };
            case SOLDIER, HELPER -> this.fights(f.side, null);
            case GUARD -> false; // a guard knows itself who it shoots at
        };
    }

    /** Is this player its enemy, or (without `p`) whoever that player sent? */
    private boolean fights(UUID who, ServerPlayer p) {
        Invasion attack = this.galaxy.invasionOf(this.planet);
        boolean invades = attack != null && attack.attacker.equals(who);
        return switch (this.kind) {
            case GUARD -> this.planet.owner == null ? this.galaxy.aliens.foe(this.planet, who)
                : !who.equals(this.planet.owner) && (invades || this.feud(this.planet.owner, who) || p != null && this.galaxy.turretsShoot(this.planet, p));
            case HELPER -> invades;
            case RAIDER -> who.equals(this.side) || this.angered.contains(who);
            case SOLDIER -> {
                if (who.equals(this.side)) {
                    yield false;
                }
                if (this.galaxy.empires.rules(this.side, this.planet)) {
                    yield p != null && this.feud(this.side, who) || !who.equals(this.planet.owner) && (invades || p != null && this.galaxy.turretsShoot(this.planet, p));
                }
                yield attack != null && attack.attacker.equals(this.side) && attack.defends(who) || this.feud(this.side, who);
            }
        };
    }

    /** Does it fight whoever this player sent? */
    boolean fights(UUID who) {
        return this.fights(who, null);
    }

    /** Is it a danger for this player's planet, so their turrets shoot at it? */
    boolean attacks(UUID owner) {
        Invasion attack = this.galaxy.invasionOf(this.planet);
        return this.kind == Kind.RAIDER ? owner.equals(this.side) : this.kind == Kind.SOLDIER && !owner.equals(this.side)
            && (this.feud(this.side, owner) || attack != null && attack.attacker.equals(this.side) && owner.equals(this.planet.owner));
    }

    /** Did these two players fight just now? */
    private boolean feud(UUID a, UUID b) {
        return GRUDGES.getOrDefault(a, Map.of()).getOrDefault(b, 0) > this.galaxy.server.getTickCount();
    }

    /** Is it on this player's side: theirs, or that of someone they're friends with or in one empire with? They can't hurt each other, unless they're fighting already. */
    private boolean with(UUID who) {
        Invasion attack = this.galaxy.invasionOf(this.planet);
        boolean invades = attack != null && attack.attacker.equals(who);
        UUID owner = this.planet.owner;
        return switch (this.kind) {
            case RAIDER -> false;
            case HELPER -> who.equals(this.side) || !invades && owner != null && this.galaxy.lives(this.planet, who);
            case GUARD -> owner == null ? who.equals(this.planet.town.lord)
                : who.equals(owner) || !invades && !this.feud(owner, who) && (this.galaxy.lives(this.planet, who) || this.galaxy.empires.linked(owner, who));
            case SOLDIER -> who.equals(this.side) || !invades && !this.feud(this.side, who) && !(attack != null && attack.attacker.equals(this.side) && attack.defends(who))
                && (this.galaxy.empires.linked(this.side, who) || owner != null && this.galaxy.empires.rules(this.side, this.planet) && this.galaxy.lives(this.planet, who));
        };
    }

    /** These two fight: for 15 seconds their soldiers join in. */
    static void fought(ServerPlayer a, ServerPlayer b) {
        int until = a.level().getServer().getTickCount() + 300;
        GRUDGES.computeIfAbsent(a.getUUID(), k -> new HashMap<>()).put(b.getUUID(), until);
        GRUDGES.computeIfAbsent(b.getUUID(), k -> new HashMap<>()).put(a.getUUID(), until);
    }

    /** Its shots go past everyone it doesn't fight, and a player's (or their turret's) past everyone on their side. */
    static boolean friendly(Entity shooter, Entity target) {
        Fighter f = of(shooter);
        if (f == null) {
            Fighter t = of(target);
            Rig turret = t == null || shooter instanceof ServerPlayer ? null : Rig.of(shooter);
            UUID who = shooter instanceof ServerPlayer ? shooter.getUUID() : turret == null ? null : turret.owner();
            return t != null && who != null && t.with(who);
        }
        Rig rig = Rig.of(target);
        if (rig == null) {
            return !f.foe(target);
        }
        return !f.fightsRig(rig);
    }

    private boolean fightsRig(Rig rig) {
        if (rig.invasion != null) {
            return this.fights(rig.invasion.attacker, null);
        }
        if (rig.missile != null) { // whoever guards this planet shoots at what falls on it
            UUID by = rig.missile.attacker;
            return rig.missile.planet == this.planet.id && (this.kind == Kind.GUARD && !by.equals(this.planet.owner) || this.kind == Kind.SOLDIER && !by.equals(this.side) && this.galaxy.empires.rules(this.side, this.planet));
        }
        return rig.pilot() != null ? this.foe(rig.pilot()) : this.kind == Kind.SOLDIER && rig.type == RigType.TURRET && rig.owner() != null
            && this.galaxy.invasionOf(this.planet) != null && this.galaxy.invasionOf(this.planet).attacker.equals(this.side);
    }

    // ------------------------------------------------------------------ hurting them

    /** The player behind this: who did it themselves, or whose pet did. Null for everyone and everything else. */
    static ServerPlayer behind(DamageSource source) {
        Entity by = source.getEntity();
        return by instanceof ServerPlayer p ? p : by instanceof OwnableEntity pet && pet.getOwner() instanceof ServerPlayer p ? p : null;
    }

    /** Can this hurt it? Only what comes from someone it fights does: they don't fall, drown or burn to death, and nothing hurts them that they wouldn't shoot back at. */
    boolean mayHurt(DamageSource source) {
        if (source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) {
            return true;
        }
        Entity by = source.getEntity();
        ServerPlayer p = behind(source);
        if (p != null) {
            if (p.isCreative() || !this.with(p.getUUID())) {
                return true;
            }
            if (by == p) {
                p.sendOverlayMessage(Component.literal(this.kind == Kind.HELPER && p.getUUID().equals(this.side) ? "They're here to help you" : "They're on your side").withStyle(ChatFormatting.GRAY));
            }
            return false;
        }
        Rig turret = Rig.of(by); // one whose owner is away shoots by itself
        return turret != null ? turret.owner() != null && this.attacks(turret.owner()) : by instanceof LivingEntity && this.foe(by);
    }

    /** Someone hurt it. */
    void hurtBy(ServerPlayer p) {
        this.answer(p);
        if (this.kind == Kind.GUARD) {
            this.galaxy.aliens.wronged(p, this.planet, 3, "You hurt a guard", true);
        }
    }

    /** Whoever it fights for knows who hurt or killed it. */
    private void answer(ServerPlayer p) {
        this.angered.add(p.getUUID());
        if (this.kind == Kind.GUARD || this.kind == Kind.HELPER || this.kind == Kind.SOLDIER && this.galaxy.empires.rules(this.side, this.planet)) {
            this.galaxy.attacked(p, this.mob.position()); // the same as hurting someone who lives there
        }
        ServerPlayer lord = this.kind == Kind.SOLDIER ? this.galaxy.online(this.side) : null;
        if (lord != null && lord != p) {
            fought(lord, p);
        }
    }

    /** It's dead. Nothing drops: there's always a next one, and it would never end. */
    void fell(ServerPlayer p) {
        if (p != null) {
            this.answer(p);
        }
        ALL.remove(this.mob.getUUID());
        ServerLevel level = this.galaxy.level();
        level.sendParticles(net.minecraft.core.particles.ParticleTypes.POOF, this.mob.getX(), this.mob.getY(0.5), this.mob.getZ(), 20, 0.3, 0.6, 0.3, 0.03);
        level.playSound(null, this.mob.blockPosition(), SoundEvents.SKELETON_DEATH, SoundSource.HOSTILE, 1.0F, 0.8F);
        this.mob.discard();
        switch (this.kind) {
            case GUARD -> this.galaxy.aliens.guardFell(this, p);
            case RAIDER -> this.galaxy.aliens.raiderFell(this);
            case SOLDIER -> this.galaxy.empires.soldierFell(this);
            case HELPER -> this.galaxy.aliens.helperFell(this);
        }
    }

    // ------------------------------------------------------------------ every tick

    static void tickAll() {
        for (Fighter f : all()) {
            if (f.mob.isRemoved()) {
                ALL.remove(f.mob.getUUID()); // its chunk isn't loaded any more
            } else if (++f.age % 5 == 0) {
                f.act();
            }
        }
    }

    private void act() {
        ServerLevel level = this.galaxy.level();
        if (this.mob.isPassenger()) {
            this.mob.stopRiding();
        }
        Vec3 eye = this.mob.getEyePosition();
        Entity target = null;
        double best = Double.MAX_VALUE;
        boolean seen = false;
        for (Entity e : this.targets(level)) {
            double d = e.distanceToSqr(this.mob);
            if (d > 48 * 48 || !this.foe(e)) {
                continue;
            }
            boolean sees = d < RANGE * RANGE && Arms.clear(level, eye, aim(e), this.mob);
            d *= sees ? 1 : 6;
            if (d < best) {
                best = d;
                target = e;
                seen = sees;
            }
        }
        Vec3 aim = seen ? aim(target) : null;
        if (aim == null) {
            for (Rig rig : Rig.all()) {
                double d = rig.middle().distanceTo(eye);
                if (rig.root.level() == level && d < 60 && this.fightsRig(rig) && (d < RANGE || rig.invasion != null) && Arms.clear(level, eye, rig.middle(), this.mob)) {
                    aim = rig.middle();
                }
            }
        }
        this.mob.setAggressive(aim != null);
        if (aim != null) {
            this.mob.getLookControl().setLookAt(aim.x, aim.y, aim.z, 60, 60);
            if (aim.distanceTo(eye) < 13) {
                this.mob.getNavigation().stop();
            }
            if ((this.age / 5 + this.mob.getId()) % 5 == 0) {
                Vec3 dir = Arms.spread(aim.subtract(eye).normalize(), 0.045, level.getRandom());
                Arms.shoot(level, this.mob, eye, eye.add(dir.scale(0.9)).add(0, -0.25, 0), dir, 62, this.kind.damage, this.color);
                level.playSound(null, eye.x, eye.y, eye.z, SoundEvents.FIREWORK_ROCKET_BLAST, SoundSource.HOSTILE, 1.0F, 1.9F);
                this.mob.swing(InteractionHand.MAIN_HAND);
            }
        }
        double away = this.mob.position().distanceTo(this.post);
        if (away > (this.follows ? 26 : this.leash + 24) || this.mob.getY() < Planet.CENTER_Y - this.planet.radius - 8) {
            Vec3 back = near(level, this.post, 1.5, 5);
            if (back != null) {
                this.mob.getNavigation().stop();
                this.mob.teleportTo(back.x, back.y, back.z);
                this.mob.resetFallDistance();
            }
            return;
        }
        if (this.age % 20 != 0 || aim != null && aim.distanceTo(eye) < 14) {
            return;
        }
        if (target != null && target.position().distanceTo(this.post) < this.leash) {
            this.mob.getNavigation().moveTo(target.getX(), target.getY(), target.getZ(), 1.1);
        } else if (away > (this.follows ? 5 : this.kind == Kind.GUARD ? 2 : 8)) {
            this.mob.getNavigation().moveTo(this.post.x, this.post.y, this.post.z, away > 12 ? 1.25 : 1);
        } else if (!this.follows && this.kind != Kind.GUARD && this.mob.getNavigation().isDone() && this.age % 100 == 0) {
            this.mob.getNavigation().moveTo(this.post.x + level.getRandom().nextGaussian() * 4, this.post.y, this.post.z + level.getRandom().nextGaussian() * 4, 0.8);
        }
    }

    private static Vec3 aim(Entity e) {
        return new Vec3(e.getX(), e.getY(0.75), e.getZ());
    }

    /** Everyone around who could be an enemy. */
    private List<Entity> targets(ServerLevel level) {
        List<Entity> all = new ArrayList<>();
        for (ServerPlayer p : this.galaxy.players()) {
            if (this.planet.contains(p.position())) {
                all.add(p);
            }
        }
        ALL.values().forEach(f -> {
            if (f.planet == this.planet) {
                all.add(f.mob);
            }
        });
        Invasion attack = this.galaxy.invasionOf(this.planet);
        if (attack != null) {
            all.addAll(attack.troops());
        }
        if (this.kind != Kind.RAIDER && this.age % 20 == 0) {
            this.monsters = level.getEntitiesOfClass(Mob.class, AABB.ofSize(this.mob.position(), 32, 16, 32), e -> e instanceof Enemy && of(e) == null && !Invasion.isTrooper(e));
        }
        all.addAll(this.monsters); // (it only shoots at who's still alive and there)
        return all;
    }
}
