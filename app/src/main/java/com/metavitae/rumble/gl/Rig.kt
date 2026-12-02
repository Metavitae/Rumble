package com.metavitae.rumble.gl

import android.opengl.Matrix
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** A joint: its place and turn inside its parent, the shapes it carries, the joints below it. Turns are x, then y, then z (three.js "XYZ"). */
class Node(var px: Float = 0f, var py: Float = 0f, var pz: Float = 0f) {
    var rx = 0f; var ry = 0f; var rz = 0f
    var sx = 1f; var sy = 1f; var sz = 1f
    var visible = true
    val kids = ArrayList<Node>()
    val parts = ArrayList<Part>()
    val world = FloatArray(16)
    fun add(n: Node): Node { kids.add(n); return n }
    fun update(parent: FloatArray?) {
        val l = FloatArray(16); Matrix.setIdentityM(l, 0); Matrix.translateM(l, 0, px, py, pz)
        if (rx != 0f) Matrix.rotateM(l, 0, deg(rx), 1f, 0f, 0f)
        if (ry != 0f) Matrix.rotateM(l, 0, deg(ry), 0f, 1f, 0f)
        if (rz != 0f) Matrix.rotateM(l, 0, deg(rz), 0f, 0f, 1f)
        if (sx != 1f || sy != 1f || sz != 1f) Matrix.scaleM(l, 0, sx, sy, sz)
        if (parent == null) System.arraycopy(l, 0, world, 0, 16) else Matrix.multiplyMM(world, 0, parent, 0, l, 0)
        for (k in kids) k.update(world)
    }
    fun pos(out: FloatArray): FloatArray { out[0] = world[12]; out[1] = world[13]; out[2] = world[14]; return out }
    fun local(x: Float, y: Float, z: Float, out: FloatArray): FloatArray { val v = floatArrayOf(x, y, z, 1f); val r = FloatArray(4); Matrix.multiplyMV(r, 0, world, 0, v, 0); out[0] = r[0]; out[1] = r[1]; out[2] = r[2]; return out }
    companion object { fun deg(r: Float) = (r * 180.0 / PI).toFloat() }
}

/** One shape on a joint, placed and turned inside it once. */
class Part(val mesh: Mesh, val mat: Mat, x: Float, y: Float, z: Float, rx: Float, ry: Float, rz: Float, sx: Float = 1f, sy: Float = 1f, sz: Float = 1f) {
    val local = FloatArray(16).also { Matrix.setIdentityM(it, 0); Matrix.translateM(it, 0, x, y, z)
        if (rx != 0f) Matrix.rotateM(it, 0, Node.deg(rx), 1f, 0f, 0f); if (ry != 0f) Matrix.rotateM(it, 0, Node.deg(ry), 0f, 1f, 0f); if (rz != 0f) Matrix.rotateM(it, 0, Node.deg(rz), 0f, 0f, 1f)
        if (sx != 1f || sy != 1f || sz != 1f) Matrix.scaleM(it, 0, sx, sy, sz) }
    var shadow = true
    var hidden = false
    /** 1, 2 or 3: this piece comes off when the robot is down to 75%, 50%, 25% health (looks only). 0 = stays on. */
    var stage = 0
}

/** Robot looks shared by every robot of a team: paint (enamel), and the fixed chrome, gunmetal, gold, eyes, lamps, flag. */
class Looks(paint: Int, flag: Tex) {
    val enamel = Mat.rgb(paint, .12f, .26f, 1f)
    val chrome = Mat.rgb(0xE6EAF0, 1f, .12f)
    val gun = Mat.rgb(0x2A2E38, .75f, .38f)
    val gold = Mat.rgb(0xF0B43C, 1f, .22f)
    val eye = Mat(.11f, .09f, 0f, 0f, .5f, glow = floatArrayOf(1f, .84f, .25f))
    val lamp = Mat(.16f, .05f, 0f, 0f, .5f, glow = floatArrayOf(1f, .54f, .12f))
    val flag = Mat(1f, 1f, 1f, .05f, .5f, tex = flag)
    fun paint(hex: Int) { enamel.r = ((hex shr 16) and 255) / 255f; enamel.g = ((hex shr 8) and 255) / 255f; enamel.b = (hex and 255) / 255f }
}

/** The joint angles of a pose (radians). The same names and numbers as the three.js look page. */
class Pose(val v: FloatArray = FloatArray(K.size)) {
    operator fun get(i: Int) = v[i]
    fun copy() = Pose(v.copyOf())
    companion object {
        val K = listOf("hipsX", "torsoX", "torsoY", "torsoZ", "headX", "headY", "shLx", "shLz", "elLx", "shRx", "shRz", "elRx", "thLx", "thLz", "thRx", "thRz", "knLx", "knRx", "rootZ")
        val I = K.withIndex().associate { it.value to it.index }
        fun of(vararg p: Pair<String, Float>, base: Pose? = null): Pose { val o = base?.copy() ?: Pose(); for ((k, x) in p) o.v[I.getValue(k)] = x; return o }
    }
}

object Poses {
    val guard = Pose.of("torsoX" to .1f, "headX" to .06f, "shLx" to -1.0f, "shLz" to -.14f, "elLx" to -1.95f, "shRx" to -.85f, "shRz" to .14f, "elRx" to -2.05f,
        "thLx" to -.3f, "knLx" to .4f, "thRx" to .15f, "knRx" to .3f, "thLz" to .07f, "thRz" to -.07f)
    private fun g(vararg p: Pair<String, Float>) = Pose.of(*p, base = guard)
    val all = HashMap<String, Pose>()
    init {
        all["guard"] = guard
        all["jabH"] = g("shLx" to -1.72f, "shLz" to -.04f, "elLx" to -.08f, "torsoY" to -.32f, "torsoX" to .16f, "rootZ" to .06f)
        all["jabB"] = g("shLx" to -1.42f, "shLz" to -.04f, "elLx" to -.12f, "torsoY" to -.3f, "torsoX" to .32f, "rootZ" to .08f)
        all["cock"] = g("shRx" to -.55f, "shRz" to -.35f, "elRx" to -2.3f, "torsoY" to -.5f, "torsoX" to .02f, "rootZ" to -.04f, "shLx" to -1.15f, "elLx" to -2.1f)
        all["hayH"] = g("shRx" to -1.72f, "shRz" to .06f, "elRx" to -.1f, "torsoY" to .42f, "torsoX" to .2f, "rootZ" to .05f, "shLx" to -1.1f, "elLx" to -2.15f)
        all["hayB"] = g("shRx" to -1.5f, "shRz" to .08f, "elRx" to -.7f, "torsoY" to .38f, "torsoX" to .36f, "rootZ" to .08f, "knLx" to .5f, "knRx" to .45f)
        all["block"] = g("shLx" to -1.38f, "shLz" to -.32f, "elLx" to -2.45f, "shRx" to -1.38f, "shRz" to .32f, "elRx" to -2.45f, "headX" to .3f, "torsoX" to .2f, "rootZ" to -.03f)
        all["leanL"] = g("torsoZ" to .4f, "torsoX" to -.12f, "hipsX" to .07f, "headX" to -.04f)
        all["leanR"] = g("torsoZ" to -.4f, "torsoX" to -.12f, "hipsX" to -.07f, "headX" to -.04f)
        all["react"] = g("torsoX" to -.34f, "headX" to -.55f, "headY" to .3f, "rootZ" to -.1f, "shLx" to -.6f, "shLz" to .38f, "elLx" to -1.1f, "shRx" to -.6f, "shRz" to -.38f, "elRx" to -1.2f)
        all["stun"] = g("torsoX" to -.2f, "headX" to -.35f, "shLx" to -.45f, "shLz" to .3f, "elLx" to -.9f, "shRx" to -.5f, "shRz" to -.3f, "elRx" to -1.0f, "knLx" to .6f, "knRx" to .5f)
        all["crouch"] = Pose.of("torsoX" to .55f, "headX" to .5f, "shLx" to -.5f, "shLz" to -.55f, "elLx" to -1.75f, "shRx" to -.5f, "shRz" to .55f, "elRx" to -1.75f, "thLx" to -1.05f, "knLx" to 1.7f, "thRx" to -.8f, "knRx" to 1.55f, "thLz" to .1f, "thRz" to -.1f)
        all["hero"] = Pose.of("torsoX" to -.08f, "headX" to -.2f, "shRx" to -2.75f, "shRz" to .12f, "elRx" to -.25f, "shLx" to -1.25f, "shLz" to -.25f, "elLx" to -1.7f, "thLx" to -.38f, "knLx" to .34f, "thRx" to .24f, "knRx" to .18f, "thLz" to .2f, "thRz" to -.2f)
        // each robot its own entrance and victory (founder, Nov 19), the same for its Round and Square
        all["heroTank"] = Pose.of("torsoX" to .12f, "headX" to .05f, "shLx" to -1.35f, "shLz" to -.32f, "elLx" to -1.5f, "shRx" to -1.35f, "shRz" to .32f, "elRx" to -1.5f,
            "thLx" to -.35f, "knLx" to .5f, "thRx" to .15f, "knRx" to .45f, "thLz" to .24f, "thRz" to -.24f)
        all["victoryTank"] = Pose.of("torsoX" to -.05f, "headX" to -.2f, "shLx" to -1.55f, "shLz" to .75f, "elLx" to -1.85f, "shRx" to -1.55f, "shRz" to -.75f, "elRx" to -1.85f,
            "thLx" to -.3f, "knLx" to .45f, "thRx" to .2f, "knRx" to .4f, "thLz" to .28f, "thRz" to -.28f)
        all["heroRocket"] = Pose.of("torsoX" to -.12f, "headX" to -.35f, "shRx" to -2.5f, "shRz" to -.15f, "elRx" to -.1f, "shLx" to -.2f, "shLz" to .45f, "elLx" to -1.2f,
            "thLx" to -.2f, "knLx" to .2f, "thRx" to .1f, "knRx" to .1f)
        all["victorySq"] = Pose.of("torsoX" to -.2f, "headX" to -.42f, "shLx" to -2.7f, "shLz" to .5f, "elLx" to -.25f, "shRx" to -2.7f, "shRz" to -.5f, "elRx" to -.25f,
            "thLx" to -.3f, "knLx" to .3f, "thRx" to .2f, "knRx" to .2f, "thLz" to .22f, "thRz" to -.22f)
        all["victory"] = Pose.of("torsoX" to -.14f, "headX" to -.32f, "shRx" to -2.95f, "shRz" to -.05f, "elRx" to -.15f, "shLx" to -.35f, "shLz" to .8f, "elLx" to -.7f, "thLx" to -.22f, "knLx" to .22f, "thRx" to .16f, "knRx" to .16f, "thLz" to .15f, "thRz" to -.15f)
        for (k in listOf("jabH", "jabB", "cock", "hayH", "hayB")) all[k + "M"] = mirror(all.getValue(k))
    }
    /** the other hand: arms swapped, the twist the other way; legs keep their stance */
    fun mirror(p: Pose): Pose {
        val o = p.copy()
        fun s(a: String): Float = p[Pose.I.getValue(a)]
        fun set(a: String, x: Float) { o.v[Pose.I.getValue(a)] = x }
        set("shLx", s("shRx")); set("shRx", s("shLx")); set("shLz", -s("shRz")); set("shRz", -s("shLz")); set("elLx", s("elRx")); set("elRx", s("elLx"))
        set("torsoY", -s("torsoY")); set("torsoZ", -s("torsoZ")); set("hipsX", -s("hipsX")); set("headY", -s("headY")); return o }
}

