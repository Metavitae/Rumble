package com.metavitae.rumble.engine;

/**
 * Every number the fight runs on. All fight values are whole numbers so a fight plays out
 * exactly the same on every phone and on every replay.
 *
 * Units: time in ticks (60 a second). Health and energy in tenths (1000 = 100.0).
 * Distances in RING UNITS (the ring is 1 unit wide). The ring's real size never reaches the rules.
 */
public final class Rules {
    private Rules() {}

    public static final int VERSION = 1;
    public static final int TICKS_PER_SECOND = 60;

    public static final int HEALTH = 1000;
    public static final int ENERGY = 1000;

    // Damage (tenths of health). Head counts about 1.5x the body.
    public static final int JAB_BODY = 30, JAB_HEAD = 50;
    public static final int HAY_BODY = 90, HAY_HEAD = 140;
    /** Hitting a robot while it winds up a haymaker: damage x 3/2, and its haymaker is cancelled. */
    public static final int COUNTER_NUM = 3, COUNTER_DEN = 2;
    /** A blocked punch lets 1/5 of the damage through. */
    public static final int BLOCK_DEN = 5;

    // Timing (ticks)
    public static final int JAB_WINDUP = 6, JAB_RECOVER = 10;
    public static final int HAY_MIN_WINDUP = 24, HAY_MAX_WINDUP = 60, HAY_RECOVER = 22;
    public static final int SLIP_TICKS = 18;
    public static final int STUN_CLEAN_HAY_HEAD = 24;
    public static final int STUN_COUNTER = 18;

    // Energy costs and recovery
    public static final int COST_JAB = 80, COST_HAY = 200, COST_SLIP = 150;
    /** Founder, Nov 18: guarding costs energy only when it stops a punch; a guard that nothing hits builds energy back
     *  like standing still. For GUARD_REST_TICKS after a block it does not recover, so steady punches still wear it down. */
    public static final int GUARD_REST_TICKS = 30;
    /** Guarding with this little energy left drops the guard. */
    public static final int GUARD_MIN = 1;
    public static final int REGEN_PER_TICK = 4;
    /** A blocked punch costs the defender this much energy. */
    public static final int BLOCK_COST = 40;

    /** After 90 seconds both robots OVERHEAT and lose 1 health every OVERHEAT_EVERY ticks, so every fight ends. */
    public static final int OVERHEAT_AT = 90 * TICKS_PER_SECOND;
    public static final int OVERHEAT_EVERY = 2;

    // Geometry in ring units (used for the last-hit point and the pose, never for who wins)
    public static final int RU_MILLI = 1000;          // 1 ring unit = 1000 milli-units
    public static final int STANCE_X = 220;          // each robot stands 0.22 from the centre
    public static final int HEAD_Y = 400, BODY_Y = 270;
    public static final int ROBOT_HEIGHT = 450, ARM_REACH = 300;

    /** Drawing only: ring units to metres for a ring of the given real width. */
    public static double toMetres(int milliRu, double ringWidthMetres) {
        return milliRu / (double) RU_MILLI * ringWidthMetres;
    }

    /** Real ring width range (metres): bar table to outdoors. Founder, Nov 18: as big as Six Suns GP (60 m). */
    public static final double RING_MIN_M = 0.25, RING_MAX_M = 60.0;
}
