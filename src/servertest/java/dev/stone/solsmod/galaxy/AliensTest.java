package dev.stone.solsmod.galaxy;

import dev.stone.solsmod.servertest.ServerTests;
import dev.stone.solsmod.servertest.TestClient;
import dev.stone.solsmod.sub.SubServers;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.trading.MerchantOffers;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

import static dev.stone.solsmod.servertest.ServerTests.check;
import static dev.stone.solsmod.servertest.ServerTests.sleep;

/** The alien peoples of a galaxy: their planets, trading, friendship and war. Neither player here has Solsmod, and AlienB has no resource pack. */
public final class AliensTest extends AlienWorld {
    public static void register(Map<String, ServerTests.Test> tests) {
        tests.put("aliens: planets of their own, also in a galaxy from before", t -> new AliensTest(t).planets());
        tests.put("aliens: every village is whole and can stay as it is", t -> new AliensTest(t).villages());
        tests.put("aliens: they live there once, whatever happens", t -> new AliensTest(t).once());
        tests.put("aliens: trading and stock", t -> new AliensTest(t).trading());
        tests.put("aliens: nothing they sell can be made into what they buy", t -> new AliensTest(t).noLoops());
        tests.put("aliens: friendship, gifts, anger and peace", t -> new AliensTest(t).friendship());
        tests.put("aliens: raids", t -> new AliensTest(t).raids());
        tests.put("aliens: someone vanished is left alone", t -> new AliensTest(t).vanished());
        tests.put("aliens: conquering a planet", t -> new AliensTest(t).conquered());
        tests.put("aliens: saving a planet", t -> new AliensTest(t).saved());
        tests.put("aliens: allies come to help", t -> new AliensTest(t).allies());
        tests.put("aliens: cracking a planet", t -> new AliensTest(t).cracked());
        tests.put("aliens: their treasure", t -> new AliensTest(t).treasure());
        tests.put("aliens: a nuclear missile", t -> new AliensTest(t).nuked());
        tests.put("aliens: power armor and uranium", t -> new AliensTest(t).nuclearAge());
        tests.put("aliens: turned off by an op", t -> new AliensTest(t).off());
    }

    private AliensTest(ServerTests t) {
        super(t);
    }

    private List<Planet> alienPlanets() {
        return this.t.fromServer(() -> this.g.planets().stream().filter(p -> p.aliens != null).toList());
    }

    // ------------------------------------------------------------------ their planets

    private void planets() throws Exception {
        this.in(this.a, this.b);
        this.t.waitFor("three alien planets", () -> this.alienPlanets().size() == 3);
        List<Planet> all = this.alienPlanets();
        check(EnumSet.copyOf(all.stream().map(p -> p.aliens).toList()).size() == 3, "not one planet for each people: " + all.stream().map(p -> p.aliens).toList());
        for (Planet p : all) {
            check(p.id >= Galaxy.ALIENS && p.alien() && p.owner == null && Math.max(Math.abs(p.cellX), Math.abs(p.cellZ)) >= 2, p.name + " isn't a flight away from the station");
        }
        check(this.t.fromServer(() -> this.home(this.a).id) < 10, "the aliens take planets away from players");
        this.open(this.a, "galaxy map", GalaxyMenu.class);
        Planet one = all.getFirst();
        check(java.util.stream.IntStream.range(0, 45).anyMatch(i -> this.a.menuName(i).equals(one.name)), one.name + " isn't on the map");
        this.close(this.a);
        this.open(this.b, "galaxy aliens", AliensMenu.class);
        for (int i = 0; i < 3; i++) {
            check(this.b.menuName(AliensMenu.FIRST + 9 * i).equals("The " + People.values()[i].title), "the aliens page shows " + this.b.menuName(AliensMenu.FIRST + 9 * i));
        }
        this.b.clickMenu(AliensMenu.FIRST + AliensMenu.PLANETS);
        this.t.waitFor("a course", () -> this.civ(this.b).course >= Galaxy.ALIENS);
        this.close(this.b);
        // the same galaxy as an older Solsmod saved it, with chunks made all around the station already
        this.t.onServer(() -> {
            SubServers.toLobby(this.p(this.a));
            SubServers.toLobby(this.p(this.b));
            this.g.save(true);
        });
        java.nio.file.Path file = SubServers.dimensionDir(this.t.server, NAME, "").resolve("solsmod_galaxy.dat");
        CompoundTag save = NbtIo.readCompressed(file, NbtAccounter.unlimitedHeap());
        ListTag planets = new ListTag();
        save.getListOrEmpty("planets").stream().filter(p -> !((CompoundTag) p).contains("aliens")).forEach(planets::add);
        check(planets.size() == save.getListOrEmpty("planets").size() - 3, "the alien planets aren't saved");
        save.put("planets", planets);
        save.getListOrEmpty("civs").forEach(c -> List.of("aliens", "sworn", "served").forEach(((CompoundTag) c)::remove));
        save.remove("aliens");
        save.remove("alien_raids");
        Set<Long> taken = new HashSet<>();
        for (int x = -2; x <= 2; x++) {
            for (int z = -2; z <= 2; z++) {
                taken.add(Planet.cellKey(x, z));
            }
        }
        save.putLongArray("spoiled", taken.stream().mapToLong(Long::longValue).toArray());
        this.t.onServer(() -> {
            this.g.aliens.clear();
            try {
                NbtIo.writeCompressed(save, file);
            } catch (java.io.IOException e) {
                throw new IllegalStateException(e);
            }
            this.reopen();
        });
        check(this.alienPlanets().isEmpty() && this.civ(this.a) != null && this.civ(this.a).empire == null && this.civ(this.a).lord == null, "the galaxy from before wasn't read");
        this.in(this.a);
        this.t.waitFor("aliens in the galaxy from before", () -> this.alienPlanets().size() == 3);
        check(this.alienPlanets().stream().noneMatch(p -> taken.contains(Planet.cellKey(p.cellX, p.cellZ))), "an alien planet is where chunks were made already");
        check(this.t.fromServer(() -> this.g.aliens.on && this.g.aliens.raidsOn), "aliens are off in a galaxy from before");
        // and nothing about them changes over a restart
        List<Planet> before = this.alienPlanets();
        this.restart();
        for (Planet p : before) {
            Planet q = this.t.fromServer(() -> this.g.planet(p.id));
            check(q != null && q.aliens == p.aliens && q.name.equals(p.name) && q.cellX == p.cellX && q.cellZ == p.cellZ && q.shape().oreCount().equals(p.shape().oreCount()), p.name + " changed over a restart");
        }
        sleep(6000);
        check(this.alienPlanets().size() == 3, "more alien planets came after a restart");
    }