private fun ease(x0: Float): Float { val x = x0.coerceIn(0f, 1f); return x * x * (3 - 2 * x) }
private fun envW(u: Float, pk: Float): Float { if (u <= 0f || u >= 1f) return 0f; if (u < pk) return ease(u / pk).pow(.8f); val h = min(.92f, pk + .12f); if (u < h) return 1f; return 1 - ease((u - h) / (1 - h)) }
private fun legDrop(th: Float, tz: Float, kn: Float) = .04f + cos(tz) * (.42f * cos(th) + .40f * cos(th + kn)) + .10f

/** A robot: one of the two original 70s designs on the same skeleton (so both are equal), driven by the fight. */
class Robot(val id: Int, var homeX: Float, val facing: Int, var model: Int, val looks: Looks) {
    var root = Node(); lateinit var pivot: Node; lateinit var hips: Node; lateinit var torso: Node; lateinit var head: Node
    lateinit var shL: Node; lateinit var shR: Node; lateinit var elL: Node; lateinit var elR: Node; lateinit var fiL: Node; lateinit var fiR: Node
    lateinit var thL: Node; lateinit var thR: Node; lateinit var knL: Node; lateinit var knR: Node; lateinit var anL: Node; lateinit var anR: Node
    var base = "guard"; var drive: String? = null; var driveW = 0f; var k = 26f; var bobAmp = 1f; var bobY = 0f
    var cur = Poses.guard.copy()
    var eye = 1f; var eyeTarget = 1f
    var posX = homeX; var posZ = 0f; var yaw = if (facing > 0) (PI / 2).toFloat() else (-PI / 2).toFloat()
    private var act: Act? = null
    // ---- 12-01 "less robotic", founder picked LOOSE AND BOUNCY: every joint is a spring that overshoots and settles.
    //      Arms are quick and rubbery, the torso follows, the head lags and nods last (overlapping action).
    private val vel = FloatArray(Pose.K.size)
    //                         hipsX torsoX torsoY torsoZ headX headY shLx shLz elLx shRx shRz elRx thLx thLz thRx thRz knLx knRx rootZ
    private val quick = floatArrayOf(.55f, .62f, .66f, .58f, .44f, .40f, 1.0f, .9f, .95f, 1.0f, .9f, .95f, .72f, .7f, .72f, .7f, .75f, .75f, .62f)
    private val bounce = floatArrayOf(.42f, .34f, .32f, .30f, .24f, .26f, .40f, .36f, .28f, .40f, .36f, .28f, .55f, .5f, .55f, .5f, .5f, .5f, .38f)
    /** the cartoon squash of a blow: >0 = squashed, springs back through a stretch */
    private var sq = 0f; private var sqV = 0f
    /** a blow lands on this robot: squash, a wobble, and the head (or the body) jolts */
    fun hit(power: Float, head: Boolean) {
        if (rag != null) return
        sqV += power * 7f
        val I = Pose.I
        if (head) { vel[I.getValue("headX")] -= power * 11f; vel[I.getValue("headY")] += (if (Math.random() < .5) -1 else 1) * power * 6f; vel[I.getValue("torsoX")] -= power * 4f }
        else { vel[I.getValue("torsoX")] += power * 7f; vel[I.getValue("headX")] += power * 5f }
        vel[I.getValue("torsoZ")] += ((Math.random() - .5) * 8 * power).toFloat()
        vel[I.getValue("rootZ")] -= power * 1.6f
    }
    private class Act(val pose: String, val dur: Float, val pk: Float, val weight: Float) { var t = 0f }
    var rag: Rag? = null
    class Rag(var theta: Float, var om: Float, val roll: Float, val slide: Float) { var landed = false; var bounces = 0; var rest = 0f; val v = FloatArray(Pose.K.size); var T = Pose(); var onLand: (() -> Unit)? = null }
    var feet: Array<FloatArray>? = null
    private val steps = arrayOfNulls<FloatArray>(2)   // from x, z, to x, z, t
    private var stepWait = 0f

    init { build() }

    private fun allNodes(n: Node, out: ArrayList<Node>): ArrayList<Node> { out.add(n); for (k in n.kids) allNodes(k, out); return out }
    var lostStage = 0
    /** The pieces of this damage stage come off: each with its matrix (ring units) at this moment. */
    fun breakOff(stage: Int): List<Pair<Part, FloatArray>> {
        val out = ArrayList<Pair<Part, FloatArray>>()
        for (n in allNodes(root, ArrayList())) for (pt in n.parts) if (pt.stage == stage && !pt.hidden) {
            pt.hidden = true; val m = FloatArray(16); Matrix.multiplyMM(m, 0, n.world, 0, pt.local, 0); out.add(pt to m) }
        return out
    }
    fun reset() { vel.fill(0f); sq = 0f; sqV = 0f; lostStage = 0; for (n in allNodes(root, ArrayList())) for (pt in n.parts) pt.hidden = false; rag = null; act = null; base = "guard"; drive = null; k = 26f; bobAmp = 1f; cur = Poses.guard.copy(); eye = 1f; eyeTarget = 1f
        posX = homeX; posZ = 0f; yaw = if (facing > 0) (PI / 2).toFloat() else (-PI / 2).toFloat(); feet = null; steps[0] = null; steps[1] = null; pivot.rx = 0f; pivot.rz = 0f; apply() }
    fun changeModel(m: Int) { if (m == model) return; model = m; build(); reset() }
    fun play(pose: String, dur: Float, pk: Float, weight: Float = 1f) { act = Act(pose, dur, pk, weight) }

    private fun p(n: Node, mesh: Mesh, mat: Mat, x: Float = 0f, y: Float = 0f, z: Float = 0f, rx: Float = 0f, ry: Float = 0f, rz: Float = 0f, sx: Float = 1f, sy: Float = 1f, sz: Float = 1f): Part {
        val part = Part(mesh, mat, x, y, z, rx, ry, rz, sx, sy, sz); n.parts.add(part); return part }

    private fun build() {
        root = Node(homeX, 0f, 0f); root.ry = yaw
        pivot = root.add(Node(0f, 0f, -.17f)); val body = pivot.add(Node(0f, 0f, .17f))
        when (model) { 1 -> buildSquare(body); 2 -> buildTankRound(body); 3 -> buildTankSquare(body); 4 -> buildRocketRound(body); 5 -> buildRocketSquare(body); else -> buildRound(body) }
    }

