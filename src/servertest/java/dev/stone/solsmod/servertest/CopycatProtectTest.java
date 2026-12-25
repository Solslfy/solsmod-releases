package dev.stone.solsmod.servertest;

import static dev.stone.solsmod.servertest.ServerTests.check;

import dev.stone.solsmod.SolsMod;
import dev.stone.solsmod.copycat.CopycatPanelBlock;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

/** Copycat blocks are as protected as any other block: in the lobby, a build-locked sub server and spawn protection. */
final class CopycatProtectTest {
    private static final String NAME = "PanelGuest";

    static void register(Map<String, ServerTests.Test> tests) {
        tests.put("copycat protection: the lobby", t -> {
            TestClient c = t.join(NAME);
            boolean was = t.fromServer(() -> dev.stone.solsmod.sub.SubServers.interactBlocked(t.player(c), t.player(c).level(), t.player(c).blockPosition()));
            try {
                t.command("solsmod-sub lobby on");
                kept(t, c, "in the lobby");
                t.command("solsmod-rank " + NAME + " builder");
                breaks(t, c, "a Builder in the lobby");
                t.command("solsmod-rank " + NAME + " none");
                t.command("solsmod-sub lobby off");
                breaks(t, c, "anyone without a lobby");
            } finally {
                t.command("solsmod-rank " + NAME + " none");
                t.command("solsmod-sub lobby " + (was ? "on" : "off"));
            }
        });
        tests.put("lobby protection: explosions", t -> {
            TestClient c = t.join(NAME);
            boolean was = t.fromServer(dev.stone.solsmod.sub.SubServers::lobbyMode);
            try {
                t.command("solsmod-sub lobby on");
                check(!blowsUp(t, creeper(t)), "a creeper blew up the lobby");
                check(!blowsUp(t, t.player(c)), "someone who can't build there blew up the lobby");
                check(blowsUp(t, null), "an explosion by nobody (an op's strike) broke nothing in the lobby");
                t.command("solsmod-rank " + NAME + " builder");
                check(blowsUp(t, t.player(c)), "a Builder's explosion broke nothing in the lobby");
                t.command("solsmod-sub lobby off");
                check(blowsUp(t, creeper(t)), "a creeper broke nothing without a lobby");
            } finally {
                t.command("solsmod-rank " + NAME + " none");
                t.command("solsmod-sub lobby " + (was ? "on" : "off"));
            }
        });
        tests.put("copycat protection: sub server build lock and spawn protection", t -> {
            t.command("solsmod-sub create panelsub flat");
            TestClient c = t.join(NAME);
            c.command("solsmod-sub join panelsub");
            t.waitFor(NAME + " to be in panelsub", () -> t.player(c).level().dimension().identifier().getPath().equals("sub_panelsub"));
            ServerTests.sleep(1000);
            t.command("solsmod-sub spawnprotect panelsub off");
            t.command("solsmod-sub lock panelsub build rank op");
            kept(t, c, "in a build-locked sub server");
            t.command("solsmod-sub lock panelsub build clear");
            breaks(t, c, "anyone in an open sub server");
            t.command("solsmod-sub spawnprotect panelsub on");
            kept(t, c, "in spawn protection");
        });
    }

    private static Entity creeper(ServerTests t) {
        return t.fromServer(() -> net.minecraft.world.entity.EntityTypes.CREEPER.create(t.server.overworld(), net.minecraft.world.entity.EntitySpawnReason.COMMAND));
    }

    /** Does an explosion by them break a block of dirt, high up in the main world? */
    private static boolean blowsUp(ServerTests t, Entity by) {
        return t.fromServer(() -> {
            ServerLevel level = t.server.overworld();
            BlockPos pos = new BlockPos(60, 150, 60);
            level.setBlockAndUpdate(pos, Blocks.DIRT.defaultBlockState());
            level.explode(by, pos.getX() + 0.5, pos.getY() + 1.5, pos.getZ() + 0.5, 3, by instanceof net.minecraft.world.entity.Mob
                ? net.minecraft.world.level.Level.ExplosionInteraction.MOB : net.minecraft.world.level.Level.ExplosionInteraction.TNT);
            boolean gone = level.getBlockState(pos).isAir();
            level.setBlockAndUpdate(pos, Blocks.AIR.defaultBlockState());
            return gone;
        });
    }

