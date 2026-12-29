package dev.stone.solsmod.galaxy;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.item.equipment.EquipmentAssets;
import net.minecraft.world.item.equipment.Equippable;

/**
 * Everything the galaxy workshop builds. They're all vanilla items with a name and a hidden tag, so players without
 * Solsmod can use them too, and nothing here changes which blocks and items a client has to know.
 */
enum Gear {
    DRILL("Drill Rig", Age.INDUSTRIAL, Items.GRINDSTONE, 1, "Place it: digs the ore out of the planet below it|and puts it in the chest next to it",
        new Cost("iron_ingot", 24), new Cost("copper_ingot", 8), new Cost("redstone", 16)),
    REFINERY("Refinery", Age.INDUSTRIAL, Items.BLAST_FURNACE, 1, "Place it, then right-click it with raw ore:|twice the ingots, for 1 coal per 8 ore",
        new Cost("iron_ingot", 16), new Cost("copper_ingot", 16), new Cost("cobblestone", 32)),
    BUGGY("Buggy", Age.INDUSTRIAL, Items.MINECART, 1, "Place it and get in. Drives where you look (W), 2 seats",
        new Cost("iron_ingot", 24), new Cost("redstone", 8), new Cost("coal", 8)),
    PISTOL("Pistol", Age.MILITARY, Items.IRON_HOE, 1, "Right-click to shoot. Uses Ammo", new Cost("iron_ingot", 8), new Cost("redstone", 2)),
    RIFLE("Assault Rifle", Age.MILITARY, Items.NETHERITE_HOE, 1, "Hold right-click to keep shooting. Uses Ammo", new Cost("iron_ingot", 16), new Cost("redstone", 6)),
    SHOTGUN("Shotgun", Age.MILITARY, Items.IRON_SHOVEL, 1, "Deadly up close. Uses Ammo", new Cost("iron_ingot", 14), new Cost("redstone", 4)),
    SNIPER("Sniper Rifle", Age.MILITARY, Items.DIAMOND_HOE, 1, "Slow, but hits hard from far away. Uses Ammo",
        new Cost("iron_ingot", 18), new Cost("gold_ingot", 4), new Cost("glass", 4)),
    AMMO("Ammo", Age.MILITARY, Items.DISC_FRAGMENT_5, 32, "For every gun except the launcher", new Cost("copper_ingot", 4), new Cost("coal", 2)),
    LAUNCHER("Rocket Launcher", Age.MILITARY, Items.NETHERITE_SHOVEL, 1, "Blows up what it hits. Uses Rockets",
        new Cost("iron_ingot", 24), new Cost("redstone", 8), new Cost("gold_ingot", 4)),
    ROCKET("Rocket", Age.MILITARY, Items.FIREWORK_ROCKET, 4, "For the Rocket Launcher", new Cost("iron_ingot", 4), new Cost("copper_ingot", 4), new Cost("coal", 8)),
    GRENADE("Grenade", Age.MILITARY, Items.FIRE_CHARGE, 4, "Right-click to throw it. Goes off after 2 seconds", new Cost("iron_ingot", 4), new Cost("coal", 8)),
    ARMOR("Combat Armor", Age.MILITARY, Items.DIAMOND_CHESTPLATE, 1, "A full set, as strong as diamond",
        new Cost("iron_ingot", 48), new Cost("copper_ingot", 24), new Cost("gold_ingot", 4)),
    TURRET("Defense Turret", Age.MILITARY, Items.DISPENSER, 1, "Place it: shoots monsters and everyone|on your planet who isn't your friend",
        new Cost("iron_ingot", 24), new Cost("redstone", 12), new Cost("gold_ingot", 4)),
    TANK("Tank", Age.MILITARY, Items.FURNACE_MINECART, 1, "W drives where you look, Space fires the cannon.|Takes the hits for whoever is inside",
        new Cost("iron_ingot", 64), new Cost("redstone", 16), new Cost("coal", 32)),
    PAD("Launch Pad", Age.SPACE, Items.HEAVY_WEIGHTED_PRESSURE_PLATE, 1, "Step 1 to space. Place it on your planet:|your first rocket starts from here",
        new Cost("iron_ingot", 24), new Cost("copper_ingot", 16), new Cost("redstone", 8)),
    EXPLORER("Explorer Rocket", Age.SPACE, Items.END_ROD, 1, "Step 2. Put it on your Launch Pad, get in and press Space.|It only reaches space near your own planet, and after|that flight you can build ships that go anywhere",
        new Cost("iron_ingot", 32), new Cost("copper_ingot", 16), new Cost("redstone", 16), new Cost("coal", 16)),
    FIGHTER("Starfighter", Age.SPACE, Items.PHANTOM_MEMBRANE, 1, "W flies where you look, Space fires, Sprint boosts",
        new Cost("iron_ingot", 48), new Cost("redstone", 24), new Cost("gold_ingot", 8), new Cost("glass", 8), new Cost("diamond", 2)),
    DROPSHIP("Dropship", Age.SPACE, Items.ELYTRA, 1, "Slower and tougher: 4 seats, Space drops bombs",
        new Cost("iron_ingot", 80), new Cost("redstone", 32), new Cost("gold_ingot", 16), new Cost("glass", 16), new Cost("diamond", 3)),
    STATION("Orbital Station", Age.SPACE, Items.BEACON, 1, "Right-click with it in your ship in space: your own station|is built there, with a bed, and a deck that refuels ships.|1 per player",
        new Cost("iron_ingot", 96), new Cost("copper_ingot", 32), new Cost("redstone", 24), new Cost("gold_ingot", 8), new Cost("glass", 16)),
    THRUSTER("Planet Thruster", Age.SPACE, Items.SMOKER, 1, "Place it on your planet. When another planet comes at|yours, right-click it with coal: it pushes yours aside",
        new Cost("iron_ingot", 48), new Cost("copper_ingot", 24), new Cost("redstone", 24)),
    ION_DRIVE("Ion Drive", Age.GALACTIC, Items.PRISMARINE_CRYSTALS, 1, "Right-click your parked ship with it: in space|it flies 1.6 times as fast, on half the fuel",
        new Cost("copper_ingot", 48), new Cost("redstone", 32), new Cost("gold_ingot", 16), new Cost("diamond", 2)),
    PLASMA("Plasma Rifle", Age.GALACTIC, Items.GOLDEN_HOE, 1, "Hold right-click. No ammo, it only has to cool down",
        new Cost("iron_ingot", 16), new Cost("redstone", 16), new Cost("gold_ingot", 8), new Cost("diamond", 2)),
    DESIGNATOR("Bombardment Beacon", Age.GALACTIC, Items.REDSTONE_TORCH, 1, "Right-click a spot up to 128 blocks away:|5 turbolaser shots from orbit. Used up",
        new Cost("redstone", 16), new Cost("gold_ingot", 6), new Cost("diamond", 1)),
    INVASION("Invasion Beacon", Age.GALACTIC, Items.CONDUIT, 1, "Place it on someone's planet: your fleet arrives.|Hold the planet for 4 minutes and it's yours",
        new Cost("iron_ingot", 48), new Cost("redstone", 32), new Cost("gold_ingot", 16), new Cost("diamond", 3)),
    CRACKER("Planet Cracker Frame", Age.GALACTIC, Items.END_CRYSTAL, 1, "Use it out in space: it starts your own Planet Cracker,|a ship that destroys planets, and as many as you like.|Built in 5 stages, best with friends",
        new Cost("iron_ingot", 128), new Cost("redstone", 64), new Cost("gold_ingot", 32), new Cost("obsidian", 16), new Cost("diamond", 10), Cost.part("salvage", 8)),
    SALVAGE("Salvage", Age.GALACTIC, Items.FLINT, 1, "From the crates of wrecks out in space (/galaxy scanner).|A Planet Cracker is built with it"),
    NAV_CORE("Navigation Core", Age.GALACTIC, Items.ECHO_SHARD, 1, "Rare: in the strongbox of a wrecked shuttle.|For the bridge of a Planet Cracker"),
    DRIVE_COIL("Drive Coil", Age.GALACTIC, Items.NAUTILUS_SHELL, 1, "Rare: in the strongbox of a wrecked freighter.|For the engines of a Planet Cracker"),
    FOCUS_LENS("Focus Lens", Age.GALACTIC, Items.PRISMARINE_CRYSTALS, 1, "Rare: in the strongbox of a wrecked station.|For the weapon of a Planet Cracker"),
    WARP_DRIVE("Warp Drive", Age.QUANTUM, Items.ECHO_SHARD, 1, "Right-click your parked ship with it. In space,|right-click a planet on the galaxy map to jump there",
        new Cost("iron_ingot", 48), new Cost("quartz", 48), new Cost("gold_ingot", 16), new Cost("lapis_lazuli", 16), new Cost("diamond", 6)),
    RAILGUN("Railgun", Age.QUANTUM, Items.DIAMOND_SHOVEL, 1, "One huge hit from up to 200 blocks away.|No ammo, it charges for 3 seconds",
        new Cost("iron_ingot", 48), new Cost("quartz", 24), new Cost("gold_ingot", 8), new Cost("diamond", 4)),
    QUANTUM_DRILL("Quantum Drill", Age.QUANTUM, Items.LODESTONE, 1, "Place it: a Drill Rig that's 4 times as fast|and reaches almost twice as far",
        new Cost("iron_ingot", 64), new Cost("redstone", 48), new Cost("quartz", 32), new Cost("diamond", 6)),
    BATTLESHIP("Battlecruiser", Age.STELLAR, Items.NAUTILUS_SHELL, 1, "A flying fortress: 6 seats, a very thick hull,|and Space fires heavy twin lasers",
        new Cost("iron_ingot", 192), new Cost("redstone", 64), new Cost("gold_ingot", 32), new Cost("quartz", 32), new Cost("glass", 24), new Cost("diamond", 8)),
    GENERATOR("Shield Generator", Age.STELLAR, Items.RESPAWN_ANCHOR, 1, "Place it: until someone shoots it down, nobody can|bomb, invade or crack this planet. 1 per planet",
        new Cost("iron_ingot", 96), new Cost("gold_ingot", 32), new Cost("quartz", 64), new Cost("lapis_lazuli", 32), new Cost("diamond", 8)),
    POWER_ARMOR("Power Armor", Age.INFINITY, Items.NETHERITE_CHESTPLATE, 1, "A full set, stronger than netherite",
        new Cost("iron_ingot", 128), new Cost("gold_ingot", 32), new Cost("diamond", 24), new Cost("netherite_scrap", 8)),
    FORGE("Matter Forge", Age.INFINITY, Items.ENCHANTING_TABLE, 1, "Place it: makes a random ore every 5 seconds, forever,|and puts it in the chest next to it",
        new Cost("iron_ingot", 128), new Cost("redstone", 128), new Cost("quartz", 64), new Cost("diamond", 16), new Cost("netherite_scrap", 4));

