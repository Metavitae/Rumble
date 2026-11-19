package com.metavitae.rumble.engine;

import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** Plain checks of the fight rules. Run with: java ... Tests (exits 1 if any check fails). */
public final class Tests {
    static int pass, fail;
    static final List<String> out = new ArrayList<>();
    static final int LIMIT = 60 * 60 * 10; // safety stop: 10 minutes; a fight must end long before

    static void check(String name, boolean ok, String info) {
        if (ok) pass++; else fail++;
        out.add((ok ? "PASS " : "FAIL ") + name + (info.isEmpty() ? "" : "  (" + info + ")"));
    }

    static final Looks RED = new Looks("Rojo", 0xD83A3A, Looks.Country.MX);
    static final Looks BLUE = new Looks("Maple", 0x3A6AD8, Looks.Country.CA);
    static final Looks GOLD = new Looks("Liberty", 0xE0B030, Looks.Country.US);

    static Fight ai(long seed, Looks a, Looks b) {
        return new Fight(seed, a, b, ComputerFighter.random(seed * 31 + 1), ComputerFighter.random(seed * 31 + 2));
    }

    /** A scripted driver: a list of (tick, command) for one robot. */
    static Driver script(Object... tickThenCommand) {
        return (fight, me, o) -> {
            for (int i = 0; i < tickThenCommand.length; i += 2)
                if ((Integer) tickThenCommand[i] == fight.tick) o.add((Command) tickThenCommand[i + 1]);
        };
    }
    static final Driver IDLE = (fight, me, o) -> {};

    static Fight scripted(Driver a, Driver b, int ticks) {
        Fight f = new Fight(7, RED, BLUE, a, b);
        for (int i = 0; i < ticks && !f.over(); i++) f.step();
        return f;
    }

    /** A simulated person who learned the lessons: sees the Rival's tell after a human reaction time, defends some of the time, hits openings. */
    static final class Reader implements Driver {
        final Random r; final int seeP, react; final Rival rv;
        int decidedFor = -1; boolean defend; int guardFor; int hold; int wait;
        Reader(long seed, Rival rv, int seeP, int react) { r = new Random(seed); this.rv = rv; this.seeP = seeP; this.react = react; }
        public void commands(Fight f, int me, List<Command> out) {
            Fighter s = f.f[me], o = f.other(me);
            if (s.state == Fighter.State.WINDUP && s.heavy) { if (--hold <= 0) out.add(Command.release()); return; }
            if (s.state == Fighter.State.GUARD) { if (--guardFor <= 0) out.add(Command.guard(false)); return; }
            if (!s.free()) return;
            // the tell: seen after `react` ticks; decide once per tell
            int shown = rv.tellTotal - rv.tellLeft;
            boolean threat = rv.tellLeft > 0 || (o.state == Fighter.State.WINDUP);
            if (rv.tellLeft > 0 && shown >= react) {
                if (decidedFor != rv.tellTotal * 1000 + f.tick / 200) { decidedFor = rv.tellTotal * 1000 + f.tick / 200; defend = r.nextInt(100) < seeP; }
                if (defend) { boolean head = (rv.tellCode & 2) != 0; if (head && r.nextBoolean() && s.energy > 200 && rv.tellLeft < 6) { out.add(Command.slip(r.nextBoolean())); defend = false; }
                    else if (!head || !r.nextBoolean()) { out.add(Command.guard(true)); guardFor = rv.tellLeft + (((rv.tellCode & 4) != 0) ? 40 : 18); defend = false; } return; }
            }
            // the lesson's counter: its haymaker winding up = punch into it
            if (o.state == Fighter.State.WINDUP && o.heavy && o.timer >= react - 6 && s.energy > Rules.COST_JAB && r.nextInt(100) < seeP) { out.add(Command.jab(r.nextInt(2), true)); wait = 10; return; }
            if (wait > 0) { wait--; return; }
            // openings: the rival stands with no tell and no guard
            boolean open = o.state == Fighter.State.RECOVER || (o.free() && rv.tellLeft == 0) || o.state == Fighter.State.STUN;
            if (open && s.energy > 250 && r.nextInt(100) < 25) {
                boolean longOpen = o.state == Fighter.State.STUN || (o.state == Fighter.State.RECOVER && o.heavy && o.timer < 4);
                if (longOpen && s.energy > 400 && r.nextInt(100) < seeP) { out.add(Command.hay(1, true)); hold = Rules.HAY_MIN_WINDUP; }
                else out.add(Command.jab(r.nextInt(2), r.nextInt(100) < 50));
                wait = 22 + r.nextInt(24);
            } else if (rv.tellLeft > 0 && rv.tellLeft < react && !defend && r.nextInt(100) < 2 && s.energy > 200) out.add(Command.jab(r.nextInt(2), true));   // panic punch
        }
    }
    /** A simulated person who does not know the game yet: taps about twice a second, no reading, sometimes guards */
    static final class Tapper implements Driver {
        final Random r; int wait, hold, guardFor;
        Tapper(long seed) { r = new Random(seed); }
        public void commands(Fight f, int me, List<Command> out) {
            Fighter s = f.f[me];
            if (s.state == Fighter.State.WINDUP && s.heavy) { if (--hold <= 0) out.add(Command.release()); return; }
            if (s.state == Fighter.State.GUARD) { if (--guardFor <= 0) out.add(Command.guard(false)); return; }
            if (wait-- > 0) return; wait = 20 + r.nextInt(26);
            int k = r.nextInt(100);
            if (k < 8) { out.add(Command.guard(true)); guardFor = 30; }
            else if (k < 30) { out.add(Command.hay(1, r.nextBoolean())); hold = 30; }
            else out.add(Command.jab(r.nextInt(2), r.nextInt(100) < 40));
        }
    }

