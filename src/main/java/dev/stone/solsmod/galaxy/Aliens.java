package dev.stone.solsmod.galaxy;

import dev.stone.solsmod.sub.SubServers;
import dev.stone.solsmod.sub.Vanish;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.npc.villager.Villager;
import net.minecraft.world.entity.npc.villager.VillagerProfession;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/**
 * The alien peoples of one galaxy: their planets, who lives in the villages, what they think of every player, their raids and
 * the help they send. Who lives there is never saved (`Rig.TEMP`): the villages know who should be there (`Village.spots`, `Town.dead`).
 */
final class Aliens {
    /** How long after someone died their place is taken again, in ticks. */
    static final int BACK = 20 * 60 * 10;
    static final int RAIDERS = 5;
    static final int HELPERS = 4;
    /** Ticks of playing between two raids of a people at war with you: at least this, and up to twice as much. */
    static final int RAID_PAUSE = 20 * 60 * 15;
    static final int RAID_LASTS = 20 * 60 * 3;
    private static final int MOST_PLANETS = 9;
    static final List<Cost> TRIBUTE = List.of(new Cost("gold_ingot", 16), new Cost("diamond", 2));
    static final List<Cost> WAR_TRIBUTE = List.of(new Cost("gold_ingot", 32), new Cost("diamond", 6));

    /** Someone who lives in a village and doesn't fight. */
    record Folk(Planet planet, int spot, Village.Role role, Villager mob, Vec3 home) {
    }

    private static final Map<UUID, Folk> FOLK = new HashMap<>();

    /** A raid that's going on. It ends with a restart. */
    static final class Raid {
        final People people;
        final UUID target;
        final Planet planet;
        int left = RAID_LASTS;
        int came;

        Raid(People people, UUID target, Planet planet) {
            this.people = people;
            this.target = target;
            this.planet = planet;
        }
    }

    private final Galaxy galaxy;
    /** An op can turn all of it off, or only the raids. */
    boolean on = true;
    boolean raidsOn = true;
    /** Who's in each village right now, by the number of their spot. */
    private final Map<Planet, Mob[]> villages = new HashMap<>();
    private final Map<Planet, Integer> alone = new HashMap<>();
    final List<Raid> raids = new ArrayList<>();

    Aliens(Galaxy galaxy) {
        this.galaxy = galaxy;
    }

    static Folk folk(Entity e) {
        return e == null ? null : FOLK.get(e.getUUID());
    }

    /** One of ours, whoever it is: nothing the game does with its own villagers and monsters works on them. */
    static boolean ours(Entity e) {
        return folk(e) != null || Fighter.of(e) != null;
    }

    static void clearAll() {
        FOLK.clear();
    }

    // ------------------------------------------------------------------ their planets

    /** How many alien planets this galaxy gets in all, also counting the ones that were conquered or destroyed. */
    private int wanted() {
        return Math.min(MOST_PLANETS, People.values().length + this.galaxy.civs().size() / 3);
    }

    private void settle() {
        long made = this.galaxy.planets().stream().filter(p -> p.id >= Galaxy.ALIENS).count();
        if (made < this.wanted()) {
            // one of each people first, then whichever there are fewest of
            People next = Arrays.stream(People.values()).min(java.util.Comparator.comparingLong(x -> this.galaxy.planets().stream().filter(p -> p.aliens == x).count())).orElseThrow();
            this.galaxy.createAlien(next);
        }
    }

    // ------------------------------------------------------------------ what they think of someone

    Standing standing(Civ c, People people) {
        return c.standings.computeIfAbsent(people, k -> new Standing());
    }

    /** How they deal with this player on this planet: its owner and its lord are always welcome. */
    Standing.Mood mood(Planet planet, UUID who) {
        if (who.equals(planet.owner) || who.equals(planet.town.lord)) {
            return Standing.Mood.ALLY;
        }
        Civ c = this.galaxy.civ(who);
        return c == null ? Standing.Mood.NEUTRAL : this.standing(c, planet.aliens).mood();
    }

    /** Do the guards of this village shoot at this player (or at whoever they sent)? */
    boolean foe(Planet planet, UUID who) {
        Invasion attack = this.galaxy.invasionOf(planet);
        if (attack != null && attack.attacker.equals(who)) {
            return true;
        }
        Civ c = this.galaxy.civ(who);
        if (!planet.alien() || c == null || who.equals(planet.town.lord)) {
            return false;
        }
        Standing s = this.standing(c, planet.aliens);
        return s.mood().price == 0 || s.until > this.galaxy.server.getTickCount();
    }

