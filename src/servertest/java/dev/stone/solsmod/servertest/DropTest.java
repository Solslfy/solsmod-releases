package dev.stone.solsmod.servertest;

import static dev.stone.solsmod.servertest.ServerTests.check;
import static dev.stone.solsmod.servertest.ServerTests.sleep;

import dev.stone.solsmod.sub.SubServers;
import java.util.Map;
import java.util.function.Function;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;

/** A dropped item leaves the hand, lies on the ground and is seen by the dropper and the player next to them. */
final class DropTest {
    private static final String MAIN = "minecraft:overworld";
    private static final String SUB = "solsmod:sub_droptest";

    static void register(Map<String, ServerTests.Test> tests) {
        tests.put("drop in the main world", t -> {
            Pair p = new Pair(t);
            p.standIn(MAIN);
            p.everyWay();
        });
        tests.put("drop in a sub server, its nether and the lobby", t -> {
            Pair p = new Pair(t);
            p.goToSub();
            p.standIn(SUB);
            p.everyWay();
            p.standIn(SUB + "_nether");
            p.drop("Q", c -> c.pressDrop(false));
            p.goToLobby();
            p.standIn(MAIN);
            p.everyWay();
        });
        tests.put("drop after switching servers with another slot selected", t -> {
            Pair p = new Pair(t);
            p.goToSub();
            p.a.selectSlot(4);
            p.goToLobby();
            p.a.selectSlot(2);
            p.goToSub();
            p.standIn(SUB);
            p.sameSlot();
            p.drop("Q", c -> c.pressDrop(false));
            p.goToLobby();
            p.standIn(MAIN);
            p.sameSlot();
            p.drop("Q", c -> c.pressDrop(false));
        });
        tests.put("drop after dying in a sub server", t -> {
            Pair p = new Pair(t);
            p.goToSub();
            p.a.selectSlot(6);
            t.command("kill DropA");
            t.waitFor("DropA to die", () -> t.player(p.a).isDeadOrDying());
            p.a.respawn();
            t.waitFor("DropA to respawn", () -> t.player(p.a).isAlive());
            p.standIn(SUB);
            p.sameSlot();
            p.drop("Q", c -> c.pressDrop(false));
        });
        tests.put("drop after leaving in a sub server and joining again", t -> {
            Pair p = new Pair(t);
            p.goToSub();
            p.a.selectSlot(5);
            sleep(300);
            t.leave(p.a);
            p.a = t.join("DropA");
            sleep(1000);
            p.sameSlot();
            p.goToSub();
            p.standIn(SUB);
            p.sameSlot();
            p.drop("Q", c -> c.pressDrop(false));
        });
    }

    /** The player who drops and the one next to them. */
    private static final class Pair {
        final ServerTests t;
        TestClient a;
        final TestClient b;

        Pair(ServerTests t) {
            this.t = t;
            if (!t.fromServer(() -> SubServers.names().contains("droptest"))) {
                t.command("solsmod-sub create droptest flat");
                t.waitFor("the sub server", () -> SubServers.names().contains("droptest"));
            }
            this.a = t.join("DropA");
            this.b = t.join("DropB");
        }

        void goToSub() {
            for (TestClient c : new TestClient[]{this.a, this.b}) {
                sleep(300);
                this.t.onServer(() -> SubServers.join(this.t.player(c), "droptest"));
            }
            sleep(1000);
        }

        void goToLobby() {
            for (TestClient c : new TestClient[]{this.a, this.b}) {
                sleep(300);
                this.t.onServer(() -> SubServers.toLobby(this.t.player(c)));
            }
            sleep(1000);
        }