    private fun buildTankRound(body: Node) {
        val m = looks
        hips = body.add(Node())
        for (s in intArrayOf(1, -1)) { val th = hips.add(Node(s * .14f, -.04f, 0f)); val kn = th.add(Node(0f, -.42f, 0f)); val an = kn.add(Node(0f, -.40f, 0f))
            if (s > 0) { thL = th; knL = kn; anL = an } else { thR = th; knR = kn; anR = an } }
        torso = hips.add(Node(0f, .07f, 0f)); val chest = torso.add(Node(0f, .2f, 0f)); head = chest.add(Node(0f, .49f, 0f))
        for (s in intArrayOf(1, -1)) { val sh = chest.add(Node(s * 0.57f, .3f, 0f)); val el = sh.add(Node(0f, -.34f, 0f)); val fi = el.add(Node(0f, -.41f, 0f))
            if (s > 0) { shL = sh; elL = el; fiL = fi } else { shR = sh; elR = el; fiR = fi } }
        p(hips, M.rb(0.56f, 0.2f, 0.34f, 0.056f), m.gun, 0f, -0.02f, 0f, 0f, 0f, 0f)
        p(hips, M.rb(0.6f, 0.06f, 0.36f, 0.0168f), m.chrome, 0f, 0.08f, 0f, 0f, 0f, 0f)
        p(hips, M.rb(0.2f, 0.16f, 0.05f, 0.014f), m.enamel, 0f, -0.02f, 0.18f, 0f, 0f, 0f)
        p(thL, M.cyl(0.08f, 0.08f, 0.2f, 16), m.gun, 0f, -0.1f, 0f, 0f, 0f, 0f)
        p(thL, M.rb(0.24f, 0.28f, 0.26f, 0.0672f), m.enamel, 0f, -0.27f, 0.005f, 0f, 0f, 0f)
        p(knL, M.sph(0.08f, 20, 14), m.gun, 0f, 0f, 0f, 0f, 0f, 0f)
        p(knL, M.rb(0.18f, 0.12f, 0.08f, 0.0224f), m.chrome, 0f, 0f, 0.13f, 0f, 0f, 0f)
        p(knL, M.rb(0.26f, 0.36f, 0.28f, 0.0728f), m.enamel, 0f, -0.21f, 0f, 0f, 0f, 0f)
        p(knL, M.sph(0.017f, 20, 14), m.chrome, 0.07f, -0.12f, 0.145f, 0f, 0f, 0f)
        p(knL, M.sph(0.017f, 20, 14), m.chrome, -0.07f, -0.12f, 0.145f, 0f, 0f, 0f)
        p(anL, M.rb(0.32f, 0.14f, 0.44f, 0.0392f), m.enamel, 0f, -0.04f, 0.06f, 0f, 0f, 0f)
        p(anL, M.rb(0.3f, 0.06f, 0.12f, 0.0168f), m.chrome, 0f, -0.06f, 0.25f, 0f, 0f, 0f)
        p(thR, M.cyl(0.08f, 0.08f, 0.2f, 16), m.gun, 0f, -0.1f, 0f, 0f, 0f, 0f)
        p(thR, M.rb(0.24f, 0.28f, 0.26f, 0.0672f), m.enamel, 0f, -0.27f, 0.005f, 0f, 0f, 0f)
        p(knR, M.sph(0.08f, 20, 14), m.gun, 0f, 0f, 0f, 0f, 0f, 0f)
        p(knR, M.rb(0.18f, 0.12f, 0.08f, 0.0224f), m.chrome, 0f, 0f, 0.13f, 0f, 0f, 0f)
        p(knR, M.rb(0.26f, 0.36f, 0.28f, 0.0728f), m.enamel, 0f, -0.21f, 0f, 0f, 0f, 0f)
        p(knR, M.sph(0.017f, 20, 14), m.chrome, 0.07f, -0.12f, 0.145f, 0f, 0f, 0f)
        p(knR, M.sph(0.017f, 20, 14), m.chrome, -0.07f, -0.12f, 0.145f, 0f, 0f, 0f)
        p(anR, M.rb(0.32f, 0.14f, 0.44f, 0.0392f), m.enamel, 0f, -0.04f, 0.06f, 0f, 0f, 0f)
        p(anR, M.rb(0.3f, 0.06f, 0.12f, 0.0168f), m.chrome, 0f, -0.06f, 0.25f, 0f, 0f, 0f)
        p(torso, M.cyl(0.19f, 0.19f, 0.06f, 24), m.gun, 0f, 0.05f, 0f, 0f, 0f, 0f)
        p(torso, M.cyl(0.19f, 0.19f, 0.06f, 24), m.gun, 0f, 0.12f, 0f, 0f, 0f, 0f)
        p(chest, M.rb(0.76f, 0.46f, 0.44f, 0.1232f), m.enamel, 0f, 0.22f, 0f, 0f, 0f, 0f)
        p(chest, M.rb(0.8f, 0.08f, 0.46f, 0.0224f), m.chrome, 0f, 0.43f, 0f, 0f, 0f, 0f)
        p(chest, M.rb(0.32f, 0.03f, 0.02f, 0.0056f), m.gun, 0f, 0.1f, 0.225f, 0f, 0f, 0f).apply { stage = 3 }
        p(chest, M.rb(0.32f, 0.03f, 0.02f, 0.0056f), m.gun, 0f, 0.145f, 0.225f, 0f, 0f, 0f).apply { stage = 3 }
        p(chest, M.rb(0.32f, 0.03f, 0.02f, 0.0056f), m.gun, 0f, 0.19f, 0.225f, 0f, 0f, 0f).apply { stage = 3 }
        p(chest, M.rb(0.32f, 0.03f, 0.02f, 0.0056f), m.gun, 0f, 0.235f, 0.225f, 0f, 0f, 0f).apply { stage = 3 }
        p(chest, M.cyl(0.08f, 0.08f, 0.05f, 28), m.lamp, 0f, 0.32f, 0.222f, 1.5708f, 0f, 0f).apply { stage = 3 }
        p(chest, M.sph(0.02f, 20, 14), m.chrome, 0.33f, 0.05f, 0.225f, 0f, 0f, 0f)
        p(chest, M.sph(0.02f, 20, 14), m.chrome, 0.33f, 0.37f, 0.225f, 0f, 0f, 0f)
        p(chest, M.sph(0.02f, 20, 14), m.chrome, -0.33f, 0.05f, 0.225f, 0f, 0f, 0f)
        p(chest, M.sph(0.02f, 20, 14), m.chrome, -0.33f, 0.37f, 0.225f, 0f, 0f, 0f)
        p(chest, M.rb(0.5f, 0.32f, 0.14f, 0.0392f), m.gun, 0f, 0.24f, -0.28f, 0f, 0f, 0f)
        p(chest, M.cyl(0.035f, 0.035f, 0.2f, 12), m.chrome, 0.16f, 0.47f, -0.28f, 0f, 0f, 0f)
        p(chest, M.cyl(0.035f, 0.035f, 0.2f, 12), m.chrome, -0.16f, 0.47f, -0.28f, 0f, 0f, 0f)
        p(chest, M.rb(0.2f, 0.07f, 0.18f, 0.0196f), m.gun, 0f, 0.47f, 0f, 0f, 0f, 0f)
        p(head, M.rb(0.34f, 0.2f, 0.32f, 0.056f), m.enamel, 0f, 0.1f, 0f, 0f, 0f, 0f)
        p(head, M.rb(0.32f, 0.08f, 0.03f, 0.01f), m.gun, 0f, 0.12f, 0.158f, 0f, 0f, 0f)
        p(head, M.rb(0.28f, 0.035f, 0.02f, 0.008f), m.eye, 0f, 0.12f, 0.172f, 0f, 0f, 0f)
        p(head, M.rb(0.24f, 0.06f, 0.04f, 0.0112f), m.chrome, 0f, 0.03f, 0.16f, 0f, 0f, 0f)
        p(head, M.rb(0.08f, 0.05f, 0.26f, 0.014f), m.chrome, 0f, 0.22f, 0f, 0f, 0f, 0f).apply { stage = 1 }
        p(head, M.cyl(0.05f, 0.05f, 0.04f, 20), m.gold, 0.18f, 0.1f, 0f, 0f, 0f, 1.5708f)
        p(head, M.cyl(0.05f, 0.05f, 0.04f, 20), m.gold, -0.18f, 0.1f, 0f, 0f, 0f, 1.5708f).apply { stage = 1 }
        p(shL, M.sph(0.17f, 20, 14), m.enamel, 0.05f, 0.06f, 0f, 0f, 0f, 0f, 1.1f, 0.85f, 1f).apply { stage = 2 }
        p(shL, M.tor(0.155f, 0.02f, 10, 32), m.chrome, 0.05f, 0.06f, 0f, 0f, 1.5708f, 0f).apply { stage = 2 }
        p(shL, M.pl(0.13f, 0.078f), m.flag, 0.245f, 0.05f, 0f, 0f, 1.5708f, 0f).apply { stage = 2; shadow = false }
        p(shL, M.cyl(0.075f, 0.075f, 0.3f, 16), m.gun, 0f, -0.17f, 0f, 0f, 0f, 0f)
        p(elL, M.sph(0.085f, 20, 14), m.chrome, 0f, 0f, 0f, 0f, 0f, 0f)
        p(elL, M.cyl(0.1f, 0.14f, 0.32f, 24), m.enamel, 0f, -0.21f, 0f, 0f, 0f, 0f)
        p(elL, M.tor(0.138f, 0.02f, 10, 32), m.chrome, 0f, -0.34f, 0f, 1.5708f, 0f, 0f)
        p(fiL, M.rb(0.22f, 0.19f, 0.22f, 0.0532f), m.gun, 0f, 0f, 0f, 0f, 0f, 0f)
        p(fiL, M.rb(0.23f, 0.05f, 0.12f, 0.014f), m.chrome, 0f, -0.07f, 0.06f, 0f, 0f, 0f)
        p(shR, M.sph(0.17f, 20, 14), m.enamel, -0.05f, 0.06f, 0f, 0f, 0f, 0f, 1.1f, 0.85f, 1f)
        p(shR, M.tor(0.155f, 0.02f, 10, 32), m.chrome, -0.05f, 0.06f, 0f, 0f, 1.5708f, 0f)
        p(shR, M.pl(0.13f, 0.078f), m.flag, -0.245f, 0.05f, 0f, 0f, -1.5708f, 0f).apply { shadow = false }
        p(shR, M.cyl(0.075f, 0.075f, 0.3f, 16), m.gun, 0f, -0.17f, 0f, 0f, 0f, 0f)
        p(elR, M.sph(0.085f, 20, 14), m.chrome, 0f, 0f, 0f, 0f, 0f, 0f)
        p(elR, M.cyl(0.1f, 0.14f, 0.32f, 24), m.enamel, 0f, -0.21f, 0f, 0f, 0f, 0f)
        p(elR, M.tor(0.138f, 0.02f, 10, 32), m.chrome, 0f, -0.34f, 0f, 1.5708f, 0f, 0f)
        p(fiR, M.rb(0.22f, 0.19f, 0.22f, 0.0532f), m.gun, 0f, 0f, 0f, 0f, 0f, 0f)
        p(fiR, M.rb(0.23f, 0.05f, 0.12f, 0.014f), m.chrome, 0f, -0.07f, 0.06f, 0f, 0f, 0f)
    }