    /** Everything grows and stands where it can stay, for each people, and a player without anything of ours can be there. */
    private void villages() {
        this.in(this.a, this.b);
        for (People people : People.values()) {
            Planet p = this.planet(people);
            this.village(this.b, p);
            this.t.onServer(() -> this.p(this.b).setGameMode(GameType.CREATIVE));
            for (Aliens.Folk f : this.folk(p)) {
                check(f.mob().position().distanceTo(f.home()) < 17, f.role() + " of " + p.name + " isn't at home");
            }
            check(this.folk(p).stream().filter(f -> f.role().trades()).count() == 3 && this.folk(p).stream().filter(f -> f.role() == Village.Role.ELDER).count() == 1, "the traders or the elder of " + p.name + " aren't there");
            Aliens.Folk elder = this.one(p, Village.Role.ELDER);
            this.t.waitFor("AlienB to see the elder of " + p.name, () -> this.b.sees(elder.mob().getId()));
            this.told(this.b, "You found the " + people.title);
            Map<String, Integer> wrong = new java.util.TreeMap<>();
            for (int i = p.x() - 62; i <= p.x() + 62; i += 5) {
                int x = i;
                this.t.onServer(() -> { // a slice at a time: the server has to go on in between
                    ServerLevel level = this.g.level();
                    int top = p.spawn().getY();
                    for (BlockPos pos : BlockPos.betweenClosed(x, top - 14, p.z() - 62, x + 4, top + 22, p.z() + 62)) {
                        if (Math.hypot(pos.getX() - p.x(), pos.getZ() - p.z()) > 62 || !level.isLoaded(pos)) {
                            continue;
                        }
                        BlockState s = level.getBlockState(pos);
                        String why = s.isAir() ? null : !s.canSurvive(level, pos) ? "can't stay" : (s.is(Blocks.WATER) || s.is(Blocks.LAVA)) && runs(level, pos) ? "runs out"
                            : s.getBlock() instanceof net.minecraft.world.level.block.FallingBlock && level.getBlockState(pos.below()).isAir() ? "would fall" : null;
                        if (why != null) {
                            wrong.merge(BuiltInRegistries.BLOCK.getKey(s.getBlock()).getPath() + " " + why + " (one at " + pos.getX() + " " + pos.getY() + " " + pos.getZ() + ")", 1, Integer::sum);
                        }
                    }
                });
            }
            check(wrong.isEmpty(), "on " + p.name + " of the " + people.title + ": " + wrong.toString().substring(0, Math.min(700, wrong.toString().length())));
            check(this.b.disconnected() == null, "AlienB was disconnected on " + p.name + ": " + this.b.disconnected());
        }
        // nobody notices players leave: the village is put away again
        Planet last = this.planet(People.CINDARI);
        this.t.onServer(() -> this.g.toHome(this.p(this.b), this.civ(this.b)));
        this.t.waitFor("the empty village to be put away", () -> this.folk(last).isEmpty() && this.fighters(last, Fighter.Kind.GUARD).isEmpty());
    }

    private static boolean runs(ServerLevel level, BlockPos pos) {
        return Arrays.stream(Direction.values()).anyMatch(d -> d != Direction.UP && level.getBlockState(pos.relative(d)).isAir());
    }

    private void once() {
        this.in(this.a, this.b);
        Planet p = this.planet(People.SPORRI);
        this.village(this.a, p);
        this.t.waitFor("six guards", () -> this.fighters(p, Fighter.Kind.GUARD).size() == 6);
        // someone who leaves and comes back
        this.t.onServer(() -> this.g.toHome(this.p(this.a), this.civ(this.a)));
        sleep(1500);
        this.village(this.a, p);
        this.t.waitFor("the guards after coming back", () -> this.fighters(p, Fighter.Kind.GUARD).size() >= 6); // (each comes once the chunk they stand in runs)
        sleep(1500);
        check(this.folk(p).size() == 7 && this.fighters(p, Fighter.Kind.GUARD).size() == 6, "after coming back there are " + this.folk(p).size() + " aliens and " + this.fighters(p, Fighter.Kind.GUARD).size() + " guards");
        // what a crash leaves in the world's files: they're thrown away when they load
        Aliens.Folk elder = this.one(p, Village.Role.ELDER);
        this.t.onServer(() -> {
            for (Entity e : List.of((Entity) elder.mob(), this.fighters(p, Fighter.Kind.GUARD).getFirst().mob)) {
                CompoundTag saved = this.nbt(e);
                saved.remove("UUID");
                Entity copy = net.minecraft.world.entity.EntityType.loadEntityRecursive(e.getType(), saved, this.g.level(), net.minecraft.world.entity.EntitySpawnReason.LOAD, x -> x);
                check(copy.entityTags().contains(Rig.TEMP), "they aren't marked as made by us");
                this.g.level().addFreshEntity(copy);
            }
        });
        sleep(1000);
        check(this.everyone(p) == 13, "a crash doubled them: " + this.everyone(p));
        this.restart();
        Planet same = this.t.fromServer(() -> this.g.planet(p.id));
        this.t.waitFor("the village after a restart", () -> this.folk(same).size() == 7 && this.fighters(same, Fighter.Kind.GUARD).size() == 6);
        sleep(1000);
        check(this.everyone(same) == 13, "a restart doubled them: " + this.everyone(same));
        // nothing a villager normally does: no job, no child, no zombie, and nobody but a player hurts them
        Aliens.Folk grower = this.one(same, Village.Role.GROWER);
        this.t.onServer(() -> {
            grower.mob().getInventory().addItem(new ItemStack(Items.BREAD, 12));
            this.g.level().setBlockAndUpdate(grower.mob().blockPosition().above(3), Blocks.LECTERN.defaultBlockState());
            check(!grower.mob().hurtServer(this.g.level(), this.g.level().damageSources().lava(), 50) && !grower.mob().hurtServer(this.g.level(), this.g.level().damageSources().generic(), 50), "something hurt an alien without anyone meaning it");
        });
        sleep(2000);
        this.t.onServer(() -> {
            check(grower.mob().getVillagerData().profession().is(net.minecraft.world.entity.npc.villager.VillagerProfession.FARMER) && !grower.mob().getBrain().hasMemoryValue(net.minecraft.world.entity.ai.memory.MemoryModuleType.JOB_SITE), "an alien took a job: " + grower.mob().getVillagerData());
            this.g.level().setBlockAndUpdate(grower.mob().blockPosition().above(3), Blocks.AIR.defaultBlockState());
        });
        check(this.everyone(same) == 13, "they had a child");
    }

    private CompoundTag nbt(Entity e) {
        var out = net.minecraft.world.level.storage.TagValueOutput.createWithContext(net.minecraft.util.ProblemReporter.DISCARDING, this.g.level().registryAccess());
        e.save(out);
        return out.buildResult();
    }

    /** Every villager and guard who's really in the world there, whether we know them or not. */
    private int everyone(Planet p) {
        return this.t.fromServer(() -> this.g.level().getEntitiesOfClass(LivingEntity.class, AABB.ofSize(p.center(), 200, 300, 200),
            e -> e instanceof net.minecraft.world.entity.npc.villager.Villager || Fighter.of(e) != null || e.entityTags().contains(Rig.TEMP)).size());
    }

