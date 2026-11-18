package com.metavitae.rumble

import android.annotation.SuppressLint
import android.Manifest
import android.content.pm.PackageManager
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import com.google.ar.core.ArCoreApk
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
    @Volatile private var runner: FightRunner? = null
    private var pageReady = false
    private lateinit var root: FrameLayout
    private var ar: ArRing? = null
    private var lite: LiteAr? = null
    private var preview: PreviewView? = null
    private var arWanted = false
    private val askCam = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) startAr() else { Diary.write(this, "AR camera permission refused"); js("R.arState('none','no camera permission')") }
    }

    @SuppressLint("SetJavaScriptEnabled")
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        sounds = Sounds(this)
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
        js("R.ko({w:${r.winner},t:${r.tick},ov:${r.byOverheat},lh:$last,hits:[${a.hitsLanded},${c.hitsLanded}],dmg:[${a.damageDealt},${c.damageDealt}]})")
    }

    // ------------------------------------------------------------------ AR: Google AR (8T) or camera-lite (POCO)
    private fun hasCam() = checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    private fun arCam(v: FloatArray?, p: FloatArray?, preview: Boolean) {
        if (v == null || p == null) { js("R.arCam(null,null,$preview)"); return }
        val sb = StringBuilder(420).append("R.arCam([")
        for (i in 0..15) { if (i > 0) sb.append(','); sb.append("%.5f".format(java.util.Locale.US, v[i])) }
        sb.append("],[")
        for (i in 0..15) { if (i > 0) sb.append(','); sb.append("%.5f".format(java.util.Locale.US, p[i])) }
        js(sb.append("],$preview)").toString())
    }
    private fun startAr() {
        if (!arWanted) return
        if (!hasCam()) { askCam.launch(Manifest.permission.CAMERA); return }
        decideAr(0)
    }
    private fun decideAr(tries: Int) {
        val st = ArRing.status(this)
        if (st.isTransient && tries < 15) { web.postDelayed({ decideAr(tries + 1) }, 200); return }
        web.setBackgroundColor(Color.TRANSPARENT)
        if (st == ArCoreApk.Availability.SUPPORTED_INSTALLED) {
            val a = ArRing(this, { v, p, pre -> arCam(v, p, pre) }, { ok, missed -> js("R.arPlaced($ok,$missed)") })
            root.addView(a.view, 0, FrameLayout.LayoutParams(-1, -1))
            if (a.resume()) { ar = a; Diary.write(this, "AR start: Google AR"); js("R.arState('arcore','')"); return }
            Diary.write(this, "AR: Google AR could not start (${a.failed}), camera-lite instead"); root.removeView(a.view); a.close()
        }
        val l = LiteAr(this, { @Suppress("DEPRECATION") windowManager.defaultDisplay.rotation }, { web.width to web.height }, { v, p, pre -> arCam(v, p, pre) })
        l.onPinned = { ok -> js("R.arPlaced($ok,false)") }
        lite = l
        val pv = PreviewView(this).apply { scaleType = PreviewView.ScaleType.FILL_CENTER; implementationMode = PreviewView.ImplementationMode.COMPATIBLE }
        preview = pv; root.addView(pv, 0, FrameLayout.LayoutParams(-1, -1))
        val f = ProcessCameraProvider.getInstance(this)
        f.addListener({
            runCatching {
                val pro = f.get()
                val pre = Preview.Builder().build().also { it.setSurfaceProvider(pv.surfaceProvider) }
                pro.unbindAll(); pro.bindToLifecycle(this, CameraSelector.DEFAULT_BACK_CAMERA, pre)
            }.onFailure { Diary.write(this, "AR camera could not start: ${it.javaClass.simpleName}"); js("R.arState('none','camera did not start')") }
        }, mainExecutor)
        l.start()
        Diary.write(this, "AR start: camera-lite (Google AR: $st)${if (l.ok) "" else ", NO turning sensor"}")
        js("R.arState('lite','$st')")
    }
    private fun stopAr() {
        arWanted = false
        ar?.let { it.pause(); it.close(); root.removeView(it.view) }; ar = null
        lite?.stop(); lite = null
        preview?.let { runCatching { ProcessCameraProvider.getInstance(this).get().unbindAll() }; root.removeView(it) }; preview = null
        web.setBackgroundColor(Color.parseColor("#0c0f1f"))
    }

    inner class Bridge {
        @JavascriptInterface fun arStart() { runOnUiThread { arWanted = true; if (ar == null && lite == null) startAr() } }
        @JavascriptInterface fun arStop() { runOnUiThread { stopAr() } }
        /** a tap on the screen, in the page's pixels (CSS px x density) */
        @JavascriptInterface fun arTap(x: Float, y: Float) { ar?.tapAt(x, y); lite?.tapAt(x, y) }
        @JavascriptInterface fun arClear() { ar?.clear(); lite?.clear(); js("R.arPlaced(false,false)") }
        /** Start a fight: level 0..2, demo = computer drives the player's robot too. The page calls go() after the bell. */
        @JavascriptInterface fun start(level: Int, demo: Boolean, seed: Double) {
            runner?.stop()
            runner = FightRunner(seed.toLong(), level, demo, { p -> js("R.s($p)") }, { f -> ko(f) })
            Diary.write(this@GameActivity, "FIGHT start: level ${listOf("easy", "normal", "hard").getOrElse(level) { "?" }}${if (demo) " (demo)" else ""}, seed ${seed.toLong()}")
        }
        @JavascriptInterface fun go() { runner?.start() }
        @JavascriptInterface fun stop() { runner?.stop(); runner = null }
        @JavascriptInterface fun pause(p: Boolean) { runner?.paused = p }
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
        @JavascriptInterface fun setSound(on: Boolean) = Prefs.setSound(this@GameActivity, on)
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
    override fun onPause() { super.onPause(); runner?.paused = true; js("window.R && R.paused()"); ar?.pause(); lite?.stop() }
    override fun onResume() { super.onResume(); ar?.resume(); lite?.start() }
    override fun onDestroy() { runner?.stop(); stopAr(); web.destroy(); sounds.release(); super.onDestroy() }
}
