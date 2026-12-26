package dev.stone.solsmod.pearl;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.zack858.orbitalstrikewemmbu.DeathBanHandler;
import com.zack858.orbitalstrikewemmbu.OrbitalStrikeConfig;
import com.zack858.orbitalstrikewemmbu.OrbitalStrikeLogic;
import com.zack858.orbitalstrikewemmbu.OrbitalStrikeWemmbuMod;
import com.zack858.orbitalstrikewemmbu.WitherCannon;
import dev.stone.solsmod.SolsLog;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TimerTask;
import java.util.UUID;
import java.util.function.Predicate;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageTypes;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.Mannequin;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.projectile.throwableitemprojectile.ThrownEnderpearl;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ResolvableProfile;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.levelgen.Heightmap.Types;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.HitResult.Type;

public final class PearlDrop {
    public static final String KEY_X = "pearl_drop_x";
    public static final String KEY_Y = "pearl_drop_y";
    public static final String KEY_Z = "pearl_drop_z";
    public static final String KEY_DIM = "pearl_drop_dim";
    public static final String PEARL_TAG = "solsmod_pearl_drop";
    public static final String OWNER_PREFIX = "solsmod_pd:";
    public static final String NPC_PREFIX = "solsmod_pd_npc:";
    public static final String NPC_NAME_PREFIX = "solsmod_pd_name:";
    public static final String NPC_TAG = "solsmod_npc";
    public static final String FRESH_TAG = "solsmod_pd_fresh";
    public static final String BLOCK_PREFIX = "solsmod_pd_block:";
    public static final String NPC_OWNER_PREFIX = "solsmod_pd_owner:";
    /**
     * The pearls come down like the wither cannon's shot: all at once, as a shallow cap of a small ball straight above
     * the drop, which opens up to this many times its size on the way down. Its lowest pearl starts this high up.
     */
    private static final double RISE = 55.0;
    private static final double GROW = 4.0;
    /** With more than this part of the pearls blocked (a cave, a cliff), they all fall straight down onto their spots. */
    private static final double MAX_BLOCKED = 0.25;
    /** A pearl that stops this near its spot (a step, a slope) counts as there: this far across and this far up or down. */
    private static final double CLOSE_ENOUGH = 4.0;
    private static final double CLOSE_ENOUGH_DOWN = 1.5;
    /** The one in the middle flies this long, and the ones at the edge this much longer: it lands from the middle out. */
    private static final int FLIGHT_TICKS = 40;
    private static final int WAVE_TICKS = 9;
    /** A drop that reaches less far than this from its middle has a shorter wave. */
    private static final double WAVE_RADIUS = 16.0;
    /** A signal starts a drop at most this often (ticks): once the pearls of the one before are down. */
    private static final int REDSTONE_EVERY = 60;
    /** Under a roof: how far up and down from where it's aimed somebody can land (first as near as this, else as far as that). */
    private static final int[] FLOOR_REACH = {6, 24};
    static final int NO_FLOOR = Integer.MIN_VALUE;
    private static final double GRAVITY = 0.03;
    private static final double DRAG = 0.99F;
    private static final Map<String, Integer> COUNTS = new HashMap<>();
    public static final String ROD_NAME = "Pearl Drop Rod";
    private static final Map<UUID, Component> DEATH_MESSAGES = new HashMap<>();

    /** Pearl Drops that don't know yet whether they have a signal: just made, or from before redstone could drop them. */
    private static final List<PearlDropBlockEntity> NEW_BLOCKS = new ArrayList<>();

    static void added(PearlDropBlockEntity be) {
        if (be.getLevel() instanceof ServerLevel) {
            NEW_BLOCKS.add(be);
        }
    }

    public static void rememberCount(PearlDropBlockEntity be) {
        if (be.getLevel() != null && !be.getLevel().isClientSide()) {
            BlockPos p = be.getBlockPos();
            COUNTS.put(be.getLevel().dimension().identifier() + "|" + p.getX() + "|" + p.getY() + "|" + p.getZ(), be.linkedCount());
        }
    }

    public static Component rodName(ItemStack rod) {
        String text = "Pearl Drop Rod";
        if (OrbitalStrikeWemmbuMod.getConfig().isPearlDropRodCount()) {
            CompoundTag tag = rod.get(DataComponents.CUSTOM_DATA).copyTag();
            Integer n = COUNTS.get(
                tag.getStringOr("pearl_drop_dim", "")
                    + "|"
                    + tag.getIntOr("pearl_drop_x", 0)
                    + "|"
                    + tag.getIntOr("pearl_drop_y", 0)
                    + "|"
                    + tag.getIntOr("pearl_drop_z", 0)
            );
            if (n != null) {
                text = "Pearl Drop Rod (" + n + " linked)";
            } else {
                Component current = rod.get(DataComponents.CUSTOM_NAME);
                if (current != null && current.getString().startsWith("Pearl Drop Rod")) {
                    return current;
                }
            }
        }

        return Component.literal(text).withStyle(s -> s.withItalic(false).withColor(ChatFormatting.LIGHT_PURPLE));
    }

