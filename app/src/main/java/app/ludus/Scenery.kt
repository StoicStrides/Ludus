package app.ludus

import android.graphics.Bitmap
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import app.ludus.core.Beat
import app.ludus.core.Fx
import app.ludus.core.Game
import app.ludus.core.Mark
import app.ludus.core.Show
import app.ludus.core.Suit
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin

/** What the games scatter about the background. Every theme draws them its own way, from the same outlines. */
enum class Motif(shape: () -> Path) {
    // Riot's four colours.
    FLAME({ cut(draw { moveTo(0.02f, -0.5f); cubicTo(0.1f, -0.26f, 0.38f, -0.1f, 0.36f, 0.16f); cubicTo(0.35f, 0.38f, 0.18f, 0.5f, 0f, 0.5f); cubicTo(-0.2f, 0.5f, -0.36f, 0.36f, -0.36f, 0.14f); cubicTo(-0.36f, 0f, -0.28f, -0.1f, -0.22f, -0.2f); cubicTo(-0.18f, -0.1f, -0.14f, -0.06f, -0.08f, -0.04f); cubicTo(-0.12f, -0.22f, -0.06f, -0.38f, 0.02f, -0.5f); close() },
        draw { moveTo(0.03f, 0.06f); cubicTo(0.08f, 0.16f, 0.17f, 0.2f, 0.16f, 0.3f); cubicTo(0.15f, 0.4f, 0.08f, 0.43f, 0f, 0.43f); cubicTo(-0.1f, 0.43f, -0.16f, 0.37f, -0.15f, 0.28f); cubicTo(-0.14f, 0.19f, -0.03f, 0.17f, 0.03f, 0.06f); close() }) }),
    SUN({ draw { addCircle(0f, 0f, 0.24f, Path.Direction.CW); for (k in 0..7) addPath(draw { moveTo(-0.07f, -0.31f); lineTo(0f, -0.5f); lineTo(0.07f, -0.31f); close() }, Matrix().apply { setRotate(k * 45f) }) } }),
    LEAF({ cut(draw { moveTo(0.42f, -0.46f); cubicTo(0.5f, 0.06f, 0.24f, 0.4f, -0.2f, 0.3f); lineTo(-0.4f, 0.5f); lineTo(-0.46f, 0.44f); lineTo(-0.27f, 0.24f); cubicTo(-0.42f, -0.16f, -0.08f, -0.42f, 0.42f, -0.46f); close() },
        draw { moveTo(-0.16f, 0.17f); lineTo(0.24f, -0.27f); lineTo(-0.11f, 0.21f); close() }) }),
    DROP({ cut(draw { moveTo(0f, -0.5f); cubicTo(0.1f, -0.24f, 0.34f, -0.04f, 0.34f, 0.18f); cubicTo(0.34f, 0.37f, 0.18f, 0.5f, 0f, 0.5f); cubicTo(-0.18f, 0.5f, -0.34f, 0.37f, -0.34f, 0.18f); cubicTo(-0.34f, -0.04f, -0.1f, -0.24f, 0f, -0.5f); close() },
        draw { moveTo(-0.23f, 0.17f); cubicTo(-0.22f, 0.32f, -0.13f, 0.39f, 0f, 0.41f); cubicTo(-0.09f, 0.35f, -0.15f, 0.28f, -0.15f, 0.16f); close() }) }),