    /** Changes what they think of this player, and says so when that changes what they do. */
    void change(Civ c, People people, int by, String why) {
        Standing s = this.standing(c, people);
        Standing.Mood was = s.mood();
        int before = s.points;
        s.points = Math.clamp(s.points + by, -100, 100);
        this.galaxy.changed();
        ServerPlayer p = this.galaxy.online(c.id);
        if (p == null || s.points == before) {
            return;
        }
        Standing.Mood now = s.mood();
        p.sendOverlayMessage(Component.literal((why == null ? "" : why + ": ") + people.title + " " + (by > 0 ? "+" : "") + (s.points - before) + " (" + s.points + ")").withStyle(by > 0 ? ChatFormatting.GREEN : ChatFormatting.RED));
        if (now != was) {
            Galaxy.say(p, "The " + people.title + (now.ordinal() > was.ordinal() ? " like you better now: " : " like you less now: ") + now.title.toLowerCase(java.util.Locale.ROOT) + ". " + now.about + (now.price == 0 ? " (/galaxy aliens)" : ""), now.color);
            p.level().playSound(null, p.blockPosition(), now.ordinal() > was.ordinal() ? SoundEvents.VILLAGER_CELEBRATE : SoundEvents.VILLAGER_NO, SoundSource.NEUTRAL, 1.0F, 1.0F);
            if (now == Standing.Mood.WAR) {
                s.raid = RAID_PAUSE;
            }
        }
    }

    /** This player did something to them on their planet. `violent`: their guards shoot back for a while, whatever they think of them otherwise. */
    void wronged(ServerPlayer p, Planet planet, int points, String why, boolean violent) {
        Civ c = this.galaxy.civ(p.getUUID());
        if (c == null || p.isCreative() || Vanish.is(p) || !planet.alien() || p.getUUID().equals(planet.town.lord)) {
            return;
        }
        if (violent) {
            this.standing(c, planet.aliens).until = this.galaxy.server.getTickCount() + 20 * 30;
        }
        this.change(c, planet.aliens, -points, why);
    }

    /** Someone broke a block on an alien planet. */
    void broke(ServerPlayer p, BlockPos pos, BlockState was) {
        Planet planet = this.galaxy.cellPlanet(pos.getX(), pos.getZ());
        if (planet == null || !planet.alien()) {
            return;
        }
        if (planet.built(pos, was)) {
            this.wronged(p, planet, was.hasBlockEntity() ? 5 : 2, "You broke their village", false);
            return;
        }
        Civ c = this.galaxy.civ(p.getUUID());
        if (c != null && Rig.isOre(was)) {
            Standing s = this.standing(c, planet.aliens);
            if (++s.dug >= 4) {
                s.dug = 0;
                this.wronged(p, planet, 1, "You dig up their ore", false);
            }
        }
    }

    /** Someone opened a chest or the like on an alien planet. */
    void opened(ServerPlayer p, BlockPos pos) {
        Planet planet = this.galaxy.cellPlanet(pos.getX(), pos.getZ());
        if (planet == null || !planet.alien() || !planet.built(pos, p.level().getBlockState(pos))) {
            return;
        }
        if (planet.treasure(pos) && p.level().getBlockEntity(pos) instanceof net.minecraft.world.Container c && !c.isEmpty()) {
            this.wronged(p, planet, 40, "You rob their treasure", true);
        } else {
            this.wronged(p, planet, 5, "That's theirs", false);
        }
    }

    void traded(ServerPlayer p, Planet planet) {
        Civ c = this.galaxy.civ(p);
        Standing s = this.standing(c, planet.aliens);
        s.period(this.galaxy.level().getGameTime());
        if (s.traded < Standing.MOST_TRADED) {
            s.traded++;
            this.change(c, planet.aliens, 1, "Good trade");
        }
    }

    /** What a gift is worth to them, or 0 when they don't want it. */
    static int worth(People people, ItemStack s) {
        return !s.getComponentsPatch().isEmpty() ? 0 : s.is(Items.DIAMOND) ? 4 : s.is(loved(people)) ? 3 : s.is(Items.EMERALD) || s.is(Items.GOLD_INGOT) ? 1 : 0;
    }

    static Item loved(People people) {
        return BuiltInRegistries.ITEM.getValue(Identifier.withDefaultNamespace(people.loves));
    }

