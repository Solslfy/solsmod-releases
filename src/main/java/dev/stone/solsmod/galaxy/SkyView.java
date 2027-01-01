package dev.stone.solsmod.galaxy;

import eu.pb4.polymer.virtualentity.api.VirtualEntityUtils;
import eu.pb4.polymer.virtualentity.api.data.DisplayEntityData;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientGamePacketListener;
import net.minecraft.network.protocol.game.ClientboundAddEntityPacket;
import net.minecraft.network.protocol.game.ClientboundBundlePacket;
import net.minecraft.network.protocol.game.ClientboundEntityPositionSyncPacket;
import net.minecraft.network.protocol.game.ClientboundRemoveEntitiesPacket;
import net.minecraft.network.protocol.game.ClientboundSetEntityDataPacket;
import net.minecraft.network.syncher.SynchedEntityData.DataValue;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Brightness;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.PositionMoveRotation;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * The sun, planets and other big things one player sees. They're only on that player's screen: display entities the
 * server never had. A game shows no entity outside its own view distance, so what's further away is drawn closer and as
 * much smaller, in the same direction. Those ride on the player themselves: then they never lag behind when they fly,
 * and only turn a little now and then. What's close by has its real place in the world, so it can be flown up to.
 */
final class SkyView {
    /** Something to draw. `way` is from the player's eyes to its middle; `there` is where it really is, or null when it's only in the sky. */
    record Thing(String key, BallLook look, Vec3 way, double radius, Vec3 there, String label, ChatFormatting color, float turn) {
    }

    private static final class Drawn {
        String look;
        int[] ids;
        List<BallLook.Box> boxes;
        int label = -1;
        String says;
        boolean real;
        Vec3 sent;
        /** How big it was drawn: a planet that's coming also gets bigger without moving. */
        double sentSize;
        int sentAt;
        float sentTurn;
        int next;
        int turns;
    }

    /** A ball this many radiuses away is small enough for its simple look, and this many of the closest are sent more often. */
    private static final double SIMPLE = 16;
    private static final int OFTEN = 4;
    private static final int EVERY = 5;
    private static final int SELDOM = 16;
    /** How many entities may move per tick over time, however many planets there are. */
    private static final int BUDGET = 28;
    /** How many of the closest things have their name over them. */
    static final int NAMES = 6;
    /** Their eyes are this much under where what rides on them is. */
    private static final double SEAT = 0.18;

    private final Map<String, Drawn> drawn = new HashMap<>();
    private int ofEntity = -1;
    private int allowed;

    /** How many of its entities the player has right now. */
    int size() {
        return this.drawn.values().stream().mapToInt(d -> d.ids.length + (d.label < 0 ? 0 : 1)).sum();
    }

    /** The entities of one thing on their screen, or none. */
    int[] ids(String key) {
        Drawn d = this.drawn.get(key);
        return d == null ? new int[0] : d.ids;
    }

    /** The name over it, or -1. */
    int label(String key) {
        Drawn d = this.drawn.get(key);
        return d == null ? -1 : d.label;
    }

    /** Does it have its real place in the world on their screen, or is it only drawn in its direction? */
    boolean real(String key) {
        return this.drawn.get(key).real;
    }

    /** How far away things are still drawn on this player's screen. */
    static double reach(ServerPlayer p) {
        int chunks = Math.min(p.requestedViewDistance(), p.level().getServer().getPlayerList().getViewDistance());
        return Math.clamp(chunks * 16 * 0.8, 40, 150);
    }

    /** Where in between something this far away is drawn: right there when it's close, then ever closer to `reach`. */
    static double drawnAt(double distance, double reach) {
        double real = reach * 0.45;
        return distance <= real ? distance : real + (reach - real) * (1 - Math.exp(-(distance - real) / (reach - real) / 2));
    }