    /** Shithead. */
    SWIRL({ listOf(RectF(-0.5f, 0.2f, 0.5f, 0.5f), RectF(-0.38f, -0.03f, 0.38f, 0.25f), RectF(-0.25f, -0.24f, 0.25f, 0.02f)).fold(draw { moveTo(-0.16f, -0.18f); cubicTo(-0.14f, -0.34f, 0.08f, -0.34f, 0.02f, -0.5f); cubicTo(0.18f, -0.42f, 0.2f, -0.28f, 0.16f, -0.18f); close() }) { all, r -> all.apply { op(draw { addRoundRect(r, r.height() / 2, r.height() / 2, Path.Direction.CW) }, Path.Op.UNION) } }
        .let { cut(it, draw { addCircle(-0.11f, 0.1f, 0.045f, Path.Direction.CW); addCircle(0.11f, 0.1f, 0.045f, Path.Direction.CW); moveTo(-0.14f, 0.28f); cubicTo(-0.06f, 0.42f, 0.06f, 0.42f, 0.14f, 0.28f); close() }) } }),
    /** Cheat. */
    EYE({ cut(draw { moveTo(-0.5f, 0f); cubicTo(-0.24f, -0.38f, 0.24f, -0.38f, 0.5f, 0f); cubicTo(0.24f, 0.38f, -0.24f, 0.38f, -0.5f, 0f); close() }, draw { addCircle(0f, 0f, 0.21f, Path.Direction.CW) }).apply { addCircle(0f, 0f, 0.12f, Path.Direction.CW) } }),
    /** Snap. */
    BOLT({ draw { moveTo(0.12f, -0.5f); lineTo(-0.3f, 0.08f); lineTo(-0.03f, 0.08f); lineTo(-0.14f, 0.5f); lineTo(0.3f, -0.12f); lineTo(0.04f, -0.12f); close() } }),
    /** President. */
    CROWN({ draw { moveTo(-0.4f, 0.34f); lineTo(-0.48f, -0.22f); lineTo(-0.2f, 0.02f); lineTo(0f, -0.4f); lineTo(0.2f, 0.02f); lineTo(0.48f, -0.22f); lineTo(0.4f, 0.34f); close(); addCircle(0f, -0.43f, 0.06f, Path.Direction.CW); addCircle(-0.46f, -0.28f, 0.055f, Path.Direction.CW); addCircle(0.46f, -0.28f, 0.055f, Path.Direction.CW) }
        .let { cut(it, draw { addRect(-0.37f, 0.19f, 0.37f, 0.24f, Path.Direction.CW) }) } }),
    /** Short Fuse. */
    BOMB({ cut(draw { addCircle(-0.06f, 0.13f, 0.36f, Path.Direction.CW); op(draw { addRect(-0.13f, -0.32f, 0.13f, -0.1f, Path.Direction.CW); transform(Matrix().apply { setRotate(38f, -0.06f, 0.13f) }) }, Path.Op.UNION); addPath(draw { moveTo(0.4f, -0.5f); lineTo(0.43f, -0.39f); lineTo(0.5f, -0.33f); lineTo(0.41f, -0.3f); lineTo(0.37f, -0.2f); lineTo(0.33f, -0.3f); lineTo(0.24f, -0.34f); lineTo(0.34f, -0.39f); close() }) },
        draw { moveTo(-0.32f, 0.12f); cubicTo(-0.32f, -0.04f, -0.22f, -0.13f, -0.08f, -0.14f); cubicTo(-0.18f, -0.07f, -0.24f, 0f, -0.25f, 0.12f); close() }) }),
    /** Poor Taste. */
    BUBBLE({ cut(draw { addRoundRect(-0.5f, -0.4f, 0.5f, 0.22f, 0.22f, 0.22f, Path.Direction.CW); op(draw { moveTo(-0.28f, 0.12f); lineTo(-0.32f, 0.46f); lineTo(0.06f, 0.16f); close() }, Path.Op.UNION) }, draw { for (k in -1..1) addCircle(k * 0.23f, -0.09f, 0.065f, Path.Direction.CW) }) }),
    /** Go Fish. */
    FISH({ cut(draw { moveTo(-0.5f, 0f); cubicTo(-0.3f, -0.34f, 0.06f, -0.3f, 0.24f, -0.04f); lineTo(0.5f, -0.25f); cubicTo(0.43f, -0.08f, 0.43f, 0.08f, 0.5f, 0.25f); lineTo(0.24f, 0.04f); cubicTo(0.06f, 0.3f, -0.3f, 0.34f, -0.5f, 0f); close() }, draw { addCircle(-0.28f, -0.05f, 0.045f, Path.Direction.CW); moveTo(-0.12f, -0.17f); cubicTo(-0.04f, -0.06f, -0.04f, 0.06f, -0.12f, 0.17f); cubicTo(-0.09f, 0.06f, -0.09f, -0.06f, -0.12f, -0.17f); close() }) }),
    /** Old Maid. */
    JESTER({ draw { moveTo(-0.26f, 0.3f); cubicTo(-0.3f, 0.06f, -0.34f, -0.02f, -0.46f, 0.06f); cubicTo(-0.44f, -0.22f, -0.24f, -0.3f, -0.12f, -0.12f); cubicTo(-0.12f, -0.28f, -0.06f, -0.38f, 0f, -0.44f); cubicTo(0.06f, -0.38f, 0.12f, -0.28f, 0.12f, -0.12f); cubicTo(0.24f, -0.3f, 0.44f, -0.22f, 0.46f, 0.06f); cubicTo(0.34f, -0.02f, 0.3f, 0.06f, 0.26f, 0.3f); close(); addRoundRect(-0.3f, 0.34f, 0.3f, 0.46f, 0.05f, 0.05f, Path.Direction.CW); for ((x, y) in listOf(-0.45f to 0.13f, 0.45f to 0.13f, 0f to -0.46f)) addCircle(x, y, 0.06f, Path.Direction.CW) } }),
    /** Spoons. */
    SPOON({ draw { addOval(-0.17f, -0.5f, 0.17f, -0.04f, Path.Direction.CW); op(draw { addRoundRect(-0.045f, -0.1f, 0.045f, 0.5f, 0.045f, 0.045f, Path.Direction.CW) }, Path.Op.UNION) } }),
    // Sevens.
    CLUB({ Shapes.club }), DIAMOND({ Shapes.diamond }), HEART({ Shapes.heart }), SPADE({ Shapes.spade });

