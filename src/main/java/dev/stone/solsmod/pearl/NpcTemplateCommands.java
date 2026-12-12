package dev.stone.solsmod.pearl;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.Map.Entry;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.state.BlockState;

final class NpcTemplateCommands {
    private static final SuggestionProvider<CommandSourceStack> WOODS = (c, b) -> {
        for (String w : NpcTemplates.WOODS) {
            b.suggest(w);
        }

        return b.buildFuture();
    };
    private static final SuggestionProvider<CommandSourceStack> STONES = (c, b) -> {
        for (String w : NpcTemplates.STONES) {
            b.suggest(w);
        }

        return b.buildFuture();
    };
    private static final SuggestionProvider<CommandSourceStack> MATERIALS = (c, b) -> {
        for (String w : NpcTemplates.WOODS) {
            b.suggest(w);
        }

        for (String w : NpcTemplates.STONES) {
            b.suggest(w);
        }

        return b.buildFuture();
    };
    static final Map<UUID, ArrayDeque<Map<BlockPos, BlockState>>> UNDO = new HashMap<>();

    private static int run(CommandContext<CommandSourceStack> c, int mode, String what, NpcTemplateCommands.Maker maker) throws CommandSyntaxException {
        ServerPlayer p = ((CommandSourceStack)c.getSource()).getPlayerOrException();
        NpcTemplates.Shape shape = new NpcTemplates.Shape();
        String err = maker.make(shape, p);
        if (err != null) {
            ((CommandSourceStack)c.getSource()).sendFailure(Component.literal(err));
            return 0;
        } else if (shape.blocks.size() > 60000) {
            ((CommandSourceStack)c.getSource()).sendFailure(Component.literal("Too big (" + shape.blocks.size() + " blocks, max 60000)"));
            return 0;
        } else if (mode != 2) {
            if (mode == 1) {
                int placed = placeNow(p.level(), p.getUUID(), shape);
                ((CommandSourceStack)c.getSource())
                    .sendSuccess(
                        () -> Component.literal("Built a " + what + " (" + placed + " blocks). /solsmod-undo takes it back").withStyle(ChatFormatting.GREEN),
                        false
                    );
                return placed;
            } else {
                ((CommandSourceStack)c.getSource())
                    .sendSuccess(() -> Component.literal("Planned a " + what + " (" + shape.blocks.size() + " blocks).").withStyle(ChatFormatting.GRAY), false);
                return NpcBuild.queue(c, shape.tasks());
            }
        } else {
            NpcBuild.Plan scratch = new NpcBuild.Plan(p.getUUID());
            int already = 0;

            for (NpcBuild.Task t : shape.tasks()) {
                if (NpcBuild.done(p.level(), t, p.level().getBlockState(t.pos()))) {
                    if (!t.state().isAir()) {
                        already++;
                    }
                } else {
                    scratch.tasks.add(t);
                }
            }

            ArrayList<Entry<Item, Integer>> need = new ArrayList<>(NpcBuild.needed(scratch).entrySet());
            need.sort((a, b) -> b.getValue() - a.getValue());
            StringBuilder out = new StringBuilder("A " + what + " needs ");
            int total = 0;

            for (Entry<Item, Integer> e : need) {
                total += e.getValue();
            }

            out.append(total).append(" items: ");

            for (int k = 0; k < need.size(); k++) {
                Entry<Item, Integer> e = need.get(k);
                int have = 0;

                for (int slot = 0; slot < p.getInventory().getContainerSize(); slot++) {
                    if (p.getInventory().getItem(slot).is(e.getKey())) {
                        have += p.getInventory().getItem(slot).getCount();
                    }
                }

                out.append(k == 0 ? "" : ", ").append(e.getValue()).append(' ').append(BuiltInRegistries.ITEM.getKey(e.getKey()).getPath());
                if (have > 0) {
                    out.append(" (you have ").append(have).append(')');
                }
            }

            if (already > 0) {
                out.append(". ").append(already).append(" blocks are already in place there.");
            }

            String msg = out.toString();
            ((CommandSourceStack)c.getSource()).sendSuccess(() -> Component.literal(msg).withStyle(ChatFormatting.AQUA), false);
            return total;
        }
    }