    private void gift(ServerPlayer p, Folk f, ItemStack held) {
        Civ c = this.galaxy.civ(p);
        People people = f.planet.aliens;
        Standing s = this.standing(c, people);
        s.period(this.galaxy.level().getGameTime());
        int worth = worth(people, held);
        if (worth == 0) {
            say(p, f, "What would I do with that? We like gold, emeralds, diamonds and " + loved(people).getName(new ItemStack(loved(people))).getString().toLowerCase(java.util.Locale.ROOT) + ".");
        } else if (s.given >= Standing.MOST_GIVEN || s.points >= 100) {
            say(p, f, s.points >= 100 ? "You're the best friend we have already!" : "So many gifts! Keep it, and come back later.");
        } else {
            held.consume(1, p);
            worth = Math.min(worth, Standing.MOST_GIVEN - s.given);
            s.given += worth;
            this.galaxy.level().sendParticles(net.minecraft.core.particles.ParticleTypes.HAPPY_VILLAGER, f.mob.getX(), f.mob.getY(1), f.mob.getZ(), 8, 0.4, 0.5, 0.4, 0);
            f.mob.makeSound(SoundEvents.VILLAGER_YES);
            this.change(c, people, worth, "A gift");
            this.galaxy.save(true); // both together: after a crash they'd have the gift back, and still be thanked for it
            SubServers.savePlayer(p);
        }
    }

    /** What peace costs this player, or an empty list when there's nothing to pay for. */
    List<Cost> tribute(Civ c, People people) {
        return switch (this.standing(c, people).mood()) {
            case WAR -> WAR_TRIBUTE;
            case ANGRY -> TRIBUTE;
            default -> List.of();
        };
    }

    /** Pays for peace. Says why not when it doesn't work. */
    boolean makePeace(ServerPlayer p, People people) {
        Civ c = this.galaxy.civ(p);
        List<Cost> cost = this.tribute(c, people);
        if (cost.isEmpty()) {
            Galaxy.say(p, "The " + people.title + " aren't angry with you", ChatFormatting.GRAY);
            return false;
        }
        if (this.galaxy.invasions.stream().anyMatch(i -> i.attacker.equals(c.id) && i.planet.aliens == people && i.planet.alien())) {
            Galaxy.say(p, "Not while you're attacking their planet", ChatFormatting.RED);
            return false;
        }
        if (!Cost.pay(p, cost)) {
            Galaxy.say(p, "You don't have the tribute on you", ChatFormatting.RED);
            return false;
        }
        Standing s = this.standing(c, people);
        s.until = 0;
        this.change(c, people, -s.points, "Peace");
        this.raids.stream().filter(r -> r.people == people && r.target.equals(c.id)).toList().forEach(r -> this.end(r, null));
        this.galaxy.save(true);
        SubServers.savePlayer(p);
        return true;
    }

    // ------------------------------------------------------------------ talking to them

    /** A right-click on one of them. False when it isn't one of ours. */
    boolean use(ServerPlayer p, Entity e, InteractionHand hand) {
        Folk f = folk(e);
        if (f == null) {
            return Fighter.of(e) != null; // nobody milks, shears or leads a guard
        }
        if (hand != InteractionHand.MAIN_HAND) {
            return true;
        }
        Standing.Mood mood = this.mood(f.planet, p.getUUID());
        if (this.galaxy.invasionOf(f.planet) != null) {
            say(p, f, "Not now, we're under attack!");
        } else if (mood.price > 0 && this.foe(f.planet, p.getUUID())) {
            say(p, f, "Leave us alone! Come back when our guards have calmed down.");
            f.mob.makeSound(SoundEvents.VILLAGER_NO);
        } else if (mood.price == 0) {
            say(p, f, "Leave us alone! (A tribute brings peace: /galaxy aliens)");
            f.mob.makeSound(SoundEvents.VILLAGER_NO);
        } else if (p.isShiftKeyDown() && !p.getMainHandItem().isEmpty()) {
            this.gift(p, f, p.getMainHandItem());
        } else if (f.role.trades()) {
            Player customer = Market.customer(f.mob);
            if (customer instanceof ServerPlayer hidden && hidden != p && Vanish.is(hidden)) { // nobody may notice them
                hidden.closeContainer();
                customer = null;
            }
            if (customer != null && customer != p) {
                say(p, f, "One moment, someone else is trading with me.");
            } else {
                Market.open(this.galaxy, f.planet, f.mob, f.role, p);
            }
        } else if (f.role == Village.Role.ELDER) {
            AliensMenu.open(p, this.galaxy, f.planet);
        } else {
            String[] lines = {"The traders on the square have what you're looking for.", "Our elder stands in front of the hall. Talk to them about our people.",
                "We like " + loved(f.planet.aliens).getName(new ItemStack(loved(f.planet.aliens))).getString().toLowerCase(java.util.Locale.ROOT) + " and gold. Sneak and right-click one of us to give something.",
                "Please don't take anything from our houses.", "The more friends we are, the less you pay."};
            say(p, f, lines[p.getRandom().nextInt(lines.length)]);
            f.mob.makeSound(SoundEvents.VILLAGER_AMBIENT);
        }
        return true;
    }

    private static void say(ServerPlayer p, Folk f, String text) {
        p.sendSystemMessage(f.mob.getCustomName().copy().append(Component.literal(": " + text).withStyle(ChatFormatting.WHITE)));
    }

    // ------------------------------------------------------------------ hurting them