    /** Draws these, the closest one first, and takes away what isn't one of them any more. */
    void show(ServerPlayer p, List<Thing> things, int now) {
        if (this.ofEntity != p.getId()) {
            this.drawn.clear();
            this.ofEntity = p.getId();
        }
        List<Packet<? super ClientGamePacketListener>> out = new ArrayList<>();
        List<Integer> gone = new ArrayList<>();
        this.allowed = Math.min(this.allowed, BUDGET) + BUDGET;
        double reach = reach(p);
        boolean riders = false;
        List<Due> due = new ArrayList<>();
        this.drawn.entrySet().removeIf(e -> {
            boolean go = things.stream().noneMatch(t -> t.key.equals(e.getKey()));
            if (go) {
                this.forget(e.getValue(), gone);
            }
            return go;
        });
        riders |= !gone.isEmpty();
        for (int i = 0; i < things.size(); i++) {
            Thing t = things.get(i);
            Drawn d = this.drawn.get(t.key);
            double distance = t.way.length();
            // (with a gap in between, or one right at the border would change all the time)
            boolean real = t.there != null && distance < reach * (d != null && d.real ? 0.75 : 0.65);
            double times = distance / t.radius;
            boolean simple = times > SIMPLE * (d != null && d.boxes == t.look.far() ? 0.9 : 1.1);
            List<BallLook.Box> boxes = simple ? t.look.far() : t.look.full();
            String says = i < NAMES || t.color == ChatFormatting.YELLOW ? t.label : "";
            if (d != null && (d.boxes != boxes || d.real != real || !d.says.equals(says))) {
                this.forget(d, gone);
                d = null;
            }
            if (d == null) {
                d = this.make(p, t, boxes, real, says, reach, out);
                this.drawn.put(t.key, d);
                riders = true;
                d.sentAt = now;
                d.next = now + 1 + i % 5;
            } else if (now >= d.next) {
                double off = this.off(t, d, reach, now, i < OFTEN);
                if (off > 0) {
                    due.add(new Due(t, d, off));
                } else {
                    d.next = now + EVERY;
                }
            }
        }
        // what's drawn the furthest from where it is goes first: whatever waits gets more wrong, so nothing waits long
        due.sort(java.util.Comparator.comparingDouble(Due::off).reversed());
        for (Due x : due) {
            if (this.allowed <= 0) {
                break;
            }
            x.d.next = now + EVERY;
            this.move(x.t, x.d, reach, now, out);
        }
        if (riders) {
            List<Integer> all = new ArrayList<>();
            for (Drawn d : this.drawn.values()) {
                if (!d.real) {
                    for (int id : d.ids) {
                        all.add(id);
                    }
                    if (d.label >= 0) {
                        all.add(d.label);
                    }
                }
            }
            out.add(VirtualEntityUtils.createClientboundSetPassengersPacket(p.getId(), all.stream().mapToInt(x -> x).toArray()));
        }
        if (!gone.isEmpty()) {
            out.add(new ClientboundRemoveEntitiesPacket(gone.stream().mapToInt(x -> x).toArray()));
        }
        if (!out.isEmpty()) {
            p.connection.send(new ClientboundBundlePacket(out));
        }
    }

    /** Takes everything away again, for a player who stays in the same world. */
    void hide(ServerPlayer p) {
        this.show(p, List.of(), 0);
    }

    private void forget(Drawn d, List<Integer> gone) {
        for (int id : d.ids) {
            gone.add(id);
        }
        if (d.label >= 0) {
            gone.add(d.label);
        }
    }

    private static Quaternionf turned(Thing t) {
        return t.look.ship() ? new Quaternionf().rotationY(t.turn) : new Quaternionf().rotationZ(0.35F).rotateY(t.turn);
    }

    /** Where its middle is, seen from the entity it's drawn with. */
    private static Vec3 middle(Thing t, boolean real, double scale) {
        return real ? Vec3.ZERO : t.way.scale(scale).subtract(0, SEAT, 0);
    }

