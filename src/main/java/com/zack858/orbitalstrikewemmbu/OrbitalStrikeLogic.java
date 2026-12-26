package com.zack858.orbitalstrikewemmbu;

import dev.stone.solsmod.pearl.PearlDrop;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.Set;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.BlockPos.MutableBlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.DifficultyInstance;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.animal.wolf.Wolf;
import net.minecraft.world.entity.item.PrimedTnt;
import net.minecraft.world.entity.projectile.arrow.Arrow;
import net.minecraft.world.entity.projectile.hurtingprojectile.WitherSkull;
import net.minecraft.world.entity.vehicle.minecart.MinecartTNT;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap.Types;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.HitResult.Type;

public class OrbitalStrikeLogic {
    private static final Random random = new Random();
    public static final int MINECART_NUKE_RINGS = 4;
    public static final String DRILL_TAG = "solsmod_drill";
    public static final String CRATER_TAG = "solsmod_crater";
    public static final int DRILL_DEPTH = 5;
    public static final String SOFT_LAND_TAG = "solsmod_soft_land:";
    private static final double MOB_DROP_HEIGHT = 100.0;
    private static final double MOB_SPACING = 1.7;

    public static void summonNuke(Level world, int centerX, int centerY, int centerZ, int numRings) {
        int baseFuse = 80;
        double gravity = -0.03;
        double velocityMultiplier = 1.4;
        int[] baseRadii = new int[]{12, 22, 32, 42, 52, 62, 72, 82, 92, 102};
        int[] radii = numRings <= baseRadii.length ? Arrays.copyOf(baseRadii, numRings) : new int[numRings];
        if (numRings > baseRadii.length) {
            System.arraycopy(baseRadii, 0, radii, 0, baseRadii.length);

            for (int i = baseRadii.length; i < numRings; i++) {
                radii[i] = 98 + (i - baseRadii.length + 1) * 10;
            }
        }

        PrimedTnt centerTnt = new PrimedTnt(world, centerX + 0.5, centerY, centerZ + 0.5, null);
        centerTnt.setFuse(baseFuse);
        centerTnt.setDeltaMovement(0.0, gravity, 0.0);
        world.addFreshEntity(centerTnt);

        for (int ringIndex = 0; ringIndex < radii.length; ringIndex++) {
            int r = radii[ringIndex];
            int tntsPerRing;
            if (ringIndex == 0) {
                tntsPerRing = 84;
            } else if (ringIndex == 1) {
                tntsPerRing = 50;
            } else if (ringIndex >= 2 && ringIndex <= 5) {
                tntsPerRing = 70;
            } else if (ringIndex == 6) {
                tntsPerRing = 90;
            } else {
                tntsPerRing = Math.min(100, Math.round(r * 2 - ringIndex * 1.2F));
            }

            int fuse = baseFuse;

            for (int i = 0; i < tntsPerRing; i++) {
                double angle = Math.random() * 2.0 * Math.PI;
                double dx = Math.cos(angle);
                double dz = Math.sin(angle);
                double vx = dx * ((double)r / fuse) * velocityMultiplier;
                double vz = dz * ((double)r / fuse) * velocityMultiplier;
                PrimedTnt tnt = new PrimedTnt(world, centerX + 0.5, centerY, centerZ + 0.5, null);
                tnt.setFuse(fuse);
                tnt.setDeltaMovement(vx, gravity, vz);
                world.addFreshEntity(tnt);
            }
        }
    }

    public static void summonMinecartNuke(Level world, int centerX, int groundY, int centerZ, int rings) {
        int top = world.getMaxY() - 2;
        double baseY = Math.min(top - 12, groundY + 60);
        List<double[]> spots = new ArrayList<>();
        spots.add(new double[]{0.0, 0.0});

        for (int ring = 1; ring <= rings; ring++) {
            double r = ring * 4.0;
            int count = ring * 8;
            double offset = random.nextDouble() * Math.PI * 2.0;

            for (int i = 0; i < count; i++) {
                double a = offset + i * Math.PI * 2.0 / count;
                spots.add(new double[]{Math.cos(a) * r, Math.sin(a) * r});
            }
        }

        for (double[] s : spots) {
            MinecartTNT cart = EntityTypes.TNT_MINECART.create(world, EntitySpawnReason.COMMAND);
            if (cart != null) {
                double y = baseY + random.nextDouble() * 12.0;
                cart.snapTo(centerX + 0.5 + s[0], y, centerZ + 0.5 + s[1], random.nextFloat() * 360.0F, 0.0F);
                cart.setDeltaMovement(0.0, -0.5, 0.0);
                world.addFreshEntity(cart);
            }
        }
    }

