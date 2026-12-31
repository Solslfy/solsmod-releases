package dev.stone.solsmod;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.stone.eventdetector.DetectorMode;
import dev.stone.eventdetector.EventDetectorBlock;
import dev.stone.solsmod.copycat.CopycatPanelBlock;
import dev.stone.solsmod.copycat.CopycatPanelBlockEntity;
import dev.stone.solsmod.copycat.CopycatStairsBlock;
import dev.stone.solsmod.copycat.CopycatTrapdoorBlock;
import dev.stone.solsmod.copycat.CopycatTrapdoorBlockEntity;
import eu.pb4.polymer.blocks.api.BlockModelType;
import eu.pb4.polymer.blocks.api.PolymerBlockModel;
import eu.pb4.polymer.blocks.api.PolymerBlockResourceUtils;
import eu.pb4.polymer.core.api.block.PolymerBlock;
import eu.pb4.polymer.core.api.block.PolymerBlockUtils;
import eu.pb4.polymer.core.api.item.PolymerItem;
import eu.pb4.polymer.core.api.other.PolymerComponent;
import eu.pb4.polymer.core.api.other.PolymerMenuUtils;
import eu.pb4.polymer.networking.api.server.PolymerServerNetworking;
import eu.pb4.polymer.resourcepack.api.PolymerResourcePackUtils;
import eu.pb4.polymer.virtualentity.api.BlockWithElementHolder;
import eu.pb4.polymer.virtualentity.api.ElementHolder;
import eu.pb4.polymer.virtualentity.api.elements.BlockDisplayElement;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import net.fabricmc.api.EnvType;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.StringTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.DyeColor;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CarpetBlock;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.MossyCarpetBlock;
import net.minecraft.world.level.block.MultifaceBlock;
import net.minecraft.world.level.block.RepeaterBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.TrapDoorBlock;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.Property;
import net.minecraft.world.level.block.state.properties.WallSide;
import net.minecraft.world.phys.AABB;
import org.joml.Vector3f;
import net.fabricmc.fabric.api.networking.v1.context.PacketContext;

/**
 * Lets players WITHOUT Solsmod join a dedicated server that runs it (via Polymer, bundled in the jar).
 * Every Solsmod block and item is shown to them as a vanilla block/item; when they accept the server's resource
 * pack (hosted automatically through the normal server port) they see Solsmod's real textures instead. Copycat
 * blocks are drawn with display entities showing the copied block.
 * Only active on dedicated servers: singleplayer and LAN worlds work exactly as before.
 */
public final class SolsPolymer {
    private static final Set<String> NAMESPACES = Set.of("solsmod", "eventdetector", "wirelessredstone", "orbitalstrikewemmbu");
    private static final Map<String, String> ENGLISH = new HashMap<>();
    private static boolean active;

    public static boolean active() {
        return active;
    }

    /** Called last in Solsmod's init, after every Solsmod block, item and menu is registered. */
    public static void init() {
        // a Solsmod game compares these with its own (sharesOurs), so it knows whose items it can show in creative
        PolymerServerNetworking.setServerMetadata(CLIENT_MARK, StringTag.valueOf(version()));
        PolymerServerNetworking.setServerMetadata(CLIENT_FINGERPRINT, StringTag.valueOf(fingerprint()));
        active = FabricLoader.getInstance().getEnvironmentType() == EnvType.SERVER;
        if (!active) {
            return;
        }
        // not in a LAN world: Fabric makes a guest's numbers the same as the host's there
        PolymerServerNetworking.setServerMetadata(CLIENT_NUMBERS, StringTag.valueOf(numbers()));
        enableAutoHost();
        showAgainWithPack();
        loadEnglish();
        // a game without our language file shows the English name, not "block.solsmod.pearl_drop"
        net.fabricmc.fabric.api.item.v1.DefaultItemComponentEvents.MODIFY.register(items -> items.modify(
            item -> ours(BuiltInRegistries.ITEM.getKey(item)), (components, item) -> components.set(DataComponents.ITEM_NAME, named(item.getDescriptionId()))));
        PolymerResourcePackUtils.addModAssets("solsmod");
        CopycatModels.init(SolsMod.COPYCAT_STAIRS, SolsMod.COPYCAT_TRAPDOOR);

        for (BlockEntityType<?> type : BuiltInRegistries.BLOCK_ENTITY_TYPE) {
            if (ours(BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(type))) {
                PolymerBlockUtils.registerBlockEntity(type, new RawForSolsmod<>());
            }
        }
        BuiltInRegistries.DATA_COMPONENT_TYPE.forEach(t -> {
            if (ours(BuiltInRegistries.DATA_COMPONENT_TYPE.getKey(t))) {
                PolymerComponent.registerDataComponent(t);
            }
        });
        for (MenuType<?> type : BuiltInRegistries.MENU) {
            if (ours(BuiltInRegistries.MENU.getKey(type))) {
                PolymerMenuUtils.registerType(type);
            }
        }
        for (Block block : BuiltInRegistries.BLOCK) {
            Identifier id = BuiltInRegistries.BLOCK.getKey(block);
            if (ours(id)) {
                try {
                    block(block, id);
                } catch (Exception e) {
                    SolsMod.LOGGER.warn("[polymer] couldn't set up {}: {}", id, e.toString());
                }
            }
        }
        for (Item item : BuiltInRegistries.ITEM) {
            Identifier id = BuiltInRegistries.ITEM.getKey(item);
            if (ours(id)) {
                PolymerItem.registerOverlay(item, new StandInItem(standInItem(item, id), id));
            }
        }
        // galaxy gear is vanilla items with a Solsmod look: whoever doesn't have that look sees the vanilla item
        eu.pb4.polymer.core.api.item.PolymerItemUtils.CONTEXT_ITEM_CHECK.register((item, context) -> hasGalaxyLook(item) && !knowsGalaxyLook(item, context));
        eu.pb4.polymer.core.api.item.PolymerItemUtils.ITEM_MODIFICATION_EVENT.register((original, shown, context) -> {
            if (hasGalaxyLook(original) && !knowsGalaxyLook(original, context)) {
                shown.set(net.minecraft.core.component.DataComponents.ITEM_MODEL, original.getItem().components().get(net.minecraft.core.component.DataComponents.ITEM_MODEL));
            }
            return shown;
        });
        SolsMod.LOGGER.info("[polymer] Players without Solsmod can join this server (resource pack is auto-hosted)");
    }

