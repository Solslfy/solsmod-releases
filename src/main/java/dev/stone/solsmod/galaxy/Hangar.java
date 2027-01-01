package dev.stone.solsmod.galaxy;

import dev.stone.solsmod.sub.SubServers;
import dev.stone.solsmod.SolsMod;
import java.io.DataInputStream;
import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.storage.RegionFile;
import net.minecraft.world.level.chunk.storage.RegionStorageInfo;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * Ships that drifted off with nobody in them: they wait here, and stand next to their owner's house again as soon as
 * they're home. That way none is ever lost in a part of space nobody comes to. Saved with the galaxy.
 */
final class Hangar {
    private final Galaxy galaxy;
    /** By what makes a ship the same one (`Rig.ship`). With `out` it's still in space, empty: after a restart or a crash it's taken in. */
    private final Map<String, CompoundTag> ships = new LinkedHashMap<>();

    Hangar(Galaxy galaxy) {
        this.galaxy = galaxy;
    }

    // ------------------------------------------------------------------ taking them in

    /**
     * A ship that went to another world is in no file yet: only with exactly one player in it, in that player's own. So it's
     * known here too until the world is saved with it, or a crash would lose it (the copy where it came from is an old one).
     */
    void watch(Rig rig) {
        if (this.galaxy.vessels.docks(rig, false)) {
            this.forget(rig); // the ship it's in knows it, in the same file
            return;
        }
        if (rig.trips() == 0 && rig.level() == this.galaxy.level()) {
            return; // it's still where it was made
        }
        List<ServerPlayer> crew = rig.players();
        if (crew.size() != 1) {
            if (!rig.kept) {
                this.adrift(rig);
            }
        } else if (this.ships.containsKey(rig.ship())) {
            SubServers.savePlayer(crew.getFirst());
            this.forget(rig);
            this.galaxy.save(true);
        }
    }

    /** Something was built into it that can't be lost: in here until the world is saved with it. */
    void secure(Rig rig) {
        if (rig.players().size() != 1) {
            rig.kept = false;
            this.adrift(rig);
        }
        this.stored(rig);
        this.galaxy.save(true);
    }

    /** What's known here about a ship that's out there is what it's like now. */
    void stored(Rig rig) {
        if (this.galaxy.vessels.docks(rig, true)) {
            return;
        }
        CompoundTag t = this.ships.get(rig.ship());
        if (t != null && t.getBooleanOr("out", false) && rig.owner() != null) {
            CompoundTag now = tag(rig);
            now.putBoolean("out", true);
            this.ships.put(rig.ship(), now);
            this.galaxy.changed();
        }
    }

    /**
     * The server stops. This galaxy is saved before its worlds are, so what's parked and new there is still written down
     * here, with its place: once the server is back, `tick` looks if it's really there.
     */
    void stopping() {
        for (Rig rig : Rig.all()) {
            CompoundTag t = this.ships.get(rig.ship());
            if (t != null && t.getBooleanOr("out", false) && Galaxy.around(rig.level()) == this.galaxy && this.parked(rig)) {
                this.stored(rig);
                t = this.ships.get(rig.ship());
                t.putLong("parked", rig.root.blockPosition().asLong());
                t.putBoolean("space", rig.level() != this.galaxy.level());
            }
        }
    }

    /** Ships that were parked when the server stopped, and how long they've been looked for. */
    private final Map<String, Integer> looking = new HashMap<>();

    void tick() {
        for (String ship : List.copyOf(this.looking.keySet())) {
            CompoundTag t = this.ships.get(ship);
            if (t == null || !t.contains("parked")) {
                this.looking.remove(ship); // someone was there first
                continue;
            }
            ServerLevel level = t.getBooleanOr("space", false) ? this.galaxy.space.level() : this.galaxy.level();
            ChunkPos at = ChunkPos.containing(BlockPos.of(t.getLongOr("parked", 0)));
            int age = this.looking.merge(ship, 1, Integer::sum);
            if (age == 1) {
                level.getChunkSource().addTicketWithRadius(net.minecraft.server.level.TicketType.PORTAL, at, 2);
            } else if (Rig.all().stream().anyMatch(r -> r.ship().equals(ship))) {
                this.looking.remove(ship);
                this.ships.remove(ship);
                this.galaxy.changed();
            } else if (age > 280 || age > 60 && level.areEntitiesLoaded(at.pack())) {
                this.looking.remove(ship);
                this.takeIn(ship, t);
                this.galaxy.save(true);
            }
        }
    }

    /** Does the world itself keep it where it is? In space only a station does. */
    private boolean parked(Rig rig) {
        return rig.level() == this.galaxy.level() || this.galaxy.space.orbital(rig.middle()) != null;
    }

    /** Every ship that stands somewhere is in the world's files now. */
    void worldSaved(boolean forced) {
        for (Rig rig : Rig.all()) {
            if (rig.type.vehicle() && Galaxy.around(rig.level()) == this.galaxy && (forced || !rig.level().noSave) && this.parked(rig)) {
                rig.kept = rig.players().size() != 1;
                if (rig.kept) {
                    this.forget(rig);
                }
            }
        }
    }

