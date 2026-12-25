package dev.stone.solsmod.pearl;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.stone.solsmod.SolsMod;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;

public class PearlDropBlockEntity extends BlockEntity {
    private final List<UUID> members = new ArrayList<>();
    private final List<PearlDropBlockEntity.NpcSlot> npcs = new ArrayList<>();
    private final List<ItemStack> gear = new ArrayList<>(Collections.nCopies(6, ItemStack.EMPTY));
    private final List<ItemStack> inventory = new ArrayList<>(Collections.nCopies(36, ItemStack.EMPTY));

    /** Portal drop: everyone comes flying out of nether portals instead of falling as pearls. Off by default. */
    private boolean portalDrop;

    public boolean isPortalDrop() {
        return this.portalDrop;
    }

    public void setPortalDrop(boolean on) {
        this.portalDrop = on;
        this.setChanged();
    }

    /** Copy-skin: the player whose skin every NPC wears (whoever turned it on). Null = off. */
    private java.util.UUID skinId;
    private String skinName;
    /** NPCs get random player-like usernames and no "NPC" line under the name. */
    private boolean randomNames;
    /** Whoever placed it or pulled its rod last: the NPCs that redstone drops are theirs. */
    private UUID owner = net.minecraft.util.Util.NIL_UUID;
    /** It has a redstone signal: only a new one drops. */
    private boolean powered;
    /** False until it has looked whether it has one: a signal that was there before the block isn't new. */
    private boolean knowsSignal;
    /** When redstone last dropped (game time). */
    private long lastRedstone = Long.MIN_VALUE;

    public UUID getOwner() {
        return this.owner;
    }

    public void setOwner(UUID owner) {
        if (!owner.equals(this.owner)) {
            this.owner = owner;
            this.setChanged();
        }
    }

    /** Remembers whether it has a signal now. True when that's a new one (the first time it looks, it can't tell). */
    boolean signal(boolean on) {
        boolean knew = this.knowsSignal;
        this.knowsSignal = true;
        if (on != this.powered || !knew) {
            boolean isNew = on && !this.powered && knew;
            this.powered = on;
            this.setChanged();
            return isNew;
        }
        return false;
    }

    /** Looks for the first time whether it has a signal, once its chunk ticks and those beside it are loaded. False when they aren't yet. */
    boolean readSignal() {
        if (!this.knowsSignal) {
            if (!(this.getLevel() instanceof net.minecraft.server.level.ServerLevel level) || !level.shouldTickBlocksAt(this.getBlockPos())) {
                return false;
            }
            BlockPos at = this.getBlockPos();
            for (int x = at.getX() - 2 >> 4; x <= at.getX() + 2 >> 4; x++) { // a signal comes from up to 2 blocks away
                for (int z = at.getZ() - 2 >> 4; z <= at.getZ() + 2 >> 4; z++) {
                    if (level.getChunkSource().getChunkNow(x, z) == null) {
                        return false;
                    }
                }
            }
            this.signal(level.hasNeighborSignal(this.getBlockPos()));
        }
        return true;
    }

    /** Whether it's this long ago that redstone last dropped (then it does now). */
    boolean readyForRedstone(long now, int every) {
        if (this.lastRedstone <= now && now < this.lastRedstone + every) {
            return false;
        }
        this.lastRedstone = now;
        return true;
    }

    /** Spawn map: blocks (packed x/z) every pearl lands on. Empty = where the rod is aimed, or around this block with redstone. */
    private final java.util.List<Long> spots = new java.util.ArrayList<>();

    /** More picked spots than NPCs: make extra NPCs so every spot gets one. */
    private boolean fillSpots;

    public boolean isFillSpots() {
        return this.fillSpots;
    }

    public void setFillSpots(boolean on) {
        this.fillSpots = on;
        this.setChanged();
    }

    public java.util.List<Long> getSpots() {
        return java.util.List.copyOf(this.spots);
    }

    public void setSpots(java.util.List<Long> spots) {
        this.spots.clear();
        this.spots.addAll(spots);
        this.setChanged();
    }

    /** A name every NPC gets (null = their own names). */
    private String npcName;
    /** Keep the copied skin exactly as it was when it was picked, even if that player changes their skin later. */
    private boolean lockSkin;
    private String skinTextures;
    private String skinSignature;

