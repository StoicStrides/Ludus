package app.ludus

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.RuntimeShader
import android.graphics.Shader
import kotlin.math.abs
import kotlin.math.hypot

private const val NOISE = """
float hash(float2 p) { p = fract(p * float2(123.34, 456.21)); p += dot(p, p + 45.32); return fract(p.x * p.y); }
float noise(float2 p) {
    float2 i = floor(p); float2 f = fract(p); f = f * f * (3.0 - 2.0 * f);
    return mix(mix(hash(i), hash(i + float2(1, 0)), f.x), mix(hash(i + float2(0, 1)), hash(i + float2(1, 1)), f.x), f.y);
}
float dot2(float2 v) { return dot(v, v); }
"""

private const val HEAD = """
uniform float2 size; uniform float time; uniform float flow; uniform float2 tilt; uniform float unit;
layout(color) uniform half4 nearA; layout(color) uniform half4 deepA; layout(color) uniform half4 hueA; uniform float huedA;
layout(color) uniform half4 nearB; layout(color) uniform half4 deepB; layout(color) uniform half4 hueB; uniform float huedB;
uniform float2 from; uniform float reach; uniform float heat; uniform float pale;
layout(color) uniform half4 wash; uniform float washed;
""" + NOISE + """
float lum(half3 c) { return dot(c, half3(0.3, 0.59, 0.11)); }
half3 dye(half3 c, half3 h, float k) { return mix(c, min(h * half(lum(c) / max(lum(h), 0.06)), half3(1.0)), half(k)); }
half3 foot(half3 c, half3 h, float k, float2 p) {
    float up = smoothstep(1.02 - 0.7 * heat, 1.12, p.y / size.y + 0.02 * sin(p.x / size.x * 9.0 + flow));
    return mix(c, h * half(1.0 - 0.25 * (1.0 - pale)), half(up * k * (0.5 - 0.2 * pale)));
}
"""

/** The new colour pours out from the middle of the game, over the one before. */
private const val TAKE = """half4 main(float2 p) {
    float away = length(p - from) + (noise(p / unit / 26.0) - 0.5) * 46.0 * unit;
    half got = half(1.0 - smoothstep(reach - 44.0 * unit, reach, away));
    half4 near = mix(nearA, nearB, got); half4 deep = mix(deepA, deepB, got); half3 hue = mix(hueA, hueB, got).rgb; float hued = mix(huedA, huedB, float(got));
"""

/** The table itself. Each theme's is painted afresh as often as it needs to be, so that it can breathe, flicker or roll by. */
class Backdrop(private val style: Style) {
    private val paint = Paint()
    private val kept = Kept()
    private val box = RectF()
    /** Seconds between one painting and the next. A road that rushes past needs far more of them than a lamp that flickers. */
    private val pace = when (style.look) {
        Look.CLASSIC, Look.DOODLE -> Kept.NEVER
        Look.PIXEL -> 1 / 15f
        Look.PUB, Look.CASINO -> 1 / 20f
        Look.LIVELY -> 1 / 30f
        Look.FESTIVE -> 1 / 40f
        Look.NEON -> 1 / 60f
    } - SLACK
    private var leanX = 0f; private var leanY = 0f; private var leanAt = 0f
    private var tint = 0f
    private val shader: RuntimeShader? = runCatching { RuntimeShader(HEAD + code(style.look).replace("half4 main(float2 p) {\n", TAKE).replace("return half4(mix(c,", "return half4(mix(foot(c, hue, hued, p),")) }.getOrNull()
    private val scenery = Scenery(style)
    private var settled = true

    /** Whether it would look any different by now. */
    fun due(time: Float, tiltX: Float, tiltY: Float, washed: Float = 0f, scene: Scene? = null): Boolean {
        val since = abs(time - leanAt)
        // One more once it's all settled down, so that it isn't left part of the way there.
        if (scene != null && (if (scene.moving) since >= QUICK else !settled)) return true
        if (style.look == Look.DOODLE && scene?.motifs.orEmpty().isNotEmpty() && since >= Scenery.BOIL) return true
        return since >= pace || washed != tint || since > 1 / 30f - SLACK && (abs(tiltX - leanX) > 0.015f || abs(tiltY - leanY) > 0.015f)
    }

    /** [wash] tints everything for a moment, as when a wild card changes the colour. [scene] is what the game has to say, and it spreads out from ([x], [y]). */
    fun draw(c: Canvas, w: Float, h: Float, density: Float, time: Float, tiltX: Float, tiltY: Float, wash: Int, washed: Float, scene: Scene? = null, x: Float = w / 2, y: Float = h / 2) {
        if (due(time, tiltX, tiltY, washed, scene)) { leanX = tiltX; leanY = tiltY; leanAt = time; tint = washed; settled = scene?.moving != true }
        box.set(0f, 0f, w, h)
        kept.draw(c, box, time, Kept.NEVER, leanAt) { paint(it, w, h, density, time, tiltX, tiltY, wash, washed, scene, x, y); if (scene != null) scenery.draw(it, scene, w, h, density, time) }
    }

