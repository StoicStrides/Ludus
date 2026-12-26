package app.ludus

import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

enum class Bit { DOT, SPARK, EMBER, SMOKE, CONFETTI, SHAPE, SHARD }

/** Everything on the table that isn't a card: sparks, smoke, shock waves, words that slam down, and shaking. */
class Effects(private val style: Style, private val d: Float) {
    private class Speck(
        var x: Float, var y: Float, var vx: Float, var vy: Float, var age: Float, val life: Float, val size: Float,
        val color: Int, val bit: Bit, val fall: Float, val drag: Float, var turn: Float, val spin: Float, val path: Path?,
    )
    private class Wave(val x: Float, val y: Float, val color: Int, val far: Float, val life: Float, val thick: Float) { var age = 0f }
    private class Pop(val x: Float, val y: Float, val text: String, val color: Int, val size: Float) { var age = 0f; val kept = Kept() }
    private class Banner(val text: String, val under: String?, val color: Int, val y: Float, val hold: Float) { var age = 0f; val kept = Kept() }
    class Bubble(val text: String, val hold: Float) { var age = 0f; val kept = Kept() }

    private val specks = ArrayList<Speck>()
    private val waves = ArrayList<Wave>()
    private val pops = ArrayList<Pop>()
    private val banners = ArrayList<Banner>()
    val bubbles = HashMap<Int, Bubble>()
    private val random = Random.Default
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val box = RectF()
    private val room = RectF()
    private val halos = Halos()
    private val shard = Path().apply { moveTo(-1f, 0.5f); lineTo(0.2f, -1f); lineTo(1f, 0.7f); close() }

    private var shaking = 0f
    var shakeX = 0f; private set
    var shakeY = 0f; private set
    private var flash = 0f
    private var flashColor = Color.WHITE
    /** With this off there's no shaking and no flashing, and far fewer bits flying about. */
    var full = true

    val quiet: Boolean get() = specks.isEmpty() && waves.isEmpty() && pops.isEmpty() && banners.isEmpty() && bubbles.isEmpty() && shaking < 0.1f && flash <= 0f

    fun clear() { specks.clear(); waves.clear(); pops.clear(); banners.clear(); bubbles.clear(); shaking = 0f; flash = 0f }

    fun shake(much: Float) { if (full) shaking = maxOf(shaking, much * d) }
    fun flash(color: Int, much: Float) { if (full) { flash = much; flashColor = color } }
    fun wave(x: Float, y: Float, color: Int, far: Float = 180f, life: Float = 0.55f, thick: Float = 9f) { waves += Wave(x, y, color, far * d, life, thick * d) }
    fun pop(x: Float, y: Float, text: String, color: Int = style.chalk, size: Float = 26f) { pops += Pop(x, y, text, color, size * d) }
    fun banner(text: String, color: Int, y: Float, under: String? = null, hold: Float = 0.85f) { banners.clear(); banners += Banner(text, under, color, y, hold) }
    fun say(place: Int, text: String, hold: Float = 1.7f) { bubbles[place] = Bubble(text, hold) }

    /** Throws out [n] bits. [up] adds a push upwards, and speeds are in dp a second. */
    fun burst(bit: Bit, n: Int, x: Float, y: Float, colors: IntArray, speed: Float, life: Float = 0.9f, size: Float = 5f, up: Float = 0f, fall: Float = 900f, spread: Float = 0f, drag: Float = 1.6f, paths: List<Path> = emptyList()) {
        val count = if (full) n else n / 4
        repeat(count) {
            if (specks.size > 700) return
            val a = random.nextFloat() * 2 * PI.toFloat()
            val v = speed * d * (0.25f + 0.75f * random.nextFloat())
            specks += Speck(
                x + (random.nextFloat() - 0.5f) * spread * d, y + (random.nextFloat() - 0.5f) * spread * d, cos(a) * v, sin(a) * v - up * d * (0.6f + 0.6f * random.nextFloat()),
                0f, life * (0.55f + 0.6f * random.nextFloat()), size * d * (0.5f + random.nextFloat()), colors[random.nextInt(colors.size)], bit, fall * d, drag,
                random.nextFloat() * 360, (random.nextFloat() - 0.5f) * 900, paths.randomOrNull(random),
            )
        }
    }

