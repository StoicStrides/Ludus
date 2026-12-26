package app.ludus

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.RenderNode
import android.graphics.Shader
import android.util.LruCache
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.min

// At 120 Hz there are 8 milliseconds for everything on the table. Whatever looks the same as it did a moment ago is kept
// here instead of being drawn again.

/** A drawing that the graphics chip keeps, and that's only done again when it changes or its time comes round. */
class Kept {
    private val node = RenderNode("kept")
    private var key: Any? = null
    private var at = 0f

    /** Whether [draw] would do it again. */
    fun due(now: Float, pace: Float, key: Any?) = !node.hasDisplayList() || key != this.key || abs(now - at) >= pace

    /**
     * Shows [what], which has to stay inside [box] or be cut off. It's done again if [key] isn't the same as last time, or if
     * it's [pace] seconds old. [now] is in seconds too.
     */
    fun draw(c: Canvas, box: RectF, now: Float, pace: Float, key: Any?, alpha: Float = 1f, what: (Canvas) -> Unit) {
        // Only a real screen can keep one. Pictures made by the tests are drawn there and then.
        if (!c.isHardwareAccelerated) {
            if (alpha < 1f) c.saveLayerAlpha(box, (255 * alpha).toInt())
            what(c)
            if (alpha < 1f) c.restore()
            return
        }
        if (due(now, pace, key)) {
            val l = box.left.toInt() - 1; val t = box.top.toInt() - 1; val r = box.right.toInt() + 1; val b = box.bottom.toInt() + 1
            node.setPosition(l, t, r, b)
            node.setUseCompositingLayer(true, null)
            val on = node.beginRecording(r - l, b - t)
            try { on.translate(-l.toFloat(), -t.toFloat()); what(on) } finally { node.endRecording() }
            this.key = key
            at = now
        }
        node.alpha = alpha
        c.drawRenderNode(node)
    }

    companion object {
        /** For things that only change when something happens to them. */
        const val NEVER = Float.MAX_VALUE
    }
}

/** How a round light fades: how strong it is at each distance from the middle, where 1 is the edge. */
enum class Halo(val stops: FloatArray, val strong: FloatArray) {
    TURN(floatArrayOf(0.5f, 1f), floatArrayOf(1f, 0f)),
    JUDGE(floatArrayOf(0.3f, 1f), floatArrayOf(1f, 0f)),
    PILE(floatArrayOf(0f, 0.55f, 1f), floatArrayOf(0.85f, 0.35f, 0f)),
    PUFF(floatArrayOf(0f, 1f), floatArrayOf(1f, 0f)),
}

/** Round lights and puffs of smoke. One of each colour is made, and it's stretched to whatever size is wanted. */
class Halos {
    private val made = HashMap<Pair<Halo, Int>, Shader>()
    private val pen = Paint(Paint.ANTI_ALIAS_FLAG)

    fun draw(c: Canvas, halo: Halo, x: Float, y: Float, r: Float, color: Int, alpha: Float = 1f) {
        val solid = color or Color.BLACK
        pen.shader = made.getOrPut(halo to solid) { RadialGradient(0f, 0f, SIZE, IntArray(halo.stops.size) { fade(solid, halo.strong[it]) }, halo.stops, Shader.TileMode.CLAMP) }
        pen.alpha = (Color.alpha(color) * alpha.coerceIn(0f, 1f)).toInt()
        c.save(); c.translate(x, y); c.scale(r / SIZE, r / SIZE)
        c.drawCircle(0f, 0f, SIZE, pen)
        c.restore()
    }

    private companion object { const val SIZE = 100f }
}

/**
 * Pictures of emotes. Letters that turn and grow have to be worked out again at every size and angle, but a picture of them
 * can be turned and stretched for nothing.
 */
class Stamps(private val fx: Effects, private val style: Style, private val d: Float) {
    /** [size] is how big the lettering is in the picture, and [wide] is how much of its width is lettering. */
    private class Stamp(val picture: Bitmap, val size: Float, val wide: Float)

    private val made = object : LruCache<String, Stamp>(24 shl 20) { override fun sizeOf(key: String, value: Stamp) = value.picture.allocationByteCount }
    private val pen = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val box = RectF()

    /** Puts [text] in the middle of wherever the canvas has been moved to. Words are lettered in the theme's own style, and get no wider than [most]. */
    fun draw(c: Canvas, text: String, word: Boolean, size: Float, alpha: Float, most: Float = Float.MAX_VALUE) {
        val key = if (word) "w$text" else "e$text"
        val s = made[key] ?: make(text, word).also { made.put(key, it) }
        val k = min(size / s.size, most / s.wide)
        val x = s.picture.width * k / 2; val y = s.picture.height * k / 2
        box.set(-x, -y, x, y)
        pen.alpha = (255 * alpha.coerceIn(0f, 1f)).toInt()
        c.drawBitmap(s.picture, null, box, pen)
    }

    private fun make(text: String, word: Boolean): Stamp {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        if (word) style.display.on(p)
        val swell = if (word) style.swell else 1f
        var size = (if (word) 46 else 72) * d
        p.textSize = size * swell
        var wide = p.measureText(text).coerceAtLeast(1f)
        // No wider than the screens it could be on.
        if (wide > 380 * d) { size *= 380 * d / wide; p.textSize = size * swell; wide = 380 * d }
        val edge = size * if (!word) 0.1f else if (style.look == Look.NEON) 0.8f else 0.3f
        val b = Bitmap.createBitmap(ceil(wide + edge * 2).toInt(), ceil(p.descent() - p.ascent() + edge * 2).toInt(), Bitmap.Config.ARGB_8888)
        val c = Canvas(b)
        if (word) fx.letters(c, text, b.width / 2f, b.height / 2f, size, style.good)
        else { p.textAlign = Paint.Align.CENTER; c.drawText(text, b.width / 2f, b.height / 2f - (p.ascent() + p.descent()) / 2, p) }
        b.setHasMipMap(true)
        b.prepareToDraw()
        return Stamp(b, size, wide)
    }
}
