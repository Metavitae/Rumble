package com.metavitae.rumble.gl

import android.app.Activity
import android.graphics.Typeface
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import com.google.ar.core.Anchor
import com.google.ar.core.Config
import com.google.ar.core.Coordinates2d
import com.google.ar.core.HitResult
import com.google.ar.core.Plane
import com.google.ar.core.Pose
import com.google.ar.core.Session
import com.google.ar.core.TrackingState
import com.metavitae.rumble.FightRunner
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.ConcurrentLinkedQueue
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Rumble's ring and robots drawn the Six Suns GP / Marblation way: the camera picture and the 3D in ONE GL picture,
 * so the robots never trail behind the real table. (The menus, bars and words stay on the see-through page on top.)
 *  - AR (phones with Google AR, the 8T): SEARCHING for a surface, then AIM a + in the middle (green on a surface) with
 *    the ring's outline at its real size; Set (or a tap) sets it; two fingers change the size; the ring rises in.
 *    After 8 s without a surface the ring can be set where the + points (SSGP's rule).
 *  - SPACE (phones without it, the POCO): no camera; the ring in Rumble's arena; turning the phone swings the view
 *    around the ring (founder, Nov 18), so the thumbs stay free for fighting.
 * The fight's rules are not here: this only draws what FightRunner says.
 */
class RingGL(private val a: Activity, val ar: Boolean, face: Typeface?, private val say: (String) -> Unit) : GLSurfaceView.Renderer, SensorEventListener {
    enum class Phase { SEARCHING, AIM, PLACED }
    val view: GLSurfaceView = GLSurfaceView(a).apply {
        preserveEGLContextOnPause = true; setEGLContextClientVersion(2); setEGLConfigChooser(8, 8, 8, 8, 16, 0)
        setRenderer(this@RingGL); renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
    }
    @Volatile var phase = if (ar) Phase.SEARCHING else Phase.PLACED
    @Volatile var sizeM = 0.45f                        // the ring's real width in metres (AR)
    @Volatile var setRequest = false
    @Volatile var clearRequest = false
    @Volatile var aimOnSurface = false
    @Volatile var tracking = true
    var failed: String? = null; private set
    private var session: Session? = null
    private var anchor: Anchor? = null
    private var ringYaw = 0f
    private var placedAt = 0f
    private var searchT0 = -1f
    private var instantAllowed = false
    private var aimPose: FloatArray? = null
    private var lastAnchor: FloatArray? = null; private var lastJumpLog = -9f; private var jumps = 0
    private var camFx = 0f; private var camFz = -1f

    // ---- the fight, as FightRunner tells it
    @Volatile var runner: com.metavitae.rumble.Picture? = null
    val events = ConcurrentLinkedQueue<IntArray>()
    @Volatile var ko: IntArray? = null                 // winner, loser, head, from R.ko
    @Volatile var entrance = false
    @Volatile var homeView = false                     // the arena with no fight (between fights)
    /** First person (founder, Nov 19: the lessons must be seen from your robot's eyes): the camera sits in your
     *  robot's head looking at the other robot, in Rumble's arena (no camera picture), on both phones. */
    @Volatile var firstPerson = false
    /** watching (the audience's picture for a TV): the view circles the ring slowly by itself */
    @Volatile var autoOrbit = false
    /** two phones, the joining phone (founder, Nov 19): the ring sets itself on the first surface it finds */
    @Volatile var autoSet = false
    private var fpOn = false
    private val fpEye = FloatArray(3); private val fpLook = FloatArray(3); private var fpFresh = true

    // ---- what is drawn
    private val ring = Ring(face)
    private val flagTex = arrayOf(Tex(Flags.bitmap("MX")), Tex(Flags.bitmap("CA")))
    private val looks = arrayOf(Looks(0xD7262E, flagTex[0]), Looks(0x2456C8, flagTex[1]))
    private val bots = arrayOf(Robot(0, -.62f, 1, 0, looks[0]), Robot(1, .62f, -1, 1, looks[1]))
    private val sparks = ArrayList<FloatArray>()       // x y z vx vy vz life r g b
    private val shadowMat = Mat(0f, 0f, 0f, 0f, 1f, alpha = .38f)
    /** loose pieces on the mat: bolts from blows, and the robots' own parts once damage knocks them off */
    private class Piece(val mesh: Mesh, val mat: Mat, val rot: FloatArray, var x: Float, var y: Float, var z: Float, var vx: Float, var vy: Float, var vz: Float,
                        val ax: Float, val ay: Float, val az: Float, var spin: Float) { var ang = 0f; var rest = false }
    private val pieces = ArrayList<Piece>()
    private val puffs = ArrayList<FloatArray>()        // x y z age life size kind(0 smoke, 1 flash)
    private val recoil = FloatArray(2)
    private val boltMat = Mat.rgb(0xD8DDE4, 1f, .2f); private val nutMat = Mat.rgb(0x2A2E38, .75f, .38f)
    // the steadied view (founder: taps shake the phone, the picture must not shake with it)
    private var smooth: Pose? = null
    private val raw = FloatArray(16); private val sm16 = FloatArray(16); private val delta = FloatArray(16); private val camQuad = FloatArray(16)
    private val camBuf: FloatBuffer = ByteBuffer.allocateDirect(16 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
    private val ZOOM = 1.08f

    private var w = 1; private var h = 1
    private var tex = 0
    @Volatile private var geoSet = false
    private val quad: FloatBuffer = buf(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f))
    private val uv: FloatBuffer = buf(FloatArray(8))
    private val viewM = FloatArray(16); private val proj = FloatArray(16); private val vp = FloatArray(16)
    private val base = FloatArray(16); private val mvp = FloatArray(16); private val mm = FloatArray(16); private val tmp = FloatArray(16)
    private val eye = FloatArray(3)
    private var t0 = System.nanoTime(); private var last = System.nanoTime(); private var lastDraw = 0L
    private var t = 0f
    private var lastDt = 1 / 30f
    private var fwT = 0f
    // founder, Nov 19: "not the hits on the actions" (a straight arm stopped ~20 cm short) and "the geometry of the robots
    // sometimes blends into each other": they rest a little further apart and the puncher steps in on every punch
    private val lunge = FloatArray(2); private val lungeT = FloatArray(2)
    private fun setLunge(i: Int, st: Int, el: Float, heavy: Boolean) {
        lungeT[i] = when (st) { 1 -> if (heavy) -.04f else .27f; 2 -> if (el < .14f) (if (heavy) .34f else .27f) else 0f; else -> 0f } }
    private fun restGap(i: Int) = .68f + (if (bots[i].model / 2 == 1) .05f else 0f)
    private val prevSt = arrayOf(IntArray(10) { -1 }, IntArray(10) { -1 }); private val startTick = IntArray(2)
    private var fallStarted = false
    var onLanded: (() -> Unit)? = null

    // ---- the knockout film (founder, Nov 19: "the replay of the KOs... all of them should have it", "a brief celebration
    //      for the winner", "at the end of the match a bigger celebration"): the fall live, then a REPLAY of the last
    //      seconds in slow motion with three zoom-ins on the last blow, the fall again slower, then the winner celebrates.
    private class Hist(val tick: Int, val snap: IntArray)
    private val hist = ArrayDeque<Hist>(); private val histEv = ArrayList<IntArray>()
    private enum class Film { NONE, FALL, REPLAY, SLOWFALL, CELEBRATE }
    private var film = Film.NONE; private var filmT = 0f; private var replayTick = 0f; private var replayFrom = 0; private var koTick = 0; private var replayEv = 0
    private var filmSent = ""
    /** the match is won with this knockout: the bigger celebration (the page says so at the knockout) */
    @Volatile var bigWin = false
    /** "replay", "celebrate", "done" for the page */
    var onFilm: ((String) -> Unit)? = null
    /** the knockout blow hit the head (false = the body) */
    private var koHead = true
    private val filmCam get() = film == Film.REPLAY || film == Film.SLOWFALL || film == Film.CELEBRATE
    private val botCountry = arrayOf("MX", "CA")
    private class Bit(var x: Float, var y: Float, var z: Float, var vx: Float, var vy: Float, var vz: Float, var life: Float, val r: Float, val g: Float, val b: Float, var spin: Float)
    private val confetti = ArrayList<Bit>()
    private var confT = 0f; private var fireT = 0f
    private val filmEye = FloatArray(3); private val filmLook = FloatArray(3); private var filmFresh = true

    // ---- space view: the phone's turning swings the view
    private val sm = a.getSystemService(SensorManager::class.java)
    private var yaw0 = Float.NaN; @Volatile private var phoneYaw = 0f; @Volatile private var phonePitch = 0f
    private val rot = FloatArray(9); private val ori = FloatArray(3)

    fun looks(i: Int, model: Int, paint: Int, country: String) = view.queueEvent {
        botCountry[i] = country; bots[i].changeModel(model); looks[i].paint(paint); Flags.draw(country, flagTex[i].bmp); flagTex[i].dirty = true; ring.pads[i].r = looks[i].enamel.r; ring.pads[i].g = looks[i].enamel.g; ring.pads[i].b = looks[i].enamel.b }
    fun resetFight() = view.queueEvent { for (b in bots) b.reset(); pieces.clear(); puffs.clear(); recoil.fill(0f); fallStarted = false; ko = null; events.clear(); prevSt.forEach { it.fill(-1) }
        film = Film.NONE; hist.clear(); histEv.clear(); confetti.clear(); bigWin = false; filmSent = ""; filmFresh = true }
    fun startEntrance() = view.queueEvent { for (b in bots) { b.reset(); b.base = "crouch"; b.cur = Poses.all.getValue("crouch").copy(); b.k = 5f; b.bobAmp = .25f; b.eye = 0f; b.eyeTarget = 0f }
        Thread { Thread.sleep(300); view.queueEvent { bots[0].base = bots[0].heroPose(); bots[0].eyeTarget = 1f }; Thread.sleep(700); view.queueEvent { bots[1].base = bots[1].heroPose(); bots[1].eyeTarget = 1f }
            Thread.sleep(1300); view.queueEvent { for (b in bots) { b.base = "guard"; b.k = 12f; b.bobAmp = 1f } } }.start() }
    fun winPose(winner: Int) = view.queueEvent { val b = bots[winner]; b.base = b.victoryPose(); b.drive = null; b.k = 8f; b.bobAmp = 2.2f }

    fun resume(): Boolean {
        if (ar) {
            if (session == null) {
                try { session = Session(a).also { s -> val c = Config(s); c.focusMode = Config.FocusMode.AUTO; c.planeFindingMode = Config.PlaneFindingMode.HORIZONTAL
                    c.updateMode = Config.UpdateMode.LATEST_CAMERA_IMAGE; c.lightEstimationMode = Config.LightEstimationMode.DISABLED; c.instantPlacementMode = Config.InstantPlacementMode.LOCAL_Y_UP; s.configure(c) } }
                catch (e: Exception) { failed = e.javaClass.simpleName; return false }
                geoSet = false
            }
            try { session?.resume() } catch (e: Exception) { failed = e.javaClass.simpleName; return false }
        } else { sm.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)?.let { sm.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME) } }
        view.onResume(); return true
    }
    fun pause() { view.onPause(); session?.pause(); sm.unregisterListener(this) }
    fun close() { session?.close(); session = null }

    override fun onAccuracyChanged(s: Sensor?, acc: Int) {}
    override fun onSensorChanged(e: SensorEvent) {
        SensorManager.getRotationMatrixFromVector(rot, e.values); SensorManager.getOrientation(rot, ori)
        if (yaw0.isNaN()) yaw0 = ori[0]
        var d = ori[0] - yaw0; while (d > PI) d -= (2 * PI).toFloat(); while (d < -PI) d += (2 * PI).toFloat()
        phoneYaw = d; phonePitch = ori[2]
    }

    override fun onSurfaceCreated(g: GL10?, c: EGLConfig?) {
        GLES20.glClearColor(.047f, .059f, .12f, 1f)
        val t = IntArray(1); GLES20.glGenTextures(1, t, 0); tex = t[0]
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, tex)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        Shade.init(); M.lostAll(); ring.mat.tex?.lost(); flagTex.forEach { it.lost() }
    }
    override fun onSurfaceChanged(g: GL10?, width: Int, height: Int) { w = width; h = height; GLES20.glViewport(0, 0, w, h); geoSet = false }

    override fun onDrawFrame(g: GL10?) {
        // Heat (SSGP): the camera gives 30 pictures a second, so the AR picture is drawn 30 times a second
        if (ar) { val since = System.nanoTime() - lastDraw; if (since in 0 until 31_000_000L) try { Thread.sleep((31_000_000L - since) / 1_000_000L) } catch (_: InterruptedException) {} }
        lastDraw = System.nanoTime()
        val now = System.nanoTime(); val dt = ((now - last) / 1e9f).coerceIn(0f, .05f); last = now; t = (now - t0) / 1e9f; lastDt = dt
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
        fpOn = firstPerson && phase == Phase.PLACED
        bots[0].head.visible = !fpOn
        if (filmCam) { tracking = true; filmCamera(dt) }
        else if (fpOn) { tracking = true; fpCamera(dt) }
        else { fpFresh = true
            if (ar) { if (!arFrame()) { lostRoom(true); tracking = false; return }; lostRoom(false); tracking = true }
            else spaceCamera()
            if (phase != Phase.PLACED) { drawAim(); return } }
        val inAr = ar && !fpOn && !filmCam

        // the ring's place in the world: AR = the anchor, turned to face you, at its real size; space = the middle
        val s = if (inAr) sizeM / ring.RING else 1f
        val rise = if (inAr) ((t - placedAt) / 1.2f).coerceIn(0f, 1f) else 1f
        Matrix.setIdentityM(base, 0)
        if (inAr) { val p = anchor!!.pose; glideRing(p.tx(), p.ty(), p.tz()); Matrix.translateM(base, 0, ringX, ringY, ringZ); Matrix.rotateM(base, 0, ringYaw, 0f, 1f, 0f) }
        Matrix.scaleM(base, 0, s, s * (.2f + .8f * ease(rise)), s); Matrix.translateM(base, 0, 0f, .3f, 0f)
        if (!inAr) drawArena()
        stepFight(dt)
        // what pushes the ropes: heads, bodies, hips and fists
        ring.spheres.clear(); val o = FloatArray(3)
        for (b in bots) { b.head.pos(o); ring.spheres.add(floatArrayOf(o[0], o[1] + .13f, o[2], .2f)); ring.spheres.add(floatArrayOf(o[0], o[1] - .3f, o[2], .33f))
            b.hips.pos(o); ring.spheres.add(floatArrayOf(o[0], o[1], o[2], .26f)); b.fiL.pos(o); ring.spheres.add(floatArrayOf(o[0], o[1], o[2], .11f)); b.fiR.pos(o); ring.spheres.add(floatArrayOf(o[0], o[1], o[2], .11f)) }
        ring.step(dt)
        if (inAr) insideCheck() else { ghost[0] = false; ghost[1] = false }
        stepConfetti(dt)
        stepSparks(dt)
        drawScene()
    }

    // ------------------------------------------------------------------ AR frame (copied from SSGP's arFrame, Rumble's words)
    private fun arFrame(): Boolean {
        val s = session ?: return false
        try {
            if (!geoSet) { @Suppress("DEPRECATION") s.setDisplayGeometry(a.windowManager.defaultDisplay.rotation, w, h); geoSet = true }
            s.setCameraTextureName(tex)
            val frame = s.update()
            if (frame.hasDisplayGeometryChanged()) { quad.position(0); uv.position(0); frame.transformCoordinates2d(Coordinates2d.OPENGL_NORMALIZED_DEVICE_COORDINATES, quad, Coordinates2d.TEXTURE_NORMALIZED, uv) }
            val cam = frame.camera
            if (cam.trackingState != TrackingState.TRACKING) { if (frame.timestamp != 0L) drawCamera(); return false }
            // the steadied camera: it follows the phone smoothly, not every little shake from the thumbs
            val pa = cam.displayOrientedPose
            val fighting = runner?.snap != null && ko == null
            val sp = smooth
            smooth = if (sp == null) pa else {
                val tau = if (fighting) .30f else .10f
                var k = 1 - exp(-lastDt / tau)
                val d = (pa.tx() - sp.tx()) * (pa.tx() - sp.tx()) + (pa.ty() - sp.ty()) * (pa.ty() - sp.ty()) + (pa.tz() - sp.tz()) * (pa.tz() - sp.tz())
                val qa = pa.rotationQuaternion; val qs = sp.rotationQuaternion
                val dot = kotlin.math.abs(qa[0] * qs[0] + qa[1] * qs[1] + qa[2] * qs[2] + qa[3] * qs[3])
                if (fighting && d < 0.004f * 0.004f && dot > 0.99995f) k *= .25f      // tiny shakes: hold still
                // founder 12-01 "the ring moves": the camera picture can't lag, so the 3D view must not lag the phone's
                // real position either (that made the ring slide while the phone moved). Only the TURN is steadied
                // (the picture is turned with it); the position is the phone's own.
                val r = Pose.makeInterpolated(sp, pa, k)
                Pose(floatArrayOf(pa.tx(), pa.ty(), pa.tz()), r.rotationQuaternion)
            }
            val ss = smooth!!
            ss.inverse().toMatrix(viewM, 0)
            cam.getProjectionMatrix(proj, 0, 0.03f, 100f)
            // the picture: its corners as seen from the steadied camera (a turn only), a little zoomed so no edge shows
            pa.toMatrix(raw, 0); ss.toMatrix(sm16, 0); raw[12] = 0f; raw[13] = 0f; raw[14] = 0f; sm16[12] = 0f; sm16[13] = 0f; sm16[14] = 0f
            val smT = FloatArray(16); Matrix.transposeM(smT, 0, sm16, 0); Matrix.multiplyMM(delta, 0, smT, 0, raw, 0)
            val pz = proj.copyOf(); pz[0] *= ZOOM; pz[5] *= ZOOM
            val cx = floatArrayOf(-1f, 1f, -1f, 1f); val cy = floatArrayOf(-1f, -1f, 1f, 1f); val dv = FloatArray(4); val r1 = FloatArray(4); val r2 = FloatArray(4)
            for (i in 0..3) { dv[0] = (cx[i] + proj[8]) / proj[0]; dv[1] = (cy[i] + proj[9]) / proj[5]; dv[2] = -1f; dv[3] = 0f
                Matrix.multiplyMV(r1, 0, delta, 0, dv, 0); r1[3] = 1f; Matrix.multiplyMV(r2, 0, pz, 0, r1, 0); for (k in 0..3) camQuad[i * 4 + k] = r2[k] }
            if (frame.timestamp != 0L) drawCameraSteady()
            System.arraycopy(pz, 0, proj, 0, 16)
            if (clearRequest) { clearRequest = false; anchor?.detach(); anchor = null; phase = Phase.SEARCHING; searchT0 = t; instantAllowed = false }
            pa.zAxis.let { z -> val l = sqrt(z[0] * z[0] + z[2] * z[2]); if (l > .1f) { camFx = -z[0] / l; camFz = -z[2] / l } }
            eye[0] = ss.tx(); eye[1] = ss.ty(); eye[2] = ss.tz()
            Matrix.multiplyMM(vp, 0, proj, 0, viewM, 0)
            if (phase == Phase.SEARCHING) {
                if (searchT0 < 0) searchT0 = t
                val found = s.getAllTrackables(Plane::class.java).any { it.trackingState == TrackingState.TRACKING && it.type == Plane.Type.HORIZONTAL_UPWARD_FACING }
                // founder, Nov 19: "sometimes it moves from where it was set" -> no more guessed (instant) placement after 8 s:
                // a guessed spot is corrected later by Google AR and the ring jumps. The ring is set on a found surface only.
                if (found) phase = Phase.AIM
            }
            if (phase == Phase.AIM) {
                val cx = w / 2f; val cy = h / 2f
                var hr: HitResult? = frame.hitTest(cx, cy).firstOrNull { r -> val tr = r.trackable; tr is Plane && tr.isPoseInPolygon(r.hitPose) && tr.type == Plane.Type.HORIZONTAL_UPWARD_FACING }
                aimOnSurface = hr != null
                if (hr == null && instantAllowed) hr = frame.hitTestInstantPlacement(cx, cy, .7f).firstOrNull()
                aimPose = hr?.hitPose?.let { floatArrayOf(it.tx(), it.ty(), it.tz()) }
                if (autoSet && hr != null && (aimOnSurface || instantAllowed)) { setRequest = true; autoSet = false }
                if (setRequest) { setRequest = false
                    if (hr != null) { anchor?.detach(); anchor = hr.createAnchor(); ringYaw = yawFacingYou(); placedAt = t; phase = Phase.PLACED
                        lastAnchor = null; diary("AR ring set on ${if (hr.trackable is Plane) "a found surface" else "a guessed spot"}, ${"%.2f".format(java.util.Locale.US, sizeM)} m") }
                    else say("The + is not on a surface yet. Aim at the table and move slowly.") }
            } else setRequest = false
            val an = anchor
            if (phase == Phase.PLACED && an != null && an.trackingState == TrackingState.TRACKING) {
                val q = an.pose; val la = lastAnchor
                if (la != null) { val d = sqrt((q.tx() - la[0]) * (q.tx() - la[0]) + (q.ty() - la[1]) * (q.ty() - la[1]) + (q.tz() - la[2]) * (q.tz() - la[2]))
                    if (d > .02f && t - lastJumpLog > 1f) { lastJumpLog = t; jumps++
                        diary("AR ring moved ${"%.0f".format(java.util.Locale.US, d * 100)} cm by itself (jump $jumps; camera ${cam.trackingFailureReason.name.lowercase()})") } }
                lastAnchor = floatArrayOf(q.tx(), q.ty(), q.tz())
            }
            if (phase == Phase.PLACED && (an == null || an.trackingState != TrackingState.TRACKING)) return false
            return true
        } catch (e: Throwable) { return false }
    }
    /** founder 12-01: Google AR corrects its anchor now and then (2-24 cm in the diary); the ring glides there over
     *  about half a second instead of jumping, and millimetre wobbles are smoothed away (ARBuild / PONGAR steady()) */
    private var ringX = 0f; private var ringY = 0f; private var ringZ = 0f; private var ringOk = false
    private fun glideRing(x: Float, y: Float, z: Float) {
        val dx = x - ringX; val dy = y - ringY; val dz = z - ringZ
        if (!ringOk || placedAt > ringSetT) { ringX = x; ringY = y; ringZ = z; ringOk = true; ringSetT = placedAt; return }
        val d = sqrt(dx * dx + dy * dy + dz * dz)
        val k = if (d > .015f) 1 - exp(-lastDt / .22f) else .18f
        ringX += dx * k; ringY += dy * k; ringZ += dz * k
    }
    private var ringSetT = -1f
    /** the ring's robots stand across your view (x across), its z toward you (the same as on the screen) */
    private fun yawFacingYou(): Float = Math.toDegrees(atan2(-camFx.toDouble(), -camFz.toDouble())).toFloat()

    private fun spaceCamera() {
        val r = 5.6f; val yaw = phoneYaw * 1.4f + (if (autoOrbit) t * .09f else 0f); val pitch = (.38f + (phonePitch.coerceIn(-.6f, .6f)) * .5f).coerceIn(.12f, .95f)
        eye[0] = sin(yaw) * cos(pitch) * r; eye[1] = 1.1f + sin(pitch) * r; eye[2] = cos(yaw) * cos(pitch) * r
        Matrix.setLookAtM(viewM, 0, eye[0], eye[1], eye[2], 0f, 1.1f, 0f, 0f, 1f, 0f)
        Matrix.perspectiveM(proj, 0, 36f, w / h.toFloat().coerceAtLeast(1f), .05f, 80f)
        Matrix.multiplyMM(vp, 0, proj, 0, viewM, 0)
    }

    // ---- the phone inside a robot (founder, Nov 19: "I got stuck within my robot's geometry and could never see the ring again")
    private val ghost = BooleanArray(2)
    private var insideSince = -1f; private var lastSay = -10f; private var wasInside = -1
    private var lostSince = -1f; private var lostLogged = false
    private var uAlphaNow = 1f
    private fun diary(line: String) { val c = a; Thread { com.metavitae.rumble.Diary.write(c, line) }.start() }
    /** in AR the phone is the camera: when it walks into a robot, that robot turns see-through and a "step back" shows */
    private fun insideCheck() {
        val inv = FloatArray(16); Matrix.invertM(inv, 0, base, 0)
        val e = floatArrayOf(eye[0], eye[1], eye[2], 1f); val l = FloatArray(4); Matrix.multiplyMV(l, 0, inv, 0, e, 0)
        var inside = -1
        for (i in 0..1) { val b = bots[i]; val o = FloatArray(3); var near = false
            b.head.pos(o); if (d2(l, o[0], o[1] + .13f, o[2]) < .34f * .34f || d2(l, o[0], o[1] - .3f, o[2]) < .5f * .5f) near = true
            b.hips.pos(o); if (d2(l, o[0], o[1], o[2]) < .42f * .42f) near = true
            ghost[i] = near; if (near && inside < 0) inside = i }
        if (inside >= 0) {
            if (insideSince < 0) insideSince = t
            if (wasInside != inside) { wasInside = inside; diary("VIEW the phone went inside ${if (inside == 0) "your" else "the computer's"} robot (ring ${"%.1f".format(java.util.Locale.US, sizeM)} m)") }
            if (t - lastSay > 4f) { lastSay = t; say("You are inside a robot: step back to see the ring.") }
        } else if (wasInside >= 0) { diary("VIEW the phone came out of the robot after ${"%.1f".format(java.util.Locale.US, t - insideSince)} s"); wasInside = -1; insideSince = -1f }
    }
    private fun d2(l: FloatArray, x: Float, y: Float, z: Float): Float { val dx = l[0] - x; val dy = l[1] - y; val dz = l[2] - z; return dx * dx + dy * dy + dz * dz }
    /** Google AR losing the room (the picture stops while the fight goes on): written in the diary after 1 s */
    private fun lostRoom(lost: Boolean) {
        if (phase != Phase.PLACED) { lostSince = -1f; return }
        if (lost) { if (lostSince < 0) lostSince = t
            if (!lostLogged && t - lostSince > 1f) { lostLogged = true; diary("VIEW Google AR lost the room (fight goes on)"); say("The camera lost the room: point it at the ring and move slowly.") } }
        else { if (lostLogged) diary("VIEW Google AR found the room again after ${"%.1f".format(java.util.Locale.US, t - lostSince)} s"); lostLogged = false; lostSince = -1f }
    }

    /** your robot's eyes: a little behind and above its head (so your own fists show), looking at the other's head */
    private fun fpCamera(dt: Float) {
        val o = FloatArray(3); val q = FloatArray(3); bots[0].head.pos(o); bots[1].head.pos(q)
        var fx = q[0] - o[0]; var fz = q[2] - o[2]; val l = sqrt(fx * fx + fz * fz).coerceAtLeast(.01f); fx /= l; fz /= l
        val ex = o[0] - fx * .32f; val ey = o[1] + .3f + .16f; val ez = o[2] - fz * .32f      // +.3 = the ring's lift in base
        val k = if (fpFresh) 1f else 1 - exp(-dt / .14f); if (o[0] != 0f || o[1] != 0f) fpFresh = false   // snap until the robots have been placed once
        fpEye[0] += (ex - fpEye[0]) * k; fpEye[1] += (ey - fpEye[1]) * k; fpEye[2] += (ez - fpEye[2]) * k
        fpLook[0] += (q[0] - fpLook[0]) * k; fpLook[1] += (q[1] + .3f - .05f - fpLook[1]) * k; fpLook[2] += (q[2] - fpLook[2]) * k
        eye[0] = fpEye[0]; eye[1] = fpEye[1]; eye[2] = fpEye[2]
        Matrix.setLookAtM(viewM, 0, eye[0], eye[1], eye[2], fpLook[0], fpLook[1], fpLook[2], 0f, 1f, 0f)
        Matrix.perspectiveM(proj, 0, 52f, w / h.toFloat().coerceAtLeast(1f), .05f, 80f)
        Matrix.multiplyMM(vp, 0, proj, 0, viewM, 0)
    }

    // ------------------------------------------------------------------ the fight, drawn
    private fun stepFight(dt: Float) {
        val run = runner
        val snap = run?.snap
        if (snap != null && ko == null) {
            val tick = snap[0] + min(6f, (System.nanoTime() - run.snapNs) / 1e9f * 60f)
            fwT = tick / 60f
            if (hist.isEmpty() || hist.last().tick != snap[0]) { hist.addLast(Hist(snap[0], snap.copyOf())); while (hist.size > 220) hist.removeFirst() }
            for (i in 0..1) { val o = 2 + i * 10; val st = snap[o + 2]
                if (prevSt[i][2] != st || (st == 1 && prevSt[i][6] != snap[o + 6])) startTick[i] = snap[0] - snap[o + 3]
                for (k in 0 until 10) prevSt[i][k] = snap[o + k]
                // the computer's TELL (robot 1): it pulls the fist back before every punch, and that fist glows
                val tl = if (i == 1 && snap.size >= 25 && snap[23] > 0 && snap[22] > 0) 1f - snap[22] / snap[23].toFloat() else 0f
                bots[i].driveFrom(st, max(0f, (tick - startTick[i]) / 60f), snap[o + 4], snap[o + 5] == 1, snap[o + 6] == 1, snap[o + 7], snap[o + 8], tl, if (i == 1 && snap.size >= 25) snap[24] else 0)
                setLunge(i, st, max(0f, (tick - startTick[i]) / 60f), snap[o + 6] == 1)
                if (tl > 0f) tellGlow(bots[i], snap[24], tl)
                // pieces come off at 75%, 50% and 25% health (looks only)
                val hp = snap[o]; val want = when { hp <= 250 -> 3; hp <= 500 -> 2; hp <= 750 -> 1; else -> 0 }
                while (bots[i].lostStage < want) { bots[i].lostStage++; breakOff(bots[i], bots[i].lostStage) } }
        } else if (!entrance) fwT += dt
        while (true) { val e = events.poll() ?: break; if (film == Film.NONE) { histEv.add(e.copyOf()); if (histEv.size > 80) histEv.removeAt(0) }; onEvent(e) }
        val k = ko
        if (k != null && !fallStarted) { fallStarted = true; bots[k[0]].drive = null
            koTick = hist.lastOrNull()?.tick ?: 0; film = Film.FALL; filmT = 0f
            bots[k[1]].startRag(1.6f) { val p = FloatArray(3); bots[k[1]].hips.pos(p); burst(p, 30, false); ring.kick(.03f); onLanded?.invoke() } }
        if (k != null) stepFilm(dt, k)
        if (film != Film.REPLAY) footwork(fwT, frozen = k != null)
        for (i in 0..1) recoil[i] *= exp(-5 * dt)
        for ((i, b) in bots.withIndex()) b.update(if (film == Film.SLOWFALL && k != null && i == k[1]) dt * .33f else dt, t)
        stepPieces(dt)
    }
    private var glowT = 0f
    /** a small hot flash on the telling fist, faster and bigger as the punch comes (orange = haymaker, white = jab) */
    private fun tellGlow(b: Robot, code: Int, p: Float) {
        glowT -= lastDt; if (glowT > 0f) return; glowT = .09f - .05f * p
        val heavy = (code and 4) != 0; val h1 = (code and 1) == 1
        val f = FloatArray(3); (if (h1) b.fiR else b.fiL).pos(f)   // the punching fist: hand 1 = right, for jabs and haymakers alike (12-01 fix)
        puffs.add(floatArrayOf(f[0], f[1], f[2], 0f, .16f, (if (heavy) .34f else .22f) * (.6f + .6f * p), if (heavy) 1f else 2f))
    }
    private fun filmSay(s: String) { if (filmSent.contains("|$s")) return; filmSent += "|$s"; onFilm?.invoke(s) }
    private fun stepFilm(dt: Float, k: IntArray) {
        filmT += dt
        when (film) {
            Film.FALL -> if (filmT > 2.4f) {
                val first = hist.firstOrNull()?.tick ?: koTick
                if (koTick - first < 20) { film = Film.SLOWFALL; filmT = 2.5f; return }      // nothing to replay: straight to the winner
                replayFrom = max(first, koTick - 110); replayTick = replayFrom.toFloat()
                replayEv = histEv.indexOfFirst { it[0] >= replayFrom }.let { if (it < 0) histEv.size else it }
                koHead = histEv.lastOrNull { it[0] <= koTick + 1 && (it[1] == 0 || it[1] == 3 || it[1] == 4) }?.let { it[5] == 1 } ?: true
                for (b in bots) b.unrag(); prevSt.forEach { it.fill(-1) }; recoil.fill(0f)
                film = Film.REPLAY; filmT = 0f; filmFresh = true; filmSay("replay") }
            Film.REPLAY -> {
                replayTick += dt * 60f * .42f
                val h = hist.lastOrNull { it.tick <= min(replayTick, koTick.toFloat()) } ?: hist.first()
                val s = h.snap
                for (i in 0..1) { val o = 2 + i * 10; val st = s[o + 2]
                    if (prevSt[i][2] != st || (st == 1 && prevSt[i][6] != s[o + 6])) startTick[i] = s[0] - s[o + 3]
                    for (q in 0 until 10) prevSt[i][q] = s[o + q]
                    bots[i].driveFrom(st, max(0f, (replayTick - startTick[i]) / 60f), s[o + 4], s[o + 5] == 1, s[o + 6] == 1, s[o + 7], s[o + 8])
                    setLunge(i, st, max(0f, (replayTick - startTick[i]) / 60f), s[o + 6] == 1) }
                while (replayEv < histEv.size && histEv[replayEv][0] <= replayTick) { val e = histEv[replayEv]; onEvent(e); replayEv++
                    if (e[0] >= koTick - 1 && (e[1] == 0 || e[1] == 3 || e[1] == 4)) { val p = FloatArray(3); if (e[5] == 1) bots[k[1]].headFront(p) else { bots[k[1]].chestFront(p); p[1] += .05f }; burst(p, 90, true); puffs.add(floatArrayOf(p[0], p[1], p[2], 0f, .3f, 1.3f, 1f)); ring.kick(.02f) } }
                footwork(replayTick / 60f, frozen = false)
                if (replayTick >= koTick + 14) { bots[k[0]].drive = null
                    bots[k[1]].startRag(1.6f) { val p = FloatArray(3); bots[k[1]].hips.pos(p); burst(p, 30, false); ring.kick(.03f) }
                    film = Film.SLOWFALL; filmT = 0f }
            }
            Film.SLOWFALL -> if (filmT > 3.4f) { film = Film.CELEBRATE; filmT = 0f; confT = if (bigWin) 4.5f else 1.4f; fireT = if (bigWin) 3.6f else 0f
                val w = bots[k[0]]; w.unrag(); w.base = w.victoryPose(); w.k = 8f; w.bobAmp = if (w.model / 2 == 2) 3.2f else 2.4f; filmFresh = true; filmSay("celebrate") }
            Film.CELEBRATE -> {
                val w = bots[k[0]]
                if (confT > 0f) { confT -= dt; repeat(if (bigWin) 6 else 3) { spawnConfetti(k[0]) } }
                if (fireT > 0f) { fireT -= dt; if ((fireT * 3f).toInt() != ((fireT + dt) * 3f).toInt()) {
                    val p = floatArrayOf((rnd() - .5f) * 3f, 2.6f + rnd() * .8f, (rnd() - .5f) * 2f); burst(p, 70, true); puffs.add(floatArrayOf(p[0], p[1], p[2], 0f, .3f, 1.2f, 1f)) } }
                w.bobAmp = (if (w.model / 2 == 2) 3.0f else 2.2f) + (if (bigWin) sin(t * 7f) else 0f)
                if (filmT > (if (bigWin) 5.0f else 2.4f)) filmSay("done")
            }
            else -> {}
        }
    }
    private fun spawnConfetti(winner: Int) {
        val cols = when (botCountry[winner]) { "MX" -> intArrayOf(0x006847, 0xF4F4F4, 0xCE1126); "CA" -> intArrayOf(0xD52B1E, 0xF4F4F4); else -> intArrayOf(0xB22234, 0xF4F4F4, 0x3C3B6E) }
        val c = if (rnd() < .15f) 0xF3B630 else cols[(rnd() * cols.size).toInt().coerceAtMost(cols.size - 1)]
        val o = FloatArray(3); bots[winner].head.pos(o)
        confetti.add(Bit(o[0] + (rnd() - .5f) * 3f, 2.8f + rnd() * 1.2f, o[2] + (rnd() - .5f) * 3f, (rnd() - .5f) * .6f, -.2f - rnd() * .4f, (rnd() - .5f) * .6f, 3.5f, ((c shr 16) and 255) / 255f, ((c shr 8) and 255) / 255f, (c and 255) / 255f, rnd() * 6f))
        if (confetti.size > 360) confetti.removeAt(0)
    }
    private fun stepConfetti(dt: Float) { val it = confetti.iterator(); while (it.hasNext()) { val b = it.next(); b.life -= dt; if (b.life <= 0f || b.y < 0f) { it.remove(); continue }
        b.vy = max(b.vy - .9f * dt, -.9f); b.x += (b.vx + sin(t * 3f + b.spin) * .25f) * dt; b.y += b.vy * dt; b.z += b.vz * dt; b.spin += dt * 5f } }
    private fun drawConfetti() {
        if (confetti.isEmpty()) return
        GLES20.glDisable(GLES20.GL_CULL_FACE); GLES20.glDisable(GLES20.GL_BLEND); GLES20.glUseProgram(Shade.flat)
        val pl = M.pl(1f, 1f); val aP = Shade.a(Shade.flat, "aP"); val aT = Shade.a(Shade.flat, "aT")
        GLES20.glUniform1f(Shade.u(Shade.flat, "uSoft"), 0f)
        for (b in confetti) { Matrix.setIdentityM(tmp, 0); Matrix.translateM(tmp, 0, b.x, b.y, b.z); Matrix.rotateM(tmp, 0, b.spin * 57f, .3f, 1f, .2f); Matrix.scaleM(tmp, 0, .07f, .045f, 1f)
            Matrix.multiplyMM(mm, 0, base, 0, tmp, 0); Matrix.multiplyMM(mvp, 0, vp, 0, mm, 0)
            GLES20.glUniformMatrix4fv(Shade.u(Shade.flat, "uMVP"), 1, false, mvp, 0); GLES20.glUniform4f(Shade.u(Shade.flat, "uC"), b.r, b.g, b.b, 1f)
            pl.bind(aP, -1, aT); GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, pl.count); off(aP, -1, aT) }
    }
    /** the film's own camera (the arena around the ring, like first person): close on the last blow, then on the winner */
    private fun filmCamera(dt: Float) {
        val k = ko ?: return
        val w = bots[k[0]]; val l = bots[k[1]]
        val tgt = FloatArray(3); val o = FloatArray(3)
        var dist: Float; var ang: Float; var up: Float
        if (film == Film.CELEBRATE) { w.head.pos(tgt); tgt[1] -= .35f; dist = if (bigWin) 3.1f else 2.5f; ang = t * (if (bigWin) .45f else .3f); up = .25f }
        else { l.head.pos(tgt); w.head.pos(o)
            val p = if (film == Film.REPLAY) ((replayTick - replayFrom) / (koTick - replayFrom).toFloat().coerceAtLeast(1f)).coerceIn(0f, 1f) else 1f
            // three zoom-ins on the way to the knockout blow (cuts, like a TV replay), wider again for the slow fall
            dist = if (film == Film.SLOWFALL) 2.8f else when { p < .5f -> 3.4f; p < .72f -> 2.6f; p < .88f -> 2.0f; else -> 1.6f }
            if (film == Film.REPLAY) { if (!koHead) tgt[1] -= .37f; tgt[0] = tgt[0] * .6f + o[0] * .4f; tgt[2] = tgt[2] * .6f + o[2] * .4f }   // the blow: where it lands (head or body, founder 12-01)
            val ax = o[0] - tgt[0]; val az = o[2] - tgt[2]; ang = atan2(ax, az) + 1.35f + (if (film == Film.SLOWFALL) filmT * .18f else 0f); up = .3f
            if (film == Film.SLOWFALL) { l.hips.pos(tgt) } }
        val ex = tgt[0] + sin(ang) * dist; val ey = tgt[1] + .3f + up * dist + .15f; val ez = tgt[2] + cos(ang) * dist
        val cut = film == Film.REPLAY
        val kk = if (filmFresh || cut) 1f else 1 - exp(-dt / .25f); filmFresh = false
        filmEye[0] += (ex - filmEye[0]) * kk; filmEye[1] += (ey - filmEye[1]) * kk; filmEye[2] += (ez - filmEye[2]) * kk
        filmLook[0] += (tgt[0] - filmLook[0]) * kk; filmLook[1] += (tgt[1] + .3f - filmLook[1]) * kk; filmLook[2] += (tgt[2] - filmLook[2]) * kk
        eye[0] = filmEye[0]; eye[1] = filmEye[1]; eye[2] = filmEye[2]
        Matrix.setLookAtM(viewM, 0, eye[0], eye[1], eye[2], filmLook[0], filmLook[1], filmLook[2], 0f, 1f, 0f)
        Matrix.perspectiveM(proj, 0, 40f, w2h(), .05f, 80f)
        Matrix.multiplyMM(vp, 0, proj, 0, viewM, 0)
    }
    private fun w2h() = w / h.toFloat().coerceAtLeast(1f)
    private fun onEvent(e: IntArray) {   // tick, type, by, to, hand, head, heavy, dmg
        val type = e[1]; val to = e[3].coerceIn(0, 1); val tgt = bots[to]; val p = FloatArray(3)
        when (type) {
            0, 3, 4 -> { if (e[5] == 1) tgt.headFront(p) else { tgt.chestFront(p); p[1] += .05f }; val big = type != 0; burst(p, if (big) 70 else 36, true)
                tgt.play("react", if (big) .55f else .34f, .22f, if (big) 1f else .65f); if (big) ring.kick(.015f)
                tgt.hit(if (type == 4) 1.4f else if (big) 1f else .45f, e[5] == 1)   // 12-01 loose and bouncy: squash, wobble, head jolt
                // every blow knocks something loose: bolts and nuts fly, a flash, smoke on the big ones, and the robot is pushed back
                bolts(p, tgt, if (type == 4) 8 else if (big) 6 else 2)
                puffs.add(floatArrayOf(p[0], p[1], p[2], 0f, .22f, if (big) .9f else .5f, 1f))
                if (big) for (n in 0..2) puffs.add(floatArrayOf(p[0] + (rnd() - .5f) * .2f, p[1], p[2] + (rnd() - .5f) * .2f, -n * .05f, 1.6f, .5f + rnd() * .3f, 0f))
                recoil[to] += if (big) .14f else .05f }
            1 -> { val a = FloatArray(3); val b = FloatArray(3); tgt.fiL.pos(a); tgt.fiR.pos(b); burst(floatArrayOf((a[0] + b[0]) / 2, (a[1] + b[1]) / 2, (a[2] + b[2]) / 2), 14, false) }
        }
    }
    /** looks only (founder: footwork for looks): the pair circles a little and steps in and out, always facing each other */
    private fun footwork(t: Float, frozen: Boolean) {
        if (frozen) return
        val th = .32f * sin(t * .21f) + .12f * sin(t * .53f + 1); val ux = cos(th); val uz = -sin(th)
        for (i in 0..1) { lunge[i] += (lungeT[i] - lunge[i]) * (1 - exp(-lastDt * (if (lungeT[i] > lunge[i]) 26f else 10f))) }
        for (i in 0..1) { val r = bots[i]; if (r.rag != null) continue; val s = if (i == 1) 1 else -1; val d = restGap(i) + .04f * sin(t * .9f + i * 2.1f) + .02f * sin(t * 2.3f + i) + recoil[i] - lunge[i]
            r.posX = ux * d * s; r.posZ = uz * d * s; r.yaw = atan2(-s * ux, -s * uz) }
    }

    // ------------------------------------------------------------------ sparks
    private fun burst(p: FloatArray, n: Int, hot: Boolean) {
        for (i in 0 until n) { val sp = if (hot) 2.2f + rnd() * 3 else 1.2f + rnd() * 1.8f; val th = rnd() * 6.283f; val ph = kotlin.math.acos(2 * rnd() - 1)
            val c = if (hot) floatArrayOf(1f, .55f + rnd() * .35f, .15f) else floatArrayOf(.6f, .85f, 1f)
            sparks.add(floatArrayOf(p[0], p[1], p[2], sin(ph) * cos(th) * sp, kotlin.math.abs(cos(ph)) * sp * .8f + .6f, sin(ph) * sin(th) * sp, .35f + rnd() * .35f, c[0], c[1], c[2])) }
        if (sparks.size > 400) sparks.subList(0, sparks.size - 400).clear()
    }
    private fun stepSparks(dt: Float) { val it = sparks.iterator(); while (it.hasNext()) { val s = it.next(); s[6] -= dt; if (s[6] <= 0) { it.remove(); continue }
        s[4] -= 6 * dt; s[0] += s[3] * dt; s[1] += s[4] * dt; s[2] += s[5] * dt; if (s[1] < .01f) { s[1] = .01f; s[4] *= -.35f } } }
    private fun rnd() = Math.random().toFloat()

    // ------------------------------------------------------------------ drawing
    private fun drawScene() {
        GLES20.glEnable(GLES20.GL_DEPTH_TEST); GLES20.glDepthMask(true); GLES20.glDisable(GLES20.GL_BLEND); GLES20.glEnable(GLES20.GL_CULL_FACE); GLES20.glCullFace(GLES20.GL_BACK)
        // soft shadows first (the table / mat), then the solid things
        GLES20.glEnable(GLES20.GL_BLEND); GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA); GLES20.glDepthMask(false)
        if (ar && !fpOn && !filmCam) shadowAt(0f, -.299f, 0f, 3.4f, .45f)
        for (b in bots) { val o = FloatArray(3); b.hips.pos(o); shadowAt(o[0], .004f, o[2], if (b.rag != null) .9f else .42f, .5f) }
        GLES20.glDepthMask(true); GLES20.glDisable(GLES20.GL_BLEND)
        GLES20.glUseProgram(Shade.lit); setLights()
        for (p in ring.parts) drawPart(p, base, null)
        val seg = FloatArray(16)
        for (r in ring.ropes) for (i in 0 until r.pts.size - 1) { ring.segment(r.pts[i], r.pts[i + 1], seg); Matrix.multiplyMM(mm, 0, base, 0, seg, 0); drawMesh(ring.ropeMesh, ring.rope, mm) }
        for ((i, b) in bots.withIndex()) if (!ghost[i]) drawNode(b.root, b)
        val pm = FloatArray(16)
        for (pc in pieces) { Matrix.setIdentityM(pm, 0); Matrix.translateM(pm, 0, pc.x, pc.y, pc.z); if (pc.ang != 0f) Matrix.rotateM(pm, 0, pc.ang, pc.ax, pc.ay, pc.az)
            Matrix.multiplyMM(tmp, 0, pm, 0, pc.rot, 0); Matrix.multiplyMM(mm, 0, base, 0, tmp, 0); drawMesh(pc.mesh, pc.mat, mm) }
        // a robot the phone is inside: see-through, drawn last
        if (ghost[0] || ghost[1]) { GLES20.glEnable(GLES20.GL_BLEND); GLES20.glBlendFunc(GLES20.GL_SRC_ALPHA, GLES20.GL_ONE_MINUS_SRC_ALPHA); GLES20.glDepthMask(false)
            uAlphaNow = .22f; for ((i, b) in bots.withIndex()) if (ghost[i]) drawNode(b.root, b); uAlphaNow = 1f
            GLES20.glDepthMask(true); GLES20.glDisable(GLES20.GL_BLEND) }
        drawPuffs()
        drawFistGlow()
        drawConfetti()
        // sparks: glowing points
        if (sparks.isNotEmpty()) {
            GLES20.glEnable(GLES20.GL_BLEND); GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE); GLES20.glDepthMask(false); GLES20.glUseProgram(Shade.flat)
            val pts = FloatArray(sparks.size * 8); for ((i, s) in sparks.withIndex()) { pts[i * 8] = s[0]; pts[i * 8 + 1] = s[1]; pts[i * 8 + 2] = s[2] }
            val fb = buf(pts); Matrix.multiplyMM(mvp, 0, vp, 0, base, 0)
            GLES20.glUniformMatrix4fv(Shade.u(Shade.flat, "uMVP"), 1, false, mvp, 0); GLES20.glUniform1f(Shade.u(Shade.flat, "uSoft"), 0f)
            GLES20.glUniform4f(Shade.u(Shade.flat, "uC"), 1f, .75f, .3f, 1f)
            GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0); val ap = Shade.a(Shade.flat, "aP")
            GLES20.glVertexAttribPointer(ap, 3, GLES20.GL_FLOAT, false, 32, fb); GLES20.glEnableVertexAttribArray(ap)
            GLES20.glDrawArrays(GLES20.GL_POINTS, 0, sparks.size); off(ap, -1, -1); GLES20.glDepthMask(true); GLES20.glDisable(GLES20.GL_BLEND)
        }
    }
    private fun setLights() {
        val p = Shade.lit
        GLES20.glUniform3f(Shade.u(p, "uEye"), eye[0], eye[1], eye[2])
        // the key light comes from above the ring, a little toward you (turned with the ring)
        val k = floatArrayOf(.08f, 1f, .3f, 0f); val kw = FloatArray(4); Matrix.multiplyMV(kw, 0, base, 0, k, 0); val l = sqrt(kw[0] * kw[0] + kw[1] * kw[1] + kw[2] * kw[2])
        GLES20.glUniform3f(Shade.u(p, "uKey"), kw[0] / l, kw[1] / l, kw[2] / l)
        GLES20.glUniform3f(Shade.u(p, "uKeyCol"), 1.6f, 1.5f, 1.35f)
        val a = looks[0].enamel; val b = looks[1].enamel
        GLES20.glUniform3f(Shade.u(p, "uRimA"), a.r * a.r, a.g * a.g, a.b * a.b); GLES20.glUniform3f(Shade.u(p, "uRimB"), b.r * b.r, b.g * b.g, b.b * b.b)
        GLES20.glUniform1f(Shade.u(p, "uExp"), 1.05f); GLES20.glUniform1f(Shade.u(p, "uDark"), if (ar && !fpOn && !filmCam) 0f else 1f)
    }
    private fun drawNode(n: Node, b: Robot) {
        if (!n.visible) return
        for (p in n.parts) if (!p.hidden) drawPart(p, base, n.world)
        for (k in n.kids) drawNode(k, b)
    }
    private fun drawPart(p: Part, base0: FloatArray, nodeWorld: FloatArray?) {
        if (nodeWorld != null) { Matrix.multiplyMM(tmp, 0, nodeWorld, 0, p.local, 0); Matrix.multiplyMM(mm, 0, base0, 0, tmp, 0) } else Matrix.multiplyMM(mm, 0, base0, 0, p.local, 0)
        drawMesh(p.mesh, p.mat, mm)
    }
    private fun drawMesh(mesh: Mesh, m: Mat, model: FloatArray) {
        val p = Shade.lit
        Matrix.multiplyMM(mvp, 0, vp, 0, model, 0)
        GLES20.glUniformMatrix4fv(Shade.u(p, "uMVP"), 1, false, mvp, 0); GLES20.glUniformMatrix4fv(Shade.u(p, "uM"), 1, false, model, 0)
        GLES20.glUniform3f(Shade.u(p, "uCol"), m.r, m.g, m.b); GLES20.glUniform1f(Shade.u(p, "uMetal"), m.metal); GLES20.glUniform1f(Shade.u(p, "uRough"), m.rough); GLES20.glUniform1f(Shade.u(p, "uCoat"), m.coat)
        val g = m.glow; if (g != null) GLES20.glUniform3f(Shade.u(p, "uGlow"), g[0] * m.glowK, g[1] * m.glowK, g[2] * m.glowK) else GLES20.glUniform3f(Shade.u(p, "uGlow"), 0f, 0f, 0f)
        GLES20.glUniform1f(Shade.u(p, "uAlpha"), uAlphaNow)
        val tx = m.tex; if (tx != null) { tx.bind(0); GLES20.glUniform1i(Shade.u(p, "uTex"), 0); GLES20.glUniform1f(Shade.u(p, "uUseTex"), 1f) } else GLES20.glUniform1f(Shade.u(p, "uUseTex"), 0f)
        // thin cards (flags, mat) are seen from both sides
        if (tx != null) GLES20.glDisable(GLES20.GL_CULL_FACE) else GLES20.glEnable(GLES20.GL_CULL_FACE)
        val aP = Shade.a(p, "aP"); val aN = Shade.a(p, "aN"); val aT = Shade.a(p, "aT")
        mesh.bind(aP, aN, aT)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, mesh.count)
        off(aP, aN, aT)
    }
    private fun shadowAt(x: Float, y: Float, z: Float, r: Float, a: Float) {
        GLES20.glUseProgram(Shade.flat)
        Matrix.setIdentityM(tmp, 0); Matrix.translateM(tmp, 0, x, y, z); Matrix.multiplyMM(mm, 0, base, 0, tmp, 0); Matrix.multiplyMM(mvp, 0, vp, 0, mm, 0)
        GLES20.glUniformMatrix4fv(Shade.u(Shade.flat, "uMVP"), 1, false, mvp, 0); GLES20.glUniform4f(Shade.u(Shade.flat, "uC"), 0f, 0f, 0f, a); GLES20.glUniform1f(Shade.u(Shade.flat, "uSoft"), 1f)
        val d = M.disc(r); val aP = Shade.a(Shade.flat, "aP"); val aT = Shade.a(Shade.flat, "aT"); d.bind(aP, -1, aT); GLES20.glDisable(GLES20.GL_CULL_FACE); GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, d.count); off(aP, -1, aT)
    }
    /** space view: Rumble's night arena (a floor that fades into the dark) */
    private fun drawArena() {
        GLES20.glEnable(GLES20.GL_BLEND); GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA); GLES20.glDepthMask(false); GLES20.glUseProgram(Shade.flat)
        Matrix.setIdentityM(tmp, 0); Matrix.translateM(tmp, 0, 0f, -.3f, 0f); Matrix.multiplyMM(mm, 0, base, 0, tmp, 0); Matrix.multiplyMM(mvp, 0, vp, 0, mm, 0)
        GLES20.glUniformMatrix4fv(Shade.u(Shade.flat, "uMVP"), 1, false, mvp, 0); GLES20.glUniform4f(Shade.u(Shade.flat, "uC"), .1f, .12f, .24f, .9f); GLES20.glUniform1f(Shade.u(Shade.flat, "uSoft"), 1f)
        val d = M.disc(11f); val aP = Shade.a(Shade.flat, "aP"); val aT = Shade.a(Shade.flat, "aT"); d.bind(aP, -1, aT); GLES20.glDisable(GLES20.GL_CULL_FACE); GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, d.count); off(aP, -1, aT)
        GLES20.glDepthMask(true); GLES20.glDisable(GLES20.GL_BLEND)
    }
    /** SSGP's aim: a + in the middle (green on a surface, grey before) and the ring's outline at its real size */
    private fun drawAim() {
        val p = aimPose ?: return
        GLES20.glDisable(GLES20.GL_DEPTH_TEST); GLES20.glEnable(GLES20.GL_BLEND); GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA); GLES20.glUseProgram(Shade.flat)
        val c = if (aimOnSurface) floatArrayOf(.3f, 1f, .5f) else floatArrayOf(.85f, .85f, .85f)
        val half = sizeM / 2; val yawD = yawFacingYou()
        Matrix.setIdentityM(mm, 0); Matrix.translateM(mm, 0, p[0], p[1] + .002f, p[2]); Matrix.rotateM(mm, 0, yawD, 0f, 1f, 0f); Matrix.multiplyMM(mvp, 0, vp, 0, mm, 0)
        GLES20.glUniformMatrix4fv(Shade.u(Shade.flat, "uMVP"), 1, false, mvp, 0); GLES20.glUniform1f(Shade.u(Shade.flat, "uSoft"), 0f)
        val pulse = .6f + .4f * sin(t * 5)
        GLES20.glUniform4f(Shade.u(Shade.flat, "uC"), c[0] * pulse, c[1] * pulse, c[2] * pulse, pulse)
        val pl = sizeM * .08f
        val lines = floatArrayOf(-half, 0f, -half, half, 0f, -half, half, 0f, -half, half, 0f, half, half, 0f, half, -half, 0f, half, -half, 0f, half, -half, 0f, -half,
            -pl, 0f, 0f, pl, 0f, 0f, 0f, 0f, -pl, 0f, 0f, pl)
        val v = FloatArray(lines.size / 3 * 8); for (i in 0 until lines.size / 3) { v[i * 8] = lines[i * 3]; v[i * 8 + 1] = lines[i * 3 + 1]; v[i * 8 + 2] = lines[i * 3 + 2] }
        val fb = buf(v); GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0); val ap = Shade.a(Shade.flat, "aP")
        GLES20.glVertexAttribPointer(ap, 3, GLES20.GL_FLOAT, false, 32, fb); GLES20.glEnableVertexAttribArray(ap)
        GLES20.glLineWidth(5f); GLES20.glDrawArrays(GLES20.GL_LINES, 0, lines.size / 3); off(ap, -1, -1)
        GLES20.glDisable(GLES20.GL_BLEND); GLES20.glEnable(GLES20.GL_DEPTH_TEST)
    }
    private fun drawCamera() {
        GLES20.glDisable(GLES20.GL_DEPTH_TEST); GLES20.glDepthMask(false); GLES20.glUseProgram(Shade.cam)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0); GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, tex)
        GLES20.glUniform1i(Shade.u(Shade.cam, "s"), 0)
        val ap = Shade.a(Shade.cam, "p"); val at = Shade.a(Shade.cam, "t"); quad.position(0); uv.position(0)
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
        GLES20.glVertexAttribPointer(ap, 2, GLES20.GL_FLOAT, false, 0, quad); GLES20.glEnableVertexAttribArray(ap)
        GLES20.glVertexAttribPointer(at, 2, GLES20.GL_FLOAT, false, 0, uv); GLES20.glEnableVertexAttribArray(at)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        off(ap, -1, at); GLES20.glDepthMask(true); GLES20.glEnable(GLES20.GL_DEPTH_TEST)
    }
    // ------------------------------------------------------------------ loose pieces, smoke and flashes
    private fun breakOff(b: Robot, stage: Int) {
        val got = b.breakOff(stage)
        for ((pt, m) in got) { val rot = m.copyOf(); val x = rot[12]; val y = rot[13]; val z = rot[14]; rot[12] = 0f; rot[13] = 0f; rot[14] = 0f
            val back = -1f   // they fly out behind the robot, a little up
            pieces.add(Piece(pt.mesh, pt.mat, rot, x, y, z, (sin(b.yaw) * back + (rnd() - .5f)) * 1.6f, 2.2f + rnd() * 1.6f, (cos(b.yaw) * back + (rnd() - .5f)) * 1.6f,
                rnd() - .5f, rnd(), rnd() - .5f, 300f + rnd() * 500f)) }
        if (got.isNotEmpty()) { val p = FloatArray(3); b.head.pos(p); puffs.add(floatArrayOf(p[0], p[1] - .2f, p[2], 0f, 2.2f, .8f, 0f)); burst(p, 40, true) }
        if (pieces.size > 160) pieces.subList(0, pieces.size - 160).clear()
    }
    private fun bolts(p: FloatArray, b: Robot, n: Int) {
        for (i in 0 until n) { val bolt = i % 2 == 0; val rot = FloatArray(16); Matrix.setIdentityM(rot, 0)
            val dir = -1f
            pieces.add(Piece(if (bolt) M.cyl(.012f, .012f, .04f, 8) else M.rb(.034f, .022f, .034f, .006f), if (bolt) boltMat else nutMat, rot, p[0], p[1], p[2],
                (sin(b.yaw) * dir * 1.2f + (rnd() - .5f) * 2.2f), 1.2f + rnd() * 2.2f, (cos(b.yaw) * dir * 1.2f + (rnd() - .5f) * 2.2f), rnd() - .5f, rnd() - .5f, rnd() - .5f, 500f + rnd() * 900f)) }
        if (pieces.size > 160) pieces.subList(0, pieces.size - 160).clear()
    }
    private fun stepPieces(dt: Float) {
        for (pc in pieces) { if (pc.rest) continue
            pc.vy -= 14f * dt; pc.x += pc.vx * dt; pc.y += pc.vy * dt; pc.z += pc.vz * dt; pc.ang += pc.spin * dt
            val onMat = kotlin.math.abs(pc.x) < ring.H && kotlin.math.abs(pc.z) < ring.H; val floor = if (onMat) .02f else -.28f
            if (pc.y < floor) { pc.y = floor; pc.vy = -pc.vy * .35f; pc.vx *= .55f; pc.vz *= .55f; pc.spin *= .5f
                if (kotlin.math.abs(pc.vy) < .4f && kotlin.math.abs(pc.vx) + kotlin.math.abs(pc.vz) < .15f) { pc.rest = true; pc.ang = (pc.ang / 90f).let { kotlin.math.round(it) } * 90f } } }
        val it = puffs.iterator(); while (it.hasNext()) { val q = it.next(); q[3] += dt; if (q[3] > q[4]) it.remove() else if (q[6] == 0f) q[1] += .5f * dt }
    }
    private fun drawPuffs() {
        if (puffs.isEmpty()) return
        GLES20.glEnable(GLES20.GL_BLEND); GLES20.glDepthMask(false); GLES20.glUseProgram(Shade.flat); GLES20.glDisable(GLES20.GL_CULL_FACE)
        val pl = M.pl(1f, 1f); val aP = Shade.a(Shade.flat, "aP"); val aT = Shade.a(Shade.flat, "aT")
        // facing the camera: the view's right and up, in the ring's units
        val inv = FloatArray(16); val bv = FloatArray(16); Matrix.multiplyMM(bv, 0, viewM, 0, base, 0); Matrix.invertM(inv, 0, bv, 0)
        fun n3(o: Int) { val l = sqrt(inv[o] * inv[o] + inv[o + 1] * inv[o + 1] + inv[o + 2] * inv[o + 2]).coerceAtLeast(1e-6f); inv[o] /= l; inv[o + 1] /= l; inv[o + 2] /= l }
        n3(0); n3(4); n3(8)
        for (q in puffs) { val age = (q[3] / q[4]).coerceIn(0f, 1f); if (q[3] < 0) continue
            val size = q[5] * (if (q[6] >= 1f) .4f + age * 1.4f else .4f + age)
            val model = floatArrayOf(inv[0] * size, inv[1] * size, inv[2] * size, 0f, inv[4] * size, inv[5] * size, inv[6] * size, 0f, inv[8], inv[9], inv[10], 0f, q[0], q[1], q[2], 1f)
            Matrix.multiplyMM(mm, 0, base, 0, model, 0); Matrix.multiplyMM(mvp, 0, vp, 0, mm, 0)
            GLES20.glUniformMatrix4fv(Shade.u(Shade.flat, "uMVP"), 1, false, mvp, 0); GLES20.glUniform1f(Shade.u(Shade.flat, "uSoft"), 1f)
            if (q[6] == 1f) { GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE); val a = 1 - age; GLES20.glUniform4f(Shade.u(Shade.flat, "uC"), 1f, .85f, .5f, a) }
            else if (q[6] == 2f) { GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE); val a = 1 - age; GLES20.glUniform4f(Shade.u(Shade.flat, "uC"), .75f, .9f, 1f, a) }
            else { GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE_MINUS_SRC_ALPHA); val a = .45f * (1 - age) * min(1f, age * 6); GLES20.glUniform4f(Shade.u(Shade.flat, "uC"), .72f, .74f, .8f, a) }
            pl.bind(aP, -1, aT); GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, pl.count); off(aP, -1, aT) }
        GLES20.glDepthMask(true); GLES20.glDisable(GLES20.GL_BLEND)
    }
    /** founder 12-01: the left half of the screen is always YOUR robot's left fist; a faint glow on each fist in its
     *  half's colour (left cyan, right amber) shows which is which from wherever you stand */
    @Volatile var fistGlow = true
    private fun drawFistGlow() {
        if (!fistGlow || ko != null || filmCam || fpOn) return
        val b = bots[0]; if (b.rag != null || ghost[0]) return
        GLES20.glEnable(GLES20.GL_BLEND); GLES20.glBlendFunc(GLES20.GL_ONE, GLES20.GL_ONE); GLES20.glDepthMask(false); GLES20.glUseProgram(Shade.flat); GLES20.glDisable(GLES20.GL_CULL_FACE)
        val pl = M.pl(1f, 1f); val aP = Shade.a(Shade.flat, "aP"); val aT = Shade.a(Shade.flat, "aT")
        val inv = FloatArray(16); val bv = FloatArray(16); Matrix.multiplyMM(bv, 0, viewM, 0, base, 0); Matrix.invertM(inv, 0, bv, 0)
        fun n3(o: Int) { val l = sqrt(inv[o] * inv[o] + inv[o + 1] * inv[o + 1] + inv[o + 2] * inv[o + 2]).coerceAtLeast(1e-6f); inv[o] /= l; inv[o + 1] /= l; inv[o + 2] /= l }
        n3(0); n3(4); n3(8)
        val f = FloatArray(3); val pulse = .85f + .15f * sin(t * 3f)
        for (side in 0..1) {
            (if (side == 0) b.fiL else b.fiR).pos(f); val size = .34f
            val model = floatArrayOf(inv[0] * size, inv[1] * size, inv[2] * size, 0f, inv[4] * size, inv[5] * size, inv[6] * size, 0f, inv[8], inv[9], inv[10], 0f, f[0], f[1], f[2], 1f)
            Matrix.multiplyMM(mm, 0, base, 0, model, 0); Matrix.multiplyMM(mvp, 0, vp, 0, mm, 0)
            GLES20.glUniformMatrix4fv(Shade.u(Shade.flat, "uMVP"), 1, false, mvp, 0); GLES20.glUniform1f(Shade.u(Shade.flat, "uSoft"), 1f)
            val a = .30f * pulse
            if (side == 0) GLES20.glUniform4f(Shade.u(Shade.flat, "uC"), .25f, .82f, 1f, a) else GLES20.glUniform4f(Shade.u(Shade.flat, "uC"), 1f, .68f, .18f, a)
            pl.bind(aP, -1, aT); GLES20.glDrawArrays(GLES20.GL_TRIANGLES, 0, pl.count); off(aP, -1, aT)
        }
        GLES20.glDepthMask(true); GLES20.glDisable(GLES20.GL_BLEND)
    }
    private fun drawCameraSteady() {
        GLES20.glDisable(GLES20.GL_DEPTH_TEST); GLES20.glDepthMask(false); GLES20.glDisable(GLES20.GL_CULL_FACE); GLES20.glUseProgram(Shade.cam4)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0); GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, tex); GLES20.glUniform1i(Shade.u(Shade.cam4, "s"), 0)
        camBuf.position(0); camBuf.put(camQuad); camBuf.position(0); uv.position(0)
        val ap = Shade.a(Shade.cam4, "p"); val at = Shade.a(Shade.cam4, "t"); GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0)
        GLES20.glVertexAttribPointer(ap, 4, GLES20.GL_FLOAT, false, 0, camBuf); GLES20.glEnableVertexAttribArray(ap)
        GLES20.glVertexAttribPointer(at, 2, GLES20.GL_FLOAT, false, 0, uv); GLES20.glEnableVertexAttribArray(at)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4); off(ap, -1, at); GLES20.glDepthMask(true); GLES20.glEnable(GLES20.GL_DEPTH_TEST)
    }
    private fun off(a: Int, b: Int, c: Int) { if (a >= 0) GLES20.glDisableVertexAttribArray(a); if (b >= 0) GLES20.glDisableVertexAttribArray(b); if (c >= 0) GLES20.glDisableVertexAttribArray(c); GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, 0) }
    private fun ease(x0: Float): Float { val x = x0.coerceIn(0f, 1f); return x * x * (3 - 2 * x) }
    private fun buf(f: FloatArray): FloatBuffer = ByteBuffer.allocateDirect(f.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(f); position(0) }
    @Suppress("unused") private fun damp(k: Float, dt: Float) = 1 - exp(-k * dt)
}