    /** A panel at eye height with a side towards the player and one behind it, and copycat stairs under it. */
    private static BlockPos build(ServerTests t, TestClient c, BlockState panel) {
        ServerLevel level = t.fromServer(() -> t.player(c).level());
        BlockPos pos = t.fromServer(() -> t.player(c).blockPosition().offset(0, 1, 2));
        t.onServer(() -> {
            for (int z = 0; z < 3; z++) {
                level.setBlock(pos.offset(0, 0, -z), Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
            }
            level.setBlock(pos.below(), SolsMod.COPYCAT_STAIRS.defaultBlockState(), Block.UPDATE_CLIENTS);
            CopycatPanelTest.place(level, pos, panel);
        });
        c.look(0, 0); // south, straight at the side towards them
        t.waitFor("the player to look at the panel", () -> Math.abs(t.player(c).getYRot()) < 0.01 && Math.abs(t.player(c).getXRot()) < 0.01);
        return pos;
    }

    private static void clear(ServerTests t, TestClient c, BlockPos pos) {
        t.onServer(() -> {
            t.player(c).level().setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
            t.player(c).level().setBlock(pos.below(), Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
        });
    }

    private static void kept(ServerTests t, TestClient c, String where) {
        for (GameType mode : new GameType[] {GameType.SURVIVAL, GameType.CREATIVE}) {
            for (boolean two : new boolean[] {true, false}) {
                BlockState panel = two ? CopycatPanelTest.panel(Direction.NORTH, Direction.SOUTH) : CopycatPanelTest.panel(Direction.NORTH);
                t.onServer(() -> t.player(c).setGameMode(mode));
                ServerTests.sleep(300);
                BlockPos pos = build(t, c, panel);
                try {
                    String who = " " + where + " (" + mode.getName() + ", " + (two ? "2 sides" : "1 side") + ")";
                    c.dig(pos, Direction.NORTH);
                    ServerTests.sleep(1500);
                    BlockState now = t.fromServer(() -> t.player(c).level().getBlockState(pos));
                    check(now == panel, "a panel can be broken" + who + ", it's now " + now);
                    c.dig(pos.below(), Direction.NORTH);
                    ServerTests.sleep(1500);
                    check(t.fromServer(() -> t.player(c).level().getBlockState(pos.below())).is(SolsMod.COPYCAT_STAIRS), "copycat stairs can be broken" + who);
                } finally {
                    clear(t, c, pos);
                }
            }
        }
        // nor can they give a plain one a look
        t.onServer(() -> t.player(c).getInventory().setItem(t.player(c).getInventory().getSelectedSlot(), new ItemStack(Items.STONE, 5)));
        BlockState plain = CopycatPanelTest.panel(Direction.NORTH).setValue(CopycatPanelBlock.COPIED.get(Direction.NORTH), false);
        BlockPos pos = build(t, c, Blocks.AIR.defaultBlockState());
        t.onServer(() -> t.player(c).level().setBlock(pos, plain, Block.UPDATE_CLIENTS));
        try {
            c.useOn(pos, false);
            ServerTests.sleep(500);
            check(t.fromServer(() -> t.player(c).level().getBlockState(pos)) == plain, "a plain panel can be given a look " + where);
        } finally {
            clear(t, c, pos);
        }
    }

    /** Who may build breaks just the side they look at. */
    private static void breaks(ServerTests t, TestClient c, String who) {
        t.onServer(() -> t.player(c).setGameMode(GameType.CREATIVE));
        ServerTests.sleep(300);
        BlockPos pos = build(t, c, CopycatPanelTest.panel(Direction.NORTH, Direction.SOUTH));
        try {
            c.dig(pos, Direction.NORTH);
            t.waitFor(who + " to break one side of a panel", () -> t.player(c).level().getBlockState(pos) == CopycatPanelTest.panel(Direction.SOUTH));
        } finally {
            clear(t, c, pos);
        }
    }

    private CopycatProtectTest() {
    }
}