    // ------------------------------------------------------------------ trading

    /** Opens someone's trades and waits until the player sees them. */
    private MerchantOffers trades(TestClient c, Aliens.Folk f) {
        this.t.onServer(() -> SubServers.teleportTo(this.p(c), this.g.level(), f.mob().position().add(1.2, 0, 1.2), 0, 0));
        sleep(400);
        c.useOn(f.mob().getId(), false);
        this.t.waitFor(c.name + " to see what " + f.role() + " trades", () -> c.menu() != 0 && c.offers() != null && this.p(c).containerMenu.containerId == c.menu());
        sleep(200);
        return c.offers();
    }

    /** What a trade screen sells, by the names the player sees. */
    private static List<String> names(MerchantOffers offers) {
        return offers.stream().map(o -> o.getResult().getHoverName().getString()).toList();
    }

    /** One trade as a player does it: choose it, take what comes out, and put it away. */
    private void trade(TestClient c, int offer) {
        c.chooseTrade(offer);
        sleep(150);
        c.clickMenu(2);
        sleep(150);
        c.clickMenu(this.t.fromServer(() -> {
            for (int i = 3; i < 39; i++) {
                ItemStack in = this.p(c).containerMenu.getSlot(i).getItem();
                ItemStack carried = this.p(c).containerMenu.getCarried();
                if (in.isEmpty() || ItemStack.isSameItemSameComponents(in, carried) && in.getCount() + carried.getCount() <= in.getMaxStackSize()) {
                    return i;
                }
            }
            return 3;
        }));
        sleep(150);
    }

    private void trading() {
        this.in(this.a, this.b);
        Planet p = this.planet(People.SPORRI);
        this.think(this.a, People.SPORRI, 0);
        this.think(this.b, People.SPORRI, 60);
        this.village(this.a, p);
        this.visit(this.b, p, 3, 3);
        Aliens.Folk miner = this.one(p, Village.Role.MINER);
        this.give(this.a, Items.EMERALD, 40);
        MerchantOffers seen = this.trades(this.a, miner);
        check(seen.get(0).getResult().is(Items.IRON_INGOT) && seen.get(0).getResult().getCount() == 16 && seen.get(0).getCostA().is(Items.EMERALD) && seen.get(0).getCostA().getCount() == 3, "the first trade is " + seen.get(0).getCostA() + " for " + seen.get(0).getResult());
        // one customer at a time
        this.t.onServer(() -> SubServers.teleportTo(this.p(this.b), this.g.level(), miner.mob().position().add(-1.2, 0, 1.2), 0, 0));
        sleep(300);
        this.b.useOn(miner.mob().getId(), false);
        this.told(this.b, "someone else is trading with me");
        this.trade(this.a, 0);
        check(this.count(this.a, Items.IRON_INGOT) == 16, "AlienA has " + this.count(this.a, Items.IRON_INGOT) + " iron");
        check(this.points(this.a, People.SPORRI) == 1, "a trade makes no friends");
        for (int i = 0; i < 7; i++) { // there are only 6
            this.trade(this.a, 0);
        }
        this.close(this.a);
        check(this.count(this.a, Items.IRON_INGOT) == 96 && this.count(this.a, Items.EMERALD) == 40 - 18, "the stock isn't limited: " + this.count(this.a, Items.IRON_INGOT) + " iron, " + this.count(this.a, Items.EMERALD) + " emeralds left");
        // sold out also after a restart, and for everyone
        this.restart();
        Planet same = this.t.fromServer(() -> this.g.planet(p.id));
        this.t.waitFor("the village after a restart", () -> this.folk(same).size() == 7);
        this.give(this.b, Items.EMERALD, 5);
        seen = this.trades(this.b, this.one(same, Village.Role.MINER));
        check(seen.get(0).isOutOfStock(), "the stock came back with a restart");
        check(seen.get(1).getCostA().getCount() == 2, "an ally pays " + seen.get(1).getCostA().getCount() + " and not 2");
        this.trade(this.b, 0);
        this.close(this.b);
        check(this.count(this.b, Items.IRON_INGOT) == 0 && this.count(this.b, Items.EMERALD) == 5, "AlienB bought what was sold out");
        // and after a while there's more
        this.t.onServer(() -> same.town.restock = this.g.level().getGameTime());
        check(!this.trades(this.b, this.one(same, Village.Role.MINER)).get(0).isOutOfStock(), "the traders got no new goods");
        this.trade(this.b, 0);
        this.close(this.b);
        check(this.count(this.b, Items.IRON_INGOT) == 16, "AlienB couldn't buy iron without the resource pack");
        // goods for emeralds (5 bread for an ally), and what lies in the screen when it closes is given back
        this.give(this.b, Items.BREAD, 10);
        this.trades(this.b, this.one(same, Village.Role.GROWER));
        int before = this.count(this.b, Items.EMERALD);
        this.trade(this.b, 0);
        this.b.chooseTrade(0);
        sleep(200);
        this.close(this.b);
        check(this.count(this.b, Items.EMERALD) == before + 1 && this.count(this.b, Items.BREAD) == 5, "bread for emeralds went wrong: " + this.count(this.b, Items.EMERALD) + ", " + this.count(this.b, Items.BREAD));
        // things only they have
        MerchantOffers rare = this.trades(this.b, this.one(same, Village.Role.KEEPER));
        check(names(rare).contains("Heart of the Glowcaps") && names(rare).contains(Gear.TURRET.title), "an ally isn't offered their best things, only " + names(rare));
        this.close(this.b);
        rare = this.trades(this.a, this.one(same, Village.Role.KEEPER));
        check(names(rare).contains(Gear.GRENADE.title) && !names(rare).contains(Gear.TURRET.title), "a stranger is offered what's for friends: " + names(rare));
        this.close(this.a);
    }

    /** Whatever the peoples sell, and everything the game can make with it, is never something one of them buys. */
    private void noLoops() {
        this.in(this.a);
        String wrong = this.t.fromServer(() -> {
            Set<Item> made = new HashSet<>();
            Set<Item> bought = new HashSet<>();
            for (People people : People.values()) {
                for (Market.Deal d : Market.deals(people, this.p(this.a))) {
                    if (d.wants() == Items.EMERALD) {
                        made.add(d.gives().getItem());
                    } else {
                        check(d.gives().is(Items.EMERALD) && d.gives().getCount() == 1, "they pay with " + d.gives());
                        bought.add(d.wants());
                    }
                }
                // what a rich and loved customer pays is still something
                check(Market.deals(people, this.p(this.a)).stream().allMatch(d -> d.price(Standing.Mood.ALLY.price).count() >= 1), "something is free");
            }
            check(made.size() > 15 && bought.size() > 8, "there's hardly anything to trade");
            var context = net.minecraft.world.item.crafting.display.SlotDisplayContext.fromLevel(this.g.level());
            int size = 0;
            while (size != made.size()) {
                size = made.size();
                for (var recipe : this.t.server.getRecipeManager().getRecipes()) {
                    if (recipe.value() instanceof net.minecraft.world.item.crafting.SmithingTrimRecipe) {
                        continue; // it only decorates what's there already
                    }
                    boolean with = recipe.value().placementInfo().ingredients().stream().anyMatch(i -> i.items().anyMatch(x -> made.contains(x.value())));
                    if (with) {
                        recipe.value().display().forEach(d -> d.result().resolveForStacks(context).forEach(s -> made.add(s.getItem())));
                    }
                }
            }
            check(made.contains(Items.IRON_BLOCK) && made.contains(Items.HOPPER), "the recipes weren't looked at");
            bought.retainAll(made);
            return bought.toString();
        });
        check(wrong.equals("[]"), "this can be bought and sold again for ever: " + wrong);
    }

