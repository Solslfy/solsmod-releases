package dev.stone.solsmod.pearl;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.Mannequin;
import net.minecraft.world.phys.Vec3;

public final class NpcTpCommand {
    public static void register(CommandDispatcher<CommandSourceStack> d) {
        d.register(
            (LiteralArgumentBuilder)((LiteralArgumentBuilder)((LiteralArgumentBuilder)Commands.literal("npc-tp")
                        .requires(s -> s.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER)))
                    .executes(c -> run(c, Integer.MAX_VALUE, null)))
                .then(
                    ((RequiredArgumentBuilder)Commands.argument("count", IntegerArgumentType.integer(1))
                            .executes(c -> run(c, IntegerArgumentType.getInteger(c, "count"), null)))
                        .then(
                            Commands.argument("to", EntityArgument.player())
                                .executes(c -> run(c, IntegerArgumentType.getInteger(c, "count"), EntityArgument.getPlayer(c, "to")))
                        )
                )
        );
    }

    private static int run(CommandContext<CommandSourceStack> c, int count, ServerPlayer to) throws CommandSyntaxException {
        ServerPlayer me = ((CommandSourceStack)c.getSource()).getPlayerOrException();
        ServerPlayer dest = to != null ? to : me;
        List<Mannequin> npcs = npcsOf(me);
        if (npcs.isEmpty()) {
            ((CommandSourceStack)c.getSource()).sendFailure(Component.literal("You have no NPCs out right now (spawn some with your Pearl Drop rod first)."));
            return 0;
        } else {
            ServerLevel level = dest.level();
            Vec3 at = dest.position();
            npcs.sort(Comparator.comparingDouble(nx -> nx.level() == level ? nx.distanceToSqr(at) : Double.MAX_VALUE));
            int moved = 0;
            int n = Math.min(count, npcs.size());

            for (int i = 0; i < n; i++) {
                Mannequin npc = npcs.get(i);
                double ring = 1.5 + 1.2 * Math.floor(i / 8.0);
                double a = i % 8 * Math.PI / 4.0 + Math.floor(i / 8.0) * 0.4;
                Vec3 spot = safeSpot(level, at.x + Math.cos(a) * ring, at.y, at.z + Math.sin(a) * ring, at);
                npc.stopRiding();
                npc.setDeltaMovement(Vec3.ZERO);
                npc.fallDistance = 0.0;
                if (npc.teleportTo(level, spot.x, spot.y, spot.z, Set.of(), dest.getYRot(), 0.0F, true)) {
                    moved++;
                    NpcBrain.teleported(level.getEntity(npc.getUUID()) instanceof Mannequin m ? m : npc);
                }
            }

            int total = moved;
            ((CommandSourceStack)c.getSource())
                .sendSuccess(() -> Component.literal("Teleported " + total + " NPC" + (total == 1 ? "" : "s") + " to " + dest.getGameProfile().name()), true);
            return moved;
        }
    }

    static List<Mannequin> npcsOf(ServerPlayer owner) {
        String tag = "solsmod_pd_owner:" + owner.getUUID();
        List<Mannequin> out = new ArrayList<>();
        List<Mannequin> unowned = new ArrayList<>();

        for (ServerLevel l : owner.level().getServer().getAllLevels()) {
            for (Entity e : l.getAllEntities()) {
                if (e instanceof Mannequin m && m.isAlive() && m.entityTags().contains("solsmod_npc")) {
                    UUID o = NpcBrain.ownerOf(m);
                    if (m.entityTags().contains(tag)) {
                        out.add(m);
                    } else if (o == null) {
                        unowned.add(m);
                    }
                }
            }
        }

        out.addAll(unowned);
        return out;
    }

    private static Vec3 safeSpot(ServerLevel level, double x, double y, double z, Vec3 fallback) {
        BlockPos base = BlockPos.containing(x, y, z);

        for (int dy : new int[]{0, 1, -1, 2, -2, 3}) {
            BlockPos p = base.above(dy);
            if (NpcPath.standable(level, p)) {
                return new Vec3(x, p.getY(), z);
            }
        }

        return fallback;
    }

    private NpcTpCommand() {
    }
}
