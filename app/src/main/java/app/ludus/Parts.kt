package app.ludus

import android.animation.ValueAnimator
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.animation.core.withInfiniteAnimationFrameNanos

fun Int.c() = Color(this)

@Composable
fun Dressed(look: Look, content: @Composable () -> Unit) {
    val context = LocalContext.current
    val s = remember(look) { Style.of(look, Shelf(context)) }
    val colors = darkColorScheme(
        primary = s.accent.c(), onPrimary = s.onAccent.c(), surface = s.panel.c(), onSurface = s.onPanel.c(), onSurfaceVariant = s.onPanel.c(),
        background = s.table.c(), onBackground = s.chalk.c(), surfaceContainerHigh = s.panel.c(), surfaceContainerHighest = s.panel.c(), error = s.bad.c(),
        outline = s.onPanel.c().copy(alpha = 0.5f),
    )
    CompositionLocalProvider(LocalStyle provides s) { MaterialTheme(colors, content = content) }
}

/** Android's "Remove animations" switch. */
val stillness: Boolean get() = !ValueAnimator.areAnimatorsEnabled()

@Composable
fun Title(text: String, size: TextUnit, modifier: Modifier = Modifier, color: Color = LocalStyle.current.chalk.c(), align: TextAlign = TextAlign.Start) {
    val s = LocalStyle.current
    Text(text, modifier, style = TextStyle(color, size * s.swell, FontWeight.Bold, fontFamily = s.displayFont, textAlign = align, lineHeight = size * 1.12f))
}

@Composable
fun Say(text: String, modifier: Modifier = Modifier, size: TextUnit = 16.sp, color: Color = LocalStyle.current.chalk.c(), align: TextAlign = TextAlign.Start, bold: Boolean = false) {
    Text(text, modifier, style = TextStyle(color, size, if (bold) FontWeight.Bold else FontWeight.Normal, fontFamily = LocalStyle.current.bodyFont, textAlign = align, lineHeight = size * 1.35f))
}

enum class Kind { MAIN, QUIET, HOT }

