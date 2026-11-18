package com.metavitae.rumble.engine;

/** One thing a robot's driver asks for. Thumbs, the other phone, or a computer fighter all speak this. */
public final class Command {
    public enum Type {
        JAB,          // tap: quick punch
        HAY_START,    // press and hold: wind up a haymaker
        HAY_RELEASE,  // let go: swing it
        GUARD_ON,     // both thumbs down
        GUARD_OFF,
        SLIP_LEFT,    // swipe: lean the head out of the way
        SLIP_RIGHT
    }

    public static final int LEFT = 0, RIGHT = 1;

    public final Type type;
    public final int hand;     // LEFT or RIGHT (punches only)
    public final boolean head; // aimed at the head (punches only)

    public Command(Type type, int hand, boolean head) {
        this.type = type;
        this.hand = hand;
        this.head = head;
    }

    public static Command jab(int hand, boolean head) { return new Command(Type.JAB, hand, head); }
    public static Command hay(int hand, boolean head) { return new Command(Type.HAY_START, hand, head); }
    public static Command release() { return new Command(Type.HAY_RELEASE, 0, false); }
    public static Command guard(boolean on) { return new Command(on ? Type.GUARD_ON : Type.GUARD_OFF, 0, false); }
    public static Command slip(boolean left) { return new Command(left ? Type.SLIP_LEFT : Type.SLIP_RIGHT, 0, false); }

    String toText() { return type + " " + hand + " " + (head ? 1 : 0); }

    static Command fromText(String a, String b, String c) {
        return new Command(Type.valueOf(a), Integer.parseInt(b), c.equals("1"));
    }

    @Override public String toString() { return toText(); }
}