    private static boolean hasGalaxyLook(net.minecraft.world.item.ItemInstance item) {
        Identifier look = item.get(net.minecraft.core.component.DataComponents.ITEM_MODEL);
        return look != null && look.getNamespace().equals("solsmod") && look.getPath().startsWith("galaxy/");
    }

    /** The Solsmod version each galaxy look came with. One that isn't here yet needs this very version. */
    private static final java.util.Map<String, String> LOOKS_SINCE = new java.util.HashMap<>();

    static {
        looks("1.90.0", "ammo", "armor", "buggy", "cracker", "designator", "drill", "dropship", "fighter", "grenade", "invasion", "launcher", "pistol", "plasma", "refinery", "rifle", "rocket",
            "shotgun", "sniper", "tank", "trooper_rifle", "turret");
        looks("1.92.0", "railgun", "quantum_drill", "battleship", "generator", "power_armor", "forge");
        looks("1.101.0", "uranium", "fuel_rod", "fusion_core", "extractor", "centrifuge", "reactor", "fusion", "missile", "hazmat", "bulwark", "vanguard", "module_visor", "module_servos",
            "module_jets", "module_medic");
        looks("1.102.0", "citadel");
        looks("1.103.0", "pad", "explorer", "station", "thruster", "ion_drive", "warp_drive");
        looks("1.104.0", "salvage", "nav_core", "drive_coil", "focus_lens");
    }

    private static void looks(String since, String... names) {
        for (String name : names) {
            LOOKS_SINCE.put(name, since);
        }
    }

    /** Has this player the model of this galaxy item: from our resource pack, or a Solsmod that has it? */
    private static boolean knowsGalaxyLook(net.minecraft.world.item.ItemInstance item, PacketContext context) {
        if (context == null || PolymerResourcePackUtils.hasMainPack(context)) {
            return true;
        }
        net.minecraft.network.Connection c = context.get(PacketContext.CONNECTION);
        net.minecraft.nbt.StringTag v = c == null ? null : eu.pb4.polymer.networking.api.server.PolymerServerNetworking.getMetadata(c, CLIENT_MARK, net.minecraft.nbt.StringTag.TYPE);
        String since = LOOKS_SINCE.getOrDefault(item.get(net.minecraft.core.component.DataComponents.ITEM_MODEL).getPath().substring("galaxy/".length()), version());
        try {
            return v != null && net.fabricmc.loader.api.Version.parse(v.value()).compareTo(net.fabricmc.loader.api.Version.parse(since)) >= 0;
        } catch (net.fabricmc.loader.api.VersionParsingException e) {
            return false;
        }
    }

    /** Set by Solsmod clients in the Polymer handshake: they have every Solsmod block and item themselves. */
    public static final Identifier CLIENT_MARK = Identifier.fromNamespaceAndPath("solsmod", "client_version");

    /** This copy of Solsmod's version (client and server must match exactly to share real blocks and items). */
    public static String version() {
        return net.fabricmc.loader.api.FabricLoader.getInstance().getModContainer("solsmod")
            .map(m -> m.getMetadata().getVersion().getFriendlyString()).orElse("?");
    }

    private static boolean sameVersion(net.minecraft.nbt.StringTag tag) {
        return tag != null && tag.value().equals(version());
    }

    /** Sent by Solsmod clients (1.83.0+): a fingerprint of every Solsmod registry entry, see {@link #fingerprint()}. */
    public static final Identifier CLIENT_FINGERPRINT = Identifier.fromNamespaceAndPath("solsmod", "client_fingerprint");
    /** Part of the fingerprint. Doesn't protect payloads: those go to every version, so a new format needs a new payload id. */
    private static final int PROTOCOL = 1;
    private static String fingerprint;

    /** Registries clients never see (chunk ticket types), so their entries don't make a client "different". */
    private static final Set<String> SERVER_ONLY_REGISTRIES = Set.of("minecraft:ticket_type");

    /**
     * A hash of every Solsmod entry in every game registry (blocks with all their block states, items, block entity
     * types, menus, sounds and the rest). Two versions with the same fingerprint have the same blocks and items, so a
     * client one update behind can still get the real blocks instead of the vanilla look-alikes.
     */
    public static synchronized String fingerprint() {
        if (fingerprint == null) {
            java.util.List<String> lines = new java.util.ArrayList<>();
            lines.add("protocol " + PROTOCOL);
            for (var reg : net.minecraft.core.registries.BuiltInRegistries.REGISTRY) {
                String regName = reg.key().identifier().toString();
                if (SERVER_ONLY_REGISTRIES.contains(regName)) {
                    continue;
                }
                for (Identifier id : reg.keySet()) {
                    if (!ours(id)) {
                        continue;
                    }
                    lines.add(regName + " " + id);
                }
            }
            for (Identifier id : net.minecraft.core.registries.BuiltInRegistries.BLOCK.keySet()) {
                if (ours(id)) {
                    var b = net.minecraft.core.registries.BuiltInRegistries.BLOCK.getValue(id);
                    for (var st : b.getStateDefinition().getPossibleStates()) {
                        lines.add("state " + st);
                    }
                }
            }
            java.util.Collections.sort(lines);
            try {
                var md = java.security.MessageDigest.getInstance("SHA-256");
                for (String l : lines) {
                    md.update(l.getBytes(java.nio.charset.StandardCharsets.UTF_8));
                    md.update((byte) 10);
                }
                fingerprint = java.util.HexFormat.of().formatHex(md.digest()).substring(0, 16);
            } catch (Exception e) {
                fingerprint = version();
            }
        }
        return fingerprint;
    }

    /** Sent by both sides since 1.99.2: see {@link #numbers()}. */
    public static final Identifier CLIENT_NUMBERS = Identifier.fromNamespaceAndPath("solsmod", "client_numbers");
    private static String numbers;

