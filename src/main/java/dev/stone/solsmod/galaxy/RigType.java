package dev.stone.solsmod.galaxy;

import java.util.List;

/** The things that stand or drive around: vehicles and machines. Sizes and speeds are in blocks and blocks per tick. */
enum RigType {
    BUGGY(Gear.BUGGY, Models.buggy(), 80, 0.9, 1.5, 0.75, 0.62, false, new double[][] {{0.0, -0.05, -1.0}}),
    TANK(Gear.TANK, Models.tank(), 300, 1.35, 2.0, 1.35, 0.3, false, new double[0][]),
    FIGHTER(Gear.FIGHTER, Models.fighter(), 160, 1.4, 1.9, 1.1, 1.9, true, new double[0][]),
    DROPSHIP(Gear.DROPSHIP, Models.dropship(), 400, 1.9, 3.0, 1.75, 1.25, true, new double[][] {{0.7, 0, -1.4}, {-0.7, 0, -1.4}, {0, 0, -2.6}}),
    BATTLESHIP(Gear.BATTLESHIP, Models.battleship(), 900, 2.6, 3.6, 2.1, 1.4, true, new double[][] {{1.0, 0, -1.6}, {-1.0, 0, -1.6}, {1.0, 0, -3.0}, {-1.0, 0, -3.0}, {0, 0, -4.2}}),
    EXPLORER(Gear.EXPLORER, Models.explorer(), 120, 0.8, 6.4, 3.7, 0.55, true, new double[0][]),
    PAD(Gear.PAD, Models.pad(), 200, 2.2, 0.4, 0, 0, false, new double[0][]),
    THRUSTER(Gear.THRUSTER, Models.thruster(), 200, 0.95, 2.5, 0, 0, false, new double[0][]),
    DRILL(Gear.DRILL, Models.drill(), 80, 0.8, 2.8, 0, 0, false, new double[0][]),
    QUANTUM_DRILL(Gear.QUANTUM_DRILL, Models.quantumDrill(), 160, 0.8, 2.8, 0, 0, false, new double[0][]),
    REFINERY(Gear.REFINERY, Models.refinery(), 80, 0.95, 2.3, 0, 0, false, new double[0][]),
    TURRET(Gear.TURRET, Models.turret(), 120, 0.7, 1.9, 0, 0, false, new double[0][]),
    GENERATOR(Gear.GENERATOR, Models.generator(), 400, 0.95, 3.0, 0, 0, false, new double[0][]),
    FORGE(Gear.FORGE, Models.forge(), 160, 0.95, 2.3, 0, 0, false, new double[0][]),
    CITADEL(Gear.CITADEL, Models.citadel(), 600, 2.2, 9.6, 0, 0, false, new double[0][]),
    EXTRACTOR(Gear.EXTRACTOR, NuclearModels.extractor(), 80, 0.95, 2.2, 0, 0, false, new double[0][]),
    CENTRIFUGE(Gear.CENTRIFUGE, NuclearModels.centrifuge(), 80, 0.95, 2.4, 0, 0, false, new double[0][]),
    REACTOR(Gear.REACTOR, NuclearModels.reactor(), 200, 1.35, 3.2, 0, 0, false, new double[0][]),
    FUSION(Gear.FUSION, NuclearModels.fusion(), 160, 1.3, 2.9, 0, 0, false, new double[0][]),
    MISSILE(Gear.MISSILE, NuclearModels.missile(), 120, 1.2, 5.0, 0, 0, false, new double[0][]),
    /** The same missile on its way down (`Missile` makes it), turned so its nose points at the ground. */
    WARHEAD(Gear.MISSILE, NuclearModels.warhead(), 90, 0.7, 4.6, 2.3, 0, false, new double[0][]),
    BEACON(Gear.INVASION, Models.beacon(), 250, 1.1, 6.2, 0, 0, false, new double[0][]),
    CRACKER(Gear.CRACKER, Models.cracker(), 200, 4.6, 6.4, 0, 0, false, new double[0][]);

    final Gear gear;
    final List<Models.Part> model;
    final float health;
    /** Half its width, its height, and how high the driver sits above its ground. */
    final double half;
    final double height;
    final double lift;
    final double speed;
    final boolean flies;
    /** Where the passengers sit next to the driver: right, up, forward. */
    final double[][] seats;

    RigType(Gear gear, List<Models.Part> model, float health, double half, double height, double lift, double speed, boolean flies, double[][] seats) {
        this.gear = gear;
        this.model = model;
        this.health = health;
        this.half = half;
        this.height = height;
        this.lift = lift;
        this.speed = speed;
        this.flies = flies;
        this.seats = seats;
    }

    String id() {
        return this.gear.id();
    }

    boolean vehicle() {
        return this.speed > 0;
    }

    /** Takes the hits for whoever is inside. */
    boolean armored() {
        return this == TANK || this.flies;
    }

    /** By the id of its gear, or null. */
    static RigType byId(String id) {
        for (RigType t : values()) {
            if (t.gear.id().equals(id)) {
                return t;
            }
        }
        return null;
    }

    static RigType of(Gear gear) {
        for (RigType t : values()) {
            if (t.gear == gear) {
                return t;
            }
        }
        return null;
    }
}