    /** It's out there with nobody (or more than one) in it: known here from now on, so it can't be forgotten. */
    void adrift(Rig rig) {
        if (!this.galaxy.vessels.docks(rig, true) && rig.type.vehicle() && rig.owner() != null && rig.invasion == null && !this.ships.containsKey(rig.ship())) {
            CompoundTag t = tag(rig);
            t.putBoolean("out", true);
            this.ships.put(rig.ship(), t);
            this.galaxy.changed();
            this.galaxy.save(true);
        }
    }

    /** They start over: no ship of theirs is left in space or in here. The ones that aren't loaded go once they are (`Civ.lives`). */
    void startOver(java.util.UUID owner) {
        for (Rig rig : List.copyOf(Rig.all())) {
            if (rig.type.vehicle() && rig.level() == this.galaxy.space.level() && owner.equals(rig.owner())) {
                if (rig.players().isEmpty()) {
                    this.galaxy.knows(rig.ship(), rig.trips() + 1);
                    rig.remove();
                } else if (rig.pilot() == null) {
                    rig.nextPilot(); // whoever is still in it takes over
                }
            }
        }
        for (var e : List.copyOf(this.ships.entrySet())) {
            // (one that's out there now still has someone in it)
            if (owner.toString().equals(e.getValue().getStringOr("owner", "")) && Rig.all().stream().noneMatch(r -> r.ship().equals(e.getKey()))) {
                this.galaxy.knows(e.getKey(), e.getValue().getIntOr("trips", 0) + 1); // any copy that's still in a world is an old one
                this.ships.remove(e.getKey());
            }
        }
        this.galaxy.changed();
    }

    /** Someone got in, it was blown up or packed up. */
    void forget(Rig rig) {
        if (this.ships.remove(rig.ship()) != null) {
            this.galaxy.changed();
        }
    }

    /** Its chunk was unloaded. In the middle of space it's taken in: the copy that's saved there is an old one from now on. */
    void unloaded(Rig rig) {
        if (this.parked(rig)) {
            this.forget(rig);
            return;
        }
        CompoundTag t = this.ships.get(rig.ship());
        if (t != null && t.getBooleanOr("out", false)) {
            this.takeIn(rig.ship(), t);
            this.galaxy.save(true);
        }
    }

    /** Out of the world and in here. */
    void take(Rig rig) {
        if (rig.owner() == null) {
            return;
        }
        rig.remove();
        CompoundTag t = tag(rig);
        this.ships.put(rig.ship(), t);
        this.takeIn(rig.ship(), t);
        this.galaxy.save(true);
    }

    /** One that was in something that's gone now. */
    void keep(String ship, CompoundTag t, String from) {
        t.putString("from", from);
        this.ships.put(ship, t);
        this.takeIn(ship, t);
    }

    private static CompoundTag tag(Rig rig) {
        CompoundTag t = rig.state();
        t.putString("type", rig.type.id());
        t.putString("owner", rig.owner().toString());
        return t;
    }

    private void takeIn(String ship, CompoundTag t) {
        t.remove("out");
        t.remove("parked");
        t.remove("space");
        t.putInt("trips", t.getIntOr("trips", 0) + 1);
        this.galaxy.knows(ship, t.getIntOr("trips", 1));
        this.galaxy.changed();
    }

    // ------------------------------------------------------------------ giving them back

    int size() {
        return (int) this.ships.values().stream().filter(t -> !t.getBooleanOr("out", false)).count();
    }

    /** They're at home: one of their ships is there again, if any was taken in. */
    void giveBack(ServerPlayer p, Planet home) {
        for (var e : List.copyOf(this.ships.entrySet())) {
            CompoundTag t = e.getValue();
            RigType type = RigType.byId(t.getStringOr("type", ""));
            if (t.getBooleanOr("out", false) || !p.getUUID().toString().equals(t.getStringOr("owner", ""))) {
                continue;
            }
            this.ships.remove(e.getKey());
            if (type != null) {
                SpaceProgram.ready(t.getCompoundOrEmpty("more"));
                Vec3 at = this.parking(home, type);
                this.adrift(Rig.place(this.galaxy.level(), type, at, p.getYRot(), p.getUUID(), t)); // known here until the world is saved with it
                Galaxy.say(p, "Your " + type.gear.title + (t.contains("from") ? " was in " + t.getStringOr("from", "") + ". It's back" : " came home by itself: it's") + " at " + Math.round(at.x) + ", " + Math.round(at.y) + ", " + Math.round(at.z), ChatFormatting.GREEN);
            }
            this.galaxy.changed();
            this.galaxy.save(true);
            return;
        }
    }