    // ------------------------------------------------------------------ friends and enemies

    private void friendship() {
        this.in(this.a);
        People people = People.IRIDI;
        Planet p = this.planet(people);
        this.think(this.a, people, 0);
        this.village(this.a, p);
        Aliens.Folk grower = this.one(p, Village.Role.GROWER);
        this.t.onServer(() -> SubServers.teleportTo(this.p(this.a), this.g.level(), grower.mob().position().add(1.2, 0, 1.2), 0, 0));
        sleep(400);
        this.hold(this.a, new ItemStack(Items.DIAMOND, 10));
        for (int i = 1; i <= 5; i++) {
            this.a.useOn(grower.mob().getId(), true);
            sleep(300);
        }
        check(this.points(this.a, people) == Standing.MOST_GIVEN && this.count(this.a, Items.DIAMOND) == 6, "five gifts brought " + this.points(this.a, people) + " points for " + (10 - this.count(this.a, Items.DIAMOND)) + " diamonds");
        this.told(this.a, "So many gifts!");
        this.hold(this.a, new ItemStack(Items.DIRT));
        this.a.useOn(grower.mob().getId(), true);
        this.told(this.a, "What would I do with that?");
        this.t.onServer(() -> this.g.aliens.change(this.civ(this.a), people, 10, "Test"));
        this.told(this.a, "The Iridi like you better now: friends");
        // it's kept, and they're loyal to nobody else
        this.restart();
        Planet same = this.t.fromServer(() -> this.g.planet(p.id));
        check(this.points(this.a, people) == 25 && this.t.fromServer(() -> this.g.aliens.standing(this.civ(this.a), people).given) == Standing.MOST_GIVEN, "the friendship is lost with a restart: " + this.points(this.a, people));
        this.t.waitFor("the village after a restart", () -> this.folk(same).size() == 7);
        // what they mind: their houses, and their dead
        BlockPos block = this.t.fromServer(() -> same.village().built.longStream().mapToObj(BlockPos::of).map(b -> b.offset(same.x(), Planet.CENTER_Y, same.z()))
            .filter(b -> this.g.level().getBlockState(b).is(PlanetType.block(people.trim).getBlock())).findFirst().orElseThrow());
        this.t.onServer(() -> this.p(this.a).gameMode.destroyBlock(block));
        check(this.points(this.a, people) == 23, "breaking their village makes it " + this.points(this.a, people));
        this.t.onServer(() -> this.g.level().getEntitiesOfClass(ItemEntity.class, AABB.ofSize(same.center(), 200, 300, 200)).forEach(Entity::discard));
        Aliens.Folk miner = this.one(same, Village.Role.MINER);
        this.tough(this.a);
        this.hit(this.a, miner.mob(), 1000);
        this.t.waitFor("the miner to be gone", () -> miner.mob().isRemoved());
        check(this.points(this.a, people) == -7, "killing one of them makes it " + this.points(this.a, people));
        this.hit(this.a, this.one(same, Village.Role.ELDER).mob(), 1000);
        sleep(1500);
        check(this.points(this.a, people) == -37 && this.folk(same).size() == 5, "the dead are back at once: " + this.folk(same).size());
        check(this.t.fromServer(() -> this.g.level().getEntitiesOfClass(ItemEntity.class, AABB.ofSize(same.center(), 200, 300, 200)).isEmpty()), "the dead leave things behind");
        // now they shoot, and trade no more
        this.t.onServer(() -> {
            this.p(this.a).removeAllEffects();
            this.p(this.a).setHealth(20);
        });
        this.t.waitFor("the guards to shoot AlienA", () -> this.p(this.a).getHealth() < 20 || this.p(this.a).isDeadOrDying());
        this.tough(this.a);
        this.a.useOn(this.one(same, Village.Role.GROWER).mob().getId(), false);
        this.told(this.a, "Leave us alone!");
        // a tribute brings peace, paid once
        this.open(this.a, "galaxy aliens", AliensMenu.class);
        int button = AliensMenu.FIRST + 9 * people.ordinal() + AliensMenu.PEACE;
        this.a.clickMenu(button);
        sleep(300);
        check(this.points(this.a, people) == -37, "peace is for nothing");
        this.give(this.a, Items.GOLD_INGOT, 20);
        this.give(this.a, Items.DIAMOND, 4);
        this.a.clickMenu(button);
        this.t.waitFor("peace", () -> this.points(this.a, people) == 0);
        check(this.count(this.a, Items.GOLD_INGOT) == 4 && this.count(this.a, Items.DIAMOND) == 2, "the tribute cost " + (20 - this.count(this.a, Items.GOLD_INGOT)) + " gold");
        this.a.clickMenu(button);
        sleep(300);
        check(this.count(this.a, Items.GOLD_INGOT) == 4, "peace was paid for twice");
        this.close(this.a);
        sleep(700);
        this.t.onServer(() -> {
            this.p(this.a).removeAllEffects();
            this.p(this.a).setHealth(20);
            this.p(this.a).getFoodData().setFoodLevel(5);
        });
        sleep(3000);
        check(this.t.fromServer(() -> this.p(this.a).getHealth()) == 20, "the guards still shoot after the peace");
        // someone new comes for the dead after a while
        this.t.onServer(() -> same.town.dead.replaceAll((spot, back) -> this.g.level().getGameTime()));
        this.t.waitFor("someone new", () -> this.folk(same).size() == 7);
        // an ally gets a gift now and then, once
        this.think(this.a, people, 80);
        this.t.onServer(() -> {
            this.g.aliens.standing(this.civ(this.a), people).gift = this.g.level().getGameTime();
            SubServers.teleportTo(this.p(this.a), this.g.level(), this.one(same, Village.Role.ELDER).mob().position().add(2, 0, 0), 0, 0);
        });
        this.t.waitFor("a gift", () -> this.count(this.a, Items.EMERALD) == 8);
        sleep(2500);
        check(this.count(this.a, Items.EMERALD) == 8, "the gifts don't stop");
    }