    /**
     * A hash of the numbers that Solsmod's blocks, items and the like have in this game. That's all that goes over the network, and
     * another mod with blocks of its own on only one side moves them: then the same Solsmod still means different blocks.
     */
    public static synchronized String numbers() {
        if (numbers == null) {
            List<String> lines = new ArrayList<>();
            for (var reg : List.of(BuiltInRegistries.BLOCK, BuiltInRegistries.ITEM, BuiltInRegistries.BLOCK_ENTITY_TYPE, BuiltInRegistries.MENU, BuiltInRegistries.DATA_COMPONENT_TYPE)) {
                numbers(reg, lines);
            }
            java.util.Collections.sort(lines);
            numbers = Integer.toHexString(lines.hashCode());
        }
        return numbers;
    }

    private static <T> void numbers(net.minecraft.core.Registry<T> reg, List<String> lines) {
        for (T entry : reg) {
            Identifier id = reg.getKey(entry);
            if (ours(id)) {
                lines.add(id + " " + reg.getId(entry) + (entry instanceof Block b ? " " + Block.getId(b.defaultBlockState()) : ""));
            }
        }
    }

    /**
     * Same version, or a different version with exactly the same blocks, items and the rest (fingerprint), and no other mod
     * that moved them (numbers, which games before 1.99.2 don't tell).
     */
    private static boolean compatible(StringTag version, StringTag fp, StringTag numbers) {
        return (sameVersion(version) || fp != null && fp.value().equals(fingerprint())) && (numbers == null || numbers.value().equals(numbers()));
    }

    /** For a Solsmod game, with what the server it's on said about itself: does it have the same Solsmod blocks and items? */
    public static boolean sharesOurs(Function<Identifier, StringTag> server) {
        return compatible(server.apply(CLIENT_MARK), server.apply(CLIENT_FINGERPRINT), server.apply(CLIENT_NUMBERS));
    }

    /** Does this player run Solsmod? Then they get the real blocks and items, not the vanilla stand-ins. */
    static boolean hasSolsmod(PacketContext context) {
        if (context == null) {
            return false;
        }
        net.minecraft.network.Connection c = context.get(PacketContext.CONNECTION);
        // a different Solsmod version has different blocks and items: treat it like a vanilla player (look-alikes) so it can still join
        return c != null && sharesOurs(id -> PolymerServerNetworking.getMetadata(c, id, StringTag.TYPE));
    }

    static boolean hasSolsmod(net.minecraft.server.network.ServerCommonPacketListenerImpl handler) {
        return sharesOurs(id -> PolymerServerNetworking.getMetadata(handler, id, StringTag.TYPE));
    }

    /** Synced as-is to Solsmod players, hidden (vanilla look-alike) for everyone else. */
    private record RawForSolsmod<T>() implements eu.pb4.polymer.core.api.utils.PolymerSyncedObject<T> {
        @Override
        public T getPolymerReplacement(T obj, PacketContext context) {
            return hasSolsmod(context) ? obj : null;
        }

        @Override
        public boolean canSyncRawToClient(PacketContext context) {
            return hasSolsmod(context);
        }

        @Override
        public boolean canSynchronizeToPolymerClient(PacketContext context) {
            return !hasSolsmod(context);
        }
    }

    public static boolean isOurs(Identifier id) {
        return ours(id);
    }

    public static boolean hasSolsmodContext(PacketContext context) {
        return hasSolsmod(context);
    }

    public static boolean hasSolsmodClient(net.minecraft.server.network.ServerCommonPacketListenerImpl handler) {
        return hasSolsmod(handler);
    }

    private static boolean ours(Identifier id) {
        return id != null && NAMESPACES.contains(id.getNamespace());
    }

    // ---------------------------------------------------------------- blocks

    private static void block(Block block, Identifier id) {
        String path = id.getPath();
        Function<BlockState, BlockState> fallback = fallback(block, path);
        Map<BlockState, BlockState> textured = new HashMap<>();
        if (Set.of("event_detector", "wireless_redstone_block", "block_sensor", "elder_guardian_block", "pearl_drop").contains(path)) {
            textured = requestAll(block, id, BlockModelType.FULL_BLOCK);
        } else if (path.equals("pulse_converter") || path.equals("pulse_shortener")) {
            textured = requestAll(block, id, BlockModelType.TRIPWIRE, BlockModelType.TRIPWIRE_FLAT);
        } else if (block instanceof CopycatPanelBlock) {
            textured = hiddenPanels(block);
            HIDDEN_PANELS.putAll(textured);
        } else if (block instanceof CopycatStairsBlock || block instanceof CopycatTrapdoorBlock) {
            textured = CopycatModels.invisible(); // only stays when it should be, see Shown.onPolymerBlockSend
        }
        PolymerBlock.registerOverlay(block, new Shown(textured, fallback));
        if (path.startsWith("copycat_")) {
            BlockWithElementHolder.registerOverlay(block, new CopycatLook());
        }
        StandInLook.register(block, path);
    }

