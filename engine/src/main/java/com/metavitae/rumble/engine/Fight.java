package com.metavitae.rumble.engine;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * One fight between two robots, worked out on the host phone, 60 ticks a second.
 * No graphics, no network, no ring size: the same commands always give the same fight.
 *
 * Use: new Fight(seed, looksA, looksB, driverA, driverB), then call step() until over().
 */
public final class Fight {
    public enum Phase { FIGHTING, OVERHEAT, KNOCKOUT }
    public enum Outcome { HIT, BLOCKED, MISSED, BIG_HIT, COUNTER, OVERHEAT, KNOCKOUT }

    /** Something that happened, for the screen, the commentary and the film. */
    public static final class Event {
        public final int tick;
        public final Outcome type;
        public final int by, to;      // robot indexes (-1 when not about a punch)
        public final int hand;
        public final boolean head, heavy;
        public final int damage;
        Event(int tick, Outcome type, int by, int to, int hand, boolean head, boolean heavy, int damage) {
            this.tick = tick; this.type = type; this.by = by; this.to = to;
            this.hand = hand; this.head = head; this.heavy = heavy; this.damage = damage;
        }
        @Override public String toString() {
            return tick + " " + type + " " + by + ">" + to + " h" + hand + (head ? " head" : " body") + (heavy ? " hay" : " jab") + " " + damage;
        }
    }

    /** The last punch that landed: what the knockout film zooms in on. */
    public static final class LastHit {
        public final int tick, by, to, hand, damage;
        public final boolean head, heavy, counter;
        /** Where it landed, in milli ring units (x across the ring, y up), and which way it pushed (-1 / +1 across). */
        public final int x, y, pushX;
        LastHit(int tick, int by, int to, int hand, boolean head, boolean heavy, boolean counter, int damage) {
            this.tick = tick; this.by = by; this.to = to; this.hand = hand;
            this.head = head; this.heavy = heavy; this.counter = counter; this.damage = damage;
            this.x = (to == 0 ? -Rules.STANCE_X : Rules.STANCE_X);
            this.y = head ? Rules.HEAD_Y : Rules.BODY_Y;
            this.pushX = (to == 0 ? -1 : 1);
        }
        @Override public String toString() {
            return "tick " + tick + " robot " + by + " hit robot " + to + " hand " + hand + (head ? " head" : " body")
                    + (heavy ? " haymaker" : " jab") + (counter ? " counter" : "") + " dmg " + damage + " at " + x + "," + y;
        }
    }

    /** How the fight ended. */
    public static final class Result {
        public final int winner, loser, tick;
        public final boolean byOverheat;
        public final int damageA, damageB;
        public final LastHit lastHit;
        Result(int winner, int tick, boolean byOverheat, int damageA, int damageB, LastHit lastHit) {
            this.winner = winner; this.loser = 1 - winner; this.tick = tick; this.byOverheat = byOverheat;
            this.damageA = damageA; this.damageB = damageB; this.lastHit = lastHit;
        }
        @Override public String toString() {
            return "winner " + winner + " at tick " + tick + (byOverheat ? " (overheat)" : "") + " dmg " + damageA + "/" + damageB
                    + " last hit: " + lastHit;
        }
    }

    public final long seed;
    public final Fighter[] f = { new Fighter(0), new Fighter(1) };
    public final Looks[] looks;
    private final Driver[] drivers;
    private final Random random;           // only for the same-moment tie; recorded via the seed
    public final Record record;
    public final List<Event> events = new ArrayList<>();
    public int tick;
    public Phase phase = Phase.FIGHTING;
    public LastHit lastHit;
    public Result result;

    public Fight(long seed, Looks a, Looks b, Driver da, Driver db) {
        this.seed = seed;
        this.looks = new Looks[] { a, b };
        this.drivers = new Driver[] { da, db };
        this.random = new Random(seed);
        this.record = new Record(seed, a, b);
    }

    public boolean over() { return result != null; }