    private void raids() {
        this.in(this.a, this.b);
        People people = People.CINDARI;
        this.planet(people);
        this.think(this.a, people, -100);
        Planet home = this.t.fromServer(() -> this.home(this.a));
        this.tough(this.a);
        Civ c = this.t.fromServer(() -> this.civ(this.a));
        // never through a shield (also one that's always on), never while an op doesn't want it
        for (String why : List.of("a shielded planet", "a planet whose shield is always on", "although an op turned it off")) {
            this.t.onServer(() -> {
                c.shield = why.equals("a shielded planet") ? 12000 : 0;
                c.forever = why.endsWith("always on");
                this.g.aliens.raidsOn = !why.endsWith("off");
                this.g.aliens.standing(c, people).raid = 20;
            });
            sleep(2500);
            check(this.t.fromServer(() -> this.g.aliens.raids.isEmpty()), "they raid " + why);
            check(!this.a.wasTold("raiders are coming down"), "a raid is announced on " + why);
        }
        this.t.onServer(() -> this.g.aliens.raidsOn = true);
        this.t.waitFor("a raid", () -> this.fighters(home, Fighter.Kind.RAIDER).size() == Aliens.RAIDERS);
        this.told(this.a, "are at war with you");
        this.t.onServer(() -> {
            this.p(this.a).removeAllEffects();
            this.p(this.a).setHealth(20);
        });
        this.t.waitFor("the raiders to shoot AlienA", () -> this.p(this.a).getHealth() < 20);
        this.tough(this.a);
        sleep(2000);
        check(this.fighters(home, Fighter.Kind.RAIDER).size() <= Aliens.RAIDERS && this.t.fromServer(() -> this.g.aliens.raids.size()) == 1, "there's no end to the raiders");
        check(this.t.fromServer(() -> this.g.aliens.standing(c, people).raid) >= Aliens.RAID_PAUSE - 400, "the next raid comes at once");
        // a turret of theirs helps
        Fighter one = this.fighters(home, Fighter.Kind.RAIDER).getFirst();
        this.t.onServer(() -> Rig.place(this.g.level(), RigType.TURRET, one.mob.position().add(3, 0.2, 0), 0, this.a.uuid(), null));
        this.t.waitFor("a turret to shoot a raider", () -> this.fighters(home, Fighter.Kind.RAIDER).stream().anyMatch(f -> f.mob.getHealth() < f.mob.getMaxHealth()) || this.fighters(home, Fighter.Kind.RAIDER).size() < Aliens.RAIDERS);
        this.fighters(home, Fighter.Kind.RAIDER).forEach(f -> this.hit(this.a, f.mob, 1000));
        this.told(this.a, "You beat the Cindari raiders!");
        check(this.t.fromServer(() -> this.g.aliens.raids.isEmpty()), "the raid isn't over");
        // whoever leaves their planet is left alone, and the raiders are gone
        this.t.onServer(() -> this.g.aliens.standing(c, people).raid = 20);
        this.t.waitFor("another raid", () -> !this.fighters(home, Fighter.Kind.RAIDER).isEmpty());
        this.t.onServer(() -> SubServers.toLobby(this.p(this.a)));
        this.t.waitFor("the raiders to leave", () -> this.fighters(home, Fighter.Kind.RAIDER).isEmpty() && this.g.aliens.raids.isEmpty());
    }

    private void vanished() {
        this.in(this.a, this.b);
        People people = People.SPORRI;
        Planet p = this.planet(people);
        this.t.command("op AlienA");
        try {
            this.a.command("vanish");
            this.t.waitFor("AlienA to vanish", () -> dev.stone.solsmod.sub.Vanish.is(this.p(this.a)));
            // they trade like everyone, but never stand in the way of someone who can't see them
            this.village(this.b, p);
            Aliens.Folk miner = this.one(p, Village.Role.MINER);
            this.trades(this.a, miner);
            check(this.trades(this.b, miner) != null && this.t.fromServer(() -> Market.customer(miner.mob()) == this.p(this.b)) && !this.b.wasTold("someone else is trading"), "someone vanished holds up a trader");
            this.close(this.b);
            this.t.onServer(() -> this.g.toHome(this.p(this.b), this.civ(this.b)));
            this.think(this.a, people, -100);
            Planet home = this.t.fromServer(() -> this.home(this.a));
            this.t.onServer(() -> this.g.aliens.standing(this.civ(this.a), people).raid = 20);
            sleep(2500);
            check(this.fighters(home, Fighter.Kind.RAIDER).isEmpty(), "raiders come for someone vanished");
            this.village(this.a, p);
            this.t.onServer(() -> this.p(this.a).setHealth(20));
            sleep(4000);
            check(this.t.fromServer(() -> this.p(this.a).getHealth()) == 20, "the guards shoot someone vanished");
        } finally {
            this.a.command("vanish");
            sleep(300);
            this.t.command("deop AlienA");
        }
        this.t.waitFor("the guards to shoot AlienA once they're back", () -> this.p(this.a).getHealth() < 20 || this.p(this.a).isDeadOrDying());
    }

    // ------------------------------------------------------------------ war

    private void beatGuards(TestClient by, Planet p) {
        this.fighters(p, Fighter.Kind.GUARD).forEach(f -> this.hit(by, f.mob, 1000));
        this.t.waitFor("the guards to be beaten", () -> this.g.aliens.guards(p) == 0);
    }