    public String getNpcName() {
        return this.npcName;
    }

    public void setNpcName(String name) {
        this.npcName = name == null || name.isBlank() ? null : name;
        if (this.npcName != null) {
            this.randomNames = false; // a typed name wins over random usernames
        }
        this.setChanged();
    }

    public boolean isLockSkin() {
        return this.lockSkin;
    }

    public void setLockSkin(boolean on) {
        this.lockSkin = on;
        this.setChanged();
    }

    public String getSkinTextures() {
        return this.skinTextures;
    }

    public String getSkinSignature() {
        return this.skinSignature;
    }

    /** The picked player's skin as it is right now (used when the skin is locked). */
    public void setSkinSnapshot(String textures, String signature) {
        this.skinTextures = textures;
        this.skinSignature = signature;
        this.setChanged();
    }

    public java.util.UUID getSkinId() {
        return this.skinId;
    }

    public String getSkinName() {
        return this.skinName;
    }

    public void setSkin(java.util.UUID id, String name) {
        this.skinId = id;
        this.skinName = name;
        this.setChanged();
    }

    public boolean isRandomNames() {
        return this.randomNames;
    }

    public void setRandomNames(boolean on) {
        this.randomNames = on;
        if (on) {
            this.npcName = null; // random usernames replace a typed name
        }
        this.setChanged();
    }

    public List<ItemStack> getInventory() {
        return this.inventory;
    }

    public PearlDropBlockEntity(BlockPos pos, BlockState state) {
        super(SolsMod.PEARL_DROP_BE, pos, state);
    }

    public List<UUID> getMembers() {
        return this.members;
    }

    public List<PearlDropBlockEntity.NpcSlot> getNpcs() {
        return this.npcs;
    }

    public List<ItemStack> getGear() {
        return this.gear;
    }

    public void setGear(int index, ItemStack stack) {
        this.gear.set(index, stack.copy());
        this.setChanged();
    }

    public int linkedCount() {
        return this.members.size() + this.npcs.size();
    }

    public boolean toggle(UUID id) {
        boolean linked;
        if (this.members.remove(id)) {
            linked = false;
        } else {
            this.members.add(id);
            linked = true;
        }

        this.setChanged();
        PearlDrop.rememberCount(this);
        return linked;
    }

    public void setNpcCount(int count, String name) {
        while (this.npcs.size() > count) {
            this.npcs.remove(this.npcs.size() - 1);
        }

        while (this.npcs.size() < count) {
            this.npcs.add(new PearlDropBlockEntity.NpcSlot(UUID.randomUUID(), name));
        }

        this.setChanged();
        PearlDrop.rememberCount(this);
    }

    public void addNpc(String name) {
        this.npcs.add(new PearlDropBlockEntity.NpcSlot(UUID.randomUUID(), name));
        this.setChanged();
        PearlDrop.rememberCount(this);
    }

    /** Unlinks up to `count` NPCs, the ones added last first (only those with this name, unless it's empty). Returns how many. */
    public int removeNpcs(int count, String name) {
        int removed = 0;
        for (int i = this.npcs.size() - 1; i >= 0 && removed < count; i--) {
            if (name.isEmpty() || this.npcs.get(i).name().equalsIgnoreCase(name)) {
                this.npcs.remove(i);
                removed++;
            }
        }
        if (removed > 0) {
            this.setChanged();
            PearlDrop.rememberCount(this);
        }
        return removed;
    }

