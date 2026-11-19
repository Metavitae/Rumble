package com.metavitae.rumble.gl

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.opengl.Matrix
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Flags (looks only: a country never changes a stat). The same drawings as the 3D page. */
object Flags {
    private val LEAF = floatArrayOf(0f,1f, .12f,.72f, .28f,.78f, .22f,.42f, .45f,.62f, .5f,.5f, .72f,.55f, .62f,.28f, .72f,.2f, .38f,-.02f, .45f,-.2f, .05f,-.12f, .05f,-.5f,
        -.05f,-.5f, -.05f,-.12f, -.45f,-.2f, -.38f,-.02f, -.72f,.2f, -.62f,.28f, -.72f,.55f, -.5f,.5f, -.45f,.62f, -.22f,.42f, -.28f,.78f, -.12f,.72f)
    fun draw(code: String, bmp: Bitmap) {
        val c = Canvas(bmp); val w = bmp.width.toFloat(); val h = bmp.height.toFloat(); val p = Paint(Paint.ANTI_ALIAS_FLAG)
        fun rect(x: Float, y: Float, ww: Float, hh: Float, col: Int) { p.color = col; p.style = Paint.Style.FILL; c.drawRect(x, y, x + ww, y + hh, p) }
        when (code) {
            "MX" -> { rect(0f, 0f, w / 3, h, 0xFF006847.toInt()); rect(w / 3, 0f, w / 3, h, Color.WHITE); rect(2 * w / 3, 0f, w / 3 + 1, h, 0xFFCE1126.toInt())
                p.color = 0xFF8A5A2B.toInt(); c.drawOval(RectF(w / 2 - h * .13f, h / 2 - 2 - h * .11f, w / 2 + h * .13f, h / 2 - 2 + h * .11f), p)
                p.style = Paint.Style.STROKE; p.strokeWidth = h * .035f; p.color = 0xFF2E7D32.toInt(); c.drawArc(RectF(w / 2 - h * .19f, h / 2 - 2 - h * .19f, w / 2 + h * .19f, h / 2 - 2 + h * .19f), 27f, 126f, false, p) }
            "CA" -> { rect(0f, 0f, w, h, Color.WHITE); rect(0f, 0f, w / 4, h, 0xFFD52B1E.toInt()); rect(3 * w / 4, 0f, w / 4 + 1, h, 0xFFD52B1E.toInt())
                val s = h * .36f; val path = Path(); for (i in 0 until LEAF.size / 2) { val x = w / 2 + LEAF[i * 2] * s; val y = h / 2 + 4 - LEAF[i * 2 + 1] * s; if (i == 0) path.moveTo(x, y) else path.lineTo(x, y) }
                path.close(); p.color = 0xFFD52B1E.toInt(); c.drawPath(path, p) }
            else -> { for (i in 0 until 13) rect(0f, i * h / 13, w, h / 13 + 1, if (i % 2 == 1) Color.WHITE else 0xFFB22234.toInt())
                val cw = w * .4f; val ch = h * 7 / 13; rect(0f, 0f, cw, ch, 0xFF3C3B6E.toInt()); p.color = Color.WHITE
                for (r in 0 until 9) { val n = if (r % 2 == 1) 5 else 6; for (k in 0 until n) c.drawCircle(cw * ((k + (if (r % 2 == 1) 1f else .5f)) / 6.1f), ch * ((r + .7f) / 9.6f), 1.7f, p) } }
        }
    }
    fun bitmap(code: String) = Bitmap.createBitmap(200, 120, Bitmap.Config.ARGB_8888).also { draw(code, it) }
}

