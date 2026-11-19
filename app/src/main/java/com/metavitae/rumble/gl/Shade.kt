package com.metavitae.rumble.gl

import android.graphics.Bitmap
import android.opengl.GLES20
import android.opengl.GLUtils

/** A surface: colour, how metal it is, how rough, how much glossy clear coat, how much it glows, and an optional picture. */
class Mat(var r: Float, var g: Float, var b: Float, val metal: Float, val rough: Float, val coat: Float = 0f,
               val glow: FloatArray? = null, var tex: Tex? = null, var alpha: Float = 1f) {
    companion object {
        fun rgb(hex: Int, metal: Float, rough: Float, coat: Float = 0f) =
            Mat(((hex shr 16) and 255) / 255f, ((hex shr 8) and 255) / 255f, (hex and 255) / 255f, metal, rough, coat)
    }
    var glowK = 1f
}

class Tex(var bmp: Bitmap) {
    var id = 0; var dirty = true
    fun bind(unit: Int) {
        if (id == 0) { val t = IntArray(1); GLES20.glGenTextures(1, t, 0); id = t[0] }
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0 + unit); GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, id)
        if (dirty) {
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR_MIPMAP_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
            GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
            GLUtils.texImage2D(GLES20.GL_TEXTURE_2D, 0, bmp, 0); GLES20.glGenerateMipmap(GLES20.GL_TEXTURE_2D); dirty = false
        }
    }
    fun lost() { id = 0; dirty = true }
}

/**
 * Rumble's own shading (the three.js look, by hand): a warm key light from above, a cool fill, a sky/floor ambient,
 * and a made-up studio around every shiny part (a bright ceiling with light strips over a dark floor), so chrome
 * reflects and the enamel paint has a clear-coat shine. Colours are worked out in linear light and tone-mapped.
 */
