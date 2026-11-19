package com.metavitae.rumble.engine;

/** One robot's fight state. Holds no looks (name, colour, country live in Looks, which the rules never read). */
public final class Fighter {
    public enum State { IDLE, WINDUP, RECOVER, GUARD, STUN, DOWN }

    public final int index;          // 0 or 1
    public int health = Rules.HEALTH;
    public int energy = Rules.ENERGY;
    public State state = State.IDLE;
    public int timer;                // ticks spent in the current state (WINDUP, RECOVER, STUN)
    public int recoverFor;           // length of the current RECOVER / STUN

    // the punch being wound up
    public int hand;
    public boolean head;
    public boolean heavy;
    public boolean released;

    public int slipTicks;            // > 0 while leaning away
    public int slipDir;              // -1 left, +1 right

    public int damageDealt;
    public int hitsLanded;
    public int lastHitTaken = -1000; // tick, for the head-snap in the pose
    public int lastBlocked = -1000;  // tick of the last punch this robot's guard stopped

    Fighter(int index) { this.index = index; }

    public boolean slipping() { return slipTicks > 0; }
    public boolean free() { return state == State.IDLE; }

    /** Ticks this punch needs before impact. */
    int windupNeeded() { return heavy ? Rules.HAY_MIN_WINDUP : Rules.JAB_WINDUP; }

    boolean strikesNow() {
        if (state != State.WINDUP) return false;
        if (!heavy) return timer >= Rules.JAB_WINDUP;
        return (released && timer >= Rules.HAY_MIN_WINDUP) || timer >= Rules.HAY_MAX_WINDUP;
    }

    void enter(State s, int length) { state = s; timer = 0; recoverFor = length; }
}