/** The ring: platform, mat, posts, corner pads, and three ropes a side with real rope physics. Units: the ring is 4.5 wide. */
class Ring(face: Typeface?) {
    val RING = 4.5f; val H = RING / 2
    val apron = Mat.rgb(0x1B2252, 0f, .35f, .6f)
    val chrome = Mat.rgb(0xE9EDF2, 1f, .14f)
    val rope = Mat.rgb(0xF1EEE6, 0f, .4f, .5f)
    val pads = arrayOf(Mat.rgb(0xD7262E, 0f, .3f, 1f), Mat.rgb(0x2456C8, 0f, .3f, 1f), Mat.rgb(0xF1EEE6, 0f, .3f, 1f))
    val mat = Mat(1f, 1f, 1f, 0f, .85f, tex = Tex(matBitmap(face)))
    val parts = ArrayList<Part>()
    private val ROPE_N = 13
    class Rope(val pts: Array<FloatArray>, val prev: Array<FloatArray>, val rest: Float)
    val ropes = ArrayList<Rope>()
    val spheres = ArrayList<FloatArray>()   // x, y, z, r: what pushes the ropes

    init {
        val P = (PI / 2).toFloat()
        parts += Part(M.box(RING + .5f, .3f, RING + .5f), apron, 0f, -.15f, 0f, 0f, 0f, 0f)
        for ((x, z, w, d) in listOf(floatArrayOf(0f, H + .25f, RING + .52f, .04f), floatArrayOf(0f, -H - .25f, RING + .52f, .04f), floatArrayOf(H + .25f, 0f, .04f, RING + .52f), floatArrayOf(-H - .25f, 0f, .04f, RING + .52f)))
            parts += Part(M.box(w, .05f, d), chrome, x, -.02f, z, 0f, 0f, 0f)
        parts += Part(M.pl(RING, RING), mat, 0f, .002f, 0f, -P, 0f, 0f)
        for ((x, z, k) in listOf(Triple(-H, -H, 0), Triple(H, H, 1), Triple(H, -H, 2), Triple(-H, H, 2))) {
            parts += Part(M.cyl(.055f, .065f, 1.3f, 20), chrome, x, .65f, z, 0f, 0f, 0f)
            parts += Part(M.rb(.16f, 1.05f, .16f, .06f), pads[k], x * .985f, .68f, z * .985f, 0f, 0f, 0f)
        }
        for (y in floatArrayOf(.42f, .75f, 1.08f)) for ((a, b) in listOf(floatArrayOf(-H, -H) to floatArrayOf(H, -H), floatArrayOf(H, -H) to floatArrayOf(H, H), floatArrayOf(H, H) to floatArrayOf(-H, H), floatArrayOf(-H, H) to floatArrayOf(-H, -H))) {
            val pts = Array(ROPE_N) { i -> val u = i / (ROPE_N - 1f); floatArrayOf(a[0] * .985f + (b[0] - a[0]) * .985f * u, y, a[1] * .985f + (b[1] - a[1]) * .985f * u) }
            ropes += Rope(pts, Array(ROPE_N) { pts[it].copyOf() }, dist(pts[0], pts[1]))
        }
    }
    private fun dist(a: FloatArray, b: FloatArray): Float { val x = b[0] - a[0]; val y = b[1] - a[1]; val z = b[2] - a[2]; return sqrt(x * x + y * y + z * z) }

    fun kick(amount: Float) { for (r in ropes) for (i in 1 until ROPE_N - 1) { val k = sin(i / (ROPE_N - 1f) * PI.toFloat()) * amount
        r.prev[i][0] -= ((Math.random() - .5) * k).toFloat(); r.prev[i][1] -= ((Math.random() - .5) * k * 1.5).toFloat(); r.prev[i][2] -= ((Math.random() - .5) * k).toFloat() } }

