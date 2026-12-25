package app.ludus

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RuntimeShader
import android.graphics.Shader

private const val NOISE = """
float hash(float2 p) { p = fract(p * float2(123.34, 456.21)); p += dot(p, p + 45.32); return fract(p.x * p.y); }
float noise(float2 p) {
    float2 i = floor(p); float2 f = fract(p); f = f * f * (3.0 - 2.0 * f);
    return mix(mix(hash(i), hash(i + float2(1, 0)), f.x), mix(hash(i + float2(0, 1)), hash(i + float2(1, 1)), f.x), f.y);
}
"""

private const val HEAD = """
uniform float2 size; uniform float time; uniform float2 tilt; uniform float unit;
layout(color) uniform half4 near; layout(color) uniform half4 deep; layout(color) uniform half4 wash; uniform float washed;
""" + NOISE

/** The table itself. Each theme's is painted afresh for every frame, so that it can breathe, flicker or roll by. */
class Backdrop(private val style: Style) {
    private val paint = Paint()
    private val shader: RuntimeShader? = runCatching { RuntimeShader(HEAD + code(style.look)) }.getOrNull()

    /** [wash] tints everything for a moment, as when a wild card changes the colour. */
    fun draw(c: Canvas, w: Float, h: Float, density: Float, time: Float, tiltX: Float, tiltY: Float, wash: Int, washed: Float) {
        val s = shader
        if (s != null) {
            s.setFloatUniform("size", w, h); s.setFloatUniform("time", time % 3_600f); s.setFloatUniform("tilt", tiltX, tiltY); s.setFloatUniform("unit", density)
            s.setColorUniform("near", style.table); s.setColorUniform("deep", style.deep); s.setColorUniform("wash", wash); s.setFloatUniform("washed", washed)
            paint.shader = s
        } else if (paint.shader == null) {
            paint.shader = RadialGradient(w / 2, h * 0.4f, h * 0.7f, style.table, style.deep, Shader.TileMode.CLAMP)
        }
        c.drawRect(-w, -h, w * 2, h * 2, paint)
    }

