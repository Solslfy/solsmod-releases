package dev.stone.solsmod.galaxy;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.StringTag;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.ItemContainerContents;

/**
 * What's left of worth of one planet that was destroyed, on its way into shulker boxes. Only counted here: a box is made
 * when someone takes it, so a whole planet takes a few lines in the save file.
 */
final class Haul {
    /** What one planet gives at most, in shulker boxes. */
    static final int MOST_BOXES = 40;
    static final int BOX = 27;
    private static final int MOST_STACKS = MOST_BOXES * BOX;
    /** Plain rock and dirt: so many of each kind, and so many stacks of all of it together. */
    static final int ROCK_EACH = 512;
    private static final int ROCK_STACKS = BOX;
    /** All the things with a name, enchantments or something in them together, in bytes. */
    private static final int MOST_BYTES = 2_000_000;

    /** The next box, or one thing that doesn't fit in a box. */
    record Box(List<ItemStack> things) {
        boolean loose() {
            return this.things.size() == 1 && !this.things.get(0).getItem().canFitInsideContainerItems();
        }

        int count() {
            return this.things.stream().mapToInt(ItemStack::getCount).sum();
        }

        boolean same(Box other) {
            if (this.things.size() != other.things.size()) {
                return false;
            }
            for (int i = 0; i < this.things.size(); i++) {
                if (!ItemStack.matches(this.things.get(i), other.things.get(i))) {
                    return false;
                }
            }
            return true;
        }
    }

    final int id;
    /** Whoever destroyed the planet. */
    final UUID owner;
    /** The Planet Cracker whose hold it's in, or -1: then its owner gets it with /galaxy salvage. */
    int ship;
    final int planet;
    final String name;
    /** The planet is cleared away completely: nothing more comes. */
    boolean done;
    private final Map<Item, Integer> plain = new TreeMap<>(Comparator.comparingInt(Haul::rank).thenComparing(i -> BuiltInRegistries.ITEM.getKey(i)));
    private final List<ItemStack> special = new ArrayList<>();
    /** The ships and machines that are in it already: one that's read from an older copy of the world doesn't count again. */
    private final Set<String> rigs = new HashSet<>();
    private int stacks;
    private int bytes;
    /** Something didn't fit any more. */
    boolean full;
    /** Goes up whenever something in it changes, so open menus show it. */
    int version;

    Haul(int id, UUID owner, int ship, int planet, String name) {
        this.id = id;
        this.owner = owner;
        this.ship = ship;
        this.planet = planet;
        this.name = name;
    }

    // ------------------------------------------------------------------ putting things in

    private static final List<String> BEST = List.of("netherite", "ancient_debris", "diamond", "emerald", "nether_star", "beacon", "raw_", "_ingot", "gold", "iron", "copper", "redstone",
        "lapis", "quartz", "coal", "amethyst");

    /** What's best comes first: in the first boxes. */
    private static int rank(Item item) {
        if (Salvage.rock(item)) {
            return 100;
        }
        String id = BuiltInRegistries.ITEM.getKey(item).getPath();
        for (int i = 0; i < BEST.size(); i++) {
            if (id.contains(BEST.get(i))) {
                return i;
            }
        }
        return 50;
    }

    private static int stacksOf(int count, int each) {
        return (count + each - 1) / each;
    }

    /** Rock and dirt stop counting at some point: is there enough of this? */
    boolean enoughRock(Item rock) {
        return this.plain.getOrDefault(rock, 0) >= ROCK_EACH;
    }

    void add(ItemStack s, HolderLookup.Provider registries) {
        if (s.isEmpty()) {
            return;
        }
        this.version++;
        if (s.getComponentsPatch().isEmpty() && s.getItem().canFitInsideContainerItems()) {
            this.add(s.getItem(), s.getCount());
            return;
        }
        ItemStack left = s.copy();
        for (ItemStack there : this.special) {
            if (left.isEmpty()) {
                return;
            }
            if (ItemStack.isSameItemSameComponents(there, left)) {
                int more = Math.min(left.getCount(), there.getMaxStackSize() - there.getCount());
                there.grow(more);
                left.shrink(more);
            }
        }
        while (!left.isEmpty()) {
            int size = this.stacks < MOST_STACKS || this.lessRock() ? tag(left, registries).sizeInBytes() : MOST_BYTES;
            if (this.bytes + size > MOST_BYTES) {
                this.full = true;
                return;
            }
            this.special.add(left.split(left.getMaxStackSize()));
            this.stacks++;
            this.bytes += size;
        }
    }