    /** Can this hurt someone who lives there? Only players can: nothing happens to them while nobody means it. */
    boolean mayHurt(Folk f, DamageSource source) {
        if (source.is(DamageTypeTags.BYPASSES_INVULNERABILITY)) {
            return true;
        }
        ServerPlayer p = Fighter.behind(source);
        if (p == null) {
            return false;
        }
        if (!p.isCreative() && (p.getUUID().equals(f.planet.owner) || p.getUUID().equals(f.planet.town.lord))) {
            p.sendOverlayMessage(Component.literal("They're your people").withStyle(ChatFormatting.GRAY));
            return false;
        }
        return true;
    }

    void folkHurt(Folk f, ServerPlayer by) {
        this.wronged(by, f.planet, 5, "You hurt one of them", true);
    }

    void folkFell(Folk f, ServerPlayer by) {
        ServerLevel level = this.galaxy.level();
        FOLK.remove(f.mob.getUUID());
        level.sendParticles(net.minecraft.core.particles.ParticleTypes.POOF, f.mob.getX(), f.mob.getY(0.5), f.mob.getZ(), 20, 0.3, 0.6, 0.3, 0.03);
        level.playSound(null, f.mob.blockPosition(), SoundEvents.VILLAGER_DEATH, SoundSource.NEUTRAL, 1.0F, 1.0F);
        f.mob.discard();
        this.died(f.planet, f.mob);
        if (by != null) {
            this.wronged(by, f.planet, 30, "You killed one of them", true);
        }
    }

    void guardFell(Fighter f, ServerPlayer by) {
        this.died(f.planet, f.mob);
        if (by != null) {
            this.wronged(by, f.planet, 10, "You killed a guard", true);
        }
    }

    private void died(Planet planet, Mob mob) {
        Mob[] all = this.villages.get(planet);
        for (int i = 0; all != null && i < all.length; i++) {
            if (all[i] == mob) {
                all[i] = null;
                planet.town.dead.put(i, this.galaxy.level().getGameTime() + BACK);
                this.galaxy.changed();
            }
        }
    }

    /** How many guards of this village are left to fight, whether they're loaded or not. */
    int guards(Planet planet) {
        List<Village.Spot> spots = planet.village().spots;
        long now = this.galaxy.level().getGameTime();
        int n = 0;
        for (int i = 0; i < spots.size(); i++) {
            n += spots.get(i).role() == Village.Role.GUARD && !planet.town.dead(i, now) ? 1 : 0;
        }
        return Fighter.peaceful(this.galaxy.level()) ? 0 : n;
    }

    // ------------------------------------------------------------------ every tick

    void tick(int now) {
        if (now % 100 == 0 && this.on && this.galaxy.players().stream().anyMatch(p -> !SubServers.waitsForLobby(p))) {
            this.settle();
        }
        if (now % 5 == 0) {
            for (Planet p : this.galaxy.planets()) {
                if (p.aliens != null) {
                    this.live(p, now);
                }
            }
        }
        for (Raid r : List.copyOf(this.raids)) {
            this.tick(r);
        }
        if (now % 20 == 0) {
            for (ServerPlayer p : List.copyOf(this.galaxy.players())) {
                Civ c = this.galaxy.civ(p.getUUID());
                if (c != null && !c.startOver && !p.isSpectator() && !SubServers.waitsForLobby(p)) {
                    this.tick(p, c);
                }
            }
            this.galaxy.invasions.forEach(this::help);
        }
    }

    /** Everyone in this village: who should be there and isn't is made, and nobody stays when there's nobody to see them. */
    private void live(Planet planet, int now) {
        Mob[] here = this.villages.get(planet);
        Invasion attack = this.galaxy.invasionOf(planet);
        boolean seen = this.on && !planet.destroyed && !planet.resetting() && !planet.town.gone
            && (attack != null || this.galaxy.nuclear.missileTo(planet) != null || this.galaxy.players().stream().anyMatch(p -> planet.contains(p.position()))); // (guards also defend it against someone who stays away, and shoot at a missile)
        if (!seen) {
            // a moment longer, for someone who only steps out for a moment
            if (here != null && (planet.town.gone || planet.destroyed || !this.on || this.alone.merge(planet, 5, Integer::sum) > 100)) {
                this.clear(planet);
            }
            return;
        }
        this.alone.remove(planet);
        Village village = planet.village();
        if (here == null) {
            here = new Mob[village.spots.size()];
            this.villages.put(planet, here);
        }
        ServerLevel level = this.galaxy.level();
        long time = level.getGameTime();
        boolean attacked = attack != null;
        for (int i = 0; i < here.length; i++) {
            Village.Spot spot = village.spots.get(i);
            if (here[i] != null && here[i].isRemoved()) {
                FOLK.remove(here[i].getUUID());
                here[i] = null; // its chunk isn't loaded any more
            }
            if (here[i] != null) {
                Folk f = folk(here[i]);
                if (f != null) {
                    this.live(f, now, attacked);
                }
                continue;
            }
            BlockPos at = new BlockPos(planet.x() + spot.at().getX(), Planet.CENTER_Y + spot.at().getY(), planet.z() + spot.at().getZ());
            boolean guard = spot.role() == Village.Role.GUARD;
            if (now % 20 != 0 || planet.town.dead(i, time) || !level.isPositionEntityTicking(at) || guard && Fighter.peaceful(level)) {
                continue;
            }
            Vec3 stand = this.stand(level, at);
            if (stand != null) {
                here[i] = guard ? Fighter.alien(this.galaxy, Fighter.Kind.GUARD, planet, planet.aliens, null, stand, stand).mob : this.make(planet, i, spot, stand);
            }
        }
    }

