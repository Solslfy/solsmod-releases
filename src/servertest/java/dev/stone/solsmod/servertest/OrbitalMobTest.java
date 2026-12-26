package dev.stone.solsmod.servertest;

import static dev.stone.solsmod.servertest.ServerTests.check;

import com.zack858.orbitalstrikewemmbu.OrbitalStrikeLogic;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

final class OrbitalMobTest {
    static void register(Map<String, ServerTests.Test> tests) {
        tests.put("orbital mobs expand and land safely", t -> {
            TestClient c = t.join("OrbitalMob");
            var pigs = t.fromServer(() -> {
                var player = t.player(c);
                var target = player.blockPosition().offset(10, -1, 0);
                var center = new Vec3(target.getX() + 0.5, target.getY(), target.getZ() + 0.5);
                OrbitalStrikeLogic.summonMobsAt(player, "minecraft:pig", 16, target);
                var mobs = player.level().getEntitiesOfClass(Mob.class, player.getBoundingBox().inflate(120),
                    m -> m.entityTags().stream().anyMatch(tag -> tag.startsWith(OrbitalStrikeLogic.SOFT_LAND_TAG)));
                check(mobs.size() == 16, "wrong orbital mob count");
                double low = Double.POSITIVE_INFINITY, high = Double.NEGATIVE_INFINITY;
                for (Mob mob : mobs) {
                    var offset = mob.position().subtract(center);
                    var velocity = mob.getDeltaMovement();
                    check(offset.horizontalDistance() < 3 && velocity.y < 0, "expected a compact falling shell");
                    check(offset.x * velocity.x + offset.z * velocity.z > 0, "mob should spread outward");
                    low = Math.min(low, offset.y);
                    high = Math.max(high, offset.y);
                }
                check(high - low > 1, "mobs should launch at different heights");
                return mobs;
            });
            t.waitFor("orbital mobs to land", () -> pigs.stream().allMatch(Mob::onGround));
            t.onServer(() -> {
                for (Mob pig : pigs) {
                    check(pig.isAlive() && pig.getHealth() == pig.getMaxHealth(), "orbital mob took damage");
                    pig.discard();
                }
            });
        });

        tests.put("orbital mobs in the nether land under the roof", t -> {
            TestClient c = t.join("OrbitalRoof");
            ServerLevel nether = t.server.getLevel(Level.NETHER);
            String in = "execute in minecraft:the_nether run ";
            t.command(in + "forceload add 196 196 244 244");
            t.waitFor("the nether's chunks", () -> BlockPos.betweenClosedStream(12, 60, 12, 15, 60, 15)
                .allMatch(chunk -> nether.isPositionEntityTicking(chunk.multiply(16).atY(60))));
            t.command(in + "fill 196 59 196 244 59 244 minecraft:stone");
            t.command(in + "fill 196 60 196 244 68 244 minecraft:air");
            t.command(in + "fill 196 69 196 244 69 244 minecraft:stone");
            t.command(in + "tp OrbitalRoof 205 60 220");
            t.waitFor("the player in the nether", () -> t.player(c).level() == nether);
            var pigs = t.fromServer(() -> {
                OrbitalStrikeLogic.summonMobsAt(t.player(c), "minecraft:pig", 64, new BlockPos(220, 59, 220));
                var mobs = nether.getEntitiesOfClass(Mob.class, new AABB(160, 0, 160, 280, 256, 280),
                    m -> m.entityTags().stream().anyMatch(tag -> tag.startsWith(OrbitalStrikeLogic.SOFT_LAND_TAG)));
                check(mobs.size() == 64, "wrong orbital mob count");
                check(mobs.stream().allMatch(m -> m.getY() >= 60 && m.getBoundingBox().maxY <= 69), "mobs should start under the roof");
                return mobs;
            });
            t.waitFor("orbital mobs to land", () -> pigs.stream().allMatch(Mob::onGround));
            t.onServer(() -> {
                for (Mob pig : pigs) {
                    check(pig.isAlive() && Math.abs(pig.getY() - 60) < 0.1, "a pig didn't land on the floor: " + pig.position());
                    pig.discard();
                }
            });
            t.command(in + "forceload remove 196 196 244 244");
        });
    }
}