    private static final String KEY = "solsmod_galaxy";
    final String title;
    final Age age;
    final Item base;
    final int amount;
    final List<String> about;
    final List<Cost> cost;

    Gear(String title, Age age, Item base, int amount, String about, Cost... cost) {
        this.title = title;
        this.age = age;
        this.base = base;
        this.amount = amount;
        this.about = List.of(about.split("\\|"));
        this.cost = List.of(cost);
    }

    String id() {
        return this.name().toLowerCase(java.util.Locale.ROOT);
    }

    static Component line(String text, ChatFormatting color) {
        return Component.literal(text).withStyle(s -> s.withItalic(false).withColor(color));
    }

    /** What this item is in the workshop, or null for any other item. */
    static Gear of(ItemStack s) {
        CustomData data = s.isEmpty() ? null : s.get(DataComponents.CUSTOM_DATA);
        if (data == null || data.isEmpty()) {
            return null;
        }
        return byId(data.copyTag().getStringOr(KEY, ""));
    }

    static Gear byId(String id) {
        for (Gear g : values()) {
            if (g.id().equals(id)) {
                return g;
            }
        }
        return null;
    }

    /** The ids of what's only there to build other things with (`Cost.part`): it does nothing when it's clicked. */
    private static final java.util.Set<String> MATERIALS = java.util.Set.of("uranium", "fuel_rod", "fusion_core", "salvage", "nav_core", "drive_coil", "focus_lens");

