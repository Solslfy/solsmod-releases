package dev.stone.solsmod.servertest;

import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.builder.ArgumentBuilder;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import dev.stone.solsmod.pearl.SpawnMap;
import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.net.InetSocketAddress;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import net.minecraft.commands.CommandBuildContext;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.Connection;
import net.minecraft.network.DisconnectionDetails;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.HashedStack;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ClientboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.ClientboundDisconnectPacket;
import net.minecraft.network.protocol.common.ClientboundKeepAlivePacket;
import net.minecraft.network.protocol.common.ClientboundPingPacket;
import net.minecraft.network.protocol.common.ClientboundResourcePackPushPacket;
import net.minecraft.network.protocol.common.ClientboundShowDialogPacket;
import net.minecraft.network.protocol.common.ServerboundCustomClickActionPacket;
import net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.ServerboundKeepAlivePacket;
import net.minecraft.network.protocol.common.ServerboundPongPacket;
import net.minecraft.network.protocol.common.ServerboundResourcePackPacket;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.configuration.ClientConfigurationPacketListener;
import net.minecraft.network.protocol.configuration.ClientboundFinishConfigurationPacket;
import net.minecraft.network.protocol.configuration.ClientboundSelectKnownPacks;
import net.minecraft.network.protocol.configuration.ConfigurationProtocols;
import net.minecraft.network.protocol.configuration.ServerboundFinishConfigurationPacket;
import net.minecraft.network.protocol.configuration.ServerboundSelectKnownPacks;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundBlockUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import net.minecraft.network.protocol.game.ClientboundChunkBatchFinishedPacket;
import net.minecraft.network.protocol.game.ClientboundCommandsPacket;
import net.minecraft.network.protocol.game.ClientboundContainerClosePacket;
import net.minecraft.network.protocol.game.ClientboundContainerSetContentPacket;
import net.minecraft.network.protocol.game.ClientboundContainerSetSlotPacket;
import net.minecraft.network.protocol.game.ClientboundDisguisedChatPacket;
import net.minecraft.network.protocol.game.ClientboundGameEventPacket;
import net.minecraft.network.protocol.game.ClientboundLevelChunkPacketData;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket;
import net.minecraft.network.protocol.game.ClientboundLoginPacket;
import net.minecraft.network.protocol.game.ClientboundOpenScreenPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerChatPacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoRemovePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerPositionPacket;
import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket;
import net.minecraft.network.protocol.game.ClientboundRespawnPacket;
import net.minecraft.network.protocol.game.ClientboundSectionBlocksUpdatePacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.network.protocol.game.ClientboundSetHeldSlotPacket;
import net.minecraft.network.protocol.game.ClientboundBlockEventPacket;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.network.protocol.game.ClientboundTrackedWaypointPacket;
import net.minecraft.network.protocol.game.ServerboundChatPacket;
import net.minecraft.network.protocol.game.ClientboundSetPlayerInventoryPacket;
import net.minecraft.network.protocol.game.ClientboundSystemChatPacket;
import net.minecraft.network.protocol.game.GameProtocols;
import net.minecraft.network.protocol.game.ServerboundAcceptTeleportationPacket;
import net.minecraft.network.protocol.game.ServerboundAttackPacket;
import net.minecraft.network.protocol.game.ServerboundChatCommandPacket;
import net.minecraft.network.protocol.game.ServerboundChunkBatchReceivedPacket;
import net.minecraft.network.protocol.game.ServerboundClientCommandPacket;
import net.minecraft.network.protocol.game.ServerboundClientTickEndPacket;
import net.minecraft.network.protocol.game.ServerboundContainerClickPacket;
import net.minecraft.network.protocol.game.ServerboundInteractPacket;
import net.minecraft.network.protocol.game.ServerboundMovePlayerPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerActionPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerInputPacket;
import net.minecraft.network.protocol.game.ServerboundPlayerLoadedPacket;
import net.minecraft.network.protocol.game.ServerboundSetCarriedItemPacket;
import net.minecraft.network.protocol.game.ServerboundSetCreativeModeSlotPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemOnPacket;
import net.minecraft.network.protocol.game.ServerboundUseItemPacket;
import net.minecraft.network.protocol.login.ClientLoginPacketListener;
import net.minecraft.network.protocol.login.ClientboundCustomQueryPacket;
import net.minecraft.network.protocol.login.ClientboundLoginCompressionPacket;
import net.minecraft.network.protocol.login.ClientboundLoginDisconnectPacket;
import net.minecraft.network.protocol.login.ClientboundLoginFinishedPacket;
import net.minecraft.network.protocol.login.ServerboundCustomQueryAnswerPacket;
import net.minecraft.network.protocol.login.ServerboundHelloPacket;
import net.minecraft.network.protocol.login.ServerboundLoginAcknowledgedPacket;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.dialog.Dialog;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.network.EventLoopGroupHolder;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.PositionMoveRotation;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainerFactory;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Quaternionfc;
import org.joml.Vector3f;
import org.joml.Vector3fc;

/**
 * A vanilla player without the game around it, connected over TCP, so everything goes through the real encoder (and
 * Polymer). It only knows what the server told it: its own hotbar, selected slot and the entities it can see.
 * Actions do what the real client does with that, so a client and server that disagree show up as a failing test.
 */
public final class TestClient {
    /** The numbers a display entity's translation, scale and view range are sent under. */
    private static final int DISPLAY_MOVE = 11;
    private static final int DISPLAY_SCALE = 12;
    private static final int DISPLAY_TURN = 13;
    private static final int DISPLAY_BILLBOARD = 15;
    private static final int DISPLAY_VIEW_RANGE = 17;
    private static final int DISPLAY_GLOW_COLOR = 22;
    private static final int DISPLAY_TEXT = 23;
    /** Where the hotbar starts in the player's own inventory screen. */
    private static final int HOTBAR = 36;

