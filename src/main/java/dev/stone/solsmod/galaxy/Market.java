package dev.stone.solsmod.galaxy;

import dev.stone.solsmod.sub.SubServers;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.TickTask;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.food.FoodProperties;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.component.Consumables;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.world.item.consume_effects.ApplyStatusEffectsConsumeEffect;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.item.trading.ItemCost;
import net.minecraft.world.item.trading.Merchant;
import net.minecraft.world.item.trading.MerchantOffer;
import net.minecraft.world.item.trading.MerchantOffers;

/**
 * One player trading with one alien: the game's own trade screen, so everyone can use it. Emeralds are the money. What the
 * aliens buy can never be made from what they sell (AliensTest checks every recipe), and there's only so much of each in 20 minutes.
 */
final class Market implements Merchant {
    /** How long after the first trade the traders get new goods, in ticks. */
    static final int RESTOCK = 20 * 60 * 20;

    /** One trade: `gives` for emeralds and maybe `diamonds`, or emeralds for `wants`. */
    record Deal(String key, Village.Role role, Standing.Mood from, ItemStack gives, Item wants, int amount, int diamonds, int uses) {
        /** What a player in this mood with them pays. */
        ItemCost price(double by) {
            return new ItemCost(this.wants, Math.clamp(Math.round(this.amount * by), 1, 64));
        }
    }

    /** By customer. */
    private static final Map<UUID, Market> OPEN = new HashMap<>();
    private final Galaxy galaxy;
    private final Planet planet;
    private final LivingEntity trader;
    private final List<Deal> deals = new ArrayList<>();
    private final MerchantOffers offers = new MerchantOffers();
    private Player player;

    private Market(Galaxy galaxy, Planet planet, LivingEntity trader, Village.Role role, ServerPlayer p) {
        this.galaxy = galaxy;
        this.planet = planet;
        this.trader = trader;
        this.player = p;
        planet.town.restock(galaxy.level().getGameTime());
        Standing.Mood mood = galaxy.aliens.mood(planet, p.getUUID());
        for (Deal d : deals(planet.aliens, p)) {
            Gear gear = Gear.of(d.gives);
            if (d.role != role || mood.ordinal() < d.from.ordinal() || gear != null && !gear.built() && galaxy.civ(p).age.ordinal() < gear.age.ordinal()) { // (a material nobody can build waits for its age)
                continue;
            }
            this.deals.add(d);
            this.offers.add(new MerchantOffer(d.price(mood.price), d.diamonds == 0 ? Optional.empty() : Optional.of(new ItemCost(Items.DIAMOND, d.diamonds)), d.gives.copy(),
                Math.min(d.uses, planet.town.used.getOrDefault(d.key, 0)), d.uses, 0, 0));
        }
    }

    static void open(Galaxy galaxy, Planet planet, LivingEntity trader, Village.Role role, ServerPlayer p) {
        Market m = new Market(galaxy, planet, trader, role, p);
        OPEN.put(p.getUUID(), m);
        m.openTradingScreen(p, trader.getCustomName() == null ? Component.literal(planet.aliens.title) : trader.getCustomName().copy().withStyle(ChatFormatting.DARK_GRAY), 1);
    }

    /** Who trades with this alien right now, or null. */
    static Player customer(LivingEntity trader) {
        return OPEN.values().stream().filter(m -> m.trader == trader && m.player != null).map(m -> m.player).findFirst().orElse(null);
    }

    static void clearAll() {
        OPEN.clear();
    }

    // ------------------------------------------------------------------ what each people trades

