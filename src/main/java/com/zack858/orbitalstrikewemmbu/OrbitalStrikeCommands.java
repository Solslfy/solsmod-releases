package com.zack858.orbitalstrikewemmbu;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import java.util.Arrays;
import java.util.Locale;
import java.util.TimerTask;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

public class OrbitalStrikeCommands {
    private static final int DEFAULT_RINGS = 10;
    private static final int MAX_RINGS = 32;
    private static final int MAX_WOLF_AMOUNT = 500;

    private static CompletableFuture<Suggestions> suggest(Iterable<String> options, SuggestionsBuilder builder) {
        String remaining = builder.getRemaining().toLowerCase();

        for (String option : options) {
            if (option.toLowerCase().startsWith(remaining)) {
                builder.suggest(option);
            }
        }

        return builder.buildFuture();
    }

    public static void register() {
        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> {
            registerOsAuthCommand(dispatcher);
            registerOrbitalStrikeCommand(dispatcher);
            registerGivefCommand(dispatcher);
            registerCraftfCommand(dispatcher);
            registerCraftrCommand(dispatcher);
            registerOsSettingCommand(dispatcher);
            registerDeathBanCommand(dispatcher);
            registerDeathSoundCommand(dispatcher);
            registerWitherCannonCommand(dispatcher);
            registerProximityMessagesCommand(dispatcher);
        });
    }

    private static void registerOsAuthCommand(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(
            (LiteralArgumentBuilder)((LiteralArgumentBuilder)Commands.literal("osauth")
                    .requires(source -> source.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER)))
                .then(Commands.argument("player", StringArgumentType.word()).suggests((ctx, builder) -> {
                    ((CommandSourceStack)ctx.getSource()).getServer().getPlayerList().getPlayers().forEach(p -> builder.suggest(p.getName().getString()));
                    return builder.buildFuture();
                }).then(Commands.argument("seconds", IntegerArgumentType.integer(1, 86400)).suggests((ctx, builder) -> {
                    builder.suggest(60);
                    builder.suggest(300);
                    builder.suggest(600);
                    builder.suggest(1800);
                    builder.suggest(3600);
                    return builder.buildFuture();
                }).executes(ctx -> {
                    String playerName = StringArgumentType.getString(ctx, "player");
                    int seconds = IntegerArgumentType.getInteger(ctx, "seconds");
                    CommandSourceStack source = (CommandSourceStack)ctx.getSource();
                    ServerPlayer target = source.getServer().getPlayerList().getPlayerByName(playerName);
                    if (dev.stone.solsmod.sub.Disguise.onlyDisguise(source, playerName)) {
                        return 0;
                    }
                    if (target == null) {
                        source.sendFailure(Component.literal("Player '" + playerName + "' not found!"));
                        return 0;
                    } else {
                        authorize(target, seconds);
                        return 1;
                    }
                })))
        );
    }

    private static void registerOrbitalStrikeCommand(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(
            (LiteralArgumentBuilder)((LiteralArgumentBuilder)((LiteralArgumentBuilder)((LiteralArgumentBuilder)Commands.literal("orbitalstrike")
                            .requires(source -> {
                                try {
                                    return isAuthorized(source.getPlayerOrException());
                                } catch (Exception var2) {
                                    return source.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER);
                                }
                            }))
                        .executes(
                            ctx -> {
                                ((CommandSourceStack)ctx.getSource())
                                    .sendSuccess(
                                        () -> Component.literal(
                                                "Usage: /orbitalstrike <nuke|stab> <x> <y> <z> [world] [size]\nUsage: /orbitalstrike crosshair <nuke|stab> [size]"
                                            )
                                            .withStyle(ChatFormatting.RED),
                                        false
                                    );
                                return 1;
                            }
                        ))
                    .then(
                        Commands.literal("crosshair")
                            .then(
                                ((RequiredArgumentBuilder)Commands.argument("payload", StringArgumentType.word())
                                        .suggests((ctx, builder) -> suggest(Arrays.asList("nuke", "stab"), builder))
                                        .executes(ctx -> executeCrosshairStrike(ctx, null)))
                                    .then(
                                        Commands.argument("size", IntegerArgumentType.integer(1, 32))
                                            .executes(ctx -> executeCrosshairStrike(ctx, IntegerArgumentType.getInteger(ctx, "size")))
                                    )
                            )
                    ))
                .then(
                    Commands.argument("payload", StringArgumentType.word())
                        .suggests((ctx, builder) -> suggest(Arrays.asList("nuke", "stab"), builder))
                        .then(
                            Commands.argument("x", IntegerArgumentType.integer())
                                .then(
                                    Commands.argument("y", IntegerArgumentType.integer())
                                        .then(
                                            ((RequiredArgumentBuilder)((RequiredArgumentBuilder)Commands.argument("z", IntegerArgumentType.integer())
                                                        .executes(ctx -> executeStrike(ctx, null, null)))
                                                    .then(
                                                        ((RequiredArgumentBuilder)Commands.argument("world", StringArgumentType.word())
                                                                .suggests((ctx, builder) -> suggest(Arrays.asList("overworld", "nether", "end"), builder))
                                                                .executes(ctx -> executeStrike(ctx, StringArgumentType.getString(ctx, "world"), null)))
                                                            .then(
                                                                Commands.argument("size", IntegerArgumentType.integer(1, 32))
                                                                    .executes(
                                                                        ctx -> executeStrike(
                                                                            ctx,
                                                                            StringArgumentType.getString(ctx, "world"),
                                                                            IntegerArgumentType.getInteger(ctx, "size")
                                                                        )
                                                                    )
                                                            )
                                                    ))
                                                .then(
                                                    Commands.argument("size", IntegerArgumentType.integer(1, 32))
                                                        .executes(ctx -> executeStrike(ctx, null, IntegerArgumentType.getInteger(ctx, "size")))
                                                )
                                        )
                                )
                        )
                )
        );
        dispatcher.register((LiteralArgumentBuilder)((LiteralArgumentBuilder)Commands.literal("os").requires(source -> {
            try {
                return isAuthorized(source.getPlayerOrException());
            } catch (Exception var2) {
                return source.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER);
            }
        })).redirect(dispatcher.getRoot().getChild("orbitalstrike")));
        dispatcher.register((LiteralArgumentBuilder)((LiteralArgumentBuilder)Commands.literal("strike").requires(source -> {
            try {
                return isAuthorized(source.getPlayerOrException());
            } catch (Exception var2) {
                return source.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER);
            }
        })).redirect(dispatcher.getRoot().getChild("orbitalstrike")));
    }

    private static void registerGivefCommand(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(
            (LiteralArgumentBuilder)((LiteralArgumentBuilder)Commands.literal("givef")
                    .requires(source -> source.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER)))
                .then(
                    Commands.argument("payload", StringArgumentType.string())
                        .suggests((ctx, builder) -> {
                            builder.suggest("stab");
                            builder.suggest("nuke");
                            builder.suggest("withernuke");
                            builder.suggest("witherstab");
                            builder.suggest("minecart");
                            builder.suggest("wolf");
                            builder.suggest("stasis");
                            builder.suggest("railgun");
                            return builder.buildFuture();
                        })
                        .then(
                            ((RequiredArgumentBuilder)Commands.argument("type_or_amount", StringArgumentType.word()).suggests((ctx, builder) -> {
                                    String payload = StringArgumentType.getString(ctx, "payload");
                                    if (payload.equalsIgnoreCase("railgun")) {
                                        builder.suggest("straight");
                                    }

                                    return builder.buildFuture();
                                }).executes(ctx -> executeGivefBasic(ctx)))
                                .then(
                                    ((RequiredArgumentBuilder)Commands.argument("amount_or_coord", StringArgumentType.word())
                                            .executes(ctx -> executeGivefWithAmount(ctx)))
                                        .then(
                                            ((RequiredArgumentBuilder)Commands.argument("radius_or_y", StringArgumentType.word())
                                                    .executes(ctx -> executeGivefWithRadius(ctx)))
                                                .then(Commands.argument("z", StringArgumentType.word()).executes(ctx -> executeGivefStasisCoords(ctx)))
                                        )
                                )
                        )
                )
        );
    }

    private static void registerCraftfCommand(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(
            (LiteralArgumentBuilder)((LiteralArgumentBuilder)Commands.literal("craftf")
                    .requires(
                        source -> OrbitalStrikeWemmbuMod.getConfig().isRecipeEnabled() || source.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER)
                    ))
                .then(
                    Commands.argument("payload", StringArgumentType.string())
                        .suggests(
                            (ctx, builder) -> {
                                if (OrbitalStrikeWemmbuMod.getConfig().isRecipeEnabled()
                                    || ((CommandSourceStack)ctx.getSource()).permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER)) {
                                    builder.suggest("stab");
                                    builder.suggest("nuke");
                                    builder.suggest("withernuke");
                                    builder.suggest("witherstab");
                                }

                                return builder.buildFuture();
                            }
                        )
                        .executes(ctx -> {
                            String payload = StringArgumentType.getString(ctx, "payload");

                            ServerPlayer player;
                            try {
                                player = ((CommandSourceStack)ctx.getSource()).getPlayerOrException();
                            } catch (Exception var4) {
                                return 0;
                            }

                            if (!OrbitalStrikeWemmbuMod.getConfig().isRecipeEnabled()) {
                                player.sendSystemMessage(Component.literal("Crafting Disabled!").withStyle(ChatFormatting.RED));
                                return 0;
                            } else if (payload.equalsIgnoreCase("stab")) {
                                if (OrbitalStrikeRecipes.hasStabMaterials(player)) {
                                    OrbitalStrikeRecipes.consumeStabMaterials(player);
                                    player.addItem(OrbitalItems.applyRodVanishing(OrbitalItems.createStabShot(), player));
                                    player.sendSystemMessage(Component.literal("Successfully crafted Stab Shot!").withStyle(ChatFormatting.GREEN));
                                    return 1;
                                } else {
                                    player.sendSystemMessage(Component.literal("You do not have enough materials!").withStyle(ChatFormatting.RED));
                                    return 0;
                                }
                            } else if (payload.equalsIgnoreCase("witherstab")) {
                                if (OrbitalStrikeRecipes.hasWitherStabMaterials(player)) {
                                    OrbitalStrikeRecipes.consumeWitherStabMaterials(player);
                                    player.addItem(OrbitalItems.applyRodVanishing(OrbitalItems.createWitherStab(), player));
                                    player.sendSystemMessage(Component.literal("Successfully crafted Wither Stab!").withStyle(ChatFormatting.GREEN));
                                    return 1;
                                } else {
                                    player.sendSystemMessage(Component.literal("You do not have enough materials!").withStyle(ChatFormatting.RED));
                                    return 0;
                                }
                            } else if (payload.equalsIgnoreCase("withernuke")) {
                                if (OrbitalStrikeRecipes.hasWitherNukeMaterials(player)) {
                                    OrbitalStrikeRecipes.consumeWitherNukeMaterials(player);
                                    player.addItem(OrbitalItems.applyRodVanishing(OrbitalItems.createWitherNuke(null), player));
                                    player.sendSystemMessage(Component.literal("Successfully crafted Wither Nuke!").withStyle(ChatFormatting.GREEN));
                                    return 1;
                                } else {
                                    player.sendSystemMessage(Component.literal("You do not have enough materials!").withStyle(ChatFormatting.RED));
                                    return 0;
                                }
                            } else if (payload.equalsIgnoreCase("nuke")) {
                                if (OrbitalStrikeRecipes.hasNukeMaterials(player)) {
                                    OrbitalStrikeRecipes.consumeNukeMaterials(player);
                                    player.addItem(OrbitalItems.applyRodVanishing(OrbitalItems.createNukeShot(null), player));
                                    player.sendSystemMessage(Component.literal("Successfully crafted Nuke Shot!").withStyle(ChatFormatting.GREEN));
                                    return 1;
                                } else {
                                    player.sendSystemMessage(Component.literal("You do not have enough materials!").withStyle(ChatFormatting.RED));
                                    return 0;
                                }
                            } else {
                                ((CommandSourceStack)ctx.getSource())
                                    .sendFailure(Component.literal("Invalid payload! Use 'stab', 'nuke', 'withernuke' or 'witherstab'"));
                                return 0;
                            }
                        })
                )
        );
    }

    private static void registerCraftrCommand(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(
            (LiteralArgumentBuilder)((LiteralArgumentBuilder)Commands.literal("craftr")
                    .requires(
                        source -> OrbitalStrikeWemmbuMod.getConfig().isRecipeEnabled() || source.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER)
                    ))
                .executes(ctx -> {
                    ServerPlayer player;
                    try {
                        player = ((CommandSourceStack)ctx.getSource()).getPlayerOrException();
                    } catch (Exception var3) {
                        return 0;
                    }

                    if (!OrbitalStrikeWemmbuMod.getConfig().isRecipeEnabled()) {
                        player.sendSystemMessage(Component.literal("Crafting Disabled!").withStyle(ChatFormatting.RED));
                        return 0;
                    } else {
                        OrbitalStrikeRecipes.showRecipes(player);
                        return 1;
                    }
                })
        );
    }

    private static void registerOsSettingCommand(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(
            (LiteralArgumentBuilder)((LiteralArgumentBuilder)Commands.literal("ossetting")
                    .requires(source -> source.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER)))
                .then(
                    Commands.argument("setting", StringArgumentType.word())
                        .suggests((ctx, builder) -> {
                            builder.suggest("recipe");
                            builder.suggest("rod-delay");
                            builder.suggest("proximity-range");
                            builder.suggest("arrow-velocity");
                            builder.suggest("arrow-delay");
                            builder.suggest("vanishing");
                            builder.suggest("detector-blink");
                            builder.suggest("detector-recipe");
                            builder.suggest("fast-hoppers");
                            builder.suggest("hopper-blink");
                            builder.suggest("guardian-radius");
                            builder.suggest("show-radius-guardian");
                            builder.suggest("guardian-clear-on-leave");
                            builder.suggest("rod-unbreakable");
                            builder.suggest("rod-break-delay");
                            return builder.buildFuture();
                        })
                        .then(
                            Commands.argument("value", StringArgumentType.greedyString())
                                .executes(
                                    ctx -> applyOsSetting(
                                        (CommandSourceStack)ctx.getSource(),
                                        StringArgumentType.getString(ctx, "setting"),
                                        StringArgumentType.getString(ctx, "value")
                                    )
                                )
                        )
                )
        );
    }

    public static String describeBanDuration(OrbitalStrikeConfig config) {
        String d = config.getBanDuration();
        return d.equals("-2") ? "Kick (no ban)" : config.formatBanDuration(d);
    }

    /** What's saved for a typed ban length (kick, permanent, 30m, 7d), or null when it isn't one. */
    public static String banLength(String typed) {
        String d = typed.toLowerCase(java.util.Locale.ROOT);
        if (d.equals("kick") || d.equals("-2")) {
            return "-2";
        }
        if (d.equals("permanent") || d.equals("-1")) {
            return "-1";
        }
        // 0 or a number too big to read would end up as a permanent ban
        return d.matches("[1-9]\\d{0,5}[smhd]") ? d : null;
    }

    /** Says so when a sub server's own settings are the ones shown or changed. */
    private static String onlyHere() {
        String sub = dev.stone.solsmod.sub.SubSettings.ownSettingsHere();
        return sub == null ? "" : " (sub server " + sub + " only)";
    }

    private static void registerDeathBanCommand(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(
            (LiteralArgumentBuilder)((LiteralArgumentBuilder)((LiteralArgumentBuilder)((LiteralArgumentBuilder)Commands.literal("deathban")
                            .requires(source -> source.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER)))
                        .executes(
                            ctx -> {
                                OrbitalStrikeConfig config = OrbitalStrikeWemmbuMod.getConfig();
                                ((CommandSourceStack)ctx.getSource())
                                    .sendSuccess(
                                        () -> Component.literal(
                                                "Death ban: " + (config.isDeathBanEnabled() ? "ON" : "OFF") + " | Ban length: " + describeBanDuration(config) + onlyHere()
                                            )
                                            .withStyle(ChatFormatting.GOLD),
                                        false
                                    );
                                return 1;
                            }
                        ))
                    .then(
                        ((LiteralArgumentBuilder)Commands.literal("duration")
                                .executes(
                                    ctx -> {
                                        ((CommandSourceStack)ctx.getSource())
                                            .sendSuccess(
                                                () -> Component.literal("Ban length: " + describeBanDuration(OrbitalStrikeWemmbuMod.getConfig()) + onlyHere()), false
                                            );
                                        return 1;
                                    }
                                ))
                            .then(
                                Commands.argument("value", StringArgumentType.word())
                                    .suggests((ctx, builder) -> suggest(Arrays.asList("kick", "permanent", "30m", "1h", "1d", "7d"), builder))
                                    .executes(ctx -> {
                                        CommandSourceStack source = (CommandSourceStack)ctx.getSource();
                                        OrbitalStrikeConfig config = OrbitalStrikeWemmbuMod.getConfig();
                                        String duration = banLength(StringArgumentType.getString(ctx, "value"));
                                        if (duration == null) {
                                            source.sendFailure(Component.literal("Invalid format! Use kick, permanent, or like 30m, 1h, 1d, 7d"));
                                            return 0;
                                        } else {
                                            config.setBanDuration(duration);
                                            config.save();
                                            source.sendSuccess(
                                                () -> Component.literal("Ban length set to: " + describeBanDuration(config) + onlyHere()).withStyle(ChatFormatting.GREEN),
                                                true
                                            );
                                            int back = dev.stone.solsmod.sub.SubServers.clearOldBans();
                                            if (back > 0) {
                                                source.sendSuccess(
                                                    () -> Component.literal(back + (back == 1 ? " death ban" : " death bans") + " lifted: they can join again")
                                                        .withStyle(ChatFormatting.GREEN),
                                                    true
                                                );
                                            }

                                            return 1;
                                        }
                                    })
                            )
                    ))
                .then(
                    Commands.argument("enabled", StringArgumentType.word())
                        .suggests((ctx, builder) -> suggest(Arrays.asList("true", "false"), builder))
                        .executes(ctx -> {
                            String value = StringArgumentType.getString(ctx, "enabled");
                            CommandSourceStack source = (CommandSourceStack)ctx.getSource();
                            OrbitalStrikeConfig config = OrbitalStrikeWemmbuMod.getConfig();
                            if (!value.equalsIgnoreCase("true") && !value.equalsIgnoreCase("false")) {
                                source.sendFailure(Component.literal("Invalid value! Use true, false, or duration <length>"));
                                return 0;
                            } else {
                                boolean on = value.equalsIgnoreCase("true");
                                config.setDeathBanEnabled(on);
                                config.save();
                                source.sendSuccess(() -> Component.literal("Death ban set to: " + on + onlyHere()).withStyle(ChatFormatting.GREEN), true);
                                return 1;
                            }
                        })
                )
        );
    }

    private static boolean canStrike(CommandSourceStack source) {
        ServerPlayer player = source.getPlayer();
        return player != null ? isAuthorized(player) : source.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER);
    }

    private static int startWitherCannon(CommandSourceStack source, int x, int y, int z, int shots, int size) {
        return startWitherCannon(source, x, y, z, shots, size, new Vec3(0.0, -1.0, 0.0));
    }

    private static Vec3 cannonDirection(ServerPlayer player) {
        double pitch = Math.toRadians(Math.max(45.0, Math.min(80.0, (double)player.getXRot())));
        double yaw = Math.toRadians(player.getYRot());
        double horizontal = Math.cos(pitch);
        return new Vec3(-Math.sin(yaw) * horizontal, -Math.sin(pitch), Math.cos(yaw) * horizontal);
    }

    private static int startWitherCannon(CommandSourceStack source, int x, int y, int z, int shots, int size, Vec3 travel) {
        ServerLevel level = source.getLevel();
        WitherCannon.start(level, x, y, z, shots, size, travel);
        String count = shots <= 0 ? "until /withercannon stop" : shots + (shots == 1 ? " shot" : " shots");
        source.sendSuccess(
            () -> Component.literal("Wither cannon firing at " + x + " " + y + " " + z + " every 2 seconds (" + count + ")")
                .withStyle(ChatFormatting.DARK_PURPLE),
            true
        );
        return 1;
    }

    private static int fireAtCrosshair(CommandSourceStack source, int shots, int size) {
        ServerPlayer player = source.getPlayer();
        if (player == null) {
            source.sendFailure(Component.literal("Only players can use crosshair. Use /withercannon fire <x> <y> <z>"));
            return 0;
        } else {
            BlockPos pos = OrbitalStrikeLogic.aimOrSelf(player, 1000.0);
            return startWitherCannon(source, pos.getX(), pos.getY(), pos.getZ(), shots, size, cannonDirection(player));
        }
    }

    private static void registerWitherCannonCommand(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(
            (LiteralArgumentBuilder)((LiteralArgumentBuilder)((LiteralArgumentBuilder)Commands.literal("withercannon")
                        .requires(OrbitalStrikeCommands::canStrike))
                    .then(
                        ((LiteralArgumentBuilder)Commands.literal("fire")
                                .then(
                                    ((LiteralArgumentBuilder)Commands.literal("crosshair")
                                            .executes(ctx -> fireAtCrosshair((CommandSourceStack)ctx.getSource(), 0, 10)))
                                        .then(
                                            ((RequiredArgumentBuilder)Commands.argument("shots", IntegerArgumentType.integer(1, 10000))
                                                    .executes(
                                                        ctx -> fireAtCrosshair(
                                                            (CommandSourceStack)ctx.getSource(), IntegerArgumentType.getInteger(ctx, "shots"), 10
                                                        )
                                                    ))
                                                .then(
                                                    Commands.argument("size", IntegerArgumentType.integer(1, 32))
                                                        .executes(
                                                            ctx -> fireAtCrosshair(
                                                                (CommandSourceStack)ctx.getSource(),
                                                                IntegerArgumentType.getInteger(ctx, "shots"),
                                                                IntegerArgumentType.getInteger(ctx, "size")
                                                            )
                                                        )
                                                )
                                        )
                                ))
                            .then(
                                Commands.argument("x", IntegerArgumentType.integer())
                                    .then(
                                        Commands.argument("y", IntegerArgumentType.integer())
                                            .then(
                                                ((RequiredArgumentBuilder)Commands.argument("z", IntegerArgumentType.integer())
                                                        .executes(
                                                            ctx -> startWitherCannon(
                                                                (CommandSourceStack)ctx.getSource(),
                                                                IntegerArgumentType.getInteger(ctx, "x"),
                                                                IntegerArgumentType.getInteger(ctx, "y"),
                                                                IntegerArgumentType.getInteger(ctx, "z"),
                                                                0,
                                                                10
                                                            )
                                                        ))
                                                    .then(
                                                        ((RequiredArgumentBuilder)Commands.argument("shots", IntegerArgumentType.integer(1, 10000))
                                                                .executes(
                                                                    ctx -> startWitherCannon(
                                                                        (CommandSourceStack)ctx.getSource(),
                                                                        IntegerArgumentType.getInteger(ctx, "x"),
                                                                        IntegerArgumentType.getInteger(ctx, "y"),
                                                                        IntegerArgumentType.getInteger(ctx, "z"),
                                                                        IntegerArgumentType.getInteger(ctx, "shots"),
                                                                        10
                                                                    )
                                                                ))
                                                            .then(
                                                                Commands.argument("size", IntegerArgumentType.integer(1, 32))
                                                                    .executes(
                                                                        ctx -> startWitherCannon(
                                                                            (CommandSourceStack)ctx.getSource(),
                                                                            IntegerArgumentType.getInteger(ctx, "x"),
                                                                            IntegerArgumentType.getInteger(ctx, "y"),
                                                                            IntegerArgumentType.getInteger(ctx, "z"),
                                                                            IntegerArgumentType.getInteger(ctx, "shots"),
                                                                            IntegerArgumentType.getInteger(ctx, "size")
                                                                        )
                                                                    )
                                                            )
                                                    )
                                            )
                                    )
                            )
                    ))
                .then(
                    Commands.literal("stop")
                        .executes(
                            ctx -> {
                                int n = WitherCannon.stopAll();
                                ((CommandSourceStack)ctx.getSource())
                                    .sendSuccess(
                                        () -> Component.literal(
                                                n == 0 ? "No wither cannons are firing." : "Stopped " + n + " wither cannon" + (n == 1 ? "" : "s") + "."
                                            )
                                            .withStyle(ChatFormatting.YELLOW),
                                        true
                                    );
                                return n;
                            }
                        )
                )
        );
    }

    private static void registerDeathSoundCommand(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(
            (LiteralArgumentBuilder)((LiteralArgumentBuilder)((LiteralArgumentBuilder)((LiteralArgumentBuilder)((LiteralArgumentBuilder)((LiteralArgumentBuilder)Commands.literal(
                                        "deathsound"
                                    )
                                    .requires(source -> source.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER)))
                                .executes(
                                    ctx -> {
                                        OrbitalStrikeConfig config = OrbitalStrikeWemmbuMod.getConfig();
                                        ((CommandSourceStack)ctx.getSource())
                                            .sendSuccess(
                                                () -> Component.literal(
                                                        "Death sound: "
                                                            + (config.isDeathSoundEnabled() ? "ON" : "OFF")
                                                            + " | Sound: "
                                                            + config.getDeathSound()
                                                            + " | Heard within: "
                                                            + config.getProximityRange()
                                                            + " blocks (/solsmod-setting proximity-range)"
                                                    )
                                                    .withStyle(ChatFormatting.GOLD),
                                                false
                                            );
                                        return 1;
                                    }
                                ))
                            .then(Commands.literal("on").executes(ctx -> setDeathSoundEnabled((CommandSourceStack)ctx.getSource(), true))))
                        .then(Commands.literal("off").executes(ctx -> setDeathSoundEnabled((CommandSourceStack)ctx.getSource(), false))))
                    .then(
                        Commands.literal("sound")
                            .then(
                                Commands.argument("name", StringArgumentType.greedyString())
                                    .suggests(
                                        (ctx, builder) -> {
                                            String typed = builder.getRemaining().toLowerCase();
                                            BuiltInRegistries.SOUND_EVENT
                                                .keySet()
                                                .stream()
                                                .map(id -> id.getNamespace().equals("minecraft") ? id.getPath() : id.toString())
                                                .filter(name -> name.contains(typed))
                                                .sorted()
                                                .limit(200L)
                                                .forEach(builder::suggest);
                                            return builder.buildFuture();
                                        }
                                    )
                                    .executes(ctx -> {
                                        CommandSourceStack source = (CommandSourceStack)ctx.getSource();
                                        String value = StringArgumentType.getString(ctx, "name");
                                        Holder<SoundEvent> sound = DeathBanHandler.findSound(value);
                                        if (sound == null) {
                                            source.sendFailure(Component.literal("Unknown sound '" + value + "'. Example: entity.wither.spawn"));
                                            return 0;
                                        } else {
                                            String soundName = sound.unwrapKey().map(k -> k.identifier().toString()).orElse(value);
                                            OrbitalStrikeConfig config = OrbitalStrikeWemmbuMod.getConfig();
                                            config.setDeathSound(soundName);
                                            config.save();
                                            source.sendSuccess(
                                                () -> Component.literal("Death sound set to: " + soundName).withStyle(ChatFormatting.GREEN), true
                                            );
                                            return 1;
                                        }
                                    })
                            )
                    ))
                .then(
                    Commands.literal("range")
                        .executes(
                            ctx -> {
                                ((CommandSourceStack)ctx.getSource())
                                    .sendFailure(
                                        Component.literal(
                                            "The death sound now uses the proximity range. Change it with /solsmod-setting proximity-range <blocks>"
                                        )
                                    );
                                return 0;
                            }
                        )
                )
        );
    }

    private static int setDeathSoundEnabled(CommandSourceStack source, boolean on) {
        OrbitalStrikeConfig config = OrbitalStrikeWemmbuMod.getConfig();
        config.setDeathSoundEnabled(on);
        config.save();
        source.sendSuccess(() -> Component.literal("Death sound " + (on ? "ON" : "OFF")).withStyle(on ? ChatFormatting.GREEN : ChatFormatting.YELLOW), true);
        return on ? 1 : 0;
    }

    private static void registerProximityMessagesCommand(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(
            (LiteralArgumentBuilder)((LiteralArgumentBuilder)Commands.literal("proximitymessages")
                    .requires(source -> source.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER)))
                .then(Commands.argument("enabled", StringArgumentType.word()).suggests((ctx, builder) -> {
                    builder.suggest("true");
                    builder.suggest("false");
                    return builder.buildFuture();
                }).executes(ctx -> {
                    String value = StringArgumentType.getString(ctx, "enabled");
                    CommandSourceStack source = (CommandSourceStack)ctx.getSource();
                    OrbitalStrikeConfig config = OrbitalStrikeWemmbuMod.getConfig();
                    if (value.equalsIgnoreCase("true")) {
                        config.setProximityMessagesEnabled(true);
                        config.save();
                        source.sendSuccess(() -> Component.literal("Proximity messages set to: true").withStyle(ChatFormatting.GREEN), true);
                    } else {
                        if (!value.equalsIgnoreCase("false")) {
                            source.sendFailure(Component.literal("Invalid value! Use true or false"));
                            return 0;
                        }

                        config.setProximityMessagesEnabled(false);
                        config.save();
                        source.sendSuccess(() -> Component.literal("Proximity messages set to: false").withStyle(ChatFormatting.GREEN), true);
                    }

                    return 1;
                }))
        );
    }

    private static int executeGivefBasic(CommandContext<CommandSourceStack> ctx) {
        String payload = StringArgumentType.getString(ctx, "payload");
        String typeOrAmount = StringArgumentType.getString(ctx, "type_or_amount");

        ServerPlayer player;
        try {
            player = ((CommandSourceStack)ctx.getSource()).getPlayerOrException();
        } catch (Exception var6) {
            return 0;
        }

        if (payload.equalsIgnoreCase("railgun")) {
            if (!typeOrAmount.equalsIgnoreCase("straight")) {
                ((CommandSourceStack)ctx.getSource()).sendFailure(Component.literal("Invalid railgun type! Use 'straight'"));
                return 0;
            } else {
                ((CommandSourceStack)ctx.getSource()).sendFailure(Component.literal("Usage: /solsmod-give railgun straight <amount> [radius]"));
                return 0;
            }
        } else {
            Integer amount = parseIntOrNull(typeOrAmount);
            if (amount != null && amount >= 1 && amount <= 64) {
                if (payload.equalsIgnoreCase("stab")) {
                    for (int i = 0; i < amount; i++) {
                        player.addItem(OrbitalItems.applyRodVanishing(OrbitalItems.createStabShot(), player));
                    }
                } else if (payload.equalsIgnoreCase("nuke")) {
                    for (int i = 0; i < amount; i++) {
                        player.addItem(OrbitalItems.applyRodVanishing(OrbitalItems.createNukeShot(null), player));
                    }
                } else if (payload.equalsIgnoreCase("withernuke")) {
                    for (int i = 0; i < amount; i++) {
                        player.addItem(OrbitalItems.applyRodVanishing(OrbitalItems.createWitherNuke(null), player));
                    }
                } else if (payload.equalsIgnoreCase("minecart")) {
                    for (int i = 0; i < amount; i++) {
                        player.addItem(OrbitalItems.applyRodVanishing(OrbitalItems.createMinecartNuke(null), player));
                    }
                } else if (payload.equalsIgnoreCase("witherstab")) {
                    for (int i = 0; i < amount; i++) {
                        player.addItem(OrbitalItems.applyRodVanishing(OrbitalItems.createWitherStab(), player));
                    }
                } else {
                    if (!payload.equalsIgnoreCase("wolf")) {
                        if (payload.equalsIgnoreCase("stasis")) {
                            ((CommandSourceStack)ctx.getSource())
                                .sendFailure(Component.literal("Usage: /solsmod-give stasis <amount> <x|crosshair> <y|crosshair> <z|crosshair>"));
                            return 0;
                        }

                        ((CommandSourceStack)ctx.getSource()).sendFailure(Component.literal("Invalid payload!"));
                        return 0;
                    }

                    for (int i = 0; i < amount; i++) {
                        player.addItem(OrbitalItems.applyRodVanishing(OrbitalItems.createWolfShot(150), player));
                    }
                }

                return 1;
            } else {
                ((CommandSourceStack)ctx.getSource()).sendFailure(Component.literal("Amount must be between 1 and 64!"));
                return 0;
            }
        }
    }

    private static int executeGivefWithAmount(CommandContext<CommandSourceStack> ctx) {
        String payload = StringArgumentType.getString(ctx, "payload");
        String typeOrAmount = StringArgumentType.getString(ctx, "type_or_amount");
        String amountOrCoord = StringArgumentType.getString(ctx, "amount_or_coord");

        ServerPlayer player;
        try {
            player = ((CommandSourceStack)ctx.getSource()).getPlayerOrException();
        } catch (Exception var8) {
            return 0;
        }

        if (payload.equalsIgnoreCase("railgun")) {
            if (!typeOrAmount.equalsIgnoreCase("straight")) {
                ((CommandSourceStack)ctx.getSource()).sendFailure(Component.literal("Invalid railgun type! Use 'straight'"));
                return 0;
            } else {
                Integer amount = parseIntOrNull(amountOrCoord);
                if (amount != null && amount >= 1 && amount <= 64) {
                    for (int i = 0; i < amount; i++) {
                        player.addItem(OrbitalItems.applyRodVanishing(OrbitalItems.createRailgun("straight", 1.0), player));
                    }

                    return 1;
                } else {
                    ((CommandSourceStack)ctx.getSource()).sendFailure(Component.literal("Amount must be between 1 and 64!"));
                    return 0;
                }
            }
        } else {
            Integer firstNum = parseIntOrNull(typeOrAmount);
            if (firstNum == null) {
                ((CommandSourceStack)ctx.getSource()).sendFailure(Component.literal("Invalid amount!"));
                return 0;
            } else if (payload.equalsIgnoreCase("nuke")) {
                Integer ringSize = parseIntOrNull(amountOrCoord);
                if (ringSize != null && ringSize >= 1 && ringSize <= 32) {
                    for (int i = 0; i < firstNum; i++) {
                        player.addItem(OrbitalItems.applyRodVanishing(OrbitalItems.createNukeShot(ringSize), player));
                    }

                    return 1;
                } else {
                    ((CommandSourceStack)ctx.getSource()).sendFailure(Component.literal("Ring size must be between 1 and 32!"));
                    return 0;
                }
            } else if (payload.equalsIgnoreCase("minecart")) {
                Integer ringSize = parseIntOrNull(amountOrCoord);
                if (ringSize != null && ringSize >= 1 && ringSize <= 12) {
                    for (int i = 0; i < firstNum; i++) {
                        player.addItem(OrbitalItems.applyRodVanishing(OrbitalItems.createMinecartNuke(ringSize), player));
                    }

                    return 1;
                } else {
                    ((CommandSourceStack)ctx.getSource()).sendFailure(Component.literal("Ring size must be between 1 and 12!"));
                    return 0;
                }
            } else if (payload.equalsIgnoreCase("withernuke")) {
                Integer ringSize = parseIntOrNull(amountOrCoord);
                if (ringSize != null && ringSize >= 1 && ringSize <= 32) {
                    for (int i = 0; i < firstNum; i++) {
                        player.addItem(OrbitalItems.applyRodVanishing(OrbitalItems.createWitherNuke(ringSize), player));
                    }

                    return 1;
                } else {
                    ((CommandSourceStack)ctx.getSource()).sendFailure(Component.literal("Ring size must be between 1 and 32!"));
                    return 0;
                }
            } else if (!payload.equalsIgnoreCase("wolf")) {
                if (payload.equalsIgnoreCase("stasis")) {
                    ((CommandSourceStack)ctx.getSource())
                        .sendFailure(Component.literal("Usage: /solsmod-give stasis <amount> <x|crosshair> <y|crosshair> <z|crosshair>"));
                    return 0;
                } else {
                    ((CommandSourceStack)ctx.getSource()).sendFailure(Component.literal("Invalid command format"));
                    return 0;
                }
            } else {
                Integer wolfAmount = parseIntOrNull(amountOrCoord);
                if (wolfAmount == null || wolfAmount < 1) {
                    ((CommandSourceStack)ctx.getSource()).sendFailure(Component.literal("Invalid wolf amount!"));
                    return 0;
                } else if (wolfAmount > 500) {
                    player.sendSystemMessage(Component.literal("Wolf amount cannot exceed 500 to prevent server crashes!").withStyle(ChatFormatting.RED));
                    return 0;
                } else {
                    for (int i = 0; i < firstNum; i++) {
                        player.addItem(OrbitalItems.applyRodVanishing(OrbitalItems.createWolfShot(wolfAmount), player));
                    }

                    return 1;
                }
            }
        }
    }

    private static int executeGivefWithRadius(CommandContext<CommandSourceStack> ctx) {
        String payload = StringArgumentType.getString(ctx, "payload");
        String typeOrAmount = StringArgumentType.getString(ctx, "type_or_amount");
        String amountOrCoord = StringArgumentType.getString(ctx, "amount_or_coord");
        String radiusOrY = StringArgumentType.getString(ctx, "radius_or_y");

        ServerPlayer player;
        try {
            player = ((CommandSourceStack)ctx.getSource()).getPlayerOrException();
        } catch (Exception var9) {
            return 0;
        }

        if (payload.equalsIgnoreCase("railgun")) {
            if (!typeOrAmount.equalsIgnoreCase("straight")) {
                ((CommandSourceStack)ctx.getSource()).sendFailure(Component.literal("Invalid railgun type! Use 'straight'"));
                return 0;
            } else {
                Integer amount = parseIntOrNull(amountOrCoord);
                if (amount != null && amount >= 1 && amount <= 64) {
                    Double radius = parseDoubleOrNull(radiusOrY);
                    if (radius != null && !(radius < 0.0) && !(radius > 50.0)) {
                        for (int i = 0; i < amount; i++) {
                            player.addItem(OrbitalItems.applyRodVanishing(OrbitalItems.createRailgun("straight", radius), player));
                        }

                        return 1;
                    } else {
                        ((CommandSourceStack)ctx.getSource()).sendFailure(Component.literal("Arrow radius must be between 0 and 50!"));
                        return 0;
                    }
                } else {
                    ((CommandSourceStack)ctx.getSource()).sendFailure(Component.literal("Amount must be between 1 and 64!"));
                    return 0;
                }
            }
        } else if (!payload.equalsIgnoreCase("stasis")) {
            ((CommandSourceStack)ctx.getSource()).sendFailure(Component.literal("Invalid payload!"));
            return 0;
        } else {
            ((CommandSourceStack)ctx.getSource())
                .sendFailure(Component.literal("Usage: /solsmod-give stasis <amount> <x|crosshair> <y|crosshair> <z|crosshair>"));
            return 0;
        }
    }

    private static int executeGivefStasisCoords(CommandContext<CommandSourceStack> ctx) {
        String payload = StringArgumentType.getString(ctx, "payload");
        String amountStr = StringArgumentType.getString(ctx, "type_or_amount");
        String xStr = StringArgumentType.getString(ctx, "amount_or_coord");
        String yStr = StringArgumentType.getString(ctx, "radius_or_y");
        String zStr = StringArgumentType.getString(ctx, "z");

        ServerPlayer player;
        try {
            player = ((CommandSourceStack)ctx.getSource()).getPlayerOrException();
        } catch (Exception var12) {
            return 0;
        }

        if (!payload.equalsIgnoreCase("stasis")) {
            ((CommandSourceStack)ctx.getSource()).sendFailure(Component.literal("X Y Z coordinates only work with 'stasis' payload!"));
            return 0;
        } else {
            Integer amount = parseIntOrNull(amountStr);
            if (amount != null && amount >= 1 && amount <= 64) {
                Integer x = null;
                if (xStr.equalsIgnoreCase("crosshair")) {
                    x = Integer.MIN_VALUE;
                } else {
                    x = parseIntOrNull(xStr);
                    if (x == null) {
                        ((CommandSourceStack)ctx.getSource()).sendFailure(Component.literal("Invalid X coordinate!"));
                        return 0;
                    }
                }

                Integer y = null;
                if (yStr.equalsIgnoreCase("crosshair")) {
                    y = Integer.MIN_VALUE;
                } else {
                    y = parseIntOrNull(yStr);
                    if (y == null) {
                        ((CommandSourceStack)ctx.getSource()).sendFailure(Component.literal("Invalid Y coordinate!"));
                        return 0;
                    }
                }

                Integer z = null;
                if (zStr.equalsIgnoreCase("crosshair")) {
                    z = Integer.MIN_VALUE;
                } else {
                    z = parseIntOrNull(zStr);
                    if (z == null) {
                        ((CommandSourceStack)ctx.getSource()).sendFailure(Component.literal("Invalid Z coordinate!"));
                        return 0;
                    }
                }

                for (int i = 0; i < amount; i++) {
                    player.addItem(OrbitalItems.applyRodVanishing(OrbitalItems.createStasis(x, y, z), player));
                }

                return 1;
            } else {
                ((CommandSourceStack)ctx.getSource()).sendFailure(Component.literal("Amount must be between 1 and 64!"));
                return 0;
            }
        }
    }

    private static Integer parseIntOrNull(String str) {
        try {
            return Integer.parseInt(str);
        } catch (NumberFormatException var2) {
            return null;
        }
    }

    private static Double parseDoubleOrNull(String str) {
        try {
            return Double.parseDouble(str);
        } catch (NumberFormatException var2) {
            return null;
        }
    }

    private static void authorize(ServerPlayer player, int seconds) {
        OrbitalStrikeWemmbuMod.getAuthorizations().put(player.getUUID(), System.currentTimeMillis() + seconds * 1000L);
        player.level().getServer().getCommands().sendCommands(player);
    }

    public static boolean isAuthorized(ServerPlayer player) {
        if (player.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER)) {
            return true;
        } else {
            UUID id = player.getUUID();
            if (!OrbitalStrikeWemmbuMod.getAuthorizations().containsKey(id)) {
                return false;
            } else if (System.currentTimeMillis() >= OrbitalStrikeWemmbuMod.getAuthorizations().get(id)) {
                OrbitalStrikeWemmbuMod.getAuthorizations().remove(id);
                return false;
            } else {
                return true;
            }
        }
    }

    private static int executeCrosshairStrike(CommandContext<CommandSourceStack> ctx, Integer size) {
        String payload = StringArgumentType.getString(ctx, "payload");
        CommandSourceStack source = (CommandSourceStack)ctx.getSource();

        try {
            ServerPlayer player = source.getPlayerOrException();
            BlockPos pos = OrbitalStrikeLogic.aimOrSelf(player, 1500.0);
            int x = pos.getX();
            int z = pos.getZ();
            int finalSize = size != null ? size : 10;
            double delaySeconds = OrbitalStrikeWemmbuMod.getConfig().getRodDelay();
            long delayMillis = (long)(delaySeconds * 1000.0);
            source.getServer().execute(() -> OrbitalStrikeWemmbuMod.DELAYS.schedule(new TimerTask() {
                @Override
                public void run() {
                    source.getServer().execute(() -> {
                        Level world = source.getLevel();
                        int groundY = pos.getY();
                        if ("nuke".equalsIgnoreCase(payload)) {
                            OrbitalStrikeLogic.summonNuke(world, x, groundY + 72, z, finalSize);
                        } else if ("stab".equalsIgnoreCase(payload)) {
                            OrbitalStrikeLogic.summonStab(world, x, z, groundY);
                        } else {
                            source.sendFailure(Component.literal("Unknown payload: " + payload));
                        }
                    });
                }
            }, delayMillis));
            return 1;
        } catch (Exception var13) {
            source.sendFailure(Component.literal("Player required for crosshair mode"));
            return 0;
        }
    }

    private static int executeStrike(CommandContext<CommandSourceStack> ctx, String worldName, Integer size) {
        String payload = StringArgumentType.getString(ctx, "payload");
        int x = IntegerArgumentType.getInteger(ctx, "x");
        int y = IntegerArgumentType.getInteger(ctx, "y");
        int z = IntegerArgumentType.getInteger(ctx, "z");
        CommandSourceStack source = (CommandSourceStack)ctx.getSource();
        Level world = (Level)(worldName != null ? parseWorld(source.getServer(), worldName) : source.getLevel());
        if (world == null) {
            source.sendFailure(Component.literal("World not found: " + worldName).withStyle(ChatFormatting.RED));
            return 0;
        } else {
            int finalSize = size != null ? size : 10;
            double delaySeconds = OrbitalStrikeWemmbuMod.getConfig().getRodDelay();
            long delayMillis = (long)(delaySeconds * 1000.0);
            source.getServer().execute(() -> OrbitalStrikeWemmbuMod.DELAYS.schedule(new TimerTask() {
                @Override
                public void run() {
                    source.getServer().execute(() -> {
                        if ("nuke".equalsIgnoreCase(payload)) {
                            OrbitalStrikeLogic.summonNuke(world, x, y + 72, z, finalSize);
                        } else if ("stab".equalsIgnoreCase(payload)) {
                            OrbitalStrikeLogic.summonStab(world, x, z, y);
                        } else {
                            source.sendFailure(Component.literal("Unknown payload: " + payload));
                        }
                    });
                }
            }, delayMillis));
            return 1;
        }
    }

    private static Level parseWorld(MinecraftServer server, String worldName) {
        String var2 = worldName.toLowerCase();
        switch (var2) {
            case "overworld":
            case "world":
                return server.overworld();
            case "nether":
            case "the_nether":
            case "world_nether":
                return server.getLevel(Level.NETHER);
            case "end":
            case "the_end":
            case "world_the_end":
                return server.getLevel(Level.END);
            default:
                for (ServerLevel w : server.getAllLevels()) {
                    if (w.dimension().identifier().getPath().equals(worldName)) {
                        return w;
                    }
                }

                return null;
        }
    }

    public static int applyOsSetting(CommandSourceStack source, String setting, String value) {
        OrbitalStrikeConfig config = OrbitalStrikeWemmbuMod.getConfig();
        if (setting.equalsIgnoreCase("recipe")) {
            if (value.equalsIgnoreCase("true")) {
                config.setRecipeEnabled(true);
                config.save();
                source.sendSuccess(() -> Component.literal("Recipe enabled set to: true").withStyle(ChatFormatting.GREEN), true);
            } else if (value.equalsIgnoreCase("false")) {
                config.setRecipeEnabled(false);
                config.save();
                source.sendSuccess(() -> Component.literal("Recipe enabled set to: false").withStyle(ChatFormatting.GREEN), true);
            } else {
                source.sendFailure(Component.literal("Invalid value! Use true or false"));
            }

            return 1;
        } else if (setting.equalsIgnoreCase("rod-delay")) {
            try {
                double delay = Double.parseDouble(value);
                if (!(delay < 0.0) && !(delay > 60.0)) {
                    config.setRodDelay(delay);
                    config.save();
                    source.sendSuccess(() -> Component.literal("Rod delay set to: " + delay + " seconds").withStyle(ChatFormatting.GREEN), true);
                    return 1;
                } else {
                    source.sendFailure(Component.literal("Delay must be between 0 and 60 seconds!"));
                    return 0;
                }
            } catch (NumberFormatException var8) {
                source.sendFailure(Component.literal("Invalid number!"));
                return 0;
            }
        } else if (setting.equalsIgnoreCase("proximity-range")) {
            try {
                double range = Double.parseDouble(value);
                if (!(range < 0.0) && !(range > 10000.0)) {
                    config.setProximityRange(range);
                    config.save();
                    source.sendSuccess(() -> Component.literal("Proximity range set to: " + range + " blocks").withStyle(ChatFormatting.GREEN), true);
                    return 1;
                } else {
                    source.sendFailure(Component.literal("Range must be between 0 and 10000 blocks!"));
                    return 0;
                }
            } catch (NumberFormatException var9) {
                source.sendFailure(Component.literal("Invalid number!"));
                return 0;
            }
        } else if (setting.equalsIgnoreCase("arrow-velocity")) {
            try {
                double velocity = Double.parseDouble(value);
                if (!(velocity < 0.0) && !(velocity > 50000.0)) {
                    config.setArrowVelocity(velocity);
                    config.save();
                    source.sendSuccess(() -> Component.literal("Arrow velocity set to: " + velocity).withStyle(ChatFormatting.GREEN), true);
                    return 1;
                } else {
                    source.sendFailure(Component.literal("Velocity must be between 0 and 50000!"));
                    return 0;
                }
            } catch (NumberFormatException var10) {
                source.sendFailure(Component.literal("Invalid number!"));
                return 0;
            }
        } else if (setting.equalsIgnoreCase("arrow-delay")) {
            String delay = value.toLowerCase();
            if (!delay.matches("\\d+[sm]")) {
                source.sendFailure(Component.literal("Invalid format! Use format like: 4s, 30s, 1m"));
                return 0;
            } else {
                config.setRailgunDelay(delay);
                config.save();
                source.sendSuccess(() -> Component.literal("Arrow delay set to: " + delay).withStyle(ChatFormatting.GREEN), true);
                return 1;
            }
        } else if (setting.equalsIgnoreCase("rod-unbreakable")) {
            if (!value.equalsIgnoreCase("true") && !value.equalsIgnoreCase("false")) {
                source.sendFailure(Component.literal("Invalid value! Use true or false"));
                return 0;
            } else {
                boolean on = value.equalsIgnoreCase("true");
                config.setRodUnbreakable(on);
                config.save();
                source.sendSuccess(
                    () -> Component.literal("Rods " + (on ? "no longer break" : "break again") + " when used (strike rods + Event Detector rods)")
                        .withStyle(ChatFormatting.GREEN),
                    true
                );
                return 1;
            }
        } else if (setting.equalsIgnoreCase("pearl-drop-totem-sound") || setting.equalsIgnoreCase("pearl-drop-detector-rod")) {
            String v = value.trim().toLowerCase();
            if (!v.equals("true") && !v.equals("false")) {
                source.sendFailure(Component.literal("Use true or false"));
                return 0;
            } else {
                boolean on = v.equals("true");
                String msg;
                if (setting.equalsIgnoreCase("pearl-drop-totem-sound")) {
                    config.setPearlDropTotemSound(on);
                    msg = on ? "Totem pop sound ON when spawning Pearl Drop NPCs" : "Totem pop sound OFF when spawning Pearl Drop NPCs";
                } else {
                    config.setPearlDropDetectorRod(on);
                    msg = on
                        ? "Pearl Drop rods now act like Event Detector rods: they fire on cast and use rod-break-delay, rod-unbreakable and vanishing"
                        : "Pearl Drop rods are normal again: they fire when you pull them in and don't break";
                }

                config.save();
                source.sendSuccess(() -> Component.literal(msg).withStyle(ChatFormatting.GREEN), true);
                return 1;
            }
        } else if (setting.equalsIgnoreCase("npc-behavior")) {
            String v = value.trim().toLowerCase();
            if (!v.equals("idle") && !v.equals("walk") && !v.equals("fight") && !v.equals("chungie") && !v.equals("wedge") && !v.equals("life")) {
                source.sendFailure(Component.literal("Use idle, walk, fight, chungie, wedge or life"));
                return 0;
            } else {
                config.setNpcBehavior(v);
                config.save();

                String msg = switch (v) {
                    case "walk" -> "NPCs now wander around where they landed";
                    case "fight" -> "NPCs now fight hostile mobs nearby with their weapon (and wander when there's nothing to fight)";
                    case "life" -> "Life mode: NPCs just live: explore, chop trees, mine ores they see, hunt when hungry and fight monsters";
                    case "wedge" -> "Wedge mode: NPCs follow whoever pulled the rod in a V formation and attack monsters and other players within "
                        + (int)config.getNpcGuardRadius()
                        + " blocks of them";
                    case "chungie" -> "Chungie mode: NPCs now surround and attack any player nearby, on Peaceful too (creative, spectator and vanished players are left alone, and nobody gets hurt in the lobby)";
                    default -> "NPCs now stand still";
                };
                source.sendSuccess(() -> Component.literal(msg).withStyle(ChatFormatting.GREEN), true);
                return 1;
            }
        } else if (setting.equalsIgnoreCase("fox-keep-swords")) {
            String v = value.trim().toLowerCase();
            if (!v.equals("true") && !v.equals("false")) {
                source.sendFailure(Component.literal("Use true or false"));
                return 0;
            } else {
                boolean on = v.equals("true");
                config.setFoxKeepSwords(on);
                config.save();
                source.sendSuccess(
                    () -> Component.literal(on ? "Cannon foxes never drop their swords" : "Cannon foxes drop their swords when they die")
                        .withStyle(ChatFormatting.GREEN),
                    true
                );
                return 1;
            }
        } else if (setting.equalsIgnoreCase("clear-lava")) {
            String v = value.trim().toLowerCase();
            if (!v.equals("true") && !v.equals("false")) {
                source.sendFailure(Component.literal("Use true or false"));
                return 0;
            } else {
                boolean on = v.equals("true");
                config.setClearLava(on);
                config.save();
                dev.stone.solsmod.ClearLavaSync.syncAll(source.getServer());
                source.sendSuccess(
                    () -> Component.literal(on
                            ? "Players can make the lava they are under clear again (/solsmod-clearlava)"
                            : "Lava stays orange for everyone on this server now")
                        .withStyle(ChatFormatting.GREEN),
                    true
                );
                return 1;
            }
        } else if (setting.equalsIgnoreCase("npc-tab-list")) {
            String v = value.trim().toLowerCase();
            if (!v.equals("true") && !v.equals("false")) {
                source.sendFailure(Component.literal("Use true or false"));
                return 0;
            } else {
                boolean on = v.equals("true");
                config.setNpcTabList(on);
                config.save();
                source.sendSuccess(
                    () -> Component.literal(on ? "NPCs now show in the Tab player list" : "NPCs no longer show in the Tab player list")
                        .withStyle(ChatFormatting.GREEN),
                    true
                );
                return 1;
            }
        } else if (setting.equalsIgnoreCase("pearl-drop-fresh-npcs")) {
            String v = value.trim().toLowerCase();
            if (!v.equals("true") && !v.equals("false")) {
                source.sendFailure(Component.literal("Use true or false"));
                return 0;
            } else {
                boolean on = v.equals("true");
                config.setPearlDropFreshNpcs(on);
                config.save();
                source.sendSuccess(
                    () -> Component.literal(
                            on
                                ? "Pearl Drops with only NPCs linked now spawn brand-new NPCs every pull: death bans don't apply to them"
                                : "Pearl Drop NPCs use death bans again"
                        )
                        .withStyle(ChatFormatting.GREEN),
                    true
                );
                return 1;
            }
        } else if (setting.equalsIgnoreCase("pearl-drop-rod-count")) {
            String v = value.trim().toLowerCase();
            if (!v.equals("true") && !v.equals("false")) {
                source.sendFailure(Component.literal("Use true or false"));
                return 0;
            } else {
                boolean on = v.equals("true");
                config.setPearlDropRodCount(on);
                config.save();
                source.sendSuccess(
                    () -> Component.literal(
                            on ? "Pearl Drop rods now show how many are linked in their name" : "Pearl Drop rods no longer show the linked count"
                        )
                        .withStyle(ChatFormatting.GREEN),
                    true
                );
                return 1;
            }
        } else if (setting.equalsIgnoreCase("pearl-drop-replace-npcs")) {
            String v = value.trim().toLowerCase();
            if (!v.equals("true") && !v.equals("false")) {
                source.sendFailure(Component.literal("Use true or false"));
                return 0;
            } else {
                boolean on = v.equals("true");
                config.setPearlDropReplaceNpcs(on);
                config.save();
                source.sendSuccess(
                    () -> Component.literal(
                            on
                                ? "Each Pearl Drop rod throw now removes the NPCs from that block's previous throw"
                                : "Pearl Drop NPCs from earlier throws now stay"
                        )
                        .withStyle(ChatFormatting.GREEN),
                    true
                );
                return 1;
            }
        } else if (setting.equalsIgnoreCase("pearl-drop-npcs-per-click")) {
            try {
                int n = Integer.parseInt(value.trim());
                if (n >= 1 && n <= 50) {
                    config.setPearlDropNpcsPerClick(n);
                    config.save();
                    source.sendSuccess(
                        () -> Component.literal("Each totem click now spawns " + n + (n == 1 ? " NPC" : " NPCs")).withStyle(ChatFormatting.GREEN), true
                    );
                    return 1;
                } else {
                    source.sendFailure(Component.literal("Must be between 1 and 50"));
                    return 0;
                }
            } catch (NumberFormatException var11) {
                source.sendFailure(Component.literal("Invalid number! Example: 5"));
                return 0;
            }
        } else if (setting.equalsIgnoreCase("wither-stab-mode")) {
            String mode = value.trim().toLowerCase();
            if (!mode.equals("bedrock") && !mode.equals("crater")) {
                source.sendFailure(Component.literal("Use 'bedrock' or 'crater'"));
                return 0;
            } else {
                config.setWitherStabMode(mode);
                config.save();
                source.sendSuccess(
                    () -> Component.literal(
                            mode.equals("bedrock") ? "Wither Stab now digs all the way down to bedrock" : "Wither Stab now makes a TNT-sized crater"
                        )
                        .withStyle(ChatFormatting.GREEN),
                    true
                );
                return 1;
            }
        } else if (setting.equalsIgnoreCase("rod-break-delay")) {
            try {
                double secs = Double.parseDouble(value.toLowerCase().replace("s", ""));
                if (!(secs < 0.0) && !(secs > 60.0)) {
                    config.setRodBreakDelay(secs);
                    config.save();
                    source.sendSuccess(
                        () -> Component.literal(
                                secs <= 0.0
                                    ? "Rods break instantly again when cast (strike rods + Event Detector rods)"
                                    : "Rods now cast out and break after " + secs + "s (strike rods + Event Detector rods)"
                            )
                            .withStyle(ChatFormatting.GREEN),
                        true
                    );
                    return 1;
                } else {
                    source.sendFailure(Component.literal("Delay must be between 0 and 60 seconds!"));
                    return 0;
                }
            } catch (NumberFormatException var12) {
                source.sendFailure(Component.literal("Invalid number! Example: 0.3"));
                return 0;
            }
        } else if (setting.equalsIgnoreCase("rod-reel-delay")) {
            double secs;
            try {
                secs = Double.parseDouble(value.trim().replace("s", ""));
            } catch (NumberFormatException var13) {
                source.sendFailure(Component.literal("Use a number of seconds (0 = off), e.g. 3"));
                return 0;
            }

            if (!(secs < 0.0) && !(secs > 600.0)) {
                config.setRodReelDelay(secs);
                config.save();
                source.sendSuccess(
                    () -> Component.literal(
                            secs <= 0.0
                                ? "Auto reel-in is off: linked rods reel in like normal"
                                : "With rod-unbreakable on, linked rods now reel in by themselves "
                                    + secs
                                    + "s after you cast, and you can't reel them in before that"
                        )
                        .withStyle(ChatFormatting.GREEN),
                    true
                );
                return 1;
            } else {
                source.sendFailure(Component.literal("Use 0 to 600 seconds (0 = off)"));
                return 0;
            }
        } else if (setting.equalsIgnoreCase("npc-view-limit")) {
            int n;
            try {
                n = Integer.parseInt(value.trim());
            } catch (NumberFormatException e) {
                n = 0;
            }

            if (n >= 100 && n <= 20000) {
                config.setNpcViewLimit(n);
                config.save();
                int limit = n;
                source.sendSuccess(
                    () -> Component.literal("In a big crowd, each player now sees the " + limit + " NPCs nearest to them (more = lower FPS)")
                        .withStyle(ChatFormatting.GREEN),
                    true
                );
                return 1;
            } else {
                source.sendFailure(Component.literal("Use a number of NPCs, 100 to 20000"));
                return 0;
            }
        } else if (setting.equalsIgnoreCase("npc-guard-radius")) {
            double r;
            try {
                r = Double.parseDouble(value.trim());
            } catch (NumberFormatException var14) {
                source.sendFailure(Component.literal("Use a number of blocks, 4 to 64"));
                return 0;
            }

            if (!(r < 4.0) && !(r > 64.0)) {
                config.setNpcGuardRadius(r);
                config.save();
                source.sendSuccess(
                    () -> Component.literal("Wedge-mode NPCs now attack anything within " + (int)r + " blocks of you").withStyle(ChatFormatting.GREEN), true
                );
                return 1;
            } else {
                source.sendFailure(Component.literal("Use a number of blocks, 4 to 64"));
                return 0;
            }
        } else if (setting.equalsIgnoreCase("npc-dig")) {
            String m = value.toLowerCase(Locale.ROOT);
            if (!m.equals("off") && !m.equals("natural") && !m.equals("anything")) {
                source.sendFailure(Component.literal("Use off, natural or anything"));
                return 0;
            } else {
                config.setNpcDig(m);
                config.save();
                source.sendSuccess(() -> {
                    return Component.literal(switch (m) {
                        case "off" -> "NPCs won't dig, bridge or pillar";
                        case "natural" -> "NPCs may dig natural blocks (stone, dirt, ores...) and bridge/pillar with cobblestone to reach places";
                        default -> "NPCs may dig through anything (except unbreakable blocks and containers) and bridge/pillar";
                    }).withStyle(ChatFormatting.GREEN);
                }, true);
                return 1;
            }
        } else if (setting.equalsIgnoreCase("assistant")) {
            if (!value.equalsIgnoreCase("true") && !value.equalsIgnoreCase("false")) {
                source.sendFailure(Component.literal("Invalid value! Use true or false"));
                return 0;
            } else {
                boolean on = value.equalsIgnoreCase("true");
                config.setAssistantEnabled(on);
                config.save();
                source.sendSuccess(
                    () -> Component.literal(
                            on
                                ? (
                                    config.getAssistantKey().isBlank()
                                        ? "Assistant on, but it needs an OpenRouter key: add \"assistant_key\" to config/carpetfix.json"
                                        : "Assistant on. Just talk in chat."
                                )
                                : "Assistant off"
                        )
                        .withStyle(ChatFormatting.GREEN),
                    true
                );
                return 1;
            }
        } else if (setting.equalsIgnoreCase("assistant-build-model")) {
            config.setAssistantBuildModel(value);
            config.save();
            source.sendSuccess(
                () -> Component.literal("Assistant build model set to " + value + " (used for build requests)").withStyle(ChatFormatting.GREEN), true
            );
            return 1;
        } else if (setting.equalsIgnoreCase("assistant-model")) {
            config.setAssistantModel(value);
            config.save();
            source.sendSuccess(() -> Component.literal("Assistant model set to " + value + " (any OpenRouter model id)").withStyle(ChatFormatting.GREEN), true);
            return 1;
        } else if (setting.equalsIgnoreCase("npc-drop-items")) {
            if (!value.equalsIgnoreCase("true") && !value.equalsIgnoreCase("false")) {
                source.sendFailure(Component.literal("Invalid value! Use true or false"));
                return 0;
            } else {
                boolean on = value.equalsIgnoreCase("true");
                config.setNpcDropItems(on);
                config.save();
                source.sendSuccess(
                    () -> Component.literal(on ? "NPCs drop their armor and items when they die" : "NPCs no longer drop their armor and items when they die")
                        .withStyle(ChatFormatting.GREEN),
                    true
                );
                return 1;
            }
        } else if (setting.equalsIgnoreCase("npc-attack-all")) {
            if (!value.equalsIgnoreCase("true") && !value.equalsIgnoreCase("false")) {
                source.sendFailure(Component.literal("Invalid value! Use true or false"));
                return 0;
            } else {
                boolean on = value.equalsIgnoreCase("true");
                config.setNpcAttackAll(on);
                config.save();
                source.sendSuccess(
                    () -> Component.literal(
                            on
                                ? "Fight-mode NPCs now also attack animals, villagers, golems and other players (never you or your own NPCs)"
                                : "Fight-mode NPCs only attack hostile mobs (and whatever you're fighting)"
                        )
                        .withStyle(ChatFormatting.GREEN),
                    true
                );
                return 1;
            }
        } else if (setting.equalsIgnoreCase("npc-smart-shield")) {
            if (!value.equalsIgnoreCase("true") && !value.equalsIgnoreCase("false")) {
                source.sendFailure(Component.literal("Invalid value! Use true or false"));
                return 0;
            } else {
                boolean on = value.equalsIgnoreCase("true");
                config.setNpcSmartShield(on);
                config.save();
                source.sendSuccess(
                    () -> Component.literal(
                            on ? "NPCs with a shield in their off hand now block hits, arrows and creeper blasts" : "NPCs no longer use their shields"
                        )
                        .withStyle(ChatFormatting.GREEN),
                    true
                );
                return 1;
            }
        } else if (setting.equalsIgnoreCase("guardian-radius")) {
            double rx;
            try {
                rx = Double.parseDouble(value.trim());
            } catch (NumberFormatException var15) {
                source.sendFailure(Component.literal("Use a number of blocks, 1 to 128"));
                return 0;
            }

            if (!(rx < 1.0) && !(rx > 128.0)) {
                config.setGuardianRadius(rx);
                config.save();
                source.sendSuccess(
                    () -> Component.literal("Elder Guardian Blocks now give Mining Fatigue within " + (int)rx + " blocks").withStyle(ChatFormatting.GREEN), true
                );
                return 1;
            } else {
                source.sendFailure(Component.literal("Use a number of blocks, 1 to 128"));
                return 0;
            }
        } else if (setting.equalsIgnoreCase("guardian-clear-on-leave")) {
            if (!value.equalsIgnoreCase("true") && !value.equalsIgnoreCase("false")) {
                source.sendFailure(Component.literal("Invalid value! Use true or false"));
                return 0;
            } else {
                boolean on = value.equalsIgnoreCase("true");
                config.setGuardianClearOnLeave(on);
                config.save();
                source.sendSuccess(
                    () -> Component.literal(
                            on
                                ? "Mining Fatigue from Elder Guardian Blocks now goes away as soon as you leave the range or the block turns off."
                                : "Mining Fatigue from Elder Guardian Blocks now lasts its full time again, like the real mob."
                        )
                        .withStyle(ChatFormatting.GREEN),
                    true
                );
                return 1;
            }
        } else if (setting.equalsIgnoreCase("show-radius-guardian")) {
            if (!value.equalsIgnoreCase("true") && !value.equalsIgnoreCase("false")) {
                source.sendFailure(Component.literal("Invalid value! Use true or false"));
                return 0;
            } else {
                boolean on = value.equalsIgnoreCase("true");
                config.setShowRadiusGuardian(on);
                config.save();
                source.sendSuccess(
                    () -> Component.literal(
                            on
                                ? "Elder Guardian Blocks now show their range as a sphere of particles (cyan = powered, gray = off)."
                                : "Elder Guardian Block range is hidden again."
                        )
                        .withStyle(ChatFormatting.GREEN),
                    true
                );
                return 1;
            }
        } else if (setting.equalsIgnoreCase("hopper-blink")) {
            if (!value.equalsIgnoreCase("true") && !value.equalsIgnoreCase("false")) {
                source.sendFailure(Component.literal("Invalid value! Use true or false"));
                return 0;
            } else {
                boolean on = value.equalsIgnoreCase("true");
                config.setHopperBlink(on);
                config.save();
                source.sendSuccess(
                    () -> Component.literal(
                            on
                                ? "With fast-hoppers, a comparator now blinks off and back on for each new item passing through, so every item is a new pulse."
                                : "With fast-hoppers, items close together now give one long comparator signal."
                        )
                        .withStyle(ChatFormatting.GREEN),
                    true
                );
                return 1;
            }
        } else if (setting.equalsIgnoreCase("fast-hoppers")) {
            if (!value.equalsIgnoreCase("true") && !value.equalsIgnoreCase("false")) {
                source.sendFailure(Component.literal("Invalid value! Use true or false"));
                return 0;
            } else {
                boolean on = value.equalsIgnoreCase("true");
                config.setFastHoppers(on);
                config.save();
                source.sendSuccess(
                    () -> Component.literal(
                            on
                                ? "Hoppers, Sorter Hoppers and Auto Droppers now move one item every tick."
                                : "Hoppers, Sorter Hoppers and Auto Droppers are back to normal speed."
                        )
                        .withStyle(ChatFormatting.GREEN),
                    true
                );
                return 1;
            }
        } else if (setting.equalsIgnoreCase("detector-recipe")) {
            if (!value.equalsIgnoreCase("true") && !value.equalsIgnoreCase("false")) {
                source.sendFailure(Component.literal("Invalid value! Use true or false"));
                return 0;
            }
            boolean on = value.equalsIgnoreCase("true");
            config.setDetectorRecipe(on);
            config.save();
            source.sendSuccess(() -> Component.literal(on
                ? "Event Detectors can now be crafted (obsidian, eye of ender, redstone blocks around a sculk sensor)"
                : "Event Detectors can't be crafted any more").withStyle(ChatFormatting.GREEN), true);
            return 1;
        } else if (setting.equalsIgnoreCase("detector-blink")) {
            if (!value.equalsIgnoreCase("true") && !value.equalsIgnoreCase("false")) {
                source.sendFailure(Component.literal("Invalid value! Use true or false"));
                return 0;
            } else {
                boolean on = value.equalsIgnoreCase("true");
                config.setDetectorBlink(on);
                config.save();
                source.sendSuccess(
                    () -> Component.literal(
                            on
                                ? "If an Event Detector is still on when a new event happens, it now blinks off for 2 ticks and back on, so every event is a new signal."
                                : "Events while an Event Detector is still on now just keep it on longer (no new signal)."
                        )
                        .withStyle(ChatFormatting.GREEN),
                    true
                );
                return 1;
            }
        } else if (setting.equalsIgnoreCase("pearls-keep-on-death")) {
            if (!value.equalsIgnoreCase("true") && !value.equalsIgnoreCase("false")) {
                source.sendFailure(Component.literal("Invalid value! Use true or false"));
                return 0;
            } else {
                boolean on = value.equalsIgnoreCase("true");
                config.setPearlsKeepOnDeath(on);
                config.save();
                source.sendSuccess(
                    () -> Component.literal(
                            on
                                ? "Ender pearls now stay when you die. If one lands while you're dead, it waits and teleports you when you respawn."
                                : "Ender pearls are back to normal (removed when you die)."
                        )
                        .withStyle(ChatFormatting.GREEN),
                    true
                );
                return 1;
            }
        } else if (!setting.equalsIgnoreCase("rod-vanishing") && !setting.equalsIgnoreCase("vanishing")) {
            source.sendFailure(
                Component.literal(
                    "Unknown setting! Use 'recipe', 'rod-delay', 'proximity-range', 'arrow-velocity', 'arrow-delay', 'vanishing', 'rod-unbreakable', or 'rod-break-delay'. Death sound: /deathsound. Ban length: /deathban duration"
                )
            );
            return 0;
        } else if (!value.equalsIgnoreCase("true") && !value.equalsIgnoreCase("false")) {
            source.sendFailure(Component.literal("Invalid value! Use true or false"));
            return 0;
        } else {
            boolean on = value.equalsIgnoreCase("true");
            config.setRodVanishing(on);
            config.save();
            source.sendSuccess(
                () -> Component.literal(
                        "Curse of Vanishing is now "
                            + (on ? "ON" : "OFF")
                            + " for new orbital rods, railguns, Pearl Drop rods and items linked to an Event Detector (items you already have keep theirs)"
                    )
                    .withStyle(ChatFormatting.GREEN),
                true
            );
            return 1;
        }
    }
}
