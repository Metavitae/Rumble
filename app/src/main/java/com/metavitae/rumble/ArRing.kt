package com.metavitae.rumble

import android.app.Activity
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import com.google.ar.core.Anchor
import com.google.ar.core.ArCoreApk
import com.google.ar.core.Config
import com.google.ar.core.Coordinates2d
import com.google.ar.core.HitResult
import com.google.ar.core.Plane
import com.google.ar.core.Session
import com.google.ar.core.TrackingState
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.sqrt

/**
 * Google AR for the ring (phones that have it, like the 8T). Copied from Classic Casino's ArTable (same pattern as
 * Marblation's building screen) and changed: instead of felt corners, every frame it hands the 3D page the camera
 * as seen from the ring (view matrix, metres) and the camera lens (projection), so the page draws the same ring
 * and robots standing on the real table. The camera picture is drawn here, behind the see-through page.
 */
class ArRing(
    private val a: Activity,
    /** view (16, ring space in metres) + projection (16) + preview (not set yet: where it would go), or null while not in sight */
    private val onCam: (FloatArray?, FloatArray?, Boolean) -> Unit,
    private val onPinned: (pinned: Boolean, missed: Boolean) -> Unit,
) : GLSurfaceView.Renderer {
    companion object {
        fun status(a: Activity): ArCoreApk.Availability = runCatching { ArCoreApk.getInstance().checkAvailability(a) }.getOrDefault(ArCoreApk.Availability.UNSUPPORTED_DEVICE_NOT_CAPABLE)
    }

    val view: GLSurfaceView = GLSurfaceView(a).apply {
        preserveEGLContextOnPause = true; setEGLContextClientVersion(2); setEGLConfigChooser(8, 8, 8, 8, 16, 0)
        setRenderer(this@ArRing); renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
    }
    private var session: Session? = null
    var failed: String? = null; private set
    @Volatile private var tap: FloatArray? = null
    @Volatile private var clearAsked = false
    private var anchor: Anchor? = null
    private val fwd = FloatArray(3); private val right = FloatArray(3)
    private var tex = 0; private var prog = 0; private var w = 1; private var h = 1
    @Volatile private var geoSet = false
    private val quad: FloatBuffer = buf(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f))
    private val uv: FloatBuffer = buf(FloatArray(8))
    private val viewM = FloatArray(16); private val proj = FloatArray(16); private val model = FloatArray(16); private val vm = FloatArray(16)

    fun tapAt(x: Float, y: Float) { tap = floatArrayOf(x, y) }
    fun clear() { clearAsked = true }

    fun resume(): Boolean {
        if (session == null) {
            try {
                session = Session(a).also { s ->
                    val c = Config(s)
                    c.focusMode = Config.FocusMode.AUTO
                    c.planeFindingMode = Config.PlaneFindingMode.HORIZONTAL
                    c.updateMode = Config.UpdateMode.LATEST_CAMERA_IMAGE
                    c.lightEstimationMode = Config.LightEstimationMode.DISABLED
                    c.instantPlacementMode = Config.InstantPlacementMode.LOCAL_Y_UP
                    s.configure(c)
                }
            } catch (e: Exception) { failed = e.javaClass.simpleName; return false }
            geoSet = false
        }
        try { session?.resume() } catch (e: Exception) { failed = e.javaClass.simpleName; return false }
        view.onResume()
        return true
    }
    fun pause() { view.onPause(); session?.pause() }
    fun close() { session?.close(); session = null }

    override fun onSurfaceCreated(g: GL10?, c: EGLConfig?) {
        GLES20.glClearColor(0f, 0f, 0f, 1f)
        val t = IntArray(1); GLES20.glGenTextures(1, t, 0); tex = t[0]
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, tex)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        prog = program("attribute vec2 p; attribute vec2 t; varying vec2 v; void main(){ v=t; gl_Position=vec4(p,0.0,1.0); }",
            "#extension GL_OES_EGL_image_external : require\nprecision mediump float; varying vec2 v; uniform samplerExternalOES s; void main(){ gl_FragColor=vec4(texture2D(s,v).rgb,1.0); }")
    }
    override fun onSurfaceChanged(g: GL10?, width: Int, height: Int) { w = width; h = height; GLES20.glViewport(0, 0, w, h); geoSet = false }

    override fun onDrawFrame(g: GL10?) {
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
        val s = session ?: return
        try {
            if (!geoSet) { @Suppress("DEPRECATION") s.setDisplayGeometry(a.windowManager.defaultDisplay.rotation, w, h); geoSet = true }
            s.setCameraTextureName(tex)
            val frame = s.update()
            if (frame.hasDisplayGeometryChanged()) { quad.position(0); uv.position(0); frame.transformCoordinates2d(Coordinates2d.OPENGL_NORMALIZED_DEVICE_COORDINATES, quad, Coordinates2d.TEXTURE_NORMALIZED, uv) }
            if (frame.timestamp != 0L) drawCamera()
            val cam = frame.camera
            if (clearAsked) { clearAsked = false; anchor?.detach(); anchor = null; onPinned(false, false) }
            // before the ring is set, it follows the middle of the screen (what you see is where it goes); a tap sets it there
            var preview: HitResult? = null
            if (anchor == null && cam.trackingState == TrackingState.TRACKING) preview = planeHit(frame, w / 2f, h * 0.6f)
            tap?.let { _ ->
                tap = null
                if (anchor == null && cam.trackingState == TrackingState.TRACKING) {
                    val hit = preview ?: frame.hitTestInstantPlacement(w / 2f, h * 0.6f, 0.8f).firstOrNull()
                    if (pin(hit, cam)) onPinned(true, false) else onPinned(false, true)
                }
            }
            if (anchor == null) {
                val pv = preview
                if (pv == null || cam.trackingState != TrackingState.TRACKING) { onCam(null, null, true); return }
                face(pv.hitPose.tx(), pv.hitPose.tz(), cam)
                cam.getViewMatrix(viewM, 0); cam.getProjectionMatrix(proj, 0, 0.03f, 100f)
                ringModel(pv.hitPose.tx(), pv.hitPose.ty(), pv.hitPose.tz())
                Matrix.multiplyMM(vm, 0, viewM, 0, model, 0)
                onCam(vm.copyOf(), proj.copyOf(), true); return
            }
            anchor?.let { if (it.trackingState == TrackingState.STOPPED) { it.detach(); anchor = null; onPinned(false, false) } }
            val an = anchor
            if (cam.trackingState != TrackingState.TRACKING || an == null || an.trackingState != TrackingState.TRACKING) { onCam(null, null, false); return }
            cam.getViewMatrix(viewM, 0); cam.getProjectionMatrix(proj, 0, 0.03f, 100f)
            // the ring's own space: x across (robots), y up, z toward where the phone was when it was placed
            val p = an.pose
            ringModel(p.tx(), p.ty(), p.tz())
            Matrix.multiplyMM(vm, 0, viewM, 0, model, 0)
            onCam(vm.copyOf(), proj.copyOf(), false)
        } catch (e: Exception) { onCam(null, null, false) }
    }
    private fun ringModel(x: Float, y: Float, z: Float) {
        model[0] = right[0]; model[1] = 0f; model[2] = right[2]; model[3] = 0f
        model[4] = 0f; model[5] = 1f; model[6] = 0f; model[7] = 0f
        model[8] = -fwd[0]; model[9] = 0f; model[10] = -fwd[2]; model[11] = 0f
        model[12] = x; model[13] = y; model[14] = z; model[15] = 1f
    }
    /** the ring's x axis across the phone's view, z toward the phone */
    private fun face(px: Float, pz: Float, cam: com.google.ar.core.Camera) {
        val c = cam.pose
        var fx = px - c.tx(); var fz = pz - c.tz()
        val l = sqrt(fx * fx + fz * fz).coerceAtLeast(1e-4f); fx /= l; fz /= l
        fwd[0] = fx; fwd[1] = 0f; fwd[2] = fz
        right[0] = -fz; right[1] = 0f; right[2] = fx
    }

    private fun planeHit(frame: com.google.ar.core.Frame, x: Float, y: Float): HitResult? = frame.hitTest(x, y).firstOrNull { r ->
        val tr = r.trackable
        tr is Plane && tr.type == Plane.Type.HORIZONTAL_UPWARD_FACING && tr.isPoseInPolygon(r.hitPose)
    }
    private fun pin(hit: HitResult?, cam: com.google.ar.core.Camera): Boolean {
        val made = hit?.let { runCatching { it.createAnchor() }.getOrNull() } ?: return false
        anchor?.detach(); anchor = made
        face(made.pose.tx(), made.pose.tz(), cam)
        return true
    }
    private fun drawCamera() {
        GLES20.glDisable(GLES20.GL_DEPTH_TEST); GLES20.glDepthMask(false)
        GLES20.glUseProgram(prog)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0); GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, tex)
        GLES20.glUniform1i(GLES20.glGetUniformLocation(prog, "s"), 0)
        val ap = GLES20.glGetAttribLocation(prog, "p"); val at = GLES20.glGetAttribLocation(prog, "t")
        quad.position(0); uv.position(0)
        GLES20.glVertexAttribPointer(ap, 2, GLES20.GL_FLOAT, false, 0, quad); GLES20.glEnableVertexAttribArray(ap)
        GLES20.glVertexAttribPointer(at, 2, GLES20.GL_FLOAT, false, 0, uv); GLES20.glEnableVertexAttribArray(at)
        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)
        GLES20.glDisableVertexAttribArray(ap); GLES20.glDisableVertexAttribArray(at)
        GLES20.glDepthMask(true)
    }
    private fun buf(f: FloatArray): FloatBuffer = ByteBuffer.allocateDirect(f.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(f); position(0) }
    private fun program(vs: String, fs: String): Int {
        fun sh(type: Int, src: String) = GLES20.glCreateShader(type).also { GLES20.glShaderSource(it, src); GLES20.glCompileShader(it) }
        return GLES20.glCreateProgram().also { GLES20.glAttachShader(it, sh(GLES20.GL_VERTEX_SHADER, vs)); GLES20.glAttachShader(it, sh(GLES20.GL_FRAGMENT_SHADER, fs)); GLES20.glLinkProgram(it) }
    }
}
