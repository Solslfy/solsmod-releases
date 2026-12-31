package dev.stone.solsmod.galaxy;

import dev.stone.solsmod.ClickMenu;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Util;
import net.minecraft.world.effect.MobEffect;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attribute;
import net.minecraft.world.entity.ai.attributes.AttributeInstance;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.DyedItemColor;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.item.component.TooltipDisplay;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.equipment.EquipmentAsset;
import net.minecraft.world.item.equipment.EquipmentAssets;
import net.minecraft.world.item.equipment.Equippable;
import net.minecraft.world.item.equipment.trim.ArmorTrim;
import net.minecraft.world.item.equipment.trim.TrimMaterial;
import net.minecraft.world.item.equipment.trim.TrimMaterials;
import net.minecraft.world.item.equipment.trim.TrimPattern;
import net.minecraft.world.item.equipment.trim.TrimPatterns;

/**
 * The Hazmat Suit and the power armors. They're vanilla armor with a hidden tag, so everyone sees them. A full set of
 * power armor makes its wearer stronger while it has power, which it takes from Fuel Rods or Fusion Cores in their
 * inventory by itself. Out of power it's still good armor. The chest piece knows how much power is left and which modules
 * are in it.
 */
enum Suit {
    HAZMAT(Gear.HAZMAT, "Hazmat", null, 0, 0, 0, 0, 0, 0, 0),
    BULWARK(Gear.BULWARK, "Bulwark", Gear.FUEL_ROD, 10, 2, 2, 3, 0.08, 0, 0),
    VANGUARD(Gear.VANGUARD, "Vanguard", Gear.FUSION_CORE, 30, 3, 3, 5, 0.12, 0.10, 8),
    TITAN(Gear.POWER_ARMOR, "Titan", Gear.FUSION_CORE, 60, 4, 4, 8, 0.16, 0.20, 20);

    private static final String KEY = "solsmod_galaxy_suit";
    private static final Identifier MODIFIER = Identifier.fromNamespaceAndPath("solsmod", "galaxy_suit");
    private static final EquipmentSlot[] SLOTS = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
    static final List<Gear> MODULES = List.of(Gear.MODULE_VISOR, Gear.MODULE_SERVOS, Gear.MODULE_JETS, Gear.MODULE_MEDIC);
    /** How often power used up is written into the armor. */
    private static final int WRITE = 100;
    /** How high above the ground the jump jets go. */
    private static final int JETS = 14;

    final Gear gear;
    final String title;
    /** What it runs on, or null for one without power. */
    final Gear fuel;
    /** Ticks one of those lasts: that's also how much it holds. */
    final int full;
    final int slots;
    private final int protection;
    private final double attack;
    private final double jump;
    private final double speed;
    private final double health;

    Suit(Gear gear, String title, Gear fuel, int minutes, int slots, int protection, double attack, double jump, double speed, double health) {
        this.gear = gear;
        this.title = title;
        this.fuel = fuel;
        this.full = minutes * 1200;
        this.slots = slots;
        this.protection = protection;
        this.attack = attack;
        this.jump = jump;
        this.speed = speed;
        this.health = health;
    }

