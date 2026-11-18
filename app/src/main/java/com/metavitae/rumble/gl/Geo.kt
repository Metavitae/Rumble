package com.metavitae.rumble.gl

import android.opengl.GLES20
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Shapes for Rumble's native drawing (the Six Suns GP / Marblation way: camera picture and 3D in one GL picture).
 * Each mesh is plain triangles: position (3), normal (3), texture (2). The shapes match the three.js look page:
 * rounded boxes, tubes, balls, rings and flat cards, so the robots keep their founder-approved look.
 */
class Mesh(data: FloatArray) {
    val count = data.size / 8
    private val buf: FloatBuffer = ByteBuffer.allocateDirect(data.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(data); position(0) }
    private var vbo = 0
    fun bind(aP: Int, aN: Int, aT: Int) {
        if (vbo == 0) { val b = IntArray(1); GLES20.glGenBuffers(1, b, 0); vbo = b[0]; GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vbo); GLES20.glBufferData(GLES20.GL_ARRAY_BUFFER, count * 32, buf, GLES20.GL_STATIC_DRAW) }
        GLES20.glBindBuffer(GLES20.GL_ARRAY_BUFFER, vbo)
        GLES20.glVertexAttribPointer(aP, 3, GLES20.GL_FLOAT, false, 32, 0); GLES20.glEnableVertexAttribArray(aP)
        if (aN >= 0) { GLES20.glVertexAttribPointer(aN, 3, GLES20.GL_FLOAT, false, 32, 12); GLES20.glEnableVertexAttribArray(aN) }
        if (aT >= 0) { GLES20.glVertexAttribPointer(aT, 2, GLES20.GL_FLOAT, false, 32, 24); GLES20.glEnableVertexAttribArray(aT) }
    }
    /** after the GL context is lost (app paused) the buffer must be made again */
    fun lost() { vbo = 0 }
}

object Geo {
    private class B {
        val f = ArrayList<Float>(4096)
        fun v(x: Float, y: Float, z: Float, nx: Float, ny: Float, nz: Float, u: Float, w: Float) { f.add(x); f.add(y); f.add(z); f.add(nx); f.add(ny); f.add(nz); f.add(u); f.add(w) } }
    private fun B.mesh() = Mesh(f.toFloatArray())

    /** A rounded box (the same idea as three.js RoundedBoxGeometry: a box whose edges are rounded by radius r). */
    fun rbox(w: Float, h: Float, d: Float, r0: Float, seg: Int = 3): Mesh {
        val r = min(r0, min(w, min(h, d)) / 2 - 0.001f).coerceAtLeast(0.0005f)
        val ix = w / 2 - r; val iy = h / 2 - r; val iz = d / 2 - r
        val b = B()
        // each face of a cube, subdivided; every point is pulled to the inner box and pushed out by r along its direction
        fun face(ax: Int, sgn: Float) {
            fun pt(a: Float, c: Float): FloatArray {
                val p = FloatArray(3); val u = (ax + 1) % 3; val v = (ax + 2) % 3
                p[ax] = sgn; p[u] = a; p[v] = c
                val q = floatArrayOf(p[0] * (ix + r), p[1] * (iy + r), p[2] * (iz + r))
                val inner = floatArrayOf(q[0].coerceIn(-ix, ix), q[1].coerceIn(-iy, iy), q[2].coerceIn(-iz, iz))
                var dx = q[0] - inner[0]; var dy = q[1] - inner[1]; var dz = q[2] - inner[2]
                val l = sqrt(dx * dx + dy * dy + dz * dz).coerceAtLeast(1e-6f); dx /= l; dy /= l; dz /= l
                return floatArrayOf(inner[0] + dx * r, inner[1] + dy * r, inner[2] + dz * r, dx, dy, dz, (a + 1) / 2, (c + 1) / 2)
            }
            // the grid puts its lines in the rounded bands at the edges (seg each) and two across the flat middle
            val ext = floatArrayOf(ix, iy, iz)
            fun ticks(axis: Int): FloatArray { val k = ext[axis] / (ext[axis] + r); val out = ArrayList<Float>()
                for (i in 0..seg) out.add(-1f + (1 - k) * i / seg); out.add(0f); for (i in 0..seg) out.add(k + (1 - k) * i / seg)
                return out.distinct().toFloatArray() }
            val tu = ticks((ax + 1) % 3); val tv = ticks((ax + 2) % 3)
            for (i in 0 until tu.size - 1) for (j in 0 until tv.size - 1) {
                val p00 = pt(tu[i], tv[j]); val p10 = pt(tu[i + 1], tv[j]); val p01 = pt(tu[i], tv[j + 1]); val p11 = pt(tu[i + 1], tv[j + 1])
                val tri = if (sgn > 0) listOf(p00, p10, p11, p00, p11, p01) else listOf(p00, p11, p10, p00, p01, p11)
                for (p in tri) b.v(p[0], p[1], p[2], p[3], p[4], p[5], p[6], p[7])
            }
        }
        for (ax in 0..2) { face(ax, 1f); face(ax, -1f) }
        return b.mesh()
    }

    fun box(w: Float, h: Float, d: Float) = rbox(w, h, d, 0.0006f, 1)

