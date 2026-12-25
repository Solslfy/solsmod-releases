package dev.stone.solsmod.pearl;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import dev.stone.solsmod.SolsMod;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.BiConsumer;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandBuildContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.item.ItemArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.enchantment.Enchantment;
import net.minecraft.world.item.enchantment.Enchantments;

public final class NpcRodCommand {
    private static final String[] PRESETS = new String[]{"none", "leather", "iron", "diamond", "netherite", "max"};

    public static void register(CommandDispatcher<CommandSourceStack> d) {
        d.register(
            (LiteralArgumentBuilder)((LiteralArgumentBuilder)((LiteralArgumentBuilder)Commands.literal("npc-rod")
                        .requires(s -> s.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER)))
                    .then(args(false)))
                .then(Commands.literal("new").then(args(true)))
        );
    }

    private static RequiredArgumentBuilder<CommandSourceStack, Integer> args(boolean fresh) {
        return (RequiredArgumentBuilder<CommandSourceStack, Integer>)((RequiredArgumentBuilder)Commands.argument("npcs", IntegerArgumentType.integer(1, 1000))
                .executes(c -> run(c, "none", "", fresh)))
            .then(
                ((RequiredArgumentBuilder)Commands.argument("gear", StringArgumentType.word()).suggests((c, b) -> {
                        for (String p : PRESETS) {
                            b.suggest(p);
                        }

                        return b.buildFuture();
                    }).executes(c -> run(c, StringArgumentType.getString(c, "gear"), "", fresh)))
                    .then(
                        Commands.argument("name", StringArgumentType.greedyString())
                            .executes(c -> run(c, StringArgumentType.getString(c, "gear"), StringArgumentType.getString(c, "name"), fresh))
                    )
            );
    }

    private static int run(CommandContext<CommandSourceStack> c, String gear, String name, boolean fresh) throws CommandSyntaxException {
        ServerPlayer p = ((CommandSourceStack)c.getSource()).getPlayerOrException();
        ServerLevel level = p.level();
        int n = IntegerArgumentType.getInteger(c, "npcs");
        gear = gear.toLowerCase(Locale.ROOT);
        if (!Arrays.asList(PRESETS).contains(gear)) {
            ((CommandSourceStack)c.getSource()).sendFailure(Component.literal("Gear must be one of: " + String.join(", ", PRESETS)));
            return 0;
        } else {
            BlockPos spot = fresh ? null : existing(level, p);
            boolean reused = spot != null;
            if (spot == null) {
                spot = findSpot(level, p);
                if (spot == null) {
                    ((CommandSourceStack)c.getSource()).sendFailure(Component.literal("No room next to you for the Pearl Drop block"));
                    return 0;
                }

                level.setBlockAndUpdate(spot, SolsMod.PEARL_DROP.defaultBlockState());
            }

            if (!(level.getBlockEntity(spot) instanceof PearlDropBlockEntity be)) {
                ((CommandSourceStack)c.getSource()).sendFailure(Component.literal("Couldn't place the Pearl Drop"));
                return 0;
            } else {
                be.setNpcCount(n, name.strip());
                be.setOwner(p.getUUID());
                ItemStack[] var19 = gearFor(level, gear);

                for (int count = 0; count < 6; count++) {
                    be.setGear(count, var19[count]);
                }

                if (!gear.equals("none")) {
                    String tier = switch (gear) {
                        case "leather" -> "stone";
                        case "max" -> "netherite";
                        default -> gear;
                    };
                    List<ItemStack> kit = new ArrayList<>(Collections.nCopies(36, ItemStack.EMPTY));
                    String[] tools = new String[]{"_pickaxe", "_shovel", "_axe"};

                    for (int i = 0; i < tools.length; i++) {
                        Optional<Item> item = BuiltInRegistries.ITEM.getOptional(Identifier.withDefaultNamespace(tier + tools[i]));
                        if (item.isPresent()) {
                            ItemStack t = new ItemStack(item.get());
                            if (gear.equals("max")) {
                                Registry<Enchantment> reg = level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT);
                                t.enchant(reg.getOrThrow(Enchantments.EFFICIENCY), 5);
                                t.enchant(reg.getOrThrow(Enchantments.UNBREAKING), 3);
                                t.enchant(reg.getOrThrow(Enchantments.MENDING), 1);
                            }

                            kit.set(i + 1, t);
                        }
                    }

                    kit.set(0, new ItemStack(Items.COBBLESTONE, 64));
                    kit.set(4, new ItemStack(gear.equals("max") ? Items.GOLDEN_CARROT : Items.COOKED_BEEF, 32));
                    kit.set(5, new ItemStack(Items.OAK_BOAT));
                    kit.set(9, new ItemStack(Items.COBBLESTONE, 64));
                    kit.set(10, new ItemStack(Items.DIRT, 64));

                    for (int ix = 0; ix < 36; ix++) {
                        be.getInventory().set(ix, kit.get(ix));
                    }

                    be.setChanged();
                }

                if (!holdsRodFor(p, spot)) {
                    ItemStack rod = new ItemStack(Items.FISHING_ROD);
                    PearlDropBlock.linkRod(rod, level, spot);
                    rod.set(DataComponents.CUSTOM_NAME, PearlDrop.rodName(rod));
                    ItemStack held = p.getMainHandItem().copy();
                    p.setItemInHand(InteractionHand.MAIN_HAND, rod);
                    if (!held.isEmpty() && !p.getInventory().add(held)) {
                        p.drop(held, false);
                    }
                }

                BlockPos at = spot;
                String gearName = gear;
                boolean wasReused = reused;
                ((CommandSourceStack)c.getSource())
                    .sendSuccess(
                        () -> Component.literal(
                                "NPC rod ready: "
                                    + n
                                    + (n == 1 ? " NPC" : " NPCs")
                                    + ", "
                                    + gearName
                                    + " gear. Pearl Drop "
                                    + (wasReused ? "updated" : "placed")
                                    + " at "
                                    + at.toShortString()
                            )
                            .withStyle(ChatFormatting.LIGHT_PURPLE),
                        false
                    );
                return 1;
            }
        }
    }

    static BlockPos existing(ServerLevel level, ServerPlayer p) {
        int size = p.getInventory().getContainerSize();
        int held = p.getInventory().getSelectedSlot();

        for (int k = -1; k < size; k++) {
            int i = k < 0 ? held : k;
            ItemStack st = p.getInventory().getItem(i);
            if (st.is(Items.FISHING_ROD) && PearlDrop.isLinkedRod(st)) {
                CompoundTag tag = st.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
                if (tag.getStringOr("pearl_drop_dim", "").equals(level.dimension().identifier().toString())) {
                    BlockPos b = new BlockPos(tag.getIntOr("pearl_drop_x", 0), tag.getIntOr("pearl_drop_y", 0), tag.getIntOr("pearl_drop_z", 0));
                    if (level.getBlockEntity(b) instanceof PearlDropBlockEntity) {
                        return b;
                    }
                }
            }
        }

        BlockPos base = p.blockPosition();

        for (BlockPos q : BlockPos.betweenClosed(base.offset(-6, -3, -6), base.offset(6, 3, 6))) {
            if (level.getBlockEntity(q) instanceof PearlDropBlockEntity) {
                return q.immutable();
            }
        }

        return null;
    }

    private static boolean holdsRodFor(ServerPlayer p, BlockPos spot) {
        for (int i = 0; i < p.getInventory().getContainerSize(); i++) {
            ItemStack st = p.getInventory().getItem(i);
            if (st.is(Items.FISHING_ROD) && PearlDrop.isLinkedRod(st)) {
                CompoundTag tag = st.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
                if (tag.getIntOr("pearl_drop_x", 0) == spot.getX()
                    && tag.getIntOr("pearl_drop_y", 0) == spot.getY()
                    && tag.getIntOr("pearl_drop_z", 0) == spot.getZ()) {
                    return true;
                }
            }
        }

        return false;
    }

    public static void registerGear(CommandDispatcher<CommandSourceStack> d, CommandBuildContext ctx) {
        String[] slots = new String[]{"head", "chest", "legs", "feet", "mainhand", "offhand"};
        LiteralArgumentBuilder<CommandSourceStack> root = (LiteralArgumentBuilder<CommandSourceStack>)Commands.literal("npc-gear")
            .requires(s -> s.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER));

        for (int i = 0; i < slots.length; i++) {
            int idx = i;
            root.then(
                ((LiteralArgumentBuilder)Commands.literal(slots[i]).then(Commands.literal("none").executes(c -> setGear(c, idx, ItemStack.EMPTY))))
                    .then(Commands.argument("item", ItemArgument.item(ctx)).executes(c -> setGear(c, idx, ItemArgument.getItem(c, "item").createItemStack(1))))
            );
        }

        d.register(root);
    }

    private static int setGear(CommandContext<CommandSourceStack> c, int slot, ItemStack stack) throws CommandSyntaxException {
        ServerPlayer p = ((CommandSourceStack)c.getSource()).getPlayerOrException();
        BlockPos at = existing(p.level(), p);
        boolean block = at != null && p.level().getBlockEntity(at) instanceof PearlDropBlockEntity;
        int live = NpcBrain.equipNpcs(p, NpcGearMenu.SLOTS[slot], stack, block ? PearlDrop.blockTag(p.level(), at) : null);
        if (block) {
            ((PearlDropBlockEntity)p.level().getBlockEntity(at)).setGear(slot, stack);
        }

        if (live == 0 && !block) {
            ((CommandSourceStack)c.getSource())
                .sendFailure(Component.literal("No NPCs out and no Pearl Drop found (hold its rod, or stand within 6 blocks of it)"));
            return 0;
        } else {
            ((CommandSourceStack)c.getSource())
                .sendSuccess(
                    () -> Component.literal(
                            "NPC gear set: "
                                + (stack.isEmpty() ? "empty" : stack.getHoverName().getString())
                                + " ("
                                + live
                                + " NPCs out now"
                                + (block ? " + new ones from the Pearl Drop" : "")
                                + ")"
                        )
                        .withStyle(ChatFormatting.LIGHT_PURPLE),
                    false
                );
            return 1;
        }
    }

    private static BlockPos findSpot(ServerLevel level, ServerPlayer p) {
        BlockPos base = p.blockPosition();
        if (!p.onGround()) {
            BlockPos air = freeNextTo(level, p);
            if (air != null) {
                return air;
            }
        }

        for (int r = 1; r <= 3; r++) {
            for (int dx = -r; dx <= r; dx++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) == r) {
                        for (int dy = 0; dy >= -1; dy--) {
                            BlockPos q = base.offset(dx, dy, dz);
                            if (level.getBlockState(q).canBeReplaced()
                                && level.getFluidState(q).isEmpty()
                                && !level.getBlockState(q.below()).getCollisionShape(level, q.below()).isEmpty()) {
                                return q;
                            }
                        }
                    }
                }
            }
        }

        return freeNextTo(level, p);
    }

    private static BlockPos freeNextTo(ServerLevel level, ServerPlayer p) {
        BlockPos base = p.blockPosition();
        Direction f = p.getDirection();
        Direction[] order = new Direction[]{f, f.getClockWise(), f.getCounterClockWise(), f.getOpposite()};

        for (int r = 1; r <= 2; r++) {
            for (Direction d : order) {
                for (int dy : new int[]{0, 1, -1}) {
                    BlockPos q = base.relative(d, r).above(dy);
                    if (level.getBlockState(q).canBeReplaced() && level.getFluidState(q).isEmpty()) {
                        return q;
                    }
                }
            }
        }

        return null;
    }

    private static ItemStack[] gearFor(ServerLevel level, String preset) {
        Item[] items = switch (preset) {
            case "leather" -> new Item[]{Items.LEATHER_HELMET, Items.LEATHER_CHESTPLATE, Items.LEATHER_LEGGINGS, Items.LEATHER_BOOTS, Items.WOODEN_SWORD, null};
            case "iron" -> new Item[]{Items.IRON_HELMET, Items.IRON_CHESTPLATE, Items.IRON_LEGGINGS, Items.IRON_BOOTS, Items.IRON_SWORD, Items.SHIELD};
            case "diamond" -> new Item[]{
                Items.DIAMOND_HELMET, Items.DIAMOND_CHESTPLATE, Items.DIAMOND_LEGGINGS, Items.DIAMOND_BOOTS, Items.DIAMOND_SWORD, Items.SHIELD
            };
            case "netherite", "max" -> new Item[]{
                Items.NETHERITE_HELMET, Items.NETHERITE_CHESTPLATE, Items.NETHERITE_LEGGINGS, Items.NETHERITE_BOOTS, Items.NETHERITE_SWORD, Items.SHIELD
            };
            default -> new Item[6];
        };
        ItemStack[] out = new ItemStack[6];

        for (int i = 0; i < 6; i++) {
            out[i] = items[i] == null ? ItemStack.EMPTY : new ItemStack(items[i]);
        }

        if (preset.equals("max")) {
            Registry<Enchantment> reg = level.registryAccess().lookupOrThrow(Registries.ENCHANTMENT);
            BiConsumer<ItemStack, Object[]> ench = (stack, pairs) -> {
                for (int ix = 0; ix < pairs.length; ix += 2) {
                    Holder<Enchantment> h = reg.getOrThrow((ResourceKey<Enchantment>)pairs[ix]);
                    stack.enchant(h, (Integer)pairs[ix + 1]);
                }
            };
            Object[] armor = new Object[]{Enchantments.PROTECTION, 4, Enchantments.UNBREAKING, 3, Enchantments.MENDING, 1};

            for (int i = 0; i < 4; i++) {
                ench.accept(out[i], armor);
            }

            ench.accept(out[0], new Object[]{Enchantments.RESPIRATION, 3, Enchantments.AQUA_AFFINITY, 1});
            ench.accept(out[2], new Object[]{Enchantments.SWIFT_SNEAK, 3});
            ench.accept(out[3], new Object[]{Enchantments.FEATHER_FALLING, 4, Enchantments.DEPTH_STRIDER, 3, Enchantments.SOUL_SPEED, 3});
            ench.accept(
                out[4],
                new Object[]{
                    Enchantments.SHARPNESS,
                    5,
                    Enchantments.FIRE_ASPECT,
                    2,
                    Enchantments.KNOCKBACK,
                    2,
                    Enchantments.LOOTING,
                    3,
                    Enchantments.SWEEPING_EDGE,
                    3,
                    Enchantments.UNBREAKING,
                    3,
                    Enchantments.MENDING,
                    1
                }
            );
            ench.accept(out[5], new Object[]{Enchantments.UNBREAKING, 3, Enchantments.MENDING, 1});
        }

        return out;
    }

    private NpcRodCommand() {
    }
}
