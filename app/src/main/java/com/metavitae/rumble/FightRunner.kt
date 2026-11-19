package com.metavitae.rumble

import com.metavitae.rumble.engine.Command
import com.metavitae.rumble.engine.ComputerFighter
import com.metavitae.rumble.engine.Driver
import com.metavitae.rumble.engine.Fight
import com.metavitae.rumble.engine.Looks
import com.metavitae.rumble.engine.Fighter
import com.metavitae.rumble.engine.Rival
import com.metavitae.rumble.engine.Rules
import java.util.concurrent.ConcurrentLinkedQueue

/**
 * The training ring's sparring robot: it does nothing until a lesson asks for one move (a slow haymaker to the head,
 * a guard, nothing). Founder, Nov 18: an interactive tutorial, SSGP guided-lap style ("training ring").
 */
class Sparring : Driver {
    @Volatile var ask: String? = null
    private var holdFor = 0
    private var guardOn = false
    override fun commands(fight: Fight, me: Int, out: MutableList<Command>) {
        val self = fight.f[me]
        val a = ask
        if (a != null && self.free()) { ask = null
            when (a) {
                "hay" -> { out.add(Command.hay(1, true)); holdFor = 999 }            // winds up to the full 1 s, then swings (to the head)
                "guard" -> { out.add(Command.guard(true)); guardOn = true }
                "drop" -> { if (guardOn) out.add(Command.guard(false)); guardOn = false }
            } }
        if (self.state == Fighter.State.WINDUP && self.heavy && --holdFor <= 0) out.add(Command.release())
        if (guardOn && self.state != Fighter.State.GUARD && self.free()) out.add(Command.guard(true))
    }
}

/** What the native picture draws from: this phone's own fight, or (two phones) the host's fight as it arrives. */
interface Picture {
    /** tick, phase, then 10 numbers a robot, then the computer's tell (3 numbers) */
    val snap: IntArray?
    val snapNs: Long
    var nativeEvents: ConcurrentLinkedQueue<IntArray>?
}

/** The player's thumbs: touches arrive from the 3D page and wait here for the next tick. */
class Thumbs : Driver {
    val queue = ConcurrentLinkedQueue<Command>()
    override fun commands(fight: Fight, me: Int, out: MutableList<Command>) {
        while (true) out.add(queue.poll() ?: break)
    }
}

/**
 * Works the fight out at exactly 60 ticks a second on its own thread (the same rules as the checks) and hands
 * the page a small picture of it every second tick (30 a second). The page only draws; it never decides.
 */