    private Drawn make(ServerPlayer p, Thing t, List<BallLook.Box> boxes, boolean real, String says, double reach, List<Packet<? super ClientGamePacketListener>> out) {
        Drawn d = new Drawn();
        d.boxes = boxes;
        d.real = real;
        d.says = says;
        d.ids = new int[boxes.size()];
        double distance = t.way.length();
        double scale = real ? 1 : drawnAt(distance, reach) / distance;
        Vec3 at = real ? t.there : p.position();
        Vec3 middle = middle(t, real, scale);
        for (int i = 0; i < d.ids.length; i++) {
            BallLook.Box b = boxes.get(i);
            int id = VirtualEntityUtils.requestEntityId();
            d.ids[i] = id;
            out.add(add(id, at, EntityTypes.BLOCK_DISPLAY));
            List<DataValue<?>> data = new ArrayList<>(place(b, t, middle, scale));
            data.add(DataValue.create(DisplayEntityData.Block.BLOCK_STATE, b.block()));
            basics(data);
            out.add(new ClientboundSetEntityDataPacket(id, data));
        }
        if (!says.isEmpty()) {
            d.label = VirtualEntityUtils.requestEntityId();
            out.add(add(d.label, at, EntityTypes.TEXT_DISPLAY));
            List<DataValue<?>> data = new ArrayList<>(label(t, middle, scale, real));
            data.add(DataValue.create(DisplayEntityData.Text.TEXT, Component.literal(says).withStyle(t.color)));
            data.add(DataValue.create(DisplayEntityData.Text.BACKGROUND, 0));
            data.add(DataValue.create(DisplayEntityData.BILLBOARD, (byte) (real ? 3 : 0)));
            basics(data);
            out.add(new ClientboundSetEntityDataPacket(d.label, data));
        }
        if (real) { // one moves, and the others sit on it
            int[] rest = java.util.stream.IntStream.concat(java.util.Arrays.stream(d.ids).skip(1), d.label < 0 ? java.util.stream.IntStream.empty() : java.util.stream.IntStream.of(d.label)).toArray();
            out.add(VirtualEntityUtils.createClientboundSetPassengersPacket(d.ids[0], rest));
        }
        d.sent = real ? t.there : t.way.normalize();
        d.sentSize = scale * t.radius;
        d.sentTurn = t.turn;
        return d;
    }

    /** One that has to move on their screen, and how wrong it is there now. */
    private record Due(Thing t, Drawn d, double off) {
    }

    /** How wrong it's drawn (about an angle), or 0 when nobody sees that yet. */
    private double off(Thing t, Drawn d, double reach, int now, boolean often) {
        if (d.real) {
            return 9; // (one small packet)
        }
        double distance = t.way.length();
        double off = t.way.normalize().distanceTo(d.sent);
        double bigger = Math.abs(drawnAt(distance, reach) / distance * t.radius / d.sentSize - 1);
        // nobody sees a tenth of a degree, and what's further away waits for a moment unless it's more than a degree and a half
        return (often || now - d.sentAt >= SELDOM) && (off > 0.002 || bigger > 0.01 || Math.abs(t.turn - d.sentTurn) > 0.12) || off > 0.026 || bigger > 0.05
            ? Math.max(1.0E-3, off + bigger * 0.2) : 0;
    }

    private void move(Thing t, Drawn d, double reach, int now, List<Packet<? super ClientGamePacketListener>> out) {
        if (d.real) {
            if (d.sent.distanceToSqr(t.there) > 1.0E-4) {
                d.sent = t.there;
                out.add(new ClientboundEntityPositionSyncPacket(d.ids[0], new PositionMoveRotation(t.there, Vec3.ZERO, 0, 0), false));
            }
            if (++d.turns % 8 == 0) {
                this.place(t, d, Vec3.ZERO, 1, EVERY * 8, out);
            }
            return;
        }
        double distance = t.way.length();
        double scale = drawnAt(distance, reach) / distance;
        this.place(t, d, middle(t, false, scale), scale, Math.clamp(now - d.sentAt, EVERY, SELDOM), out); // as long as it took, so it moves on evenly
        d.sentAt = now;
        d.sent = t.way.normalize();
        d.sentSize = scale * t.radius;
    }