    static Suit of(Gear gear) {
        for (Suit s : values()) {
            if (s.gear == gear) {
                return s;
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ the pieces

    /** A new set, full of power. */
    List<ItemStack> pieces(HolderLookup.Provider registries) {
        List<ItemStack> out = new ArrayList<>();
        Item[] base = switch (this) {
            case HAZMAT -> new Item[] {Items.LEATHER_HELMET, Items.LEATHER_CHESTPLATE, Items.LEATHER_LEGGINGS, Items.LEATHER_BOOTS};
            case BULWARK -> new Item[] {Items.DIAMOND_HELMET, Items.DIAMOND_CHESTPLATE, Items.DIAMOND_LEGGINGS, Items.DIAMOND_BOOTS};
            default -> new Item[] {Items.NETHERITE_HELMET, Items.NETHERITE_CHESTPLATE, Items.NETHERITE_LEGGINGS, Items.NETHERITE_BOOTS};
        };
        for (int i = 0; i < SLOTS.length; i++) {
            ItemStack s = new ItemStack(base[i]);
            this.finish(s, SLOTS[i], registries);
            out.add(s);
        }
        return out;
    }

    /** Makes a plain piece of armor one of this suit. */
    private void finish(ItemStack s, EquipmentSlot slot, HolderLookup.Provider registries) {
        String[] names = this == HAZMAT ? new String[] {"Hood", "Jacket", "Pants", "Boots"} : new String[] {"Helmet", "Chestplate", "Greaves", "Boots"};
        int part = List.of(SLOTS).indexOf(slot);
        CompoundTag data = new CompoundTag();
        data.putString(KEY, this.name());
        s.set(DataComponents.CUSTOM_NAME, Gear.line(this.title + " " + names[part], ChatFormatting.GOLD));
        if (this == HAZMAT) {
            s.set(DataComponents.DYED_COLOR, new DyedItemColor(0xF2C81E));
            s.set(DataComponents.TOOLTIP_DISPLAY, TooltipDisplay.DEFAULT.withHidden(DataComponents.DYED_COLOR, true));
        } else {
            var trims = registries.lookupOrThrow(Registries.TRIM_PATTERN);
            var colors = registries.lookupOrThrow(Registries.TRIM_MATERIAL);
            ResourceKey<TrimPattern> pattern = this == BULWARK ? TrimPatterns.RIB : this == VANGUARD ? TrimPatterns.SPIRE : TrimPatterns.SILENCE;
            ResourceKey<TrimMaterial> color = this == BULWARK ? TrimMaterials.GOLD : this == VANGUARD ? TrimMaterials.RESIN : TrimMaterials.DIAMOND;
            s.set(DataComponents.TRIM, new ArmorTrim(colors.getOrThrow(color), trims.getOrThrow(pattern)));
            s.set(DataComponents.TOOLTIP_DISPLAY, TooltipDisplay.DEFAULT.withHidden(DataComponents.TRIM, true));
            // it isn't worn out by hits: the bar on the chest piece shows its power
            ResourceKey<EquipmentAsset> look = this == BULWARK ? EquipmentAssets.IRON : EquipmentAssets.NETHERITE;
            s.set(DataComponents.EQUIPPABLE, Equippable.builder(slot).setAsset(look).setEquipSound(SoundEvents.ARMOR_EQUIP_NETHERITE).setDamageOnHurt(false).build());
            if (this == BULWARK) {
                String[] iron = {"iron_helmet", "iron_chestplate", "iron_leggings", "iron_boots"};
                s.set(DataComponents.ITEM_MODEL, Identifier.withDefaultNamespace(iron[part]));
            }
            var protects = registries.lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.PROTECTION);
            if (s.getEnchantments().getLevel(protects) < this.protection) {
                s.enchant(protects, this.protection);
            }
            if (slot == EquipmentSlot.CHEST) {
                data.putInt("power", this.full);
            }
        }
        s.set(DataComponents.CUSTOM_DATA, CustomData.of(data));
        this.describe(s, slot, data);
    }

    /** What's written on it, and the bar of the chest piece. */
    private void describe(ItemStack s, EquipmentSlot slot, CompoundTag data) {
        List<Component> lore = new ArrayList<>();
        if (this == HAZMAT) {
            lore.add(Gear.line("The full set keeps radiation out", ChatFormatting.GRAY));
        } else if (slot != EquipmentSlot.CHEST) {
            lore.add(Gear.line("Wear the full set: the power is in the chestplate", ChatFormatting.GRAY));
        } else {
            int power = Math.clamp(data.getIntOr("power", 0), 0, this.full);
            lore.add(Gear.line("Power: " + percent(power, this.full) + "%" + (power > 0 ? ", " + time(power) : ""), power > this.full / 10 ? ChatFormatting.GREEN : ChatFormatting.RED));
            lore.add(Gear.line("Runs on a " + this.fuel.title + " from your inventory every " + this.full / 1200 + " minutes", ChatFormatting.GRAY));
            List<Gear> in = modules(data);
            lore.add(Gear.line("Modules (" + in.size() + " of " + this.slots + "): " + (in.isEmpty() ? "none yet" : String.join(", ", in.stream().map(g -> g.title).toList())), ChatFormatting.DARK_AQUA));
            lore.add(Gear.line("/galaxy armor shows it all", ChatFormatting.DARK_GRAY));
            s.set(DataComponents.MAX_DAMAGE, 100);
            s.set(DataComponents.DAMAGE, Math.min(99, 100 - percent(power, this.full)));
        }
        s.set(DataComponents.LORE, new ItemLore(lore));
    }

    private static int percent(int power, int full) {
        return power <= 0 ? 0 : Math.max(1, power * 100 / full);
    }

    private static String time(int ticks) {
        return ticks < 1200 ? Math.max(1, ticks / 20) + " seconds" : Galaxy.minutes(ticks);
    }

    private static CompoundTag data(ItemStack s) {
        CustomData data = s.isEmpty() ? null : s.get(DataComponents.CUSTOM_DATA);
        return data == null || data.isEmpty() ? null : data.copyTag();
    }

    private static Suit named(CompoundTag data) {
        String name = data == null ? "" : data.getStringOr(KEY, "");
        for (Suit s : values()) {
            if (s.name().equals(name)) {
                return s;
            }
        }
        return null;
    }

    private static List<Gear> modules(CompoundTag data) {
        List<Gear> out = new ArrayList<>();
        for (String id : data.getStringOr("modules", "").split(",")) {
            Gear g = Gear.byId(id);
            if (g != null && MODULES.contains(g) && !out.contains(g)) {
                out.add(g);
            }
        }
        return out;
    }

    private void write(ItemStack chest, CompoundTag data) {
        chest.set(DataComponents.CUSTOM_DATA, CustomData.of(data));
        this.describe(chest, EquipmentSlot.CHEST, data);
    }

    // ------------------------------------------------------------------ who wears what

    /** The suit this player wears a full set of, or null. */
    static Suit worn(ServerPlayer p) {
        Suit suit = named(data(p.getItemBySlot(EquipmentSlot.CHEST)));
        for (EquipmentSlot slot : SLOTS) {
            if (suit == null || slot != EquipmentSlot.CHEST && named(data(p.getItemBySlot(slot))) != suit) {
                return null;
            }
        }
        return suit;
    }

    static int power(ServerPlayer p) {
        CompoundTag data = data(p.getItemBySlot(EquipmentSlot.CHEST));
        return data == null ? 0 : data.getIntOr("power", 0);
    }

    /** Does what they wear keep radiation out? */
    static boolean protects(ServerPlayer p) {
        Suit suit = worn(p);
        return suit == HAZMAT || suit != null && (power(p) > 0 || p.isCreative());
    }

    // ------------------------------------------------------------------ every tick

    private static final class Wearer {
        Suit suit;
        final Set<Gear> modules = new HashSet<>();
        boolean on;
        boolean told;
        int used;
        int air;
        boolean jets;
        boolean vision;
    }

    private static final Map<UUID, Wearer> WEARERS = new HashMap<>();

    static void clear() {
        WEARERS.clear();
    }

    static void tickAll(MinecraftServer server) {
        int now = server.getTickCount();
        for (Galaxy g : List.copyOf(Galaxy.all())) {
            for (ServerPlayer p : List.copyOf(g.players())) {
                if (p.isAlive() && !p.isSpectator()) {
                    tick(p, now);
                }
            }
        }
        for (Iterator<Map.Entry<UUID, Wearer>> it = WEARERS.entrySet().iterator(); it.hasNext();) {
            var e = it.next();
            ServerPlayer p = server.getPlayerList().getPlayer(e.getKey());
            if (p == null || !Galaxy.is(p.level()) || p.isSpectator()) {
                if (p != null) {
                    off(p, e.getValue()); // it only works in a galaxy
                }
                it.remove();
            }
        }
    }

    private static void tick(ServerPlayer p, int now) {
        Wearer w = WEARERS.get(p.getUUID());
        if (now % 5 == p.getId() % 5) {
            old(p);
            Suit suit = worn(p);
            if (suit == null || suit.fuel == null) {
                if (w != null) {
                    off(p, w);
                    WEARERS.remove(p.getUUID());
                }
                return;
            }
            if (w == null || w.suit != suit) {
                if (w != null) {
                    off(p, w);
                }
                w = new Wearer();
                w.suit = suit;
                WEARERS.put(p.getUUID(), w);
                p.sendOverlayMessage(Component.literal(suit.gear.title + ": " + (power(p) > 0 ? percent(power(p), suit.full) + "% power, " + time(power(p)) : "no power")).withStyle(ChatFormatting.AQUA));
            }
            suit.check(p, w, now);
        }
        if (w != null && w.on && w.modules.contains(Gear.MODULE_JETS)) {
            jets(p, w, now);
        }
    }

    /** Every 5 ticks: uses power, takes new fuel, and switches everything on or off. */
    private void check(ServerPlayer p, Wearer w, int now) {
        ItemStack chest = p.getItemBySlot(EquipmentSlot.CHEST);
        CompoundTag data = data(chest);
        int power = Math.clamp(data.getIntOr("power", 0), 0, this.full);
        if (p.isCreative()) {
            w.used = 0;
        } else if (Util.getMillis() - p.getLastActionTime() < 30_000) { // someone who's only standing there uses none
            w.used += 5;
        }
        if (w.used >= WRITE || power - w.used <= 0 && power > 0) {
            boolean plenty = power > this.full / 10;
            power = Math.max(0, power - w.used);
            w.used = 0;
            data.putInt("power", power);
            this.write(chest, data);
            if (plenty && power > 0 && power <= this.full / 10 && has(p, this.fuel) == 0) {
                tell(p, this.title + " armor: power for " + time(power) + ". Keep a " + this.fuel.title + " in your inventory", ChatFormatting.YELLOW);
                p.level().playSound(null, p.blockPosition(), SoundEvents.NOTE_BLOCK_BIT.value(), SoundSource.PLAYERS, 0.6F, 0.7F);
            }
        }
        if (power <= 0 && !p.isCreative()) {
            if (Cost.part(this.fuel.id(), 1).has(p) > 0) {
                Cost.pay(p, List.of(Cost.part(this.fuel.id(), 1)));
                power = this.full;
                data.putInt("power", power);
                this.write(chest, data);
                w.told = false;
                int left = has(p, this.fuel);
                tell(p, "Your armor took a " + this.fuel.title + ": " + this.full / 1200 + " minutes of power. You have " + (left == 0 ? "none" : left) + " left", ChatFormatting.GREEN);
                p.level().playSound(null, p.blockPosition(), SoundEvents.BEACON_ACTIVATE, SoundSource.PLAYERS, 0.7F, 1.6F);
            } else if (!w.told) {
                w.told = true;
                Galaxy.say(p, "Your " + this.gear.title + " is out of power. It still protects you like normal armor. Put a " + this.fuel.title + " in your inventory to power it", ChatFormatting.RED);
                p.level().playSound(null, p.blockPosition(), SoundEvents.BEACON_DEACTIVATE, SoundSource.PLAYERS, 0.7F, 1.4F);
            }
        }
        w.modules.clear();
        w.modules.addAll(modules(data).stream().limit(this.slots).toList());
        w.on = power > 0 || p.isCreative();
        if (!w.on) {
            off(p, w);
            return;
        }
        boolean servos = w.modules.contains(Gear.MODULE_SERVOS);
        set(p, Attributes.ATTACK_DAMAGE, this.attack, AttributeModifier.Operation.ADD_VALUE);
        set(p, Attributes.JUMP_STRENGTH, this.jump, AttributeModifier.Operation.ADD_VALUE);
        set(p, Attributes.FALL_DAMAGE_MULTIPLIER, -1, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);
        set(p, Attributes.MOVEMENT_SPEED, this.speed + (servos ? 0.3 : 0), AttributeModifier.Operation.ADD_MULTIPLIED_BASE);
        set(p, Attributes.STEP_HEIGHT, servos ? 0.5 : 0, AttributeModifier.Operation.ADD_VALUE);
        set(p, Attributes.MAX_HEALTH, this.health, AttributeModifier.Operation.ADD_VALUE);
        set(p, Attributes.KNOCKBACK_RESISTANCE, this == TITAN ? 0.5 : 0, AttributeModifier.Operation.ADD_VALUE);
        MobEffectInstance sees = p.getEffect(MobEffects.NIGHT_VISION);
        if (w.modules.contains(Gear.MODULE_VISOR)) {
            if (sees == null || sees.getDuration() < 220 && !sees.isInfiniteDuration()) { // under 10 seconds it would flicker
                p.addEffect(new MobEffectInstance(MobEffects.NIGHT_VISION, 320, 0, true, false, false));
                w.vision = true;
            }
        } else {
            dark(p, w);
        }
        if (w.modules.contains(Gear.MODULE_MEDIC) && now / 5 % 12 == 0 && p.getHealth() < p.getMaxHealth()) {
            p.heal(1.0F);
        }
    }

    private static int has(ServerPlayer p, Gear what) {
        return Cost.part(what.id(), 1).has(p);
    }

    private static void tell(ServerPlayer p, String text, ChatFormatting color) {
        p.sendOverlayMessage(Component.literal(text).withStyle(color));
    }

    private static final List<Holder<Attribute>> CHANGED = List.of(Attributes.ATTACK_DAMAGE, Attributes.JUMP_STRENGTH, Attributes.FALL_DAMAGE_MULTIPLIER, Attributes.MOVEMENT_SPEED,
        Attributes.STEP_HEIGHT, Attributes.MAX_HEALTH, Attributes.KNOCKBACK_RESISTANCE);

    /** Never saved with the player: it's gone when they leave, and comes back while they wear it. */
    private static void set(ServerPlayer p, Holder<Attribute> what, double amount, AttributeModifier.Operation how) {
        AttributeInstance a = p.getAttribute(what);
        AttributeModifier was = a == null ? null : a.getModifier(MODIFIER);
        if (a == null || (was == null ? 0 : was.amount()) == amount) {
            return;
        }
        if (amount == 0) {
            a.removeModifier(MODIFIER);
        } else {
            a.addOrUpdateTransientModifier(new AttributeModifier(MODIFIER, amount, how));
        }
        if (what == Attributes.MAX_HEALTH && p.getHealth() > p.getMaxHealth()) {
            p.setHealth(p.getMaxHealth());
        }
    }

    private static void off(ServerPlayer p, Wearer w) {
        CHANGED.forEach(a -> set(p, a, 0, AttributeModifier.Operation.ADD_VALUE));
        dark(p, w);
        ours(p, MobEffects.LEVITATION, w.jets);
        w.jets = false;
        w.on = false;
    }

    private static void dark(ServerPlayer p, Wearer w) {
        ours(p, MobEffects.NIGHT_VISION, w.vision);
        w.vision = false;
    }

    /** Takes away an effect if it's the one the armor gave (short, and marked as coming from around them). */
    private static void ours(ServerPlayer p, Holder<MobEffect> what, boolean given) {
        MobEffectInstance e = given ? p.getEffect(what) : null;
        if (e != null && e.isAmbient() && e.getDuration() <= 320) {
            p.removeEffect(what);
        }
    }

    /** Space held in the air: up it goes, as long as the ground isn't too far down. */
    private static void jets(ServerPlayer p, Wearer w, int now) {
        boolean wants = p.getLastClientInput().jump() && !p.onGround() && !p.isPassenger() && !p.isInWater() && !p.isFallFlying() && !p.getAbilities().flying;
        w.air = wants ? w.air + 1 : 0;
        boolean fires = w.air > 7 && nearGround(p); // a normal jump is over before that
        if (fires) {
            if (w.air % 3 == 2 || !w.jets) {
                p.addEffect(new MobEffectInstance(MobEffects.LEVITATION, 8, 6, true, false, false));
            }
            if (!p.isCreative()) {
                w.used += 3;
            }
            if (now % 2 == 0) {
                p.level().sendParticles(ParticleTypes.FLAME, p.getX(), p.getY() + 0.7, p.getZ(), 3, 0.18, 0.1, 0.18, 0.02);
                p.level().sendParticles(ParticleTypes.SMOKE, p.getX(), p.getY() + 0.5, p.getZ(), 2, 0.18, 0.1, 0.18, 0.01);
            }
            if (now % 8 == 0) {
                p.level().playSound(null, p.blockPosition(), SoundEvents.FIREWORK_ROCKET_LAUNCH, SoundSource.PLAYERS, 0.35F, 0.6F);
            }
        } else if (w.jets) {
            ours(p, MobEffects.LEVITATION, true);
        }
        w.jets = fires;
    }

    private static boolean nearGround(ServerPlayer p) {
        BlockPos.MutableBlockPos pos = p.blockPosition().mutable();
        for (int i = 0; i < JETS; i++) {
            pos.move(0, -1, 0);
            if (!p.level().getBlockState(pos).getCollisionShape(p.level(), pos).isEmpty()) {
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------ the first power armor

    private static final Map<EquipmentSlot, String> FIRST = Map.of(EquipmentSlot.HEAD, "Power Helmet", EquipmentSlot.CHEST, "Power Vest", EquipmentSlot.LEGS, "Power Greaves", EquipmentSlot.FEET, "Power Boots");

    /** Power Armor from before 1.101.0 had no tag. Whoever wears a full set of it has the Titan now, full of power, with every enchantment it had. */
    private static void old(ServerPlayer p) {
        for (EquipmentSlot slot : SLOTS) {
            ItemStack s = p.getItemBySlot(slot);
            // an anvil's names are slanted: only the workshop made ones like these
            if (s.isEmpty() || !Gear.line(FIRST.get(slot), ChatFormatting.GOLD).equals(s.get(DataComponents.CUSTOM_NAME)) || data(s) != null) {
                return;
            }
        }
        for (EquipmentSlot slot : SLOTS) {
            TITAN.finish(p.getItemBySlot(slot), slot, p.registryAccess());
        }
        Galaxy.say(p, "Your Power Armor is Titan Power Armor now: it makes you stronger, runs on Fusion Cores and holds modules. It's full of power. /galaxy armor shows it", ChatFormatting.GOLD);
    }

    // ------------------------------------------------------------------ modules

    /** What their armor's menu is about, or null (and it says why) when they don't wear any. */
    private static Suit wearing(ServerPlayer p) {
        Suit suit = worn(p);
        if (suit == null || suit.fuel == null) {
            Galaxy.say(p, "Wear a full set of power armor first: helmet, chestplate, greaves and boots. The first one is in the Nuclear Age (/galaxy)", ChatFormatting.RED);
            return null;
        }
        return suit;
    }

    /** Right-click with a module, or a click on it in the armor's menu: into the armor they wear. */
    static void install(ServerPlayer p, Gear module, ItemStack held) {
        Suit suit = wearing(p);
        if (suit == null) {
            return;
        }
        ItemStack chest = p.getItemBySlot(EquipmentSlot.CHEST);
        CompoundTag data = data(chest);
        List<Gear> in = modules(data);
        if (in.contains(module)) {
            Galaxy.say(p, "Your armor already has a " + module.title, ChatFormatting.YELLOW);
            return;
        }
        if (in.size() >= suit.slots) {
            Galaxy.say(p, "Your armor holds " + suit.slots + " modules and is full. Take one out first: /galaxy armor", ChatFormatting.RED);
            return;
        }
        in.add(module);
        held.consume(1, p);
        data.putString("modules", String.join(",", in.stream().map(Gear::id).toList()));
        suit.write(chest, data);
        p.inventoryMenu.sendAllDataToRemote();
        p.level().playSound(null, p.blockPosition(), SoundEvents.SMITHING_TABLE_USE, SoundSource.PLAYERS, 0.8F, 1.3F);
        Galaxy.say(p, module.title + " is in your armor now: " + module.about.getFirst().replace("A module for power armor: ", "").replaceAll("\\.$", "") + ". It works while the armor has power", ChatFormatting.GREEN);
    }

    private static void takeOut(ServerPlayer p, Gear module) {
        Suit suit = wearing(p);
        ItemStack chest = p.getItemBySlot(EquipmentSlot.CHEST);
        CompoundTag data = suit == null ? null : data(chest);
        List<Gear> in = data == null ? List.of() : modules(data);
        if (!in.remove(module)) {
            return;
        }
        data.putString("modules", String.join(",", in.stream().map(Gear::id).toList()));
        suit.write(chest, data);
        Gear.give(p, module.stack());
        p.level().playSound(null, p.blockPosition(), SoundEvents.ITEM_FRAME_REMOVE_ITEM, SoundSource.PLAYERS, 0.8F, 1.0F);
    }

    /** /galaxy armor: how much power it has, and its modules. */
    static void open(ServerPlayer p) {
        if (wearing(p) != null) {
            ClickMenu.open(p, "Your power armor", 3, () -> Galaxy.is(p.level()) && worn(p) != null && worn(p).fuel != null, m -> draw(p, m));
        }
    }

    private static void draw(ServerPlayer p, ClickMenu m) {
        Suit suit = worn(p);
        if (suit == null || suit.fuel == null) {
            return;
        }
        ItemStack chest = p.getItemBySlot(EquipmentSlot.CHEST);
        CompoundTag data = data(chest);
        int power = data.getIntOr("power", 0);
        List<Component> about = new ArrayList<>();
        about.add(Gear.line("Power: " + percent(power, suit.full) + "%" + (power > 0 ? ", " + time(power) : ""), power > suit.full / 10 ? ChatFormatting.GREEN : ChatFormatting.RED));
        about.add(Gear.line("When it's empty it takes a " + suit.fuel.title + " from your", ChatFormatting.GRAY));
        about.add(Gear.line("inventory: that's " + suit.full / 1200 + " minutes. You have " + has(p, suit.fuel) + ".", ChatFormatting.GRAY));
        about.add(Gear.line("Standing still uses no power.", ChatFormatting.GRAY));
        ItemStack look = suit.gear.stack();
        look.remove(DataComponents.CUSTOM_DATA);
        m.button(4, MissileMenu.icon(look, suit.gear.title, ChatFormatting.GOLD, about, false), () -> { });
        List<Gear> in = modules(data);
        for (int i = 0; i < suit.slots; i++) {
            int slot = 13 - suit.slots / 2 + i + (suit.slots % 2 == 0 && i >= suit.slots / 2 ? 1 : 0);
            if (i < in.size()) {
                Gear g = in.get(i);
                ItemStack icon = g.stack();
                icon.remove(DataComponents.CUSTOM_DATA);
                m.button(slot, MissileMenu.icon(icon, g.title, ChatFormatting.AQUA, List.of(Gear.line(g.about.getFirst().replace("A module for power armor: ", ""), ChatFormatting.GRAY),
                    Gear.line("Click to take it out", ChatFormatting.YELLOW)), false), () -> takeOut(p, g));
            } else {
                m.button(slot, MissileMenu.icon(new ItemStack(Items.STAINED_GLASS_PANE.pick(net.minecraft.world.item.DyeColor.LIGHT_GRAY)), "Room for a module", ChatFormatting.GRAY, List.of(
                    Gear.line("Click a module in your inventory below.", ChatFormatting.GRAY), Gear.line("The workshop builds them: /galaxy", ChatFormatting.GRAY)), false), () -> { });
            }
        }
        m.closeButton(26);
        m.yours(clicked -> {
            Gear g = Gear.of(clicked);
            if (g != null && MODULES.contains(g)) {
                for (int i = 0; i < Inventory.INVENTORY_SIZE; i++) { // (what's passed on here is only a copy)
                    ItemStack s = p.getInventory().getItem(i);
                    if (Gear.of(s) == g) {
                        install(p, g, s);
                        return;
                    }
                }
            }
        });
        m.refresh(20);
    }
}