/** What a button is made of: card, plastic, glass tubing or brass. */
private fun DrawScope.plate(s: Style, kind: Kind, sunk: Float) {
    val r = when (s.look) { Look.CLASSIC -> 9.dp; Look.LIVELY -> 18.dp; Look.NEON -> 12.dp; Look.PUB -> 5.dp; Look.CASINO -> 3.dp; Look.DOODLE -> 12.dp; Look.PIXEL -> 0.dp; Look.FESTIVE -> 14.dp }.toPx()
    val round = CornerRadius(r)
    val fill = when (kind) { Kind.MAIN -> s.accent; Kind.HOT -> if (s.look == Look.NEON) s.accent else s.bad; Kind.QUIET -> s.panel }.c()
    when (s.look) {
        Look.CLASSIC -> {
            drawRoundRect(Color.Black.copy(alpha = 0.35f), Offset(0f, 2.5.dp.toPx() * (1 - sunk)), size, round)
            drawRoundRect(fill, cornerRadius = round)
            drawRoundRect(if (kind == Kind.QUIET) Color.White.copy(alpha = 0.55f) else Color.Black, cornerRadius = round, style = Stroke(1.dp.toPx()))
        }
        Look.LIVELY -> {
            val lip = 5.dp.toPx()
            val ink = CardArt.INK.c()
            drawRoundRect(ink, Offset(0f, 0f), Size(size.width, size.height), round)
            val in2 = 2.5.dp.toPx()
            drawRoundRect(blend(s.let { fillInt(it, kind) }, CardArt.INK, 0.28f).c(), Offset(in2, in2), Size(size.width - in2 * 2, size.height - in2 * 2), CornerRadius(r - in2))
            drawRoundRect(fill, Offset(in2, in2 + lip * sunk * 0.8f), Size(size.width - in2 * 2, size.height - in2 * 2 - lip), CornerRadius(r - in2))
        }
        Look.NEON -> {
            val line = if (kind == Kind.QUIET) s.suits[3].c() else fill
            for (k in 3 downTo 1) drawRoundRect(line.copy(alpha = 0.13f), Offset(-k * 2.dp.toPx(), -k * 2.dp.toPx()), Size(size.width + k * 4.dp.toPx(), size.height + k * 4.dp.toPx()), CornerRadius(r + k * 2.dp.toPx()))
            drawRoundRect(if (kind == Kind.QUIET) s.paper.c().copy(alpha = 0.88f) else blend(fillInt(s, kind), android.graphics.Color.BLACK, 0.35f - 0.35f * sunk).c(), cornerRadius = round)
            drawRoundRect(line, cornerRadius = round, style = Stroke(1.6.dp.toPx()))
        }
        Look.PUB -> {
            drawRoundRect(Color.Black.copy(alpha = 0.5f), Offset(0f, 3.dp.toPx() * (1 - sunk)), size, round)
            drawRoundRect(if (kind == Kind.QUIET) Brush.verticalGradient(listOf(fill, fill)) else Brush.verticalGradient(listOf(blend(fillInt(s, kind), android.graphics.Color.WHITE, 0.3f).c(), fill, blend(fillInt(s, kind), android.graphics.Color.BLACK, 0.18f).c())), cornerRadius = round)
            val i = 3.dp.toPx()
            drawRoundRect((if (kind == Kind.QUIET) s.accent.c() else Color.Black).copy(alpha = 0.55f), Offset(i, i), Size(size.width - 2 * i, size.height - 2 * i), CornerRadius(r * 0.7f), style = Stroke(1.dp.toPx()))
        }
        Look.CASINO -> {
            val f = fillInt(s, kind); val white = android.graphics.Color.WHITE; val black = android.graphics.Color.BLACK
            drawRoundRect(Color.Black.copy(alpha = 0.5f), Offset(0f, 3.dp.toPx() * (1 - sunk)), size, round)
            // The light runs across it as if it were turning over.
            drawRoundRect(if (kind == Kind.QUIET) Brush.verticalGradient(listOf(fill, fill)) else Brush.linearGradient(listOf(blend(f, black, 0.2f).c(), blend(f, white, 0.35f).c(), fill, blend(f, black, 0.25f).c()), Offset.Zero, Offset(size.width, size.height)), cornerRadius = round)
            val line = if (kind == Kind.QUIET) s.accent.c() else Color.Black.copy(alpha = 0.55f)
            for ((i, w) in listOf(0.dp to 1.2.dp, 4.dp to 0.8.dp)) { val o = i.toPx(); drawRoundRect(line, Offset(o, o), Size(size.width - 2 * o, size.height - 2 * o), round, style = Stroke(w.toPx())) }
        }
        Look.DOODLE -> {
            val slip = 3.dp.toPx() * (1 - sunk)
            if (kind == Kind.QUIET) drawRoundRect(fill, cornerRadius = round) else { drawRoundRect(Color.White, cornerRadius = round); drawRoundRect(fill.copy(alpha = 0.9f), Offset(slip, slip), Size(size.width - slip, size.height - slip), round) }
            wobbly(s.line, 1.8f, r)
        }
        Look.PIXEL -> {
            val f = fillInt(s, kind); val u = 3.dp.toPx()
            notched(s.edge.c(), 0f, u)
            notched(fill, u, u)
            // Lit from the top until it's pressed.
            val top = (if (sunk > 0.5f) blend(f, android.graphics.Color.BLACK, 0.3f) else blend(f, android.graphics.Color.WHITE, 0.45f)).c(); val low = (if (sunk > 0.5f) blend(f, android.graphics.Color.WHITE, 0.3f) else blend(f, android.graphics.Color.BLACK, 0.3f)).c()
            drawRect(top, Offset(u * 2, u), Size(size.width - u * 4, u)); drawRect(low, Offset(u * 2, size.height - u * 2), Size(size.width - u * 4, u))
        }
        Look.FESTIVE -> {
            drawRoundRect(Color.Black.copy(alpha = 0.35f), Offset(0f, 3.dp.toPx() * (1 - sunk)), size, round)
            drawRoundRect(fill, cornerRadius = round)
            // Blanket stitch.
            val i = 4.dp.toPx()
            drawRoundRect(Color.White.copy(alpha = if (kind == Kind.QUIET) 0.55f else 0.85f), Offset(i, i), Size(size.width - 2 * i, size.height - 2 * i), CornerRadius(r * 0.7f), style = Stroke(1.6.dp.toPx(), cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 5.dp.toPx()))))
        }
    }
}

