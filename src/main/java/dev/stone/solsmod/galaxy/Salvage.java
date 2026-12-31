package dev.stone.solsmod.galaxy;

import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.Container;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.decoration.HangingEntity;
import net.minecraft.world.entity.decoration.ItemFrame;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.ContainerEntity;
import net.minecraft.world.entity.vehicle.VehicleEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.ShulkerBoxBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.CampfireBlockEntity;
import net.minecraft.world.level.block.entity.LecternBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.phys.AABB;

/**
 * Goes through a chunk of a planet right before it's blown up, and counts what's really there: ore as what it drops,
 * blocks people put there as themselves, what's in chests and lies around, and only so much plain rock and dirt.
 */
final class Salvage {
    /** What one block of a kind gives, or null when that has to be looked up for each. */
    private record Worth(boolean ore, boolean nothing, List<ItemStack> each) {
    }

    private static final Map<BlockState, Worth> KNOWN = new IdentityHashMap<>();
    private static final Set<Item> ROCKS = new HashSet<>(List.of(Items.STONE, Items.COBBLESTONE, Items.DEEPSLATE, Items.COBBLED_DEEPSLATE, Items.DIRT, Items.COARSE_DIRT, Items.ROOTED_DIRT,
        Items.GRASS_BLOCK, Items.PODZOL, Items.MYCELIUM, Items.MUD, Items.GRAVEL, Items.SAND, Items.RED_SAND, Items.ANDESITE, Items.DIORITE, Items.GRANITE, Items.TUFF, Items.CALCITE,
        Items.DRIPSTONE_BLOCK, Items.SANDSTONE, Items.RED_SANDSTONE, Items.NETHERRACK, Items.BASALT, Items.SMOOTH_BASALT, Items.BLACKSTONE, Items.SNOWBALL, Items.SNOW_BLOCK, Items.SNOW, Items.ICE,
        Items.PACKED_ICE, Items.CLAY_BALL, Items.CLAY, Items.TERRACOTTA, Items.FLINT, Items.MOSS_BLOCK, Items.MAGMA_BLOCK));

    static boolean rock(Item item) {
        return ROCKS.contains(item);
    }

