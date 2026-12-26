package app.ludus

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import app.ludus.core.Guise
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Who you can be at the table. The order matters, because phones send each other the number. */
enum class Who(val title: String) {
    BLOB("Blob"), CAT("Cat"), BEAR("Bear"), BUNNY("Bunny"), FROG("Frog"), CHICK("Chick"), DEVIL("Devil"), ANGEL("Angel"),
    ALIEN("Alien"), GHOST("Ghost"), PIRATE("Pirate"), PUNK("Punk"), SANTA("Santa"), ROYAL("Royal"), UNICORN("Unicorn"), WIZARD("Wizard"),
    ROBOT("Computer"),
}

/** Draws the people round the table, and any other face. It's only used from the main thread. */
object Folk {
    private val pen = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()

    /** Whether they've got something that never stops moving, like wings. */
    fun fidgets(guise: Guise) = when (Who.entries.getOrNull(guise.who)) { Who.BUNNY, Who.ANGEL, Who.ALIEN, Who.GHOST, Who.ROBOT -> true; else -> false }

    private fun shape(what: Path.() -> Unit): Path = path.apply { reset(); what() }

    /**
     * [guise] in the middle of the canvas, [r] pixels from the middle to the edge, not counting ears and hats. ([gx], [gy]) is
     * which way they're looking. [wig] is for whoever's the judge.
     */
    fun draw(
        c: Canvas, style: Style, guise: Guise, r: Float, mood: Mood = Mood.HAPPY, blink: Boolean = false, gx: Float = 0f, gy: Float = 0.6f,
        time: Float = 0f, alpha: Float = 1f, wig: Boolean = false,
    ) {
        val who = Who.entries.getOrElse(guise.who) { Who.BLOB }
        val color = style.seats[guise.colour.mod(style.seats.size)]
        val neon = style.look == Look.NEON
        val edge = if (neon) color else style.line
        val dark = blend(color, Color.BLACK, 0.3f); val light = blend(color, Color.WHITE, 0.5f)
        val ink = if (neon) color else CardArt.INK
        c.save()
        if (alpha < 1f) c.saveLayerAlpha(-r * 2.4f, -r * 2.6f, r * 2.4f, r * 2f, (255 * alpha).toInt())
        c.scale(r, r)
        pen.reset(); pen.isAntiAlias = true; pen.strokeJoin = Paint.Join.ROUND; pen.strokeCap = Paint.Cap.ROUND

        fun part(p: Path, fill: Int, line: Float = 0.09f) {
            pen.style = Paint.Style.FILL; pen.color = if (neon) blend(fill, Color.BLACK, 0.72f) else fill; c.drawPath(p, pen)
            if (line > 0) { pen.style = Paint.Style.STROKE; pen.strokeWidth = line; pen.color = if (neon) fill else edge; c.drawPath(p, pen) }
        }
        fun oval(x: Float, y: Float, w: Float, h: Float) = shape { addOval(x - w, y - h, x + w, y + h, Path.Direction.CW) }
        fun tri(ax: Float, ay: Float, bx: Float, by: Float, cx: Float, cy: Float) = shape { moveTo(ax, ay); lineTo(bx, by); lineTo(cx, cy); close() }
        fun both(what: (Float) -> Unit) { what(-1f); what(1f) }
        val hat = !wig

        // Whatever's behind the head.
        when (who) {
            Who.CAT -> both { s -> part(tri(s * 0.94f, -0.3f, s * 0.86f, -1.3f, s * 0.2f, -0.86f), color); part(tri(s * 0.8f, -0.55f, s * 0.77f, -1.05f, s * 0.42f, -0.8f), light, 0f) }
            Who.BEAR -> both { s -> part(oval(s * 0.72f, -0.78f, 0.36f, 0.36f), color); part(oval(s * 0.72f, -0.78f, 0.18f, 0.18f), light, 0f) }
            Who.BUNNY -> both { s ->
                c.save(); c.rotate(s * (9f + 4f * sin(time * 2.1f + s)), s * 0.35f, -0.8f)
                part(oval(s * 0.38f, -1.42f, 0.25f, 0.68f), color); part(oval(s * 0.38f, -1.38f, 0.11f, 0.46f), Color.parseColor("#FFB6C8"), 0f); c.restore()
            }
            Who.DEVIL -> both { s -> part(shape { moveTo(s * 0.35f, -0.85f); cubicTo(s * 0.5f, -1.2f, s * 0.75f, -1.25f, s * 0.95f, -1.45f); cubicTo(s * 1.02f, -1.05f, s * 0.95f, -0.75f, s * 0.75f, -0.55f); close() }, blend(color, Color.parseColor("#4A0A12"), 0.6f)) }
            Who.ANGEL -> both { s -> val flap = 0.08f * sin(time * 5); part(shape { moveTo(s * 0.8f, 0.2f); cubicTo(s * 1.3f, -0.7f - flap, s * 1.9f, -0.7f - flap, s * 1.8f, -0.1f); cubicTo(s * 1.75f, 0.3f, s * 1.3f, 0.6f, s * 0.8f, 0.55f); close() }, Color.WHITE, 0.07f) }
            Who.ALIEN -> both { s ->
                pen.style = Paint.Style.STROKE; pen.strokeWidth = 0.1f; pen.color = if (neon) color else dark
                val x = s * (0.62f + 0.06f * sin(time * 3 + s)); c.drawLine(s * 0.35f, -0.8f, x, -1.38f, pen); part(oval(x, -1.45f, 0.16f, 0.16f), light)
            }
            Who.UNICORN -> both { s -> part(tri(s * 0.9f, -0.4f, s * 0.8f, -1.12f, s * 0.35f, -0.85f), color) }
            Who.PUNK -> if (hat) for (k in -2..2) part(tri(k * 0.24f - 0.2f, -0.8f, k * 0.36f, -1.6f + kotlin.math.abs(k) * 0.16f, k * 0.24f + 0.2f, -0.8f), if (guise.colour == 7) Color.parseColor("#35E0C0") else Color.parseColor("#FF3BA7"), 0.07f)
            Who.ROBOT -> { pen.style = Paint.Style.STROKE; pen.strokeWidth = 0.1f; pen.color = if (neon) color else dark; c.drawLine(0f, -0.9f, 0f, -1.32f, pen); part(oval(0f, -1.4f, 0.15f, 0.15f), if (time % 1.4f < 0.7f) light else color) }
            else -> {}
        }

        // The head.
        val head = shape {
            when (who) {
                Who.GHOST -> {
                    moveTo(-1f, 0.95f); lineTo(-1f, -0.05f); cubicTo(-1f, -1.35f, 1f, -1.35f, 1f, -0.05f); lineTo(1f, 0.95f)
                    val w = 0.09f * sin(time * 4)
                    quadTo(0.83f, 0.6f + w, 0.67f, 0.9f); quadTo(0.5f, 1.2f - w, 0.33f, 0.9f); quadTo(0.17f, 0.6f + w, 0f, 0.9f); quadTo(-0.17f, 1.2f - w, -0.33f, 0.9f); quadTo(-0.5f, 0.6f + w, -0.67f, 0.9f); quadTo(-0.83f, 1.2f - w, -1f, 0.95f); close()
                }
                Who.ALIEN -> { moveTo(0f, 1.05f); cubicTo(-0.7f, 1f, -1.12f, 0.1f, -1.05f, -0.35f); cubicTo(-0.95f, -1.15f, 0.95f, -1.15f, 1.05f, -0.35f); cubicTo(1.12f, 0.1f, 0.7f, 1f, 0f, 1.05f); close() }
                Who.ROBOT -> addRoundRect(-0.95f, -0.9f, 0.95f, 0.92f, 0.32f, 0.32f, Path.Direction.CW)
                else -> addCircle(0f, 0f, 1f, Path.Direction.CW)
            }
        }
        part(head, if (who == Who.GHOST) blend(color, Color.WHITE, 0.45f) else color)
        // A frog would have to wear it further back, or it couldn't see out.
        if (who == Who.FROG && wig) wig(c)
        if (who == Who.FROG) both { s -> part(oval(s * 0.5f, -0.78f, 0.4f, 0.4f), color); pen.style = Paint.Style.FILL; pen.color = if (neon) blend(color, Color.BLACK, 0.72f) else color; c.drawRect(s * 0.5f - 0.3f, -0.72f, s * 0.5f + 0.3f, -0.42f, pen) }

        // The face, which is what everybody watches.
        if (who == Who.BEAR) part(oval(0f, 0.38f, 0.5f, 0.38f), light, 0f)
        if (who == Who.SANTA) part(shape { moveTo(-0.95f, 0.1f); cubicTo(-0.9f, 1.3f, 0.9f, 1.3f, 0.95f, 0.1f); cubicTo(0.6f, 0.3f, 0.3f, 0.12f, 0f, 0.12f); cubicTo(-0.3f, 0.12f, -0.6f, 0.3f, -0.95f, 0.1f); close() }, Color.WHITE, 0.05f)
        val y = when (who) { Who.FROG -> -0.78f; Who.ALIEN -> -0.12f; else -> -0.16f }
        val gap = if (who == Who.FROG) 0.5f else if (who == Who.ALIEN) 0.42f else 0.36f
        val size = if (who == Who.ALIEN) 0.31f else 0.25f
        val mouth = when (who) { Who.FROG -> 0.3f; Who.BEAR -> 0.5f; Who.CHICK -> 9f; else -> y + size * 1.75f }
        face(c, 0f, y, gap, size, mood, blink, gx, gy, if (who == Who.SANTA && !neon) CardArt.INK else ink, mouth)
        when (who) {
            Who.CAT -> { pen.style = Paint.Style.FILL; pen.color = Color.parseColor("#FF8FA8"); c.drawPath(shape { moveTo(-0.1f, 0.1f); lineTo(0.1f, 0.1f); lineTo(0f, 0.21f); close() }, pen); pen.style = Paint.Style.STROKE; pen.strokeWidth = 0.05f; pen.color = ink; both { s -> for (k in -1..1) c.drawLine(s * 0.5f, 0.24f + k * 0.08f, s * 1.18f, 0.2f + k * 0.2f, pen) } }
            Who.BEAR -> { pen.style = Paint.Style.FILL; pen.color = ink; c.drawOval(-0.15f, 0.08f, 0.15f, 0.28f, pen) }
            Who.BUNNY -> { pen.style = Paint.Style.FILL; pen.color = Color.WHITE; c.drawRect(-0.13f, 0.46f, -0.01f, 0.68f, pen); c.drawRect(0.01f, 0.46f, 0.13f, 0.68f, pen); pen.color = Color.parseColor("#FF8FA8"); c.drawOval(-0.09f, 0.1f, 0.09f, 0.22f, pen) }
            Who.CHICK -> {
                val open = if (mood == Mood.HAPPY || mood == Mood.SCARED || mood == Mood.SILLY) 0.16f else 0.04f
                part(shape { moveTo(-0.26f, 0.2f); lineTo(0.26f, 0.2f); lineTo(0f, 0.52f + open); close() }, Color.parseColor("#E8761A"), 0.05f); part(shape { moveTo(-0.28f, 0.22f); lineTo(0f, 0.02f); lineTo(0.28f, 0.22f); lineTo(0f, 0.36f); close() }, Color.parseColor("#FF9A2E"), 0.05f)
                if (hat) both { s -> part(oval(s * 0.14f, -1.12f, 0.11f, 0.22f), color, 0.07f) }
            }
            Who.UNICORN -> {
                for ((k, x) in listOf(-0.62f, -0.36f, -0.08f).withIndex()) part(oval(x, -0.86f + k * -0.06f, 0.24f, 0.24f), Color.parseColor(listOf("#C77DFF", "#FF8FCB", "#7CC8FF")[k]), 0.05f)
                part(tri(-0.16f, -0.85f, 0.08f, -1.75f, 0.24f, -0.85f), Color.parseColor("#FFD75E"), 0.06f); pen.style = Paint.Style.STROKE; pen.strokeWidth = 0.05f; pen.color = Color.parseColor("#C98A1A"); for (k in 0..2) c.drawLine(-0.1f + k * 0.055f, -1f - k * 0.22f, 0.2f - k * 0.045f, -1.08f - k * 0.22f, pen)
            }
            Who.PIRATE -> {
                pen.style = Paint.Style.FILL; pen.color = Color.parseColor("#17141C"); c.drawOval(0.1f, -0.42f, 0.64f, 0.12f, pen); pen.style = Paint.Style.STROKE; pen.strokeWidth = 0.08f; c.drawLine(-0.75f, -0.62f, 0.95f, -0.12f, pen)
                if (hat) { part(shape { moveTo(-1.15f, -0.55f); cubicTo(-0.9f, -1.35f, -0.35f, -1.5f, 0f, -1.32f); cubicTo(0.35f, -1.5f, 0.9f, -1.35f, 1.15f, -0.55f); cubicTo(0.5f, -0.86f, -0.5f, -0.86f, -1.15f, -0.55f); close() }, Color.parseColor("#17141C"), 0.06f); pen.style = Paint.Style.FILL; pen.color = Color.WHITE; c.drawCircle(0f, -1.1f, 0.15f, pen); c.drawRect(-0.08f, -1.02f, 0.08f, -0.9f, pen) }
            }
            Who.SANTA -> if (hat) { part(shape { moveTo(-0.95f, -0.5f); cubicTo(-0.7f, -1.5f, 0.3f, -1.75f, 1.05f, -1.15f); cubicTo(0.75f, -1.1f, 0.75f, -0.8f, 0.92f, -0.5f); close() }, Color.parseColor("#D2202F"), 0.05f); part(shape { addRoundRect(-1.08f, -0.68f, 1.08f, -0.38f, 0.15f, 0.15f, Path.Direction.CW) }, Color.WHITE, 0.05f); part(oval(1.1f, -1.1f, 0.2f, 0.2f), Color.WHITE, 0.05f) }
            Who.ROYAL -> if (hat) { part(shape { moveTo(-0.72f, -0.62f); lineTo(-0.84f, -1.4f); lineTo(-0.4f, -1.06f); lineTo(0f, -1.55f); lineTo(0.4f, -1.06f); lineTo(0.84f, -1.4f); lineTo(0.72f, -0.62f); close() }, Color.parseColor("#FFC93C"), 0.07f); part(oval(0f, -0.88f, 0.11f, 0.11f), Color.parseColor("#E0304A"), 0f) }
            Who.WIZARD -> if (hat) {
                val cloth = if (guise.colour == 6) Color.parseColor("#1D7A6A") else Color.parseColor("#5B34B5")
                part(shape { moveTo(-0.72f, -0.72f); lineTo(0.2f, -2f); lineTo(0.72f, -0.72f); close() }, cloth, 0.06f); part(shape { addOval(-1.25f, -0.88f, 1.25f, -0.5f, Path.Direction.CW) }, cloth, 0.06f)
                pen.style = Paint.Style.FILL; pen.color = Color.parseColor("#FFD75E"); for ((x, sy, z) in listOf(Triple(-0.05f, -1.1f, 0.34f), Triple(0.24f, -1.45f, 0.22f))) { c.save(); c.translate(x, sy); c.scale(z, z); c.drawPath(Shapes.star, pen); c.restore() }
            }
            Who.ANGEL -> if (hat) { pen.style = Paint.Style.STROKE; pen.strokeWidth = 0.13f; pen.color = Color.parseColor("#FFD75E"); val b = 0.05f * sin(time * 2.4f); c.drawOval(-0.55f, -1.5f + b, 0.55f, -1.18f + b, pen) }
            else -> {}
        }
        if (wig && who != Who.FROG) wig(c)
        if (alpha < 1f) c.restore()
        c.restore()
    }