    public final String name;
    private final Connection conn;
    private final ItemStack[] hotbar = new ItemStack[9];
    private final Set<Integer> itemEntities = new HashSet<>();
    private final Map<Integer, ItemStack> droppedItems = new HashMap<>();
    private final Map<Long, List<Integer>> mapTiles = new HashMap<>();
    private final Map<Integer, String> entities = new HashMap<>();
    private final Map<Integer, Byte> flags = new HashMap<>();
    private final Map<BlockPos, BlockState> changedBlocks = new HashMap<>();
    /** The chunks as they came, and what changed in them since. */
    private final Map<ChunkPos, ClientboundLevelChunkPacketData> chunks = new HashMap<>();
    private final Map<BlockPos, BlockState> changedSince = new HashMap<>();
    private final Map<Integer, BlockDisplay> blockDisplays = new HashMap<>();
    private final Map<Integer, ItemDisplay> itemDisplays = new HashMap<>();
    /** Where each display is, the ones that glow with their colour, and what the text ones say. */
    private final Map<Integer, BlockPos> displayAt = new HashMap<>();
    private final Map<Integer, Integer> glowColors = new HashMap<>();
    private final Map<Integer, String> displayTexts = new HashMap<>();
    private final Map<Integer, TextLook> textLooks = new HashMap<>();
    /** How fast each pearl in view flew when the server last said so: the client flies it on from there by itself. */
    private final Map<Integer, Vec3> pearls = new HashMap<>();
    private int pearlsSeen;
    private double pearlTurn;
    private int slot;
    /** The slot the server was last told about: like the real client, it's only told again when this changes. */
    private int sentSlot;
    /**
     * Between a respawn (or world change) and being told the slot again. A real client only sometimes ticks in between
     * and then tells the server its slot, which hides a wrong one, so this client never does.
     */
    private boolean waitingForSlot;
    private int stateId;
    private int sequence;
    private volatile boolean creative;
    private volatile boolean inGame;
    /** Where the server last put this player. */
    private volatile PositionMoveRotation at = new PositionMoveRotation(Vec3.ZERO, Vec3.ZERO, 0.0F, 0.0F);
    private long saidWhere = Long.MAX_VALUE / 2;
    /** How often the server put this player somewhere: once more for every move it didn't allow. */
    private volatile int putBack;
    private final boolean takesPack;
    /** Every time the server asked them to use its resource pack. */
    public final List<ClientboundResourcePackPushPacket> packQuestions = new CopyOnWriteArrayList<>();
    private volatile String disconnected;
    /** What the server said when it ended the connection. */
    private volatile Component kicked;
    private volatile int menu;
    private volatile int menuState;
    private volatile net.minecraft.world.item.trading.MerchantOffers offers;
    private final Map<Integer, ItemStack> menuItems = new java.util.concurrent.ConcurrentHashMap<>();
    private final List<Component> chat = new CopyOnWriteArrayList<>();
    private volatile Dialog dialog;
    /** The name each player is listed under (above their head too). */
    private final Map<UUID, String> listed = new java.util.concurrent.ConcurrentHashMap<>();
    /** The commands the server says this player can use: what the game suggests. */
    private volatile Set<String> commands = Set.of();
    private final MinecraftServer server;
    private final Map<UUID, String> tab = new ConcurrentHashMap<>();
    private final Set<UUID> onLocatorBar = ConcurrentHashMap.newKeySet();
    private final List<Vec3> sounds = new CopyOnWriteArrayList<>();
    private final List<Vec3> particles = new CopyOnWriteArrayList<>();
    private final Set<BlockPos> opened = ConcurrentHashMap.newKeySet();
    private volatile String dimension = "";
    private int ownId = -1;
    private final Map<Integer, List<Integer>> passengers = new HashMap<>();
    private final List<String> overlays = new CopyOnWriteArrayList<>();
    /** How many packets of each kind they were sent, and how many bytes the ones about entities have. */
    public final Map<String, Integer> packets = new ConcurrentHashMap<>();

    public TestClient(MinecraftServer server, String name, boolean takesPack) {
        this.server = server;
        this.name = name;
        this.takesPack = takesPack;
        Arrays.fill(this.hotbar, ItemStack.EMPTY);
        int port = server.getPort();
        var buffers = RegistryFriendlyByteBuf.decorator(server.registryAccess());
        this.conn = Connection.connectToServer(new InetSocketAddress("127.0.0.1", port), EventLoopGroupHolder.remote(false), null);
        readToTheEnd(this.conn);

        ClientGamePacketListener game = listener(ClientGamePacketListener.class, this::onGame);
        ClientConfigurationPacketListener config = listener(ClientConfigurationPacketListener.class, packet -> {
            switch (packet) {
                case ClientboundSelectKnownPacks k -> this.conn.send(new ServerboundSelectKnownPacks(k.knownPacks()));
                case ClientboundFinishConfigurationPacket f -> {
                    this.conn.setupInboundProtocol(GameProtocols.CLIENTBOUND_TEMPLATE.bind(buffers), game);
                    this.conn.send(ServerboundFinishConfigurationPacket.INSTANCE);
                    this.conn.setupOutboundProtocol(GameProtocols.SERVERBOUND_TEMPLATE.bind(buffers, () -> this.creative));
                }
                default -> onCommon(packet);
            }
        });
        ClientLoginPacketListener login = listener(ClientLoginPacketListener.class, packet -> {
            switch (packet) {
                case ClientboundLoginCompressionPacket c -> this.conn.setupCompression(c.getCompressionThreshold(), false);
                case ClientboundLoginDisconnectPacket d -> kicked(d.reason());
                case ClientboundCustomQueryPacket q -> this.conn.send(new ServerboundCustomQueryAnswerPacket(q.transactionId(), null));
                case ClientboundLoginFinishedPacket f -> {
                    this.conn.setupInboundProtocol(ConfigurationProtocols.CLIENTBOUND, config);
                    this.conn.send(ServerboundLoginAcknowledgedPacket.INSTANCE);
                    this.conn.setupOutboundProtocol(ConfigurationProtocols.SERVERBOUND);
                }
                default -> {
                }
            }
        });
        this.conn.initiateServerboundPlayConnection("127.0.0.1", port, login);
        this.conn.send(new ServerboundHelloPacket(name, uuid()));
    }