    private static ItemStack pick(HolderLookup.Provider registries, boolean silk) {
        ItemStack s = new ItemStack(Items.NETHERITE_PICKAXE);
        if (silk) {
            s.enchant(registries.lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.SILK_TOUCH), 1);
        }
        return s;
    }

    private static Worth worth(ServerLevel level, BlockState s, BlockPos pos) {
        if (Rig.isOre(s)) {
            return new Worth(true, false, null);
        }
        if (!s.getFluidState().isEmpty() && s.getBlock().asItem() == Items.AIR || s.is(BlockTags.LEAVES)) {
            return new Worth(false, true, null);
        }
        if (s.hasBlockEntity()) {
            return new Worth(false, false, null);
        }
        // as it is where a block of it was, and as rock without the grass on it
        List<ItemStack> self = Block.getDrops(s, level, pos, null, null, pick(level.registryAccess(), true));
        boolean rock = !self.isEmpty() && self.stream().allMatch(d -> rock(d.getItem()));
        List<ItemStack> each = rock ? Block.getDrops(s, level, pos, null, null, pick(level.registryAccess(), false)) : self;
        return new Worth(false, each.isEmpty(), each);
    }

    /** Counts this whole chunk, and empties its chests: what was counted is nowhere else any more. */
    static void collect(ServerLevel level, Planet planet, LevelChunk chunk, Haul haul, Set<UUID> taken) {
        HolderLookup.Provider registries = level.registryAccess();
        ItemStack plain = pick(registries, false);
        ItemStack silk = pick(registries, true);
        PlanetShape shape = planet.shape();
        LevelChunkSection[] sections = chunk.getSections();
        BlockPos.MutableBlockPos pos = new BlockPos.MutableBlockPos();
        for (int i = 0; i < sections.length; i++) {
            if (sections[i].hasOnlyAir()) {
                continue;
            }
            int low = level.getMinY() + i * 16;
            for (int y = low; y < low + 16; y++) {
                for (int x = 0; x < 16; x++) {
                    for (int z = 0; z < 16; z++) {
                        BlockState s = sections[i].getBlockState(x, y - low, z);
                        if (s.isAir()) {
                            continue;
                        }
                        pos.set(chunk.getPos().getMinBlockX() + x, y, chunk.getPos().getMinBlockZ() + z);
                        Worth worth = KNOWN.get(s);
                        if (worth == null) {
                            worth = worth(level, s, pos.immutable());
                            KNOWN.put(s, worth);
                        }
                        if (worth.nothing()) {
                            continue;
                        }
                        if (worth.ore()) {
                            Block.getDrops(s, level, pos, null, null, plain).forEach(d -> haul.add(d, registries));
                            continue;
                        }
                        if (worth.each() == null) {
                            BlockEntity be = chunk.getBlockEntity(pos.immutable());
                            contents(be, s, haul, registries);
                            Block.getDrops(s, level, pos.immutable(), be, null, silk).forEach(d -> haul.add(d, registries));
                            continue;
                        }
                        Item first = worth.each().get(0).getItem();
                        if (rock(first)) {
                            if (!haul.enoughRock(first)) {
                                worth.each().forEach(d -> haul.add(d, registries));
                            }
                            continue;
                        }
                        // what grew there or was made with the planet: its trees are of use, its grass and flowers aren't
                        BlockState made = shape.at(pos.getX() - planet.x(), y, pos.getZ() - planet.z());
                        boolean itsOwn = made != null && made.is(s.getBlock());
                        if (!itsOwn || s.is(BlockTags.LOGS) || !s.getCollisionShape(level, pos).isEmpty()) {
                            worth.each().forEach(d -> haul.add(d, registries));
                        }
                    }
                }
            }
        }
        for (Entity e : level.getEntities((Entity) null, box(level, chunk), e -> !(e instanceof Player))) {
            things(e, haul, registries, taken);
        }
    }

    /** What someone who just died with the planet had on them, before it's saved anywhere as lying around. */
    static void dropped(ServerLevel level, Player p, Haul haul) {
        for (ItemEntity item : level.getEntitiesOfClass(ItemEntity.class, p.getBoundingBox().inflate(2), e -> e.tickCount == 0)) {
            haul.add(item.getItem(), level.registryAccess());
            item.discard();
        }
    }

    /** Something that was counted (`Galaxy.taken`) came back, because the server crashed before its chunk was saved: it goes, with what's in it. */
    static void again(Entity e) {
        if (!e.isRemoved()) {
            if (e instanceof ContainerEntity chest) {
                chest.clearItemStacks();
            }
            e.ejectPassengers();
            e.discard();
        }
    }

    private static void contents(BlockEntity be, BlockState s, Haul haul, HolderLookup.Provider registries) {
        if (be instanceof Container c && !(s.getBlock() instanceof ShulkerBoxBlock)) { // (a shulker box keeps its things in it)
            for (int slot = 0; slot < c.getContainerSize(); slot++) {
                haul.add(c.getItem(slot), registries);
            }
            c.clearContent();
        } else if (be instanceof CampfireBlockEntity fire) {
            fire.getItems().forEach(item -> haul.add(item, registries));
            fire.clearContent();
        } else if (be instanceof LecternBlockEntity lectern) {
            haul.add(lectern.getBook(), registries);
            lectern.clearContent();
        }
    }

    /** What lies around, hangs on the walls or stands there with something in it. */
    private static void things(Entity e, Haul haul, HolderLookup.Provider registries, Set<UUID> taken) {
        if (e.entityTags().contains(Rig.TAG) || e.entityTags().contains(Rig.TEMP)) {
            return; // its ships and machines are counted when they blow up
        }
        if (e instanceof ItemEntity item) {
            haul.add(item.getItem(), registries);
        } else if (e instanceof ItemFrame frame) {
            haul.add(frame.getItem(), registries);
            haul.add(new ItemStack(frame.getType() == net.minecraft.world.entity.EntityTypes.GLOW_ITEM_FRAME ? Items.GLOW_ITEM_FRAME : Items.ITEM_FRAME), registries);
        } else if (e instanceof ArmorStand stand) {
            for (EquipmentSlot slot : EquipmentSlot.values()) {
                haul.add(stand.getItemBySlot(slot), registries);
            }
            haul.add(new ItemStack(Items.ARMOR_STAND), registries);
        } else if (e instanceof HangingEntity || e instanceof VehicleEntity) {
            if (e instanceof ContainerEntity chest) {
                for (int slot = 0; slot < chest.getContainerSize(); slot++) {
                    haul.add(chest.getItem(slot), registries);
                }
                chest.clearItemStacks();
            }
            ItemStack self = e.getPickResult();
            haul.add(self == null ? ItemStack.EMPTY : self, registries);
        } else {
            return;
        }
        taken.add(e.getUUID());
        e.ejectPassengers();
        e.discard();
    }

    static AABB box(ServerLevel level, LevelChunk chunk) {
        return new AABB(chunk.getPos().getMinBlockX(), level.getMinY(), chunk.getPos().getMinBlockZ(), chunk.getPos().getMaxBlockX() + 1, level.getMaxY(), chunk.getPos().getMaxBlockZ() + 1);
    }

    /** A ship or machine that was blown up with its planet, as its item: a bit damaged, but it still works. */
    static ItemStack packed(RigType type, CompoundTag state) {
        CompoundTag t = state.copy();
        t.putFloat("hp", Math.min(t.getFloatOr("hp", type.health), type.health / 2));
        t.remove("ship"); // a new one: the old one is gone
        ItemStack s = type.gear.stack(t);
        s.set(DataComponents.MAX_STACK_SIZE, 1);
        return s;
    }

    private Salvage() {
    }
}
