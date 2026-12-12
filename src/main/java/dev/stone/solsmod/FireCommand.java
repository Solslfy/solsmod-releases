package dev.stone.solsmod;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.ArgumentBuilder;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.zack858.orbitalstrikewemmbu.OrbitalStrikeLogic;
import com.zack858.orbitalstrikewemmbu.PortalCannon;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.world.level.levelgen.Heightmap.Types;

public final class FireCommand {
    public static void register(CommandDispatcher<CommandSourceStack> d) {
        LiteralArgumentBuilder<CommandSourceStack> root = (LiteralArgumentBuilder<CommandSourceStack>)Commands.literal("solsmod-fire")
            .requires(s -> s.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER));
        add(root, "stab", 0, 0, (c, l, g, a, b) -> OrbitalStrikeLogic.summonStab(l, g.getX(), g.getZ(), g.getY()));
        add(root, "nuke", 1, 10, (c, l, g, a, b) -> OrbitalStrikeLogic.summonNuke(l, g.getX(), g.getY() + 72, g.getZ(), a));
        add(root, "withernuke", 1, 10, (c, l, g, a, b) -> OrbitalStrikeLogic.summonWitherNuke(l, g.getX(), g.getY(), g.getZ(), a));
        add(root, "witherstab", 0, 0, (c, l, g, a, b) -> OrbitalStrikeLogic.summonWitherStab(l, g.getX(), g.getY(), g.getZ()));
        add(root, "minecart", 1, 4, (c, l, g, a, b) -> OrbitalStrikeLogic.summonMinecartNuke(l, g.getX(), g.getY(), g.getZ(), a));
        add(root, "portal", 2, 250, (c, l, g, a, b) -> PortalCannon.fire(l, g.getX(), g.getZ(), a, b <= 0 ? 4 : b));
        LiteralArgumentBuilder<CommandSourceStack> mob = Commands.literal("mob");
        RequiredArgumentBuilder<CommandSourceStack, String> type = Commands.argument("mob_type", StringArgumentType.word());
        type.then(where(Commands.literal("crosshair"), true, 1, 10, (c, l, g, a, b) -> mobs(c, g, a)));
        type.then(where(Commands.argument("pos", BlockPosArgument.blockPos()), false, 1, 10, (c, l, g, a, b) -> mobs(c, g, a)));
        root.then(mob.then(type));
        d.register(root);
    }

    private static void mobs(CommandContext<CommandSourceStack> c, BlockPos g, int amount) throws CommandSyntaxException {
        ServerPlayer p = ((CommandSourceStack)c.getSource()).getPlayerOrException();
        String t = StringArgumentType.getString(c, "mob_type");
        OrbitalStrikeLogic.summonMobsAt(p, t.contains(":") ? t : "minecraft:" + t, Math.max(1, amount), g);
    }

    private static void add(LiteralArgumentBuilder<CommandSourceStack> root, String kind, int nums, int def, FireCommand.Fire fire) {
        LiteralArgumentBuilder<CommandSourceStack> lit = Commands.literal(kind);
        lit.then(where(Commands.literal("crosshair"), true, nums, def, fire));
        lit.then(where(Commands.argument("pos", BlockPosArgument.blockPos()), false, nums, def, fire));
        root.then(lit);
    }

    private static <T extends ArgumentBuilder<CommandSourceStack, T>> T where(T node, boolean crosshair, int nums, int def, FireCommand.Fire fire) {
        node.executes(c -> go(c, crosshair, def, -1, fire));
        if (nums >= 1) {
            RequiredArgumentBuilder<CommandSourceStack, Integer> n1 = Commands.argument("n", IntegerArgumentType.integer(1, 1000));
            n1.executes(c -> go(c, crosshair, IntegerArgumentType.getInteger(c, "n"), -1, fire));
            if (nums >= 2) {
                n1.then(
                    Commands.argument("m", IntegerArgumentType.integer(1, 60))
                        .executes(c -> go(c, crosshair, IntegerArgumentType.getInteger(c, "n"), IntegerArgumentType.getInteger(c, "m"), fire))
                );
            }

            node.then(n1);
        }

        return node;
    }

    private static int go(CommandContext<CommandSourceStack> c, boolean crosshair, int a, int b, FireCommand.Fire fire) throws CommandSyntaxException {
        ServerLevel level = ((CommandSourceStack)c.getSource()).getLevel();
        BlockPos ground;
        if (crosshair) {
            ServerPlayer p = ((CommandSourceStack)c.getSource()).getPlayerOrException();
            ground = OrbitalStrikeLogic.aimOrSelf(p, 1000.0);
        } else {
            BlockPos p = BlockPosArgument.getLoadedBlockPos(c, "pos");
            int top = level.getHeight(Types.MOTION_BLOCKING_NO_LEAVES, p.getX(), p.getZ()) - 1;
            ground = new BlockPos(p.getX(), Math.min(p.getY(), top), p.getZ());
        }

        fire.at(c, level, ground, a, b);
        BlockPos at = ground;
        ((CommandSourceStack)c.getSource()).sendSuccess(() -> Component.literal("Fired at " + at.toShortString()).withStyle(ChatFormatting.GOLD), false);
        return 1;
    }

    private FireCommand() {
    }

    private interface Fire {
        void at(CommandContext<CommandSourceStack> var1, ServerLevel var2, BlockPos var3, int var4, int var5) throws CommandSyntaxException;
    }
}