    private fun buildTankSquare(body: Node) {
        val m = looks
        hips = body.add(Node())
        for (s in intArrayOf(1, -1)) { val th = hips.add(Node(s * .14f, -.04f, 0f)); val kn = th.add(Node(0f, -.42f, 0f)); val an = kn.add(Node(0f, -.40f, 0f))
            if (s > 0) { thL = th; knL = kn; anL = an } else { thR = th; knR = kn; anR = an } }
        torso = hips.add(Node(0f, .07f, 0f)); val chest = torso.add(Node(0f, .2f, 0f)); head = chest.add(Node(0f, .49f, 0f))
        for (s in intArrayOf(1, -1)) { val sh = chest.add(Node(s * 0.53f, .3f, 0f)); val el = sh.add(Node(0f, -.34f, 0f)); val fi = el.add(Node(0f, -.41f, 0f))
            if (s > 0) { shL = sh; elL = el; fiL = fi } else { shR = sh; elR = el; fiR = fi } }
        p(hips, M.rb(0.56f, 0.2f, 0.34f, 0.012f), m.gun, 0f, -0.02f, 0f, 0f, 0f, 0f)
        p(hips, M.rb(0.6f, 0.06f, 0.36f, 0.012f), m.chrome, 0f, 0.08f, 0f, 0f, 0f, 0f)
        p(hips, M.rb(0.2f, 0.16f, 0.05f, 0.012f), m.enamel, 0f, -0.02f, 0.18f, 0f, 0f, 0f)
        p(thL, M.cyl(0.08f, 0.08f, 0.2f, 16), m.gun, 0f, -0.1f, 0f, 0f, 0f, 0f)
        p(thL, M.rb(0.24f, 0.28f, 0.26f, 0.012f), m.enamel, 0f, -0.27f, 0.005f, 0f, 0f, 0f)
        p(knL, M.sph(0.08f, 20, 14), m.gun, 0f, 0f, 0f, 0f, 0f, 0f)
        p(knL, M.rb(0.18f, 0.12f, 0.08f, 0.012f), m.chrome, 0f, 0f, 0.13f, 0f, 0f, 0f)
        p(knL, M.rb(0.26f, 0.36f, 0.28f, 0.012f), m.enamel, 0f, -0.21f, 0f, 0f, 0f, 0f)
        p(knL, M.sph(0.017f, 20, 14), m.chrome, 0.07f, -0.12f, 0.145f, 0f, 0f, 0f)
        p(knL, M.sph(0.017f, 20, 14), m.chrome, -0.07f, -0.12f, 0.145f, 0f, 0f, 0f)
        p(anL, M.rb(0.32f, 0.14f, 0.44f, 0.012f), m.enamel, 0f, -0.04f, 0.06f, 0f, 0f, 0f)
        p(anL, M.rb(0.3f, 0.06f, 0.12f, 0.012f), m.chrome, 0f, -0.06f, 0.25f, 0f, 0f, 0f)
        p(thR, M.cyl(0.08f, 0.08f, 0.2f, 16), m.gun, 0f, -0.1f, 0f, 0f, 0f, 0f)
        p(thR, M.rb(0.24f, 0.28f, 0.26f, 0.012f), m.enamel, 0f, -0.27f, 0.005f, 0f, 0f, 0f)
        p(knR, M.sph(0.08f, 20, 14), m.gun, 0f, 0f, 0f, 0f, 0f, 0f)
        p(knR, M.rb(0.18f, 0.12f, 0.08f, 0.012f), m.chrome, 0f, 0f, 0.13f, 0f, 0f, 0f)
        p(knR, M.rb(0.26f, 0.36f, 0.28f, 0.012f), m.enamel, 0f, -0.21f, 0f, 0f, 0f, 0f)
        p(knR, M.sph(0.017f, 20, 14), m.chrome, 0.07f, -0.12f, 0.145f, 0f, 0f, 0f)
        p(knR, M.sph(0.017f, 20, 14), m.chrome, -0.07f, -0.12f, 0.145f, 0f, 0f, 0f)
        p(anR, M.rb(0.32f, 0.14f, 0.44f, 0.012f), m.enamel, 0f, -0.04f, 0.06f, 0f, 0f, 0f)
        p(anR, M.rb(0.3f, 0.06f, 0.12f, 0.012f), m.chrome, 0f, -0.06f, 0.25f, 0f, 0f, 0f)
        p(torso, M.rb(0.36f, 0.06f, 0.28f, 0.012f), m.gun, 0f, 0.05f, 0f, 0f, 0f, 0f)
        p(torso, M.rb(0.36f, 0.06f, 0.28f, 0.012f), m.gun, 0f, 0.12f, 0f, 0f, 0f, 0f)
        p(chest, M.rb(0.76f, 0.46f, 0.44f, 0.012f), m.enamel, 0f, 0.22f, 0f, 0f, 0f, 0f)
        p(chest, M.rb(0.8f, 0.08f, 0.46f, 0.012f), m.chrome, 0f, 0.43f, 0f, 0f, 0f, 0f)
        p(chest, M.rb(0.32f, 0.03f, 0.02f, 0.012f), m.gun, 0f, 0.1f, 0.225f, 0f, 0f, 0f).apply { stage = 3 }
        p(chest, M.rb(0.32f, 0.03f, 0.02f, 0.012f), m.gun, 0f, 0.145f, 0.225f, 0f, 0f, 0f).apply { stage = 3 }
        p(chest, M.rb(0.32f, 0.03f, 0.02f, 0.012f), m.gun, 0f, 0.19f, 0.225f, 0f, 0f, 0f).apply { stage = 3 }
        p(chest, M.rb(0.32f, 0.03f, 0.02f, 0.012f), m.gun, 0f, 0.235f, 0.225f, 0f, 0f, 0f).apply { stage = 3 }
        p(chest, M.rb(0.18f, 0.07f, 0.05f, 0.012f), m.lamp, 0f, 0.32f, 0.222f, 0f, 0f, 0f).apply { stage = 3 }
        p(chest, M.sph(0.02f, 20, 14), m.chrome, 0.33f, 0.05f, 0.225f, 0f, 0f, 0f)
        p(chest, M.sph(0.02f, 20, 14), m.chrome, 0.33f, 0.37f, 0.225f, 0f, 0f, 0f)
        p(chest, M.sph(0.02f, 20, 14), m.chrome, -0.33f, 0.05f, 0.225f, 0f, 0f, 0f)
        p(chest, M.sph(0.02f, 20, 14), m.chrome, -0.33f, 0.37f, 0.225f, 0f, 0f, 0f)
        p(chest, M.rb(0.5f, 0.32f, 0.14f, 0.012f), m.gun, 0f, 0.24f, -0.28f, 0f, 0f, 0f)
        p(chest, M.cyl(0.035f, 0.035f, 0.2f, 12), m.chrome, 0.16f, 0.47f, -0.28f, 0f, 0f, 0f)
        p(chest, M.cyl(0.035f, 0.035f, 0.2f, 12), m.chrome, -0.16f, 0.47f, -0.28f, 0f, 0f, 0f)
        p(chest, M.rb(0.2f, 0.07f, 0.18f, 0.012f), m.gun, 0f, 0.47f, 0f, 0f, 0f, 0f)
        p(head, M.rb(0.34f, 0.2f, 0.32f, 0.012f), m.enamel, 0f, 0.1f, 0f, 0f, 0f, 0f)
        p(head, M.rb(0.32f, 0.08f, 0.03f, 0.01f), m.gun, 0f, 0.12f, 0.158f, 0f, 0f, 0f)
        p(head, M.rb(0.28f, 0.035f, 0.02f, 0.008f), m.eye, 0f, 0.12f, 0.172f, 0f, 0f, 0f)
        p(head, M.rb(0.24f, 0.06f, 0.04f, 0.012f), m.chrome, 0f, 0.03f, 0.16f, 0f, 0f, 0f)
        p(head, M.rb(0.08f, 0.05f, 0.26f, 0.012f), m.chrome, 0f, 0.22f, 0f, 0f, 0f, 0f).apply { stage = 1 }
        p(head, M.cyl(0.05f, 0.05f, 0.04f, 20), m.gold, 0.18f, 0.1f, 0f, 0f, 0f, 1.5708f)
        p(head, M.cyl(0.05f, 0.05f, 0.04f, 20), m.gold, -0.18f, 0.1f, 0f, 0f, 0f, 1.5708f).apply { stage = 1 }
        p(shL, M.rb(0.3f, 0.22f, 0.32f, 0.012f), m.enamel, 0.06f, 0.06f, 0f, 0f, 0f, 0f).apply { stage = 2 }
        p(shL, M.rb(0.31f, 0.035f, 0.33f, 0.012f), m.chrome, 0.06f, 0.15f, 0f, 0f, 0f, 0f).apply { stage = 2 }
        p(shL, M.pl(0.13f, 0.078f), m.flag, 0.214f, 0.05f, 0f, 0f, 1.5708f, 0f).apply { stage = 2; shadow = false }
        p(shL, M.cyl(0.075f, 0.075f, 0.3f, 16), m.gun, 0f, -0.17f, 0f, 0f, 0f, 0f)
        p(elL, M.sph(0.085f, 20, 14), m.chrome, 0f, 0f, 0f, 0f, 0f, 0f)
        p(elL, M.rb(0.23f, 0.3f, 0.23f, 0.012f), m.enamel, 0f, -0.21f, 0f, 0f, 0f, 0f)
        p(elL, M.rb(0.24f, 0.03f, 0.24f, 0.012f), m.chrome, 0f, -0.09f, 0f, 0f, 0f, 0f)
        p(elL, M.rb(0.24f, 0.03f, 0.24f, 0.012f), m.chrome, 0f, -0.31f, 0f, 0f, 0f, 0f)
        p(fiL, M.rb(0.22f, 0.19f, 0.22f, 0.012f), m.gun, 0f, 0f, 0f, 0f, 0f, 0f)
        p(fiL, M.rb(0.23f, 0.05f, 0.12f, 0.012f), m.chrome, 0f, -0.07f, 0.06f, 0f, 0f, 0f)
        p(shR, M.rb(0.3f, 0.22f, 0.32f, 0.012f), m.enamel, -0.06f, 0.06f, 0f, 0f, 0f, 0f)
        p(shR, M.rb(0.31f, 0.035f, 0.33f, 0.012f), m.chrome, -0.06f, 0.15f, 0f, 0f, 0f, 0f)
        p(shR, M.pl(0.13f, 0.078f), m.flag, -0.214f, 0.05f, 0f, 0f, -1.5708f, 0f).apply { shadow = false }
        p(shR, M.cyl(0.075f, 0.075f, 0.3f, 16), m.gun, 0f, -0.17f, 0f, 0f, 0f, 0f)
        p(elR, M.sph(0.085f, 20, 14), m.chrome, 0f, 0f, 0f, 0f, 0f, 0f)
        p(elR, M.rb(0.23f, 0.3f, 0.23f, 0.012f), m.enamel, 0f, -0.21f, 0f, 0f, 0f, 0f)
        p(elR, M.rb(0.24f, 0.03f, 0.24f, 0.012f), m.chrome, 0f, -0.09f, 0f, 0f, 0f, 0f)
        p(elR, M.rb(0.24f, 0.03f, 0.24f, 0.012f), m.chrome, 0f, -0.31f, 0f, 0f, 0f, 0f)
        p(fiR, M.rb(0.22f, 0.19f, 0.22f, 0.012f), m.gun, 0f, 0f, 0f, 0f, 0f, 0f)
        p(fiR, M.rb(0.23f, 0.05f, 0.12f, 0.012f), m.chrome, 0f, -0.07f, 0.06f, 0f, 0f, 0f)
    }