    boolean material() {
        return MATERIALS.contains(this.id());
    }

    /** Can the workshop build it? What costs nothing there comes from somewhere else, which its description says. */
    boolean built() {
        return !this.cost.isEmpty();
    }

    boolean isVehicle() {
        return this == BUGGY || this == TANK || this == EXPLORER || this == FIGHTER || this == DROPSHIP || this == BATTLESHIP;
    }

    /** It travels from planet to planet: only for who has been in space with the Explorer Rocket. */
    boolean isShip() {
        RigType type = this == EXPLORER ? null : RigType.of(this);
        return type != null && type.flies;
    }

    ItemStack stack() {
        return this.stack(null);
    }

    /** One of these; `state` is a packed-up vehicle's fuel and health, or null for a new one. */
    ItemStack stack(CompoundTag state) {
        ItemStack s = new ItemStack(this.base);
        CompoundTag data = new CompoundTag();
        data.putString(KEY, this.id());
        List<Component> lore = new ArrayList<>();
        this.about.forEach(l -> lore.add(line(l, ChatFormatting.GRAY)));
        if (state != null) {
            data.put("state", state);
            if (state.getCompoundOrEmpty("more").getBooleanOr("ion", false)) {
                lore.add(line("Ion Drive", ChatFormatting.AQUA));
            }
            if (state.getCompoundOrEmpty("more").getBooleanOr("warp", false)) {
                lore.add(line("Warp Drive", ChatFormatting.LIGHT_PURPLE));
            }
            lore.add(line("Health " + Math.round(state.getFloatOr("hp", 0)) + (this.isVehicle() ? ", fuel " + Math.round(state.getFloatOr("fuel", 0)) + "%" : ""), ChatFormatting.DARK_AQUA));
        }
        s.set(DataComponents.CUSTOM_DATA, CustomData.of(data));
        s.set(DataComponents.CUSTOM_NAME, line(this.title, ChatFormatting.GOLD));
        s.set(DataComponents.LORE, new ItemLore(lore));
        s.set(DataComponents.ITEM_MODEL, Identifier.fromNamespaceAndPath("solsmod", "galaxy/" + this.id()));
        s.remove(DataComponents.ATTRIBUTE_MODIFIERS); // a gun isn't a sword
        s.remove(DataComponents.TOOL);
        s.remove(DataComponents.GLIDER);
        s.remove(DataComponents.EQUIPPABLE);
        s.remove(DataComponents.FIREWORKS);
        if (s.has(DataComponents.MAX_DAMAGE)) {
            s.remove(DataComponents.MAX_DAMAGE);
            s.remove(DataComponents.DAMAGE);
        }
        s.set(DataComponents.MAX_STACK_SIZE, this.amount > 1 || this.material() ? 64 : 1);
        return s;
    }