    /** What players without the resource pack see (always used for blocks that look vanilla anyway). */
    private static Function<BlockState, BlockState> fallback(Block block, String path) {
        if (path.startsWith("immovable_")) {
            Block twin = BuiltInRegistries.BLOCK.getValue(Identifier.withDefaultNamespace(path.substring("immovable_".length())));
            BlockState s = twin.defaultBlockState();
            return st -> s;
        }
        return switch (path) {
            // the plain block in the real one's colour: StandInLook draws the picture on these
            case "event_detector" -> st -> (st.getValue(EventDetectorBlock.MODE) == DetectorMode.NONE ? Blocks.DYED_TERRACOTTA.pick(DyeColor.CYAN) : Blocks.CONCRETE.pick(DyeColor.WHITE)).defaultBlockState();
            case "restart_detector" -> st -> st.getValue(BlockStateProperties.POWERED)
                ? Blocks.REDSTONE_BLOCK.defaultBlockState() : Blocks.TARGET.defaultBlockState();
            case "fake_tnt" -> st -> Blocks.TNT.defaultBlockState();
            case "wireless_redstone_block", "pearl_drop" -> st -> Blocks.CONCRETE.pick(DyeColor.WHITE).defaultBlockState();
            case "block_sensor" -> st -> Blocks.OBSERVER.defaultBlockState()
                .setValue(BlockStateProperties.FACING, st.getValue(BlockStateProperties.FACING))
                .setValue(BlockStateProperties.POWERED, st.getValue(BlockStateProperties.POWERED));
            case "auto_dropper" -> st -> Blocks.DROPPER.withPropertiesOf(st);
            case "sorter_hopper" -> st -> {
                Direction f = st.hasProperty(HopperBlock.FACING) ? st.getValue(HopperBlock.FACING) : Direction.DOWN;
                return Blocks.HOPPER.defaultBlockState().setValue(HopperBlock.FACING, f == Direction.UP ? Direction.DOWN : f);
            };
            case "elder_guardian_block" -> st -> Blocks.DARK_PRISMARINE.defaultBlockState();
            // its second torch is where the button is
            case "pulse_converter" -> st -> Blocks.REPEATER.defaultBlockState()
                .setValue(RepeaterBlock.FACING, st.getValue(BlockStateProperties.HORIZONTAL_FACING))
                .setValue(RepeaterBlock.DELAY, 3)
                .setValue(RepeaterBlock.POWERED, st.getValue(BlockStateProperties.POWERED));
            case "pulse_shortener" -> st -> Blocks.REPEATER.defaultBlockState()
                .setValue(RepeaterBlock.FACING, st.getValue(BlockStateProperties.HORIZONTAL_FACING))
                .setValue(RepeaterBlock.DELAY, intProp(st, "length", 1))
                .setValue(RepeaterBlock.POWERED, st.getValue(BlockStateProperties.POWERED));
            case "copycat_panel" -> SolsPolymer::panel;
            // what they copy isn't known here: see Shown.onPolymerBlockSend
            case "copycat_trapdoor" -> st -> closest(EMPTY_COPYCAT, st);
            case "copycat_stairs" -> st -> stairsOf(EMPTY_COPYCAT, st);
            default -> st -> Blocks.STONE.defaultBlockState();
        };
    }

    // Copycat panels. No vanilla block is a thin sheet on any sides you like, so what stands in for one depends on its
    // sides. It has to be as thin as the panel (never a full block: you couldn't stand on a floor panel or walk along a
    // wall one), solid to stand on, clickable on every side, and hidden behind the display of the copied block. The sides
    // that no thin vanilla block is solid on are in PanelWalls.

    /** Panels on one wall: an invisible trapdoor for players with the resource pack. */
    private static final Map<BlockState, BlockState> HIDDEN_PANELS = new HashMap<>();

    private static BlockState panel(BlockState st) {
        boolean floor = CopycatPanelBlock.has(st, Direction.DOWN);
        if (floor && CopycatPanelBlock.has(st, Direction.UP)) {
            return Blocks.BARRIER.defaultBlockState(); // nobody fits between a floor and a ceiling in one block anyway
        }
        if (floor) {
            BlockState carpet = Blocks.PALE_MOSS_CARPET.defaultBlockState();
            for (Direction d : Direction.Plane.HORIZONTAL) {
                if (CopycatPanelBlock.has(st, d)) {
                    carpet = carpet.setValue(MossyCarpetBlock.getPropertyForFace(d), WallSide.TALL);
                }
            }
            return carpet;
        }
        Direction wall = onlyWall(st);
        if (wall != null) {
            return Blocks.IRON_TRAPDOOR.defaultBlockState().setValue(TrapDoorBlock.OPEN, true).setValue(TrapDoorBlock.FACING, wall.getOpposite());
        }
        // a trapdoor on the ceiling is so thick that nobody could stand up in a panelled room two blocks high
        BlockState sheets = Blocks.SCULK_VEIN.defaultBlockState();
        for (Direction d : Direction.values()) {
            sheets = sheets.setValue(MultifaceBlock.getFaceProperty(d), CopycatPanelBlock.has(st, d));
        }
        return sheets;
    }

    /** The wall this panel is on when that's the only side it has, or null. */
    private static Direction onlyWall(BlockState st) {
        for (Direction d : Direction.Plane.HORIZONTAL) {
            if (CopycatPanelBlock.has(st, d)) {
                return CopycatPanelBlock.count(st) == 1 ? d : null;
            }
        }
        return null;
    }

    private static Map<BlockState, BlockState> hiddenPanels(Block block) {
        Map<BlockState, BlockState> out = new HashMap<>();
        for (BlockState st : block.getStateDefinition().getPossibleStates()) {
            Direction wall = onlyWall(st);
            // an open trapdoor is on the side it faces away from
            BlockState hidden = wall == null ? null : PolymerBlockResourceUtils.requestEmpty(switch (wall) {
                case NORTH -> BlockModelType.TRAPDOOR_SOUTH;
                case SOUTH -> BlockModelType.TRAPDOOR_NORTH;
                case WEST -> BlockModelType.TRAPDOOR_EAST;
                default -> BlockModelType.TRAPDOOR_WEST;
            });
            if (hidden != null) {
                out.put(st, hidden);
            }
        }
        return out;
    }

    /** How thick (in pixels) the stand-in is on this side, for players who can see it. */
    private static double panelThickness(BlockState st, Direction side) {
        BlockState shown = panel(st);
        return shown.is(Blocks.IRON_TRAPDOOR) ? 3.0 : shown.is(Blocks.PALE_MOSS_CARPET) && side == Direction.DOWN ? 1.0 : CopycatPanelBlock.T;
    }

    /** What this block looks like to this player. */
    public static BlockState standIn(BlockState state, net.minecraft.server.level.ServerPlayer player) {
        return PolymerBlockUtils.getPolymerBlockState(state, player.connection.getPacketContext());
    }

    /** Does this player see (and bump into) the vanilla stand-ins, not the real Solsmod blocks? */
    public static boolean seesStandIns(net.minecraft.server.level.ServerPlayer player) {
        return active && player.connection != null && !hasSolsmod(player.connection);
    }

    private static int intProp(BlockState st, String name, int def) {
        for (Property<?> p : st.getProperties()) {
            if (p.getName().equals(name) && st.getValue(p) instanceof Integer i) {
                return Math.max(1, Math.min(4, i));
            }
        }
        return def;
    }

