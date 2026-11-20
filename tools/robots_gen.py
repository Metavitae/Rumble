"""Tank and Rocket robots (founder, Nov 19: three robots, each Round or Square, same colours and countries).
One description, written out twice: Kotlin for the native picture (Rig.kt) and JavaScript for the 3D page (game.html),
so both always draw the same robot. Run: python3 tools/robots_gen.py  (prints both blocks; paste between the markers).
Same skeleton as robot 1 (node places), so every robot fights the same.
Stages: 1 = head pieces (off at 75% health), 2 = left shoulder (50%), 3 = chest pieces (25%)."""
import sys

P = 1.5707963


def f(v):
    s = ('%.4f' % v).rstrip('0').rstrip('.')
    return s if s not in ('-0', '') else '0'


class Gen:
    def __init__(self, rnd):
        self.rnd = rnd
        self.parts = []          # (node, kind, args, mat, pos, rot, scale, stage, flag)

    # primitives: box rounds its corners on the Round version
    def box(self, node, w, h, d, mat, x=0, y=0, z=0, rx=0, ry=0, rz=0, stage=0, r=None):
        rr = r if r is not None else (min(w, h, d) * .28 if self.rnd else .012)
        self.parts.append((node, 'rb', (w, h, d, rr), mat, (x, y, z), (rx, ry, rz), (1, 1, 1), stage, False))

    def cyl(self, node, t, b, h, seg, mat, x=0, y=0, z=0, rx=0, ry=0, rz=0, stage=0):
        self.parts.append((node, 'cyl', (t, b, h, seg), mat, (x, y, z), (rx, ry, rz), (1, 1, 1), stage, False))

    def sph(self, node, r, mat, x=0, y=0, z=0, sx=1, sy=1, sz=1, stage=0):
        self.parts.append((node, 'sph', (r, 20, 14), mat, (x, y, z), (0, 0, 0), (sx, sy, sz), stage, False))

    def tor(self, node, R, r, mat, x=0, y=0, z=0, rx=0, ry=0, rz=0, stage=0):
        self.parts.append((node, 'tor', (R, r, 10, 32), mat, (x, y, z), (rx, ry, rz), (1, 1, 1), stage, False))

    def flag(self, node, x, y, z, s, stage):
        self.parts.append((node, 'pl', (.13, .078), 'flag', (x, y, z), (0, s * P, 0), (1, 1, 1), stage, True))


def tank(g):
    R = g.rnd
    g.box('hips', .56, .2, .34, 'gun', 0, -.02, 0); g.box('hips', .6, .06, .36, 'chrome', 0, .08, 0); g.box('hips', .2, .16, .05, 'enamel', 0, -.02, .18)
    for s in (1, -1):
        th, kn, an = 'th' + str(s), 'kn' + str(s), 'an' + str(s)
        g.cyl(th, .08, .08, .2, 16, 'gun', 0, -.1, 0); g.box(th, .24, .28, .26, 'enamel', 0, -.27, .005)
        g.sph(kn, .08, 'gun'); g.box(kn, .18, .12, .08, 'chrome', 0, 0, .13); g.box(kn, .26, .36, .28, 'enamel', 0, -.21, 0)
        for x in (.07, -.07): g.sph(kn, .017, 'chrome', x, -.12, .145)
        g.box(an, .32, .14, .44, 'enamel', 0, -.04, .06); g.box(an, .3, .06, .12, 'chrome', 0, -.06, .25)
    for y in (.05, .12):
        if R: g.cyl('torso', .19, .19, .06, 24, 'gun', 0, y, 0)
        else: g.box('torso', .36, .06, .28, 'gun', 0, y, 0)
    g.box('chest', .76, .46, .44, 'enamel', 0, .22, 0); g.box('chest', .8, .08, .46, 'chrome', 0, .43, 0)
    for i in range(4): g.box('chest', .32, .03, .02, 'gun', 0, .1 + i * .045, .225, stage=3)
    if R: g.cyl('chest', .08, .08, .05, 28, 'lamp', 0, .32, .222, P, stage=3)
    else: g.box('chest', .18, .07, .05, 'lamp', 0, .32, .222, stage=3)
    for x in (.33, -.33):
        for y in (.05, .37): g.sph('chest', .02, 'chrome', x, y, .225)
    g.box('chest', .5, .32, .14, 'gun', 0, .24, -.28)
    for x in (.16, -.16): g.cyl('chest', .035, .035, .2, 12, 'chrome', x, .47, -.28)
    g.box('chest', .2, .07, .18, 'gun', 0, .47, 0)
    g.box('head', .34, .2, .32, 'enamel', 0, .1, 0); g.box('head', .32, .08, .03, 'gun', 0, .12, .158, r=.01)
    g.box('head', .28, .035, .02, 'eye', 0, .12, .172, r=.008); g.box('head', .24, .06, .04, 'chrome', 0, .03, .16)
    g.box('head', .08, .05, .26, 'chrome', 0, .22, 0, stage=1)
    for x in (.18, -.18): g.cyl('head', .05, .05, .04, 20, 'gold', x, .1, 0, 0, 0, P, stage=1 if x < 0 else 0)
    for s in (1, -1):
        sh, el, fi = 'sh' + str(s), 'el' + str(s), 'fi' + str(s)
        st = 2 if s > 0 else 0
        if R: g.sph(sh, .17, 'enamel', s * .05, .06, 0, 1.1, .85, 1.0, stage=st); g.tor(sh, .155, .02, 'chrome', s * .05, .06, 0, 0, P, 0, stage=st); g.flag(sh, s * .245, .05, 0, s, st)
        else: g.box(sh, .3, .22, .32, 'enamel', s * .06, .06, 0, stage=st); g.box(sh, .31, .035, .33, 'chrome', s * .06, .15, 0, stage=st); g.flag(sh, s * .214, .05, 0, s, st)
        g.cyl(sh, .075, .075, .3, 16, 'gun', 0, -.17, 0)
        g.sph(el, .085, 'chrome')
        if R: g.cyl(el, .1, .14, .32, 24, 'enamel', 0, -.21, 0); g.tor(el, .138, .02, 'chrome', 0, -.34, 0, P)
        else:
            g.box(el, .23, .3, .23, 'enamel', 0, -.21, 0)
            for y in (-.09, -.31): g.box(el, .24, .03, .24, 'chrome', 0, y, 0)
        g.box(fi, .22, .19, .22, 'gun'); g.box(fi, .23, .05, .12, 'chrome', 0, -.07, .06)


