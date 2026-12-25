package app.ludus

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.BlendMode
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import app.ludus.core.Face
import app.ludus.core.Pack
import app.ludus.core.Riot
import app.ludus.core.Suit
import app.ludus.core.Trick
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

fun fade(color: Int, alpha: Float) = Color.argb((Color.alpha(color) * alpha.coerceIn(0f, 1f)).toInt(), Color.red(color), Color.green(color), Color.blue(color))
fun blend(a: Int, b: Int, t: Float) = Color.argb(
    (Color.alpha(a) + (Color.alpha(b) - Color.alpha(a)) * t).toInt(), (Color.red(a) + (Color.red(b) - Color.red(a)) * t).toInt(),
    (Color.green(a) + (Color.green(b) - Color.green(a)) * t).toInt(), (Color.blue(a) + (Color.blue(b) - Color.blue(a)) * t).toInt(),
)

/** Where a character's eyes go on its card, as parts of the card's width, and what sort of a day it's having. */
class Eyes(val x: Float, val y: Float, val gap: Float, val size: Float, val mood: Mood, val ink: Int)

enum class Mood { CALM, HAPPY, SMUG, CROSS, SCARED, SLEEPY, SILLY }

/** Shapes, all drawn around the middle of a box that's one unit wide. */
object Shapes {
    private fun path(what: Path.() -> Unit) = Path().apply(what)

    val heart = path {
        moveTo(0f, 0.46f)
        cubicTo(-0.12f, 0.28f, -0.5f, 0.1f, -0.5f, -0.17f)
        cubicTo(-0.5f, -0.36f, -0.37f, -0.46f, -0.24f, -0.46f)
        cubicTo(-0.13f, -0.46f, -0.04f, -0.39f, 0f, -0.28f)
        cubicTo(0.04f, -0.39f, 0.13f, -0.46f, 0.24f, -0.46f)
        cubicTo(0.37f, -0.46f, 0.5f, -0.36f, 0.5f, -0.17f)
        cubicTo(0.5f, 0.1f, 0.12f, 0.28f, 0f, 0.46f)
        close()
    }
    private val stem = path { moveTo(0f, 0.1f); cubicTo(0.02f, 0.34f, 0.08f, 0.44f, 0.2f, 0.48f); lineTo(-0.2f, 0.48f); cubicTo(-0.08f, 0.44f, -0.02f, 0.34f, 0f, 0.1f); close() }
    val spade = path {
        moveTo(0f, -0.5f)
        cubicTo(0.12f, -0.3f, 0.48f, -0.12f, 0.48f, 0.13f)
        cubicTo(0.48f, 0.3f, 0.36f, 0.38f, 0.24f, 0.38f)
        cubicTo(0.13f, 0.38f, 0.04f, 0.31f, 0f, 0.2f)
        cubicTo(-0.04f, 0.31f, -0.13f, 0.38f, -0.24f, 0.38f)
        cubicTo(-0.36f, 0.38f, -0.48f, 0.3f, -0.48f, 0.13f)
        cubicTo(-0.48f, -0.12f, -0.12f, -0.3f, 0f, -0.5f)
        close()
        op(stem, Path.Op.UNION)
    }
    val diamond = path {
        moveTo(0f, -0.5f)
        cubicTo(0.1f, -0.3f, 0.22f, -0.12f, 0.38f, 0f)
        cubicTo(0.22f, 0.12f, 0.1f, 0.3f, 0f, 0.5f)
        cubicTo(-0.1f, 0.3f, -0.22f, 0.12f, -0.38f, 0f)
        cubicTo(-0.22f, -0.12f, -0.1f, -0.3f, 0f, -0.5f)
        close()
    }
    val club = path {
        addCircle(0f, -0.24f, 0.235f, Path.Direction.CW)
        op(path { addCircle(-0.25f, 0.13f, 0.235f, Path.Direction.CW) }, Path.Op.UNION)
        op(path { addCircle(0.25f, 0.13f, 0.235f, Path.Direction.CW) }, Path.Op.UNION)
        op(path { addCircle(0f, 0.04f, 0.13f, Path.Direction.CW) }, Path.Op.UNION)
        op(stem, Path.Op.UNION)
    }
    fun suit(s: Suit) = when (s) { Suit.CLUBS -> club; Suit.DIAMONDS -> diamond; Suit.HEARTS -> heart; Suit.SPADES -> spade }

    // One for each colour in Riot, so that nobody has to tell the colours apart.
    val triangle = path { moveTo(0f, -0.46f); lineTo(0.5f, 0.4f); lineTo(-0.5f, 0.4f); close() }
    val circle = path { addCircle(0f, 0f, 0.46f, Path.Direction.CW) }
    val kite = path { moveTo(0f, -0.52f); lineTo(0.46f, 0f); lineTo(0f, 0.52f); lineTo(-0.46f, 0f); close() }
    val square = path { addRoundRect(-0.42f, -0.42f, 0.42f, 0.42f, 0.06f, 0.06f, Path.Direction.CW) }
    fun riot(colour: Int) = when (colour) { 0 -> triangle; 1 -> circle; 2 -> kite; 3 -> square; else -> star }

