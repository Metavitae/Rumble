package com.metavitae.rumble

import android.content.Context
import android.os.SystemClock
import com.kithe.link.KitheLink
import com.kithe.link.LinkKind
import com.kithe.link.Role
import com.metavitae.rumble.engine.Command
import java.nio.ByteBuffer
import java.util.concurrent.ConcurrentLinkedQueue

/**
 * Two phones (founder, Nov 19: "let's do what we can" for Nightlife): one phone HOSTS the fight (the rules run
 * only there, the Six Suns GP way), the other phone FIGHTS from its own ring, and any more phones WATCH
 * (the audience view for a TV). Built on Kithe Link (copied from LinkLab): home or venue Wi-Fi, Wi-Fi Direct and
 * Bluetooth, the best one by itself, no internet. The host's own hotspot is not used (it asks the guest to tap Connect).
 *
 * Messages (first byte): L lobby hello, G go (start the fight), S picture (snap + events), C a guest's command,
 * K knockout, Q leaving. The fighting guest sees itself as robot 0 (its picture is mirrored here).
 */
class Duel(private val ctx: Context, val role: Kind, private val me: Looks, private val ui: Ui, private val ringCm: Int = 45) {
    enum class Kind { HOST, FIGHT, WATCH }
    data class Looks(val model: Int, val paint: Int, val country: String, val name: String)
    data class Peer(val id: Long, val kind: Char, val ready: Boolean, val looks: Looks, var seen: Long, val ringCm: Int = 0)
    interface Ui {
        fun lobby(json: String)
        /** a fight starts: [mine] = this phone's robot 0, [other] = robot 1; watch = no thumbs */
        fun go(mine: Looks, other: Looks, seed: Long, watch: Boolean, round: Int, best: Int)
        fun picture(json: String)
        fun ko(args: String, winner: Int)
        fun note(text: String)
    }

    @Volatile var ready = false
    val peers = HashMap<Long, Peer>()
    /** host: the fighting guest's thumbs drive robot 1 */
    val remoteThumbs = Thumbs()
    /** guest / watcher: the fight as it arrives, for the native picture */
    val remote = Remote()
    private var link: KitheLink? = null
    private var lobbyThread: Thread? = null
    @Volatile private var running = false
    private var cmdSeq = 0
    private val lastSeq = HashMap<Long, Int>()
    private var goId = 0; private var seenGo = 0; private var seenKo = 0
    private var evCount = 0                         // host: events sent so far; guest: newest event index seen
    private val recentEvents = ArrayList<Pair<Int, IntArray>>()
    @Volatile var hostId = 0L; private set
    @Volatile var via: String = ""; private set

    class Remote : Picture {
        @Volatile override var snap: IntArray? = null
        @Volatile override var snapNs = 0L
        override var nativeEvents: ConcurrentLinkedQueue<IntArray>? = null
    }

    fun start() {
        if (running) return
        running = true
        val kinds = setOf(LinkKind.VENUE_WIFI, LinkKind.WIFI_DIRECT, LinkKind.BLUETOOTH)
        link = KitheLink(ctx, if (role == Kind.HOST) Role.HOST else Role.GUEST, me.name.take(14), kinds, listener = object : KitheLink.Listener {
            override fun onMessage(from: Long, via: LinkKind, payload: ByteArray) = handle(from, via, payload)
            override fun onPeerVia(peer: Long, name: String, old: LinkKind?, new: LinkKind?) {
                if (new == null) synchronized(peers) { peers.remove(peer) }
                if (peer == hostId || role == Kind.HOST) this@Duel.via = new?.title ?: ""
                if (new == null && peer == hostId) ui.note("Lost the host phone")
                lobbyNow()
            }
            override fun onEvent(kind: LinkKind?, text: String) { Diary.write(ctx, "LINK ${kind?.code ?: "-"} $text") }
        }).also { it.start() }
        lobbyThread = Thread {
            while (running) { sendHello(); lobbyNow(); try { Thread.sleep(600) } catch (_: InterruptedException) { break } }
        }.apply { isDaemon = true; start() }
        val warn = link?.warnings().orEmpty()
        if (warn.isNotEmpty()) ui.note(warn.joinToString(" · "))
    }

    fun stop() {
        if (!running) return
        running = false
        runCatching { link?.send(byteArrayOf('Q'.code.toByte())) }
        lobbyThread?.interrupt()
        link?.stop(); link = null
        synchronized(peers) { peers.clear() }
    }

    private fun sendHello() {
        val n = me.name.toByteArray()
        val b = ByteBuffer.allocate(1 + 1 + 1 + 1 + 4 + 2 + 4 + n.size)
        b.put('L'.code.toByte()).put(when (role) { Kind.HOST -> 'H'; Kind.FIGHT -> 'P'; Kind.WATCH -> 'W' }.code.toByte())
            .put(if (ready) 1 else 0).put(me.model.toByte()).putInt(me.paint).put(me.country.padEnd(2).take(2).toByteArray()).putInt(ringCm).put(n)
        link?.send(b.array())
    }

