package dev.stone.solsmod.galaxy;

import dev.stone.solsmod.sub.Vanish;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Display;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Shooting: guns that hit at once, and the rockets, shells, bombs and grenades that fly there. */
final class Arms {
    static final int RED = 0xFF3030;
    static final int YELLOW = 0xFFE070;
    static final int CYAN = 0x40F0FF;
    static final int GREEN = 0x50FF60;

    private record Gun(int pause, float damage, double range, double spread, int shots, int color, boolean ammo, SoundEvent sound, float pitch) {
    }

    private static final Map<Gear, Gun> GUNS = Map.of(
        Gear.PISTOL, new Gun(7, 5, 48, 0.012, 1, YELLOW, true, SoundEvents.FIREWORK_ROCKET_BLAST, 1.5F),
        Gear.RIFLE, new Gun(3, 4, 72, 0.02, 1, YELLOW, true, SoundEvents.FIREWORK_ROCKET_BLAST, 1.1F),
        Gear.SHOTGUN, new Gun(18, 3, 22, 0.085, 7, YELLOW, true, SoundEvents.FIREWORK_ROCKET_LARGE_BLAST, 0.8F),
        Gear.SNIPER, new Gun(32, 17, 160, 0.0, 1, YELLOW, true, SoundEvents.FIREWORK_ROCKET_LARGE_BLAST, 0.6F),
        Gear.RAILGUN, new Gun(60, 40, 200, 0.0, 1, CYAN, false, SoundEvents.WARDEN_SONIC_BOOM, 1.8F),
        Gear.PLASMA, new Gun(3, 6, 90, 0.012, 1, CYAN, false, SoundEvents.SHULKER_SHOOT, 1.8F));

    /** When each player's gun can shoot again (server ticks), and how hot their plasma rifle is. */
    private static final Map<UUID, Integer> READY = new HashMap<>();
    private static final Map<UUID, float[]> HEAT = new HashMap<>();
    private static final List<Shot> FLYING = new ArrayList<>();
    private static boolean exploding;

    /** One of our own explosions is going off right now: those hurt vehicles themselves, not through who sits in them. */
    static boolean exploding() {
        return exploding;
    }

    /** Runs one of our own explosions that isn't one of the game's. */
    static void whileExploding(Runnable what) {
        boolean was = exploding;
        exploding = true;
        try {
            what.run();
        } finally {
            exploding = was;
        }
    }

    /** Is this spot inside a new planet's shield, which this shooter can't hurt anything in? */
    private static boolean shielded(ServerLevel level, Entity by, Vec3 at) {
        Galaxy g = Galaxy.of(level);
        Planet planet = g == null ? null : g.planetAt(at);
        return planet != null && g.shielded(planet) && by instanceof ServerPlayer p && !g.welcome(planet, p);
    }

    /** A Shield Generator stops everything a stranger blows up on its planet. Bullets still get through, so it can be shot down. */
    static boolean underGenerator(ServerLevel level, Entity by, Vec3 at) {
        Galaxy g = Galaxy.of(level);
        Planet planet = g == null ? null : g.planetAt(at);
        return planet != null && planet.generator != null && by instanceof ServerPlayer p && !g.welcome(planet, p);
    }

    static boolean isGun(Gear g) {
        return GUNS.containsKey(g) || g == Gear.LAUNCHER;
    }

    static void clear() {
        READY.clear();
        HEAT.clear();
        FLYING.clear();
    }

    static void forget(UUID id) {
        READY.remove(id);
        HEAT.remove(id);
    }

    private static boolean ready(ServerPlayer p) {
        return p.level().getServer().getTickCount() >= READY.getOrDefault(p.getUUID(), 0);
    }

    private static void wait(ServerPlayer p, int ticks) {
        READY.put(p.getUUID(), p.level().getServer().getTickCount() + ticks);
    }