    public Fighter other(int i) { return f[1 - i]; }

    private final List<Command> buf = new ArrayList<>();

    /** One tick (1/60 s). */
    public void step() {
        if (over()) return;
        tick++;

        // 1. ask BOTH drivers first (both see the same moment, so neither reacts faster), then record and apply
        buf.clear();
        drivers[0].commands(this, 0, buf);
        int split = buf.size();
        drivers[1].commands(this, 1, buf);
        for (int k = 0; k < buf.size(); k++) {
            int i = k < split ? 0 : 1;
            record.add(tick, i, buf.get(k));
            apply(f[i], buf.get(k));
        }

        // 2. advance timers
        for (Fighter x : f) advance(x);

        // 3. punches landing this tick, judged against the state BEFORE either lands (nobody goes first)
        boolean[] strikes = { f[0].strikesNow(), f[1].strikesNow() };
        boolean[] wasWindingHay = { f[0].state == Fighter.State.WINDUP && f[0].heavy, f[1].state == Fighter.State.WINDUP && f[1].heavy };
        boolean[] wasSlipping = { f[0].slipping(), f[1].slipping() };
        boolean[] wasGuarding = { f[0].state == Fighter.State.GUARD, f[1].state == Fighter.State.GUARD };
        int[] damageTo = new int[2];
        int[] stunTo = new int[2];
        boolean[] cancel = new boolean[2];
        LastHit[] landed = new LastHit[2];
        for (int i = 0; i < 2; i++) {
            if (!strikes[i]) continue;
            Fighter a = f[i];
            int t = 1 - i;
            if (a.head && wasSlipping[t]) {
                events.add(new Event(tick, Outcome.MISSED, i, t, a.hand, a.head, a.heavy, 0));
            } else {
                int dmg = a.heavy ? (a.head ? Rules.HAY_HEAD : Rules.HAY_BODY) : (a.head ? Rules.JAB_HEAD : Rules.JAB_BODY);
                if (wasGuarding[t]) {
                    dmg = dmg / Rules.BLOCK_DEN;
                    damageTo[t] += dmg;
                    f[t].energy = Math.max(0, f[t].energy - Rules.BLOCK_COST);
                    f[t].lastBlocked = tick;
                    events.add(new Event(tick, Outcome.BLOCKED, i, t, a.hand, a.head, a.heavy, dmg));
                } else {
                    boolean counter = wasWindingHay[t] && !strikes[t];
                    if (counter) { dmg = dmg * Rules.COUNTER_NUM / Rules.COUNTER_DEN; cancel[t] = true; stunTo[t] = Math.max(stunTo[t], Rules.STUN_COUNTER); }
                    if (a.heavy && a.head) stunTo[t] = Math.max(stunTo[t], Rules.STUN_CLEAN_HAY_HEAD);
                    damageTo[t] += dmg;
                    Outcome o = counter ? Outcome.COUNTER : (a.heavy ? Outcome.BIG_HIT : Outcome.HIT);
                    events.add(new Event(tick, o, i, t, a.hand, a.head, a.heavy, dmg));
                    landed[i] = new LastHit(tick, i, t, a.hand, a.head, a.heavy, counter, dmg);
                    a.hitsLanded++;
                }
                a.damageDealt += dmg;
            }
            a.enter(Fighter.State.RECOVER, a.heavy ? Rules.HAY_RECOVER : Rules.JAB_RECOVER);
        }
        for (int t = 0; t < 2; t++) {
            Fighter x = f[t];
            x.health = Math.max(0, x.health - damageTo[t]);
            if (damageTo[t] > 0) x.lastHitTaken = tick;
            if (stunTo[t] > 0) {
                x.enter(Fighter.State.STUN, stunTo[t]);
                x.slipTicks = 0;
            }
        }
        for (int i = 0; i < 2; i++) if (landed[i] != null) lastHit = landed[i];
        if (landed[0] != null && landed[1] != null) lastHit = landed[random.nextBoolean() ? 0 : 1]; // film needs one; recorded via seed

        // 4. overheat: after 90 s both lose health slowly, so every fight ends
        if (tick >= Rules.OVERHEAT_AT) {
            if (phase == Phase.FIGHTING) { phase = Phase.OVERHEAT; events.add(new Event(tick, Outcome.OVERHEAT, -1, -1, 0, false, false, 0)); }
            if ((tick - Rules.OVERHEAT_AT) % Rules.OVERHEAT_EVERY == 0) {
                for (Fighter x : f) x.health = Math.max(0, x.health - 1);
            }
        }

        // 5. knockout?
        boolean down0 = f[0].health == 0, down1 = f[1].health == 0;
        if (down0 || down1) {
            int winner;
            if (down0 && down1) {
                if (lastHit != null && lastHit.tick == tick) winner = lastHit.by;
                else if (f[0].damageDealt != f[1].damageDealt) winner = f[0].damageDealt > f[1].damageDealt ? 0 : 1;
                else winner = random.nextBoolean() ? 0 : 1;
            } else winner = down0 ? 1 : 0;
            f[1 - winner].enter(Fighter.State.DOWN, 0);
            f[1 - winner].health = 0;
            phase = Phase.KNOCKOUT;
            boolean byOverheat = lastHit == null || lastHit.tick != tick;
            events.add(new Event(tick, Outcome.KNOCKOUT, winner, 1 - winner, 0, false, false, 0));
            result = new Result(winner, tick, byOverheat, f[0].damageDealt, f[1].damageDealt, lastHit);
            record.finish(result);
        }
    }

