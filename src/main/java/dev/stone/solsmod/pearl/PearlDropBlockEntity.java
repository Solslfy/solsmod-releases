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
        this.randomNames = input.getBooleanOr("random_names", false);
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
        output.putBoolean("random_names", this.randomNames);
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