    /** Where someone stands who belongs here: right there, or on top of what was built or dug there since. */
    private Vec3 stand(ServerLevel level, BlockPos at) {
        boolean free = level.getBlockState(at).getCollisionShape(level, at).isEmpty() && level.getBlockState(at.above()).getCollisionShape(level, at.above()).isEmpty()
            && !level.getBlockState(at.below()).getCollisionShape(level, at.below()).isEmpty();
        return free ? Vec3.atBottomCenterOf(at) : Fighter.near(level, Vec3.atBottomCenterOf(at), 0, 5);
    }

    private void clear(Planet planet) {
        Mob[] here = this.villages.remove(planet);
        this.alone.remove(planet);
        for (Mob m : here == null ? new Mob[0] : here) {
            if (m != null) {
                FOLK.remove(m.getUUID());
                if (Fighter.of(m) != null) {
                    Fighter.of(m).leave();
                }
                m.discard();
            }
        }
    }

    /** The galaxy closes, or its world is deleted. */
    void clear() {
        List.copyOf(this.villages.keySet()).forEach(this::clear);
        Fighter.all().stream().filter(f -> f.galaxy == this.galaxy).forEach(Fighter::leave);
        this.raids.clear();
    }

    /** A villager in the clothes of their people, with none of its own ideas: no work, no beds, no children. */
    private Mob make(Planet planet, int spot, Village.Spot where, Vec3 at) {
        ServerLevel level = this.galaxy.level();
        People people = planet.aliens;
        Villager v = EntityTypes.VILLAGER.create(level, EntitySpawnReason.MOB_SUMMONED);
        v.snapTo(at.x, at.y, at.z, where.yaw(), 0);
        v.setYHeadRot(where.yaw());
        v.setYBodyRot(where.yaw());
        ResourceKey<VillagerProfession> work = switch (where.role()) {
            case GROWER -> VillagerProfession.FARMER;
            case MINER -> VillagerProfession.TOOLSMITH;
            case KEEPER -> VillagerProfession.CLERIC;
            case ELDER -> VillagerProfession.LIBRARIAN;
            default -> VillagerProfession.NONE;
        };
        v.setVillagerData(v.getVillagerData().withType(level.registryAccess(), people.clothes).withProfession(level.registryAccess(), work).withLevel(where.role() == Village.Role.ELDER ? 5 : 2));
        v.setVillagerDataFinalized(true);
        v.setItemSlot(EquipmentSlot.HEAD, new ItemStack(BuiltInRegistries.ITEM.getValue(Identifier.withDefaultNamespace(people.hat))));
        v.setDropChance(EquipmentSlot.HEAD, 0.0F);
        v.setPersistenceRequired();
        v.setCanPickUpLoot(false);
        v.getAttribute(Attributes.SCALE).setBaseValue(people.scale * (where.role() == Village.Role.ELDER ? 1.15 : 1));
        String name = people.names[Math.floorMod(planet.id * 7 + spot * 3, people.names.length)];
        String title = switch (where.role()) {
            case GROWER -> name + ", buys goods";
            case MINER -> name + ", sells ore";
            case KEEPER -> name + ", sells rare things";
            case ELDER -> "Elder " + name;
            default -> name;
        };
        v.setCustomName(Component.literal(title).withStyle(people.color));
        v.setCustomNameVisible(where.role() != Village.Role.FOLK);
        v.getBrain().removeAllBehaviors();
        FOLK.put(v.getUUID(), new Folk(planet, spot, where.role(), v, at));
        Rig.addTemp(level, v);
        return v;
    }