    private void conquered() {
        this.in(this.a, this.b);
        People people = People.IRIDI;
        Planet p = this.planet(people);
        this.think(this.b, people, 30);
        this.tough(this.b);
        this.t.onServer(() -> this.civ(this.b).shield = 24000);
        Invasion i = this.invade(this.b, p);
        this.t.waitFor("the village to fill up", () -> this.fighters(p, Fighter.Kind.GUARD).size() == 6 && this.folk(p).size() == 7);
        check(this.points(this.b, people) == -100 && this.t.fromServer(() -> this.civ(this.b).shield) == 0, "attacking them has no consequences");
        this.t.onServer(() -> {
            this.p(this.b).removeAllEffects();
            this.p(this.b).setHealth(20);
        });
        this.t.waitFor("the guards to fight", () -> this.p(this.b).getHealth() < 20 || i.save().getFloatOr("health", 0) < 250);
        this.tough(this.b);
        this.t.waitFor("the troops to fight the guards", () -> i.troops().size() >= 6 && (this.g.aliens.guards(p) < 6 || Fighter.on(p).stream().anyMatch(f -> f.mob.getHealth() < f.mob.getMaxHealth())));
        check(this.folk(p).stream().allMatch(f -> f.mob().getHealth() == f.mob().getMaxHealth()), "the troops shoot at the villagers");
        // it goes on after a restart
        this.t.onServer(() -> i.progress = 1000);
        this.restart();
        Planet same = this.t.fromServer(() -> this.g.planet(p.id));
        Invasion again = this.t.fromServer(() -> this.g.invasionOf(same));
        check(again != null && again.progress >= 1000, "the attack is gone after a restart");
        this.t.waitFor("the guards after a restart", () -> !this.fighters(same, Fighter.Kind.GUARD).isEmpty() || this.g.aliens.guards(same) == 0);
        this.beatGuards(this.b, same);
        check(!this.t.fromServer(again::losing), "they give in too soon");
        this.t.onServer(() -> again.progress = Invasion.TAKE - 40);
        this.t.waitFor("AlienB to have the planet", () -> this.b.uuid().equals(same.owner));
        check(!same.alien() && this.t.fromServer(() -> this.g.ownerName(same)).equals("AlienB"), "it still belongs to the aliens");
        this.t.waitFor("the aliens to live on under AlienB", () -> this.folk(same).size() == 7);
        this.t.onServer(() -> {
            this.p(this.b).removeAllEffects();
            this.p(this.b).setHealth(20);
        });
        // the new guards are on the owner's side, also when they can't be hurt by them
        this.t.onServer(() -> same.town.dead.clear());
        this.t.waitFor("new guards", () -> this.fighters(same, Fighter.Kind.GUARD).size() == 6);
        Fighter guard = this.fighters(same, Fighter.Kind.GUARD).getFirst();
        this.hit(this.b, guard.mob, 5);
        sleep(2500);
        check(this.t.fromServer(() -> guard.mob.getHealth() == guard.mob.getMaxHealth() && this.p(this.b).getHealth() == 20), "AlienB and their own guards fight");
        // ... and shoot at a stranger
        this.tough(this.b);
        this.visit(this.a, same, 4, 4);
        this.t.waitFor("the guards to shoot AlienA", () -> this.p(this.a).getHealth() < 20 || this.p(this.a).isDeadOrDying());
        // given back at the end, for the next test
        this.t.onServer(() -> {
            same.owner = null;
            this.g.aliens.changedHands(same);
        });
    }

    /** AlienA helps them against AlienB. */
    private void saved() {
        this.in(this.a, this.b);
        People people = People.CINDARI;
        Planet p = this.planet(people);
        this.think(this.a, people, 0);
        this.tough(this.b);
        this.invade(this.b, p);
        this.visit(this.a, p, 22, 0);
        this.tough(this.a);
        this.t.onServer(() -> SubServers.teleportTo(this.p(this.a), this.g.level(), this.rig(RigType.BEACON).position().add(1.6, 0, 0), 90, 0));
        sleep(500);
        int box = this.boxOf(this.t.fromServer(() -> this.rig(RigType.BEACON)));
        this.a.attack(box);
        sleep(300);
        this.t.onServer(() -> this.rig(RigType.BEACON).health = 1);
        this.a.attack(box);
        this.t.waitFor("the invasion to be over", () -> this.g.invasionOf(p) == null);
        check(this.points(this.a, people) == 25, "saving them brings " + this.points(this.a, people));
        check(p.alien() && this.points(this.b, people) == -100, "the aliens forgot who attacked them");
    }

    private void allies() {
        this.in(this.a, this.b);
        People people = People.SPORRI;
        this.planet(people);
        this.think(this.a, people, 100);
        this.tough(this.a);
        this.tough(this.b);
        Planet home = this.t.fromServer(() -> this.home(this.a));
        this.invade(this.b, home);
        this.t.waitFor("four friends", () -> this.fighters(home, Fighter.Kind.HELPER).size() == 4);
        this.told(this.b, "came to help AlienA");
        this.t.waitFor("them to fight", () -> this.g.invasionOf(home).troops().stream().anyMatch(x -> x.getHealth() < x.getMaxHealth()) || this.g.invasionOf(home).save().getFloatOr("health", 0) < 250);
        // whoever is left of them is still there after a restart, and only those
        this.t.onServer(() -> this.g.invasionOf(home).troops().forEach(net.minecraft.world.entity.Entity::discard));
        this.hit(this.b, this.fighters(home, Fighter.Kind.HELPER).getFirst().mob, 1000);
        int left = this.fighters(home, Fighter.Kind.HELPER).size();
        check(left > 0 && left < 4, left + " friends are left of four after one fell");
        this.restart();
        Planet same = this.t.fromServer(() -> this.g.planet(home.id));
        this.t.waitFor("the friends after a restart", () -> !this.fighters(same, Fighter.Kind.HELPER).isEmpty());
        sleep(2500);
        int again = this.fighters(same, Fighter.Kind.HELPER).size();
        check(again > 0 && again <= left, "a restart made " + again + " friends of " + left);
        check(this.t.fromServer(() -> this.fighters(same, Fighter.Kind.HELPER).stream().allMatch(f -> f.people == people && this.a.uuid().equals(f.side))), "other friends came back");
        this.fighters(same, Fighter.Kind.HELPER).forEach(f -> this.hit(this.b, f.mob, 1000));
        sleep(3000);
        check(this.fighters(same, Fighter.Kind.HELPER).isEmpty(), "there's no end to the friends");
        this.restart();
        sleep(3000);
        Planet last = this.t.fromServer(() -> this.g.planet(home.id));
        check(this.t.fromServer(() -> this.g.invasionOf(last)) != null && this.fighters(last, Fighter.Kind.HELPER).isEmpty(), "the dead come back with a restart");
        this.t.onServer(() -> this.rig(RigType.BEACON).blowUp());
    }