    /** win rate (percent) of a simulated person against a Rival level, over n fights */
    static int winRate(Rival.Level lv, int who, int n) {
        int wins = 0;
        for (int k = 0; k < n; k++) {
            long seed = 9000 + k; Rival rv = new Rival(seed + 101, lv);
            Driver p = who < 0 ? new Tapper(seed * 5) : new Reader(seed * 3 + who, rv, who == 0 ? 35 : 60, who == 0 ? 22 : 17);
            Fight.Result r = new Fight(seed, RED, BLUE, p, rv).run(LIMIT);
            if (r != null && r.winner == 0) wins++;
        }
        return wins * 100 / n;
    }

    public static void main(String[] args) throws Exception {
        // ---- small rules ----
        {
            Fight f = scripted(script(1, Command.jab(Command.LEFT, false)), IDLE, 20);
            check("a jab to the body lands for 3.0", f.f[1].health == Rules.HEALTH - Rules.JAB_BODY, "health " + f.f[1].health);
        }
        {
            Fight f = scripted(script(1, Command.jab(Command.LEFT, true)), script(1, Command.slip(true)), 20);
            check("leaning away dodges a jab to the head", f.f[1].health == Rules.HEALTH, "health " + f.f[1].health);
        }
        {
            Fight f = scripted(script(1, Command.jab(Command.LEFT, false)), script(1, Command.slip(true)), 20);
            check("leaning away does NOT dodge a jab to the body", f.f[1].health == Rules.HEALTH - Rules.JAB_BODY, "health " + f.f[1].health);
        }
        {
            Fight f = scripted(script(2, Command.hay(Command.RIGHT, false), 10, Command.release()), script(1, Command.guard(true)), 60);
            check("a guard lets only a fifth of a haymaker through", f.f[1].health == Rules.HEALTH - Rules.HAY_BODY / Rules.BLOCK_DEN, "health " + f.f[1].health);
        }
        {
            // B winds up a haymaker; A jabs into it: counter (x1.5) and B's haymaker is cancelled
            Fight f = scripted(script(5, Command.jab(Command.LEFT, true)), script(1, Command.hay(Command.RIGHT, true)), 80);
            check("a counter-punch does 1.5x and cancels the haymaker",
                    f.f[1].health == Rules.HEALTH - Rules.JAB_HEAD * 3 / 2 && f.f[0].health == Rules.HEALTH,
                    "B " + f.f[1].health + " A " + f.f[0].health);
        }
        {
            Fight f = scripted(script(1, Command.jab(Command.LEFT, false)), script(1, Command.jab(Command.LEFT, false)), 20);
            check("two punches at the same moment both land (nobody goes first)",
                    f.f[0].health == f.f[1].health && f.f[0].health == Rules.HEALTH - Rules.JAB_BODY, f.f[0].health + "/" + f.f[1].health);
        }
        {
            Driver spam = (fight, me, o) -> o.add(Command.jab(Command.LEFT, false));
            Fight f = scripted(spam, IDLE, 20 * 60);
            int byTimingOnly = 20 * 60 / (Rules.JAB_WINDUP + Rules.JAB_RECOVER);
            check("energy slows endless jab spamming (20 s of tapping)", f.f[0].hitsLanded * 100 < byTimingOnly * 65,
                    f.f[0].hitsLanded + " jabs landed, " + byTimingOnly + " if energy did not count");
        }
        {
            // founder, Nov 18: a guard that nothing hits builds energy back (it does not drain)
            Driver spendThenHold = script(1, Command.jab(Command.LEFT, false), 20, Command.jab(Command.LEFT, false), 40, Command.jab(Command.LEFT, false), 60, Command.guard(true));
            Fight f = scripted(spendThenHold, IDLE, 62);
            int low = f.f[0].energy;
            for (int i = 0; i < 120; i++) f.step();
            check("a guard that nothing hits builds energy back and stays up", f.f[0].state == Fighter.State.GUARD && f.f[0].energy > low,
                    "state " + f.f[0].state + " energy " + low + " -> " + f.f[0].energy);
        }
        {
            // ...but steady punches into the guard wear it down (no recovery right after a block)
            Object[] jabs = new Object[60]; for (int i = 0; i < 30; i++) { jabs[i * 2] = 1 + i * 17; jabs[i * 2 + 1] = Command.jab(i % 2, false); }
            Fight f = scripted(script(1, Command.guard(true)), script(jabs), 30 * 17);
            check("steady punches into a guard wear its energy down", f.f[0].energy < Rules.ENERGY - 400, "energy " + f.f[0].energy + " state " + f.f[0].state);
        }

        // ---- every fight ends ----
        {
            int ended = 0, overheat = 0, longest = 0;
            final int N = 2000;
            for (int s = 0; s < N; s++) {
                Fight f = ai(s, RED, BLUE);
                Fight.Result r = f.run(LIMIT);
                if (r != null) { ended++; if (r.byOverheat) overheat++; longest = Math.max(longest, r.tick); }
            }
            check("every simulated fight ends (2000 fights)", ended == N, ended + " ended, " + overheat + " by overheat, longest " + longest / 60 + " s");
            check("no fight lasts past overheat + 40 s", longest <= Rules.OVERHEAT_AT + 40 * 60, "longest " + longest / 60 + " s");
        }
        {
            Fight f = new Fight(3, RED, BLUE, ComputerFighter.turtle(1), ComputerFighter.turtle(2));
            Fight.Result r = f.run(LIMIT);
            check("even two robots that only guard end in a knockout (overheat)", r != null && r.byOverheat, String.valueOf(r));
        }
        {
            Fight f = new Fight(4, RED, BLUE, IDLE, IDLE);
            Fight.Result r = f.run(LIMIT);
            check("a fight where nobody touches the screen still ends", r != null, String.valueOf(r));
        }

        // ---- same fight at any ring size ----
        {
            boolean same = true;
            String base = null;
            for (double ring : new double[] { Rules.RING_MIN_M, 0.6, 2.0, 8.0, Rules.RING_MAX_M }) {
                Fight f = ai(42, RED, BLUE);
                f.run(LIMIT);
                String t = f.record.toText();
                if (base == null) base = t; else same &= base.equals(t);
                double fistM = Rules.toMetres(Rules.ARM_REACH, ring);
                if (fistM <= 0) same = false;
            }
            boolean noSizeInRules = true;
            for (Class<?> c : new Class<?>[] { Fight.class, Fighter.class })
                for (Field fl : c.getDeclaredFields()) if (fl.getType() == double.class || fl.getType() == float.class) noSizeInRules = false;
            check("the same fight at any ring size (25 cm to 60 m)", same, "");
            check("the fight rules hold no size or decimal numbers", noSizeInRules, "");
        }

        // ---- record and replay ----
        {
            int same = 0, sameHit = 0;
            final int N = 300;
            for (int s = 0; s < N; s++) {
                Fight f = ai(1000 + s, RED, BLUE);
                Fight.Result r = f.run(LIMIT);
                Fight p = f.record.replay();
                Fight.Result q = p.run(LIMIT);
                if (q != null && r.toString().equals(q.toString()) && f.events.toString().equals(p.events.toString())) same++;
                if (q != null && String.valueOf(r.lastHit).equals(String.valueOf(q.lastHit))) sameHit++;
            }
            check("a replay from the record gives the same result and every event (300 fights)", same == N, same + "/" + N);
            check("a replay gives the same LAST HIT for the knockout film", sameHit == N, sameHit + "/" + N);
        }
        {
            Fight f = ai(77, RED, GOLD);
            f.run(LIMIT);
            Path tmp = Files.createTempFile("rumble-record", ".txt");
            f.record.save(tmp);
            Record back = Record.load(tmp);
            long bytes = Files.size(tmp);
            Files.delete(tmp);
            Fight p = back.replay();
            p.run(LIMIT);
            check("a fight saved to a file and loaded back replays the same, last hit included",
                    p.result != null && p.result.toString().equals(f.result.toString())
                            && back.lastHitLine.equals(String.valueOf(f.result.lastHit)) && back.a.country == Looks.Country.MX && back.b.country == Looks.Country.US,
                    "record file " + bytes + " bytes for " + f.result.tick / 60 + " s");
        }
        {
            Fight f = ai(78, RED, BLUE);
            f.run(LIMIT);
            Fight.LastHit h = f.result.lastHit;
            boolean ok = h == null ? f.result.byOverheat : (h.to == f.result.loser || f.result.byOverheat) && h.y > 0;
            check("the last hit is recorded with who, where and which way", ok, String.valueOf(h));
        }

        // ---- flags and colours never change anything ----
        {
            int same = 0;
            final int N = 200;
            Looks redUS = new Looks("Rojo", 0x00FF00, Looks.Country.US);
            Looks blueMX = new Looks("Other name", 0x000000, Looks.Country.MX);
            for (int s = 0; s < N; s++) {
                Fight a = ai(5000 + s, RED, BLUE); a.run(LIMIT);
                Fight b = ai(5000 + s, redUS, blueMX); b.run(LIMIT);
                Fight c = a.record.replay(GOLD, GOLD); c.run(LIMIT);
                if (a.result.toString().equals(b.result.toString()) && a.events.toString().equals(b.events.toString())
                        && a.result.toString().equals(c.result.toString())) same++;
            }
            boolean rulesBlind = true;
            for (Field fl : Fighter.class.getDeclaredFields()) if (fl.getType() == Looks.class || fl.getType() == Looks.Country.class) rulesBlind = false;
            check("countries, names and colours never change a fight (200 fights)", same == N, same + "/" + N);
            check("a robot's fight state holds no country or colour", rulesBlind, "");
        }

        // ---- balance ----
        {
            int winsA = 0;
            final int N = 4000;
            for (int s = 0; s < N; s++) {
                Fight f = new Fight(9000 + s, RED, BLUE, new ComputerFighter(s * 2L + 1, 30, 50, 30), new ComputerFighter(s * 2L + 2, 30, 50, 30));
                if (f.run(LIMIT).winner == 0) winsA++;
            }
            int pct = winsA * 1000 / N;
            check("two equal computer fighters win about half each (4000 fights)", pct >= 470 && pct <= 530, "robot A won " + pct / 10.0 + "%");
            out.add("BALANCE robot A " + pct / 10.0 + "% / robot B " + (1000 - pct) / 10.0 + "% over " + N + " fights");
        }

        // ---- the real computer opponents (Rival): tells, openings, levels a person can learn ----
        {
            boolean told = true; int ended = 0; final int N = 300;
            for (Rival.Level lv : Rival.Level.values()) for (int k = 0; k < N; k++) {
                Rival rv = new Rival(500 + k, lv);
                Fight f = new Fight(500 + k, RED, BLUE, new Tapper(k), rv);
                // every jab the Rival throws in a quiet moment comes after a tell that lasted at least its follow-up time
                int quietJabs = 0, toldJabs = 0, last = 0;
                while (!f.over() && f.tick < LIMIT) { int before = rv.tellTotal; int left = rv.tellLeft; f.step();
                    if (f.f[1].state == Fighter.State.WINDUP && f.f[1].timer == 0 && !f.f[1].heavy && f.other(1).state != Fighter.State.WINDUP) {
                        quietJabs++; if (before >= lv.follow && left <= 1) toldJabs++; } }
                if (f.over()) ended++;
                if (quietJabs > 0 && toldJabs * 100 < quietJabs * 80) told = false;
            }
            check("every fight against Easy, Normal and Hard ends (900 fights)", ended == 3 * N, ended + " ended");
            check("the opponents tell their punches first (at least 8 in 10 of their jabs)", told, "");
            Rival a = new Rival(42, Rival.Level.NORMAL), b = new Rival(42, Rival.Level.NORMAL);
            Fight.Result r1 = new Fight(42, RED, BLUE, new Tapper(1), a).run(LIMIT), r2 = new Fight(42, RED, BLUE, new Tapper(1), b).run(LIMIT);
            check("an opponent fights the same way every replay", r1.tick == r2.tick && r1.winner == r2.winner, r1 + " / " + r2);
            int n = 600;
            int tapE = winRate(Rival.Level.EASY, -1, n), tapN = winRate(Rival.Level.NORMAL, -1, n), tapH = winRate(Rival.Level.HARD, -1, n);
            int rdN = winRate(Rival.Level.NORMAL, 1, n), rdH = winRate(Rival.Level.HARD, 1, n);
            check("someone new to the game wins most fights on Easy", tapE >= 70, tapE + "%");
            check("Normal is hard for someone new, but not hopeless (15-55%)", tapN >= 15 && tapN <= 55, tapN + "%");
            check("someone who reads the tells wins Normal much more (+25 points or more)", rdN >= tapN + 25, rdN + "% vs " + tapN + "%");
            check("the levels go up in order (Easy > Normal > Hard) for someone new", tapE > tapN && tapN > tapH, tapE + " > " + tapN + " > " + tapH);
            check("Hard still rewards reading the tells", rdH > tapH + 15, rdH + "% vs " + tapH + "%");
            out.add("OPPONENTS someone new: Easy " + tapE + "%, Normal " + tapN + "%, Hard " + tapH + "%; reads the tells: Normal " + rdN + "%, Hard " + rdH + "%");
        }

        // ---- packet size (paper design check for Nightlife) ----
        {
            Fight f = ai(321, RED, BLUE);
            List<Fight.Event> since = new ArrayList<>();
            int seen = 0, packets = 0, bytes = 0, biggest = 0;
            while (!f.over()) {
                f.step();
                if (f.tick % Packet.SEND_EVERY == 0 || f.over()) {
                    since.clear();
                    since.addAll(f.events.subList(seen, f.events.size()));
                    seen = f.events.size();
                    int n = Packet.encode(f, since).length;
                    packets++; bytes += n; biggest = Math.max(biggest, n);
                }
            }
            int avg = bytes / packets;
            int perSecond = avg * (Rules.TICKS_PER_SECOND / Packet.SEND_EVERY);
            check("a picture packet stays small (average under 64 bytes, under 1 KB a second)", avg < 64 && perSecond < 1024,
                    "average " + avg + " bytes, biggest " + biggest + ", about " + perSecond + " bytes a second at 15 a second");
        }

        for (String s : out) System.out.println(s);
        System.out.println(pass + " of " + (pass + fail) + " checks pass");
        if (fail > 0) System.exit(1);
    }
}