    private fun lobbyNow() {
        val now = SystemClock.elapsedRealtime()
        val list = synchronized(peers) { peers.values.removeAll { now - it.seen > 6000 }; peers.values.toList() }
        val sb = StringBuilder("{\"role\":\"${role.name.lowercase()}\",\"via\":${org.json.JSONObject.quote(via)},\"peers\":[")
        list.forEachIndexed { i, p -> if (i > 0) sb.append(','); sb.append("{\"name\":${org.json.JSONObject.quote(p.looks.name)},\"kind\":\"${p.kind}\",\"ready\":${p.ready},\"m\":${p.looks.model},\"p\":${p.looks.paint},\"c\":${org.json.JSONObject.quote(p.looks.country)},\"ring\":${p.ringCm}}") }
        sb.append("]}")
        ui.lobby(sb.toString())
    }

    /** host: the fighting guest that is ready (the first one heard) */
    fun fighter(): Peer? = synchronized(peers) { peers.values.filter { it.kind == 'P' }.minByOrNull { it.id } }

    // ------------------------------------------------------------------ host side
    /** host: start the fight on every phone (sent 6 times; phones ignore repeats) */
    fun go(seed: Long, other: Looks, round: Int = 1, best: Int = 1) {
        val id = ++goId
        evCount = 0; recentEvents.clear()
        val b = ByteBuffer.allocate(1 + 4 + 8 + 2 + 2 * 40)
        b.put('G'.code.toByte()).putInt(id).putLong(seed).put(round.toByte()).put(best.toByte()); putLooks(b, me); putLooks(b, other)
        val bytes = b.array().copyOf(b.position())
        Thread { repeat(6) { link?.send(bytes); try { Thread.sleep(120) } catch (_: InterruptedException) {} } }.apply { isDaemon = true; start() }
    }
    private var picN = 0
    /** host: a picture of the fight to every phone, 15 a second, with the last few events again in case one was lost */
    fun picture(snap: IntArray, events: List<IntArray>) {
        for (e in events) { evCount++; recentEvents.add(evCount to e); if (recentEvents.size > 8) recentEvents.removeAt(0) }
        if (events.isEmpty() && (picN++ and 1) == 1) return
        val ev = recentEvents.takeLast(4)
        val b = ByteBuffer.allocate(1 + 1 + snap.size * 4 + 1 + ev.size * 9 * 4)
        b.put('S'.code.toByte()).put(snap.size.toByte()); for (v in snap) b.putInt(v)
        b.put(ev.size.toByte()); for ((n, e) in ev) { b.putInt(n); for (v in e) b.putInt(v) }
        link?.send(b.array())
    }
    /** host: the knockout, sent 8 times */
    fun ko(w: Int, tick: Int, ov: Boolean, lh: IntArray?, hits: IntArray, dmg: IntArray) {
        val id = goId
        val b = ByteBuffer.allocate(64)
        b.put('K'.code.toByte()).putInt(id).put(w.toByte()).putInt(tick).put(if (ov) 1 else 0)
            .putInt(hits[0]).putInt(hits[1]).putInt(dmg[0]).putInt(dmg[1]).put(if (lh != null) 1 else 0)
        lh?.forEach { b.putInt(it) }
        val bytes = b.array().copyOf(b.position())
        Thread { repeat(8) { link?.send(bytes); try { Thread.sleep(150) } catch (_: InterruptedException) {} } }.apply { isDaemon = true; start() }
    }

    // ------------------------------------------------------------------ guest side
    /** the fighting guest's thumbs go to the host (sent 3 times; the host ignores repeats) */
    fun command(c: Command) {
        if (role != Kind.FIGHT) return
        val seq = ++cmdSeq
        val b = ByteBuffer.allocate(8).put('C'.code.toByte()).putInt(seq).put(c.type.ordinal.toByte()).put(c.hand.toByte()).put(if (c.head) 1 else 0).array()
        val to = hostId.takeIf { it != 0L }
        link?.send(b, to)
        Thread { for (d in longArrayOf(35, 80)) { try { Thread.sleep(d) } catch (_: InterruptedException) {}; link?.send(b, to) } }.apply { isDaemon = true; start() }
    }

