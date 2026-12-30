package dev.stone.solsmod.sub;

import dev.stone.solsmod.PlayerLeaves;
import com.zack858.orbitalstrikewemmbu.OrbitalStrikeCommands;
import com.zack858.orbitalstrikewemmbu.OrbitalStrikeConfig;
import com.zack858.orbitalstrikewemmbu.OrbitalStrikeWemmbuMod;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import dev.stone.solsmod.galaxy.Galaxy;
import dev.stone.solsmod.galaxy.GalaxyCommands;
import dev.stone.solsmod.galaxy.GalaxyEvents;
import dev.stone.solsmod.SolsMod;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.event.v1.ServerEntityLevelChangeEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseEntityCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.StringTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetHeldSlotPacket;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.Permissions;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.ItemStackWithSlot;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.decoration.Mannequin;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.GameType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.dimension.BuiltinDimensionTypes;
import net.minecraft.world.level.levelgen.FlatLevelSource;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.levelgen.flat.FlatLevelGeneratorSettings;
import net.minecraft.world.level.portal.TeleportTransition;
import net.minecraft.world.level.storage.LevelResource;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.TagValueOutput;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.phys.Vec3;
import xyz.nucleoid.fantasy.Fantasy;
import xyz.nucleoid.fantasy.RuntimeLevelConfig;
import xyz.nucleoid.fantasy.RuntimeLevelHandle;
import xyz.nucleoid.fantasy.util.VoidChunkGenerator;

/**
 * Sub servers: extra worlds inside one Solsmod server (each with its own nether and end, inventories and spawn),
 * a lobby (the main world), join NPCs you punch, /lobby, and a death ban that sends you to the lobby and locks
 * you out of that sub server instead of banning you from the server.
 */
public final class SubServers {
    public static final String LOBBY = "";
    static final String NPC_TAG = "solsmod_sub_npc";
    static final String NPC_SUB = "solsmod_sub=";
    static final String NPC_HOME = "solsmod_home=";

    /** One sub server. */
    static final class Sub {
        final String name;
        final String type;
        final long seed;
        BlockPos spawn;
        RuntimeLevelHandle over;
        RuntimeLevelHandle nether;
        RuntimeLevelHandle end;
        /** Death-banned players (uuid -> name). */
        final Map<UUID, String> locked = new LinkedHashMap<>();
        /** When each death ban ends (epoch ms); missing or 0 = until an op unbans them. */
        final Map<UUID, Long> lockedUntil = new HashMap<>();

        /** Death banned from here right now? (A timed ban that has run out is cleared, and so is one from before the setting became kick only.) */
        boolean isLocked(UUID id) {
            if (!this.locked.containsKey(id)) {
                return false;
            }
            long until = this.lockedUntil.getOrDefault(id, 0L);
            if (until > 0 && System.currentTimeMillis() >= until || SubSettings.of(this.name).isDeathBanKickOnly()) {
                this.locked.remove(id);
                this.lockedUntil.remove(id);
                save();
                return false;
            }
            return true;
        }
        /** Spawn protection: blocks out from spawn (square, all heights) in the overworld; 0 = off. */
        int protect;
        /** Show the locator bar (other players' dots on the XP bar) here. */
        boolean locatorBar = true;
        /** /rtp allowed here, how far from spawn it goes, and whether a player's first join RTPs them to their own spawn. */
        boolean rtp = true;
        int rtpRadius = 100000;
        boolean rtpFirstJoin;
        /** Joining again puts you back where you left (else at your spawn here). */
        boolean returnSpot = true;
        /** Game mode for people coming here (null = the server's default), and whether it's set every time or only the first. */
        GameType gamemode;
        boolean gamemodeAlways;
        /** /home allowed here, and everyone's homes here. */
        boolean homesOn;
        /** Own difficulty (null = the same as the main world's), and the world settings it's applied through. */
        net.minecraft.world.Difficulty difficulty;
        final List<RuntimeLevelConfig> configs = new ArrayList<>();
        final Map<UUID, List<Homes.Home>> playerHomes = new HashMap<>();
        /** Each player's own spawn here, from their first-join RTP. */
        final Map<UUID, BlockPos> homes = new HashMap<>();
        /** Who may join, build and PvP here ("join", "build", "pvp"). */
        final Map<String, SubLock> locks = new LinkedHashMap<>();

        SubLock lock(String what) {
            return this.locks.computeIfAbsent(what, k -> new SubLock());
        }

        Sub(String name, String type, long seed, BlockPos spawn) {
            this.name = name;
            this.type = type;
            this.seed = seed;
            this.spawn = spawn;
        }
    }

    private static final Map<String, Sub> SUBS = new LinkedHashMap<>();
    /** Which group each player's current inventory belongs to. */
    private static final Map<UUID, String> CURRENT = new HashMap<>();
    /** Where each player last stood (for moves we didn't make, like /tp). */
    private static final Map<UUID, Spot> LAST = new HashMap<>();
    /** The group each player died in, until they respawn. */
    private static final Map<UUID, String> DIED_IN = new HashMap<>();
    private static final Set<UUID> MOVING = new HashSet<>();
    /** Death "kicked" from their sub server: back to the lobby on respawn, but free to join again. */
    private static final Set<UUID> KICKED = new HashSet<>();
    /** Players to send to the lobby once their game has loaded the world (just joined). */
    private static final Set<UUID> TO_LOBBY = new HashSet<>();
    private static boolean lobbyMode;
    private static MinecraftServer server;

    record Spot(ResourceKey<Level> dim, Vec3 pos, float yRot, float xRot) {
    }

    // ------------------------------------------------------------------ groups

    /** A vanilla dimension seen from inside a sub server means that sub server's own overworld, nether or end. */
    public static ResourceKey<Level> mapIntoGroup(ResourceKey<Level> dim, Level from) {
        if (!dim.identifier().getNamespace().equals("minecraft")) {
            return dim;
        }
        Sub sub = SUBS.get(groupOf(from));
        if (sub == null || sub.over == null) {
            return dim;
        }
        if (dim.equals(Level.NETHER)) {
            return sub.nether.getRegistryKey();
        }
        if (dim.equals(Level.END)) {
            return sub.end.getRegistryKey();
        }
        return dim.equals(Level.OVERWORLD) ? sub.over.getRegistryKey() : dim;
    }

    static Sub sub(String name) {
        return SUBS.get(name);
    }

    static GameType lobbyGamemode;
    static boolean lobbyGamemodeAlways;

    /** Puts the player in this world's game mode: on their first visit, or every time when set to always (not ops and Builders). */
    static void applyGamemode(ServerPlayer p, String group, boolean first) {
        Sub sub = group.equals(LOBBY) ? null : SUBS.get(group);
        GameType mode = group.equals(LOBBY) ? lobbyGamemode : sub == null ? null : sub.gamemode;
        boolean always = group.equals(LOBBY) ? lobbyGamemodeAlways : sub != null && sub.gamemodeAlways;
        if (mode == null || !(first || always && !protectionExempt(p))) {
            return;
        }
        if (p.gameMode() != mode) {
            p.setGameMode(mode);
        }
    }

    /** Every sub server's name. */
    public static List<String> names() {
        return List.copyOf(SUBS.keySet());
    }

    public static boolean lobbyMode() {
        return lobbyMode;
    }

    /** "" for the lobby (the main worlds), otherwise the sub server's name. */
    public static String groupOf(ResourceKey<Level> dim) {
        Identifier id = dim.identifier();
        if (!id.getNamespace().equals("solsmod") || !id.getPath().startsWith("sub_")) {
            return LOBBY;
        }
        String name = id.getPath().substring(4);
        if (name.endsWith("_nether")) {
            name = name.substring(0, name.length() - 7);
        } else if (name.endsWith("_end")) {
            name = name.substring(0, name.length() - 4);
        }
        return name;
    }

    public static String groupOf(Level level) {
        return groupOf(level.dimension());
    }

    static ResourceKey<Level> key(String name, String suffix) {
        return ResourceKey.create(Registries.DIMENSION, Identifier.fromNamespaceAndPath("solsmod", "sub_" + name + suffix));
    }

