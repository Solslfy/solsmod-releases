package dev.stone.solsmod.servertest;

import static dev.stone.solsmod.servertest.ServerTests.check;
import static dev.stone.solsmod.servertest.ServerTests.sleep;

import dev.stone.solsmod.pearl.PearlDrop;
import dev.stone.solsmod.sub.SubServers;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.decoration.Mannequin;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap.Types;
import net.minecraft.world.phys.Vec3;

/** npc-behavior chungie: the NPCs surround a player with room between them and hit them, on Peaceful too. */
final class ChungieTest {
    private static final Map<UUID, Integer> HITS = new ConcurrentHashMap<>();

    static void register(Map<String, ServerTests.Test> tests) {
        ServerLivingEntityEvents.AFTER_DAMAGE.register((e, source, base, taken, blocked) -> {
            if (e instanceof ServerPlayer && source.getEntity() instanceof Mannequin && taken > 0.0F) {
                HITS.merge(e.getUUID(), 1, Integer::sum);
            }
        });
        // all at once, each far from the others
        tests.put("chungie: NPCs spread out around a player and hit them", t -> {
            sub(t, "peaceful");
            List<Hunt> hunts = new ArrayList<>();
            try {
                hunts.add(new Hunt(t, "ChungieOne", 0, 1, 10));
                hunts.add(new Hunt(t, "ChungieFew", 1, 20, 10));
                hunts.add(new Hunt(t, "ChungieMany", 2, 100, 10));
                hunts.add(new Hunt(t, "ChungieFar", 3, 20, 29));
                Hunt pillar = new Hunt(t, "ChungiePillar", 4, 20, 10);
                pillar.up = 2;
                Hunt corner = new Hunt(t, "ChungieCorner", 5, 20, 10);
                Hunt hall = new Hunt(t, "ChungieHall", 6, 20, 10);
                Hunt runner = new Hunt(t, "ChungieRunner", 7, 20, 6);
                Hunt creative = new Hunt(t, "ChungieMaker", 8, 20, 10);
                // more of them stuck under the bridge than fit around the player: the three on it still hit
                Hunt bridge = new Hunt(t, "ChungieBridge", 9, 20, 1);
                bridge.up = 6;
                bridge.onTop = 3;
                Hunt island = new Hunt(t, "ChungieIsland", 11, 20, 2);
                island.up = 8;
                island.onTop = 20;
                Hunt slope = new Hunt(t, "ChungieSlope", 12, 30, 12);
                slope.up = 1;
                hunts.addAll(List.of(pillar, corner, hall, runner, bridge, island, slope, creative));
                t.onServer(() -> {
                    pillar.blocks(0, 0, 0, 0, 1, 0);
                    corner.blocks(-1, 0, -1, 3, 2, -1);
                    corner.blocks(-1, 0, -1, -1, 2, 3);
                    hall.blocks(-1, 0, -4, -1, 2, 14);
                    hall.blocks(1, 0, -4, 1, 2, 14);
                    bridge.blocks(-1, 5, -8, 1, 5, 8);
                    island.blocks(-3, 7, -3, 3, 7, 3);
                    for (int i = 0; i < 12; i++) {
                        slope.blocks(-14, 0, -i - 1, 14, i / 2, -i - 1); // a block up every two, behind them
                    }
                    slope.blocks(-14, 0, 0, 14, 0, 1);
                });
                hunts.forEach(Hunt::start);
                t.onServer(() -> t.player(creative.c).setGameMode(GameType.CREATIVE));
                runner.c.walk(runner.c.position().add(0, 0, -16));
                t.waitFor("the NPCs to have had 10 seconds", () -> hunts.getLast().npcs.getFirst().tickCount >= 200);
                StringBuilder all = new StringBuilder();
                hunts.forEach(h -> all.append("\n  ").append(h.look()));
                System.out.println("CHUNGIE" + all);
                for (Hunt h : hunts) {
                    check(h == creative ? h.hits() == 0 : h.hits() >= 3, h.c.name + " was hit " + h.hits() + " times:" + all);
                }
                int fell = t.fromServer(() -> (int)island.npcs.stream().filter(m -> m.getY() < island.at.getY() + 6).count());
                check(fell == 0, fell + " NPCs were pushed off the island:" + all);
                check(slope.touching() <= 3, "the NPCs stand in each other on the slope:" + all);
                check(t.fromServer(() -> runner.level.damageSources().mobAttack(runner.npcs.getFirst()).scalesWithDifficulty()),
                    "on Peaceful only a hunting NPC's hits should count, not those of other modes or thorns");
                for (Hunt h : hunts.subList(0, 4)) {
                    check(h.touching() <= h.npcs.size() / 20, h.c.name + ": the NPCs stand in each other:" + all);
                    check(h.npcs.size() < 10 || h.sides() == 4, h.c.name + ": the NPCs aren't all around them:" + all);
                }
            } finally {
                end(t, hunts);
            }
        });
        tests.put("chungie: a crowd of 700 spreads out and hits", t -> {
            sub(t, "normal");
            List<Hunt> hunts = new ArrayList<>();
            try {
                Hunt h = new Hunt(t, "ChungieCrowd", 10, 700, 5);
                h.gap = 1.0; // a drop this big lands spread out
                hunts.add(h);
                h.start();
                sleep(8000);
                String look = h.look();
                h.c.walk(h.c.position().add(-12, 0, 0));
                sleep(4000);
                look += ", then " + h.look() + ", tick " + t.fromServer(t.server::getCurrentSmoothedTickTime) + " ms";
                System.out.println("CHUNGIE " + look);
                check(h.hits() >= 10, "a crowd should hit too: " + look);
                check(h.touching() <= 70, "a crowd should spread out too: " + look);
                List<Mannequin> close = t.fromServer(() -> h.npcs.stream().filter(m -> m.distanceTo(t.player(h.c)) < 8).toList());
                check(close.size() > 60 && h.touching(close) <= close.size() / 10, "the ones around the player stand in each other: " + look);
            } finally {
                end(t, hunts);
            }
        });
    }

