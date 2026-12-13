package dev.stone.solsmod.pearl;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.Map.Entry;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandBuildContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.blocks.BlockStateArgument;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.commands.arguments.item.ItemArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.BlockPos.MutableBlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.entity.decoration.Mannequin;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FenceBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.IronBarsBlock;
import net.minecraft.world.level.block.RedStoneWireBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.WallBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.DoubleBlockHalf;

public final class NpcBuild {
    static final Map<UUID, NpcBuild.Plan> PLANS = new HashMap<>();

    public static void register(CommandDispatcher<CommandSourceStack> d, CommandBuildContext ctx) {
        d.register(
            (LiteralArgumentBuilder)((LiteralArgumentBuilder)Commands.literal("solsmod-undo")
                    .requires(s -> s.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER)))
                .executes(
                    c -> {
                        ServerPlayer p = ((CommandSourceStack)c.getSource()).getPlayerOrException();
                        int n = NpcTemplateCommands.undo(p.level(), p.getUUID());
                        if (n < 0) {
                            ((CommandSourceStack)c.getSource())
                                .sendFailure(Component.literal("Nothing to undo (only instant builds: /solsmod-build and the Assistant's builds, last 5)"));
                            return 0;
                        } else {
                            ((CommandSourceStack)c.getSource())
                                .sendSuccess(() -> Component.literal("Undid the last build (" + n + " blocks put back)").withStyle(ChatFormatting.GREEN), false);
                            return n;
                        }
                    }
                )
        );
        d.register(
            NpcTemplateCommands.add(
                (LiteralArgumentBuilder<CommandSourceStack>)Commands.literal("solsmod-build")
                    .requires(s -> s.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER)),
                1
            )
        );
        d.register(
            NpcTemplateCommands.add(
                (LiteralArgumentBuilder<CommandSourceStack>)Commands.literal("solsmod-materials")
                    .requires(s -> s.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER)),
                2
            )
        );
        d.register(
            (LiteralArgumentBuilder)((LiteralArgumentBuilder)((LiteralArgumentBuilder)((LiteralArgumentBuilder)((LiteralArgumentBuilder)((LiteralArgumentBuilder)((LiteralArgumentBuilder)NpcTemplateCommands.add(
                                            (LiteralArgumentBuilder<CommandSourceStack>)Commands.literal("npc-build")
                                                .requires(s -> s.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER)),
                                            0
                                        )
                                        .then(
                                            Commands.literal("set")
                                                .then(
                                                    Commands.argument("pos", BlockPosArgument.blockPos())
                                                        .then(Commands.argument("block", BlockStateArgument.block(ctx)).executes(c -> {
                                                            BlockPos p = BlockPosArgument.getLoadedBlockPos(c, "pos");
                                                            return queue(c, List.of(new NpcBuild.Task(p, BlockStateArgument.getBlock(c, "block").getState())));
                                                        }))
                                                )
                                        ))
                                    .then(
                                        Commands.literal("fill")
                                            .then(
                                                Commands.argument("from", BlockPosArgument.blockPos())
                                                    .then(
                                                        Commands.argument("to", BlockPosArgument.blockPos())
                                                            .then(
                                                                ((RequiredArgumentBuilder)((RequiredArgumentBuilder)((RequiredArgumentBuilder)Commands.argument(
                                                                                    "block", BlockStateArgument.block(ctx)
                                                                                )
                                                                                .executes(c -> fill(c, "solid")))
                                                                            .then(Commands.literal("hollow").executes(c -> fill(c, "hollow"))))
                                                                        .then(Commands.literal("outline").executes(c -> fill(c, "outline"))))
                                                                    .then(Commands.literal("walls").executes(c -> fill(c, "walls")))
                                                            )
                                                    )
                                            )
                                    ))
                                .then(
                                    Commands.literal("stop")
                                        .executes(
                                            c -> {
                                                NpcBuild.Plan p = PLANS.remove(((CommandSourceStack)c.getSource()).getPlayerOrException().getUUID());
                                                int n = p == null ? 0 : p.tasks.size();
                                                ((CommandSourceStack)c.getSource())
                                                    .sendSuccess(
                                                        () -> Component.literal("Building stopped (" + n + " blocks left undone)")
                                                            .withStyle(ChatFormatting.YELLOW),
                                                        false
                                                    );
                                                return 1;
                                            }
                                        )
                                ))
                            .then(Commands.literal("materials").executes(c -> materials(c, false))))
                        .then(
                            ((LiteralArgumentBuilder)Commands.literal("workers").then(Commands.literal("all").executes(c -> workers(c, 0))))
                                .then(
                                    Commands.argument("count", IntegerArgumentType.integer(1, 1000))
                                        .executes(c -> workers(c, IntegerArgumentType.getInteger(c, "count")))
                                )
                        ))
                    .then(Commands.literal("supply").executes(c -> materials(c, true))))
                .then(
                    Commands.literal("status")
                        .executes(
                            c -> {
                                NpcBuild.Plan p = PLANS.get(((CommandSourceStack)c.getSource()).getPlayerOrException().getUUID());
                                int n = p == null ? 0 : p.tasks.size();
                                StringBuilder next = new StringBuilder();
                                if (p != null) {
                                    for (int i = 0; i < Math.min(3, p.tasks.size()); i++) {
                                        NpcBuild.Task t = p.tasks.get(i);
                                        next.append(i == 0 ? " (next: " : ", ")
                                            .append(BuiltInRegistries.BLOCK.getKey(t.state().getBlock()).getPath())
                                            .append(" at ")
                                            .append(t.pos().toShortString());
                                    }

                                    if (next.length() > 0) {
                                        next.append(")");
                                    }
                                }

                                ((CommandSourceStack)c.getSource())
                                    .sendSuccess(
                                        () -> Component.literal(n == 0 ? "Nothing being built" : n + " blocks left to place" + next)
                                            .withStyle(ChatFormatting.AQUA),
                                        false
                                    );
                                return n;
                            }
                        )
                )
        );
        d.register(
            (LiteralArgumentBuilder)((LiteralArgumentBuilder)Commands.literal("npc-give")
                    .requires(s -> s.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER)))
                .then(
                    ((RequiredArgumentBuilder)Commands.argument("item", ItemArgument.item(ctx)).executes(c -> give(c, 64, false)))
                        .then(
                            ((RequiredArgumentBuilder)Commands.argument("count", IntegerArgumentType.integer(1, 100000))
                                    .executes(c -> give(c, IntegerArgumentType.getInteger(c, "count"), false)))
                                .then(Commands.literal("each").executes(c -> give(c, IntegerArgumentType.getInteger(c, "count"), true)))
                        )
                )
        );
    }

    private static int fill(CommandContext<CommandSourceStack> c, String mode) throws CommandSyntaxException {
        BlockPos a = BlockPosArgument.getLoadedBlockPos(c, "from");
        BlockPos b = BlockPosArgument.getLoadedBlockPos(c, "to");
        BlockState st = BlockStateArgument.getBlock(c, "block").getState();
        int x0 = Math.min(a.getX(), b.getX());
        int x1 = Math.max(a.getX(), b.getX());
        int y0 = Math.min(a.getY(), b.getY());
        int y1 = Math.max(a.getY(), b.getY());
        int z0 = Math.min(a.getZ(), b.getZ());
        int z1 = Math.max(a.getZ(), b.getZ());
        if ((long)(x1 - x0 + 1) * (y1 - y0 + 1) * (z1 - z0 + 1) > 20000L) {
            ((CommandSourceStack)c.getSource()).sendFailure(Component.literal("Too big for NPCs (max 20000 blocks per fill)"));
            return 0;
        } else {
            List<NpcBuild.Task> tasks = new ArrayList<>();

            for (int y = y0; y <= y1; y++) {
                for (int x = x0; x <= x1; x++) {
                    for (int z = z0; z <= z1; z++) {
                        boolean edgeX = x == x0 || x == x1;
                        boolean edgeY = y == y0 || y == y1;
                        boolean edgeZ = z == z0 || z == z1;
                        boolean shell = edgeX || edgeY || edgeZ;

                        boolean keep = switch (mode) {
                            case "hollow", "outline" -> shell;
                            case "walls" -> edgeX || edgeZ;
                            default -> true;
                        };
                        if (keep) {
                            tasks.add(new NpcBuild.Task(new BlockPos(x, y, z), st));
                        } else if (mode.equals("hollow")) {
                            tasks.add(new NpcBuild.Task(new BlockPos(x, y, z), Blocks.AIR.defaultBlockState()));
                        }
                    }
                }
            }

            return queue(c, tasks);
        }
    }

    static int queue(CommandContext<CommandSourceStack> c, List<NpcBuild.Task> tasks) throws CommandSyntaxException {
        ServerPlayer p = ((CommandSourceStack)c.getSource()).getPlayerOrException();
        String[] msg = new String[1];
        int a = queue(p, tasks, msg);
        ((CommandSourceStack)c.getSource()).sendSuccess(() -> Component.literal(msg[0]).withStyle(ChatFormatting.AQUA), false);
        return a;
    }

    public static int queue(ServerPlayer p, List<NpcBuild.Task> tasks, String[] msg) {
        NpcBuild.Plan plan = PLANS.computeIfAbsent(p.getUUID(), NpcBuild.Plan::new);
        plan.level = p.level();
        plan.lastProgress = p.level().getGameTime();
        tasks = withSiteCleared(p.level(), tasks);
        Set<BlockPos> incoming = new HashSet<>();

        for (NpcBuild.Task t : tasks) {
            incoming.add(t.pos());
        }

        plan.tasks.removeIf(t -> incoming.contains(t.pos()) && !plan.claimed.containsKey(t.pos()));
        Set<BlockPos> still = new HashSet<>();

        for (NpcBuild.Task t : plan.tasks) {
            still.add(t.pos());
        }

        int added = 0;

        for (NpcBuild.Task t : tasks) {
            if (!still.contains(t.pos())) {
                if (!t.state().isAir()) {
                    plan.footprint.add(t.pos());
                }

                if (!p.level().getBlockState(t.pos()).equals(t.state())) {
                    plan.tasks.add(t);
                    added++;
                }
            }
        }

        BlockPos at = p.blockPosition();
        plan.tasks.sort(Comparator.<NpcBuild.Task>comparingInt(tx -> tx.pos().getY()).thenComparingDouble(tx -> tx.pos().distSqr(at)));
        int n = NpcBrain.startBuilding(p);
        plan.materials.addAll(needed(plan).keySet());
        String need = summary(p, plan);
        msg[0] = "Queued " + added + " blocks for " + n + " NPCs to build (" + plan.tasks.size() + " in total). " + need;
        return added;
    }

    static int fireTasks(NpcBuild.Plan plan) {
        int n = 0;

        for (NpcBuild.Task t : plan.tasks) {
            if (t.state().getBlock() instanceof BaseFireBlock) {
                n++;
            }
        }

        return n;
    }

    static boolean isBuildBlock(BlockPos p) {
        if (PLANS.isEmpty()) {
            return false;
        } else {
            for (NpcBuild.Plan plan : PLANS.values()) {
                if (plan.footprint.contains(p)) {
                    return true;
                }
            }

            return false;
        }
    }

    static boolean done(ServerLevel level, NpcBuild.Task t, BlockState here) {
        return here.equals(t.state()) ? true : here.is(t.state().getBlock());
    }

    private static boolean isConnecting(BlockState st) {
        Block b = st.getBlock();
        return b instanceof FenceBlock || b instanceof WallBlock || b instanceof IronBarsBlock || b instanceof StairBlock || b instanceof RedStoneWireBlock;
    }

    static void place(ServerLevel level, NpcBuild.Plan plan, NpcBuild.Task t) {
        BlockState st = t.state();
        if (st.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)) {
            DoubleBlockHalf half = st.getValue(BlockStateProperties.DOUBLE_BLOCK_HALF);
            BlockPos other = half == DoubleBlockHalf.LOWER ? t.pos().above() : t.pos().below();
            BlockState otherState = st.setValue(
                BlockStateProperties.DOUBLE_BLOCK_HALF, half == DoubleBlockHalf.LOWER ? DoubleBlockHalf.UPPER : DoubleBlockHalf.LOWER
            );
            level.setBlock(t.pos(), st, 18);
            NpcPath.changed(t.pos());
            level.setBlock(other, otherState, 18);
            NpcPath.changed(other);
            plan.tasks.removeIf(o -> o != t && o.pos().equals(other));
        } else if (st.getBlock() instanceof BedBlock) {
            BedPart part = st.getValue(BedBlock.PART);
            Direction facing = st.getValue(BedBlock.FACING);
            BlockPos other = part == BedPart.FOOT ? t.pos().relative(facing) : t.pos().relative(facing.getOpposite());
            level.setBlock(t.pos(), st, 18);
            NpcPath.changed(t.pos());
            level.setBlock(other, st.setValue(BedBlock.PART, part == BedPart.FOOT ? BedPart.HEAD : BedPart.FOOT), 18);
            NpcPath.changed(other);
            plan.tasks.removeIf(o -> o != t && o.pos().equals(other));
        } else {
            level.setBlockAndUpdate(
                t.pos(), !isConnecting(st) && !(st.getBlock() instanceof FenceGateBlock) ? st : Block.updateFromNeighbourShapes(st, level, t.pos())
            );
            NpcPath.changed(t.pos());
        }
    }

    private static int workers(CommandContext<CommandSourceStack> c, int count) throws CommandSyntaxException {
        ServerPlayer p = ((CommandSourceStack)c.getSource()).getPlayerOrException();
        if (!PLANS.containsKey(p.getUUID())) {
            ((CommandSourceStack)c.getSource()).sendFailure(Component.literal("Nothing queued to build yet (queue it first, then set the workers)"));
            return 0;
        } else {
            int n = NpcBrain.setWorkers(p, count);
            int out = NpcTpCommand.npcsOf(p).size();
            ((CommandSourceStack)c.getSource())
                .sendSuccess(
                    () -> Component.literal(
                            (count <= 0 ? "All your NPCs are" : n + " NPC" + (n == 1 ? " is" : "s are"))
                                + " on the build now"
                                + (count <= 0 ? " (" + n + ")" : "")
                                + "; "
                                + Math.max(0, out - n)
                                + " keep doing their normal thing."
                        )
                        .withStyle(ChatFormatting.AQUA),
                    false
                );
            return n;
        }
    }

    static List<NpcBuild.Task> withSiteCleared(ServerLevel level, List<NpcBuild.Task> tasks) {
        int x0 = Integer.MAX_VALUE;
        int y0 = Integer.MAX_VALUE;
        int z0 = Integer.MAX_VALUE;
        int x1 = Integer.MIN_VALUE;
        int y1 = Integer.MIN_VALUE;
        int z1 = Integer.MIN_VALUE;
        Set<BlockPos> used = new HashSet<>();

        for (NpcBuild.Task t : tasks) {
            used.add(t.pos());
            if (!t.state().isAir()) {
                x0 = Math.min(x0, t.pos().getX());
                y0 = Math.min(y0, t.pos().getY());
                z0 = Math.min(z0, t.pos().getZ());
                x1 = Math.max(x1, t.pos().getX());
                y1 = Math.max(y1, t.pos().getY());
                z1 = Math.max(z1, t.pos().getZ());
            }
        }

        if (x0 != Integer.MAX_VALUE && (long)(x1 - x0 + 1) * (y1 - y0 + 1) * (z1 - z0 + 1) <= 400000L) {
            List<NpcBuild.Task> clear = new ArrayList<>();
            MutableBlockPos m = new MutableBlockPos();

            for (int y = y0 + 1; y <= y1; y++) {
                for (int x = x0; x <= x1; x++) {
                    for (int z = z0; z <= z1; z++) {
                        m.set(x, y, z);
                        if (!used.contains(m)) {
                            BlockState st = level.getBlockState(m);
                            if (!st.isAir() && isObstacle(st)) {
                                clear.add(new NpcBuild.Task(m.immutable(), Blocks.AIR.defaultBlockState()));
                            }
                        }
                    }
                }
            }

            if (clear.isEmpty()) {
                return tasks;
            } else {
                clear.addAll(tasks);
                return clear;
            }
        } else {
            return tasks;
        }
    }

    private static boolean isObstacle(BlockState st) {
        return st.is(BlockTags.LOGS)
            || st.is(BlockTags.LEAVES)
            || st.is(BlockTags.REPLACEABLE)
            || st.is(BlockTags.FLOWERS)
            || st.is(BlockTags.DIRT)
            || st.is(BlockTags.BASE_STONE_OVERWORLD)
            || st.is(BlockTags.SAND)
            || st.is(Blocks.GRAVEL)
            || st.is(Blocks.SNOW)
            || st.is(Blocks.SNOW_BLOCK)
            || st.is(Blocks.BAMBOO)
            || st.is(Blocks.SUGAR_CANE)
            || st.is(Blocks.CACTUS)
            || st.is(Blocks.VINE)
            || st.is(Blocks.MUSHROOM_STEM)
            || st.is(Blocks.BROWN_MUSHROOM_BLOCK)
            || st.is(Blocks.RED_MUSHROOM_BLOCK);
    }

    static Map<Item, Integer> needed(NpcBuild.Plan plan) {
        Map<Item, Integer> need = new LinkedHashMap<>();

        for (NpcBuild.Task t : plan.tasks) {
            if (!t.state().isAir()) {
                Item it = t.state().getBlock().asItem();
                if (it != Items.AIR
                    && (!(t.state().getBlock() instanceof BedBlock) || t.state().getValue(BedBlock.PART) != BedPart.HEAD)
                    && (
                        !t.state().hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)
                            || t.state().getValue(BlockStateProperties.DOUBLE_BLOCK_HALF) != DoubleBlockHalf.UPPER
                    )) {
                    need.merge(it, 1, Integer::sum);
                }
            }
        }

        return need;
    }

    private static String summary(ServerPlayer p, NpcBuild.Plan plan) {
        List<Mannequin> npcs = NpcTpCommand.npcsOf(p);
        StringBuilder b = new StringBuilder("Materials for everything queued: ");
        int missingKinds = 0;

        for (Entry<Item, Integer> e : needed(plan).entrySet()) {
            int have = 0;

            for (Mannequin npc : npcs) {
                have += NpcInventory.count(npc, e.getKey());
            }

            int miss = Math.max(0, e.getValue() - have);
            b.append(e.getValue())
                .append(' ')
                .append(BuiltInRegistries.ITEM.getKey(e.getKey()).getPath())
                .append(miss > 0 ? " (have " + have + ", MISSING " + miss + ")" : " (have enough)")
                .append(", ");
            if (miss > 0) {
                missingKinds++;
            }
        }

        b.setLength(Math.max(0, b.length() - 2));
        b.append(missingKinds > 0 ? ". Run npc-build supply to give the NPCs everything missing." : ". The NPCs have everything.");
        return b.toString();
    }

    private static int materials(CommandContext<CommandSourceStack> c, boolean supply) throws CommandSyntaxException {
        ServerPlayer p = ((CommandSourceStack)c.getSource()).getPlayerOrException();
        NpcBuild.Plan plan = PLANS.get(p.getUUID());
        if (plan != null && !plan.tasks.isEmpty()) {
            List<Mannequin> npcs = NpcTpCommand.npcsOf(p);
            if (!supply) {
                String s = summary(p, plan);
                ((CommandSourceStack)c.getSource()).sendSuccess(() -> Component.literal(s).withStyle(ChatFormatting.AQUA), false);
                return 1;
            } else {
                plan.supplied = true;
                if (npcs.isEmpty()) {
                    ((CommandSourceStack)c.getSource())
                        .sendSuccess(
                            () -> Component.literal(
                                    "Supplied: no NPCs are out yet, so every NPC that comes to work on it gets the blocks it needs. " + summary(p, plan)
                                )
                                .withStyle(ChatFormatting.AQUA),
                            false
                        );
                    return 1;
                } else {
                    int given = 0;

                    for (Entry<Item, Integer> e : needed(plan).entrySet()) {
                        int have = 0;

                        for (Mannequin npc : npcs) {
                            have += NpcInventory.count(npc, e.getKey());
                        }

                        int miss = e.getValue() - have;
                        int i = 0;

                        for (int tries = 0; miss > 0 && tries < npcs.size() * 40; tries++) {
                            Mannequin npc = npcs.get(i++ % npcs.size());
                            int k = Math.min(miss, Math.max(1, Math.min(new ItemStack(e.getKey()).getMaxStackSize(), (miss + npcs.size() - 1) / npcs.size())));
                            ItemStack rest = NpcInventory.add(npc, new ItemStack(e.getKey(), k));
                            int got = k - rest.getCount();
                            miss -= got;
                            given += got;
                        }
                    }

                    for (Mannequin npc : npcs) {
                        for (Item tool : new Item[]{Items.IRON_PICKAXE, Items.IRON_AXE, Items.IRON_SHOVEL}) {
                            if (NpcInventory.count(npc, tool) == 0
                                && NpcInventory.count(npc, Items.DIAMOND_PICKAXE) == 0
                                && NpcInventory.count(npc, Items.NETHERITE_PICKAXE) == 0) {
                                NpcInventory.add(npc, new ItemStack(tool));
                            }
                        }
                    }

                    for (Mannequin npc : npcs) {
                        int junk = 0;

                        for (Item j : NpcBrain.JUNK) {
                            junk += NpcInventory.count(npc, j);
                        }

                        if (junk < 32) {
                            NpcInventory.add(npc, new ItemStack(Items.DIRT, 32 - junk));
                        }
                    }

                    int g = given;
                    ((CommandSourceStack)c.getSource())
                        .sendSuccess(
                            () -> Component.literal("Gave the NPCs " + g + " missing blocks. " + summary(p, plan)).withStyle(ChatFormatting.AQUA), false
                        );
                    return 1;
                }
            }
        } else {
            ((CommandSourceStack)c.getSource()).sendFailure(Component.literal("Nothing queued to build (use npc-build fill/set first)"));
            return 0;
        }
    }

    private static int give(CommandContext<CommandSourceStack> c, int total, boolean each) throws CommandSyntaxException {
        ServerPlayer p = ((CommandSourceStack)c.getSource()).getPlayerOrException();
        ItemStack proto = ItemArgument.getItem(c, "item").createItemStack(1);
        int out = NpcTpCommand.npcsOf(p).size();
        int count = !each && out != 0 ? (total + out - 1) / out : total;
        int npcs = NpcBrain.giveToNpcs(p, proto, count);
        BlockPos pd = NpcRodCommand.existing(p.level(), p);
        if (pd != null && p.level().getBlockEntity(pd) instanceof PearlDropBlockEntity be) {
            int left = count;
            List<ItemStack> inv = be.getInventory();

            for (int i = 0; i < inv.size() && left > 0; i++) {
                ItemStack s = inv.get(i);
                if (s.isEmpty()) {
                    int n = Math.min(left, proto.getMaxStackSize());
                    inv.set(i, proto.copyWithCount(n));
                    left -= n;
                } else if (ItemStack.isSameItemSameComponents(s, proto) && s.getCount() < s.getMaxStackSize()) {
                    int n = Math.min(left, s.getMaxStackSize() - s.getCount());
                    s.grow(n);
                    left -= n;
                }
            }

            be.setChanged();
        }

        ((CommandSourceStack)c.getSource())
            .sendSuccess(
                () -> Component.literal(
                        "Gave "
                            + count
                            + " "
                            + proto.getHoverName().getString()
                            + " to each of "
                            + npcs
                            + " NPCs ("
                            + count * npcs
                            + " total)"
                            + (pd != null ? " and " + count + " to their Pearl Drop's starting inventory" : "")
                    )
                    .withStyle(ChatFormatting.AQUA),
                false
            );
        return npcs;
    }

    static Set<Block> sourcesFor(Item item) {
        Set<Block> out = new HashSet<>();
        Block self = Block.byItem(item);
        if (self != Blocks.AIR) {
            out.add(self);
        }

        String id = BuiltInRegistries.ITEM.getKey(item).getPath();
        switch (id) {
            case "cobblestone":
                out.add(Blocks.STONE);
                break;
            case "cobbled_deepslate":
                out.add(Blocks.DEEPSLATE);
                break;
            case "dirt":
                out.add(Blocks.GRASS_BLOCK);
                out.add(Blocks.COARSE_DIRT);
        }

        return out;
    }

    private NpcBuild() {
    }

    record LivingRef(UUID npc) {
    }

    public static final class Plan {
        final UUID owner;
        final List<NpcBuild.Task> tasks = new ArrayList<>();
        final Map<BlockPos, NpcBuild.LivingRef> claimed = new HashMap<>();
        final Map<Item, Long> warned = new HashMap<>();
        final Map<BlockPos, Integer> fails = new HashMap<>();
        final Set<BlockPos> scaffold = new HashSet<>();
        ServerLevel level;
        Set<Item> materials = new HashSet<>();
        int workers;
        boolean supplied;
        long lastProgress;
        final Set<BlockPos> footprint = new HashSet<>();
        private Set<BlockPos> open;
        private int openSize = -1;

        Set<BlockPos> openPositions() {
            if (this.open == null || this.openSize != this.tasks.size()) {
                this.open = new HashSet<>();

                for (NpcBuild.Task t : this.tasks) {
                    if (!t.state().isAir()) {
                        this.open.add(t.pos());
                    }
                }

                this.openSize = this.tasks.size();
            }

            return this.open;
        }

        Plan(UUID owner) {
            this.owner = owner;
        }
    }

    public record Task(BlockPos pos, BlockState state) {
    }
}
