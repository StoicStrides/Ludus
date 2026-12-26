package app.ludus

import android.view.WindowManager
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import app.ludus.core.Act
import app.ludus.core.Ask
import app.ludus.core.Do
import app.ludus.core.Face
import app.ludus.core.Game
import app.ludus.core.Mark
import app.ludus.core.Show
import app.ludus.core.View
import kotlinx.coroutines.delay

@Composable
fun GameScreen(model: LudusModel, onRules: (Game) -> Unit, onLeave: () -> Unit) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val style = LocalStyle.current
    val stage = remember { Stage(Shelf(context), density.density) }
    var asking by remember { mutableStateOf<Pair<List<Int>, Ask>?>(null) }
    var seat by remember { mutableIntStateOf(-1) }
    var frame by remember { mutableLongStateOf(0L) }

    stage.full = model.choices.lively
    stage.still = stillness
    stage.dress(style)
    stage.onAct = { asking = null; model.act(it) }
    stage.onAsk = { cards, ask -> asking = cards to ask }
    stage.onSeat = { seat = it }
    stage.hearOthers = model.choices.cheers
    var tray by remember { mutableStateOf(false) }
    val shout = { what: Int -> model.view?.let { stage.cheer(it.you, what, 1) }; model.cheer(what) }

    BoxWithConstraints(Modifier.fillMaxSize().background(style.deep.c())) {
        val w = constraints.maxWidth; val h = constraints.maxHeight
        val top = WindowInsets.safeDrawing.getTop(density); val bottom = WindowInsets.safeDrawing.getBottom(density)
        remember(w, h, top, bottom, style) { stage.size(w.toFloat(), h.toFloat(), top.toFloat(), bottom.toFloat()) }
        DisposableEffect(model) {
            // Whatever happened before this screen was here has been and gone.
            model.view?.let(stage::show)
            model.onView = { stage.show(it); frame++ }
            model.onCheer = { who, what, n -> stage.cheer(who, what, n) }
            onDispose { model.onView = null; model.onCheer = null }
        }
        LaunchedEffect(Unit) {
            var last = 0L
            while (true) withInfiniteAnimationFrameNanos { now ->
                if (last > 0) { stage.tiltX = Tilt.x; stage.tiltY = Tilt.y; stage.step((now - last) / 1e9f); if (stage.restless) frame = now }
                last = now
            }
        }
        Canvas(Modifier.fillMaxSize().pointerInput(stage) {
            awaitEachGesture {
                val first = awaitFirstDown()
                val mine = stage.down(first.position.x, first.position.y)
                val slop = viewConfiguration.touchSlop
                var far = false
                while (true) {
                    val event = awaitPointerEvent()
                    val change = event.changes.firstOrNull { it.id == first.id } ?: run { stage.cancel(); return@awaitEachGesture }
                    val at = change.position
                    if ((at - first.position).getDistance() > slop) far = true
                    if (!change.pressed) {
                        // A quick flick can be over before it was ever seen to move.
                        if (mine) { stage.move(at.x, at.y); stage.up(at.x, at.y) } else if (!far) stage.poke(at.x, at.y)
                        break
                    }
                    if (mine) stage.move(at.x, at.y)
                    change.consume()
                }
            }
        }) {
            @Suppress("UNUSED_EXPRESSION") frame
            drawIntoCanvas { stage.draw(it.nativeCanvas) }
        }

        // For screen readers, and anyone using a keyboard or a switch.
        for (spot in stage.spots) with(density) {
            Box(Modifier.offset { IntOffset(spot.box.left.toInt(), spot.box.top.toInt()) }.size(spot.box.width().toDp(), spot.box.height().toDp()).semantics {
                contentDescription = spot.says; role = Role.Button; selected = spot.picked
                stateDescription = if (spot.playable) "can be played" else ""
                onClick { stage.tap(spot.id); true }
            })
        }

        val view = model.view
        val show = view?.show
        if (view != null && show != null) {
            with(density) {
                Row(Modifier.fillMaxWidth().padding(top = top.toDp(), start = 6.dp, end = 6.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                    Word("Leave", onClick = onLeave)
                    Timer(show)
                    Word("Rules") { onRules(view.game) }
                }
            }
            val watching = !show.over && (show.me < 0 || show.mine?.mark == Mark.OUT)
            // It's in the way of your cards, so it goes as soon as you need them.
            LaunchedEffect(show.turn == show.me, show.over) { if (show.turn == show.me && show.me >= 0 || show.over) tray = false }
            LaunchedEffect(show.round) { if (show.game == Game.SPOONS && show.round % 2 == 1) tray = false }
            if (!show.over) {
                Hud(stage, show, view)
                if (!watching) with(density) {
                    Box(
                        Modifier.align(Alignment.TopEnd).offset { IntOffset(-4.dp.roundToPx(), (stage.lineY - 24.dp.toPx()).toInt()) }.size(48.dp)
                            .clickable(remember { MutableInteractionSource() }, null, role = Role.Button) { Feel.tap(); tray = !tray }.semantics { contentDescription = "Emotes" },
                        Alignment.Center,
                    ) { Say("😂", size = 25.sp) }
                }
            }
            if (watching || tray) Tray(Modifier.align(Alignment.BottomCenter), if (tray && !watching) ({ tray = false }) else null, shout)
            asking?.let { (cards, ask) -> Asking(show, view, ask, onPick = { stage.send(Act(show.play, cards, it)); asking = null }) { asking = null; stage.drop() } }
            if (seat >= 0) Throwing(view.seat(seat)?.name ?: "", onPick = { what -> view.seat(seat)?.let { model.toss(it.key, what) }; seat = -1 }) { seat = -1 }
            if (model.step == Step.LOST) Panel(Modifier.align(Alignment.TopCenter).padding(24.dp, 120.dp)) { Say("Lost the host. Trying to get back in…", color = style.onPanel.c(), bold = true) }
            Results(model, view, show)
        }
    }
    val window = LocalActivity.current?.window
    DisposableEffect(window) {
        window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }
}

