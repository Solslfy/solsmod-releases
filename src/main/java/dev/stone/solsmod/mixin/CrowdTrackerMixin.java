package dev.stone.solsmod.mixin;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import com.llamalad7.mixinextras.injector.wrapoperation.WrapOperation;
import dev.stone.solsmod.pearl.NpcCrowd;
import it.unimi.dsi.fastutil.ints.Int2ObjectMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.objects.ObjectCollection;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.world.entity.Entity;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The game goes over every entity of a world each tick, and again for every step of every player, to see who sees what.
 * With a crowd it leaves out the resting NPCs: they have nothing new to tell, and NpcCrowd looks after who sees them.
 */
@Mixin(ChunkMap.class)
public abstract class CrowdTrackerMixin implements NpcCrowd.Tracker {
    @Shadow
    @Final
    private Int2ObjectMap<Object> entityMap;
    /** entityMap without the resting NPCs. */
    @Unique
    private final Int2ObjectMap<Object> solsmod$heard = new Int2ObjectOpenHashMap<>();
    /** To add back before the next look (not in the middle of one). */
    @Unique
    private final IntArrayList solsmod$back = new IntArrayList();

    @Override
    public void solsmod$leaveOut(int entity) {
        this.solsmod$heard.remove(entity);
    }

    @Override
    public void solsmod$include(int entity) {
        this.solsmod$back.add(entity);
    }

    @Inject(method = "addEntity", at = @At("TAIL"))
    private void solsmod$added(Entity entity, CallbackInfo ci) {
        Object tracked = this.entityMap.get(entity.getId());
        if (tracked != null) {
            this.solsmod$heard.put(entity.getId(), tracked);
        }
    }

    @Inject(method = "removeEntity", at = @At("HEAD"))
    private void solsmod$removed(Entity entity, CallbackInfo ci) {
        this.solsmod$heard.remove(entity.getId());
    }

    @Inject(method = "tick()V", at = @At("HEAD"))
    private void solsmod$addBack(CallbackInfo ci) {
        this.solsmod$back.forEach(id -> {
            Object tracked = this.entityMap.get(id);
            if (tracked != null) {
                this.solsmod$heard.put(id, tracked);
            }
        });
        this.solsmod$back.clear();
    }

    @WrapOperation(
        method = {"tick()V", "move"},
        at = @At(value = "INVOKE", target = "Lit/unimi/dsi/fastutil/ints/Int2ObjectMap;values()Lit/unimi/dsi/fastutil/objects/ObjectCollection;")
    )
    private ObjectCollection<Object> solsmod$withoutResting(Int2ObjectMap<Object> all, Operation<ObjectCollection<Object>> original) {
        return original.call(NpcCrowd.on() ? this.solsmod$heard : all);
    }
}
