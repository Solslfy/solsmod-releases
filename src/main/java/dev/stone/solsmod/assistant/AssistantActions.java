package dev.stone.solsmod.assistant;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.zack858.orbitalstrikewemmbu.OrbitalStrikeLogic;
import dev.stone.eventdetector.EventDetectorBlock;
import dev.stone.eventdetector.ModComponents;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.HitResult.Type;

public final class AssistantActions {
    private static boolean rodFights = true;
    private static long lastRodFight;

    public static void register(CommandDispatcher<CommandSourceStack> d) {
        d.register(
            (LiteralArgumentBuilder)((LiteralArgumentBuilder)((LiteralArgumentBuilder)((LiteralArgumentBuilder)((LiteralArgumentBuilder)Commands.literal(
                                    "assistant-use"
                                )
                                .requires(s -> s.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER)))
                            .then(Commands.literal("look").then(Commands.argument("item", StringArgumentType.greedyString()).executes(c -> {
                                ServerPlayer owner = ((CommandSourceStack)c.getSource()).getPlayerOrException();
                                BlockPos aim = OrbitalStrikeLogic.aimOrSelf(owner, 500.0);
                                return report(c, use(owner, Vec3.atCenterOf(aim).add(0.0, 0.5, 0.0), StringArgumentType.getString(c, "item")));
                            }))))
                        .then(Commands.literal("me").then(Commands.argument("item", StringArgumentType.greedyString()).executes(c -> {
                            ServerPlayer owner = ((CommandSourceStack)c.getSource()).getPlayerOrException();
                            return report(c, use(owner, owner.position(), StringArgumentType.getString(c, "item")));
                        }))))
                    .then(
                        Commands.literal("at")
                            .then(
                                Commands.argument("pos", BlockPosArgument.blockPos())
                                    .then(Commands.argument("item", StringArgumentType.greedyString()).executes(c -> {
                                        ServerPlayer owner = ((CommandSourceStack)c.getSource()).getPlayerOrException();
                                        BlockPos p = BlockPosArgument.getBlockPos(c, "pos");
                                        return report(c, use(owner, Vec3.atCenterOf(p).add(0.0, 0.5, 0.0), StringArgumentType.getString(c, "item")));
                                    }))
                            )
                    ))
                .then(
                    Commands.literal("on")
                        .then(
                            Commands.argument("target", EntityArgument.entity())
                                .then(Commands.argument("item", StringArgumentType.greedyString()).executes(c -> {
                                    ServerPlayer owner = ((CommandSourceStack)c.getSource()).getPlayerOrException();
                                    Entity t = EntityArgument.getEntity(c, "target");
                                    return report(c, use(owner, t.position(), StringArgumentType.getString(c, "item")));
                                }))
                        )
                )
        );
        d.register(
            (LiteralArgumentBuilder)((LiteralArgumentBuilder)Commands.literal("assistant-link")
                    .requires(s -> s.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER)))
                .then(
                    Commands.argument("pos", BlockPosArgument.blockPos())
                        .then(
                            Commands.argument("item", StringArgumentType.greedyString())
                                .executes(
                                    c -> report(
                                        c,
                                        link(
                                            ((CommandSourceStack)c.getSource()).getPlayerOrException(),
                                            BlockPosArgument.getBlockPos(c, "pos"),
                                            StringArgumentType.getString(c, "item")
                                        )
                                    )
                                )
                        )
                )
        );
        d.register(
            (LiteralArgumentBuilder)((LiteralArgumentBuilder)((LiteralArgumentBuilder)Commands.literal("assistant-rods")
                        .requires(s -> s.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER)))
                    .then(Commands.literal("on").executes(c -> {
                        rodFights = true;
                        return report(c, "The Assistant will use its attack rods on big threats by itself");
                    })))
                .then(Commands.literal("off").executes(c -> {
                    rodFights = false;
                    return report(c, "The Assistant won't use attack rods by itself (only when you ask)");
                }))
        );
    }

    private static int report(CommandContext<CommandSourceStack> c, String msg) {
        boolean bad = msg.startsWith("!");
        String text = bad ? msg.substring(1) : msg;
        if (bad) {
            ((CommandSourceStack)c.getSource()).sendFailure(Component.literal(text));
            return 0;
        } else {
            ((CommandSourceStack)c.getSource()).sendSuccess(() -> Component.literal(text), false);
            return 1;
        }
    }

    static int find(ServerPlayer a, String what) {
        String w = what.toLowerCase(Locale.ROOT).replace("minecraft:", "").strip();
        Inventory inv = a.getInventory();
        int best = -1;

        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack st = inv.getItem(i);
            if (!st.isEmpty()) {
                String name = st.getHoverName().getString().toLowerCase(Locale.ROOT);
                String id = BuiltInRegistries.ITEM.getKey(st.getItem()).getPath();
                if (name.equals(w) || id.equals(w.replace(' ', '_'))) {
                    return i;
                }

                if (best < 0 && (name.contains(w) || id.contains(w.replace(' ', '_')))) {
                    best = i;
                }
            }
        }

        return best;
    }

    private static ItemStack hold(ServerPlayer a, int slot) {
        Inventory inv = a.getInventory();
        int sel = inv.getSelectedSlot();
        if (slot != sel) {
            ItemStack held = inv.getItem(sel);
            inv.setItem(sel, inv.getItem(slot));
            inv.setItem(slot, held);
        }

        return a.getMainHandItem();
    }

    private static void face(ServerPlayer a, Vec3 target) {
        Vec3 eye = a.getEyePosition();
        double dx = target.x - eye.x;
        double dy = target.y - eye.y;
        double dz = target.z - eye.z;
        float yaw = (float)(Mth.atan2(dz, dx) * (180.0 / Math.PI)) - 90.0F;
        float pitch = (float)(-Mth.atan2(dy, Math.sqrt(dx * dx + dz * dz)) * (180.0 / Math.PI));
        a.setYRot(yaw);
        a.setYHeadRot(yaw);
        a.setYBodyRot(yaw);
        a.setXRot(pitch);
        a.yRotO = yaw;
        a.xRotO = pitch;
    }

    public static String use(ServerPlayer owner, Vec3 target, String what) {
        ServerPlayer a = Assistant.current();
        if (a == null) {
            return "!The Assistant isn't here (turn it on with solsmod-setting assistant true)";
        } else {
            int slot = find(a, what);
            if (slot < 0) {
                return "!The Assistant has no '"
                    + what
                    + "'. Give it one first, e.g. execute as Assistant run solsmod-give nuke (or give Assistant goat_horn).";
            } else {
                ServerLevel level = a.level();
                if (owner.level() != level) {
                    Assistant.comeTo(owner);
                    level = a.level();
                }

                if (!sees(a, target)) {
                    Vec3 spot = owner.getEyePosition().add(0.0, 2.5, 0.0);
                    a.teleportTo(level, spot.x, spot.y - a.getEyeHeight(), spot.z, Set.of(), a.getYRot(), a.getXRot(), true);
                    if (!sees(a, target)) {
                        Vec3 above = target.add(0.0, 30.0, 0.0);
                        a.teleportTo(level, above.x, above.y, above.z, Set.of(), a.getYRot(), a.getXRot(), true);
                    }
                }

                ItemStack stack = hold(a, slot);
                String name = stack.getHoverName().getString();
                face(a, target);
                if (a.fishing != null) {
                    a.gameMode.useItem(a, level, stack, InteractionHand.MAIN_HAND);
                }

                InteractionResult result = a.gameMode.useItem(a, level, a.getMainHandItem(), InteractionHand.MAIN_HAND);
                a.swing(InteractionHand.MAIN_HAND, true);
                return "The Assistant used its "
                    + name
                    + " at "
                    + BlockPos.containing(target).toShortString()
                    + (result.consumesAction() ? "" : " (nothing happened: it may need a cooldown or the right target)");
            }
        }
    }

    private static boolean sees(ServerPlayer a, Vec3 target) {
        if (a.getEyePosition().distanceTo(target) > 480.0) {
            return false;
        } else {
            face(a, target);
            HitResult hit = a.pick(500.0, 1.0F, false);
            return hit.getType() == Type.BLOCK && Vec3.atCenterOf(((BlockHitResult)hit).getBlockPos()).distanceTo(target) < 4.0;
        }
    }

    public static String link(ServerPlayer owner, BlockPos pos, String what) {
        ServerPlayer a = Assistant.current();
        if (a == null) {
            return "!The Assistant isn't here";
        } else {
            int slot = find(a, what);
            if (slot < 0) {
                return "!The Assistant has no '" + what + "' to link";
            } else {
                ServerLevel level = owner.level();
                BlockState state = level.getBlockState(pos);
                if (!(state.getBlock() instanceof EventDetectorBlock)) {
                    return "!There's no Event Detector at " + pos.toShortString();
                } else {
                    ItemStack stack = hold(a, slot);
                    face(a, Vec3.atCenterOf(pos));
                    ItemStack ownerHand = owner.getMainHandItem().copy();
                    owner.setItemInHand(InteractionHand.MAIN_HAND, stack);

                    try {
                        state.useItemOn(stack, level, owner, InteractionHand.MAIN_HAND, new BlockHitResult(Vec3.atCenterOf(pos), Direction.UP, pos, false));
                    } finally {
                        a.setItemInHand(InteractionHand.MAIN_HAND, owner.getMainHandItem().copy());
                        owner.setItemInHand(InteractionHand.MAIN_HAND, ownerHand);
                    }

                    a.swing(InteractionHand.MAIN_HAND, true);
                    List links = a.getMainHandItem().get(ModComponents.LINKED_DETECTORS);
                    return "Linked the Assistant's "
                        + a.getMainHandItem().getHoverName().getString()
                        + " to the Event Detector at "
                        + pos.toShortString()
                        + " ("
                        + (links == null ? 0 : links.size())
                        + " link(s) on it)";
                }
            }
        }
    }

    static void fightTick(ServerPlayer owner) {
        ServerPlayer a = Assistant.current();
        if (rodFights && a != null && owner != null && a.level() == owner.level()) {
            long now = a.level().getGameTime();
            if (now - lastRodFight >= 300L) {
                ServerLevel level = a.level();
                List<LivingEntity> hostiles = level.getEntitiesOfClass(
                    LivingEntity.class, owner.getBoundingBox().inflate(48.0), ex -> ex instanceof Enemy && ex.isAlive() && !(ex instanceof ServerPlayer)
                );
                if (!hostiles.isEmpty()) {
                    LivingEntity boss = null;

                    for (LivingEntity e : hostiles) {
                        if (e.getMaxHealth() >= 80.0F && (boss == null || e.getMaxHealth() > boss.getMaxHealth())) {
                            boss = e;
                        }
                    }

                    Vec3 target = null;
                    String rod = null;
                    if (boss != null) {
                        target = boss.position();
                        rod = firstOf(a, "wither stab", "stab shot", "nuke shot", "wither nuke");
                    } else if (hostiles.size() >= 8) {
                        Vec3 sum = Vec3.ZERO;

                        for (LivingEntity ex : hostiles) {
                            sum = sum.add(ex.position());
                        }

                        target = sum.scale(1.0 / hostiles.size());
                        rod = firstOf(a, "nuke shot", "wither nuke", "minecart nuke", "stab shot");
                    }

                    if (target != null && rod != null && !(target.distanceTo(owner.position()) < 16.0)) {
                        lastRodFight = now;
                        String r = use(owner, target, rod);
                        Assistant.sayLater(owner.level().getServer(), r.startsWith("!") ? null : "Incoming! " + r.replace("The Assistant used its", "Used my"));
                    }
                }
            }
        }
    }

    private static String firstOf(ServerPlayer a, String... names) {
        for (String n : names) {
            if (find(a, n) >= 0) {
                return n;
            }
        }

        return null;
    }

    private AssistantActions() {
    }
}
