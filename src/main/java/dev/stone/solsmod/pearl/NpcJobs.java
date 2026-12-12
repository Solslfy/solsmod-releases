package dev.stone.solsmod.pearl;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;

public final class NpcJobs {
    private static final int RADIUS = 32;

    public static void register(CommandDispatcher<CommandSourceStack> d) {
        d.register(
            (LiteralArgumentBuilder)((LiteralArgumentBuilder)((LiteralArgumentBuilder)Commands.literal("npc-mine")
                        .requires(s -> s.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER)))
                    .then(
                        Commands.literal("stop")
                            .executes(
                                c -> {
                                    int n = NpcBrain.stopJobs(((CommandSourceStack)c.getSource()).getPlayerOrException().getUUID());
                                    ((CommandSourceStack)c.getSource())
                                        .sendSuccess(() -> Component.literal("Stopped " + n + " NPCs mining").withStyle(ChatFormatting.YELLOW), false);
                                    return n;
                                }
                            )
                    ))
                .then(
                    ((RequiredArgumentBuilder)Commands.argument("block", StringArgumentType.word()).executes(c -> start(c, 16, 5)))
                        .then(
                            ((RequiredArgumentBuilder)Commands.argument("count", IntegerArgumentType.integer(1, 2000))
                                    .executes(c -> start(c, IntegerArgumentType.getInteger(c, "count"), 5)))
                                .then(
                                    Commands.argument("npcs", IntegerArgumentType.integer(1, 500))
                                        .executes(c -> start(c, IntegerArgumentType.getInteger(c, "count"), IntegerArgumentType.getInteger(c, "npcs")))
                                )
                        )
                )
        );
    }

    private static int start(CommandContext<CommandSourceStack> c, int count, int npcs) throws CommandSyntaxException {
        ServerPlayer p = ((CommandSourceStack)c.getSource()).getPlayerOrException();
        String name = StringArgumentType.getString(c, "block").toLowerCase(Locale.ROOT).replace("minecraft:", "");
        Set<Block> blocks = resolve(name);
        if (blocks.isEmpty()) {
            ((CommandSourceStack)c.getSource())
                .sendFailure(Component.literal("Unknown block: " + name + " (use a block id like diamond_ore, or an ore name like diamond)"));
            return 0;
        } else {
            List<BlockPos> spots = scan(p.level(), p.blockPosition(), blocks);
            if (spots.isEmpty()) {
                ((CommandSourceStack)c.getSource()).sendFailure(Component.literal("No " + name + " within 32 blocks of you (all the way up and down)"));
                return 0;
            } else {
                NpcJobs.Job job = new NpcJobs.Job(p.getUUID(), blocks, spots, count, name);
                int sent = NpcBrain.assignJob(p, job, npcs);
                if (sent == 0) {
                    ((CommandSourceStack)c.getSource())
                        .sendFailure(Component.literal("You don't have any NPCs here (they're the ones that fight/follow for you)"));
                    return 0;
                } else {
                    ((CommandSourceStack)c.getSource())
                        .sendSuccess(
                            () -> Component.literal(
                                    "Sent " + sent + " NPCs to mine " + count + " " + name + " (" + spots.size() + " found nearby). They'll bring it to you."
                                )
                                .withStyle(ChatFormatting.AQUA),
                            false
                        );
                    return sent;
                }
            }
        }
    }

    static Set<Block> resolve(String name) {
        Set<Block> out = new HashSet<>();

        for (String n : List.of(name, name + "_ore", "deepslate_" + name, "deepslate_" + name + "_ore", "nether_" + name + "_ore")) {
            Identifier id = Identifier.tryParse("minecraft:" + n);
            if (id != null) {
                BuiltInRegistries.BLOCK.getOptional(id).ifPresent(b -> {
                    if (b != Blocks.AIR) {
                        out.add(b);
                    }
                });
            }
        }

        if (name.equals("netherite") || name.equals("debris")) {
            out.add(Blocks.ANCIENT_DEBRIS);
        }

        if (out.stream().anyMatch(b -> BuiltInRegistries.BLOCK.getKey(b).getPath().endsWith("_ore"))) {
            out.removeIf(b -> !BuiltInRegistries.BLOCK.getKey(b).getPath().endsWith("_ore"));
        }

        return out;
    }

    static List<BlockPos> scan(ServerLevel level, BlockPos center, Set<Block> blocks) {
        List<BlockPos> found = new ArrayList<>();
        int cx0 = center.getX() - 32 >> 4;
        int cx1 = center.getX() + 32 >> 4;
        int cz0 = center.getZ() - 32 >> 4;
        int cz1 = center.getZ() + 32 >> 4;

        for (int cx = cx0; cx <= cx1; cx++) {
            for (int cz = cz0; cz <= cz1; cz++) {
                LevelChunk chunk = level.getChunk(cx, cz);
                LevelChunkSection[] sections = chunk.getSections();

                for (int i = 0; i < sections.length; i++) {
                    LevelChunkSection sec = sections[i];
                    if (!sec.hasOnlyAir() && sec.getStates().maybeHas(st -> blocks.contains(st.getBlock()))) {
                        int baseY = level.getSectionYFromSectionIndex(i) << 4;

                        for (int y = 0; y < 16; y++) {
                            for (int z = 0; z < 16; z++) {
                                for (int x = 0; x < 16; x++) {
                                    if (blocks.contains(sec.getBlockState(x, y, z).getBlock())) {
                                        BlockPos pos = new BlockPos((cx << 4) + x, baseY + y, (cz << 4) + z);
                                        if (Math.abs(pos.getX() - center.getX()) <= 32 && Math.abs(pos.getZ() - center.getZ()) <= 32) {
                                            found.add(pos);
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        found.sort(Comparator.comparingDouble(b -> b.distSqr(center)));
        return (List<BlockPos>)(found.size() > 4000 ? new ArrayList<>(found.subList(0, 4000)) : found);
    }

    private NpcJobs() {
    }

    public static final class Job {
        final UUID owner;
        final Set<Block> blocks;
        final ArrayDeque<BlockPos> spots;
        int remaining;
        final List<ItemStack> bag = new ArrayList<>();
        final String what;

        Job(UUID owner, Set<Block> blocks, List<BlockPos> spots, int remaining, String what) {
            this.owner = owner;
            this.blocks = blocks;
            this.spots = new ArrayDeque<>(spots);
            this.remaining = remaining;
            this.what = what;
        }
    }
}
