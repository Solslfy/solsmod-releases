package dev.stone.solsmod.servertest;

import static dev.stone.solsmod.servertest.CommandNamesTest.does;
import static dev.stone.solsmod.servertest.CommandNamesTest.says;
import static dev.stone.solsmod.servertest.ServerTests.check;

import dev.stone.solsmod.sub.SubServers;
import dev.stone.solsmod.sub.Vanish;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.SleepStatus;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.animal.wolf.Wolf;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.monster.warden.Warden;
import net.minecraft.world.entity.monster.zombie.Zombie;
import net.minecraft.world.entity.projectile.arrow.ThrownTrident;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.MapItem;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.PressurePlateBlock;
import net.minecraft.world.level.block.SculkSensorBlock;
import net.minecraft.world.phys.Vec3;

/** /vanish: other players' games are never told about a vanished player, whatever they or the server do. */
final class VanishTest {
    static void register(Map<String, ServerTests.Test> tests) {
        tests.put("vanish: gone for everyone else", t -> {
            TestClient ghost = t.join("GhostOp");
            TestClient plain = t.join("PlainEyes");
            t.command("op GhostOp");
            t.safe(ghost);
            t.safe(plain);
            UUID id = ghost.uuid();
            sees(t, plain, ghost, "before");
            says(plain, "vanish", "Unknown or incomplete command");
            says(ghost, "vanish list", "Nobody online is vanished");

            says(ghost, "vanish", "You're vanished");
            gone(t, plain, ghost, "after vanishing");
            t.waitFor("the leave message", () -> plain.wasTold("GhostOp left the game"));
            check(!ghost.wasTold("GhostOp left the game"), "they were told they left themselves");
            t.waitFor("their own tab list to say so", () -> ghost.tab(id) != null && ghost.tab(id).endsWith("GhostOp (vanished)"));
            says(ghost, "vanish list", "Vanished players: GhostOp");

            // nothing that updates the tab list brings them back
            t.command("gamemode survival GhostOp");
            t.command("solsmod-rank GhostOp owner");
            ServerTests.sleep(1500);
            t.command("solsmod-rank GhostOp none");
            says(ghost, "disguise Spooky", "You now show as Spooky");
            says(ghost, "undisguise", "You show as yourself again");
            gone(t, plain, ghost, "after a new game mode, rank and disguise");

            // commands
            says(plain, "list", "There are 1 of a max of");
            check(plain.chat().stream().noneMatch(m -> m.getString().contains("max of") && m.getString().contains("Ghost")), "/list names them");
            says(plain, "msg GhostOp hi", "No player was found");
            says(plain, "tpa GhostOp", "GhostOp isn't online");
            does(t, ghost, "effect give GhostOp speed 1", () -> t.player(ghost).hasEffect(net.minecraft.world.effect.MobEffects.SPEED));
            t.command("give GhostOp stick 1");
            t.waitFor("the console to find them", () -> t.player(ghost).getInventory().countItem(Items.STICK) == 1);
            t.onServer(() -> t.server.invalidateStatus());
            t.waitFor("the server list to leave them out", () -> t.server.getStatus().players().orElseThrow().online() == 1
                && t.server.getStatus().players().orElseThrow().sample().stream().noneMatch(p -> p.name().equals("GhostOp")));

            // chat would give them away, /msg reaches the one it's for
            ghost.say("can anyone see this");
            t.waitFor("the warning", () -> ghost.wasTold("Not sent: you're vanished"));
            ghost.command("me waves around");
            does(t, ghost, "msg PlainEyes boo", () -> plain.wasTold("boo"));
            check(!plain.wasTold("can anyone see this") && !plain.wasTold("waves around"), "their chat was sent");
            check(plain.disconnected() == null, "a vanished player's message kicked someone");

            // someone new, and dying
            TestClient late = t.join("LateEyes");
            t.safe(late);
            gone(t, late, ghost, "for someone who joins later");
            check(late.tab(plain.uuid()) != null, "the tab list lost someone who isn't vanished");
            t.leave(late);
            // a team that hides deaths from others has its own way of telling, and its own chat
            t.command("team add vanishers");
            t.command("team join vanishers GhostOp");
            t.command("team join vanishers PlainEyes");
            t.command("team modify vanishers deathMessageVisibility hideForOtherTeams");
            long warned = count(ghost, "Not sent: you're vanished");
            ghost.command("teammsg psst");
            t.waitFor("the team chat warning", () -> count(ghost, "Not sent: you're vanished") == warned + 1);
            check(!plain.wasTold("psst"), "their team chat was sent");
            t.command("kill GhostOp");
            t.waitFor("them to die", () -> t.player(ghost).isDeadOrDying());
            t.waitFor("them to hear it", () -> ghost.wasTold("GhostOp"));
            ghost.respawn();
            t.waitFor("them to respawn", () -> !t.player(ghost).isDeadOrDying());
            gone(t, plain, ghost, "after dying");
            check(plain.chat().stream().noneMatch(m -> m.getString().contains("GhostOp") && !m.getString().contains("left the game")
                && !m.getString().contains("joined the game") && !m.getString().contains("isn't online")),
                "others were told about them: " + plain.chat());

            t.command("team remove vanishers");

            // what a restart reads back
            var load = Vanish.class.getDeclaredMethod("load");
            load.setAccessible(true);
            load.invoke(null);
            check(t.fromServer(() -> Vanish.is(t.player(ghost)) && !Vanish.is(t.player(plain))), "who's vanished wasn't saved");

            // leaving and coming back
            long left = count(plain, "GhostOp left the game");
            long joined = count(plain, "GhostOp joined the game");
            t.leave(ghost);
            TestClient again = t.join("GhostOp");
            t.waitFor("the reminder", () -> again.wasTold("You're still vanished"));
            t.safe(again);
            gone(t, plain, again, "after rejoining");
            check(count(plain, "GhostOp left the game") == left && count(plain, "GhostOp joined the game") == joined, "rejoining was announced");

            says(again, "vanish", "Everyone can see you again");
            sees(t, plain, again, "after coming back");
            t.waitFor("the join message", () -> count(plain, "GhostOp joined the game") == joined + 1);
            t.waitFor("their own tab list to be normal", () -> !again.tab(id).contains("vanished"));
            does(t, plain, "msg GhostOp hello", () -> again.wasTold("hello"));

            // whoever may not vanish any more shows up again
            says(again, "vanish", "You're vanished");
            gone(t, plain, again, "vanished again");
            t.command("deop GhostOp");
            t.waitFor("them to be told", () -> again.wasTold("You can't use /vanish any more"));
            sees(t, plain, again, "no longer an op");
        });

        tests.put("vanish: in a sub server", t -> {
            TestClient ghost = t.join("SubGhost");
            TestClient plain = t.join("SubEyes");
            t.command("op SubGhost");
            t.command("solsmod-sub create vanishtest flat");
            t.waitFor("the sub server", () -> SubServers.names().contains("vanishtest"));
            says(plain, "solsmod-sub join vanishtest", "Joined vanishtest");
            says(ghost, "solsmod-sub join vanishtest", "Joined vanishtest");
            t.onServer(() -> t.player(ghost).setGameMode(GameType.SURVIVAL));
            t.safe(plain);
            ServerLevel level = t.fromServer(() -> t.player(plain).level());
            t.waitFor("them to be together", () -> t.player(ghost).level() == level && t.player(ghost).onGround());
            sees(t, plain, ghost, "before");
            BlockPos ground = t.fromServer(() -> t.player(plain).blockPosition().below());
            // away from the watcher, so what's heard there comes from the vanished one
            BlockPos at = ground.offset(6, 1, 0);
            Vec3 spot = Vec3.atBottomCenterOf(at);
            t.command("execute as SubGhost at @s run tp @s " + spot.x + " " + spot.y + " " + spot.z);
            t.waitFor("the locator bar", () -> plain.seesOnLocatorBar(ghost.uuid()));

            // what others get to see and hear without vanish, to know that the checks below would notice
            BlockPos chest = at.east(2);
            t.onServer(() -> level.setBlockAndUpdate(chest, Blocks.CHEST.defaultBlockState()));
            ServerTests.sleep(500);
            open(t, ghost, chest);
            t.waitFor("the chest to open", () -> plain.sawMove(chest));
            t.onServer(() -> t.player(ghost).closeContainer());
            t.onServer(() -> t.player(ghost).makeSound(net.minecraft.sounds.SoundEvents.PLAYER_BURP));
            t.waitFor("the burp", () -> heard(plain, spot));

            says(ghost, "vanish", "You're vanished");
            gone(t, plain, ghost, "after vanishing");
            t.waitFor("the locator bar to forget them", () -> !plain.seesOnLocatorBar(ghost.uuid()));
            ServerTests.sleep(500);
            plain.sounds().clear();
            // a block's own sound right where they stand is still the block's
            t.onServer(() -> level.playSound(null, at, net.minecraft.sounds.SoundEvents.NOTE_BLOCK_HARP.value(), net.minecraft.sounds.SoundSource.RECORDS, 1.0F, 1.0F));
            t.waitFor("the note block", () -> heard(plain, spot));
            plain.sounds().clear();

            BlockPos barrel = at.east(1).south(2);
            BlockPos box = at.east(1).north(2);
            BlockPos plate = at.south(3);
            t.onServer(() -> {
                level.setBlockAndUpdate(box, Blocks.SHULKER_BOX.defaultBlockState());
                level.setBlockAndUpdate(barrel, Blocks.BARREL.defaultBlockState());
                level.setBlockAndUpdate(plate, Blocks.STONE_PRESSURE_PLATE.defaultBlockState());
            });
            open(t, ghost, box);
            ServerTests.sleep(500);
            check(!plain.sawMove(box), "a shulker box opened for others");
            t.onServer(() -> t.player(ghost).closeContainer());
            open(t, ghost, barrel);
            ServerTests.sleep(700);
            check(t.fromServer(() -> !level.getBlockState(barrel).getValue(net.minecraft.world.level.block.BarrelBlock.OPEN)), "a barrel opened for others");
            t.onServer(() -> {
                t.player(ghost).closeContainer();
                ServerPlayer p = t.player(ghost);
                p.makeSound(net.minecraft.sounds.SoundEvents.PLAYER_BURP);
                level.playSound(null, p.getX(), p.getY(), p.getZ(), net.minecraft.sounds.SoundEvents.PLAYER_ATTACK_SWEEP, p.getSoundSource(), 1.0F, 1.0F);
                level.playSound(null, p, net.minecraft.sounds.SoundEvents.PLAYER_ATTACK_SWEEP, p.getSoundSource(), 1.0F, 1.0F);
                level.playSound(null, p.blockPosition(), net.minecraft.sounds.SoundEvents.PLAYER_ATTACK_SWEEP, p.getSoundSource(), 1.0F, 1.0F);
                level.playSound(null, p.getX(), p.getEyeY(), p.getZ(), net.minecraft.sounds.SoundEvents.PLAYER_ATTACK_SWEEP, p.getSoundSource(), 1.0F, 1.0F);
            });

            // the night, maps two players hold a copy of, and what nothing here uses: it still has to load
            check(t.fromServer(() -> {
                SleepStatus night = new SleepStatus();
                night.update(List.of(t.player(ghost), t.player(plain)));
                return night.sleepersNeeded(100);
            }) == 1, "the night waits for them");
            check(t.fromServer(() -> {
                ItemStack map = MapItem.create(level, at.getX(), at.getZ(), (byte)0, true, false);
                t.player(ghost).getInventory().add(map.copy());
                t.player(plain).getInventory().add(map.copy());
                var data = MapItem.getSavedData(map, level);
                data.tickCarriedBy(t.player(ghost), map, null);
                data.tickCarriedBy(t.player(plain), map, null);
                int dots = 0;
                for (var dot : data.getDecorations()) {
                    dots++;
                }
                return dots;
            }) == 1, "others' maps show them");
            for (String unused : List.of("server.rcon.thread.QueryThreadGs4", "world.level.BaseSpawner", "world.level.block.entity.trialspawner.TrialSpawnerStateData",
                "world.level.block.entity.vault.VaultSharedData", "world.item.enchantment.effects.SpawnParticlesEffect", "world.level.levelgen.PhantomSpawner")) {
                Class.forName("net.minecraft." + unused);
            }

            // mobs, arrows, pressure plates, items and building
            Zombie zombie = t.fromServer(() -> {
                Zombie z = new Zombie(EntityTypes.ZOMBIE, level);
                z.setNoAi(true);
                z.snapTo(spot.x - 3, spot.y, spot.z);
                level.addFreshEntity(z);
                return z;
            });
            check(t.fromServer(() -> !zombie.canAttack(t.player(ghost)) && !t.player(ghost).canBeHitByProjectile() && !t.player(ghost).isPushable()),
                "a zombie, an arrow or a push still finds them");
            // hitting something shows particles, and killing it says who did
            t.onServer(() -> t.player(ghost).setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, new ItemStack(Items.DIAMOND_SWORD)));
            ServerTests.sleep(1500);
            plain.particles().clear();
            ghost.particles().clear();
            t.onServer(() -> t.player(ghost).attack(zombie));
            t.waitFor("them to see their own hit", () -> !ghost.particles().isEmpty());
            ServerTests.sleep(300);
            check(plain.particles().isEmpty(), "others saw particles of their hit: " + plain.particles());
            check(t.fromServer(() -> zombie.getHealth() < zombie.getMaxHealth()), "the hit did nothing");
            String died = t.fromServer(() -> zombie.getCombatTracker().getDeathMessage().getString());
            check(died.equals("Zombie died"), "a death message names them: " + died);
            t.onServer(zombie::discard);

            // experience, pets, wardens and sculk
            ExperienceOrb orb = t.fromServer(() -> {
                ExperienceOrb o = new ExperienceOrb(level, spot.x + 3.5, spot.y, spot.z - 3.5, 1);
                o.setDeltaMovement(Vec3.ZERO);
                level.addFreshEntity(o);
                return o;
            });
            Vec3 lay = t.fromServer(orb::position);
            ServerTests.sleep(1500);
            check(t.fromServer(() -> orb.position().distanceTo(lay) < 0.5), "an experience orb flew to them");
            t.onServer(orb::discard);
            check(t.fromServer(() -> {
                Wolf wolf = new Wolf(EntityTypes.WOLF, level);
                wolf.tame(t.player(ghost));
                return wolf.getOwner() == t.player(ghost) && wolf.unableToMoveToOwner() && !new Warden(EntityTypes.WARDEN, level).canTargetEntity(t.player(ghost));
            }), "a pet follows them or a warden is after them");
            BlockPos sculk = at.south(5);
            t.onServer(() -> level.setBlockAndUpdate(sculk, Blocks.SCULK_SENSOR.defaultBlockState()));
            step(t, level, sculk, ghost);
            ServerTests.sleep(700);
            check(t.fromServer(() -> SculkSensorBlock.canActivate(level.getBlockState(sculk))), "a sculk sensor felt them");
            step(t, level, sculk, plain);
            t.waitFor("it to feel someone else", () -> !SculkSensorBlock.canActivate(level.getBlockState(sculk)));
            t.onServer(() -> level.removeBlock(sculk, false));
            float health = t.fromServer(() -> t.player(ghost).getHealth());
            t.command("damage SubGhost 4");
            check(t.fromServer(() -> t.player(ghost).getHealth()) == health, "they were hurt");
            t.onServer(() -> {
                ItemEntity item = new ItemEntity(level, spot.x, spot.y, spot.z, new ItemStack(Items.DIAMOND));
                item.setNoPickUpDelay();
                level.addFreshEntity(item);
            });
            ghost.walk(Vec3.atBottomCenterOf(plate));
            ServerTests.sleep(1000);
            check(t.fromServer(() -> t.player(ghost).blockPosition().equals(plate)), "they should stand on the pressure plate");
            check(t.fromServer(() -> !level.getBlockState(plate).getValue(PressurePlateBlock.POWERED)), "a pressure plate noticed them");
            check(t.fromServer(() -> t.player(ghost).getInventory().countItem(Items.DIAMOND)) == 0, "they picked something up");
            check(!heard(plain, spot) && !heard(plain, t.fromServer(() -> t.player(ghost).position())), "others heard them: " + plain.sounds());
            check(t.fromServer(() -> level.isUnobstructed(null, net.minecraft.world.phys.shapes.Shapes.block().move(t.player(ghost).position().subtract(0.5, 0, 0.5)))),
                "others can't build where they stand");
            gone(t, plain, ghost, "after doing all that");

            // a returning trident still lands in their hand, or it would hang there for all to see
            ThrownTrident trident = t.fromServer(() -> {
                ThrownTrident thrown = new ThrownTrident(level, t.player(ghost), new ItemStack(Items.TRIDENT));
                thrown.setNoPhysics(true);
                level.addFreshEntity(thrown);
                return thrown;
            });
            t.waitFor("their trident", () -> {
                trident.setPos(t.player(ghost).position());
                trident.setDeltaMovement(Vec3.ZERO);
                return t.player(ghost).getInventory().countItem(Items.TRIDENT) == 1;
            });

            // another world and back
            says(ghost, "lobby", "Back in the lobby");
            says(ghost, "solsmod-sub join vanishtest", "Joined vanishtest");
            t.waitFor("them to be back", () -> t.player(ghost).level() == level);
            gone(t, plain, ghost, "after going to the lobby and back");
            check(!plain.seesOnLocatorBar(ghost.uuid()), "the locator bar shows them");

            says(ghost, "vanish", "Everyone can see you again");
            sees(t, plain, ghost, "after coming back");
            t.waitFor("the locator bar", () -> plain.seesOnLocatorBar(ghost.uuid()));
            check(t.fromServer(() -> t.player(ghost).canBeHitByProjectile() && t.player(ghost).blocksBuilding), "they're still not really there");
            t.waitFor("the diamond", () -> {
                level.getEntitiesOfClass(ItemEntity.class, t.player(ghost).getBoundingBox().inflate(8)).forEach(i -> i.setPos(t.player(ghost).position()));
                return t.player(ghost).getInventory().countItem(Items.DIAMOND) == 1;
            });
            t.command("deop SubGhost");
            says(plain, "lobby", "Back in the lobby");
            says(ghost, "lobby", "Back in the lobby");
            t.command("solsmod-sub delete vanishtest");
        });
    }

    private static void step(ServerTests t, ServerLevel level, BlockPos pos, TestClient by) {
        t.onServer(() -> level.getBlockState(pos).getBlock().stepOn(level, pos, level.getBlockState(pos), t.player(by)));
    }

    private static void open(ServerTests t, TestClient c, BlockPos pos) {
        c.useOn(pos, false);
        t.waitFor("it to open for them", () -> t.player(c).containerMenu != t.player(c).inventoryMenu);
    }

    private static boolean heard(TestClient c, Vec3 where) {
        return c.sounds().stream().anyMatch(s -> s.distanceTo(where) < 1.8);
    }

    private static long count(TestClient c, String text) {
        return c.chat().stream().filter(m -> m.getString().contains(text)).count();
    }

    private static void sees(ServerTests t, TestClient c, TestClient other, String when) {
        t.waitFor(c.name + " to see " + other.name + " " + when, () -> c.tab(other.uuid()) != null && c.sees(t.player(other).getId()));
    }

    /** Gone, and still gone a moment later. */
    private static void gone(ServerTests t, TestClient c, TestClient other, String when) {
        t.waitFor(c.name + " to not see " + other.name + " " + when, () -> c.tab(other.uuid()) == null && !c.sees(t.player(other).getId()));
        for (int i = 0; i < 15; i++) {
            ServerTests.sleep(100);
            check(c.tab(other.uuid()) == null, other.name + " is in the tab list " + when);
            check(!c.sees(t.fromServer(() -> t.player(other).getId())), other.name + " is seen " + when);
        }
    }

    private VanishTest() {
    }
}