    /** A tube along y (radius at the top and at the bottom), with flat caps. */
    fun cylinder(rt: Float, rb: Float, h: Float, seg: Int = 24): Mesh {
        val b = B(); val y0 = -h / 2; val y1 = h / 2
        val slope = (rb - rt) / h
        for (i in 0 until seg) {
            val a0 = (i / seg.toFloat() * 2 * PI).toFloat(); val a1 = ((i + 1) / seg.toFloat() * 2 * PI).toFloat()
            val c0 = cos(a0); val s0 = sin(a0); val c1 = cos(a1); val s1 = sin(a1)
            val nl = 1f / sqrt(1 + slope * slope)
            fun side(c: Float, s: Float, r: Float, y: Float, u: Float) = b.v(c * r, y, s * r, c * nl, slope * nl, s * nl, u, (y - y0) / h)
            side(c0, s0, rb, y0, i / seg.toFloat()); side(c1, s1, rb, y0, (i + 1) / seg.toFloat()); side(c1, s1, rt, y1, (i + 1) / seg.toFloat())
            side(c0, s0, rb, y0, i / seg.toFloat()); side(c1, s1, rt, y1, (i + 1) / seg.toFloat()); side(c0, s0, rt, y1, i / seg.toFloat())
            b.v(0f, y1, 0f, 0f, 1f, 0f, .5f, .5f); b.v(c0 * rt, y1, s0 * rt, 0f, 1f, 0f, .5f + c0 / 2, .5f + s0 / 2); b.v(c1 * rt, y1, s1 * rt, 0f, 1f, 0f, .5f + c1 / 2, .5f + s1 / 2)
            b.v(0f, y0, 0f, 0f, -1f, 0f, .5f, .5f); b.v(c1 * rb, y0, s1 * rb, 0f, -1f, 0f, .5f + c1 / 2, .5f + s1 / 2); b.v(c0 * rb, y0, s0 * rb, 0f, -1f, 0f, .5f + c0 / 2, .5f + s0 / 2)
        }
        return b.mesh()
    }

    fun sphere(r: Float, ws: Int = 24, hs: Int = 16): Mesh {
        val b = B()
        fun p(i: Int, j: Int): FloatArray { val th = (j / hs.toFloat() * PI).toFloat(); val ph = (i / ws.toFloat() * 2 * PI).toFloat()
            val x = sin(th) * cos(ph); val y = cos(th); val z = sin(th) * sin(ph); return floatArrayOf(x * r, y * r, z * r, x, y, z, i / ws.toFloat(), j / hs.toFloat()) }
        for (j in 0 until hs) for (i in 0 until ws) {
            val a = p(i, j); val c = p(i + 1, j); val d = p(i + 1, j + 1); val e = p(i, j + 1)
            for (q in listOf(a, d, c, a, e, d)) b.v(q[0], q[1], q[2], q[3], q[4], q[5], q[6], q[7])
        }
        return b.mesh()
    }

    /** A ring lying in the x-y plane (like three.js TorusGeometry): ring radius R, tube radius r. */
    fun torus(R: Float, r: Float, rs: Int = 12, ts: Int = 32): Mesh {
        val b = B()
        fun p(i: Int, j: Int): FloatArray { val u = (i / ts.toFloat() * 2 * PI).toFloat(); val v = (j / rs.toFloat() * 2 * PI).toFloat()
            val cx = cos(u) * R; val cy = sin(u) * R; val nx = cos(v) * cos(u); val ny = cos(v) * sin(u); val nz = sin(v)
            return floatArrayOf(cx + nx * r, cy + ny * r, nz * r, nx, ny, nz, i / ts.toFloat(), j / rs.toFloat()) }
        for (i in 0 until ts) for (j in 0 until rs) {
            val a = p(i, j); val c = p(i + 1, j); val d = p(i + 1, j + 1); val e = p(i, j + 1)
            for (q in listOf(a, c, d, a, d, e)) b.v(q[0], q[1], q[2], q[3], q[4], q[5], q[6], q[7])
        }
        return b.mesh()
    }

    /** A flat card facing +z (w x h), for the flags and the ring mat. */
    fun plane(w: Float, h: Float): Mesh {
        val b = B(); val x = w / 2; val y = h / 2
        b.v(-x, -y, 0f, 0f, 0f, 1f, 0f, 1f); b.v(x, -y, 0f, 0f, 0f, 1f, 1f, 1f); b.v(x, y, 0f, 0f, 0f, 1f, 1f, 0f)
        b.v(-x, -y, 0f, 0f, 0f, 1f, 0f, 1f); b.v(x, y, 0f, 0f, 0f, 1f, 1f, 0f); b.v(-x, y, 0f, 0f, 0f, 1f, 0f, 0f)
        return b.mesh()
    }

    /** A flat disc on the ground (y up), for soft shadows and the aim marker. */
    fun disc(r: Float, seg: Int = 40): Mesh {
        val b = B()
        for (i in 0 until seg) { val a0 = (i / seg.toFloat() * 2 * PI).toFloat(); val a1 = ((i + 1) / seg.toFloat() * 2 * PI).toFloat()
            b.v(0f, 0f, 0f, 0f, 1f, 0f, .5f, .5f); b.v(cos(a1) * r, 0f, sin(a1) * r, 0f, 1f, 0f, .5f + cos(a1) / 2, .5f + sin(a1) / 2); b.v(cos(a0) * r, 0f, sin(a0) * r, 0f, 1f, 0f, .5f + cos(a0) / 2, .5f + sin(a0) / 2) }
        return b.mesh()
    }

    @Suppress("unused") private fun clampf(x: Float, a: Float, b: Float) = max(a, min(b, x))
}