    /**
     * Asks Polymer for a spare vanilla block state per model in the block's blockstate file (the resource pack then
     * draws our model on it). Same model + rotation share one state.
     */
    private static Map<BlockState, BlockState> requestAll(Block block, Identifier id, BlockModelType... types) {
        JsonObject variants = readJson("assets/" + id.getNamespace() + "/blockstates/" + id.getPath() + ".json").getAsJsonObject("variants");
        Map<BlockState, BlockState> out = new HashMap<>();
        Map<String, BlockState> byModel = new HashMap<>();
        for (BlockState st : block.getStateDefinition().getPossibleStates()) {
            JsonObject v = match(variants, st);
            if (v == null) {
                continue;
            }
            Identifier model = Identifier.parse(v.get("model").getAsString());
            int x = v.has("x") ? v.get("x").getAsInt() : 0;
            int y = v.has("y") ? v.get("y").getAsInt() : 0;
            String key = model + "/" + x + "/" + y;
            BlockState client = byModel.get(key);
            if (client == null) {
                for (BlockModelType type : types) {
                    if (PolymerBlockResourceUtils.getBlocksLeft(type) > 0) {
                        client = PolymerBlockResourceUtils.requestBlock(type, PolymerBlockModel.of(model, x, y));
                        if (client != null) {
                            break;
                        }
                    }
                }
                if (client == null) {
                    SolsMod.LOGGER.warn("[polymer] out of spare block states for {}", id);
                    continue;
                }
                byModel.put(key, client);
            }
            out.put(st, client);
        }
        return out;
    }

    private static JsonObject match(JsonObject variants, BlockState st) {
        for (Map.Entry<String, JsonElement> e : variants.entrySet()) {
            boolean ok = true;
            if (!e.getKey().isEmpty()) {
                for (String pair : e.getKey().split(",")) {
                    String[] kv = pair.split("=");
                    Property<?> p = st.getBlock().getStateDefinition().getProperty(kv[0]);
                    if (p == null || !valueName(st, p).equals(kv[1])) {
                        ok = false;
                        break;
                    }
                }
            }
            if (ok) {
                JsonElement v = e.getValue();
                return v.isJsonArray() ? v.getAsJsonArray().get(0).getAsJsonObject() : v.getAsJsonObject();
            }
        }
        return null;
    }

    private static <T extends Comparable<T>> String valueName(BlockState st, Property<T> p) {
        return p.getName(st.getValue(p));
    }

    /** Textured state for players with the pack, else the vanilla look-alike. */
    private record Shown(Map<BlockState, BlockState> textured, Function<BlockState, BlockState> fallback) implements eu.pb4.polymer.blocks.api.PolymerTexturedBlock {
        // (Textured: Polymer must not remap the spare note block / tripwire states we hand out back to plain ones)
        @Override
        public boolean canSyncRawToClient(PacketContext context) {
            return hasSolsmod(context);
        }

        @Override
        public boolean canSynchronizeToPolymerClient(PacketContext context) {
            return !hasSolsmod(context);
        }

        @Override
        public BlockState getPolymerBlockState(BlockState state, PacketContext context) {
            if (hasSolsmod(context)) {
                return state;
            }
            if (!this.textured.isEmpty() && context != null && PolymerResourcePackUtils.hasMainPack(context)) {
                BlockState t = this.textured.get(state);
                if (t != null) {
                    return t;
                }
            }
            return this.fallback.apply(state);
        }

        /**
         * Right after a block was sent to a player, alone or in its chunk. Copycat stairs with a material that has stairs
         * of its own become those in their world, without any display. Other copycats keep a stand-in under the display of
         * what they copy. With the resource pack it's invisible where it would show: under a trapdoor, and under stairs you
         * can look through. Otherwise it's the vanilla block that's closest in colour: it can flicker through, and it's all
         * you see from far away.
         */
        @Override
        public void onPolymerBlockSend(BlockState state, BlockPos.MutableBlockPos pos, net.minecraft.server.level.ServerPlayer player) {
            boolean isPanel = state.getBlock() instanceof CopycatPanelBlock;
            if (!isPanel && !(state.getBlock() instanceof CopycatStairsBlock) && !(state.getBlock() instanceof CopycatTrapdoorBlock)
                || hasSolsmod(player.connection)) {
                return;
            }
            var chunk = player.level().getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
            BlockState show = null;
            if (chunk != null && chunk.getBlockEntity(pos) instanceof CopycatTrapdoorBlockEntity be) {
                show = under(be.getCopied(), state, PolymerResourcePackUtils.hasMainPack(player.connection));
            } else if (isPanel && chunk != null && chunk.getBlockEntity(pos) instanceof CopycatPanelBlockEntity be) {
                show = carpet(state, be.getCopied(Direction.DOWN));
            }
            if (show != null) {
                player.connection.send(new net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket(pos.immutable(), show));
            }
        }
    }

    // ---------------------------------------------------------------- copycats

    /**
     * The block in the world of someone without Solsmod for copycat stairs or a copycat trapdoor that copies this (null for
     * nothing), or null when it has to stay the invisible one that players with the pack are sent first. (That one can't be
     * sent like this: Polymer takes it for the real block, and shows waxed copper or so.)
     */
    private static BlockState under(BlockState copied, BlockState copycat, boolean pack) {
        boolean stairs = copycat.getBlock() instanceof CopycatStairsBlock;
        BlockState look = Objects.requireNonNullElse(copied, EMPTY_COPYCAT);
        BlockState own = stairs ? stairsOf(look, copycat) : null;
        if (own != null) {
            return own;
        }
        return pack && hides(copied, copycat) ? null : closest(look, copycat);
    }

    /**
     * Is what's under this copycat invisible for players with the resource pack? Not under stairs you can't look through:
     * stairs hide the sides of the blocks around them, also when they're invisible themselves ({@link CopycatHolder#behind}).
     */
    private static boolean hides(BlockState copied, BlockState copycat) {
        return (!(copycat.getBlock() instanceof CopycatStairsBlock) || CopycatModels.seeThrough(copied))
            && CopycatModels.invisible(copycat) != null && CopycatModels.has(copied, copycat);
    }

