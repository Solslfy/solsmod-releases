package dev.stone.solsmod.galaxy;

import static dev.stone.solsmod.servertest.ServerTests.check;
import static dev.stone.solsmod.servertest.ServerTests.sleep;

import dev.stone.solsmod.servertest.ServerTests;
import dev.stone.solsmod.servertest.TestClient;
import dev.stone.solsmod.sub.SubServers;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/** What a destroyed planet leaves: counted against what really was on it, once, whatever happens halfway. */
public final class SalvageTest extends GalaxyPlay {
    public static void register(Map<String, ServerTests.Test> tests) {
        tests.put("salvage: what's of worth on a destroyed planet", t -> new SalvageTest(t).collected());
        tests.put("salvage: a full hold and rock", t -> new SalvageTest(t).bounded());
        tests.put("salvage: a planet full of chests doesn't hold up the server", t -> new SalvageTest(t).chests());
        tests.put("salvage: it goes on while nobody is on a planet", t -> new SalvageTest(t).nobodyThere());
    }

    private SalvageTest(ServerTests t) {
        super(t);
    }

    private static String id(BlockState s) {
        return net.minecraft.core.registries.BuiltInRegistries.BLOCK.getKey(s.getBlock()).getPath();
    }

    /** A planet with a house of GalB's on it is blown up: ore, blocks, chests, machines and what lies around are all in the boxes, once. */
    private void collected() throws Exception {
        TestClient a = this.join("SalvA");
        java.util.UUID[] lay = new java.util.UUID[1];
        TestClient b = this.join("SalvB");
        Planet pb = this.home(b);
        BlockPos at = this.floor(b);
        ServerLevel level = this.g.level();
        this.t.onServer(() -> {
            level.setBlockAndUpdate(at.offset(3, 0, 0), Blocks.CHEST.defaultBlockState());
            Container chest = (Container) level.getBlockEntity(at.offset(3, 0, 0));
            chest.setItem(0, new ItemStack(Items.NETHER_STAR, 5));
            ItemStack named = new ItemStack(Items.DIAMOND_SWORD);
            named.set(DataComponents.CUSTOM_NAME, Component.literal("Salvaged Sword"));
            chest.setItem(26, named);
            chest.setItem(3, new ItemStack(Items.SHULKER_BOX)); // doesn't fit in a box
            for (int i = 0; i < 9; i++) {
                level.setBlockAndUpdate(at.offset(-3, i % 3, i / 3), Blocks.GOLD_BLOCK.defaultBlockState());
            }
            level.setBlockAndUpdate(at.offset(3, 0, 3), Blocks.GLASS.defaultBlockState());
            // a door is one thing, though it's two blocks
            BlockState door = Blocks.IRON_DOOR.defaultBlockState();
            level.setBlock(at.offset(-3, 0, -3), door, 3);
            level.setBlock(at.offset(-3, 1, -3), door.setValue(net.minecraft.world.level.block.DoorBlock.HALF, net.minecraft.world.level.block.state.properties.DoubleBlockHalf.UPPER), 3);
            ItemEntity lost = new ItemEntity(level, at.getX() + 4.5, at.getY() + 0.5, at.getZ() - 3.5, new ItemStack(Items.TOTEM_OF_UNDYING));
            lost.setNeverPickUp();
            level.addFreshEntity(lost);
            lay[0] = lost.getUUID();
            ArmorStand stand = EntityTypes.ARMOR_STAND.create(level, EntitySpawnReason.COMMAND);
            stand.snapTo(Vec3.atBottomCenterOf(at.offset(5, 0, 5)), 0, 0);
            stand.setItemSlot(net.minecraft.world.entity.EquipmentSlot.HEAD, new ItemStack(Items.TURTLE_HELMET));
            level.addFreshEntity(stand);
            Rig.place(level, RigType.DRILL, Vec3.atBottomCenterOf(at.offset(0, 0, 5)), 0, b.uuid(), null);
        });
        sleep(500);
        // what's there, counted by hand
        Map<String, Integer> was = this.t.fromServer(() -> {
            Map<String, Integer> n = new java.util.TreeMap<>();
            int r = pb.radius + 8;
            for (BlockPos pos : BlockPos.betweenClosed(pb.x() - r, GalaxyGenerator.LOW, pb.z() - r, pb.x() + r, GalaxyGenerator.HIGH, pb.z() + r)) {
                BlockState s = level.getBlockState(pos);
                if (!s.isAir()) {
                    n.merge(id(s).replace("deepslate_", ""), 1, Integer::sum);
                }
            }
            return n;
        });
        System.out.println("SOLSTEST on the planet: " + was);
        long began = System.currentTimeMillis();
        // SalvA is on it too, has another planet to live on, and was saved a moment ago with what they have
        this.t.onServer(() -> {
            this.p(a).stopRiding();
            SubServers.teleportTo(this.p(a), level, Vec3.atBottomCenterOf(at), 0, 0);
            this.p(a).getInventory().setItem(4, new ItemStack(Items.ELYTRA));
            SubServers.savePlayer(this.p(a));
        });
        check(this.file(a).contains("minecraft:elytra"), "the elytra isn't saved");
        this.ready(a);
        this.t.onServer(() -> this.g.destroy(pb, a.uuid(), "SalvA"));
        Haul haul = this.t.fromServer(() -> this.g.haulOf(pb));
        check(this.t.fromServer(() -> haul.count(Items.ELYTRA)) == 1 && this.file().getListOrEmpty("hauls").toString().contains("minecraft:elytra"), "what someone had on them who died with the planet isn't in the boxes");
        check(!this.file(a).contains("minecraft:elytra"), "a crash now would give it to them twice: in the boxes and in their own file");
        check(haul != null && haul.ship == -1, "nothing is collected");
        // halfway: the file already has what's counted, before the chunk it came from can be saved
        this.t.waitFor("some of it to be blown up", () -> pb.blown > 100 && this.g.taken.contains(lay[0]));
        this.t.onServer(() -> {
            CompoundTag file = this.file();
            CompoundTag saved = file.getListOrEmpty("planets").stream().map(e -> (CompoundTag) e).filter(p -> p.getIntOr("id", -1) == pb.id).findFirst().orElseThrow();
            check(saved.getIntOr("counted", -1) == pb.counted && saved.getIntOr("blown", -1) <= pb.blown, "a crash now would count a chunk again: " + saved);
            Haul read = Haul.load((CompoundTag) file.getListOrEmpty("hauls").get(this.g.hauls.indexOf(haul)), this.t.server.registryAccess());
            check(read.things().size() == haul.things().size() && java.util.stream.IntStream.range(0, read.things().size()).allMatch(i -> ItemStack.matches(read.things().get(i), haul.things().get(i))),
                "a crash now would lose something that's collected");
        });
        // a crash: a chunk that was counted comes back from the disk as it was, and is blown up again without counting it
        int before = this.t.fromServer(() -> {
            int wide = pb.blownAround() * 2 + 1;
            int back = pb.blown - 30;
            int cx = (pb.x() >> 4) - pb.blownAround() + back % wide;
            int cz = (pb.z() >> 4) - pb.blownAround() + back / wide;
            for (int i = 0; i < 40; i++) {
                level.setBlock(new BlockPos(cx * 16 + i % 16, 90, cz * 16 + i / 16), Blocks.BEACON.defaultBlockState(), 2);
            }
            pb.blown = back;
            check(this.file().getLongArray("taken").orElse(new long[0]).length >= 4, "the file doesn't say what lay around");
            // what lay around comes back as well, as it was: with the same id
            ItemEntity again = new ItemEntity(level, cx * 16 + 8.5, 91, cz * 16 + 8.5, new ItemStack(Items.TOTEM_OF_UNDYING));
            again.setUUID(lay[0]);
            again.setNoGravity(true);
            level.addFreshEntity(again);
            return haul.count(Items.BEACON);
        });
        check(before == 0, "beacons from nowhere");
        this.t.waitFor("everything to be blown up", () -> pb.blown == Integer.MAX_VALUE);
        a.respawn();
        this.t.waitFor("SalvA to be at home", () -> this.p(a).isAlive() && this.g.on(this.p(a)) == this.g.home(this.civ(a)));
        System.out.println("SOLSTEST collecting a planet took " + (System.currentTimeMillis() - began) + " ms, " + this.t.fromServer(() -> haul.boxes().size()) + " boxes");
        this.t.onServer(() -> {
            check(haul.done && haul.count(Items.BEACON) == 0, "after a crash a chunk was counted twice");
            check(level.getEntity(lay[0]) == null, "after a crash the totem is in the boxes and on the ground");
            this.g.worldSaved(true);
            check(this.g.taken.isEmpty(), "it never forgets what lay around");
            check(haul.count(Items.GOLD_BLOCK) == 9 && haul.count(Items.GLASS) >= 1 && haul.count(Items.IRON_DOOR) == 1, "blocks they had put there: " + haul.count(Items.GOLD_BLOCK) + " gold blocks, " + haul.count(Items.IRON_DOOR) + " doors");
            check(haul.count(Items.NETHER_STAR) == 5 && haul.count(Items.DIAMOND_SWORD) == 1 && haul.count(Items.SHULKER_BOX) == 1, "what was in the chest isn't there");
            check(haul.count(Items.ELYTRA) == 1, "the elytra was counted " + haul.count(Items.ELYTRA) + " times");
            check(haul.count(Items.TOTEM_OF_UNDYING) == 1 && haul.count(Items.TURTLE_HELMET) == 1 && haul.count(Items.ARMOR_STAND) == 1, "what lay around isn't there");
            check(haul.things().stream().filter(s -> Gear.of(s) == Gear.DRILL).count() == 1, "the Drill Rig isn't there");
            for (String[] ore : new String[][] {{"iron_ore", "raw_iron"}, {"gold_ore", "raw_gold"}, {"diamond_ore", "diamond"}, {"coal_ore", "coal"}, {"emerald_ore", "emerald"}, {"ancient_debris", "ancient_debris"}}) {
                int n = haul.count(net.minecraft.core.registries.BuiltInRegistries.ITEM.getValue(net.minecraft.resources.Identifier.withDefaultNamespace(ore[1])));
                check(n == was.getOrDefault(ore[0], 0) && n > 0, "there was " + was.get(ore[0]) + " " + ore[0] + " but the boxes have " + n + " " + ore[1]);
            }
            int redstone = haul.count(Items.REDSTONE);
            check(redstone >= was.get("redstone_ore") * 4 && redstone <= was.get("redstone_ore") * 5, redstone + " redstone from " + was.get("redstone_ore") + " ore");
            check(haul.count(Items.COBBLESTONE) <= Haul.ROCK_EACH && haul.count(Items.COBBLESTONE) > 0, haul.count(Items.COBBLESTONE) + " cobblestone");
            check(haul.save(this.t.server.registryAccess()).sizeInBytes() < 60000, "a planet takes " + haul.save(this.t.server.registryAccess()).sizeInBytes() + " bytes in the save file");
        });
        // out of the hold, through the menu
        this.t.waitFor("SalvA to hear about it", () -> a.wasTold("Everything of worth from " + pb.name));
        a.command("galaxy salvage");
        this.t.waitFor("the hold to open", () -> this.p(a).containerMenu instanceof HoldMenu m && a.menu() == m.containerId);
        int stars = this.t.fromServer(() -> haul.count(Items.NETHER_STAR));
        int iron = this.t.fromServer(() -> haul.count(Items.RAW_IRON));
        int boxes = this.t.fromServer(() -> haul.boxes().size());
        a.clickMenu(0);
        this.t.waitFor("the first box", () -> haul.boxes().size() == boxes - 1);
        check(this.count(a, s -> s.has(DataComponents.CONTAINER)) == 1, "the box isn't in their inventory");
        check(this.file(a).contains("Salvage from") && this.file().getListOrEmpty("hauls").toString().length() > 0, "a crash now would lose the box");
        // no room: nothing happens, and nothing is lost
        this.t.onServer(() -> {
            for (int i = 0; i < 36; i++) {
                if (this.p(a).getInventory().getItem(i).isEmpty()) {
                    this.p(a).getInventory().setItem(i, new ItemStack(Items.STICK, 1));
                }
            }
        });
        sleep(700);
        a.clickMenu(0);
        a.clickMenu(HoldMenu.ALL);
        sleep(700);
        check(this.t.fromServer(() -> haul.boxes().size()) == boxes - 1, "a box was taken with a full inventory");
        this.t.waitFor("being told why", () -> a.wasTold("Your inventory is full"));
        // room for three
        this.t.onServer(() -> {
            for (int i = 20; i < 23; i++) {
                this.p(a).getInventory().setItem(i, ItemStack.EMPTY);
            }
        });
        a.clickMenu(HoldMenu.ALL);
        this.t.waitFor("three more", () -> haul.boxes().size() == boxes - 4);
        List<ItemStack> out = new ArrayList<>();
        for (int round = 0; round < 5 && this.t.fromServer(() -> this.g.hauls.contains(haul)); round++) {
            this.t.onServer(() -> {
                for (int i = 0; i < 36; i++) {
                    ItemStack s = this.p(a).getInventory().getItem(i);
                    if (!s.is(Items.STICK) && !s.isEmpty()) {
                        out.add(s.copy());
                    }
                    this.p(a).getInventory().setItem(i, ItemStack.EMPTY);
                }
            });
            sleep(300);
            a.clickMenu(HoldMenu.ALL);
            sleep(500);
        }
        this.t.onServer(() -> this.p(a).getInventory().forEach(s -> {
            if (!s.isEmpty()) {
                out.add(s.copy());
            }
        }));
        check(!this.t.fromServer(() -> this.g.hauls.contains(haul)), "the hold isn't empty after taking everything");
        check(out.size() == boxes, out.size() + " boxes came out of " + boxes);
        check(inBoxes(out, Items.RAW_IRON) == iron && inBoxes(out, Items.NETHER_STAR) == stars && inBoxes(out, Items.SHULKER_BOX) == 1 && inBoxes(out, Items.GOLD_BLOCK) == 9,
            "out of the boxes came " + inBoxes(out, Items.RAW_IRON) + " raw iron of " + iron);
        check(out.stream().allMatch(s -> !s.has(DataComponents.CONTAINER) || s.get(DataComponents.CONTAINER).nonEmptyItemCopyStream().allMatch(i -> i.getItem().canFitInsideContainerItems())), "a shulker box in a shulker box");
        b.respawn(); // (whoever logs out dead comes back to the lobby, and the next test needs them in here)
        this.t.waitFor("SalvB to be at home", () -> this.p(b).isAlive() && this.g.on(this.p(b)) == this.g.home(this.civ(b)));
        this.t.leave(a);
        this.t.leave(b);
    }

