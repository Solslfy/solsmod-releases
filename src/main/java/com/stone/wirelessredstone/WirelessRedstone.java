package com.stone.wirelessredstone;

import com.stone.wirelessredstone.network.ConfigurePayload;
import com.stone.wirelessredstone.network.OpenScreenPayload;
import java.util.Set;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.creativetab.v1.CreativeModeTabEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import dev.stone.solsmod.ClickMenu;
import dev.stone.solsmod.pearl.TextInputMenu;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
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

public class WirelessRedstone implements ModInitializer {
    public static final String MOD_ID = "wirelessredstone";
    public static final Logger LOGGER = LoggerFactory.getLogger("wirelessredstone");
    public static final ResourceKey<Block> BLOCK_KEY = ResourceKey.create(Registries.BLOCK, id("wireless_redstone_block"));
    public static final ResourceKey<Item> ITEM_KEY = ResourceKey.create(Registries.ITEM, id("wireless_redstone_block"));
    public static final Block WIRELESS_BLOCK = Registry.register(
        BuiltInRegistries.BLOCK,
        BLOCK_KEY,
        new WirelessRedstoneBlock(
            Properties.of()
                .setId(BLOCK_KEY)
                .mapColor(MapColor.SNOW)
                .strength(1.8F)
                .sound(SoundType.STONE)
                .lightLevel(s -> s.getValue(WirelessRedstoneBlock.POWERED) ? 7 : 0)
        )
    );
    public static final Item WIRELESS_ITEM = Registry.register(
        BuiltInRegistries.ITEM,
        ITEM_KEY,
        new BlockItem(WIRELESS_BLOCK, new net.minecraft.world.item.Item.Properties().setId(ITEM_KEY).useBlockDescriptionPrefix())
    );
    public static final BlockEntityType<WirelessRedstoneBlockEntity> WIRELESS_BE = Registry.register(
        BuiltInRegistries.BLOCK_ENTITY_TYPE, id("wireless_redstone_block"), new BlockEntityType<>(WirelessRedstoneBlockEntity::new, Set.of(WIRELESS_BLOCK))
    );
    private static final ResourceKey<CreativeModeTab> REDSTONE_TAB = ResourceKey.create(
        Registries.CREATIVE_MODE_TAB, Identifier.withDefaultNamespace("redstone_blocks")
    );

    public static Identifier id(String path) {
        return Identifier.fromNamespaceAndPath("wirelessredstone", path);
    }

    @Override
    public void onInitialize() {
        PayloadTypeRegistry.clientboundPlay().register(OpenScreenPayload.TYPE, OpenScreenPayload.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(ConfigurePayload.TYPE, ConfigurePayload.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(ConfigurePayload.TYPE, (payload, ctx) -> handleConfigure(payload, ctx.player()));
        CreativeModeTabEvents.modifyOutputEvent(REDSTONE_TAB).register(out -> out.insertAfter(Items.REDSTONE_BLOCK, WIRELESS_ITEM));
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (server.getTickCount() % 40 == 0) {
                FrequencyData.get(server).validate(server);
            }
        });
        WirelessView.register();
        LOGGER.info("Wireless Redstone loaded");
    }