    val path: Path by lazy { shape() }

    /** The same again on squared paper, for when everything's made of blocks. */
    val blocks: Bitmap by lazy {
        // Drawn four times too big, and a square is only filled in if most of it was.
        val big = Bitmap.createBitmap(BLOCKS * 4, BLOCKS * 4, Bitmap.Config.ARGB_8888)
        Canvas(big).apply { translate(BLOCKS * 2f, BLOCKS * 2f); scale(BLOCKS * 4f, BLOCKS * 4f); drawPath(path, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }) }
        val out = Bitmap.createBitmap(BLOCKS, BLOCKS, Bitmap.Config.ARGB_8888)
        for (y in 0 until BLOCKS) for (x in 0 until BLOCKS) { var sum = 0; for (j in 0..3) for (i in 0..3) sum += Color.alpha(big.getPixel(x * 4 + i, y * 4 + j)); if (sum > 16 * 110) out.setPixel(x, y, Color.WHITE) }
        big.recycle(); out
    }

    companion object {
        const val BLOCKS = 13
        private val RIOT = listOf(listOf(FLAME), listOf(SUN), listOf(LEAF), listOf(DROP))
        fun riot(colour: Int) = RIOT[colour]
        val SUITS = Suit.entries.map { when (it) { Suit.CLUBS -> CLUB; Suit.DIAMONDS -> DIAMOND; Suit.HEARTS -> HEART; Suit.SPADES -> SPADE } }
    }
}

private fun draw(what: Path.() -> Unit) = Path().apply(what)
private fun cut(from: Path, out: Path) = from.apply { op(out, Path.Op.DIFFERENCE) }

private fun luma(c: Int) = (Color.red(c) * 0.3f + Color.green(c) * 0.59f + Color.blue(c) * 0.11f) / 255

/** [base] in the colour [hue], but no lighter or darker than it was, so that everything on top is as easy to read as ever. */
fun dye(base: Int, hue: Int, much: Float): Int {
    if (much <= 0f) return base
    val k = luma(base) / luma(hue).coerceAtLeast(0.04f)
    val r = Color.red(hue) * k; val g = Color.green(hue) * k; val b = Color.blue(hue) * k
    // A colour can only get so bright before it has to get paler instead.
    val over = (maxOf(r, g, b) - 255).coerceAtLeast(0f) / maxOf(r, g, b).coerceAtLeast(1f)
    val grey = luma(base) * 255
    fun part(x: Float) = (x + (grey - x) * over).toInt().coerceIn(0, 255)
    return blend(base, Color.rgb(part(r), part(g), part(b)), much.coerceIn(0f, 1f))
}

/**
 * How the game's going, as far as the background's concerned: a colour, how heated it's getting, and what's floating about.
 * It only ever uses what the whole table can see. A phone that glowed when its bomb was about to go off, or when the joker
 * turned up, would be telling everyone else in the room.
 */