    private static void sub(ServerTests t, String difficulty) {
        if (!t.fromServer(() -> SubServers.names().contains("chungie"))) {
            t.command("solsmod-sub create chungie flat");
            t.waitFor("the sub server", () -> SubServers.names().contains("chungie"));
        }
        t.command("solsmod-sub difficulty chungie " + difficulty);
        t.command("solsmod-setting npc-behavior chungie");
    }

    private static void end(ServerTests t, List<Hunt> hunts) {
        t.command("solsmod-setting npc-behavior idle");
        t.onServer(() -> hunts.forEach(h -> h.npcs.forEach(Entity::discard)));
    }

    /** A player and the NPCs that land in one pile this far away from them. */
    private static final class Hunt {
        final ServerTests t;
        final TestClient c;
        final int count;
        final int away;
        final ServerLevel level;
        final BlockPos at;
        final List<Mannequin> npcs = new ArrayList<>();
        /** How far above the ground they stand. */
        int up;
        /** How many of the NPCs land up there with them. */
        int onTop;
        /** How far apart the NPCs land. */
        double gap = 0.05;

        Hunt(ServerTests t, String name, int place, int count, int away) {
            this.t = t;
            this.count = count;
            this.away = away;
            this.c = t.join(name);
            t.onServer(() -> SubServers.join(t.player(this.c), "chungie"));
            t.waitFor(name + " to be in the sub server", () -> SubServers.names().contains("chungie") && t.player(this.c).level().dimension().identifier().getPath().equals("sub_chungie"));
            this.level = t.fromServer(() -> t.player(this.c).level());
            int x = 8 + place * 120;
            this.at = t.fromServer(() -> {
                this.level.getChunk(x >> 4, 0);
                return new BlockPos(x, this.level.getHeight(Types.MOTION_BLOCKING, x, 8), 8);
            });
        }

        /** Stone from one corner to the other, seen from where the player stands. */
        void blocks(int x1, int y1, int z1, int x2, int y2, int z2) {
            BlockPos.betweenClosed(this.at.offset(x1, y1, z1), this.at.offset(x2, y2, z2)).forEach(p -> this.level.setBlockAndUpdate(p, Blocks.STONE.defaultBlockState()));
        }

        void start() {
            this.t.onServer(() -> {
                ServerPlayer p = this.t.player(this.c);
                p.setGameMode(GameType.SURVIVAL);
                p.getAttribute(Attributes.MAX_HEALTH).setBaseValue(1024.0);
                p.setHealth(1024.0F);
                p.teleportTo(this.level, this.at.getX() + 0.5, this.at.getY() + this.up, this.at.getZ() + 0.5, Set.of(), 0.0F, 0.0F, true);
            });
            this.t.waitFor("the ground around " + this.c.name, () -> this.c.position().distanceTo(this.t.player(this.c).position()) < 0.5
                && this.t.player(this.c).connection.hasClientLoaded() && this.level.isPositionEntityTicking(this.at.offset(0, 0, this.away)));
            this.t.onServer(() -> {
                HITS.remove(this.c.uuid());
                for (int i = 0; i < this.count; i++) {
                    Mannequin m = new Mannequin(EntityTypes.MANNEQUIN, this.level);
                    m.snapTo(this.at.getX() + 0.5 + (i % 25 - 12) * this.gap, this.at.getY() + (i < this.onTop ? this.up : 0), this.at.getZ() + 0.5 + this.away + i / 25 * this.gap, 0.0F, 0.0F);
                    m.addTag(PearlDrop.NPC_TAG);
                    m.addTag("solsmod_pd_owner:" + this.c.uuid()); // chungie mode also hunts whoever dropped them
                    m.setItemSlot(EquipmentSlot.MAINHAND, new ItemStack(Items.STONE_SWORD));
                    this.level.addFreshEntity(m);
                    this.npcs.add(m);
                }
            });
        }

        int hits() {
            return HITS.getOrDefault(this.c.uuid(), 0);
        }

        int touching() {
            return touching(this.npcs);
        }

        /** How many of these stand in another NPC (they're 0.6 wide). */
        int touching(List<Mannequin> some) {
            return this.t.fromServer(() -> (int)some.stream().filter(a -> this.npcs.stream().anyMatch(b -> a != b && a.distanceTo(b) < 0.6)).count());
        }

        /** On how many of the four sides of the player one is. */
        int sides() {
            return this.t.fromServer(() -> (int)this.npcs.stream().map(m -> m.position().subtract(this.t.player(this.c).position()))
                .filter(d -> d.length() < 12).map(d -> (d.x > 0 ? 1 : 0) + (d.z > 0 ? 2 : 0)).distinct().count());
        }

        String look() {
            return this.t.fromServer(() -> {
                Vec3 p = this.t.player(this.c).position();
                double[] d = this.npcs.stream().mapToDouble(m -> m.position().distanceTo(p)).sorted().toArray();
                return String.format("%s: %d hits, %d of %d stand in each other, on %d sides, distance %.1f to %.1f (half within %.1f)",
                    this.c.name, hits(), touching(), d.length, sides(), d[0], d[d.length - 1], d[d.length / 2]);
            });
        }
    }

    private ChungieTest() {
    }
}