    private fun code(look: Look) = when (look) {
        // Baize: fibres, a lamp overhead, and the corners in shadow.
        Look.CLASSIC -> """
half4 main(float2 p) {
    float2 q = p / unit;
    float2 l = (p - size * float2(0.5 + tilt.x * 0.14, 0.4 + tilt.y * 0.1)) / size.y;
    float light = 1.0 - smoothstep(0.05, 0.82, length(l * float2(1.25, 1.0)));
    float fibre = hash(floor(q * 1.7)) * 0.5 + noise(q * float2(0.9, 2.6)) * 0.5;
    half3 c = mix(deep.rgb, near.rgb, half(light)) * half(0.93 + fibre * 0.13);
    return half4(mix(c, wash.rgb, half(washed * 0.5)), 1.0);
}"""
        // Soft spots that swell and drift as if the rug were breathing.
        Look.LIVELY -> """
half4 main(float2 p) {
    float2 q = p / unit / 74.0 + float2(time * 0.05, time * 0.035) + tilt * 0.18;
    q.x += floor(q.y) * 0.5;
    float2 cell = floor(q); float2 f = fract(q) - 0.5;
    float r = 0.2 + 0.09 * sin(time * 1.3 + hash(cell) * 6.28);
    float dot1 = 1.0 - smoothstep(r - 0.02, r + 0.02, length(f));
    float fall = smoothstep(0.2, 0.95, length((p - size * float2(0.5, 0.42)) / size.y));
    half3 c = mix(near.rgb, deep.rgb, half(fall));
    c = mix(c, c * 1.0 + half3(0.07, 0.09, 0.08), half(dot1));
    return half4(mix(c, wash.rgb, half(washed * 0.45)), 1.0);
}"""
        // A road of light that never arrives anywhere.
        Look.NEON -> """
half4 main(float2 p) {
    float2 uv = p / size;
    float sky = 0.24;
    half3 c = mix(near.rgb, deep.rgb, half(smoothstep(0.0, 1.0, abs(uv.y - sky) * 1.7)));
    if (uv.y > sky) {
        float z = 0.16 / (uv.y - sky + 0.012);
        float x = (uv.x - 0.5 + tilt.x * 0.05) * z * 3.4;
        float2 g = float2(x * 2.0, z * 2.6 + time * 0.55);
        float2 a = abs(fract(g) - 0.5);
        float2 wide = float2(0.012 + 0.010 * z, 0.018 + 0.016 * z);
        float line = max(1.0 - smoothstep(0.0, wide.x * 2.2, 0.5 - a.x), 1.0 - smoothstep(0.0, wide.y * 2.2, 0.5 - a.y));
        float dim = smoothstep(0.0, 0.12, uv.y - sky) * (0.10 + 0.20 * smoothstep(0.62, 1.0, uv.y));
        c += half3(0.77, 0.29, 1.0) * half(line * dim);
    } else {
        float2 q = floor(p / unit / 5.0);
        float s = hash(q);
        c += half3(0.8, 0.85, 1.0) * half(step(0.988, s) * (0.35 + 0.35 * sin(time * 2.0 + s * 900.0)));
    }
    float band = exp(-abs(uv.y - sky) * 42.0);
    c += half3(1.0, 0.18, 0.53) * half(band * (0.30 + 0.05 * sin(time * 1.7)));
    c *= half(0.93 + 0.07 * sin(p.y / unit * 3.1));
    return half4(mix(c, wash.rgb, half(washed * 0.4)), 1.0);
}"""
        // Old boards under a lamp that flickers now and then, with the rings of a few hundred pints.
        Look.PUB -> """
float ring(float2 q, float2 at, float r) { float d = abs(length(q - at) - r + noise(q * 0.12) * 1.6); return (1.0 - smoothstep(0.4, 2.6, d)) * (0.45 + 0.55 * noise(q * 0.07 + at)); }
half4 main(float2 p) {
    float2 q = p / unit;
    float plank = floor(q.x / 92.0);
    float2 g = float2(q.x + plank * 37.0, q.y + plank * 311.0);
    float wave = noise(g * float2(0.035, 0.006)) * 9.0;
    float grain = 0.5 + 0.5 * sin((g.x * 0.42 + wave * 3.2 + noise(g * float2(0.25, 0.02)) * 2.6));
    float fine = noise(g * float2(1.4, 0.05));
    half3 c = near.rgb * half(0.66 + 0.24 * grain + 0.24 * fine + 0.10 * hash(float2(plank, 3.0)));
    float seam = abs(fract(q.x / 92.0) - 0.5) * 92.0;
    c *= half(0.35 + 0.65 * smoothstep(0.4, 2.2, 46.0 - seam));
    float stain = ring(q, float2(76.0, size.y / unit * 0.63), 34.0) + ring(q, float2(size.x / unit - 58.0, size.y / unit * 0.52), 36.0) + ring(q, float2(size.x / unit - 92.0, size.y / unit * 0.56), 35.0);
    c *= half(1.0 - 0.32 * clamp(stain, 0.0, 1.0));
    float flicker = 0.97 + 0.03 * noise(float2(time * 5.0, 1.0)) - 0.05 * step(0.985, noise(float2(time * 1.7, 9.0)));
    float light = 1.0 - smoothstep(0.02, 0.74, length((p - size * float2(0.5 + tilt.x * 0.12, 0.38 + tilt.y * 0.08)) / size.y));
    c = mix(deep.rgb * c * 1.6, c * half3(1.30, 1.08, 0.80), half(light * flicker));
    return half4(mix(c, wash.rgb, half(washed * 0.4)), 1.0);
}"""
    }
}

/** Burns a picture of a card away from the edges, with a glowing line where the fire has got to. */
class Burning {
    private val shader: RuntimeShader? = runCatching {
        RuntimeShader("""
uniform shader card; uniform float2 size; uniform float t; uniform float seed;
layout(color) uniform half4 hot; layout(color) uniform half4 char;
""" + NOISE + """
half4 main(float2 p) {
    float2 uv = p / size;
    float n = noise(uv * 5.0 + seed) * 0.55 + noise(uv * 13.0 + seed * 2.0) * 0.3 + noise(uv * 31.0) * 0.15;
    float edge = min(min(uv.x, 1.0 - uv.x), min(uv.y, 1.0 - uv.y));
    float left = n * 0.62 + edge * 0.85 + 0.03 - t * 1.12;
    half4 c = card.eval(p);
    if (left < 0.0) return half4(0.0);
    c.rgb = mix(char.rgb * c.a, c.rgb, half(smoothstep(0.03, 0.2, left)));
    c.rgb = mix(hot.rgb * c.a, c.rgb, half(smoothstep(0.0, 0.055, left)));
    return c;
}""")
    }.getOrNull()

    /** Sets up [paint] to draw a card that has burned as far as [t], which goes from 0 to 1. */
    fun on(paint: Paint, card: Shader, w: Float, h: Float, t: Float, seed: Float, hot: Int): Boolean {
        val s = shader ?: return false
        s.setInputShader("card", card)
        s.setFloatUniform("size", w, h); s.setFloatUniform("t", t); s.setFloatUniform("seed", seed)
        s.setColorUniform("hot", hot); s.setColorUniform("char", Color.rgb(24, 14, 10))
        paint.shader = s
        return true
    }
}