class Scene(private val style: Style) {
    /** The colour it's turning into, and the one before. [spread] is how far across the table the new one has got, from 0 to 1. */
    var hue = style.accent; private set
    var was = style.accent; private set
    var hued = 0f; private set
    var wasHued = 0f; private set
    var spread = 1f; private set
    /** What small things are drawn in, which doesn't spread, but fades from one to the other. */
    val tint: Int get() = if (spread >= 1f) hue else blend(was, hue, spread)
    /** How tense it is, from 0 to 1. */
    var heat = 0f; private set
    /** How far down the water has gone, where 1 is the bottom of the screen, or -1 if there isn't any. */
    var level = -1f; private set
    /** Seconds that have gone by, or more than that when things are heated. */
    var flow = 0f; private set
    /** The same, but it goes backwards when the game does. */
    var drift = 0f; private set
    /** Crowns are the wrong way up in a revolution. */
    var tipped = 0f; private set
    /** What's floating about, how much there is of each, and how much of it can be seen while one lot gives way to another. */
    var motifs: List<Motif> = emptyList(); private set
    val much = FloatArray(4)
    var shown = 0f; private set

    private var toHued = 0f
    private var toHeat = 0f
    private var toLevel = -1f
    private var toTipped = 0f
    private var next: List<Motif> = emptyList()
    private val toMuch = FloatArray(4) { 1f }
    private var way = 1f
    private var flare = 0f
    private var game: Game? = null
    private var most = 1
    private var plays = 0

    /** Whether it's on its way from one thing to another. */
    val moving: Boolean get() = spread < 1f || next !== motifs || shown < 0.995f && motifs.isNotEmpty() || abs(heat - goal) > 0.01f || abs(hued - toHued) > 0.01f || abs(level - toLevel) > 0.002f || abs(tipped - toTipped) > 0.01f || much.indices.any { abs(much[it] - toMuch[it]) > 0.02f }
    private val goal: Float get() = maxOf(toHeat, flare)

    /** Things that matter for a moment, and then wear off. */
    fun happen(b: Beat) {
        when (b.fx) {
            Fx.BURN, Fx.BOOM, Fx.REVOLT -> { flare = 1f; plays = 0 }
            Fx.SPOON, Fx.LIAR, Fx.CALL, Fx.SNAP, Fx.HIT, Fx.CAUGHT -> flare = maxOf(flare, 0.85f)
            Fx.SINGE -> { plays++; flare = maxOf(flare, 0.3f + b.n * 0.08f) }
            Fx.KEG, Fx.DOUSE -> plays = 0
            else -> {}
        }
    }

