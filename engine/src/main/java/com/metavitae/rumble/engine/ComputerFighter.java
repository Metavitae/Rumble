package com.metavitae.rumble.engine;

import java.util.List;
import java.util.Random;

/**
 * A simple computer fighter, FOR THE CHECKS ONLY (real computer fighters and their levels come later).
 * It reads only what a player could see: the other robot's state, its own energy and health.
 */
public final class ComputerFighter implements Driver {
    private final Random rnd;
    /** Chance per tick (out of 1000) of starting a punch when free. */
    private final int aggression;
    /** Chance (out of 100) of reacting to a wind-up it can see (guard or lean). */
    private final int reflex;
    /** Chance (out of 100) that a punch is a haymaker. */
    private final int heavyChance;
    /** Never punches, only guards: to prove even a turtle fight ends. */
    private final boolean turtle;
    private int holdFor = -1;
    private int guardFor;

    public ComputerFighter(long seed, int aggression, int reflex, int heavyChance) {
        this(seed, aggression, reflex, heavyChance, false);
    }

    private ComputerFighter(long seed, int aggression, int reflex, int heavyChance, boolean turtle) {
        this.rnd = new Random(mix(seed));
        this.aggression = aggression; this.reflex = reflex; this.heavyChance = heavyChance; this.turtle = turtle;
    }

    /** Spread neighbouring seeds apart (java.util.Random gives similar first numbers for seeds 1, 2, 3...). */
    static long mix(long z) {
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }

    public static ComputerFighter turtle(long seed) { return new ComputerFighter(seed, 0, 0, 0, true); }

    public static ComputerFighter random(long seed) {
        Random r = new Random(seed ^ 0x5DEECE66DL);
        return new ComputerFighter(seed, 5 + r.nextInt(60), r.nextInt(90), r.nextInt(60));
    }

    @Override public void commands(Fight fight, int me, List<Command> out) {
        Fighter self = fight.f[me], foe = fight.other(me);
        if (turtle) {
            if (self.state == Fighter.State.IDLE && self.energy > 300) out.add(Command.guard(true));
            return;
        }
        if (self.state == Fighter.State.WINDUP && self.heavy) {
            if (--holdFor <= 0) out.add(Command.release());
            return;
        }
        if (self.state == Fighter.State.GUARD) {
            if (--guardFor <= 0 || self.energy < 150) out.add(Command.guard(false));
            return;
        }
        if (!self.free()) return;

        boolean threat = foe.state == Fighter.State.WINDUP;
        if (threat && rnd.nextInt(100) < reflex) {
            if (foe.head && rnd.nextBoolean() && self.energy >= Rules.COST_SLIP) out.add(Command.slip(rnd.nextBoolean()));
            else { out.add(Command.guard(true)); guardFor = 10 + rnd.nextInt(20); }
            return;
        }
        if (rnd.nextInt(1000) < aggression && self.energy > 250) {
            int hand = rnd.nextInt(2);
            boolean head = rnd.nextInt(100) < 45;
            if (rnd.nextInt(100) < heavyChance) { out.add(Command.hay(hand, head)); holdFor = Rules.HAY_MIN_WINDUP + rnd.nextInt(20); }
            else out.add(Command.jab(hand, head));
        }
    }
}
