package app.ludus

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import app.ludus.core.Guise
import kotlin.math.sin

/** Somebody's character, breathing and blinking. */
@Composable
fun Avatar(guise: Guise, size: Dp, modifier: Modifier = Modifier, mood: Mood = Mood.HAPPY, live: Boolean = true) {
    val s = LocalStyle.current
    var time by remember { mutableFloatStateOf(guise.who * 0.7f) }
    if (live && !stillness) LaunchedEffect(Unit) { while (true) withInfiniteAnimationFrameNanos { time = seconds(it) } }
    Canvas(modifier.size(size)) {
        drawIntoCanvas {
            val c = it.nativeCanvas
            c.save()
            // Hats need more room above than there is below.
            c.translate(this.size.width / 2, this.size.height * 0.62f + if (live) sin(time * 1.9f) * this.size.height * 0.012f else 0f)
            Folk.draw(c, s, guise, this.size.width * 0.31f, mood, live && (time + guise.colour) % 3.3f < 0.1f, sin(time * 0.7f) * 0.8f, 0.2f, time)
            c.restore()
        }
    }
}

/** Who you are at the table: what you're called, what you look like, and what colour you are. */
@Composable
fun YouSheet(model: LudusModel, onDone: () -> Unit) {
    val s = LocalStyle.current
    val ink = s.onPanel.c()
    val guise = model.view?.seats?.firstOrNull { it.key == model.view?.you }?.guise ?: model.choices.guise
    // It's delighted to be picked.
    var glee by remember { mutableStateOf(0) }
    val bounce by animateFloatAsState(if (glee % 2 == 0) 1f else 1.001f, spring(0.3f, 300f), label = "bounce")
    fun wear(new: Guise) { if (new != guise) { glee++; Feel.lift(); model.dress(new) } }
    androidx.activity.compose.BackHandler(onBack = onDone)
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f)).clickable(remember { MutableInteractionSource() }, null, onClick = onDone).safeDrawingPadding().padding(14.dp), Alignment.Center) {
        Panel(Modifier.widthIn(max = 460.dp).fillMaxWidth().clickable(remember { MutableInteractionSource() }, null) {}) {
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) {
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) {
                    Avatar(guise, 112.dp, Modifier.graphicsLayer { scaleX = bounce; scaleY = bounce }, listOf(Mood.HAPPY, Mood.SMUG, Mood.SILLY)[glee % 3])
                    Column(Modifier.weight(1f), Arrangement.spacedBy(8.dp)) {
                        Title("You", 24.sp, Modifier.semantics { heading() }, ink)
                        // Names can only change before you've sat down at somebody else's table.
                        if (model.hosting || model.step != Step.IN) Field(model.choices.name, "Your name") { model.rename(it) } else Say(model.view?.seats?.firstOrNull { it.key == model.view?.you }?.name.orEmpty(), size = 20.sp, color = ink, bold = true)
                    }
                }
                for (row in (0 until Guise.PEOPLE).chunked(4)) Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp)) {
                    for (who in row) {
                        val on = who == guise.who
                        val title = Who.entries[who].title
                        Column(
                            Modifier.weight(1f).selectable(on, remember { MutableInteractionSource() }, null, role = Role.RadioButton) { wear(guise.copy(who = who)) }.semantics { contentDescription = title }
                                .background(if (on) ink.copy(alpha = 0.16f) else Color.Transparent, androidx.compose.foundation.shape.RoundedCornerShape(12.dp)).padding(vertical = 3.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Avatar(Guise(who, guise.colour), 58.dp, live = false)
                            Say(title, size = 13.sp, color = ink, bold = on, align = TextAlign.Center)
                        }
                    }
                }
                for (row in Guise.COLOURS.indices.chunked(6)) Row(Modifier.fillMaxWidth(), Arrangement.SpaceEvenly) {
                    for (colour in row) {
                        val on = colour == guise.colour
                        val rise by animateFloatAsState(if (on) 1f else 0f, spring(0.4f, 500f), label = "swatch")
                        Canvas(
                            Modifier.size(48.dp).selectable(on, remember { MutableInteractionSource() }, null, role = Role.RadioButton) { wear(guise.copy(colour = colour)) }.semantics { contentDescription = Guise.COLOURS[colour] },
                        ) {
                            val mid = Offset(size.width / 2, size.height / 2)
                            drawCircle(s.seats[colour].c(), (15 + 4 * rise).dp.toPx(), mid)
                            drawCircle(ink.copy(alpha = 0.35f + 0.65f * rise), (15 + 7 * rise).dp.toPx(), mid, style = Stroke((1 + 1.6f * rise).dp.toPx()))
                        }
                    }
                }
            }
            Push("Done", Modifier.fillMaxWidth(), onClick = onDone)
        }
    }
}

/** Shown wherever two phones have met that don't have the same Ludus. */
@Composable
fun UpdatePanel(model: LudusModel) {
    val u = model.updater
    val context = LocalContext.current
    val ink = LocalStyle.current.onPanel.c()
    val size = "%.1f MB".format(u.size / 1e6f)
    if (u.given >= 0 && u.state == Updater.State.NONE) Panel {
        Title(if (u.given >= 1f) "They’ve got the new version" else "Passing on the new version", 19.sp, color = ink)
        Bar(u.given)
        Say(if (u.given >= 1f) "Once it’s installed on their phone, they can join again." else if (model.openFar) "Keep Ludus open on both phones." else "Keep the two phones near each other.", size = 15.sp, color = ink)
    }
    if (u.state != Updater.State.NONE) Panel {
        when (u.state) {
            Updater.State.OFFERED -> {
                Title("There’s a newer Ludus here", 19.sp, color = ink)
                Say("This phone can copy it straight from the other one. It’s $size, so it takes a few minutes.", color = ink)
                Push("Get it", Modifier.fillMaxWidth()) { u.get() }
            }
            Updater.State.FETCHING -> {
                Title(if (u.waiting) "Waiting for the other phone" else "Copying the new Ludus", 19.sp, color = ink)
                Bar(u.got)
                Say(if (u.waiting) "It’ll carry on from here when you’re back at the same table." else "${(u.got * 100).toInt()}% of $size. ${if (model.towards != null) "Keep Ludus open on both phones." else "Keep the two phones near each other."}", size = 15.sp, color = ink)
            }
            Updater.State.CHECKING -> Title("Checking it", 19.sp, color = ink)
            Updater.State.READY -> {
                Title("The new Ludus is ready", 19.sp, color = ink)
                Say("Android will ask before it installs anything. The first time, it also asks whether Ludus is allowed to.", color = ink)
                Push("Install it", Modifier.fillMaxWidth()) { u.install(context) }
            }
            else -> { Title("That copy didn’t work", 19.sp, color = ink); Say("It’s been deleted, and nothing has changed on this phone. Leave the table and join again to have another go.", color = ink) }
        }
    }
}

@Composable
private fun Bar(much: Float) {
    val s = LocalStyle.current
    val ink = s.onPanel.c()
    Canvas(Modifier.fillMaxWidth().aspectRatio(28f)) {
        val r = androidx.compose.ui.geometry.CornerRadius(size.height / 2)
        drawRoundRect(ink.copy(alpha = 0.18f), cornerRadius = r)
        drawRoundRect(s.good.let { if (s.look == Look.CLASSIC) it else s.accent }.c(), size = size.copy(width = (size.width * much.coerceIn(0f, 1f)).coerceAtLeast(size.height)), cornerRadius = r)
    }
}