    public static int placeNow(ServerLevel level, UUID who, NpcTemplates.Shape shape) {
        NpcBuild.Plan scratch = new NpcBuild.Plan(who);
        List<NpcBuild.Task> tasks = shape.tasks();
        tasks.sort(Comparator.<NpcBuild.Task>comparingInt(tx -> tx.state().getBlock() instanceof BaseFireBlock ? 1 : 0).thenComparingInt(tx -> tx.pos().getY()));
        scratch.tasks.addAll(tasks);
        Map<BlockPos, BlockState> before = new HashMap<>();
        int n = 0;

        for (NpcBuild.Task t : tasks) {
            if (scratch.tasks.contains(t)) {
                BlockState old = level.getBlockState(t.pos());
                if (!old.equals(t.state())) {
                    if (before.size() < 300000) {
                        before.putIfAbsent(t.pos(), old);
                        if (t.state().getBlock() instanceof DoorBlock) {
                            before.putIfAbsent(t.pos().above(), level.getBlockState(t.pos().above()));
                            before.putIfAbsent(t.pos().below(), level.getBlockState(t.pos().below()));
                        }
                    }

                    if (t.state().isAir()) {
                        level.setBlock(t.pos(), t.state(), 2);
                    } else {
                        NpcBuild.place(level, scratch, t);
                    }

                    n++;
                }
            }
        }

        ArrayDeque<Map<BlockPos, BlockState>> stack = UNDO.computeIfAbsent(who, k -> new ArrayDeque<>());
        stack.addLast(before);

        while (stack.size() > 5) {
            stack.removeFirst();
        }

        return n;
    }

    public static int undo(ServerLevel level, UUID who) {
        ArrayDeque<Map<BlockPos, BlockState>> stack = UNDO.get(who);
        if (stack != null && !stack.isEmpty()) {
            Map<BlockPos, BlockState> before = stack.removeLast();
            List<BlockPos> order = new ArrayList<>(before.keySet());
            order.sort(Comparator.<BlockPos>comparingInt(qx -> qx.getY()).reversed());

            for (BlockPos q : order) {
                level.setBlock(q, before.get(q), 18);
            }

            return order.size();
        } else {
            return -1;
        }
    }

    private static BlockPos pos(CommandContext<CommandSourceStack> c, String name) throws CommandSyntaxException {
        return BlockPosArgument.getLoadedBlockPos(c, name);
    }

    private static int i(CommandContext<CommandSourceStack> c, String name) {
        return IntegerArgumentType.getInteger(c, name);
    }

    private static String w(CommandContext<CommandSourceStack> c, String name) {
        return StringArgumentType.getString(c, name).toLowerCase(Locale.ROOT);
    }

    private static boolean isWood(String m) {
        return Arrays.asList(NpcTemplates.WOODS).contains(m);
    }