    /** 48 chests with enchanted and named things in them: how long the server is busy with it, and how often everything is written. */
    private void chests() throws Exception {
        TestClient a = this.join("SalvA");
        TestClient b = this.join("SalvB");
        Planet planet = this.home(b);
        this.t.onServer(() -> {
            ServerLevel level = this.g.level();
            var enchantments = this.t.server.registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.ENCHANTMENT);
            for (int i = 0; i < 48; i++) {
                BlockPos at = new BlockPos(planet.x() - 48 + i % 8 * 12, 110, planet.z() - 36 + i / 8 * 12);
                level.setBlockAndUpdate(at, Blocks.CHEST.defaultBlockState());
                Container chest = (Container) level.getBlockEntity(at);
                for (int slot = 0; slot < 27; slot++) {
                    ItemStack s = new ItemStack(Items.DIAMOND_SWORD);
                    s.enchant(enchantments.getOrThrow(net.minecraft.world.item.enchantment.Enchantments.SHARPNESS), 5);
                    s.enchant(enchantments.getOrThrow(net.minecraft.world.item.enchantment.Enchantments.UNBREAKING), 3);
                    s.set(DataComponents.CUSTOM_NAME, Component.literal("Sword " + i + "/" + slot));
                    chest.setItem(slot, s);
                }
            }
        });
        sleep(6000); // (so the ticks before it aren't counted)
        int saves = this.t.fromServer(() -> this.g.saves);
        this.t.onServer(() -> this.g.destroy(planet, a.uuid(), "SalvA"));
        long began = System.currentTimeMillis();
        long worst = 0;
        long sum = 0;
        int seen = 0;
        int last = this.t.fromServer(this.t.server::getTickCount);
        while (this.t.fromServer(() -> planet.blown) != Integer.MAX_VALUE) {
            check(System.currentTimeMillis() - began < 120000, "it takes for ever");
            sleep(1000);
            int now = this.t.fromServer(this.t.server::getTickCount);
            long[] times = this.t.fromServer(() -> this.t.server.getTickTimesNanos().clone());
            for (int i = last; i < now && now - i < 100; i++) {
                worst = Math.max(worst, times[i % 100]);
                sum += times[i % 100];
                seen++;
            }
            last = now;
        }
        int wrote = this.t.fromServer(() -> this.g.saves) - saves;
        long took = System.currentTimeMillis() - began;
        long one = this.t.fromServer(() -> {
            long from = System.nanoTime();
            for (int i = 0; i < 10; i++) {
                this.g.save(true);
            }
            return (System.nanoTime() - from) / 10;
        });
        int chunks = (planet.blownAround() * 2 + 1) * (planet.blownAround() * 2 + 1);
        System.out.println("SOLSTEST chests: " + chunks + " chunks in " + took + " ms, written " + wrote + " times, " + one / 1000 + " us each with a full hold; a tick took " + sum / Math.max(1, seen) / 1000 + " us, at most " + worst / 1000);
        this.t.onServer(() -> {
            Haul haul = this.g.haulOf(planet);
            check(haul.count(Items.DIAMOND_SWORD) > 500, "only " + haul.count(Items.DIAMOND_SWORD) + " swords were collected");
            this.g.hauls.clear();
        });
        check(wrote < chunks / 2, "everything was written " + wrote + " times for " + chunks + " chunks");
        b.respawn();
        this.t.waitFor("SalvB to be at home", () -> this.p(b).isAlive() && this.g.on(this.p(b)) == this.g.home(this.civ(b))); // (see `collected`)
        this.t.leave(a);
        this.t.leave(b);
    }

    /** Like after a restart with everyone in space: nobody and nothing is loaded in the planets' world. */
    private void nobodyThere() throws Exception {
        TestClient a = this.join("SalvA");
        TestClient b = this.join("SalvB");
        Planet planet = this.home(b);
        ServerLevel level = this.g.level();
        this.t.onServer(() -> {
            this.g.destroy(planet, a.uuid(), "SalvA");
            this.g.blowAgain = Integer.MAX_VALUE; // it waits until the world is empty
        });
        this.t.waitFor("SalvB to die with it", () -> this.p(b).isDeadOrDying());
        b.respawn();
        this.t.waitFor("SalvB to be back", () -> this.p(b).isAlive());
        this.t.leave(a);
        this.t.leave(b);
        this.t.waitFor("the planets' world to be empty", () -> level.players().isEmpty() && level.getChunkSource().getLoadedChunksCount() == 0);
        sleep(1000);
        int from = this.t.fromServer(() -> {
            this.g.blowAgain = 0;
            return planet.blown;
        });
        sleep(15000);
        int now = this.t.fromServer(() -> planet.blown);
        check(now > from, "nothing is collected while nobody is on a planet: " + from + " chunks, and 15 seconds later still " + now);
        this.t.waitFor("all of it", () -> planet.blown == Integer.MAX_VALUE);
        this.t.onServer(() -> {
            check(this.g.haulOf(planet).done, "it isn't done");
            this.g.hauls.clear();
        });
    }

    /** One planet gives only so much, and rock makes room for what's better. */
    private void bounded() {
        this.t.onServer(() -> {
            var registries = this.t.server.registryAccess();
            Haul h = new Haul(1, java.util.UUID.randomUUID(), -1, 1, "Full");
            for (Item rock : List.of(Items.COBBLESTONE, Items.DIRT, Items.SAND, Items.GRAVEL, Items.TUFF)) {
                h.add(new ItemStack(rock, 64), registries);
                for (int i = 0; i < 100; i++) {
                    h.add(new ItemStack(rock, 64), registries);
                }
                check(h.count(rock) <= Haul.ROCK_EACH, h.count(rock) + " " + rock);
            }
            check(h.boxes().size() == 1, "rock takes " + h.boxes().size() + " boxes");
            int took = 0;
            for (int i = 0; i < 3000; i++) {
                ItemStack s = new ItemStack(Items.DIAMOND_SWORD);
                s.set(DataComponents.CUSTOM_NAME, Component.literal("Sword " + i));
                h.add(s, registries);
            }
            took = h.count(Items.DIAMOND_SWORD);
            check(h.boxes().size() == Haul.MOST_BOXES && took == Haul.MOST_BOXES * Haul.BOX && h.count(Items.DIRT) == 0 && h.full, took + " swords in " + h.boxes().size() + " boxes, " + h.count(Items.DIRT) + " dirt");
            Haul read = Haul.load(h.save(registries), registries);
            check(read.things().size() == h.things().size() && read.count(Items.DIAMOND_SWORD) == took, "a full hold isn't saved right");
            while (!read.isEmpty()) {
                List<Haul.Box> boxes = read.boxes();
                read.take(boxes.get(boxes.size() / 2));
                check(read.boxes().size() == boxes.size() - 1, "taking one of " + boxes.size() + " boxes left " + read.boxes().size());
            }
            check(SubServers.names().contains(NAME), "");
        });
    }
}