    /** Under a floor panel you can look through: a plain carpet in its colour, as thin as the moss one. Null for all other panels. */
    private static BlockState carpet(BlockState panel, BlockState copied) {
        if (!CopycatModels.seeThrough(copied) || !CopycatPanelBlock.has(panel, Direction.DOWN) || CopycatPanelBlock.count(panel) != 1) {
            return null;
        } else if (copied.getBlock() instanceof net.minecraft.world.level.block.LeavesBlock) {
            return Blocks.MOSS_CARPET.defaultBlockState(); // by its colour on a map it would be black
        }
        return closest(CLOSEST_CARPET, copied, Blocks.PALE_MOSS_CARPET, b -> b instanceof CarpetBlock && !(b instanceof MossyCarpetBlock)).defaultBlockState();
    }

    /** Draws a copycat block as display entities of the block it copies, in the copycat's shape. */
    private static final class CopycatLook implements BlockWithElementHolder {
        @Override
        public ElementHolder createElementHolder(ServerLevel world, BlockPos pos, BlockState state) {
            return new CopycatHolder(world, pos.immutable());
        }

        @Override
        public boolean tickElementHolder(ServerLevel world, BlockPos pos, BlockState state) {
            return true;
        }
    }

    private static final class CopycatHolder extends ElementHolder implements PackLook {
        private final ServerLevel level;
        private final BlockPos pos;
        private Object last;

        // Solsmod players draw real copycats themselves
        @Override
        public boolean startWatching(net.minecraft.server.network.ServerGamePacketListenerImpl player) {
            return !hasSolsmod(player) && super.startWatching(player);
        }

        CopycatHolder(ServerLevel level, BlockPos pos) {
            // the holder is made while its chunk is still loading: never touch the world here (that deadlocks);
            // the displays are built on the first tick instead
            this.level = level;
            this.pos = pos;
        }

        @Override
        protected void onTick() {
            if (this.level.getChunkSource().getChunkNow(this.pos.getX() >> 4, this.pos.getZ() >> 4) == null) {
                return;
            }
            if ((this.last == null || this.level.getGameTime() % 4 == 0) && !Objects.equals(this.key(), this.last)) {
                this.rebuild();
            }
        }

        private Object key() {
            BlockState st = this.level.getBlockState(this.pos);
            List<Object> k = new ArrayList<>();
            k.add(st);
            if (this.level.getBlockEntity(this.pos) instanceof CopycatPanelBlockEntity be) {
                for (Direction d : Direction.values()) {
                    k.add(be.getCopied(d));
                }
            } else if (this.level.getBlockEntity(this.pos) instanceof CopycatTrapdoorBlockEntity be) {
                k.add(be.getCopied());
                if (st.getBlock() instanceof CopycatStairsBlock && hides(be.getCopied(), st)) {
                    k.add(this.behind(st));
                }
            }
            return k;
        }

        private void rebuild() {
            boolean first = this.last == null;
            this.last = this.key();
            for (var e : new ArrayList<>(this.getElements())) {
                this.removeElement(e);
            }
            BlockState st = this.level.getBlockState(this.pos);
            if (this.level.getBlockEntity(this.pos) instanceof CopycatPanelBlockEntity be) {
                for (Direction d : Direction.values()) {
                    if (st.hasProperty(CopycatPanelBlock.SIDE.get(d)) && CopycatPanelBlock.has(st, d)) {
                        BlockState copied = be.getCopied(d);
                        double thick = panelThickness(st, d);
                        if (thick == CopycatPanelBlock.T || !HIDDEN_PANELS.containsKey(st)) {
                            this.block(copied, sideBox(d, thick), 0.01);
                        } else {
                            // as thin as it really is, unless there's a visible trapdoor to cover
                            this.packBlock(copied, sideBox(d, CopycatPanelBlock.T), 0.01);
                            this.box(new PackDisplay(Objects.requireNonNullElse(copied, EMPTY_COPYCAT), false), sideBox(d, thick), 0.01);
                        }
                    }
                }
            } else if (this.level.getBlockEntity(this.pos) instanceof CopycatTrapdoorBlockEntity be) {
                if (!first) {
                    // when only the material changed, nothing sent the block that goes with it yet (Shown.onPolymerBlockSend)
                    this.level.getChunkSource().blockChanged(this.pos);
                }
                BlockState copied = be.getCopied();
                BlockState look = Objects.requireNonNullElse(copied, EMPTY_COPYCAT);
                boolean model = CopycatModels.has(copied, st);
                if (model) {
                    StandInLook.PackItem e = new StandInLook.PackItem(CopycatModels.item(copied, st, this.level, this.pos), true);
                    // an item display shows its model turned around
                    e.setLeftRotation(new org.joml.Quaternionf().rotationY((float) (Math.PI - CopycatModels.Shape.of(st).turns() * Math.PI / 2)));
                    e.setViewRange(3);
                    this.addElement(e);
                    if (hides(copied, st) && st.getBlock() instanceof CopycatStairsBlock) {
                        this.behind(st).forEach((side, block) -> this.packBlock(block,
                            new AABB(0, 0, 0, 1, 1, 1).move(side.getStepX(), side.getStepY(), side.getStepZ()), -0.002));
                    }
                }
                if (!(st.getBlock() instanceof CopycatStairsBlock) || stairsOf(look, st) == null) {
                    for (AABB b : st.getShape(this.level, this.pos).toAabbs()) {
                        this.box(model ? new PackDisplay(look, false) : new BlockDisplayElement(look), b, 0.015);
                    }
                }
            }
        }

        /**
         * The blocks around invisible stairs whose side the game doesn't draw because of them. You'd look into the ground
         * through glass stairs, so those get a display of themselves, a tiny bit smaller: only the missing side of it shows.
         */
        private Map<Direction, BlockState> behind(BlockState st) {
            Map<Direction, BlockState> out = new java.util.EnumMap<>(Direction.class);
            BlockState stairs = CopycatModels.invisible(st);
            for (Direction d : Direction.values()) {
                BlockPos at = this.pos.relative(d);
                var chunk = this.level.getChunkSource().getChunkNow(at.getX() >> 4, at.getZ() >> 4);
                BlockState next = chunk == null ? Blocks.AIR.defaultBlockState() : chunk.getBlockState(at);
                if (next.getRenderShape() == net.minecraft.world.level.block.RenderShape.MODEL && next.canOcclude()
                    && !Block.shouldRenderFace(next, stairs, d.getOpposite())) {
                    out.put(d, next);
                }
            }
            return out;
        }