    private fun paint(c: Canvas, w: Float, h: Float, density: Float, time: Float, tiltX: Float, tiltY: Float, wash: Int, washed: Float, scene: Scene?, x: Float, y: Float) {
        val s = shader
        if (s != null) {
            s.setFloatUniform("size", w, h); s.setFloatUniform("time", time % 3_600f); s.setFloatUniform("tilt", tiltX, tiltY); s.setFloatUniform("unit", density)
            val was = scene?.wasHued ?: 0f; val now = scene?.hued ?: 0f
            // Paper is only tinged, or it would stop being paper.
            val much = if (style.pale) 0.2f else 1f
            fun dress(which: String, hue: Int, hued: Float) {
                s.setColorUniform("near$which", dye(style.table, hue, hued * much)); s.setColorUniform("deep$which", dye(style.deep, hue, hued * much))
                s.setColorUniform("hue$which", hue); s.setFloatUniform("hued$which", hued)
            }
            dress("A", scene?.was ?: style.accent, was); dress("B", scene?.hue ?: style.accent, now)
            val across = scene?.spread ?: 1f
            s.setFloatUniform("from", x, y); s.setFloatUniform("reach", across * across * (hypot(w, h) + 70 * density) + if (across >= 1f) 1e5f else 0f)
            s.setFloatUniform("flow", scene?.flow ?: (time % 3_600f)); s.setFloatUniform("heat", scene?.heat ?: 0f); s.setFloatUniform("pale", if (style.pale) 1f else 0f)
            s.setColorUniform("wash", wash); s.setFloatUniform("washed", washed)
            paint.shader = s
        } else if (paint.shader == null) {
            paint.shader = RadialGradient(w / 2, h * 0.4f, h * 0.7f, style.table, style.deep, Shader.TileMode.CLAMP)
        }
        c.drawRect(box, paint)
    }