    static LiteralArgumentBuilder<CommandSourceStack> add(LiteralArgumentBuilder<CommandSourceStack> root, int inst) {
        root.then(
            Commands.literal("house")
                .then(
                    ((RequiredArgumentBuilder)Commands.argument("pos", BlockPosArgument.blockPos()).executes(c -> house(c, inst, 7, 7, "oak", 1)))
                        .then(
                            Commands.argument("width", IntegerArgumentType.integer(5, 25))
                                .then(
                                    ((RequiredArgumentBuilder)Commands.argument("depth", IntegerArgumentType.integer(5, 25))
                                            .executes(c -> house(c, inst, i(c, "width"), i(c, "depth"), "oak", 1)))
                                        .then(
                                            ((RequiredArgumentBuilder)Commands.argument("wood", StringArgumentType.word())
                                                    .suggests(WOODS)
                                                    .executes(c -> house(c, inst, i(c, "width"), i(c, "depth"), w(c, "wood"), 1)))
                                                .then(
                                                    Commands.argument("floors", IntegerArgumentType.integer(1, 3))
                                                        .executes(c -> house(c, inst, i(c, "width"), i(c, "depth"), w(c, "wood"), i(c, "floors")))
                                                )
                                        )
                                )
                        )
                )
        );
        root.then(
            Commands.literal("tower")
                .then(
                    ((RequiredArgumentBuilder)Commands.argument("pos", BlockPosArgument.blockPos()).executes(c -> tower(c, inst, 3, 15, "stone_bricks")))
                        .then(
                            Commands.argument("radius", IntegerArgumentType.integer(2, 8))
                                .then(
                                    ((RequiredArgumentBuilder)Commands.argument("height", IntegerArgumentType.integer(6, 60))
                                            .executes(c -> tower(c, inst, i(c, "radius"), i(c, "height"), "stone_bricks")))
                                        .then(
                                            Commands.argument("stone", StringArgumentType.word())
                                                .suggests(STONES)
                                                .executes(c -> tower(c, inst, i(c, "radius"), i(c, "height"), w(c, "stone")))
                                        )
                                )
                        )
                )
        );
        root.then(
            Commands.literal("wall")
                .then(
                    Commands.argument("from", BlockPosArgument.blockPos())
                        .then(
                            ((RequiredArgumentBuilder)Commands.argument("to", BlockPosArgument.blockPos()).executes(c -> wall(c, inst, 6, "stone_bricks")))
                                .then(
                                    ((RequiredArgumentBuilder)Commands.argument("height", IntegerArgumentType.integer(2, 20))
                                            .executes(c -> wall(c, inst, i(c, "height"), "stone_bricks")))
                                        .then(
                                            Commands.argument("stone", StringArgumentType.word())
                                                .suggests(STONES)
                                                .executes(c -> wall(c, inst, i(c, "height"), w(c, "stone")))
                                        )
                                )
                        )
                )
        );
        root.then(
            Commands.literal("farm")
                .then(
                    ((RequiredArgumentBuilder)Commands.argument("pos", BlockPosArgument.blockPos())
                            .executes(c -> run(c, inst, "farm", (s, p) -> NpcTemplates.farm(s, pos(c, "pos"), 9, 9, p.getX(), p.getZ()))))
                        .then(
                            Commands.argument("width", IntegerArgumentType.integer(5, 33))
                                .then(
                                    Commands.argument("depth", IntegerArgumentType.integer(5, 33))
                                        .executes(
                                            c -> run(
                                                c,
                                                inst,
                                                "farm",
                                                (s, p) -> NpcTemplates.farm(s, pos(c, "pos"), i(c, "width"), i(c, "depth"), p.getX(), p.getZ())
                                            )
                                        )
                                )
                        )
                )
        );
        root.then(
            Commands.literal("bridge")
                .then(
                    Commands.argument("from", BlockPosArgument.blockPos())
                        .then(
                            ((RequiredArgumentBuilder)Commands.argument("to", BlockPosArgument.blockPos()).executes(c -> bridge(c, inst, "oak")))
                                .then(
                                    Commands.argument("material", StringArgumentType.word())
                                        .suggests(MATERIALS)
                                        .executes(c -> bridge(c, inst, w(c, "material")))
                                )
                        )
                )
        );
        root.then(
            Commands.literal("castle")
                .then(
                    ((RequiredArgumentBuilder)Commands.argument("pos", BlockPosArgument.blockPos()).executes(c -> castle(c, inst, 30, "stone_bricks")))
                        .then(
                            ((RequiredArgumentBuilder)Commands.argument("size", IntegerArgumentType.integer(20, 80))
                                    .executes(c -> castle(c, inst, i(c, "size"), "stone_bricks")))
                                .then(
                                    Commands.argument("stone", StringArgumentType.word())
                                        .suggests(STONES)
                                        .executes(c -> castle(c, inst, i(c, "size"), w(c, "stone")))
                                )
                        )
                )
        );
        root.then(
            Commands.literal("village")
                .then(
                    ((RequiredArgumentBuilder)Commands.argument("pos", BlockPosArgument.blockPos())
                            .executes(c -> run(c, inst, "village", (s, p) -> NpcTemplates.village(s, pos(c, "pos"), 5, p.level()))))
                        .then(
                            Commands.argument("houses", IntegerArgumentType.integer(2, 10))
                                .executes(c -> run(c, inst, "village", (s, p) -> NpcTemplates.village(s, pos(c, "pos"), i(c, "houses"), p.level())))
                        )
                )
        );
        root.then(
            Commands.literal("well")
                .then(Commands.argument("pos", BlockPosArgument.blockPos()).executes(c -> run(c, inst, "well", (s, p) -> NpcTemplates.well(s, pos(c, "pos")))))
        );
        root.then(
            Commands.literal("fountain")
                .then(
                    ((RequiredArgumentBuilder)Commands.argument("pos", BlockPosArgument.blockPos())
                            .executes(c -> run(c, inst, "fountain", (s, p) -> NpcTemplates.fountain(s, pos(c, "pos"), 3, "stone_bricks"))))
                        .then(
                            ((RequiredArgumentBuilder)Commands.argument("radius", IntegerArgumentType.integer(2, 8))
                                    .executes(c -> run(c, inst, "fountain", (s, p) -> NpcTemplates.fountain(s, pos(c, "pos"), i(c, "radius"), "stone_bricks"))))
                                .then(
                                    Commands.argument("stone", StringArgumentType.word())
                                        .suggests(STONES)
                                        .executes(
                                            c -> run(c, inst, "fountain", (s, p) -> NpcTemplates.fountain(s, pos(c, "pos"), i(c, "radius"), w(c, "stone")))
                                        )
                                )
                        )
                )
        );
        root.then(Commands.literal("lamp").then(Commands.argument("pos", BlockPosArgument.blockPos()).executes(c -> run(c, inst, "lamp post", (s, p) -> {
            NpcTemplates.lamp(s, pos(c, "pos"));
            return null;
        }))));
        root.then(
            Commands.literal("road")
                .then(
                    Commands.argument("from", BlockPosArgument.blockPos())
                        .then(
                            Commands.argument("to", BlockPosArgument.blockPos())
                                .executes(c -> run(c, inst, "road", (s, p) -> NpcTemplates.road(s, pos(c, "from"), pos(c, "to"), p.level(), true)))
                        )
                )
        );
        root.then(
            Commands.literal("dock")
                .then(
                    Commands.argument("from", BlockPosArgument.blockPos())
                        .then(
                            Commands.argument("to", BlockPosArgument.blockPos())
                                .executes(c -> run(c, inst, "dock", (s, p) -> NpcTemplates.dock(s, pos(c, "from"), pos(c, "to"), p.level())))
                        )
                )
        );
        root.then(
            Commands.literal("greenhouse")
                .then(
                    ((RequiredArgumentBuilder)Commands.argument("pos", BlockPosArgument.blockPos())
                            .executes(c -> run(c, inst, "greenhouse", (s, p) -> NpcTemplates.greenhouse(s, pos(c, "pos"), 9, 7, p.getX(), p.getZ()))))
                        .then(
                            Commands.argument("width", IntegerArgumentType.integer(5, 25))
                                .then(
                                    Commands.argument("depth", IntegerArgumentType.integer(5, 25))
                                        .executes(
                                            c -> run(
                                                c,
                                                inst,
                                                "greenhouse",
                                                (s, p) -> NpcTemplates.greenhouse(s, pos(c, "pos"), i(c, "width"), i(c, "depth"), p.getX(), p.getZ())
                                            )
                                        )
                                )
                        )
                )
        );
        root.then(
            Commands.literal("watchtower")
                .then(
                    ((RequiredArgumentBuilder)Commands.argument("pos", BlockPosArgument.blockPos())
                            .executes(c -> run(c, inst, "watchtower", (s, p) -> NpcTemplates.watchtower(s, pos(c, "pos"), 12))))
                        .then(
                            Commands.argument("height", IntegerArgumentType.integer(6, 40))
                                .executes(c -> run(c, inst, "watchtower", (s, p) -> NpcTemplates.watchtower(s, pos(c, "pos"), i(c, "height"))))
                        )
                )
        );
        root.then(
            Commands.literal("elevator")
                .then(
                    ((RequiredArgumentBuilder)Commands.argument("pos", BlockPosArgument.blockPos())
                            .executes(c -> run(c, inst, "bubble elevator", (s, p) -> NpcTemplates.elevator(s, pos(c, "pos"), 20))))
                        .then(
                            Commands.argument("height", IntegerArgumentType.integer(3, 200))
                                .executes(c -> run(c, inst, "bubble elevator", (s, p) -> NpcTemplates.elevator(s, pos(c, "pos"), i(c, "height"))))
                        )
                )
        );
        root.then(
            Commands.literal("portal")
                .then(
                    ((RequiredArgumentBuilder)Commands.argument("pos", BlockPosArgument.blockPos())
                            .executes(c -> run(c, inst, "nether portal", (s, p) -> NpcTemplates.portal(s, pos(c, "pos"), 2, 3, p.getX(), p.getZ()))))
                        .then(
                            Commands.argument("width", IntegerArgumentType.integer(2, 21))
                                .then(
                                    Commands.argument("height", IntegerArgumentType.integer(3, 21))
                                        .executes(
                                            c -> run(
                                                c,
                                                inst,
                                                "nether portal",
                                                (s, p) -> NpcTemplates.portal(s, pos(c, "pos"), i(c, "width"), i(c, "height"), p.getX(), p.getZ())
                                            )
                                        )
                                )
                        )
                )
        );
        return root;
    }