    private void add(Item item, int count) {
        int each = item.getDefaultMaxStackSize();
        int has = this.plain.getOrDefault(item, 0);
        if (Salvage.rock(item)) {
            count = Math.min(count, ROCK_EACH - has);
        }
        while (count > 0) {
            // to the end of the stack that's begun, or one new one
            int room = has % each == 0 ? 0 : each - has % each;
            if (room == 0) {
                boolean rock = Salvage.rock(item);
                if (rock ? this.rockStacks() >= ROCK_STACKS || this.stacks >= MOST_STACKS : this.stacks >= MOST_STACKS && !this.lessRock()) {
                    this.full |= !rock;
                    return;
                }
                this.stacks++;
                room = each;
            }
            int more = Math.min(room, count);
            has += more;
            count -= more;
            this.plain.put(item, has);
        }
    }

    private int rockStacks() {
        return this.plain.entrySet().stream().filter(e -> Salvage.rock(e.getKey())).mapToInt(e -> stacksOf(e.getValue(), e.getKey().getDefaultMaxStackSize())).sum();
    }

    /** Throws a stack of rock out again to make room for something better. False when there's none. */
    private boolean lessRock() {
        for (Map.Entry<Item, Integer> e : List.copyOf(this.plain.entrySet())) {
            if (Salvage.rock(e.getKey())) {
                this.remove(e.getKey(), e.getKey().getDefaultMaxStackSize());
                return true;
            }
        }
        return false;
    }

    private void remove(Item item, int count) {
        int each = item.getDefaultMaxStackSize();
        int has = this.plain.getOrDefault(item, 0);
        int left = Math.max(0, has - count);
        this.stacks -= stacksOf(has, each) - stacksOf(left, each);
        if (left == 0) {
            this.plain.remove(item);
        } else {
            this.plain.put(item, left);
        }
    }

    /** A ship or machine from the planet, packed up as it was. Each only once. */
    boolean addRig(String ship, ItemStack packed, HolderLookup.Provider registries) {
        if (!this.rigs.add(ship)) {
            return false;
        }
        this.add(packed, registries);
        return true;
    }

    // ------------------------------------------------------------------ taking things out

    boolean isEmpty() {
        return this.stacks == 0;
    }

    /** Everything in it as it goes into the boxes, one after another. */
    List<ItemStack> things() {
        List<ItemStack> out = new ArrayList<>();
        List<ItemStack> last = new ArrayList<>();
        boolean specials = false;
        for (Map.Entry<Item, Integer> e : this.plain.entrySet()) {
            if (!specials && rank(e.getKey()) >= 50) {
                this.special.forEach(s -> out.add(s.copy())); // gear, tools and books: after the ore, before the building blocks
                specials = true;
            }
            int each = e.getKey().getDefaultMaxStackSize();
            for (int left = e.getValue(); left > 0; left -= each) {
                (Salvage.rock(e.getKey()) ? last : out).add(new ItemStack(e.getKey(), Math.min(each, left)));
            }
        }
        if (!specials) {
            this.special.forEach(s -> out.add(s.copy()));
        }
        out.addAll(last);
        return out;
    }

    List<Box> boxes() {
        List<Box> loose = new ArrayList<>();
        List<Box> out = new ArrayList<>();
        List<ItemStack> now = new ArrayList<>();
        for (ItemStack s : this.things()) {
            if (!s.getItem().canFitInsideContainerItems()) {
                loose.add(new Box(List.of(s)));
                continue;
            }
            now.add(s);
            if (now.size() == BOX) {
                out.add(new Box(now));
                now = new ArrayList<>();
            }
        }
        if (!now.isEmpty()) {
            out.add(new Box(now));
        }
        out.addAll(loose);
        return out;
    }

