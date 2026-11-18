package com.metavitae.rumble

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.opengl.Matrix
import android.view.Surface
import kotlin.math.atan
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * Camera-lite for phones without Google AR (the POCO): the camera picture (CameraX, behind the page) and the phone's
 * turning sensor. The ring is put where you point, a little below the phone (a table top), and stays there while
 * the phone turns. It cannot follow the phone moving sideways (Google AR can); that is the "lite".
 */
class LiteAr(
    private val c: Context,
    private val rotation: () -> Int,
    private val size: () -> Pair<Int, Int>,
    private val onCam: (FloatArray?, FloatArray?, Boolean) -> Unit,
) : SensorEventListener {
    private val sm = c.getSystemService(SensorManager::class.java)
    private val sensor = sm.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR) ?: sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
    val ok get() = sensor != null
    private val rot = FloatArray(9); private val remap = FloatArray(9)
    private val c2w = FloatArray(16); private val viewM = FloatArray(16); private val proj = FloatArray(16); private val model = FloatArray(16); private val vm = FloatArray(16)
    private var placed: FloatArray? = null     // ring centre in metres (y up), and its facing
    @Volatile private var tap: FloatArray? = null
    /** Main camera, landscape: about 66 degrees across (typical phone wide camera). */
    private val hfov = 66.0

    fun start() { sensor?.let { sm.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME) } }
    fun stop() { sm.unregisterListener(this) }
    fun clear() { placed = null }
    fun tapAt(x: Float, y: Float) { tap = floatArrayOf(x, y) }
    var onPinned: (Boolean) -> Unit = {}

    override fun onAccuracyChanged(s: Sensor?, a: Int) {}
    override fun onSensorChanged(e: SensorEvent) {
        SensorManager.getRotationMatrixFromVector(rot, e.values)
        when (rotation()) {
            Surface.ROTATION_90 -> SensorManager.remapCoordinateSystem(rot, SensorManager.AXIS_Y, SensorManager.AXIS_MINUS_X, remap)
            Surface.ROTATION_270 -> SensorManager.remapCoordinateSystem(rot, SensorManager.AXIS_MINUS_Y, SensorManager.AXIS_X, remap)
            else -> System.arraycopy(rot, 0, remap, 0, 9)
        }
        // camera-to-world: device axes -> (east, north, up), then to y-up (x east, y up, z south). Column-major.
        for (col in 0..2) {
            val ex = remap[col]; val ny = remap[3 + col]; val up = remap[6 + col]
            c2w[col * 4] = ex; c2w[col * 4 + 1] = up; c2w[col * 4 + 2] = -ny; c2w[col * 4 + 3] = 0f
        }
        c2w[12] = 0f; c2w[13] = 0f; c2w[14] = 0f; c2w[15] = 1f
        Matrix.invertM(viewM, 0, c2w, 0)
        val (w, h) = size()
        val aspect = w.toFloat() / h.coerceAtLeast(1)
        val vfov = Math.toDegrees(2 * atan(tan(Math.toRadians(hfov / 2)) / aspect)).toFloat()
        Matrix.perspectiveM(proj, 0, vfov, aspect, 0.03f, 100f)
        // before the ring is set it follows the middle of the screen; a tap sets it there
        var preview = false
        if (placed == null) { place(w / 2f, h * 0.6f, w, h, vfov, aspect); preview = true }
        if (tap != null) { tap = null; if (preview) { preview = false; onPinned(true) } }
        val p = placed ?: run { onCam(null, null, true); return }
        val fx = p[3]; val fz = p[4]
        model[0] = -fz; model[1] = 0f; model[2] = fx; model[3] = 0f
        model[4] = 0f; model[5] = 1f; model[6] = 0f; model[7] = 0f
        model[8] = -fx; model[9] = 0f; model[10] = -fz; model[11] = 0f
        model[12] = p[0]; model[13] = p[1]; model[14] = p[2]; model[15] = 1f
        Matrix.multiplyMM(vm, 0, viewM, 0, model, 0)
        onCam(vm.copyOf(), proj.copyOf(), preview)
        if (preview) placed = null
    }

    /** The tap's ray from the camera, down to a table top 40 cm below the phone (or 80 cm ahead if pointing up). */
    private fun place(x: Float, y: Float, w: Int, h: Int, vfov: Float, aspect: Float) {
        val ty = tan(Math.toRadians(vfov / 2.0)).toFloat(); val tx = ty * aspect
        val nx = (x / w * 2 - 1) * tx; val ny = (1 - y / h * 2) * ty
        val d = floatArrayOf(nx, ny, -1f, 0f); val r = FloatArray(4)
        Matrix.multiplyMV(r, 0, c2w, 0, d, 0)
        val drop = -0.40f
        var px: Float; var py: Float; var pz: Float
        if (r[1] < -0.12f) { val k = drop / r[1]; px = r[0] * k; py = drop; pz = r[2] * k }
        else { val l = sqrt(r[0] * r[0] + r[2] * r[2]).coerceAtLeast(1e-3f); px = r[0] / l * 0.8f; py = drop; pz = r[2] / l * 0.8f }
        val l = sqrt(px * px + pz * pz).coerceAtLeast(1e-3f)
        placed = floatArrayOf(px, py, pz, px / l, pz / l)
    }
}