    fun step(dt0: Float) {
        val dt = dt0.coerceAtMost(1 / 30f); if (dt <= 0f) return
        for (r in ropes) {
            for (i in 1 until ROPE_N - 1) { val p = r.pts[i]; val q = r.prev[i]
                val vx = (p[0] - q[0]) * .985f; val vy = (p[1] - q[1]) * .985f; val vz = (p[2] - q[2]) * .985f
                q[0] = p[0]; q[1] = p[1]; q[2] = p[2]; p[0] += vx; p[1] += vy - 1.2f * dt * dt; p[2] += vz }
            repeat(6) {
                for (i in 0 until ROPE_N - 1) { val p1 = r.pts[i]; val p2 = r.pts[i + 1]
                    val dx = p2[0] - p1[0]; val dy = p2[1] - p1[1]; val dz = p2[2] - p1[2]; val L = sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(1e-6f); val d = (L - r.rest) / L
                    when { i == 0 -> { p2[0] -= dx * d; p2[1] -= dy * d; p2[2] -= dz * d }
                        i + 1 == ROPE_N - 1 -> { p1[0] += dx * d; p1[1] += dy * d; p1[2] += dz * d }
                        else -> { p1[0] += dx * d * .5f; p1[1] += dy * d * .5f; p1[2] += dz * d * .5f; p2[0] -= dx * d * .5f; p2[1] -= dy * d * .5f; p2[2] -= dz * d * .5f } } }
                for (s in spheres) for (i in 1 until ROPE_N - 1) { val p = r.pts[i]; val dx = p[0] - s[0]; val dy = p[1] - s[1]; val dz = p[2] - s[2]; val L = sqrt(dx * dx + dy * dy + dz * dz)
                    if (L < s[3] && L > 1e-5f) { val k = (s[3] - L) / L; p[0] += dx * k; p[1] += dy * k; p[2] += dz * k } }
            }
        }
    }

    /** The matrix of one rope piece: a thin tube from a to b. */
    fun segment(a: FloatArray, b: FloatArray, out: FloatArray) {
        val dx = b[0] - a[0]; val dy = b[1] - a[1]; val dz = b[2] - a[2]; val L = sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(1e-6f)
        val ux = dx / L; val uy = dy / L; val uz = dz / L
        // a turn that takes "up" onto the rope's direction
        var ax = uz; var az = -ux; val s = sqrt(ax * ax + az * az); val ang = Math.toDegrees(Math.acos(uy.toDouble().coerceIn(-1.0, 1.0))).toFloat()
        Matrix.setIdentityM(out, 0); Matrix.translateM(out, 0, (a[0] + b[0]) / 2, (a[1] + b[1]) / 2, (a[2] + b[2]) / 2)
        if (s > 1e-6f) { ax /= s; az /= s; Matrix.rotateM(out, 0, ang, ax, 0f, az) }
        Matrix.scaleM(out, 0, 1f, L, 1f)
    }
    val ropeMesh = M.cyl(.02f, .02f, 1f, 8)

    private fun matBitmap(face: Typeface?): Bitmap {
        val s = 1024; val b = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888); val c = Canvas(b); val p = Paint(Paint.ANTI_ALIAS_FLAG)
        c.drawColor(0xFF10525A.toInt())
        var k = 1L; p.color = Color.WHITE
        for (i in 0 until 2600) { k = (k * 16807) % 2147483647; p.alpha = ((k % 100) * 255 / 2800).toInt(); c.drawRect(((k shr 3) % s).toFloat(), ((k shr 13) % s).toFloat(), ((k shr 3) % s + 2).toFloat(), ((k shr 13) % s + 2).toFloat(), p) }
        p.alpha = 255; p.style = Paint.Style.STROKE; p.color = 0xD9F4F0E6.toInt(); p.strokeWidth = 10f; c.drawRect(34f, 34f, s - 34f, s - 34f, p)
        p.strokeWidth = 6f; c.drawCircle(s / 2f, s / 2f, 190f, p)
        p.color = 0xBFF3B630.toInt(); p.strokeWidth = 3f
        for (i in 0 until 36) { val a = i / 36.0 * 2 * PI; c.drawLine((s / 2 + cos(a) * 205).toFloat(), (s / 2 + sin(a) * 205).toFloat(), (s / 2 + cos(a) * 240).toFloat(), (s / 2 + sin(a) * 240).toFloat(), p) }
        p.style = Paint.Style.FILL; p.color = 0xEBF3B630.toInt(); p.textSize = 66f; p.textAlign = Paint.Align.CENTER; p.typeface = face ?: Typeface.DEFAULT_BOLD
        c.drawText("RIVETS", s / 2f, s / 2f - 12f, p); c.drawText("& ROPES", s / 2f, s / 2f + 70f, p)
        return b
    }
}