    private void apply(Fighter x, Command c) {
        switch (c.type) {
            case JAB:
            case HAY_START: {
                boolean heavy = c.type == Command.Type.HAY_START;
                int cost = heavy ? Rules.COST_HAY : Rules.COST_JAB;
                if (!x.free() || x.slipping() || x.energy < cost) return;
                x.energy -= cost;
                x.hand = c.hand; x.head = c.head; x.heavy = heavy; x.released = false;
                x.enter(Fighter.State.WINDUP, 0);
                return;
            }
            case HAY_RELEASE:
                if (x.state == Fighter.State.WINDUP && x.heavy) x.released = true;
                return;
            case GUARD_ON:
                if (x.free() && x.energy >= Rules.GUARD_MIN) x.enter(Fighter.State.GUARD, 0);
                return;
            case GUARD_OFF:
                if (x.state == Fighter.State.GUARD) x.enter(Fighter.State.IDLE, 0);
                return;
            case SLIP_LEFT:
            case SLIP_RIGHT:
                if (!x.free() || x.slipping() || x.energy < Rules.COST_SLIP) return;
                x.energy -= Rules.COST_SLIP;
                x.slipTicks = Rules.SLIP_TICKS;
                x.slipDir = c.type == Command.Type.SLIP_LEFT ? -1 : 1;
                return;
        }
    }

    private void advance(Fighter x) {
        if (x.slipTicks > 0) x.slipTicks--;
        switch (x.state) {
            case WINDUP: x.timer++; break;
            case RECOVER:
            case STUN:
                if (++x.timer >= x.recoverFor) x.enter(Fighter.State.IDLE, 0);
                break;
            case GUARD:
                if (tick - x.lastBlocked > Rules.GUARD_REST_TICKS) x.energy = Math.min(Rules.ENERGY, x.energy + Rules.REGEN_PER_TICK);
                if (x.energy < Rules.GUARD_MIN) { x.energy = Math.max(0, x.energy); x.enter(Fighter.State.IDLE, 0); }
                break;
            case IDLE:
                if (!x.slipping()) x.energy = Math.min(Rules.ENERGY, x.energy + Rules.REGEN_PER_TICK);
                break;
            default: break;
        }
    }

    /** Play a whole fight (with a safety stop that the checks prove is never needed). */
    public Result run(int maxTicks) {
        while (!over() && tick < maxTicks) step();
        return result;
    }
}