    static CompoundTag state(ItemStack s) {
        CustomData data = s.get(DataComponents.CUSTOM_DATA);
        return data == null ? null : data.copyTag().getCompound("state").orElse(null);
    }

    /** Puts a new one in the player's inventory (or on the ground when it's full). */
    void give(ServerPlayer p) {
        if (this == ARMOR || this == POWER_ARMOR) {
            armor(p, this == POWER_ARMOR).forEach(s -> give(p, s));
            return;
        }
        ItemStack s = this.stack();
        s.setCount(this.amount);
        give(p, s);
    }

    static void give(ServerPlayer p, ItemStack s) {
        if (!p.getInventory().add(s) && !s.isEmpty()) {
            p.drop(s, false);
        }
    }

    private static List<ItemStack> armor(ServerPlayer p, boolean power) {
        var protection = p.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(net.minecraft.world.item.enchantment.Enchantments.PROTECTION);
        var unbreaking = p.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(net.minecraft.world.item.enchantment.Enchantments.UNBREAKING);
        List<ItemStack> out = new ArrayList<>();
        Object[][] parts = power ? new Object[][] {{Items.NETHERITE_HELMET, "Power Helmet", EquipmentSlot.HEAD}, {Items.NETHERITE_CHESTPLATE, "Power Vest", EquipmentSlot.CHEST},
            {Items.NETHERITE_LEGGINGS, "Power Greaves", EquipmentSlot.LEGS}, {Items.NETHERITE_BOOTS, "Power Boots", EquipmentSlot.FEET}}
            : new Object[][] {{Items.DIAMOND_HELMET, "Combat Helmet", EquipmentSlot.HEAD}, {Items.DIAMOND_CHESTPLATE, "Combat Vest", EquipmentSlot.CHEST},
            {Items.DIAMOND_LEGGINGS, "Combat Greaves", EquipmentSlot.LEGS}, {Items.DIAMOND_BOOTS, "Combat Boots", EquipmentSlot.FEET}};
        for (Object[] part : parts) {
            ItemStack s = new ItemStack((Item) part[0]);
            s.set(DataComponents.CUSTOM_NAME, line((String) part[1], ChatFormatting.GOLD));
            // worn, it looks like dark plating instead of diamond
            s.set(DataComponents.EQUIPPABLE, Equippable.builder((EquipmentSlot) part[2]).setAsset(EquipmentAssets.NETHERITE).build());
            s.enchant(protection, power ? 4 : 1);
            if (power) {
                s.enchant(unbreaking, 3);
            }
            out.add(s);
        }
        return out;
    }
}