def rocket(g):
    R = g.rnd
    if R: g.cyl('hips', .2, .16, .18, 24, 'gun', 0, -.02, 0); g.tor('hips', .2, .025, 'chrome', 0, .07, 0, P)
    else: g.box('hips', .42, .18, .26, 'gun', 0, -.02, 0); g.box('hips', .46, .04, .3, 'chrome', 0, .07, 0)
    for s in (1, -1):
        th, kn, an = 'th' + str(s), 'kn' + str(s), 'an' + str(s)
        g.cyl(th, .06, .06, .18, 14, 'gun', 0, -.06, 0)
        if R: g.cyl(th, .09, .075, .3, 20, 'enamel', 0, -.24, 0)
        else: g.box(th, .17, .3, .18, 'enamel', 0, -.24, 0)
        g.sph(kn, .07, 'chrome')
        if R: g.cyl(kn, .08, .11, .32, 20, 'enamel', 0, -.2, 0)
        else: g.box(kn, .18, .32, .2, 'enamel', 0, -.2, 0)
        g.box(kn, .02, .18, .12, 'chrome', 0, -.2, -.12, r=.006)
        if R: g.cyl(an, .1, .15, .14, 24, 'gun', 0, -.05, .02); g.tor(an, .14, .02, 'chrome', 0, -.11, .02, P); g.sph(an, .085, 'enamel', 0, -.06, .15, 1, .7, 1.2)
        else: g.box(an, .24, .12, .34, 'gun', 0, -.05, .04); g.box(an, .26, .03, .36, 'chrome', 0, -.11, .04); g.box(an, .2, .08, .12, 'enamel', 0, -.06, .2)
    if R: g.cyl('torso', .12, .12, .18, 20, 'gun', 0, .1, 0)
    else: g.box('torso', .22, .18, .18, 'gun', 0, .1, 0)
    if R:
        g.cyl('chest', .36, .24, .44, 32, 'enamel', 0, .22, 0); g.cyl('chest', .38, .38, .06, 32, 'chrome', 0, .45, 0)
        g.cyl('chest', .09, .09, .04, 28, 'gold', 0, .27, .3, P, stage=3); g.cyl('chest', .055, .055, .05, 28, 'lamp', 0, .27, .31, P, stage=3)
        fz = -.3
    else:
        g.box('chest', .68, .44, .34, 'enamel', 0, .22, 0); g.box('chest', .72, .06, .36, 'chrome', 0, .45, 0)
        g.box('chest', .16, .16, .04, 'gold', 0, .27, .175, stage=3); g.box('chest', .1, .1, .05, 'lamp', 0, .27, .18, stage=3)
        fz = -.22
    for x in (.12, -.12): g.box('chest', .03, .36, .2, 'chrome', x, .3, fz, r=.008)
    g.cyl('chest', .05, .06, .1, 14, 'gun', 0, .48, 0)
    if R: g.cyl('head', .13, .15, .22, 24, 'chrome', 0, .12, 0); g.cyl('head', 0, .13, .16, 24, 'chrome', 0, .31, 0); ez = .15
    else: g.box('head', .26, .22, .26, 'chrome', 0, .12, 0); g.cyl('head', 0, .18, .16, 4, 'chrome', 0, .31, 0, 0, P / 2, 0); ez = .135
    g.cyl('head', .075, .075, .03, 28, 'gold', 0, .13, ez, P); g.cyl('head', .05, .05, .04, 28, 'eye', 0, .13, ez + .01, P)
    g.sph('head', .025, 'lamp', 0, .41, 0, stage=1)
    for x in (.15, -.15): g.box('head', .02, .1, .1, 'enamel', x, .12, 0, r=.006, stage=1 if x < 0 else 0)
    for s in (1, -1):
        sh, el, fi = 'sh' + str(s), 'el' + str(s), 'fi' + str(s)
        st = 2 if s > 0 else 0
        if R: g.sph(sh, .13, 'enamel', s * .04, .04, 0, stage=st); g.flag(sh, s * .175, .03, 0, s, st)
        else: g.box(sh, .24, .18, .26, 'enamel', s * .04, .04, 0, stage=st); g.flag(sh, s * .162, .03, 0, s, st)
        g.box(sh, .03, .2, .16, 'chrome', s * .15, .17, -.02, 0, 0, -s * .35, r=.008, stage=st)
        g.cyl(sh, .06, .06, .3, 14, 'gun', 0, -.17, 0)
        g.sph(el, .07, 'chrome')
        if R: g.cyl(el, .075, .1, .3, 20, 'enamel', 0, -.18, 0); g.tor(el, .1, .02, 'chrome', 0, -.3, 0, P)
        else: g.box(el, .17, .3, .17, 'enamel', 0, -.18, 0); g.box(el, .18, .03, .18, 'chrome', 0, -.3, 0)
        if R: g.sph(fi, .095, 'gun')
        else: g.box(fi, .17, .15, .17, 'gun')
        g.box(fi, .16, .04, .1, 'chrome', 0, -.06, .05)