    private static void handleConfigure(ConfigurePayload payload, ServerPlayer player) {
        ServerLevel level = player.level();
        BlockPos pos = payload.pos();
        if (player.mayBuild() && !dev.stone.solsmod.sub.SubServers.interactBlocked(player, level, pos)
            && player.isWithinBlockInteractionRange(pos, 2.0) && level.getBlockEntity(pos) instanceof WirelessRedstoneBlockEntity be) {
            FrequencyData var8 = FrequencyData.get(level.getServer());
            BlockState state = level.getBlockState(pos);
            switch (payload.action()) {
                case 0:
                    int fxx = payload.value();
                    if (!FrequencyData.isValid(fxx)) {
                        player.sendSystemMessage(Component.literal("Frequency must be between 1 and 9999."), true);
                    } else {
                        be.setFrequency(fxx);
                        var8.setLastFrequency(player.getUUID(), fxx);
                    }
                    break;
                case 1:
                    int fx = var8.findUnusedFrequency();
                    if (fx == 0) {
                        player.sendSystemMessage(Component.literal("No unused frequencies left!"), true);
                    } else {
                        be.setFrequency(fx);
                        var8.setLastFrequency(player.getUUID(), fx);
                    }
                    break;
                case 2:
                    int f = var8.getLastFrequency(player.getUUID());
                    if (!FrequencyData.isValid(f)) {
                        player.sendSystemMessage(Component.literal("You haven't set a frequency yet."), true);
                    } else {
                        be.setFrequency(f);
                    }
                    break;
                case 3:
                    boolean receiver = payload.value() != 0;
                    if (state.getValue(WirelessRedstoneBlock.RECEIVER) != receiver) {
                        var8.stopTransmitting(GlobalPos.of(level.dimension(), pos));
                        state = state.setValue(WirelessRedstoneBlock.RECEIVER, receiver).setValue(WirelessRedstoneBlock.POWERED, false);
                        level.setBlock(pos, state, 3);
                        if (FrequencyData.isValid(be.getFrequency())) {
                            var8.setReceiver(GlobalPos.of(level.dimension(), pos), receiver);
                        }
                        WirelessRedstoneBlock.updateAround(level, pos, state.getBlock());
                    }
                    break;
                default:
                    return;
            }

            if (ServerPlayNetworking.canSend(player, OpenScreenPayload.TYPE)) {
                ServerPlayNetworking.send(player, OpenScreenPayload.of(player, pos, be, level.getBlockState(pos)));
            }
        }
    }

    /** Opens a wireless block's settings: Solsmod's own screen, or a chest menu for players without it. */
    static void openSettings(ServerPlayer player, BlockPos pos, WirelessRedstoneBlockEntity be) {
        if (ServerPlayNetworking.canSend(player, OpenScreenPayload.TYPE)) {
            ServerPlayNetworking.send(player, OpenScreenPayload.of(player, pos, be, player.level().getBlockState(pos)));
            return;
        }
        ServerLevel level = player.level();
        ClickMenu.open(player, "Wireless Redstone Block", 3,
            () -> !be.isRemoved() && player.level() == level && player.isWithinBlockInteractionRange(pos, 2.0), menu -> {
                int now = be.getFrequency();
                int last = FrequencyData.get(level.getServer()).getLastFrequency(player.getUUID());
                boolean receiver = level.getBlockState(pos).getValue(WirelessRedstoneBlock.RECEIVER);
                menu.button(4, WIRELESS_BLOCK, FrequencyData.isValid(now) ? "Frequency: " + now : "No frequency set",
                    FrequencyData.isValid(now) ? ChatFormatting.AQUA : ChatFormatting.RED, () -> {}, "Blocks on the same frequency work together");
                menu.button(10, Items.NAME_TAG, "Type a frequency", ChatFormatting.GREEN, () -> typeFrequency(player, pos, be), "1 to 9999");
                menu.button(12, Items.NETHER_STAR, "Unique frequency", ChatFormatting.GREEN,
                    () -> handleConfigure(new ConfigurePayload(pos, 1, 0), player), "One that no other block uses");
                menu.button(14, Items.CLOCK, FrequencyData.isValid(last) ? "Last frequency (" + last + ")" : "Last frequency (none)", ChatFormatting.GREEN,
                    () -> handleConfigure(new ConfigurePayload(pos, 2, 0), player), "The one you used last");
                menu.button(16, receiver ? Items.REDSTONE_LAMP : Items.REDSTONE_TORCH, "Mode: " + (receiver ? "Receiver" : "Transmitter"), ChatFormatting.GOLD,
                    () -> handleConfigure(new ConfigurePayload(pos, 3, receiver ? 0 : 1), player),
                    receiver ? "Gives a signal when a transmitter gets one" : "Sends the signal it gets to the receivers", "Click to switch");
                menu.closeButton(22);
            });
    }

    private static void typeFrequency(ServerPlayer player, BlockPos pos, WirelessRedstoneBlockEntity be) {
        Runnable back = () -> {
            // the text box also closes when they go to another world
            if (!be.isRemoved() && player.level() == be.getLevel() && player.isWithinBlockInteractionRange(pos, 2.0)) {
                openSettings(player, pos, be);
            }
        };
        TextInputMenu.open(player, "Frequency (1 to 9999)", FrequencyData.isValid(be.getFrequency()) ? "" + be.getFrequency() : "", "Type a number", typed -> {
            handleConfigure(new ConfigurePayload(pos, 0, typed.matches("[0-9]{1,4}") ? Integer.parseInt(typed) : 0), player);
            back.run();
        }, back);
    }
}
