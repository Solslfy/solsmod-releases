package dev.stone.solsmod.sub;

import dev.stone.solsmod.SolsMod;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.players.NameAndId;
import net.minecraft.world.level.storage.LevelResource;

/**
 * What the staff did to whom (world/solsmod/moderation.dat): who's muted and frozen right now, and everyone's history.
 * Who's banned is in the game's own ban list. Saved right after every change, so a crash loses nothing.
 */
final class ModRecords {
    /** Each player's newest records are kept, up to this many. */
    private static final int KEPT = 200;

    /** Who did something (id null: the server), with the name they showed under and if they were vanished right then. */
    record By(UUID id, String name, String disguise, boolean vanished) {
    }

    /** One thing that was done: "muted", by whom, when, for how long (0: for good, or it has no length). */
    record Entry(String what, By by, long at, long lasts, String reason) {
        CompoundTag save() {
            CompoundTag t = new CompoundTag();
            t.putString("what", this.what);
            if (this.by.id() != null) {
                t.putString("by", this.by.id().toString());
            }
            t.putString("by_name", this.by.name());
            if (this.by.disguise() != null) {
                t.putString("by_disguise", this.by.disguise());
            }
            t.putBoolean("by_vanished", this.by.vanished());
            t.putLong("at", this.at);
            t.putLong("lasts", this.lasts);
            t.putString("reason", this.reason);
            return t;
        }

        static Entry load(CompoundTag t) {
            return new Entry(t.getStringOr("what", ""), new By(t.getString("by").map(UUID::fromString).orElse(null), t.getStringOr("by_name", "Server"),
                t.getString("by_disguise").orElse(null), t.getBooleanOr("by_vanished", false)),
                t.getLongOr("at", 0L), t.getLongOr("lasts", 0L), t.getStringOr("reason", ""));
        }
    }

    static final class Person {
        String name;
        boolean muted;
        /** When the mute ends, or 0 when it doesn't by itself. */
        long mutedUntil;
        String muteReason = "";
        boolean frozen;
        /** Warnings they got while they were offline and haven't seen yet: the newest ones in the history. */
        int unseen;
        final List<Entry> history = new ArrayList<>();

        Person(String name) {
            this.name = name;
        }

        long count(String what) {
            return this.history.stream().filter(e -> e.what().equals(what)).count();
        }

        void add(Entry e) {
            this.history.add(e);
            while (this.history.size() > KEPT) {
                this.history.removeFirst();
            }
        }
    }

    /** Chat asks who's muted, and that can come from another thread. */
    private static final Map<UUID, Person> PEOPLE = new ConcurrentHashMap<>();
    private static MinecraftServer server;

    static Person get(UUID id) {
        return PEOPLE.get(id);
    }

    static Person of(NameAndId who) {
        Person p = PEOPLE.computeIfAbsent(who.id(), k -> new Person(who.name()));
        p.name = who.name();
        return p;
    }

    static Map<UUID, Person> all() {
        return PEOPLE;
    }

    private static Path file() {
        return server.getWorldPath(LevelResource.ROOT).resolve("solsmod").resolve("moderation.dat");
    }

    static void load(MinecraftServer s) {
        server = s;
        load();
    }

    private static void load() {
        PEOPLE.clear();
        if (!Files.exists(file())) {
            return;
        }
        try {
            CompoundTag all = NbtIo.readCompressed(file(), NbtAccounter.unlimitedHeap());
            for (String id : all.keySet()) {
                CompoundTag t = all.getCompoundOrEmpty(id);
                Person p = new Person(t.getStringOr("name", id.substring(0, 8)));
                p.muted = t.getBooleanOr("muted", false);
                p.mutedUntil = t.getLongOr("muted_until", 0L);
                p.muteReason = t.getStringOr("mute_reason", "");
                p.frozen = t.getBooleanOr("frozen", false);
                p.unseen = t.getIntOr("unseen", 0);
                for (var e : t.getListOrEmpty("history")) {
                    e.asCompound().ifPresent(c -> p.history.add(Entry.load(c)));
                }
                PEOPLE.put(UUID.fromString(id), p);
            }
        } catch (IOException | RuntimeException e) {
            SolsMod.LOGGER.error("Couldn't read the moderation records, so they're kept as moderation.dat.broken", e);
            try {
                Files.move(file(), file().resolveSibling("moderation.dat.broken"), StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException e2) {
                SolsMod.LOGGER.error("Couldn't keep the broken moderation records", e2);
            }
        }
    }

    static void save() {
        CompoundTag all = new CompoundTag();
        PEOPLE.forEach((id, p) -> {
            CompoundTag t = new CompoundTag();
            t.putString("name", p.name);
            t.putBoolean("muted", p.muted);
            t.putLong("muted_until", p.mutedUntil);
            t.putString("mute_reason", p.muteReason);
            t.putBoolean("frozen", p.frozen);
            t.putInt("unseen", p.unseen);
            ListTag history = new ListTag();
            p.history.forEach(e -> history.add(e.save()));
            t.put("history", history);
            all.put(id.toString(), t);
        });
        Path next = file().resolveSibling("moderation.dat.new");
        try {
            Files.createDirectories(file().getParent());
            NbtIo.writeCompressed(all, next);
            Files.move(next, file(), StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            SolsMod.LOGGER.error("Couldn't save the moderation records", e);
        }
    }

    private ModRecords() {
    }
}