    private fun buildRocketRound(body: Node) {
        val m = looks
        hips = body.add(Node())
        for (s in intArrayOf(1, -1)) { val th = hips.add(Node(s * .14f, -.04f, 0f)); val kn = th.add(Node(0f, -.42f, 0f)); val an = kn.add(Node(0f, -.40f, 0f))
            if (s > 0) { thL = th; knL = kn; anL = an } else { thR = th; knR = kn; anR = an } }
        torso = hips.add(Node(0f, .07f, 0f)); val chest = torso.add(Node(0f, .2f, 0f)); head = chest.add(Node(0f, .49f, 0f))
        for (s in intArrayOf(1, -1)) { val sh = chest.add(Node(s * 0.5f, .3f, 0f)); val el = sh.add(Node(0f, -.34f, 0f)); val fi = el.add(Node(0f, -.41f, 0f))
            if (s > 0) { shL = sh; elL = el; fiL = fi } else { shR = sh; elR = el; fiR = fi } }
        p(hips, M.cyl(0.2f, 0.16f, 0.18f, 24), m.gun, 0f, -0.02f, 0f, 0f, 0f, 0f)
        p(hips, M.tor(0.2f, 0.025f, 10, 32), m.chrome, 0f, 0.07f, 0f, 1.5708f, 0f, 0f)
        p(thL, M.cyl(0.06f, 0.06f, 0.18f, 14), m.gun, 0f, -0.06f, 0f, 0f, 0f, 0f)
        p(thL, M.cyl(0.09f, 0.075f, 0.3f, 20), m.enamel, 0f, -0.24f, 0f, 0f, 0f, 0f)
        p(knL, M.sph(0.07f, 20, 14), m.chrome, 0f, 0f, 0f, 0f, 0f, 0f)
        p(knL, M.cyl(0.08f, 0.11f, 0.32f, 20), m.enamel, 0f, -0.2f, 0f, 0f, 0f, 0f)
        p(knL, M.rb(0.02f, 0.18f, 0.12f, 0.006f), m.chrome, 0f, -0.2f, -0.12f, 0f, 0f, 0f)
        p(anL, M.cyl(0.1f, 0.15f, 0.14f, 24), m.gun, 0f, -0.05f, 0.02f, 0f, 0f, 0f)
        p(anL, M.tor(0.14f, 0.02f, 10, 32), m.chrome, 0f, -0.11f, 0.02f, 1.5708f, 0f, 0f)
        p(anL, M.sph(0.085f, 20, 14), m.enamel, 0f, -0.06f, 0.15f, 0f, 0f, 0f, 1f, 0.7f, 1.2f)
        p(thR, M.cyl(0.06f, 0.06f, 0.18f, 14), m.gun, 0f, -0.06f, 0f, 0f, 0f, 0f)
        p(thR, M.cyl(0.09f, 0.075f, 0.3f, 20), m.enamel, 0f, -0.24f, 0f, 0f, 0f, 0f)
        p(knR, M.sph(0.07f, 20, 14), m.chrome, 0f, 0f, 0f, 0f, 0f, 0f)
        p(knR, M.cyl(0.08f, 0.11f, 0.32f, 20), m.enamel, 0f, -0.2f, 0f, 0f, 0f, 0f)
        p(knR, M.rb(0.02f, 0.18f, 0.12f, 0.006f), m.chrome, 0f, -0.2f, -0.12f, 0f, 0f, 0f)
        p(anR, M.cyl(0.1f, 0.15f, 0.14f, 24), m.gun, 0f, -0.05f, 0.02f, 0f, 0f, 0f)
        p(anR, M.tor(0.14f, 0.02f, 10, 32), m.chrome, 0f, -0.11f, 0.02f, 1.5708f, 0f, 0f)
        p(anR, M.sph(0.085f, 20, 14), m.enamel, 0f, -0.06f, 0.15f, 0f, 0f, 0f, 1f, 0.7f, 1.2f)
        p(torso, M.cyl(0.12f, 0.12f, 0.18f, 20), m.gun, 0f, 0.1f, 0f, 0f, 0f, 0f)
        p(chest, M.cyl(0.36f, 0.24f, 0.44f, 32), m.enamel, 0f, 0.22f, 0f, 0f, 0f, 0f)
        p(chest, M.cyl(0.38f, 0.38f, 0.06f, 32), m.chrome, 0f, 0.45f, 0f, 0f, 0f, 0f)
        p(chest, M.cyl(0.09f, 0.09f, 0.04f, 28), m.gold, 0f, 0.27f, 0.3f, 1.5708f, 0f, 0f).apply { stage = 3 }
        p(chest, M.cyl(0.055f, 0.055f, 0.05f, 28), m.lamp, 0f, 0.27f, 0.31f, 1.5708f, 0f, 0f).apply { stage = 3 }
        p(chest, M.rb(0.03f, 0.36f, 0.2f, 0.008f), m.chrome, 0.12f, 0.3f, -0.3f, 0f, 0f, 0f)
        p(chest, M.rb(0.03f, 0.36f, 0.2f, 0.008f), m.chrome, -0.12f, 0.3f, -0.3f, 0f, 0f, 0f)
        p(chest, M.cyl(0.05f, 0.06f, 0.1f, 14), m.gun, 0f, 0.48f, 0f, 0f, 0f, 0f)
        p(head, M.cyl(0.13f, 0.15f, 0.22f, 24), m.chrome, 0f, 0.12f, 0f, 0f, 0f, 0f)
        p(head, M.cyl(0f, 0.13f, 0.16f, 24), m.chrome, 0f, 0.31f, 0f, 0f, 0f, 0f)
        p(head, M.cyl(0.075f, 0.075f, 0.03f, 28), m.gold, 0f, 0.13f, 0.15f, 1.5708f, 0f, 0f)
        p(head, M.cyl(0.05f, 0.05f, 0.04f, 28), m.eye, 0f, 0.13f, 0.16f, 1.5708f, 0f, 0f)
        p(head, M.sph(0.025f, 20, 14), m.lamp, 0f, 0.41f, 0f, 0f, 0f, 0f).apply { stage = 1 }
        p(head, M.rb(0.02f, 0.1f, 0.1f, 0.006f), m.enamel, 0.15f, 0.12f, 0f, 0f, 0f, 0f)
        p(head, M.rb(0.02f, 0.1f, 0.1f, 0.006f), m.enamel, -0.15f, 0.12f, 0f, 0f, 0f, 0f).apply { stage = 1 }
        p(shL, M.sph(0.13f, 20, 14), m.enamel, 0.04f, 0.04f, 0f, 0f, 0f, 0f).apply { stage = 2 }
        p(shL, M.pl(0.13f, 0.078f), m.flag, 0.175f, 0.03f, 0f, 0f, 1.5708f, 0f).apply { stage = 2; shadow = false }
        p(shL, M.rb(0.03f, 0.2f, 0.16f, 0.008f), m.chrome, 0.15f, 0.17f, -0.02f, 0f, 0f, -0.35f).apply { stage = 2 }
        p(shL, M.cyl(0.06f, 0.06f, 0.3f, 14), m.gun, 0f, -0.17f, 0f, 0f, 0f, 0f)
        p(elL, M.sph(0.07f, 20, 14), m.chrome, 0f, 0f, 0f, 0f, 0f, 0f)
        p(elL, M.cyl(0.075f, 0.1f, 0.3f, 20), m.enamel, 0f, -0.18f, 0f, 0f, 0f, 0f)
        p(elL, M.tor(0.1f, 0.02f, 10, 32), m.chrome, 0f, -0.3f, 0f, 1.5708f, 0f, 0f)
        p(fiL, M.sph(0.095f, 20, 14), m.gun, 0f, 0f, 0f, 0f, 0f, 0f)
        p(fiL, M.rb(0.16f, 0.04f, 0.1f, 0.0112f), m.chrome, 0f, -0.06f, 0.05f, 0f, 0f, 0f)
        p(shR, M.sph(0.13f, 20, 14), m.enamel, -0.04f, 0.04f, 0f, 0f, 0f, 0f)
        p(shR, M.pl(0.13f, 0.078f), m.flag, -0.175f, 0.03f, 0f, 0f, -1.5708f, 0f).apply { shadow = false }
        p(shR, M.rb(0.03f, 0.2f, 0.16f, 0.008f), m.chrome, -0.15f, 0.17f, -0.02f, 0f, 0f, 0.35f)
        p(shR, M.cyl(0.06f, 0.06f, 0.3f, 14), m.gun, 0f, -0.17f, 0f, 0f, 0f, 0f)
        p(elR, M.sph(0.07f, 20, 14), m.chrome, 0f, 0f, 0f, 0f, 0f, 0f)
        p(elR, M.cyl(0.075f, 0.1f, 0.3f, 20), m.enamel, 0f, -0.18f, 0f, 0f, 0f, 0f)
        p(elR, M.tor(0.1f, 0.02f, 10, 32), m.chrome, 0f, -0.3f, 0f, 1.5708f, 0f, 0f)
        p(fiR, M.sph(0.095f, 20, 14), m.gun, 0f, 0f, 0f, 0f, 0f, 0f)
        p(fiR, M.rb(0.16f, 0.04f, 0.1f, 0.0112f), m.chrome, 0f, -0.06f, 0.05f, 0f, 0f, 0f)
    }

