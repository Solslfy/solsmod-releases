package dev.stone.solsmod.galaxy;

import static dev.stone.solsmod.servertest.ServerTests.check;
import static dev.stone.solsmod.servertest.ServerTests.sleep;

import dev.stone.solsmod.servertest.ServerTests;
import dev.stone.solsmod.servertest.TestClient;
import dev.stone.solsmod.sub.SubServers;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.Interaction;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.enchantment.Enchantments;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;

/** The Nuclear Age of a galaxy: uranium and its machines, the reactor, radiation, missiles, power armor and the kit shop. */
public final class NuclearTest {
    private static final String NAME = "nuctest";
    private static final EquipmentSlot[] SLOTS = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
    private static final Input SNEAK = new Input(false, false, false, false, false, true, false);
    private static final Input JUMP = new Input(false, false, false, false, true, false, false);

    public static void register(Map<String, ServerTests.Test> tests) {
        tests.put("nuclear: built in the workshop", t -> new NuclearTest(t).workshop());
        tests.put("nuclear: uranium out of deepslate ore", t -> new NuclearTest(t).uranium());
        tests.put("nuclear: machines around a chest", t -> new NuclearTest(t).machines());
        tests.put("nuclear: the reactor", t -> new NuclearTest(t).reactor());
        tests.put("nuclear: radiation", t -> new NuclearTest(t).radiation());
        tests.put("nuclear: a missile", t -> new NuclearTest(t).missile());
        tests.put("nuclear: a crash after a launch", t -> new NuclearTest(t).launchCrash());
        tests.put("nuclear: a crash after an explosion", t -> new NuclearTest(t).craterCrash());
        tests.put("nuclear: missiles that are stopped", t -> new NuclearTest(t).stopped());
        tests.put("nuclear: power armor", t -> new NuclearTest(t).armor());
        tests.put("nuclear: power armor from before", t -> new NuclearTest(t).oldArmor());
        tests.put("nuclear: kits", t -> new NuclearTest(t).kits());
        tests.put("nuclear: without Solsmod's looks", t -> new NuclearTest(t).withoutPack());
        tests.put("nuclear: saved and loaded", t -> new NuclearTest(t).saved());
        tests.put("nuclear: deleting it", t -> {
            new NuclearTest(t);
            t.command("solsmod-sub delete " + NAME + " confirm");
            t.waitFor("the galaxy to be gone", () -> Galaxy.named(NAME) == null && !SubServers.names().contains(NAME));
        });
    }

    private final ServerTests t;
    private Galaxy g;
    private final TestClient a;
    private final TestClient b;

    private NuclearTest(ServerTests t) {
        this.t = t;
        if (!t.fromServer(() -> SubServers.names().contains(NAME))) {
            t.command("solsmod-sub create " + NAME + " galaxy 4242");
        }
        this.g = t.fromServer(() -> Galaxy.named(NAME));
        check(this.g != null, "no galaxy was made");
        this.a = t.join("NucA");
        this.b = t.join("NucB");
    }

    // ------------------------------------------------------------------ helpers

    private ServerPlayer p(TestClient c) {
        return this.t.player(c);
    }

    private Civ civ(TestClient c) {
        return this.g.civ(c.uuid());
    }

    private Planet home(TestClient c) {
        return this.g.home(this.civ(c));
    }

    /** Everyone stands on their own planet, without a shield, with nothing on them, in this age, and nothing of an earlier test is left. */
    private void in(Age age, TestClient... who) {
        this.t.onServer(() -> {
            List.copyOf(this.g.nuclear.missiles).forEach(Missile::end);
            this.g.nuclear.clear();
            this.g.nuclear.nukes = true;
            Rig.all().stream().filter(r -> r.root.level() == this.g.level()).forEach(Rig::remove);
        });
        for (TestClient c : who) {
            this.t.onServer(() -> SubServers.join(this.p(c), NAME));
            if (this.t.fromServer(() -> this.p(c).isDeadOrDying())) {
                c.respawn();
                this.t.waitFor(c.name + " to be alive", () -> this.p(c).isAlive());
            }
            this.t.waitFor(c.name + " to have a planet", () -> this.civ(c) != null && this.home(c) != null && this.g.online(c.uuid()) != null);
            this.t.onServer(() -> {
                ServerPlayer p = this.p(c);
                p.setGameMode(GameType.SURVIVAL);
                p.stopRiding();
                p.removeAllEffects();
                p.getInventory().clearContent();
                for (EquipmentSlot slot : SLOTS) {
                    p.setItemSlot(slot, ItemStack.EMPTY);
                }
                this.g.toHome(p, this.civ(c));
                this.civ(c).shield = 0;
                this.civ(c).age = age;
                this.home(c).generator = null;
                p.setHealth(20);
            });
            this.t.waitFor("the chunks around " + c.name, () -> this.p(c).level().isPositionEntityTicking(this.p(c).blockPosition())
                && net.minecraft.world.level.ChunkPos.rangeClosed(this.p(c).chunkPosition(), 1).allMatch(x -> this.p(c).level().areEntitiesLoaded(x.pack())));
        }
        sleep(200);
        // machines of an earlier test that were saved when everyone left, and only came back with their chunks just now
        this.t.onServer(() -> Rig.all().stream().filter(r -> r.root.level() == this.g.level()).forEach(Rig::remove));
        this.t.command("execute in solsmod:sub_" + NAME + " run kill @e[type=item]");
        sleep(600);
    }

    /** A flat place around the player to put things on, with nothing above it. */
    private BlockPos floor(TestClient c) {
        BlockPos feet = this.t.fromServer(() -> {
            BlockPos at = this.p(c).blockPosition();
            for (BlockPos pos : BlockPos.betweenClosed(at.offset(-7, -1, -7), at.offset(7, 30, 7))) {
                var is = pos.getY() == at.getY() - 1 ? Blocks.STONE.defaultBlockState() : Blocks.AIR.defaultBlockState();
                if (this.g.level().getBlockState(pos) != is) {
                    this.g.level().setBlock(pos, is, Block.UPDATE_CLIENTS);
                }
            }
            return at.immutable();
        });
        sleep(400);
        return feet;
    }

    private Rig rig(RigType type) {
        return Rig.all().stream().filter(r -> r.type == type && r.root.level() == this.g.level()).findFirst().orElse(null);
    }

    private int boxOf(Rig r) {
        return this.t.fromServer(() -> this.g.level().getEntitiesOfClass(Interaction.class, r.bounds(r.position()).inflate(1), e -> Rig.of(e) == r).stream().findFirst().map(Entity::getId).orElse(-1));
    }

    private void hold(TestClient c, ItemStack s) {
        this.t.onServer(() -> this.p(c).getInventory().setItem(c.slot(), s));
        sleep(200);
    }

    /** Places it like a player does: with the item, on this block. */
    private Rig place(TestClient c, ItemStack s, BlockPos on) {
        Gear gear = Gear.of(s);
        this.hold(c, s);
        c.useOn(on, false);
        try {
            this.t.waitFor(c.name + " to place a " + gear.title, () -> this.rig(RigType.of(gear)) != null);
        } catch (AssertionError e) {
            throw new AssertionError(e.getMessage() + ", who clicked " + on + " with " + this.t.fromServer(() -> this.p(c).getMainHandItem()) + " and was told "
                + c.overlays().stream().skip(Math.max(0, c.overlays().size() - 3)).toList() + ". " + this.t.where(c), e);
        }
        check(this.t.fromServer(() -> this.p(c).getInventory().getItem(c.slot()).isEmpty()), "placing a " + gear.title + " should use it up");
        sleep(300);
        return this.t.fromServer(() -> this.rig(RigType.of(gear)));
    }

    /** Right-clicks a machine with this in the hand. What's left of it afterwards. */
    private ItemStack click(TestClient c, Rig r, ItemStack with) {
        this.hold(c, with);
        c.useOn(this.boxOf(r), false);
        sleep(400);
        return this.t.fromServer(() -> this.p(c).getInventory().getItem(c.slot()).copy());
    }

