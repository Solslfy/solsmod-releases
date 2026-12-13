package com.zack858.orbitalstrikewemmbu;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Random;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Direction.Axis;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.vehicle.minecart.MinecartTNT;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.NetherPortalBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap.Types;
import net.minecraft.world.phys.Vec3;

public final class PortalCannon {
    public static final int DEFAULT_PORTALS = 250;
    private static final double SPREAD_RADIUS = 100.0;
    private static final double MIN_SPACING = 7.0;
    public static final int DEFAULT_SECONDS = 4;
    private static final int CART_EVERY = 6;
    private static final Random RANDOM = new Random();
    private static final List<PortalCannon.Pour> POURS = new ArrayList<>();
    private static final List<PortalCannon.Pending> PENDING = new ArrayList<>();

    public static void register() {
        ServerTickEvents.END_SERVER_TICK.register(server -> tick());
    }

    public static void fire(ServerLevel level, int targetX, int targetZ, int portals, int seconds) {
        int cartsPerPortal = Math.max(1, seconds * 20 / 6);
        List<double[]> spots = new ArrayList<>();
        int tries = 0;

        while (spots.size() < portals && tries++ < portals * 40) {
            double a = RANDOM.nextDouble() * Math.PI * 2.0;
            double r = Math.sqrt(RANDOM.nextDouble()) * 100.0;
            double x = targetX + Math.cos(a) * r;
            double z = targetZ + Math.sin(a) * r;
            boolean ok = true;
            Iterator var17 = spots.iterator();

            while (true) {
                if (var17.hasNext()) {
                    double[] s = (double[])var17.next();
                    if (!((s[0] - x) * (s[0] - x) + (s[1] - z) * (s[1] - z) < 49.0)) {
                        continue;
                    }

                    ok = false;
                }

                if (ok) {
                    spots.add(new double[]{x, z});
                }
                break;
            }
        }

        Collections.shuffle(spots, RANDOM);
        int t = 0;
        int i = 0;

        for (double[] s : spots) {
            PENDING.add(new PortalCannon.Pending(level, (int)Math.floor(s[0]), (int)Math.floor(s[1]), cartsPerPortal, new int[]{t}));
            if (++i % 2 == 0) {
                t++;
            }
        }
    }

    private static void open(PortalCannon.Pending p) {
        ServerLevel level = p.level();
        Axis axis = RANDOM.nextBoolean() ? Axis.X : Axis.Z;
        BlockPos base = buildPortal(level, p.x(), p.z(), axis);
        if (base != null) {
            Vec3 center = axis == Axis.X
                ? new Vec3(base.getX() + 2.0, base.getY() + 2.5, base.getZ() + 0.5)
                : new Vec3(base.getX() + 0.5, base.getY() + 2.5, base.getZ() + 2.0);
            POURS.add(new PortalCannon.Pour(level, center, axis, new int[]{p.carts()}, new int[]{4}));
            level.playSound(null, center.x, center.y, center.z, SoundEvents.PORTAL_TRIGGER, SoundSource.BLOCKS, 1.0F, 1.2F);
        }
    }

    private static BlockPos buildPortal(ServerLevel level, int x, int z, Axis axis) {
        int ground = level.getHeight(Types.MOTION_BLOCKING, x, z) - 1;
        int bottom = ground + 5;
        if (bottom + 5 > level.getMaxY()) {
            return null;
        } else {
            BlockPos base = new BlockPos(x, bottom, z);
            Direction along = axis == Axis.X ? Direction.EAST : Direction.SOUTH;
            BlockState obsidian = Blocks.OBSIDIAN.defaultBlockState();
            BlockState portal = Blocks.NETHER_PORTAL.defaultBlockState().setValue(NetherPortalBlock.AXIS, axis);

            for (int w = 0; w < 4; w++) {
                for (int h = 0; h < 5; h++) {
                    boolean edge = w == 0 || w == 3 || h == 0 || h == 4;
                    if (edge) {
                        level.setBlock(base.relative(along, w).above(h), obsidian, 18);
                    }
                }
            }

            Direction side = along.getClockWise();

            for (int w = 1; w <= 2; w++) {
                for (int s = -1; s <= 1; s += 2) {
                    level.setBlock(base.relative(along, w).relative(side, s), obsidian, 18);
                }
            }

            for (int w = 1; w <= 2; w++) {
                for (int hx = 1; hx <= 3; hx++) {
                    level.setBlock(base.relative(along, w).above(hx), portal, 18);
                }
            }

            return base;
        }
    }

    private static void tick() {
        if (!PENDING.isEmpty()) {
            Iterator<PortalCannon.Pending> pi = PENDING.iterator();
            List<PortalCannon.Pending> ready = new ArrayList<>();

            while (pi.hasNext()) {
                PortalCannon.Pending p = pi.next();
                if (--p.countdown()[0] <= 0) {
                    ready.add(p);
                    pi.remove();
                }
            }

            ready.forEach(PortalCannon::open);
        }

        if (!POURS.isEmpty()) {
            Iterator<PortalCannon.Pour> it = POURS.iterator();

            while (it.hasNext()) {
                PortalCannon.Pour p = it.next();
                if (--p.delay()[0] <= 0) {
                    p.delay()[0] = 6;
                    spit(p);
                    if (--p.left()[0] <= 0) {
                        it.remove();
                    }
                }
            }
        }
    }

    private static void spit(PortalCannon.Pour p) {
        MinecartTNT cart = EntityTypes.TNT_MINECART.create(p.level(), EntitySpawnReason.COMMAND);
        if (cart != null) {
            double side = RANDOM.nextBoolean() ? 1.0 : -1.0;
            double out = 1.2 * side;
            double across = (RANDOM.nextDouble() - 0.5) * 1.6;
            double y = p.center().y + (RANDOM.nextDouble() - 0.5) * 2.0;
            // about 3x faster than before (vanilla capped carts at 0.4 sideways; PortalCartSpeedMixin lifts that)
            double speedOut = (0.9 + RANDOM.nextDouble() * 0.6) * side;
            double speedAcross = (RANDOM.nextDouble() - 0.5) * 0.9;
            double up = 0.45 + RANDOM.nextDouble() * 0.45;
            Vec3 pos;
            Vec3 vel;
            if (p.axis() == Axis.X) {
                pos = new Vec3(p.center().x + across, y, p.center().z + out);
                vel = new Vec3(speedAcross, up, speedOut);
            } else {
                pos = new Vec3(p.center().x + out, y, p.center().z + across);
                vel = new Vec3(speedOut, up, speedAcross);
            }

            cart.snapTo(pos.x, pos.y, pos.z, RANDOM.nextFloat() * 360.0F, 0.0F);
            cart.setDeltaMovement(vel);
            cart.addTag("solsmod_portal_cart");
            p.level().addFreshEntity(cart);
            if (RANDOM.nextInt(3) == 0) {
                p.level().playSound(null, pos.x, pos.y, pos.z, SoundEvents.PORTAL_TRAVEL, SoundSource.BLOCKS, 0.15F, 1.6F);
            }
        }
    }

    private PortalCannon() {
    }

    private record Pending(ServerLevel level, int x, int z, int carts, int[] countdown) {
    }

    private record Pour(ServerLevel level, Vec3 center, Axis axis, int[] left, int[] delay) {
    }
}