        void standIn(String dim) {
            String in = "execute in " + dim + " run ";
            this.t.command(in + "forceload add -6 -6 6 6");
            if (dim.endsWith("_nether")) {
                // walls: with lava next to it, the open room filled up and killed whoever came back to it in the next test
                this.t.command(in + "fill -7 99 -7 7 105 7 minecraft:glass");
            }
            this.t.command(in + "fill -6 99 -6 6 99 6 minecraft:stone");
            this.t.command(in + "fill -6 100 -6 6 104 6 minecraft:air");
            this.t.command(in + "tp DropA 0.5 100 0.5 90 0");
            this.t.command(in + "tp DropB 3.5 100 0.5");
            // until then the game itself holds back everything in the chunk; on a busy machine that takes a while
            for (TestClient c : new TestClient[]{this.a, this.b}) {
                this.t.waitFor("the chunks around " + c.name, () -> {
                    ServerPlayer p = this.t.player(c);
                    var map = p.level().getChunkSource().chunkMap;
                    return p.connection.hasClientLoaded() && p.level().isPositionEntityTicking(p.blockPosition())
                        && map.isChunkTracked(p, 0, 0) && map.isChunkTracked(p, -1, 0) && map.isChunkTracked(p, 0, -1) && map.isChunkTracked(p, -1, -1);
                });
            }
            sleep(1000);
            this.t.command(in + "kill @e[type=item]"); // whatever an earlier test or a death left behind
            sleep(1000);
            String at = this.t.fromServer(() -> this.t.player(this.a).level().dimension().identifier().toString());
            check(at.equals(dim), "DropA should be in " + dim + " but is in " + at);
        }

        void sameSlot() {
            int server = this.t.fromServer(() -> this.t.player(this.a).getInventory().getSelectedSlot());
            check(server == this.a.slot(), "the player sees hotbar slot " + this.a.slot() + " selected but the server uses slot " + server);
        }

        void everyWay() {
            mode(GameType.SURVIVAL);
            drop("Q", c -> c.pressDrop(false));
            drop("ctrl+Q", c -> c.pressDrop(true));
            drop("Q in the inventory", TestClient::dropFromInventory);
            mode(GameType.CREATIVE);
            drop("Q in creative", c -> c.pressDrop(false));
            drop("dragged out of the creative inventory", TestClient::tossFromCreative);
            mode(GameType.SURVIVAL);
        }

        /** Where the server has the items, and whether it sent this player the chunk they're in. */
        String onServer(TestClient c) {
            return this.t.fromServer(() -> {
                ServerPlayer p = this.t.player(c);
                StringBuilder sb = new StringBuilder("on the server: " + c.name + " at " + p.position());
                for (ItemEntity e : p.level().getEntitiesOfClass(ItemEntity.class, p.getBoundingBox().inflate(64))) {
                    sb.append(", ").append(e.getItem()).append(" at ").append(e.position()).append(
                        p.level().getChunkSource().chunkMap.isChunkTracked(p, e.chunkPosition().x(), e.chunkPosition().z()) ? "" : " in a chunk the player doesn't have yet");
                }
                return sb.toString();
            });
        }

        void mode(GameType mode) {
            this.t.onServer(() -> this.t.player(this.a).setGameMode(mode));
        }

        /** Puts diamonds in the slot the player sees selected, then drops them the given way. */
        void drop(String how, Function<TestClient, ItemStack> way) {
            this.t.onServer(() -> {
                ServerPlayer p = this.t.player(this.a);
                p.getInventory().clearContent();
                p.getInventory().setItem(this.a.slot(), new ItemStack(Items.DIAMOND, 5));
            });
            this.t.waitFor("the diamonds to show up in DropA's hand", () -> this.a.held().getCount() == 5);
            int had = this.a.seesDropped(new ItemStack(Items.DIAMOND));
            check(had == 0, "there were already " + had + " diamonds on the ground");

            ItemStack dropped = way.apply(this.a);
            // 5 seconds of the server's own time: a machine that's busy with something else isn't a lost item
            int until = this.t.fromServer(this.t.server::getTickCount) + 100;
            while ((this.a.seesDropped(dropped) == 0 || this.b.seesDropped(dropped) == 0) && this.t.fromServer(this.t.server::getTickCount) < until) {
                sleep(100);
            }
            String where = how + " in " + this.t.fromServer(() -> this.t.player(this.a).level().dimension().identifier().toString()) + ": ";
            int left = this.t.fromServer(() -> this.t.player(this.a).getInventory().countItem(Items.DIAMOND));
            check(left == 5 - dropped.getCount(), where + "dropped " + dropped + " but the server still has " + left + " of 5 in the inventory");
            for (TestClient c : new TestClient[]{this.a, this.b}) {
                check(c.seesDropped(dropped) == dropped.getCount(), where + c.name + " sees " + c.seesDropped(dropped) + " of the dropped " + dropped
                    + " (" + onServer(c) + ")");
            }
            this.t.command("execute as DropA at @s run kill @e[type=item,distance=..16]");
            this.t.waitFor("the dropped item to go", () -> this.a.seesDropped(dropped) + this.b.seesDropped(dropped) == 0);
        }
    }

    private DropTest() {
    }
}