    private static void updateRodNames(MinecraftServer server) {
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            refreshRodNames(player);
        }
    }

    public static void refreshRodNames(ServerPlayer player) {
        Inventory inv = player.getInventory();

        for (int i = 0; i < inv.getContainerSize(); i++) {
            refreshRodName(inv.getItem(i));
        }

        for (Slot slot : player.containerMenu.slots) {
            refreshRodName(slot.getItem());
        }

        refreshRodName(player.containerMenu.getCarried());
        player.containerMenu.broadcastChanges();
    }

    private static void refreshRodName(ItemStack stack) {
        if (stack.is(Items.FISHING_ROD) && isLinkedRod(stack)) {
            Component current = stack.get(DataComponents.CUSTOM_NAME);
            if (current == null || current.getString().startsWith("Pearl Drop Rod")) {
                Component wanted = rodName(stack);
                if (current == null || !current.getString().equals(wanted.getString())) {
                    stack.set(DataComponents.CUSTOM_NAME, wanted);
                }
            }
        }
    }

    public static void register() {
        UseItemCallback.EVENT
            .register(
                (player, level, hand) -> {
                    ItemStack stack = player.getItemInHand(hand);
                    if (stack.is(Items.FISHING_ROD) && isLinkedRod(stack)) {
                        if (!level.isClientSide()
                            && !OrbitalStrikeWemmbuMod.getConfig().isPearlDropDetectorRod()
                            && player.fishing != null
                            && player instanceof ServerPlayer sp) {
                            pull(sp, stack);
                        }

                        return InteractionResult.PASS;
                    } else {
                        return InteractionResult.PASS;
                    }
                }
            );
        CommandRegistrationCallback.EVENT
            .register(
                (dispatcher, ctx, selection) -> dispatcher.register(
                    (LiteralArgumentBuilder)((LiteralArgumentBuilder)Commands.literal("npc-kill")
                            .requires(src -> src.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER)))
                        .executes(
                            c -> {
                                MinecraftServer all = ((CommandSourceStack)c.getSource()).getServer();
                                // the ones still landing don't come, and the ones in chunks that aren't loaded go when they load
                                int removed = BigDrop.cancel(all, null) + PortalDrop.cancel(null);
                                NpcDrops.allGone(all, null);
                                List<Entity> npcs = new ArrayList<>();

                                for (ServerLevel level : ((CommandSourceStack)c.getSource()).getServer().getAllLevels()) {
                                    for (Entity e : level.getAllEntities()) {
                                        if (e instanceof Mannequin && e.entityTags().contains("solsmod_npc")) {
                                            npcs.add(e);
                                        }
                                    }
                                }

                                NpcCrowd.remove(npcs);
                                removed += npcs.size();

                                int n = removed;
                                ((CommandSourceStack)c.getSource())
                                    .sendSuccess(
                                        () -> Component.literal("Removed " + n + (n == 1 ? " NPC" : " NPCs")).withStyle(ChatFormatting.LIGHT_PURPLE), true
                                    );
                                return n;
                            }
                        )
                )
            );
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (server.getTickCount() % 20 == 0) {
                updateRodNames(server);
            }
            if (!NEW_BLOCKS.isEmpty()) {
                List<PearlDropBlockEntity> blocks = List.copyOf(NEW_BLOCKS); // (a chunk that loads meanwhile adds its own)
                NEW_BLOCKS.clear();
                blocks.stream().filter(be -> !be.isRemoved() && !be.readSignal()).forEach(NEW_BLOCKS::add);
            }
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            // nothing gets lost on a restart: waiting pearls are let go now (they're saved and land after it)
            BigDrop.throwWaiting();
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            COUNTS.clear();
            NEW_BLOCKS.clear();
        });
        ServerLivingEntityEvents.ALLOW_DAMAGE
            .register(
                (entity, source, amount) -> !(
                    entity instanceof Mannequin m
                        && m.entityTags().contains("solsmod_npc")
                        && (source.is(DamageTypes.CRAMMING) || source.is(DamageTypes.FLY_INTO_WALL))
                )
            );
        ServerLivingEntityEvents.ALLOW_DEATH
            .register(
                (entity, source, amount) -> {
                    if (entity instanceof Mannequin npc && npc.entityTags().contains("solsmod_npc")) {
                        DEATH_MESSAGES.put(npc.getUUID(), npc.getCombatTracker().getDeathMessage());
                        SolsLog.event(
                            "npc",
                            npc.getCombatTracker().getDeathMessage().getString() + String.format(" at %.0f %.0f %.0f", npc.getX(), npc.getY(), npc.getZ())
                        );
                    }

                    return true;
                }
            );
        ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
            if (entity instanceof Mannequin npc && npc.entityTags().contains("solsmod_npc") && npc.level() instanceof ServerLevel level) {
                // killed from the console or another world: still this world's settings
                String before = dev.stone.solsmod.sub.SubSettings.enter(level);
                try {
                    onNpcDeath(npc, level);
                } finally {
                    dev.stone.solsmod.sub.SubSettings.restore(before);
                }
            }
        });
    }

    public static boolean isLinkedRod(ItemStack stack) {
        CustomData data = stack.get(DataComponents.CUSTOM_DATA);
        return data != null && data.copyTag().contains("pearl_drop_dim");
    }

    public static void pull(ServerPlayer puller, ItemStack rod) {
        CompoundTag tag = rod.get(DataComponents.CUSTOM_DATA).copyTag();
        MinecraftServer server = puller.level().getServer();
        // a rod linked in a world that's now a sub server (imported) means that sub server's own copy of the block
        ServerLevel blockLevel = server.getLevel(dev.stone.solsmod.sub.SubServers.mapIntoGroup(
            ResourceKey.create(Registries.DIMENSION, Identifier.parse(tag.getStringOr("pearl_drop_dim", "minecraft:overworld"))), puller.level()));
        BlockPos blockPos = new BlockPos(tag.getIntOr("pearl_drop_x", 0), tag.getIntOr("pearl_drop_y", 0), tag.getIntOr("pearl_drop_z", 0));
        if (blockLevel != null) {
            blockLevel.getChunk(blockPos);
            if (!(blockLevel.getBlockEntity(blockPos) instanceof PearlDropBlockEntity be)) {
                puller.sendOverlayMessage(Component.literal("This rod's Pearl Drop block is gone").withStyle(ChatFormatting.RED));
            } else {
                be.setOwner(puller.getUUID());
                boolean aimed = be.getSpots().isEmpty();
                Dropped d = drop(
                    be, blockLevel, blockPos, aimed ? puller.level() : blockLevel, aimed ? OrbitalStrikeLogic.aimOrSelf(puller, 1000.0) : blockPos,
                    puller.getUUID(), p -> true
                );
                if (d.total() == 0) {
                    puller.sendOverlayMessage(
                        Component.literal("Nobody to drop: linked players are offline and NPCs are death-banned (or none are linked)")
                            .withStyle(ChatFormatting.RED)
                    );
                } else {
                    String extra = (d.offline() > 0 ? ", " + d.offline() + " offline" : "")
                        + (d.banned() > 0 ? ", " + d.banned() + " NPC" + (d.banned() == 1 ? "" : "s") + " death-banned" : "");
                    puller.sendOverlayMessage(
                        Component.literal((d.portals() ? "Portal drop: " + String.format("%,d", d.total()) + " coming"
                            : "Dropped " + String.format("%,d", d.total()) + (d.total() == 1 ? " pearl" : " pearls")
                                + (be.isPortalDrop() ? " (too big for portals)" : "")) + extra)
                            .withStyle(ChatFormatting.LIGHT_PURPLE)
                    );
                }
            }
        }
    }

    /**
     * The block got a redstone signal: drops onto its spawn map, or around the block itself. Only linked players in its own
     * sub server come: nobody is there to see who a clock would pull out of another one, over and over.
     */
    static void redstone(ServerLevel level, BlockPos pos, PearlDropBlockEntity be) {
        String blockTag = blockTag(level, pos);
        // (a big one that's still landing isn't started again: a clock would never let it finish)
        if (!be.readyForRedstone(level.getGameTime(), REDSTONE_EVERY) || BigDrop.landing(blockTag) || PortalDrop.running(blockTag)) {
            return;
        }
        String group = dev.stone.solsmod.sub.SubServers.groupOf(level);
        Dropped d = drop(be, level, pos, level, pos.below(), be.getOwner(), p -> dev.stone.solsmod.sub.SubServers.groupOf(p.level()).equals(group));
        if (d.total() == 0) {
            level.playSound(null, pos, SoundEvents.DISPENSER_FAIL, SoundSource.BLOCKS, 1.0F, 1.2F);
        }
    }

    /** What a drop did: how many are coming (0 = nobody could), and who couldn't. */
    private record Dropped(int total, int offline, int banned, boolean portals) {
    }

    /** Drops everyone linked to this block onto its spawn map, or around this place when it has none. */
    private static Dropped drop(
        PearlDropBlockEntity be, ServerLevel blockLevel, BlockPos blockPos, ServerLevel aimLevel, BlockPos aimAt, UUID owner, Predicate<ServerPlayer> comes
    ) {
        MinecraftServer server = blockLevel.getServer();
        List<PearlDrop.Target> targets = new ArrayList<>();
        int offline = 0;

        for (UUID id : be.getMembers()) {
            ServerPlayer p = server.getPlayerList().getPlayer(id);
            if (p != null && p.isAlive() && comes.test(p)) {
                targets.add(new PearlDrop.Target(p, null));
            } else {
                offline++;
            }
        }

        NpcBanData bans = NpcBanData.get(server);
        boolean fresh = OrbitalStrikeWemmbuMod.getConfig().isPearlDropFreshNpcs() && be.getMembers().isEmpty();
        boolean kickOnly = OrbitalStrikeWemmbuMod.getConfig().isDeathBanKickOnly();
        int banned = 0;

        for (PearlDropBlockEntity.NpcSlot slot : be.getNpcs()) {
            if (kickOnly && bans.isBanned(slot.id())) {
                bans.resetDeaths(slot.id()); // banned before the setting became kick only
            }
            if (!fresh && bans.isBanned(slot.id())) {
                banned++;
            } else {
                targets.add(new PearlDrop.Target(null, slot));
            }
        }

        List<PearlDropBlockEntity.NpcSlot> own = new ArrayList<>();
        for (PearlDrop.Target t : targets) {
            if (t.npc() != null) {
                own.add(t.npc());
            }
        }
        int players = targets.size() - own.size();
        int npcs = own.size();
        // fill every picked spot: extra NPCs (copies of the Pearl Drop's NPCs) for the spots left over
        if (be.isFillSpots() && be.getSpots().size() > targets.size()) {
            if (own.isEmpty()) {
                own.add(new PearlDropBlockEntity.NpcSlot(UUID.nameUUIDFromBytes((blockPos.toShortString() + "#extra").getBytes()), ""));
            }
            npcs = Math.max(be.getSpots().size() - players, own.size());
        }
        Map<UUID, Integer> numbers = new HashMap<>();
        for (PearlDropBlockEntity.NpcSlot slot : be.getNpcs()) {
            numbers.putIfAbsent(slot.id(), numbers.size() + 1);
        }
        int[] ownNumbers = own.stream().mapToInt(slot -> numbers.getOrDefault(slot.id(), 1)).toArray();
        BigDrop.Slots slots = new BigDrop.Slots(own, ownNumbers, npcs, Math.max(numbers.size(), own.size()));
        int total = players + npcs;

        if (total == 0) {
            return new Dropped(0, offline, banned, false);
        }
        String blockTag = blockTag(blockLevel, blockPos);
        if (OrbitalStrikeWemmbuMod.getConfig().isPearlDropReplaceNpcs()) {
            List<Entity> old = new ArrayList<>();
            BigDrop.cancel(server, blockTag);
            PortalDrop.cancel(blockTag);
            NpcDrops.allGone(server, blockTag);
            for (ServerLevel level : server.getAllLevels()) {
                for (Entity e : level.getAllEntities()) {
                    if (e instanceof Mannequin && e.entityTags().contains(blockTag)) {
                        old.add(e);
                    }
                }
            }
            NpcCrowd.remove(old);
        }

        List<Long> spots = be.getSpots();
        ServerLevel dropLevel = spots.isEmpty() ? aimLevel : blockLevel;
        BlockPos aim = spots.isEmpty() ? aimAt : centre(blockLevel, spots, blockPos);
        boolean portals = be.isPortalDrop() && total <= BigDrop.FROM
            && spots.stream().allMatch(s -> Math.hypot(SpawnMap.x(s) - aim.getX(), SpawnMap.z(s) - aim.getZ()) <= BigDrop.PEARL_RADIUS);
        if (portals) {
            PortalDrop.start(dropLevel, aim, targets.subList(0, players), slots, blockTag, owner.toString(), fresh, NpcDrops.next(server), spots);
        } else {
            drop(dropLevel, aim, targets.subList(0, players), slots, blockTag, owner.toString(), fresh, spots);
        }
        return new Dropped(total, offline, banned, portals);
    }

    /** The middle of the picked spawn spots, on the ground. Under a roof: the picked spot nearest to it that has a floor. */
    private static BlockPos centre(ServerLevel level, List<Long> spots, BlockPos block) {
        long sx = 0;
        long sz = 0;
        for (long s : spots) {
            sx += SpawnMap.x(s);
            sz += SpawnMap.z(s);
        }
        int x = (int) Math.floorDiv(sx, spots.size());
        int z = (int) Math.floorDiv(sz, spots.size());
        if (underRoof(level, block.getY())) {
            // (the middle itself can be lava or another cave, and those whose own spot is like that go towards here)
            List<Long> near = spots.stream()
                .sorted(java.util.Comparator.comparingDouble(s -> Math.hypot(SpawnMap.x(s) - x, SpawnMap.z(s) - z))).limit(200)
                .filter(s -> level.getChunkSource().getChunkNow(SpawnMap.x(s) >> 4, SpawnMap.z(s) >> 4) != null).toList();
            List<BlockPos> floors = near.stream()
                .map(s -> new BlockPos(SpawnMap.x(s), openFloor(level, SpawnMap.x(s), SpawnMap.z(s), block.getY(), level.getHeight()), SpawnMap.z(s)))
                .filter(at -> at.getY() != NO_FLOOR).toList();
            if (floors.isEmpty()) { // none in the block's own cave
                floors = near.stream()
                    .map(s -> new BlockPos(SpawnMap.x(s), floorNear(level, SpawnMap.x(s), SpawnMap.z(s), block.getY(), level.getHeight()), SpawnMap.z(s)))
                    .filter(at -> at.getY() != NO_FLOOR).toList();
            }
            if (floors.isEmpty()) {
                return new BlockPos(x, block.getY() - 1, z);
            }
            // at the height most of them are at
            int usual = floors.stream().mapToInt(BlockPos::getY).sorted().skip(floors.size() / 2).findFirst().getAsInt();
            return floors.stream().filter(at -> Math.abs(at.getY() - usual) <= FLOOR_REACH[0]).findFirst().orElseThrow().below();
        }
        level.getChunk(x >> 4, z >> 4);
        return new BlockPos(x, level.getHeight(Types.MOTION_BLOCKING_NO_LEAVES, x, z) - 1, z);
    }

    /**
     * Drops these players and NPCs. Up to BigDrop.PEARLS get a pearl each; of more than that (or a drop too wide to
     * reach from one place) the pearls take the middle, players first, and everyone else lands around them right after
     * (also players, when there are fewer places in the middle than players).
     */
    private static void drop(
        ServerLevel level, BlockPos target, List<PearlDrop.Target> players, BigDrop.Slots slots, String blockTag, String ownerId, boolean fresh, List<Long> spots
    ) {
        long drop = NpcDrops.next(level.getServer());
        int all = players.size() + slots.size();
        int n = all;
        double cx = target.getX() + 0.5;
        double cz = target.getZ() + 0.5;
        if (!spots.isEmpty() && !underRoof(level, target.getY() + 1)) {
            // exactly the middle, not of its block: the pearls open up evenly to every side
            cx = spots.stream().mapToInt(SpawnMap::x).average().orElseThrow() + 0.5;
            cz = spots.stream().mapToInt(SpawnMap::z).average().orElseThrow() + 0.5;
        }
        List<Long> order = new ArrayList<>(spots);
        java.util.Collections.shuffle(order, new java.util.Random(n * 31L + spots.size()));
        double[] txs = new double[n];
        double[] tzs = new double[n];
        double radius = n == 0 ? 0.0 : 1.7 * Math.sqrt(n);
        for (int i = 0; i < n; i++) {
            if (!order.isEmpty()) {
                // spread evenly over the picked blocks; when there are more pearls than blocks, they share
                long s = order.get(i % order.size());
                int share = i / order.size();
                double a = share * 2.399963;
                double r = share == 0 ? 0.0 : 0.3;
                txs[i] = SpawnMap.x(s) + 0.5 + r * Math.cos(a);
                tzs[i] = SpawnMap.z(s) + 0.5 + r * Math.sin(a);
            } else {
                double r = 1.7 * Math.sqrt(i + (n == 1 ? 0.0 : 0.5));
                double a = i * 2.399963;
                txs[i] = cx + r * Math.cos(a);
                tzs[i] = cz + r * Math.sin(a);
            }
        }
        if (!spots.isEmpty()) {
            radius = 0;
            for (long s : spots) {
                radius = Math.max(radius, Math.hypot(SpawnMap.x(s) + 0.5 - cx, SpawnMap.z(s) + 0.5 - cz));
            }
        }
        if (n > BigDrop.FROM || radius > BigDrop.PEARL_RADIUS * 1.5) {
            // the middle can be a hole in the map: the pearls go around the picked place nearest to it
            int middle = 0;
            for (int i = 1; i < n; i++) {
                if (Math.hypot(txs[i] - cx, tzs[i] - cz) < Math.hypot(txs[middle] - cx, tzs[middle] - cz)) {
                    middle = i;
                }
            }
            cx = txs[middle];
            cz = tzs[middle];
            List<Integer> near = new ArrayList<>();
            List<Integer> rest = new ArrayList<>();
            for (int i = 0; i < n; i++) {
                (Math.hypot(txs[i] - cx, tzs[i] - cz) <= BigDrop.PEARL_RADIUS ? near : rest).add(i);
            }
            java.util.Collections.shuffle(near, new java.util.Random(drop));
            int pearls = Math.min(near.size(), Math.max(BigDrop.PEARLS, players.size()));
            int withPearl = Math.min(pearls, players.size());
            if (withPearl < players.size()) {
                // more players than places in the middle: they get the nearest ones after that
                double nx = cx;
                double nz = cz;
                rest.sort(java.util.Comparator.comparingDouble(i -> Math.hypot(txs[i] - nx, tzs[i] - nz)));
            }
            rest.addAll(near.subList(pearls, near.size()));
            double[] px = new double[pearls];
            double[] pz = new double[pearls];
            radius = 0.0;
            for (int i = 0; i < pearls; i++) {
                px[i] = txs[near.get(i)];
                pz[i] = tzs[near.get(i)];
                radius = Math.max(radius, Math.hypot(px[i] - cx, pz[i] - cz));
            }
            double[] rx = new double[rest.size()];
            double[] rz = new double[rest.size()];
            int[] who = new int[rest.size()];
            List<UUID> without = players.subList(withPearl, players.size()).stream().map(p -> p.player().getUUID()).toList();
            for (int i = 0; i < rx.length; i++) {
                rx[i] = txs[rest.get(i)];
                rz[i] = tzs[rest.get(i)];
                who[i] = i < without.size() ? -1 - i : pearls + i - players.size();
            }
            int[] flying = java.util.stream.IntStream.range(0, pearls - withPearl).toArray(); // the first NPCs, after the players
            BigDrop.start(
                level, blockTag, ownerId, fresh, drop, slots, without, target.getY() + 1, new BigDrop.Places(rx, rz, who),
                new BigDrop.Places(Arrays.copyOfRange(px, withPearl, pearls), Arrays.copyOfRange(pz, withPearl, pearls), flying), cx, cz, all
            );
            // the terrain they come down on loads first, without the server waiting for it
            double mx = cx;
            double mz = cz;
            double wide = radius;
            Runnable go = () -> throwPearls(level, target.getY(), mx, mz, wide, px, pz, players.subList(0, withPearl), slots, blockTag, ownerId, fresh, drop);
            BigDrop.whenLoaded(level, cx, cz, wide, go);
        } else {
            throwPearls(level, target.getY(), cx, cz, radius, txs, tzs, players, slots, blockTag, ownerId, fresh, drop);
        }
    }

    /** Throws a pearl for each of these places: the players first, then the first NPCs. */
    private static void throwPearls(
        ServerLevel level, int floor, double cx, double cz, double radius, double[] txs, double[] tzs, List<PearlDrop.Target> players, BigDrop.Slots slots,
        String blockTag, String ownerId, boolean fresh, long drop
    ) {
        int n = txs.length;
        WitherCannon.keepLoaded(level, (int) Math.floor(cx), (int) Math.floor(cz), radius + 8.0, 200);
        Vec3[] aims = new Vec3[n];
        // (what's in the middle counts too: the Pearl Drop block itself, when redstone drops around it)
        BigDrop.Middle middle = new BigDrop.Middle(cx, cz, floor + 1);
        Vec3 anywhere = spot(level, cx, cz, middle);
        int highest = Math.max(floor + 1, anywhere == null ? 0 : (int) anywhere.y);
        for (int i = 0; i < n; i++) {
            aims[i] = spot(level, txs[i], tzs[i], middle);
            if (aims[i] != null) {
                highest = Math.max(highest, (int) aims[i].y);
                anywhere = anywhere == null ? aims[i] : anywhere;
            }
        }
        for (int i = 0; i < n; i++) {
            if (aims[i] == null) { // nothing but lava or rock around there: with somebody who has a floor
                aims[i] = anywhere == null ? new Vec3(txs[i], floor + 1, tzs[i]) : anywhere;
            }
        }

        double capHeight = 0.5 * radius / GROW;
        double lowest = Math.max(highest + 1.0, Math.min(highest + RISE, level.getMaxY() - 1.0 - capHeight));
        lowest = freeAbove(level, new Vec3(cx, highest, cz), lowest);
        Vec3[] starts = new Vec3[n];
        int[] ticks = new int[n];
        double wave = WAVE_TICKS * Math.min(1.0, radius / WAVE_RADIUS);
        int blocked = 0;
        boolean[] reaches = new boolean[n];
        for (int i = 0; i < n; i++) {
            double dx = aims[i].x - cx;
            double dz = aims[i].z - cz;
            double out = radius <= 0.0 ? 0.0 : Math.min(1.0, Math.hypot(dx, dz) / radius); // 0 in the middle, 1 at the edge
            starts[i] = new Vec3(cx + dx / GROW, lowest + capHeight * (1.0 - Math.sqrt(1.0 - out * out)), cz + dz / GROW);
            ticks[i] = FLIGHT_TICKS + (int) Math.round(wave * out * out);
            reaches[i] = reaches(level, starts[i], aims[i], fall(starts[i].y - aims[i].y, ticks[i]), true);
            blocked += reaches[i] ? 0 : 1;
        }
        List<ThrownEnderpearl> pearls = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            // one that would hit something on its way falls straight down onto its own spot: nothing is between those
            Vec3 at = reaches[i] && blocked <= n * MAX_BLOCKED ? starts[i]
                : new Vec3(aims[i].x, freeAbove(level, aims[i], starts[i].y), aims[i].z);
            ThrownEnderpearl pearl = new ThrownEnderpearl(EntityTypes.ENDER_PEARL, level);
            pearl.setPos(at.x, at.y, at.z);
            pearl.setDeltaMovement(velocity(at, aims[i], fall(at.y - aims[i].y, ticks[i])));
            pearl.addTag(PEARL_TAG);
            // the players first, then the NPCs
            if (i < players.size()) {
                pearl.addTag("solsmod_pd:" + players.get(i).player().getUUID());
            } else {
                int npc = i - players.size();
                pearl.addTag("solsmod_pd_npc:" + slots.get(npc).id());
                pearl.addTag("solsmod_pd_name:" + slots.nameTag(npc));
                pearl.addTag(NpcDrops.DROP_PREFIX + drop);
                pearl.addTag(blockTag);
                pearl.addTag("solsmod_pd_owner:" + ownerId);
                if (fresh) {
                    pearl.addTag("solsmod_pd_fresh");
                }
            }

            pearls.add(pearl);
        }

        pearls.forEach(level::addFreshEntity);
        level.playSound(null, cx, lowest, cz, SoundEvents.ENDER_PEARL_THROW, SoundSource.PLAYERS, 1.5F, 0.6F);
    }

    /** How long a pearl takes for this fall: this many ticks, or less when it would have to be thrown up first to take that long. */
    private static int fall(double height, int most) {
        double fallen = 0.0;
        double speed = 0.0;
        for (int t = 1; t < most; t++) {
            speed = (speed + GRAVITY) * DRAG;
            fallen += speed;
            if (fallen >= height) {
                return t;
            }
        }
        return most;
    }

    /**
     * Where somebody who comes down here stands. In a world with a roof (the nether) that's the floor nearest to this height
     * that isn't in lava, not the top of the roof (unless this height is up there, or there's no floor at all).
     */
    static int ground(ServerLevel level, int x, int z, int near) {
        int top = level.getHeight(Types.MOTION_BLOCKING_NO_LEAVES, x, z);
        if (!underRoof(level, near)) {
            return top;
        }
        int floor = openFloor(level, x, z, near, FLOOR_REACH[0]);
        if (floor == NO_FLOOR) {
            floor = floorNear(level, x, z, near, level.getHeight());
        }
        return floor == NO_FLOOR ? top : floor;
    }

    /**
     * The floor in this same cave: straight down from this height with nothing in between, or on top of the rock when this height is
     * inside it. NO_FLOOR when that's further than this, or over lava: a floor right below the lava is another cave.
     */
    static int openFloor(ServerLevel level, int x, int z, int near, int reach) {
        int top = level.getHeight(Types.MOTION_BLOCKING_NO_LEAVES, x, z);
        boolean up = isSolid(level, x, near, z);
        for (int d = 0; d <= reach; d++) {
            int y = up ? near + d : near - d;
            if (y >= top || y <= level.getMinY()) {
                return NO_FLOOR;
            }
            if (isFloor(level, x, y, z)) {
                return y;
            }
            if (isSolid(level, x, y, z) != up || !level.getFluidState(new BlockPos(x, y, z)).isEmpty()) {
                return NO_FLOOR;
            }
        }
        return NO_FLOOR;
    }

    private static boolean isSolid(ServerLevel level, int x, int y, int z) {
        BlockPos at = new BlockPos(x, y, z);
        return !level.getBlockState(at).getCollisionShape(level, at).isEmpty();
    }

    /** The floor under the roof that's nearest to this height, at most this far up or down, or NO_FLOOR. */
    static int floorNear(ServerLevel level, int x, int z, int near, int reach) {
        int top = level.getHeight(Types.MOTION_BLOCKING_NO_LEAVES, x, z);
        for (int d = 0; d <= reach; d++) {
            if (near - d < top && isFloor(level, x, near - d, z)) {
                return near - d;
            }
            if (near + d < top && isFloor(level, x, near + d, z)) {
                return near + d;
            }
        }
        return NO_FLOOR;
    }

    /** Whether a drop that's aimed at this height is under a roof (the nether's), not on top of it. */
    public static boolean underRoof(ServerLevel level, int near) {
        return level.dimensionType().hasCeiling() && near < level.getMinY() + level.dimensionType().logicalHeight();
    }

    /**
     * The place on the ground for somebody who should land here. Under a roof, one over lava or in solid rock moves towards the
     * middle of the drop, to where there is a floor: they'd end up in another cave, or on the roof. Null when there's none.
     */
    static Vec3 spot(ServerLevel level, double x, double z, BigDrop.Middle middle) {
        if (!underRoof(level, middle.near())) {
            return new Vec3(x, level.getHeight(Types.MOTION_BLOCKING_NO_LEAVES, (int) Math.floor(x), (int) Math.floor(z)), z);
        }
        double far = Math.hypot(middle.x() - x, middle.z() - z);
        for (int reach : FLOOR_REACH) { // a floor beside it rather than one far above or below
            for (int k = 0; k <= Math.min(BigDrop.PEARL_RADIUS, Math.ceil(far)); k++) {
                double part = far == 0.0 ? 0.0 : Math.min(1.0, k / far);
                double px = x + (middle.x() - x) * part;
                double pz = z + (middle.z() - z) * part;
                if (level.getChunkSource().getChunkNow((int) Math.floor(px) >> 4, (int) Math.floor(pz) >> 4) == null) {
                    break;
                }
                int floor = reach == FLOOR_REACH[0] ? openFloor(level, (int) Math.floor(px), (int) Math.floor(pz), middle.near(), reach)
                    : floorNear(level, (int) Math.floor(px), (int) Math.floor(pz), middle.near(), reach);
                if (floor != NO_FLOOR) {
                    return new Vec3(px, floor, pz);
                }
            }
        }
        return null;
    }

    /** spot() for what's dropped from outside this package (Orbital Strike's mobs), aimed at (cx, near, cz). */
    public static Vec3 spot(ServerLevel level, double x, double z, double cx, double cz, int near) {
        return spot(level, x, z, new BigDrop.Middle(cx, cz, near));
    }

    /** Whether there's something to stand on under this block, and room to stand in it. */
    private static boolean isFloor(ServerLevel level, int x, int y, int z) {
        BlockPos at = new BlockPos(x, y, z);
        return y > level.getMinY() && !level.getBlockState(at.below()).getCollisionShape(level, at.below()).isEmpty() && level.getFluidState(at).isEmpty()
            && level.getBlockState(at).getCollisionShape(level, at).isEmpty() && level.getBlockState(at.above()).getCollisionShape(level, at.above()).isEmpty();
    }

    /** How far up it's free above this place, at most to this height. */
    public static double freeAbove(ServerLevel level, Vec3 from, double most) {
        HitResult hit = clip(level, from.add(0.0, 0.1, 0.0), new Vec3(from.x, most, from.z));
        return hit.getType() == Type.MISS ? most : Math.max(from.y + 0.5, hit.getLocation().y - 0.5);
    }

    /** Flies a pearl's whole way tick by tick, as it will really move, to see if it stops short of its spot. A drop's own pearls get past leaves. */
    static boolean reaches(ServerLevel level, Vec3 start, Vec3 aim, int ticks, boolean pastLeaves) {
        Vec3 pos = start;
        Vec3 speed = velocity(start, aim, ticks);
        for (int t = 0; t < ticks; t++) {
            speed = speed.add(0.0, -GRAVITY, 0.0).scale(DRAG);
            Vec3 next = pos.add(speed);
            HitResult hit = pastLeaves ? clip(level, pos, next)
                : level.clipIncludingBorder(new ClipContext(pos, next, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, CollisionContext.empty()));
            if (hit.getType() != Type.MISS) {
                // a stop on the ground near the spot counts (a step, a slope); a wall beside it doesn't
                Vec3 at = hit.getLocation();
                return Math.abs(at.y - aim.y) <= CLOSE_ENOUGH_DOWN && Math.hypot(at.x - aim.x, at.z - aim.z) <= CLOSE_ENOUGH;
            }
            pos = next;
        }
        return true;
    }

    /**
     * Where a drop's pearl hits a block on its way from one point to the next: solid blocks only. Leaves don't stop
     * it, so a spot under a canopy is reached (the pearl's own flight uses this too, see PearlDropLeavesMixin).
     */
    public static HitResult clip(Level level, Vec3 from, Vec3 to) {
        return level.clipIncludingBorder(new PastLeaves(from, to));
    }

    private static final class PastLeaves extends ClipContext {
        PastLeaves(Vec3 from, Vec3 to) {
            super(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, CollisionContext.empty());
        }

        @Override
        public VoxelShape getBlockShape(BlockState state, BlockGetter level, BlockPos pos) {
            return state.is(BlockTags.LEAVES) ? Shapes.empty() : super.getBlockShape(state, level, pos);
        }
    }

    /** The speed that takes a thrown pearl from one point to another in this many ticks (with its gravity and drag). */
    static Vec3 velocity(Vec3 from, Vec3 to, int ticks) {
        double fall = 0.0;
        double sink = 0.0;
        double reach = 0.0;
        double drag = 1.0;
        for (int t = 0; t < ticks; t++) {
            sink = (sink - GRAVITY) * DRAG;
            fall += sink;
            drag *= DRAG;
            reach += drag;
        }
        return new Vec3((to.x - from.x) / reach, (to.y - from.y - fall) / reach, (to.z - from.z) / reach);
    }

    public static void land(ThrownEnderpearl pearl, HitResult hit) {
        if (pearl.level() instanceof ServerLevel level) {
            UUID var13 = null;
            String npcId = null;
            String npcName = null;
            String blockTag = null;
            boolean fresh = pearl.entityTags().contains("solsmod_pd_fresh");
            List<String> kept = pearl.entityTags().stream().filter(t -> t.startsWith(NPC_OWNER_PREFIX) || t.startsWith(NpcDrops.DROP_PREFIX)).toList();

            for (String t : pearl.entityTags()) {
                if (t.startsWith("solsmod_pd:")) {
                    try {
                        var13 = UUID.fromString(t.substring("solsmod_pd:".length()));
                    } catch (IllegalArgumentException var12) {
                    }
                } else if (t.startsWith("solsmod_pd_npc:")) {
                    npcId = t.substring("solsmod_pd_npc:".length());
                } else if (t.startsWith("solsmod_pd_name:")) {
                    npcName = t.substring("solsmod_pd_name:".length());
                } else if (t.startsWith("solsmod_pd_block:")) {
                    blockTag = t;
                }
            }

            Vec3 at = landingSpot(level, pearl.position(), hit);
            pearl.discard();
            if (npcId != null && npcName != null) {
                String id = npcId;
                String name = npcName;
                String block = blockTag;
                PearlDropBlockEntity from = block != null && blockFromTag(level, block) instanceof PearlDropBlockEntity be ? be : null;
                spawnNpc(level, at, id, name, block, from, fresh, kept);
                level.playSound(null, at.x, at.y, at.z, SoundEvents.PLAYER_TELEPORT, SoundSource.PLAYERS, 1.0F, 1.0F);
            } else if (var13 != null) {
                landPlayer(level, var13, at);
            }
        }
    }

    static void landPlayer(ServerLevel level, UUID id, Vec3 at) {
        ServerPlayer member = level.getServer().getPlayerList().getPlayer(id);
        if (member != null && member.isAlive() && !dev.stone.solsmod.sub.Freeze.is(member)) {
            member.stopRiding();
            member.teleport(new TeleportTransition(level, at, Vec3.ZERO, member.getYRot(), member.getXRot(), Set.of(), TeleportTransition.DO_NOTHING));
            member.resetFallDistance();
            level.playSound(null, at.x, at.y, at.z, SoundEvents.PLAYER_TELEPORT, SoundSource.PLAYERS, 1.0F, 1.0F);
        }
    }

    /** Where a pearl falling straight down here lands (its chunk is loaded), or null in the void and over lava. */
    static Vec3 landingFrom(ServerLevel level, double x, double z, BigDrop.Middle middle) {
        Vec3 spot = spot(level, x, z, middle);
        if (spot == null) {
            return null;
        }
        HitResult hit = clip(level, spot.add(0.0, 1.0, 0.0), new Vec3(spot.x, level.getMinY() - 1.0, spot.z));
        return hit.getType() == Type.MISS ? null : landingSpot(level, hit.getLocation(), hit);
    }

    private static Vec3 landingSpot(ServerLevel level, Vec3 at, HitResult hit) {
        if (hit instanceof BlockHitResult bh && hit.getType() == Type.BLOCK) {
            Vec3 loc = bh.getLocation();

            at = switch (bh.getDirection()) {
                case UP -> loc;
                case DOWN -> loc.subtract(0.0, 1.85, 0.0);
                default -> loc.add(bh.getDirection().getStepX() * 0.31, -0.5, bh.getDirection().getStepZ() * 0.31);
            };
            at = onSurface(level, at);
        }

        if (fits(level, at)) {
            return at;
        } else {
            for (int up = 1; up <= 16; up++) {
                Vec3 p = at.add(0.0, up * 0.5, 0.0);
                if (fits(level, p)) {
                    return p;
                }
            }

            for (int r = 1; r <= 3; r++) {
                for (int dx = -r; dx <= r; dx++) {
                    for (int dz = -r; dz <= r; dz++) {
                        for (int upx = 0; upx <= 6; upx++) {
                            Vec3 p = new Vec3(Math.floor(at.x) + dx + 0.5, Math.floor(at.y) + upx, Math.floor(at.z) + dz + 0.5);
                            if (fits(level, p) && !level.noCollision(new AABB(p.x - 0.3, p.y - 0.1, p.z - 0.3, p.x + 0.3, p.y, p.z + 0.3))) {
                                return p;
                            }
                        }
                    }
                }
            }

            return at;
        }
    }

    /**
     * Feet that are inside a block's collision shape (a slab, a stair, a side hit's offset point) are lifted to
     * the top of that shape under them, so the NPC stands on the surface instead of sinking into it. Feet that
     * already fit (air, a ladder, an open door) are left alone.
     */
    public static Vec3 onSurface(ServerLevel level, Vec3 feet) {
        // (exactly: a pearl can end a thousandth of a block inside the ground, and whoever stands there sinks all the way in)
        if (fits(level, feet.subtract(0.0, 0.009999, 0.0))) {
            return feet;
        }
        BlockPos pos = BlockPos.containing(feet.x, feet.y, feet.z);
        double lx = feet.x - pos.getX();
        double lz = feet.z - pos.getZ();
        double top = Double.NEGATIVE_INFINITY;
        for (AABB box : level.getBlockState(pos).getCollisionShape(level, pos).toAabbs()) {
            if (lx >= box.minX && lx <= box.maxX && lz >= box.minZ && lz <= box.maxZ) {
                top = Math.max(top, box.maxY);
            }
        }
        if (top == Double.NEGATIVE_INFINITY) {
            return feet;
        }
        double y = pos.getY() + top;
        return feet.y < y ? new Vec3(feet.x, y, feet.z) : feet;
    }

    private static boolean fits(ServerLevel level, Vec3 feet) {
        AABB body = new AABB(feet.x - 0.3, feet.y + 0.01, feet.z - 0.3, feet.x + 0.3, feet.y + 1.8, feet.z + 0.3);
        // looking for boats and shulkers in the way means going through every NPC around: not in a crowd
        return NpcCrowd.on() ? level.noBlockCollision(null, body) : level.noCollision(body);
    }

    public static String blockTag(ServerLevel level, BlockPos pos) {
        return "solsmod_pd_block:" + level.dimension().identifier() + "|" + pos.getX() + "|" + pos.getY() + "|" + pos.getZ();
    }

    static Mannequin spawnNpc(
        ServerLevel level, Vec3 at, String slotId, String nameTag, String blockTag, PearlDropBlockEntity be, boolean fresh, List<String> tags
    ) {
        int bar = nameTag.lastIndexOf(124);
        String name = bar < 0 ? nameTag : nameTag.substring(0, bar);
        boolean skin = bar >= 0 && nameTag.substring(bar + 1).equals("skin");
        Mannequin npc = new Mannequin(EntityTypes.MANNEQUIN, level);
        npc.setCustomName(Component.literal(name));
        npc.setCustomNameVisible(true);
        if (skin && name.matches("[A-Za-z0-9_]{1,16}")) {
            npc.setComponent(DataComponents.PROFILE, ResolvableProfile.createUnresolved(name));
        }

        float yaw = level.getRandom().nextFloat() * 360.0F;
        npc.snapTo(at.x, at.y, at.z, yaw, 0.0F);
        npc.setYHeadRot(yaw);
        npc.setYBodyRot(yaw);
        npc.addTag("solsmod_npc");
        if (fresh) {
            npc.addTag("solsmod_pd_fresh");
        }

        if (be != null) {
            if (be.isRandomNames()) {
                npc.setCustomName(Component.literal(randomName(slotId)));
                ((dev.stone.solsmod.mixin.MannequinInvoker) npc).solsmod$setHideDescription(true);
            } else if (be.getNpcName() != null) {
                npc.setCustomName(Component.literal(be.getNpcName()));
            }
            if (be.getSkinName() != null) {
                ResolvableProfile look;
                if (be.isLockSkin() && be.getSkinTextures() != null) {
                    // the skin exactly as it was when it was picked
                    com.mojang.authlib.properties.PropertyMap props = new com.mojang.authlib.properties.PropertyMap(
                        com.google.common.collect.ImmutableMultimap.of("textures",
                            new com.mojang.authlib.properties.Property("textures", be.getSkinTextures(), be.getSkinSignature())));
                    java.util.UUID id = be.getSkinId() != null ? be.getSkinId() : java.util.UUID.nameUUIDFromBytes(be.getSkinName().getBytes());
                    look = ResolvableProfile.createResolved(new com.mojang.authlib.GameProfile(id, be.getSkinName(), props));
                } else {
                    // their current skin
                    ServerPlayer source = be.getSkinId() == null ? null : level.getServer().getPlayerList().getPlayer(be.getSkinId());
                    look = source != null ? ResolvableProfile.createResolved(source.getGameProfile())
                        : be.getSkinId() != null ? ResolvableProfile.createUnresolved(be.getSkinId()) : ResolvableProfile.createUnresolved(be.getSkinName());
                }
                npc.setComponent(DataComponents.PROFILE, look);
            }
            for (int i = 0; i < NpcGearMenu.SLOTS.length; i++) {
                ItemStack g = be.getGear().get(i);
                if (!g.isEmpty()) {
                    npc.setItemSlot(NpcGearMenu.SLOTS[i], g.copy());
                }
            }

            NpcInventory.set(npc, be.getInventory());
        }

        npc.addTag("solsmod_pd_npc:" + slotId);
        tags.forEach(npc::addTag);
        if (blockTag != null) {
            npc.addTag(blockTag);
        }

        level.addFreshEntity(npc);
        return npc;
    }

    /**
     * A random-looking 12-14 character username (letters and digits). The same NPC slot always gets the same one,
     * so an NPC keeps "its" name from drop to drop.
     */
    static String randomName(String slotId) {
        java.util.Random r = new java.util.Random(slotId.hashCode() * 0x9E3779B97F4A7C15L);
        String chars = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789";
        int len = 12 + r.nextInt(3);
        StringBuilder b = new StringBuilder(len);
        for (int i = 0; i < len; i++) {
            b.append(chars.charAt(r.nextInt(chars.length())));
        }
        return b.toString();
    }

    /** These worlds are put back from a backup, before they load: drops that were still landing in them stop. */
    public static void restored(MinecraftServer server, Set<Identifier> worlds) {
        BigDrop.forget(server, worlds);
        PortalBlocks.forget(server, worlds);
    }

    static BlockEntity blockFromTag(ServerLevel any, String blockTag) {
        try {
            String[] parts = blockTag.substring("solsmod_pd_block:".length()).split("\\|");
            ServerLevel bl = any.getServer().getLevel(ResourceKey.create(Registries.DIMENSION, Identifier.parse(parts[0])));
            BlockPos pos = new BlockPos(Integer.parseInt(parts[1]), Integer.parseInt(parts[2]), Integer.parseInt(parts[3]));
            if (bl == null) {
                return null;
            } else {
                bl.getChunk(pos);
                return bl.getBlockEntity(pos);
            }
        } catch (RuntimeException var5) {
            return null;
        }
    }

    private static void onNpcDeath(Mannequin npc, ServerLevel level) {
        MinecraftServer server = level.getServer();
        OrbitalStrikeConfig config = OrbitalStrikeWemmbuMod.getConfig();
        Component message = DEATH_MESSAGES.remove(npc.getUUID());
        tell(npc, level, message != null ? message : npc.getCombatTracker().getDeathMessage());

        for (EquipmentSlot slot : NpcGearMenu.SLOTS) {
            ItemStack worn = npc.getItemBySlot(slot);
            if (!worn.isEmpty() && !config.isNpcDropItems()) {
                npc.setItemSlot(slot, ItemStack.EMPTY);
            } else if (!worn.isEmpty()) {
                npc.spawnAtLocation(level, worn.copy());
                npc.setItemSlot(slot, ItemStack.EMPTY);
            }
        }

        List<ItemStack> carried = NpcInventory.of(npc);

        for (int i = 0; i < carried.size(); i++) {
            if (!carried.get(i).isEmpty() && config.isNpcDropItems()) {
                npc.spawnAtLocation(level, carried.get(i).copy());
            }

            carried.set(i, ItemStack.EMPTY);
        }

        DeathBanHandler.playDeathSound(npc);
        if (config.isDeathBanEnabled()) {
            if (npc.entityTags().contains("solsmod_pd_fresh")) {
                sayLeft(npc, level, config);
            } else {
                UUID slotx = null;

                for (String t : npc.entityTags()) {
                    if (t.startsWith("solsmod_pd_npc:")) {
                        try {
                            slotx = UUID.fromString(t.substring("solsmod_pd_npc:".length()));
                        } catch (IllegalArgumentException var12) {
                        }
                    }
                }

                if (slotx != null) {
                    NpcBanData bans = NpcBanData.get(server);
                    int deaths = bans.addDeath(slotx);
                    if (deaths >= config.getDeathsUntilBan()) {
                        String duration = config.getBanDuration();
                        if (duration.equals("-2")) {
                            bans.resetDeaths(slotx);
                        } else {
                            long ms = config.parseBanDurationToMillis(duration);
                            bans.ban(slotx, ms > 0L ? Instant.now().plusMillis(ms).toEpochMilli() : -1L);
                        }

                        sayLeft(npc, level, config);
                    }
                }
            }
        }
    }

    private static void sayLeft(final Mannequin npc, final ServerLevel level, OrbitalStrikeConfig config) {
        final Component left = Component.translatable("multiplayer.player.left", npc.getDisplayName()).withStyle(ChatFormatting.YELLOW);
        OrbitalStrikeWemmbuMod.DELAYS.schedule(new TimerTask() {
            @Override
            public void run() {
                level.getServer().execute(() -> PearlDrop.tell(npc, level, left));
            }
        }, Math.max(100L, config.getBanDelay() * 1000L));
    }

    private static void tell(LivingEntity npc, ServerLevel level, Component message) {
        OrbitalStrikeConfig config = OrbitalStrikeWemmbuMod.getConfig();
        if (config.isProximityMessagesEnabled()) {
            for (ServerPlayer p : level.players()) {
                if (p.position().distanceTo(npc.position()) <= config.getProximityRange()) {
                    p.sendSystemMessage(message);
                }
            }
        } else {
            level.getServer().getPlayerList().broadcastSystemMessage(message, false);
        }
    }

    private PearlDrop() {
    }

    record Target(Entity player, PearlDropBlockEntity.NpcSlot npc) {
    }
}