        /** One display of a block, stretched to fill box (block-local 0..1), grown a tiny bit to cover the base. */
        private void box(BlockDisplayElement e, AABB b, double grow) {
            b = b.inflate(grow);
            this.stretch(e, b, new Vector3f((float) (b.minX - 0.5), (float) (b.minY - 0.5), (float) (b.minZ - 0.5)));
        }

        /** Like box, for everyone. */
        private void block(BlockState copied, AABB b, double grow) {
            if (CopycatModels.cube(copied, this.level, this.pos) == null) {
                this.box(new BlockDisplayElement(copied), b, grow);
            } else {
                this.box(new PackDisplay(Objects.requireNonNullElse(copied, EMPTY_COPYCAT), false), b, grow);
                this.packBlock(copied, b, grow);
            }
        }

        /** Like box, for players with the resource pack, which has a few blocks that a block display can't show right. */
        private void packBlock(BlockState copied, AABB b, double grow) {
            ItemStack cube = CopycatModels.cube(copied, this.level, this.pos);
            if (cube == null) {
                this.box(new PackDisplay(copied, true), b, grow);
                return;
            }
            StandInLook.PackItem e = new StandInLook.PackItem(cube, true);
            // an item display starts in its middle, and shows its model turned around
            e.setRightRotation(new org.joml.Quaternionf().rotationY((float) Math.PI));
            this.stretch(e, b.inflate(grow), b.getCenter().subtract(0.5, 0.5, 0.5).toVector3f());
        }

        private void stretch(eu.pb4.polymer.virtualentity.api.elements.DisplayElement e, AABB b, Vector3f start) {
            e.setTranslation(start);
            e.setViewRange(3); // 192 blocks: at the normal 64 the displays disappeared and left only the stand-in
            e.setScale(new Vector3f((float) b.getXsize(), (float) b.getYsize(), (float) b.getZsize()));
            this.addElement(e);
        }

        private static AABB sideBox(Direction d, double pixels) {
            double t = pixels / 16.0;
            return switch (d) {
                case DOWN -> new AABB(0, 0, 0, 1, t, 1);
                case UP -> new AABB(0, 1 - t, 0, 1, 1, 1);
                case NORTH -> new AABB(0, 0, 0, 1, 1, t);
                case SOUTH -> new AABB(0, 0, 1 - t, 1, 1, 1);
                case WEST -> new AABB(0, 0, 0, t, 1, 1);
                case EAST -> new AABB(1 - t, 0, 0, 1, 1, 1);
            };
        }
    }

    /** Displays that differ with and without the resource pack: shown again to whoever gets it while playing. */
    interface PackLook {
    }

    /** Polymer sends someone who gets the pack while playing the blocks again, but not the displays they already have. */
    private static void showAgainWithPack() {
        eu.pb4.polymer.common.api.PolymerCommonUtils.ON_RESOURCE_PACK_STATUS_CHANGE.register((handler, pack, had, has) -> {
            if (had == has || !(handler instanceof net.minecraft.server.network.ServerGamePacketListenerImpl game)) {
                return;
            }
            game.player.level().getServer().execute(() -> {
                for (ElementHolder h : List.copyOf(((eu.pb4.polymer.virtualentity.impl.HolderHolder) game).polymer$getHolders())) {
                    if (h instanceof PackLook && h.stopWatching(game)) {
                        h.startWatching(game);
                    }
                }
            });
        });
    }

    /** A display only for players with the resource pack, or only for those without. */
    static final class PackDisplay extends BlockDisplayElement {
        private final boolean pack;

        PackDisplay(BlockState show, boolean pack) {
            super(show);
            this.pack = pack;
        }

        @Override
        public void startWatching(net.minecraft.server.level.ServerPlayer player,
            java.util.function.Consumer<net.minecraft.network.protocol.Packet<net.minecraft.network.protocol.game.ClientGamePacketListener>> packets) {
            if (PolymerResourcePackUtils.hasMainPack(player.connection) == this.pack) {
                super.startWatching(player, packets);
            }
        }
    }

    /** What a copycat that doesn't copy anything yet looks like: about the colour of the real one, and it has its own stairs. */
    private static final BlockState EMPTY_COPYCAT = Blocks.POLISHED_DEEPSLATE.defaultBlockState();

    private static final Map<Block, Block> CLOSEST_STAIRS = new java.util.concurrent.ConcurrentHashMap<>();
    private static final Map<Block, Block> CLOSEST_TRAPDOOR = new java.util.concurrent.ConcurrentHashMap<>();
    private static final Map<Block, Block> CLOSEST_CARPET = new java.util.concurrent.ConcurrentHashMap<>();

    /** The vanilla stairs or trapdoor (whichever the copycat is) that's closest in colour to this block, in the copycat's shape. */
    private static BlockState closest(BlockState look, BlockState copycat) {
        // iron trapdoors can't be opened by hand, copycats can
        return (copycat.getBlock() instanceof CopycatStairsBlock
            ? closest(CLOSEST_STAIRS, look, Blocks.POLISHED_DEEPSLATE_STAIRS, b -> b instanceof StairBlock)
            : closest(CLOSEST_TRAPDOOR, look, Blocks.DARK_OAK_TRAPDOOR, b -> b instanceof TrapDoorBlock && b != Blocks.IRON_TRAPDOOR)).withPropertiesOf(copycat);
    }

    /** The vanilla block of this kind that's closest in colour to look. */
    private static Block closest(Map<Block, Block> known, BlockState look, Block otherwise, java.util.function.Predicate<Block> kind) {
        return known.computeIfAbsent(look.getBlock(), block -> {
            // glass has no colour: a light one shows least through it
            int want = block.defaultMapColor() == net.minecraft.world.level.material.MapColor.NONE ? 0xFFFFFF : block.defaultMapColor().col;
            Block best = otherwise;
            int bestOff = Integer.MAX_VALUE;
            for (Block b : BuiltInRegistries.BLOCK) {
                if (!BuiltInRegistries.BLOCK.getKey(b).getNamespace().equals("minecraft") || !kind.test(b)) {
                    continue;
                }
                int has = b.defaultMapColor().col;
                int r = (want >> 16 & 255) - (has >> 16 & 255);
                int g = (want >> 8 & 255) - (has >> 8 & 255);
                int bl = (want & 255) - (has & 255);
                int off = r * r + g * g + bl * bl;
                if (off < bestOff) {
                    bestOff = off;
                    best = b;
                }
            }
            return best;
        });
    }

