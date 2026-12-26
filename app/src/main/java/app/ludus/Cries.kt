package app.ludus

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import app.ludus.core.Emote
import app.ludus.core.Move
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/** Everybody's emotes, flying about. The table has one of these, and so does the page where you make your own. */
class Cries(private val fx: Effects, private val style: Style, private val d: Float) {
    private class Cry(
        val emote: Emote, var x: Float, var y: Float, var vx: Float, var vy: Float, val size: Float, val turn: Float, val life: Float,
        val move: Move = Move.FLOAT, val spin: Float = 0f, var wait: Float = 0f,
    ) { var age = 0f; val seed = Random.nextFloat() * 6 }

    private val list = ArrayList<Cry>()
    private val pen = Paint(Paint.ANTI_ALIAS_FLAG)
    private var w = 1f
    private var h = 1f
    val quiet: Boolean get() = list.isEmpty()

    fun size(w: Float, h: Float) { this.w = w; this.h = h }
    fun clear() = list.clear()

    private fun near(much: Float) = (Random.nextFloat() - 0.5f) * 2 * much

    /** One from whoever's at ([x], [y]), which is the [n]th in a row. [up] is which way there's room for it to go. */
    fun add(e: Emote, x: Float, y: Float, up: Boolean, n: Int, full: Boolean) {
        val way = if (up) -1f else 1f
        val size = (if (e.word) if (e.what.length > 12) 17f else 21f else 36f) * (1 + min(n, 30) * 0.035f) * (0.85f + Random.nextFloat() * 0.35f)
        val across = (if (up) 20 + Random.nextFloat() * 190 else near(85f)) * d
        val away = way * (150 + Random.nextFloat() * 190) * d
        when (e.move) {
            Move.FLOAT -> list += Cry(e, x + near(10 * d), y, across, away, size, near(17f), 1.7f + Random.nextFloat() * 0.7f)
            Move.SPIN -> list += Cry(e, x + near(10 * d), y, across * 1.2f, away * 1.1f, size, 0f, 1.9f, e.move, (if (Random.nextBoolean()) 1 else -1) * (420f + Random.nextFloat() * 420))
            Move.BOUNCE -> list += Cry(e, x, y, (if (up) 90 + Random.nextFloat() * 240 else near(230f)) * d, (if (up) -560 - Random.nextFloat() * 360 else -120 + Random.nextFloat() * 120) * d, size, near(10f), 2.7f, e.move, near(200f))
            Move.BURST -> repeat(if (full) 6 else 3) { k ->
                val a = k * 2 * PI.toFloat() / 6 + near(0.4f); val fast = (230 + Random.nextFloat() * 170) * d
                list += Cry(e, x, y, cos(a) * fast + if (up) 130 * d else 0f, sin(a) * fast + way * 170 * d, size * 0.62f, near(30f), 0.95f + Random.nextFloat() * 0.35f, e.move, near(260f))
            }
            Move.RAIN -> repeat(if (full) 3 else 1) { k -> list += Cry(e, Random.nextFloat() * w, -30 * d, near(20f) * d, (430 + Random.nextFloat() * 260) * d, size * (0.7f + Random.nextFloat() * 0.5f), near(14f), 2.6f, e.move, wait = k * 0.09f + Random.nextFloat() * 0.06f) }
            Move.SLAM -> list += Cry(e, (x + (w / 2 - x) * (0.35f + Random.nextFloat() * 0.5f)) + near(w * 0.16f), (y + (h * 0.45f - y) * (0.4f + Random.nextFloat() * 0.45f)) + near(h * 0.05f), 0f, 0f, size * 1.9f, near(20f), 0.95f, e.move)
        }
        while (list.size > if (full) 110 else 30) list.removeAt(0)
        when (e.what) {
            "💨" -> fx.burst(Bit.SMOKE, 3, x, y, intArrayOf(fade(Color.parseColor("#8DB33A"), 0.45f)), 120f, 1.2f, 14f, if (up) 60f else -60f, -40f, 24f)
            "🔥", "❤️‍🔥", "🌋" -> fx.burst(Bit.EMBER, 7, x, y, FIRE, 220f, 0.8f, 3f, if (up) 160f else -60f, -120f, 20f)
            "🤮", "🤢" -> fx.burst(Bit.DOT, 9, x, y, intArrayOf(Color.parseColor("#8BC34A"), Color.parseColor("#C5E17A")), 240f, 0.8f, 4f, if (up) 180f else 0f, 900f)
            "😭", "💦", "😢", "💧" -> fx.burst(Bit.DOT, 6, x, y, WATER, 220f, 0.8f, 3f, if (up) 160f else 0f, 900f)
            "❤️", "💋", "😘", "😍" -> fx.burst(Bit.SHAPE, 3, x, y, intArrayOf(Color.parseColor("#FF3B6B"), Color.parseColor("#FF9DB5")), 190f, 0.9f, 8f, if (up) 140f else 0f, 200f, paths = listOf(Shapes.heart))
            "💥", "💣", "🧨" -> { fx.burst(Bit.SPARK, 12, x, y, FIRE, 420f, 0.6f, 3f, if (up) 100f else 0f, 300f); if (n % 3 == 1) fx.shake(4f) }
            "💰", "💸", "🤑", "🪙" -> fx.burst(Bit.DOT, 5, x, y, GOLD, 230f, 0.9f, 4f, if (up) 160f else 0f, 800f)
            "🎉", "🎊", "🥳" -> fx.confetti(x, y, 7)
        }
    }