    /** [judge] is the colour of whoever's judging. */
    fun aim(s: Show?, judge: Int, jump: Boolean) {
        if (s == null) { game = null; toHued = 0f; toHeat = 0f; toLevel = -1f; next = emptyList() } else {
            if (s.game != game) { game = s.game; most = 1; plays = 0; flare = 0f }
            val riot = style.riot; val seats = style.seats
            val cards = s.places.sumOf { it.hand.size }
            way = if (s.clockwise) 1f else -1f
            toLevel = -1f; toTipped = 0f; toMuch.fill(1f)
            when (s.game) {
                Game.RIOT -> if (s.colour in 0..3) want(riot[s.colour], 0.9f, 0.15f + s.owed / 10f + if (s.places.any { it.hand.size == 1 }) 0.25f else 0f, Motif.riot(s.colour))
                Game.SHITHEAD -> {
                    val top = s.pile.lastOrNull { it.face.rank != 8 }?.face?.rank
                    // A two lets anyone off, and a seven cools things down.
                    want(if (top == 2) riot[2] else if (top == 7) riot[3] else seats[1], 0.82f, s.pile.size / 15f, SWIRL)
                }
                Game.CHEAT -> want(seats[6], 0.82f, s.pile.size / 24f, EYE)
                Game.SNAP -> want(riot[1], 0.82f, s.pile.size / 9f, BOLT)
                Game.PRESIDENT -> { toTipped = if (s.revolt) 1f else 0f; want(if (s.revolt) riot[0] else seats[6], 0.82f, if (s.pile.isEmpty()) 0f else (s.pile.last().face.rank.let { if (it == 2) 15 else it } - 2) / 13f, CROWN) }
                Game.FUSE -> want(if (plays > 5) riot[0] else seats[1], 0.82f, plays / 9f, BOMB)
                Game.TASTE -> want(judge, 0.82f, if (s.judging) 0.9f else s.answers.size / 8f, BUBBLE)
                Game.FISH -> { most = maxOf(most, s.deck); toLevel = 0.3f + 0.62f * (1 - s.deck / most.toFloat()); want(seats[5], 0.82f, 0f, FISH) }
                Game.MAID -> { most = maxOf(most, cards); want(seats[7], 0.82f, 1 - (cards - 1) / most.toFloat(), JESTER) }
                Game.SPOONS -> s.places.any { it.mark == Mark.GRABBED }.let { want(if (it) riot[0] else seats[4], 0.82f, if (it) 1f else 0.1f, SPOON) }
                Game.SEVENS -> {
                    // Each suit shows up as more of it goes down.
                    for (k in Suit.entries) toMuch[k.ordinal] = 0.15f + 0.85f * s.pile.count { it.face.suit == k } / 13f
                    want(style.suits[(s.pile.lastOrNull()?.face?.suit ?: Suit.DIAMONDS).ordinal], 0.82f, s.pile.size / 52f, Motif.SUITS)
                }
            }
            if (s.over) { toHeat = 0f; flare = 0f }
        }
        if (jump) { spread = 1f; was = hue; hued = toHued; wasHued = hued; heat = toHeat; flare = 0f; level = toLevel; tipped = toTipped; motifs = next; shown = 1f; toMuch.copyInto(much) }
    }

    private fun want(colour: Int, strong: Float, heated: Float, what: List<Motif>) {
        if (colour != hue || toHued == 0f) { was = tint; wasHued = if (spread >= 1f) hued else hued * spread; hue = colour; hued = strong; spread = 0f }
        toHued = strong; toHeat = heated.coerceIn(0f, 1f); next = what
    }

    fun step(dt: Float) {
        flare = (flare - dt * 0.4f).coerceAtLeast(0f)
        spread = min(1f, spread + dt / 0.75f)
        val near = min(1f, dt * 2.6f)
        heat += (goal - heat) * min(1f, if (goal > heat) near * 2 else near)
        hued += (toHued - hued) * near
        level = if (toLevel < 0) (if (level < 0) -1f else if (level > 1.05f) -1f else level + dt) else if (level < 0) 1f else level + (toLevel - level) * near * 0.6f
        tipped += (toTipped - tipped) * near
        for (k in much.indices) much[k] += (toMuch[k] - much[k]) * near
        if (next !== motifs) { shown -= dt / 0.22f; if (shown <= 0f || motifs.isEmpty()) { shown = 0f; motifs = next } } else shown = min(1f, shown + dt / 0.5f)
        val pace = dt * (1 + heat * 1.6f)
        flow = (flow + pace) % 3_600f; drift += pace * way
    }

    private companion object {
        // The same list every time, so that it's easy to tell when it changes.
        val SWIRL = listOf(Motif.SWIRL); val EYE = listOf(Motif.EYE); val BOLT = listOf(Motif.BOLT); val CROWN = listOf(Motif.CROWN); val BOMB = listOf(Motif.BOMB)
        val BUBBLE = listOf(Motif.BUBBLE); val FISH = listOf(Motif.FISH); val JESTER = listOf(Motif.JESTER); val SPOON = listOf(Motif.SPOON)
    }
}

/** Draws what's floating about in a [Scene], the way each theme would: printed, neon, carved, stitched, scribbled and so on. */
class Scenery(private val style: Style) {
    private val pen = Paint(Paint.ANTI_ALIAS_FLAG)
    private val wave = Path()

    private fun r(k: Int, n: Int): Float { val x = sin(k * 127.1f + n * 311.7f) * 43_758.547f; return x - floor(x) }
    /** Rolls round from one end to the other, however far it's gone. */
    private fun round(x: Float, n: Float) = x - floor(x / n) * n

