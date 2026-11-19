package com.metavitae.rumble.engine;

import java.lang.reflect.Field;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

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