    private static int house(CommandContext<CommandSourceStack> c, int inst, int w, int d, String wood, int floors) throws CommandSyntaxException {
        return run(c, inst, floors + "-floor " + wood + " house", (s, p) -> NpcTemplates.house(s, pos(c, "pos"), w, d, wood, floors, p.getX(), p.getZ()));
    }

    private static int tower(CommandContext<CommandSourceStack> c, int inst, int r, int h, String stone) throws CommandSyntaxException {
        return run(c, inst, stone + " tower", (s, p) -> NpcTemplates.tower(s, pos(c, "pos"), r, h, stone, p.getX(), p.getZ()));
    }

    private static int wall(CommandContext<CommandSourceStack> c, int inst, int h, String stone) throws CommandSyntaxException {
        return run(c, inst, stone + " wall", (s, p) -> NpcTemplates.wall(s, pos(c, "from"), pos(c, "to"), h, stone, p.level()));
    }

    private static int bridge(CommandContext<CommandSourceStack> c, int inst, String material) throws CommandSyntaxException {
        return run(
            c,
            inst,
            material + " bridge",
            (s, p) -> isWood(material)
                ? NpcTemplates.bridge(s, pos(c, "from"), pos(c, "to"), material, p.level())
                : NpcTemplates.stoneBridge(s, pos(c, "from"), pos(c, "to"), material, p.level())
        );
    }

    private static int castle(CommandContext<CommandSourceStack> c, int inst, int size, String stone) throws CommandSyntaxException {
        return run(c, inst, stone + " castle", (s, p) -> NpcTemplates.castle(s, pos(c, "pos"), size, stone, p.level(), p.getX(), p.getZ()));
    }

    private NpcTemplateCommands() {
    }

    interface Maker {
        String make(NpcTemplates.Shape var1, ServerPlayer var2) throws CommandSyntaxException;
    }
}