    fun draw(c: Canvas, s: Scene, w: Float, h: Float, d: Float, time: Float) {
        if (s.level in 0f..1f) water(c, s, w, h, d, time)
        if (s.motifs.isEmpty() || s.shown <= 0f) return
        when (style.look) {
            Look.CLASSIC -> lattice(s, w, h, 66 * d, 40 * d) { m, x, y, k, a -> shape(c, m, x, y, 25 * d, if (k % 2 == 0) -12f else 12f, fade(blend(s.tint, Color.WHITE, 0.45f), a * (0.13f + 0.13f * s.heat)), s) }
            Look.CASINO -> casino(c, s, w, h, d, time)
            Look.LIVELY -> scatter(s, w, h) { m, x, y, k, a ->
                val t = s.flow * (0.7f + r(k, 5) * 0.6f) + k
                val x1 = round(x + s.drift * 9 * d, w + 90 * d) - 45 * d; val y1 = y + sin(t) * 9 * d
                val big = (44 + r(k, 6) * 26) * d * (1 + 0.06f * sin(t * 2)); val turn = sin(t * 0.8f) * 16
                shape(c, m, x1 + 2 * d, y1 + 4 * d, big, turn, fade(style.ink, a * 0.13f), s)
                shape(c, m, x1, y1, big, turn, fade(blend(s.tint, Color.WHITE, 0.25f), a * 0.5f), s)
            }
            Look.PUB -> scatter(s, w, h) { m, x, y, k, a ->
                // Cut into the wood: dark, with the light catching the bottom edge.
                val big = (34 + r(k, 6) * 20) * d; val turn = (r(k, 7) - 0.5f) * 50
                shape(c, m, x + 0.8f * d, y + 1.5f * d, big, turn, fade(blend(s.tint, Color.WHITE, 0.35f), a * (0.34f + 0.2f * s.heat)), s)
                shape(c, m, x, y, big, turn, fade(style.deep, a * 0.5f), s)
            }
            Look.DOODLE -> scatter(s, w, h) { m, x, y, k, a -> scribble(c, s, m, x, y, k, a, d, time) }
            Look.NEON -> signs(c, s, w, h, d, time)
            Look.PIXEL -> blocks(c, s, w, h, d)
            Look.FESTIVE -> scatter(s, w, h) { m, x, y, k, a ->
                // Iced biscuits, coming down with the snow.
                val fall = round(y + s.flow * (13 + r(k, 5) * 17) * d, h + 80 * d) - 40 * d
                val big = (34 + r(k, 6) * 18) * d; val turn = sin(s.flow * 0.9f + k) * 28; val x1 = x + sin(s.flow * 0.6f + k * 2) * 14 * d
                shape(c, m, x1, fall, big, turn, fade(s.tint, a * 0.62f), s)
                line(c, m, x1, fall, big, turn, fade(style.paper, a * 0.5f), 1.3f * d, s)
            }
        }
    }

    /** Twenty-four places, a few of them empty until things heat up. Each gets a shape, where it goes, a number, and how clear it is. */
    private inline fun scatter(s: Scene, w: Float, h: Float, what: (Motif, Float, Float, Int, Float) -> Unit) {
        val some = 11 + 13 * s.heat
        for (k in 0 until 24) {
            // Seven and twenty-four have nothing in common, so this visits them all in a muddled order.
            val a = (some - k * 7 % 24).coerceIn(0f, 1f) * s.shown * s.much[k % s.motifs.size]
            if (a < 0.02f) continue
            what(s.motifs[k % s.motifs.size], w * (k % 4 + 0.14f + 0.72f * r(k, 1)) / 4, h * (k / 4 + 0.14f + 0.72f * r(k, 2)) / 6, k, a)
        }
    }

    /** Rows that are as neat as wallpaper. */
    private inline fun lattice(s: Scene, w: Float, h: Float, wide: Float, tall: Float, what: (Motif, Float, Float, Int, Float) -> Unit) {
        val across = (w / wide).toInt() + 2; val step = w / (across - 1)
        for (j in 0..(h / tall).toInt()) for (i in 0 until across) {
            val n = s.motifs.size
            what(s.motifs[(i + j * (if (n > 1) 2 else 1) + j / 2) % n], (i + if (j % 2 == 0) 0f else 0.5f) * step, (j + 0.5f) * tall, i + j, s.shown * s.much[(i + j * (if (n > 1) 2 else 1) + j / 2) % n])
        }
    }