    private fun buildRocketSquare(body: Node) {
        val m = looks
        hips = body.add(Node())
        for (s in intArrayOf(1, -1)) { val th = hips.add(Node(s * .14f, -.04f, 0f)); val kn = th.add(Node(0f, -.42f, 0f)); val an = kn.add(Node(0f, -.40f, 0f))
            if (s > 0) { thL = th; knL = kn; anL = an } else { thR = th; knR = kn; anR = an } }
        torso = hips.add(Node(0f, .07f, 0f)); val chest = torso.add(Node(0f, .2f, 0f)); head = chest.add(Node(0f, .49f, 0f))
        for (s in intArrayOf(1, -1)) { val sh = chest.add(Node(s * 0.46f, .3f, 0f)); val el = sh.add(Node(0f, -.34f, 0f)); val fi = el.add(Node(0f, -.41f, 0f))
            if (s > 0) { shL = sh; elL = el; fiL = fi } else { shR = sh; elR = el; fiR = fi } }
        p(hips, M.rb(0.42f, 0.18f, 0.26f, 0.012f), m.gun, 0f, -0.02f, 0f, 0f, 0f, 0f)
        p(hips, M.rb(0.46f, 0.04f, 0.3f, 0.012f), m.chrome, 0f, 0.07f, 0f, 0f, 0f, 0f)
        p(thL, M.cyl(0.06f, 0.06f, 0.18f, 14), m.gun, 0f, -0.06f, 0f, 0f, 0f, 0f)
        p(thL, M.rb(0.17f, 0.3f, 0.18f, 0.012f), m.enamel, 0f, -0.24f, 0f, 0f, 0f, 0f)
        p(knL, M.sph(0.07f, 20, 14), m.chrome, 0f, 0f, 0f, 0f, 0f, 0f)
        p(knL, M.rb(0.18f, 0.32f, 0.2f, 0.012f), m.enamel, 0f, -0.2f, 0f, 0f, 0f, 0f)
        p(knL, M.rb(0.02f, 0.18f, 0.12f, 0.006f), m.chrome, 0f, -0.2f, -0.12f, 0f, 0f, 0f)
        p(anL, M.rb(0.24f, 0.12f, 0.34f, 0.012f), m.gun, 0f, -0.05f, 0.04f, 0f, 0f, 0f)
        p(anL, M.rb(0.26f, 0.03f, 0.36f, 0.012f), m.chrome, 0f, -0.11f, 0.04f, 0f, 0f, 0f)
        p(anL, M.rb(0.2f, 0.08f, 0.12f, 0.012f), m.enamel, 0f, -0.06f, 0.2f, 0f, 0f, 0f)
        p(thR, M.cyl(0.06f, 0.06f, 0.18f, 14), m.gun, 0f, -0.06f, 0f, 0f, 0f, 0f)
        p(thR, M.rb(0.17f, 0.3f, 0.18f, 0.012f), m.enamel, 0f, -0.24f, 0f, 0f, 0f, 0f)
        p(knR, M.sph(0.07f, 20, 14), m.chrome, 0f, 0f, 0f, 0f, 0f, 0f)
        p(knR, M.rb(0.18f, 0.32f, 0.2f, 0.012f), m.enamel, 0f, -0.2f, 0f, 0f, 0f, 0f)
        p(knR, M.rb(0.02f, 0.18f, 0.12f, 0.006f), m.chrome, 0f, -0.2f, -0.12f, 0f, 0f, 0f)
        p(anR, M.rb(0.24f, 0.12f, 0.34f, 0.012f), m.gun, 0f, -0.05f, 0.04f, 0f, 0f, 0f)
        p(anR, M.rb(0.26f, 0.03f, 0.36f, 0.012f), m.chrome, 0f, -0.11f, 0.04f, 0f, 0f, 0f)
        p(anR, M.rb(0.2f, 0.08f, 0.12f, 0.012f), m.enamel, 0f, -0.06f, 0.2f, 0f, 0f, 0f)
        p(torso, M.rb(0.22f, 0.18f, 0.18f, 0.012f), m.gun, 0f, 0.1f, 0f, 0f, 0f, 0f)
        p(chest, M.rb(0.68f, 0.44f, 0.34f, 0.012f), m.enamel, 0f, 0.22f, 0f, 0f, 0f, 0f)
        p(chest, M.rb(0.72f, 0.06f, 0.36f, 0.012f), m.chrome, 0f, 0.45f, 0f, 0f, 0f, 0f)
        p(chest, M.rb(0.16f, 0.16f, 0.04f, 0.012f), m.gold, 0f, 0.27f, 0.175f, 0f, 0f, 0f).apply { stage = 3 }
        p(chest, M.rb(0.1f, 0.1f, 0.05f, 0.012f), m.lamp, 0f, 0.27f, 0.18f, 0f, 0f, 0f).apply { stage = 3 }
        p(chest, M.rb(0.03f, 0.36f, 0.2f, 0.008f), m.chrome, 0.12f, 0.3f, -0.22f, 0f, 0f, 0f)
        p(chest, M.rb(0.03f, 0.36f, 0.2f, 0.008f), m.chrome, -0.12f, 0.3f, -0.22f, 0f, 0f, 0f)
        p(chest, M.cyl(0.05f, 0.06f, 0.1f, 14), m.gun, 0f, 0.48f, 0f, 0f, 0f, 0f)
        p(head, M.rb(0.26f, 0.22f, 0.26f, 0.012f), m.chrome, 0f, 0.12f, 0f, 0f, 0f, 0f)
        p(head, M.cyl(0f, 0.18f, 0.16f, 4), m.chrome, 0f, 0.31f, 0f, 0f, 0.7854f, 0f)
        p(head, M.cyl(0.075f, 0.075f, 0.03f, 28), m.gold, 0f, 0.13f, 0.135f, 1.5708f, 0f, 0f)
        p(head, M.cyl(0.05f, 0.05f, 0.04f, 28), m.eye, 0f, 0.13f, 0.145f, 1.5708f, 0f, 0f)
        p(head, M.sph(0.025f, 20, 14), m.lamp, 0f, 0.41f, 0f, 0f, 0f, 0f).apply { stage = 1 }
        p(head, M.rb(0.02f, 0.1f, 0.1f, 0.006f), m.enamel, 0.15f, 0.12f, 0f, 0f, 0f, 0f)
        p(head, M.rb(0.02f, 0.1f, 0.1f, 0.006f), m.enamel, -0.15f, 0.12f, 0f, 0f, 0f, 0f).apply { stage = 1 }
        p(shL, M.rb(0.24f, 0.18f, 0.26f, 0.012f), m.enamel, 0.04f, 0.04f, 0f, 0f, 0f, 0f).apply { stage = 2 }
        p(shL, M.pl(0.13f, 0.078f), m.flag, 0.162f, 0.03f, 0f, 0f, 1.5708f, 0f).apply { stage = 2; shadow = false }
        p(shL, M.rb(0.03f, 0.2f, 0.16f, 0.008f), m.chrome, 0.15f, 0.17f, -0.02f, 0f, 0f, -0.35f).apply { stage = 2 }
        p(shL, M.cyl(0.06f, 0.06f, 0.3f, 14), m.gun, 0f, -0.17f, 0f, 0f, 0f, 0f)
        p(elL, M.sph(0.07f, 20, 14), m.chrome, 0f, 0f, 0f, 0f, 0f, 0f)
        p(elL, M.rb(0.17f, 0.3f, 0.17f, 0.012f), m.enamel, 0f, -0.18f, 0f, 0f, 0f, 0f)
        p(elL, M.rb(0.18f, 0.03f, 0.18f, 0.012f), m.chrome, 0f, -0.3f, 0f, 0f, 0f, 0f)
        p(fiL, M.rb(0.17f, 0.15f, 0.17f, 0.012f), m.gun, 0f, 0f, 0f, 0f, 0f, 0f)
        p(fiL, M.rb(0.16f, 0.04f, 0.1f, 0.012f), m.chrome, 0f, -0.06f, 0.05f, 0f, 0f, 0f)
        p(shR, M.rb(0.24f, 0.18f, 0.26f, 0.012f), m.enamel, -0.04f, 0.04f, 0f, 0f, 0f, 0f)
        p(shR, M.pl(0.13f, 0.078f), m.flag, -0.162f, 0.03f, 0f, 0f, -1.5708f, 0f).apply { shadow = false }
        p(shR, M.rb(0.03f, 0.2f, 0.16f, 0.008f), m.chrome, -0.15f, 0.17f, -0.02f, 0f, 0f, 0.35f)
        p(shR, M.cyl(0.06f, 0.06f, 0.3f, 14), m.gun, 0f, -0.17f, 0f, 0f, 0f, 0f)
        p(elR, M.sph(0.07f, 20, 14), m.chrome, 0f, 0f, 0f, 0f, 0f, 0f)
        p(elR, M.rb(0.17f, 0.3f, 0.17f, 0.012f), m.enamel, 0f, -0.18f, 0f, 0f, 0f, 0f)
        p(elR, M.rb(0.18f, 0.03f, 0.18f, 0.012f), m.chrome, 0f, -0.3f, 0f, 0f, 0f, 0f)
        p(fiR, M.rb(0.17f, 0.15f, 0.17f, 0.012f), m.gun, 0f, 0f, 0f, 0f, 0f, 0f)
        p(fiR, M.rb(0.16f, 0.04f, 0.1f, 0.012f), m.chrome, 0f, -0.06f, 0.05f, 0f, 0f, 0f)
    }


    private fun buildRound(body: Node) {
        val m = looks; val P = PI.toFloat() / 2
        hips = body.add(Node())
        p(hips, M.rb(.46f, .17f, .28f, .05f), m.gun, 0f, -.02f); p(hips, M.rb(.5f, .06f, .31f, .025f), m.gold, 0f, .07f); p(hips, M.rb(.13f, .09f, .04f, .015f), m.gold, 0f, .07f, .16f)
        for (s in intArrayOf(1, -1)) p(hips, M.rb(.15f, .19f, .035f, .015f), m.enamel, s * .11f, -.07f, .16f, -.12f)
        for (s in intArrayOf(1, -1)) {
            val th = hips.add(Node(s * .14f, -.04f, 0f))
            p(th, M.cyl(.07f, .07f, .2f, 20), m.gun, 0f, -.1f); p(th, M.rb(.2f, .26f, .23f, .06f), m.enamel, 0f, -.27f, .005f)
            val kn = th.add(Node(0f, -.42f, 0f))
            p(kn, M.sph(.075f, 20, 14), m.gun); p(kn, M.cyl(.085f, .085f, .05f, 24), m.chrome, 0f, 0f, .1f, P); p(kn, M.rb(.19f, .34f, .22f, .06f), m.enamel, 0f, -.21f); p(kn, M.rb(.2f, .05f, .235f, .02f), m.chrome, 0f, -.33f)
            val an = kn.add(Node(0f, -.40f, 0f))
            p(an, M.rb(.24f, .14f, .38f, .05f), m.enamel, 0f, -.03f, .05f); p(an, M.rb(.22f, .09f, .12f, .035f), m.chrome, 0f, -.05f, .205f)
            if (s > 0) { thL = th; knL = kn; anL = an } else { thR = th; knR = kn; anR = an }
        }
        torso = hips.add(Node(0f, .07f, 0f))
        for ((r, y) in listOf(.15f to .05f, .165f to .11f, .18f to .17f)) p(torso, M.cyl(r, r, .05f, 28), m.gun, 0f, y)
        val chest = torso.add(Node(0f, .2f, 0f))
        p(chest, M.rb(.66f, .4f, .36f, .09f), m.enamel, 0f, .2f); p(chest, M.rb(.72f, .11f, .4f, .05f), m.chrome, 0f, .37f)
        p(chest, M.cyl(.105f, .105f, .04f, 32), m.gold, 0f, .2f, .18f, P).stage = 3; p(chest, M.cyl(.07f, .07f, .05f, 32), m.lamp, 0f, .2f, .19f, P).stage = 3
        for (s in intArrayOf(1, -1)) for (i in 0..2) p(chest, M.rb(.12f, .026f, .03f, .01f), m.gun, s * .22f, .1f + i * .05f, .175f)
        p(chest, M.cyl(.065f, .075f, .09f, 20), m.gun, 0f, .46f)
        head = chest.add(Node(0f, .49f, 0f))
        p(head, M.rb(.28f, .27f, .3f, .075f), m.chrome, 0f, .14f); p(head, M.rb(.22f, .16f, .04f, .015f), m.gun, 0f, .11f, .14f)
        for (s in intArrayOf(1, -1)) p(head, M.rb(.075f, .032f, .02f, .008f), m.eye, s * .055f, .15f, .162f, 0f, 0f, s * .26f)
        for (i in 0..2) p(head, M.rb(.1f, .012f, .02f, .005f), m.chrome, 0f, .055f + i * .017f, .161f)
        p(head, M.rb(.06f, .085f, .33f, .025f), m.enamel, 0f, .29f, -.005f).stage = 1
        for (s in intArrayOf(1, -1)) { p(head, M.cyl(.06f, .06f, .04f, 24), m.gold, s * .155f, .14f, 0f, 0f, 0f, P)
            val an = p(head, M.cyl(.01f, .01f, .15f, 8), m.chrome, s * .165f, .27f, -.02f); val la = p(head, M.sph(.022f, 12, 10), m.lamp, s * .165f, .35f, -.02f)
            if (s < 0) { an.stage = 1; la.stage = 1 } }
        for (s in intArrayOf(1, -1)) {
            val sh = chest.add(Node(s * .5f, .3f, 0f))
            val dome = p(sh, M.sph(.16f, 32, 20), m.enamel, s * .03f, .04f, 0f, sx = 1.05f, sy = .9f); val band = p(sh, M.tor(.145f, .02f, 12, 40), m.chrome, s * .03f, .04f, 0f, 0f, P)
            val fl = p(sh, M.pl(.13f, .078f), m.flag, s * .208f, .03f, 0f, 0f, s * P); fl.shadow = false
            if (s > 0) { dome.stage = 2; band.stage = 2; fl.stage = 2 }
            p(sh, M.cyl(.07f, .07f, .3f, 20), m.gun, 0f, -.17f)
            val el = sh.add(Node(0f, -.34f, 0f))
            p(el, M.sph(.08f, 20, 14), m.chrome); p(el, M.cyl(.088f, .12f, .3f, 28), m.chrome, 0f, -.18f); p(el, M.tor(.118f, .026f, 12, 32), m.enamel, 0f, -.3f, 0f, P)
            val fi = el.add(Node(0f, -.41f, 0f))
            p(fi, M.rb(.16f, .15f, .17f, .045f), m.gun); p(fi, M.rb(.17f, .05f, .175f, .02f), m.chrome, 0f, -.075f)
            if (s > 0) { shL = sh; elL = el; fiL = fi } else { shR = sh; elR = el; fiR = fi }
        }
    }

