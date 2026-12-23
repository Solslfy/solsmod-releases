package dev.stone.solsmod.mixin;

import dev.stone.solsmod.pearl.NpcCrowd;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.LongArrayFIFOQueue;
import it.unimi.dsi.fastutil.longs.LongSet;
import java.util.function.Consumer;
import net.minecraft.world.level.entity.EntityAccess;
import net.minecraft.world.level.entity.PersistentEntitySectionManager;
import net.minecraft.world.level.entity.Visibility;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;

/** The autosave of a world's entities, one chunk at a time instead of all in one tick, see NpcCrowd. */
@Mixin(PersistentEntitySectionManager.class)
public abstract class CrowdSaveMixin<T extends EntityAccess> implements NpcCrowd.Saver {
    @Shadow
    @Final
    private Long2ObjectMap<Visibility> chunkVisibility;
    @Unique
    private LongArrayFIFOQueue solsmod$toSave;

    @Shadow
    private LongSet getAllChunksToSave() {
        throw new AssertionError();
    }

    @Shadow
    private boolean storeChunkSections(long chunkPos, Consumer<T> savedEntityVisitor) {
        throw new AssertionError();
    }

    @Shadow
    private boolean processChunkUnload(long chunkKey) {
        throw new AssertionError();
    }

    @Override
    public void solsmod$startSave() {
        this.solsmod$toSave = new LongArrayFIFOQueue();
        this.getAllChunksToSave().forEach(this.solsmod$toSave::enqueue);
    }

    @Override
    public boolean solsmod$saveNext() {
        if (this.solsmod$toSave == null || this.solsmod$toSave.isEmpty()) {
            this.solsmod$toSave = null;
            return false;
        }
        long chunk = this.solsmod$toSave.dequeueLong();
        // (one that unloaded since was saved then, and has nothing left here)
        if (this.chunkVisibility.get(chunk) == Visibility.HIDDEN) {
            this.processChunkUnload(chunk);
        } else {
            this.storeChunkSections(chunk, e -> {
            });
        }
        return true;
    }
}