    @Override
    protected void loadAdditional(ValueInput input) {
        super.loadAdditional(input);
        this.members.clear();
        this.members.addAll(input.<List<UUID>>read("members", UUIDUtil.CODEC.listOf()).orElse(List.of()));
        this.npcs.clear();
        this.npcs.addAll(input.<List<PearlDropBlockEntity.NpcSlot>>read("npcs", PearlDropBlockEntity.NpcSlot.CODEC.listOf()).orElse(List.of()));
        List<ItemStack> saved = input.<List<ItemStack>>read("gear", ItemStack.OPTIONAL_CODEC.listOf()).orElse(List.of());

        for (int i = 0; i < 6; i++) {
            this.gear.set(i, i < saved.size() ? saved.get(i) : ItemStack.EMPTY);
        }

        this.portalDrop = input.getBooleanOr("portal_drop", false);
        input.read("powered", Codec.BOOL).ifPresent(on -> {
            this.powered = on;
            this.knowsSignal = true;
        });
        this.owner = input.read("owner", UUIDUtil.CODEC).orElse(net.minecraft.util.Util.NIL_UUID);
        this.randomNames = input.getBooleanOr("random_names", false);
        this.npcName = input.getStringOr("npc_name", "");
        if (this.npcName.isEmpty()) {
            this.npcName = null;
        }
        this.lockSkin = input.getBooleanOr("lock_skin", false);
        this.fillSpots = input.getBooleanOr("fill_spots", false);
        this.spots.clear();
        input.read("spawn_spots", com.mojang.serialization.Codec.LONG.listOf()).ifPresent(this.spots::addAll);
        this.skinTextures = input.getStringOr("skin_textures", "");
        this.skinSignature = input.getStringOr("skin_signature", "");
        if (this.skinTextures.isEmpty()) {
            this.skinTextures = null;
        }
        if (this.skinSignature.isEmpty()) {
            this.skinSignature = null;
        }
        this.skinName = input.getStringOr("skin_name", "");
        if (this.skinName.isEmpty()) {
            this.skinName = null;
            this.skinId = null;
        } else {
            try {
                this.skinId = java.util.UUID.fromString(input.getStringOr("skin_id", ""));
            } catch (IllegalArgumentException e) {
                this.skinId = null;
            }
        }
        List<ItemStack> inv = input.<List<ItemStack>>read("inventory", ItemStack.OPTIONAL_CODEC.listOf()).orElse(List.of());

        for (int i = 0; i < 36; i++) {
            this.inventory.set(i, i < inv.size() ? inv.get(i) : ItemStack.EMPTY);
        }
    }

    @Override
    public void setLevel(Level level) {
        super.setLevel(level);
        if (!this.knowsSignal) {
            PearlDrop.added(this);
        }
        PearlDrop.rememberCount(this);
    }

    @Override
    protected void saveAdditional(ValueOutput output) {
        super.saveAdditional(output);
        output.store("members", UUIDUtil.CODEC.listOf(), new ArrayList<>(this.members));
        output.store("npcs", PearlDropBlockEntity.NpcSlot.CODEC.listOf(), new ArrayList<>(this.npcs));
        output.store("gear", ItemStack.OPTIONAL_CODEC.listOf(), new ArrayList<>(this.gear));
        output.store("inventory", ItemStack.OPTIONAL_CODEC.listOf(), new ArrayList<>(this.inventory));
        output.putBoolean("portal_drop", this.portalDrop);
        if (this.knowsSignal) {
            output.putBoolean("powered", this.powered);
        }
        output.store("owner", UUIDUtil.CODEC, this.owner);
        output.putBoolean("random_names", this.randomNames);
        output.putBoolean("lock_skin", this.lockSkin);
        output.putBoolean("fill_spots", this.fillSpots);
        if (!this.spots.isEmpty()) {
            output.store("spawn_spots", com.mojang.serialization.Codec.LONG.listOf(), java.util.List.copyOf(this.spots));
        }
        if (this.npcName != null) {
            output.putString("npc_name", this.npcName);
        }
        if (this.skinTextures != null) {
            output.putString("skin_textures", this.skinTextures);
            if (this.skinSignature != null) {
                output.putString("skin_signature", this.skinSignature);
            }
        }
        if (this.skinName != null) {
            output.putString("skin_name", this.skinName);
            if (this.skinId != null) {
                output.putString("skin_id", this.skinId.toString());
            }
        }
    }

    public record NpcSlot(UUID id, String name) {
        static final Codec<PearlDropBlockEntity.NpcSlot> CODEC = RecordCodecBuilder.create(
            i -> i.group(
                    UUIDUtil.STRING_CODEC.fieldOf("id").forGetter(PearlDropBlockEntity.NpcSlot::id),
                    Codec.STRING.fieldOf("name").forGetter(PearlDropBlockEntity.NpcSlot::name)
                )
                .apply(i, PearlDropBlockEntity.NpcSlot::new)
        );
    }
}