    public static void summonWitherNuke(Level world, int centerX, int groundY, int centerZ, int size) {
        summonWitherNuke(world, centerX, groundY, centerZ, size, new Vec3(0.0, -1.0, 0.0));
    }

    public static void summonWitherNuke(Level world, int centerX, int groundY, int centerZ, int size, Vec3 travel) {
        int skulls = Math.min(4000, Math.max(1, size) * 200);
        double r0 = Math.max(3.0, 8.0 * Math.sqrt(Math.max(1, size) / 10.0));
        double grow = 4.0;
        double ticks = 50.0;
        double fall = 55.0;
        Vec3 d = travel.normalize();
        Vec3 back = d.scale(-1.0);
        Vec3 side1 = Math.abs(d.y) > 0.99 ? new Vec3(1.0, 0.0, 0.0) : d.cross(new Vec3(0.0, 1.0, 0.0)).normalize();
        Vec3 side2 = d.cross(side1).normalize();
        Vec3 target = new Vec3(centerX + 0.5, groundY, centerZ + 0.5);
        double startDist = fall + r0;
        if (d.y < -0.99) {
            startDist = Math.min(startDist, world.getMaxY() - r0 * 0.5 - 2.0 - groundY);
        }

        Vec3 startCenter = target.add(back.scale(startDist));
        Vec3 endCenter = target.add(back.scale(r0 * grow));
        WitherCannon.keepLoaded((ServerLevel)world, centerX, centerZ, r0 * grow * 2.2, 440);
        WitherCannon.keepLoaded((ServerLevel)world, (int)startCenter.x, (int)startCenter.z, r0 + 4.0, 440);

        for (int i = 0; i < skulls; i++) {
            double rr = random.nextDouble() < 0.6 ? r0 : r0 * Math.cbrt(random.nextDouble());
            double h = rr * (-1.0 + random.nextDouble() * 1.5);
            double ring = Math.sqrt(Math.max(0.0, rr * rr - h * h)) + (random.nextDouble() - 0.5) * 0.8;
            double angle = random.nextDouble() * Math.PI * 2.0;
            Vec3 offset = side1.scale(Math.cos(angle) * ring).add(side2.scale(Math.sin(angle) * ring)).add(back.scale(h));
            Vec3 start = startCenter.add(offset);
            Vec3 velocity = endCenter.subtract(startCenter).add(offset.scale(grow - 1.0)).scale(1.0 / ticks);
            spawnWitherSkull(world, start, velocity);
        }
    }

    public static void summonWitherStab(Level world, int centerX, int groundY, int centerZ) {
        boolean crater = "crater".equals(OrbitalStrikeWemmbuMod.getConfig().getWitherStabMode());
        double speed = crater ? 1.5 : 5.0;
        double spacing = 3.0;
        double startY = groundY + 30.0;
        if (crater) {
            WitherCannon.keepLoaded((ServerLevel)world, centerX, centerZ, 8.0, 200);
            spawnWitherSkull(world, new Vec3(centerX + 0.5, startY, centerZ + 0.5), new Vec3(0.0, -speed, 0.0), "solsmod_crater");
        } else {
            List<int[]> laneList = new ArrayList<>();

            for (int dx = -2; dx <= 2; dx++) {
                for (int dz = -2; dz <= 2; dz++) {
                    if (dx * dx + dz * dz <= 5) {
                        laneList.add(new int[]{dx, dz});
                    }
                }
            }

            int[][] lanes = laneList.toArray(new int[0][]);
            int[] counts = new int[lanes.length];
            int most = 0;

            for (int l = 0; l < lanes.length; l++) {
                int solid = skullsToBedrock(world, centerX + lanes[l][0], (int)startY, centerZ + lanes[l][1]);
                counts[l] = (solid + 5 - 1) / 5 + 1;
                most = Math.max(most, counts[l]);
            }

            WitherCannon.keepLoaded((ServerLevel)world, centerX, centerZ, 8.0, (int)((most * spacing + startY - world.getMinY()) / speed) + 140);

            for (int l = 0; l < lanes.length; l++) {
                for (int i = 0; i < counts[l]; i++) {
                    Vec3 start = new Vec3(centerX + 0.5 + lanes[l][0], startY + i * spacing, centerZ + 0.5 + lanes[l][1]);
                    spawnWitherSkull(world, start, new Vec3(0.0, -speed, 0.0), "solsmod_drill");
                }
            }
        }
    }