    private fun buildSquare(body: Node) {
        val m = looks; val P = PI.toFloat() / 2
        hips = body.add(Node())
        p(hips, M.rb(.5f, .18f, .3f, .03f), m.gun, 0f, -.02f); p(hips, M.rb(.54f, .05f, .33f, .015f), m.chrome, 0f, .07f); p(hips, M.rb(.16f, .14f, .05f, .015f), m.enamel, 0f, -.03f, .16f)
        for (s in intArrayOf(1, -1)) p(hips, M.rb(.07f, .07f, .07f, .01f), m.enamel, s * .26f, .07f)
        for (s in intArrayOf(1, -1)) {
            val th = hips.add(Node(s * .14f, -.04f, 0f))
            p(th, M.cyl(.07f, .07f, .2f, 16), m.gun, 0f, -.1f); p(th, M.rb(.22f, .28f, .24f, .02f), m.enamel, 0f, -.27f, .005f); p(th, M.rb(.225f, .04f, .245f, .01f), m.chrome, 0f, -.2f, .005f)
            val kn = th.add(Node(0f, -.42f, 0f))
            p(kn, M.sph(.075f, 16, 12), m.gun); p(kn, M.rb(.14f, .1f, .06f, .015f), m.chrome, 0f, 0f, .11f); p(kn, M.rb(.22f, .36f, .24f, .025f), m.enamel, 0f, -.21f)
            for (i in 0..2) p(kn, M.rb(.14f, .02f, .02f, .005f), m.gun, 0f, -.14f - i * .05f, .125f)
            val an = kn.add(Node(0f, -.40f, 0f))
            p(an, M.rb(.28f, .12f, .4f, .02f), m.enamel, 0f, -.03f, .05f); p(an, M.rb(.29f, .04f, .41f, .01f), m.gun, 0f, -.08f, .05f); p(an, M.rb(.26f, .06f, .1f, .015f), m.chrome, 0f, -.04f, .215f)
            if (s > 0) { thL = th; knL = kn; anL = an } else { thR = th; knR = kn; anR = an }
        }
        torso = hips.add(Node(0f, .07f, 0f))
        for ((w, y) in listOf(.28f to .05f, .31f to .11f, .34f to .17f)) p(torso, M.rb(w, .05f, w * .78f, .012f), m.gun, 0f, y)
        val chest = torso.add(Node(0f, .2f, 0f))
        p(chest, M.rb(.74f, .42f, .38f, .03f), m.enamel, 0f, .2f); p(chest, M.rb(.78f, .08f, .4f, .02f), m.chrome, 0f, .38f)
        for (i in 0..2) p(chest, M.rb(.4f, .03f, .02f, .008f), m.chrome, 0f, .1f + i * .05f, .195f).stage = 3
        for (s in intArrayOf(1, -1)) { val g3 = p(chest, M.cyl(.055f, .055f, .03f, 28), m.gold, s * .22f, .29f, .19f, P); val l3 = p(chest, M.cyl(.038f, .038f, .04f, 28), m.lamp, s * .22f, .29f, .195f, P)
            if (s > 0) { g3.stage = 3; l3.stage = 3 }; p(chest, M.cyl(.03f, .03f, .16f, 14), m.chrome, s * .12f, .42f, -.25f) }
        p(chest, M.rb(.42f, .3f, .12f, .02f), m.gun, 0f, .24f, -.23f); p(chest, M.rb(.15f, .08f, .15f, .02f), m.gun, 0f, .46f)
        head = chest.add(Node(0f, .49f, 0f))
        p(head, M.rb(.3f, .24f, .3f, .025f), m.enamel, 0f, .13f); p(head, M.rb(.31f, .04f, .31f, .01f), m.chrome, 0f, .2f); p(head, M.rb(.26f, .1f, .06f, .015f), m.chrome, 0f, .05f, .13f)
        for (i in 0..3) p(head, M.rb(.012f, .06f, .02f, .004f), m.gun, -.06f + i * .04f, .05f, .162f)
        p(head, M.rb(.23f, .042f, .02f, .008f), m.eye, 0f, .145f, .155f)
        for (s in intArrayOf(1, -1)) p(head, M.rb(.04f, .11f, .13f, .01f), m.gun, s * .165f, .12f)
        p(head, M.cyl(.012f, .012f, .16f, 8), m.chrome, 0f, .33f, -.05f).stage = 1; p(head, M.tor(.04f, .008f, 8, 24), m.chrome, 0f, .39f, -.05f).stage = 1; p(head, M.sph(.022f, 12, 10), m.lamp, 0f, .42f, -.05f).stage = 1
        for (s in intArrayOf(1, -1)) {
            val sh = chest.add(Node(s * .5f, .3f, 0f))
            val st2 = if (s > 0) 2 else 0
            p(sh, M.rb(.28f, .2f, .3f, .03f), m.enamel, s * .05f, .05f).stage = st2; p(sh, M.rb(.285f, .035f, .305f, .01f), m.chrome, s * .05f, .12f).stage = st2
            for ((y, z) in listOf(-.02f to .1f, -.02f to -.1f, .08f to .1f, .08f to -.1f)) p(sh, M.sph(.014f, 8, 6), m.chrome, s * .192f, y - .03f, z).stage = st2
            val fl = p(sh, M.pl(.13f, .078f), m.flag, s * .194f, .04f, 0f, 0f, s * P); fl.shadow = false; fl.stage = st2
            p(sh, M.rb(.12f, .3f, .12f, .02f), m.gun, 0f, -.17f)
            val el = sh.add(Node(0f, -.34f, 0f))
            p(el, M.cyl(.07f, .07f, .15f, 18), m.chrome, 0f, 0f, 0f, 0f, 0f, P); p(el, M.rb(.2f, .3f, .2f, .025f), m.enamel, 0f, -.19f)
            for (y in listOf(-.1f, -.26f)) p(el, M.rb(.205f, .03f, .205f, .008f), m.chrome, 0f, y)
            val fi = el.add(Node(0f, -.42f, 0f))
            p(fi, M.rb(.19f, .16f, .19f, .03f), m.gun); p(fi, M.rb(.2f, .05f, .2f, .012f), m.chrome, 0f, -.08f)
            if (s > 0) { shL = sh; elL = el; fiL = fi } else { shR = sh; elR = el; fiR = fi }
        }
    }

    fun fwdX() = sin(yaw)
    fun fwdZ() = cos(yaw)

    private fun stance(s: Int): FloatArray { val lx = if (s > 0) .17f else -.17f; val lz = if (s > 0) .17f else -.05f; val c = cos(yaw); val sn = sin(yaw)
        return floatArrayOf(posX + lx * c + lz * sn, 0f, posZ - lx * sn + lz * c) }
    private fun stepFeet(dt: Float) {
        if (rag != null) return
        val f = feet ?: arrayOf(stance(1), stance(-1)).also { feet = it }
        stepWait -= dt
        for (k in 0..1) {
            val st = steps[k]
            if (st != null) { st[4] += dt / .2f; val u = min(1f, st[4]); val e = ease(u); f[k][0] = st[0] + (st[2] - st[0]) * e; f[k][2] = st[1] + (st[3] - st[1]) * e; f[k][1] = .07f * sin(PI.toFloat() * u)
                if (u >= 1f) { f[k][1] = 0f; steps[k] = null; stepWait = .06f } }
            else if (steps[1 - k] == null && stepWait <= 0f) { val w = stance(if (k == 1) -1 else 1); if (hypot(w[0] - f[k][0], w[2] - f[k][2]) > .085f) steps[k] = floatArrayOf(f[k][0], f[k][2], w[0], w[2], 0f) }
        }
    }

    fun update(dt: Float, t: Float) {
        stepFeet(dt)
        val r = rag
        if (r != null) ragStep(r, dt)
        else {
            val tg = (Poses.all[base] ?: Poses.guard).copy(); val b = bobAmp
            drive?.let { n -> Poses.all[n]?.let { P -> for (i in tg.v.indices) tg.v[i] += (P.v[i] - tg.v[i]) * driveW } }
            tg.v[3] += .045f * sin(t * 3.1f + id * 2) * b; tg.v[1] += .032f * sin(t * 6.2f + id) * b; tg.v[5] += .06f * sin(t * 1.7f + id) * b
            tg.v[6] += .05f * sin(t * 6.2f + id + .6f) * b; tg.v[9] += .05f * sin(t * 6.2f + id + 1.1f) * b   // the fists bob with the step
            bobY = .014f * sin(t * 6.2f + id) * b
            act?.let { a -> a.t += dt; val u = a.t / a.dur
                if (u >= 1f) act = null else { val w = envW(u, a.pk) * a.weight; val P = Poses.all.getValue(a.pose); for (i in tg.v.indices) tg.v[i] += (P.v[i] - tg.v[i]) * w } }
            // springs (semi-implicit, small steps so they stay steady at 30 frames a second)
            val n = max(1, kotlin.math.ceil(dt * 120f).toInt()); val h = dt / n
            repeat(n) {
                for (i in cur.v.indices) { val w = k * quick[i]; val a = w * w * (tg.v[i] - cur.v[i]) - 2f * bounce[i] * w * vel[i]
                    vel[i] += a * h; cur.v[i] += vel[i] * h }
                val ws = 21f; sqV += (-ws * ws * sq - 2f * .22f * ws * sqV) * h; sq += sqV * h
            }
        }
        eye += (eyeTarget - eye) * (1 - exp(-9 * dt))
        val flick = if (rag != null && eyeTarget == 0f && eye > .05f && Math.random() < .3) .2f else 1f
        looks.eye.glowK = 2.4f * eye * flick; looks.lamp.glowK = 2.2f * max(.08f, eye) * flick
        apply()
    }