    private void cracked() {
        this.in(this.a, this.b);
        People people = People.IRIDI;
        Planet p = this.planet(people);
        this.think(this.b, people, 60);
        Cracker ship = this.t.fromServer(() -> GalaxyPlay.finished(this.g, this.b.uuid(), GalaxyPlay.nextTo(this.g, p, this.g.space.radius(p) + 60)));
        this.t.waitFor("the rooms of the ship", ship::ready);
        this.t.onServer(() -> {
            this.p(this.b).stopRiding();
            ship.enter(this.p(this.b), ship.plan().spot("bridge"));
            // whoever is in one empire with its commander is safe from it, also when someone else of the crew fires
            p.town.lord = this.b.uuid();
            ship.crew.put(this.a.uuid(), java.util.EnumSet.of(Cracker.Role.GUNNER));
            check(ship.cantCrack(this.p(this.b), p) != null && ship.cantCrack(this.p(this.a), p) != null, "its own vassals can be cracked");
            p.town.lord = null;
            check(ship.cantCrack(this.p(this.a), p) == null, "their gunner can't fire: " + ship.cantCrack(this.p(this.a), p));
            ship.crew.remove(this.a.uuid());
            GalaxyPlay.charged(ship, this.p(this.b), p);
        });
        this.told(this.b, "The Iridi like you less now: at war");
        check(this.b.overlays().stream().anyMatch(x -> x.contains("You're cracking their planet")), "nobody told them why");
        check(this.points(this.b, people) <= -100 && this.t.fromServer(() -> this.g.aliens.foe(p, this.b.uuid())), "they don't mind that their planet is cracked: " + this.points(this.b, people));
        this.t.waitFor("it to take aim", () -> this.g.invasionOf(p) != null && this.g.invasionOf(p).ship == ship.id);
        // the countdown goes on while its commander is aboard, though nobody's on the planet
        this.t.waitFor("the countdown", () -> this.g.invasionOf(p).progress > 20);
        // left alone, the shot is off after a while
        this.t.onServer(() -> this.g.vessels.back(this.p(this.b), this.civ(this.b)));
        this.t.waitFor("nobody to be near it", () -> this.g.invasionOf(p).absent > 0);
        int before = this.t.fromServer(() -> this.g.invasionOf(p).progress);
        sleep(500);
        check(this.t.fromServer(() -> this.g.invasionOf(p).progress) == before, "it goes on while nobody's near it");
        this.t.onServer(() -> this.g.invasionOf(p).absent = Invasion.GIVE_UP - 20);
        this.t.waitFor("the forgotten shot to be off", () -> this.g.invasionOf(p) == null && !p.destroyed);
        this.t.waitFor("the weapon to cool down", () -> ship.target < 0 && !ship.aimed && ship.cool > 0);
        // once more, and down to the planet: their guards shoot at the focus
        this.t.onServer(() -> {
            GalaxyPlay.finish(ship);
            GalaxyPlay.charged(ship, this.p(this.b), p);
            this.p(this.b).setGameMode(GameType.CREATIVE);
        });
        this.t.waitFor("the second shot", () -> this.g.invasionOf(p) != null);
        this.village(this.b, p);
        this.t.waitFor("the focus over the planet", () -> this.g.invasionOf(p).crack && this.rig(RigType.CRACKER) != null);
        this.t.waitFor("the guards to shoot at it", () -> this.rig(RigType.CRACKER).health < RigType.CRACKER.health);
        this.beatGuards(this.b, p);
        this.t.onServer(() -> this.g.invasionOf(p).progress = Invasion.CRACK - 10);
        this.t.waitFor("the planet to be gone", () -> p.destroyed);
        this.told(this.a, "the planet of the Iridi");
        sleep(500);
        check(this.folk(p).isEmpty() && this.t.fromServer(() -> Fighter.on(p).isEmpty()), "the aliens live on in space");
        this.t.waitFor("the planet to be blown up", () -> p.blown == Integer.MAX_VALUE);
        check(this.everyone(p) == 0, "someone's left of them");
        // what was of worth there is in the hold of the ship
        this.t.waitFor("everything to be collected", () -> this.g.haulOf(p) != null && this.g.haulOf(p).done);
        this.t.onServer(() -> {
            check(this.g.haulOf(p).ship == ship.id && ship.boxes() > 0 && ship.fired == 1, "the hold is empty: " + ship.boxes());
            ship.end("The test is over");
            this.g.hauls.clear();
        });
        sleep(6000);
        check(this.alienPlanets().size() == 3, "there's a new planet for every one that's destroyed");
    }

    /** Robbing the hall is worse than looking into a cupboard, and what a player put there isn't theirs. */
    private void treasure() {
        this.in(this.b);
        People people = People.CINDARI;
        Planet p = this.planet(people);
        this.think(this.b, people, 50);
        this.village(this.b, p);
        this.tough(this.b);
        BlockPos at = p.village().treasure.offset(p.x(), Planet.CENTER_Y, p.z());
        this.t.onServer(() -> {
            check(p.treasure(at) && this.g.level().getBlockEntity(at) instanceof net.minecraft.world.Container c && !c.isEmpty(), "there's no treasure at " + at);
            check(p.built(at, Blocks.CHEST.defaultBlockState()) && !p.built(at, Blocks.TORCH.defaultBlockState()) && !p.built(at.above(), Blocks.AIR.defaultBlockState()) && !p.built(at.above(), Blocks.CHEST.defaultBlockState()), "what a player puts into their hall is theirs");
            SubServers.teleportTo(this.p(this.b), this.g.level(), Vec3.atBottomCenterOf(at).add(0, 1, 0), 0, 0);
        });
        this.ready(this.b);
        this.b.useOn(at, false);
        this.t.waitFor("them to mind it", () -> this.g.aliens.standing(this.civ(this.b), people).points <= 10);
        check(this.points(this.b, people) == 10 && this.t.fromServer(() -> this.g.aliens.foe(p, this.b.uuid())), "robbing them costs " + (50 - this.points(this.b, people)) + " points, or their guards don't care");
        this.close(this.b);
        Aliens.Folk miner = this.one(p, Village.Role.MINER);
        this.t.onServer(() -> SubServers.teleportTo(this.p(this.b), this.g.level(), miner.mob().position().add(1.2, 0, 1.2), 0, 0));
        sleep(400);
        this.b.useOn(miner.mob().getId(), false);
        this.told(this.b, "Leave us alone! Come back when our guards have calmed down");
        this.think(this.b, people, 0);
    }

    private boolean launch(Planet to) {
        return this.t.fromServer(() -> {
            Rig pad = Rig.place(this.g.level(), RigType.MISSILE, this.p(this.a).position().add(3, 0, 0), 0, this.a.uuid(), null);
            boolean went = Missile.launch(this.g, this.p(this.a), pad, to, to.x(), to.z());
            pad.remove();
            return went;
        });
    }

