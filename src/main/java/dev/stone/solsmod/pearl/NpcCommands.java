package dev.stone.solsmod.pearl;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.DynamicCommandExceptionType;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import com.mojang.brigadier.tree.CommandNode;
import dev.stone.solsmod.SolsMod;
import dev.stone.solsmod.mixin.CommandSourceAccessor;
import dev.stone.solsmod.sub.Disguise;
import dev.stone.solsmod.sub.SubServers;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.function.Predicate;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.arguments.item.ItemArgument;
import net.minecraft.commands.arguments.item.ItemPredicateArgument;
import net.minecraft.commands.arguments.selector.EntitySelector;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.rcon.RconConsoleSource;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.decoration.Mannequin;
import net.minecraft.world.item.ItemStack;

/**
 * Pearl Drop NPCs in the game's own commands, by the name above their head, like a player: /kill, /tp, /effect, /damage,
 * /item and every other command that takes entities (CommandNamesMixin), and /give and /clear, which only know players.
 * With several NPCs of one name it's all of them, or the nearest where a command wants one. @a and @p stay real players.
 */
public final class NpcCommands {
    public static final DynamicCommandExceptionType PLAYERS_ONLY =
        new DynamicCommandExceptionType(name -> Component.literal(name + " is an NPC, and this command only works on real players"));
    /** The game stops at 100 stacks too. */
    private static final int MOST_STACKS = 100;

    /** A command's target: the name typed for it, or null when it's something else (@a, a UUID). */
    public interface Named {
        String solsmod$name();
    }

    private interface OnNpcs {
        int run(CommandContext<CommandSourceStack> c, List<Mannequin> npcs) throws CommandSyntaxException;
    }

    public static void register() {
        CommandRegistrationCallback.EVENT.register((d, ctx, env) -> {
            wrap(d, (c, npcs) -> give(c, npcs, 1), "give", "targets", "item");
            wrap(d, (c, npcs) -> give(c, npcs, IntegerArgumentType.getInteger(c, "count")), "give", "targets", "item", "count");
            wrap(d, (c, npcs) -> clear(c, npcs, s -> true, -1), "clear", "targets");
            wrap(d, (c, npcs) -> clear(c, npcs, ItemPredicateArgument.getItemPredicate(c, "item"), -1), "clear", "targets", "item");
            wrap(d, (c, npcs) -> clear(c, npcs, ItemPredicateArgument.getItemPredicate(c, "item"), IntegerArgumentType.getInteger(c, "maxCount")),
                "clear", "targets", "item", "maxCount");
        });
    }

    /** The game's own command does this instead when it's for NPCs. */
    private static void wrap(CommandDispatcher<CommandSourceStack> d, OnNpcs what, String... path) {
        CommandNode<CommandSourceStack> parent = d.getRoot();
        CommandNode<CommandSourceStack> node = null;
        for (String part : path) {
            parent = node == null ? parent : node;
            node = parent.getChild(part);
            if (node == null) {
                break;
            }
        }
        if (node == null || node.getCommand() == null) {
            SolsMod.LOGGER.warn("Couldn't make /{} work on NPCs", String.join(" ", path));
            return;
        }
        Command<CommandSourceStack> real = node.getCommand();
        // adding a part that's already there only replaces what it runs
        parent.addChild(node.createBuilder().executes(c -> {
            List<Mannequin> npcs = targets(c);
            if (npcs.isEmpty()) {
                return real.run(c);
            }
            npcs.forEach(NpcCommands::wake);
            return what.run(c, npcs);
        }).build());
    }

    private static List<Mannequin> targets(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        CommandSourceStack source = c.getSource();
        EntitySelector to = c.getArgument("targets", EntitySelector.class);
        String name = ((Named) to).solsmod$name();
        if (name != null) {
            return Disguise.find(source, name) != null ? List.of() : named(source, name);
        }
        // /execute as <NPC> run give @s
        return to.isSelfSelector() && isNpc(source.getEntity()) && !to.findEntities(source).isEmpty() ? List.of((Mannequin) source.getEntity()) : List.of();
    }

    private static boolean isNpc(Entity e) {
        return e instanceof Mannequin && e.entityTags().contains(PearlDrop.NPC_TAG);
    }

    /**
     * The loaded NPCs with this name (or its first 16 letters: what the tab list shows, and the most a command takes),
     * nearest first, in the sub server (or lobby) the command is typed in. The console finds them everywhere.
     */
    public static List<Mannequin> named(CommandSourceStack source, String name) {
        CommandSource from = ((CommandSourceAccessor) source).solsmod$source();
        boolean everywhere = from instanceof MinecraftServer || from instanceof RconConsoleSource;
        String group = SubServers.groupOf(source.getLevel());
        List<Mannequin> found = new ArrayList<>();
        for (ServerLevel level : source.getServer().getAllLevels()) {
            if (!everywhere && !SubServers.groupOf(level).equals(group)) {
                continue;
            }
            for (Entity e : level.getAllEntities()) {
                if (isNpc(e) && e.isAlive() && e.getCustomName() != null && called(e.getCustomName().getString(), name)) {
                    found.add((Mannequin) e);
                }
            }
        }
        found.sort(Comparator.comparingDouble(m -> m.level() == source.getLevel() ? m.distanceToSqr(source.getPosition()) : Double.MAX_VALUE));
        return found;
    }