/** An outline drawn by hand. */
private fun DrawScope.wobbly(color: Int, thick: Float, r: Float) = drawIntoCanvas {
    val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color; style = android.graphics.Paint.Style.STROKE; strokeWidth = thick.dp.toPx(); strokeCap = android.graphics.Paint.Cap.ROUND
        pathEffect = android.graphics.ComposePathEffect(android.graphics.CornerPathEffect(8.dp.toPx()), android.graphics.DiscretePathEffect(13.dp.toPx(), 1.3.dp.toPx()))
    }
    it.nativeCanvas.drawRoundRect(0f, 0f, size.width, size.height, r, r, p)
}

/** A box with a square bitten out of each corner. */
private fun DrawScope.notched(color: Color, inset: Float, bite: Float) {
    drawRect(color, Offset(inset + bite, inset), Size(size.width - 2 * (inset + bite), size.height - 2 * inset))
    drawRect(color, Offset(inset, inset + bite), Size(size.width - 2 * inset, size.height - 2 * (inset + bite)))
}

private fun fillInt(s: Style, kind: Kind) = when (kind) { Kind.MAIN -> s.accent; Kind.HOT -> if (s.look == Look.NEON) s.accent else s.bad; Kind.QUIET -> s.panel }
private fun textOn(s: Style, kind: Kind) = when (kind) { Kind.MAIN -> s.onAccent; Kind.HOT -> android.graphics.Color.WHITE; Kind.QUIET -> s.onPanel }

/** A button that gives under your thumb. */
@Composable
fun Push(text: String, modifier: Modifier = Modifier, kind: Kind = Kind.MAIN, size: TextUnit = 18.sp, enabled: Boolean = true, tall: Dp = 52.dp, says: String? = null, onClick: () -> Unit) {
    val s = LocalStyle.current
    val source = remember { MutableInteractionSource() }
    val down by source.collectIsPressedAsState()
    val focused by source.collectIsFocusedAsState()
    val sunk by animateFloatAsState(if (down) 1f else 0f, spring(0.4f, 1_600f), label = "sink")
    Box(
        modifier.defaultMinSize(minHeight = tall, minWidth = 64.dp).alpha(if (enabled) 1f else 0.45f)
            .graphicsLayer { val k = 1f - 0.045f * sunk; scaleX = k; scaleY = k }
            .drawBehind { plate(s, kind, sunk); if (focused) drawRoundRect(s.good.c(), Offset(-4.dp.toPx(), -4.dp.toPx()), Size(this.size.width + 8.dp.toPx(), this.size.height + 8.dp.toPx()), CornerRadius(14.dp.toPx()), style = Stroke(2.dp.toPx())) }
            .clickable(source, null, enabled, says, Role.Button) { Feel.tap(); onClick() }
            .padding(horizontal = 18.dp, vertical = 10.dp),
        Alignment.Center,
    ) {
        Title(text, size, Modifier.graphicsLayer { if (s.look == Look.LIVELY) translationY = (-2.5f + 4f * sunk).dp.toPx() }, textOn(s, kind).c(), TextAlign.Center)
    }
}

/** A quiet word that can be pressed. */
@Composable
fun Word(text: String, modifier: Modifier = Modifier, color: Color = LocalStyle.current.chalk.c(), onClick: () -> Unit) = Box(
    modifier.clickable(remember { MutableInteractionSource() }, null, role = Role.Button) { Feel.tap(); onClick() }.defaultMinSize(48.dp, 48.dp).padding(horizontal = 10.dp), Alignment.Center,
) { Say(text, size = 17.sp, color = color, bold = true) }

