package dev.stone.solsmod.pearl;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.world.Container;
import net.minecraft.world.ContainerHelper;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.FallingBlock;
import net.minecraft.world.level.block.state.BlockState;

public final class NpcInventory {
    public static final int SIZE = 36;
    public static final AttachmentType<List<ItemStack>> INV = AttachmentRegistry.createPersistent(
        Identifier.fromNamespaceAndPath("solsmod", "npc_inventory"), ItemStack.OPTIONAL_CODEC.listOf()
    );

    public static void init() {
    }

    public static List<ItemStack> of(LivingEntity e) {
        List<ItemStack> inv = (List<ItemStack>)e.getAttached(INV);
        if (inv == null || inv.size() != 36 || !(inv instanceof ArrayList)) {
            List<ItemStack> fresh = new ArrayList<>();

            for (int i = 0; i < 36; i++) {
                fresh.add(inv != null && i < inv.size() ? inv.get(i) : ItemStack.EMPTY);
            }

            e.setAttached(INV, fresh);
            inv = fresh;
        }

        return inv;
    }

    public static void set(LivingEntity e, List<ItemStack> items) {
        List<ItemStack> copy = new ArrayList<>();

        for (int i = 0; i < 36; i++) {
            copy.add(i < items.size() ? items.get(i).copy() : ItemStack.EMPTY);
        }

        e.setAttached(INV, copy);
    }

    public static boolean buildable(ItemStack s) {
        if (!(s.getItem() instanceof BlockItem bi)) {
            return false;
        } else {
            BlockState var3 = bi.getBlock().defaultBlockState();
            return !(bi.getBlock() instanceof FallingBlock)
                && !var3.hasBlockEntity()
                && var3.isCollisionShapeFullBlock(EmptyBlockGetter.INSTANCE, BlockPos.ZERO);
        }
    }

    public static boolean has(LivingEntity e, Predicate<ItemStack> what) {
        if (e instanceof Player) {
            return true;
        } else {
            for (ItemStack s : of(e)) {
                if (!s.isEmpty() && what.test(s)) {
                    return true;
                }
            }

            return false;
        }
    }

    public static ItemStack takeOne(LivingEntity e, Predicate<ItemStack> what) {
        if (e instanceof Player) {
            return new ItemStack(Items.COBBLESTONE);
        } else {
            List<ItemStack> inv = of(e);

            for (int i = 0; i < 36; i++) {
                ItemStack s = inv.get(i);
                if (!s.isEmpty() && what.test(s)) {
                    ItemStack one = s.copyWithCount(1);
                    s.shrink(1);
                    if (s.isEmpty()) {
                        inv.set(i, ItemStack.EMPTY);
                    }

                    return one;
                }
            }

            return ItemStack.EMPTY;
        }
    }

    public static int count(LivingEntity e, Item item) {
        int n = 0;

        for (ItemStack s : of(e)) {
            if (s.is(item)) {
                n += s.getCount();
            }
        }

        return n;
    }

    public static ItemStack add(LivingEntity e, ItemStack stack) {
        if (e instanceof Player p) {
            p.getInventory().add(stack);
            return stack;
        } else {
            List<ItemStack> inv = of(e);

            for (int i = 0; i < 36 && !stack.isEmpty(); i++) {
                ItemStack s = inv.get(i);
                if (!s.isEmpty() && ItemStack.isSameItemSameComponents(s, stack) && s.getCount() < s.getMaxStackSize()) {
                    int move = Math.min(stack.getCount(), s.getMaxStackSize() - s.getCount());
                    s.grow(move);
                    stack.shrink(move);
                }
            }

            for (int ix = 0; ix < 36 && !stack.isEmpty(); ix++) {
                if (inv.get(ix).isEmpty()) {
                    inv.set(ix, stack.copy());
                    stack.setCount(0);
                }
            }

            return stack;
        }
    }

    public static float toolSpeed(LivingEntity e, BlockState state) {
        float best = Math.max(1.0F, e.getMainHandItem().getDestroySpeed(state));
        if (!(e instanceof Player)) {
            for (ItemStack s : of(e)) {
                if (!s.isEmpty()) {
                    best = Math.max(best, s.getDestroySpeed(state));
                }
            }
        } else {
            best = Math.max(best, 6.0F);
        }

        return best;
    }

    public static Container container(final List<ItemStack> items, final Runnable changed) {
        return new Container() {
            @Override
            public int getContainerSize() {
                return 36;
            }

            @Override
            public boolean isEmpty() {
                return items.stream().allMatch(ItemStack::isEmpty);
            }

            @Override
            public ItemStack getItem(int slot) {
                return items.get(slot);
            }

            @Override
            public ItemStack removeItem(int slot, int amount) {
                ItemStack r = ContainerHelper.removeItem(items, slot, amount);
                changed.run();
                return r;
            }

            @Override
            public ItemStack removeItemNoUpdate(int slot) {
                return ContainerHelper.takeItem(items, slot);
            }

            @Override
            public void setItem(int slot, ItemStack stack) {
                items.set(slot, stack);
                changed.run();
            }

            @Override
            public void setChanged() {
                changed.run();
            }

            @Override
            public boolean stillValid(Player player) {
                return true;
            }

            @Override
            public void clearContent() {
                for (int i = 0; i < 36; i++) {
                    items.set(i, ItemStack.EMPTY);
                }

                changed.run();
            }
        };
    }

    private NpcInventory() {
    }
}