    /** Takes one of these from the inventory (creative players don't need any). */
    private static boolean use(ServerPlayer p, Gear what) {
        if (p.isCreative()) {
            return true;
        }
        for (int i = 0; i < Inventory.INVENTORY_SIZE; i++) {
            ItemStack s = p.getInventory().getItem(i);
            if (Gear.of(s) == what) {
                s.shrink(1);
                return true;
            }
        }
        ItemStack off = p.getOffhandItem();
        if (Gear.of(off) == what) {
            off.shrink(1);
            return true;
        }
        p.sendOverlayMessage(Component.literal(what == Gear.AMMO ? "Out of ammo: build more in /galaxy" : "Out of rockets: build more in /galaxy").withStyle(ChatFormatting.RED));
        p.level().playSound(null, p.blockPosition(), SoundEvents.DISPENSER_FAIL, SoundSource.PLAYERS, 0.6F, 1.6F);
        wait(p, 10);
        return false;
    }

    /** Right-click with a gun or grenade in the hand. */
    static void trigger(ServerPlayer p, Gear g, ItemStack held) {
        if (!ready(p) || p.isSpectator()) {
            return;
        }
        ServerLevel level = p.level();
        Vec3 eye = p.getEyePosition();
        Vec3 look = p.getLookAngle();
        if (g == Gear.LAUNCHER) {
            if (use(p, Gear.ROCKET)) {
                wait(p, 25);
                p.getCooldowns().addCooldown(held, 25);
                launch(level, p, Kind.ROCKET, eye.add(look.scale(1.2)), look.scale(2.2));
                level.playSound(null, eye.x, eye.y, eye.z, SoundEvents.FIREWORK_ROCKET_LAUNCH, SoundSource.PLAYERS, 1.6F, 0.7F);
            }
            return;
        }
        if (g == Gear.GRENADE) {
            wait(p, 10);
            held.consume(1, p);
            launch(level, p, Kind.GRENADE, eye.add(look.scale(0.6)), look.scale(1.0).add(0, 0.18, 0));
            level.playSound(null, eye.x, eye.y, eye.z, SoundEvents.SNOWBALL_THROW, SoundSource.PLAYERS, 1.0F, 0.7F);
            return;
        }
        Gun gun = GUNS.get(g);
        if (!gun.ammo() && !cool(p) || gun.ammo() && !use(p, Gear.AMMO)) {
            return;
        }
        wait(p, gun.pause());
        if (gun.pause() >= 15) {
            p.getCooldowns().addCooldown(held, gun.pause());
        }
        double yaw = Math.toRadians(p.getYRot());
        Vec3 muzzle = eye.add(look.scale(0.9)).add(-Math.cos(yaw) * 0.25, -0.2, -Math.sin(yaw) * 0.25);
        for (int i = 0; i < gun.shots(); i++) {
            shoot(level, p, eye, muzzle, spread(look, gun.spread(), level.getRandom()), gun.range(), gun.damage(), gun.color());
        }
        level.playSound(null, eye.x, eye.y, eye.z, gun.sound(), SoundSource.PLAYERS, 1.4F, gun.pitch());
    }

    /** Plasma rifles overheat after about 25 shots in a row and then need 3 seconds. */
    private static boolean cool(ServerPlayer p) {
        int now = p.level().getServer().getTickCount();
        float[] heat = HEAT.computeIfAbsent(p.getUUID(), k -> new float[] {0, now});
        heat[0] = Math.max(0, heat[0] - (now - heat[1]) * 1.6F) + 9;
        heat[1] = now;
        if (heat[0] >= 100) {
            heat[0] = 0;
            wait(p, 60);
            p.sendOverlayMessage(Component.literal("Overheated").withStyle(ChatFormatting.RED));
            p.level().playSound(null, p.blockPosition(), SoundEvents.LAVA_EXTINGUISH, SoundSource.PLAYERS, 1.0F, 1.2F);
            return false;
        }
        return true;
    }

    static Vec3 spread(Vec3 dir, double by, RandomSource r) {
        return by == 0 ? dir : dir.add(r.nextGaussian() * by, r.nextGaussian() * by, r.nextGaussian() * by).normalize();
    }