    private void place(Thing t, Drawn d, Vec3 middle, double scale, int every, List<Packet<? super ClientGamePacketListener>> out) {
        d.sentTurn = t.turn;
        this.allowed -= d.ids.length + (d.label < 0 ? 0 : 1);
        for (int i = 0; i < d.ids.length; i++) {
            List<DataValue<?>> data = new ArrayList<>(place(d.boxes.get(i), t, middle, scale));
            glide(data, every);
            out.add(new ClientboundSetEntityDataPacket(d.ids[i], data));
        }
        if (d.label >= 0) {
            List<DataValue<?>> data = new ArrayList<>(label(t, middle, scale, d.real));
            glide(data, every);
            out.add(new ClientboundSetEntityDataPacket(d.label, data));
        }
    }

    private static void glide(List<DataValue<?>> data, int every) {
        data.add(DataValue.create(DisplayEntityData.INTERPOLATION_DURATION, every + 1));
        data.add(DataValue.create(DisplayEntityData.START_INTERPOLATION, 0));
    }

    private static void basics(List<DataValue<?>> data) {
        data.add(DataValue.create(DisplayEntityData.BRIGHTNESS, new Brightness(15, 15).pack()));
        data.add(DataValue.create(DisplayEntityData.VIEW_RANGE, 16.0F));
        data.add(DataValue.create(DisplayEntityData.TELEPORTATION_DURATION, 5));
    }

    private static ClientboundAddEntityPacket add(int id, Vec3 at, EntityType<?> type) {
        return new ClientboundAddEntityPacket(id, UUID.randomUUID(), at.x, at.y, at.z, 0, 0, type, 0, Vec3.ZERO, 0);
    }

    private static List<DataValue<?>> place(BallLook.Box b, Thing t, Vec3 middle, double scale) {
        float size = (float) (t.radius * scale);
        Quaternionf q = turned(t);
        Vector3f corner = q.transform(new Vector3f(b.middle()).sub(b.half()).mul(size)).add((float) middle.x, (float) middle.y, (float) middle.z);
        return List.of(DataValue.create(DisplayEntityData.TRANSLATION, corner), DataValue.create(DisplayEntityData.SCALE, new Vector3f(b.half()).mul(2 * size)), DataValue.create(DisplayEntityData.LEFT_ROTATION, q));
    }

    /**
     * Over the ball, about as big on the screen however far away it is. One that goes along with the player is turned towards
     * them here: a display that turns by itself (a billboard) also turns what it's moved by, so the name would hang at the same
     * spot of their screen wherever they look.
     */
    private static List<DataValue<?>> label(Thing t, Vec3 middle, double scale, boolean real) {
        double distance = t.way.length() * scale;
        float size = (float) Math.max(1.0, distance * 0.045);
        Vector3f at = new Vector3f((float) middle.x, (float) (middle.y + t.radius * scale * 1.35 + size * 0.1), (float) middle.z);
        Vector3f back = new Vector3f(at).add(0, (float) SEAT, 0).negate().normalize(); // from the name to their eyes
        Quaternionf turn = real ? new Quaternionf() : new Quaternionf().rotationY((float) Math.atan2(back.x, back.z)).rotateX((float) -Math.asin(back.y));
        return List.of(DataValue.create(DisplayEntityData.TRANSLATION, at), DataValue.create(DisplayEntityData.SCALE, new Vector3f(size)), DataValue.create(DisplayEntityData.LEFT_ROTATION, turn));
    }
}