    private val party get() = if (style.look == Look.CLASSIC) intArrayOf(Color.WHITE, style.suits[1], style.good, style.riot[3]) else style.seats

    /** For whoever has just won something. */
    fun confetti(x: Float, y: Float, n: Int = 90) = when (style.look) {
        Look.NEON -> { burst(Bit.SPARK, n, x, y, party, 620f, 1.1f, 3.4f, 260f, 520f); wave(x, y, style.accent, 260f) }
        Look.PUB -> burst(Bit.CONFETTI, n, x, y, intArrayOf(style.accent, Color.parseColor("#F6D27A"), Color.parseColor("#B87A22")), 420f, 1.8f, 7f, 520f, 1_000f)
        Look.LIVELY -> burst(Bit.SHAPE, n, x, y, party, 460f, 1.9f, 15f, 560f, 950f, paths = listOf(Shapes.star, Shapes.heart, Shapes.circle, Shapes.triangle))
        Look.CASINO -> { burst(Bit.CONFETTI, n, x, y, intArrayOf(CardArt.GOLD, style.accent, Color.parseColor("#FFF0B8"), style.riot[0]), 470f, 1.9f, 8f, 620f, 1_050f); burst(Bit.SHAPE, n / 5, x, y, intArrayOf(style.riot[0], style.riot[2], style.riot[3], Color.WHITE), 420f, 1.7f, 16f, 640f, 950f, paths = listOf(Shapes.circle)) }
        Look.DOODLE -> burst(Bit.SHAPE, n, x, y, party, 430f, 1.8f, 15f, 520f, 900f, paths = listOf(Shapes.star, Shapes.heart, Shapes.triangle, Shapes.kite))
        Look.PIXEL -> burst(Bit.SHAPE, n, x, y, party, 460f, 1.6f, 11f, 640f, 1_000f, paths = listOf(Shapes.block))
        Look.FESTIVE -> { burst(Bit.CONFETTI, n / 2, x, y, intArrayOf(style.accent, style.good, Color.WHITE, style.riot[2]), 440f, 2f, 8f, 480f, 950f); burst(Bit.SHAPE, n / 2, x, y, intArrayOf(Color.WHITE), 360f, 2.4f, 14f, 170f, 600f, paths = listOf(Shapes.flake)) }
        Look.CLASSIC -> burst(Bit.SHAPE, n, x, y, intArrayOf(Color.WHITE, style.suits[1], style.suits[0]), 420f, 1.8f, 14f, 540f, 950f, paths = listOf(Shapes.heart, Shapes.spade, Shapes.diamond, Shapes.club))
    }

