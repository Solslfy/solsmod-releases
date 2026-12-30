package dev.stone.solsmod.galaxy;

import dev.stone.solsmod.ClickMenu;
import dev.stone.solsmod.sub.SubServers;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import net.minecraft.ChatFormatting;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

/**
 * The kit shop: a kit is bought once with diamonds and can then be taken again and again, each with its own cooldown. It
 * belongs to an age, and nothing in it is from a later one. Which ones someone has is saved with their civilization
 * (`Civ.kits`) and stays when they start over. No kit has diamonds in it, or it would pay for itself.
 */
enum Kit {
    SETTLER("Settler Kit", Age.BASIC, 6, 20, "Tools and food to get going",
        item("iron_pickaxe", 1), item("iron_axe", 1), item("iron_shovel", 1), item("cooked_beef", 32), item("torch", 32)),
    BUILDER("Builder Kit", Age.BASIC, 8, 30, "For your house and your walls",
        item("stone_bricks", 128), item("oak_planks", 64), item("glass", 32), item("lantern", 8), item("ladder", 16)),
    MINER("Miner Kit", Age.INDUSTRIAL, 12, 60, "Gets the ore out of a planet",
        gear(Gear.DRILL, 1), gear(Gear.REFINERY, 1), item("coal", 32), item("chest", 4)),
    METAL("Metal Kit", Age.INDUSTRIAL, 24, 60, "Metals for the workshop",
        item("iron_ingot", 64), item("copper_ingot", 32), item("redstone", 32), item("gold_ingot", 8)),
    SOLDIER("Soldier Kit", Age.MILITARY, 20, 45, "Ready to fight again after you died",
        gear(Gear.ARMOR, 1), gear(Gear.RIFLE, 1), gear(Gear.AMMO, 64), gear(Gear.GRENADE, 4), item("cooked_beef", 16)),
    DEFENDER("Defender Kit", Age.MILITARY, 28, 90, "Holds off an invasion",
        gear(Gear.TURRET, 2), gear(Gear.SNIPER, 1), gear(Gear.AMMO, 32), gear(Gear.LAUNCHER, 1), gear(Gear.ROCKET, 4)),
    REACTOR("Reactor Kit", Age.NUCLEAR, 32, 90, "Keeps a reactor running, and you safe",
        gear(Gear.HAZMAT, 1), gear(Gear.FUEL_ROD, 6), item("water_bucket", 2)),
    BULWARK("Bulwark Kit", Age.NUCLEAR, 40, 180, "A new set of power armor",
        gear(Gear.BULWARK, 1), gear(Gear.FUEL_ROD, 2)),
    PILOT("Pilot Kit", Age.SPACE, 36, 60, "Fuel and repairs for your ship",
        item("coal_block", 8), item("iron_ingot", 32), gear(Gear.RIFLE, 1), gear(Gear.AMMO, 64), item("cooked_beef", 16)),
    RAIDER("Raider Kit", Age.GALACTIC, 48, 120, "Everything to land on someone's planet",
        gear(Gear.PLASMA, 1), gear(Gear.DESIGNATOR, 2), gear(Gear.LAUNCHER, 1), gear(Gear.ROCKET, 8), item("golden_apple", 4)),
    VANGUARD("Vanguard Kit", Age.GALACTIC, 64, 240, "A new set of power armor",
        gear(Gear.VANGUARD, 1), gear(Gear.FUSION_CORE, 1)),
    QUANTUM("Quantum Kit", Age.QUANTUM, 56, 120, "A Railgun, and metals for the big machines",
        gear(Gear.RAILGUN, 1), gear(Gear.FUSION_CORE, 1), item("iron_ingot", 64), item("quartz", 32)),
    SIEGE("Siege Kit", Age.STELLAR, 64, 180, "Breaks a defended planet",
        gear(Gear.RAILGUN, 1), gear(Gear.DESIGNATOR, 4), gear(Gear.LAUNCHER, 1), gear(Gear.ROCKET, 16), gear(Gear.TURRET, 2)),
    TITAN("Titan Kit", Age.INFINITY, 96, 240, "A new set of the strongest power armor",
        gear(Gear.POWER_ARMOR, 1), gear(Gear.FUSION_CORE, 2));

    /** So many of something from the workshop (`gear`), or of a normal item. */
    record Thing(Gear gear, String item, int count) {
        String title() {
            String name = this.gear != null ? this.gear.title : new ItemStack(BuiltInRegistries.ITEM.getValue(Identifier.withDefaultNamespace(this.item))).getHoverName().getString();
            return this.count == 1 ? name : this.count + " " + name;
        }