    public UUID uuid() {
        return UUIDUtil.createOfflinePlayerUUID(this.name);
    }

    public boolean inGame() {
        return this.inGame && this.disconnected == null;
    }

    /** Why the server (or an error) ended the connection, or null while it's up. */
    public String disconnected() {
        return this.disconnected;
    }

    // what the player sees

    public synchronized int slot() {
        return this.slot;
    }

    public synchronized ItemStack held() {
        return this.hotbar[this.slot].copy();
    }

    /** How many of this item lie on the ground in view. */
    public synchronized int seesDropped(ItemStack like) {
        return this.droppedItems.values().stream().filter(s -> ItemStack.isSameItem(s, like)).mapToInt(ItemStack::getCount).sum();
    }

    /** The colours the server sent for this tile of the spawn map since it was last asked for, or null. */
    public synchronized List<Integer> mapTile(int x0, int z0) {
        return this.mapTiles.get(SpawnMap.pack(x0, z0));
    }

    /** How many entities of this type (like "mannequin") are in view. */
    public synchronized int sees(String type) {
        return (int)this.entities.values().stream().filter(type::equals).count();
    }

    /** How many pearls came into view so far. */
    public synchronized int pearlsSeen() {
        return this.pearlsSeen;
    }

    /** The most (in blocks a tick) a pearl's speed changed in mid-air from how it was flying: they swerve on the screen. */
    public synchronized double pearlTurn() {
        return this.pearlTurn;
    }

    /**
     * Is this entity sneaking to this player? A name tag of a sneaking one is hidden behind blocks, any other name shows
     * through walls and floors.
     */
    public synchronized boolean seesSneaking(int entity) {
        return (this.flags.getOrDefault(entity, (byte)0) & 2) != 0;
    }

    private void changed(BlockPos pos, BlockState state) {
        this.changedBlocks.put(pos.immutable(), state);
        this.changedSince.put(pos.immutable(), state);
    }

    /** What a block that changed while the player was near it looks like to them, or null if they weren't told of any change. */
    public synchronized BlockState block(BlockPos pos) {
        return this.changedBlocks.get(pos);
    }

    /** What this block looks like to them, also when it came with its chunk. Null when they don't have the chunk. */
    public synchronized BlockState blockInWorld(BlockPos pos, ServerLevel level) {
        BlockState changed = this.changedSince.get(pos);
        ClientboundLevelChunkPacketData chunk = this.chunks.get(ChunkPos.containing(pos));
        if (changed != null || chunk == null) {
            return changed;
        }
        FriendlyByteBuf in = chunk.getReadBuffer();
        LevelChunkSection section = new LevelChunkSection(PalettedContainerFactory.create(level.registryAccess()));
        for (int i = level.getSectionIndex(pos.getY()); i >= 0; i--) {
            section.read(in);
        }
        return section.getBlockState(pos.getX() & 15, pos.getY() & 15, pos.getZ() & 15);
    }

    /** A block display in view: where it is, the block it shows and how that block is moved, stretched and turned. */
    public record BlockDisplay(Vec3 pos, BlockState block, Vector3fc move, Vector3fc scale, float viewRange, Quaternionfc turn) {
        private BlockDisplay with(SynchedEntityData.DataValue<?> v) {
            if (v.value() instanceof BlockState s) {
                return new BlockDisplay(this.pos, s, this.move, this.scale, this.viewRange, this.turn);
            } else if (v.id() == DISPLAY_MOVE) {
                return new BlockDisplay(this.pos, this.block, (Vector3fc)v.value(), this.scale, this.viewRange, this.turn);
            } else if (v.id() == DISPLAY_SCALE) {
                return new BlockDisplay(this.pos, this.block, this.move, (Vector3fc)v.value(), this.viewRange, this.turn);
            } else if (v.id() == DISPLAY_VIEW_RANGE) {
                return new BlockDisplay(this.pos, this.block, this.move, this.scale, (Float)v.value(), this.turn);
            } else if (v.id() == DISPLAY_TURN) {
                return new BlockDisplay(this.pos, this.block, this.move, this.scale, this.viewRange, (Quaternionfc)v.value());
            }
            return this;
        }
    }

    /** An item display in view: where it is, the item it shows and how that is stretched and turned. */
    public record ItemDisplay(Vec3 pos, ItemStack item, Vector3fc scale, float viewRange, Quaternionfc turn) {
        private ItemDisplay with(SynchedEntityData.DataValue<?> v) {
            if (v.value() instanceof ItemStack s) {
                return new ItemDisplay(this.pos, s.copy(), this.scale, this.viewRange, this.turn);
            } else if (v.id() == DISPLAY_SCALE) {
                return new ItemDisplay(this.pos, this.item, (Vector3fc)v.value(), this.viewRange, this.turn);
            } else if (v.value() instanceof Float f && v.id() == DISPLAY_VIEW_RANGE) {
                return new ItemDisplay(this.pos, this.item, this.scale, f, this.turn);
            }
            return v.id() == DISPLAY_TURN ? new ItemDisplay(this.pos, this.item, this.scale, this.viewRange, (Quaternionfc)v.value()) : this;
        }
    }

    /** The item displays closer than a block to this one's middle: they're in front of its sides. */
    public synchronized List<ItemDisplay> itemDisplays(BlockPos pos) {
        return this.itemDisplays.values().stream().filter(d -> d.pos().distanceTo(Vec3.atCenterOf(pos)) < 1).toList();
    }

    /** The same for block displays. */
    public synchronized List<BlockDisplay> displaysAround(BlockPos pos) {
        return this.blockDisplays.values().stream().filter(d -> d.pos().distanceTo(Vec3.atCenterOf(pos)) < 1).toList();
    }

