package com.metavitae.rumble.engine;

import java.util.List;
import java.util.Random;

/**
 * The real computer opponents (founder, Nov 19: "in Normal I could never win"; route 1 = opponents that SHOW what is
 * coming). The old ComputerFighter reacted on the very tick a punch started and gave no warning; nobody can read that.
 *
 * A Rival plays by three promises, so a person can learn it:
 *  1. A TELL before every punch: it pulls that fist back for a while (long on Easy, short on Hard) before throwing.
 *     The tell shows which hand and whether it is a haymaker. The picture reads tellLeft / tellTotal / tellCode.
 *  2. An OPENING after every combo: it stands, guard down, catching its breath. That is when you hit it.
 *  3. Human REFLEXES: it only answers your haymakers (a jab is too quick for anyone), and only after a reaction
 *     time, and not every time. When it is tired it covers up (guard) and waits, which you can see too.
 *
 * It reads only what a player could see. Deterministic from the seed (same fight on replay).
 */
public final class Rival implements Driver {
    public enum Level {
        //      tell  follow  combo  opening  react%  reactDelay  hay%  tiredAt  cover%  counter%
        EASY  (  36,    24,     2,     50,      35,      20,       30,   300,     30,     25),
        NORMAL(  24,    15,     3,     18,      75,      14,       50,   250,     75,     60),
        HARD  (  18,    14,     3,     16,      85,       9,       60,   200,     85,     75);

        /** ticks of tell before the first punch of a combo, and before each follow-up */
        final int tell, follow;
        /** most punches in one combo */
        final int combo;
        /** ticks it stands open after a combo */
        final int opening;
        /** chance (of 100) it answers your haymaker, and how many ticks it takes to see it */
        final int react, reactDelay;
        /** chance (of 100) a punch is a haymaker */
        final int hay;
        /** energy (tenths) below which it covers up and rests */
        final int tiredAt;
        /** chance (of 100) it covers up after being hit twice in a second */
        final int cover;

        /** when it answers your haymaker: chance (of 100) it punches into it (a counter) instead of covering or leaning */
        final int counter;

        Level(int tell, int follow, int combo, int opening, int react, int reactDelay, int hay, int tiredAt, int cover, int counter) {
            this.tell = tell; this.follow = follow; this.combo = combo; this.opening = opening;
            this.react = react; this.reactDelay = reactDelay; this.hay = hay; this.tiredAt = tiredAt; this.cover = cover; this.counter = counter;
        }
        public static Level of(int i) { return i <= 0 ? EASY : i >= 2 ? HARD : NORMAL; }
    }

    public final Level level;
    private final Random rnd;

    // ---- the tell, for the picture (read from another thread: plain ints, written once per tick)
    /** ticks of tell still to go (0 = no tell showing) and how long this tell is in all */
    public volatile int tellLeft, tellTotal;
    /** hand (bit 0), head (bit 1), haymaker (bit 2) of the punch being told */
    public volatile int tellCode;

    private int comboLeft;          // punches still to throw in this combo
    private int restFor;            // ticks of opening / rest still to go
    private int holdFor;            // ticks to keep holding a haymaker before letting go
    private int guardFor;           // ticks to keep a guard up
    private int seenAt = -1;        // tick it first saw your haymaker wind up
    private boolean answering;      // decided to answer this haymaker
    private boolean decided;        // already rolled the dice for this haymaker
    private int lastHitSeen = -1000;
    private boolean fireBack;       // just dropped its guard: punch back now

    public Rival(long seed, Level level) {
        this.level = level;
        this.rnd = new Random(ComputerFighter.mix(seed ^ 0x52495641L));
        this.restFor = 40 + rnd.nextInt(30);   // a moment to look at each other after the bell
    }