    private fun place(c: Canvas, x: Float, y: Float, size: Float, turn: Float, s: Scene) { c.save(); c.translate(x, y); c.rotate(turn + s.tipped * 180); c.scale(size, size) }

    private fun shape(c: Canvas, m: Motif, x: Float, y: Float, size: Float, turn: Float, color: Int, s: Scene) {
        pen.reset(); pen.isAntiAlias = true; pen.color = color
        place(c, x, y, size, turn, s); c.drawPath(m.path, pen); c.restore()
    }

    private fun line(c: Canvas, m: Motif, x: Float, y: Float, size: Float, turn: Float, color: Int, thick: Float, s: Scene, glow: Boolean = false) {
        pen.reset(); pen.isAntiAlias = true; pen.style = Paint.Style.STROKE; pen.strokeJoin = Paint.Join.ROUND; pen.strokeWidth = thick / size; pen.color = color
        if (glow) pen.blendMode = BlendMode.PLUS
        place(c, x, y, size, turn, s); c.drawPath(m.path, pen); c.restore()
    }

    /** Stitched in gold that the chandelier runs along, with bulbs chasing each other up the sides. */
    private fun casino(c: Canvas, s: Scene, w: Float, h: Float, d: Float, time: Float) {
        val gold = blend(s.tint, style.accent, 0.45f)
        lattice(s, w, h, 88 * d, 68 * d) { m, x, y, _, a -> shape(c, m, x, y, 26 * d, 0f, fade(gold, a * (0.16f + 0.15f * s.heat + 0.1f * sin((x + y * 0.6f) / h * 7 + time * 0.7f))), s) }
        pen.reset(); pen.isAntiAlias = true
        val n = (h / (24 * d)).toInt()
        for (k in 0..n) for (side in 0..1) {
            val lit = round(k + side - s.drift * 2.4f, 4f).let { if (it < 1) 1f - it * 0.5f else 0.18f } * s.shown
            val x = if (side == 0) 5 * d else w - 5 * d; val y = (k + 0.5f) * h / (n + 1)
            pen.color = fade(s.tint, lit * 0.32f); c.drawCircle(x, y, 7 * d, pen)
            pen.color = fade(blend(s.tint, Color.WHITE, 0.55f), lit); c.drawCircle(x, y, 2.4f * d, pen)
        }
    }

    /** Neon signs hanging over the road, which go by at the same speed as it does. */
    private fun signs(c: Canvas, s: Scene, w: Float, h: Float, d: Float, time: Float) {
        for (k in SIGNS - 1 downTo 0) {
            // How far off it is, the way the road counts it. The furthest are drawn first.
            val far = round(k * FAR / SIGNS - s.flow * 0.55f / 2.6f, FAR)
            val z = 0.17f + far
            val lane = (if (k % 2 == 0) 1 else -1) * (0.55f + r(k, 1) * 1.1f)
            val size = 21 * d / z.coerceAtLeast(0.2f)
            val x = w * (0.5f + lane / (z * 3.4f)); val y = h * (0.24f + 0.16f / z) - size * 0.75f - 8 * d
            if (x < -size || x > w + size) continue
            val a = min(1f, (FAR - far) * 1.6f) * min(1f, far * 6) * s.shown * s.much[k % s.motifs.size] * if (r(floor(time * 9).toInt(), k) > 0.97f) 0.35f else 1f
            val m = s.motifs[k % s.motifs.size]
            line(c, m, x, y, size, 0f, fade(s.tint, a * 0.16f), 9 * d * min(1f, 0.5f / z), s, true)
            line(c, m, x, y, size, 0f, fade(s.tint, a * 0.55f), 2 * d, s, true)
        }
    }