/** Counts down by itself between messages from the host. */
@Composable
private fun Timer(show: Show) {
    if (show.endsIn < 0) return
    val got = remember(show) { android.os.SystemClock.elapsedRealtime() }
    var now by remember { mutableLongStateOf(got) }
    LaunchedEffect(show) { while (true) { now = android.os.SystemClock.elapsedRealtime(); delay(200) } }
    val left = ((show.endsIn - (now - got).coerceAtLeast(0)).coerceAtLeast(0) + 999) / 1000
    LaunchedEffect(left) { if (left in 1..5) Feel.fuse(3) }
    Title("${left / 60}:${"%02d".format(left % 60)}", 24.sp, color = if (left <= 10) LocalStyle.current.good.c() else LocalStyle.current.chalk.c())
}

/** What's going on, and what you can do about it. */
@Composable
private fun BoxScope.Hud(stage: Stage, show: Show, view: View) {
    val density = LocalDensity.current
    val s = LocalStyle.current
    val mine = show.turn == show.me && show.me >= 0
    val line = stage.hint ?: if (show.me < 0) "Watching. You’re in the next one" else show.line
    if (line.isNotEmpty()) with(density) {
        Box(Modifier.align(Alignment.TopCenter).offset { IntOffset(0, (stage.lineY - 16.dp.toPx()).toInt()) }.fillMaxWidth().height(32.dp).semantics { liveRegion = LiveRegionMode.Polite }, Alignment.Center) {
            Say(line, Modifier.padding(horizontal = 52.dp), if (line.length > 34) 15.sp else 17.sp, if (mine) s.chalk.c() else s.chalk.c().copy(alpha = 0.85f), TextAlign.Center, bold = mine)
        }
    }
    if (show.game == Game.SNAP) return SnapButton(stage, show)
    show.buttons.firstOrNull { it.act == Do.GRAB }?.let { return GrabButton(stage, show, it.hot) }
    val ready = stage.picked.isNotEmpty() && stage.ready
    val label = when (show.play) { Do.GIVE -> "Give"; else -> when (show.game) { Game.CHEAT -> "Play ${stage.picked.size}"; Game.FISH -> "Ask"; Game.MAID -> "Take it"; else -> "Play" } }
    Row(
        Modifier.align(Alignment.BottomCenter).offset { IntOffset(0, (26.dp.toPx() - stage.buttonsY).toInt()) }.height(52.dp).padding(horizontal = 10.dp),
        Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
    ) {
        if (ready) Push(label, tall = 48.dp, onClick = stage::play)
        if (stage.favourite >= 0 && show.game == Game.TASTE) Push("This one wins", tall = 52.dp, size = 20.sp, onClick = stage::crown)
        for (b in show.buttons) if (!ready || b.hot || show.buttons.size == 1) Push(b.label, tall = 48.dp, kind = if (b.act == Do.CALL || b.act == Do.CATCH || b.act == Do.LAST) Kind.HOT else if (b.hot) Kind.MAIN else Kind.QUIET, size = 17.sp) { stage.onAct(Act(b.act)) }
    }
}