    public static int skullsToBedrock(Level world, int x, int fromY, int z) {
        int count = 0;
        MutableBlockPos pos = new MutableBlockPos();

        for (int y = Math.min(fromY, world.getMaxY()); y >= world.getMinY(); y--) {
            pos.set(x, y, z);
            BlockState state = world.getBlockState(pos);
            if (state.getDestroySpeed(world, pos) < 0.0F) {
                break;
            }

            if (!state.getCollisionShape(world, pos).isEmpty()) {
                count++;
            }
        }

        return count;
    }

    private static void spawnWitherSkull(Level world, Vec3 pos, Vec3 velocity) {
        spawnWitherSkull(world, pos, velocity, null);
    }

    private static void spawnWitherSkull(Level world, Vec3 pos, Vec3 velocity, String tag) {
        WitherSkull skull = new WitherSkull(EntityTypes.WITHER_SKULL, world);
        skull.setPos(pos.x, pos.y, pos.z);
        skull.setDangerous(true);
        skull.setDeltaMovement(velocity);
        skull.accelerationPower = 0.0;
        skull.setNoGravity(true);
        if (tag != null) {
            skull.addTag(tag);
        }

        if (world instanceof ServerLevel sl) {
            WitherCannon.track(skull, sl.getServer().getTickCount());
            if (!world.addFreshEntity(skull)) {
                WitherCannon.untrack(skull);
            }
        }
    }

    public static void summonStab(Level world, int centerX, int centerZ, int groundY) {
        int minY = world.getMinY();
        int maxY = minY + world.getHeight() - 1;

        for (int y = maxY; y >= minY; y--) {
            BlockPos pos = new BlockPos(centerX, y, centerZ);
            if (!world.getBlockState(pos).isAir()) {
                for (int i = 0; i < 2; i++) {
                    PrimedTnt tnt = new PrimedTnt(world, centerX + 0.5, y, centerZ + 0.5, null);
                    tnt.setFuse(0);
                    world.addFreshEntity(tnt);
                }
            }
        }
    }

    public static void summonWolves(ServerPlayer player, int amount) {
        ServerLevel world = player.level();
        double playerX = player.getX();
        double playerY = player.getY();
        double playerZ = player.getZ();

        for (int i = 0; i < amount; i++) {
            Wolf wolf = new Wolf(EntityTypes.WOLF, world);
            wolf.setPos(playerX, playerY, playerZ);
            wolf.setOwner(player);
            wolf.setTame(true, true);
            wolf.addTag(dev.stone.solsmod.FoxCannon.WOLF_TAG);
            ItemStack wolfArmor = new ItemStack(Items.WOLF_ARMOR);
            wolf.setItemSlot(EquipmentSlot.BODY, wolfArmor);
            wolf.addEffect(new MobEffectInstance(MobEffects.SPEED, 3600, 1, false, true));
            wolf.addEffect(new MobEffectInstance(MobEffects.STRENGTH, 3600, 1, false, true));
            wolf.addEffect(new MobEffectInstance(MobEffects.FIRE_RESISTANCE, 9600, 0, false, true));
            double angle = Math.random() * 2.0 * Math.PI;
            double pitch = (Math.random() - 0.5) * Math.PI * 0.5;
            double horizontalSpeed = 0.8;
            double vx = Math.cos(angle) * Math.cos(pitch) * horizontalSpeed;
            double vy = Math.sin(pitch) * 0.6 + 0.3;
            double vz = Math.sin(angle) * Math.cos(pitch) * horizontalSpeed;
            wolf.setDeltaMovement(vx, vy, vz);
            world.addFreshEntity(wolf);
        }
    }

    public static void summonMobs(ServerPlayer player, String mobType, int amount) {
        summonMobsAt(player, mobType, amount, null);
    }