    /** Biro, gone over a couple of times a second by someone who ought to be listening. */
    private fun scribble(c: Canvas, s: Scene, m: Motif, x: Float, y: Float, k: Int, a: Float, d: Float, time: Float) {
        val go = floor(time / BOIL).toInt() % 3
        val size = (36 + r(k, 6) * 22) * d; val turn = (r(k, 7) - 0.5f) * 44 + (r(k, 20 + go) - 0.5f) * 5
        val ink = fade(s.tint, a * 0.5f)
        c.save(); c.translate(x, y); c.rotate(turn + s.tipped * 180); c.scale(size, size)
        pen.reset(); pen.isAntiAlias = true; pen.style = Paint.Style.STROKE; pen.strokeJoin = Paint.Join.ROUND; pen.strokeCap = Paint.Cap.ROUND; pen.color = ink
        pen.strokeWidth = 1.7f * d / size; c.drawPath(m.path, pen)
        // Coloured in, badly.
        c.clipPath(m.path); pen.strokeWidth = 1.3f * d / size; pen.color = fade(s.tint, a * 0.34f)
        for (i in 0..12) { val at = -0.95f + i * 0.155f + (r(i, 30 + go) - 0.5f) * 0.05f; c.drawLine(at, 0.55f, at + 0.75f + (r(i, 40 + go) - 0.5f) * 0.1f, -0.55f, pen) }
        c.restore()
    }

    /** Clouds of them, one whole block at a time. */
    private fun blocks(c: Canvas, s: Scene, w: Float, h: Float, d: Float) {
        val block = 6 * d
        scatter(s, w, h * 0.86f) { m, x, y, k, a ->
            val one = if (k % 3 == 0) block else block / 2; val big = one * Motif.BLOCKS
            val left = floor((round(x + s.drift * (if (k % 3 == 0) 9 else 5) * d, w + big * 2) - big * 2) / block) * block; val top = floor(y / block) * block
            pen.reset(); pen.isFilterBitmap = false
            c.save(); c.translate(left + big / 2, top + big / 2); if (s.tipped > 0.5f) c.rotate(180f); c.scale(one, one)
            pen.colorFilter = android.graphics.PorterDuffColorFilter(Color.rgb(12, 12, 34), android.graphics.PorterDuff.Mode.SRC_IN); pen.alpha = (90 * a).toInt(); c.drawBitmap(m.blocks, -Motif.BLOCKS / 2f + 0.5f, -Motif.BLOCKS / 2f + 0.5f, pen)
            pen.colorFilter = android.graphics.PorterDuffColorFilter(s.tint, android.graphics.PorterDuff.Mode.SRC_IN); pen.alpha = ((if (k % 3 == 0) 120 else 84) * a).toInt(); c.drawBitmap(m.blocks, -Motif.BLOCKS / 2f, -Motif.BLOCKS / 2f, pen)
            c.restore()
        }
    }

    /** The pond, which goes down as it's fished out. */
    private fun water(c: Canvas, s: Scene, w: Float, h: Float, d: Float, time: Float) {
        val y = h * s.level
        val step = if (style.look == Look.PIXEL) 12 * d else 8 * d
        for (k in 0..1) {
            wave.rewind(); wave.moveTo(-step, h + 9 * d)
            var x = -step; var last = 0f
            while (x <= w + step) {
                val up = y + k * 13 * d + sin(x / (34 * d) + time * (0.9f - k * 1.6f) + k * 2) * 5 * d
                if (style.look == Look.PIXEL) { val at = floor(up / (6 * d)) * 6 * d; if (x > 0) wave.lineTo(x, last); wave.lineTo(x, at); last = at } else wave.lineTo(x, up)
                x += step
            }
            wave.lineTo(w + step, h + 9 * d); wave.close()
            pen.reset(); pen.isAntiAlias = style.look != Look.PIXEL
            pen.color = fade(s.tint, if (style.pale) 0.09f else if (style.look == Look.NEON) 0.07f else 0.17f); c.drawPath(wave, pen)
            pen.style = Paint.Style.STROKE; pen.strokeWidth = (if (style.look == Look.PIXEL) 6 else 2) * d; pen.color = fade(if (style.pale) s.tint else blend(s.tint, Color.WHITE, 0.4f), 0.5f - k * 0.25f); c.drawPath(wave, pen)
        }
    }

    companion object {
        /** How long a scribble stays as it is. */
        const val BOIL = 0.38f
        private const val SIGNS = 12
        private const val FAR = 2.1f
    }
}
