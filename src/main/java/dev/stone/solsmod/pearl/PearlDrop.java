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
    /** On a pearl still in the beam: when to break out and which spot to go for (saved with it, so restarts keep it). */
    public static final String AIM_PREFIX = "solsmod_pd_aim:";
    /** The beam starts this high above and this far towards the thrower from where it fans out... */
    private static final double BEAM_RISE = 56.0;
    private static final double BEAM_RUN = 31.5;
    /** ...which is this far to the thrower's side of the drop, at least this high (higher for wide drops). */
    private static final double FAN_RUN = 13.5;
    private static final double FAN_RISE = 24.0;
    /** With more than this part of the pearls blocked, the stream comes from straight above. */
    private static final double MAX_BLOCKED = 0.1;
    /** A pearl that stops this near its spot (a step, a slope) counts as there: this far across and this far up or down. */
    private static final double CLOSE_ENOUGH = 4.0;
    private static final double CLOSE_ENOUGH_DOWN = 1.5;
    /** The stream leaves over this long, so the drop lands as a wave. */
    private static final int STREAM_TICKS = 40;
    public static final int BEAM_TICKS = 30;
    private static final int FAN_TICKS = 20;
    private static final double GRAVITY = 0.03;
    private static final double DRAG = 0.99F;
    private static final Map<String, Integer> COUNTS = new HashMap<>();
    public static final String ROD_NAME = "Pearl Drop Rod";
    private static final Map<UUID, Component> DEATH_MESSAGES = new HashMap<>();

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
            if (!LATER.isEmpty()) {
                LATER.removeIf(l -> {
                    if (l.level().getGameTime() < l.at()) {
                        return false;
                    }
                    launch(l.level(), l.pearl(), l.aim());
                    return true;
                });
            }
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            // nothing gets lost on a restart: waiting pearls are let go now (they're saved and land after it)
            BigDrop.throwWaiting();
            for (Later l : LATER) {
                launch(l.level(), l.pearl(), l.aim());
            }
            LATER.clear();
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> COUNTS.clear());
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
                List<PearlDrop.Target> targets = new ArrayList<>();
                int offline = 0;

                for (UUID id : be.getMembers()) {
                    ServerPlayer p = server.getPlayerList().getPlayer(id);
                    if (p != null && p.isAlive()) {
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
                    puller.sendOverlayMessage(
                        Component.literal("Nobody to drop: linked players are offline and NPCs are death-banned (or none are linked)")
                            .withStyle(ChatFormatting.RED)
                    );
                } else {
                    String blockTag = "solsmod_pd_block:"
                        + blockLevel.dimension().identifier()
                        + "|"
                        + blockPos.getX()
                        + "|"
                        + blockPos.getY()
                        + "|"
                        + blockPos.getZ();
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
                    ServerLevel dropLevel = spots.isEmpty() ? puller.level() : blockLevel;
                    BlockPos aim = spots.isEmpty() ? OrbitalStrikeLogic.aimOrSelf(puller, 1000.0) : centre(blockLevel, spots);
                    boolean portals = be.isPortalDrop() && total <= BigDrop.FROM
                        && spots.stream().allMatch(s -> Math.hypot(SpawnMap.x(s) - aim.getX(), SpawnMap.z(s) - aim.getZ()) <= BigDrop.PEARL_RADIUS);
                    if (portals) {
                        PortalDrop.start(dropLevel, aim, targets.subList(0, players), slots, blockTag, puller.getUUID().toString(), fresh,
                            NpcDrops.next(server), spots);
                    } else {
                        drop(dropLevel, aim, targets.subList(0, players), slots, blockTag, puller.getUUID().toString(), fresh, spots);
                    }
                    String extra = (offline > 0 ? ", " + offline + " offline" : "")
                        + (banned > 0 ? ", " + banned + " NPC" + (banned == 1 ? "" : "s") + " death-banned" : "");
                    puller.sendOverlayMessage(
                        Component.literal((portals ? "Portal drop: " + String.format("%,d", total) + " coming"
                            : "Dropped " + String.format("%,d", total) + (total == 1 ? " pearl" : " pearls")
                                + (be.isPortalDrop() ? " (too big for portals)" : "")) + extra)
                            .withStyle(ChatFormatting.LIGHT_PURPLE)
                    );
                }
            }
        }
    }

    /** The middle of the picked spawn spots, on the ground. */
    private static BlockPos centre(ServerLevel level, List<Long> spots) {
        long sx = 0;
        long sz = 0;
        for (long s : spots) {
            sx += SpawnMap.x(s);
            sz += SpawnMap.z(s);
        }
        int x = (int) Math.floorDiv(sx, spots.size());
        int z = (int) Math.floorDiv(sz, spots.size());
        return new BlockPos(x, SpawnMap.height(level, x, z) - 1, z);
    }

    /**
     * Drops these players and NPCs. Up to BigDrop.PEARLS get a pearl each; of more than that (or a drop too wide to
     * reach from one stream) the pearls take the middle, players first, and everyone else lands around them right after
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
                level, blockTag, ownerId, fresh, drop, slots, without, new BigDrop.Places(rx, rz, who),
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
        // one tight stream flies in from the thrower's side, then fans out to everyone's own spot just above the ground
        int[] grounds = new int[n];
        int highest = floor + 1;
        for (int i = 0; i < n; i++) {
            grounds[i] = level.getHeight(Types.MOTION_BLOCKING_NO_LEAVES, (int)Math.floor(txs[i]), (int)Math.floor(tzs[i]));
            highest = Math.max(highest, grounds[i]);
        }

        Vec3 from = towardsThrower(level, ownerId, cx, cz);
        // a wide drop fans out higher up, so the outer pearls don't skim in almost flat
        double splitY = Math.min(highest + Math.max(FAN_RISE, radius), level.getMaxY() - 1.0);
        double startY = Math.min(splitY + BEAM_RISE, level.getMaxY() - 1.0);
        Vec3 split = new Vec3(cx + from.x * FAN_RUN, splitY, cz + from.z * FAN_RUN);
        Vec3 start = split.add(from.x * BEAM_RUN, startY - splitY, from.z * BEAM_RUN);
        // the pearls have nobody's own chunk loading, so the whole way in stays loaded while they fly
        for (double f = 0.0; f <= 1.0; f += 0.25) {
            Vec3 along = start.lerp(new Vec3(cx, splitY, cz), f);
            WitherCannon.keepLoaded(level, (int) Math.floor(along.x), (int) Math.floor(along.z), 16.0, 300);
        }
        java.util.Random random = new java.util.Random();
        Vec3[] aims = new Vec3[n];
        Vec3[] jitter = new Vec3[n];
        for (int i = 0; i < n; i++) {
            aims[i] = new Vec3(txs[i], grounds[i], tzs[i]);
            jitter[i] = new Vec3(random.nextDouble() * 3.0 - 1.5, random.nextDouble() * 3.0 - 1.5, random.nextDouble() * 3.0 - 1.5);
        }
        boolean[] reaches = reaches(level, start, split, jitter, aims);
        if (blocked(reaches) > n * MAX_BLOCKED) {
            // a cliff or tower is in the way: the stream comes in from straight above instead
            split = new Vec3(cx, splitY, cz);
            start = new Vec3(cx, startY, cz);
            reaches = reaches(level, start, split, jitter, aims);
        }
        List<ThrownEnderpearl> pearls = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            // one that would still hit something on its way falls straight down onto its own spot: nothing is above that
            Vec3 at = reaches[i] ? start : new Vec3(txs[i], startY, tzs[i]);
            Vec3 beam = reaches[i] ? split.add(jitter[i]) : new Vec3(txs[i], splitY, tzs[i]);
            ThrownEnderpearl pearl = new ThrownEnderpearl(EntityTypes.ENDER_PEARL, level);
            pearl.setPos(at.x, at.y, at.z);
            pearl.setDeltaMovement(velocity(at, beam, BEAM_TICKS));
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

        List<Integer> turns = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            turns.add(i);
        }
        java.util.Collections.shuffle(turns, random);
        for (int i = 0; i < n; i++) {
            int wait = turns.get(i) * STREAM_TICKS / n;
            if (wait == 0) {
                launch(level, pearls.get(i), aims[i]);
            } else {
                LATER.add(new Later(level, level.getGameTime() + wait, pearls.get(i), aims[i]));
            }
        }

        level.playSound(null, start.x, start.y, start.z, SoundEvents.ENDER_PEARL_THROW, SoundSource.PLAYERS, 1.5F, 0.6F);
    }

    /** Flat direction from the drop towards whoever threw it (north if they're right on it or elsewhere). */
    private static Vec3 towardsThrower(ServerLevel level, String ownerId, double cx, double cz) {
        ServerPlayer owner = level.getServer().getPlayerList().getPlayer(UUID.fromString(ownerId));
        if (owner != null && owner.level() == level) {
            Vec3 flat = new Vec3(owner.getX() - cx, 0.0, owner.getZ() - cz);
            if (flat.lengthSqr() < 4.0) {
                flat = new Vec3(-owner.getLookAngle().x, 0.0, -owner.getLookAngle().z);
            }
            if (flat.lengthSqr() > 1.0E-4) {
                return flat.normalize();
            }
        }
        return new Vec3(0.0, 0.0, -1.0);
    }

    /** For each pearl of a stream, whether it gets to its own spot. */
    private static boolean[] reaches(ServerLevel level, Vec3 start, Vec3 split, Vec3[] jitter, Vec3[] aims) {
        boolean[] reaches = new boolean[aims.length];
        for (int i = 0; i < aims.length; i++) {
            reaches[i] = reaches(level, start, split.add(jitter[i]), aims[i]);
        }
        return reaches;
    }

    private static int blocked(boolean[] reaches) {
        int blocked = 0;
        for (boolean r : reaches) {
            if (!r) {
                blocked++;
            }
        }
        return blocked;
    }

    /** Flies a pearl's whole way (beam and fan) tick by tick, as it will really move, to see if it stops short of its spot. */
    private static boolean reaches(ServerLevel level, Vec3 start, Vec3 split, Vec3 aim) {
        Vec3 pos = start;
        Vec3 speed = velocity(start, split, BEAM_TICKS);
        for (int t = 0; t < BEAM_TICKS + FAN_TICKS; t++) {
            if (t == BEAM_TICKS) {
                speed = velocity(pos, aim, FAN_TICKS);
            }
            speed = speed.add(0.0, -GRAVITY, 0.0).scale(DRAG);
            Vec3 next = pos.add(speed);
            HitResult hit = clip(level, pos, next);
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
    private static Vec3 velocity(Vec3 from, Vec3 to, int ticks) {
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

    private static void launch(ServerLevel level, ThrownEnderpearl pearl, Vec3 aim) {
        // it's looked at before it moves, and its first move is in the next tick
        pearl.addTag(AIM_PREFIX + (level.getGameTime() + BEAM_TICKS + 1L) + ":" + aim.x + ":" + aim.y + ":" + aim.z);
        level.addFreshEntity(pearl);
    }

    /** Each tick of a drop's pearl: once its time in the beam is over it breaks out towards its own spot. */
    public static void steer(ThrownEnderpearl pearl) {
        for (String tag : pearl.entityTags()) {
            if (tag.startsWith(AIM_PREFIX)) {
                String[] aim = tag.substring(AIM_PREFIX.length()).split(":");
                if (pearl.level().getGameTime() >= Long.parseLong(aim[0])) {
                    Vec3 to = new Vec3(Double.parseDouble(aim[1]), Double.parseDouble(aim[2]), Double.parseDouble(aim[3]));
                    pearl.setDeltaMovement(velocity(pearl.position(), to, FAN_TICKS));
                    pearl.needsSync = true;
                    pearl.removeTag(tag);
                }
                return;
            }
        }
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
        if (member != null && member.isAlive()) {
            member.stopRiding();
            member.teleport(new TeleportTransition(level, at, Vec3.ZERO, member.getYRot(), member.getXRot(), Set.of(), TeleportTransition.DO_NOTHING));
            member.resetFallDistance();
            level.playSound(null, at.x, at.y, at.z, SoundEvents.PLAYER_TELEPORT, SoundSource.PLAYERS, 1.0F, 1.0F);
        }
    }

    /** Where a pearl falling straight down here lands (its chunk is loaded), or null in the void. */
    static Vec3 landingFrom(ServerLevel level, double x, double z) {
        int top = level.getHeight(Types.MOTION_BLOCKING_NO_LEAVES, (int) Math.floor(x), (int) Math.floor(z));
        HitResult hit = clip(level, new Vec3(x, top + 1.0, z), new Vec3(x, level.getMinY() - 1.0, z));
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
        if (fits(level, feet)) {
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

    /** Pearls still to leave: they go out one after another to make the stream. */
    private static final List<Later> LATER = new ArrayList<>();

    static boolean throwing() {
        return !LATER.isEmpty();
    }

    private record Later(ServerLevel level, long at, ThrownEnderpearl pearl, Vec3 aim) {
    }

    record Target(Entity player, PearlDropBlockEntity.NpcSlot npc) {
    }
}
