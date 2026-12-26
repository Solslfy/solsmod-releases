package dev.stone.solsmod.servertest;

import static dev.stone.solsmod.servertest.ServerTests.check;

import com.zack858.orbitalstrikewemmbu.OrbitalStrikeLogic;
import java.util.Map;
import net.minecraft.world.entity.Mob;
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
    }
}
