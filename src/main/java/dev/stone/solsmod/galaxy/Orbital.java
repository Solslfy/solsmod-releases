package dev.stone.solsmod.galaxy;

import dev.stone.solsmod.sub.SubServers;
import java.util.List;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.FurnaceBlock;
import net.minecraft.world.level.block.LanternBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BedPart;
import net.minecraft.world.phys.Vec3;

/**
 * Someone's own station in space: real blocks at a fixed place high over the planets' orbits, so nothing ever flies into
 * it. A deck that refuels ships, and a cabin with a bed. There's gravity, so people can walk and build on it.
 */
final class Orbital {
    /** The height of every deck: all planets stay below 165. */
    static final int HEIGHT = 200;
    /** The planet id a course has when it's to someone's own station. */
    static final int COURSE = -2;
    /** How far it goes from its middle: sideways, down and up. There its people can build. */
    private static final int WIDE = 16;
    private static final int DOWN = 8;
    private static final int UP = 20;
    /** Room between two of them, and to the sun. */
    private static final double APART = 90;
    private static final double FROM_SUN = 150;
    private static final int DECK = 9;

    final UUID owner;
    final BlockPos at;
    /** Its blocks are in the saved world: from before that a crash can lose them, and then they're made again. */
    private boolean saved;
    private boolean built;

    private Orbital(UUID owner, BlockPos at) {
        this.owner = owner;
        this.at = at;
    }

    CompoundTag save() {
        CompoundTag t = new CompoundTag();
        t.putString("owner", this.owner.toString());
        t.putInt("x", this.at.getX());
        t.putInt("y", this.at.getY());
        t.putInt("z", this.at.getZ());
        t.putBoolean("saved", this.saved);
        return t;
    }

    static Orbital load(CompoundTag t) {
        UUID owner = Galaxy.uuid(t.getStringOr("owner", ""));
        if (owner == null) {
            return null;
        }
        Orbital o = new Orbital(owner, new BlockPos(t.getIntOr("x", 0), t.getIntOr("y", HEIGHT), t.getIntOr("z", 0)));
        o.saved = o.built = t.getBooleanOr("saved", true);
        return o;
    }

    /** The world was just saved, and its blocks with it. True when that's new. */
    boolean worldSaved() {
        boolean changed = this.built && !this.saved;
        this.saved |= this.built;
        return changed;
    }

    boolean holds(Vec3 pos) {
        return Math.abs(pos.x - this.at.getX() - 0.5) <= WIDE + 0.5 && Math.abs(pos.z - this.at.getZ() - 0.5) <= WIDE + 0.5
            && pos.y >= this.at.getY() - DOWN && pos.y <= this.at.getY() + UP;
    }

    Vec3 middle() {
        return Vec3.atCenterOf(this.at.above());
    }

    /** Where someone stands who was brought here: in front of the cabin. */
    Vec3 door() {
        return Vec3.atBottomCenterOf(this.at.offset(0, 1, -DECK + 2));
    }

    // ------------------------------------------------------------------ building one

    /** They right-clicked with the kit. */
    static void use(ServerPlayer p, Galaxy g, ItemStack held) {
        Rig ship = Rig.under(p);
        ServerLevel level = g.space.level();
        Orbital mine = g.space.orbital(p.getUUID());
        String no = p.level() != level || ship == null ? "Fly up into space with your ship first, then right-click with it"
            : ship.type == RigType.EXPLORER ? "The Explorer Rocket can't build it: come back here in a ship"
            : mine != null ? "You already have a station. /galaxy station shows the way to it" : null;
        if (no != null) {
            tell(p, no);
            return;
        }
        Vec3 look = p.getLookAngle();
        double flat = Math.max(0.05, look.horizontalDistance());
        BlockPos at = BlockPos.containing(ship.position().x + look.x / flat * 26, HEIGHT, ship.position().z + look.z / flat * 26);
        String full = Math.hypot(at.getX(), at.getZ()) < FROM_SUN ? "It would melt here: fly further away from the sun"
            : Math.hypot(at.getX(), at.getZ()) > g.space.edge() - 30 ? "That's too far out: turn around first"
            : g.space.orbitals().stream().anyMatch(o -> o.at.distSqr(at) < APART * APART) ? "There's a station right here already: fly on a bit" : null;
        if (full != null) {
            tell(p, full);
            return;
        }
        Orbital o = new Orbital(p.getUUID(), at);
        o.build(level);
        g.space.orbitals().add(o);
        g.space.built(at);
        g.civ(p).course = COURSE;
        held.consume(1, p);
        // both right away: after a crash they'd have the kit and the station, or neither
        g.save(true);
        SubServers.savePlayer(p);
        Vec3 m = o.middle();
        level.sendParticles(ParticleTypes.FIREWORK, true, true, m.x, m.y + 2, m.z, 120, 5, 2, 5, 0.15);
        level.playSound(null, p.blockPosition(), SoundEvents.UI_TOAST_CHALLENGE_COMPLETE, SoundSource.PLAYERS, 1.0F, 1.0F);
        int up = (int) Math.round(HEIGHT - p.getY());
        Galaxy.say(p, "Your station is built" + (up > 8 ? ", " + up + " blocks above you" : " in front of you") + ". Land on its deck: that refuels your ship, and its bed is a home in space. Your ship shows the way, and so does /galaxy station", ChatFormatting.GREEN);
    }