    /** Whatever gets knocked up when a card hits the table. */
    fun land(x: Float, y: Float, hard: Boolean, color: Int) = when (style.look) {
        Look.CLASSIC -> if (hard) burst(Bit.DOT, 7, x, y, intArrayOf(fade(Color.WHITE, 0.35f)), 120f, 0.35f, 2.2f, 0f, 0f, 70f, 4f) else Unit
        Look.LIVELY -> burst(Bit.SHAPE, if (hard) 9 else 4, x, y, intArrayOf(Color.WHITE, style.good, color), 230f, 0.55f, 9f, 60f, 300f, 70f, paths = listOf(Shapes.star, Shapes.circle))
        Look.NEON -> { burst(Bit.SPARK, if (hard) 22 else 9, x, y, intArrayOf(color, Color.WHITE), 420f, 0.42f, 2.4f, 0f, 200f, 60f); wave(x, y, color, if (hard) 130f else 80f, 0.35f, 4f) }
        Look.CASINO -> { burst(Bit.DOT, if (hard) 12 else 4, x, y, intArrayOf(style.accent, Color.parseColor("#FFF0B8")), 200f, 0.6f, 2.4f, 0f, 60f, 70f, 3f); if (hard) wave(x, y, style.accent, 110f, 0.4f, 2f) else Unit }
        Look.DOODLE -> if (hard) burst(Bit.SHAPE, 6, x, y, intArrayOf(style.ink, style.suits[1]), 200f, 0.5f, 9f, 40f, 260f, 70f, paths = listOf(Shapes.star, Shapes.triangle)) else Unit
        Look.PIXEL -> burst(Bit.SHAPE, if (hard) 12 else 5, x, y, intArrayOf(color, Color.WHITE), 260f, 0.4f, 7f, 0f, 200f, 64f, paths = listOf(Shapes.block))
        Look.FESTIVE -> burst(Bit.DOT, if (hard) 14 else 6, x, y, intArrayOf(fade(Color.WHITE, 0.85f)), 170f, 0.7f, 3f, 10f, 160f, 70f, 3f)
        Look.PUB -> burst(Bit.SMOKE, if (hard) 7 else 3, x, y, intArrayOf(fade(Color.parseColor("#D8B98A"), 0.30f)), 90f, 0.6f, 15f, 0f, -20f, 70f, 3f)
    }

    fun step(dt: Float) {
        val it = specks.iterator()
        for (s in it) {
            s.age += dt
            if (s.age > s.life) { it.remove(); continue }
            val slow = exp(-s.drag * dt)
            s.vx *= slow; s.vy = s.vy * slow + s.fall * dt
            s.x += s.vx * dt; s.y += s.vy * dt; s.turn += s.spin * dt
        }
        waves.removeAll { w -> w.age += dt; w.age > w.life }
        pops.removeAll { o -> o.age += dt; o.age > 1.15f }
        banners.removeAll { b -> b.age += dt; b.age > b.hold + 0.5f }
        bubbles.values.removeAll { b -> b.age += dt; b.age > b.hold }
        shaking *= exp(-6.5f * dt)
        if (shaking < 0.1f) shaking = 0f
        shakeX = (random.nextFloat() * 2 - 1) * shaking; shakeY = (random.nextFloat() * 2 - 1) * shaking
        flash = (flash - dt * 2.6f).coerceAtLeast(0f)
    }

    fun drawWaves(c: Canvas) {
        for (w in waves) {
            val t = w.age / w.life
            val out = 1 - (1 - t) * (1 - t) * (1 - t)
            p.reset(); p.isAntiAlias = true; p.style = Paint.Style.STROKE; p.strokeWidth = w.thick * (1 - t) + 1; p.color = fade(w.color, (1 - t) * 0.85f)
            if (style.look == Look.NEON) p.blendMode = BlendMode.PLUS
            c.drawCircle(w.x, w.y, w.far * out, p)
        }
    }

