package com.metavitae.rumble

import android.content.Context
import android.media.AudioAttributes
import android.media.MediaPlayer

/**
 * Fight music (founder, Nov 19: "Rock music for the fights... 10 different themes... let them play randomly one per
 * match"). Ten rock tracks by Kevin MacLeod (incompetech.com, CC BY 4.0, see assets/LICENSES.md) in assets/music.
 * One starts at random with each fight (never the same twice in a row), under the punches, and fades out at the end.
 */
class Music(private val c: Context, private val muted: () -> Boolean) {
    /** 0..1 from the volume control (100 on the slider = 0.7, loud enough over the punches) */
    @Volatile var level = Prefs.musicVol(c) / 100f * .7f
    private val VOL get() = level
    private val tracks = (c.assets.list("music") ?: emptyArray()).filter { it.endsWith(".ogg") }.sorted()
    private var mp: MediaPlayer? = null
    private var last = -1
    @Volatile private var fadeId = 0
    var nowPlaying: String? = null; private set

    fun start() {
        stopNow()
        if (muted() || tracks.isEmpty() || level <= 0f) return
        var i = (Math.random() * tracks.size).toInt().coerceIn(0, tracks.size - 1)
        if (tracks.size > 1 && i == last) i = (i + 1 + (Math.random() * (tracks.size - 1)).toInt()) % tracks.size
        last = i
        runCatching {
            val fd = c.assets.openFd("music/" + tracks[i])
            mp = MediaPlayer().apply {
                setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_GAME).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                setDataSource(fd.fileDescriptor, fd.startOffset, fd.length); fd.close()
                isLooping = true; setVolume(0f, 0f); prepare(); start()
            }
            nowPlaying = tracks[i]
            fade(0f, VOL, 900)
            Diary.write(c, "MUSIC ${tracks[i]} at volume ${(level / .7f * 100).toInt()}")
        }.onFailure { mp = null; nowPlaying = null }
    }
    /** the volume control moved: change it now (and on Home play a few seconds so you can hear it) */
    fun setLevel(v: Int, preview: Boolean) {
        level = v.coerceIn(0, 100) / 100f * .7f
        val p = mp
        if (p != null) { fadeId++; runCatching { p.setVolume(level, level) } }
        else if (preview && level > 0f) { start(); }
        if (preview) { val id = ++previewId; Thread { Thread.sleep(2500); if (previewId == id) stop(900) }.start() }
    }
    @Volatile private var previewId = 0
    /** rounds (founder, Nov 19: best of 1, 3 or 5): one track for the whole match, quieter during a knockout film */
    fun lower() { val p = mp ?: return; fadeId++; runCatching { p.setVolume(level * .35f, level * .35f) } }
    fun ensure() { val p = mp; if (p == null) start() else { fadeId++; runCatching { p.setVolume(level, level) } } }
    /** quieter while paused or during the knockout film, back up after */
    fun duck(on: Boolean) { val p = mp ?: return; runCatching { if (on) p.pause() else { p.start(); p.setVolume(VOL, VOL) } } }
    fun stop(ms: Int = 1400) { val p = mp ?: return; val id = ++fadeId
        Thread { val steps = 14; for (k in steps downTo 0) { if (fadeId != id) return@Thread; val v = VOL * k / steps; runCatching { p.setVolume(v, v) }; Thread.sleep((ms / steps).toLong()) }
            if (fadeId == id) { runCatching { p.stop(); p.release() }; if (mp === p) { mp = null; nowPlaying = null } } }.start() }
    fun stopNow() { fadeId++; mp?.let { runCatching { it.stop(); it.release() } }; mp = null; nowPlaying = null }
    private fun fade(from: Float, to: Float, ms: Int) { val p = mp ?: return; val id = ++fadeId
        Thread { val steps = 12; for (k in 0..steps) { if (fadeId != id) return@Thread; val v = from + (to - from) * k / steps; runCatching { p.setVolume(v, v) }; Thread.sleep((ms / steps).toLong()) } }.start() }
}