@Composable
private fun BoxScope.SnapButton(stage: Stage, show: Show) {
    if (show.buttons.isEmpty()) return
    val density = LocalDensity.current
    val bottom = with(density) { WindowInsets.safeDrawing.getBottom(this).toDp() }
    // The moment it's touched is what counts, so it can't wait for the finger to come up again.
    Box(Modifier.align(Alignment.BottomCenter).padding(18.dp, 0.dp, 18.dp, bottom + 14.dp).fillMaxWidth().height(158.dp).pointerInput(stage) {
        awaitEachGesture {
            awaitFirstDown().consume()
            stage.reaction()?.let { (card, ms) -> stage.slap(); stage.onAct(Act(Do.SNAP, listOf(card), ms)) }
        }
    }.semantics { contentDescription = "Snap!"; role = Role.Button; onClick { stage.reaction()?.let { (card, ms) -> stage.onAct(Act(Do.SNAP, listOf(card), ms)) }; true } }) {
        Push("Snap!", Modifier.fillMaxSize(), Kind.HOT, 54.sp) {}
        Box(Modifier.fillMaxSize().pointerInput(stage) { awaitEachGesture { awaitFirstDown().consume(); stage.reaction()?.let { (card, ms) -> stage.slap(); stage.onAct(Act(Do.SNAP, listOf(card), ms)) } } })
    }
}

/** As big as it can be without being where your cards are, because everyone's going for it at once. */
@Composable
private fun BoxScope.GrabButton(stage: Stage, show: Show, hot: Boolean) {
    val open = show.round % 2 == 1
    if (stage.grabbed && open) return
    var time by remember { mutableLongStateOf(0L) }
    if (open && !stillness) LaunchedEffect(Unit) { while (true) withInfiniteAnimationFrameNanos { time = it } }
    val beat = if (open) 1f + 0.05f * kotlin.math.sin(time / 1e9f * 16f) else 1f
    Box(
        Modifier.align(Alignment.BottomCenter).offset { IntOffset(0, (42.dp.toPx() - stage.buttonsY).toInt()) }.padding(horizontal = if (open) 16.dp else 56.dp).fillMaxWidth().height(84.dp)
            .graphicsLayer { scaleX = beat; scaleY = beat }.semantics { contentDescription = "Grab a spoon"; role = Role.Button; onClick { stage.grab(); true } },
    ) {
        Push(if (open) "GRAB!" else "Grab a spoon", Modifier.fillMaxSize(), if (hot) Kind.HOT else Kind.QUIET, if (open) 44.sp else 24.sp) {}
        Box(Modifier.fillMaxSize().pointerInput(stage) { awaitEachGesture { awaitFirstDown().consume(); stage.grab() } })
    }
}

