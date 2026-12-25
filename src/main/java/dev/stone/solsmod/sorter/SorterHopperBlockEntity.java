package dev.stone.solsmod.sorter;

import com.mojang.serialization.Codec;
import dev.stone.solsmod.ItemPassMemory;
import dev.stone.solsmod.SolsMod;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.NonNullList;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.Container;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.WorldlyContainer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.entity.Hopper;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.block.entity.RandomizableContainerBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;

public class SorterHopperBlockEntity extends RandomizableContainerBlockEntity implements Hopper, WorldlyContainer, ItemPassMemory {
    public static final int MAX = 18;
    private static final Codec<List<Item>> OLD_LIST = BuiltInRegistries.ITEM.byNameCodec().listOf();
    private static final Codec<List<ItemStack>> LIST = ItemStack.CODEC.listOf();
    public static final int ENCHANTS = 1;
    public static final int NAME = 2;
    public static final int TRIM = 4;
    public static final int BANNER = 8;
    public static final int POTION = 16;
    public static final int DYE = 32;
    public static final int OTHER = 64;
    public static final int IGNORE_ITEM = 128;
    public static final String[] DETAIL_NAMES = new String[]{"Enchants", "Name", "Trim", "Banner", "Potion", "Dye color", "Other data"};
    private NonNullList<ItemStack> items = NonNullList.withSize(5, ItemStack.EMPTY);
    private final List<ItemStack> filter = new ArrayList<>();
    private int match;
    private int cooldown = -1;
    /** Whether it was empty after its last tick. */
    private boolean wasEmpty;
    private long lastHad = -1L;
    private long blinkUntil = 0L;
    private static final Set<DataComponentType<?>> NEVER = Set.of(DataComponents.DAMAGE, DataComponents.REPAIR_COST);
    private static final int[] SLOTS = new int[]{0, 1, 2, 3, 4};

    @Override
    public long solsmod$lastHad() {
        return this.lastHad;
    }

    @Override
    public void solsmod$setLastHad(long time) {
        this.lastHad = time;
    }

    @Override
    public long solsmod$blinkUntil() {
        return this.blinkUntil;
    }

    @Override
    public void solsmod$setBlinkUntil(long time) {
        this.blinkUntil = time;
    }

    public SorterHopperBlockEntity(BlockPos pos, BlockState state) {
        super(SolsMod.SORTER_HOPPER_BE, pos, state);
    }

    public List<ItemStack> filter() {
        return this.filter;
    }

    public int match() {
        return this.match;
    }

    public void toggleDetail(int bit) {
        this.match ^= bit;
        this.setChanged();
    }

    public boolean toggle(Item item) {
        ItemStack plain = new ItemStack(item);

        for (int i = 0; i < this.filter.size(); i++) {
            if (ItemStack.isSameItemSameComponents(this.filter.get(i), plain)) {
                this.filter.remove(i);
                this.setChanged();
                return true;
            }
        }

        return this.add(plain);
    }

    public boolean add(ItemStack sample) {
        ItemStack one = sample.copyWithCount(1);

        for (ItemStack s : this.filter) {
            if (ItemStack.isSameItemSameComponents(s, one)) {
                return true;
            }
        }

        if (this.filter.size() >= 18) {
            return false;
        } else {
            this.filter.add(one);
            this.setChanged();
            return true;
        }
    }

    public void remove(int index) {
        if (index >= 0 && index < this.filter.size()) {
            this.filter.remove(index);
            this.setChanged();
        }
    }

    public void clearFilter() {
        this.filter.clear();
        this.setChanged();
    }

    public boolean matches(ItemStack stack) {
        for (ItemStack sample : this.filter) {
            boolean sameItem = (this.match & 128) != 0 || sample.is(stack.getItem());
            if (sameItem && details(sample, stack, this.match)) {
                return true;
            }
        }

        return false;
    }

    private static Set<DataComponentType<?>> group(int bit) {
        return switch (bit) {
            case 1 -> Set.of(DataComponents.ENCHANTMENTS, DataComponents.STORED_ENCHANTMENTS);
            case 2 -> Set.of(DataComponents.CUSTOM_NAME);
            case 4 -> Set.of(DataComponents.TRIM);
            case 8 -> Set.of(DataComponents.BANNER_PATTERNS, DataComponents.BASE_COLOR);
            case 16 -> Set.of(DataComponents.POTION_CONTENTS);
            case 32 -> Set.of(DataComponents.DYED_COLOR);
            default -> Set.of();
        };
    }

    static boolean details(ItemStack a, ItemStack b, int match) {
        Set<DataComponentType<?>> named = new HashSet<>();

        for (int bit = 1; bit <= 32; bit <<= 1) {
            for (DataComponentType<?> type : group(bit)) {
                named.add(type);
                if ((match & bit) != 0 && !Objects.equals(a.get(type), b.get(type))) {
                    return false;
                }
            }
        }

        if ((match & 64) != 0) {
            Set<DataComponentType<?>> types = new HashSet<>(a.getComponents().keySet());
            types.addAll(b.getComponents().keySet());

            for (DataComponentType<?> typex : types) {
                if (!named.contains(typex) && !NEVER.contains(typex) && !Objects.equals(a.get(typex), b.get(typex))) {
                    return false;
                }
            }
        }

        return true;
    }