    /** Frames never come at exactly the right moment, and this stops one that's a hair early from having to wait for the next. */
    private companion object { const val SLACK = 0.003f; const val QUICK = 1 / 60f - SLACK }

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
        float2 g = float2(x * 2.0, z * 2.6 + flow * 0.55);
        float2 a = abs(fract(g) - 0.5);
        float2 wide = float2(0.012 + 0.010 * z, 0.018 + 0.016 * z);
        float line = max(1.0 - smoothstep(0.0, wide.x * 2.2, 0.5 - a.x), 1.0 - smoothstep(0.0, wide.y * 2.2, 0.5 - a.y));
        float dim = smoothstep(0.0, 0.12, uv.y - sky) * (0.10 + 0.20 * smoothstep(0.62, 1.0, uv.y));
        c += dye(half3(0.77, 0.29, 1.0), hue, hued) * half(line * dim * (1.0 + heat * 0.8));
    } else {
        float2 q = floor(p / unit / 5.0);
        float s = hash(q);
        c += half3(0.8, 0.85, 1.0) * half(step(0.988, s) * (0.35 + 0.35 * sin(time * 2.0 + s * 900.0)));
    }
    float band = exp(-abs(uv.y - sky) * 42.0);
    c += dye(half3(1.0, 0.18, 0.53), hue, hued) * half(band * (0.30 + 0.05 * sin(time * 1.7)));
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
        // Velvet under a chandelier, woven with fans.
        Look.CASINO -> """
half4 main(float2 p) {
    float2 q = p / unit;
    float r = 34.0;
    float2 g = float2(q.x, q.y) / float2(r * 2.0, r);
    float best = 0.0; float inside = 0.0;
    for (int k = 1; k >= -1; k--) {
        float row = floor(g.y) + float(k);
        float x = fract(g.x + 0.5 * mod(row, 2.0)) - 0.5;
        float d = length(float2(x * r * 2.0, q.y - (row + 1.0) * r)) / r;
        if (d < 1.0 && inside < 0.5) { inside = 1.0; float s = fract(d * 4.0); best = smoothstep(0.78, 0.9, s) * (1.0 - smoothstep(0.93, 1.0, s)); }
    }
    float2 l = (p - size * float2(0.5 + tilt.x * 0.16, 0.4 + tilt.y * 0.1)) / size.y;
    float light = 1.0 - smoothstep(0.03, 0.72, length(l * float2(1.2, 1.0)));
    float nap = noise(q * float2(2.2, 0.5)) * 0.5 + hash(floor(q * 1.6)) * 0.5;
    half3 c = mix(deep.rgb, near.rgb, half(light)) * half(0.9 + nap * 0.18);
    float shine = 0.55 + 0.45 * sin((p.x + p.y * 0.6) / size.y * 7.0 + tilt.x * 3.0 + time * 0.35);
    c += dye(half3(0.89, 0.70, 0.31), hue, hued * 0.7) * half(best * (0.05 + 0.13 * light * shine));
    return half4(mix(c, wash.rgb, half(washed * 0.45)), 1.0);
}"""
        // Squared paper, with a margin that somebody has been told to stay out of.
        Look.DOODLE -> """
half4 main(float2 p) {
    float2 q = p / unit + float2(tilt.x, tilt.y) * 2.0;
    float2 g = abs(fract(q / 19.0) - 0.5) * 19.0;
    float line = max(smoothstep(9.0, 9.4, g.x), smoothstep(9.0, 9.4, g.y));
    float fibre = noise(q * 0.9) * 0.6 + noise(q * 0.13) * 0.4;
    half3 c = near.rgb * half(0.97 + 0.035 * fibre);
    c = mix(c, dye(half3(0.62, 0.78, 0.92), hue, hued), half(line * 0.55));
    float margin = 1.0 - smoothstep(0.5, 1.1, abs(q.x - 25.0));
    c = mix(c, half3(0.93, 0.42, 0.46), half(margin * 0.75));
    float fall = smoothstep(0.35, 0.95, length((p - size * float2(0.5, 0.45)) / size.y));
    c = mix(c, c * deep.rgb * 0.97, half(fall * 0.7));
    return half4(mix(c, wash.rgb, half(washed * 0.4)), 1.0);
}"""
        // Hills going by at different speeds, in very few colours, with a moon.
        Look.PIXEL -> """
half4 main(float2 p) {
    float block = 6.0 * unit;
    float2 q = floor(p / block); float2 n = floor(size / block);
    float y = q.y / n.y;
    float dither = mod(q.x + q.y, 2.0) * 0.5;
    float step1 = floor((y * 7.0) + dither) / 7.0;
    half3 sky = dye(half3(0.20, 0.17, 0.44), hue, hued);
    half3 c = mix(deep.rgb, sky, half(clamp(step1 * 1.25, 0.0, 1.0)));
    float s = hash(q + 7.0);
    if (s > 0.991 && y < 0.6) c = mix(c, half3(0.95, 0.95, 0.85), half(0.18 + 0.3 * step(0.4, sin(time * 1.5 + s * 700.0))));
    float2 m = q - floor(n * float2(0.8, 0.2));
    if (dot2(m) < 30.0) c = half3(0.98, 0.93, 0.72);
    if (dot2(m - float2(2.0, -1.0)) < 24.0) c = mix(deep.rgb, sky, half(0.25));
    for (int k = 0; k < 3; k++) {
        float f = float(k);
        float x = q.x + floor(time * (1.0 + f * 1.4) + tilt.x * (3.0 + f * 4.0)) + f * 37.0;
        float hill = floor((noise(float2(x * (0.07 - f * 0.012), f * 9.0)) * 0.6 + noise(float2(x * 0.19, f * 5.0)) * 0.22) * n.y * (0.22 - f * 0.03));
        float top = floor(n.y * (0.72 + f * 0.1)) - hill;
        if (q.y >= top) { c = dye(mix(half3(0.17, 0.16, 0.42), half3(0.07, 0.10, 0.24), half(f / 2.0)), hue, hued); if (q.y < top + 1.0) c = mix(c, dye(half3(0.36, 0.42, 0.85), hue, hued), half(0.55 - f * 0.13)); }
    }
    return half4(mix(c, wash.rgb, half(washed * 0.45)), 1.0);
}"""
        // A window at night with snow coming down past it, and the glow of a tree somewhere behind you.
        Look.FESTIVE -> """
float flakes(float2 q, float scale, float speed, float t) {
    float2 g = float2(q.x / scale, q.y / scale - t * speed);
    float2 cell = floor(g);
    float r = hash(cell);
    float2 at = float2(0.25 + 0.5 * hash(cell + 3.1) + 0.16 * sin(t * (0.6 + r) + r * 40.0), 0.25 + 0.5 * hash(cell + 9.7));
    float d = length(fract(g) - at);
    return step(0.45, r) * (1.0 - smoothstep(0.03 + 0.05 * r, 0.09 + 0.07 * r, d));
}
half4 main(float2 p) {
    float2 q = p / unit + tilt * 10.0;
    float2 l = (p - size * float2(0.5, 0.46)) / size.y;
    float light = 1.0 - smoothstep(0.04, 0.8, length(l * float2(1.15, 1.0)));
    half3 c = mix(deep.rgb, near.rgb, half(light));
    for (int k = 0; k < 9; k++) {
        float f = float(k);
        float2 at = float2(hash(float2(f, 1.0)), hash(float2(f, 2.0))) * size;
        float glow = exp(-length(p - at) / unit / (18.0 + 14.0 * hash(float2(f, 3.0)))) * (0.10 + 0.06 * sin(time * (0.7 + f * 0.13) + f * 2.0));
        half3 bulb = f < 3.0 ? half3(0.95, 0.75, 0.3) : (f < 6.0 ? half3(0.9, 0.2, 0.2) : half3(0.3, 0.85, 0.5));
        c += dye(bulb, hue, hued * 0.85) * half(glow * (1.0 + heat));
    }
    float snow = flakes(q, 64.0, 0.42, flow) * 0.42 + flakes(q + 31.0, 40.0, 0.5, flow) * 0.26 + flakes(q + 77.0, 25.0, 0.55, flow) * 0.15;
    c = mix(c, half3(0.96, 0.98, 1.0), half(snow));
    return half4(mix(c, wash.rgb, half(washed * 0.45)), 1.0);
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
