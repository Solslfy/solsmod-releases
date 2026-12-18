package dev.stone.solsmod.sub;

import com.mojang.authlib.GameProfile;
import com.mojang.brigadier.arguments.StringArgumentType;
import dev.stone.solsmod.SolsMod;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoRemovePacket;
import net.minecraft.network.protocol.game.ClientboundPlayerInfoUpdatePacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;

/**
 * /disguise <name> (ops and the Owner): everyone sees you as another name above your head, in the tab list and in
 * chat, with no rank tag. Your real account, skin and permissions don't change, and commands still use your real
 * name. Lasts through rejoining until /undisguise. Ops can see who's who with /realname.
 */
public final class Disguise {
    private static final Map<UUID, String> NAMES = new HashMap<>();
    /** Disguised players who chose to keep showing their real rank. */
    private static final java.util.Set<UUID> KEEP_RANK = new java.util.HashSet<>();

    /** True if this player is disguised and chose to keep their rank tag. */
    public static boolean keepsRank(ServerPlayer p) {
        return NAMES.containsKey(p.getUUID()) && KEEP_RANK.contains(p.getUUID());
    }
    private static MinecraftServer server;

    /** The name this player is disguised as, or null. */
    public static String nameOf(ServerPlayer p) {
        return NAMES.get(p.getUUID());
    }

    /** The profile other players are sent: the disguise name, with the real skin. */
    public static GameProfile shownProfile(ServerPlayer p) {
        String n = NAMES.get(p.getUUID());
        GameProfile real = p.getGameProfile();
        return n == null ? real : new GameProfile(real.id(), n, real.properties());
    }

    private static boolean allowed(CommandSourceStack s) {
        if (s.getPlayer() == null) {
            return s.permissions().hasPermission(net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER);
        }
        return Ranks.has(s.getPlayer(), Ranks.Perm.DISGUISE);
    }

    public static void register() {
        ServerLifecycleEvents.SERVER_STARTED.register(s -> {
            server = s;
            load();
        });
        CommandRegistrationCallback.EVENT.register((d, ctx, env) -> {
            d.register(Commands.literal("disguise").requires(Disguise::allowed)
                .then(Commands.argument("name", StringArgumentType.word())
                    .executes(c -> disguise(c, false))
                    .then(Commands.literal("hiderank").executes(c -> disguise(c, false)))
                    .then(Commands.literal("showrank").executes(c -> disguise(c, true)))));
            d.register(Commands.literal("undisguise").requires(Disguise::allowed).executes(c -> {
                ServerPlayer p = c.getSource().getPlayerOrException();
                KEEP_RANK.remove(p.getUUID());
                String old = NAMES.remove(p.getUUID());
                if (old == null) {
                    c.getSource().sendFailure(Component.literal("You're not disguised"));
                    return 0;
                }
                Ranks.forgetTeamEntry(old);
                save();
                apply(p);
                c.getSource().sendSuccess(() -> Component.literal("You show as yourself again").withStyle(ChatFormatting.GREEN), false);
                return 1;
            }));
            d.register(Commands.literal("realname").requires(Disguise::allowed).executes(c -> {
                StringBuilder sb = new StringBuilder();
                for (ServerPlayer o : c.getSource().getServer().getPlayerList().getPlayers()) {
                    String n = nameOf(o);
                    if (n != null) {
                        sb.append("\n ").append(n).append(" (real: ").append(o.getGameProfile().name()).append(")");
                    }
                }
                c.getSource().sendSuccess(() -> Component.literal(sb.isEmpty() ? "Nobody online is disguised" : "Disguised players:" + sb)
                    .withStyle(ChatFormatting.GRAY), false);
                return 1;
            }));
        });
    }

    private static int disguise(com.mojang.brigadier.context.CommandContext<CommandSourceStack> c, boolean showRank)
        throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer p = c.getSource().getPlayerOrException();
        String n = StringArgumentType.getString(c, "name");
        if (!n.matches("[A-Za-z0-9_]{3,16}")) {
            c.getSource().sendFailure(Component.literal("A name is 3 to 16 letters, numbers or _"));
            return 0;
        }
        for (ServerPlayer o : c.getSource().getServer().getPlayerList().getPlayers()) {
            if (o != p && (o.getGameProfile().name().equalsIgnoreCase(n) || n.equalsIgnoreCase(nameOf(o)))) {
                c.getSource().sendFailure(Component.literal(n + " is on the server right now, pick another name"));
                return 0;
            }
        }
        String before = NAMES.put(p.getUUID(), n);
        if (before != null && !before.equals(n)) {
            Ranks.forgetTeamEntry(before); // the old disguise name leaves its rank team
        }
        if (showRank) {
            KEEP_RANK.add(p.getUUID());
        } else {
            KEEP_RANK.remove(p.getUUID());
        }
        save();
        apply(p);
        c.getSource().sendSuccess(() -> Component.literal("You now show as " + n + (showRank ? " with your rank" : " with no rank")
            + ". /undisguise to stop.").withStyle(ChatFormatting.GREEN), false);
        return 1;
    }

    /** Re-sends the player to everyone so the new (or real) name shows above the head and in the tab list. */
    static void apply(ServerPlayer p) {
        MinecraftServer s = p.level().getServer();
        Ranks.forceRefresh(p);
        s.getPlayerList().broadcastAll(new ClientboundPlayerInfoRemovePacket(List.of(p.getUUID())));
        s.getPlayerList().broadcastAll(ClientboundPlayerInfoUpdatePacket.createPlayerInitializing(List.of(p)));
        for (ServerPlayer other : s.getPlayerList().getPlayers()) {
            if (other != p && other.level() == p.level()) {
                dev.stone.solsmod.mixin.ChunkMapAccessor map = (dev.stone.solsmod.mixin.ChunkMapAccessor) p.level().getChunkSource().chunkMap;
                Object tracked = map.solsmod$getEntityMap().get(p.getId());
                if (tracked instanceof dev.stone.solsmod.mixin.TrackedEntityInvoker t) {
                    t.solsmod$removePlayer(other);
                    t.solsmod$updatePlayer(other);
                }
            }
        }
    }

    private static Path file() {
        return server.getWorldPath(LevelResource.ROOT).resolve("solsmod").resolve("disguises.dat");
    }

    private static void load() {
        NAMES.clear();
        KEEP_RANK.clear();
        if (!Files.exists(file())) {
            return;
        }
        try {
            CompoundTag t = NbtIo.readCompressed(file(), NbtAccounter.unlimitedHeap());
            for (String k : t.keySet()) {
                try {
                    if (k.startsWith("keeprank_")) {
                        KEEP_RANK.add(UUID.fromString(k.substring(9)));
                    } else {
                        NAMES.put(UUID.fromString(k), t.getStringOr(k, ""));
                    }
                } catch (IllegalArgumentException ignored) {
                }
            }
            NAMES.values().removeIf(String::isEmpty);
        } catch (IOException e) {
            SolsMod.LOGGER.error("Couldn't read disguises", e);
        }
    }

    private static void save() {
        CompoundTag t = new CompoundTag();
        NAMES.forEach((id, n) -> t.putString(id.toString(), n));
        KEEP_RANK.forEach(id -> t.putString("keeprank_" + id, "1"));
        try {
            Files.createDirectories(file().getParent());
            NbtIo.writeCompressed(t, file());
        } catch (IOException e) {
            SolsMod.LOGGER.error("Couldn't save disguises", e);
        }
    }

    private Disguise() {
    }
}