    /** Full judicial horsehair. */
    private fun wig(c: Canvas) {
        fun curl(x: Float, y: Float, r: Float) {
            pen.style = Paint.Style.FILL; pen.color = Color.parseColor("#F6F2E4"); c.drawCircle(x, y, r, pen)
            pen.style = Paint.Style.STROKE; pen.strokeWidth = 0.05f; pen.color = Color.parseColor("#A79F88"); c.drawCircle(x, y, r, pen); c.drawArc(x - r * 0.5f, y - r * 0.5f, x + r * 0.5f, y + r * 0.5f, 30f, 250f, false, pen)
        }
        for (s in listOf(-1f, 1f)) for (k in 3 downTo 0) curl(s * (1.02f + 0.03f * k), -0.15f + k * 0.36f, 0.23f)
        for (k in 0..6) { val a = PI.toFloat() * (1.02f + k * 0.96f / 6); curl(cos(a) * 1.02f, sin(a) * 1.02f - 0.05f, 0.26f) }
        for (k in 0..4) { val a = PI.toFloat() * (1.14f + k * 0.72f / 4); curl(cos(a) * 0.76f, sin(a) * 0.86f + 0.02f, 0.2f) }
    }

    /** Two eyes and a mouth. ([gx], [gy]) is which way they're looking, and [my] is where the mouth goes. */
    fun face(c: Canvas, x: Float, y: Float, gap: Float, r: Float, mood: Mood, blink: Boolean, gx: Float, gy: Float, ink: Int, my: Float = y + r * 1.75f) {
        pen.reset(); pen.isAntiAlias = true; pen.strokeCap = Paint.Cap.ROUND
        val wide = if (mood == Mood.SCARED) 1.22f else 1f
        for (side in listOf(-1f, 1f)) {
            val ex = x + side * gap
            if (blink || mood == Mood.SLEEPY) {
                pen.style = Paint.Style.STROKE; pen.strokeWidth = r * 0.34f; pen.color = ink
                c.drawArc(ex - r * 0.8f, y - r * 0.6f, ex + r * 0.8f, y + r * 0.6f, 15f, 150f, false, pen)
                continue
            }
            pen.style = Paint.Style.FILL; pen.color = Color.WHITE; c.drawCircle(ex, y, r * wide, pen)
            pen.style = Paint.Style.STROKE; pen.strokeWidth = r * 0.16f; pen.color = ink; c.drawCircle(ex, y, r * wide, pen)
            pen.style = Paint.Style.FILL
            val silly = if (mood == Mood.SILLY) side else 0f
            c.drawCircle(ex + (gx * 0.36f - silly * 0.25f) * r, y + (gy * 0.36f + silly * 0.2f) * r, r * if (mood == Mood.SCARED) 0.34f else 0.52f, pen)
            pen.color = Color.WHITE; c.drawCircle(ex + (gx * 0.36f - silly * 0.25f - 0.17f) * r, y + (gy * 0.36f + silly * 0.2f - 0.19f) * r, r * 0.15f, pen)
            pen.color = ink; pen.style = Paint.Style.STROKE; pen.strokeWidth = r * 0.3f
            if (mood == Mood.CROSS) c.drawLine(ex - side * r * 0.9f, y - r * 0.75f, ex + side * r * 0.9f, y - r * 1.35f, pen)
            if (mood == Mood.SMUG && side > 0) c.drawLine(ex - r * 0.8f, y - r * 1.5f, ex + r * 0.9f, y - r * 1.7f, pen)
        }
        // Somebody with a beak hasn't got a mouth.
        if (my > y + gap * 20) return
        pen.style = Paint.Style.STROKE; pen.strokeWidth = r * 0.3f; pen.color = ink
        when (mood) {
            Mood.HAPPY -> { pen.style = Paint.Style.FILL; c.drawArc(x - r * 0.95f, my - r * 0.9f, x + r * 0.95f, my + r * 0.9f, 0f, 180f, true, pen); pen.color = Color.parseColor("#FF6B81"); c.drawArc(x - r * 0.5f, my + r * 0.25f, x + r * 0.5f, my + r * 0.95f, 0f, 180f, true, pen) }
            Mood.CALM -> c.drawArc(x - r * 0.6f, my - r * 0.5f, x + r * 0.6f, my + r * 0.35f, 20f, 140f, false, pen)
            Mood.SMUG -> c.drawArc(x - r * 0.4f, my - r * 0.6f, x + r * 1.1f, my + r * 0.4f, 25f, 120f, false, pen)
            Mood.CROSS -> c.drawArc(x - r * 0.7f, my, x + r * 0.7f, my + r * 0.9f, 200f, 140f, false, pen)
            Mood.SCARED -> { pen.style = Paint.Style.FILL; c.drawOval(x - r * 0.42f, my - r * 0.35f, x + r * 0.42f, my + r * 0.75f, pen) }
            Mood.SLEEPY -> c.drawLine(x - r * 0.35f, my, x + r * 0.35f, my, pen)
            Mood.SILLY -> { c.drawArc(x - r * 0.7f, my - r * 0.6f, x + r * 0.7f, my + r * 0.4f, 10f, 160f, false, pen); pen.style = Paint.Style.FILL; pen.color = Color.parseColor("#FF6B81"); c.drawOval(x + r * 0.05f, my + r * 0.1f, x + r * 0.6f, my + r * 0.95f, pen) }
        }
    }
}