    private static void tell(ServerPlayer p, String text) {
        p.sendOverlayMessage(Component.literal(text).withStyle(ChatFormatting.RED));
        Galaxy.say(p, text, ChatFormatting.RED);
    }

    /** After a crash that came before the world was saved: once someone is near. */
    void again(ServerLevel level) {
        if (!this.built && level.isLoaded(this.at.offset(WIDE, 0, WIDE)) && level.isLoaded(this.at.offset(-WIDE, 0, -WIDE))
            && level.isLoaded(this.at.offset(WIDE, 0, -WIDE)) && level.isLoaded(this.at.offset(-WIDE, 0, WIDE))) {
            // (after a normal stop it was saved after all: what they changed on it stays)
            if (List.of(this.at, this.at.offset(0, 0, -14), this.at.offset(14, 2, -11), this.at.offset(-14, 2, -11), this.at.offset(0, 0, DECK)).stream().anyMatch(p -> level.getBlockState(p).isAir())) {
                this.build(level);
            }
            this.built = true;
        }
    }

    private void build(ServerLevel level) {
        this.built = true;
        BlockState deck = Blocks.STONE.defaultBlockState();
        for (int x = -DECK; x <= DECK; x++) {
            for (int z = -DECK; z <= DECK; z++) {
                int far = x * x + z * z;
                if (far <= DECK * DECK + 4) {
                    boolean edge = far > (DECK - 1) * (DECK - 1);
                    boolean mark = far <= 20 && far >= 10 || far <= 5 && (x == 0 || z == 0);
                    this.set(level, x, 0, z, edge && (x + z) % 3 == 0 ? Blocks.SEA_LANTERN.defaultBlockState() : PlanetType.block(edge ? "gray_concrete" : mark ? "yellow_concrete" : "light_gray_concrete"));
                    if (far <= 12) {
                        this.set(level, x, -1, z, PlanetType.block("gray_concrete"));
                    }
                }
            }
        }
        this.set(level, 0, -2, 0, PlanetType.block("gray_concrete"));
        this.set(level, 0, -3, 0, Blocks.SEA_LANTERN.defaultBlockState());
        // the cabin, with its door to the deck
        for (int x = -3; x <= 3; x++) {
            for (int z = -14; z <= -8; z++) {
                for (int y = 0; y <= 4; y++) {
                    boolean wall = Math.abs(x) == 3 || z == -14 || z == -8;
                    boolean corner = Math.abs(x) == 3 && (z == -14 || z == -8);
                    boolean door = x == 0 && z == -8 && (y == 1 || y == 2);
                    boolean window = wall && !corner && y == 2 && !(z == -8 && Math.abs(x) < 2);
                    this.set(level, x, y, z, y == 0 ? PlanetType.block("gray_concrete") : y == 4 ? PlanetType.block(wall ? "orange_concrete" : "white_concrete")
                        : door || !wall ? Blocks.AIR.defaultBlockState() : window ? PlanetType.block("light_blue_stained_glass") : PlanetType.block("white_concrete"));
                }
            }
        }
        this.set(level, 0, 3, -11, Blocks.LANTERN.defaultBlockState().setValue(LanternBlock.HANGING, true));
        BlockState bed = PlanetType.block("orange_bed").setValue(BedBlock.FACING, Direction.NORTH);
        this.set(level, -2, 1, -12, bed.setValue(BedBlock.PART, BedPart.FOOT));
        this.set(level, -2, 1, -13, bed.setValue(BedBlock.PART, BedPart.HEAD));
        this.set(level, 2, 1, -13, Blocks.CHEST.defaultBlockState().setValue(ChestBlock.FACING, Direction.WEST));
        this.set(level, 2, 1, -12, Blocks.CRAFTING_TABLE.defaultBlockState());
        this.set(level, 2, 1, -11, Blocks.FURNACE.defaultBlockState().setValue(FurnaceBlock.FACING, Direction.WEST));
        // solar panels at both sides of it
        for (int side = -1; side <= 1; side += 2) {
            for (int x = 4; x <= 14; x++) {
                this.set(level, side * x, 2, -11, PlanetType.block("light_gray_concrete"));
                for (int z = -13; z <= -9 && x > 5; z++) {
                    if (z != -11) {
                        this.set(level, side * x, 2, z, PlanetType.block(x % 3 == 0 ? "light_gray_concrete" : "blue_concrete"));
                    }
                }
            }
        }
        this.set(level, 0, 5, -11, PlanetType.block("light_gray_concrete"));
        this.set(level, 0, 6, -11, Blocks.END_ROD.defaultBlockState());
    }

