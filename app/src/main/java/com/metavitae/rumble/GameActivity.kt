package com.metavitae.rumble

import android.annotation.SuppressLint
import android.Manifest
import android.content.pm.PackageManager
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import com.google.ar.core.ArCoreApk
import com.metavitae.rumble.gl.RingGL
import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.Settings
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.webkit.JavascriptInterface
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.webkit.WebViewAssetLoader
import com.metavitae.rumble.engine.Command
import com.metavitae.rumble.engine.Fight

/**
 * Rumble: the whole game is one three.js page (assets/web/game.html, the founder-approved look page made playable).
 * The fight rules run here in Java (FightRunner, 60 ticks a second); the page draws them and sends the thumbs.
 *
 * adb test doors: am start -n com.metavitae.rumble/.GameActivity --ez nointro true   (skip the opening)
 *                 ... --es go lab | demo                                               (open the Lab, or a demo fight)
 */
class GameActivity : ComponentActivity() {
    private lateinit var web: WebView
    private lateinit var sounds: Sounds
    private lateinit var music: Music
    @Volatile private var runner: FightRunner? = null
    private var pageReady = false
    private lateinit var root: FrameLayout
    private var arWanted = false
    private val askCam = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) startAr() else { Diary.write(this, "AR camera permission refused"); js("R.arState('none','no camera permission')") }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        sounds = Sounds(this)
        music = Music(this) { sounds.muted() }
        Diary.write(this, "APP open, version ${packageManager.getPackageInfo(packageName, 0).versionName}, ${android.os.Build.MODEL}")
        val loader = WebViewAssetLoader.Builder().addPathHandler("/assets/", WebViewAssetLoader.AssetsPathHandler(this)).build()
        web = WebView(this)
        web.setBackgroundColor(Color.parseColor("#0c0f1f"))
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.settings.mediaPlaybackRequiresUserGesture = false
        web.webViewClient = object : WebViewClient() {
            override fun shouldInterceptRequest(v: WebView, r: WebResourceRequest): WebResourceResponse? = loader.shouldInterceptRequest(r.url)
        }
        web.addJavascriptInterface(Bridge(), "Rumble")
        // the camera picture (AR) sits behind a see-through page
        root = FrameLayout(this)
        root.addView(web, FrameLayout.LayoutParams(-1, -1))
        setContentView(root)
        // draw into the camera-hole side too (the 8T showed a black strip there)
        window.attributes = window.attributes.apply { layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES }
        if (android.os.Build.VERSION.SDK_INT >= 30) window.setDecorFitsSystemWindows(false)
        immersive()
        val calm = Settings.Global.getFloat(contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        val go = intent.getStringExtra("go") ?: ""
        web.loadUrl("https://appassets.androidplatform.net/assets/web/game.html?calm=${if (calm) 1 else 0}&go=$go")
        if (b == null && !intent.getBooleanExtra("nointro", false)) startActivity(Intent(this, IntroActivity::class.java))
    }

    private fun immersive() {
        if (android.os.Build.VERSION.SDK_INT < 30) {
            @Suppress("DEPRECATION")
            window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or View.SYSTEM_UI_FLAG_FULLSCREEN or View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or View.SYSTEM_UI_FLAG_LAYOUT_STABLE
            return
        }
        window.decorView.post {
            window.insetsController?.let { it.hide(WindowInsets.Type.systemBars()); it.systemBarsBehavior = WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE }
        }
    }
    override fun onWindowFocusChanged(f: Boolean) { super.onWindowFocusChanged(f); if (f) immersive() }

    private fun js(code: String) { web.post { web.evaluateJavascript(code, null) } }

    private fun ko(f: Fight) {
        val r = f.result ?: return
        val lh = r.lastHit
        val last = if (lh == null) "null" else "[${lh.tick},${lh.by},${lh.to},${lh.hand},${if (lh.head) 1 else 0},${if (lh.heavy) 1 else 0},${if (lh.counter) 1 else 0},${lh.damage}]"
        val a = f.f[0]; val c = f.f[1]
        Diary.write(this, "FIGHT end: winner ${if (r.winner == 0) "player" else "computer"} at ${"%.1f".format(r.tick / 60.0)} s${if (r.byOverheat) " (overheat)" else ""}, " +
            "health ${a.health / 10}/${c.health / 10}, hits ${a.hitsLanded}/${c.hitsLanded}, damage dealt ${a.damageDealt / 10}/${c.damageDealt / 10}, last hit $lh")
        ringGl?.ko = intArrayOf(r.winner, 1 - r.winner)
        music.stop(2600)
        js("R.ko({w:${r.winner},t:${r.tick},ov:${r.byOverheat},lh:$last,hits:[${a.hitsLanded},${c.hitsLanded}],dmg:[${a.damageDealt},${c.damageDealt}]})")
    }

    // ------------------------------------------------------------------ the native picture (SSGP / Marblation way): camera + 3D in one GL picture
    private var ringGl: RingGL? = null
    private val aimTick = object : Runnable { override fun run() { val r = ringGl ?: return
        js("R.nAim('${r.phase}',${r.aimOnSurface},${r.tracking})"); web.postDelayed(this, 200) } }
    private fun hasCam() = checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    private fun startAr() {
        if (!arWanted) return
        val st = ArRingStatus.status(this)
        if (st.isTransient) { web.postDelayed({ startAr() }, 200); return }
        val useAr = st == ArCoreApk.Availability.SUPPORTED_INSTALLED
        if (useAr && !hasCam()) { askCam.launch(Manifest.permission.CAMERA); return }
        val face = runCatching { android.graphics.Typeface.createFromAsset(assets, "web/fonts/bungee.ttf") }.getOrNull()
        val r = RingGL(this, useAr, face) { msg -> js("R.nSay(${org.json.JSONObject.quote(msg)})") }
        r.onLanded = { js("R.nLanded()") }
        if (!r.resume()) { Diary.write(this, "AR could not start (${r.failed}), space view instead"); r.close(); val sp = RingGL(this, false, face) { msg -> js("R.nSay(${org.json.JSONObject.quote(msg)})") }; sp.onLanded = { js("R.nLanded()") }; sp.resume(); attach(sp, "space"); return }
        attach(r, if (useAr) "arcore" else "space")
        Diary.write(this, "NATIVE picture: ${if (useAr) "Google AR" else "space view (Google AR: $st)"}")
    }
    private fun attach(r: RingGL, kind: String) {
        ringGl = r; root.addView(r.view, 0, FrameLayout.LayoutParams(-1, -1)); web.setBackgroundColor(Color.TRANSPARENT)
        js("R.arState('$kind','')"); web.removeCallbacks(aimTick); web.post(aimTick)
    }
    private fun stopAr() {
        arWanted = false; web.removeCallbacks(aimTick)
        ringGl?.let { it.pause(); it.close(); root.removeView(it.view) }; ringGl = null
        web.setBackgroundColor(Color.parseColor("#0c0f1f"))
    }

    inner class Bridge {
        @JavascriptInterface fun native3d(): Boolean = true
        @JavascriptInterface fun arStart() { runOnUiThread { arWanted = true; if (ringGl == null) startAr() } }
        @JavascriptInterface fun arStop() { runOnUiThread { stopAr() } }
        @JavascriptInterface fun arTap(x: Float, y: Float) { ringGl?.setRequest = true }
        @JavascriptInterface fun arSet() { ringGl?.setRequest = true }
        @JavascriptInterface fun arClear() { ringGl?.clearRequest = true }
        @JavascriptInterface fun arSize(m: Float) { ringGl?.sizeM = m.coerceIn(0.25f, 60f) }
        /** robot design (0 Round, 1 Square), paint as a number, country code, for robot 0 (you) and 1 */
        @JavascriptInterface fun looks(i: Int, model: Int, paint: Int, country: String) { ringGl?.looks(i, model, paint, country) }
        @JavascriptInterface fun nEntrance() { ringGl?.let { it.entrance = true; it.resetFight(); it.startEntrance() } }
        @JavascriptInterface fun nWin(w: Int) { ringGl?.winPose(w) }
        /** Start a fight: level 0..2, demo = computer drives the player's robot too. The page calls go() after the bell. */
        @JavascriptInterface fun start(level: Int, demo: Boolean, seed: Double) {
            runner?.stop()
            runner = FightRunner(seed.toLong(), level, demo, { p -> js("R.s($p)") }, { f -> ko(f) })
            ringGl?.let { g -> runner?.nativeEvents = g.events; g.runner = runner; g.ko = null; g.firstPerson = false }
            Diary.write(this@GameActivity, "FIGHT start: level ${listOf("easy", "normal", "hard").getOrElse(level) { "?" }}${if (demo) " (demo)" else ""}, seed ${seed.toLong()}")
            if (!demo) { music.start(); music.nowPlaying?.let { Diary.write(this@GameActivity, "MUSIC $it") } }
        }
        /** The training ring: the same fight, a sparring robot that waits for the lessons, nobody can be knocked out. */
        @JavascriptInterface fun startTraining(seed: Double) {
            runner?.stop()
            runner = FightRunner(seed.toLong(), 1, false, { p -> js("R.s($p)") }, { f -> ko(f) }, training = true)
            ringGl?.let { g -> runner?.nativeEvents = g.events; g.runner = runner; g.ko = null; g.firstPerson = true }
            Diary.write(this@GameActivity, "TRAINING start, first person view")
        }
        @JavascriptInterface fun spar(move: String) { runner?.sparring?.ask = move }
        @JavascriptInterface fun speed(x: Double) { runner?.speed = x }
        @JavascriptInterface fun go() { ringGl?.entrance = false; runner?.start() }
        @JavascriptInterface fun stop() { runner?.stop(); runner = null; ringGl?.firstPerson = false; music.stop(700) }
        @JavascriptInterface fun pause(p: Boolean) { runner?.paused = p; music.duck(p) }
        /** Thumbs: J/H = jab/haymaker with hand 0/1 and head 0/1, R = let go, G1/G0 = guard on/off, SL/SR = lean. */
        @JavascriptInterface fun cmd(code: String) {
            val r = runner ?: return
            val p = code.split(',')
            val c = when (p[0]) {
                "J" -> Command.jab(p[1].toInt(), p[2] == "1")
                "H" -> Command.hay(p[1].toInt(), p[2] == "1")
                "R" -> Command.release()
                "G1" -> Command.guard(true)
                "G0" -> Command.guard(false)
                "SL" -> Command.slip(true)
                "SR" -> Command.slip(false)
                else -> null
            } ?: return
            r.command(c)
        }
        @JavascriptInterface fun sfx(name: String, vol: Float, rate: Float) = sounds.play(name, vol, rate)
        @JavascriptInterface fun note(name: String, midi: Int, vol: Float) = sounds.note(name, midi, vol)
        @JavascriptInterface fun buzz(ms: Int) {
            runCatching { getSystemService(Vibrator::class.java).vibrate(VibrationEffect.createOneShot(ms.toLong(), VibrationEffect.DEFAULT_AMPLITUDE)) }
        }
        @JavascriptInterface fun sound(): Boolean = Prefs.sound(this@GameActivity)
        @JavascriptInterface fun musicVol(): Int = Prefs.musicVol(this@GameActivity)
        @JavascriptInterface fun setMusicVol(v: Int, preview: Boolean) { Prefs.setMusicVol(this@GameActivity, v); music.setLevel(v, preview) }
        @JavascriptInterface fun setSound(on: Boolean) { Prefs.setSound(this@GameActivity, on); if (!on) music.stopNow() }
        @JavascriptInterface fun diary(line: String) = Diary.write(this@GameActivity, line)
        @JavascriptInterface fun model(): String = android.os.Build.MODEL
        @JavascriptInterface fun labFights(n: Int) {
            Thread { val res = FightRunner.labFights(n); Diary.write(this@GameActivity, "LAB fight check: $res"); js("R.labFights($res)") }.start()
        }
        @JavascriptInterface fun opening() { runOnUiThread { startActivity(Intent(this@GameActivity, IntroActivity::class.java)) } }
        @JavascriptInterface fun ready() { pageReady = true }
        @JavascriptInterface fun exit() { runOnUiThread { finish() } }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() { if (pageReady) js("R.back()") else super.onBackPressed() }
    override fun onPause() { super.onPause(); runner?.paused = true; music.duck(true); js("window.R && R.paused()"); ringGl?.pause() }
    override fun onResume() { super.onResume(); ringGl?.resume() }
    override fun onDestroy() { runner?.stop(); stopAr(); web.destroy(); music.stopNow(); sounds.release(); super.onDestroy() }
}