class FightRunner(
    seed: Long, level: Int, demo: Boolean,
    private val send: (String) -> Unit,
    private val ended: (Fight) -> Unit,
    val training: Boolean = false,
    /** two phones: the other phone's thumbs drive robot 1 instead of a computer */
    remote: Driver? = null,
) : Picture {
    val thumbs = Thumbs()
    val fight: Fight
    @Volatile var paused = false
    /** slow motion for the training ring (1 = real speed) */
    @Volatile var speed = 1.0
    val sparring = Sparring()
    /** the latest moment of the fight for the native picture: tick, phase, then 10 numbers a robot (same as the page's packet) */
    @Volatile override var snap: IntArray? = null
    @Volatile override var snapNs = 0L
    /** punches that landed or were blocked, for the native picture's sparks */
    override var nativeEvents: java.util.concurrent.ConcurrentLinkedQueue<IntArray>? = null
    /** two phones: every picture (snap + the events since the last one) also goes to the other phones */
    @Volatile var onPicture: ((IntArray, List<IntArray>) -> Unit)? = null
    /** the computer opponent (not in training): its tell is drawn by the native picture */
    var rival: Rival? = null; private set
    @Volatile private var running = true
    private var sentEvents = 0
    private val thread: Thread

    init {
        val cpu = remote ?: if (training) sparring else computer(seed + 101, level)
        rival = cpu as? Rival
        val me: Driver = if (demo) computer(seed + 7, 1) else thumbs
        fight = Fight(seed, Looks("You", 0, Looks.Country.MX), Looks("Computer", 0, Looks.Country.CA), me, cpu)
        thread = Thread({ loop() }, "rumble-fight")
    }

    fun start() = thread.start()
    fun stop() { running = false }
    fun command(c: Command) { if (!paused) thumbs.queue.add(c) }

    private fun loop() {
        val tickNs = 1_000_000_000L / 60
        var next = System.nanoTime()
        while (running && !fight.over()) {
            if (paused) { Thread.sleep(30); next = System.nanoTime(); continue }
            val now = System.nanoTime()
            if (now < next) { Thread.sleep(((next - now) / 1_000_000).coerceAtLeast(1)); continue }
            fight.step()
            // training: nobody can be knocked out, and the sparring robot never tires
            if (training) { fight.f[0].health = Rules.HEALTH; fight.f[1].health = Rules.HEALTH; fight.f[1].energy = Rules.ENERGY }
            next += (tickNs / speed.coerceIn(0.1, 1.0)).toLong()
            snap = IntArray(25).also { a -> a[0] = fight.tick; a[1] = fight.phase.ordinal
                rival?.let { r -> a[22] = r.tellLeft; a[23] = r.tellTotal; a[24] = r.tellCode }
                for (i in 0..1) { val x = fight.f[i]; val o = 2 + i * 10
                    a[o] = x.health; a[o + 1] = x.energy; a[o + 2] = x.state.ordinal; a[o + 3] = x.timer; a[o + 4] = x.hand; a[o + 5] = if (x.head) 1 else 0
                    a[o + 6] = if (x.heavy) 1 else 0; a[o + 7] = x.slipTicks; a[o + 8] = x.slipDir; a[o + 9] = x.lastHitTaken } }
            snapNs = System.nanoTime()
            if (now - next > 250_000_000L) next = now      // the phone was busy: don't race to catch up
            if (fight.tick % 2 == 0 || fight.over() || fight.events.size > sentEvents) send(packet())
        }
        if (running && fight.over()) ended(fight)
    }

    /** {t, ph, f:[[health,energy,state,timer,hand,head,heavy,slip,slipDir,lastHit] x2], e:[[tick,type,by,to,hand,head,heavy,dmg]...]} */
    private fun packet(): String {
        val sb = StringBuilder(220)
        sb.append("{\"t\":").append(fight.tick).append(",\"ph\":").append(fight.phase.ordinal).append(",\"f\":[")
        for (i in 0..1) {
            val x = fight.f[i]
            if (i > 0) sb.append(',')
            sb.append('[').append(x.health).append(',').append(x.energy).append(',').append(x.state.ordinal).append(',')
                .append(x.timer).append(',').append(x.hand).append(',').append(if (x.head) 1 else 0).append(',')
                .append(if (x.heavy) 1 else 0).append(',').append(x.slipTicks).append(',').append(x.slipDir).append(',')
                .append(x.lastHitTaken).append(']')
        }
        sb.append("],\"e\":[")
        val evs = fight.events
        var first = true
        val fresh = ArrayList<IntArray>()
        while (sentEvents < evs.size) {
            val e = evs[sentEvents++]
            val ev = intArrayOf(e.tick, e.type.ordinal, e.by, e.to, e.hand, if (e.head) 1 else 0, if (e.heavy) 1 else 0, e.damage)
            nativeEvents?.add(ev); fresh.add(ev)
            if (!first) sb.append(','); first = false
            sb.append('[').append(e.tick).append(',').append(e.type.ordinal).append(',').append(e.by).append(',').append(e.to).append(',')
                .append(e.hand).append(',').append(if (e.head) 1 else 0).append(',').append(if (e.heavy) 1 else 0).append(',').append(e.damage).append(']')
        }
        sb.append("]}")
        snap?.let { s -> onPicture?.invoke(s, fresh) }
        return sb.toString()
    }

    companion object {
        /** The real computer opponents (founder, Nov 19): 0 easy, 1 normal, 2 hard. They tell every punch first,
         *  leave openings after their combos, and react like a person (see engine Rival). */
        fun computer(seed: Long, level: Int): Driver = Rival(seed, Rival.Level.of(level))

        /** Lab: many computer-vs-computer fights, worked out as fast as possible. */
        fun labFights(n: Int): String {
            var ended = 0; var winsA = 0; var overheat = 0; var ticks = 0L; var longest = 0; var shortest = Int.MAX_VALUE
            for (k in 0 until n) {
                val seed = 1000L + k
                val f = Fight(seed, Looks("A", 0, Looks.Country.MX), Looks("B", 0, Looks.Country.US),
                    ComputerFighter.random(seed * 2 + 1), ComputerFighter.random(seed * 2 + 2))
                val r = f.run(60 * 60 * 5) ?: continue
                ended++; if (r.winner == 0) winsA++; if (r.byOverheat) overheat++
                ticks += r.tick; longest = maxOf(longest, r.tick); shortest = minOf(shortest, r.tick)
            }
            val avg = if (ended > 0) ticks / ended / 60.0 else 0.0
            return "{\"n\":$n,\"ended\":$ended,\"winsA\":$winsA,\"overheat\":$overheat,\"avg\":${"%.1f".format(java.util.Locale.US, avg)},\"longest\":${"%.1f".format(java.util.Locale.US, longest / 60.0)},\"shortest\":${"%.1f".format(java.util.Locale.US, if (ended > 0) shortest / 60.0 else 0.0)}}"
        }
    }
}