    static List<Deal> deals(People people, Player p) {
        List<Deal> all = new ArrayList<>();
        switch (people) {
            case SPORRI -> {
                buys(all, Items.BREAD, 8);
                buys(all, Items.LEATHER, 5);
                buys(all, Items.SUGAR, 16);
                buys(all, Items.COAL, 20);
                sells(all, "iron", Standing.Mood.WARY, new ItemStack(Items.IRON_INGOT, 16), 3, 0, 6);
                sells(all, "redstone", Standing.Mood.WARY, new ItemStack(Items.REDSTONE, 24), 3, 0, 5);
                sells(all, "lapis", Standing.Mood.WARY, new ItemStack(Items.LAPIS_LAZULI, 18), 3, 0, 5);
                sells(all, "gold", Standing.Mood.WARY, new ItemStack(Items.GOLD_INGOT, 9), 3, 0, 5);
                keeps(all, "stew", Standing.Mood.WARY, stew(), 2, 0, 6);
                keeps(all, "cloud", Standing.Mood.WARY, potion(Items.LINGERING_POTION, "Spore Cloud", 0x2F9FA8, "Throw it: whoever is in the cloud gets sick and slow",
                    new MobEffectInstance(MobEffects.POISON, 400, 1), new MobEffectInstance(MobEffects.SLOWNESS, 600, 1)), 3, 0, 6);
                gear(all, Gear.GRENADE, Standing.Mood.NEUTRAL, 3, 0, 4);
                gear(all, Gear.TURRET, Standing.Mood.FRIEND, 9, 0, 2);
                keeps(all, "heart", Standing.Mood.ALLY, named(new ItemStack(Items.ENCHANTED_GOLDEN_APPLE), "Heart of the Glowcaps", "Grows once in a hundred years"), 14, 2, 1);
            }
            case IRIDI -> {
                buys(all, Items.GLASS, 16);
                buys(all, Items.BOOK, 3);
                buys(all, Items.COPPER_INGOT, 12);
                buys(all, Items.COOKED_CHICKEN, 6);
                sells(all, "iron", Standing.Mood.WARY, new ItemStack(Items.IRON_INGOT, 16), 3, 0, 5);
                sells(all, "quartz", Standing.Mood.WARY, new ItemStack(Items.QUARTZ, 24), 3, 0, 6);
                sells(all, "redstone", Standing.Mood.WARY, new ItemStack(Items.REDSTONE, 24), 3, 0, 5);
                sells(all, "diamond", Standing.Mood.WARY, new ItemStack(Items.DIAMOND, 2), 7, 0, 4);
                keeps(all, "levity", Standing.Mood.WARY, potion(Items.POTION, "Levity Draught", 0xD9A0FF, "Jump high and fall softly for 3 minutes",
                    new MobEffectInstance(MobEffects.SLOW_FALLING, 3600), new MobEffectInstance(MobEffects.JUMP_BOOST, 3600, 2)), 3, 0, 6);
                keeps(all, "box", Standing.Mood.NEUTRAL, new ItemStack(BuiltInRegistries.ITEM.getValue(Identifier.withDefaultNamespace("purple_shulker_box"))), 10, 0, 2);
                keeps(all, "pick", Standing.Mood.FRIEND, enchanted(p, Items.DIAMOND_PICKAXE, "Resonant Pick", "Hums when ore is near its tip", Enchantments.FORTUNE, 3, Enchantments.EFFICIENCY, 4, Enchantments.UNBREAKING, 3), 16, 3, 1);
                gear(all, Gear.PLASMA, Standing.Mood.FRIEND, 12, 1, 1);
                gear(all, Gear.DESIGNATOR, Standing.Mood.ALLY, 6, 0, 2);
            }
            case CINDARI -> {
                buys(all, Items.COAL, 20);
                buys(all, Items.COOKED_BEEF, 6);
                buys(all, Items.COPPER_INGOT, 12);
                buys(all, Items.WHEAT, 18);
                sells(all, "iron", Standing.Mood.WARY, new ItemStack(Items.IRON_INGOT, 18), 3, 0, 7);
                sells(all, "gold", Standing.Mood.WARY, new ItemStack(Items.GOLD_INGOT, 10), 3, 0, 5);
                sells(all, "quartz", Standing.Mood.WARY, new ItemStack(Items.QUARTZ, 20), 3, 0, 5);
                sells(all, "scrap", Standing.Mood.NEUTRAL, new ItemStack(Items.NETHERITE_SCRAP), 9, 0, 2);
                keeps(all, "ember", Standing.Mood.WARY, potion(Items.POTION, "Ember Draught", 0xFF7A20, "Fire can't hurt you for 5 minutes, and you hit harder",
                    new MobEffectInstance(MobEffects.FIRE_RESISTANCE, 6000), new MobEffectInstance(MobEffects.STRENGTH, 3600)), 3, 0, 6);
                gear(all, Gear.ROCKET, Standing.Mood.NEUTRAL, 3, 0, 4);
                gear(all, Gear.LAUNCHER, Standing.Mood.FRIEND, 9, 0, 1);
                keeps(all, "blade", Standing.Mood.FRIEND, enchanted(p, Items.DIAMOND_SWORD, "Emberforged Blade", "Still warm", Enchantments.SHARPNESS, 5, Enchantments.FIRE_ASPECT, 2, Enchantments.UNBREAKING, 3), 14, 3, 1);
                keeps(all, "totem", Standing.Mood.ALLY, named(new ItemStack(Items.TOTEM_OF_UNDYING), "Ember Idol", "Hold it: it burns up instead of you"), 14, 2, 1);
            }
        }
        gear(all, Gear.AMMO, Standing.Mood.WARY, 2, 0, 5);
        Gear uranium = Gear.byId("uranium"); // the Nuclear Age's, when this Solsmod has it
        if (uranium != null && people == People.SPORRI) {
            gear(all, uranium, Standing.Mood.NEUTRAL, 4, 0, 3);
        }
        return all;
    }

    private static void buys(List<Deal> all, Item what, int amount) {
        all.add(new Deal("buy_" + BuiltInRegistries.ITEM.getKey(what).getPath(), Village.Role.GROWER, Standing.Mood.WARY, new ItemStack(Items.EMERALD), what, amount, 0, 8));
    }

