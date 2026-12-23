package dev.stone.solsmod.mixin;

import dev.stone.solsmod.pearl.NpcBrain;
import dev.stone.solsmod.pearl.NpcCrowd;
import dev.stone.solsmod.pearl.PearlDrop;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.decoration.Mannequin;
import net.minecraft.world.phys.Vec3;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;

/** An NPC in a crowd rests while nothing happens to it, see NpcCrowd. */
@Mixin(Mannequin.class)
public abstract class CrowdNpcMixin implements NpcCrowd.Member {
    /** Stays up this long (ticks) after something happened to it. */
    @Unique
    private static final int AWAKE = 40;

    @Unique
    private boolean solsmod$npc;
    @Unique
    private boolean solsmod$resting;
    /** Something happened to it while its chunk didn't tick: it gets up when that does. */
    @Unique
    private boolean solsmod$due;
    /** Something happened to it since its last tick: it ticks again before it rests, however long that takes. */
    @Unique
    private boolean solsmod$owed;
    /** When it may rest (again). */
    @Unique
    private long solsmod$until;
    /** When it began to rest. */
    @Unique
    private long solsmod$since;
    /** Counts its rests, so what's planned for one doesn't happen in the next. */
    @Unique
    private int solsmod$rest;

    @Override
    public boolean solsmod$isNpc() {
        if (!this.solsmod$npc && ((Mannequin) (Object) this).entityTags().contains(PearlDrop.NPC_TAG)) {
            this.solsmod$npc = true;
        }
        return this.solsmod$npc;
    }

    @Override
    public boolean solsmod$resting() {
        return this.solsmod$resting;
    }

    @Override
    public int solsmod$restNumber() {
        return this.solsmod$rest;
    }

    @Override
    public void solsmod$happened() {
        this.solsmod$owed = this.solsmod$resting || this.solsmod$npc;
        if (this.solsmod$resting) {
            this.solsmod$wake(AWAKE);
        } else if (this.solsmod$npc) {
            // it ticks at least once more before it rests: that's when players hear about new gear, and it falls
            this.solsmod$until = Math.max(this.solsmod$until, ((Mannequin) (Object) this).level().getGameTime() + 2L);
        }
    }

    @Override
    public void solsmod$wake(int ticks) {
        Mannequin self = (Mannequin) (Object) this;
        this.solsmod$until = self.level().getGameTime() + ticks;
        if (this.solsmod$resting && self.level() instanceof ServerLevel level) {
            this.solsmod$due = !NpcCrowd.up(level, self);
            this.solsmod$resting = this.solsmod$due;
            this.solsmod$catchUp(self);
        }
    }

    @Override
    public boolean solsmod$rest(long now, boolean ticks) {
        if (!this.solsmod$isNpc() || !ticks && this.solsmod$owed) {
            return false;
        }
        Mannequin self = (Mannequin) (Object) this;
        if (this.solsmod$resting) {
            // its chunk started ticking again, and the game put it back in the list
            if (!this.solsmod$due) {
                return true;
            }
            if (!ticks) {
                return false;
            }
            this.solsmod$due = false;
            this.solsmod$resting = false;
            this.solsmod$until = now + AWAKE;
            NpcCrowd.heard((ServerLevel) self.level(), self);
            this.solsmod$catchUp(self);
        }
        if (ticks && self.tickCount < 1 || now < this.solsmod$until || !this.solsmod$calm(self) || NpcCrowd.needed(self)) {
            this.solsmod$owed &= !ticks;
            return false;
        }
        if (self.tickCount < 1) {
            ((EquipmentUpdateInvoker) self).solsmod$detectEquipmentUpdates(); // its armor counts from the start
        }
        this.solsmod$resting = true;
        this.solsmod$since = now;
        this.solsmod$rest++;
        return true;
    }

    /** Heals for as long as it rested. */
    @Unique
    private void solsmod$catchUp(Mannequin self) {
        long rested = self.level().getGameTime() - this.solsmod$since;
        this.solsmod$since += rested - rested % 80L; // (first: healing gets it up, which comes here again)
        NpcBrain.healed(self, rested);
    }

    /** Stands still on something solid, with nothing going on that needs its ticks. */
    @Unique
    private boolean solsmod$calm(Mannequin self) {
        Vec3 v = self.getDeltaMovement();
        return self.onGround()
            && Math.abs(v.x) < 0.003
            && Math.abs(v.z) < 0.003
            && Math.abs(v.y) < 0.1
            && self.isAlive()
            && self.invulnerableTime <= 0
            && self.hurtTime <= 0
            && self.getRemainingFireTicks() <= 0
            && self.getTicksFrozen() <= 0
            && self.getAirSupply() >= self.getMaxAirSupply()
            && !self.isInWater()
            && !self.isInLava()
            && !self.isPassenger()
            && !self.isVehicle()
            && !self.isUsingItem()
            && !self.swinging
            && self.portalProcess == null
            && self.getActiveEffects().isEmpty();
    }
}
