package dev.stone.solsmod.mixin;

import java.util.Set;
import net.minecraft.core.Direction;
import net.minecraft.core.BlockPos.MutableBlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.projectile.hurtingprojectile.WitherSkull;
import net.minecraft.world.level.Level.ExplosionInteraction;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin({WitherSkull.class})
public abstract class WitherShotHitMixin {
    private static final float WITHER_SHOT_POWER = 2.0F;
    private static final int WITHER_TICKS = 200;
    private static final int WITHER_AMPLIFIER = 1;

    @Inject(
        method = {"onHit"},
        at = {@At("HEAD")},
        cancellable = true
    )
    private void solsmod$witherShotHit(HitResult hitResult, CallbackInfo ci) {
        WitherSkull self = (WitherSkull)(Object)this;
        if (self.isNoGravity() && self.level() instanceof ServerLevel level) {
            ci.cancel();
            double var10 = 4.0;
            AABB area = new AABB(self.getX() - var10, self.getY() - var10, self.getZ() - var10, self.getX() + var10, self.getY() + var10, self.getZ() + var10);

            for (LivingEntity living : level.getEntitiesOfClass(LivingEntity.class, area, e -> e.isAlive() && e.distanceToSqr(self) <= var10 * var10)) {
                living.addEffect(new MobEffectInstance(MobEffects.WITHER, 200, 1), self);
            }

            Set<String> tags = self.entityTags();
            if (tags.contains("solsmod_drill") && hitResult instanceof BlockHitResult blockHit) {
                MutableBlockPos pos = blockHit.getBlockPos().mutable();

                for (int broken = 0; broken < 5 && pos.getY() >= level.getMinY(); pos.move(Direction.DOWN)) {
                    BlockState state = level.getBlockState(pos);
                    if (state.getDestroySpeed(level, pos) < 0.0F) {
                        break;
                    }

                    if (!state.getCollisionShape(level, pos).isEmpty()) {
                        level.destroyBlock(pos, false, self);
                        broken++;
                    }
                }
            }

            float power = tags.contains("solsmod_crater") ? 8.0F : 2.0F;
            level.explode(self, self.getX(), self.getY(), self.getZ(), power, false, ExplosionInteraction.MOB);
            self.discard();
        }
    }
}