    private void set(ServerLevel level, int x, int y, int z, BlockState state) {
        BlockPos pos = this.at.offset(x, y, z);
        if (level.getBlockState(pos).getBlock() != state.getBlock()) { // (what's in the chest stays there when it's made again)
            level.setBlock(pos, state, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
        }
    }

    /** Its owner starts over: nothing of theirs stays. */
    static void clear(ServerLevel level, BlockPos at) {
        for (BlockPos pos : BlockPos.betweenClosed(at.offset(-WIDE, -DOWN, -WIDE), at.offset(WIDE, UP, WIDE))) {
            BlockState was = level.getBlockState(pos); // (loads its chunks for a moment)
            if (!was.isAir()) {
                level.removeBlockEntity(pos); // without dropping what's in it
                level.setBlock(pos, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
            }
        }
    }

    // ------------------------------------------------------------------ on it

    /** May they build and open chests here? Only its owner and who the owner lets visit, and nobody anywhere else in space. */
    static boolean mayBuild(Galaxy g, ServerPlayer p, BlockPos pos) {
        if (p.isCreative() && Galaxy.moderates(p)) {
            return true;
        }
        Orbital o = g.space.orbital(Vec3.atCenterOf(pos));
        Civ owner = o == null ? null : g.civ(o.owner);
        return o != null && (o.owner.equals(p.getUUID()) || owner != null && owner.friends.contains(p.getUUID()));
    }

    /** Does a galaxy's space keep them from changing this? False in every other world. */
    static boolean keepsOut(net.minecraft.world.entity.player.Player player, Level level, BlockPos pos) {
        Galaxy g = SolarSystem.of(level);
        return g != null && player instanceof ServerPlayer p && !mayBuild(g, p, pos);
    }

    /** What a visitor may click on someone's station: what lets them through, and what's the same for everyone. Anything else could be taken or changed. */
    static boolean forGuests(net.minecraft.world.level.block.state.BlockState s) {
        var b = s.getBlock();
        return b instanceof net.minecraft.world.level.block.DoorBlock || b instanceof net.minecraft.world.level.block.TrapDoorBlock || b instanceof net.minecraft.world.level.block.FenceGateBlock
            || b instanceof net.minecraft.world.level.block.ButtonBlock || b instanceof net.minecraft.world.level.block.LeverBlock || b instanceof net.minecraft.world.level.block.BellBlock
            || b instanceof net.minecraft.world.level.block.EnderChestBlock || b instanceof net.minecraft.world.level.block.CraftingTableBlock;
    }

    static final String KEEPS_OUT = "You can only build in space on your own station";

    /** Someone on foot at a station. */
    void walks(ServerPlayer p) {
        if (p.getY() < this.at.getY() - 4) {
            Vec3 back = this.door();
            SubServers.teleportTo(p, p.level(), back, p.getYRot(), 0.0F);
            p.sendOverlayMessage(Component.literal("The station's gravity pulled you back").withStyle(ChatFormatting.YELLOW));
        }
    }

    /** A ship that stands on it gets fuel and repairs. */
    static void service(Rig rig) {
        if (rig.landed(0.6) && (rig.fuel < 100 || rig.health < rig.type.health)) {
            rig.fuel = Math.min(100, rig.fuel + 1.5F);
            rig.health = Math.min(rig.type.health, rig.health + 1);
            rig.changed();
            Vec3 at = rig.position();
            rig.level().sendParticles(ParticleTypes.ELECTRIC_SPARK, at.x, at.y + 0.5, at.z, 4, rig.type.half * 0.6, 0.2, rig.type.half * 0.6, 0.05);
        }
    }

    /** /galaxy station, and its button on the map: the course to it, or no course any more. */
    static int course(ServerPlayer p, Galaxy g, Civ c) {
        Orbital o = g.space.orbital(c.id);
        if (o == null) {
            Galaxy.say(p, "You don't have a station yet: the workshop builds one in the Space Age (/galaxy). Use it in your ship in space", ChatFormatting.YELLOW);
            return 0;
        }
        c.course = c.course == COURSE ? -1 : COURSE;
        g.changed();
        Galaxy.say(p, c.course == COURSE ? "Your ship shows the way to your station now: it's high above the planets" : "Your ship doesn't show the way to your station any more", ChatFormatting.GREEN);
        return 1;
    }
}