    fun apply() {
        val p = cur.v; val I = Pose.I
        fun v(n: String) = p[I.getValue(n)]
        val drop = max(legDrop(v("thLx"), v("thLz"), v("knLx")), legDrop(v("thRx"), v("thRz"), v("knRx")))
        root.ry = yaw
        val r = rag
        val go = v("rootZ") + (if (r != null) r.slide * ease(r.theta / (PI / 2).toFloat()) else 0f)
        root.px = posX + sin(yaw) * go; root.py = 0f; root.pz = posZ + cos(yaw) * go
        torso.rx = v("torsoX"); torso.ry = v("torsoY"); torso.rz = v("torsoZ")
        val q = sq.coerceIn(-.35f, .45f); torso.sy = 1f - .32f * q; torso.sx = 1f + .16f * q; torso.sz = 1f + .16f * q
        head.rx = v("headX"); head.ry = v("headY")
        shL.rx = v("shLx"); shL.rz = v("shLz"); shR.rx = v("shRx"); shR.rz = v("shRz"); elL.rx = v("elLx"); elR.rx = v("elRx")
        val f = feet
        if (r != null || f == null) {
            hips.px = v("hipsX"); hips.py = drop + (if (r != null) 0f else bobY)
            thL.rx = v("thLx"); thL.rz = v("thLz"); thR.rx = v("thRx"); thR.rz = v("thRz"); knL.rx = v("knLx"); knR.rx = v("knRx")
            anL.rx = -(v("thLx") + v("knLx")); anR.rx = -(v("thRx") + v("knRx")); anL.rz = 0f; anR.rz = 0f
        } else {
            // the boots stay where they stand on the mat; the hips sit a little low (boxer's knees) and each leg reaches its boot
            val c = cos(yaw); val sn = sin(yaw)
            val loc = Array(2) { k -> val dx = f[k][0] - root.px; val dz = f[k][2] - root.pz; floatArrayOf(dx * c - dz * sn, f[k][1], dx * sn + dz * c) }
            var hy = drop - .045f + bobY
            for (k in 0..1) { val s = if (k == 1) -1 else 1; val hx = loc[k][0] - (v("hipsX") + s * .14f); val hz = loc[k][2] - .05f
                hy = min(hy, .14f + loc[k][1] + sqrt(max(.01f, .64f - hx * hx - hz * hz))) }
            hips.px = v("hipsX"); hips.py = hy
            for (k in 0..1) { val s = if (k == 1) -1 else 1
                val dx = loc[k][0] - (v("hipsX") + s * .14f); val dy = (loc[k][1] + .10f) - (hy - .04f); val dz = loc[k][2] - .05f
                val tz = atan2(dx, -dy); val vv = hypot(dx, dy); val D = hypot(vv, dz).coerceIn(.2f, .815f)
                val a = acos(((.42f * .42f + D * D - .40f * .40f) / (2 * .42f * D)).coerceIn(-1f, 1f))
                val kn = PI.toFloat() - acos(((.42f * .42f + .40f * .40f - D * D) / (2 * .42f * .40f)).coerceIn(-1f, 1f))
                val th = -(atan2(dz, vv) + a)
                val T = if (k == 1) thR else thL; val K = if (k == 1) knR else knL; val An = if (k == 1) anR else anL
                T.rx = th; T.rz = tz; K.rx = kn; An.rx = -(th + kn); An.rz = -tz }
        }
        if (r != null) { pivot.rx = -r.theta; pivot.rz = r.roll * r.theta / (PI / 2).toFloat() }
        root.update(null)
        if (r != null) { val lowest = lowestY(); if (lowest < .005f) { root.py = .005f - lowest; root.update(null) } }
    }

    /** the lowest point of the robot (joint places plus a margin), so a fallen robot rests on the mat */
    private fun lowestY(): Float { var lo = 9f; val o = FloatArray(3)
        for (n in listOf(head, torso, hips, fiL, fiR, elL, elR, knL, knR, anL, anR)) { n.pos(o); lo = min(lo, o[1] - .12f) }
        return lo }

    /** back on its feet for the knockout replay (keeps the pieces it has lost) */
    /** this robot's own victory pose: Round raises one fist, Square both arms in a V */
    fun victoryPose() = when (model / 2) { 1 -> "victoryTank"; 2 -> "victorySq"; else -> "victory" }
    fun heroPose() = when (model / 2) { 1 -> "heroTank"; 2 -> "heroRocket"; else -> "hero" }
    fun unrag() { vel.fill(0f); sq = 0f; sqV = 0f; rag = null; act = null; base = "guard"; drive = null; k = 26f; bobAmp = 1f; cur = Poses.guard.copy(); eye = 1f; eyeTarget = 1f
        feet = null; steps[0] = null; steps[1] = null; pivot.rx = 0f; pivot.rz = 0f; apply() }
    fun startRag(omega: Float, onLand: () -> Unit) {
        act = null; drive = null; eyeTarget = 0f
        val back = -(posX * sin(yaw) + posZ * cos(yaw))
        val r = Rag(.03f, omega, ((Math.random() - .5) * .35).toFloat(), max(0f, back + 2.3f - 2.05f)); r.onLand = onLand
        val I = Pose.I
        r.v[I.getValue("headX")] = -7f; r.v[I.getValue("torsoX")] = -3f; r.v[I.getValue("shLx")] = -5f; r.v[I.getValue("shRx")] = -4f; r.v[I.getValue("shLz")] = 4f; r.v[I.getValue("shRz")] = -4f
        r.T = Pose.of("shLx" to -2.5f, "shLz" to .75f, "elLx" to -.5f, "shRx" to -2.3f, "shRz" to -.85f, "elRx" to -.7f, "headX" to -.7f, "headY" to .2f, "torsoX" to -.25f,
            "thLx" to -.32f, "knLx" to .6f, "thRx" to -.12f, "knRx" to .38f, "rootZ" to cur[I.getValue("rootZ")])
        rag = r
    }
    private fun ragStep(r: Rag, dt: Float) {
        val half = (PI / 2).toFloat()
        if (!r.landed) {
            r.om += 13 * sin(max(r.theta, .02f)) * dt; r.theta += r.om * dt
            if (r.theta >= half) { r.theta = half
                if (r.om > .7f && r.bounces < 2) { r.om = -r.om * .24f; r.bounces++; for (i in r.v.indices) r.v[i] += ((Math.random() - .5) * 9).toFloat()
                    if (r.bounces == 1) { r.onLand?.invoke(); r.T = Pose.of("knLx" to .12f, "knRx" to .18f, "thLx" to -.06f, "thRx" to .04f, "headX" to -.15f, "headY" to .55f, "shLx" to -2.9f, "shLz" to 1.05f, "elLx" to -.3f, "shRx" to -2.6f, "shRz" to -1.1f, "elRx" to -.45f, "rootZ" to cur[Pose.I.getValue("rootZ")]) } }
                else { r.om = 0f; r.landed = true } }
        } else r.rest += dt
        for (i in cur.v.indices) { val a = 70 * (r.T.v[i] - cur.v[i]) - 7 * r.v[i]; r.v[i] += a * dt; cur.v[i] += r.v[i] * dt }
    }

    /** The picture of this robot from the fight's state (the same as the 3D page did): what it is doing and for how long. */
    fun driveFrom(st: Int, el: Float, hand: Int, head: Boolean, heavy: Boolean, slip: Int, dir: Int, tell: Float = 0f, tellCode: Int = 0) {
        // hand 0 = the LEFT fist for every punch (the rules' meaning). Jab poses are drawn on the left arm, haymaker poses on
        // the right arm, so the mirror goes on opposite hands. (Before 12-01 a left haymaker came out of the right arm.)
        val mm = if (hand == 1) "M" else ""; val hm = if (hand == 0) "M" else ""
        when (st) {
            1 -> if (heavy) { drive = "cock$hm"; driveW = (el / .4f).coerceIn(0f, 1f) } else { drive = (if (head) "jabH" else "jabB") + mm
                // a little wind-up first: the fist dips back before it shoots out (12-01 bouncy)
                driveW = if (el < .04f) -.3f * sin((PI * el / .04f).toFloat()) else ((el - .04f) / .06f).coerceIn(0f, 1f) }
            2 -> if (heavy) { drive = (if (head) "hayH" else "hayB") + hm; driveW = if (el < .06f) 1f else 1 - ease((el - .06f) / .3f) } else { drive = (if (head) "jabH" else "jabB") + mm; driveW = 1 - ease(el / .16f) }
            3 -> { drive = "block"; driveW = 1f }
            4 -> { drive = "stun"; driveW = .85f + .15f * sin(el * 18) }
            else -> if (slip > 0) { drive = if (dir < 0) "leanL" else "leanR"; driveW = 1f }
                // the tell: the fist that will punch is pulled back (all the way for a haymaker, half for a jab)
                // (cock pulls the right arm; hand 0 = the left fist = the mirrored cock, for jabs and haymakers alike)
                else if (tell > 0f) { val h1 = (tellCode and 1) == 1; drive = "cock" + (if (h1) "" else "M"); driveW = ease(tell.coerceIn(0f, 1f)) * (if ((tellCode and 4) != 0) 1f else .6f) }
                else drive = null
        }
    }

    fun headFront(out: FloatArray): FloatArray { head.pos(out); out[1] += .1f; out[0] += sin(yaw) * .17f; out[2] += cos(yaw) * .17f; return out }
    fun chestFront(out: FloatArray): FloatArray { head.pos(out); out[1] -= .32f; out[0] += sin(yaw) * .2f; out[2] += cos(yaw) * .2f; return out }
    @Suppress("unused") fun near(a: Float, b: Float) = abs(a - b) < 1e-4f
}

/** Shared meshes (made once, reused by every robot). */
object M {
    private val cache = HashMap<String, Mesh>()
    fun rb(w: Float, h: Float, d: Float, r: Float) = cache.getOrPut("rb$w,$h,$d,$r") { Geo.rbox(w, h, d, r) }
    fun cyl(t: Float, b: Float, h: Float, s: Int) = cache.getOrPut("cy$t,$b,$h,$s") { Geo.cylinder(t, b, h, s) }
    fun sph(r: Float, w: Int, h: Int) = cache.getOrPut("sp$r,$w,$h") { Geo.sphere(r, w, h) }
    fun tor(R: Float, r: Float, rs: Int, ts: Int) = cache.getOrPut("to$R,$r,$rs,$ts") { Geo.torus(R, r, rs, ts) }
    fun pl(w: Float, h: Float) = cache.getOrPut("pl$w,$h") { Geo.plane(w, h) }
    fun lostAll() { for (m in cache.values) m.lost() }
    fun disc(r: Float) = cache.getOrPut("di$r") { Geo.disc(r) }
    fun box(w: Float, h: Float, d: Float) = cache.getOrPut("bx$w,$h,$d") { Geo.box(w, h, d) }
}