/** For making a scene with. Everything goes off the moment it's touched, and keeps going for as long as it's held. */
@Composable
private fun Tray(modifier: Modifier, onClose: (() -> Unit)?, onShout: (Int) -> Unit) {
    val bottom = with(LocalDensity.current) { WindowInsets.safeDrawing.getBottom(this).toDp() }
    val ink = LocalStyle.current.onPanel.c()
    if (onClose != null) {
        androidx.activity.compose.BackHandler(onBack = onClose)
        Box(Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, null, onClick = onClose))
    }
    Panel(modifier.padding(8.dp, 0.dp, 8.dp, bottom + 8.dp).widthIn(max = 480.dp).fillMaxWidth().pointerInput(Unit) { awaitEachGesture { awaitFirstDown() } }, gap = 2.dp) {
        val faces = EMOTES.indices.filter { !EMOTES[it].word }; val words = EMOTES.indices.filter { EMOTES[it].word }
        for (row in faces.chunked(6)) Row(Modifier.fillMaxWidth()) { for (i in row) Hammer(i, Modifier.weight(1f).height(50.dp), onShout) { Say(EMOTES[i].what, size = 32.sp) } }
        Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp)) {
            for (i in words) Hammer(i, Modifier.weight(1f).height(44.dp).background(ink.copy(alpha = 0.14f), RoundedCornerShape(10.dp)), onShout) { Title(EMOTES[i].what, 13.sp, color = ink, align = TextAlign.Center) }
        }
    }
}

@Composable
private fun Hammer(what: Int, modifier: Modifier, onShout: (Int) -> Unit, content: @Composable () -> Unit) {
    var down by remember { mutableStateOf(false) }
    val sunk by animateFloatAsState(if (down) 1.35f else 1f, spring(0.35f, 1_400f), label = "hammer")
    val shout by rememberUpdatedState(onShout)
    LaunchedEffect(down) { if (down) { delay(280); while (true) { shout(what); delay(105) } } }
    Box(
        modifier.pointerInput(what) {
            awaitEachGesture {
                awaitFirstDown().consume(); down = true; shout(what)
                try { while (true) { val e = awaitPointerEvent(); e.changes.forEach { it.consume() }; if (e.changes.none { it.pressed }) break } } finally { down = false }
            }
        }.semantics { contentDescription = EMOTES[what].says; role = Role.Button; onClick { shout(what); true } }.graphicsLayer { scaleX = sunk; scaleY = sunk },
        Alignment.Center,
    ) { content() }
}

/** Something that has to be chosen before a card can go down. */
@Composable
private fun BoxScope.Asking(show: Show, view: View, ask: Ask, onPick: (Int) -> Unit, onDrop: () -> Unit) {
    val s = LocalStyle.current
    val ink = s.onPanel.c()
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f)).clickable(remember { MutableInteractionSource() }, null, onClick = onDrop))
    androidx.activity.compose.BackHandler(onBack = onDrop)
    Panel(Modifier.align(Alignment.Center).padding(20.dp).widthIn(max = 420.dp)) {
        Title(when (ask) { Ask.COLOUR -> "Which colour?"; Ask.PLAYER -> "Who?"; Ask.RANK -> "Say they’re…" }, 24.sp, color = ink)
        when (ask) {
            Ask.COLOUR -> for (row in listOf(0..1, 2..3)) Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
                for (k in row) Canvas(Modifier.weight(1f).height(96.dp).clip(RoundedCornerShape(14.dp)).background(s.riot[k].c()).clickable(onClickLabel = Face.COLOURS[k]) { Feel.lift(); onPick(k) }.semantics { contentDescription = Face.COLOURS[k] }) {
                    drawIntoCanvas { c ->
                        val p = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.WHITE }
                        c.nativeCanvas.apply { save(); translate(size.width / 2, size.height / 2); scale(size.height * 0.5f, size.height * 0.5f); drawPath(Shapes.riot(k), p); restore() }
                    }
                }
            }
            Ask.PLAYER -> show.places.forEachIndexed { p, place ->
                if (p != show.me && place.mark != Mark.OUT && (show.game != Game.FISH || place.hand.isNotEmpty())) Push((view.seat(p)?.name ?: "Player") + if (show.game == Game.RIOT) ", ${place.hand.size} cards" else "", Modifier.fillMaxWidth(), Kind.QUIET, 18.sp) { onPick(p) }
            }
            Ask.RANK -> for (row in show.claims.chunked(4)) Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp)) {
                for (r in row) Push(Face.rankShort(r), Modifier.weight(1f), Kind.MAIN, 22.sp, says = Face.many(r)) { onPick(r) }
                repeat(if (show.claims.size > 4) 4 - row.size else 0) { Box(Modifier.weight(1f)) }
            }
        }
    }
}