    /** The block displays in this block. */
    public synchronized List<BlockDisplay> displays(BlockPos pos) {
        return this.blockDisplays.values().stream().filter(d -> BlockPos.containing(d.pos()).equals(pos)).toList();
    }

    /** The blocks a glowing block display is around, and its colour. */
    public synchronized Map<BlockPos, Integer> glows() {
        Map<BlockPos, Integer> out = new HashMap<>();
        this.glowColors.forEach((id, color) -> {
            if (this.blockDisplays.containsKey(id) && (this.flags.getOrDefault(id, (byte)0) & 64) != 0) {
                out.put(this.displayAt.get(id), color);
            }
        });
        return out;
    }

    /** The entity that glows around this block, or -1. */
    public synchronized int glow(BlockPos pos) {
        return this.glowColors.keySet().stream().filter(id -> pos.equals(this.displayAt.get(id))).findFirst().orElse(-1);
    }

    /** What the text displays above blocks say. */
    public synchronized Map<BlockPos, String> texts() {
        Map<BlockPos, String> out = new HashMap<>();
        this.displayTexts.forEach((id, text) -> out.put(this.displayAt.get(id).below(), text));
        return out;
    }

    /** The messages the server put in the chat, oldest first. */
    public List<Component> chat() {
        return this.chat;
    }

    /** The window (dialog) the server opened last, or null. */
    public Dialog dialog() {
        return this.dialog;
    }

    // what the player does

    /** Clicks a button of a window or in chat that tells the server something. */
    public void click(ClickEvent.Custom event) {
        this.dialog = null; // it closes by itself
        this.conn.send(new ServerboundCustomClickActionPacket(event.id(), event.payload()));
    }

    /** Asks for a tile of the spawn map, with either of its packets. */
    public synchronized void askMapTile(int x0, int z0, CustomPacketPayload ask) {
        this.mapTiles.remove(SpawnMap.pack(x0, z0));
        this.conn.send(new ServerboundCustomPayloadPacket(ask));
    }

    /** Sends one of Solsmod's own packets, like a client with the mod (or a changed one) would. */
    public void send(CustomPacketPayload payload) {
        this.conn.send(new ServerboundCustomPayloadPacket(payload));
    }

    public synchronized void selectSlot(int slot) {
        this.slot = slot;
        sendSlot();
    }

    /** Q (or ctrl+Q for the whole stack): the client takes the item out of the hand itself, the server isn't told which. */
    public synchronized ItemStack pressDrop(boolean all) {
        ItemStack held = this.hotbar[this.slot];
        ItemStack dropped = held.split(all ? held.getCount() : 1);
        this.conn.send(new ServerboundPlayerActionPacket(
            all ? ServerboundPlayerActionPacket.Action.DROP_ALL_ITEMS : ServerboundPlayerActionPacket.Action.DROP_ITEM, BlockPos.ZERO, Direction.DOWN));
        return dropped;
    }

    /** Q over the held item in the open inventory. */
    public synchronized ItemStack dropFromInventory() {
        ItemStack dropped = this.hotbar[this.slot].split(1);
        this.conn.send(new ServerboundContainerClickPacket(0, this.stateId, (short)(HOTBAR + this.slot), (byte)0, ContainerInput.THROW,
            new Int2ObjectOpenHashMap<>(), HashedStack.EMPTY));
        return dropped;
    }

    /** Dragging the held item out of the creative inventory. */
    public synchronized ItemStack tossFromCreative() {
        ItemStack dropped = this.hotbar[this.slot];
        this.hotbar[this.slot] = ItemStack.EMPTY;
        this.conn.send(new ServerboundSetCreativeModeSlotPacket(HOTBAR + this.slot, ItemStack.EMPTY));
        this.conn.send(new ServerboundSetCreativeModeSlotPacket(-1, dropped));
        return dropped.copy();
    }

    /** The big dust dots they were sent: what a planet's shield is drawn with. */
    public final java.util.Queue<ClientboundLevelParticlesPacket> domeDots = new java.util.concurrent.ConcurrentLinkedQueue<>();

    /** Did a message with this in it show up in their chat? */
    public boolean wasTold(String part) {
        return this.chat.stream().anyMatch(m -> m.getString().contains(part));
    }

    /** The name this player sees another player (or themselves) under. */
    public String nameOf(TestClient who) {
        return this.listed.get(who.uuid());
    }

    /** Is this command suggested to them? */
    public boolean knowsCommand(String command) {
        return this.commands.contains(command);
    }

    /** What the tab list says for this player, or null when they're not in it. */
    public String tab(UUID player) {
        return this.tab.get(player);
    }

    public boolean seesOnLocatorBar(UUID player) {
        return this.onLocatorBar.contains(player);
    }

    /** Where the sounds they heard came from. */
    public List<Vec3> sounds() {
        return this.sounds;
    }

    /** Where they saw particles. */
    public List<Vec3> particles() {
        return this.particles;
    }

    /** Did they see this chest (or another block that moves) open or close? */
    public boolean sawMove(BlockPos pos) {
        return this.opened.contains(pos);
    }

    /** Types something in chat. */
    public void say(String text) {
        this.conn.send(new ServerboundChatPacket(text, java.time.Instant.now(), 0L, null,
            new net.minecraft.network.chat.LastSeenMessages.Update(0, new java.util.BitSet(20), (byte)0)));
    }

    /** Types a command (without the slash). */
    public void command(String command) {
        this.conn.send(new ServerboundChatCommandPacket(command));
    }

    /**
     * Right-clicks the top of a block with the held item. Solsmod's blocks look like plain ones to a vanilla player, so
     * the game thinks a held block got placed and takes one away until the server says otherwise.
     */
    public synchronized void useOn(BlockPos pos, boolean placesBlock) {
        if (placesBlock && !this.creative) {
            this.hotbar[this.slot].shrink(1);
        }
        this.conn.send(new ServerboundUseItemOnPacket(InteractionHand.MAIN_HAND,
            new BlockHitResult(Vec3.atCenterOf(pos).add(0, 0.5, 0), Direction.UP, pos, false), ++this.sequence));
    }

