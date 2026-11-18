package com.metavitae.rumble

import com.metavitae.rumble.engine.Command
import com.metavitae.rumble.engine.ComputerFighter
import com.metavitae.rumble.engine.Driver
import com.metavitae.rumble.engine.Fight
import com.metavitae.rumble.engine.Looks
import java.util.concurrent.ConcurrentLinkedQueue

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
) {
    val thumbs = Thumbs()
    val fight: Fight
    @Volatile var paused = false
    /** the latest moment of the fight for the native picture: tick, phase, then 10 numbers a robot (same as the page's packet) */
    @Volatile var snap: IntArray? = null
    @Volatile var snapNs = 0L
    /** punches that landed or were blocked, for the native picture's sparks */
    var nativeEvents: java.util.concurrent.ConcurrentLinkedQueue<IntArray>? = null
    @Volatile private var running = true
    private var sentEvents = 0
    private val thread: Thread

    init {
        val cpu = computer(seed + 101, level)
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
            next += tickNs
            snap = IntArray(22).also { a -> a[0] = fight.tick; a[1] = fight.phase.ordinal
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
        while (sentEvents < evs.size) {
            val e = evs[sentEvents++]
            nativeEvents?.add(intArrayOf(e.tick, e.type.ordinal, e.by, e.to, e.hand, if (e.head) 1 else 0, if (e.heavy) 1 else 0, e.damage))
            if (!first) sb.append(','); first = false
            sb.append('[').append(e.tick).append(',').append(e.type.ordinal).append(',').append(e.by).append(',').append(e.to).append(',')
                .append(e.hand).append(',').append(if (e.head) 1 else 0).append(',').append(if (e.heavy) 1 else 0).append(',').append(e.damage).append(']')
        }
        sb.append("]}")
        return sb.toString()
    }

    companion object {
        /** Three computer fighters: 0 easy, 1 normal, 2 hard (only how often it punches, reacts, swings big). */
        fun computer(seed: Long, level: Int): Driver = when (level) {
            0 -> ComputerFighter(seed, 10, 18, 25)
            2 -> ComputerFighter(seed, 40, 72, 35)
            else -> ComputerFighter(seed, 22, 42, 30)
        }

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