/** Because sometimes words aren't enough. */
@Composable
private fun BoxScope.Throwing(name: String, onPick: (Int) -> Unit, onDrop: () -> Unit) {
    val ink = LocalStyle.current.onPanel.c()
    Box(Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, null, onClick = onDrop))
    Panel(Modifier.align(Alignment.TopCenter).padding(16.dp, 190.dp, 16.dp, 0.dp)) {
        Title("Throw something at $name", 18.sp, color = ink)
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            val names = listOf("tomato", "heart", "snowball", "poo", "party popper")
            Stage.TOSSES.forEachIndexed { i, e -> Box(Modifier.size(58.dp).clickable(remember { MutableInteractionSource() }, null) { onPick(i) }.semantics { contentDescription = names[i]; role = Role.Button }, Alignment.Center) { Say(e, size = 34.sp) } }
        }
    }
}

@Composable
private fun BoxScope.Results(model: LudusModel, view: View, show: Show) {
    val ink = LocalStyle.current.onPanel.c()
    var ready by remember { mutableStateOf(false) }
    // Time to enjoy it, or not.
    LaunchedEffect(show.over) { ready = false; if (show.over) { delay(if (stillness) 300 else 2_700); ready = true } }
    AnimatedVisibility(
        ready && show.over, Modifier.align(Alignment.BottomCenter),
        enter = if (stillness) fadeIn() else slideInVertically(spring(0.7f, 300f)) { it } + fadeIn(), exit = slideOutVertically { it } + fadeOut(),
    ) {
        val bottom = with(LocalDensity.current) { WindowInsets.safeDrawing.getBottom(this).toDp() }
        Panel(Modifier.padding(14.dp, 0.dp, 14.dp, bottom + 12.dp).widthIn(max = 480.dp).fillMaxWidth()) {
            val first = show.ranking.firstOrNull() ?: 0
            val last = show.ranking.lastOrNull()
            Title(
                when {
                    show.game == Game.MAID -> if (last == show.me) "You’re the old maid" else "${view.seat(last ?: 0)?.name} is the old maid"
                    show.game == Game.SHITHEAD -> if (last == show.me) "You’re the shithead" else "${view.seat(last ?: 0)?.name} is the shithead"
                    first == show.me -> "You win!"
                    else -> "${view.seat(first)?.name} wins"
                }, 26.sp, color = ink,
            )
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                show.ranking.forEachIndexed { i, p ->
                    val seat = view.seat(p)
                    val score = when (show.game) { Game.PRESIDENT, Game.TASTE -> count(show.places[p].score, "point"); Game.SNAP -> count(show.places[p].stack, "card"); Game.FISH -> count(show.places[p].score, "set"); Game.CHEAT, Game.RIOT, Game.SEVENS -> if (i == 0) "" else count(show.places[p].hand.size, "card") + " left"; else -> "" }
                    Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                        Title("${i + 1}", 18.sp, Modifier.widthIn(min = 24.dp), ink)
                        Avatar(seat?.guise ?: app.ludus.core.Guise(), 34.dp, mood = if (i == 0) Mood.HAPPY else if (p == last) Mood.CROSS else Mood.CALM, live = i == 0)
                        Say(seat?.name.orEmpty() + if (p == show.me) " (you)" else "", Modifier.weight(1f), 18.sp, ink, bold = p == show.me)
                        Say(score, size = 16.sp, color = ink)
                    }
                }
            }
            if (view.hosting) Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Push("Again", Modifier.weight(1f)) { model.start() }
                Push("Change game", Modifier.weight(1f), Kind.QUIET, 17.sp) { model.lobby() }
            } else Say("Waiting for ${view.seats.firstOrNull { it.key == view.host }?.name} to deal again", color = ink)
        }
    }
}

private fun count(n: Int, what: String) = if (n == 1) "1 $what" else "$n ${what}s"