    // ------------------------------------------------------------------ messages
    private fun handle(from: Long, v: LinkKind, p: ByteArray) {
        if (p.isEmpty()) return
        val b = ByteBuffer.wrap(p)
        when (b.get().toInt().toChar()) {
            'L' -> {
                val kind = b.get().toInt().toChar(); val rdy = b.get().toInt() == 1; val model = b.get().toInt(); val paint = b.int
                val cc = ByteArray(2).also { b.get(it) }; val ring = b.int; val name = String(p, b.position(), p.size - b.position())
                if (kind == 'H' && role != Kind.HOST) { hostId = from; via = v.title }
                if (role == Kind.HOST && kind == 'H') return                 // another host: not ours
                if (role != Kind.HOST && kind != 'H') return                 // guests only care about the host
                synchronized(peers) { peers[from] = Peer(from, kind, rdy, Looks(model, paint, String(cc).trim(), name), SystemClock.elapsedRealtime(), ring) }
            }
            'C' -> {
                if (role != Kind.HOST || from != fighter()?.id) return
                val seq = b.int; if (seq <= (lastSeq[from] ?: 0)) return; lastSeq[from] = seq
                val t = Command.Type.values().getOrNull(b.get().toInt()) ?: return
                remoteThumbs.queue.add(Command(t, b.get().toInt(), b.get().toInt() == 1))
            }
            'G' -> {
                if (role == Kind.HOST || (hostId != 0L && from != hostId)) return
                val id = b.int; if (id == seenGo) return; seenGo = id; seenKo = 0; evCount = 0
                val seed = b.long; val round = b.get().toInt(); val best = b.get().toInt(); val host = getLooks(b); val guest = getLooks(b)
                remote.snap = null
                if (role == Kind.FIGHT) ui.go(guest, host, seed, false, round, best) else ui.go(host, guest, seed, true, round, best)
            }
            'S' -> {
                if (role == Kind.HOST || from != hostId) return
                val n = b.get().toInt(); val s = IntArray(n) { b.int }
                val en = b.get().toInt(); val fresh = ArrayList<IntArray>()
                repeat(en) { val k = b.int; val e = IntArray(8) { b.int }; if (k > evCount) { evCount = k; fresh.add(e) } }
                val snap = if (role == Kind.FIGHT) mirror(s) else s
                val evs = if (role == Kind.FIGHT) fresh.map { mirrorEvent(it) } else fresh
                remote.snap = snap; remote.snapNs = System.nanoTime()
                evs.forEach { remote.nativeEvents?.add(it) }
                ui.picture(json(snap, evs))
            }
            'K' -> {
                if (role == Kind.HOST || from != hostId) return
                val id = b.int; if (id == seenKo) return; seenKo = id
                var w = b.get().toInt(); val tick = b.int; val ov = b.get().toInt() == 1
                var hits = intArrayOf(b.int, b.int); var dmg = intArrayOf(b.int, b.int)
                var lh = if (b.get().toInt() == 1) IntArray(8) { b.int } else null
                if (role == Kind.FIGHT) { w = 1 - w; hits = intArrayOf(hits[1], hits[0]); dmg = intArrayOf(dmg[1], dmg[0]); lh = lh?.let { mirrorHit(it) } }
                val last = lh?.joinToString(",", "[", "]") ?: "null"
                ui.ko("{w:$w,t:$tick,ov:$ov,lh:$last,hits:[${hits[0]},${hits[1]}],dmg:[${dmg[0]},${dmg[1]}]}", w)
            }
            'Q' -> { synchronized(peers) { peers.remove(from) }; if (from == hostId) ui.note("The host phone left"); lobbyNow() }
        }
    }

    private fun putLooks(b: ByteBuffer, l: Looks) {
        val n = l.name.toByteArray().take(30).toByteArray()
        b.put(l.model.toByte()).putInt(l.paint).put(l.country.padEnd(2).take(2).toByteArray()).put(n.size.toByte()).put(n)
    }
    private fun getLooks(b: ByteBuffer): Looks {
        val m = b.get().toInt(); val p = b.int; val cc = ByteArray(2).also { b.get(it) }; val n = ByteArray(b.get().toInt()).also { b.get(it) }
        return Looks(m, p, String(cc).trim(), String(n))
    }

    companion object {
        /** the fighting guest is robot 1 on the host: swap the two robots so it sees itself as robot 0 */
        fun mirror(s: IntArray): IntArray { val m = s.copyOf(); for (k in 0 until 10) { m[2 + k] = s[12 + k]; m[12 + k] = s[2 + k] }
            if (m.size >= 25) { m[22] = 0; m[23] = 0; m[24] = 0 }; return m }
        fun mirrorEvent(e: IntArray): IntArray { val m = e.copyOf(); if (m[2] >= 0) m[2] = 1 - m[2]; if (m[3] >= 0) m[3] = 1 - m[3]; return m }
        /** last hit: tick, by, to, hand, head, heavy, counter, damage */
        fun mirrorHit(h: IntArray): IntArray { val m = h.copyOf(); m[1] = 1 - m[1]; m[2] = 1 - m[2]; return m }
        /** the same packet the page gets from this phone's own fight */
        fun json(s: IntArray, ev: List<IntArray>): String {
            val sb = StringBuilder(220).append("{\"t\":").append(s[0]).append(",\"ph\":").append(s[1]).append(",\"f\":[")
            for (i in 0..1) { if (i > 0) sb.append(','); sb.append('['); for (k in 0 until 10) { if (k > 0) sb.append(','); sb.append(s[2 + i * 10 + k]) }; sb.append(']') }
            sb.append("],\"e\":["); ev.forEachIndexed { i, e -> if (i > 0) sb.append(','); sb.append(e.joinToString(",", "[", "]")) }; sb.append("]}")
            return sb.toString()
        }
    }
}
