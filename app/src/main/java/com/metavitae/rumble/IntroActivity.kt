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
 * Its tune is an original 70s funk-brass hit played note by note on real recorded instruments (CC0); the bell,
 * the metal hits and the gong are real recordings too. Sound off in the game or the phone on silent = no sound.
 */
class IntroActivity : Activity() {
    private var web: WebView? = null
    private lateinit var sounds: Sounds
    @Volatile private var finished = false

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
            @JavascriptInterface fun skip() = sounds.fadeAll()
            @JavascriptInterface fun stats(json: String) = Diary.write(this@IntroActivity, "OPENING $json")
            @JavascriptInterface fun done() { runOnUiThread { close() } }
        }, "Kithe")
        web = w
        setContentView(w)
        if (android.os.Build.VERSION.SDK_INT >= 30) window.decorView.post { window.insetsController?.hide(WindowInsets.Type.systemBars()) }
        // sounds load in the background; give them a moment before the first note
        w.postDelayed({ w.loadUrl("file:///android_asset/intro/intro.html?mute=${if (mute) 1 else 0}&calm=${if (calm) 1 else 0}") }, 350)
    }

    private fun close() {
        if (finished) return
        finished = true
        finish(); overridePendingTransition(0, android.R.anim.fade_out)
    }
    override fun onPause() { super.onPause(); if (isFinishing) web?.loadUrl("about:blank") }
    override fun onDestroy() { web?.destroy(); web = null; val s = sounds; android.os.Handler(mainLooper).postDelayed({ s.release() }, 1500); super.onDestroy() }
    @Deprecated("Deprecated in Java") override fun onBackPressed() { close() }
}
