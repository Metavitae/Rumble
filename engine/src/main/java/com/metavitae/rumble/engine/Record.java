package com.metavitae.rumble.engine;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * The fight's recipe: seed + rules version + looks + every command with its tick.
 * Played back, it gives exactly the same fight, the same result and the same last hit,
 * so the knockout film can be made afterwards from the record. A 2-minute fight is a few KB.
 */
public final class Record {
    public static final class Entry {
        public final int tick, fighter;
        public final Command command;
        Entry(int tick, int fighter, Command command) { this.tick = tick; this.fighter = fighter; this.command = command; }
    }

    public final long seed;
    public final int rulesVersion;
    public final Looks a, b;
    public final List<Entry> entries = new ArrayList<>();
    /** Written when the fight ends; the replay must match it. */
    public String resultLine, lastHitLine;

    Record(long seed, Looks a, Looks b) { this(seed, Rules.VERSION, a, b); }

    private Record(long seed, int rulesVersion, Looks a, Looks b) {
        this.seed = seed; this.rulesVersion = rulesVersion; this.a = a; this.b = b;
    }

    void add(int tick, int fighter, Command c) { entries.add(new Entry(tick, fighter, c)); }

    void finish(Fight.Result r) {
        resultLine = r.toString();
        lastHitLine = r.lastHit == null ? "none" : r.lastHit.toString();
    }

    public String toText() {
        StringBuilder s = new StringBuilder();
        s.append("RUMBLE-RECORD 1\n");
        s.append("rules ").append(rulesVersion).append('\n');
        s.append("seed ").append(seed).append('\n');
        s.append("looks0 ").append(a.toLine()).append('\n');
        s.append("looks1 ").append(b.toLine()).append('\n');
        for (Entry e : entries) s.append(e.tick).append(' ').append(e.fighter).append(' ').append(e.command.toText()).append('\n');
        if (resultLine != null) s.append("result ").append(resultLine).append('\n').append("lasthit ").append(lastHitLine).append('\n');
        return s.toString();
    }

    public static Record fromText(String text) {
        String[] lines = text.split("\n");
        if (!lines[0].equals("RUMBLE-RECORD 1")) throw new IllegalArgumentException("not a Rumble record");
        int rules = Integer.parseInt(lines[1].substring(6));
        long seed = Long.parseLong(lines[2].substring(5));
        Record r = new Record(seed, rules, Looks.fromLine(lines[3].substring(7)), Looks.fromLine(lines[4].substring(7)));
        for (int i = 5; i < lines.length; i++) {
            String l = lines[i];
            if (l.isEmpty()) continue;
            if (l.startsWith("result ")) { r.resultLine = l.substring(7); continue; }
            if (l.startsWith("lasthit ")) { r.lastHitLine = l.substring(8); continue; }
            String[] p = l.split(" ");
            r.entries.add(new Entry(Integer.parseInt(p[0]), Integer.parseInt(p[1]), Command.fromText(p[2], p[3], p[4])));
        }
        return r;
    }

    public void save(Path file) throws IOException { Files.write(file, toText().getBytes(StandardCharsets.UTF_8)); }

    public static Record load(Path file) throws IOException {
        return fromText(new String(Files.readAllBytes(file), StandardCharsets.UTF_8));
    }

    /** Drivers that play this record back, one per robot. */
    public Driver driver(int fighter) {
        return new Driver() {
            int next = 0;
            @Override public void commands(Fight fight, int me, List<Command> out) {
                while (next < entries.size() && entries.get(next).tick < fight.tick) next++;
                for (int i = next; i < entries.size() && entries.get(i).tick == fight.tick; i++)
                    if (entries.get(i).fighter == fighter) out.add(entries.get(i).command);
            }
        };
    }

    /** Replay this record into a fresh fight (looks may be swapped in, to prove they change nothing). */
    public Fight replay(Looks lookA, Looks lookB) {
        if (rulesVersion != Rules.VERSION) throw new IllegalStateException("record made with rules " + rulesVersion);
        return new Fight(seed, lookA, lookB, driver(0), driver(1));
    }

    public Fight replay() { return replay(a, b); }
}