    private static void sells(List<Deal> all, String key, Standing.Mood from, ItemStack what, int emeralds, int diamonds, int uses) {
        all.add(new Deal(key, Village.Role.MINER, from, what, Items.EMERALD, emeralds, diamonds, uses));
    }

    private static void keeps(List<Deal> all, String key, Standing.Mood from, ItemStack what, int emeralds, int diamonds, int uses) {
        all.add(new Deal(key, Village.Role.KEEPER, from, what, Items.EMERALD, emeralds, diamonds, uses));
    }

    private static void gear(List<Deal> all, Gear what, Standing.Mood from, int emeralds, int diamonds, int uses) {
        ItemStack s = what.stack();
        s.setCount(what.amount);
        keeps(all, what.id(), from, s, emeralds, diamonds, uses);
    }

    private static ItemStack named(ItemStack s, String name, String about) {
        s.set(DataComponents.CUSTOM_NAME, Gear.line(name, ChatFormatting.LIGHT_PURPLE));
        s.set(DataComponents.LORE, new ItemLore(List.of(Gear.line(about, ChatFormatting.GRAY))));
        return s;
    }

    private static ItemStack stew() {
        ItemStack s = named(new ItemStack(Items.MUSHROOM_STEW), "Glowcap Stew", "Fills you up, heals you and lets you see in the dark");
        s.set(DataComponents.FOOD, new FoodProperties(10, 14.0F, true));
        s.set(DataComponents.CONSUMABLE, Consumables.defaultFood().onConsume(new ApplyStatusEffectsConsumeEffect(List.of(
            new MobEffectInstance(MobEffects.REGENERATION, 200, 1), new MobEffectInstance(MobEffects.NIGHT_VISION, 3600)))).build());
        return s;
    }

    private static ItemStack potion(Item base, String name, int color, String about, MobEffectInstance... effects) {
        ItemStack s = named(new ItemStack(base), name, about);
        s.set(DataComponents.POTION_CONTENTS, new PotionContents(Optional.empty(), Optional.of(color), List.of(effects), Optional.empty()));
        return s;
    }

    @SuppressWarnings("unchecked")
    private static ItemStack enchanted(Player p, Item base, String name, String about, Object... with) {
        ItemStack s = named(new ItemStack(base), name, about);
        var all = p.registryAccess().lookupOrThrow(Registries.ENCHANTMENT);
        for (int i = 0; i < with.length; i += 2) {
            s.enchant(all.getOrThrow((ResourceKey<Enchantment>) with[i]), (Integer) with[i + 1]);
        }
        return s;
    }

    // ------------------------------------------------------------------ trading

    @Override
    public void notifyTrade(MerchantOffer offer) {
        offer.increaseUses();
        int i = this.offers.indexOf(offer);
        if (i < 0 || !(this.player instanceof ServerPlayer p)) {
            return;
        }
        long now = this.galaxy.level().getGameTime();
        Town town = this.planet.town;
        if (town.used.isEmpty()) {
            town.restock = now + RESTOCK;
        }
        town.used.merge(this.deals.get(i).key(), 1, Integer::sum);
        this.galaxy.changed();
        this.galaxy.aliens.traded(p, this.planet);
        this.trader.makeSound(SoundEvents.VILLAGER_YES);
    }

    @Override
    public void setTradingPlayer(Player p) {
        if (p == null && this.player instanceof ServerPlayer was) {
            this.player = null;
            OPEN.remove(was.getUUID(), this);
            // Both together: after a crash they have what they bought and it's sold out, or neither. And only once the game has
            // given back what still lay in the screen (that comes after this).
            was.level().getServer().schedule(new TickTask(0, () -> {
                this.galaxy.save(false);
                if (!was.hasDisconnected() && !was.isRemoved()) {
                    SubServers.savePlayer(was);
                }
            }));
        } else {
            this.player = p;
        }
    }

    @Override
    public Player getTradingPlayer() {
        return this.player;
    }

    @Override
    public MerchantOffers getOffers() {
        return this.offers;
    }

    @Override
    public boolean stillValid(Player p) {
        return this.trader.isAlive() && !this.trader.isRemoved() && p.level() == this.trader.level() && p.distanceToSqr(this.trader) < 64
            && this.galaxy.aliens.mood(this.planet, p.getUUID()).price > 0 && !this.galaxy.aliens.foe(this.planet, p.getUUID());
    }

    @Override
    public void overrideOffers(MerchantOffers offers) {
    }

    @Override
    public void notifyTradeUpdated(ItemStack result) {
    }

    @Override
    public int getVillagerXp() {
        return 0;
    }

    @Override
    public void overrideXp(int xp) {
    }

    @Override
    public boolean showProgressBar() {
        return false;
    }

    @Override
    public SoundEvent getNotifyTradeSound() {
        return SoundEvents.VILLAGER_YES;
    }

    @Override
    public boolean isClientSide() {
        return false;
    }
}