NODES = """hips = body.add(Node())
for (s in intArrayOf(1, -1)) { val th = hips.add(Node(s * .14f, -.04f, 0f)); val kn = th.add(Node(0f, -.42f, 0f)); val an = kn.add(Node(0f, -.40f, 0f))
    if (s > 0) { thL = th; knL = kn; anL = an } else { thR = th; knR = kn; anR = an } }
torso = hips.add(Node(0f, .07f, 0f)); val chest = torso.add(Node(0f, .2f, 0f)); head = chest.add(Node(0f, .49f, 0f))
for (s in intArrayOf(1, -1)) { val sh = chest.add(Node(s * .44f, .3f, 0f)); val el = sh.add(Node(0f, -.34f, 0f)); val fi = el.add(Node(0f, -.41f, 0f))
    if (s > 0) { shL = sh; elL = el; fiL = fi } else { shR = sh; elR = el; fiR = fi } }"""
JNODES = """const hips = G(body); j.hips = hips;
    for (const s of [1,-1]){ const th = G(hips, s*.14,-.04,0), kn = G(th,0,-.42,0), an = G(kn,0,-.40,0); if (s>0){ j.thL=th; j.knL=kn; j.anL=an; } else { j.thR=th; j.knR=kn; j.anR=an; } }
    const torso = G(hips,0,.07,0); j.torso = torso; const chest = G(torso,0,.2,0); const head = G(chest,0,.49,0); j.head = head;
    for (const s of [1,-1]){ const sh = G(chest, s*.44,.3,0), el = G(sh,0,-.34,0), fi = G(el,0,-.41,0); if (s>0){ j.shL=sh; j.elL=el; j.fiL=fi; } else { j.shR=sh; j.elR=el; j.fiR=fi; } }"""