/** A place for reading and choosing, laid on the table. */
@Composable
fun Panel(modifier: Modifier = Modifier, gap: Dp = 10.dp, content: @Composable ColumnScope.() -> Unit) {
    val s = LocalStyle.current
    Column(
        modifier.drawBehind {
            val r = CornerRadius(when (s.look) { Look.CLASSIC -> 8.dp; Look.LIVELY -> 24.dp; Look.NEON -> 14.dp; Look.PUB -> 4.dp; Look.CASINO -> 2.dp; Look.DOODLE -> 14.dp; Look.PIXEL -> 0.dp; Look.FESTIVE -> 16.dp }.toPx())
            if (s.look != Look.PIXEL) drawRoundRect(s.panel.c().copy(alpha = 0.97f), cornerRadius = r)
            when (s.look) {
                Look.CLASSIC -> drawRoundRect(Color.White.copy(alpha = 0.35f), cornerRadius = r, style = Stroke(1.dp.toPx()))
                Look.LIVELY -> drawRoundRect(CardArt.INK.c(), cornerRadius = r, style = Stroke(2.5.dp.toPx()))
                Look.NEON -> drawRoundRect(s.suits[3].c().copy(alpha = 0.7f), cornerRadius = r, style = Stroke(1.4.dp.toPx()))
                Look.PUB -> { drawRoundRect(s.accent.c().copy(alpha = 0.6f), cornerRadius = r, style = Stroke(1.dp.toPx())); val i = 4.dp.toPx(); drawRoundRect(s.accent.c().copy(alpha = 0.3f), Offset(i, i), Size(size.width - 2 * i, size.height - 2 * i), r, style = Stroke(1.dp.toPx())) }
                Look.CASINO -> for ((k, w) in listOf(0.dp to 1.4.dp, 5.dp to 0.8.dp)) { val i = k.toPx(); drawRoundRect(s.accent.c().copy(alpha = 0.8f), Offset(i, i), Size(size.width - 2 * i, size.height - 2 * i), r, style = Stroke(w.toPx())) }
                Look.DOODLE -> wobbly(s.line, 1.8f, r.x)
                Look.PIXEL -> { val u = 3.dp.toPx(); notched(s.chalk.c(), 0f, u); notched(s.panel.c(), u, u) }
                Look.FESTIVE -> { val i = 5.dp.toPx(); drawRoundRect(s.good.c().copy(alpha = 0.7f), Offset(i, i), Size(size.width - 2 * i, size.height - 2 * i), r, style = Stroke(1.6.dp.toPx(), cap = StrokeCap.Round, pathEffect = PathEffect.dashPathEffect(floatArrayOf(7.dp.toPx(), 6.dp.toPx())))) }
            }
        }.padding(18.dp),
        Arrangement.spacedBy(gap), content = content,
    )
}

/** A switch, with what it does written next to it. */
@Composable
fun Flip(title: String, says: String?, on: Boolean, enabled: Boolean = true, color: Color = LocalStyle.current.onPanel.c(), onChange: (Boolean) -> Unit) {
    val s = LocalStyle.current
    val t by animateFloatAsState(if (on) 1f else 0f, spring(0.55f, 700f), label = "flip")
    Row(
        Modifier.fillMaxWidth().toggleable(on, remember { MutableInteractionSource() }, null, enabled, Role.Switch) { Feel.toggle(it); onChange(it) }.padding(vertical = 5.dp),
        Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Say(title, bold = true, size = 17.sp, color = color)
            if (says != null) Say(says, size = 14.sp, color = color.copy(alpha = 0.8f))
        }
        // A little card that slides over.
        Canvas(Modifier.size(54.dp, 32.dp).alpha(if (enabled) 1f else 0.5f)) {
            val r = CornerRadius(8.dp.toPx())
            drawRoundRect(color.copy(alpha = 0.16f + 0.14f * t), cornerRadius = r)
            drawRoundRect(color.copy(alpha = 0.6f), cornerRadius = r, style = Stroke(1.5.dp.toPx()))
            val w = 21.dp.toPx(); val gap = 4.dp.toPx()
            val x = gap + (size.width - w - gap * 2) * t
            val on1 = if (s.look == Look.CLASSIC) s.good.c() else if (s.look == Look.LIVELY) s.riot[2].c() else s.accent.c()
            drawRoundRect(blend(android.graphics.Color.GRAY, android.graphics.Color.argb((on1.alpha * 255).toInt(), (on1.red * 255).toInt(), (on1.green * 255).toInt(), (on1.blue * 255).toInt()), t.coerceIn(0f, 1f)).c(), Offset(x, gap), Size(w, size.height - gap * 2), CornerRadius(5.dp.toPx()))
        }
    }
}

