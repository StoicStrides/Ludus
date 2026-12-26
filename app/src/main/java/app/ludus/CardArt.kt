package app.ludus

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.BlendMode
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ComposePathEffect
import android.graphics.CornerPathEffect
import android.graphics.DiscretePathEffect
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

    val block = path { addRect(-0.5f, -0.5f, 0.5f, 0.5f, Path.Direction.CW) }
    val flake = path {
        for (k in 0..5) {
            val a = k * PI.toFloat() / 3f
            val m = Matrix().apply { setRotate(Math.toDegrees(a.toDouble()).toFloat()) }
            addPath(Path().apply { addRect(-0.035f, 0f, 0.035f, 0.5f, Path.Direction.CW); moveTo(0f, 0.24f); lineTo(0.16f, 0.4f); lineTo(0.2f, 0.36f); lineTo(0f, 0.16f); lineTo(-0.2f, 0.36f); lineTo(-0.16f, 0.4f); close() }, m)
        }
    }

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

    /** A jester's hat with three points. The bells go on [BELLS]. */
    val jester = path {
        moveTo(-0.3f, 0.34f)
        cubicTo(-0.34f, 0.1f, -0.36f, -0.06f, -0.52f, 0.06f); cubicTo(-0.5f, -0.24f, -0.26f, -0.34f, -0.13f, -0.12f)
        cubicTo(-0.12f, -0.3f, -0.06f, -0.42f, 0f, -0.5f); cubicTo(0.06f, -0.42f, 0.12f, -0.3f, 0.13f, -0.12f)
        cubicTo(0.26f, -0.34f, 0.5f, -0.24f, 0.52f, 0.06f); cubicTo(0.36f, -0.06f, 0.34f, 0.1f, 0.3f, 0.34f)
        cubicTo(0.1f, 0.26f, -0.1f, 0.26f, -0.3f, 0.34f); close()
    }
    val BELLS = listOf(-0.52f to 0.09f, 0f to -0.52f, 0.52f to 0.09f)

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
    /** Whether cards are made of big square dots, which [Grid] does. */
    private val dotted = look == Look.PIXEL || look == Look.FESTIVE
    private val done = ConcurrentHashMap<Any, Bitmap>()
    private val pictures = ConcurrentHashMap<String, Bitmap>()

    private fun name(face: Face, text: String?): Any = if (face.pack == Pack.TEXT) text.orEmpty() to face.code else face.code

    /** The picture of a card, if it's been painted. */
    fun ready(face: Face, text: String?): Bitmap? = done[name(face, text)]

    /** The picture of a card, painted now if it has to be. That takes longer than a frame, so [ask] for it first if there's time. */
    fun front(face: Face, text: String?): Bitmap = if (face.pack == Pack.TEXT) done.getOrPut(name(face, text)) { paint((wide * 1.6f).toInt()) { words(face, text.orEmpty()) } }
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

    /** Forgets the cards with writing on, which are never the same twice, apart from the ones that are still in somebody's hand. */
    fun forgetWords(except: Collection<String>) = done.keys.removeAll { it is Pair<*, *> && it.first !in except }

    /** Nobody's going to look at these any more, so the rest needn't be painted. */
    fun rest() { resting = true }
    @Volatile private var resting = false

    /** Gets a card painted on another thread. */
    fun ask(face: Face, text: String?) = PAINTER.execute { if (!resting) runCatching { front(face, text) } }

    /** Paints a whole pack while there's nothing better to do. Any that are asked for in the meantime go in between. */
    fun warm(faces: Iterator<Face>) { if (faces.hasNext()) PAINTER.execute { if (!resting) { runCatching { front(faces.next(), null) }; warm(faces) } } }

    private fun paint(w: Int, what: Brush.() -> Unit): Bitmap {
        val b = Bitmap.createBitmap(w, (w * TALL).toInt(), Bitmap.Config.ARGB_8888)
        Brush(Canvas(b), w.toFloat()).what()
        b.setHasMipMap(true)
        b.prepareToDraw()
        return b
    }

    fun eyes(face: Face): Eyes? = if (look != Look.LIVELY) null else when (face.pack) {
        Pack.PLAIN -> if (face == Face.Joker) Eyes(0.5f, 0.8f, 0.13f, 0.09f, Mood.SILLY, INK) else {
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

        /** The line of a biro that's nearly run out, held by someone who isn't concentrating. */
        fun biro(color: Int, thick: Float, wobble: Float = 1f): Paint = pen(color, thick).apply {
            pathEffect = ComposePathEffect(CornerPathEffect(w * 0.03f), DiscretePathEffect(w * 0.045f, w * 0.0055f * wobble))
        }

        /** Colours [path] in by scribbling, going over the edge here and there. */
        fun scribble(path: Path, color: Int, gap: Float = 0.026f, thick: Float = 0.014f, turn: Float = -38f) {
            val b = RectF(); path.computeBounds(b, true)
            c.save(); c.clipPath(path)
            c.drawPath(path, fill(fade(color, 0.16f)))
            val ink = biro(color, thick, 0.8f)
            c.rotate(turn, b.centerX(), b.centerY())
            val far = maxOf(b.width(), b.height()) * 0.75f
            val zig = Path(); var y = b.centerY() - far; var left = true
            zig.moveTo(b.centerX() - far, y)
            while (y < b.centerY() + far) { zig.lineTo(b.centerX() + if (left) far else -far, y); y += gap * w; left = !left }
            c.drawPath(zig, ink); c.restore()
            c.drawPath(path, biro(color, thick * 0.9f))
        }
        fun scribble(path: Path, x: Float, y: Float, size: Float, color: Int, turn: Float = 0f, gap: Float = 0.026f) = scribble(placed(path, x, y, size, turn), color, gap, if (size < 0.2f) 0.011f else 0.014f)

        /** A brass line round the card, stepped at the corners like the front of an old cinema. */
        fun deco(color: Int, inset: Float, thick: Float) {
            val a = inset * w; val s = 0.05f * w; val z = w - a; val y = h - a
            fun frame(d: Float) = Path().apply {
                moveTo(a + d + 2 * s, a + d); lineTo(z - d - 2 * s, a + d); lineTo(z - d - 2 * s, a + d + s); lineTo(z - d - s, a + d + s); lineTo(z - d - s, a + d + 2 * s); lineTo(z - d, a + d + 2 * s)
                lineTo(z - d, y - d - 2 * s); lineTo(z - d - s, y - d - 2 * s); lineTo(z - d - s, y - d - s); lineTo(z - d - 2 * s, y - d - s); lineTo(z - d - 2 * s, y - d); lineTo(a + d + 2 * s, y - d)
                lineTo(a + d + 2 * s, y - d - s); lineTo(a + d + s, y - d - s); lineTo(a + d + s, y - d - 2 * s); lineTo(a + d, y - d - 2 * s); lineTo(a + d, a + d + 2 * s); lineTo(a + d + s, a + d + 2 * s); lineTo(a + d + s, a + d + s); lineTo(a + d + 2 * s, a + d + s); close()
            }
            c.drawPath(frame(0f), pen(color, thick).apply { strokeJoin = Paint.Join.MITER })
        }
        /** Rays coming out of ([x], [y]), as on anything that wanted to look expensive in 1929. */
        fun rays(x: Float, y: Float, near: Float, far: Float, n: Int, color: Int, thick: Float, from: Float = 0f, sweep: Float = 360f) {
            val ink = pen(color, thick)
            for (k in 0 until n) {
                val a = Math.toRadians((from + sweep * k / if (sweep < 360f) n - 1 else n).toDouble()).toFloat()
                val end = if (k % 2 == 0) far else near + (far - near) * 0.62f
                c.drawLine((x + near * cos(a)) * w, (y + near * sin(a)) * w, (x + end * cos(a)) * w, (y + end * sin(a)) * w, ink)
            }
        }

        fun paper(color: Int = this@CardArt.style.paper) {
            when (look) {
                Look.CLASSIC -> { card(fill(color)); card(pen(fade(Color.BLACK, 0.35f), 0.008f), 0.004f) }
                Look.LIVELY -> card(fill(color))
                Look.NEON -> { card(fill(blend(this@CardArt.style.paper, color, 0.12f))); c.drawRect(0f, 0f, 0f, 0f, p) }
                Look.PUB -> aged(color)
                Look.CASINO -> { card(fill(color)); card(pen(fade(Color.BLACK, 0.4f), 0.008f), 0.004f) }
                Look.DOODLE -> { card(fill(Color.WHITE)); card(biro(this@CardArt.style.ink, 0.013f), 0.03f) }
                Look.PIXEL, Look.FESTIVE -> card(fill(color))
            }
        }

        // --- Ordinary cards ---

        fun front(face: Face) = if (dotted) Grid(this@CardArt.style).front(face).draw(c, w) else when (face.pack) {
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
            if (face == Face.Joker) return joker()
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
            if (look == Look.DOODLE) return doodled(face, color, shape, short)
            val index = this@CardArt.style.display
            corners {
                write(short, 0.115f, 0.145f, type(index, 0.235f * if (look == Look.PUB) 0.86f else 1f, color), 0.185f)
                shape(shape, 0.115f, 0.33f, 0.135f, fill(color))
            }
            when {
                face.rank in 11..13 -> court(short.lowercase() + face.suit.name[0].lowercase())
                face.rank == 14 && look == Look.CASINO -> { rays(0.5f, 0.71f, 0.27f, 0.36f, 32, GOLD, 0.009f); shape(shape, 0.5f, 0.71f, 0.4f, fill(color)) }
                face.rank == 14 && face.suit == Suit.SPADES -> art(picture("as"), RectF(0.25f, 0.38f, 0.75f, 1.036f))
                face.rank == 14 -> shape(shape, 0.5f, 0.71f, 0.42f, fill(color))
                else -> for ((x, y) in pips(face.rank)) shape(shape, x, y * TALL, 0.185f, fill(color), if (y > 0.5f) 180f else 0f)
            }
        }

        private fun court(name: String) {
            val box = RectF(0.215f, 0.115f, 0.785f, TALL - 0.115f)
            art(picture(name), box)
            c.drawRect(box.left * w, box.top * w, box.right * w, box.bottom * w, pen(when (look) { Look.PUB -> this@CardArt.style.ink; Look.CASINO -> GOLD; else -> Color.parseColor("#1557B0") }, 0.008f))
        }

        /** The odd one out in Old Maid. */
        private fun joker() {
            val s = this@CardArt.style
            val red = s.suits[1]; val dark = s.suits[3]
            val word = "JOKER"
            if (look == Look.NEON) {
                paper(s.riot[4]); glow(s.riot[4], 0.016f) { card(it, 0.035f) }
                glow(s.accent, 0.02f) { shape(Shapes.jester, 0.5f, 0.62f, 0.62f, it) }
                for ((k, b) in Shapes.BELLS.withIndex()) glow(s.riot[k + 1], 0.014f) { c.drawCircle((0.5f + b.first * 0.62f) * w, (0.62f + b.second * 0.62f) * w, 0.03f * w, it) }
                corners { glowText("J", 0.18f, 0.21f, 0.3f, s.accent, 0.24f) }; glowText(word, 0.5f, 1.08f, 0.19f, s.riot[4], 0.8f)
                return
            }
            paper()
            if (look == Look.LIVELY) {
                card(fill(fade(Color.parseColor("#B57BFF"), 0.35f)), 0.05f)
                val limb = pen(INK, 0.035f)
                for (k in listOf(-1, 1)) { c.drawLine((0.5f + k * 0.24f) * w, 0.86f * w, (0.5f + k * 0.38f) * w, 0.7f * w, limb); c.drawLine((0.5f + k * 0.09f) * w, 1.05f * w, (0.5f + k * 0.1f) * w, 1.18f * w, limb); c.drawLine((0.5f + k * 0.1f) * w, 1.18f * w, (0.5f + k * 0.17f) * w, 1.18f * w, limb) }
                c.drawCircle(0.5f * w, 0.84f * w, 0.26f * w, fill(Color.parseColor("#FFD23F")))
                shape(Shapes.jester, 0.5f, 0.5f, 0.58f, fill(red)); shape(Shapes.jester, 0.5f, 0.5f, 0.58f, pen(INK, 0.014f))
                for ((k, b) in Shapes.BELLS.withIndex()) { c.drawCircle((0.5f + b.first * 0.58f) * w, (0.5f + b.second * 0.58f) * w, 0.045f * w, fill(s.riot[k + 1])); c.drawCircle((0.5f + b.first * 0.58f) * w, (0.5f + b.second * 0.58f) * w, 0.045f * w, pen(INK, 0.012f)) }
                corners { write("J", 0.18f, 0.19f, type(s.display, 0.3f, red), 0.26f) }
                return
            }
            if (look == Look.DOODLE) {
                figure(red, dark) { scribble(Shapes.jester, 0.5f, 0.42f, 0.44f, red); for (b in Shapes.BELLS) c.drawCircle((0.5f + b.first * 0.44f) * w, (0.42f + b.second * 0.44f) * w, 0.026f * w, biro(dark, 0.013f)) }
                corners { down(word, 0.13f, 0.17f, 0.115f, red) }
                return
            }
            corners { down(word, 0.105f, 0.13f, 0.112f, red) }
            if (look == Look.CASINO) rays(0.5f, 0.7f, 0.31f, 0.4f, 32, GOLD, 0.008f)
            // Half in one colour and half in the other.
            c.drawOval(0.36f * w, 0.62f * w, 0.64f * w, 0.98f * w, fill(blend(s.paper, Color.parseColor("#E8B48C"), 0.55f))); c.drawOval(0.36f * w, 0.62f * w, 0.64f * w, 0.98f * w, pen(dark, 0.01f))
            c.save(); c.clipRect(0f, 0f, w / 2, h); shape(Shapes.jester, 0.5f, 0.6f, 0.52f, fill(red)); c.restore()
            c.save(); c.clipRect(w / 2, 0f, w, h); shape(Shapes.jester, 0.5f, 0.6f, 0.52f, fill(dark)); c.restore()
            shape(Shapes.jester, 0.5f, 0.6f, 0.52f, pen(dark, 0.01f))
            for (b in Shapes.BELLS) { c.drawCircle((0.5f + b.first * 0.52f) * w, (0.6f + b.second * 0.52f) * w, 0.035f * w, fill(GOLD)); c.drawCircle((0.5f + b.first * 0.52f) * w, (0.6f + b.second * 0.52f) * w, 0.035f * w, pen(dark, 0.008f)) }
            for (k in listOf(-1, 1)) c.drawCircle((0.5f + k * 0.055f) * w, 0.78f * w, 0.014f * w, fill(dark))
            c.drawArc(0.43f * w, 0.8f * w, 0.57f * w, 0.92f * w, 15f, 150f, false, pen(red, 0.014f))
        }

        /** [text] going down the card a letter at a time. */
        private fun down(text: String, x: Float, y: Float, size: Float, color: Int) { for ((k, ch) in text.withIndex()) write("$ch", x, y + k * size * 1.08f, type(this@CardArt.style.display, size, color), size) }

        /** A stick person, with whatever [hat] puts on their head. */
        private fun figure(color: Int, ink: Int, hat: () -> Unit) {
            val line = { biro(ink, 0.017f) }
            fun stroke(vararg at: Float) { val p = Path(); p.moveTo(at[0] * w, at[1] * w); for (k in 2 until at.size step 2) p.lineTo(at[k] * w, at[k + 1] * w); c.drawPath(p, line()) }
            c.drawPath(Path().apply { addCircle(0.5f * w, 0.62f * w, 0.115f * w, Path.Direction.CW) }, line())
            stroke(0.5f, 0.735f, 0.5f, 1.02f); stroke(0.5f, 1.02f, 0.39f, 1.22f); stroke(0.5f, 1.02f, 0.61f, 1.22f)
            stroke(0.5f, 0.82f, 0.34f, 0.93f); stroke(0.5f, 0.82f, 0.68f, 0.8f)
            for (k in listOf(-1, 1)) c.drawCircle((0.5f + k * 0.04f) * w, 0.61f * w, 0.012f * w, fill(ink))
            c.drawArc(0.455f * w, 0.62f * w, 0.545f * w, 0.69f * w, 20f, 140f, false, line())
            hat()
        }

        /** Drawn at the back of the class. */
        private fun doodled(face: Face, color: Int, shape: Path, short: String) {
            val s = this@CardArt.style
            corners {
                write(short, 0.14f, 0.17f, type(s.display, 0.27f, color), 0.2f)
                scribble(shape, 0.14f, 0.36f, 0.13f, color, gap = 0.018f)
            }
            when {
                face.rank in 11..13 -> figure(color, s.ink) {
                    if (face.rank != 11) { val z = if (face.rank == 13) 0.27f else 0.2f; scribble(Shapes.crown, 0.5f, 0.5f - z * 0.26f, z, Color.parseColor("#E8A010")) }
                    else c.drawPath(Path().apply { moveTo(0.36f * w, 0.54f * w); lineTo(0.64f * w, 0.52f * w); lineTo(0.6f * w, 0.44f * w); lineTo(0.41f * w, 0.45f * w); close() }, biro(color, 0.017f))
                    if (face.rank == 13) { c.drawPath(Path().apply { moveTo(0.68f * w, 0.92f * w); lineTo(0.7f * w, 0.46f * w); moveTo(0.63f * w, 0.77f * w); lineTo(0.75f * w, 0.78f * w) }, biro(s.ink, 0.018f)); scribble(Path().apply { moveTo(0.4f * w, 0.7f * w); lineTo(0.6f * w, 0.7f * w); lineTo(0.5f * w, 0.84f * w); close() }, s.ink, 0.018f, 0.01f) }
                    if (face.rank == 12) { scribble(Path().apply { moveTo(0.5f * w, 0.88f * w); lineTo(0.68f * w, 1.13f * w); lineTo(0.32f * w, 1.13f * w); close() }, color); scribble(Shapes.heart, 0.71f, 0.74f, 0.13f, color, 12f, 0.018f) }
                    if (face.rank == 11) scribble(shape, 0.72f, 0.7f, 0.17f, color, 10f, 0.02f)
                }
                face.rank == 14 -> { scribble(shape, 0.5f, 0.71f, 0.5f, color); for ((x, y, a) in listOf(Triple(0.27f, 0.45f, 0.35f), Triple(0.5f, 0.38f, 0.5f), Triple(0.73f, 0.45f, 0.65f))) { val dx = (a - 0.5f) * 0.4f; c.drawLine(x * w, y * w, (x + dx) * w, (y - 0.09f) * w, biro(s.ink, 0.014f)) } }
                else -> for ((x, y) in pips(face.rank)) scribble(shape, x + 0.03f * (x - 0.5f), 0.71f + (y * TALL - 0.71f) * 0.93f, 0.17f, color, (if (y > 0.5f) 180f else 0f) + ((face.code * 7 + (x * 100 + y * 60).toInt()) % 15 - 7), 0.02f)
            }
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
            if (look == Look.DOODLE) {
                paper()
                if (wild) for (k in 0..3) scribble(Shapes.riot(k), if (k % 2 == 0) 0.3f else 0.7f, if (k < 2) 0.5f else 0.94f, 0.34f, four[k]) else scribble(Path().apply { addRoundRect(0.09f * w, 0.09f * w, 0.91f * w, h - 0.09f * w, 0.1f * w, 0.1f * w, Path.Direction.CW) }, color, 0.05f, 0.03f)
                val ink = this@CardArt.style.ink
                if (!wild || label.isNotEmpty()) { c.drawCircle(0.5f * w, 0.71f * w, 0.29f * w, fill(Color.WHITE)); c.drawPath(Path().apply { addCircle(0.5f * w, 0.71f * w, 0.29f * w, Path.Direction.CW) }, biro(ink, 0.015f)) }
                if (sign != null) shape(sign, 0.5f, 0.71f, 0.34f, biro(color, 0.05f)) else if (label.isNotEmpty()) write(label, 0.5f, 0.71f, type(this@CardArt.style.display, if (label.length > 1) 0.36f else 0.46f, if (wild) ink else color), 0.5f)
                corners {
                    if (!wild) { c.drawCircle(0.19f * w, 0.2f * w, 0.1f * w, fill(Color.WHITE)) }
                    if (sign != null) shape(sign, 0.19f, 0.2f, 0.12f, biro(color, 0.022f, 0.5f)) else if (label.isNotEmpty()) write(label, 0.19f, 0.2f, type(this@CardArt.style.display, 0.19f, if (wild) ink else color), 0.18f)
                    if (!wild) { c.drawCircle(0.19f * w, 0.4f * w, 0.07f * w, fill(Color.WHITE)); shape(Shapes.riot(face.colour), 0.19f, 0.4f, 0.09f, fill(color)) }
                }
                return
            }
            val print = if (look == Look.PUB) blend(this@CardArt.style.paper, Color.WHITE, 0.2f) else if (look == Look.CASINO) Color.parseColor("#FBEFC8") else Color.WHITE
            when (look) { Look.CLASSIC -> { paper(); card(fill(color), 0.05f) } Look.PUB -> { aged(this@CardArt.style.paper); card(fill(fade(color, 0.9f)), 0.045f) } else -> paper(color) }
            if (look == Look.CASINO) { if (!wild) rays(0.5f, 0.71f, 0.36f, 0.95f, 48, fade(blend(color, Color.WHITE, 0.45f), 0.4f), 0.012f); deco(GOLD, 0.045f, 0.014f) }
            c.save()
            c.clipPath(Path().apply { val i = if (look == Look.LIVELY) 0f else 0.05f * w; addRoundRect(i, i, w - i, h - i, 0.06f * w, 0.06f * w, Path.Direction.CW) })
            if (wild) { for (k in 0..3) shape(Shapes.riot(k), if (k % 2 == 0) 0.2f else 0.8f, if (k < 2) 0.35f else 1.07f, 0.52f, fill(four[k])) }
            else if (look != Look.CASINO) shape(Shapes.riot(face.colour), 0.62f, 0.86f, 1.15f, fill(blend(color, Color.WHITE, 0.16f)))
            else { shape(Shapes.riot(face.colour), 0.5f, 0.71f, 0.72f, fill(blend(color, Color.BLACK, 0.3f))); shape(Shapes.riot(face.colour), 0.5f, 0.71f, 0.72f, pen(GOLD, 0.012f)) }
            c.restore()
            val y = if (look == Look.LIVELY) 0.56f else 0.71f
            if (wild && label.isEmpty()) quarters(0.5f, y, 0.44f, print)
            else if (sign != null) shape(sign, 0.5f, y, 0.42f, pen(print, 0.065f))
            else write(label, 0.5f, y + if (look == Look.CASINO && face.colour == 0) 0.06f else 0f, type(this@CardArt.style.display, (if (label.length > 1) 0.46f else 0.68f) * if (look == Look.CASINO) 0.72f else 1f, print), 0.8f)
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
            val color = if (burns) hot else when (look) { Look.CLASSIC -> Color.parseColor("#1557B0"); Look.LIVELY -> Color.parseColor("#7B4DFF"); Look.NEON -> Color.parseColor("#19E3FF"); Look.PUB -> Color.parseColor("#2E5673"); Look.CASINO -> Color.parseColor("#E3B94F"); else -> Color.parseColor("#2F6FD6") }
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
            if (look == Look.DOODLE) {
                paper()
                if (corner.isNotEmpty()) write(corner, if (corner.length > 1) 0.25f else 0.2f, 0.22f, type(this@CardArt.style.display, if (corner.length > 1) 0.21f else 0.29f, color), 0.26f) else sign?.let { shape(it, 0.21f, 0.21f, 0.17f, biro(color, 0.022f, 0.5f)) }
                if (t == Trick.DOUBLE) write("×2", 0.5f, 0.7f, type(this@CardArt.style.display, 0.5f, color), 0.8f) else if (sign != null) shape(sign, 0.5f, 0.68f, size, biro(color, 0.045f)) else { scribble(solid!!, 0.5f, 0.7f, size * 1.1f, color); if (burns) scribble(Shapes.flame, 0.5f, 0.7f + size * 0.18f, size * 0.55f, Color.parseColor("#F2B705"), gap = 0.02f) }
                write(t.title, 0.5f, 1.22f, type(this@CardArt.style.display, 0.19f, color), 0.8f)
                return
            }
            val full = look == Look.LIVELY
            paper(if (full) color else if (look == Look.CASINO) Color.parseColor("#17181C") else this@CardArt.style.paper)
            val main = if (full) Color.WHITE else color
            if (look == Look.CASINO) { rays(0.5f, 0.7f, 0.34f, 0.8f, 36, fade(color, 0.22f), 0.01f); deco(color, 0.045f, 0.014f) } else if (!full) card(pen(color, 0.02f), 0.05f)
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
            val back = when (look) { Look.CLASSIC -> "#A8071A"; Look.LIVELY -> "#5A35A8"; Look.NEON -> "#0B0716"; Look.PUB -> "#1E2622"; Look.CASINO -> "#17181C"; Look.DOODLE -> "#FFE14D"; Look.PIXEL -> "#16162E"; Look.FESTIVE -> "#C8182C" }.let(Color::parseColor)
            val color = if (prompt) when (look) { Look.PUB -> Color.parseColor("#F4F1E6"); Look.CASINO -> Color.parseColor("#F7E7BE"); Look.DOODLE -> this@CardArt.style.ink; else -> Color.WHITE } else this@CardArt.style.ink
            when {
                look == Look.CASINO -> { paper(if (prompt) back else this@CardArt.style.paper); card(pen(GOLD, 0.012f), 0.035f) }
                look == Look.DOODLE -> {
                    // A sticky note for the question, and a torn-off bit of the exercise book for each answer.
                    if (prompt) { card(fill(back)); c.drawRect(0f, 0f, w, h * 0.12f, fill(fade(Color.parseColor("#B98A00"), 0.16f))) }
                    else { card(fill(Color.WHITE)); for (k in 1..9) c.drawLine(0.02f * w, (k * 0.142f + 0.06f) * w, 0.98f * w, (k * 0.142f + 0.06f) * w, pen(Color.parseColor("#CFE0F2"), 0.006f)); card(biro(this@CardArt.style.ink, 0.01f), 0.025f) }
                }
                look == Look.PIXEL -> {
                    val s = w / Grid.W; val edge = if (prompt) this@CardArt.style.accent else Color.parseColor("#2A3FC8")
                    c.drawRect(s, 0f, w - s, h, fill(edge)); c.drawRect(0f, s, w, h - s, fill(edge)); c.drawRect(s, s, w - s, h - s, fill(if (prompt) back else this@CardArt.style.paper))
                }
                look == Look.FESTIVE -> {
                    // A gift tag, with a hole for the string.
                    val shapeOf = Path().apply { moveTo(0.16f * w, 0f); lineTo(0.84f * w, 0f); lineTo(w, 0.14f * w); lineTo(w, h - 0.05f * w); quadTo(w, h, 0.95f * w, h); lineTo(0.05f * w, h); quadTo(0f, h, 0f, h - 0.05f * w); lineTo(0f, 0.14f * w); close() }
                    c.drawPath(shapeOf, fill(if (prompt) back else this@CardArt.style.paper))
                    c.save(); c.scale(0.93f, 0.95f, w / 2, h / 2); c.drawPath(shapeOf, pen(if (prompt) Color.parseColor("#F6CF6B") else Color.parseColor("#C8182C"), 0.008f).apply { pathEffect = android.graphics.DashPathEffect(floatArrayOf(0.03f * w, 0.025f * w), 0f) }); c.restore()
                    c.drawCircle(w / 2, 0.075f * w, 0.034f * w, fill(Color.parseColor("#0B342C"))); c.drawCircle(w / 2, 0.075f * w, 0.034f * w, pen(Color.parseColor("#F6CF6B"), 0.012f))
                }
                look == Look.NEON -> { paper(); glow(if (prompt) this@CardArt.style.accent else Color.parseColor("#19E3FF"), 0.01f) { card(it, 0.03f) } }
                prompt && look == Look.PUB -> { card(fill(Color.parseColor("#6B4222"))); card(fill(back), 0.04f) }
                prompt -> { paper(back) }
                else -> paper()
            }
            if (look == Look.LIVELY && !prompt) card(pen(Color.parseColor("#5A35A8"), 0.018f), 0.045f)
            val say = text.replace("_", "______")
            val tp = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; (if (look == Look.PUB || look == Look.NEON || look == Look.CASINO || look == Look.FESTIVE || look == Look.PIXEL) this@CardArt.style.body else this@CardArt.style.display).on(this) }
            val room = (w * 0.8f).toInt()
            val top = if (look == Look.FESTIVE) 0.16f else 0.1f
            var size = (if (prompt) 0.142f else 0.13f) * if (look == Look.DOODLE) 1.12f else 1f
            var layout: StaticLayout
            do {
                tp.textSize = size * w
                layout = StaticLayout.Builder.obtain(say, 0, say.length, tp, room).setLineSpacing(0f, 1.04f).setIncludePad(false).setBreakStrategy(Layout.BREAK_STRATEGY_BALANCED).build()
                size -= 0.004f
                // Long words must never be cut in half.
                val fits = layout.height < h - w * (top + 0.1f) && say.split(' ').all { tp.measureText(it) <= room }
            } while (!fits && size > 0.05f)
            c.save(); c.translate(w * 0.1f, w * top); layout.draw(c); c.restore()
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
                Look.CASINO -> {
                    paper()
                    val black = Color.parseColor("#17181C")
                    card(fill(black), 0.05f)
                    c.save(); c.clipRect(0.09f * w, 0.09f * w, 0.91f * w, h - 0.09f * w)
                    // Rows of fans, each one hiding the bottom of the row behind.
                    val r = 0.1025f
                    for (row in 0..16) for (col in -1..5) {
                        val x = 0.09f + (col * 2 + 1 + row % 2) * r; val y = 0.06f + row * r * 0.92f
                        c.drawCircle(x * w, y * w, r * w, fill(black))
                        for (k in 1..3) c.drawCircle(x * w, y * w, r * w * k / 3f, pen(GOLD, if (k == 3) 0.009f else 0.006f))
                    }
                    c.restore()
                    deco(GOLD, 0.075f, 0.013f)
                    shape(Shapes.kite, 0.5f, TALL / 2, 0.6f, fill(Color.parseColor("#6E1022"))); shape(Shapes.kite, 0.5f, TALL / 2, 0.6f, pen(GOLD, 0.014f)); shape(Shapes.kite, 0.5f, TALL / 2, 0.52f, pen(GOLD, 0.006f))
                    shape(Shapes.spade, 0.5f, TALL / 2, 0.22f, fill(GOLD))
                }
                Look.DOODLE -> {
                    paper()
                    val ink = this@CardArt.style.ink
                    // Whatever comes into your head during double maths.
                    val things = listOf(Shapes.star, Shapes.heart, Shapes.triangle, Shapes.circle, Shapes.kite, Shapes.flame, Shapes.spade, Shapes.square)
                    val r = Random(11)
                    for (j in 0..5) for (i in 0..3) {
                        val x = 0.18f + i * 0.215f + (r.nextFloat() - 0.5f) * 0.05f; val y = 0.18f + j * 0.212f + (r.nextFloat() - 0.5f) * 0.05f
                        if (i in 1..2 && j in 2..3) continue
                        val color = if (r.nextInt(4) == 0) Color.parseColor("#D92B34") else ink
                        if (r.nextInt(3) == 0) scribble(things[r.nextInt(things.size)], x, y, 0.13f, color, r.nextFloat() * 50 - 25, 0.02f) else shape(things[r.nextInt(things.size)], x, y, 0.13f, biro(color, 0.012f), r.nextFloat() * 50 - 25)
                    }
                    c.drawPath(Path().apply { addCircle(0.5f * w, h / 2, 0.19f * w, Path.Direction.CW) }, biro(ink, 0.018f)); for (k in listOf(-1, 1)) c.drawCircle((0.5f + k * 0.065f) * w, h / 2 - 0.04f * w, 0.02f * w, fill(ink)); c.drawArc(0.41f * w, h / 2 - 0.05f * w, 0.59f * w, h / 2 + 0.1f * w, 20f, 140f, false, biro(ink, 0.018f))
                }
                Look.PIXEL, Look.FESTIVE -> Grid(this@CardArt.style).back().draw(c, w)
            }
        }
    }

    companion object {
        /** Paints cards while the main thread gets on with moving them. */
        private val PAINTER = java.util.concurrent.Executors.newSingleThreadExecutor { Thread(it, "ludus-paint").apply { isDaemon = true; priority = Thread.NORM_PRIORITY - 1 } }
        /** How much taller than wide a card is. */
        const val TALL = 1.42f
        const val PAD = 0.24f
        val INK = Color.parseColor("#2B1B4D")
        val GOLD = Color.parseColor("#C99A2E")

        private val grain: Bitmap by lazy {
            val n = 160
            val r = Random(4)
            val px = IntArray(n * n) { val v = 255 - (r.nextFloat() * r.nextFloat() * 34).toInt() - if (r.nextInt(210) == 0) 40 else 0; Color.rgb(v, (v * 0.985f).toInt(), (v * 0.95f).toInt()) }
            Bitmap.createBitmap(px, n, n, Bitmap.Config.ARGB_8888)
        }
    }
}