    @Override public void commands(Fight fight, int me, List<Command> out) {
        Fighter self = fight.f[me], foe = fight.other(me);
        int tick = fight.tick;

        // holding a haymaker: let it go when the hold is over
        if (self.state == Fighter.State.WINDUP && self.heavy) { if (--holdFor <= 0) out.add(Command.release()); clearTell(); return; }
        // guarding: drop it when done, or when energy is gone
        if (self.state == Fighter.State.GUARD) {
            if (--guardFor <= 0 || self.energy < 60) { out.add(Command.guard(false)); restFor = 0; fireBack = true; }
            return;
        }
        // hit: a stun spoils its punch; hit twice in a second it covers up (guard) for a moment, which you can see
        if (self.lastHitTaken > lastHitSeen) {
            if (self.lastHitTaken - lastHitSeen < 60 && self.free() && rnd.nextInt(100) < level.cover) {
                clearTell(); comboLeft = 0; out.add(Command.guard(true)); guardFor = 20 + rnd.nextInt(14); lastHitSeen = self.lastHitTaken; return; }
            lastHitSeen = self.lastHitTaken;
        }
        if (!self.free()) { if (self.state == Fighter.State.STUN) { clearTell(); comboLeft = 0; } return; }

        // 3. reflexes: your haymaker, seen after a human reaction time, answered only sometimes
        boolean foeHay = foe.state == Fighter.State.WINDUP && foe.heavy;
        if (!foeHay) { seenAt = -1; decided = false; answering = false; }
        else {
            if (seenAt < 0) seenAt = tick;
            if (!decided && tick - seenAt >= level.reactDelay) { decided = true; answering = rnd.nextInt(100) < level.react; }
            if (answering) {
                answering = false; clearTell(); comboLeft = 0;
                if (self.energy >= Rules.COST_JAB + 60 && rnd.nextInt(100) < level.counter) out.add(Command.jab(rnd.nextInt(2), rnd.nextBoolean()));  // beat it with a jab: a counter
                else if (foe.head && self.energy >= Rules.COST_SLIP + 50 && rnd.nextBoolean()) out.add(Command.slip(rnd.nextBoolean()));
                else { out.add(Command.guard(true)); guardFor = 30 + rnd.nextInt(16); }
                return;
            }
        }

        // Normal and Hard punish: you are stunned or out of energy, so it winds up a haymaker at once (its slow
        // wind-up is the warning; if you recover in time you can still punch into it)
        if (level != Level.EASY && self.energy >= Rules.COST_HAY + 60 && (foe.state == Fighter.State.STUN || foe.energy < Rules.COST_JAB)
                && rnd.nextInt(100) < level.hay) {
            clearTell(); comboLeft = 0; out.add(Command.hay(1, rnd.nextInt(100) < 60)); holdFor = 0; restFor = level.opening; return;
        }

        // a tell in progress: count down, then throw exactly what it showed
        if (tellLeft > 0) {
            tellLeft--;
            if (tellLeft == 0) throwTold(out);
            return;
        }

        // 2. the opening after a combo (and the rest when tired): it just stands there
        if (restFor > 0) { restFor--; return; }

        // tired: cover up and get energy back (you can see it: guard up, no punches)
        if (self.energy < level.tiredAt) {
            out.add(Command.guard(true)); guardFor = 50 + rnd.nextInt(30);
            return;
        }

        // 1. start the next punch with its tell (after covering up it fires back at once, with a shorter tell)
        if (fireBack) { fireBack = false; comboLeft = 1 + rnd.nextInt(level.combo); startTell(level.follow + rnd.nextInt(5), self, foe); return; }
        if (comboLeft == 0) {
            comboLeft = 1 + rnd.nextInt(level.combo);
            startTell(level.tell + rnd.nextInt(8), self, foe);
        } else startTell(level.follow + rnd.nextInt(5), self, foe);
    }

    private void startTell(int ticks, Fighter self, Fighter foe) {
        // only Easy tells a haymaker (a slow one you can punch into: the lesson's counter). Normal and Hard swing big
        // only to punish (see punish()): a told haymaker is too easy to counter.
        boolean heavy = level == Level.EASY && rnd.nextInt(100) < level.hay && self.energy >= Rules.COST_HAY + 60;
        int hand = heavy ? 1 : rnd.nextInt(2);
        boolean head = rnd.nextInt(100) < 45;
        tellCode = (hand & 1) | (head ? 2 : 0) | (heavy ? 4 : 0);
        tellTotal = ticks; tellLeft = ticks;
    }

    private void throwTold(List<Command> out) {
        int hand = tellCode & 1; boolean head = (tellCode & 2) != 0, heavy = (tellCode & 4) != 0;
        if (heavy) { out.add(Command.hay(hand, head)); holdFor = Rules.HAY_MIN_WINDUP + rnd.nextInt(10); }
        else out.add(Command.jab(hand, head));
        tellTotal = 0;
        if (--comboLeft <= 0) { comboLeft = 0; restFor = level.opening + rnd.nextInt(16); }   // counted once it has recovered from the punch
    }

    private void clearTell() { tellLeft = 0; tellTotal = 0; }
}