        List<ItemStack> stacks(HolderLookup.Provider registries) {
            if (this.gear != null && this.count == 1) {
                return this.gear.stacks(registries).stream().map(s -> s.getCount() == 1 ? s : s.copyWithCount(1)).toList();
            }
            ItemStack one = this.gear != null ? this.gear.stack() : new ItemStack(BuiltInRegistries.ITEM.getValue(Identifier.withDefaultNamespace(this.item)));
            List<ItemStack> out = new ArrayList<>();
            for (int left = this.count; left > 0; left -= one.getMaxStackSize()) {
                out.add(one.copyWithCount(Math.min(left, one.getMaxStackSize())));
            }
            return out;
        }
    }

    final String title;
    final Age age;
    /** In diamonds, once. */
    final int price;
    /** Minutes until it can be taken again: real ones, also while they're away. */
    final int minutes;
    final String about;
    final List<Thing> things;

    Kit(String title, Age age, int price, int minutes, String about, Thing... things) {
        this.title = title;
        this.age = age;
        this.price = price;
        this.minutes = minutes;
        this.about = about;
        this.things = List.of(things);
    }

    private static Thing item(String id, int count) {
        return new Thing(null, id, count);
    }

    private static Thing gear(Gear g, int count) {
        return new Thing(g, null, count);
    }

    String id() {
        return this.name().toLowerCase(Locale.ROOT);
    }

    List<ItemStack> stacks(HolderLookup.Provider registries) {
        return this.things.stream().flatMap(t -> t.stacks(registries).stream()).toList();
    }

    private Cost cost() {
        return new Cost("diamond", this.price);
    }

    // ------------------------------------------------------------------ buying and taking

    boolean owns(Civ c) {
        return c.kits.containsKey(this.id());
    }

    /** Milliseconds until this civilization can take it again (0: right now). Never more than its cooldown, also when the server's clock was wrong. */
    long left(Civ c) {
        long now = System.currentTimeMillis();
        return Math.clamp(c.kits.getOrDefault(this.id(), 0L) - now, 0L, this.minutes * 60_000L);
    }

    private boolean unlocked(ServerPlayer p, Civ c) {
        return p.isCreative() || this.age.ordinal() <= c.age.ordinal();
    }

    /** A click on it: buys it, or takes it. Says what happened. */
    boolean click(ServerPlayer p, Galaxy g) {
        Civ c = g.civ(p);
        if (!this.unlocked(p, c)) {
            Galaxy.say(p, "The " + this.title + " unlocks in the " + this.age.title + (this.owns(c) ? ". It's still yours" : ""), ChatFormatting.RED);
            return false;
        }
        return this.owns(c) ? this.take(p, g, c) : this.buy(p, g, c);
    }

    private boolean buy(ServerPlayer p, Galaxy g, Civ c) {
        if (!Cost.pay(p, List.of(this.cost()))) {
            Galaxy.say(p, "The " + this.title + " costs " + this.price + " diamonds. You have " + this.cost().has(p), ChatFormatting.RED);
            return false;
        }
        SubServers.savePlayer(p); // first what they paid: a crash in between never leaves them both the kit and the diamonds
        c.kits.put(this.id(), 0L);
        g.changed();
        g.save(true);
        Galaxy.say(p, "The " + this.title + " is yours for good. Click it again to take it, every " + time(this.minutes * 60_000L), ChatFormatting.GREEN);
        return true;
    }

    private boolean take(ServerPlayer p, Galaxy g, Civ c) {
        long left = this.left(c);
        if (left > 0) {
            Galaxy.say(p, "You can take the " + this.title + " again in " + time(left), ChatFormatting.RED);
            return false;
        }
        List<ItemStack> all = this.stacks(p.registryAccess());
        int free = 0;
        for (int i = 0; i < Inventory.INVENTORY_SIZE; i++) {
            free += p.getInventory().getItem(i).isEmpty() ? 1 : 0;
        }
        if (free < all.size()) {
            Galaxy.say(p, "Make room in your inventory first: the " + this.title + " needs " + all.size() + " free slots, and you have " + (free == 0 ? "none" : free), ChatFormatting.RED);
            return false;
        }
        c.kits.put(this.id(), System.currentTimeMillis() + this.minutes * 60_000L);
        g.changed();
        g.save(true); // first that it was taken: a crash in between never gives it twice
        all.forEach(s -> Gear.give(p, s));
        SubServers.savePlayer(p);
        Galaxy.say(p, "You took the " + this.title + ". You can take it again in " + time(this.minutes * 60_000L), ChatFormatting.GREEN);
        return true;
    }

    static String time(long millis) {
        long s = (millis + 999) / 1000;
        long m = (s + 59) / 60;
        return s < 60 ? s + (s == 1 ? " second" : " seconds") : m >= 60 ? m / 60 + (m / 60 == 1 ? " hour" : " hours") + (m % 60 == 0 ? "" : " and " + m % 60 + " minutes") : m == 1 ? "1 minute" : m + " minutes";
    }

    // ------------------------------------------------------------------ the shop

    static final int BACK = 45;
    static final int INFO = 49;
    static final int CLOSE = 53;