    private static DamageSource source(ServerLevel level, Entity by) {
        return by instanceof Player p ? level.damageSources().playerAttack(p) : by instanceof LivingEntity mob ? level.damageSources().mobAttack(mob) : level.damageSources().generic();
    }

    /** How far a shot gets before it leaves the loaded world (looking further would make the server load it, and wait for it). */
    static Vec3 reach(ServerLevel level, Vec3 from, Vec3 dir, double range) {
        for (double d = 0; d < range; d += 4) {
            Vec3 at = from.add(dir.scale(d));
            if (!level.hasChunk((int) Math.floor(at.x) >> 4, (int) Math.floor(at.z) >> 4)) {
                return from.add(dir.scale(Math.max(0, d - 4)));
            }
        }
        return from.add(dir.scale(range));
    }

    /** Nothing solid between the two spots? */
    static boolean clear(ServerLevel level, Vec3 from, Vec3 to, Entity who) {
        return level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, who)).getType() == HitResult.Type.MISS;
    }

    /** A shot that hits the first thing in its way at once, drawn as a line of light from the muzzle. */
    static void shoot(ServerLevel level, Entity by, Vec3 from, Vec3 muzzle, Vec3 dir, double range, float damage, int color) {
        shoot(level, by, Rig.under(by) != null ? Rig.under(by) : Rig.of(by), from, muzzle, dir, range, damage, color);
    }

    /** `own` is the vehicle or machine it's shot from (or null): its own box is never in the way. */
    static void shoot(ServerLevel level, Entity by, Rig own, Vec3 from, Vec3 muzzle, Vec3 dir, double range, float damage, int color) {
        Vec3 far = reach(level, from, dir, range);
        BlockHitResult block = level.clip(new ClipContext(from, far, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, by));
        Vec3 end = block.getType() == HitResult.Type.MISS ? far : block.getLocation();
        Entity hit = null;
        double best = from.distanceToSqr(end);
        Entity ride = by.getRootVehicle();
        for (Entity e : level.getEntities(by, new AABB(from, end).inflate(1.0), x -> x.isPickable() && x.isAlive() && !x.isSpectator() && !Vanish.is(x))) {
            if (e.getRootVehicle() == ride || Invasion.friendly(by, e) || Fighter.friendly(by, e) || Guard.friendly(by, e) || own != null && (Rig.of(e) == own || Rig.under(e) == own)) {
                continue;
            }
            AABB box = e.getBoundingBox().inflate(0.12);
            Vec3 at = box.contains(from) ? from : box.clip(from, end).orElse(null);
            if (at != null && from.distanceToSqr(at) < best) {
                best = from.distanceToSqr(at);
                hit = e;
                end = at;
            }
        }
        Vessel.Hit ship = Vessels.hit(level, from, end);
        if (ship != null) {
            hit = null;
            end = ship.at();
        }
        DustParticleOptions dust = new DustParticleOptions(color, 0.8F);
        double length = Math.min(muzzle.distanceTo(end), 100);
        Vec3 line = end.subtract(muzzle).normalize();
        for (ServerPlayer seer : level.players()) {
            if (Math.min(seer.distanceToSqr(muzzle), seer.distanceToSqr(end)) > 100 * 100) {
                continue;
            }
            for (double d = 0.5; d < length; d += length > 40 ? 3.0 : 1.5) {
                Vec3 at = muzzle.add(line.scale(d));
                level.sendParticles(seer, dust, true, false, at.x, at.y, at.z, 1, 0, 0, 0, 0);
            }
        }
        level.sendParticles(ParticleTypes.ELECTRIC_SPARK, end.x, end.y, end.z, 3, 0.05, 0.05, 0.05, 0.1);
        if (ship != null) {
            ship.vessel().hurt(ship.part(), by, damage);
        } else if (hit == null && block.getType() != HitResult.Type.MISS) {
            Vessels.hitBlock(level, block.getBlockPos(), by, damage);
        }
        if (hit != null && !shielded(level, by, end)) {
            hurt(level, by, hit, hit instanceof LivingEntity l && end.y > l.getEyeY() - 0.22 ? damage * 1.5F : damage);
        }
    }

    static void hurt(ServerLevel level, Entity by, Entity hit, float damage) {
        Rig rig = Rig.of(hit);
        if (rig != null) {
            rig.hurt(rig.invasion != null && Fighter.of(by) != null ? 1 : damage, by); // guards alone take a while for a beacon, so an attacker has time to beat them
            return;
        }
        hit.invulnerableTime = 0; // every bullet counts, not only the first of each half second
        DamageSource source = source(level, by);
        if (source.getEntity() == null && Fighter.of(hit) != null) {
            source = new DamageSource(source.typeHolder(), by); // a turret whose owner is away: soldiers look at who shoots them
        }
        hit.hurtServer(level, source, damage);
        hit.invulnerableTime = 0;
    }

    // ------------------------------------------------------------------ things that fly there

    enum Kind {
        ROCKET(Models.rocket(), 0.0, 100, 3.0F, true), SHELL(Models.rocket(), 0.015, 120, 3.4F, true), BOMB(Models.bomb(), 0.05, 400, 4.0F, true),
        GRENADE(Models.grenade(), 0.05, 40, 2.6F, true);

        final List<Models.Part> model;
        final double gravity;
        final int life;
        final float power;
        final boolean breaks;

        Kind(List<Models.Part> model, double gravity, int life, float power, boolean breaks) {
            this.model = model;
            this.gravity = gravity;
            this.life = life;
            this.power = power;
            this.breaks = breaks;
        }
    }

    private static final class Shot {
        ServerLevel level;
        Entity by;
        Kind kind;
        Vec3 pos;
        Vec3 speed;
        int age;
        Display root;
    }

    static void launch(ServerLevel level, Entity by, Kind kind, Vec3 from, Vec3 speed) {
        Shot s = new Shot();
        s.level = level;
        s.by = by;
        s.kind = kind;
        s.pos = from;
        s.speed = speed;
        s.root = prop(level, kind.model, from, 2.0F, 2);
        point(s.root, speed);
        FLYING.add(s);
    }

    /** A model that's only there for the looks: one entity to move, with the parts riding on it. */
    static Display prop(ServerLevel level, List<Models.Part> model, Vec3 at, float range, int glide) {
        Display.ItemDisplay root = EntityTypes.ITEM_DISPLAY.create(level, EntitySpawnReason.COMMAND);
        root.snapTo(at.x, at.y, at.z, 0, 0);
        root.setPosRotInterpolationDuration(glide);
        Rig.addTemp(level, root);
        for (Models.Part p : model) {
            Display.BlockDisplay d = Models.display(level, p, 0, range);
            d.snapTo(at.x, at.y, at.z, 0, 0);
            d.setPosRotInterpolationDuration(glide);
            Rig.addTemp(level, d);
            d.startRiding(root, true, false);
        }
        return root;
    }

    static void removeProp(Entity root) {
        for (Entity e : List.copyOf(root.getPassengers())) {
            e.discard();
        }
        root.discard();
    }

    static void turnProp(Entity root, float yaw, float pitch) {
        root.setYRot(yaw);
        root.setXRot(pitch);
        root.getPassengers().forEach(e -> {
            e.setYRot(yaw);
            e.setXRot(pitch);
        });
    }

    private static void point(Entity root, Vec3 way) {
        turnProp(root, (float) Math.toDegrees(Math.atan2(-way.x, way.z)), (float) -Math.toDegrees(Math.atan2(way.y, way.horizontalDistance())));
    }

    static void tickAll() {
        for (Shot s : List.copyOf(FLYING)) {
            if (s.root.isRemoved() || !tick(s)) {
                FLYING.remove(s);
                removeProp(s.root);
            }
        }
    }

    /** False when it's over. */
    private static boolean tick(Shot s) {
        s.age++;
        if (!s.level.isPositionEntityTicking(BlockPos.containing(s.pos))) {
            return false; // flew out of what's loaded
        }
        Vec3 to = s.pos.add(s.speed);
        BlockHitResult block = s.level.clip(new ClipContext(s.pos, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, s.root));
        Vec3 end = block.getType() == HitResult.Type.MISS ? null : block.getLocation();
        if (s.kind == Kind.GRENADE) {
            if (end != null) {
                // bounces and rolls until it goes off
                Vec3 n = block.getDirection().getUnitVec3();
                s.speed = s.speed.subtract(n.scale(2 * s.speed.dot(n))).scale(0.42);
                to = end.add(n.scale(0.13));
            }
            if (s.age >= s.kind.life) {
                explode(s.level, s.by, to, s.kind.power, s.kind.breaks);
                return false;
            }
        } else {
            Rig own = s.by == null ? null : Rig.under(s.by);
            for (Entity e : s.level.getEntities(s.root, new AABB(s.pos, end != null ? end : to).inflate(0.4), x -> x.isPickable() && x.isAlive() && !x.isSpectator() && !Vanish.is(x) && x != s.by)) {
                if (own != null && (Rig.of(e) == own || Rig.under(e) == own)) {
                    continue;
                }
                Vec3 at = e.getBoundingBox().inflate(0.3).clip(s.pos, to).orElse(null);
                if (at != null && (end == null || s.pos.distanceToSqr(at) < s.pos.distanceToSqr(end))) {
                    end = at;
                }
            }
            Vessel.Hit ship = Vessels.hit(s.level, s.pos, end != null ? end : to);
            if (ship != null) {
                end = ship.at();
            }
            if (end != null || s.age >= s.kind.life) {
                Vec3 at = end == null ? to : end.subtract(s.speed.normalize().scale(0.2));
                explode(s.level, s.by, at, s.kind.power, s.kind.breaks);
                return false;
            }
            s.level.sendParticles(ParticleTypes.SMOKE, true, false, s.pos.x, s.pos.y, s.pos.z, 2, 0.05, 0.05, 0.05, 0.01);
        }
        s.pos = to;
        s.speed = s.speed.add(0, -s.kind.gravity, 0);
        s.root.setPos(to.x, to.y, to.z);
        if (s.kind != Kind.GRENADE) {
            point(s.root, s.speed);
        }
        return true;
    }

    /** An explosion that also hurts vehicles and machines. */
    static void explode(ServerLevel level, Entity by, Vec3 at, float power, boolean breaks) {
        if (shielded(level, by, at) || underGenerator(level, by, at)) {
            level.sendParticles(ParticleTypes.END_ROD, at.x, at.y, at.z, 30, 0.3, 0.3, 0.3, 0.2);
            return;
        }
        Galaxy galaxy = Galaxy.of(level);
        if (galaxy != null && by instanceof ServerPlayer p) {
            galaxy.attacked(p, at);
            galaxy.aliens.blewUp(p, at);
        }
        LivingEntity who = by instanceof LivingEntity l ? l : null;
        breaks &= !Vessels.zone(level, at); // the rooms of ships stay whole
        boolean was = exploding;
        exploding = true;
        try {
            level.explode(who, level.damageSources().explosion(who, who), null, at.x, at.y, at.z, power, false, breaks && galaxy == Galaxy.around(level) ? Level.ExplosionInteraction.TNT : Level.ExplosionInteraction.NONE);
        } finally {
            exploding = was;
        }
        Vessels.explosion(level, by, at, power);
        double reach = power * 2;
        for (Rig rig : Rig.all()) {
            if (rig.root.level() != level) {
                continue;
            }
            double d = Math.sqrt(rig.bounds(rig.position()).distanceToSqr(at));
            if (d < reach) {
                rig.hurt((float) ((1 - d / reach) * power * 14), by);
            }
        }
    }

    private Arms() {
    }
}