    private int count(TestClient c, Predicate<ItemStack> what) {
        return this.t.fromServer(() -> {
            int n = 0;
            for (int i = 0; i < 36; i++) {
                ItemStack s = this.p(c).getInventory().getItem(i);
                n += what.test(s) ? s.getCount() : 0;
            }
            return n;
        });
    }

    private static Predicate<ItemStack> is(Gear g) {
        return s -> Gear.of(s) == g;
    }

    private Container chest(BlockPos pos) {
        this.t.onServer(() -> this.g.level().setBlockAndUpdate(pos, Blocks.CHEST.defaultBlockState()));
        return this.t.fromServer(() -> (Container) this.g.level().getBlockEntity(pos));
    }

    private int in(Container c, Predicate<ItemStack> what) {
        return this.t.fromServer(() -> {
            int n = 0;
            for (int i = 0; i < c.getContainerSize(); i++) {
                n += what.test(c.getItem(i)) ? c.getItem(i).getCount() : 0;
            }
            return n;
        });
    }

    /** Were they told this since `from` (how many messages they had then)? */
    private boolean told(TestClient c, int from, String part) {
        return c.chat().stream().skip(from).anyMatch(m -> m.getString().contains(part));
    }

    private void hears(TestClient c, int from, String part) {
        this.t.waitFor(c.name + " to be told \"" + part + "\", only " + c.chat().stream().skip(from).map(m -> m.getString()).toList(), () -> this.told(c, from, part));
    }

    private void menu(TestClient c, String command) {
        int was = c.menu();
        c.command(command);
        this.t.waitFor("the menu of /" + command, () -> c.menu() != 0 && c.menu() != was && this.p(c).containerMenu.containerId == c.menu());
        sleep(200);
    }

    private void pay(TestClient c, List<Cost> costs) {
        this.t.onServer(() -> {
            this.p(c).getInventory().clearContent();
            for (Cost cost : costs) {
                for (int left = cost.count(); left > 0; left -= 64) {
                    this.p(c).getInventory().add(cost.stack().copyWithCount(Math.min(64, left)));
                }
            }
        });
        sleep(150);
    }

    /** Takes away what they carry, but not what they wear. */
    private void nothing(TestClient c) {
        this.t.onServer(() -> {
            for (int i = 0; i < 36; i++) {
                this.p(c).getInventory().setItem(i, ItemStack.EMPTY);
            }
        });
    }

    private void wear(TestClient c, Gear suit) {
        this.t.onServer(() -> {
            List<ItemStack> pieces = suit.stacks(this.p(c).registryAccess());
            for (int i = 0; i < 4; i++) {
                this.p(c).setItemSlot(SLOTS[i], pieces.get(i));
            }
        });
        sleep(500);
    }

    /** Sets how much power the armor they wear has left, in ticks. */
    private void power(TestClient c, int ticks) {
        this.t.onServer(() -> {
            ItemStack chest = this.p(c).getItemBySlot(EquipmentSlot.CHEST);
            CompoundTag data = chest.get(DataComponents.CUSTOM_DATA).copyTag();
            data.putInt("power", ticks);
            chest.set(DataComponents.CUSTOM_DATA, CustomData.of(data));
        });
    }

    private double attribute(TestClient c, net.minecraft.core.Holder<net.minecraft.world.entity.ai.attributes.Attribute> what) {
        return this.t.fromServer(() -> this.p(c).getAttributeValue(what));
    }

    // ------------------------------------------------------------------ tests

    /** Everything new can be paid for and built in its own age, and not before. Materials can't be built at all. */
    private void workshop() {
        this.in(Age.MILITARY, this.a);
        this.menu(this.a, "galaxy");
        this.pay(this.a, Gear.EXTRACTOR.cost);
        this.a.clickMenu(GalaxyMenu.AGES + Age.NUCLEAR.ordinal(), 1);
        sleep(300);
        this.a.clickMenu(GalaxyMenu.slot(Gear.EXTRACTOR));
        sleep(400);
        check(this.count(this.a, is(Gear.EXTRACTOR)) == 0, "built something of the Nuclear Age in the Military Age");
        this.pay(this.a, Age.NUCLEAR.cost);
        this.a.clickMenu(GalaxyMenu.AGES + Age.NUCLEAR.ordinal());
        this.t.waitFor("the Nuclear Age", () -> this.civ(this.a).age == Age.NUCLEAR);
        check(this.count(this.a, s -> true) == 0, "the Nuclear Age cost the wrong things");
        for (Age age : List.of(Age.NUCLEAR, Age.SPACE, Age.GALACTIC, Age.INFINITY)) {
            this.t.onServer(() -> {
                this.civ(this.a).age = age;
                this.civ(this.a).program = true; // (they flew the first rocket, so they can build ships)
            });
            this.a.clickMenu(GalaxyMenu.AGES + age.ordinal(), 1);
            sleep(200);
            for (Gear gear : age.gear()) {
                Suit suit = Suit.of(gear);
                if (RigType.of(gear) == null && suit == null && !Suit.MODULES.contains(gear) && !gear.material()) {
                    continue;
                }
                this.pay(this.a, gear.cost);
                this.a.clickMenu(GalaxyMenu.slot(gear));
                if (gear.material()) {
                    sleep(300);
                    check(this.count(this.a, s -> !s.isEmpty()) == 0, "the workshop gave a free " + gear.title);
                } else {
                    this.t.waitFor("a " + gear.title, () -> this.count(this.a, s -> !s.isEmpty()) == (suit != null ? 4 : 1));
                }
            }
        }
        this.t.onServer(() -> {
            this.p(this.a).closeContainer();
            // what costs a Fuel Rod can be built in the age that has them, and the same for everything else
            for (Gear gear : Gear.values()) {
                gear.cost.stream().filter(c -> c.gear() != null).forEach(c -> check(c.gear().age.ordinal() <= gear.age.ordinal(), gear.title + " needs a " + c.gear().title + " from a later age"));
            }
        });
    }

