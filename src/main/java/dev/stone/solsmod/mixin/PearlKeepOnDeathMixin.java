package dev.stone.solsmod.mixin;

import com.zack858.orbitalstrikewemmbu.OrbitalStrikeWemmbuMod;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityReference;
import net.minecraft.world.entity.Relative;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownEnderpearl;
import net.minecraft.world.level.gamerules.GameRule;
import net.minecraft.world.level.gamerules.GameRules;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin({ThrownEnderpearl.class})
public abstract class PearlKeepOnDeathMixin {
    private static final String WAIT_TAG = "solsmod_pearl_wait";

    private static boolean solsmod$on() {
        return OrbitalStrikeWemmbuMod.getConfig().isPearlsKeepOnDeath();
    }

    private ServerPlayer solsmod$ownerPlayer() {
        ThrownEnderpearl self = (ThrownEnderpearl)(Object)this;
        if (self.level() instanceof ServerLevel level) {
            EntityReference<Entity> ref = ((ProjectileOwnerAccessor)self).solsmod$getOwnerRef();
            return ref == null ? null : level.getServer().getPlayerList().getPlayer(ref.getUUID());
        } else {
            return null;
        }
    }

    @Redirect(
        method = {"tick"},
        at = {@At(
            value = "INVOKE",
            target = "Lnet/minecraft/world/level/gamerules/GameRules;get(Lnet/minecraft/world/level/gamerules/GameRule;)Ljava/lang/Object;"
        )}
    )
    private Object solsmod$keepOnDeath(GameRules rules, GameRule<?> rule) {
        return rule == GameRules.ENDER_PEARLS_VANISH_ON_DEATH && solsmod$on() ? Boolean.FALSE : rules.get(rule);
    }

    @Inject(
        method = {"tick"},
        at = {@At("HEAD")},
        cancellable = true
    )
    private void solsmod$waitingTick(CallbackInfo ci) {
        ThrownEnderpearl self = (ThrownEnderpearl)(Object)this;
        if (self.entityTags().contains("solsmod_pearl_wait") && self.level() instanceof ServerLevel level) {
            self.setDeltaMovement(Vec3.ZERO);
            ServerPlayer owner = this.solsmod$ownerPlayer();
            if (owner != null) {
                if (owner.isAlive()
                    && !owner.isRemoved()
                    && owner.tickCount >= 10
                    && owner.connection.player == owner
                    && owner.connection.isAcceptingMessages()) {
                    ci.cancel();
                    if (dev.stone.solsmod.sub.Freeze.is(owner)) {
                        self.discard();
                        return;
                    }
                    Vec3 at = self.position();
                    ServerPlayer moved = owner.teleport(
                        new TeleportTransition(
                            level, at, Vec3.ZERO, 0.0F, 0.0F, Relative.union(Relative.ROTATION, Relative.DELTA), TeleportTransition.DO_NOTHING
                        )
                    );
                    if (moved != null) {
                        moved.resetFallDistance();
                        moved.resetCurrentImpulseContext();
                        moved.hurtServer(moved.level(), self.damageSources().enderPearl(), 5.0F);
                    }

                    level.playSound(null, at.x, at.y, at.z, SoundEvents.PLAYER_TELEPORT, SoundSource.PLAYERS);
                    self.discard();
                } else {
                    owner.registerAndUpdateEnderPearlTicket(self);
                    ci.cancel();
                }
            }
        }
    }

    @Inject(
        method = {"onHit"},
        at = {@At("HEAD")},
        cancellable = true
    )
    private void solsmod$holdWhileDead(HitResult hit, CallbackInfo ci) {
        ThrownEnderpearl self = (ThrownEnderpearl)(Object)this;
        if (self.level() instanceof ServerLevel && solsmod$on() && !self.entityTags().contains("solsmod_pearl_drop")) {
            ServerPlayer owner = this.solsmod$ownerPlayer();
            if (owner != null && !owner.isAlive()) {
                ci.cancel();
                self.addTag("solsmod_pearl_wait");
                self.setDeltaMovement(Vec3.ZERO);
                self.setNoGravity(true);
            }
        }
    }
}