object Shade {
    var lit = 0; var flat = 0; var cam = 0; var cam4 = 0
    private const val LIT_V = """
uniform mat4 uMVP; uniform mat4 uM; attribute vec3 aP; attribute vec3 aN; attribute vec2 aT;
varying vec3 vW; varying vec3 vN; varying vec2 vT;
void main(){ vec4 w = uM * vec4(aP,1.0); vW = w.xyz; vN = mat3(uM) * aN; vT = aT; gl_Position = uMVP * vec4(aP,1.0); }"""
    private const val LIT_F = """
precision mediump float;
uniform vec3 uCol; uniform float uMetal; uniform float uRough; uniform float uCoat; uniform vec3 uGlow; uniform float uAlpha;
uniform vec3 uEye; uniform vec3 uKey; uniform vec3 uKeyCol; uniform vec3 uRimA; uniform vec3 uRimB; uniform float uExp;
uniform sampler2D uTex; uniform float uUseTex; uniform float uDark;
varying vec3 vW; varying vec3 vN; varying vec2 vT;
vec3 lin(vec3 c){ return c*c; }
vec3 studio(vec3 r){
  float up = r.y;
  vec3 c = mix(vec3(0.05,0.05,0.08), vec3(0.75,0.78,0.9), smoothstep(-0.25, 0.55, up));
  c += vec3(2.4) * smoothstep(0.92, 0.98, abs(sin(r.x*3.0 + r.z*1.3))) * smoothstep(0.35, 0.8, up);   // light strips
  c += vec3(1.6,1.5,1.3) * pow(max(0.0, dot(r, normalize(vec3(0.1,0.9,0.4)))), 40.0);                // the key lamp
  return c;
}
void main(){
  vec3 N = normalize(vN); vec3 V = normalize(uEye - vW); if (dot(N,V) < 0.0) N = -N;
  vec3 base = lin(uCol); if (uUseTex > 0.5) base *= lin(texture2D(uTex, vT).rgb);
  vec3 L = normalize(uKey); vec3 H = normalize(L + V);
  float nl = max(dot(N,L), 0.0), nh = max(dot(N,H), 0.0);
  float shin = mix(180.0, 8.0, uRough);
  vec3 amb = mix(vec3(0.05,0.03,0.03), vec3(0.20,0.22,0.36), N.y*0.5+0.5);
  vec3 rim = uRimA * max(0.0, dot(N, normalize(vec3(-1.0,0.4,-0.8)))) + uRimB * max(0.0, dot(N, normalize(vec3(1.0,0.4,-0.8))));
  vec3 diff = base * (amb + uKeyCol*nl + rim*0.6 + vec3(0.18,0.2,0.28)*max(0.0, dot(N, normalize(vec3(-0.5,0.4,0.9)))));
  vec3 R = reflect(-V, N);
  vec3 env = studio(R) * (1.0 - uDark*0.55);
  float fres = 0.04 + 0.96*pow(1.0 - max(dot(N,V),0.0), 5.0);
  vec3 spec = uKeyCol * pow(nh, shin) * (1.0 - uRough*0.8);
  vec3 col = mix(diff, base*env*mix(1.0, 0.55, uRough) + spec*base*2.0, uMetal);
  col += (1.0-uMetal) * (spec*0.5 + env*fres*(0.08 + 0.6*uCoat)*(1.0-uRough*0.7));
  col += uGlow;
  col *= uExp;
  col = (col*(2.51*col+0.03))/(col*(2.43*col+0.59)+0.14);                // ACES tone mapping (as three.js)
  gl_FragColor = vec4(sqrt(clamp(col,0.0,1.0)), uAlpha);
}"""
    private const val FLAT_V = """uniform mat4 uMVP; attribute vec3 aP; attribute vec2 aT; varying vec2 vT; void main(){ vT = aT; gl_Position = uMVP*vec4(aP,1.0); gl_PointSize = 6.0; }"""
    private const val FLAT_F = """precision mediump float; uniform vec4 uC; uniform float uSoft; varying vec2 vT;
void main(){ float a = uC.a; if (uSoft > 0.5){ float d = length(vT - vec2(0.5))*2.0; a *= smoothstep(1.0, 0.0, d); } gl_FragColor = vec4(uC.rgb*a, a); }"""
    private const val CAM_V = "attribute vec2 p; attribute vec2 t; varying vec2 v; void main(){ v=t; gl_Position=vec4(p,0.0,1.0); }"
    private const val CAM_F = "#extension GL_OES_EGL_image_external : require\nprecision mediump float; varying vec2 v; uniform samplerExternalOES s; void main(){ gl_FragColor=vec4(texture2D(s,v).rgb,1.0); }"

    /** the camera picture drawn through the steadied view: its corners arrive already placed (x, y, z, w) */
    private const val CAM4_V = "attribute vec4 p; attribute vec2 t; varying vec2 v; void main(){ v=t; gl_Position=p; }"
    fun init() { lit = program(LIT_V, LIT_F); flat = program(FLAT_V, FLAT_F); cam = program(CAM_V, CAM_F); cam4 = program(CAM4_V, CAM_F); loc.clear() }
    private val loc = HashMap<String, Int>()
    fun u(p: Int, n: String): Int = loc.getOrPut("$p/$n") { GLES20.glGetUniformLocation(p, n) }
    fun a(p: Int, n: String): Int = loc.getOrPut("$p@$n") { GLES20.glGetAttribLocation(p, n) }

    private fun program(vs: String, fs: String): Int {
        fun sh(type: Int, src: String) = GLES20.glCreateShader(type).also { GLES20.glShaderSource(it, src); GLES20.glCompileShader(it)
            val ok = IntArray(1); GLES20.glGetShaderiv(it, GLES20.GL_COMPILE_STATUS, ok, 0); if (ok[0] == 0) android.util.Log.e("Rumble", "shader: " + GLES20.glGetShaderInfoLog(it)) }
        return GLES20.glCreateProgram().also { GLES20.glAttachShader(it, sh(GLES20.GL_VERTEX_SHADER, vs)); GLES20.glAttachShader(it, sh(GLES20.GL_FRAGMENT_SHADER, fs)); GLES20.glLinkProgram(it) }
    }
}
