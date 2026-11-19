package com.metavitae.rumble

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.SoundPool
import kotlin.math.abs

/**
 * Every sound in Rumble is a real recording (CC0, see assets/LICENSES.md), played through SoundPool so a punch
 * sounds the moment it lands. Instruments (trumpet, bass, drums) are played note by note at a pitch.
 */
class Sounds(private val c: Context) {
    private val pool = SoundPool.Builder().setMaxStreams(20).setAudioAttributes(
        AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()).build()
    private val ids = HashMap<String, Int>()
    private val inst = HashMap<String, List<Pair<Int, Float>>>()
    private val streams = ArrayList<Int>()

    init {
        for (f in R.raw::class.java.fields) runCatching { ids[f.name] = pool.load(c, f.getInt(null), 1) }
        fun set(vararg p: Pair<String, Float>) = p.mapNotNull { (n, m) -> ids[n]?.let { it to m } }
        inst["trumpet"] = set("m_trumpet_a3" to 57.04f, "m_trumpet_c4" to 60.16f, "m_trumpet_ds4" to 62.97f, "m_trumpet_g4" to 67.08f, "m_trumpet_as4" to 69.93f, "m_trumpet_d5" to 74.02f, "m_trumpet_f5" to 77.04f)
        inst["sax"] = set("m_sax_c4" to 59.96f, "m_sax_e4" to 63.97f, "m_sax_gs4" to 68.03f, "m_sax_c5" to 72.06f)
        inst["upbass"] = set("m_upbass_e1" to 27.91f, "m_upbass_as1" to 34.02f, "m_upbass_c2" to 36.08f, "m_upbass_e2" to 39.97f)
    }

    /** founder, Nov 19: the opening had no music on the POCO (it was on vibrate). The game's sound follows the media
     *  volume (the phone's volume keys), not the ringer's vibrate/silent switch. */
    fun muted() = !Prefs.sound(c)

    /** A recorded sound by its file name (r_hit1 ...), at a volume and speed (1 = as recorded). */
    fun play(name: String, vol: Float, rate: Float) {
        if (muted()) return
        val id = ids[name] ?: return
        keep(pool.play(id, vol, vol, 1, 0, rate.coerceIn(0.5f, 2f)))
    }

    /** One note: an instrument at a MIDI pitch, or a drum/sound by file name (midi ignored). */
    fun note(name: String, midi: Int, vol: Float) {
        if (muted()) return
        val set = inst[name]
        if (set == null) { play(name, vol, 1f); return }
        val (id, base) = set.minByOrNull { abs(it.second - midi) } ?: return
        keep(pool.play(id, vol, vol, 1, 0, Math.pow(2.0, (midi - base) / 12.0).toFloat().coerceIn(0.5f, 2f)))
    }

    fun fadeAll() {
        Thread { for (k in 5 downTo 0) { val v = k / 5f; synchronized(streams) { for (s in streams) pool.setVolume(s, v, v) }; runCatching { Thread.sleep(60) } } }.start()
    }

    private fun keep(s: Int) { if (s != 0) synchronized(streams) { streams += s; if (streams.size > 40) streams.removeAt(0) } }
    fun release() = pool.release()
}
