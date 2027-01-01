package dev.stone.solsmod;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.zack858.orbitalstrikewemmbu.OrbitalStrikeCommands;
import com.zack858.orbitalstrikewemmbu.OrbitalStrikeWemmbuMod;
import dev.stone.solsmod.assistant.Assistant;
import dev.stone.solsmod.assistant.AssistantActions;
import dev.stone.solsmod.autodropper.AutoDropperBlock;
import dev.stone.solsmod.autodropper.AutoDropperBlockEntity;
import dev.stone.solsmod.copycat.CopycatPanelBlock;
import dev.stone.solsmod.copycat.CopycatPanelBlockEntity;
import dev.stone.solsmod.copycat.CopycatStairsBlock;
import dev.stone.solsmod.copycat.CopycatStairsBlockEntity;
import dev.stone.solsmod.copycat.CopycatTrapdoorBlock;
import dev.stone.solsmod.copycat.CopycatTrapdoorBlockEntity;
import dev.stone.solsmod.glass.ImmovableGlass;
import dev.stone.solsmod.guardian.ElderGuardianBlock;
import dev.stone.solsmod.guardian.ElderGuardianBlockEntity;
import dev.stone.solsmod.guardian.GuardianFatigue;
import dev.stone.solsmod.pearl.NpcBrain;
import dev.stone.solsmod.pearl.NpcBuild;
import dev.stone.solsmod.pearl.NpcGearMenu;
import dev.stone.solsmod.pearl.NpcInventory;
import dev.stone.solsmod.pearl.NpcJobs;
import dev.stone.solsmod.pearl.NpcRodCommand;
import dev.stone.solsmod.pearl.NpcTpCommand;
import dev.stone.solsmod.pearl.PearlDrop;
import dev.stone.solsmod.pearl.PearlDropBlock;
import dev.stone.solsmod.pearl.PearlDropBlockEntity;
import dev.stone.solsmod.pulse.PulseConverterBlock;
import dev.stone.solsmod.sensor.BlockSensorBlock;
import dev.stone.solsmod.sensor.BlockSensorBlockEntity;
import dev.stone.solsmod.sensor.SensorPayloads;
import dev.stone.solsmod.sorter.SorterHopperBlock;
import dev.stone.solsmod.sorter.SorterHopperBlockEntity;
import dev.stone.solsmod.sorter.SorterMenu;
import dev.stone.solsmod.sorter.SorterPayloads;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.creativetab.v1.CreativeModeTabEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour.Properties;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class SolsMod implements ModInitializer {
    public static final String MOD_ID = "solsmod";
    public static final Logger LOGGER = LoggerFactory.getLogger("Solsmod");
    public static final ResourceKey<Block> COPYCAT_PANEL_KEY = ResourceKey.create(Registries.BLOCK, Identifier.fromNamespaceAndPath("solsmod", "copycat_panel"));
    public static final ResourceKey<Item> COPYCAT_PANEL_ITEM_KEY = ResourceKey.create(
        Registries.ITEM, Identifier.fromNamespaceAndPath("solsmod", "copycat_panel")
    );
    public static final Block COPYCAT_PANEL = Registry.register(
        BuiltInRegistries.BLOCK,
        COPYCAT_PANEL_KEY,
        new CopycatPanelBlock(
            Properties.of()
                .setId(COPYCAT_PANEL_KEY)
                .mapColor(MapColor.METAL)
                .strength(0.5F)
                .sound(SoundType.METAL)
                .noOcclusion()
                .isViewBlocking((st, l, p) -> false)
                .isSuffocating((st, l, p) -> false)
        )
    );
    public static final Item COPYCAT_PANEL_ITEM = Registry.register(
        BuiltInRegistries.ITEM,
        COPYCAT_PANEL_ITEM_KEY,
        new BlockItem(COPYCAT_PANEL, new net.minecraft.world.item.Item.Properties().setId(COPYCAT_PANEL_ITEM_KEY).useBlockDescriptionPrefix())
    );
    public static final BlockEntityType<CopycatPanelBlockEntity> COPYCAT_PANEL_BE = Registry.register(
        BuiltInRegistries.BLOCK_ENTITY_TYPE,
        Identifier.fromNamespaceAndPath("solsmod", "copycat_panel"),
        new BlockEntityType<>(CopycatPanelBlockEntity::new, Set.of(COPYCAT_PANEL))
    );
    public static final ResourceKey<Block> COPYCAT_TRAPDOOR_KEY = ResourceKey.create(
        Registries.BLOCK, Identifier.fromNamespaceAndPath("solsmod", "copycat_trapdoor")
    );
    public static final ResourceKey<Item> COPYCAT_TRAPDOOR_ITEM_KEY = ResourceKey.create(
        Registries.ITEM, Identifier.fromNamespaceAndPath("solsmod", "copycat_trapdoor")
    );
    public static final Block COPYCAT_TRAPDOOR = Registry.register(
        BuiltInRegistries.BLOCK,
        COPYCAT_TRAPDOOR_KEY,
        new CopycatTrapdoorBlock(
            Properties.of()
                .setId(COPYCAT_TRAPDOOR_KEY)
                .mapColor(MapColor.METAL)
                .strength(0.5F)
                .sound(SoundType.METAL)
                .noOcclusion()
                .isValidSpawn((st, l, p, t) -> false)
                .isViewBlocking((st, l, p) -> false)
                .isSuffocating((st, l, p) -> false)
        )
    );
    public static final Item COPYCAT_TRAPDOOR_ITEM = Registry.register(
        BuiltInRegistries.ITEM,
        COPYCAT_TRAPDOOR_ITEM_KEY,
        new BlockItem(COPYCAT_TRAPDOOR, new net.minecraft.world.item.Item.Properties().setId(COPYCAT_TRAPDOOR_ITEM_KEY).useBlockDescriptionPrefix())
    );
    public static final BlockEntityType<CopycatTrapdoorBlockEntity> COPYCAT_TRAPDOOR_BE = Registry.register(
        BuiltInRegistries.BLOCK_ENTITY_TYPE,
        Identifier.fromNamespaceAndPath("solsmod", "copycat_trapdoor"),
        new BlockEntityType<>(CopycatTrapdoorBlockEntity::new, Set.of(COPYCAT_TRAPDOOR))
    );
    public static final ResourceKey<Block> COPYCAT_STAIRS_KEY = ResourceKey.create(
        Registries.BLOCK, Identifier.fromNamespaceAndPath("solsmod", "copycat_stairs")
    );
    public static final ResourceKey<Item> COPYCAT_STAIRS_ITEM_KEY = ResourceKey.create(
        Registries.ITEM, Identifier.fromNamespaceAndPath("solsmod", "copycat_stairs")
    );
    public static final Block COPYCAT_STAIRS = Registry.register(
        BuiltInRegistries.BLOCK,
        COPYCAT_STAIRS_KEY,
        new CopycatStairsBlock(
            Properties.of()
                .setId(COPYCAT_STAIRS_KEY)
                .mapColor(MapColor.METAL)
                .strength(0.5F)
                .sound(SoundType.METAL)
                .noOcclusion()
                .isViewBlocking((st, l, p) -> false)
                .isSuffocating((st, l, p) -> false)
        )
    );
    public static final Item COPYCAT_STAIRS_ITEM = Registry.register(
        BuiltInRegistries.ITEM,
        COPYCAT_STAIRS_ITEM_KEY,
        new BlockItem(COPYCAT_STAIRS, new net.minecraft.world.item.Item.Properties().setId(COPYCAT_STAIRS_ITEM_KEY).useBlockDescriptionPrefix())
    );
    public static final BlockEntityType<CopycatStairsBlockEntity> COPYCAT_STAIRS_BE = Registry.register(
        BuiltInRegistries.BLOCK_ENTITY_TYPE,
        Identifier.fromNamespaceAndPath("solsmod", "copycat_stairs"),
        new BlockEntityType<>(CopycatStairsBlockEntity::new, Set.of(COPYCAT_STAIRS))
    );
    public static final ResourceKey<Block> BLOCK_SENSOR_KEY = ResourceKey.create(Registries.BLOCK, Identifier.fromNamespaceAndPath("solsmod", "block_sensor"));
    public static final ResourceKey<Item> BLOCK_SENSOR_ITEM_KEY = ResourceKey.create(
        Registries.ITEM, Identifier.fromNamespaceAndPath("solsmod", "block_sensor")
    );
    public static final Block BLOCK_SENSOR = Registry.register(
        BuiltInRegistries.BLOCK,
        BLOCK_SENSOR_KEY,
        new BlockSensorBlock(
            Properties.of()
                .setId(BLOCK_SENSOR_KEY)
                .mapColor(MapColor.COLOR_RED)
                .strength(1.8F)
                .sound(SoundType.STONE)
                .lightLevel(st -> st.getValue(BlockSensorBlock.POWERED) ? 7 : 0)
        )
    );
    public static final Item BLOCK_SENSOR_ITEM = Registry.register(
        BuiltInRegistries.ITEM,
        BLOCK_SENSOR_ITEM_KEY,
        new BlockItem(BLOCK_SENSOR, new net.minecraft.world.item.Item.Properties().setId(BLOCK_SENSOR_ITEM_KEY).useBlockDescriptionPrefix())
    );
    public static final BlockEntityType<BlockSensorBlockEntity> BLOCK_SENSOR_BE = Registry.register(
        BuiltInRegistries.BLOCK_ENTITY_TYPE,
        Identifier.fromNamespaceAndPath("solsmod", "block_sensor"),
        new BlockEntityType<>(BlockSensorBlockEntity::new, Set.of(BLOCK_SENSOR))
    );
    public static final ResourceKey<Block> SORTER_HOPPER_KEY = ResourceKey.create(Registries.BLOCK, Identifier.fromNamespaceAndPath("solsmod", "sorter_hopper"));
    public static final ResourceKey<Item> SORTER_HOPPER_ITEM_KEY = ResourceKey.create(
        Registries.ITEM, Identifier.fromNamespaceAndPath("solsmod", "sorter_hopper")
    );
    public static final Block SORTER_HOPPER = Registry.register(
        BuiltInRegistries.BLOCK,
        SORTER_HOPPER_KEY,
        new SorterHopperBlock(Properties.ofFullCopy(Blocks.HOPPER).setId(SORTER_HOPPER_KEY).mapColor(MapColor.GOLD))
    );
    public static final Item SORTER_HOPPER_ITEM = Registry.register(
        BuiltInRegistries.ITEM,
        SORTER_HOPPER_ITEM_KEY,
        new BlockItem(SORTER_HOPPER, new net.minecraft.world.item.Item.Properties().setId(SORTER_HOPPER_ITEM_KEY).useBlockDescriptionPrefix())
    );
    public static final BlockEntityType<SorterHopperBlockEntity> SORTER_HOPPER_BE = Registry.register(
        BuiltInRegistries.BLOCK_ENTITY_TYPE,
        Identifier.fromNamespaceAndPath("solsmod", "sorter_hopper"),
        new BlockEntityType<>(SorterHopperBlockEntity::new, Set.of(SORTER_HOPPER))
    );
    public static final ResourceKey<Block> AUTO_DROPPER_KEY = ResourceKey.create(Registries.BLOCK, Identifier.fromNamespaceAndPath("solsmod", "auto_dropper"));
    public static final ResourceKey<Item> AUTO_DROPPER_ITEM_KEY = ResourceKey.create(
        Registries.ITEM, Identifier.fromNamespaceAndPath("solsmod", "auto_dropper")
    );
    public static final Block AUTO_DROPPER = Registry.register(
        BuiltInRegistries.BLOCK, AUTO_DROPPER_KEY, new AutoDropperBlock(Properties.ofFullCopy(Blocks.DROPPER).setId(AUTO_DROPPER_KEY))
    );
    public static final Item AUTO_DROPPER_ITEM = Registry.register(
        BuiltInRegistries.ITEM,
        AUTO_DROPPER_ITEM_KEY,
        new BlockItem(AUTO_DROPPER, new net.minecraft.world.item.Item.Properties().setId(AUTO_DROPPER_ITEM_KEY).useBlockDescriptionPrefix())
    );
    public static final BlockEntityType<AutoDropperBlockEntity> AUTO_DROPPER_BE = Registry.register(
        BuiltInRegistries.BLOCK_ENTITY_TYPE,
        Identifier.fromNamespaceAndPath("solsmod", "auto_dropper"),
        new BlockEntityType<>(AutoDropperBlockEntity::new, Set.of(AUTO_DROPPER))
    );
    public static final ResourceKey<Block> ELDER_GUARDIAN_KEY = ResourceKey.create(
        Registries.BLOCK, Identifier.fromNamespaceAndPath("solsmod", "elder_guardian_block")
    );
    public static final ResourceKey<Item> ELDER_GUARDIAN_ITEM_KEY = ResourceKey.create(
        Registries.ITEM, Identifier.fromNamespaceAndPath("solsmod", "elder_guardian_block")
    );
    public static final Block ELDER_GUARDIAN_BLOCK = Registry.register(
        BuiltInRegistries.BLOCK,
        ELDER_GUARDIAN_KEY,
        new ElderGuardianBlock(
            Properties.ofFullCopy(Blocks.DARK_PRISMARINE).setId(ELDER_GUARDIAN_KEY).lightLevel(st -> st.getValue(ElderGuardianBlock.POWERED) ? 7 : 0)
        )
    );
    public static final Item ELDER_GUARDIAN_ITEM = Registry.register(
        BuiltInRegistries.ITEM,
        ELDER_GUARDIAN_ITEM_KEY,
        new BlockItem(ELDER_GUARDIAN_BLOCK, new net.minecraft.world.item.Item.Properties().setId(ELDER_GUARDIAN_ITEM_KEY).useBlockDescriptionPrefix())
    );
    public static final BlockEntityType<ElderGuardianBlockEntity> ELDER_GUARDIAN_BE = Registry.register(
        BuiltInRegistries.BLOCK_ENTITY_TYPE,
        Identifier.fromNamespaceAndPath("solsmod", "elder_guardian_block"),
        new BlockEntityType<>(ElderGuardianBlockEntity::new, Set.of(ELDER_GUARDIAN_BLOCK))
    );
    public static final ResourceKey<Block> PULSE_CONVERTER_KEY = ResourceKey.create(
        Registries.BLOCK, Identifier.fromNamespaceAndPath("solsmod", "pulse_converter")
    );
    public static final ResourceKey<Item> PULSE_CONVERTER_ITEM_KEY = ResourceKey.create(
        Registries.ITEM, Identifier.fromNamespaceAndPath("solsmod", "pulse_converter")
    );
    public static final Block PULSE_CONVERTER = Registry.register(
        BuiltInRegistries.BLOCK,
        PULSE_CONVERTER_KEY,
        new PulseConverterBlock(Properties.of().setId(PULSE_CONVERTER_KEY).instabreak().sound(SoundType.STONE).pushReaction(PushReaction.DESTROY))
    );
    public static final Item PULSE_CONVERTER_ITEM = Registry.register(
        BuiltInRegistries.ITEM,
        PULSE_CONVERTER_ITEM_KEY,
        new BlockItem(PULSE_CONVERTER, new net.minecraft.world.item.Item.Properties().setId(PULSE_CONVERTER_ITEM_KEY).useBlockDescriptionPrefix())
    );
    public static final ResourceKey<Block> PULSE_SHORTENER_KEY = ResourceKey.create(
        Registries.BLOCK, Identifier.fromNamespaceAndPath("solsmod", "pulse_shortener")
    );
    public static final ResourceKey<Item> PULSE_SHORTENER_ITEM_KEY = ResourceKey.create(
        Registries.ITEM, Identifier.fromNamespaceAndPath("solsmod", "pulse_shortener")
    );
    public static final Block PULSE_SHORTENER = Registry.register(
        BuiltInRegistries.BLOCK,
        PULSE_SHORTENER_KEY,
        new dev.stone.solsmod.pulse.PulseShortenerBlock(
            Properties.of().setId(PULSE_SHORTENER_KEY).instabreak().sound(SoundType.STONE).pushReaction(PushReaction.DESTROY)
        )
    );
    public static final ResourceKey<Block> FAKE_TNT_KEY = ResourceKey.create(Registries.BLOCK, Identifier.fromNamespaceAndPath("solsmod", "fake_tnt"));
    public static final ResourceKey<Item> FAKE_TNT_ITEM_KEY = ResourceKey.create(Registries.ITEM, Identifier.fromNamespaceAndPath("solsmod", "fake_tnt"));
    /** Looks exactly like TNT but never lights or explodes (fire, redstone, flint and steel, explosions all do nothing). */
    public static final Block FAKE_TNT = Registry.register(
        BuiltInRegistries.BLOCK, FAKE_TNT_KEY, new Block(Properties.ofFullCopy(Blocks.TNT).setId(FAKE_TNT_KEY))
    );
    public static final Item FAKE_TNT_ITEM = Registry.register(
        BuiltInRegistries.ITEM, FAKE_TNT_ITEM_KEY,
        new BlockItem(FAKE_TNT, new net.minecraft.world.item.Item.Properties().setId(FAKE_TNT_ITEM_KEY).useBlockDescriptionPrefix())
    );
    public static final ResourceKey<Block> RESTART_DETECTOR_KEY = ResourceKey.create(
        Registries.BLOCK, Identifier.fromNamespaceAndPath("solsmod", "restart_detector")
    );
    public static final ResourceKey<Item> RESTART_DETECTOR_ITEM_KEY = ResourceKey.create(
        Registries.ITEM, Identifier.fromNamespaceAndPath("solsmod", "restart_detector")
    );
    /** A target block that turns into a redstone block 1 minute before the server restarts. */
    public static final Block RESTART_DETECTOR = Registry.register(
        BuiltInRegistries.BLOCK,
        RESTART_DETECTOR_KEY,
        new dev.stone.solsmod.restart.RestartDetectorBlock(
            // not a conductor (like a redstone block), so the wiring around it is the same on and off
            Properties.ofFullCopy(Blocks.TARGET).setId(RESTART_DETECTOR_KEY).isRedstoneConductor((st, l, p) -> false).randomTicks()
        )
    );
    public static final Item RESTART_DETECTOR_ITEM = Registry.register(
        BuiltInRegistries.ITEM,
        RESTART_DETECTOR_ITEM_KEY,
        new BlockItem(RESTART_DETECTOR, new net.minecraft.world.item.Item.Properties().setId(RESTART_DETECTOR_ITEM_KEY).useBlockDescriptionPrefix())
    );
    public static final ResourceKey<Item> KILL_STICK_KEY = ResourceKey.create(Registries.ITEM, Identifier.fromNamespaceAndPath("solsmod", "kill_stick"));
    public static final Item KILL_STICK = Registry.register(
        BuiltInRegistries.ITEM,
        KILL_STICK_KEY,
        new dev.stone.solsmod.sub.KillStickItem(new Item.Properties().setId(KILL_STICK_KEY).stacksTo(1))
    );
    public static final Item PULSE_SHORTENER_ITEM = Registry.register(
        BuiltInRegistries.ITEM,
        PULSE_SHORTENER_ITEM_KEY,
        new BlockItem(PULSE_SHORTENER, new net.minecraft.world.item.Item.Properties().setId(PULSE_SHORTENER_ITEM_KEY).useBlockDescriptionPrefix())
    );
    public static final ResourceKey<Block> PEARL_DROP_KEY = ResourceKey.create(Registries.BLOCK, Identifier.fromNamespaceAndPath("solsmod", "pearl_drop"));
    public static final ResourceKey<Item> PEARL_DROP_ITEM_KEY = ResourceKey.create(Registries.ITEM, Identifier.fromNamespaceAndPath("solsmod", "pearl_drop"));
    public static final Block PEARL_DROP = Registry.register(
        BuiltInRegistries.BLOCK,
        PEARL_DROP_KEY,
        new PearlDropBlock(Properties.of().setId(PEARL_DROP_KEY).mapColor(MapColor.COLOR_PURPLE).strength(3.0F, 1200.0F).sound(SoundType.STONE))
    );
    public static final Item PEARL_DROP_ITEM = Registry.register(
        BuiltInRegistries.ITEM,
        PEARL_DROP_ITEM_KEY,
        new BlockItem(PEARL_DROP, new net.minecraft.world.item.Item.Properties().setId(PEARL_DROP_ITEM_KEY).useBlockDescriptionPrefix())
    );
    public static final BlockEntityType<PearlDropBlockEntity> PEARL_DROP_BE = Registry.register(
        BuiltInRegistries.BLOCK_ENTITY_TYPE,
        Identifier.fromNamespaceAndPath("solsmod", "pearl_drop"),
        new BlockEntityType<>(PearlDropBlockEntity::new, Set.of(PEARL_DROP))
    );
    public static final MenuType<NpcGearMenu> NPC_GEAR_MENU = Registry.register(
        BuiltInRegistries.MENU, Identifier.fromNamespaceAndPath("solsmod", "npc_gear"), new MenuType<>(NpcGearMenu::client, FeatureFlags.VANILLA_SET)
    );
    public static final MenuType<SorterMenu> SORTER_MENU = Registry.register(
        BuiltInRegistries.MENU, Identifier.fromNamespaceAndPath("solsmod", "sorter_hopper"), new MenuType<>(SorterMenu::new, FeatureFlags.VANILLA_SET)
    );
    private static final ResourceKey<CreativeModeTab> FUNCTIONAL_TAB = ResourceKey.create(
        Registries.CREATIVE_MODE_TAB, Identifier.withDefaultNamespace("functional_blocks")
    );
    private static final ResourceKey<CreativeModeTab> BUILDING_TAB = ResourceKey.create(
        Registries.CREATIVE_MODE_TAB, Identifier.withDefaultNamespace("building_blocks")
    );
    private static final Identifier LATE = Identifier.fromNamespaceAndPath("solsmod", "late");
    private static final java.util.Set<String> VANILLA_COMMANDS = new java.util.HashSet<>();
    /** Descriptions for commands that aren't in HELP (keyed by command name). */
    private static final java.util.Map<String, String> MORE_HELP = java.util.Map.ofEntries(
        java.util.Map.entry("agent", "Talk to your code agent: /agent opens it, /agent <message> sends it something. Read replies on the code agent website"),
        java.util.Map.entry("agent-new", "Give your code agent a new task: /agent-new <task>"),
        java.util.Map.entry("agent-stop", "Stop what your code agent is doing"),
        java.util.Map.entry("lobby", "Go back to the lobby from a sub server"),
        java.util.Map.entry("os", "Short for /orbitalstrike"),
        java.util.Map.entry("solsmod-world-export", "Save this world as a file you can import as a sub server (/solsmod-sub import <name>)"),
        java.util.Map.entry("solsmod-restart", "Restart the server after a countdown: /solsmod-restart [seconds], now, cancel, or auto on|off (restart by itself for updates)"),
        java.util.Map.entry("restart", "Restart with a countdown: /restart 5m, 30s, 1h (5 minutes if you leave it out), now, or cancel"),
        java.util.Map.entry("tpa", "Ask to teleport to a player in the same world: /tpa <player> (they click Accept or use /tpaccept)"),
        java.util.Map.entry("tpahere", "Ask a player in the same world to teleport to you"),
        java.util.Map.entry("tpaccept", "Accept a teleport request (the newest, or /tpaccept <player>)"),
        java.util.Map.entry("tpdeny", "Say no to a teleport request"),
        java.util.Map.entry("tpacancel", "Take back your teleport request"),
        java.util.Map.entry("tpatoggle", "Turn teleport requests to you off or on"),
        java.util.Map.entry("back", "Go back to where you were before your last teleport, or where you died"),
        java.util.Map.entry("spawn", "Go to the spawn of the world you're in"),
        java.util.Map.entry("rtp", "Teleport to a random safe spot in the sub server you're in (every 30s)"),
        java.util.Map.entry("disguise", "Show as another name: /disguise <name> [showrank|hiderank]. Ops can disguise someone else: /disguise <player> <name>. /undisguise stops it, /realname shows who's who. Commands like /tp and /gamemode find you by both names"),
        java.util.Map.entry("undisguise", "Take off your disguise, also when an op gave it to you. Ops: /undisguise <player> takes off someone else's"),
        java.util.Map.entry("vanish", "Nobody sees or hears you, and it looks like you left: /vanish, and again to come back. It lasts through rejoining. /vanish list shows who's vanished"),
        java.util.Map.entry("kick", "Kick a player: /kick <player> [reason]"),
        java.util.Map.entry("ban", "Ban a player, also when they're offline: /ban <player> [time] [reason], like /ban Bob 7d griefing. Without a time it's for good"),
        java.util.Map.entry("tempban", "Ban a player for a while: /tempban <player> <time> [reason]"),
        java.util.Map.entry("unban", "Let a banned player back in: /unban <player>"),
        java.util.Map.entry("pardon", "The same as /unban"),
        java.util.Map.entry("mute", "Stop a player from chatting and messaging: /mute <player> [time] [reason]. Without a time it's until /unmute"),
        java.util.Map.entry("unmute", "Let a muted player talk again: /unmute <player>"),
        java.util.Map.entry("warn", "Warn a player: /warn <player> <reason>. They see it big on their screen, or when they join"),
        java.util.Map.entry("unwarn", "Take back a player's last warning: /unwarn <player>"),
        java.util.Map.entry("freeze", "Keep a player where they are: /freeze <player> [reason]. They can only look around and chat, and nothing hurts them"),
        java.util.Map.entry("unfreeze", "Let a frozen player go: /unfreeze <player>"),
        java.util.Map.entry("invsee", "Look at what a player carries: /invsee <player> [enderchest]. You can't take anything"),
        java.util.Map.entry("history", "What staff did to a player before, and if they're banned, muted or frozen: /history <player> [page]"),
        java.util.Map.entry("staffchat", "Toggle staff chat with /staffchat or /sc. Add a message to send it once"),
        java.util.Map.entry("sc", "Toggle staff chat or send one message with /sc <message>"),
        java.util.Map.entry("tp", "Teleport to a player: /tp <player>"),
        java.util.Map.entry("home", "Your homes in this sub server (if it has them on): set, rename, delete, and click one to go there"),
        java.util.Map.entry("spawnzone", "Ops and Builders: show or hide the spawn protection circle of the sub server you're in"),
        java.util.Map.entry("solsmod-backup", "Back up the lobby or a sub server: /solsmod-backup <all|lobby|name>, list, restore, auto <hours|off>, onrestart on|off"),
        java.util.Map.entry("strike", "Short for /orbitalstrike"),
        java.util.Map.entry("solsmod-sub", "Sub servers: list, join, create <name> <normal|flat|void|galaxy>, import, delete, npc, npcskin, setspawn, unban, lobby on|off, copy <from> <to|all>. rtp, gamemode, difficulty, home, returnspot, locatorbar, spawnprotect, lock and settings take a name or all. settings <name|all> deathban <on|off|kick|permanent|30m|1h|1d> sets the death ban. galaxy <name> protection <minutes> sets how long new players in a galaxy are shielded, shield <player> off|<minutes> changes one player's shield, shield <player> forever or shieldrank <rank> on keeps a shield on for good (nobody can take it down), offlineraids on|off, aliens on|off, alienraids on|off, collisions on|off|<hours>|start [planet] [planet] sets how often planets collide, or sends two at each other now, crackers on|off (Planet Crackers destroying planets), nukes on|off (nuclear missiles and reactor craters)"),
        java.util.Map.entry("galaxy", "In a galaxy sub server: your civilization, workshop and ships. In the Space Age you fly to space in a rocket from a Launch Pad first, then in ships to any planet. kits opens the kit shop (bought once with diamonds), armor shows your power armor's power and modules. visitors shows who can visit (friend <player>, helper <player> lets them invite others too, open on|off for everyone), map (the planets in order of their orbits around the sun: click one to set course), station (the way to your own space station), rename <name>, shield off, giveup (start over: your planet is reset), stuck (get home when you're stranded). cracker opens the page of your Planet Cracker, a ship you build in 5 stages that destroys planets (cracker name <name>), scanner shows the wrecks in space with the salvage it takes, salvage what was collected from planets without a ship. aliens shows who lives out there: trade with them, make friends, or pay for peace. empire is yours in the last age: soldiers, vassals, tribute. vassal ask|release <player>, accept, refuse, leave, submit (give in to an invasion and keep your planet), spare (take aliens who give in as vassals). Ops and ranks that may moderate galaxies: mod teleports to any planet"),
        java.util.Map.entry("solsmod-rank", "Give a player a rank, also when they're offline: /solsmod-rank <player> <owner|builder|none|one you made> (ops show OP, unless their rank is above OP). Without a rank it says which one they have. /solsmod-rank order opens a menu to reorder ranks, change color and bold, and see who has each. Moderators: /solsmod-rank create mod red, then /solsmod-rank perms mod to pick what they can do (kick, ban, mute, warn, freeze, invsee, teleport, moderate galaxies and more). In /solsmod-rank perms <rank>, click each game mode to allow or remove it, including for Builder. /solsmod-rank edit <rank> gamemodes survival spectator sets the whole list. Use all for every mode or none to disable /gamemode. Use gamemodes add creative or gamemodes remove spectator to change just those modes"),
        java.util.Map.entry("solsmod-textures", "Playing without Solsmod and blocks look different? This asks your game again to use the server's textures"),
        java.util.Map.entry("solsmod-give", "Give yourself a Solsmod block or item"),
        java.util.Map.entry("solsmod-soundrange", "Show how far nearby sound blocks can be heard"),
        java.util.Map.entry("solsmod-setting", "Change a Solsmod setting"),
        java.util.Map.entry("gamemode", "Change your game mode (to the ones your rank can use)")
    );

    private static final List<SolsMod.HelpEntry> HELP = List.of(
        new SolsMod.HelpEntry("/help", "Show this list", s -> true),
        new SolsMod.HelpEntry("/hs", "Toggle hotbar shuffle: after you place a block, switch to a random block in your hotbar (works with /rm)", SolsMod::isOp),
        new SolsMod.HelpEntry("/rm", "Toggle replace mode: using a block on another block swaps it in place", SolsMod::isOp),
        new SolsMod.HelpEntry(
            "/orbitalstrike <nuke|stab> <x> <y> <z> [world] [size]", "Call an orbital strike at coordinates (also /os, /strike)", SolsMod::canStrike
        ),
        new SolsMod.HelpEntry("/orbitalstrike crosshair <nuke|stab> [size]", "Call an orbital strike where you're looking", SolsMod::canStrike),
        new SolsMod.HelpEntry(
            "/withercannon fire <crosshair | x y z> [shots] [size]",
            "Wither cannon: a Wither Nuke shot every 2 seconds on the same spot, coming in from the way you face (no shots number = until stopped)",
            SolsMod::canStrike
        ),
        new SolsMod.HelpEntry("/withercannon stop", "Stop all wither cannons", SolsMod::canStrike),
        new SolsMod.HelpEntry(
            "/solsmod-give <item>",
            "stab, nuke, withernuke, witherstab, minecart, portal, wolf, fox, railgun, stasis [rods] [...]; mob <mob> [mobs]; event-detector, wireless-redstone, copycat-panel, copycat-trapdoor, copycat-stairs, restart-detector, pearl-drop [amount]",
            SolsMod::isOp
        ),
        new SolsMod.HelpEntry(
            "/solsmod-fire <attack> <crosshair | x y z> [...]",
            "Fire any rod attack right away, no rod: stab, nuke [rings], withernuke [rings], witherstab, minecart [rings], portal [portals] [seconds], mob <mob> <crosshair | x y z> [mobs]",
            SolsMod::isOp
        ),
        new SolsMod.HelpEntry("/craftf <stab|nuke|withernuke|witherstab>", "Craft a strike rod from materials in your inventory", SolsMod::canCraft),
        new SolsMod.HelpEntry("/craftr", "Show the strike rod crafting recipes", SolsMod::canCraft),
        new SolsMod.HelpEntry("/osauth <player> <seconds>", "Let a player use /orbitalstrike for a while", SolsMod::isOp),
        new SolsMod.HelpEntry("/solsmod-setting <setting> [value]", "Show or change a setting. Leave out the value to see what it's set to now", SolsMod::isOp),
        new SolsMod.HelpEntry(
            "  Rod settings",
            "rod-delay, rod-break-delay, rod-unbreakable, rod-reel-delay <seconds>, vanishing <true|false>, pearls-keep-on-death, detector-blink, detector-recipe, fast-hoppers, hopper-blink, guardian-radius <1-128>, show-radius-guardian <true|false>, guardian-clear-on-leave <true|false>, wither-stab-mode <bedrock|crater>, recipe",
            SolsMod::isOp
        ),
        new SolsMod.HelpEntry("  Event Detector settings", "detector-signal-time <seconds>", SolsMod::isOp),
        new SolsMod.HelpEntry(
            "  Death settings", "deathban <true|false>, deathban-duration <kick|permanent|30m|1h|1d>, death-sound <on|off>, death-sound-name <sound>", SolsMod::isOp
        ),
        new SolsMod.HelpEntry(
            "  Pearl Drop settings",
            "pearl-drop-totem-sound <true|false>, pearl-drop-npcs-per-click <1-50>, pearl-drop-detector-rod <true|false>, pearl-drop-replace-npcs <true|false>, pearl-drop-rod-count <true|false>, pearl-drop-fresh-npcs <true|false>, npc-tab-list <true|false>, npc-view-limit <100-20000>, clear-lava <true|false>, fox-keep-swords <true|false>, npc-behavior <idle|walk|fight|chungie|wedge|life>, npc-guard-radius <4-64>, npc-smart-shield <true|false>, npc-attack-all <true|false>, npc-drop-items <true|false>, npc-dig <off|natural|anything>",
            SolsMod::isOp
        ),
        new SolsMod.HelpEntry(
            "  Other settings",
            "proximity-messages <true|false>, proximity-range <blocks>, arrow-velocity, arrow-delay, assistant <true|false>, assistant-model <OpenRouter model id>, assistant-build-model <OpenRouter model id for builds>",
            SolsMod::isOp
        ),
        new SolsMod.HelpEntry(
            "Pearl Drop block",
            "Click it to link/unlink yourself. Ops: click with a fishing rod to link the rod, with a totem to add NPCs (rename the totem to set their name and skin), with red concrete to remove NPCs (rename it to only remove the ones with that name), or with a goat horn to set the gear NPCs spawn with. Pull the linked rod in to drop everyone's pearls where you aim; NPCs spawn where their pearls land. A redstone signal drops them too: on the spawn map's spots, or around the block when none are picked (every 3 seconds at most). Portal drop (in the gear menu) shoots everyone out of nether portals instead",
            s -> true
        ),
        new SolsMod.HelpEntry(
            "Restart Detector",
            "Looks like a target block. 1 minute before the server restarts it turns into a redstone block and powers what's next to it (right away if the restart is sooner). It turns back when the restart is cancelled or done. /solsmod-give restart-detector",
            s -> true
        ),
        new SolsMod.HelpEntry(
            "/wireless [frequency|all|off]",
            "Show every wireless redstone block on a frequency through walls, with its frequency above it: green is a transmitter, red is a receiver. Only you see it. Just /wireless while you look at one shows that one's frequency",
            SolsMod::isOp
        ),
        new SolsMod.HelpEntry("/recommended-settings", "Freeze time and weather, clear weather, set day, Peaceful difficulty, keep inventory", SolsMod::isOp),
        new SolsMod.HelpEntry(
            "/npc-rod <npcs> [none|leather|iron|diamond|netherite|max] [name]",
            "Set up the Pearl Drop your rod is linked to (or make one) with that many NPCs and gear. /npc-rod new ... makes a separate group with its own rod",
            SolsMod::isOp
        ),
        new SolsMod.HelpEntry(
            "/npc-gear <head|chest|legs|feet|mainhand|offhand> <item|none>",
            "Set one gear slot for the NPCs of your Pearl Drop (hold its rod or stand next to it). E.g. /npc-gear chest elytra",
            SolsMod::isOp
        ),
        new SolsMod.HelpEntry(
            "/solsmod-log [export|clear]",
            "Save a log of what Solsmod did (Assistant chats and commands, NPC deaths, lag, errors) to a file in .minecraft/solsmod-logs, with a link to open it",
            s -> true
        ),
        new SolsMod.HelpEntry(
            "/npc-tp [count] [player]",
            "Teleport your NPCs to you (or to another player), from anywhere, even other dimensions. /npc-tp 5 brings the 5 closest",
            SolsMod::isOp
        ),
        new SolsMod.HelpEntry(
            "/npc-mine <block> [count] [npcs]",
            "Your NPCs dig that block out within 32 blocks of you (any depth) and bring it to you. Ore names work: /npc-mine diamond 10. /npc-mine stop to call them back",
            SolsMod::isOp
        ),
        new SolsMod.HelpEntry(
            "/solsmod-build <house|tower|watchtower|wall|castle|village|farm|greenhouse|bridge|dock|road|well|fountain|lamp|portal|elevator> ...",
            "Place a ready-made build instantly (same designs NPCs can build with /npc-build)",
            SolsMod::isOp
        ),
        new SolsMod.HelpEntry("/solsmod-undo", "Take back your last instant build (solsmod-build or the Assistant's builds, last 5)", SolsMod::isOp),
        new SolsMod.HelpEntry(
            "/assistant-use <look|me|at <x y z>|on <entity>> <item>",
            "The Assistant uses one of its items there itself (orbital rods, Pearl Drop rod, goat horn...)",
            SolsMod::isOp
        ),
        new SolsMod.HelpEntry("/assistant-link <x y z> <item>", "Link one of the Assistant's items to the Event Detector there", SolsMod::isOp),
        new SolsMod.HelpEntry("/assistant-rods <on|off>", "Whether the Assistant uses its attack rods on bosses and mob crowds by itself", SolsMod::isOp),
        new SolsMod.HelpEntry(
            "/solsmod-materials <template> ...",
            "List every block a ready-made build needs (same arguments as /solsmod-build), without building it",
            SolsMod::isOp
        ),
        new SolsMod.HelpEntry(
            "/npc-build <fill <from> <to> <block> [hollow|outline|walls] | set <pos> <block> | <template> ... (see /solsmod-build) | materials | workers <n|all> | supply | stop | status>",
            "Your NPCs build it block by block with blocks from their inventories (they mine what they can find). house/tower/wall/farm/bridge queue a ready-made design. materials lists what the build needs; supply gives the NPCs everything missing, and they carry on as soon as they have it",
            SolsMod::isOp
        ),
        new SolsMod.HelpEntry("/npc-give <item> [count]", "Give each of your NPCs (and their Pearl Drop's starting inventory) items", SolsMod::isOp),
        new SolsMod.HelpEntry("/npc-kill", "Remove every Pearl Drop NPC (no death message, sound or ban). For one NPC use the name above its head, like a player: "
            + "/kill, /tp, /give, /clear and /effect all work", SolsMod::isOp),
        new SolsMod.HelpEntry(
            "Copycat Panel",
            "Thin panel: right-click it with any full block to copy its look. Up to 6 panels fit in one space (one per side, each with its own look): place against another side or right-click a panel with a panel. Breaking removes the panel you look at",
            s -> true
        )
    );

    public static String helpText() {
        StringBuilder b = new StringBuilder();

        for (SolsMod.HelpEntry e : HELP) {
            b.append("- ").append(e.usage().strip()).append(": ").append(e.description()).append('\n');
        }

        return b.toString();
    }

    private static boolean isOp(CommandSourceStack source) {
        return source.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER);
    }

    private static boolean canStrike(CommandSourceStack source) {
        ServerPlayer player = source.getPlayer();
        return player != null ? OrbitalStrikeCommands.isAuthorized(player) : isOp(source);
    }

    private static boolean canCraft(CommandSourceStack source) {
        return OrbitalStrikeWemmbuMod.getConfig().isRecipeEnabled() || isOp(source);
    }

    @Override
    public void onInitialize() {
        FoxCannon.register();
        // remember which commands are Minecraft's own (registered before any mod), so /help can list everything else
        Identifier first = Identifier.fromNamespaceAndPath("solsmod", "help_snapshot");
        CommandRegistrationCallback.EVENT.addPhaseOrdering(first, net.fabricmc.fabric.api.event.Event.DEFAULT_PHASE);
        CommandRegistrationCallback.EVENT.register(first, (dispatcher, buildContext, selection) -> {
            VANILLA_COMMANDS.clear();
            dispatcher.getRoot().getChildren().forEach(n -> VANILLA_COMMANDS.add(n.getName()));
        });
        CommandRegistrationCallback.EVENT.register((dispatcher, buildContext, selection) -> {
            registerHotbarShuffle(dispatcher);
            registerHelp(dispatcher);
            NpcRodCommand.register(dispatcher);
            NpcRodCommand.registerGear(dispatcher, buildContext);
            NpcJobs.register(dispatcher);
            NpcTpCommand.register(dispatcher);
            AssistantActions.register(dispatcher);
            SolsLog.register(dispatcher);
            NpcBuild.register(dispatcher, buildContext);
            FireCommand.register(dispatcher);
        });
        CommandRegistrationCallback.EVENT.addPhaseOrdering(Event.DEFAULT_PHASE, LATE);
        CommandRegistrationCallback.EVENT.register(LATE, (dispatcher, buildContext, selection) -> SolsCommands.register(dispatcher));
        CreativeModeTabEvents.modifyOutputEvent(BUILDING_TAB).register(output -> {
            output.accept(COPYCAT_PANEL_ITEM);
            output.accept(COPYCAT_TRAPDOOR_ITEM);
            output.accept(COPYCAT_STAIRS_ITEM);
        });
        CreativeModeTabEvents.modifyOutputEvent(FUNCTIONAL_TAB).register(output -> output.accept(PEARL_DROP_ITEM));
        ImmovableGlass.init();
        GuardianFatigue.register();
        CreativeModeTabEvents.modifyOutputEvent(BUILDING_TAB).register(output -> ImmovableGlass.ITEMS.values().forEach(output::accept));
        PearlDrop.register();
        ServerTickEvents.END_SERVER_TICK.register(server -> CopycatPanelBlockEntity.processLegacyFixes());
        ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) -> {
            if (!source.is(DamageTypeTags.IS_FALL)) {
                return true;
            } else {
                for (String t : entity.entityTags()) {
                    if (t.startsWith("solsmod_soft_land:")) {
                        entity.removeTag(t);
                        long until = Long.parseLong(t.substring("solsmod_soft_land:".length()));
                        return entity.level().getGameTime() > until;
                    }
                }

                return true;
            }
        });
        AutoUpdater.start();
        RodReel.register();
        ItemSettingsSync.register();
        PayloadTypeRegistry.clientboundPlay().register(SensorPayloads.Open.TYPE, SensorPayloads.Open.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(SensorPayloads.SetDir.TYPE, SensorPayloads.SetDir.CODEC);
        dev.stone.solsmod.pearl.SpawnMap.register();
        SkinRefresh.register();
        ClearLavaSync.register();
        dev.stone.solsmod.sub.WorldTransfer.register();
        ServerRestart.register();
        dev.stone.solsmod.sub.Disguise.register();
        dev.stone.solsmod.sub.Vanish.register();
        dev.stone.solsmod.sub.Moderation.register();
        dev.stone.solsmod.pearl.NpcCommands.register();
        dev.stone.solsmod.sub.SubSettings.register();
        dev.stone.solsmod.sub.Teleports.register();
        dev.stone.solsmod.galaxy.GalaxyEvents.register();
        dev.stone.solsmod.copycat.PanelPass.register();
        dev.stone.solsmod.sorter.SorterHopperBlock.registerSneakClick();
        dev.stone.solsmod.sub.Backups.register();
        ServerPlayNetworking.registerGlobalReceiver(
            SensorPayloads.SetDir.TYPE, (payload, ctx) -> BlockSensorBlock.setFacing(ctx.player(), payload.pos(), payload.dir())
        );
        PayloadTypeRegistry.serverboundPlay().register(SensorPayloads.Filter.TYPE, SensorPayloads.Filter.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(
            SensorPayloads.Filter.TYPE, (payload, ctx) -> BlockSensorBlock.filter(ctx.player(), payload.pos(), payload.action(), payload.value())
        );
        PayloadTypeRegistry.serverboundPlay().register(SensorPayloads.Pick.TYPE, SensorPayloads.Pick.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(SensorPayloads.Pick.TYPE, (payload, ctx) -> BlockSensorBlock.pick(ctx.player(), payload.pos(), payload.block()));
        PayloadTypeRegistry.serverboundPlay().register(SorterPayloads.Pick.TYPE, SorterPayloads.Pick.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(SorterPayloads.Pick.TYPE, (payload, ctx) -> SorterHopperBlock.pick(ctx.player(), payload.pos(), payload.item()));
        PayloadTypeRegistry.clientboundPlay().register(SorterPayloads.Open.TYPE, SorterPayloads.Open.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(SorterPayloads.Filter.TYPE, SorterPayloads.Filter.CODEC);
        PayloadTypeRegistry.serverboundPlay().register(SorterPayloads.OpenList.TYPE, SorterPayloads.OpenList.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(SorterPayloads.OpenList.TYPE, (payload, ctx) -> SorterHopperBlock.openList(ctx.player()));
        ServerPlayNetworking.registerGlobalReceiver(
            SorterPayloads.Filter.TYPE, (payload, ctx) -> SorterHopperBlock.filter(ctx.player(), payload.pos(), payload.action(), payload.value())
        );
        CreativeModeTabEvents.modifyOutputEvent(ResourceKey.create(Registries.CREATIVE_MODE_TAB, Identifier.withDefaultNamespace("redstone_blocks")))
            .register(out -> {
                out.accept(BLOCK_SENSOR_ITEM);
                out.accept(RESTART_DETECTOR_ITEM);
                out.accept(PULSE_CONVERTER_ITEM);
                out.accept(PULSE_SHORTENER_ITEM);
                out.accept(FAKE_TNT_ITEM);
                out.accept(SORTER_HOPPER_ITEM);
                out.accept(AUTO_DROPPER_ITEM);
                out.accept(ELDER_GUARDIAN_ITEM);
            });
        NpcInventory.init();
        NpcBrain.register();
        dev.stone.solsmod.pearl.NpcCrowd.register();
        dev.stone.solsmod.pearl.PortalDrop.register();
        dev.stone.solsmod.pearl.NpcTabList.register();
        SoundRange.register();
        dev.stone.solsmod.sub.SubServers.register();
        dev.stone.solsmod.galaxy.GalaxyEvents.registerClicks();
        // after every protection above (lobby, build lock, spawn, planet shields): this one breaks the side itself
        PlayerBlockBreakEvents.BEFORE
            .register(
                (level, player, pos, state, be) -> !(state.getBlock() instanceof CopycatPanelBlock) || !CopycatPanelBlock.breakOne(level, pos, state, player)
            );
        dev.stone.solsmod.sub.Ranks.register();
        dev.stone.solsmod.sub.KillStick.register(KILL_STICK);
        CreativeModeTabEvents.modifyOutputEvent(ResourceKey.create(Registries.CREATIVE_MODE_TAB, Identifier.withDefaultNamespace("op_blocks")))
            .register(out -> out.accept(dev.stone.solsmod.sub.KillStickItem.make(KILL_STICK, out.getContext().holders())));
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> HotbarShuffle.clearAll());
        ServerPlayConnectionEvents.JOIN
            .register(
                (handler, sender, server) -> {
                    // singleplayer shows its own [Update now] message (client side); this is for dedicated servers
                    if (server.isDedicatedServer() && isOp(handler.player.createCommandSourceStack())) {
                        AutoUpdater.checkSoon().thenRun(() -> server.execute(() -> {
                            if (AutoUpdater.pendingVersion != null && !handler.player.hasDisconnected()) {
                                handler.player.sendSystemMessage(
                                    Component.literal("Solsmod " + AutoUpdater.pendingVersion + " was downloaded for this server and installs when the server restarts.")
                                        .withStyle(ChatFormatting.LIGHT_PURPLE)
                                );
                            }
                        }));
                    }
                }
            );
        Assistant.register();
        dev.stone.solsmod.agent.CodeAgent.register();
        SolsLog.init();
        LOGGER.info("Solsmod loaded");
        // last: let players without Solsmod join dedicated servers (Polymer)
        SolsPolymer.init();
        TexturesHint.register();
    }

    private static void registerHotbarShuffle(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(
            (LiteralArgumentBuilder)((LiteralArgumentBuilder)Commands.literal("hs").requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS)))
                .executes(
                    ctx -> {
                        ServerPlayer player = ((CommandSourceStack)ctx.getSource()).getPlayerOrException();
                        boolean on = HotbarShuffle.toggle(player);
                        ((CommandSourceStack)ctx.getSource())
                            .sendSuccess(
                                () -> Component.literal("Hotbar shuffle " + (on ? "ON" : "OFF")).withStyle(on ? ChatFormatting.GREEN : ChatFormatting.YELLOW),
                                false
                            );
                        return on ? 1 : 0;
                    }
                )
        );
    }

    private static void registerHelp(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(
            (LiteralArgumentBuilder)Commands.literal("help")
                .executes(
                    ctx -> {
                        CommandSourceStack source = (CommandSourceStack)ctx.getSource();
                        source.sendSuccess(() -> Component.literal("=== Solsmod Commands ===").withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD), false);
                        int shown = 0;

                        for (SolsMod.HelpEntry entry : HELP) {
                            boolean allowed;
                            try {
                                allowed = entry.canUse().test(source);
                            } catch (Exception var7) {
                                allowed = false;
                            }

                            if (allowed) {
                                MutableComponent line = Component.literal(entry.usage())
                                    .withStyle(ChatFormatting.AQUA)
                                    .append(Component.literal(" - " + entry.description()).withStyle(ChatFormatting.GRAY));
                                source.sendSuccess(() -> line, false);
                                shown++;
                            }
                        }

                        // every other mod command this player can use, straight from the command list
                        java.util.Set<String> listed = new java.util.HashSet<>();
                        for (SolsMod.HelpEntry entry : HELP) {
                            listed.add(entry.usage().substring(1).split(" ")[0]);
                        }
                        var root = ctx.getSource().getServer().getCommands().getDispatcher().getRoot();
                        List<String> extra = new java.util.ArrayList<>();
                        for (var node : root.getChildren()) {
                            String name = node.getName();
                            if ((!VANILLA_COMMANDS.contains(name) || (name.equals("gamemode") || name.equals("tp")) && !source.permissions().hasPermission(net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER))
                                && !listed.contains(name) && !name.equals("polymer") && node.canUse(source)) {
                                extra.add(name);
                            }
                        }
                        java.util.Collections.sort(extra);
                        for (String name : extra) {
                            String desc = MORE_HELP.get(name);
                            if (desc == null) {
                                var node = root.getChild(name);
                                var usage = ctx.getSource().getServer().getCommands().getDispatcher().getSmartUsage(node, source).values();
                                desc = usage.isEmpty() ? "" : String.join("  |  ", usage.stream().limit(3).toList());
                            }
                            String d = desc;
                            source.sendSuccess(() -> Component.literal("/" + name).withStyle(ChatFormatting.AQUA)
                                .append(Component.literal(d.isEmpty() ? "" : " - " + d).withStyle(ChatFormatting.GRAY)), false);
                            shown++;
                        }
                        source.sendSuccess(() -> Component.literal("For Minecraft commands, use /help <command>").withStyle(ChatFormatting.DARK_GRAY), false);
                        return shown;
                    }
                )
        );
    }

    private record HelpEntry(String usage, String description, Predicate<CommandSourceStack> canUse) {
    }
}