    /** Left-clicks a block until it's broken. In creative the first click does it. */
    public synchronized void dig(BlockPos pos, Direction face) {
        this.conn.send(new ServerboundPlayerActionPacket(ServerboundPlayerActionPacket.Action.START_DESTROY_BLOCK, pos, face, ++this.sequence));
        if (!this.creative) {
            this.conn.send(new ServerboundPlayerActionPacket(ServerboundPlayerActionPacket.Action.STOP_DESTROY_BLOCK, pos, face, ++this.sequence));
        }
    }

    /** Goes to a spot in steps of a tenth of a block, like walking there: stops where the server doesn't allow it. */
    public boolean walk(Vec3 to) {
        int before = this.putBack;
        Vec3 from = position();
        int steps = Math.max(1, (int)Math.ceil(from.distanceTo(to) * 10));
        for (int i = 1; i <= steps && this.putBack == before; i++) {
            synchronized (this) {
                if (this.putBack == before) {
                    this.at = new PositionMoveRotation(from.lerp(to, (double)i / steps), Vec3.ZERO, this.at.yRot(), this.at.xRot());
                    sendPosition();
                }
            }
            ServerTests.sleep(50);
        }
        ServerTests.sleep(250); // it can still be put back for the last step
        return this.putBack == before;
    }

    public Vec3 position() {
        return this.at.position();
    }

    /** Turns the head. */
    public synchronized void look(float yaw, float pitch) {
        this.at = new PositionMoveRotation(this.at.position(), Vec3.ZERO, yaw, pitch);
        sendPosition();
    }

    /** Which keys are held down from now on. */
    public void keys(Input keys) {
        this.conn.send(new ServerboundPlayerInputPacket(keys));
    }

    /** Right-click in the air. */
    public synchronized void use() {
        this.conn.send(new ServerboundUseItemPacket(InteractionHand.MAIN_HAND, ++this.sequence, this.at.yRot(), this.at.xRot()));
    }

    /** The same with a click number no game ever uses: the server can't answer it. */
    public void useWrongly() {
        this.conn.send(new ServerboundUseItemPacket(InteractionHand.MAIN_HAND, -1, 0.0F, 0.0F));
    }

    /** Right-click on an entity. */
    public void useOn(int entity, boolean sneaking) {
        this.conn.send(new ServerboundInteractPacket(entity, InteractionHand.MAIN_HAND, Vec3.ZERO, sneaking));
    }

    /** Left-click on an entity. */
    public void attack(int entity) {
        this.conn.send(new ServerboundAttackPacket(entity));
    }

    /** The world they're in, like "solsmod:sub_x_end". */
    public String dimension() {
        return this.dimension;
    }

    /** The entity they sit in or on, or -1. */
    public synchronized int vehicle() {
        return this.passengers.entrySet().stream().filter(e -> e.getValue().contains(this.ownId)).map(Map.Entry::getKey).findFirst().orElse(-1);
    }

    /** What rides on them, on their screen: a planet in the sky, for one. */
    public synchronized List<Integer> ridingOnMe() {
        return List.copyOf(this.passengers.getOrDefault(this.ownId, List.of()));
    }

    /** A block display by its number, or null. */
    public synchronized BlockDisplay blockDisplay(int id) {
        return this.blockDisplays.get(id);
    }

    /** What a text display says, or null. */
    /** How a text hangs there: where it's moved to, which way it's turned, and whether it turns towards the camera by itself. */
    public record TextLook(Vector3fc move, Quaternionfc turn, boolean billboard) {
        private TextLook with(SynchedEntityData.DataValue<?> v) {
            return v.id() == DISPLAY_MOVE ? new TextLook((Vector3fc)v.value(), this.turn, this.billboard)
                : v.id() == DISPLAY_TURN ? new TextLook(this.move, (Quaternionfc)v.value(), this.billboard)
                : v.id() == DISPLAY_BILLBOARD ? new TextLook(this.move, this.turn, (Byte)v.value() != 0) : this;
        }
    }

    public synchronized TextLook textLook(int id) {
        return this.textLooks.get(id);
    }

    public synchronized String displayText(int id) {
        return this.displayTexts.get(id);
    }

    /** The short messages over the hotbar, oldest first. */
    public List<String> overlays() {
        return this.overlays;
    }

    /** The menu the server opened last, or 0 when it has been closed. */
    public int menu() {
        return this.menu;
    }

    /** What's in a slot of the open menu, by the name it shows ("" for an empty one). */
    public String menuName(int slot) {
        ItemStack item = this.menuItems.get(slot);
        return item == null || item.isEmpty() ? "" : item.getHoverName().getString();
    }

    /** Types in the open anvil screen's name field. */
    public void type(String text) {
        this.conn.send(new net.minecraft.network.protocol.game.ServerboundRenameItemPacket(text));
    }

    /** Clicks a slot of the open menu. */
    public void clickMenu(int slot) {
        this.clickMenu(slot, 0);
    }

    /** The same with a mouse button: 0 left, 1 right. */
    public void clickMenu(int slot, int button) {
        this.conn.send(new ServerboundContainerClickPacket(this.menu, this.menuState, (short)slot, (byte)button, ContainerInput.PICKUP,
            new Int2ObjectOpenHashMap<>(), HashedStack.EMPTY));
    }

    /** What the open trade screen offers, as it was sent. */
    public net.minecraft.world.item.trading.MerchantOffers offers() {
        return this.offers;
    }

    /** Chooses an offer in the open trade screen: the game puts what it costs in place, and slot 2 has what it gives. */
    public void chooseTrade(int offer) {
        this.conn.send(new net.minecraft.network.protocol.game.ServerboundSelectTradePacket(offer));
    }

