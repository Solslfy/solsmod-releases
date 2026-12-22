package dev.stone.solsmod.servertest;

import static dev.stone.solsmod.servertest.ServerTests.check;
import static dev.stone.solsmod.servertest.ServerTests.sleep;

import dev.stone.solsmod.pearl.SpawnMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.material.MapColor;

/** The Pearl Drop's spawn map gets its tiles: explored land from the world's files, new land once it's asked to generate. */
final class SpawnMapTest {
    private static final BlockPos BLOCK = new BlockPos(0, 100, 0);

    static void register(Map<String, ServerTests.Test> tests) {
        tests.put("spawn map: new land only when asked, and the same colours loaded or saved", t -> {
            TestClient c = openMap(t);
            int x0 = 640;
            int z0 = -704;
            check(ask(t, c, x0, z0, false).isEmpty(), "land nobody has been to should come back without colours");
            check(chunksLoaded(t, x0, z0) == 0, "looking at the map without generating shouldn't load land");
            List<Integer> flat = ask(t, c, x0, z0, true);
            int grass = MapColor.GRASS.calculateARGBColor(MapColor.Brightness.NORMAL);
            check(flat.size() == 4096 && flat.stream().allMatch(color -> color == grass), "a new flat tile should be all grass but has " + new HashSet<>(flat));

            // hills, and water of every depth, over chunk borders
            t.command("forceload add " + x0 + " " + z0 + " " + (x0 + 63) + " " + (z0 + 63));
            t.command("fill " + x0 + " -60 " + (z0 + 4) + " " + (x0 + 63) + " -46 " + (z0 + 21) + " minecraft:stone"); // so it doesn't flow
            for (int i = 0; i < 14; i++) {
                int x = x0 + 3 + i * 4;
                t.command("fill " + x + " " + (-46 - i) + " " + (z0 + 5) + " " + (x + 2) + " -46 " + (z0 + 20) + " minecraft:water");
                t.command("fill " + x + " -60 " + (z0 + 40 + i % 3) + " " + (x + 1) + " " + (-59 + i * 9) + " " + (z0 + 50) + " minecraft:red_wool");
            }
            sleep(1000);
            List<Integer> loaded = ask(t, c, x0, z0, false);
            check(new HashSet<>(loaded).size() >= 7, "the tile should show grass, water and wool, but has " + new HashSet<>(loaded));
            t.command("forceload remove all");
            t.waitFor("the tile's chunks to unload", () -> chunksLoaded(t, x0, z0) == 0);
            sleep(1000);
            List<Integer> saved = ask(t, c, x0, z0, false);
            check(chunksLoaded(t, x0, z0) == 0, "reading a saved tile shouldn't load its chunks");
            check(saved.equals(loaded), "the tile should look the same saved as loaded, but " + different(saved, loaded) + " blocks are different");
        });
        tests.put("spawn map: many tiles at once, from old and new clients", t -> {
            TestClient c = openMap(t);
            for (int i = 0; i < 24; i++) {
                int x0 = -640 + i % 6 * 64;
                int z0 = 320 + i / 6 * 64;
                c.askMapTile(x0, z0, i % 2 == 0 ? new SpawnMap.Request(BLOCK, x0, z0) : new SpawnMap.Ask(BLOCK, x0, z0, true));
            }
            for (int i = 0; i < 24; i++) {
                List<Integer> tile = answer(t, c, -640 + i % 6 * 64, 320 + i / 6 * 64);
                check(tile.size() == 4096 && !tile.contains(0xFF000000), "tile " + i + " should be all terrain, but has " + new HashSet<>(tile));
            }
            t.waitFor("the map to let go of its chunks", () -> chunksLoaded(t, -640, 320) == 0);
        });
        tests.put("spawn map: leaving halfway doesn't stop the next one", t -> {
            TestClient c = openMap(t);
            for (int i = 0; i < 16; i++) {
                c.askMapTile(-960 + i * 64, -960, new SpawnMap.Ask(BLOCK, -960 + i * 64, -960, true));
            }
            sleep(100);
            t.leave(c);
            c = openMap(t);
            check(ask(t, c, 512, 832, true).size() == 4096, "the next map should still get new land");
            c.askMapTile(4096, 0, new SpawnMap.Ask(BLOCK, 4096, 0, true));
            c.askMapTile(5, 0, new SpawnMap.Ask(BLOCK, 5, 0, true));
            sleep(2000);
            check(c.mapTile(4096, 0) == null && c.mapTile(5, 0) == null, "tiles out of range or off the grid shouldn't be sent");
        });
    }

    private static TestClient openMap(ServerTests t) {
        TestClient c = t.join("MapA");
        t.command("gamemode spectator MapA");
        t.command("tp MapA 0.5 101 0.5");
        sleep(500);
        t.command("setblock 0 100 0 solsmod:pearl_drop");
        return c;
    }

    private static List<Integer> ask(ServerTests t, TestClient c, int x0, int z0, boolean generate) {
        c.askMapTile(x0, z0, new SpawnMap.Ask(BLOCK, x0, z0, generate));
        return answer(t, c, x0, z0);
    }

    private static List<Integer> answer(ServerTests t, TestClient c, int x0, int z0) {
        t.waitFor("the map tile at " + x0 + ", " + z0, () -> c.mapTile(x0, z0) != null);
        return c.mapTile(x0, z0);
    }

    private static int chunksLoaded(ServerTests t, int x0, int z0) {
        return t.fromServer(() -> {
            int n = 0;
            for (int i = 0; i < 16; i++) {
                n += t.server.overworld().getChunkSource().getChunkNow((x0 >> 4) + i % 4, (z0 >> 4) + i / 4) == null ? 0 : 1;
            }
            return n;
        });
    }

    private static int different(List<Integer> a, List<Integer> b) {
        int n = 0;
        for (int i = 0; i < b.size(); i++) {
            n += i < a.size() && a.get(i).equals(b.get(i)) ? 0 : 1;
        }
        return n;
    }

    private SpawnMapTest() {
    }
}