    public static void summonMobsAt(ServerPlayer player, String mobType, int amount, BlockPos at) {
        ServerLevel world = player.level();
        Identifier id = Identifier.tryParse(mobType);
        EntityType<?> type = id == null ? null : BuiltInRegistries.ENTITY_TYPE.getOptional(id).orElse(null);
        if (type != null) {
            HitResult hit = player.pick(1000.0, 1.0F, false);
            boolean aimed = at != null || hit instanceof BlockHitResult && hit.getType() == Type.BLOCK;
            BlockPos target = at != null ? at : (aimed ? ((BlockHitResult)hit).getBlockPos() : player.blockPosition());
            double cx = target.getX() + 0.5;
            double cz = target.getZ() + 0.5;
            Vec3 start = new Vec3(cx, Math.min(target.getY() + 1 + MOB_DROP_HEIGHT, world.getMaxY() - 3.0), cz);
            // under a roof (the nether) they come from below it, and land on the floor there, not on top of it
            boolean roofed = aimed && PearlDrop.underRoof(world, target.getY() + 1);
            if (roofed) {
                start = new Vec3(cx, PearlDrop.freeAbove(world, new Vec3(cx, target.getY() + 1, cz), start.y), cz);
            }

            double radius = MOB_SPACING * Math.sqrt(amount);
            if (aimed) {
                WitherCannon.keepLoaded(world, target.getX(), target.getZ(), radius + 8.0, 300);
            }

            DifficultyInstance difficulty = world.getCurrentDifficultyAt(target);
            long until = world.getGameTime() + 400L;

            for (int i = 0; i < amount; i++) {
                Entity e = type.create(world, EntitySpawnReason.MOB_SUMMONED);
                if (e == null) {
                    if (i == 0) {
                        player.sendOverlayMessage(Component.literal("Hostile mobs can't spawn on Peaceful").withStyle(ChatFormatting.RED));
                    }

                    return;
                }

                if (!aimed) {
                    e.setPos(player.getX(), player.getY(), player.getZ());
                    double angle = Math.random() * 2.0 * Math.PI;
                    double pitch = (Math.random() - 0.5) * Math.PI * 0.5;
                    e.setDeltaMovement(Math.cos(angle) * Math.cos(pitch) * 0.8, Math.sin(pitch) * 0.6 + 0.3, Math.sin(angle) * Math.cos(pitch) * 0.8);
                } else {
                    // Launch from a rounded shell like the Wither Cannon, expanding 2.5x
                    // instead of 4x. Keep the evenly spaced landing points and a lone mob centered.
                    double r = amount == 1 ? 0.0 : MOB_SPACING * Math.sqrt(i + 0.5);
                    double a = i * 2.399963;
                    double dx = r * Math.cos(a);
                    double dz = r * Math.sin(a);
                    double tx = cx + dx;
                    double tz = cz + dz;
                    double depth = amount == 1 ? 0.0 : Math.sqrt(radius * radius - r * r) / 2.5;
                    double launchY = start.y - Math.min(depth, Math.max(0.0, start.y - target.getY() - 3.0));
                    double launchX = cx + dx / 2.5;
                    double launchZ = cz + dz / 2.5;
                    double ground;
                    if (roofed) {
                        Vec3 floor = PearlDrop.spot(world, tx, tz, cx, cz, target.getY() + 1);
                        if (floor != null) {
                            tx = floor.x;
                            tz = floor.z;
                        }

                        ground = floor == null ? target.getY() + 1.0 : floor.y;
                        if (!world.noCollision(e.getType().getSpawnAABB(launchX, launchY, launchZ))) {
                            launchX = cx; // a wall there: straight down the middle is open
                            launchZ = cz;
                        }
                    } else {
                        ground = world.getHeight(Types.MOTION_BLOCKING_NO_LEAVES, (int)Math.floor(tx), (int)Math.floor(tz));
                        // a hill as high as the drop: start above it, or it would be shot sideways into it
                        launchY = Math.min(world.getMaxY() - 3.0, Math.max(launchY, ground + 20.0));
                    }

                    double fall = Math.max(1.0, launchY - ground);
                    double vy = -1.0;
                    double y = 0.0;
                    double reach = 0.0;
                    double h = 1.0;

                    for (int t = 0; t < 300 && y > -fall; t++) {
                        y += vy;
                        reach += h;
                        vy = (vy - 0.08) * 0.98;
                        h *= 0.91;
                    }

                    e.setPos(launchX, launchY, launchZ);
                    e.setDeltaMovement((tx - launchX) / reach, -1.0, (tz - launchZ) / reach);
                    e.addTag("solsmod_soft_land:" + until);
                }

                if (e instanceof Mob mob) {
                    mob.finalizeSpawn(world, difficulty, EntitySpawnReason.MOB_SUMMONED, null);
                    if (mob.getType().getCategory().getDespawnDistance() < 128) {
                        mob.setPersistenceRequired();
                    }
                }

                world.addFreshEntity(e);
            }

            if (aimed) {
                world.playSound(null, start.x, start.y, start.z, SoundEvents.ENDER_PEARL_THROW, SoundSource.HOSTILE, 3.0F, 0.5F);
            }
        }
    }