    /** What someone gets in their hand for this box. */
    ItemStack stack(Box box) {
        if (box.loose()) {
            return box.things().get(0).copy();
        }
        ItemStack s = new ItemStack(Items.DYED_SHULKER_BOX.pick(net.minecraft.world.item.DyeColor.CYAN));
        s.set(DataComponents.CUSTOM_NAME, Gear.line("Salvage from " + this.name, ChatFormatting.GOLD));
        s.set(DataComponents.CONTAINER, ItemContainerContents.fromItems(box.things()));
        return s;
    }

    /** Takes exactly what's in this box out of it. The box has to be one it gave just now (`boxes`). */
    void take(Box box) {
        this.version++;
        for (ItemStack s : box.things()) {
            if (s.getComponentsPatch().isEmpty() && s.getItem().canFitInsideContainerItems()) {
                this.remove(s.getItem(), s.getCount());
                continue;
            }
            for (int i = 0; i < this.special.size(); i++) {
                ItemStack there = this.special.get(i);
                if (there.getCount() == s.getCount() && ItemStack.isSameItemSameComponents(there, s)) {
                    this.special.remove(i);
                    this.stacks--;
                    break;
                }
            }
        }
    }

    int count(Item item) {
        return this.plain.getOrDefault(item, 0) + this.special.stream().filter(s -> s.is(item)).mapToInt(ItemStack::getCount).sum();
    }

    // ------------------------------------------------------------------ saving

    private static CompoundTag tag(ItemStack s, HolderLookup.Provider registries) {
        CompoundTag t = new CompoundTag();
        t.store("item", ItemStack.CODEC, registries.createSerializationContext(NbtOps.INSTANCE), s);
        return t;
    }

    CompoundTag save(HolderLookup.Provider registries) {
        CompoundTag t = new CompoundTag();
        t.putInt("id", this.id);
        t.putString("owner", this.owner.toString());
        t.putInt("ship", this.ship);
        t.putInt("planet", this.planet);
        t.putString("name", this.name);
        t.putBoolean("done", this.done);
        t.putBoolean("full", this.full);
        CompoundTag counts = new CompoundTag();
        this.plain.forEach((item, n) -> counts.putInt(BuiltInRegistries.ITEM.getKey(item).toString(), n));
        t.put("items", counts);
        ListTag list = new ListTag();
        this.special.forEach(s -> list.add(tag(s, registries)));
        t.put("special", list);
        ListTag ships = new ListTag();
        this.rigs.forEach(r -> ships.add(StringTag.valueOf(r)));
        t.put("rigs", ships);
        return t;
    }

    static Haul load(CompoundTag t, HolderLookup.Provider registries) {
        UUID owner = Galaxy.uuid(t.getStringOr("owner", ""));
        if (owner == null) {
            return null;
        }
        Haul h = new Haul(t.getIntOr("id", 0), owner, t.getIntOr("ship", -1), t.getIntOr("planet", -1), t.getStringOr("name", "?"));
        h.done = t.getBooleanOr("done", true);
        h.full = t.getBooleanOr("full", false);
        CompoundTag counts = t.getCompoundOrEmpty("items");
        for (String key : counts.keySet()) {
            Identifier id = Identifier.tryParse(key);
            Item item = id == null ? Items.AIR : BuiltInRegistries.ITEM.getValue(id);
            int n = counts.getIntOr(key, 0);
            if (item != Items.AIR && n > 0) {
                h.plain.put(item, n);
                h.stacks += stacksOf(n, item.getDefaultMaxStackSize());
            }
        }
        for (var e : t.getListOrEmpty("special")) {
            if (e instanceof CompoundTag c) {
                c.read("item", ItemStack.CODEC, registries.createSerializationContext(NbtOps.INSTANCE)).ifPresent(s -> {
                    h.special.add(s);
                    h.stacks++;
                    h.bytes += c.sizeInBytes();
                });
            }
        }
        ListTag ships = t.getListOrEmpty("rigs");
        for (int i = 0; i < ships.size(); i++) {
            h.rigs.add(ships.getStringOr(i, ""));
        }
        return h;
    }
}