    /** A free place on the ground near the house, or high over it when there's none. */
    private Vec3 parking(Planet home, RigType type) {
        ServerLevel level = this.galaxy.level();
        BlockPos middle = home.spawn();
        for (int r = 5; r <= 41; r += 4) {
            for (int i = 0; i < 12; i++) {
                double turn = Math.PI * 2 * (i + 0.5 * (r % 8 == 1 ? 1 : 0)) / 12;
                int x = middle.getX() + (int) Math.round(Math.cos(turn) * r);
                int z = middle.getZ() + (int) Math.round(Math.sin(turn) * r);
                if (!level.isLoaded(new BlockPos(x, middle.getY(), z))) {
                    continue;
                }
                double y = Math.max(middle.getY() - 8, top(level, type, x, z));
                Vec3 at = new Vec3(x + 0.5, y + 0.05, z + 0.5);
                AABB box = new AABB(at.x - type.half, at.y, at.z - type.half, at.x + type.half, at.y + type.height, at.z + type.half);
                if (y < middle.getY() + 5 && level.noCollision(null, box) && Rig.all().stream().noneMatch(o -> o.root.level() == level && o.bounds(o.position()).intersects(box))) {
                    return at;
                }
            }
        }
        return new Vec3(middle.getX() + 0.5, Math.max(middle.getY() + 22, top(level, type, middle.getX(), middle.getZ()) + 0.05), middle.getZ() + 0.5); // (not inside what's built up there)
    }

    /** The highest block under a ship of this size here. */
    private static int top(ServerLevel level, RigType type, int x, int z) {
        int y = Integer.MIN_VALUE;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                y = Math.max(y, level.getHeight(Heightmap.Types.MOTION_BLOCKING, (int) Math.floor(x + dx * type.half), (int) Math.floor(z + dz * type.half)));
            }
        }
        return y;
    }

    // ------------------------------------------------------------------ saving

    void save(CompoundTag t) {
        CompoundTag all = new CompoundTag();
        this.ships.forEach((ship, state) -> all.put(ship, state.copy()));
        t.put("hangar", all);
    }

    /** What was still out there when the server stopped or crashed is in here now. */
    void load(CompoundTag t) {
        t.getCompoundOrEmpty("hangar").forEach((ship, state) -> {
            if (state instanceof CompoundTag c) {
                this.ships.put(ship, c.copy());
            }
        });
        for (var e : List.copyOf(this.ships.entrySet())) {
            if (e.getValue().getBooleanOr("out", false)) {
                if (e.getValue().contains("parked")) {
                    this.looking.put(e.getKey(), 0);
                } else {
                    this.takeIn(e.getKey(), e.getValue());
                }
            }
        }
    }

    // ------------------------------------------------------------------ ships from before there was a solar system

    /**
     * Until 1.103.0 people flew from planet to planet through the planets' own world, where nobody comes any more. Any
     * ship that was left between them is taken in, straight from the saved chunks. Once per galaxy, before its world opens.
     */
    void findOld(Path entities) {
        if (!Files.isDirectory(entities)) {
            return;
        }
        int found = 0;
        try (DirectoryStream<Path> files = Files.newDirectoryStream(entities, "r.*.mca")) {
            for (Path file : files) {
                String[] name = file.getFileName().toString().split("\\.");
                try (RegionFile region = new RegionFile(new RegionStorageInfo("solsmod", net.minecraft.world.level.Level.OVERWORLD, "entities"), file, entities, false)) {
                    for (int i = 0; i < 1024; i++) {
                        ChunkPos pos = new ChunkPos(Integer.parseInt(name[1]) * 32 + (i & 31), Integer.parseInt(name[2]) * 32 + (i >> 5));
                        if (region.hasChunk(pos)) {
                            found += this.oldIn(region, pos);
                        }
                    }
                } catch (IOException | RuntimeException e) {
                    SolsMod.LOGGER.error("Couldn't look for ships in {}", file, e);
                }
            }
        } catch (IOException e) {
            SolsMod.LOGGER.error("Couldn't look for ships in {}", entities, e);
        }
        if (found > 0) {
            SolsMod.LOGGER.info("{} ships between the planets of {} wait for their owners at home now", found, this.galaxy.name);
        }
    }

    private int oldIn(RegionFile region, ChunkPos pos) throws IOException {
        int found = 0;
        try (DataInputStream in = region.getChunkDataInputStream(pos)) {
            CompoundTag chunk = in == null ? new CompoundTag() : NbtIo.read(in, NbtAccounter.unlimitedHeap());
            for (var each : chunk.getListOrEmpty("Entities")) {
                if (!(each instanceof CompoundTag e) || e.getListOrEmpty("Tags").stream().noneMatch(x -> Rig.TAG.equals(x.asString().orElse("")))) {
                    continue;
                }
                Vec3 at = e.read("Pos", Vec3.CODEC).orElse(Vec3.ZERO);
                CompoundTag data = e.getCompoundOrEmpty("data").copy();
                RigType type = RigType.byId(data.getStringOr("type", ""));
                UUID id = e.read("UUID", UUIDUtil.CODEC).orElse(null);
                if (type == null || !type.vehicle() || id == null || this.galaxy.inSky(at) || Galaxy.uuid(data.getStringOr("owner", "")) == null) {
                    continue;
                }
                String ship = data.getStringOr("ship", id.toString());
                data.putString("ship", ship);
                if (!this.ships.containsKey(ship) && !this.galaxy.shipStored(ship)) {
                    this.ships.put(ship, data);
                    this.takeIn(ship, data);
                    found++;
                }
            }
        }
        return found;
    }

}