    /** Does this player see this entity? */
    public synchronized boolean sees(int entity) {
        return this.entities.containsKey(entity);
    }

    public void respawn() {
        this.conn.send(new ServerboundClientCommandPacket(ServerboundClientCommandPacket.Action.PERFORM_RESPAWN));
    }

    public void leave() {
        this.conn.disconnect(Component.literal("Test client left"));
    }

    /** Called all the time by the test runner, like the client's own tick. */
    void tick() {
        if (this.conn.isConnected()) {
            this.conn.tick();
            if (inGame()) {
                sendSlot();
                if (System.currentTimeMillis() - this.saidWhere > 1000L) {
                    sendPosition();
                }
                // Polymer ignores a second click until the client says its tick is over
                this.conn.send(ServerboundClientTickEndPacket.INSTANCE);
            }
        } else if (this.disconnected == null) {
            this.conn.handleDisconnection();
        }
    }

    /** Also once a second while standing still, like the real client: the server doesn't listen while it moves a player. */
    private synchronized void sendPosition() {
        this.saidWhere = System.currentTimeMillis();
        this.conn.send(new ServerboundMovePlayerPacket.PosRot(this.at.position(), this.at.yRot(), this.at.xRot(), false, false));
    }

    private synchronized void sendSlot() {
        if (this.slot != this.sentSlot && !this.waitingForSlot) {
            this.sentSlot = this.slot;
            this.conn.send(new ServerboundSetCarriedItemPacket(this.slot));
        }
    }

    private Set<String> commandNames(ClientboundCommandsPacket packet) {
        Set<String> names = new HashSet<>();
        packet.getRoot(CommandBuildContext.simple(this.server.registryAccess(), this.server.getWorldData().enabledFeatures()),
            new ClientboundCommandsPacket.NodeBuilder<Object>() {
                @Override
                public ArgumentBuilder<Object, ?> createLiteral(String name) {
                    return LiteralArgumentBuilder.literal(name);
                }

                @Override
                public ArgumentBuilder<Object, ?> createArgument(String name, ArgumentType<?> type, Identifier suggestions) {
                    return RequiredArgumentBuilder.argument(name, type);
                }

                @Override
                public ArgumentBuilder<Object, ?> configure(ArgumentBuilder<Object, ?> node, boolean runs, boolean restricted) {
                    return node;
                }
            }).getChildren().forEach(n -> names.add(n.getName()));
        return names;
    }

