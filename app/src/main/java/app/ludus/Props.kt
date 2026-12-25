package app.ludus

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import app.ludus.core.Cheers

/** Things on the table that aren't cards. Each is drawn around the middle of a box that's one unit tall. */
object Props {
    private val pen = Paint(Paint.ANTI_ALIAS_FLAG)

    private val spoon = Path().apply {
        moveTo(0f, 0.06f)
        cubicTo(-0.05f, 0.02f, -0.16f, -0.06f, -0.16f, -0.25f); cubicTo(-0.16f, -0.42f, -0.08f, -0.5f, 0f, -0.5f)
        cubicTo(0.08f, -0.5f, 0.16f, -0.42f, 0.16f, -0.25f); cubicTo(0.16f, -0.06f, 0.05f, 0.02f, 0f, 0.06f); close()
        op(Path().apply { moveTo(-0.022f, -0.02f); lineTo(0.022f, -0.02f); lineTo(0.05f, 0.44f); cubicTo(0.05f, 0.52f, -0.05f, 0.52f, -0.05f, 0.44f); close() }, Path.Op.UNION)
    }
    private val bowl = Path().apply { addOval(-0.11f, -0.44f, 0.11f, -0.08f, Path.Direction.CW) }

    fun spoon(c: Canvas, style: Style, x: Float, y: Float, tall: Float, turn: Float, alpha: Float = 1f) {
        c.save(); c.translate(x, y); c.rotate(turn); c.scale(tall, tall)
        pen.reset(); pen.isAntiAlias = true; pen.strokeJoin = Paint.Join.ROUND
        val a = (255 * alpha).toInt()
        c.save(); c.translate(0.03f, 0.04f); pen.color = fade(Color.BLACK, 0.3f * alpha); c.drawPath(spoon, pen); c.restore()
        when (style.look) {
            Look.NEON -> {
                pen.color = fade(Color.parseColor("#0B0716"), alpha); c.drawPath(spoon, pen)
                pen.style = Paint.Style.STROKE; pen.strokeWidth = 0.05f; pen.color = fade(style.suits[3], 0.4f * alpha); c.drawPath(spoon, pen); pen.strokeWidth = 0.02f; pen.color = fade(blend(style.suits[3], Color.WHITE, 0.6f), alpha); c.drawPath(spoon, pen); c.drawPath(bowl, pen)
            }
            else -> {
                val metal = when (style.look) { Look.CASINO, Look.PUB -> "#F6DC9A" to "#A87820"; Look.FESTIVE -> "#E0A878" to "#8A4F2A"; Look.LIVELY -> "#FF9FC4" to "#E8558F"; Look.DOODLE -> "#FFFFFF" to "#E3E8F2"; else -> "#F4F6FA" to "#9AA3B2" }
                val light = Color.parseColor(metal.first); val dark = Color.parseColor(metal.second)
                pen.shader = LinearGradient(-0.16f, -0.3f, 0.16f, 0.2f, light, dark, Shader.TileMode.CLAMP); pen.alpha = a; c.drawPath(spoon, pen)
                pen.shader = LinearGradient(-0.1f, -0.4f, 0.1f, -0.1f, dark, light, Shader.TileMode.CLAMP); pen.alpha = a; c.drawPath(bowl, pen); pen.shader = null
                pen.style = Paint.Style.STROKE; pen.strokeWidth = if (style.look == Look.LIVELY || style.look == Look.PIXEL) 0.035f else 0.018f; pen.color = fade(if (style.look == Look.DOODLE || style.look == Look.LIVELY) style.line else blend(dark, Color.BLACK, 0.5f), alpha); c.drawPath(spoon, pen)
            }
        }
        c.restore()
    }

    /** A judge's hammer, with the middle of its head at ([x], [y]), and its handle running off to the right. */
    fun gavel(c: Canvas, x: Float, y: Float, tall: Float, turn: Float, alpha: Float) {
        c.save(); c.translate(x, y); c.rotate(turn, tall * 1.1f, 0f); c.scale(tall, tall)
        pen.reset(); pen.isAntiAlias = true
        fun part(l: Float, t: Float, r: Float, b: Float, round: Float, from: String, to: String) {
            pen.style = Paint.Style.FILL; pen.shader = LinearGradient(l, t, r, t, intArrayOf(Color.parseColor(to), Color.parseColor(from), Color.parseColor(to)), null, Shader.TileMode.CLAMP); pen.alpha = (255 * alpha).toInt()
            c.drawRoundRect(l, t, r, b, round, round, pen); pen.shader = null
            pen.style = Paint.Style.STROKE; pen.strokeWidth = 0.025f; pen.color = fade(Color.parseColor("#2A1206"), alpha); c.drawRoundRect(l, t, r, b, round, round, pen)
        }
        part(0.1f, -0.07f, 1.35f, 0.07f, 0.06f, "#A8622E", "#7A3F18")
        part(-0.24f, -0.42f, 0.24f, 0.42f, 0.05f, "#C67A3C", "#7A3F18")
        part(-0.29f, -0.5f, 0.29f, -0.36f, 0.05f, "#FFE08A", "#B9831E"); part(-0.29f, 0.36f, 0.29f, 0.5f, 0.05f, "#FFE08A", "#B9831E")
        c.restore()
    }
}

/** A way of making a scene. [what] is an emoji, or something to shout. */
class Emote(val what: String, val says: String, val noise: Feel.Noise? = null) {
    val word: Boolean get() = what[0].isLetter()
}

/** In the order of [Cheers], and then the ones that are shouted. */
val EMOTES = listOf(
    Emote("😂", "laugh", Feel.Noise.HAHA), Emote("💀", "skull", Feel.Noise.BONE), Emote("🖕", "middle finger", Feel.Noise.NOPE), Emote("🤡", "clown", Feel.Noise.HONK),
    Emote("💩", "poo", Feel.Noise.SPLAT), Emote("🍆", "aubergine", Feel.Noise.BOING), Emote("🍑", "peach", Feel.Noise.BOING), Emote("🤮", "being sick", Feel.Noise.SPLASH),
    Emote("😭", "crying", Feel.Noise.SOB), Emote("🔥", "fire", Feel.Noise.WHOOSH), Emote("👏", "clap", Feel.Noise.CLAP), Emote("🐔", "chicken", Feel.Noise.CLUCK),
    Emote("💨", "fart", Feel.Noise.FART), Emote("📢", "air horn", Feel.Noise.HORN), Emote("🎺", "sad trombone", Feel.Noise.WOMP), Emote("😴", "snore", Feel.Noise.SNORE),
    Emote("❤️", "heart", Feel.Noise.KISS), Emote("😎", "sunglasses", Feel.Noise.DING),
    Emote("Bollocks!", "shout bollocks", Feel.Noise.SHOUT), Emote("Hurry up!", "shout hurry up", Feel.Noise.SHOUT), Emote("Skill issue", "shout skill issue", Feel.Noise.SHOUT), Emote("Get in!", "shout get in", Feel.Noise.SHOUT),
)