    private void live(Folk f, int now, boolean attacked) {
        Villager v = f.mob;
        if (v.isPassenger()) {
            v.stopRiding();
        }
        if (v.isLeashed()) {
            v.dropLeash();
        }
        double away = v.position().distanceTo(f.home);
        if (away > (f.role == Village.Role.FOLK ? 16 : 6) || v.getY() < f.home.y - 6) {
            v.getNavigation().stop();
            v.teleportTo(f.home.x, f.home.y, f.home.z);
            v.resetFallDistance();
            return;
        }
        ServerPlayer near = null;
        for (ServerPlayer p : this.galaxy.players()) {
            if (!p.isSpectator() && !Vanish.is(p) && p.distanceToSqr(v) < 49 && (near == null || p.distanceToSqr(v) < near.distanceToSqr(v))) {
                near = p;
            }
        }
        if (near != null) {
            v.getLookControl().setLookAt(near, 30, 30);
        }
        if (now % 20 != 0) {
            return;
        }
        if (f.role != Village.Role.FOLK) {
            if (away > 0.8) {
                v.getNavigation().moveTo(f.home.x, f.home.y, f.home.z, 0.5);
            }
        } else if (attacked) {
            v.getNavigation().moveTo(f.home.x, f.home.y, f.home.z, 0.8); // home, and stay there
        } else if (v.getNavigation().isDone() && v.getRandom().nextInt(near != null ? 12 : 5) == 0) {
            v.getNavigation().moveTo(f.home.x + v.getRandom().nextGaussian() * 5, f.home.y, f.home.z + v.getRandom().nextGaussian() * 5, 0.5);
        }
    }

    // ------------------------------------------------------------------ visits, gifts, raids and help

    /** Every second for everyone who plays. */
    private void tick(ServerPlayer p, Civ c) {
        Planet here = this.galaxy.planetAt(p.position());
        if (this.on && here != null && here.alien() && !Vanish.is(p)) {
            this.visit(p, c, here);
        }
        for (People people : People.values()) {
            Standing s = c.standings.get(people);
            if (s == null || s.mood() != Standing.Mood.WAR || !this.on || !this.raidsOn) {
                continue;
            }
            s.raid -= 20;
            if (s.raid <= 0 && this.raid(p, c, people)) {
                s.raid = RAID_PAUSE + p.getRandom().nextInt(RAID_PAUSE);
                this.galaxy.changed();
            } // (how long it still takes is saved once a minute, by Empires.tick)
        }
    }

    private void visit(ServerPlayer p, Civ c, Planet here) {
        People people = here.aliens;
        Standing s = this.standing(c, people);
        long now = this.galaxy.level().getGameTime();
        if (!s.met && Math.hypot(p.getX() - here.x(), p.getZ() - here.z()) < 70) {
            s.met = true;
            this.galaxy.changed();
            Galaxy.title(p, "The " + people.title, people.kind.substring(0, 1).toUpperCase(java.util.Locale.ROOT) + people.kind.substring(1) + " live on " + here.name, people.color);
            Galaxy.say(p, "You found the " + people.title + ", the " + people.kind + " of " + here.name + ". Right-click the traders on their square to trade: one buys goods for emeralds, two sell for them.", ChatFormatting.GREEN);
            Galaxy.say(p, "Trades and gifts (sneak and right-click one of them) make you friends. Breaking, stealing and hurting makes you enemies. /galaxy aliens shows what they think of you.", ChatFormatting.YELLOW);
        }
        if (s.mood() == Standing.Mood.ALLY && this.galaxy.invasionOf(here) == null) {
            if (s.gift == 0 || s.gift > now + Standing.PERIOD * 2L) {
                s.gift = now + Standing.PERIOD;
                this.galaxy.changed();
            } else if (now >= s.gift) {
                Folk elder = FOLK.values().stream().filter(f -> f.planet == here && f.role == Village.Role.ELDER).findFirst().orElse(null);
                if (elder != null && elder.mob.distanceToSqr(p) < 24 * 24) {
                    s.gift = now + Standing.PERIOD * 2L;
                    Gear.give(p, new ItemStack(Items.EMERALD, 8));
                    Gear.give(p, new ItemStack(loot(people), 6));
                    say(p, elder, "For you, friend. We keep something aside for you now and then.");
                    elder.mob.makeSound(SoundEvents.VILLAGER_CELEBRATE);
                    this.galaxy.save(true);
                    SubServers.savePlayer(p);
                }
            }
        }
    }

    private static Item loot(People people) {
        return switch (people) {
            case SPORRI -> Items.GOLDEN_CARROT;
            case IRIDI -> Items.LAPIS_LAZULI;
            case CINDARI -> Items.GOLD_INGOT;
        };
    }