    private Direction facing() {
        return this.getBlockState().getValue(HopperBlock.FACING);
    }

    @Override
    public int[] getSlotsForFace(Direction side) {
        return SLOTS;
    }

    @Override
    public boolean canPlaceItemThroughFace(int slot, ItemStack stack, Direction side) {
        return this.canPlaceItem(slot, stack);
    }

    @Override
    public boolean canTakeItemThroughFace(int slot, ItemStack stack, Direction side) {
        return side != Direction.DOWN ? false : this.facing() == Direction.DOWN || !this.matches(stack);
    }

    @Override
    public boolean canPlaceItem(int slot, ItemStack stack) {
        return this.facing() != Direction.DOWN || this.filter.isEmpty() || this.matches(stack);
    }

    public static void serverTick(Level level, BlockPos pos, BlockState state, SorterHopperBlockEntity be) {
        ItemPassMemory.tick(level, pos, state, be, be);
        if (be.wasEmpty && !be.isEmpty() && !dev.stone.solsmod.FastHoppers.isFast(level, pos)) {
            be.cooldown = 8; // like plain hoppers: the first item to come in waits, or it's gone before a comparator sees it
        }
        be.cooldown--;
        if (be.cooldown <= 0 && state.getValue(HopperBlock.ENABLED)) {
            be.cooldown = 0;
            boolean moved = false;
            if (!be.isEmpty()) {
                moved = be.eject(level, pos);
                if (moved) {
                    ItemPassMemory.afterPush(level, pos, be);
                }
            }

            if (!be.isFull()) {
                moved |= HopperBlockEntity.suckInItems(level, be);
            }

            ItemPassMemory.afterMove(level, be, be);
            if (moved) {
                // like plain hoppers: fast unless it's part of redstone (e.g. a comparator reads it), so the comparator sees items
                be.cooldown = dev.stone.solsmod.FastHoppers.isFast(level, pos) ? 1 : 8;
                be.setChanged();
            }
        }
        be.wasEmpty = be.isEmpty();
    }

    private boolean isFull() {
        for (ItemStack s : this.items) {
            if (s.isEmpty() || s.getCount() < s.getMaxStackSize()) {
                return false;
            }
        }

        return true;
    }

    private boolean eject(Level level, BlockPos pos) {
        Direction spout = this.facing();

        for (int i = 0; i < this.items.size(); i++) {
            ItemStack stack = this.items.get(i);
            if (!stack.isEmpty()) {
                Direction out = spout != Direction.DOWN && !this.matches(stack) ? Direction.DOWN : spout;
                Container target = HopperBlockEntity.getContainerAt(level, pos.relative(out));
                if (target != null) {
                    ItemStack before = stack.copy();
                    ItemStack left = HopperBlockEntity.addItem(this, target, this.removeItem(i, 1), out.getOpposite());
                    if (left.isEmpty()) {
                        target.setChanged();
                        return true;
                    }

                    this.setItem(i, before);
                }
            }
        }

        return false;
    }

    @Override
    public int getContainerSize() {
        return this.items.size();
    }

    @Override
    protected NonNullList<ItemStack> getItems() {
        return this.items;
    }

    @Override
    protected void setItems(NonNullList<ItemStack> items) {
        this.items = items;
    }

    @Override
    protected Component getDefaultName() {
        return dev.stone.solsmod.SolsPolymer.named("block.solsmod.sorter_hopper");
    }

    @Override
    protected AbstractContainerMenu createMenu(int id, Inventory inv) {
        return new SorterMenu(id, inv, this);
    }

    @Override
    public double getLevelX() {
        return this.worldPosition.getX() + 0.5;
    }

    @Override
    public double getLevelY() {
        return this.worldPosition.getY() + 0.5;
    }

    @Override
    public double getLevelZ() {
        return this.worldPosition.getZ() + 0.5;
    }

    @Override
    public boolean isGridAligned() {
        return true;
    }

    @Override
    protected void loadAdditional(ValueInput input) {
        super.loadAdditional(input);
        this.items = NonNullList.withSize(this.getContainerSize(), ItemStack.EMPTY);
        if (!this.tryLoadLootTable(input)) {
            ContainerHelper.loadAllItems(input, this.items);
        }

        this.cooldown = input.getIntOr("TransferCooldown", -1);
        this.filter.clear();
        this.filter.addAll(input.<List<ItemStack>>read("entries", LIST).orElse(List.of()));
        if (this.filter.isEmpty()) {
            input.<List<net.minecraft.world.item.Item>>read("filter", OLD_LIST).orElse(List.of()).forEach(i -> this.filter.add(new ItemStack(i)));
        }

        this.match = input.getIntOr("match", 0);
    }

    @Override
    protected void saveAdditional(ValueOutput output) {
        super.saveAdditional(output);
        if (!this.trySaveLootTable(output)) {
            ContainerHelper.saveAllItems(output, this.items);
        }

        output.putInt("TransferCooldown", this.cooldown);
        output.store("entries", LIST, this.filter);
        output.putInt("match", this.match);
    }
}