    private void uranium() {
        this.in(Age.NUCLEAR, this.a);
        BlockPos at = this.floor(this.a);
        ServerLevel level = this.g.level();
        int[] got = new int[3];
        for (int round = 0; round < 3; round++) {
            boolean silk = round == 1;
            int r = round;
            this.t.onServer(() -> {
                this.civ(this.a).age = r == 2 ? Age.MILITARY : Age.NUCLEAR;
                ItemStack pick = new ItemStack(Items.NETHERITE_PICKAXE);
                if (silk) {
                    pick.enchant(level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT).getOrThrow(Enchantments.SILK_TOUCH), 1);
                }
                this.p(this.a).getInventory().clearContent();
                this.p(this.a).getInventory().setItem(this.a.slot(), pick);
                for (int i = 0; i < 60; i++) {
                    level.setBlockAndUpdate(at.offset(2, 0, 0), Blocks.DEEPSLATE_IRON_ORE.defaultBlockState());
                    check(this.p(this.a).gameMode.destroyBlock(at.offset(2, 0, 0)), "couldn't dig the ore out");
                }
                for (var e : level.getEntitiesOfClass(net.minecraft.world.entity.item.ItemEntity.class, new net.minecraft.world.phys.AABB(at).inflate(8))) {
                    got[r] += Gear.of(e.getItem()) == Gear.URANIUM ? e.getItem().getCount() : 0;
                    e.discard();
                }
                for (int i = 0; i < 36; i++) {
                    ItemStack s = this.p(this.a).getInventory().getItem(i);
                    got[r] += Gear.of(s) == Gear.URANIUM ? s.getCount() : 0;
                }
            });
        }
        check(got[0] >= 5 && got[0] <= 40, "60 deepslate ores gave " + got[0] + " uranium");
        check(got[1] == 0 && got[2] == 0, "uranium with silk touch (" + got[1] + ") or before the Nuclear Age (" + got[2] + ")");
        // a drill finds it too
        this.t.onServer(() -> {
            this.civ(this.a).age = Age.NUCLEAR;
            BlockPos.betweenClosed(at.offset(1, -4, -2), at.offset(4, -3, 2)).forEach(pos -> level.setBlockAndUpdate(pos, Blocks.DEEPSLATE_REDSTONE_ORE.defaultBlockState()));
        });
        Container chest = this.chest(at.offset(3, 0, 0));
        Rig drill = this.place(this.a, Gear.QUANTUM_DRILL.stack(), at.offset(2, -1, 0));
        int age = this.t.fromServer(drill::age);
        try {
            this.t.waitFor("a drill to find uranium", () -> this.in(chest, is(Gear.URANIUM)) > 0);
        } catch (AssertionError e) {
            throw new AssertionError(e.getMessage() + this.t.fromServer(() -> ": the drill at " + drill.position() + " (gone: " + drill.root.isRemoved() + ") worked for " + (drill.age() - age) + " ticks for "
                + drill.owner() + " in the " + this.g.civ(drill.owner()).age + ", " + BlockPos.betweenClosedStream(at.offset(1, -4, -2), at.offset(4, -3, 2)).filter(pos -> Rig.isOre(level.getBlockState(pos))).count()
                + " of 40 ores left. ") + this.t.where(this.a), e);
        }
        // it stacks, and does nothing when it's clicked
        this.hold(this.a, Gear.URANIUM.stack().copyWithCount(3));
        this.a.useOn(at.offset(-2, -1, 0), true);
        sleep(300);
        check(this.count(this.a, is(Gear.URANIUM)) == 3 && this.t.fromServer(() -> level.getBlockState(at.offset(-2, 0, 0)).isAir()), "clicking with uranium did something");
    }

    /** A machine that's busy is done in a moment. */
    private boolean hurry(Rig... rigs) {
        for (Rig r : rigs) {
            if (r.more.getIntOr("busy", 0) > 4) {
                r.more.putInt("busy", 4);
            }
        }
        return true;
    }

    private void machines() {
        this.in(Age.SPACE, this.a);
        BlockPos at = this.floor(this.a);
        Container chest = this.chest(at.offset(3, 0, 0));
        Rig extractor = this.place(this.a, Gear.EXTRACTOR.stack(), at.offset(1, -1, 1));
        Rig centrifuge = this.place(this.a, Gear.CENTRIFUGE.stack(), at.offset(5, -1, 1));
        Rig fusion = this.place(this.a, Gear.FUSION.stack(), at.offset(3, -1, -2));
        this.t.onServer(() -> {
            // only plain stone counts, and nothing is taken that isn't needed
            chest.setItem(0, new ItemStack(Items.COBBLESTONE, 64));
            chest.setItem(1, new ItemStack(Items.DIRT, 5));
            chest.setItem(2, Gear.REFINERY.stack());
            chest.setItem(3, new ItemStack(Items.QUARTZ, 5));
        });
        this.t.waitFor("64 cobblestone to become a Fusion Core", () -> this.hurry(extractor, centrifuge, fusion) && this.in(chest, is(Gear.FUSION_CORE)) == 1);
        check(this.in(chest, s -> s.is(Items.COBBLESTONE)) == 0 && this.in(chest, s -> s.is(Items.DIRT)) == 5 && this.in(chest, is(Gear.REFINERY)) == 1 && this.in(chest, s -> s.is(Items.QUARTZ)) <= 1,
            "the machines took the wrong things");
        check(this.in(chest, is(Gear.URANIUM)) == 0 && this.in(chest, is(Gear.FUEL_ROD)) == 0, "something was left over");
        // by hand, and it says what it needs
        int said = this.a.chat().size();
        this.click(this.a, centrifuge, new ItemStack(Items.STICK));
        this.hears(this.a, said, "It needs 2 more Uranium");
        ItemStack left = this.click(this.a, centrifuge, Gear.URANIUM.stack().copyWithCount(1));
        check(left.isEmpty() && this.t.fromServer(() -> centrifuge.more.getIntOr("in0", 0)) == 1, "the centrifuge didn't take uranium by hand");
        // packed up and placed again it's the same one, with what was in it
        String ship = this.t.fromServer(centrifuge::ship);
        this.hold(this.a, ItemStack.EMPTY);
        this.a.keys(SNEAK);
        sleep(300);
        this.a.useOn(this.boxOf(centrifuge), true);
        this.t.waitFor("the centrifuge to be packed up", () -> this.rig(RigType.CENTRIFUGE) == null);
        this.a.keys(Input.EMPTY);
        sleep(200);
        ItemStack packed = this.t.fromServer(() -> {
            for (int i = 0; i < 36; i++) {
                ItemStack s = this.p(this.a).getInventory().getItem(i);
                if (Gear.of(s) == Gear.CENTRIFUGE) {
                    this.p(this.a).getInventory().setItem(i, ItemStack.EMPTY);
                    return s;
                }
            }
            return ItemStack.EMPTY;
        });
        Rig again = this.place(this.a, packed, at.offset(-4, -1, 0));
        check(this.t.fromServer(() -> again.more.getIntOr("in0", 0)) == 1 && this.t.fromServer(again::ship).equals(ship), "packing it up lost or doubled what was in it");
        // nothing works without the rest of what it needs
        sleep(1500);
        check(this.t.fromServer(() -> again.more.getIntOr("busy", 0)) == 0, "it works with half of what it needs");
    }

    private void reactor() {
        this.in(Age.NUCLEAR, this.a, this.b);
        BlockPos at = this.floor(this.a);
        Planet planet = this.t.fromServer(() -> this.home(this.a));
        Container chest = this.chest(at.offset(5, 0, 0));
        this.t.onServer(() -> {
            chest.setItem(0, Gear.FUEL_ROD.stack().copyWithCount(2));
            chest.setItem(1, new ItemStack(Items.WATER_BUCKET));
        });
        Rig drill = this.place(this.a, Gear.DRILL.stack(), at.offset(-3, -1, 0));
        check(this.speed(drill) < 1.2, "a machine is fast without a reactor");
        Rig reactor = this.place(this.a, Gear.REACTOR.stack(), at.offset(3, -1, 0));
        this.t.waitFor("the reactor to start by itself", () -> Reactor.running(reactor));
        check(this.in(chest, s -> s.is(Items.BUCKET)) == 1 && this.in(chest, s -> s.is(Items.WATER_BUCKET)) == 0, "the empty bucket should come back");
        double fast = this.speed(drill);
        check(fast > 1.7 && fast < 2.3, "a reactor should make a drill twice as fast, not " + fast + " times");
        // a second one is no use
        this.hold(this.a, Gear.REACTOR.stack());
        this.a.useOn(at.offset(-3, -1, 4), false);
        sleep(400);
        check(this.count(this.a, is(Gear.REACTOR)) == 1, "a second reactor was placed");
        // it runs dry: a warning first, then it gets hot
        int said = this.a.chat().size();
        this.t.onServer(() -> reactor.more.putInt("water", 1201));
        this.hears(this.a, said, "water for 1 more minute");
        this.t.onServer(() -> reactor.more.putInt("water", 1));
        this.hears(this.a, said, "out of water and melts down in");
        this.t.waitFor("the reactor to get hot", () -> Reactor.heat(reactor) > 20);
        this.hold(this.a, ItemStack.EMPTY);
        this.a.keys(SNEAK);
        sleep(300);
        this.a.useOn(this.boxOf(reactor), true);
        this.hears(this.a, said, "too hot to pick up");
        this.a.keys(Input.EMPTY);
        sleep(300);
        check(this.t.fromServer(() -> !reactor.root.isRemoved()), "a hot reactor was packed up");
        this.click(this.a, reactor, ItemStack.EMPTY);
        this.hears(this.a, said, "You stopped the reactor");
        this.t.waitFor("it to cool down", () -> Reactor.heat(reactor) == 0 && !Reactor.running(reactor));
        // while its owner is away it stands still
        ItemStack bucket = this.click(this.a, reactor, new ItemStack(Items.WATER_BUCKET));
        check(bucket.is(Items.BUCKET), "the bucket is gone: " + bucket);
        this.t.waitFor("it to run again", () -> Reactor.running(reactor));
        this.t.onServer(() -> {
            reactor.more.putInt("water", 0);
            SubServers.teleportTo(this.p(this.b), this.g.level(), Vec3.atBottomCenterOf(at.offset(0, 0, 5)), 0, 0); // keeps it loaded
        });
        sleep(600);
        this.t.onServer(() -> SubServers.toLobby(this.p(this.a)));
        sleep(300);
        int heat = this.t.fromServer(() -> Reactor.heat(reactor));
        sleep(1500);
        check(this.t.fromServer(() -> !reactor.root.isRemoved() && Reactor.heat(reactor) == heat), "the reactor went on while its owner was away");
        // with nuclear explosions off it only stops
        this.t.command("solsmod-sub galaxy " + NAME + " nukes off");
        this.t.onServer(() -> SubServers.join(this.p(this.a), NAME));
        this.t.onServer(() -> reactor.more.putInt("heat", Reactor.HOT - 5));
        this.hears(this.a, said, "burnt out its Fuel Rod");
        check(this.t.fromServer(() -> !reactor.root.isRemoved() && this.g.nuclear.zones.isEmpty()), "it melted down although an op turned that off");
        this.t.command("solsmod-sub galaxy " + NAME + " nukes on");
        // and the real thing, next to a Shield Generator that nobody can break
        Rig generator = this.t.fromServer(() -> {
            this.civ(this.a).forever = true;
            return Rig.place(this.g.level(), RigType.GENERATOR, Vec3.atBottomCenterOf(at.offset(3, 0, 4)), 0, this.a.uuid(), null);
        });
        this.t.onServer(() -> {
            SubServers.teleportTo(this.p(this.b), this.g.level(), this.g.standOn(this.home(this.b)), 0, 0);
            this.p(this.a).setGameMode(GameType.CREATIVE);
            reactor.more.putInt("rods", 1);
            reactor.more.putInt("water", 5);
        });
        this.t.waitFor("it to run dry", () -> Reactor.heat(reactor) > 0);
        this.t.onServer(() -> reactor.more.putInt("heat", Reactor.HOT - 5));
        this.hears(this.b, 0, "A Nuclear Reactor melted down on " + planet.name);
        this.t.waitFor("the crater", () -> !this.g.nuclear.digging());
        this.t.onServer(() -> {
            check(reactor.root.isRemoved() && drill.root.isRemoved(), "the reactor and the drill next to it are still there");
            check(this.g.level().getBlockState(at.offset(3, -3, 0)).isAir() && this.g.level().getBlockState(at.offset(5, 0, 0)).isAir(), "there's no crater");
            check(!this.g.level().getBlockState(at.offset(3, -9, 0)).isAir() && this.g.nuclear.zones.size() == 1, "the crater is too deep, or there's no radiation");
            check(this.g.nuclear.spent(reactor.ship()), "after a crash the reactor would be back");
            check(!generator.root.isRemoved() && planet.generator != null && generator.health == RigType.GENERATOR.health, "a meltdown broke the Shield Generator of someone whose shield is always on");
            this.civ(this.a).forever = false;
            generator.remove();
        });
        this.t.onServer(() -> this.p(this.a).setGameMode(GameType.SURVIVAL));
    }

    /** How many ticks of work a machine does in one tick of the server. */
    private double speed(Rig r) {
        int[] from = this.t.fromServer(() -> new int[] {r.age(), this.t.server.getTickCount()});
        sleep(2000);
        int[] to = this.t.fromServer(() -> new int[] {r.age(), this.t.server.getTickCount()});
        return (to[0] - from[0]) / (double) (to[1] - from[1]);
    }

    private void radiation() {
        this.in(Age.INFINITY, this.a, this.b);
        Planet planet = this.t.fromServer(() -> this.home(this.a));
        BlockPos at = this.floor(this.a);
        Nuclear.Zone zone = this.t.fromServer(() -> {
            Nuclear.Zone z = new Nuclear.Zone(planet.id, Vec3.atBottomCenterOf(at), 20, 12000, 12000);
            this.g.nuclear.zones.add(z);
            return z;
        });
        this.hears(this.a, 0, "Radiation! It hurts you until");
        this.t.waitFor("radiation to hurt", () -> this.p(this.a).getHealth() < 17);
        check(this.t.fromServer(() -> this.p(this.b).getHealth()) == 20, "radiation reaches another planet");
        for (Gear suit : List.of(Gear.HAZMAT, Gear.BULWARK, Gear.VANGUARD, Gear.POWER_ARMOR)) {
            this.wear(this.a, suit);
            check(this.keepsHealth(), "a full " + suit.title + " doesn't keep radiation out");
        }
        // out of power, or without the boots, it does
        this.nothing(this.a);
        this.power(this.a, 0);
        sleep(300);
        check(!this.keepsHealth(), "power armor without power keeps radiation out");
        this.wear(this.a, Gear.HAZMAT);
        this.t.onServer(() -> this.p(this.a).setItemSlot(EquipmentSlot.FEET, ItemStack.EMPTY));
        check(!this.keepsHealth(), "half a Hazmat Suit keeps radiation out");
        // it gets smaller, and then it's gone
        this.t.onServer(() -> {
            check(Math.abs(zone.now() - 20) < 1, "it should reach 20 blocks, not " + zone.now());
            zone.left = 3000;
            check(Math.abs(zone.now() - 10) < 0.1 && this.g.nuclear.at(Vec3.atBottomCenterOf(at).add(11, 0, 0)) == null && this.g.nuclear.at(Vec3.atBottomCenterOf(at).add(8, 0, 0)) == zone, "it doesn't get smaller");
            zone.left = 10;
        });
        this.t.waitFor("the radiation to be gone", () -> this.g.nuclear.zones.isEmpty());
        check(this.keepsHealth(), "it still hurts when it's gone");
    }

    /** Four seconds without getting hurt? */
    private boolean keepsHealth() {
        this.t.onServer(() -> {
            this.p(this.a).setHealth(this.p(this.a).getMaxHealth());
            this.p(this.a).getFoodData().setFoodLevel(10); // no healing
        });
        sleep(4200);
        return this.t.fromServer(() -> this.p(this.a).getHealth() >= this.p(this.a).getMaxHealth());
    }

    /** NucA's missile on its pad, ready to be launched. */
    private Rig pad(BlockPos at) {
        return this.place(this.a, Gear.MISSILE.stack(), at.offset(3, -1, 3));
    }

    private void missile() {
        this.in(Age.NUCLEAR, this.a, this.b);
        BlockPos at = this.floor(this.a);
        Planet pa = this.t.fromServer(() -> this.home(this.a));
        Planet pb = this.t.fromServer(() -> this.home(this.b));
        Rig pad = this.pad(at);
        // who may be attacked
        this.t.onServer(() -> {
            ServerPlayer p = this.p(this.a);
            check(Missile.refuse(this.g, p, pb) == null, "can't attack NucB: " + Missile.refuse(this.g, p, pb));
            check(Missile.refuse(this.g, p, pa) != null, "can attack their own planet");
            this.civ(this.b).shield = 1200;
            check(Missile.refuse(this.g, p, pb).contains("shielded"), "can attack a shielded planet");
            this.civ(this.b).shield = 0;
            pb.generator = pb.spawn();
            check(Missile.refuse(this.g, p, pb).contains("Shield Generator"), "can attack a planet with a Shield Generator");
            pb.generator = null;
            this.g.nuclear.nukes = false;
            check(Missile.refuse(this.g, p, pb).contains("turned off"), "can attack although an op turned it off");
            this.g.nuclear.nukes = true;
            this.civ(this.a).shield = 1200;
            this.g.level().setBlockAndUpdate(at.offset(3, 12, 3), Blocks.STONE.defaultBlockState());
            check(Missile.grounded(p, pad) != null, "it can be launched through a roof");
            this.g.level().removeBlock(at.offset(3, 12, 3), false);
            check(Missile.grounded(p, pad) == null && Missile.grounded(this.p(this.b), pad) != null, "it can't be launched, or a stranger can: " + Missile.grounded(p, pad));
        });
        // through the menu, like a player
        this.hold(this.a, ItemStack.EMPTY);
        this.a.useOn(this.boxOf(pad), false);
        this.t.waitFor("the missile's menu", () -> this.a.menu() != 0 && this.a.menuName(0).equals(pb.name));
        this.a.clickMenu(0);
        this.t.waitFor("the map of the planet", () -> this.a.menuName(MissileMenu.BACK).equals("Choose another planet"));
        int slot = 40; // just north of the middle
        this.a.clickMenu(slot);
        this.t.waitFor("to be asked again", () -> this.a.menuName(slot).equals("Launch at this spot?"));
        check(this.t.fromServer(() -> this.g.nuclear.missiles.isEmpty()), "one click launched it");
        this.a.clickMenu(slot);
        this.t.waitFor("the launch", () -> this.g.nuclear.missiles.size() == 1);
        Missile m = this.t.fromServer(() -> this.g.nuclear.missiles.getFirst());
        this.hears(this.b, 0, "NucA launched a nuclear missile at " + pb.name);
        this.t.onServer(() -> {
            check(pad.root.isRemoved() && this.g.nuclear.spent(pad.ship()), "the missile is still on its pad");
            check(this.civ(this.a).shield == 0, "whoever attacks keeps their shield");
            check(Missile.refuse(this.g, this.p(this.a), pb).contains("already"), "two missiles at one planet at the same time");
            Missile again = Missile.load(this.g, m.save());
            check(again.planet == pb.id && again.left == m.left && again.waits > 0 && again.attacker.equals(this.a.uuid()), "a missile isn't saved right");
        });
        // after a crash the world can still have the missile on its pad: it's thrown away, but any other one stays
        for (boolean copy : new boolean[] {true, false}) {
            Entity old = this.t.fromServer(() -> {
                CompoundTag data = new CompoundTag();
                data.putString("type", "missile");
                data.putString("ship", copy ? pad.ship() : "another one");
                data.putString("owner", this.a.uuid().toString());
                var root = net.minecraft.world.entity.EntityTypes.ITEM_DISPLAY.create(this.g.level(), net.minecraft.world.entity.EntitySpawnReason.COMMAND);
                root.addTag(Rig.TAG);
                root.setComponent(DataComponents.CUSTOM_DATA, CustomData.of(data));
                root.snapTo(at.getX() + 3.5, at.getY(), at.getZ() + 3.5, 0, 0);
                this.g.level().addFreshEntity(root);
                return root;
            });
            sleep(500);
            check(this.t.fromServer(old::isRemoved) == copy, copy ? "a launched missile is back on its pad after a crash" : "a missile was thrown away for nothing");
        }
        // over NucB's planet it falls out of the sky, and hits the spot
        int[] spot = MissileMenu.square(pb, 4, 4);
        int top = this.t.fromServer(() -> pb.shape().top(spot[0], spot[1]));
        this.t.onServer(() -> {
            SubServers.teleportTo(this.p(this.b), this.g.level(), new Vec3(pb.x() + 60.5, pb.shape().top(60, 0) + 2, pb.z() + 0.5), 0, 0); // far enough away
            this.p(this.b).setGameMode(GameType.CREATIVE);
            m.left = Missile.FALL + 110;
        });
        this.t.waitFor("the missile to be seen falling", () -> m.rig() != null && this.g.nuclear.falling(pb, m.rig().middle(), 10) == m.rig());
        double high = this.t.fromServer(() -> m.rig().position().y);
        sleep(1000);
        check(this.t.fromServer(() -> m.rig() != null && m.rig().position().y < high - 8), "it doesn't come down");
        this.hears(this.b, 0, "nuclear missile hit " + pb.name);
        this.t.waitFor("the crater", () -> !this.g.nuclear.digging());
        this.t.onServer(() -> {
            ServerLevel level = this.g.level();
            BlockPos ground = new BlockPos(pb.x() + spot[0], top, pb.z() + spot[1]);
            check(level.getBlockState(ground).isAir() && level.getBlockState(ground.below(4)).isAir(), "there's no crater where it was aimed");
            check(level.getBlockState(ground.offset(30, 0, 0)) == pb.shape().at(spot[0] + 30, top, spot[1]) || this.g.level().getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE, ground.getX() + 30, ground.getZ()) > top - 12, "the crater is far too wide");
            check(this.g.nuclear.zones.size() == 1 && this.g.nuclear.zones.getFirst().planet == pb.id && this.g.nuclear.missiles.isEmpty(), "no radiation, or the missile is still flying");
            check(!pb.destroyed && pb.owner.equals(this.b.uuid()), "the planet itself should still be NucB's");
            // giving up makes the planet new: no radiation on it
            this.g.nuclear.forget(pb.id);
            check(this.g.nuclear.zones.isEmpty(), "radiation stays on a planet that's made new");
        });
    }

    /** What's saved of a player who launched a missile doesn't have it in their hand any more: a crash would give it back. */
    private void launchCrash() throws Exception {
        this.in(Age.NUCLEAR, this.a, this.b);
        BlockPos at = this.floor(this.a);
        java.nio.file.Path file = this.t.server.getWorldPath(net.minecraft.world.level.storage.LevelResource.PLAYER_DATA_DIR).resolve(this.a.uuid() + ".dat");
        this.hold(this.a, Gear.MISSILE.stack());
        this.t.onServer(() -> SubServers.savePlayer(this.p(this.a))); // the last time they were saved, they still held it
        check(this.savedWithMissile(file), "the test looks in the wrong place");
        Missile m = this.launch(at);
        boolean still = this.savedWithMissile(file);
        this.t.onServer(m::end);
        check(!still, "after a crash they'd have the missile they launched again");
    }

    private boolean savedWithMissile(java.nio.file.Path file) throws Exception {
        return net.minecraft.nbt.NbtIo.readCompressed(file, net.minecraft.nbt.NbtAccounter.unlimitedHeap()).getListOrEmpty("Inventory").toString().contains("\"missile\"");
    }

    /** A crater counts as blown out only once the world has saved it: after a crash before that it's blown out again. */
    private void craterCrash() {
        this.in(Age.NUCLEAR, this.a, this.b);
        this.t.onServer(() -> {
            Planet pb = this.home(this.b);
            Nuclear n = this.g.nuclear;
            BlockPos ground = new BlockPos(pb.x() + 40, pb.shape().top(40, 0), pb.z());
            n.explode(pb, Vec3.atCenterOf(ground.above()), 6, null, 5, 100);
            this.digAll(n);
            check(this.g.level().getBlockState(ground).isAir(), "there's no crater");
            // a crash: the ground is back, and what was saved of the galaxy is read again
            CompoundTag saved = n.save();
            this.g.level().setBlockAndUpdate(ground, Blocks.STONE.defaultBlockState());
            Nuclear after = new Nuclear(this.g);
            after.load(saved);
            check(after.digging(), "after a crash the crater is forgotten, or left half done");
            this.digAll(after);
            check(this.g.level().getBlockState(ground).isAir(), "after a crash there's a hole missing in the crater");
            // once the world is saved it's done for good
            n.closing();
            check(n.save().getListOrEmpty("blasts").isEmpty(), "a crater that's saved is blown out again after a restart");
            n.forget(pb.id);
        });
    }

    private void digAll(Nuclear n) {
        for (int i = 0; i < 2000 && n.digging(); i++) {
            n.tick();
        }
        check(!n.digging(), "the crater is never done");
    }

    /** Launches one without the menu, at the middle of NucB's planet, and lets it nearly arrive. */
    private Missile launch(BlockPos at) {
        Planet pb = this.t.fromServer(() -> this.home(this.b));
        Rig pad = this.pad(at);
        boolean went = this.t.fromServer(() -> Missile.launch(this.g, this.p(this.a), pad, pb, pb.x() + 30, pb.z()));
        check(went, "it wasn't launched: " + this.a.chat().getLast().getString());
        return this.t.fromServer(() -> {
            Missile m = this.g.nuclear.missiles.getFirst();
            m.left = Missile.FALL + 110;
            return m;
        });
    }

    private void stopped() {
        this.in(Age.NUCLEAR, this.a, this.b);
        BlockPos at = this.floor(this.a);
        Planet pb = this.t.fromServer(() -> this.home(this.b));
        this.t.onServer(() -> {
            this.p(this.b).setGameMode(GameType.CREATIVE);
            SubServers.teleportTo(this.p(this.b), this.g.level(), new Vec3(pb.x() + 20.5, pb.shape().top(20, 0) + 20, pb.z() + 0.5), 0, 0);
        });
        sleep(1500);
        // turrets shoot it down
        this.t.onServer(() -> {
            for (int i = 0; i < 4; i++) {
                int x = pb.x() + 28 + i % 2 * 4;
                int z = pb.z() - 2 + i / 2 * 4;
                int y = this.g.level().getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.MOTION_BLOCKING, x, z) + 8;
                this.g.level().setBlockAndUpdate(new BlockPos(x, y - 1, z), Blocks.STONE.defaultBlockState());
                Rig.place(this.g.level(), RigType.TURRET, new Vec3(x + 0.5, y, z + 0.5), 0, this.b.uuid(), null);
            }
        });
        // (launching one doesn't take down a shield that's always on)
        this.t.onServer(() -> {
            this.civ(this.a).forever = true;
            this.civ(this.a).shield = 1200;
        });
        this.launch(at);
        this.t.onServer(() -> {
            check(this.civ(this.a).shield == 1200 && this.g.shielded(this.home(this.a)), "a launch took down a shield that's always on");
            this.civ(this.a).forever = false;
            this.civ(this.a).shield = 0;
        });
        this.hears(this.b, 0, "was shot down over " + pb.name);
        check(this.t.fromServer(() -> this.g.nuclear.missiles.isEmpty() && this.g.nuclear.zones.isEmpty() && this.rig(RigType.WARHEAD) == null), "a missile that was shot down still did something");
        this.t.onServer(() -> Rig.all().stream().filter(r -> r.type == RigType.TURRET && r.root.level() == this.g.level()).forEach(Rig::remove));
        // so does a Shield Generator that's built while it flies, and nobody hears that it's from someone who's vanished
        this.t.command("op NucA");
        this.a.command("vanish");
        this.t.waitFor("NucA to vanish", () -> dev.stone.solsmod.sub.Vanish.is(this.p(this.a)));
        this.launch(at);
        this.hears(this.b, 0, "Someone launched a nuclear missile at " + pb.name);
        this.t.onServer(() -> Rig.place(this.g.level(), RigType.GENERATOR, this.g.standOn(pb), 0, this.b.uuid(), null));
        this.hears(this.b, 0, "The Shield Generator on " + pb.name + " held: Someone's missile did nothing");
        this.a.command("vanish");
        this.t.waitFor("NucA to be back", () -> !dev.stone.solsmod.sub.Vanish.is(this.p(this.a)));
        this.t.command("deop NucA");
        check(this.t.fromServer(() -> this.g.nuclear.zones.isEmpty() && this.g.nuclear.missiles.isEmpty()), "it went through a Shield Generator");
        this.t.onServer(() -> this.rig(RigType.GENERATOR).remove());
        // and an op
        this.launch(at);
        this.t.command("solsmod-sub galaxy " + NAME + " nukes off");
        this.hears(this.a, 0, "An op turned nuclear missiles off");
        check(this.t.fromServer(() -> this.g.nuclear.missiles.isEmpty()), "it still flies after an op turned it off");
        this.t.command("solsmod-sub galaxy " + NAME + " nukes on");
    }

    private void armor() {
        this.in(Age.INFINITY, this.a);
        double plain = this.attribute(this.a, Attributes.ATTACK_DAMAGE);
        double walk = this.attribute(this.a, Attributes.MOVEMENT_SPEED);
        this.wear(this.a, Gear.BULWARK);
        check(this.attribute(this.a, Attributes.ATTACK_DAMAGE) == plain + 3 && this.attribute(this.a, Attributes.JUMP_STRENGTH) > 0.45, "the Bulwark doesn't make anyone stronger");
        this.t.onServer(() -> {
            float before = this.p(this.a).getHealth();
            this.p(this.a).causeFallDamage(30, 1, this.p(this.a).damageSources().fall());
            check(this.p(this.a).getHealth() == before, "falling still hurts in power armor");
        });
        // it uses power while they do something
        int power = this.t.fromServer(() -> Suit.power(this.p(this.a)));
        for (int i = 0; i < 6; i++) {
            this.a.look(i * 10, 0);
            sleep(1000);
        }
        int used = power - this.t.fromServer(() -> Suit.power(this.p(this.a)));
        check(used >= 100 && used <= 160, "it used " + used + " ticks of power in 6 seconds");
        // empty: a Fuel Rod from the inventory, and without one it's normal armor
        this.t.onServer(() -> this.p(this.a).getInventory().setItem(20, Gear.FUEL_ROD.stack().copyWithCount(2)));
        this.power(this.a, 3);
        this.t.waitFor("a new Fuel Rod to be used", () -> Suit.power(this.p(this.a)) > Suit.BULWARK.full - 400);
        check(this.count(this.a, is(Gear.FUEL_ROD)) == 1, "it took more than one Fuel Rod");
        this.nothing(this.a);
        this.power(this.a, 3);
        this.hears(this.a, 0, "Bulwark Power Armor is out of power");
        check(this.attribute(this.a, Attributes.ATTACK_DAMAGE) == plain && this.attribute(this.a, Attributes.ARMOR) >= 20, "without power it should be normal armor");
        this.power(this.a, 5000);
        // modules: right-click with one
        sleep(500);
        for (Gear module : List.of(Gear.MODULE_VISOR, Gear.MODULE_SERVOS)) {
            this.hold(this.a, module.stack());
            this.a.use();
            this.hears(this.a, 0, module.title + " is in your armor now");
            check(this.count(this.a, is(module)) == 0, module.title + " wasn't used up");
        }
        this.t.waitFor("the visor and the servos to work", () -> this.p(this.a).hasEffect(MobEffects.NIGHT_VISION) && this.p(this.a).getAttributeValue(Attributes.MOVEMENT_SPEED) > walk * 1.25);
        this.hold(this.a, Gear.MODULE_MEDIC.stack());
        this.a.use();
        this.hears(this.a, 0, "holds 2 modules and is full");
        check(this.count(this.a, is(Gear.MODULE_MEDIC)) == 1, "a module that didn't fit is gone");
        // out again, in the menu
        this.menu(this.a, "galaxy armor");
        check(this.a.menuName(12).equals("Night Visor") && this.a.menuName(14).equals("Leg Servos"), "the menu shows " + this.a.menuName(12) + " and " + this.a.menuName(14));
        this.a.clickMenu(12);
        this.t.waitFor("the visor to come out", () -> this.count(this.a, is(Gear.MODULE_VISOR)) == 1);
        this.t.waitFor("night vision to stop", () -> !this.p(this.a).hasEffect(MobEffects.NIGHT_VISION));
        this.a.clickMenu(27 + 27 + this.a.slot()); // the medic kit in the hand
        this.t.waitFor("the medic kit to go in", () -> this.count(this.a, is(Gear.MODULE_MEDIC)) == 0);
        this.t.onServer(() -> {
            this.p(this.a).closeContainer();
            this.p(this.a).getFoodData().setFoodLevel(10);
            this.p(this.a).setHealth(10);
        });
        this.t.waitFor("the medic kit to heal", () -> this.p(this.a).getHealth() >= 12);
        // the strongest: more hearts, and jets
        this.wear(this.a, Gear.POWER_ARMOR);
        check(this.attribute(this.a, Attributes.MAX_HEALTH) == 40, "the Titan should give 10 more hearts");
        this.hold(this.a, Gear.MODULE_JETS.stack());
        this.a.use();
        this.t.waitFor("the jets to be in it", () -> this.count(this.a, is(Gear.MODULE_JETS)) == 0);
        // with both feet on the ground space is only a jump; the server works out by itself whether they stand on something
        Vec3 ground = this.t.fromServer(() -> this.p(this.a).position());
        this.a.keys(JUMP);
        sleep(1000);
        check(!this.t.fromServer(() -> this.p(this.a).hasEffect(MobEffects.LEVITATION)), "the jets fire on the ground");
        this.a.keys(Input.EMPTY);
        this.high(ground, 40);
        this.a.keys(JUMP);
        sleep(1000);
        check(!this.t.fromServer(() -> this.p(this.a).hasEffect(MobEffects.LEVITATION)), "the jets fire 40 blocks above the ground");
        this.high(ground, 6);
        this.t.waitFor("the jets to lift them", () -> this.p(this.a).hasEffect(MobEffects.LEVITATION));
        this.a.keys(Input.EMPTY);
        this.t.waitFor("the jets to stop", () -> !this.p(this.a).hasEffect(MobEffects.LEVITATION));
        this.high(ground, 0);
        // one piece off, or out of the galaxy, and it's all gone
        this.t.onServer(() -> this.p(this.a).setHealth(40));
        ItemStack boots = this.t.fromServer(() -> this.p(this.a).getItemBySlot(EquipmentSlot.FEET).copy());
        this.t.onServer(() -> this.p(this.a).setItemSlot(EquipmentSlot.FEET, ItemStack.EMPTY));
        this.t.waitFor("the armor to stop without boots", () -> this.p(this.a).getMaxHealth() == 20 && this.p(this.a).getHealth() <= 20);
        this.t.onServer(() -> this.p(this.a).setItemSlot(EquipmentSlot.FEET, boots));
        this.t.waitFor("the armor to work again", () -> this.p(this.a).getMaxHealth() == 40);
        this.t.onServer(() -> SubServers.toLobby(this.p(this.a)));
        this.t.waitFor("nothing of it in the lobby", () -> this.p(this.a).getMaxHealth() == 20 && this.p(this.a).getAttributeValue(Attributes.ATTACK_DAMAGE) == plain);
    }

    private void high(Vec3 ground, int up) {
        this.t.onServer(() -> SubServers.teleportTo(this.p(this.a), this.p(this.a).level(), ground.add(0, up, 0), 0, 0));
    }

    /** What the workshop gave before 1.101.0 for Power Armor: netherite with a name and enchantments, and no tag. */
    private void oldArmor() {
        this.in(Age.BASIC, this.a);
        this.t.onServer(() -> {
            ServerPlayer p = this.p(this.a);
            var enchantments = p.registryAccess().lookupOrThrow(Registries.ENCHANTMENT);
            Item[] items = {Items.NETHERITE_HELMET, Items.NETHERITE_CHESTPLATE, Items.NETHERITE_LEGGINGS, Items.NETHERITE_BOOTS};
            String[] names = {"Power Helmet", "Power Vest", "Power Greaves", "Power Boots"};
            for (int i = 0; i < 4; i++) {
                ItemStack s = new ItemStack(items[i]);
                s.set(DataComponents.CUSTOM_NAME, Gear.line(names[i], ChatFormatting.GOLD));
                s.enchant(enchantments.getOrThrow(Enchantments.PROTECTION), 4);
                s.enchant(enchantments.getOrThrow(Enchantments.UNBREAKING), 3);
                p.setItemSlot(SLOTS[i], s);
            }
        });
        this.t.waitFor("old Power Armor to be a Titan", () -> Suit.worn(this.p(this.a)) == Suit.TITAN && this.p(this.a).getMaxHealth() == 40);
        this.t.onServer(() -> {
            ItemStack chest = this.p(this.a).getItemBySlot(EquipmentSlot.CHEST);
            var enchantments = this.p(this.a).registryAccess().lookupOrThrow(Registries.ENCHANTMENT);
            check(chest.is(Items.NETHERITE_CHESTPLATE) && chest.getEnchantments().getLevel(enchantments.getOrThrow(Enchantments.PROTECTION)) == 4
                && chest.getEnchantments().getLevel(enchantments.getOrThrow(Enchantments.UNBREAKING)) == 3, "it lost its enchantments: " + chest.getEnchantments());
            // a normal suit of netherite is left alone
            Item[] items = {Items.NETHERITE_HELMET, Items.NETHERITE_CHESTPLATE, Items.NETHERITE_LEGGINGS, Items.NETHERITE_BOOTS};
            for (int i = 0; i < 4; i++) {
                this.p(this.a).setItemSlot(SLOTS[i], new ItemStack(items[i]));
            }
        });
        this.t.waitFor("plain netherite to do nothing", () -> this.p(this.a).getMaxHealth() == 20 && Suit.worn(this.p(this.a)) == null);
    }

    private void kits() {
        for (Kit k : Kit.values()) {
            this.t.onServer(() -> {
                check(k.things.stream().allMatch(x -> x.gear() == null || x.gear().age.ordinal() <= k.age.ordinal()), k.title + " has something from a later age");
                check(k.stacks(this.t.server.registryAccess()).stream().noneMatch(s -> s.isEmpty() || Gear.of(s) == null && (s.is(Items.DIAMOND) || s.is(Items.DIAMOND_BLOCK) || s.is(Items.NETHERITE_SCRAP))), k.title + " pays for itself, or has an item that doesn't exist");
                check(k.price > 0 && k.minutes >= 20 && k.slot() < 45, k.title + " is free, or doesn't fit in the shop");
            });
        }
        check(java.util.Arrays.stream(Kit.values()).map(Kit::slot).distinct().count() == Kit.values().length, "two kits are in the same slot");
        this.in(Age.BASIC, this.a, this.b);
        this.t.onServer(() -> {
            this.civ(this.a).kits.clear();
            this.civ(this.b).kits.clear();
            this.p(this.a).getInventory().setItem(9, new ItemStack(Items.DIAMOND, Kit.SETTLER.price - 1));
        });
        Predicate<ItemStack> diamond = s -> s.is(Items.DIAMOND);
        this.menu(this.a, "galaxy");
        int was = this.a.menu();
        this.a.clickMenu(GalaxyMenu.KITS);
        this.t.waitFor("the kit shop", () -> this.a.menu() != was && this.a.menuName(Kit.SETTLER.slot()).equals("Settler Kit"));
        this.a.clickMenu(Kit.SETTLER.slot());
        this.hears(this.a, 0, "The Settler Kit costs 6 diamonds. You have 5");
        check(this.count(this.a, diamond) == 5 && this.t.fromServer(() -> this.civ(this.a).kits.isEmpty()), "bought without enough diamonds");
        this.t.onServer(() -> this.p(this.a).getInventory().setItem(9, new ItemStack(Items.DIAMOND, 64)));
        this.a.clickMenu(Kit.MINER.slot()); // from a later age
        this.hears(this.a, 0, "The Miner Kit unlocks in the Industrial Age");
        this.a.clickMenu(Kit.SETTLER.slot());
        this.t.waitFor("the kit to be bought", () -> Kit.SETTLER.owns(this.civ(this.a)));
        check(this.count(this.a, diamond) == 58 && this.count(this.a, s -> s.is(Items.IRON_PICKAXE)) == 0, "it cost the wrong number of diamonds, or gave its things already");
        // no room: nothing happens to it
        this.t.onServer(() -> {
            for (int i = 0; i < 36; i++) {
                if (this.p(this.a).getInventory().getItem(i).isEmpty()) {
                    this.p(this.a).getInventory().setItem(i, new ItemStack(Items.DIRT));
                }
            }
        });
        this.a.clickMenu(Kit.SETTLER.slot());
        this.hears(this.a, 0, "the Settler Kit needs 5 free slots, and you have none");
        check(this.t.fromServer(() -> Kit.SETTLER.left(this.civ(this.a))) == 0, "a kit that didn't fit counts as taken");
        this.t.onServer(() -> {
            for (int i = 0; i < 36; i++) {
                if (this.p(this.a).getInventory().getItem(i).is(Items.DIRT)) {
                    this.p(this.a).getInventory().setItem(i, ItemStack.EMPTY);
                }
            }
        });
        this.a.clickMenu(Kit.SETTLER.slot());
        this.a.clickMenu(Kit.SETTLER.slot()); // twice as fast as anyone can
        this.t.waitFor("the kit", () -> this.count(this.a, s -> s.is(Items.IRON_PICKAXE)) == 1);
        this.hears(this.a, 0, "You can take the Settler Kit again in 20 minutes");
        check(this.count(this.a, s -> s.is(Items.IRON_PICKAXE)) == 1 && this.count(this.a, s -> s.is(Items.COOKED_BEEF)) == 32 && this.count(this.a, diamond) == 58, "one click gave two kits, or cost diamonds again");
        // someone else has their own
        this.menu(this.b, "galaxy kits");
        this.b.clickMenu(Kit.SETTLER.slot());
        this.hears(this.b, 0, "costs 6 diamonds. You have 0");
        this.t.onServer(() -> {
            Civ again = Civ.load(this.civ(this.a).save(), 0);
            check(Kit.SETTLER.owns(again) && Kit.SETTLER.left(again) > 19 * 60_000L && !Kit.SETTLER.owns(this.civ(this.b)), "which kits someone has isn't saved");
            // after the time it can be taken again; a clock that was wrong never locks it for longer than its time
            this.civ(this.a).kits.put("settler", System.currentTimeMillis() - 1);
            check(Kit.SETTLER.left(this.civ(this.a)) == 0, "it's never ready again");
            again.kits.put("settler", System.currentTimeMillis() * 2);
            check(Kit.SETTLER.left(again) == 20 * 60_000L, "a wrong clock locks a kit for ever");
            this.civ(this.a).age = Age.INFINITY;
            this.civ(this.a).kits.put("titan", 0L);
            this.p(this.a).getInventory().clearContent();
        });
        this.a.clickMenu(Kit.SETTLER.slot());
        this.t.waitFor("the kit again", () -> this.count(this.a, s -> s.is(Items.IRON_PICKAXE)) == 1);
        this.a.clickMenu(Kit.TITAN.slot());
        this.t.waitFor("the Titan Kit", () -> this.count(this.a, s -> s.is(Items.NETHERITE_CHESTPLATE)) == 1 && this.count(this.a, is(Gear.FUSION_CORE)) == 2);
        // starting over takes everything but the kits
        this.t.onServer(() -> this.p(this.a).closeContainer());
        this.a.command("galaxy giveup confirm");
        this.t.waitFor("the start over to begin", () -> this.civ(this.a).startOver);
        long until = System.currentTimeMillis() + 150_000;
        while (this.t.fromServer(() -> this.civ(this.a).startOver) && System.currentTimeMillis() < until) {
            sleep(500);
        }
        this.t.onServer(() -> {
            check(!this.civ(this.a).startOver && this.civ(this.a).age == Age.BASIC, "NucA is still waiting to start over");
            check(Kit.TITAN.owns(this.civ(this.a)) && Kit.TITAN.left(this.civ(this.a)) > 0 && !Kit.TITAN.click(this.p(this.a), this.g), "kits should stay, wait as long as before, and unlock again in their age");
        });
    }

    /** Someone without Solsmod and without the resource pack sees vanilla items, and can use everything. */
    private void withoutPack() {
        TestClient c = this.t.join("NucC", false);
        this.in(Age.INFINITY, c);
        for (Gear gear : List.of(Gear.URANIUM, Gear.FUEL_ROD, Gear.FUSION_CORE, Gear.EXTRACTOR, Gear.CENTRIFUGE, Gear.REACTOR, Gear.FUSION, Gear.MISSILE, Gear.MODULE_VISOR, Gear.MODULE_SERVOS, Gear.MODULE_JETS, Gear.MODULE_MEDIC)) {
            this.hold(c, gear.stack());
            this.t.waitFor("NucC to see a " + gear.title, () -> c.held().getHoverName().getString().equals(gear.title));
            var look = c.held().get(DataComponents.ITEM_MODEL);
            check(look == null || !look.getNamespace().equals("solsmod"), gear.title + " has a look they don't have: " + look);
        }
        this.wear(c, Gear.BULWARK);
        check(this.t.fromServer(() -> Suit.protects(this.p(c))), "power armor does nothing for them");
        BlockPos at = this.floor(c);
        Rig reactor = this.place(c, Gear.REACTOR.stack(), at.offset(3, -1, 0));
        ItemStack bucket = this.click(c, reactor, new ItemStack(Items.WATER_BUCKET));
        check(bucket.is(Items.BUCKET), "they can't give a reactor water");
        this.hears(c, 0, "Nuclear Reactor: off");
        this.menu(c, "galaxy kits");
        check(c.menuName(Kit.BULWARK.slot()).equals("Bulwark Kit"), "they can't use the kit shop");
        this.t.leave(c);
    }

    /** Reads the galaxy again as after a restart, with a missile on its way, radiation and a kit; and one from before all that. */
    private void saved() throws Exception {
        this.in(Age.NUCLEAR, this.a, this.b);
        BlockPos at = this.floor(this.a);
        Planet pb = this.t.fromServer(() -> this.home(this.b));
        this.launch(at);
        this.t.onServer(() -> {
            this.g.nuclear.zones.add(new Nuclear.Zone(pb.id, Vec3.atCenterOf(pb.spawn().offset(0, 0, 60)), 9, 9000, 6000));
            this.civ(this.b).kits.put("metal", 77L);
            this.g.nuclear.hide();
            this.g.save(true);
        });
        this.t.onServer(() -> {
            Galaxy.open(this.t.server, NAME, this.g.seed);
            this.g = Galaxy.named(NAME);
            Nuclear n = this.g.nuclear;
            check(n.nukes && n.missiles.size() == 1 && n.missiles.getFirst().planet == pb.id && n.zones.size() == 1 && n.zones.getFirst().left == 6000 && n.zones.getFirst().radius == 9, "the missile or the radiation isn't there after a restart");
            check(this.civ(this.b).kits.get("metal") == 77L, "NucB's kits are gone");
        });
        Missile m = this.t.fromServer(() -> this.g.nuclear.missiles.getFirst());
        // its owner is here: there's time to do something about it first
        this.t.waitFor("the missile to go on", () -> m.waits == 0);
        check(this.t.fromServer(() -> m.left) > 20 * 25, "right after a restart it hits at once");
        this.t.onServer(() -> {
            m.end();
            this.g.nuclear.nukes = false;
            this.g.save(true);
        });
        java.nio.file.Path file = SubServers.dimensionDir(this.t.server, NAME, "").resolve("solsmod_galaxy.dat");
        this.t.onServer(() -> {
            try {
                CompoundTag t = net.minecraft.nbt.NbtIo.readCompressed(file, net.minecraft.nbt.NbtAccounter.unlimitedHeap());
                check(!t.getCompoundOrEmpty("nuclear").getBooleanOr("nukes", true), "an op's setting isn't saved");
                t.remove("nuclear");
                for (var c : t.getListOrEmpty("civs")) {
                    ((CompoundTag) c).remove("kits");
                }
                net.minecraft.nbt.NbtIo.writeCompressed(t, file);
            } catch (java.io.IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
            Galaxy.open(this.t.server, NAME, this.g.seed);
            this.g = Galaxy.named(NAME);
            check(this.g.nuclear.nukes && this.g.nuclear.zones.isEmpty() && this.g.nuclear.missiles.isEmpty() && this.home(this.b).id == pb.id && this.civ(this.b).kits.isEmpty(), "a galaxy from before doesn't load right");
        });
    }
}