/** One of a few, side by side. */
@Composable
fun <T> Picks(options: List<Pair<T, String>>, chosen: T, onPick: (T) -> Unit) = Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
    val s = LocalStyle.current
    for ((value, name) in options) {
        val on = value == chosen
        val color = s.onPanel.c()
        Box(
            Modifier.weight(1f).defaultMinSize(minHeight = 48.dp).selectable(on, remember { MutableInteractionSource() }, null, role = Role.RadioButton) { Feel.toggle(true); onPick(value) }
                .drawBehind {
                    val r = CornerRadius(9.dp.toPx())
                    if (on) drawRoundRect(color, cornerRadius = r) else drawRoundRect(color.copy(alpha = 0.45f), cornerRadius = r, style = Stroke(1.5.dp.toPx()))
                },
            Alignment.Center,
        ) { Say(name, size = 16.sp, bold = on, color = if (on) s.panel.c() else color) }
    }
}

/**
 * What an animation should use for the time. A phone counts from when it was last turned off, and after a few days that's too
 * big a number to say anything smaller than a twentieth of a second.
 */
fun seconds(nanos: Long) = nanos % 1_000_000_000_000L / 1e9f

/** The table behind the menus. */
@Composable
fun Table(modifier: Modifier = Modifier) {
    val s = LocalStyle.current
    val density = LocalDensity.current.density
    val back = remember(s.look) { Backdrop(s) }
    var time by remember { mutableFloatStateOf(0f) }
    if (!stillness) LaunchedEffect(back) {
        val start = withInfiniteAnimationFrameNanos { it }
        while (true) withInfiniteAnimationFrameNanos { val t = (it - start) / 1e9f; if (back.due(t, Tilt.x, Tilt.y)) time = t }
    }
    Canvas(modifier.fillMaxSize()) { drawIntoCanvas { back.draw(it.nativeCanvas, size.width, size.height, density, time, Tilt.x, Tilt.y, android.graphics.Color.WHITE, 0f) } }
}

/** Which way the phone is leaning, so that shadows and lamps can follow. */
object Tilt {
    @Volatile var x = 0f
        private set
    @Volatile var y = 0f
        private set

    @Composable
    fun Watch(on: Boolean) {
        val context = LocalContext.current
        DisposableEffect(on) {
            val sensors = context.getSystemService(SensorManager::class.java)
            val sensor = sensors?.getDefaultSensor(Sensor.TYPE_GRAVITY)
            val listener = object : SensorEventListener {
                override fun onSensorChanged(e: SensorEvent) {
                    x += ((-e.values[0] / 6f).coerceIn(-1f, 1f) - x) * 0.12f
                    y += (((e.values[1] - 6.5f) / 6f).coerceIn(-1f, 1f) - y) * 0.12f
                }
                override fun onAccuracyChanged(s: Sensor?, a: Int) {}
            }
            if (on && sensor != null) sensors.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_GAME) else { x = 0f; y = 0f }
            onDispose { sensors?.unregisterListener(listener) }
        }
    }
}

@Composable fun Gap(h: Dp) = Spacer(Modifier.height(h))
@Composable fun Across(w: Dp) = Spacer(Modifier.width(w))
