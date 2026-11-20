package com.metavitae.rumble

import android.annotation.SuppressLint
import android.app.Activity
import android.graphics.Color
import android.os.Bundle
import android.provider.Settings
import android.view.WindowInsets
import android.webkit.JavascriptInterface
import android.webkit.WebView

/**
 * The Kithe opening for Rumble: about 9 s of three.js 3D in assets/intro/intro.html (the Classic Casino / Marblation
 * pattern). Plays at every open of the app; one tap skips it (0.3 s fade of picture and sound). Replay from Home.
 * Its music is "Ready Aim Fire" by Kevin MacLeod (CC BY 4.0, founder's pick Nov 19); the bell, the clash and the
 * metal hit on each letter are real recordings on top. Music volume from Settings.
 */
class IntroActivity : Activity() {
    private var web: WebView? = null
    private lateinit var sounds: Sounds
    @Volatile private var finished = false
    /** the opening's song (founder, Nov 19: "Ready, Aim, Fire sounds good for it"), Kevin MacLeod, CC BY 4.0 */
    private var song: android.media.MediaPlayer? = null
    private fun songStart() { if (sounds.muted() || song != null) return
        val vol = (Prefs.musicVol(this) / 100f * .85f).coerceIn(0f, 1f); if (vol <= 0f) return
        runCatching { val fd = assets.openFd("music/rock01.ogg")
            song = android.media.MediaPlayer().apply { setAudioAttributes(android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_GAME).setContentType(android.media.AudioAttributes.CONTENT_TYPE_MUSIC).build())
                setDataSource(fd.fileDescriptor, fd.startOffset, fd.length); fd.close(); setVolume(vol, vol); prepare(); start() } } }
    private fun songFade(ms: Long) { val p = song ?: return; song = null
        Thread { val steps = 10; for (k in steps downTo 0) { val v = Prefs.musicVol(this) / 100f * .85f * k / steps; runCatching { p.setVolume(v, v) }; Thread.sleep(ms / steps) }; runCatching { p.stop(); p.release() } }.start() }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        sounds = Sounds(this)
        val mute = sounds.muted()
        val calm = Settings.Global.getFloat(contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        val w = WebView(this)
        w.setBackgroundColor(Color.parseColor("#120c2a"))
        w.settings.javaScriptEnabled = true
        w.settings.allowFileAccess = true
        w.settings.mediaPlaybackRequiresUserGesture = false
        w.addJavascriptInterface(object {
            @JavascriptInterface fun note(name: String, midi: Int, vol: Float) { if (!finished) sounds.note(name, midi, vol) }
            @JavascriptInterface fun skip() { sounds.fadeAll(); songFade(300) }
            @JavascriptInterface fun song() { runOnUiThread { songStart() } }
            @JavascriptInterface fun songOut() { songFade(900) }
            @JavascriptInterface fun stats(json: String) = Diary.write(this@IntroActivity, "OPENING $json")
            @JavascriptInterface fun done() { runOnUiThread { close() } }
        }, "Kithe")
        web = w
        setContentView(w)
        // the POCO showed a black strip on the camera-hole side in the opening: draw behind the cutout and the system bars
        if (android.os.Build.VERSION.SDK_INT >= 30) { window.attributes = window.attributes.apply { layoutInDisplayCutoutMode = android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS }; window.setDecorFitsSystemWindows(false) }
        if (android.os.Build.VERSION.SDK_INT >= 30) window.decorView.post { window.insetsController?.hide(WindowInsets.Type.systemBars()) }
        // sounds load in the background; give them a moment before the first note
        w.postDelayed({ w.loadUrl("file:///android_asset/intro/intro.html?mute=${if (mute) 1 else 0}&calm=${if (calm) 1 else 0}") }, 350)
    }

    private fun close() {
        if (finished) return
        finished = true
        songFade(400)
        finish(); overridePendingTransition(0, android.R.anim.fade_out)
    }
    override fun onPause() { super.onPause(); if (isFinishing) web?.loadUrl("about:blank") }
    override fun onDestroy() { web?.destroy(); web = null; val s = sounds; android.os.Handler(mainLooper).postDelayed({ s.release() }, 1500); super.onDestroy() }
    @Deprecated("Deprecated in Java") override fun onBackPressed() { close() }
}