    val star = path {
        for (k in 0 until 10) {
            val a = k * PI.toFloat() / 5f
            val r = if (k % 2 == 0) 0.5f else 0.23f
            if (k == 0) moveTo(r * sin(a), -r * cos(a)) else lineTo(r * sin(a), -r * cos(a))
        }
        close()
    }
    val burst = path {
        for (k in 0 until 24) {
            val a = k * PI.toFloat() / 12f
            val r = if (k % 2 == 0) 0.5f else 0.33f + 0.05f * (k % 3)
            if (k == 0) moveTo(r * sin(a), -r * cos(a)) else lineTo(r * sin(a), -r * cos(a))
        }
        close()
    }
    val flame = path {
        moveTo(0.02f, -0.5f)
        cubicTo(0.1f, -0.28f, 0.36f, -0.14f, 0.34f, 0.16f)
        cubicTo(0.32f, 0.38f, 0.16f, 0.5f, 0f, 0.5f)
        cubicTo(-0.2f, 0.5f, -0.35f, 0.36f, -0.34f, 0.14f)
        cubicTo(-0.33f, 0f, -0.25f, -0.08f, -0.2f, -0.2f)
        cubicTo(-0.14f, -0.12f, -0.12f, -0.08f, -0.1f, -0.02f)
        cubicTo(-0.02f, -0.14f, 0.04f, -0.3f, 0.02f, -0.5f)
        close()
    }
    val drop = path { moveTo(0f, -0.5f); cubicTo(0.12f, -0.22f, 0.34f, -0.02f, 0.34f, 0.18f); cubicTo(0.34f, 0.38f, 0.18f, 0.5f, 0f, 0.5f); cubicTo(-0.18f, 0.5f, -0.34f, 0.38f, -0.34f, 0.18f); cubicTo(-0.34f, -0.02f, -0.12f, -0.22f, 0f, -0.5f); close() }
    val crown = path { moveTo(-0.46f, 0.3f); lineTo(-0.5f, -0.24f); lineTo(-0.22f, 0.02f); lineTo(0f, -0.36f); lineTo(0.22f, 0.02f); lineTo(0.5f, -0.24f); lineTo(0.46f, 0.3f); close() }

    // These are lines, to be drawn with a pen.
    val turn = path {
        arcTo(RectF(-0.4f, -0.4f, 0.4f, 0.4f), 200f, 130f, true); arcTo(RectF(-0.4f, -0.4f, 0.4f, 0.4f), 20f, 130f, true)
        moveTo(0.42f, -0.42f); lineTo(0.36f, -0.18f); lineTo(0.12f, -0.24f)
        moveTo(-0.42f, 0.42f); lineTo(-0.36f, 0.18f); lineTo(-0.12f, 0.24f)
    }
    val stop = path { addCircle(0f, 0f, 0.4f, Path.Direction.CW); moveTo(-0.28f, 0.28f); lineTo(0.28f, -0.28f) }
    val swap = path { moveTo(-0.42f, -0.16f); lineTo(0.4f, -0.16f); moveTo(0.18f, -0.38f); lineTo(0.42f, -0.16f); lineTo(0.18f, 0.04f); moveTo(0.42f, 0.22f); lineTo(-0.4f, 0.22f); moveTo(-0.18f, 0f); lineTo(-0.42f, 0.22f); lineTo(-0.18f, 0.44f) }
    val bounce = path { moveTo(0.42f, 0.34f); lineTo(0.1f, 0.34f); cubicTo(-0.56f, 0.34f, -0.56f, -0.24f, 0.1f, -0.24f); lineTo(0.36f, -0.24f); moveTo(0.14f, -0.48f); lineTo(0.42f, -0.24f); lineTo(0.14f, 0f) }
    val shove = path { moveTo(-0.46f, 0f); lineTo(0.26f, 0f); moveTo(0f, -0.28f); lineTo(0.28f, 0f); lineTo(0f, 0.28f); moveTo(0.46f, -0.4f); lineTo(0.46f, 0.4f) }
    val eye = path { moveTo(-0.5f, 0f); cubicTo(-0.24f, -0.4f, 0.24f, -0.4f, 0.5f, 0f); cubicTo(0.24f, 0.4f, -0.24f, 0.4f, -0.5f, 0f); close(); addCircle(0f, 0f, 0.13f, Path.Direction.CW) }
}

/**
 * Paints every card in one theme, once, and keeps the pictures. [wide] is how many pixels across the ordinary ones are,
 * and the ones with writing on are painted larger so that they stay sharp when they're held up to read.
 */
class CardArt(private val shelf: Shelf, val style: Style, val wide: Int) {
    private val look = style.look
    private val done = ConcurrentHashMap<Any, Bitmap>()
    private val pictures = ConcurrentHashMap<String, Bitmap>()

    fun front(face: Face, text: String?): Bitmap = if (face.pack == Pack.TEXT) done.getOrPut(text.orEmpty() to face.code) { paint((wide * 1.6f).toInt()) { words(face, text.orEmpty()) } }
    else done.getOrPut(face.code) { paint(wide) { front(face) } }

    val back: Bitmap by lazy { paint(wide) { back() } }