    /** Is this player protected-from in the lobby (everyone but ops in creative)? */
    static boolean lobbyLocked(Player player, Level level) {
        if (!lobbyMode || !groupOf(level).equals(LOBBY)) {
            return buildLocked(player, level);
        }
        if (player instanceof ServerPlayer sp && Ranks.has(sp, Ranks.Perm.LOBBY_BUILD)) {
            return false; // builders (and ranks allowed to) can build in the lobby
        }
        return !(player.isCreative() && player instanceof ServerPlayer sp && sp.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER));
    }

    /** May this mob's or player's explosion not break anything because it's in the lobby? One by nobody (an op's strike) still does. */
    public static boolean lobbyBlastBlocked(Level level, Entity by) {
        return lobbyMode && groupOf(level).equals(LOBBY)
            && (by instanceof net.minecraft.world.entity.Mob || by instanceof Player p && lobbyLocked(p, level));
    }

    /** A sub server whose build lock doesn't let this player build. */
    static boolean buildLocked(Player player, Level level) {
        Sub sub = SUBS.get(groupOf(level));
        return sub != null && player instanceof ServerPlayer sp && !sub.lock("build").allows(sp);
    }

    static boolean isOp(Player player) {
        return player instanceof ServerPlayer sp && sp.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER);
    }

    /** Is this spot inside a sub server's spawn protection? */
    public static boolean spawnProtected(Level level, BlockPos pos) {
        if (SUBS.isEmpty()) {
            return false;
        }
        Sub sub = SUBS.get(groupOf(level));
        // a galaxy's station is everyone's, so it's always protected
        int protect = sub == null ? 0 : sub.type.equals("galaxy") ? Math.max(sub.protect, Galaxy.STATION_RADIUS) : sub.protect;
        if (protect <= 0 || sub.over == null || !level.dimension().equals(sub.over.getRegistryKey())) {
            return false;
        }
        long dx = pos.getX() - sub.spawn.getX();
        long dz = pos.getZ() - sub.spawn.getZ();
        return dx * dx + dz * dz <= (long) protect * protect; // a circle around spawn, all heights
    }

    /** Ops and Builders (and higher) can still build in spawn protection. */
    static boolean protectionExempt(Player player) {
        return player instanceof ServerPlayer sp && Ranks.has(sp, Ranks.Perm.SPAWN_BYPASS);
    }

    /** Lobby protection, a sub server's build lock, spawn protection or a planet's shield keeps this player from using blocks here. */
    public static boolean interactBlocked(Player player, Level level, BlockPos pos) {
        return lobbyLocked(player, level) || blockedBySpawn(player, level, pos) || Galaxy.shieldBlocks(player, level, pos);
    }

    static boolean blockedBySpawn(Player player, Level level, BlockPos pos) {
        return spawnProtected(level, pos) && !protectionExempt(player);
    }

    /** May `attacker` hurt the player `victim` here? Lobby: ops only. Sub servers: spawn protection, then their PvP lock. */
    public static boolean pvpAllowed(Player attacker, Player victim) {
        return pvpAllowed(attacker, victim.level(), victim.blockPosition());
    }

    /** The same for anything of another player's that can be shot at, like a spaceship. */
    public static boolean pvpAllowed(Player attacker, Level level, BlockPos pos) {
        if (spawnProtected(level, pos)) {
            return false;
        }
        String g = groupOf(level);
        if (g.equals(LOBBY)) {
            return !lobbyMode || isOp(attacker);
        }
        Sub sub = SUBS.get(g);
        return sub == null || !(attacker instanceof ServerPlayer sp) || sub.lock("pvp").allows(sp);
    }

    // ------------------------------------------------------------------ portals

    /** Where a nether/end portal in a sub server leads: that sub server's own nether, end or overworld. */
    public static ServerLevel portalTarget(MinecraftServer server, ServerLevel from, ResourceKey<Level> wanted) {
        String g = groupOf(from);
        Sub sub = g.equals(LOBBY) ? null : SUBS.get(g);
        if (sub == null || sub.over == null) {
            return server.getLevel(wanted);
        }
        if (sub.type.equals("galaxy")) {
            return null; // no nether or end here
        }
        if (from.dimension().equals(sub.over.getRegistryKey())) {
            return wanted.equals(Level.END) ? sub.end.asLevel() : sub.nether.asLevel();
        }
        return sub.over.asLevel();
    }

    /** Leaving a sub server's end: your bed in that sub server, else its spawn. Null = not a sub end. */
    public static TeleportTransition endExit(ServerLevel from, Entity entity) {
        String g = groupOf(from);
        Sub sub = g.equals(LOBBY) ? null : SUBS.get(g);
        if (sub == null || sub.end == null || !from.dimension().equals(sub.end.getRegistryKey())) {
            return null;
        }
        if (entity instanceof ServerPlayer sp) {
            return sp.findRespawnPositionAndUseSpawnBlock(false, TeleportTransition.DO_NOTHING); // see respawnAt
        }
        return new TeleportTransition(sub.over.asLevel(), Vec3.atBottomCenterOf(sub.spawn), Vec3.ZERO, 0.0F, 0.0F, TeleportTransition.DO_NOTHING);
    }

    /**
     * Where a player in a sub server respawns (after dying or leaving its end): their bed if it's in that sub server,
     * else its spawn; the lobby if they're death banned from it. Null = keep vanilla's choice.
     */
    public static TeleportTransition respawnAt(ServerPlayer p, TeleportTransition vanilla, TeleportTransition.PostTeleportTransition post) {
        String g = groupOf(p.level());
        Sub sub = g.equals(LOBBY) ? null : SUBS.get(g);
        if (sub == null || sub.over == null) {
            return null;
        }
        if (lobbyMode && (sub.isLocked(p.getUUID()) || KICKED.remove(p.getUUID()))) {
            Spot s = spawnOf(LOBBY);
            return new TeleportTransition(server.overworld(), s.pos(), Vec3.ZERO, s.yRot(), 0.0F, post);
        }
        boolean own = vanilla != null && groupOf(vanilla.newLevel()).equals(g);
        if (sub.type.equals("galaxy")) {
            Vec3 at = Galaxy.respawn(p, own ? vanilla : null);
            return at == null ? null : new TeleportTransition(sub.over.asLevel(), at, Vec3.ZERO, 0.0F, 0.0F, post);
        }
        if (own) {
            return null;
        }
        BlockPos home = sub.homes.get(p.getUUID());
        BlockPos at = home != null ? home : sub.spawn;
        return new TeleportTransition(sub.over.asLevel(), Vec3.atBottomCenterOf(at), Vec3.ZERO, 0.0F, 0.0F, post);
    }

    // ------------------------------------------------------------------ worlds

    private static RuntimeLevelHandle open(Sub sub, String name, String suffix, ResourceKey<net.minecraft.world.level.dimension.DimensionType> type,
                                           ChunkGenerator gen, long seed) {
        RuntimeLevelConfig cfg = new RuntimeLevelConfig()
            .setDimensionType(type)
            .setGenerator(gen)
            .setSeed(seed)
            .setShouldTickTime(true)
            .setMirrorOverworldGameRules(true)
            .setMirrorOverworldDifficulty(sub.difficulty == null);
        if (sub.difficulty != null) {
            cfg.setDifficulty(sub.difficulty);
        }
        sub.configs.add(cfg);
        return Fantasy.get(server).getOrOpenPersistentLevel(Identifier.fromNamespaceAndPath("solsmod", "sub_" + name + suffix), cfg);
    }

    private static void openAll(Sub sub) {
        net.minecraft.world.level.levelgen.WorldDimensions vanilla = net.minecraft.world.level.levelgen.presets.WorldPresets.createNormalWorldDimensions(server.registryAccess());
        ChunkGenerator over = switch (sub.type) {
            case "flat" -> {
                var reg = server.registryAccess();
                yield new FlatLevelSource(FlatLevelGeneratorSettings.getDefault(
                    reg.lookupOrThrow(Registries.BIOME), reg.lookupOrThrow(Registries.STRUCTURE_SET), reg.lookupOrThrow(Registries.PLACED_FEATURE)));
            }
            case "void" -> new VoidChunkGenerator(server);
            case "galaxy" -> Galaxy.open(server, sub.name, sub.seed);
            // a real vanilla world, even when the main world (the lobby) is void, flat or custom
            default -> vanilla.overworld();
        };
        sub.over = open(sub, sub.name, "", BuiltinDimensionTypes.OVERWORLD, over, sub.seed);
        boolean galaxy = sub.type.equals("galaxy"); // its planets are in one world, the space around them is in its end, and its nether stays empty
        sub.nether = open(sub, sub.name, "_nether", BuiltinDimensionTypes.NETHER, galaxy ? new VoidChunkGenerator(server) : vanilla.get(LevelStem.NETHER).orElseThrow().generator(), sub.seed);
        sub.end = open(sub, sub.name, "_end", galaxy ? Galaxy.SPACE_TYPE : BuiltinDimensionTypes.END, galaxy ? new VoidChunkGenerator(server, Galaxy.SPACE_BIOME) : vanilla.get(LevelStem.END).orElseThrow().generator(), sub.seed);
        spawnFlags(sub);
    }

    private static BlockPos findSpawn(Sub sub) {
        ServerLevel level = sub.over.asLevel();
        if (sub.type.equals("galaxy")) {
            return BlockPos.containing(Galaxy.station());
        }
        if (sub.type.equals("void")) {
            for (int x = -2; x <= 2; x++) {
                for (int z = -2; z <= 2; z++) {
                    level.setBlockAndUpdate(new BlockPos(x, 63, z), Blocks.STONE.defaultBlockState());
                }
            }
            return new BlockPos(0, 64, 0);
        }
        BlockPos best = null;
        for (int r = 0; r <= 256 && best == null; r += 16) {
            for (int dx = -r; dx <= r && best == null; dx += 16) {
                for (int dz = -r; dz <= r && best == null; dz += 16) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != r) {
                        continue;
                    }
                    level.getChunk(dx >> 4, dz >> 4);
                    int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, dx, dz);
                    BlockPos ground = new BlockPos(dx, y - 1, dz);
                    if (level.getFluidState(ground).isEmpty() && level.getFluidState(ground.above()).isEmpty() && y > level.getMinY() + 1) {
                        best = ground.above();
                    }
                }
            }
        }
        return best != null ? best : new BlockPos(0, level.getHeight(Heightmap.Types.MOTION_BLOCKING, 0, 0), 0);
    }

    // ------------------------------------------------------------------ moving players

    private static Path dir() {
        return server.getWorldPath(LevelResource.ROOT).resolve("solsmod").resolve("subservers");
    }

    private static Path stateFile(UUID id, String group) {
        return dir().resolve("players").resolve(id.toString()).resolve((group.equals(LOBBY) ? "_lobby" : group) + ".dat");
    }

    static Spot here(ServerPlayer p) {
        return new Spot(p.level().dimension(), p.position(), p.getYRot(), p.getXRot());
    }

    /** Saves the player's inventory, stats and spot as their state for `group`. */
    /** Players whose state was saved as they left, before the server could change anything on their way back in. */
    private static final java.util.Set<UUID> SAVED_ON_LEAVE = new java.util.HashSet<>();

    private static void saveState(ServerPlayer p, String group, Spot at) {
        saveState(p, group, at, false);
    }

    private static void saveState(ServerPlayer p, String group, Spot at, boolean leaving) {
        TagValueOutput out = TagValueOutput.createWithContext(ProblemReporter.DISCARDING, p.registryAccess());
        if (leaving) {
            out.putBoolean("saved_on_leave", true);
        }
        p.getInventory().save(out.list("inv", ItemStackWithSlot.CODEC));
        // armor and the off-hand aren't part of the inventory list
        for (net.minecraft.world.entity.EquipmentSlot slot : EQUIPMENT) {
            ItemStack worn = p.getItemBySlot(slot);
            if (!worn.isEmpty()) {
                out.store("equip_" + slot.getName(), ItemStack.CODEC, worn);
            }
        }
        out.putFloat("absorption", p.getAbsorptionAmount());
        out.putInt("air", p.getAirSupply());
        out.putInt("fire", p.getRemainingFireTicks());
        p.getEnderChestInventory().storeAsSlots(out.list("ender", ItemStackWithSlot.CODEC));
        out.putInt("slot", p.getInventory().getSelectedSlot());
        out.putInt("xp_level", p.experienceLevel);
        out.putFloat("xp_progress", p.experienceProgress);
        out.putInt("xp_total", p.totalExperience);
        out.putFloat("health", p.getHealth());
        out.putInt("food", p.getFoodData().getFoodLevel());
        out.putFloat("saturation", p.getFoodData().getSaturationLevel());
        out.store("effects", MobEffectInstance.CODEC.listOf(), List.copyOf(p.getActiveEffects()));
        out.putInt("mode", p.gameMode.getGameModeForPlayer().getId());
        out.storeNullable("respawn", ServerPlayer.RespawnConfig.CODEC, p.getRespawnConfig());
        if (at != null) {
            out.putString("dim", at.dim().identifier().toString());
            out.putDouble("x", at.pos().x);
            out.putDouble("y", at.pos().y);
            out.putDouble("z", at.pos().z);
            out.putFloat("yaw", at.yRot());
            out.putFloat("pitch", at.xRot());
        }
        writeState(p.getUUID(), group, out.buildResult());
    }

    private static void writeState(UUID id, String group, CompoundTag state) {
        Path f = stateFile(id, group);
        Path part = f.resolveSibling(f.getFileName() + ".part");
        try {
            Files.createDirectories(f.getParent());
            NbtIo.writeCompressed(state, part);
            Files.move(part, f, java.nio.file.StandardCopyOption.REPLACE_EXISTING); // a crash never leaves half a file
        } catch (IOException e) {
            SolsMod.LOGGER.error("Couldn't save {}'s state for sub server '{}'", id, group, e);
        }
    }

    private static CompoundTag readState(UUID id, String group) {
        Path f = stateFile(id, group);
        if (!Files.exists(f)) {
            return null;
        }
        try {
            return NbtIo.readCompressed(f, NbtAccounter.unlimitedHeap());
        } catch (IOException e) {
            SolsMod.LOGGER.error("Couldn't read sub server state {}", f, e);
            return null;
        }
    }

    /** Puts a saved state (or a fresh one when null) on the player. Returns the saved spot, if any. */
    private static final List<net.minecraft.world.entity.EquipmentSlot> EQUIPMENT = List.of(net.minecraft.world.entity.EquipmentSlot.HEAD,
        net.minecraft.world.entity.EquipmentSlot.CHEST, net.minecraft.world.entity.EquipmentSlot.LEGS, net.minecraft.world.entity.EquipmentSlot.FEET,
        net.minecraft.world.entity.EquipmentSlot.OFFHAND, net.minecraft.world.entity.EquipmentSlot.BODY);

    private static Spot applyState(ServerPlayer p, CompoundTag tag, String group) {
        p.closeContainer();
        p.getInventory().clearContent();
        for (net.minecraft.world.entity.EquipmentSlot slot : EQUIPMENT) {
            p.setItemSlot(slot, ItemStack.EMPTY);
        }
        p.setAbsorptionAmount(0.0F);
        p.setAirSupply(p.getMaxAirSupply());
        p.getEnderChestInventory().clearContent();
        p.removeAllEffects();
        p.clearFire();
        if (tag == null) {
            p.experienceProgress = 0.0F;
            p.totalExperience = 0;
            p.setExperienceLevels(0);
            p.setHealth(p.getMaxHealth());
            p.getFoodData().setFoodLevel(20);
            p.getFoodData().setSaturation(5.0F);
            if (!group.equals(LOBBY)) {
                p.setGameMode(server.getDefaultGameType());
            }
            p.setRespawnPosition(null, false);
            p.inventoryMenu.sendAllDataToRemote();
            return null;
        }
        ValueInput in = TagValueInput.create(ProblemReporter.DISCARDING, p.registryAccess(), tag);
        p.getInventory().load(in.listOrEmpty("inv", ItemStackWithSlot.CODEC));
        for (net.minecraft.world.entity.EquipmentSlot slot : EQUIPMENT) {
            in.read("equip_" + slot.getName(), ItemStack.CODEC).ifPresent(worn -> p.setItemSlot(slot, worn));
        }
        p.setAirSupply(in.getIntOr("air", p.getMaxAirSupply()));
        p.setRemainingFireTicks(in.getIntOr("fire", 0));
        p.getEnderChestInventory().fromSlots(in.listOrEmpty("ender", ItemStackWithSlot.CODEC));
        p.getInventory().setSelectedSlot(in.getIntOr("slot", 0));
        // without this the player keeps seeing their old slot selected: Q then drops from another slot, so nothing shows up
        p.connection.send(new ClientboundSetHeldSlotPacket(p.getInventory().getSelectedSlot()));
        p.experienceProgress = in.getFloatOr("xp_progress", 0.0F);
        p.totalExperience = in.getIntOr("xp_total", 0);
        p.setExperienceLevels(in.getIntOr("xp_level", 0));
        p.getFoodData().setFoodLevel(in.getIntOr("food", 20));
        p.getFoodData().setSaturation(in.getFloatOr("saturation", 5.0F));
        in.read("effects", MobEffectInstance.CODEC.listOf()).ifPresent(list -> list.forEach(e -> p.addEffect(new MobEffectInstance(e))));
        p.setHealth(Math.max(1.0F, in.getFloatOr("health", p.getMaxHealth())));
        p.setAbsorptionAmount(in.getFloatOr("absorption", 0.0F));
        p.setGameMode(GameType.byId(in.getIntOr("mode", server.getDefaultGameType().getId())));
        p.setRespawnPosition(in.read("respawn", ServerPlayer.RespawnConfig.CODEC).orElse(null), false);
        p.inventoryMenu.sendAllDataToRemote();
        String dim = tag.getStringOr("dim", "");
        if (dim.isEmpty()) {
            return null;
        }
        ResourceKey<Level> key = ResourceKey.create(Registries.DIMENSION, Identifier.parse(dim));
        return new Spot(key, new Vec3(tag.getDoubleOr("x", 0), tag.getDoubleOr("y", 0), tag.getDoubleOr("z", 0)),
            tag.getFloatOr("yaw", 0), tag.getFloatOr("pitch", 0));
    }

    static Spot spawnOf(String group) {
        if (group.equals(LOBBY)) {
            ServerLevel o = server.overworld();
            return new Spot(Level.OVERWORLD, Vec3.atBottomCenterOf(o.getRespawnData().pos()), o.getRespawnData().yaw(), 0.0F);
        }
        Sub sub = SUBS.get(group);
        return new Spot(sub.over.getRegistryKey(), Vec3.atBottomCenterOf(sub.spawn), 0.0F, 0.0F);
    }

    static void teleport(ServerPlayer p, Spot s) {
        ServerLevel level = server.getLevel(s.dim());
        if (level == null) {
            return;
        }
        MOVING.add(p.getUUID());
        try {
            p.teleport(new TeleportTransition(level, s.pos(), Vec3.ZERO, s.yRot(), s.xRot(), TeleportTransition.DO_NOTHING));
            p.resetFallDistance();
        } finally {
            MOVING.remove(p.getUUID());
        }
    }

    /** Moves a player to another group: saves what they have here, then loads what they had there. */
    public static void transfer(ServerPlayer p, String target, boolean useSaved) {
        String from = CURRENT.getOrDefault(p.getUUID(), groupOf(p.level()));
        if (from.equals(target)) {
            return;
        }
        Galaxy.leaving(p);
        // just rejoined: what was saved when they left is right (the server may have reset their game mode since)
        if ((from.equals(LOBBY) || SUBS.containsKey(from)) && !SAVED_ON_LEAVE.remove(p.getUUID())) {
            saveState(p, from, here(p));
        }
        CompoundTag saved = readState(p.getUUID(), target);
        if (saved != null && saved.getBooleanOr("saved_on_leave", false)) {
            // used up: after a crash, what the game saved about them later is newer than this
            saved.remove("saved_on_leave");
            writeState(p.getUUID(), target, saved);
        }
        Spot spot = spawnOf(target);
        // the lobby always starts you at world spawn
        if (useSaved && !(lobbyMode && target.equals(LOBBY)) && saved != null && saved.contains("dim")) {
            ResourceKey<Level> k = ResourceKey.create(Registries.DIMENSION, Identifier.parse(saved.getStringOr("dim", "")));
            if (server.getLevel(k) != null && groupOf(k).equals(target)) {
                spot = new Spot(k, new Vec3(saved.getDoubleOr("x", 0), saved.getDoubleOr("y", 0), saved.getDoubleOr("z", 0)),
                    saved.getFloatOr("yaw", 0), saved.getFloatOr("pitch", 0));
            }
        }
        teleport(p, spot);
        applyState(p, saved, target);
        applyGamemode(p, target, saved == null);
        sendDifficulty(p);
        CURRENT.put(p.getUUID(), target);
        save();
        // their own file still says the world they came from: after a crash they'd be there with the wrong things
        savePlayer(p);
        Galaxy.arrived(p);
    }

    /** Saves this player's own file now. */
    public static void savePlayer(ServerPlayer p) {
        ((dev.stone.solsmod.mixin.PlayerListInvoker) server.getPlayerList()).solsmod$save(p);
    }

    /** About to be sent to the lobby after logging in: nothing should change about them until then. */
    public static boolean waitsForLobby(ServerPlayer p) {
        return TO_LOBBY.contains(p.getUUID());
    }

    /** A sub server's overworld, or null when there's no such sub server (or it isn't open yet). */
    public static ServerLevel overworldOf(String name) {
        Sub sub = SUBS.get(name);
        return sub == null || sub.over == null ? null : sub.over.asLevel();
    }

    /** The same for its end (a galaxy's space). */
    public static ServerLevel endOf(String name) {
        Sub sub = SUBS.get(name);
        return sub == null || sub.end == null ? null : sub.end.asLevel();
    }

    /** Moves someone inside the world group they're in. */
    public static void teleportTo(ServerPlayer p, ServerLevel level, Vec3 at, float yaw, float pitch) {
        teleport(p, new Spot(level.dimension(), at, yaw, pitch));
    }

    /** Why this player can't go into this sub server (it's locked, or they're death banned from it), or null. */
    static String closedTo(ServerPlayer p, String name) {
        Sub sub = SUBS.get(name);
        if (sub == null) {
            return null;
        }
        SubLock lock = sub.lock("join");
        if (!lock.allows(p)) {
            return name + " is " + lock.describe() + " only";
        }
        if (sub.isLocked(p.getUUID())) {
            long until = sub.lockedUntil.getOrDefault(p.getUUID(), 0L);
            String when = until > 0 ? " You can come back in " + Math.max(1, (until - System.currentTimeMillis() + 59999) / 60000) + " min." : " An op can let you back in.";
            return "You were death banned from " + name + "." + when;
        }
        return null;
    }

    public static boolean join(ServerPlayer p, String name) {
        Sub sub = SUBS.get(name);
        if (sub == null) {
            p.sendSystemMessage(Component.literal("There's no sub server called " + name).withStyle(ChatFormatting.RED));
            return false;
        }
        String no = closedTo(p, name);
        if (no != null) {
            p.sendSystemMessage(Component.literal(no).withStyle(ChatFormatting.RED));
            return false;
        }
        if (groupOf(p.level()).equals(name)) {
            return false;
        }
        CompoundTag before = readState(p.getUUID(), name);
        boolean first = before == null;
        boolean known = !first && before.contains("dim"); // does it say where they were?
        TO_LOBBY.remove(p.getUUID()); // just logged in: they already picked where to go
        transfer(p, name, sub.returnSpot);
        p.sendSystemMessage(Component.literal("Joined " + name + ". Type /lobby to go back.").withStyle(ChatFormatting.GREEN));
        if (sub.type.equals("galaxy")) {
            if (!sub.returnSpot || !known) {
                Galaxy.goHome(p); // does nothing for someone who's new here: they get their planet in a moment
            }
            return true;
        }
        BlockPos home = sub.homes.get(p.getUUID());
        if (first && sub.rtpFirstJoin && sub.over != null) {
            SubRtp.start(p, sub, true);
        } else if (!sub.returnSpot && home != null) {
            teleport(p, new Spot(sub.over.getRegistryKey(), Vec3.atBottomCenterOf(home), p.getYRot(), 0.0F));
        }
        return true;
    }

    public static void toLobby(ServerPlayer p) {
        if (groupOf(p.level()).equals(LOBBY)) {
            p.sendSystemMessage(Component.literal("You're already in the lobby").withStyle(ChatFormatting.GRAY));
            return;
        }
        transfer(p, LOBBY, true);
        p.sendSystemMessage(Component.literal("Back in the lobby").withStyle(ChatFormatting.GREEN));
    }

    /**
     * Called by the death ban when a player reaches the death limit. In a sub server (with the lobby on) they're
     * locked out of it and sent to the lobby when they respawn, instead of being banned. Returns true if handled.
     */
    public static boolean deathBanToLobby(ServerPlayer p) {
        String g = groupOf(p.level());
        Sub sub = g.equals(LOBBY) ? null : SUBS.get(g);
        if (!lobbyMode || sub == null) {
            return false;
        }
        // follows the death ban's length setting: "kick" (-2) just sends you to the lobby, otherwise a timed or permanent lockout
        var cfg = com.zack858.orbitalstrikewemmbu.OrbitalStrikeWemmbuMod.getConfig();
        long ms = cfg.parseBanDurationToMillis(cfg.getBanDuration());
        try {
            Files.deleteIfExists(stateFile(p.getUUID(), g));
        } catch (IOException ignored) {
        }
        if (ms == -2L) {
            KICKED.add(p.getUUID());
            p.sendSystemMessage(Component.literal("You died too many times in " + g + ". You'll go back to the lobby; join again to start over.").withStyle(ChatFormatting.RED));
            return true;
        }
        sub.locked.put(p.getUUID(), p.getGameProfile().name());
        if (ms > 0) {
            sub.lockedUntil.put(p.getUUID(), System.currentTimeMillis() + ms);
        } else {
            sub.lockedUntil.remove(p.getUUID());
        }
        save();
        p.sendSystemMessage(Component.literal("You were death banned from " + g + (ms > 0 ? " for " + cfg.formatBanDuration(cfg.getBanDuration()) : "")
            + ". You'll go back to the lobby.").withStyle(ChatFormatting.RED));
        return true;
    }

    /** Lifts every death ban that no longer counts (see isLocked). Returns how many. */
    public static int clearOldBans() {
        int n = 0;
        for (Sub sub : SUBS.values()) {
            for (UUID id : java.util.List.copyOf(sub.locked.keySet())) {
                n += sub.isLocked(id) ? 0 : 1;
            }
        }
        return n;
    }

    // ------------------------------------------------------------------ data

    private static void load() {
        SUBS.clear();
        CURRENT.clear();
        lobbyMode = false;
        Path f = dir().resolve("servers.dat");
        if (!Files.exists(f)) {
            return;
        }
        try {
            CompoundTag t = NbtIo.readCompressed(f, NbtAccounter.unlimitedHeap());
            lobbyMode = t.getBooleanOr("lobby", false);
            lobbyGamemode = t.getString("lobby_gamemode").map(n -> GameType.byName(n, null)).orElse(null);
            lobbyGamemodeAlways = t.getBooleanOr("lobby_gamemode_always", false);
            for (var e : t.getListOrEmpty("servers")) {
                if (e instanceof CompoundTag s) {
                    Sub sub = new Sub(s.getStringOr("name", "x"), s.getStringOr("type", "normal"), s.getLongOr("seed", 0L),
                        new BlockPos(s.getIntOr("sx", 0), s.getIntOr("sy", 64), s.getIntOr("sz", 0)));
                    sub.protect = s.getIntOr("protect", 0);
                    sub.locatorBar = s.getBooleanOr("locator_bar", true);
                    sub.rtp = s.getBooleanOr("rtp", true);
                    sub.rtpRadius = s.getIntOr("rtp_radius", 100000);
                    sub.rtpFirstJoin = s.getBooleanOr("rtp_first_join", false);
                    sub.returnSpot = s.getBooleanOr("return_spot", true);
                    sub.gamemode = s.getString("gamemode").map(n -> GameType.byName(n, null)).orElse(null);
                    sub.gamemodeAlways = s.getBooleanOr("gamemode_always", false);
                    sub.difficulty = s.getString("difficulty").map(n -> net.minecraft.world.Difficulty.byName(n)).orElse(null);
                    Homes.load(sub, s);
                    CompoundTag homes = s.getCompoundOrEmpty("homes");
                    for (String k : homes.keySet()) {
                        int[] h = homes.getIntArray(k).orElse(new int[0]);
                        if (h.length == 3) {
                            sub.homes.put(UUID.fromString(k), new BlockPos(h[0], h[1], h[2]));
                        }
                    }
                    CompoundTag locks = s.getCompoundOrEmpty("locks");
                    for (String k : locks.keySet()) {
                        sub.locks.put(k, SubLock.load(locks.getCompoundOrEmpty(k)));
                    }
                    CompoundTag locked = s.getCompoundOrEmpty("locked");
                    for (String k : locked.keySet()) {
                        sub.locked.put(UUID.fromString(k), locked.getStringOr(k, "?"));
                    }
                    CompoundTag until = s.getCompoundOrEmpty("locked_until");
                    for (String k : until.keySet()) {
                        sub.lockedUntil.put(UUID.fromString(k), until.getLongOr(k, 0L));
                    }
                    SUBS.put(sub.name, sub);
                }
            }
            CompoundTag cur = t.getCompoundOrEmpty("current");
            for (String k : cur.keySet()) {
                CURRENT.put(UUID.fromString(k), cur.getStringOr(k, LOBBY));
            }
        } catch (IOException | IllegalArgumentException e) {
            SolsMod.LOGGER.error("Couldn't read sub servers", e);
        }
    }

    static void save() {
        if (server == null) {
            return;
        }
        CompoundTag t = new CompoundTag();
        t.putBoolean("lobby", lobbyMode);
        if (lobbyGamemode != null) {
            t.putString("lobby_gamemode", lobbyGamemode.getName());
        }
        t.putBoolean("lobby_gamemode_always", lobbyGamemodeAlways);
        ListTag list = new ListTag();
        for (Sub sub : SUBS.values()) {
            CompoundTag s = new CompoundTag();
            s.putString("name", sub.name);
            s.putString("type", sub.type);
            s.putLong("seed", sub.seed);
            s.putInt("sx", sub.spawn.getX());
            s.putInt("sy", sub.spawn.getY());
            s.putInt("sz", sub.spawn.getZ());
            CompoundTag locked = new CompoundTag();
            sub.locked.forEach((id, n) -> locked.putString(id.toString(), n));
            CompoundTag until = new CompoundTag();
            sub.lockedUntil.forEach((id, when) -> until.putLong(id.toString(), when));
            s.put("locked_until", until);
            s.put("locked", locked);
            s.putInt("protect", sub.protect);
            s.putBoolean("locator_bar", sub.locatorBar);
            s.putBoolean("rtp", sub.rtp);
            s.putInt("rtp_radius", sub.rtpRadius);
            s.putBoolean("rtp_first_join", sub.rtpFirstJoin);
            s.putBoolean("return_spot", sub.returnSpot);
            if (sub.gamemode != null) {
                s.putString("gamemode", sub.gamemode.getName());
            }
            s.putBoolean("gamemode_always", sub.gamemodeAlways);
            if (sub.difficulty != null) {
                s.putString("difficulty", sub.difficulty.getSerializedName());
            }
            Homes.save(sub, s);
            CompoundTag homes = new CompoundTag();
            sub.homes.forEach((id, h) -> homes.putIntArray(id.toString(), new int[] {h.getX(), h.getY(), h.getZ()}));
            s.put("homes", homes);
            CompoundTag locks = new CompoundTag();
            sub.locks.forEach((k, l) -> {
                if (l.on()) {
                    locks.put(k, l.save());
                }
            });
            s.put("locks", locks);
            list.add(s);
        }
        t.put("servers", list);
        CompoundTag cur = new CompoundTag();
        CURRENT.forEach((id, g) -> cur.putString(id.toString(), g));
        t.put("current", cur);
        try {
            Files.createDirectories(dir());
            NbtIo.writeCompressed(t, dir().resolve("servers.dat"));
        } catch (IOException e) {
            SolsMod.LOGGER.error("Couldn't save sub servers", e);
        }
    }

    // ------------------------------------------------------------------ join NPCs

    private static String npcSub(Entity e) {
        for (String t : e.entityTags()) {
            if (t.startsWith(NPC_SUB)) {
                return t.substring(NPC_SUB.length());
            }
        }
        return null;
    }

    static int playing(String name) {
        int n = 0;
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (groupOf(p.level()).equals(name) && !Vanish.is(p)) {
                n++;
            }
        }
        return n;
    }

    private static Component label(String name) {
        int n = playing(name);
        SubLock join = SUBS.get(name).lock("join");
        var out = Component.literal(name).withStyle(ChatFormatting.GOLD, ChatFormatting.BOLD)
            .append(Component.literal("  " + n + " playing - punch to join").withStyle(ChatFormatting.GRAY).withStyle(s -> s.withBold(false)));
        if (join.on()) {
            out.append(Component.literal("  (" + join.describe() + " only)").withStyle(ChatFormatting.RED).withStyle(s -> s.withBold(false)));
        }
        return out;
    }

    private static void setSkin(Mannequin npc, String skin) {
        dev.stone.solsmod.pearl.SkinLookup.fetch(server, skin, profile -> {
            if (profile != null && npc.isAlive()) {
                npc.setComponent(DataComponents.PROFILE, net.minecraft.world.item.component.ResolvableProfile.createResolved(profile));
            }
        });
    }

    private static Mannequin nearestNpc(ServerPlayer p) {
        Mannequin best = null;
        for (Mannequin m : p.level().getEntities(EntityTypes.MANNEQUIN, e -> e.entityTags().contains(NPC_TAG) && e.distanceToSqr(p) < 100)) {
            if (best == null || m.distanceToSqr(p) < best.distanceToSqr(p)) {
                best = m;
            }
        }
        return best;
    }

    private static Mannequin spawnNpc(ServerPlayer op, String name) {
        ServerLevel level = op.level();
        Mannequin npc = new Mannequin(EntityTypes.MANNEQUIN, level);
        npc.snapTo(op.getX(), op.getY(), op.getZ(), op.getYRot(), 0.0F);
        npc.setYHeadRot(op.getYRot());
        npc.setYBodyRot(op.getYRot());
        npc.setInvulnerable(true);
        npc.setNoGravity(true);
        npc.addTag(NPC_YAW + op.getYRot());
        LOADED_NPCS.add(npc);
        unpushable(npc);
        npc.setCustomName(label(name));
        npc.setCustomNameVisible(true);
        ((dev.stone.solsmod.mixin.MannequinInvoker) npc).solsmod$setHideDescription(true);
        npc.addTag(NPC_TAG);
        npc.addTag(NPC_SUB + name);
        npc.addTag(NPC_HOME + op.getX() + "," + op.getY() + "," + op.getZ());
        level.addFreshEntity(npc);
        return npc;
    }

    private static final String NO_PUSH_TEAM = "solsmod_join_npcs";

    /** Join NPCs can't be pushed and players walk straight through them. */
    private static void unpushable(Mannequin npc) {
        ((dev.stone.solsmod.mixin.MannequinInvoker) npc).solsmod$setImmovable(true);
        var board = server.getScoreboard();
        var team = board.getPlayerTeam(NO_PUSH_TEAM);
        if (team == null) {
            team = board.addPlayerTeam(NO_PUSH_TEAM);
        }
        if (team.getCollisionRule() != net.minecraft.world.scores.Team.CollisionRule.NEVER) {
            team.setCollisionRule(net.minecraft.world.scores.Team.CollisionRule.NEVER);
        }
        String id = npc.getScoreboardName();
        if (board.getPlayersTeam(id) != team) {
            board.addPlayerToTeam(id, team);
        }
    }

    private static void tickNpcs() {
        for (ServerLevel level : server.getAllLevels()) {
            if (!groupOf(level).equals(LOBBY)) {
                continue;
            }
            for (Mannequin npc : level.getEntities(EntityTypes.MANNEQUIN, e -> e.entityTags().contains(NPC_TAG))) {
                String name = npcSub(npc);
                if (name == null) {
                    continue;
                }
                npc.setCustomName(SUBS.containsKey(name) ? label(name)
                    : Component.literal(name + " (deleted)").withStyle(ChatFormatting.DARK_GRAY));
                if (LOADED_NPCS.add(npc)) {
                    unpushable(npc);
                }
            }
        }
    }

    // ------------------------------------------------------------------ pushing and carrying join NPCs

    /** Join NPCs we know are loaded (refreshed every 2 seconds). */
    private static final Set<Mannequin> LOADED_NPCS = java.util.Collections.newSetFromMap(new java.util.WeakHashMap<>());
    /** How long each NPC has been away from its spot. */
    private static final Map<Mannequin, Integer> AWAY = new java.util.WeakHashMap<>();
    /** Ops carrying a join NPC around (to place it somewhere else). */
    private static final Map<UUID, Mannequin> CARRYING = new HashMap<>();
    private static final Map<UUID, Long> PICKED_AT = new HashMap<>();
    private static final String NPC_YAW = "solsmod_yaw=";

    static Vec3 home(Mannequin npc) {
        for (String t : npc.entityTags()) {
            if (t.startsWith(NPC_HOME)) {
                String[] xyz = t.substring(NPC_HOME.length()).split(",");
                try {
                    return new Vec3(Double.parseDouble(xyz[0]), Double.parseDouble(xyz[1]), Double.parseDouble(xyz[2]));
                } catch (RuntimeException ignored) {
                    return null;
                }
            }
        }
        return null;
    }

    static float homeYaw(Mannequin npc) {
        for (String t : npc.entityTags()) {
            if (t.startsWith(NPC_YAW)) {
                try {
                    return Float.parseFloat(t.substring(NPC_YAW.length()));
                } catch (RuntimeException ignored) {
                }
            }
        }
        return npc.getYRot();
    }

    static void setHome(Mannequin npc, Vec3 pos, float yaw) {
        npc.entityTags().removeIf(t -> t.startsWith(NPC_HOME) || t.startsWith(NPC_YAW));
        npc.addTag(NPC_HOME + pos.x + "," + pos.y + "," + pos.z);
        npc.addTag(NPC_YAW + yaw);
    }

    private static void face(Mannequin npc, float yaw) {
        npc.setYRot(yaw);
        npc.setYHeadRot(yaw);
        npc.setYBodyRot(yaw);
    }

    /** Every tick: carried NPCs follow their op; pushed NPCs slide back to their spot after 2 seconds. */
    private static void moveNpcs() {
        CARRYING.entrySet().removeIf(e -> {
            ServerPlayer p = server.getPlayerList().getPlayer(e.getKey());
            Mannequin npc = e.getValue();
            if (p == null || npc.isRemoved() || p.level() != npc.level()) {
                return true;
            }
            Vec3 look = Vec3.directionFromRotation(0.0F, p.getYRot());
            Vec3 at = p.position().add(look.scale(2.5));
            npc.snapTo(at.x, p.getY(), at.z, p.getYRot() + 180.0F, 0.0F);
            face(npc, p.getYRot() + 180.0F); // faces you, so walk around it to turn it
            npc.setDeltaMovement(Vec3.ZERO);
            return false;
        });
        for (Mannequin npc : List.copyOf(LOADED_NPCS)) {
            if (npc.isRemoved() || CARRYING.containsValue(npc)) {
                continue;
            }
            Vec3 home = home(npc);
            if (home == null) {
                continue;
            }
            Vec3 off = home.subtract(npc.position());
            if (off.lengthSqr() < 0.0004) {
                AWAY.remove(npc);
                float yaw = homeYaw(npc);
                if (Math.abs(npc.getYRot() - yaw) > 0.5F) {
                    face(npc, yaw);
                }
                continue;
            }
            // nothing can move it (pistons, explosions, anything): straight back to its spot
            npc.snapTo(home.x, home.y, home.z, homeYaw(npc), 0.0F);
            face(npc, homeYaw(npc));
            npc.setDeltaMovement(Vec3.ZERO);
        }
    }

    /** Op in creative sneak-right-clicks a join NPC: pick it up (it follows you), or put it down. */
    private static boolean toggleCarry(ServerPlayer p, Mannequin npc) {
        if (CARRYING.get(p.getUUID()) == npc) {
            drop(p);
            return true;
        }
        CARRYING.put(p.getUUID(), npc);
        PICKED_AT.put(p.getUUID(), p.level().getGameTime());
        p.sendSystemMessage(Component.literal("Carrying the " + npcSub(npc) + " NPC. Right-click anything to put it down (it faces you).")
            .withStyle(ChatFormatting.GRAY));
        return true;
    }

    /** Puts down the NPC this op is carrying (its new spot and facing). True if they were carrying one. */
    private static boolean drop(Player player) {
        Mannequin npc = CARRYING.get(player.getUUID());
        if (npc == null) {
            return false;
        }
        // the same click also arrives as "use item" right after "use entity": ignore anything in the first few ticks
        Long at = PICKED_AT.get(player.getUUID());
        if (at != null && player.level().getGameTime() - at < 5) {
            return true;
        }
        CARRYING.remove(player.getUUID());
        setHome(npc, npc.position(), npc.getYRot());
        AWAY.remove(npc);
        player.sendSystemMessage(Component.literal("Placed the " + npcSub(npc) + " NPC here").withStyle(ChatFormatting.GREEN));
        return true;
    }

    /** Punching (or right-clicking) a join NPC. Op in creative + sneaking removes it. */
    private static InteractionResult npcHit(Player player, Entity entity) {
        String name = npcSub(entity);
        if (name == null || !entity.entityTags().contains(NPC_TAG)) {
            return null;
        }
        if (player instanceof ServerPlayer sp) {
            if (sp.isShiftKeyDown() && sp.isCreative() && sp.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER)) {
                entity.discard();
                sp.sendSystemMessage(Component.literal("Removed the join NPC for " + name).withStyle(ChatFormatting.GRAY));
            } else {
                join(sp, name);
            }
        }
        return InteractionResult.SUCCESS;
    }

    // ------------------------------------------------------------------ events

    /** Rejoining puts you in the lobby (your spot in the sub server is saved). */
    public static void onJoin(ServerPlayer p) {
        if (server == null) {
            return;
        }
        String actual = groupOf(p.level());
        String recorded = CURRENT.get(p.getUUID());
        CompoundTag left = readState(p.getUUID(), actual);
        if (lobbyMode && !actual.equals(LOBBY) && left != null && left.getBooleanOr("saved_on_leave", false) && (recorded == null || recorded.equals(actual))) {
            SAVED_ON_LEAVE.add(p.getUUID());
        }
        if (recorded != null && !recorded.equals(actual)) {
            // The world they were in is gone (deleted sub server), or the server crashed between them moving and their own
            // file being saved. Either way what they carry now isn't from `recorded`, whose saved state is newer: keep that.
            applyState(p, left, actual);
            if (lobbyMode && left != null && !actual.equals(LOBBY)) {
                SAVED_ON_LEAVE.add(p.getUUID()); // and what was saved about them here is right too, with their spot
            }
            CURRENT.put(p.getUUID(), actual);
        }
        if (lobbyMode) {
            TO_LOBBY.add(p.getUUID()); // to the lobby's world spawn, once their game has loaded in
        }
    }

    public static void register() {
        ServerLifecycleEvents.SERVER_STARTED.register(s -> {
            server = s;
            load();
            for (Sub sub : SUBS.values()) {
                openAll(sub);
            }
        });
        ServerLifecycleEvents.SERVER_STOPPING.register(s -> save());
        ServerLifecycleEvents.SERVER_STOPPED.register(s -> {
            server = null;
            SUBS.clear();
            CURRENT.clear();
            LAST.clear();
            DIED_IN.clear();
            TO_LOBBY.clear();
        });

        // rejoining puts you in the lobby (your spot in the sub server is saved)
        ServerPlayConnectionEvents.JOIN.register((handler, sender, s) -> onJoin(handler.getPlayer()));
        // leaving from a sub server: keep everything about them there (game mode, spot, items) as it is right now
        PlayerLeaves.EVENT.register((handler, s) -> {
            ServerPlayer p = handler.getPlayer();
            String g = groupOf(p.level());
            if (lobbyMode && SUBS.containsKey(g) && !p.isDeadOrDying()) {
                saveState(p, g, here(p), true);
            }
            SAVED_ON_LEAVE.remove(p.getUUID());
        });



        // moved between groups by something else (/tp, /execute in ...): swap inventories, keep where they landed
        ServerEntityLevelChangeEvents.AFTER_PLAYER_CHANGE_LEVEL.register((p, origin, dest) -> {
            if (MOVING.contains(p.getUUID())) {
                return;
            }
            String from = groupOf(origin);
            String to = groupOf(dest);
            if (from.equals(to) || (!SUBS.containsKey(from) && !from.equals(LOBBY)) || (!SUBS.containsKey(to) && !to.equals(LOBBY))) {
                return;
            }
            Spot last = LAST.get(p.getUUID());
            saveState(p, from, last != null && groupOf(last.dim()).equals(from) ? last : null);
            applyState(p, readState(p.getUUID(), to), to);
            CURRENT.put(p.getUUID(), to);
            save();
            savePlayer(p);
            Galaxy.arrived(p);
        });

        ServerLivingEntityEvents.AFTER_DEATH.register((entity, source) -> {
            if (entity instanceof ServerPlayer p) {
                DIED_IN.put(p.getUUID(), groupOf(p.level()));
            }
        });
        ServerPlayerEvents.AFTER_RESPAWN.register((oldP, p, alive) -> {
            String died = DIED_IN.remove(p.getUUID());
            if (alive || died == null || died.equals(LOBBY)) {
                return;
            }
            // respawnAt already picked the place; a death ban lands them in the lobby with their lobby things
            if (groupOf(p.level()).equals(LOBBY) && !LOBBY.equals(CURRENT.get(p.getUUID()))) {
                applyState(p, readState(p.getUUID(), LOBBY), LOBBY);
                CURRENT.put(p.getUUID(), LOBBY);
                save();
            }
        });

        ServerTickEvents.END_SERVER_TICK.register(s -> {
            SpawnZone.tickAll(s);
            Homes.tick(s);
            if (lobbyMode && s.getTickCount() % 10 == 0) {
                // nobody gets hungry in the lobby
                for (ServerPlayer p : s.getPlayerList().getPlayers()) {
                    if (groupOf(p.level()).equals(LOBBY) && !p.isDeadOrDying()) {
                        p.getFoodData().setFoodLevel(20);
                        p.getFoodData().setSaturation(5.0F);
                    }
                }
            }
            if (s.getTickCount() % 10 == 5) {
                for (ServerPlayer p : s.getPlayerList().getPlayers()) {
                    locatorBar(p);
                }
            }
            if (s.getTickCount() % 20 == 0) {
                for (ServerPlayer p : s.getPlayerList().getPlayers()) {
                    if (!p.isDeadOrDying()) {
                        LAST.put(p.getUUID(), here(p));
                    }
                }
            }
            if (!TO_LOBBY.isEmpty()) {
                TO_LOBBY.removeIf(id -> {
                    ServerPlayer p = s.getPlayerList().getPlayer(id);
                    if (p == null) {
                        return true;
                    }
                    if (!p.connection.hasClientLoaded() || p.isDeadOrDying()) {
                        return false;
                    }
                    if (!groupOf(p.level()).equals(LOBBY)) {
                        transfer(p, LOBBY, true);
                    } else {
                        teleport(p, spawnOf(LOBBY));
                        applyGamemode(p, LOBBY, false);
                    }
                    return true;
                });
            }
            if (!LOADED_NPCS.isEmpty() || !CARRYING.isEmpty()) {
                moveNpcs();
            }
            if (s.getTickCount() % 40 == 0 && (!SUBS.isEmpty() || lobbyMode)) {
                tickNpcs();
            }
        });

        // join NPCs come first, then the lobby protection
        AttackEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
            if (level.isClientSide()) {
                return InteractionResult.PASS;
            }
            InteractionResult npc = npcHit(player, entity);
            if (npc != null) {
                return npc;
            }
            if (entity instanceof Player victim) {
                return pvpAllowed(player, victim) ? InteractionResult.PASS : InteractionResult.FAIL;
            }
            if (buildLocked(player, level)) {
                // in a build-locked sub server you can still fight mobs, just not break decorations
                return entity instanceof net.minecraft.world.entity.decoration.HangingEntity || entity instanceof net.minecraft.world.entity.decoration.ArmorStand
                    ? InteractionResult.FAIL : InteractionResult.PASS;
            }
            return lobbyLocked(player, level) ? InteractionResult.FAIL : InteractionResult.PASS;
        });
        UseEntityCallback.EVENT.register((player, level, hand, entity, hit) -> {
            if (level.isClientSide()) {
                return InteractionResult.PASS;
            }
            // a right-click is checked once per hand: only the main hand counts, or picking up and putting down
            // would both happen on one click
            if (hand != net.minecraft.world.InteractionHand.MAIN_HAND && (entity.entityTags().contains(NPC_TAG) || CARRYING.containsKey(player.getUUID()))) {
                return InteractionResult.SUCCESS;
            }
            if (entity instanceof Mannequin npc && entity.entityTags().contains(NPC_TAG) && player instanceof ServerPlayer sp
                && hand == net.minecraft.world.InteractionHand.MAIN_HAND && sp.isShiftKeyDown() && sp.isCreative()
                && sp.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER)) {
                toggleCarry(sp, npc);
                return InteractionResult.SUCCESS;
            }
            if (drop(player)) {
                return InteractionResult.SUCCESS;
            }
            if (entity.entityTags().contains(NPC_TAG)) {
                return hand == net.minecraft.world.InteractionHand.MAIN_HAND ? npcHit(player, entity) : InteractionResult.FAIL;
            }
            if (buildLocked(player, level)) {
                return entity instanceof net.minecraft.world.entity.decoration.HangingEntity || entity instanceof net.minecraft.world.entity.decoration.ArmorStand
                    ? InteractionResult.FAIL : InteractionResult.PASS;
            }
            return lobbyLocked(player, level) ? InteractionResult.FAIL : InteractionResult.PASS;
        });
        PlayerBlockBreakEvents.BEFORE.register((level, player, pos, state, be) -> !lobbyLocked(player, level));
        // spawn protection in sub servers
        PlayerBlockBreakEvents.BEFORE.register((level, player, pos, state, be) -> !blockedBySpawn(player, level, pos));
        UseBlockCallback.EVENT.register((player, level, hand, hit) -> !level.isClientSide() && !GalaxyEvents.parksShip(player, hand)
            && (blockedBySpawn(player, level, hit.getBlockPos()) || blockedBySpawn(player, level, hit.getBlockPos().relative(hit.getDirection())))
            ? InteractionResult.FAIL : InteractionResult.PASS);
        UseItemCallback.EVENT.register((player, level, hand) -> {
            if (level.isClientSide() || !blockedBySpawn(player, level, player.blockPosition())) {
                return InteractionResult.PASS;
            }
            var item = player.getItemInHand(hand).getItem();
            return item instanceof net.minecraft.world.item.BucketItem || item instanceof net.minecraft.world.item.SpawnEggItem
                ? InteractionResult.FAIL : InteractionResult.PASS;
        });
        UseEntityCallback.EVENT.register((player, level, hand, entity, hit) -> !level.isClientSide() && blockedBySpawn(player, level, entity.blockPosition())
            && (entity instanceof net.minecraft.world.entity.decoration.HangingEntity || entity instanceof net.minecraft.world.entity.decoration.ArmorStand)
            ? InteractionResult.FAIL : InteractionResult.PASS);
        AttackEntityCallback.EVENT.register((player, level, hand, entity, hit) -> !level.isClientSide() && blockedBySpawn(player, level, entity.blockPosition())
            && (entity instanceof net.minecraft.world.entity.decoration.HangingEntity || entity instanceof net.minecraft.world.entity.decoration.ArmorStand)
            ? InteractionResult.FAIL : InteractionResult.PASS);
        UseBlockCallback.EVENT.register((player, level, hand, hit) -> !level.isClientSide() && CARRYING.containsKey(player.getUUID())
            ? (hand == net.minecraft.world.InteractionHand.MAIN_HAND && drop(player) ? InteractionResult.SUCCESS : InteractionResult.FAIL) : InteractionResult.PASS);
        UseBlockCallback.EVENT.register((player, level, hand, hit) ->
            !level.isClientSide() && lobbyLocked(player, level) ? InteractionResult.FAIL : InteractionResult.PASS);
        UseItemCallback.EVENT.register((player, level, hand) -> !level.isClientSide() && CARRYING.containsKey(player.getUUID())
            ? (hand == net.minecraft.world.InteractionHand.MAIN_HAND && drop(player) ? InteractionResult.SUCCESS : InteractionResult.FAIL) : InteractionResult.PASS);
        UseItemCallback.EVENT.register((player, level, hand) -> {
            if (level.isClientSide() || !lobbyLocked(player, level)) {
                return InteractionResult.PASS;
            }
            var item = player.getItemInHand(hand);
            if (buildLocked(player, level)) {
                // build-locked sub server: no buckets or spawn eggs, everything else (bows, pearls, food) is fine
                return item.getItem() instanceof net.minecraft.world.item.BucketItem || item.getItem() instanceof net.minecraft.world.item.SpawnEggItem
                    ? InteractionResult.FAIL : InteractionResult.PASS;
            }
            // eating and drinking still work
            return item.has(DataComponents.CONSUMABLE) ? InteractionResult.PASS : InteractionResult.FAIL;
        });
        // PvP: in the lobby only ops can hurt players; in a sub server its PvP lock decides (melee, arrows, anything)
        ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) -> {
            // nobody takes damage in the lobby (an op's Kill Stick still works); falling out of the world goes back to spawn
            if (lobbyMode && entity instanceof ServerPlayer p && groupOf(p.level()).equals(LOBBY)) {
                if (source.is(net.minecraft.world.damagesource.DamageTypes.GENERIC_KILL)) { // /kill and an op's Kill Stick
                    return true;
                }
                if (source.is(net.minecraft.world.damagesource.DamageTypes.FELL_OUT_OF_WORLD)) {
                    teleport(p, spawnOf(LOBBY));
                }
                p.clearFire();
                return false;
            }
            if (!(entity instanceof ServerPlayer victim) || !(source.getEntity() instanceof Player attacker) || attacker == victim) {
                return true;
            }
            return pvpAllowed(attacker, victim);
        });

        CommandRegistrationCallback.EVENT.register((d, ctx, env) -> commands(d));
    }

    // ------------------------------------------------------------------ commands

    private static boolean op(CommandSourceStack s) {
        return s.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER);
    }

    private static final SuggestionProvider<CommandSourceStack> NAMES = (c, b) -> SharedSuggestionProvider.suggest(SUBS.keySet(), b);
    private static final SuggestionProvider<CommandSourceStack> LOCKED = (c, b) -> {
        List<String> names = new ArrayList<>();
        SUBS.values().forEach(s -> names.addAll(s.locked.values()));
        return SharedSuggestionProvider.suggest(names, b);
    };

    private static void msg(CommandContext<CommandSourceStack> c, String text, ChatFormatting color) {
        c.getSource().sendSuccess(() -> Component.literal(text).withStyle(color), false);
    }

    /** Why a sub server name can't be used, or null if it's fine. */
    public static String badName(String name) {
        if (!name.matches("[a-z0-9_]{1,24}") || name.endsWith("_nether") || name.endsWith("_end")) {
            return "Names can use a-z, 0-9 and _ (up to 24), and can't end in _nether or _end";
        }
        if (name.equals(ALL)) {
            return "\"all\" means every sub server, so it can't be a name";
        }
        if (SUBS.containsKey(name)) {
            return "There's already a sub server called " + name;
        }
        return null;
    }

    /** Folder a sub server's dimension lives in ("" overworld, "_nether", "_end"). */
    public static Path dimensionDir(MinecraftServer s, String name, String suffix) {
        return s.getWorldPath(LevelResource.ROOT).resolve("dimensions").resolve("solsmod").resolve("sub_" + name + suffix);
    }

    /** A sub server made from an imported world whose files are already in place. */
    public static void addImported(String name, long seed, BlockPos spawn) {
        // a galaxy keeps its planets in its own folder: opened as a normal world it would have none
        boolean galaxy = Galaxy.in(dimensionDir(server, name, ""));
        Sub sub = new Sub(name, galaxy ? "galaxy" : "normal", seed, spawn);
        SUBS.put(name, sub);
        openAll(sub);
        lobbyMode = true;
        save();
    }

    private static int create(CommandContext<CommandSourceStack> c, long seed) {
        String name = StringArgumentType.getString(c, "name").toLowerCase(java.util.Locale.ROOT);
        String type = StringArgumentType.getString(c, "type").toLowerCase(java.util.Locale.ROOT);
        String bad = badName(name);
        if (bad != null) {
            c.getSource().sendFailure(Component.literal(bad));
            return 0;
        }
        if (!List.of("normal", "flat", "void", "galaxy").contains(type)) {
            c.getSource().sendFailure(Component.literal("Type must be normal, flat, void or galaxy"));
            return 0;
        }
        Sub sub = new Sub(name, type, seed, BlockPos.ZERO);
        SUBS.put(name, sub);
        openAll(sub);
        sub.spawn = findSpawn(sub);
        boolean first = !lobbyMode;
        lobbyMode = true;
        save();
        msg(c, "Made sub server " + name + " (" + type + ", seed " + seed + "). Put a join NPC with /solsmod-sub npc " + name, ChatFormatting.GREEN);
        if (type.equals("galaxy")) {
            msg(c, "Everyone who joins gets their own planet. /galaxy opens their menu; /solsmod-sub galaxy " + name + " has its settings.", ChatFormatting.YELLOW);
            if (SubSettings.of(name).isDeathBanEnabled()) {
                // in a galaxy you die in battles and wake up at home; a ban would hand your planet to whoever attacks it
                SubSettings.makeOwn(name, null);
                SubSettings.of(name).setDeathBanEnabled(false);
                SubSettings.of(name).save();
                msg(c, "It has its own Solsmod settings, with the death ban off so people wake up on their planet when they die. Turn it on with /solsmod-sub settings "
                    + name + " deathban on", ChatFormatting.GRAY);
            }
        }
        if (first) {
            msg(c, "The lobby is on: the main world is now break, place and interact proof (ops in creative can still build).", ChatFormatting.YELLOW);
        }
        return 1;
    }

    private static int delete(CommandContext<CommandSourceStack> c) {
        String name = StringArgumentType.getString(c, "name");
        Sub sub = SUBS.get(name);
        if (sub == null) {
            c.getSource().sendFailure(Component.literal("There's no sub server called " + name));
            return 0;
        }
        for (ServerPlayer p : List.copyOf(server.getPlayerList().getPlayers())) {
            if (groupOf(p.level()).equals(name)) {
                transfer(p, LOBBY, true);
                p.sendSystemMessage(Component.literal("The sub server " + name + " was deleted").withStyle(ChatFormatting.RED));
            }
        }
        for (RuntimeLevelHandle h : new RuntimeLevelHandle[]{sub.over, sub.nether, sub.end}) {
            if (h != null) {
                h.delete();
            }
        }
        SUBS.remove(name);
        Galaxy.deleted(name);
        SubSettings.removeOwn(name);
        CURRENT.values().removeIf(name::equals);
        try (var players = Files.list(dir().resolve("players"))) {
            players.forEach(pd -> {
                try {
                    Files.deleteIfExists(pd.resolve(name + ".dat"));
                } catch (IOException ignored) {
                }
            });
        } catch (IOException ignored) {
        }
        save();
        msg(c, "Deleted sub server " + name, ChatFormatting.GREEN);
        return 1;
    }

    private static void commands(CommandDispatcher<CommandSourceStack> d) {
        d.register(Commands.literal("spawnzone").executes(c -> SpawnZone.toggle(c.getSource().getPlayerOrException())));
        d.register(Commands.literal("home").executes(c -> Homes.openCommand(c.getSource().getPlayerOrException()))
            .then(Commands.argument("home", StringArgumentType.greedyString())
                .suggests((c, b) -> net.minecraft.commands.SharedSuggestionProvider.suggest(
                    c.getSource().getPlayer() == null ? List.of() : Homes.names(c.getSource().getPlayer()), b))
                .executes(c -> Homes.goCommand(c.getSource().getPlayerOrException(), StringArgumentType.getString(c, "home")))));
        d.register(Commands.literal("rtp").executes(c -> SubRtp.command(c.getSource().getPlayerOrException())));
        d.register(Commands.literal("lobby").executes(c -> {
            toLobby(c.getSource().getPlayerOrException());
            return 1;
        }));
        d.register(Commands.literal("solsmod-sub")
            .then(Commands.literal("list").executes(c -> {
                if (SUBS.isEmpty()) {
                    msg(c, "No sub servers yet. Ops: /solsmod-sub create <name> <normal|flat|void|galaxy>", ChatFormatting.GRAY);
                }
                clearOldBans();
                for (Sub s : SUBS.values()) {
                    msg(c, s.name + " - " + s.type + ", " + playing(s.name) + " playing, " + s.locked.size() + " death banned", ChatFormatting.GOLD);
                }
                msg(c, "Lobby protection: " + (lobbyMode ? "on" : "off"), ChatFormatting.GRAY);
                return 1;
            }))
            .then(Commands.literal("join").then(Commands.argument("name", StringArgumentType.word()).suggests(NAMES).executes(c ->
                join(c.getSource().getPlayerOrException(), StringArgumentType.getString(c, "name")) ? 1 : 0)))
            .then(Commands.literal("create").requires(SubServers::op)
                .then(Commands.argument("name", StringArgumentType.word())
                    .then(Commands.argument("type", StringArgumentType.word())
                        .suggests((c, b) -> SharedSuggestionProvider.suggest(List.of("normal", "flat", "void", "galaxy"), b))
                        .executes(c -> create(c, new java.util.Random().nextLong()))
                        .then(Commands.argument("seed", LongArgumentType.longArg()).executes(c -> create(c, LongArgumentType.getLong(c, "seed")))))))
            .then(Commands.literal("delete").requires(SubServers::op)
                .then(Commands.argument("name", StringArgumentType.word()).suggests(NAMES)
                    .executes(c -> {
                        msg(c, "This deletes the world for good. Type /solsmod-sub delete " + StringArgumentType.getString(c, "name") + " confirm", ChatFormatting.RED);
                        return 0;
                    })
                    .then(Commands.literal("confirm").executes(SubServers::delete))))
            .then(GalaxyCommands.ops().requires(SubServers::op))
            .then(Commands.literal("npc").requires(SubServers::op)
                .then(Commands.argument("name", StringArgumentType.word()).suggests(NAMES).executes(c -> placeNpc(c, null))
                    .then(Commands.argument("skin", StringArgumentType.word()).executes(c -> placeNpc(c, StringArgumentType.getString(c, "skin"))))))
            .then(Commands.literal("npcskin").requires(SubServers::op)
                .then(Commands.argument("skin", StringArgumentType.word()).executes(c -> {
                    Mannequin npc = nearestNpc(c.getSource().getPlayerOrException());
                    if (npc == null) {
                        c.getSource().sendFailure(Component.literal("Stand within 10 blocks of a join NPC"));
                        return 0;
                    }
                    String skin = StringArgumentType.getString(c, "skin");
                    setSkin(npc, skin);
                    msg(c, "Looking up " + skin + "'s skin for the " + npcSub(npc) + " NPC...", ChatFormatting.GRAY);
                    return 1;
                })))
            .then(Commands.literal("setspawn").requires(SubServers::op).executes(c -> {
                ServerPlayer p = c.getSource().getPlayerOrException();
                Sub sub = SUBS.get(groupOf(p.level()));
                if (sub == null || !p.level().dimension().equals(sub.over.getRegistryKey())) {
                    c.getSource().sendFailure(Component.literal("Stand in a sub server's overworld to set its spawn"));
                    return 0;
                }
                sub.spawn = p.blockPosition();
                save();
                msg(c, "Spawn for " + sub.name + " set here", ChatFormatting.GREEN);
                return 1;
            }))
            .then(Commands.literal("unban").requires(SubServers::op)
                .then(Commands.argument("player", StringArgumentType.word()).suggests(LOCKED).executes(c -> unban(c, null))
                    .then(Commands.argument("name", StringArgumentType.word()).suggests(NAMES).executes(c -> unban(c, StringArgumentType.getString(c, "name"))))))
            .then(Commands.literal("import").requires(SubServers::op)
                .then(Commands.argument("name", StringArgumentType.word()).executes(c -> {
                    String name = StringArgumentType.getString(c, "name").toLowerCase(java.util.Locale.ROOT);
                    String bad = badName(name);
                    if (bad != null) {
                        c.getSource().sendFailure(Component.literal(bad));
                        return 0;
                    }
                    return WorldTransfer.ask(c.getSource().getPlayerOrException(), name) ? 1 : 0;
                })))
            .then(Commands.literal("rtp").requires(SubServers::op)
                .then(Commands.argument("name", StringArgumentType.word()).suggests(NAMES_AND_ALL)
                    .executes(c -> rtpCmd(c, null, null, null))
                    .then(Commands.literal("on").executes(c -> rtpCmd(c, true, null, null)))
                    .then(Commands.literal("off").executes(c -> rtpCmd(c, false, null, null)))
                    .then(Commands.literal("radius").then(Commands.argument("blocks", com.mojang.brigadier.arguments.IntegerArgumentType.integer(16, 100000))
                        .executes(c -> rtpCmd(c, null, com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(c, "blocks"), null))))
                    .then(Commands.literal("firstjoin")
                        .then(Commands.literal("on").executes(c -> rtpCmd(c, null, null, true)))
                        .then(Commands.literal("off").executes(c -> rtpCmd(c, null, null, false))))))
            .then(Commands.literal("gamemode").requires(SubServers::op)
                .then(Commands.argument("world", StringArgumentType.word()).suggests(NAMES_AND_LOBBY)
                    .executes(c -> gamemodeCmd(c, null, null))
                    .then(Commands.argument("mode", StringArgumentType.word())
                        .suggests((c, b) -> net.minecraft.commands.SharedSuggestionProvider.suggest(List.of("survival", "creative", "adventure", "spectator", "default"), b))
                        .executes(c -> gamemodeCmd(c, StringArgumentType.getString(c, "mode"), null))
                        .then(Commands.literal("always").executes(c -> gamemodeCmd(c, StringArgumentType.getString(c, "mode"), true)))
                        .then(Commands.literal("firsttime").executes(c -> gamemodeCmd(c, StringArgumentType.getString(c, "mode"), false))))))
            .then(Commands.literal("settings").requires(SubServers::op)
                .then(Commands.argument("name", StringArgumentType.word()).suggests(NAMES_AND_ALL)
                    .executes(c -> settingsCmd(c, null))
                    .then(Commands.literal("own").executes(c -> settingsCmd(c, true)))
                    .then(Commands.literal("shared").executes(c -> settingsCmd(c, false)))
                    .then(Commands.literal("deathban")
                        .executes(c -> deathBanCmd(c, null))
                        .then(Commands.argument("value", StringArgumentType.word())
                            .suggests((c, b) -> net.minecraft.commands.SharedSuggestionProvider.suggest(List.of("on", "off", "kick", "permanent", "30m", "1h", "1d", "7d"), b))
                            .executes(c -> deathBanCmd(c, StringArgumentType.getString(c, "value")))))))
            .then(Commands.literal("copy").requires(SubServers::op)
                .then(Commands.argument("from", StringArgumentType.word()).suggests(NAMES)
                    .then(Commands.argument("to", StringArgumentType.word()).suggests(NAMES_AND_ALL).executes(SubServers::copyCmd))))
            .then(Commands.literal("difficulty").requires(SubServers::op)
                .then(Commands.argument("name", StringArgumentType.word()).suggests(NAMES_AND_ALL)
                    .executes(c -> difficultyCmd(c, null))
                    .then(Commands.argument("level", StringArgumentType.word())
                        .suggests((c, b) -> net.minecraft.commands.SharedSuggestionProvider.suggest(List.of("peaceful", "easy", "normal", "hard", "default"), b))
                        .executes(c -> difficultyCmd(c, StringArgumentType.getString(c, "level"))))))
            .then(Commands.literal("home").requires(SubServers::op)
                .then(Commands.argument("name", StringArgumentType.word()).suggests(NAMES_AND_ALL)
                    .executes(c -> homeCmd(c, null))
                    .then(Commands.literal("on").executes(c -> homeCmd(c, true)))
                    .then(Commands.literal("off").executes(c -> homeCmd(c, false)))))
            .then(Commands.literal("returnspot").requires(SubServers::op)
                .then(Commands.argument("name", StringArgumentType.word()).suggests(NAMES_AND_ALL)
                    .executes(c -> returnCmd(c, null))
                    .then(Commands.literal("on").executes(c -> returnCmd(c, true)))
                    .then(Commands.literal("off").executes(c -> returnCmd(c, false)))))
            .then(Commands.literal("locatorbar").requires(SubServers::op)
                .then(Commands.argument("name", StringArgumentType.word()).suggests(NAMES_AND_ALL)
                    .executes(c -> locatorCmd(c, null))
                    .then(Commands.literal("on").executes(c -> locatorCmd(c, true)))
                    .then(Commands.literal("off").executes(c -> locatorCmd(c, false)))))
            .then(Commands.literal("spawnprotect").requires(SubServers::op)
                .then(Commands.argument("name", StringArgumentType.word()).suggests(NAMES_AND_ALL)
                    .executes(c -> spawnProtect(c, -1))
                    .then(Commands.literal("on").executes(c -> spawnProtect(c, 16)))
                    .then(Commands.literal("off").executes(c -> spawnProtect(c, 0)))
                    .then(Commands.argument("radius", com.mojang.brigadier.arguments.IntegerArgumentType.integer(1, 1000))
                        .executes(c -> spawnProtect(c, com.mojang.brigadier.arguments.IntegerArgumentType.getInteger(c, "radius"))))))
            .then(Commands.literal("lock").requires(SubServers::op)
                .then(Commands.argument("name", StringArgumentType.word()).suggests(NAMES_AND_ALL)
                    .executes(SubServers::showLocks)
                    .then(Commands.argument("what", StringArgumentType.word())
                        .suggests((c, b) -> SharedSuggestionProvider.suggest(List.of("join", "build", "pvp"), b))
                        .then(Commands.literal("rank").then(Commands.argument("rank", StringArgumentType.word())
                            .suggests((c, b) -> SharedSuggestionProvider.suggest(List.of("builder", "op", "owner", "none"), b))
                            .executes(c -> editLock(c, "rank"))))
                        .then(Commands.literal("add").then(Commands.argument("player", StringArgumentType.word())
                            .suggests((c, b) -> SharedSuggestionProvider.suggest(c.getSource().getOnlinePlayerNames(), b))
                            .executes(c -> editLock(c, "add"))))
                        .then(Commands.literal("remove").then(Commands.argument("player", StringArgumentType.word())
                            .suggests((c, b) -> {
                                String name = StringArgumentType.getString(c, "name");
                                String what = StringArgumentType.getString(c, "what");
                                List<Sub> subs = name.equals(ALL) ? List.copyOf(SUBS.values()) : SUBS.containsKey(name) ? List.of(SUBS.get(name)) : List.of();
                                java.util.Set<String> names = new java.util.LinkedHashSet<>();
                                subs.forEach(sub -> names.addAll(sub.lock(what).names));
                                return SharedSuggestionProvider.suggest(names, b);
                            })
                            .executes(c -> editLock(c, "remove"))))
                        .then(Commands.literal("clear").executes(c -> editLock(c, "clear"))))))
            .then(Commands.literal("lobby").requires(SubServers::op)
                .then(Commands.literal("on").executes(c -> {
                    lobbyMode = true;
                    save();
                    msg(c, "Lobby on: the main world is protected and players rejoin in the lobby", ChatFormatting.GREEN);
                    return 1;
                }))
                .then(Commands.literal("off").executes(c -> {
                    lobbyMode = false;
                    save();
                    msg(c, "Lobby off: the main world is a normal world again", ChatFormatting.YELLOW);
                    return 1;
                }))));
    }

    private static int placeNpc(CommandContext<CommandSourceStack> c, String skin) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        String name = StringArgumentType.getString(c, "name");
        if (!SUBS.containsKey(name)) {
            c.getSource().sendFailure(Component.literal("There's no sub server called " + name));
            return 0;
        }
        Mannequin npc = spawnNpc(c.getSource().getPlayerOrException(), name);
        if (skin != null) {
            setSkin(npc, skin);
        }
        msg(c, "Placed a join NPC for " + name + (skin != null ? " wearing " + skin + "'s skin" : "") + ". Sneak-punch it in creative to remove it.", ChatFormatting.GREEN);
        return 1;
    }

    private static final Identifier NO_LOCATOR = Identifier.fromNamespaceAndPath("solsmod", "no_locator_bar");

    /** No locator bar in the lobby; in a sub server its locator bar setting decides. Hides you and hides others from you. */
    private static void locatorBar(ServerPlayer p) {
        String g = groupOf(p.level());
        Sub sub = g.equals(LOBBY) ? null : SUBS.get(g);
        boolean show = g.equals(LOBBY) ? !lobbyMode : sub == null || sub.locatorBar;
        boolean changed = false;
        for (var attr : List.of(net.minecraft.world.entity.ai.attributes.Attributes.WAYPOINT_TRANSMIT_RANGE,
                net.minecraft.world.entity.ai.attributes.Attributes.WAYPOINT_RECEIVE_RANGE)) {
            var inst = p.getAttribute(attr);
            if (inst == null || inst.hasModifier(NO_LOCATOR) != show) {
                continue;
            }
            if (show) {
                inst.removeModifier(NO_LOCATOR);
            } else {
                inst.addTransientModifier(new net.minecraft.world.entity.ai.attributes.AttributeModifier(NO_LOCATOR, -1.0,
                    net.minecraft.world.entity.ai.attributes.AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL));
            }
            changed = true;
        }
        if (changed) {
            p.level().getWaypointManager().remakeConnections(p);
            p.level().getWaypointManager().updatePlayer(p);
        }
    }

    /** The name that means every sub server (a sub server can't take it as its name). */
    static final String ALL = "all";

    private static final com.mojang.brigadier.suggestion.SuggestionProvider<CommandSourceStack> NAMES_AND_LOBBY = (c, b) -> {
        List<String> all = new ArrayList<>(List.of("lobby", ALL));
        all.addAll(SUBS.keySet());
        return net.minecraft.commands.SharedSuggestionProvider.suggest(all, b);
    };

    private static final com.mojang.brigadier.suggestion.SuggestionProvider<CommandSourceStack> NAMES_AND_ALL = (c, b) -> {
        List<String> all = new ArrayList<>(List.of(ALL));
        all.addAll(SUBS.keySet());
        return SharedSuggestionProvider.suggest(all, b);
    };

    /** The sub servers a command's name means: that one, or every one for "all". Null if there's none (already said). */
    private static List<Sub> targets(CommandContext<CommandSourceStack> c, String name) {
        if (name.equals(ALL)) {
            if (SUBS.isEmpty()) {
                c.getSource().sendFailure(Component.literal("There are no sub servers yet"));
                return null;
            }
            return List.copyOf(SUBS.values());
        }
        Sub sub = SUBS.get(name);
        if (sub == null) {
            c.getSource().sendFailure(Component.literal("There's no sub server called " + name));
            return null;
        }
        return List.of(sub);
    }

    private static int gamemodeCmd(CommandContext<CommandSourceStack> c, String mode, Boolean always) {
        String w = StringArgumentType.getString(c, "world");
        boolean lobby = w.equals("lobby");
        List<Sub> subs = lobby ? List.of() : targets(c, w);
        if (!lobby && subs == null) {
            return 0;
        }
        GameType m = null;
        if (mode != null) {
            m = mode.equals("default") ? null : GameType.byName(mode, null);
            if (m == null && !mode.equals("default")) {
                c.getSource().sendFailure(Component.literal("Game modes: survival, creative, adventure, spectator, default"));
                return 0;
            }
        }
        if (lobby) {
            if (mode != null) {
                lobbyGamemode = m;
                if (always != null) {
                    lobbyGamemodeAlways = always;
                }
                save();
                applyGamemodeToPlayers(LOBBY);
            }
            msg(c, lobbyGamemodeText(), ChatFormatting.GREEN);
            return 1;
        }
        for (Sub sub : subs) {
            if (mode != null) {
                setGamemode(sub, m, always);
            }
            msg(c, sub.name + " game mode: " + gamemodeText(sub), ChatFormatting.GREEN);
        }
        return 1;
    }

    /** Sets a sub server's game mode (and when it applies) and puts the people in it into it now. */
    private static void setGamemode(Sub sub, GameType m, Boolean always) {
        sub.gamemode = m;
        if (always != null) {
            sub.gamemodeAlways = always;
        }
        save();
        applyGamemodeToPlayers(sub.name);
    }

    private static void applyGamemodeToPlayers(String group) {
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (groupOf(p.level()).equals(group)) {
                applyGamemode(p, group, false);
            }
        }
    }

    private static String lobbyGamemodeText() {
        GameType m = lobbyGamemode;
        return "lobby game mode: " + (m == null ? "not set (people keep theirs)"
            : m.getName() + (lobbyGamemodeAlways ? ", set every time someone comes in (not ops and Builders)" : ", set the first time someone comes in"));
    }

    private static String gamemodeText(Sub sub) {
        GameType m = sub.gamemode;
        return m == null ? "the server's default (" + server.getDefaultGameType().getName() + ")"
            : m.getName() + (sub.gamemodeAlways ? ", set every time someone comes in (not ops and Builders)" : ", set the first time someone comes in");
    }

    private static int settingsCmd(CommandContext<CommandSourceStack> c, Boolean own) {
        String name = StringArgumentType.getString(c, "name");
        List<Sub> subs = targets(c, name);
        if (subs == null) {
            return 0;
        }
        for (Sub sub : subs) {
            if (own != null) {
                if (own && !SubSettings.hasOwn(sub.name)) {
                    SubSettings.makeOwn(sub.name, null);
                } else if (!own) {
                    SubSettings.removeOwn(sub.name);
                }
            }
            msg(c, SubSettings.hasOwn(sub.name)
                ? sub.name + " has its own Solsmod settings. Change them with /solsmod-setting while you're in " + sub.name + " (from the console or elsewhere, /solsmod-setting changes the server's)."
                : sub.name + " uses the server's Solsmod settings. /solsmod-sub settings " + sub.name + " own gives it its own copy.", ChatFormatting.GREEN);
        }
        return 1;
    }

    /**
     * /solsmod-sub settings <name|all> deathban [on|off|kick|permanent|<length>]. "all" also changes the server's own
     * settings, so shared sub servers follow without getting their own copy.
     */
    private static int deathBanCmd(CommandContext<CommandSourceStack> c, String value) {
        String name = StringArgumentType.getString(c, "name");
        List<Sub> subs = targets(c, name);
        if (subs == null) {
            return 0;
        }
        boolean all = name.equals(ALL);
        if (value != null) {
            String v = value.toLowerCase(java.util.Locale.ROOT);
            Boolean on = v.equals("on") || v.equals("true") ? Boolean.TRUE : v.equals("off") || v.equals("false") ? Boolean.FALSE : null;
            String length = on == null ? OrbitalStrikeCommands.banLength(v) : null;
            if (on == null && length == null) {
                c.getSource().sendFailure(Component.literal("Use on, off, kick, permanent, or a length like 30m, 1h or 7d"));
                return 0;
            }
            List<OrbitalStrikeConfig> configs = new ArrayList<>();
            if (all) {
                configs.add(OrbitalStrikeWemmbuMod.mainConfig());
            }
            for (Sub sub : subs) {
                if (!all && !SubSettings.hasOwn(sub.name)) {
                    SubSettings.makeOwn(sub.name, null);
                    msg(c, sub.name + " now has its own Solsmod settings, so this changes only " + sub.name + ".", ChatFormatting.GRAY);
                }
                if (SubSettings.hasOwn(sub.name)) {
                    configs.add(SubSettings.of(sub.name));
                }
            }
            for (OrbitalStrikeConfig config : configs) {
                // picking a length (or kick) turns the death ban on
                config.setDeathBanEnabled(on == null || on);
                if (length != null) {
                    config.setBanDuration(length);
                }
                config.save();
            }
        }
        for (Sub sub : subs) {
            msg(c, sub.name + " death ban: " + deathBanText(SubSettings.of(sub.name)), ChatFormatting.GREEN);
        }
        if (all) {
            msg(c, "The server's own death ban: " + deathBanText(OrbitalStrikeWemmbuMod.mainConfig()), ChatFormatting.GREEN);
        }
        int back = value == null ? 0 : clearOldBans();
        if (back > 0) {
            msg(c, back + (back == 1 ? " death ban" : " death bans") + " lifted: they can join again", ChatFormatting.GREEN);
        }
        return 1;
    }

    private static String deathBanText(OrbitalStrikeConfig config) {
        return config.isDeathBanEnabled() ? "ON, " + OrbitalStrikeCommands.describeBanDuration(config) : "OFF";
    }

    /** /solsmod-sub copy <from> <to>: gives `to` the same settings as `from` (not its spawn, homes or bans). */
    private static int copyCmd(CommandContext<CommandSourceStack> c) {
        String from = StringArgumentType.getString(c, "from");
        String to = StringArgumentType.getString(c, "to");
        Sub src = SUBS.get(from);
        if (src == null) {
            c.getSource().sendFailure(Component.literal("There's no sub server called " + from));
            return 0;
        }
        List<Sub> targets = targets(c, to);
        if (targets == null) {
            return 0;
        }
        List<Sub> dsts = targets.stream().filter(d -> d != src).toList();
        if (dsts.isEmpty()) {
            c.getSource().sendFailure(Component.literal(to.equals(ALL) ? "There's no other sub server to copy " + from + " to" : "Pick a different sub server to copy " + from + " to"));
            return 0;
        }
        for (Sub dst : dsts) {
            dst.protect = src.protect;
            dst.locatorBar = src.locatorBar;
            dst.rtp = src.rtp;
            dst.rtpRadius = src.rtpRadius;
            dst.rtpFirstJoin = src.rtpFirstJoin;
            dst.returnSpot = src.returnSpot;
            dst.homesOn = src.homesOn;
            dst.locks.clear();
            src.locks.forEach((k, l) -> {
                if (l.on()) {
                    dst.locks.put(k, SubLock.load(l.save()));
                }
            });
            setGamemode(dst, src.gamemode, src.gamemodeAlways);
            setDifficulty(dst, src.difficulty);
            SubSettings.copy(from, dst.name);
            msg(c, "Copied " + from + "'s settings to " + dst.name + ". Its spawn, homes and bans stay as they are.", ChatFormatting.GREEN);
        }
        save();
        return 1;
    }

    /** Monsters spawn or not by the sub server's own difficulty (none on peaceful). */
    static void spawnFlags(Sub sub) {
        for (var h : new RuntimeLevelHandle[] {sub.over, sub.nether, sub.end}) {
            if (h != null) {
                h.asLevel().setSpawnSettings(h.asLevel().isSpawningMonsters());
            }
        }
    }

    /** Tells the player's game the difficulty of the world they're in (it shows in the pause menu and F3). */
    static void sendDifficulty(ServerPlayer p) {
        var data = p.level().getLevelData();
        p.connection.send(new net.minecraft.network.protocol.game.ClientboundChangeDifficultyPacket(data.getDifficulty(), data.isDifficultyLocked()));
    }

    /** Sets a sub server's own difficulty (null = the same as the main world's) and applies it to its worlds and the people in it. */
    private static void setDifficulty(Sub sub, net.minecraft.world.Difficulty d) {
        sub.difficulty = d;
        for (RuntimeLevelConfig cfg : sub.configs) {
            cfg.setMirrorOverworldDifficulty(d == null);
            if (d != null) {
                cfg.setDifficulty(d);
            }
        }
        save();
        spawnFlags(sub);
        for (ServerPlayer p : server.getPlayerList().getPlayers()) {
            if (groupOf(p.level()).equals(sub.name)) {
                sendDifficulty(p);
            }
        }
    }

    private static int difficultyCmd(CommandContext<CommandSourceStack> c, String level) {
        String name = StringArgumentType.getString(c, "name");
        List<Sub> subs = targets(c, name);
        if (subs == null) {
            return 0;
        }
        net.minecraft.world.Difficulty d = null;
        if (level != null) {
            d = level.equals("default") ? null : net.minecraft.world.Difficulty.byName(level);
            if (d == null && !level.equals("default")) {
                c.getSource().sendFailure(Component.literal("Difficulties: peaceful, easy, normal, hard, default"));
                return 0;
            }
        }
        for (Sub sub : subs) {
            if (level != null) {
                setDifficulty(sub, d);
            }
            net.minecraft.world.Difficulty now = sub.over != null ? sub.over.asLevel().getDifficulty() : server.getWorldData().getDifficulty();
            msg(c, sub.name + " difficulty: " + now.getSerializedName() + (sub.difficulty == null ? " (same as the main world)" : ""), ChatFormatting.GREEN);
        }
        return 1;
    }

    private static int homeCmd(CommandContext<CommandSourceStack> c, Boolean on) {
        List<Sub> subs = targets(c, StringArgumentType.getString(c, "name"));
        if (subs == null) {
            return 0;
        }
        for (Sub sub : subs) {
            if (on != null) {
                sub.homesOn = on;
            }
            msg(c, sub.name + " homes: " + (sub.homesOn ? "on (players use /home, up to " + Homes.MAX + " each)" : "off"), sub.homesOn ? ChatFormatting.GREEN : ChatFormatting.GRAY);
        }
        if (on != null) {
            save();
        }
        return 1;
    }

    private static int rtpCmd(CommandContext<CommandSourceStack> c, Boolean on, Integer radius, Boolean firstJoin) {
        List<Sub> subs = targets(c, StringArgumentType.getString(c, "name"));
        if (subs == null) {
            return 0;
        }
        for (Sub sub : subs) {
            if (on != null) {
                sub.rtp = on;
            }
            if (radius != null) {
                sub.rtpRadius = radius;
            }
            if (firstJoin != null) {
                sub.rtpFirstJoin = firstJoin;
            }
            msg(c, sub.name + " RTP: /rtp " + (sub.rtp ? "on" : "off") + ", up to " + sub.rtpRadius + " blocks from spawn, first join RTP "
                + (sub.rtpFirstJoin ? "on (it becomes their spawn)" : "off") + (sub.type.equals("void") ? ". Void worlds have no ground to RTP to." : ""), ChatFormatting.GREEN);
        }
        save();
        return 1;
    }

    private static int returnCmd(CommandContext<CommandSourceStack> c, Boolean on) {
        List<Sub> subs = targets(c, StringArgumentType.getString(c, "name"));
        if (subs == null) {
            return 0;
        }
        for (Sub sub : subs) {
            if (on != null) {
                sub.returnSpot = on;
            }
            msg(c, sub.returnSpot ? sub.name + ": joining again puts you back where you left" : sub.name + ": joining again puts you at your spawn there",
                ChatFormatting.GREEN);
        }
        if (on != null) {
            save();
        }
        return 1;
    }

    private static int locatorCmd(CommandContext<CommandSourceStack> c, Boolean on) {
        List<Sub> subs = targets(c, StringArgumentType.getString(c, "name"));
        if (subs == null) {
            return 0;
        }
        for (Sub sub : subs) {
            if (on != null) {
                sub.locatorBar = on;
            }
            msg(c, sub.name + " locator bar: " + (sub.locatorBar ? "on" : "off"), sub.locatorBar ? ChatFormatting.GREEN : ChatFormatting.GRAY);
        }
        if (on != null) {
            save();
        }
        return 1;
    }

    private static int spawnProtect(CommandContext<CommandSourceStack> c, int radius) {
        List<Sub> subs = targets(c, StringArgumentType.getString(c, "name"));
        if (subs == null) {
            return 0;
        }
        for (Sub sub : subs) {
            if (radius >= 0) {
                sub.protect = radius;
            }
            msg(c, sub.protect <= 0 ? sub.name + " has no spawn protection"
                : sub.name + " spawn protection: a circle " + sub.protect + " blocks around " + sub.spawn.getX() + ", " + sub.spawn.getZ()
                    + " (ops and Builders can still build; /spawnzone shows it)", sub.protect > 0 ? ChatFormatting.GREEN : ChatFormatting.GRAY);
        }
        if (radius >= 0) {
            save();
        }
        return 1;
    }

    private static int showLocks(CommandContext<CommandSourceStack> c) {
        List<Sub> subs = targets(c, StringArgumentType.getString(c, "name"));
        if (subs == null) {
            return 0;
        }
        for (Sub sub : subs) {
            for (String what : List.of("join", "build", "pvp")) {
                SubLock l = sub.lock(what);
                msg(c, sub.name + " " + what + ": " + l.describe() + (l.names.isEmpty() ? "" : " (" + String.join(", ", l.names) + ")"),
                    l.on() ? ChatFormatting.GOLD : ChatFormatting.GRAY);
            }
        }
        return 1;
    }

    private static int editLock(CommandContext<CommandSourceStack> c, String action) {
        String name = StringArgumentType.getString(c, "name");
        String what = StringArgumentType.getString(c, "what").toLowerCase(java.util.Locale.ROOT);
        List<Sub> subs = targets(c, name);
        if (subs == null) {
            return 0;
        }
        if (!List.of("join", "build", "pvp").contains(what)) {
            c.getSource().sendFailure(Component.literal("Lock join, build or pvp"));
            return 0;
        }
        Ranks.Rank rank = null;
        if (action.equals("rank")) {
            rank = switch (StringArgumentType.getString(c, "rank").toLowerCase(java.util.Locale.ROOT)) {
                case "builder" -> Ranks.Rank.BUILDER;
                case "op" -> Ranks.Rank.OP;
                case "owner" -> Ranks.Rank.OWNER;
                case "none" -> Ranks.Rank.NONE;
                default -> null;
            };
            if (rank == null) {
                c.getSource().sendFailure(Component.literal("Rank must be builder, op, owner or none"));
                return 0;
            }
        }
        String player = action.equals("add") || action.equals("remove") ? StringArgumentType.getString(c, "player").toLowerCase(java.util.Locale.ROOT) : null;
        if (action.equals("add") && Disguise.onlyDisguise(c.getSource(), player)) {
            return 0;
        }
        for (Sub sub : subs) {
            SubLock l = sub.lock(what);
            switch (action) {
                case "rank" -> l.minRank = rank;
                case "add" -> l.names.add(player);
                case "remove" -> l.names.remove(player);
                default -> {
                    l.minRank = Ranks.Rank.NONE;
                    l.names.clear();
                }
            }
            msg(c, sub.name + " " + what + ": " + l.describe() + (l.names.isEmpty() ? "" : " (" + String.join(", ", l.names) + ")"), ChatFormatting.GREEN);
        }
        save();
        return 1;
    }

    private static int unban(CommandContext<CommandSourceStack> c, String only) {
        String player = StringArgumentType.getString(c, "player");
        int n = 0;
        for (Sub s : SUBS.values()) {
            if (only == null || s.name.equals(only)) {
                n += s.locked.values().removeIf(v -> v.equalsIgnoreCase(player)) ? 1 : 0;
            }
        }
        save();
        if (n == 0) {
            c.getSource().sendFailure(Component.literal(player + " isn't death banned from " + (only == null ? "any sub server" : only)));
            return 0;
        }
        msg(c, player + " can join again (" + n + " sub server" + (n == 1 ? "" : "s") + ")", ChatFormatting.GREEN);
        return n;
    }

    private SubServers() {
    }
}
