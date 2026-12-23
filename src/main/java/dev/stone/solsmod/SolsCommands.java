package dev.stone.solsmod;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.tree.CommandNode;
import com.mojang.brigadier.tree.RootCommandNode;
import com.stone.wirelessredstone.WirelessRedstone;
import com.zack858.orbitalstrikewemmbu.OrbitalItems;
import com.zack858.orbitalstrikewemmbu.OrbitalStrikeCommands;
import com.zack858.orbitalstrikewemmbu.OrbitalStrikeConfig;
import com.zack858.orbitalstrikewemmbu.OrbitalStrikeWemmbuMod;
import dev.stone.eventdetector.EventDetectorMod;
import dev.stone.solsmod.glass.ImmovableGlass;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Map.Entry;
import java.util.function.Supplier;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.IdentifierArgument;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

public final class SolsCommands {
    private static final List<String> OLD = List.of("ossetting", "dt", "dv", "deathban", "deathsound", "proximitymessages", "givef");
    private static final Map<String, List<String>> OS_SETTINGS = new LinkedHashMap<>();
    private static List<String> MOB_IDS;

    private static boolean isOp(CommandSourceStack s) {
        return s.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER);
    }

    public static String settingsDump() {
        StringBuilder b = new StringBuilder();

        for (Entry<String, List<String>> e : OS_SETTINGS.entrySet()) {
            String now;
            try {
                now = current(e.getKey());
            } catch (Exception var5) {
                now = "?";
            }

            b.append("- ").append(e.getKey()).append(" = ").append(now);
            if (!e.getValue().isEmpty()) {
                b.append("   (e.g. ").append(String.join(", ", e.getValue())).append(')');
            }

            b.append('\n');
        }

        return b.toString();
    }

    private static String current(String name) {
        OrbitalStrikeConfig c = OrbitalStrikeWemmbuMod.getConfig();

        return switch (name) {
            case "recipe" -> String.valueOf(c.isRecipeEnabled());
            case "rod-delay" -> c.getRodDelay() + " seconds";
            case "rod-break-delay" -> c.getRodBreakDelay() <= 0.0 ? "0 (rods break instantly)" : c.getRodBreakDelay() + " seconds";
            case "rod-unbreakable" -> String.valueOf(c.isRodUnbreakable());
            case "rod-reel-delay" -> String.valueOf(c.getRodReelDelay());
            case "wither-stab-mode" -> c.getWitherStabMode();
            case "pearl-drop-totem-sound" -> String.valueOf(c.isPearlDropTotemSound());
            case "pearl-drop-npcs-per-click" -> String.valueOf(c.getPearlDropNpcsPerClick());
            case "pearl-drop-detector-rod" -> String.valueOf(c.isPearlDropDetectorRod());
            case "pearl-drop-replace-npcs" -> String.valueOf(c.isPearlDropReplaceNpcs());
            case "pearl-drop-rod-count" -> String.valueOf(c.isPearlDropRodCount());
            case "pearl-drop-fresh-npcs" -> String.valueOf(c.isPearlDropFreshNpcs());
            case "npc-tab-list" -> String.valueOf(c.isNpcTabList());
            case "clear-lava" -> String.valueOf(c.isClearLava());
            case "fox-keep-swords" -> String.valueOf(c.isFoxKeepSwords());
            case "npc-behavior" -> c.getNpcBehavior();
            case "rod-vanishing", "vanishing" -> String.valueOf(c.isRodVanishing());
            case "pearls-keep-on-death" -> String.valueOf(c.isPearlsKeepOnDeath());
            case "detector-blink" -> String.valueOf(c.isDetectorBlink());
            case "detector-recipe" -> String.valueOf(c.isDetectorRecipe());
            case "fast-hoppers" -> String.valueOf(c.isFastHoppers());
            case "hopper-blink" -> String.valueOf(c.isHopperBlink());
            case "guardian-radius" -> String.valueOf((int)c.getGuardianRadius());
            case "show-radius-guardian" -> String.valueOf(c.isShowRadiusGuardian());
            case "guardian-clear-on-leave" -> String.valueOf(c.isGuardianClearOnLeave());
            case "npc-smart-shield" -> String.valueOf(c.isNpcSmartShield());
            case "npc-attack-all" -> String.valueOf(c.isNpcAttackAll());
            case "npc-drop-items" -> String.valueOf(c.isNpcDropItems());
            case "assistant" -> String.valueOf(c.isAssistantEnabled());
            case "npc-dig" -> c.getNpcDig();
            case "assistant-model" -> c.getAssistantModel();
            case "assistant-build-model" -> c.getAssistantBuildModel();
            case "npc-view-limit" -> String.valueOf(c.getNpcViewLimit());
            case "npc-guard-radius" -> String.valueOf((int)c.getNpcGuardRadius());
            case "proximity-range" -> c.getProximityRange() + " blocks";
            case "arrow-velocity" -> String.valueOf(c.getArrowVelocity());
            case "arrow-delay" -> c.getRailgunDelay();
            case "proximity-messages" -> String.valueOf(c.isProximityMessagesEnabled());
            default -> "?";
        };
    }

    private static Command<CommandSourceStack> show(String name, Supplier<String> value) {
        return ctx -> {
            String before = dev.stone.solsmod.sub.SubSettings.enter(((CommandSourceStack) ctx.getSource()).getLevel());
            String v;
            try {
                v = value.get();
                String sub = dev.stone.solsmod.sub.SubSettings.ownSettingsHere();
                if (sub != null) {
                    v = v + " (sub server " + sub + "'s own settings)";
                }
            } finally {
                dev.stone.solsmod.sub.SubSettings.restore(before);
            }
            String shown = v;
            ((CommandSourceStack)ctx.getSource())
                .sendSuccess(
                    () -> Component.literal(name + ": ").withStyle(ChatFormatting.GOLD).append(Component.literal(shown).withStyle(ChatFormatting.WHITE)), false
                );
            return 1;
        };
    }

    private static LiteralArgumentBuilder<CommandSourceStack> copy(
        String name, CommandNode<CommandSourceStack> node, Command<CommandSourceStack> fallback, String... skip
    ) {
        LiteralArgumentBuilder<CommandSourceStack> b = Commands.literal(name);
        Command<CommandSourceStack> cmd = node.getCommand() != null ? node.getCommand() : fallback;
        if (cmd != null) {
            b.executes(cmd);
        }

        for (CommandNode<CommandSourceStack> child : node.getChildren()) {
            if (!List.of(skip).contains(child.getName())) {
                b.then(child);
            }
        }

        return b;
    }

    public static void register(CommandDispatcher<CommandSourceStack> d) {
        RootCommandNode<CommandSourceStack> root = d.getRoot();
        LiteralArgumentBuilder<CommandSourceStack> setting = (LiteralArgumentBuilder<CommandSourceStack>)Commands.literal("solsmod-setting")
            .requires(SolsCommands::isOp);
        OS_SETTINGS.forEach(
            (name, suggestions) -> setting.then(
                ((LiteralArgumentBuilder)Commands.literal(name).executes(show(name, () -> current(name))))
                    .then(Commands.argument("value", StringArgumentType.greedyString()).suggests((ctx, builder) -> {
                        suggestions.forEach(builder::suggest);
                        return builder.buildFuture();
                    }).executes(
                        ctx -> {
                            // the settings of where it's run from: a sub server with its own settings, or the server's
                            String before = dev.stone.solsmod.sub.SubSettings.enter(ctx.getSource().getLevel());
                            int r;
                            String sub;
                            try {
                                r = OrbitalStrikeCommands.applyOsSetting((CommandSourceStack)ctx.getSource(), name, StringArgumentType.getString(ctx, "value"));
                                sub = dev.stone.solsmod.sub.SubSettings.ownSettingsHere();
                            } finally {
                                dev.stone.solsmod.sub.SubSettings.restore(before);
                            }
                            if (sub != null) {
                                // say where it changed: a sub server with its own settings keeps them apart from the server's
                                String only = sub;
                                ctx.getSource().sendSuccess(() -> Component.literal("(changed for the sub server " + only
                                    + " only, it has its own settings. /solsmod-sub settings " + only + " shared makes it use the server's)").withStyle(ChatFormatting.GRAY), false);
                            }
                            return r;
                        }
                    ))
            )
        );
        CommandNode<CommandSourceStack> dt = root.getChild("dt");
        if (dt != null) {
            setting.then(copy("detector-signal-time", dt, null));
        }

        CommandNode<CommandSourceStack> dv = root.getChild("dv");
        if (dv != null) {
            setting.then(copy("detector-vanishing", dv, null));
        }

        CommandNode<CommandSourceStack> ban = root.getChild("deathban");
        if (ban != null) {
            setting.then(copy("deathban", ban, show("deathban", () -> String.valueOf(OrbitalStrikeWemmbuMod.getConfig().isDeathBanEnabled())), "duration"));
            CommandNode<CommandSourceStack> dur = ban.getChild("duration");
            if (dur != null) {
                setting.then(copy("deathban-duration", dur, null));
            }
        }

        CommandNode<CommandSourceStack> sound = root.getChild("deathsound");
        if (sound != null) {
            setting.then(copy("death-sound", sound, null, "sound", "range"));
            CommandNode<CommandSourceStack> name = sound.getChild("sound");
            if (name != null) {
                setting.then(copy("death-sound-name", name, show("death-sound-name", () -> OrbitalStrikeWemmbuMod.getConfig().getDeathSound())));
            }
        }

        CommandNode<CommandSourceStack> prox = root.getChild("proximitymessages");
        if (prox != null) {
            setting.then(copy("proximity-messages", prox, show("proximity-messages", () -> current("proximity-messages"))));
        }

        LiteralArgumentBuilder<CommandSourceStack> give = (LiteralArgumentBuilder<CommandSourceStack>)Commands.literal("solsmod-give")
            .requires(SolsCommands::isOp);
        give.then(block("event-detector", EventDetectorMod.EVENT_DETECTOR_ITEM));
        give.then(block("wireless-redstone", WirelessRedstone.WIRELESS_ITEM));
        give.then(block("copycat-panel", SolsMod.COPYCAT_PANEL_ITEM));
        give.then(block("copycat-trapdoor", SolsMod.COPYCAT_TRAPDOOR_ITEM));
        give.then(block("copycat-stairs", SolsMod.COPYCAT_STAIRS_ITEM));
        give.then(block("block-sensor", SolsMod.BLOCK_SENSOR_ITEM));
        give.then(block("restart-detector", SolsMod.RESTART_DETECTOR_ITEM));
        give.then(block("sorter-hopper", SolsMod.SORTER_HOPPER_ITEM));
        give.then(block("auto-dropper", SolsMod.AUTO_DROPPER_ITEM));
        give.then(block("elder-guardian-block", SolsMod.ELDER_GUARDIAN_ITEM));
        give.then(block("pulse-converter", SolsMod.PULSE_CONVERTER_ITEM));
        give.then(block("pulse-shortener", SolsMod.PULSE_SHORTENER_ITEM));
        give.then(block("fake-tnt", SolsMod.FAKE_TNT_ITEM));
        give.then(block("pearl-drop", SolsMod.PEARL_DROP_ITEM));
        give.then(block("kill-stick", SolsMod.KILL_STICK));
        ImmovableGlass.ITEMS.forEach((id, item) -> give.then(block(id.replace('_', '-'), item)));
        give.then(
            Commands.literal("mob")
                .then(
                    ((RequiredArgumentBuilder)Commands.argument("mob_type", IdentifierArgument.id()).suggests((ctx, builder) -> {
                            for (String id : mobIds(((CommandSourceStack)ctx.getSource()).getServer())) {
                                if (id.startsWith(builder.getRemaining().toLowerCase()) || id.startsWith("minecraft:" + builder.getRemaining().toLowerCase())) {
                                    builder.suggest(id.startsWith("minecraft:") ? id.substring(10) : id);
                                }
                            }

                            return builder.buildFuture();
                        }).executes(ctx -> giveMobRod((CommandSourceStack)ctx.getSource(), IdentifierArgument.getId(ctx, "mob_type"), 10)))
                        .then(
                            Commands.argument("mobs", IntegerArgumentType.integer(1, 500))
                                .executes(
                                    ctx -> giveMobRod(
                                        (CommandSourceStack)ctx.getSource(),
                                        IdentifierArgument.getId(ctx, "mob_type"),
                                        IntegerArgumentType.getInteger(ctx, "mobs")
                                    )
                                )
                        )
                )
        );
        give.then(rods("stab", "rods", null, 0, 0, (p, n, x) -> OrbitalItems.createStabShot()));
        give.then(rods("nuke", "rods", "ring_size", 1, 32, (p, n, x) -> OrbitalItems.createNukeShot(x)));
        give.then(rods("withernuke", "rods", "ring_size", 1, 32, (p, n, x) -> OrbitalItems.createWitherNuke(x)));
        give.then(rods("minecart", "rods", "ring_size", 1, 12, (p, n, x) -> OrbitalItems.createMinecartNuke(x)));
        give.then(
            ((LiteralArgumentBuilder)Commands.literal("portal")
                    .executes(ctx -> giveRods((CommandSourceStack)ctx.getSource(), 1, null, (p, n, x) -> OrbitalItems.createPortalCannon(null, null))))
                .then(
                    ((RequiredArgumentBuilder)Commands.argument("rods", IntegerArgumentType.integer(1, 64))
                            .executes(
                                ctx -> giveRods(
                                    (CommandSourceStack)ctx.getSource(),
                                    IntegerArgumentType.getInteger(ctx, "rods"),
                                    null,
                                    (p, n, x) -> OrbitalItems.createPortalCannon(null, null)
                                )
                            ))
                        .then(
                            ((RequiredArgumentBuilder)Commands.argument("portals", IntegerArgumentType.integer(1, 1000))
                                    .executes(
                                        ctx -> giveRods(
                                            (CommandSourceStack)ctx.getSource(),
                                            IntegerArgumentType.getInteger(ctx, "rods"),
                                            null,
                                            (p, n, x) -> OrbitalItems.createPortalCannon(IntegerArgumentType.getInteger(ctx, "portals"), null)
                                        )
                                    ))
                                .then(
                                    Commands.argument("seconds", IntegerArgumentType.integer(1, 30))
                                        .executes(
                                            ctx -> giveRods(
                                                (CommandSourceStack)ctx.getSource(),
                                                IntegerArgumentType.getInteger(ctx, "rods"),
                                                null,
                                                (p, n, x) -> OrbitalItems.createPortalCannon(
                                                    IntegerArgumentType.getInteger(ctx, "portals"), IntegerArgumentType.getInteger(ctx, "seconds")
                                                )
                                            )
                                        )
                                )
                        )
                )
        );
        give.then(rods("witherstab", "rods", null, 0, 0, (p, n, x) -> OrbitalItems.createWitherStab()));
        give.then(rods("wolf", "rods", "wolves", 1, 500, (p, n, x) -> OrbitalItems.createWolfShot(x == null ? 150 : x)));
        give.then(rods("fox", "rods", "foxes", 1, 500, (p, n, x) -> OrbitalItems.createFoxShot(x == null ? 150 : x)));
        give.then(rods("railgun", "rods", "arrow_spread", 0, 50, (p, n, x) -> OrbitalItems.createRailgun("straight", x == null ? 1.0 : x.intValue())));
        give.then(
            ((LiteralArgumentBuilder)Commands.literal("stasis").executes(ctx -> giveStasis((CommandSourceStack)ctx.getSource(), 1, null)))
                .then(
                    ((RequiredArgumentBuilder)Commands.argument("rods", IntegerArgumentType.integer(1, 64))
                            .executes(ctx -> giveStasis((CommandSourceStack)ctx.getSource(), IntegerArgumentType.getInteger(ctx, "rods"), null)))
                        .then(
                            Commands.argument("teleport_to", BlockPosArgument.blockPos())
                                .executes(
                                    ctx -> giveStasis(
                                        (CommandSourceStack)ctx.getSource(),
                                        IntegerArgumentType.getInteger(ctx, "rods"),
                                        BlockPosArgument.getBlockPos(ctx, "teleport_to")
                                    )
                                )
                        )
                )
        );
        d.register(
            (LiteralArgumentBuilder)((LiteralArgumentBuilder)Commands.literal("recommended-settings").requires(SolsCommands::isOp))
                .executes(
                    ctx -> {
                        CommandSourceStack src = ((CommandSourceStack)ctx.getSource()).withSuppressedOutput();
                        Commands commands = ((CommandSourceStack)ctx.getSource()).getServer().getCommands();

                        for (String c : List.of(
                            "gamerule advance_time false",
                            "gamerule advance_weather false",
                            "weather clear",
                            "time set day",
                            "difficulty peaceful",
                            "gamerule keep_inventory true"
                        )) {
                            commands.performPrefixedCommand(src, c);
                        }

                        ((CommandSourceStack)ctx.getSource())
                            .sendSuccess(
                                () -> Component.literal(
                                        "Recommended settings applied: time and weather frozen, clear weather, daytime, Peaceful, keep inventory on"
                                    )
                                    .withStyle(ChatFormatting.GREEN),
                                true
                            );
                        return 1;
                    }
                )
        );

        for (String old : OLD) {
            removeChild(root, old);
        }

        d.register(setting);
        d.register(give);
    }

    private static LiteralArgumentBuilder<CommandSourceStack> rods(String name, String countArg, String extraArg, int min, int max, SolsCommands.RodMaker maker) {
        RequiredArgumentBuilder<CommandSourceStack, Integer> count = (RequiredArgumentBuilder<CommandSourceStack, Integer>)Commands.argument(
                countArg, IntegerArgumentType.integer(1, 64)
            )
            .executes(ctx -> giveRods((CommandSourceStack)ctx.getSource(), IntegerArgumentType.getInteger(ctx, countArg), null, maker));
        if (extraArg != null) {
            count.then(
                Commands.argument(extraArg, IntegerArgumentType.integer(min, max))
                    .executes(
                        ctx -> giveRods(
                            (CommandSourceStack)ctx.getSource(),
                            IntegerArgumentType.getInteger(ctx, countArg),
                            IntegerArgumentType.getInteger(ctx, extraArg),
                            maker
                        )
                    )
            );
        }

        return (LiteralArgumentBuilder<CommandSourceStack>)((LiteralArgumentBuilder)Commands.literal(name)
                .executes(ctx -> giveRods((CommandSourceStack)ctx.getSource(), 1, null, maker)))
            .then(count);
    }

    private static int giveRods(CommandSourceStack source, int count, Integer extra, SolsCommands.RodMaker maker) throws CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        Component name = null;

        for (int i = 0; i < count; i++) {
            ItemStack rod = OrbitalItems.applyRodVanishing(maker.make(player, i, extra), player);
            name = rod.getHoverName();
            if (!player.getInventory().add(rod)) {
                player.drop(rod, false);
            }
        }

        Component n = name;
        source.sendSuccess(() -> Component.literal("Gave " + count + "x ").append(n).withStyle(ChatFormatting.GREEN), false);
        return count;
    }

    private static int giveStasis(CommandSourceStack source, int count, BlockPos target) throws CommandSyntaxException {
        int x = target == null ? Integer.MIN_VALUE : target.getX();
        int y = target == null ? Integer.MIN_VALUE : target.getY();
        int z = target == null ? Integer.MIN_VALUE : target.getZ();
        return giveRods(source, count, null, (p, i, e) -> OrbitalItems.createStasis(x, y, z));
    }

    private static List<String> mobIds(MinecraftServer server) {
        if (MOB_IDS == null) {
            List<String> ids = new ArrayList<>();
            ServerLevel level = server.overworld();

            for (EntityType<?> type : BuiltInRegistries.ENTITY_TYPE) {
                if (type.canSummon()) {
                    boolean mob = type.getCategory() != MobCategory.MISC;
                    if (!mob) {
                        try {
                            Entity e = type.create(level, EntitySpawnReason.COMMAND);
                            mob = e instanceof Mob;
                            if (e != null) {
                                e.discard();
                            }
                        } catch (RuntimeException var7) {
                        }
                    }

                    if (mob) {
                        ids.add(EntityType.getKey(type).toString());
                    }
                }
            }

            Collections.sort(ids);
            MOB_IDS = ids;
        }

        return MOB_IDS;
    }

    private static int giveMobRod(CommandSourceStack source, Identifier id, int amount) throws CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        String key = id.toString();
        if (!mobIds(source.getServer()).contains(key)) {
            source.sendFailure(Component.literal("Not a mob: " + key));
            return 0;
        } else {
            EntityType<?> type = BuiltInRegistries.ENTITY_TYPE.getValue(Identifier.parse(key));
            ItemStack rod = OrbitalItems.applyRodVanishing(OrbitalItems.createMobShot(key, amount, type.getDescription()), player);
            if (!player.getInventory().add(rod)) {
                player.drop(rod, false);
            }

            source.sendSuccess(
                () -> Component.literal("Gave an Orbital Mobs rod: " + amount + "x ").append(type.getDescription()).withStyle(ChatFormatting.GREEN), false
            );
            return 1;
        }
    }

    private static LiteralArgumentBuilder<CommandSourceStack> block(String name, Item item) {
        return (LiteralArgumentBuilder<CommandSourceStack>)((LiteralArgumentBuilder)Commands.literal(name)
                .executes(ctx -> giveItem((CommandSourceStack)ctx.getSource(), item, 1)))
            .then(
                Commands.argument("amount", IntegerArgumentType.integer(1, 64))
                    .executes(ctx -> giveItem((CommandSourceStack)ctx.getSource(), item, IntegerArgumentType.getInteger(ctx, "amount")))
            );
    }

    private static int giveItem(CommandSourceStack source, Item item, int amount) throws CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        ItemStack stack = new ItemStack(item, amount);
        if (item == SolsMod.KILL_STICK) {
            stack = dev.stone.solsmod.sub.KillStickItem.make(item, source.registryAccess());
            stack.setCount(amount);
        }
        Component name = stack.getHoverName();
        if (!player.getInventory().add(stack)) {
            player.drop(stack, false);
        }

        source.sendSuccess(() -> Component.literal("Gave " + amount + " ").append(name).withStyle(ChatFormatting.GREEN), false);
        return amount;
    }

    private static void removeChild(CommandNode<CommandSourceStack> parent, String name) {
        try {
            for (String field : new String[]{"children", "literals", "arguments"}) {
                Field f = CommandNode.class.getDeclaredField(field);
                f.setAccessible(true);
                ((Map)f.get(parent)).remove(name);
            }
        } catch (ReflectiveOperationException var7) {
            SolsMod.LOGGER.warn("Couldn't remove old command /{}", name, var7);
        }
    }

    private SolsCommands() {
    }

    static {
        List<String> bool = List.of("true", "false");
        OS_SETTINGS.put("recipe", bool);
        OS_SETTINGS.put("rod-delay", List.of("0", "1", "3"));
        OS_SETTINGS.put("rod-break-delay", List.of("0", "0.3", "1"));
        OS_SETTINGS.put("rod-unbreakable", bool);
        OS_SETTINGS.put("rod-reel-delay", List.of("0", "1", "3", "5", "10"));
        OS_SETTINGS.put("wither-stab-mode", List.of("bedrock", "crater"));
        OS_SETTINGS.put("pearl-drop-totem-sound", bool);
        OS_SETTINGS.put("pearl-drop-npcs-per-click", List.of("1", "5", "10"));
        OS_SETTINGS.put("pearl-drop-detector-rod", bool);
        OS_SETTINGS.put("pearl-drop-replace-npcs", bool);
        OS_SETTINGS.put("pearl-drop-rod-count", bool);
        OS_SETTINGS.put("pearl-drop-fresh-npcs", bool);
        OS_SETTINGS.put("npc-tab-list", bool);
        OS_SETTINGS.put("clear-lava", bool);
        OS_SETTINGS.put("fox-keep-swords", bool);
        OS_SETTINGS.put("npc-behavior", List.of("idle", "walk", "fight", "chungie", "wedge", "life"));
        OS_SETTINGS.put("npc-view-limit", List.of("1000", "2000", "4000"));
        OS_SETTINGS.put("npc-guard-radius", List.of("8", "16", "24", "32"));
        OS_SETTINGS.put("npc-smart-shield", bool);
        OS_SETTINGS.put("npc-attack-all", bool);
        OS_SETTINGS.put("npc-drop-items", bool);
        OS_SETTINGS.put("assistant", bool);
        OS_SETTINGS.put("npc-dig", List.of("off", "natural", "anything"));
        OS_SETTINGS.put(
            "assistant-build-model",
            List.of("anthropic/claude-sonnet-5.5", "anthropic/claude-opus-5.5", "anthropic/claude-haiku-5.5", "deepseek/deepseek-chat")
        );
        OS_SETTINGS.put("vanishing", bool);
        OS_SETTINGS.put("rod-vanishing", bool);
        OS_SETTINGS.put("pearls-keep-on-death", bool);
        OS_SETTINGS.put("detector-blink", bool);
        OS_SETTINGS.put("detector-recipe", bool);
        OS_SETTINGS.put("fast-hoppers", bool);
        OS_SETTINGS.put("hopper-blink", bool);
        OS_SETTINGS.put("guardian-radius", List.of("16", "32", "50", "64"));
        OS_SETTINGS.put("show-radius-guardian", bool);
        OS_SETTINGS.put("guardian-clear-on-leave", bool);
        OS_SETTINGS.put("proximity-range", List.of("100", "500", "1000"));
        OS_SETTINGS.put("arrow-velocity", List.of("1500"));
        OS_SETTINGS.put("arrow-delay", List.of("4s", "30s", "1m"));
    }

    private interface RodMaker {
        ItemStack make(ServerPlayer var1, int var2, Integer var3);
    }
}