    /** Every tenth one in a row is enormous. */
    fun mega(e: Emote, n: Int, x: Float, y: Float) {
        val size = if (e.word) (58f * min(1f, 12f / e.what.length)).coerceAtLeast(30f) else 170f
        list += Cry(e, w * (0.3f + 0.4f * Random.nextFloat()), h * (0.36f + 0.16f * Random.nextFloat()), 0f, -26 * d, size, near(15f), 1.5f)
        fx.pop(x, y + if (y > h / 2) -46 * d else 50 * d, "×$n", style.good, 30f)
        fx.shake(7f + min(n, 60) * 0.12f)
        fx.wave(w / 2, h * 0.45f, style.accent, 300f, 0.5f, 10f)
    }

    fun step(dt: Float) {
        for (c in list) {
            if (c.wait > 0) { c.wait -= dt; continue }
            c.age += dt
            val slow = 1 - c.age / c.life
            when (c.move) {
                Move.FLOAT, Move.SPIN -> { c.x += (c.vx * slow + sin(c.age * 5 + c.seed) * 26 * d) * dt; c.y += c.vy * dt * (0.4f + 0.6f * slow) }
                Move.BOUNCE -> {
                    c.vy += 1_500 * d * dt; c.x += c.vx * dt; c.y += c.vy * dt
                    val r = c.size * 0.45f * d
                    if (c.y > h - r && c.vy > 0) { c.y = h - r; c.vy *= -0.78f }
                    if (c.x < r && c.vx < 0 || c.x > w - r && c.vx > 0) c.vx *= -0.9f
                }
                Move.BURST -> { c.x += c.vx * dt * (0.3f + slow); c.y += c.vy * dt * (0.3f + slow); c.vy += 420 * d * dt }
                Move.RAIN -> { c.x += (c.vx + sin(c.age * 3 + c.seed) * 24 * d) * dt; c.y += c.vy * dt }
                Move.SLAM -> {}
            }
        }
        list.removeAll { it.age > it.life || it.move == Move.RAIN && it.y > h + 40 * d }
    }

    fun draw(c: Canvas) {
        for (cry in list) {
            if (cry.wait > 0) continue
            val t = cry.age / cry.life
            val into = min(1f, cry.age / 0.16f)
            // A slam comes down from right in front of your face.
            val scale = if (cry.move == Move.SLAM) (if (into < 1) 3.2f - 2.2f * into * into else 1 + 0.12f * sin((cry.age - 0.16f) * 34) * maxOf(0f, 1 - (cry.age - 0.16f) * 4)) else 0.3f + 0.7f * into + 0.25f * sin(into * PI.toFloat())
            val size = cry.size * scale * if (cry.size > 100) 1 + 0.05f * sin(cry.age * 30) else 1f
            val a = ((1 - t) * if (cry.move == Move.SLAM) 4.5f else 3f).coerceAtMost(1f) * if (cry.move == Move.SLAM) into else 1f
            val turn = cry.turn + cry.age * cry.spin + if (cry.move == Move.FLOAT) sin(cry.age * 6 + cry.seed) * 12 else 0f
            if (cry.emote.word) {
                // Kept where it can be read, unless it's meant to be going somewhere.
                val half = min(w * 0.44f, cry.emote.what.length * cry.size * 0.27f * d)
                c.save(); c.translate(if (cry.move == Move.BURST) cry.x else cry.x.coerceIn(half, maxOf(half, w - half)), cry.y); c.rotate(if (abs(cry.spin) > 0) turn else turn * 0.5f)
                fx.shout(c, cry.emote.what, size * d, a, w * if (cry.move == Move.SLAM) 1.6f else 0.9f); c.restore()
            } else {
                pen.reset(); pen.isAntiAlias = true; pen.textSize = size * d; pen.textAlign = Paint.Align.CENTER; pen.alpha = (255 * a).toInt()
                c.save(); c.translate(cry.x, cry.y); c.rotate(turn); c.drawText(cry.emote.what, 0f, -(pen.ascent() + pen.descent()) / 2, pen); c.restore()
            }
        }
    }

    private companion object {
        val FIRE = intArrayOf(Color.parseColor("#FFE38A"), Color.parseColor("#FF9A2E"), Color.parseColor("#E8421F"))
        val WATER = intArrayOf(Color.parseColor("#5CC8FF"), Color.parseColor("#BDEBFF"), Color.WHITE)
        val GOLD = intArrayOf(Color.parseColor("#FFD55E"), Color.parseColor("#C8871A"), Color.parseColor("#FFF1B8"))
    }
}