    public static void teleportStasis(ServerPlayer player, int x, int y, int z) {
        ServerLevel world = player.level();
        float yaw = player.getYRot();
        float pitch = player.getXRot();
        Vec3 currentPos = new Vec3(player.getX(), player.getY(), player.getZ());
        world.playSound(null, currentPos.x, currentPos.y, currentPos.z, SoundEvents.ENDERMAN_TELEPORT, SoundSource.PLAYERS, 1.0F, 1.0F);
        world.sendParticles(ParticleTypes.PORTAL, currentPos.x, currentPos.y + 1.0, currentPos.z, 50, 0.5, 0.5, 0.5, 0.5);
        player.teleportTo(world, x + 0.5, y, z + 0.5, Set.of(), yaw, pitch, true);
        world.playSound(null, x + 0.5, y, z + 0.5, SoundEvents.ENDERMAN_TELEPORT, SoundSource.PLAYERS, 1.0F, 1.0F);
        world.sendParticles(ParticleTypes.PORTAL, x + 0.5, y + 1, z + 0.5, 50, 0.5, 0.5, 0.5, 0.5);
    }

    public static void fireStraightRailgun(ServerPlayer player, OrbitalStrikeLogic.Location target, double spreadRadius) {
        ServerLevel world = player.level();
        Vec3 playerEye = player.getEyePosition();
        Vec3 direction = new Vec3(target.x - playerEye.x, target.y - playerEye.y, target.z - playerEye.z).normalize();
        double velocity = OrbitalStrikeWemmbuMod.getConfig().getArrowVelocity();

        for (int i = 0; i < 45; i++) {
            double offsetX = (random.nextDouble() - 0.5) * spreadRadius * 2.0;
            double offsetY = (random.nextDouble() - 0.5) * spreadRadius * 2.0;
            double offsetZ = (random.nextDouble() - 0.5) * spreadRadius * 2.0;
            Vec3 spawnPos = playerEye.add(direction.scale(3.0));
            spawnPos = spawnPos.add(offsetX, offsetY, offsetZ);
            Arrow arrow = new Arrow(world, spawnPos.x, spawnPos.y, spawnPos.z, player.getUseItem(), null);
            arrow.setDeltaMovement(direction.scale(velocity));
            arrow.setOwner(player);
            arrow.setCritArrow(true);
            arrow.setBaseDamage(1500.0);
            arrow.igniteForSeconds(2.1474836E9F);
            world.addFreshEntity(arrow);
        }
    }

    public static BlockPos aimOrSelf(ServerPlayer player, double range) {
        HitResult hit = player.pick(range, 1.0F, false);
        if (hit instanceof BlockHitResult bh && hit.getType() == Type.BLOCK) {
            return bh.getBlockPos();
        } else {
            ServerLevel level = player.level();
            MutableBlockPos m = player.blockPosition().mutable();

            for (int i = 0; i < 64 && m.getY() > level.getMinY(); i++) {
                m.move(0, -1, 0);
                if (!level.getBlockState(m).getCollisionShape(level, m).isEmpty() || !level.getFluidState(m).isEmpty()) {
                    return m.immutable();
                }
            }

            return player.blockPosition().below();
        }
    }

    public static class Location {
        public double x;
        public double y;
        public double z;

        public Location(double x, double y, double z) {
            this.x = x;
            this.y = y;
            this.z = z;
        }
    }
}