    /** A soft shadow, a little larger than the card. */
    val shadow: Bitmap by lazy {
        val pad = wide * PAD
        Bitmap.createBitmap((wide / 2 + pad).toInt(), (wide / 2 * TALL + pad).toInt(), Bitmap.Config.ARGB_8888).also { b ->
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.BLACK; maskFilter = BlurMaskFilter(wide * 0.055f, BlurMaskFilter.Blur.NORMAL) }
            Canvas(b).drawRoundRect(pad / 2, pad / 2, b.width - pad / 2, b.height - pad / 2, wide * style.corner / 2, wide * style.corner / 2, p)
        }
    }

    /** Forgets the cards with writing on, which are never the same twice. */
    fun forgetWords() = done.keys.removeAll { it is Pair<*, *> }

    /** Paints [faces] before they're needed. Call it off the main thread. */
    fun warm(faces: Collection<Face>) { back; shadow; faces.forEach { front(it, null) } }

    private fun paint(w: Int, what: Brush.() -> Unit): Bitmap {
        val b = Bitmap.createBitmap(w, (w * TALL).toInt(), Bitmap.Config.ARGB_8888)
        Brush(Canvas(b), w.toFloat()).what()
        b.setHasMipMap(true)
        return b
    }

    fun eyes(face: Face): Eyes? = if (look != Look.LIVELY) null else when (face.pack) {
        Pack.PLAIN -> {
            val mood = when (face.rank) { 2 -> Mood.HAPPY; 7 -> Mood.CROSS; 8 -> Mood.SLEEPY; 10 -> Mood.SMUG; 11 -> Mood.SILLY; 12, 13 -> Mood.SMUG; 14 -> Mood.HAPPY; else -> if (face.code % 3 == 0) Mood.HAPPY else Mood.CALM }
            val dy = when (face.suit) { Suit.HEARTS -> -0.06f; Suit.SPADES -> 0.05f; Suit.CLUBS -> -0.02f; Suit.DIAMONDS -> 0f }
            Eyes(0.5f, bodyY(face) + dy * bodySize(face), 0.13f * bodySize(face) / 0.6f, 0.085f * bodySize(face) / 0.6f, mood, INK)
        }
        Pack.RIOT -> Eyes(0.5f, if (face.what <= 9) 0.98f else 0.99f, 0.15f, 0.09f, when { face.what <= 9 -> if (face.what % 2 == 0) Mood.HAPPY else Mood.CALM; face.what == Riot.FOUR -> Mood.SMUG; face.what == Riot.WILD -> Mood.SILLY; else -> Mood.CROSS }, INK)
        Pack.FUSE -> Eyes(0.5f, 0.74f, 0.12f, 0.08f, when (face.trick) { Trick.BURN1, Trick.BURN2 -> Mood.HAPPY; Trick.BURN3, Trick.BURN4, Trick.BURN5 -> Mood.CROSS; Trick.CHAOS -> Mood.SILLY; Trick.DOUSE -> Mood.CALM; else -> Mood.SMUG }, INK).takeIf { face.trick != Trick.PEEK && face.trick != Trick.DOUBLE }
        else -> null
    }

    private fun bodySize(face: Face) = if (face.rank == 2) 0.42f else if (face.rank >= 10) 0.62f else 0.5f + (face.rank - 3) * 0.015f
    private fun bodyY(face: Face) = if (face.rank in 11..13) 0.8f else 0.74f

    private fun picture(name: String): Bitmap = pictures.getOrPut(name) { shelf.open("cards/$name.webp").use { BitmapFactory.decodeStream(it) } }

    /** Paints on one card. Every measure is a part of the card's width, so (1, [TALL]) is the bottom right corner. */
    private inner class Brush(val c: Canvas, val w: Float) {
        val h = w * TALL
        val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG)
        private val m = Matrix()

        fun fill(color: Int): Paint = p.apply { reset(); flags = Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG; this.color = color; style = Paint.Style.FILL }
        fun pen(color: Int, thick: Float): Paint = fill(color).apply { style = Paint.Style.STROKE; strokeWidth = thick * w; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }

        fun placed(path: Path, x: Float, y: Float, size: Float, turn: Float = 0f): Path {
            m.reset(); m.postScale(size * w, size * w); m.postRotate(turn); m.postTranslate(x * w, y * w)
            return Path(path).apply { transform(m) }
        }
        fun shape(path: Path, x: Float, y: Float, size: Float, paint: Paint, turn: Float = 0f) = c.drawPath(placed(path, x, y, size, turn), paint)

        fun card(paint: Paint, inset: Float = 0f) {
            val r = (this@CardArt.style.corner - inset * 0.7f).coerceAtLeast(0.02f) * w
            c.drawRoundRect(inset * w, inset * w, w - inset * w, h - inset * w, r, r, paint)
        }

        fun type(type: Type, size: Float, color: Int): Paint = fill(color).apply { type.on(this); textSize = size * w; textAlign = Paint.Align.CENTER }

        /** Writes [text] with the middle of its capitals at ([x], [y]), and no wider than [most]. */
        fun write(text: String, x: Float, y: Float, paint: Paint, most: Float = 1f) {
            val wide = paint.measureText(text)
            paint.textScaleX = if (wide > most * w) most * w / wide else 1f
            val box = android.graphics.Rect()
            paint.getTextBounds("0", 0, 1, box)
            c.drawText(text, x * w, y * w + box.height() / 2f, paint)
            paint.textScaleX = 1f
        }

        /** Draws whatever [draw] draws the way a neon tube looks: a wide glow, a tighter one, and an almost white middle. */
        inline fun glow(color: Int, thick: Float, draw: (Paint) -> Unit) {
            draw(pen(fade(color, 0.55f), thick * 2.6f).apply { maskFilter = BlurMaskFilter(w * 0.055f, BlurMaskFilter.Blur.NORMAL) })
            draw(pen(color, thick * 1.35f).apply { maskFilter = BlurMaskFilter(w * 0.012f, BlurMaskFilter.Blur.NORMAL) })
            draw(pen(blend(color, Color.WHITE, 0.72f), thick * 0.55f))
        }

        fun glowText(text: String, x: Float, y: Float, size: Float, color: Int, most: Float = 1f) {
            val type = this@CardArt.style.display
            write(text, x, y, type(type, size, fade(color, 0.9f)).apply { maskFilter = BlurMaskFilter(w * 0.05f, BlurMaskFilter.Blur.NORMAL) }, most)
            write(text, x, y, type(type, size, color), most)
            write(text, x, y, type(type, size, blend(color, Color.WHITE, 0.55f)).apply { maskFilter = BlurMaskFilter(w * 0.008f, BlurMaskFilter.Blur.INNER) }, most)
        }

        /** Years of being shuffled with beery hands. */
        fun aged(paper: Int) {
            card(fill(paper))
            c.save()
            c.clipPath(Path().apply { val r = this@CardArt.style.corner * w; addRoundRect(0f, 0f, w, h, r, r, Path.Direction.CW) })
            c.drawRect(0f, 0f, w, h, fill(Color.WHITE).apply { shader = BitmapShader(grain, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT); blendMode = BlendMode.MULTIPLY })
            c.drawRect(0f, 0f, w, h, fill(Color.BLACK).apply { shader = RadialGradient(w * 0.5f, h * 0.48f, h * 0.68f, intArrayOf(0, 0, fade(Color.parseColor("#5B3410"), 0.42f)), floatArrayOf(0f, 0.62f, 1f), Shader.TileMode.CLAMP) })
            c.restore()
        }

        fun paper(color: Int = this@CardArt.style.paper) {
            when (look) {
                Look.CLASSIC -> { card(fill(color)); card(pen(fade(Color.BLACK, 0.35f), 0.008f), 0.004f) }
                Look.LIVELY -> card(fill(color))
                Look.NEON -> { card(fill(blend(this@CardArt.style.paper, color, 0.12f))); c.drawRect(0f, 0f, 0f, 0f, p) }
                Look.PUB -> aged(color)
            }
        }

        // --- Ordinary cards ---

        fun front(face: Face) = when (face.pack) {
            Pack.PLAIN -> plain(face)
            Pack.RIOT -> riot(face)
            Pack.FUSE -> fuse(face)
            else -> back()
        }

        private fun corners(draw: () -> Unit) {
            draw()
            c.save(); c.rotate(180f, w / 2, h / 2); draw(); c.restore()
        }

        private fun plain(face: Face) {
            val color = this@CardArt.style.suits[face.suit.ordinal]
            val shape = Shapes.suit(face.suit)
            val short = Face.rankShort(face.rank)
            if (look == Look.NEON) {
                paper(color)
                glow(color, 0.016f) { card(it, 0.035f) }
                corners { glowText(short, 0.18f, 0.21f, 0.3f, color, 0.24f); glow(color, 0.012f) { shape(shape, 0.18f, 0.45f, 0.15f, it) } }
                if (face.rank in 11..13) { glow(color, 0.018f) { shape(Shapes.crown, 0.5f, 0.42f, if (face.rank == 13) 0.36f else 0.26f, it) }; glowText(short, 0.5f, 0.82f, 0.6f, color) }
                else glow(color, 0.022f) { shape(shape, 0.5f, 0.71f, if (face.rank == 14) 0.62f else 0.46f, it) }
                return
            }
            paper()
            if (look == Look.LIVELY) return character(face, color, shape, short)
            val index = this@CardArt.style.display
            corners {
                write(short, 0.115f, 0.145f, type(index, 0.235f * if (look == Look.PUB) 0.86f else 1f, color), 0.185f)
                shape(shape, 0.115f, 0.33f, 0.135f, fill(color))
            }
            when {
                face.rank in 11..13 -> court(short.lowercase() + face.suit.name[0].lowercase())
                face.rank == 14 && face.suit == Suit.SPADES -> art(picture("as"), RectF(0.25f, 0.38f, 0.75f, 1.036f))
                face.rank == 14 -> shape(shape, 0.5f, 0.71f, 0.42f, fill(color))
                else -> for ((x, y) in pips(face.rank)) shape(shape, x, y * TALL, 0.185f, fill(color), if (y > 0.5f) 180f else 0f)
            }
        }

        private fun court(name: String) {
            val box = RectF(0.215f, 0.115f, 0.785f, TALL - 0.115f)
            art(picture(name), box)
            c.drawRect(box.left * w, box.top * w, box.right * w, box.bottom * w, pen(if (look == Look.PUB) this@CardArt.style.ink else Color.parseColor("#1557B0"), 0.008f))
        }

        private fun art(picture: Bitmap, box: RectF) = c.drawBitmap(picture, null, RectF(box.left * w, box.top * w, box.right * w, box.bottom * w), fill(Color.WHITE).apply {
            if (look == Look.PUB) blendMode = BlendMode.MULTIPLY
        })

        private fun pips(n: Int): List<Pair<Float, Float>> {
            val l = 0.325f; val m = 0.5f; val r = 0.675f
            val a = 0.175f; val z = 1 - a
            fun pair(y: Float) = listOf(l to y, r to y)
            return when (n) {
                2 -> listOf(m to a, m to z)
                3 -> listOf(m to a, m to 0.5f, m to z)
                4 -> pair(a) + pair(z)
                5 -> pair(a) + pair(z) + (m to 0.5f)
                6 -> pair(a) + pair(0.5f) + pair(z)
                7 -> pair(a) + pair(0.5f) + pair(z) + (m to 0.337f)
                8 -> pair(a) + pair(0.5f) + pair(z) + (m to 0.337f) + (m to 0.663f)
                9 -> pair(a) + pair(0.392f) + pair(0.608f) + pair(z) + (m to 0.5f)
                else -> pair(a) + pair(0.392f) + pair(0.608f) + pair(z) + (m to 0.283f) + (m to 0.717f)
            }
        }

        /** A suit with arms, legs and opinions. The eyes and mouth are drawn on the table, because they move. */
        private fun character(face: Face, color: Int, shape: Path, short: String) {
            card(fill(fade(color, 0.16f)), 0.05f)
            corners { write(short, 0.18f, 0.19f, type(this@CardArt.style.display, 0.3f, color), 0.26f) }
            val size = bodySize(face); val y = bodyY(face)
            val limb = pen(blend(color, INK, 0.35f), 0.035f)
            // Arms up for the ones that like themselves.
            val up = if (face.rank >= 10) -0.16f else 0.14f
            c.drawLine((0.5f - size * 0.4f) * w, (y + 0.03f) * w, (0.5f - size * 0.4f - 0.11f) * w, (y + up) * w, limb)
            c.drawLine((0.5f + size * 0.4f) * w, (y + 0.03f) * w, (0.5f + size * 0.4f + 0.11f) * w, (y + up) * w, limb)
            for (s in listOf(-1, 1)) { c.drawLine((0.5f + s * 0.09f) * w, (y + size * 0.36f) * w, (0.5f + s * 0.1f) * w, (y + size * 0.36f + 0.13f) * w, limb); c.drawLine((0.5f + s * 0.1f) * w, (y + size * 0.36f + 0.13f) * w, (0.5f + s * 0.16f) * w, (y + size * 0.36f + 0.13f) * w, limb) }
            if (face.rank == 10) {
                shape(Shapes.flame, 0.5f, y - 0.1f, size * 1.75f, fill(Color.parseColor("#FF7A1A")))
                shape(Shapes.flame, 0.5f, y - 0.04f, size * 1.4f, fill(Color.parseColor("#FFD23F")))
            }
            shape(shape, 0.5f, y, size, fill(if (face.rank == 8) fade(color, 0.42f) else color))
            if (face.rank == 8) shape(shape, 0.5f, y, size, pen(color, 0.012f))
            shape(shape, 0.5f - size * 0.16f, y - size * 0.2f, size * 0.12f, fill(fade(Color.WHITE, 0.5f)), -20f)
            val gold = fill(Color.parseColor("#FFC21A"))
            val top = y - size * 0.5f - if (face.suit == Suit.HEARTS) -0.02f else 0.05f
            when (face.rank) {
                13 -> { shape(Shapes.crown, 0.5f, top, 0.36f, gold); shape(Shapes.crown, 0.5f, top, 0.36f, pen(INK, 0.014f)) }
                12 -> { shape(Shapes.crown, 0.5f, top + 0.02f, 0.25f, gold); shape(Shapes.crown, 0.5f, top + 0.02f, 0.25f, pen(INK, 0.012f)); shape(Shapes.heart, 0.5f, top + 0.05f, 0.06f, fill(Color.parseColor("#F2385A"))) }
                11 -> { c.drawArc((0.5f - 0.17f) * w, (top - 0.08f) * w, (0.5f + 0.17f) * w, (top + 0.2f) * w, 180f, 180f, true, fill(INK)); c.drawLine(0.5f * w, (top + 0.06f) * w, 0.77f * w, (top + 0.06f) * w, pen(INK, 0.03f)) }
                14 -> for ((sx, sy) in listOf(0.2f to 0.52f, 0.82f to 0.44f, 0.8f to 1.02f)) shape(Shapes.star, sx, sy, 0.11f, gold, 12f)
            }
        }

        // --- Riot ---

        private fun riot(face: Face) {
            val wild = face.colour == Face.WILD_COLOUR
            val color = this@CardArt.style.riot[face.colour]
            val label = when (face.what) { Riot.TWO -> "+2"; Riot.FOUR -> "+4"; in 0..9 -> "${face.what}"; else -> "" }
            val sign = when (face.what) { Riot.SKIP -> Shapes.stop; Riot.TURN -> Shapes.turn; else -> null }
            val four = this@CardArt.style.riot
            if (look == Look.NEON) {
                paper(color)
                if (wild) { for (k in 0..3) glow(four[k], 0.014f) { val r = 0.05f + k * 0.045f; card(it, r) }; if (label.isEmpty()) quarters(0.5f, 0.71f, 0.5f) else glowText(label, 0.5f, 0.71f, 0.5f, four[4]); return }
                glow(color, 0.018f) { card(it, 0.04f) }
                glow(fade(color, 0.6f), 0.012f) { shape(Shapes.riot(face.colour), 0.5f, 0.71f, 0.78f, it) }
                if (sign != null) glow(color, 0.034f) { shape(sign, 0.5f, 0.71f, 0.42f, it) } else glowText(label, 0.5f, 0.71f, if (label.length > 1) 0.42f else 0.62f, color)
                corners { if (sign != null) glow(color, 0.016f) { shape(sign, 0.18f, 0.19f, 0.15f, it) } else glowText(label, 0.18f, 0.19f, 0.22f, color, 0.2f) }
                return
            }
            val print = if (look == Look.PUB) blend(this@CardArt.style.paper, Color.WHITE, 0.2f) else Color.WHITE
            when (look) { Look.CLASSIC -> { paper(); card(fill(color), 0.05f) } Look.PUB -> { aged(this@CardArt.style.paper); card(fill(fade(color, 0.9f)), 0.045f) } else -> paper(color) }
            c.save()
            c.clipPath(Path().apply { val i = if (look == Look.LIVELY) 0f else 0.05f * w; addRoundRect(i, i, w - i, h - i, 0.06f * w, 0.06f * w, Path.Direction.CW) })
            if (wild) { for (k in 0..3) shape(Shapes.riot(k), if (k % 2 == 0) 0.2f else 0.8f, if (k < 2) 0.35f else 1.07f, 0.52f, fill(four[k])) }
            else shape(Shapes.riot(face.colour), 0.62f, 0.86f, 1.15f, fill(blend(color, Color.WHITE, 0.16f)))
            c.restore()
            val y = if (look == Look.LIVELY) 0.56f else 0.71f
            if (wild && label.isEmpty()) quarters(0.5f, y, 0.44f, print)
            else if (sign != null) shape(sign, 0.5f, y, 0.42f, pen(print, 0.065f))
            else write(label, 0.5f, y, type(this@CardArt.style.display, if (label.length > 1) 0.46f else 0.68f, print), 0.8f)
            corners { if (sign != null) shape(sign, 0.18f, 0.18f, 0.14f, pen(print, 0.026f)) else if (label.isEmpty()) quarters(0.18f, 0.18f, 0.15f, print) else write(label, 0.18f, 0.18f, type(this@CardArt.style.display, 0.2f, print), 0.2f)
                if (!wild) shape(Shapes.riot(face.colour), 0.18f, 0.35f, 0.1f, fill(print)) }
        }

        /** The four colours in a wheel. */
        private fun quarters(x: Float, y: Float, size: Float, edge: Int = 0) {
            val box = RectF((x - size / 2) * w, (y - size / 2) * w, (x + size / 2) * w, (y + size / 2) * w)
            if (edge != 0) c.drawCircle(x * w, y * w, size * 0.58f * w, fill(edge))
            for (k in 0..3) if (look == Look.NEON) glow(this@CardArt.style.riot[k], 0.03f) { c.drawArc(box, k * 90f + 8, 74f, false, it) } else c.drawArc(box, k * 90f, 90f, true, fill(this@CardArt.style.riot[k]))
        }

        // --- Short Fuse ---

        private fun fuse(face: Face) {
            val t = face.trick
            val burns = t.burn > 0
            val hot = blend(Color.parseColor("#FFB02E"), Color.parseColor("#E0261B"), (t.burn - 1).coerceAtLeast(0) / 4f)
            val color = if (burns) hot else when (look) { Look.CLASSIC -> Color.parseColor("#1557B0"); Look.LIVELY -> Color.parseColor("#7B4DFF"); Look.NEON -> Color.parseColor("#19E3FF"); Look.PUB -> Color.parseColor("#2E5673") }
            val sign = when (t) { Trick.SHOVE -> Shapes.shove; Trick.BOUNCE -> Shapes.bounce; Trick.PEEK -> Shapes.eye; Trick.SWAP -> Shapes.swap; else -> null }
            val solid = when (t) { Trick.DOUSE -> Shapes.drop; Trick.CHAOS -> Shapes.burst; else -> if (burns) Shapes.flame else null }
            val corner = when { burns -> "${t.burn}"; t == Trick.DOUBLE -> "×2"; t == Trick.DOUSE -> "+5"; t == Trick.CHAOS -> "?"; else -> "" }
            val size = if (burns) 0.4f + t.burn * 0.055f else 0.46f
            if (look == Look.NEON) {
                paper(color)
                glow(color, 0.016f) { card(it, 0.035f) }
                if (corner.isNotEmpty()) glowText(corner, if (corner.length > 1) 0.24f else 0.2f, 0.2f, if (corner.length > 1) 0.2f else 0.26f, color, 0.26f) else sign?.let { s -> glow(color, 0.016f) { shape(s, 0.2f, 0.2f, 0.17f, it) } }
                if (t == Trick.DOUBLE) glowText("×2", 0.5f, 0.7f, 0.46f, color) else glow(color, 0.026f) { shape(sign ?: solid!!, 0.5f, 0.7f, size, it) }
                glowText(t.title, 0.5f, 1.22f, 0.15f, color, 0.8f)
                return
            }
            val full = look == Look.LIVELY
            paper(if (full) color else this@CardArt.style.paper)
            val main = if (full) Color.WHITE else color
            if (!full) card(pen(color, 0.02f), 0.05f)
            if (corner.isNotEmpty()) write(corner, if (corner.length > 1) 0.25f else 0.2f, 0.21f, type(this@CardArt.style.display, if (corner.length > 1) 0.19f else 0.25f, main), 0.26f) else sign?.let { shape(it, 0.2f, 0.2f, 0.17f, pen(main, 0.028f)) }
            if (t == Trick.DOUBLE) write("×2", 0.5f, 0.7f, type(this@CardArt.style.display, 0.42f, main), 0.8f)
            else if (sign != null) shape(sign, 0.5f, 0.68f, if (full && t != Trick.PEEK) 0.36f else size, pen(main, 0.055f))
            else {
                shape(solid!!, 0.5f, 0.7f, size, fill(if (full) Color.WHITE else color))
                if (burns) shape(Shapes.flame, 0.5f, 0.7f + size * 0.16f, size * 0.55f, fill(if (full) blend(color, Color.WHITE, 0.65f) else blend(color, Color.WHITE, 0.6f)))
            }
            write(t.title, 0.5f, 1.22f, type(this@CardArt.style.display, 0.16f, main), 0.8f)
        }

        // --- Poor Taste ---

        fun words(face: Face, text: String) {
            val prompt = face == Face.Prompt
            val back = when (look) { Look.CLASSIC -> "#A8071A"; Look.LIVELY -> "#5A35A8"; Look.NEON -> "#0B0716"; Look.PUB -> "#1E2622" }.let(Color::parseColor)
            val color = if (prompt) if (look == Look.PUB) Color.parseColor("#F4F1E6") else Color.WHITE else this@CardArt.style.ink
            when {
                look == Look.NEON -> { paper(); glow(if (prompt) this@CardArt.style.accent else Color.parseColor("#19E3FF"), 0.01f) { card(it, 0.03f) } }
                prompt && look == Look.PUB -> { card(fill(Color.parseColor("#6B4222"))); card(fill(back), 0.04f) }
                prompt -> { paper(back) }
                else -> paper()
            }
            if (look == Look.LIVELY && !prompt) card(pen(Color.parseColor("#5A35A8"), 0.018f), 0.045f)
            val say = text.replace("_", "______")
            val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; (if (look == Look.PUB || look == Look.NEON) this@CardArt.style.body else this@CardArt.style.display).on(this) }
            val room = (w * 0.8f).toInt()
            var size = if (prompt) 0.142f else 0.13f
            var layout: StaticLayout
            do {
                tp.textSize = size * w
                layout = StaticLayout.Builder.obtain(say, 0, say.length, tp, room).setLineSpacing(0f, 1.04f).setIncludePad(false).setBreakStrategy(Layout.BREAK_STRATEGY_BALANCED).build()
                size -= 0.004f
                // Long words must never be cut in half.
                val fits = layout.height < h - w * 0.2f && say.split(' ').all { tp.measureText(it) <= room }
            } while (!fits && size > 0.05f)
            c.save(); c.translate(w * 0.1f, w * 0.1f); layout.draw(c); c.restore()
        }

        // --- Backs ---

        fun back() {
            when (look) {
                Look.CLASSIC -> {
                    paper()
                    val blue = Color.parseColor("#1557B0")
                    card(fill(blue), 0.06f)
                    c.save(); c.clipRect(0.09f * w, 0.09f * w, 0.91f * w, h - 0.09f * w)
                    val pen = pen(Color.WHITE, 0.011f)
                    var x = -TALL
                    while (x < 1 + TALL) { c.drawLine(x * w, 0f, (x + TALL) * w, h, pen); c.drawLine(x * w, h, (x + TALL) * w, 0f, pen); x += 0.095f }
                    c.restore()
                    c.drawRect(0.09f * w, 0.09f * w, 0.91f * w, h - 0.09f * w, pen(Color.WHITE, 0.014f))
                    c.drawCircle(w / 2, h / 2, 0.2f * w, fill(Color.WHITE)); c.drawCircle(w / 2, h / 2, 0.175f * w, fill(blue))
                    shape(Shapes.spade, 0.5f, TALL / 2, 0.2f, fill(Color.WHITE))
                }
                Look.LIVELY -> {
                    // Fast asleep until somebody turns it over.
                    val base = Color.parseColor("#5A35A8")
                    card(fill(this@CardArt.style.paper)); card(fill(base), 0.05f)
                    c.save(); c.clipPath(Path().apply { addRoundRect(0.05f * w, 0.05f * w, 0.95f * w, h - 0.05f * w, 0.11f * w, 0.11f * w, Path.Direction.CW) })
                    for (i in 0..5) for (j in 0..7) shape(listOf(Shapes.heart, Shapes.spade, Shapes.diamond, Shapes.club)[(i + j) % 4], 0.08f + i * 0.19f + (j % 2) * 0.08f, 0.1f + j * 0.19f, 0.09f, fill(fade(Color.WHITE, 0.13f)), 15f * ((i * 7 + j * 3) % 5 - 2))
                    c.restore()
                    c.drawCircle(w / 2, h / 2, 0.27f * w, fill(Color.parseColor("#FFD23F")))
                    for (s in listOf(-1f, 1f)) c.drawArc((0.5f + s * 0.11f - 0.055f) * w, h / 2 - 0.07f * w, (0.5f + s * 0.11f + 0.055f) * w, h / 2 + 0.03f * w, 15f, 150f, false, pen(INK, 0.022f))
                    c.drawOval(0.47f * w, h / 2 + 0.07f * w, 0.53f * w, h / 2 + 0.14f * w, fill(INK))
                    write("z", 0.74f, 0.42f, type(this@CardArt.style.display, 0.14f, Color.WHITE)); write("z", 0.84f, 0.3f, type(this@CardArt.style.display, 0.1f, Color.WHITE))
                }
                Look.NEON -> {
                    val a = Color.parseColor("#C44BFF"); val b = Color.parseColor("#19E3FF")
                    paper(a)
                    glow(a, 0.014f) { card(it, 0.035f) }
                    c.save(); c.clipRect(0.07f * w, 0.07f * w, 0.93f * w, h - 0.07f * w)
                    // A road running off to the horizon.
                    val far = 0.62f
                    for (i in -8..8) c.drawLine((0.5f + i * 0.03f) * w, far * w, (0.5f + i * 0.28f) * w, h, pen(fade(b, 0.55f), 0.008f))
                    var y = 0.02f
                    while (far + y < TALL) { c.drawLine(0f, (far + y) * w, w, (far + y) * w, pen(fade(b, 0.55f), 0.008f)); y *= 1.55f }
                    c.restore()
                    glow(this@CardArt.style.accent, 0.018f) { c.drawArc(0.28f * w, 0.32f * w, 0.72f * w, 0.76f * w, 160f, 220f, false, it) }
                    for (k in 0..3) c.drawLine((0.33f + k * 0.03f) * w, (0.45f + k * 0.05f) * w, (0.67f - k * 0.03f) * w, (0.45f + k * 0.05f) * w, pen(fade(this@CardArt.style.accent, 0.8f), 0.008f))
                }
                Look.PUB -> {
                    aged(this@CardArt.style.paper)
                    val ox = Color.parseColor("#6E1D18"); val brass = Color.parseColor("#D9A441")
                    card(fill(ox), 0.05f)
                    c.save(); c.clipRect(0.08f * w, 0.08f * w, 0.92f * w, h - 0.08f * w)
                    for (i in 0..6) for (j in 0..9) shape(Shapes.kite, 0.02f + i * 0.16f, 0.02f + j * 0.16f + (i % 2) * 0.08f, 0.13f, pen(fade(brass, 0.75f), 0.009f))
                    c.restore()
                    c.drawRect(0.08f * w, 0.08f * w, 0.92f * w, h - 0.08f * w, pen(brass, 0.014f))
                    shape(Shapes.kite, 0.5f, TALL / 2, 0.62f, fill(ox)); shape(Shapes.kite, 0.5f, TALL / 2, 0.56f, pen(brass, 0.014f))
                    // A pint.
                    c.drawRect(0.42f * w, h / 2 - 0.1f * w, 0.56f * w, h / 2 + 0.12f * w, fill(brass)); c.drawArc(0.52f * w, h / 2 - 0.05f * w, 0.64f * w, h / 2 + 0.07f * w, -90f, 180f, false, pen(brass, 0.02f))
                    for (k in 0..2) c.drawCircle((0.435f + k * 0.055f) * w, h / 2 - 0.105f * w, 0.036f * w, fill(this@CardArt.style.paper))
                }
            }
        }
    }

    companion object {
        /** How much taller than wide a card is. */
        const val TALL = 1.42f
        const val PAD = 0.24f
        val INK = Color.parseColor("#2B1B4D")

        private val grain: Bitmap by lazy {
            val n = 160
            val r = Random(4)
            val px = IntArray(n * n) { val v = 255 - (r.nextFloat() * r.nextFloat() * 34).toInt() - if (r.nextInt(210) == 0) 40 else 0; Color.rgb(v, (v * 0.985f).toInt(), (v * 0.95f).toInt()) }
            Bitmap.createBitmap(px, n, n, Bitmap.Config.ARGB_8888)
        }
    }
}
