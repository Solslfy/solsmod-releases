package dev.stone.solsmod.galaxy;

import dev.stone.solsmod.sub.SubServers;
import java.util.List;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.commands.Commands;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/** The Planet Cracker and the wrecks, for the pictures: `/scene <name>` puts whoever asks where it looks good. */
public final class CrackerScene {
    public static final List<String> NAMES = List.of("front", "side", "back", "far", "charging", "beam", "hangar", "corridor", "engineering", "hold", "weapon", "defense", "quarters", "bridge", "helm", "window",
        "wreck0", "wreck1", "wreck2", "inside0", "inside1", "inside2");
    private static Galaxy g;
    private static Cracker ship;
    private static final Wreck[] WRECKS = new Wreck[3];

    public static void register() {
        CommandRegistrationCallback.EVENT.register((dispatcher, registries, env) -> {
            for (String n : NAMES) {
                dispatcher.register(Commands.literal("scene").then(Commands.literal(n).executes(c -> {
                    show(c.getSource().getPlayerOrException(), n);
                    return 1;
                })));
            }
        });
    }

    public static void start(MinecraftServer server) {
        server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), "solsmod-sub create pics galaxy 4711");
        g = Galaxy.named("pics");
    }

    private static Planet planet;

    private static void make(ServerPlayer p) {
        SubServers.join(p, "pics");
    }

    private static void ships(ServerPlayer p) {
        planet = g.planets().iterator().next();
        ship = new Cracker(g, g.vessels.nextId(), 0, at(planet, 78), p.getUUID());
        ship.stage = Cracker.DONE;
        ship.energy = 900;
        ship.burning = 100;
        ship.rods = 20;
        ship.cells = 4;
        ship.mode = Cracker.Mode.OFF;
        Vec3 way = g.space.at(planet).subtract(ship.pos);
        ship.yaw = (float) Math.toDegrees(Math.atan2(-way.x, way.z));
        g.vessels.add(ship);
        WreckRooms.Kind[] kinds = {WreckRooms.Kind.SHUTTLE, WreckRooms.Kind.FREIGHTER, WreckRooms.Kind.STATION};
        for (int i = 0; i < 3; i++) {
            WRECKS[i] = Wreck.put(g.vessels, at(planet, 78).add(150 * (i + 1), 48, 0), kinds[i], 42 + i);
        }
        Rig.place(g.space.level(), RigType.FIGHTER, ship.at(ship.plan().spot("bay")).add(0, 0.05, 0), 0, p.getUUID(), null);
    }

    private static Vec3 at(Planet planet, double away) {
        Vec3 at = g.space.at(planet);
        return at.add(at.subtract(Orbit.SUN).multiply(1, 0, 1).normalize().scale(away));
    }

    private static void look(ServerPlayer p, Vec3 from, Vec3 to) {
        Vec3 d = to.subtract(from);
        SubServers.teleportTo(p, g.space.level(), from.subtract(0, 1.62, 0), (float) Math.toDegrees(Math.atan2(-d.x, d.z)), (float) -Math.toDegrees(Math.atan2(d.y, d.horizontalDistance())));
    }

    private static void in(ServerPlayer p, Vessel v, double x, double y, double z, double tx, double ty, double tz) {
        g.civ(p).aboard = v.id;
        look(p, v.at(x, y, z), v.at(tx, ty, tz));
    }

    private static void show(ServerPlayer p, String n) {
        if (Galaxy.around(p.level()) != g) {
            make(p);
            return;
        }
        if (ship == null) {
            ships(p);
        }
        switch (n) {
            case "front" -> look(p, ship.outside(32, 14, 62), ship.outside(0, 0, 4));
            case "side" -> look(p, ship.outside(-70, 10, 8), ship.outside(0, 0, 0));
            case "back" -> look(p, ship.outside(28, 18, -66), ship.outside(0, 0, 0));
            case "far" -> look(p, ship.outside(150, 30, -230), ship.pos);
            case "charging" -> {
                ship.target = planet.id;
                ship.charge = Cracker.CHARGE * 8 / 10;
                look(p, ship.outside(34, 10, 58), ship.outside(0, 0, 14));
            }
            case "beam" -> {
                ship.charge = Cracker.CHARGE - 2;
                look(p, ship.outside(60, 26, 6), ship.outside(0, 0, 40));
            }
            case "hangar" -> in(p, ship, 9, 9, 24, -3, 3, 4);
            case "corridor" -> in(p, ship, 0, 5, 29, 0, 4.5, 60);
            case "engineering" -> in(p, ship, 7, 6, 45, 14, 5, 35);
            case "hold" -> in(p, ship, -5, 6, 45, -12, 4, 34);
            case "weapon" -> in(p, ship, 7, 6, 49, 14, 4, 59);
            case "defense" -> in(p, ship, -7, 6, 49, -14, 4, 59);
            case "quarters" -> in(p, ship, 7, 6, 64, 15, 4, 71);
            case "bridge" -> in(p, ship, 0, 8, 75, 0, 5, 90);
            case "helm" -> in(p, ship, 7, 6, 80, -2, 6, 92);
            case "window" -> in(p, ship, 0, 5, 87, 0, 7, 100);
            default -> {
                int i = n.charAt(n.length() - 1) - '0';
                Wreck w = WRECKS[i];
                if (n.startsWith("wreck")) {
                    look(p, w.pos.add(w.size() * 1.6, w.size() * 0.6, w.size() * 1.6), w.pos);
                } else {
                    in(p, w, 0, 5, 14, 0, 4, 30);
                }
            }
        }
    }

    /** For the beam: the attack is nearly over. */
    public static void tick() {
        Invasion a = ship == null ? null : ship.attack();
        if (a != null && a.progress < Invasion.CRACK - 55) {
            a.progress = Invasion.CRACK - 55;
        }
    }

    private CrackerScene() {
    }
}