    /** The ages that have kits, two in a row of the shop. */
    static List<Age> ages() {
        return Arrays.stream(Age.values()).filter(a -> Arrays.stream(values()).anyMatch(k -> k.age == a)).toList();
    }

    /** Where it is in the shop: right of its age. */
    int slot() {
        int i = ages().indexOf(this.age);
        return i / 2 * 9 + i % 2 * 5 + 1 + Arrays.stream(values()).filter(k -> k.age == this.age).toList().indexOf(this);
    }

    static void open(ServerPlayer p, Galaxy g) {
        ClickMenu.open(p, "Kits: bought once, yours for good", 6, () -> Galaxy.around(p.level()) == g && g.home(g.civ(p)) != null, m -> draw(p, g, m));
    }

    private static void draw(ServerPlayer p, Galaxy g, ClickMenu m) {
        Civ c = g.civ(p);
        List<Age> ages = ages();
        for (int i = 0; i < ages.size(); i++) {
            Age a = ages.get(i);
            boolean have = p.isCreative() || a.ordinal() <= c.age.ordinal();
            ItemStack icon = new ItemStack(have ? a.icon : Items.STRUCTURE_VOID);
            m.button(i / 2 * 9 + i % 2 * 5, MissileMenu.icon(icon, a.title, have ? ChatFormatting.GREEN : ChatFormatting.DARK_GRAY,
                List.of(Gear.line(have ? "Its kits are next to this" : "You're not there yet", ChatFormatting.GRAY)), false), () -> { });
        }
        for (Kit k : values()) {
            boolean open = k.unlocked(p, c);
            boolean owns = k.owns(c);
            long left = k.left(c);
            int has = k.cost().has(p);
            boolean pays = has >= k.price || p.isCreative();
            List<Component> lore = new ArrayList<>();
            lore.add(Gear.line(k.about, ChatFormatting.GRAY));
            lore.add(Component.empty());
            k.things.forEach(t -> lore.add(Gear.line("+ " + t.title(), ChatFormatting.WHITE)));
            lore.add(Component.empty());
            if (!owns) {
                lore.add(Gear.line((pays ? "\u2714 " : "\u2718 ") + k.price + " diamonds" + (pays ? "" : " (you have " + has + ")") + ", only once", pays ? ChatFormatting.GREEN : ChatFormatting.RED));
            }
            lore.add(Gear.line("Take it every " + time(k.minutes * 60_000L), ChatFormatting.DARK_AQUA));
            lore.add(!open ? Gear.line("Unlocks in the " + k.age.title + (owns ? ". It's still yours" : ""), ChatFormatting.DARK_GRAY)
                : !owns ? Gear.line(pays ? "Click to buy it" : "You still need more diamonds", pays ? ChatFormatting.YELLOW : ChatFormatting.RED)
                : left > 0 ? Gear.line("Ready again in " + time(left), ChatFormatting.RED) : Gear.line("Click to take it", ChatFormatting.YELLOW));
            ItemStack icon = open ? k.icon() : new ItemStack(Items.STRUCTURE_VOID);
            m.button(k.slot(), MissileMenu.icon(icon, k.title, !open ? ChatFormatting.DARK_GRAY : !owns ? ChatFormatting.GOLD : left > 0 ? ChatFormatting.GRAY : ChatFormatting.GREEN, lore, open && owns && left == 0), () -> {
                boolean done = k.click(p, g);
                p.level().playSound(null, p.blockPosition(), done ? SoundEvents.ITEM_PICKUP : SoundEvents.UI_BUTTON_CLICK.value(), SoundSource.PLAYERS, 0.5F, done ? 0.8F : 0.5F);
            });
        }
        m.button(BACK, MissileMenu.icon(new ItemStack(Items.ARROW), "Back", ChatFormatting.YELLOW, List.of(), false), () -> GalaxyMenu.open(p, g, GalaxyMenu.Page.MAIN));
        m.button(INFO, MissileMenu.icon(new ItemStack(Items.DIAMOND), "You have " + new Cost("diamond", 1).has(p) + " diamonds", ChatFormatting.AQUA, List.of(
            Gear.line("Pay for a kit once, then take it as often as you like.", ChatFormatting.GRAY), Gear.line("Each has its own time to wait, also while you're away.", ChatFormatting.GRAY),
            Gear.line("They stay yours when you start over.", ChatFormatting.GRAY)), false), () -> { });
        m.button(CLOSE, MissileMenu.icon(new ItemStack(Items.BARRIER), "Close", ChatFormatting.RED, List.of(), false), p::closeContainer);
        m.refresh(20);
    }

    /** It looks like the first thing in it. */
    private ItemStack icon() {
        ItemStack s = this.things.getFirst().gear() != null ? this.things.getFirst().gear().stack() : this.things.getFirst().stacks(null).getFirst();
        s.remove(DataComponents.CUSTOM_DATA);
        return s;
    }
}