    fun drawSpecks(c: Canvas) {
        for (s in specks) {
            val t = s.age / s.life
            val a = min(1f, (1 - t) * 2.4f)
            p.reset(); p.isAntiAlias = true; p.color = fade(s.color, a)
            when (s.bit) {
                Bit.DOT -> c.drawCircle(s.x, s.y, s.size, p)
                Bit.SPARK -> {
                    p.strokeWidth = s.size * (1 - t * 0.6f); p.strokeCap = Paint.Cap.ROUND; if (style.dark) p.blendMode = BlendMode.PLUS
                    c.drawLine(s.x, s.y, s.x - s.vx * 0.035f, s.y - s.vy * 0.035f, p)
                }
                Bit.EMBER -> {
                    val r = s.size * (1 - t * 0.5f)
                    // Adding light to green or teal would turn fire into lime.
                    if (style.dark) p.blendMode = BlendMode.PLUS
                    p.color = fade(s.color, a * 0.3f); c.drawCircle(s.x, s.y, r * 2.4f, p)
                    p.color = fade(blend(s.color, Color.WHITE, 0.5f * (1 - t)), a); c.drawCircle(s.x, s.y, r, p)
                }
                Bit.SMOKE -> {
                    halos.draw(c, Halo.PUFF, s.x, s.y, s.size * (1 + t * 2.6f), s.color, (1 - t) * (t * 8).coerceAtMost(1f))
                }
                Bit.CONFETTI, Bit.SHARD -> {
                    val flat = if (s.bit == Bit.SHARD) 1f else abs(cos(s.turn * 0.03f)).coerceAtLeast(0.12f)
                    c.save(); c.translate(s.x, s.y); c.rotate(s.turn)
                    if (s.bit == Bit.SHARD) { c.scale(s.size, s.size); c.drawPath(shard, p) }
                    else c.drawOval(-s.size, -s.size * flat, s.size, s.size * flat, p)
                    c.restore()
                }
                Bit.SHAPE -> {
                    c.save(); c.translate(s.x, s.y); c.rotate(s.turn); c.scale(s.size * 1.3f, s.size * 1.3f)
                    s.path?.let { c.drawPath(it, p) }
                    c.restore()
                }
            }
        }
    }

    /** Big letters with an edge round them, so that they can be read on top of anything. */
    fun letters(c: Canvas, text: String, x: Float, y: Float, size: Float, color: Int, alpha: Float = 1f, most: Float = Float.MAX_VALUE) {
        p.reset(); p.isAntiAlias = true
        style.display.on(p)
        p.textSize = size * style.swell; p.textAlign = Paint.Align.CENTER
        val wide = p.measureText(text)
        if (wide > most) p.textSize *= most / wide
        val base = y - (p.ascent() + p.descent()) / 2
        when (style.look) {
            Look.NEON -> {
                p.color = fade(color, alpha)
                p.setShadowLayer(size * 0.35f, 0f, 0f, fade(color, alpha))
                c.drawText(text, x, base, p); c.drawText(text, x, base, p)
                p.clearShadowLayer(); p.color = fade(blend(color, Color.WHITE, 0.65f), alpha)
                c.drawText(text, x, base, p)
            }
            else -> {
                p.style = Paint.Style.STROKE; p.strokeJoin = Paint.Join.ROUND
                p.strokeWidth = size * if (style.look == Look.LIVELY) 0.26f else 0.16f
                p.color = fade(style.edge, alpha)
                if (style.look == Look.PIXEL) p.strokeJoin = Paint.Join.MITER
                c.drawText(text, x, base + size * if (style.look == Look.LIVELY) 0.06f else 0.03f, p)
                p.style = Paint.Style.FILL; p.color = fade(color, alpha)
                c.drawText(text, x, base, p)
            }
        }
    }