    /** Can they raid this player right now? Never through a shield, only at home, and only one at a time. */
    boolean raid(ServerPlayer p, Civ c, People people) {
        Planet home = this.galaxy.home(c);
        if (home == null || this.galaxy.planetAt(p.position()) != home || this.galaxy.shielded(home) || home.generator != null || home.resetting() || home.town != null && home.town.uprising > 0 || this.galaxy.invasionOf(home) != null
            || p.isCreative() || p.isSpectator() || !p.isAlive() || Vanish.is(p) || Rig.under(p) != null || Fighter.peaceful(this.galaxy.level())
            || this.raids.stream().anyMatch(r -> r.target.equals(c.id))
            || this.galaxy.planets().stream().noneMatch(x -> x.aliens == people && x.alien() && !c.id.equals(x.town.lord))) {
            return false;
        }
        Raid r = new Raid(people, c.id, home);
        this.raids.add(r);
        Galaxy.title(p, people.title + " raid", "They beam down around you. Fight them off!", ChatFormatting.RED);
        Galaxy.say(p, "The " + people.title + " are at war with you: raiders are coming down on " + home.name + "! They leave again after 3 minutes. A tribute brings peace: /galaxy aliens", ChatFormatting.RED);
        this.galaxy.level().playSound(null, p.getX(), p.getY(), p.getZ(), SoundEvents.RAID_HORN.value(), SoundSource.HOSTILE, 60.0F, 0.9F);
        return true;
    }

    private void tick(Raid r) {
        ServerPlayer p = this.galaxy.online(r.target);
        r.left--;
        if (p == null || Vanish.is(p) || !p.isAlive() || p.isCreative() || this.galaxy.planetAt(p.position()) != r.planet || r.left <= 0 || !this.on || !this.raidsOn || this.galaxy.shielded(r.planet)) {
            this.end(r, "The " + r.people.title + " raiders are gone again");
            return;
        }
        if (r.came < RAIDERS && r.left % 15 == 0) {
            Vec3 at = Fighter.near(this.galaxy.level(), p.position(), 9, 18);
            if (at != null) {
                Fighter f = Fighter.alien(this.galaxy, Fighter.Kind.RAIDER, r.planet, r.people, r.target, at, p.position());
                f.leash = 60;
                r.came++;
                this.galaxy.level().playSound(null, at.x, at.y, at.z, SoundEvents.ENDERMAN_TELEPORT, SoundSource.HOSTILE, 1.0F, 0.7F);
            }
        }
        if (r.left % 40 == 0) {
            this.raiders(r).forEach(f -> f.post = p.position());
        }
    }

    List<Fighter> raiders(Raid r) {
        return Fighter.on(r.planet).stream().filter(f -> f.kind == Fighter.Kind.RAIDER && f.people == r.people && f.side.equals(r.target)).toList();
    }

    private void end(Raid r, String why) {
        this.raids.remove(r);
        this.raiders(r).forEach(Fighter::leave);
        ServerPlayer p = this.galaxy.online(r.target);
        if (p != null && why != null) {
            Galaxy.say(p, why, ChatFormatting.YELLOW);
        }
    }

    void raiderFell(Fighter f) {
        for (Raid r : List.copyOf(this.raids)) {
            if (r.planet == f.planet && r.target.equals(f.side) && r.came >= RAIDERS && this.raiders(r).isEmpty()) {
                this.end(r, "You beat the " + r.people.title + " raiders!");
            }
        }
        this.galaxy.empires.rebelFell(f);
    }

    /** Allies send some fighters to whoever is invaded while they're there, once each time. Whoever of them is still alive is there again after a restart. */
    private void help(Invasion attack) {
        ServerPlayer owner = attack.planet.owner == null || attack.crack || attack.helped && attack.helping == 0 || !this.on ? null : this.galaxy.online(attack.planet.owner);
        if (owner == null || Vanish.is(owner) || this.galaxy.planetAt(owner.position()) != attack.planet || Fighter.peaceful(this.galaxy.level())) {
            return;
        }
        if (attack.helped) {
            int here = (int) Fighter.on(attack.planet).stream().filter(f -> f.kind == Fighter.Kind.HELPER && !f.mob.isRemoved()).count();
            this.land(attack, owner, attack.helpers, attack.helping - here);
            return;
        }
        Civ c = this.galaxy.civ(owner.getUUID());
        for (People people : People.values()) {
            boolean left = this.galaxy.planets().stream().anyMatch(x -> x.aliens == people && x.alien());
            if (!left || c.standings.get(people) == null || c.standings.get(people).mood() != Standing.Mood.ALLY) {
                continue;
            }
            if (this.land(attack, owner, people, HELPERS)) {
                attack.helped = true;
                attack.helpers = people;
                attack.helping = HELPERS; // (who found no room to stand comes a moment later)
                this.galaxy.changed();
                this.galaxy.announce("The " + people.title + " came to help " + this.galaxy.actor(c) + " on " + attack.planet.name + "!", people.color);
                return;
            }
        }
    }

