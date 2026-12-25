package dev.stone.eventdetector;

import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import dev.stone.eventdetector.net.Payloads;
import java.util.Locale;
import java.util.Set;
import dev.stone.solsmod.ClickMenu;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.creativetab.v1.CreativeModeTabEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.BlockBehaviour.Properties;
import net.minecraft.world.level.material.MapColor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class EventDetectorMod implements ModInitializer {
    public static final String MOD_ID = "eventdetector";
    public static final Logger LOGGER = LoggerFactory.getLogger("eventdetector");
    public static final ResourceKey<Block> DETECTOR_BLOCK_KEY = ResourceKey.create(Registries.BLOCK, id("event_detector"));
    public static final ResourceKey<Item> DETECTOR_ITEM_KEY = ResourceKey.create(Registries.ITEM, id("event_detector"));
    public static final Block EVENT_DETECTOR = Registry.register(
        BuiltInRegistries.BLOCK,
        DETECTOR_BLOCK_KEY,
        new EventDetectorBlock(Properties.of().setId(DETECTOR_BLOCK_KEY).mapColor(MapColor.SNOW).strength(1.8F).sound(SoundType.STONE))
    );
    public static final Item EVENT_DETECTOR_ITEM = Registry.register(
        BuiltInRegistries.ITEM,
        DETECTOR_ITEM_KEY,
        new BlockItem(EVENT_DETECTOR, new net.minecraft.world.item.Item.Properties().setId(DETECTOR_ITEM_KEY).useBlockDescriptionPrefix())
    );
    public static final BlockEntityType<EventDetectorBlockEntity> EVENT_DETECTOR_BLOCK_ENTITY = Registry.register(
        BuiltInRegistries.BLOCK_ENTITY_TYPE, id("event_detector"), new BlockEntityType<>(EventDetectorBlockEntity::new, Set.of(EVENT_DETECTOR))
    );
    private static final ResourceKey<CreativeModeTab> REDSTONE_TAB = ResourceKey.create(
        Registries.CREATIVE_MODE_TAB, Identifier.withDefaultNamespace("redstone_blocks")
    );

    @Override
    public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(DetectorSettings::get);
        ModComponents.init();
        CreativeModeTabEvents.modifyOutputEvent(REDSTONE_TAB).register(output -> output.accept(EVENT_DETECTOR_ITEM));
        this.registerNetworking();
        this.registerCommands();
        UseBlockCallback.EVENT.register(ReplaceMode::onUseBlock);
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> ReplaceMode.sync(handler.player));
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> ReplaceMode.clearAll());
    }

    private void registerNetworking() {
        PayloadTypeRegistry.serverboundPlay().register(Payloads.OpenSettingsRequest.TYPE, Payloads.OpenSettingsRequest.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(Payloads.SetMode.TYPE, Payloads.SetMode.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(Payloads.OpenSettings.TYPE, Payloads.OpenSettings.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(Payloads.ReplaceModeSync.TYPE, Payloads.ReplaceModeSync.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(Payloads.OpenSettingsRequest.TYPE, (payload, context) -> {
            ServerPlayer player = context.player();
            BlockState state = detectorInReach(player, payload.pos());
            if (state != null) {
                if (!isOp(player)) {
                    player.sendOverlayMessage(Component.literal("Only operators can open Event Detector settings.").withStyle(ChatFormatting.RED));
                } else {
                    openSettings(player, payload.pos());
                }
            }
        });
        ServerPlayNetworking.registerGlobalReceiver(Payloads.SetMode.TYPE, (payload, context) -> {
            ServerPlayer player = context.player();
            setMode(player, payload.pos(), DetectorMode.byId(payload.mode()));
        });
    }

    private static void setMode(ServerPlayer player, BlockPos pos, DetectorMode mode) {
        BlockState state = detectorInReach(player, pos);
        if (state != null && isOp(player)) {
            player.level().setBlock(pos, state.setValue(EventDetectorBlock.MODE, mode), 3);
            player.sendOverlayMessage(Component.literal("Event Detector mode: " + mode.displayName()).withStyle(ChatFormatting.GREEN));
        }
    }

    /** Solsmod's own screen, or a chest menu for players without it. */
    static void openSettings(ServerPlayer player, BlockPos pos) {
        if (ServerPlayNetworking.canSend(player, Payloads.OpenSettings.TYPE)) {
            BlockState state = player.level().getBlockState(pos);
            ServerPlayNetworking.send(player, new Payloads.OpenSettings(pos, state.getValue(EventDetectorBlock.MODE).ordinal()));
            return;
        }
        ServerLevel level = player.level();
        ClickMenu.open(player, "Event Detector", 3, () -> player.level() == level && detectorInReach(player, pos) != null, menu -> {
            DetectorMode now = level.getBlockState(pos).getValue(EventDetectorBlock.MODE);
            for (DetectorMode mode : DetectorMode.values()) {
                boolean on = mode == now;
                menu.button(10 + mode.ordinal() * 2, mode.icon() == null ? Items.BARRIER : mode.icon(), (on ? "Now: " : "") + mode.displayName(),
                    on ? ChatFormatting.GREEN : ChatFormatting.WHITE, () -> setMode(player, pos, mode), on ? "It reacts to this" : "Click to make it react to this");
            }
            menu.closeButton(22);
        });
    }

    private static BlockState detectorInReach(ServerPlayer player, BlockPos pos) {
        ServerLevel level = player.level();
        if (level.isLoaded(pos) && !(player.blockPosition().distSqr(pos) > 256.0)) {
            BlockState state = level.getBlockState(pos);
            return state.getBlock() instanceof EventDetectorBlock ? state : null;
        } else {
            return null;
        }
    }

    private void registerCommands() {
        CommandRegistrationCallback.EVENT
            .register(
                (dispatcher, buildContext, selection) -> {
                    dispatcher.register(
                        (LiteralArgumentBuilder)((LiteralArgumentBuilder)((LiteralArgumentBuilder)Commands.literal("dt")
                                    .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS)))
                                .executes(
                                    ctx -> {
                                        int ticks = DetectorSettings.get(((CommandSourceStack)ctx.getSource()).getServer()).pulseTicks();
                                        ((CommandSourceStack)ctx.getSource())
                                            .sendSuccess(() -> Component.literal("Event Detector signal time: " + formatSeconds(ticks) + " seconds"), false);
                                        return ticks;
                                    }
                                ))
                            .then(
                                Commands.argument("seconds", DoubleArgumentType.doubleArg(0.05, 3600.0))
                                    .executes(
                                        ctx -> {
                                            double seconds = DoubleArgumentType.getDouble(ctx, "seconds");
                                            int ticks = Math.max(1, (int)Math.round(seconds * 20.0));
                                            DetectorSettings.get(((CommandSourceStack)ctx.getSource()).getServer()).setPulseTicks(ticks);
                                            ((CommandSourceStack)ctx.getSource())
                                                .sendSuccess(
                                                    () -> Component.literal("All Event Detectors now send a signal for " + formatSeconds(ticks) + " seconds"),
                                                    true
                                                );
                                            return ticks;
                                        }
                                    )
                            )
                    );
                    dispatcher.register(
                        (LiteralArgumentBuilder)((LiteralArgumentBuilder)((LiteralArgumentBuilder)Commands.literal("dv")
                                    .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS)))
                                .executes(
                                    ctx -> {
                                        boolean on = DetectorSettings.get(((CommandSourceStack)ctx.getSource()).getServer()).vanishing();
                                        ((CommandSourceStack)ctx.getSource())
                                            .sendSuccess(() -> Component.literal("Curse of Vanishing (vanishing): " + (on ? "ON" : "OFF")), false);
                                        return on ? 1 : 0;
                                    }
                                ))
                            .then(
                                Commands.argument("enabled", BoolArgumentType.bool())
                                    .executes(
                                        ctx -> {
                                            boolean on = BoolArgumentType.getBool(ctx, "enabled");
                                            DetectorSettings.get(((CommandSourceStack)ctx.getSource()).getServer()).setVanishing(on);
                                            ((CommandSourceStack)ctx.getSource())
                                                .sendSuccess(
                                                    () -> Component.literal(
                                                            "Curse of Vanishing is now "
                                                                + (on ? "ON" : "OFF")
                                                                + " for new orbital rods, railguns, Pearl Drop rods and items linked to an Event Detector (items you already have keep theirs)"
                                                        )
                                                        .withStyle(on ? ChatFormatting.GREEN : ChatFormatting.YELLOW),
                                                    true
                                                );
                                            return on ? 1 : 0;
                                        }
                                    )
                            )
                    );
                    dispatcher.register(
                        (LiteralArgumentBuilder)((LiteralArgumentBuilder)Commands.literal("rm").requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS)))
                            .executes(
                                ctx -> {
                                    ServerPlayer player = ((CommandSourceStack)ctx.getSource()).getPlayerOrException();
                                    boolean on = ReplaceMode.toggle(player);
                                    ((CommandSourceStack)ctx.getSource())
                                        .sendSuccess(
                                            () -> Component.literal("Replace mode " + (on ? "ON" : "OFF"))
                                                .withStyle(on ? ChatFormatting.GREEN : ChatFormatting.YELLOW),
                                            false
                                        );
                                    return on ? 1 : 0;
                                }
                            )
                    );
                }
            );
    }

    private static String formatSeconds(int ticks) {
        double seconds = ticks / 20.0;
        return seconds == Math.floor(seconds) ? String.valueOf((int)seconds) : String.format(Locale.ROOT, "%.2f", seconds);
    }

    public static boolean isOp(ServerPlayer player) {
        return player.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER);
    }

    public static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath("eventdetector", path);
    }
}