    /** It flies to aliens like to anyone else, they never forget it, and it kills whoever is near also when nobody's there to see it. */
    private void nuked() {
        this.in(this.a, this.b);
        People people = People.SPORRI;
        Planet p = this.planet(people);
        this.think(this.a, people, 60);
        // not at vassals, and one that's on its way does nothing when they became some
        Civ c = this.civ(this.a);
        this.t.onServer(() -> {
            c.empire = new Empire("Iron Moon", net.minecraft.world.item.DyeColor.RED);
            p.town.lord = c.id;
        });
        check(!this.launch(p), "a missile can be launched at vassals");
        this.t.onServer(() -> p.town.lord = null);
        check(this.launch(p), "a missile can't be launched at aliens: " + this.a.chat().getLast().getString());
        check(this.points(this.a, people) == -100, "they don't mind a nuclear missile: " + this.points(this.a, people));
        this.t.onServer(() -> {
            p.town.lord = c.id;
            this.g.nuclear.missiles.getFirst().left = 5;
        });
        this.told(this.b, "There's peace with");
        check(this.t.fromServer(() -> this.g.nuclear.missiles.isEmpty() && this.g.nuclear.zones.isEmpty()), "it hit vassals");
        this.t.onServer(() -> p.town.lord = null);
        // guards shoot at the one that falls on them, also while no player is there
        check(this.t.fromServer(() -> this.g.players().stream().noneMatch(x -> p.contains(x.position()))) && this.folk(p).isEmpty(), "someone's there already");
        check(this.launch(p), "a second one can't be launched");
        this.t.onServer(() -> this.g.nuclear.missiles.getFirst().left = Missile.FALL + 110);
        this.t.waitFor("the missile to fall", () -> this.rig(RigType.WARHEAD) != null);
        Rig falling = this.t.fromServer(() -> this.rig(RigType.WARHEAD));
        this.t.waitFor("the guards to shoot at it", () -> {
            this.g.nuclear.missiles.forEach(m -> m.left = Math.max(m.left, 25)); // it stays up there until they do
            return falling.health < RigType.WARHEAD.health;
        });
        this.t.onServer(() -> {
            falling.health = RigType.WARHEAD.health;
            this.g.nuclear.missiles.getFirst().left = 2;
        });
        this.t.waitFor("the hit", () -> this.g.nuclear.zones.size() == 1);
        check(this.t.fromServer(() -> p.town.dead.size()) > 0 && this.t.fromServer(() -> p.town.dead.size()) < 13, "nobody there died, or everyone: " + this.t.fromServer(() -> p.town.dead.keySet()));
        // nobody there, after a restart: nobody has to come back for it to go on
        this.in(this.a, this.b);
        People others = People.CINDARI;
        Planet q = this.planet(others);
        this.t.waitFor("their village to be empty", () -> this.folk(q).isEmpty());
        check(this.launch(q), "one can't be launched at the others");
        this.restart();
        this.t.waitFor("it to fly on", () -> !this.g.nuclear.missiles.isEmpty() && this.g.nuclear.missiles.getFirst().waits == 0);
        this.t.onServer(() -> this.g.nuclear.missiles.getFirst().left = 5);
        Planet same = this.t.fromServer(() -> this.g.planet(q.id));
        this.t.waitFor("the hit while nobody's there", () -> this.g.nuclear.zones.stream().anyMatch(z -> z.planet == same.id));
        check(this.t.fromServer(() -> same.town.dead.size()) > 0, "nobody died there");
        // another owner, and nothing of it is left
        this.t.onServer(() -> {
            this.g.nuclear.explode(same, same.center().add(0, 40, 0), 5, null, 9, 9000);
            this.g.conquered(same, this.a.uuid(), "AlienA");
            check(this.g.nuclear.zones.stream().noneMatch(z -> z.planet == same.id), "radiation stays on a conquered planet");
            check(this.g.nuclear.digging(), "a crater stops half way when the planet is conquered");
            this.g.nuclear.explode(same, same.center().add(0, 40, 0), 5, null, 9, 9000);
            check(this.g.nuclear.zones.stream().anyMatch(z -> z.planet == same.id), "a reactor leaves nothing on a conquered planet");
            this.g.nuclear.forget(same.id);
            this.g.nuclear.forget(p.id);
            same.owner = null;
            this.g.aliens.changedHands(same);
            this.g.empires.fall(this.civ(this.a));
        });
    }

    /** Uranium waits for its age, and power armor keeps out most of what guards shoot. */
    private void nuclearAge() {
        this.in(this.a);
        Planet p = this.planet(People.SPORRI);
        this.think(this.a, People.SPORRI, 60);
        this.village(this.a, p);
        Age was = this.civ(this.a).age;
        try {
            this.t.onServer(() -> this.civ(this.a).age = Age.BASIC);
            check(!names(this.trades(this.a, this.one(p, Village.Role.KEEPER))).contains(Gear.URANIUM.title), "uranium is sold before the Nuclear Age");
            this.close(this.a);
            this.t.onServer(() -> this.civ(this.a).age = Age.NUCLEAR);
            check(names(this.trades(this.a, this.one(p, Village.Role.KEEPER))).contains(Gear.URANIUM.title), "uranium isn't sold in the Nuclear Age");
            this.close(this.a);
        } finally {
            this.t.onServer(() -> this.civ(this.a).age = was);
        }
        float bare = this.shot(p);
        this.t.onServer(() -> {
            List<ItemStack> pieces = Gear.BULWARK.stacks(this.p(this.a).registryAccess());
            net.minecraft.world.entity.EquipmentSlot[] slots = {net.minecraft.world.entity.EquipmentSlot.HEAD, net.minecraft.world.entity.EquipmentSlot.CHEST, net.minecraft.world.entity.EquipmentSlot.LEGS, net.minecraft.world.entity.EquipmentSlot.FEET};
            for (int i = 0; i < 4; i++) {
                this.p(this.a).setItemSlot(slots[i], pieces.get(i));
            }
        });
        sleep(500);
        float armored = this.shot(p);
        check(bare > 0 && armored > 0 && armored < bare, "a guard's shot takes " + bare + ", and " + armored + " through power armor");
        this.t.onServer(() -> this.p(this.a).getInventory().clearContent());
    }

    /** What one shot of a guard takes from AlienA. */
    private float shot(Planet p) {
        this.t.waitFor("a guard", () -> !this.fighters(p, Fighter.Kind.GUARD).isEmpty());
        return this.t.fromServer(() -> {
            net.minecraft.server.level.ServerPlayer a = this.p(this.a);
            a.setHealth(a.getMaxHealth());
            a.invulnerableTime = 0;
            net.minecraft.world.entity.Mob guard = Fighter.on(p).getFirst().mob;
            this.g.aliens.standing(this.civ(this.a), p.aliens).until = this.t.server.getTickCount() + 20;
            net.minecraft.world.phys.Vec3 dir = new net.minecraft.world.phys.Vec3(1, 0, 0);
            SubServers.teleportTo(a, this.g.level(), p.center().add(0, 60, 0), 0, 0);
            net.minecraft.world.phys.Vec3 from = a.getEyePosition().add(-4, -0.4, 0);
            Arms.shoot(this.g.level(), guard, from, from, dir, 10, Fighter.Kind.GUARD.damage, 0xFFFFFF);
            float lost = a.getMaxHealth() - a.getHealth();
            this.g.aliens.standing(this.civ(this.a), p.aliens).until = 0;
            SubServers.teleportTo(a, this.g.level(), this.g.standOn(p), 0, 0);
            return lost;
        });
    }

    private void off() {
        this.in(this.a, this.b);
        Planet p = this.planet(People.CINDARI);
        this.village(this.b, p);
        this.t.command("solsmod-sub galaxy " + NAME + " aliens off");
        this.t.waitFor("the aliens to leave", () -> this.folk(p).isEmpty() && this.fighters(p, Fighter.Kind.GUARD).isEmpty());
        check(this.t.fromServer(() -> Invasion.refuse(this.g, this.p(this.b), p)) != null, "an empty planet can be invaded");
        this.t.command("solsmod-sub galaxy " + NAME + " alienraids off");
        this.restart();
        check(this.t.fromServer(() -> !this.g.aliens.on && !this.g.aliens.raidsOn), "what an op turned off is on again after a restart");
        this.t.command("solsmod-sub galaxy " + NAME + " aliens on");
        this.t.command("solsmod-sub galaxy " + NAME + " alienraids on");
        Planet same = this.t.fromServer(() -> this.g.planet(p.id));
        this.t.waitFor("the aliens to be back", () -> this.folk(same).size() == 7);
    }
}