    /** Puts this many of them down around whose planet it is. Did anyone find a place? */
    private boolean land(Invasion attack, ServerPlayer owner, People people, int count) {
        boolean came = false;
        for (int i = 0; i < count; i++) {
            Vec3 at = Fighter.near(this.galaxy.level(), owner.position(), 3, 7);
            if (at != null) {
                Fighter.alien(this.galaxy, Fighter.Kind.HELPER, attack.planet, people, owner.getUUID(), at, attack.where()).leash = 40;
                came = true;
            }
        }
        return came;
    }

    void helperFell(Fighter f) {
        Invasion attack = this.galaxy.invasionOf(f.planet);
        if (attack != null && attack.helping > 0) {
            attack.helping--;
            this.galaxy.changed();
        }
    }

    /** An attack is over: who came to help goes home. */
    void attackOver(Invasion attack) {
        Fighter.on(attack.planet).stream().filter(f -> f.kind == Fighter.Kind.HELPER).forEach(Fighter::leave);
    }

    // ------------------------------------------------------------------ war

    /** Someone starts to conquer, crack or bomb one of their planets. */
    void attackedBy(Civ c, Planet planet, String why) {
        this.change(c, planet.aliens, -200, why);
    }

    /** This planet has another owner now, or it's gone: nobody there fights for whoever had it before. */
    void changedHands(Planet planet) {
        Fighter.on(planet).forEach(Fighter::leave);
        if (planet.town != null) {
            planet.town.lord = null;
            planet.town.unrest = 0;
            planet.town.uprising = 0;
            this.clear(planet);
        }
    }

    /** A nuclear explosion on this planet: nobody who lives there or fights there survives it this close by, also while nobody's near to see it. */
    void nuked(Planet planet, Vec3 at, double reach) {
        for (Fighter f : Fighter.on(planet)) {
            if (f.mob.position().distanceTo(at) < reach) {
                f.fell(null);
            }
        }
        if (planet.town == null || planet.town.gone) {
            return;
        }
        List<Village.Spot> spots = planet.village().spots;
        Mob[] here = this.villages.get(planet);
        for (int i = 0; i < spots.size(); i++) {
            BlockPos spot = spots.get(i).at();
            Folk f = here == null ? null : folk(here[i]);
            if (f != null && f.mob.position().distanceTo(at) < reach) {
                this.folkFell(f, null);
            } else if ((here == null || here[i] == null) && !planet.town.dead(i, this.galaxy.level().getGameTime())
                && at.distanceTo(new Vec3(planet.x() + spot.getX(), Planet.CENTER_Y + spot.getY(), planet.z() + spot.getZ())) < reach) {
                planet.town.dead.put(i, this.galaxy.level().getGameTime() + BACK);
            }
        }
        this.galaxy.changed();
    }

    /** Something this player shot or threw exploded: on an alien planet they mind, unless it's meant for who attacks them. */
    void blewUp(ServerPlayer p, Vec3 at) {
        Planet there = this.galaxy.planetAt(at);
        Invasion attack = there == null ? null : this.galaxy.invasionOf(there);
        if (there != null && there.alien() && (attack == null || attack.attacker.equals(p.getUUID()))) {
            this.wronged(p, there, 10, "You bomb their planet", true);
        }
    }

    /** The attack on their planet was beaten: they thank everyone who fought for them. */
    void saved(Invasion attack) {
        for (UUID id : attack.defenders()) {
            Civ c = this.galaxy.civ(id);
            if (c != null && !id.equals(attack.attacker)) {
                this.change(c, attack.planet.aliens, 25, "You defended them");
            }
        }
    }

    /** What plundering a conquered village brings. Everyone there flees for good. */
    boolean plunder(ServerPlayer p, Planet planet) {
        if (planet.aliens == null || planet.town.gone || !p.getUUID().equals(planet.owner)) {
            return false;
        }
        planet.town.gone = true;
        planet.town.uprising = 0;
        this.galaxy.empires.rebelsLeave(planet);
        this.clear(planet);
        this.galaxy.changed();
        this.galaxy.save(true);
        Gear.give(p, new ItemStack(Items.EMERALD, 48));
        Gear.give(p, new ItemStack(Items.GOLD_INGOT, 40));
        Gear.give(p, new ItemStack(Items.DIAMOND, 14));
        Gear.give(p, new ItemStack(BuiltInRegistries.ITEM.getValue(Identifier.withDefaultNamespace(planet.aliens.treasure)), planet.aliens.treasures * 2));
        SubServers.savePlayer(p);
        this.change(this.galaxy.civ(p), planet.aliens, -40, "You plundered " + planet.name);
        this.galaxy.announce(this.galaxy.actor(this.galaxy.civ(p)) + " plundered " + planet.name + ". The " + planet.aliens.title + " there fled", ChatFormatting.DARK_RED);
        return true;
    }
}