    fun drawWords(c: Canvas, w: Float, h: Float) {
        for (o in pops) {
            val t = o.age / 1.15f
            val grow = if (t < 0.18f) springy(t / 0.18f) else 1f
            c.save(); c.translate(o.x.coerceIn(30 * d, w - 30 * d), o.y - 46 * d * (1 - (1 - t) * (1 - t))); c.scale(grow.coerceAtLeast(0.01f), grow.coerceAtLeast(0.01f))
            room.set(-w * 0.36f, -o.size * 1.2f, w * 0.36f, o.size * 1.2f)
            o.kept.draw(c, room, 0f, Kept.NEVER, null, ((1 - t) * 3f).coerceAtMost(1f)) { letters(it, o.text, 0f, 0f, o.size, o.color, 1f, w * 0.6f) }
            c.restore()
        }
        for (b in banners) {
            val into = (b.age / 0.26f).coerceAtMost(1f)
            val out = ((b.age - b.hold) / 0.5f).coerceIn(0f, 1f)
            val s = (1 + (1 - into) * (1 - into) * 1.9f) * (1 + out * 0.35f)
            val a = (into * 1.6f).coerceAtMost(1f) * (1 - out)
            c.save()
            c.translate(w / 2, b.y); c.scale(s, s)
            if (style.look != Look.CLASSIC) c.rotate(3f * (1 - into))
            room.set(-w * 0.54f, -88 * d, w * 0.54f, 104 * d)
            b.kept.draw(c, room, 0f, Kept.NEVER, null, a) {
                // It's kept at the angle that it ends up at, so that it's as sharp as it can be while it's being read.
                if (style.look != Look.CLASSIC) it.rotate(-4f)
                letters(it, b.text, 0f, 0f, 62 * d, b.color, 1f, w * 0.9f)
                b.under?.let { under -> letters(it, under, 0f, 48 * d, 22 * d, style.chalk, 1f, w * 0.85f) }
            }
            c.restore()
        }
        if (flash > 0) { p.reset(); p.color = fade(flashColor, flash); c.drawRect(-w, -h, w * 2, h * 2, p) }
    }

    /** Overshoots, and then settles at 1. */
    private fun springy(t: Float) = 1 - exp(-5 * t) * cos(9 * t)

    /** A speech bubble with its tail pointing at ([x], [y]), which is below it or above it. */
    fun drawBubble(c: Canvas, b: Bubble, x: Float, y: Float, below: Boolean, w: Float) {
        val s = (springy((b.age / 0.22f).coerceAtMost(1f)) * ((b.hold - b.age) / 0.14f).coerceIn(0f, 1f)).coerceAtLeast(0.01f)
        c.save(); c.scale(s, s, x, y)
        if (below) room.set(0f, y - 4 * d, w, y + 56 * d) else room.set(0f, y - 56 * d, w, y + 4 * d)
        b.kept.draw(c, room, 0f, Kept.NEVER, x to y) { bubble(it, b, x, y, below, w) }
        c.restore()
    }

    private fun bubble(c: Canvas, b: Bubble, x: Float, y: Float, below: Boolean, w: Float) {
        p.reset(); p.isAntiAlias = true
        style.body.on(p)
        p.textSize = 16 * d
        p.isFakeBoldText = style.look == Look.NEON
        val tw = p.measureText(b.text).coerceAtMost(w * 0.8f)
        val half = tw / 2 + 13 * d
        val mid = x.coerceIn(half + 6 * d, w - half - 6 * d)
        val top = if (below) y + 10 * d else y - 44 * d
        box.set(mid - half, top, mid + half, top + 34 * d)
        val fill = if (style.look == Look.NEON) style.panel else style.paper.let { if (style.look == Look.LIVELY) Color.WHITE else it }
        val path = Path().apply {
            addRoundRect(box, 15 * d, 15 * d, Path.Direction.CW)
            op(Path().apply { val e = if (below) box.top + 3 * d else box.bottom - 3 * d; moveTo(x - 8 * d, e); lineTo(x + 8 * d, e); lineTo(x, y); close() }, Path.Op.UNION)
        }
        p.color = fill; p.setShadowLayer(5 * d, 0f, 2 * d, fade(Color.BLACK, 0.35f)); c.drawPath(path, p); p.clearShadowLayer()
        if (style.look == Look.NEON || style.pale || style.look == Look.CASINO) { p.style = Paint.Style.STROKE; p.strokeWidth = 1.5f * d; p.color = if (style.pale) style.ink else style.accent; c.drawPath(path, p); p.style = Paint.Style.FILL }
        p.color = if (style.look == Look.NEON) style.onPanel else style.ink; p.textAlign = Paint.Align.CENTER
        c.drawText(b.text, mid, box.centerY() - (p.ascent() + p.descent()) / 2, p)
    }
}