KN = {'hips': 'hips', 'torso': 'torso', 'chest': 'chest', 'head': 'head', 'th1': 'thL', 'th-1': 'thR', 'kn1': 'knL', 'kn-1': 'knR', 'an1': 'anL', 'an-1': 'anR',
      'sh1': 'shL', 'sh-1': 'shR', 'el1': 'elL', 'el-1': 'elR', 'fi1': 'fiL', 'fi-1': 'fiR'}
JN = {'hips': 'j.hips', 'torso': 'j.torso', 'chest': 'chest', 'head': 'j.head', 'th1': 'j.thL', 'th-1': 'j.thR', 'kn1': 'j.knL', 'kn-1': 'j.knR', 'an1': 'j.anL', 'an-1': 'j.anR',
      'sh1': 'j.shL', 'sh-1': 'j.shR', 'el1': 'j.elL', 'el-1': 'j.elR', 'fi1': 'j.fiL', 'fi-1': 'j.fiR'}


SHX = {'buildTankRound': .57, 'buildTankSquare': .53, 'buildRocketRound': .5, 'buildRocketSquare': .46}


def kotlin(name, fn, rnd):
    g = Gen(rnd); fn(g)
    out = [f"    private fun {name}(body: Node) {{", "        val m = looks", "        " + NODES.replace("s * .44f", f"s * {f(SHX[name])}f").replace("\n", "\n        ")]
    for node, kind, a, mat, pos, rot, sc, st, fl in g.parts:
        mesh = {'rb': lambda: f"M.rb({f(a[0])}f, {f(a[1])}f, {f(a[2])}f, {f(a[3])}f)", 'cyl': lambda: f"M.cyl({f(a[0])}f, {f(a[1])}f, {f(a[2])}f, {a[3]})",
                'sph': lambda: f"M.sph({f(a[0])}f, {a[1]}, {a[2]})", 'tor': lambda: f"M.tor({f(a[0])}f, {f(a[1])}f, {a[2]}, {a[3]})", 'pl': lambda: f"M.pl({f(a[0])}f, {f(a[1])}f)"}[kind]()
        args = [KN[node], mesh, 'm.' + mat] + [f(v) + 'f' for v in pos + rot]
        if sc != (1, 1, 1): args += [f(v) + 'f' for v in sc]
        line = f"        p({', '.join(args)})"
        tail = []
        if st: tail.append(f"stage = {st}")
        if fl: tail.append("shadow = false")
        if tail: line = f"        p({', '.join(args)}).apply {{ {'; '.join(tail)} }}"
        out.append(line)
    out.append("    }")
    return "\n".join(out)


def js(name, fn, rnd):
    g = Gen(rnd); fn(g)
    out = [f"  {name}(body){{", "    const m = this.m, j = this.j;", "    " + JNODES.replace("s*.44", f"s*{f(SHX[name])}")]
    for node, kind, a, mat, pos, rot, sc, st, fl in g.parts:
        geo = {'rb': lambda: f"RB({f(a[0])},{f(a[1])},{f(a[2])},{f(a[3])})", 'cyl': lambda: f"new THREE.CylinderGeometry({f(a[0])},{f(a[1])},{f(a[2])},{a[3]})",
               'sph': lambda: f"new THREE.SphereGeometry({f(a[0])},{a[1]},{a[2]})", 'tor': lambda: f"new THREE.TorusGeometry({f(a[0])},{f(a[1])},{a[2]},{a[3]})",
               'pl': lambda: f"new THREE.PlaneGeometry({f(a[0])},{f(a[1])})"}[kind]()
        line = f"    part({geo}, m.{mat}, {JN[node]}, {','.join(f(v) for v in pos + rot)})"
        if sc != (1, 1, 1): line = f"    {{ const q = part({geo}, m.{mat}, {JN[node]}, {','.join(f(v) for v in pos + rot)}); q.scale.set({','.join(f(v) for v in sc)}); }}"
        if fl: line = line.replace("    part(", "    { const q = part(", 1) + "; q.castShadow = false; }"
        out.append(line + ";")
    out.append("  }")
    return "\n".join(out)


if __name__ == '__main__':
    which = sys.argv[1] if len(sys.argv) > 1 else 'both'
    blocks = [('buildTankRound', tank, True), ('buildTankSquare', tank, False), ('buildRocketRound', rocket, True), ('buildRocketSquare', rocket, False)]
    if which in ('kt', 'both'): print("\n\n".join(kotlin(n, fn, r) for n, fn, r in blocks))
    if which in ('js', 'both'): print("\n".join(js(n, fn, r) for n, fn, r in blocks))