    /** For an NPC a command is about to change: what changed shows right away. The others with its name keep resting. */
    public static void wake(Entity e) {
        if (e instanceof NpcCrowd.Member npc) {
            npc.solsmod$happened();
        }
    }

    private static boolean called(String npc, String name) {
        return npc.equalsIgnoreCase(name) || npc.length() > 16 && npc.substring(0, 16).equalsIgnoreCase(name);
    }

    private static int give(CommandContext<CommandSourceStack> c, List<Mannequin> npcs, int count) throws CommandSyntaxException {
        ItemStack one = ItemArgument.getItem(c, "item").createItemStack(1);
        int size = one.getMaxStackSize();
        if (count > size * MOST_STACKS) {
            c.getSource().sendFailure(Component.translatable("commands.give.failed.toomanyitems", size * MOST_STACKS, one.getDisplayName()));
            return 0;
        }
        for (Mannequin npc : npcs) {
            for (int left = count; left > 0; left -= size) {
                give(npc, one.copyWithCount(Math.min(size, left)));
            }
            npc.level().playSound(null, npc.getX(), npc.getY(), npc.getZ(), SoundEvents.ITEM_PICKUP, SoundSource.PLAYERS, 0.2F,
                ((npc.getRandom().nextFloat() - npc.getRandom().nextFloat()) * 0.7F + 1.0F) * 2.0F);
        }
        c.getSource().sendSuccess(() -> npcs.size() == 1
            ? Component.translatable("commands.give.success.single", count, one.getDisplayName(), npcs.getFirst().getDisplayName())
            : Component.translatable("commands.give.success.multiple", count, one.getDisplayName(), npcs.size()), true);
        return npcs.size();
    }

    /** Into its empty hand when it's something to hold, else with what it carries. What doesn't fit falls at its feet. */
    private static void give(Mannequin npc, ItemStack stack) {
        boolean holds = stack.isDamageableItem() && !stack.has(DataComponents.EQUIPPABLE) || stack.has(DataComponents.DEATH_PROTECTION);
        if (holds && npc.getMainHandItem().isEmpty()) {
            npc.setItemSlot(EquipmentSlot.MAINHAND, stack);
            return;
        }
        ItemStack rest = NpcInventory.add(npc, stack);
        if (!rest.isEmpty()) {
            npc.spawnAtLocation((ServerLevel) npc.level(), rest);
        }
    }

    /** Takes up to this many of each NPC's items, worn ones too (-1: all, 0: only counts them), as the game does. */
    private static int clear(CommandContext<CommandSourceStack> c, List<Mannequin> npcs, Predicate<ItemStack> what, int most) throws CommandSyntaxException {
        int total = 0;
        for (Mannequin npc : npcs) {
            int taken = 0;
            List<ItemStack> carried = NpcInventory.of(npc);
            for (int i = 0; i < carried.size(); i++) {
                ItemStack s = carried.get(i);
                int n = matching(s, what, most, taken);
                if (n > 0 && most != 0) {
                    carried.set(i, n == s.getCount() ? ItemStack.EMPTY : s.copyWithCount(s.getCount() - n));
                }
                taken += n;
            }
            for (EquipmentSlot slot : NpcGearMenu.SLOTS) {
                ItemStack s = npc.getItemBySlot(slot);
                int n = matching(s, what, most, taken);
                if (n > 0 && most != 0) {
                    npc.setItemSlot(slot, n == s.getCount() ? ItemStack.EMPTY : s.copyWithCount(s.getCount() - n));
                }
                taken += n;
            }
            total += taken;
        }
        if (total == 0) {
            throw new SimpleCommandExceptionType(npcs.size() == 1 ? Component.translatable("clear.failed.single", npcs.getFirst().getName())
                : Component.translatable("clear.failed.multiple", npcs.size())).create();
        }
        int n = total;
        String key = most == 0 ? "commands.clear.test." : "commands.clear.success.";
        c.getSource().sendSuccess(() -> npcs.size() == 1 ? Component.translatable(key + "single", n, npcs.getFirst().getDisplayName())
            : Component.translatable(key + "multiple", n, npcs.size()), true);
        return n;
    }

    private static int matching(ItemStack s, Predicate<ItemStack> what, int most, int taken) {
        if (s.isEmpty() || !what.test(s)) {
            return 0;
        }
        return most > 0 ? Math.min(s.getCount(), most - taken) : s.getCount();
    }

    private NpcCommands() {
    }
}