    /**
     * The server closes right after it said why. Something this client sends just then fails, and the game would close the connection
     * for that with the reason still unread: here a failed send does nothing, and what the server sent is read until the end.
     */
    private static void readToTheEnd(Connection conn) {
        try {
            java.lang.reflect.Field field = Connection.class.getDeclaredField("channel");
            field.setAccessible(true);
            io.netty.channel.Channel channel = null;
            for (int i = 0; i < 1000 && channel == null; i++) { // it's connected, but its own thread still has to say so
                ServerTests.sleep(10);
                channel = (io.netty.channel.Channel) field.get(conn);
            }
            channel.config().setAutoClose(false);
            channel.pipeline().addFirst("quiet_sends", new io.netty.channel.ChannelOutboundHandlerAdapter() {
                @Override
                public void write(io.netty.channel.ChannelHandlerContext ctx, Object msg, io.netty.channel.ChannelPromise promise) {
                    ctx.write(msg).addListener(sent -> promise.trySuccess());
                }
            });
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    /** The game's connection also closes before it keeps the reason, so a tick in between would only see "Disconnected". */
    private void kicked(Component reason) {
        this.kicked = reason;
        this.conn.disconnect(reason);
    }

    private void onCommon(Packet<?> packet) {
        switch (packet) {
            case ClientboundKeepAlivePacket k -> this.conn.send(new ServerboundKeepAlivePacket(k.getId()));
            case ClientboundDisconnectPacket d -> kicked(d.reason());
            case ClientboundShowDialogPacket d -> this.dialog = d.dialog().value();
            case ClientboundPingPacket p -> this.conn.send(new ServerboundPongPacket(p.getId()));
            case ClientboundResourcePackPushPacket r -> {
                this.packQuestions.add(r);
                // a game that said no before only asks its player again when the pack is required
                if (!this.takesPack && !r.required()) {
                    this.conn.send(new ServerboundResourcePackPacket(r.id(), ServerboundResourcePackPacket.Action.DECLINED));
                    return;
                }
                // the server waits for the pack before it lets anyone in
                for (var answer : List.of(ServerboundResourcePackPacket.Action.ACCEPTED, ServerboundResourcePackPacket.Action.DOWNLOADED,
                    ServerboundResourcePackPacket.Action.SUCCESSFULLY_LOADED)) {
                    this.conn.send(new ServerboundResourcePackPacket(r.id(), answer));
                }
            }
            default -> {
            }
        }
    }

    private synchronized void onGame(Packet<?> packet) {
        this.packets.merge(packet.getClass().getSimpleName(), 1, Integer::sum);
        if (packet instanceof ClientboundLevelParticlesPacket l) {
            this.particles.add(new Vec3(l.getX(), l.getY(), l.getZ()));
        }
        if (packet instanceof ClientboundSetEntityDataPacket d && this.displayAt.containsKey(d.id())) {
            for (var v : d.packedItems()) {
                this.textLooks.computeIfPresent(d.id(), (id, look) -> look.with(v));
                if (v.id() == 0 && v.value() instanceof Byte b) {
                    this.flags.put(d.id(), b);
                } else if (v.id() == DISPLAY_GLOW_COLOR && v.value() instanceof Integer color) {
                    this.glowColors.put(d.id(), color);
                } else if (v.id() == DISPLAY_TEXT && v.value() instanceof Component text) {
                    this.displayTexts.put(d.id(), text.getString());
                }
            }
        }
        switch (packet) {
            case ClientboundBundlePacket b -> b.subPackets().forEach(this::onGame);
            // the server sends no more chunks (or anything in them) until the last ones are confirmed
            case ClientboundChunkBatchFinishedPacket c -> this.conn.send(new ServerboundChunkBatchReceivedPacket(64.0F));
            case ClientboundPlayerPositionPacket p -> {
                // the server only moves its chunks along with a player who says where they are now
                this.at = PositionMoveRotation.calculateAbsolute(this.at, p.change(), p.relatives());
                this.putBack++;
                this.conn.send(new ServerboundAcceptTeleportationPacket(p.id()));
                sendPosition();
            }
            case ClientboundGameEventPacket e when e.getEvent() == ClientboundGameEventPacket.CHANGE_GAME_MODE ->
                this.creative = GameType.byId((int)e.getParam()) == GameType.CREATIVE;
            case ClientboundLoginPacket l -> {
                this.ownId = l.playerId();
                this.dimension = l.commonPlayerSpawnInfo().dimension().identifier().toString();
                this.creative = l.commonPlayerSpawnInfo().gameType() == GameType.CREATIVE;
                this.conn.send(new ServerboundPlayerLoadedPacket());
                this.inGame = true;
            }
            case ClientboundRespawnPacket r -> {
                this.creative = r.commonPlayerSpawnInfo().gameType() == GameType.CREATIVE;
                this.dimension = r.commonPlayerSpawnInfo().dimension().identifier().toString();
                this.passengers.clear();
                // the real client makes a new player here: empty, with the first slot selected
                Arrays.fill(this.hotbar, ItemStack.EMPTY);
                this.slot = 0;
                this.waitingForSlot = true;
                this.itemEntities.clear();
                this.droppedItems.clear();
                this.entities.clear();
                this.changedBlocks.clear();
                this.changedSince.clear();
                this.chunks.clear();
                this.blockDisplays.clear();
                this.displayAt.clear();
                this.glowColors.clear();
                this.displayTexts.clear();
                this.textLooks.clear();
                this.pearls.clear();
                this.conn.send(new ServerboundPlayerLoadedPacket());
            }
            case ClientboundLevelParticlesPacket l when l.getParticle() instanceof DustParticleOptions d && d.getScale() == 4.0F -> this.domeDots.add(l);
            case ClientboundSetHeldSlotPacket h -> {
                this.slot = h.slot();
                this.waitingForSlot = false;
            }
            case ClientboundSystemChatPacket m when !m.overlay() -> this.chat.add(m.content());
            case ClientboundSystemChatPacket m -> this.overlays.add(m.content().getString());
            case net.minecraft.network.protocol.game.ClientboundSetActionBarTextPacket m -> this.overlays.add(m.text().getString());
            case net.minecraft.network.protocol.game.ClientboundSetPassengersPacket m -> this.passengers.put(m.getVehicle(), java.util.Arrays.stream(m.getPassengers()).boxed().toList());
            case ClientboundPlayerChatPacket m -> this.chat.add(m.unsignedContent() != null ? m.unsignedContent() : Component.literal(m.body().content()));
            case ClientboundCommandsPacket c -> this.commands = commandNames(c);
            case ClientboundDisguisedChatPacket m -> this.chat.add(m.message());
            case ClientboundPlayerInfoUpdatePacket i -> i.entries().forEach(e -> {
                if (i.actions().contains(ClientboundPlayerInfoUpdatePacket.Action.ADD_PLAYER)) {
                    this.listed.put(e.profileId(), e.profile().name());
                    this.tab.put(e.profileId(), e.profile().name());
                }
                if (i.actions().contains(ClientboundPlayerInfoUpdatePacket.Action.UPDATE_DISPLAY_NAME) && e.displayName() != null) {
                    this.tab.put(e.profileId(), e.displayName().getString()); // (the game skips players it doesn't have: here a leak shows)
                }
            });
            case ClientboundPlayerInfoRemovePacket r -> r.profileIds().forEach(id -> {
                this.listed.remove(id);
                this.tab.remove(id);
            });
            case ClientboundTrackedWaypointPacket w -> w.waypoint().id().left().ifPresent(id -> {
                if (String.valueOf((Object)w.operation()).equals("UNTRACK")) {
                    this.onLocatorBar.remove(id);
                } else {
                    this.onLocatorBar.add(id);
                }
            });
            case ClientboundSoundPacket s -> this.sounds.add(new Vec3(s.getX(), s.getY(), s.getZ()));
            case ClientboundBlockEventPacket b -> this.opened.add(b.getPos().immutable());
            case net.minecraft.network.protocol.game.ClientboundMerchantOffersPacket m when m.getContainerId() == this.menu -> this.offers = m.getOffers();
            case ClientboundOpenScreenPacket o -> {
                this.offers = null;
                this.menuItems.clear();
                this.menu = o.getContainerId();
            }
            case ClientboundContainerClosePacket c -> {
                this.menuItems.clear();
                this.menu = 0;
            }
            case ClientboundContainerSetContentPacket c when c.containerId() != 0 && c.containerId() == this.menu -> {
                this.menuState = c.stateId();
                for (int i = 0; i < c.items().size(); i++) {
                    this.menuItems.put(i, c.items().get(i).copy());
                }
                for (int i = 0; i < 9; i++) { // every menu ends with their own inventory and hotbar
                    this.hotbar[i] = c.items().get(c.items().size() - 9 + i).copy();
                }
            }
            case ClientboundContainerSetSlotPacket s when s.getContainerId() != 0 && s.getContainerId() == this.menu -> {
                this.menuState = s.getStateId();
                this.menuItems.put(s.getSlot(), s.getItem().copy());
            }
            case ClientboundContainerSetContentPacket c when c.containerId() == 0 -> {
                this.stateId = c.stateId();
                for (int i = 0; i < 9; i++) {
                    this.hotbar[i] = c.items().get(HOTBAR + i).copy();
                }
            }
            case ClientboundContainerSetSlotPacket s when s.getContainerId() == 0 -> {
                this.stateId = s.getStateId();
                if (s.getSlot() >= HOTBAR && s.getSlot() < HOTBAR + 9) {
                    this.hotbar[s.getSlot() - HOTBAR] = s.getItem().copy();
                }
            }
            case ClientboundSetPlayerInventoryPacket s when s.slot() >= 0 && s.slot() < 9 -> this.hotbar[s.slot()] = s.contents().copy();
            case ClientboundLevelChunkWithLightPacket l -> {
                ChunkPos at = new ChunkPos(l.getX(), l.getZ());
                this.chunks.put(at, l.getChunkData());
                this.changedSince.keySet().removeIf(pos -> ChunkPos.containing(pos).equals(at));
            }
            case ClientboundBlockUpdatePacket b -> this.changed(b.getPos(), b.getBlockState());
            case ClientboundSectionBlocksUpdatePacket s -> s.runUpdates(this::changed);
            case ClientboundAddEntityPacket a -> {
                String type = BuiltInRegistries.ENTITY_TYPE.getKey(a.getType()).getPath();
                this.entities.put(a.getId(), type);
                if (type.endsWith("_display")) {
                    this.displayAt.put(a.getId(), BlockPos.containing(a.getX(), a.getY(), a.getZ()));
                }
                if (type.equals("item")) {
                    this.itemEntities.add(a.getId());
                } else if (type.equals("ender_pearl")) {
                    this.pearls.put(a.getId(), a.getMovement());
                    this.pearlsSeen++;
                } else if (type.equals("block_display")) {
                    this.blockDisplays.put(a.getId(), new BlockDisplay(new Vec3(a.getX(), a.getY(), a.getZ()),
                        Blocks.AIR.defaultBlockState(), new Vector3f(), new Vector3f(1.0F), 1.0F, new Quaternionf()));
                } else if (type.equals("text_display")) {
                    this.textLooks.put(a.getId(), new TextLook(new Vector3f(), new Quaternionf(), false));
                } else if (type.equals("item_display")) {
                    this.itemDisplays.put(a.getId(), new ItemDisplay(new Vec3(a.getX(), a.getY(), a.getZ()), ItemStack.EMPTY, new Vector3f(1.0F), 1.0F, new Quaternionf()));
                }
            }
            case ClientboundSetEntityDataPacket d when this.itemEntities.contains(d.id()) -> d.packedItems().forEach(v -> {
                if (v.value() instanceof ItemStack s) {
                    this.droppedItems.put(d.id(), s.copy());
                }
            });
            case ClientboundSetEntityDataPacket d when this.blockDisplays.containsKey(d.id()) ->
                d.packedItems().forEach(v -> this.blockDisplays.computeIfPresent(d.id(), (id, display) -> display.with(v)));
            case ClientboundSetEntityDataPacket d when this.itemDisplays.containsKey(d.id()) ->
                d.packedItems().forEach(v -> this.itemDisplays.computeIfPresent(d.id(), (id, display) -> display.with(v)));
            case ClientboundSetEntityMotionPacket m when this.pearls.containsKey(m.id()) -> {
                // the client flies it with gravity and drag: somewhere along that the new speed should be the same
                Vec3 flying = this.pearls.put(m.id(), m.movement());
                double off = Double.MAX_VALUE;
                for (int tick = 0; tick <= 20; tick++) {
                    off = Math.min(off, flying.distanceTo(m.movement()));
                    flying = flying.add(0.0, -0.03, 0.0).scale(0.99F);
                }
                this.pearlTurn = Math.max(this.pearlTurn, off);
            }
            case ClientboundSetEntityDataPacket d -> d.packedItems().forEach(v -> {
                if (v.id() == 0 && v.value() instanceof Byte b) {
                    this.flags.put(d.id(), b);
                }
            });
            case ClientboundCustomPayloadPacket p when p.payload() instanceof SpawnMap.Tile t -> this.mapTiles.put(SpawnMap.pack(t.x0(), t.z0()), t.colors());
            case net.minecraft.network.protocol.game.ClientboundEntityPositionSyncPacket s when this.blockDisplays.containsKey(s.id()) ->
                this.blockDisplays.computeIfPresent(s.id(), (id, d) -> new BlockDisplay(s.values().position(), d.block, d.move, d.scale, d.viewRange, d.turn));
            case ClientboundRemoveEntitiesPacket r -> r.getEntityIds().forEach(id -> {
                this.itemEntities.remove(id);
                this.droppedItems.remove(id);
                this.entities.remove(id);
                this.passengers.remove(id);
                this.flags.remove(id);
                this.blockDisplays.remove(id);
                this.itemDisplays.remove(id);
                this.displayAt.remove(id);
                this.glowColors.remove(id);
                this.displayTexts.remove(id);
                this.textLooks.remove(id);
                this.pearls.remove(id);
            });
            default -> onCommon(packet);
        }
    }

    private interface OnPacket {
        void on(Packet<?> packet);
    }

    /** The listener interfaces have a method per packet; this sends them all to one place. */
    private <T> T listener(Class<T> type, OnPacket onPacket) {
        InvocationHandler handler = (proxy, m, args) -> {
            switch (m.getName()) {
                case "onDisconnect" -> {
                    this.disconnected = (this.kicked != null ? this.kicked : ((DisconnectionDetails)args[0]).reason()).getString();
                    return null;
                }
                case "isAcceptingMessages", "shouldHandleMessage" -> {
                    return true;
                }
                case "toString" -> {
                    return "TestClient " + this.name + " " + type.getSimpleName();
                }
                case "hashCode" -> {
                    return System.identityHashCode(proxy);
                }
                case "equals" -> {
                    return proxy == args[0];
                }
                default -> {
                }
            }
            if (m.isDefault()) {
                return InvocationHandler.invokeDefault(proxy, m, args);
            }
            if (args != null && args.length == 1 && args[0] instanceof Packet<?> packet) {
                onPacket.on(packet);
            }
            return null;
        };
        return type.cast(Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[]{type}, handler));
    }
}