    /** The vanilla stairs made of the copied block (stone_bricks -> stone_brick_stairs), if there is one. */
    static BlockState stairsOf(BlockState copied, BlockState shape) {
        if (copied.is(Blocks.BAMBOO_BLOCK)) {
            return null; // bamboo stairs are made of bamboo planks, which look different
        }
        String p = BuiltInRegistries.BLOCK.getKey(copied.getBlock()).getPath();
        for (String c : List.of(p + "_stairs", p.replace("_block", "") + "_stairs", p.replaceAll("s$", "") + "_stairs", p.replace("_planks", "") + "_stairs",
            p.replace("_bricks", "_brick") + "_stairs", p.replace("_tiles", "_tile") + "_stairs")) {
            Identifier id = Identifier.withDefaultNamespace(c);
            if (BuiltInRegistries.BLOCK.containsKey(id)) {
                Block b = BuiltInRegistries.BLOCK.getValue(id);
                return b.withPropertiesOf(shape);
            }
        }
        return null;
    }

    // ---------------------------------------------------------------- items

    private static Item standInItem(Item item, Identifier id) {
        String path = id.getPath();
        if (path.startsWith("immovable_")) {
            return BuiltInRegistries.ITEM.getValue(Identifier.withDefaultNamespace(path.substring("immovable_".length())));
        }
        if (path.equals("copycat_panel")) {
            return Items.IRON_TRAPDOOR; // the panel itself looks like one too, and the game doesn't try to open it by hand
        }
        if (item instanceof BlockItem bi && BuiltInRegistries.BLOCK.getKey(bi.getBlock()) != null) {
            BlockState shown = PolymerBlockUtils.getPolymerBlockState(bi.getBlock().defaultBlockState(), null);
            Item vanilla = shown.getBlock().asItem();
            if (vanilla != Items.AIR && !ours(BuiltInRegistries.ITEM.getKey(vanilla))) {
                return vanilla;
            }
        }
        return switch (path) {
            case "fake_tnt" -> Items.TNT;
            case "kill_stick" -> Items.PAPER; // never a stick, even to client mods; drawn as one below
            default -> Items.PAPER;
        };
    }

    /** Without the pack: icons you can tell apart, for the blocks whose picture is drawn on them in the world. The item itself is the block they place. */
    private static final Map<String, Identifier> ICONS = Map.of(
        "event_detector", Identifier.withDefaultNamespace("target"),
        "wireless_redstone_block", Identifier.withDefaultNamespace("redstone_lamp"),
        "pearl_drop", Identifier.withDefaultNamespace("lodestone")
    );

    /** A Solsmod item as a vanilla item: our icon + name with the pack, the look-alike + English name without. */
    private record StandInItem(Item vanilla, Identifier id) implements PolymerItem {
        @Override
        public boolean canSyncRawToClient(PacketContext context) {
            return hasSolsmod(context);
        }

        @Override
        public boolean canSynchronizeToPolymerClient(PacketContext context) {
            return !hasSolsmod(context);
        }

        @Override
        public Item getPolymerItem(ItemStack stack, PacketContext context) {
            return hasSolsmod(context) ? stack.getItem() : this.vanilla;
        }

        // Solsmod players get the real stack, untouched (no stand-in data, so nothing shows up twice)
        @Override
        public ItemStack getPolymerItemStack(ItemStack stack, net.minecraft.world.item.TooltipFlag flag, PacketContext context, HolderLookup.Provider lookup) {
            return hasSolsmod(context) ? stack.copy() : PolymerItem.super.getPolymerItemStack(stack, flag, context, lookup);
        }

        @Override
        public Identifier getPolymerItemModel(ItemStack stack, PacketContext context, HolderLookup.Provider lookup) {
            if (stack.getItem() == SolsMod.KILL_STICK) {
                return Identifier.withDefaultNamespace("stick"); // the vanilla stick picture, with or without the pack
            }
            return PolymerResourcePackUtils.hasMainPack(context) ? stack.get(DataComponents.ITEM_MODEL) : ICONS.get(this.id.getPath());
        }
    }

    /** One of our names, in English for a game that doesn't know it (no Solsmod and no resource pack, or an older Solsmod). */
    public static Component named(String key) {
        return Component.translatableWithFallback(key, ENGLISH.get(key));
    }

    // ---------------------------------------------------------------- setup helpers

    /** Turns on Polymer's resource pack auto-hosting (through the Minecraft port) unless the owner configured it. */
    private static void enableAutoHost() {
        try {
            Path cfg = FabricLoader.getInstance().getConfigDir().resolve("polymer").resolve("auto-host.json");
            if (!Files.exists(cfg)) {
                Files.createDirectories(cfg.getParent());
                Files.writeString(cfg, "{\n  \"enabled\": true,\n  \"require\": false\n}\n");
            }
        } catch (Exception e) {
            SolsMod.LOGGER.warn("[polymer] couldn't write auto-host config: {}", e.toString());
        }
    }

    private static void loadEnglish() {
        for (String ns : NAMESPACES) {
            JsonElement j = readJsonOrNull("assets/" + ns + "/lang/en_us.json");
            if (j != null && j.isJsonObject()) {
                for (Map.Entry<String, JsonElement> e : j.getAsJsonObject().entrySet()) {
                    if (e.getValue().isJsonPrimitive()) {
                        ENGLISH.put(e.getKey(), e.getValue().getAsString());
                    }
                }
            }
        }
    }

    private static JsonObject readJson(String path) {
        JsonElement j = readJsonOrNull(path);
        if (j == null) {
            throw new IllegalStateException("missing " + path);
        }
        return j.getAsJsonObject();
    }

    private static JsonElement readJsonOrNull(String path) {
        try (InputStream in = SolsPolymer.class.getClassLoader().getResourceAsStream(path)) {
            return in == null ? null : JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8));
        } catch (Exception e) {
            return null;
        }
    }

    private SolsPolymer() {
    }
}
