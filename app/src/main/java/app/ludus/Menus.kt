package app.ludus

import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.ludus.core.Face
import app.ludus.core.Game
import app.ludus.core.House
import app.ludus.core.News
import app.ludus.core.Refusal
import app.ludus.core.Riot
import app.ludus.core.Suit
import app.ludus.core.Trick
import app.ludus.core.VERSION
import app.ludus.core.Words
import kotlin.math.abs
import kotlin.math.sin
import kotlinx.coroutines.launch
import androidx.compose.animation.core.withInfiniteAnimationFrameNanos

/** Three cards that say what a game is about. */
private fun hand(game: Game): List<Pair<Face, String?>> = when (game) {
    Game.SHITHEAD -> listOf(Face.plain(8, Suit.CLUBS), Face.plain(10, Suit.HEARTS), Face.plain(2, Suit.SPADES)).map { it to null }
    Game.RIOT -> listOf(Face.riot(1, 7), Face.riot(Face.WILD_COLOUR, Riot.FOUR), Face.riot(3, Riot.TURN)).map { it to null }
    Game.CHEAT -> listOf(Face.Back to null, Face.plain(3, Suit.DIAMONDS) to null, Face.Back to null)
    Game.SNAP -> listOf(Face.plain(11, Suit.CLUBS), Face.plain(11, Suit.HEARTS), Face.plain(9, Suit.SPADES)).map { it to null }
    Game.PRESIDENT -> listOf(Face.plain(3, Suit.CLUBS), Face.plain(13, Suit.SPADES), Face.plain(12, Suit.HEARTS)).map { it to null }
    Game.FUSE -> listOf(Trick.BURN4, Trick.SHOVE, Trick.PEEK).map { Face.of(it) to null }
    Game.TASTE -> listOf(Face.Prompt to "What’s that noise coming from the loft? _.", Face.Text to "Nan’s false teeth in a pint glass", Face.Text to "One very angry goose")
    Game.FISH -> listOf(Face.plain(7, Suit.CLUBS), Face.plain(7, Suit.DIAMONDS), Face.plain(7, Suit.HEARTS)).map { it to null }
    Game.MAID -> listOf(Face.Back to null, Face.Joker to null, Face.Back to null)
    Game.SPOONS -> listOf(Face.plain(12, Suit.CLUBS), Face.plain(12, Suit.HEARTS), Face.plain(12, Suit.SPADES)).map { it to null }
    Game.SEVENS -> listOf(Face.plain(6, Suit.DIAMONDS), Face.plain(7, Suit.DIAMONDS), Face.plain(8, Suit.DIAMONDS)).map { it to null }
}

/** Holds up some cards. They sway a little, and lean with the phone. */
@Composable
private fun Fan(game: Game, away: () -> Float, modifier: Modifier) {
    val s = LocalStyle.current
    val context = LocalContext.current
    val density = LocalDensity.current.density
    val wide = 132.dp
    val art = remember(s.look) { CardArt(Shelf(context), s, (132 * density).toInt()) }
    var time by remember { mutableFloatStateOf(0f) }
    if (!stillness) LaunchedEffect(Unit) { while (true) withInfiniteAnimationFrameNanos { time = seconds(it) } }
    val paint = remember { Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG) }
    Canvas(modifier) {
        val cw = minOf(wide.toPx(), size.height * 0.47f); val ch = cw * CardArt.TALL
        val off = away()
        drawIntoCanvas { canvas ->
            val c = canvas.nativeCanvas
            // The middle one goes on last, because it's the one that matters.
            for (i in listOf(0, 2, 1)) {
                val (face, text) = hand(game)[i]
                val k = i - 1
                val spread = 1f - abs(off).coerceIn(0f, 1f) * 0.7f
                c.save()
                c.translate(size.width / 2 + k * cw * 0.52f * spread + Tilt.x * (6 + 5 * i) * density, size.height / 2 + abs(k) * 15 * density + sin(time * 1.4f + i * 1.9f) * 3.5f * density)
                c.rotate(k * 13f * spread + sin(time * 1.1f + i) * 1.4f + off * 9)
                val e = cw * CardArt.PAD
                paint.alpha = 130
                c.drawBitmap(art.shadow, null, RectF(-cw / 2 - e + Tilt.x * 8 * density, -ch / 2 - e + 7 * density, cw / 2 + e + Tilt.x * 8 * density, ch / 2 + e + 7 * density), paint)
                paint.alpha = 255
                c.drawBitmap(if (face == Face.Back) art.back else art.front(face, text), null, RectF(-cw / 2, -ch / 2, cw / 2, ch / 2), paint)
                art.eyes(face)?.let { eyes ->
                    val r = eyes.size * cw; val y = (eyes.y - CardArt.TALL / 2) * cw
                    val shut = (time * 0.6f + i) % 3f < 0.08f
                    for (side in listOf(-1f, 1f)) {
                        val x = side * eyes.gap * cw
                        paint.color = eyes.ink
                        if (shut) { c.drawRect(x - r, y - r * 0.12f, x + r, y + r * 0.12f, paint); continue }
                        c.drawCircle(x, y, r * 1.1f, paint); paint.color = android.graphics.Color.WHITE; c.drawCircle(x, y, r * 0.95f, paint)
                        paint.color = eyes.ink; c.drawCircle(x + sin(time * 0.8f) * r * 0.3f, y + r * 0.15f, r * 0.52f, paint)
                    }
                    paint.color = eyes.ink
                    c.drawArc(-r * 0.9f, y + r * 0.9f, r * 0.9f, y + r * 2.5f, 0f, 180f, true, paint)
                }
                c.restore()
            }
        }
    }
}

@Composable
fun HomeScreen(model: LudusModel, onSettings: () -> Unit, onRules: (Game) -> Unit, onYou: () -> Unit, onFriends: () -> Unit, onJoin: () -> Unit) {
    val s = LocalStyle.current
    val pager = rememberPagerState(model.choices.game.ordinal) { Game.entries.size }
    val scope = rememberCoroutineScope()
    var settled by remember { mutableStateOf(pager.currentPage) }
    LaunchedEffect(pager) {
        snapshotFlow { pager.currentPage }.collect { if (it != settled) { settled = it; Feel.riffle() } }
    }
    Column(Modifier.fillMaxSize().safeDrawingPadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth().padding(start = 22.dp, end = 10.dp, top = 6.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Title("Ludus", 32.sp, Modifier.semantics { heading() })
            Row(verticalAlignment = Alignment.CenterVertically) {
                Avatar(model.choices.guise, 54.dp, Modifier.clickable(remember { MutableInteractionSource() }, null, onClickLabel = "Change how you look", role = Role.Button) { Feel.tap(); onYou() }.semantics { contentDescription = "You" })
                Word("Settings", onClick = onSettings)
            }
        }
        if (model.updater.state == Updater.State.READY) {
            val context = LocalContext.current
            Push("Install the new Ludus", Modifier.padding(horizontal = 22.dp).fillMaxWidth(), size = 17.sp, tall = 48.dp) { model.updater.install(context) }
        }
        HorizontalPager(pager, Modifier.fillMaxWidth().weight(1f), beyondViewportPageCount = 1) { page ->
            val game = Game.entries[page]
            Column(Modifier.fillMaxSize(), Arrangement.Center, Alignment.CenterHorizontally) {
                Fan(game, { (pager.currentPage - page) + pager.currentPageOffsetFraction }, Modifier.fillMaxWidth().weight(1f, fill = false).height(280.dp))
                Title(game.title, 40.sp, Modifier.padding(horizontal = 16.dp), align = TextAlign.Center)
                Gap(4.dp)
                Say(game.line, Modifier.padding(horizontal = 28.dp), 18.sp, align = TextAlign.Center)
                Word("How to play") { onRules(game) }
            }
        }
        Row(Modifier.padding(vertical = 6.dp), Arrangement.spacedBy(2.dp)) {
            for (g in Game.entries) Box(
                Modifier.size(28.dp).clickable(remember { MutableInteractionSource() }, null, onClickLabel = g.title) { scope.launch { pager.animateScrollToPage(g.ordinal) } }.semantics { contentDescription = g.title },
                Alignment.Center,
            ) { val on = pager.currentPage == g.ordinal; Box(Modifier.size(if (on) 11.dp else 7.dp).background(s.chalk.c().copy(alpha = if (on) 1f else 0.45f), CircleShape)) }
        }
        Column(Modifier.widthIn(max = 460.dp).fillMaxWidth().padding(horizontal = 22.dp), Arrangement.spacedBy(10.dp)) {
            Push("Set up a table", Modifier.fillMaxWidth(), tall = 60.dp, size = 22.sp) { model.set(Game.entries[pager.targetPage]) }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Push("Join a table", Modifier.weight(1f), Kind.QUIET) { if (model.choices.name.isBlank()) model.choose(model.choices.copy(name = "")); onJoin() }
                Push("Friends", Modifier.weight(1f), Kind.QUIET, onClick = onFriends)
            }
        }
        Gap(14.dp)
        Themes(model)
        Gap(10.dp)
    }
}

/** The four themes, each shown by the back of one of its own cards. */
@Composable
fun Themes(model: LudusModel, color: Color = LocalStyle.current.chalk.c()) {
    val context = LocalContext.current
    val density = LocalDensity.current.density
    Column { for (row in Look.entries.chunked(4)) Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp), Arrangement.SpaceEvenly) {
        for (look in row) {
            val on = model.choices.look == look
            val art = remember(look) { CardArt(Shelf(context), Style.of(look, Shelf(context)), (46 * density).toInt()) }
            val rise by animateFloatAsState(if (on) 1f else 0f, spring(0.45f, 420f), label = "rise")
            Column(
                Modifier.weight(1f).selectable(on, remember { MutableInteractionSource() }, null, role = Role.RadioButton) { if (!on) { model.choose(model.choices.copy(look = look)); Feel.shuffle() } }.padding(vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Canvas(Modifier.size(46.dp, 66.dp).graphicsLayer { translationY = -7.dp.toPx() * rise; rotationZ = -5f * rise; val k = 0.9f + 0.16f * rise; scaleX = k; scaleY = k }) {
                    drawIntoCanvas { it.nativeCanvas.drawBitmap(art.back, null, RectF(0f, 0f, size.width, size.height), Paint(Paint.FILTER_BITMAP_FLAG)) }
                }
                Say(look.title, size = 14.sp, bold = on, color = color)
            }
        }
    } }
}

/** A screen with a heading, that scrolls if it has to. */
@Composable
fun Page(title: String, back: String, onBack: () -> Unit, foot: (@Composable () -> Unit)? = null, body: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize().safeDrawingPadding().imePadding(), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth().padding(start = 22.dp, end = 10.dp, top = 6.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            Title(title, 30.sp, Modifier.weight(1f).semantics { heading() })
            Word(back, onClick = onBack)
        }
        Column(Modifier.widthIn(max = 520.dp).fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 10.dp), Arrangement.spacedBy(14.dp)) { body() }
        if (foot != null) Box(Modifier.widthIn(max = 520.dp).fillMaxWidth().padding(16.dp, 6.dp, 16.dp, 12.dp)) { foot() }
    }
}

/** Somewhere to type. */
@Composable
fun Field(value: String, hint: String, modifier: Modifier = Modifier, lines: Int = 1, onChange: (String) -> Unit) {
    val s = LocalStyle.current
    val ink = s.onPanel.c()
    BasicTextField(
        value, onChange, modifier.fillMaxWidth().semantics { contentDescription = hint },
        textStyle = TextStyle(ink, 18.sp, fontFamily = s.bodyFont, lineHeight = 26.sp), singleLine = lines == 1, minLines = lines, cursorBrush = SolidColor(ink),
        keyboardOptions = KeyboardOptions(if (lines == 1) KeyboardCapitalization.Words else KeyboardCapitalization.Sentences, autoCorrectEnabled = lines > 1),
    ) { inner ->
        Box(Modifier.drawBehind { val r = CornerRadius(9.dp.toPx()); drawRoundRect(ink.copy(alpha = 0.1f), cornerRadius = r); drawRoundRect(ink.copy(alpha = 0.55f), cornerRadius = r, style = Stroke(1.5.dp.toPx())) }.padding(14.dp, 12.dp)) {
            if (value.isEmpty()) Say(hint, size = 18.sp, color = ink.copy(alpha = 0.55f))
            inner()
        }
    }
}

/** How long a go can last, in seconds. The first one is for as long as you like. */
private val LIMITS = listOf(0, 5, 8, 10, 12, 15, 20, 25, 30, 40, 50, 60, 75, 90, 120, 180, 240, 300)
private fun clock(seconds: Int) = when { seconds == 0 -> "Off"; seconds < 60 -> "${seconds} s"; seconds % 60 == 0 -> "${seconds / 60} min"; else -> "${seconds / 60}:${"%02d".format(seconds % 60)}" }

@Composable
fun LobbyScreen(model: LudusModel, onRules: (Game) -> Unit, onYou: () -> Unit, onFriends: () -> Unit, onOpen: (Boolean) -> Unit, onLeave: () -> Unit, onStart: () -> Unit) {
    val view = model.view ?: return
    val s = LocalStyle.current
    val host = model.hosting
    val ink = s.onPanel.c()
    val here = view.seats.count { it.here }
    val game = view.game
    // Someone joining is worth looking up for.
    var before by remember { mutableStateOf(here) }
    LaunchedEffect(here) { if (here > before) Feel.arrive(); before = here }
    Page(game.title, if (host) "Back" else "Leave", onLeave, foot = {
        if (host) {
            val short = game.least - here
            Push(if (short > 0) "Needs $short more" else "Deal", Modifier.fillMaxWidth(), tall = 60.dp, size = 24.sp, enabled = short <= 0 && here <= game.most, onClick = onStart)
        } else Say("Waiting for ${view.seats.firstOrNull { it.key == view.host }?.name ?: "the host"} to deal", Modifier.fillMaxWidth().padding(vertical = 16.dp), 19.sp, align = TextAlign.Center)
    }) {
        if (host) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
            // The chosen one is never left out of sight at the far end.
            val chosen = remember { BringIntoViewRequester() }
            LaunchedEffect(game) { chosen.bringIntoView() }
            for (g in Game.entries) if (g == game) Push(g.title, Modifier.bringIntoViewRequester(chosen), size = 16.sp, tall = 44.dp) {} else Push(g.title, kind = Kind.QUIET, size = 16.sp, tall = 44.dp) { model.change(g, model.choices.house.filter { it in g.house }.toSet()) }
        }
        Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) { Say(game.line, Modifier.weight(1f), 17.sp); Word("How to play") { onRules(game) } }
        UpdatePanel(model)
        Panel {
            Title("Who’s playing", 19.sp, color = ink)
            view.seats.forEach { seat ->
                val me = seat.key == view.you
                Row(
                    Modifier.fillMaxWidth().height(52.dp).then(if (me) Modifier.clickable(remember { MutableInteractionSource() }, null, onClickLabel = "Change how you look", role = Role.Button) { Feel.tap(); onYou() } else Modifier),
                    Arrangement.spacedBy(10.dp), Alignment.CenterVertically,
                ) {
                    Avatar(seat.guise, 50.dp, mood = if (seat.here) Mood.HAPPY else Mood.SLEEPY)
                    Say(seat.name + if (seat.key == view.you) " (you)" else "", Modifier.weight(1f), 18.sp, ink, bold = seat.key == view.you)
                    if (seat.wins > 0) Say(if (seat.wins == 1) "1 win" else "${seat.wins} wins", size = 15.sp, color = ink)
                    if (me) Say("Change", size = 16.sp, color = ink, bold = true)
                    if (seat.bot) Say("Computer", size = 14.sp, color = ink.copy(alpha = 0.75f))
                    if (host && seat.key != view.you) Word("Remove", color = ink) { model.remove(seat.key) }
                }
            }
            if (host && here < game.most) Push("Add a computer", Modifier.fillMaxWidth(), Kind.QUIET, 17.sp, tall = 48.dp) { model.addBot() }
        }
        if (host) Panel {
            Flip("Let nearby phones join", if (model.open) "They tap Join a table, then pick the number below" else "Over Bluetooth, with no internet", model.open, onChange = onOpen)
            if (model.open) Title("Table ${view.number}", 40.sp, Modifier.fillMaxWidth().padding(vertical = 4.dp), ink, TextAlign.Center)
            model.problem?.let { Say(it, size = 15.sp, color = ink) }
        }
        if (host) FarPanel(model, onFriends)
        if (game != Game.SNAP) Panel(gap = 4.dp) {
            Title("Pace", 19.sp, color = ink)
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Say("Time for each go", color = ink, bold = true)
                    Say(if (view.limit == 0) "As long as anyone likes" else if (game == Game.TASTE) "The judge gets it for each answer. Run out and the game picks for you" else "Run out and the game plays for you", size = 14.sp, color = ink.copy(alpha = 0.8f))
                }
                fun at(by: Int) = LIMITS.getOrNull((LIMITS.indexOfLast { it <= view.limit }.coerceAtLeast(0) + by))
                if (host) Push("−", Modifier.semantics { contentDescription = "Less time" }, Kind.QUIET, 22.sp, tall = 48.dp, enabled = at(-1) != null) { at(-1)?.let { model.pace(it, view.hints) } }
                Say(clock(view.limit), Modifier.width(62.dp).semantics { liveRegion = LiveRegionMode.Polite }, 19.sp, ink, TextAlign.Center, bold = true)
                if (host) Push("+", Modifier.semantics { contentDescription = "More time" }, Kind.QUIET, 22.sp, tall = 48.dp, enabled = at(1) != null) { at(1)?.let { model.pace(it, view.hints) } }
            }
            if (game == Game.SHITHEAD || game == Game.RIOT || game == Game.PRESIDENT || game == Game.SEVENS)
                Flip("Suggest what to play", if (view.hints) "Cards that can go are lit up, and the rest are dimmed" else "Nobody’s told what goes. Work it out", view.hints, enabled = host) { model.pace(view.limit, it) }
        }
        if (game.house.isNotEmpty()) Panel(gap = 4.dp) {
            Title("House rules", 19.sp, color = ink)
            for (rule in game.house) Flip(rule.title, rule.says, rule in view.house, enabled = host) { on -> model.change(game, view.house.let { if (on) it + rule else it - rule }) }
        }
        Panel { Title("Your theme", 19.sp, color = ink); Themes(model, ink) }
    }
}

@Composable
fun LookingScreen(model: LudusModel, onYou: () -> Unit) {
    val joining = model.joining
    val ink = LocalStyle.current.onPanel.c()
    model.towards?.let { return Page("Joining ${it.name}", "Cancel", model::leave) { OnTheWay(model, it) } }
    Page("Join a table", "Back", model::leave) {
        Panel {
            Row(Modifier.fillMaxWidth().clickable(remember { MutableInteractionSource() }, null, onClickLabel = "Change how you look", role = Role.Button) { Feel.tap(); onYou() }, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                Avatar(model.choices.guise, 62.dp)
                Say(model.choices.name.ifBlank { "Add your name" }, Modifier.weight(1f), 20.sp, ink, bold = true)
                Say("Change", size = 16.sp, color = ink, bold = true)
            }
        }
        if (model.updater.state == Updater.State.READY) UpdatePanel(model)
        if (joining != null) Say("Joining table ${joining.number}…", size = 20.sp)
        else if (model.games.isEmpty()) Say("Looking for tables nearby. Ask whoever’s hosting to turn on “Let nearby phones join”.", size = 18.sp)
        for (g in model.games) Push("Table ${g.number}", Modifier.fillMaxWidth(), tall = 74.dp, size = 28.sp, enabled = joining == null) { model.join(g) }
        model.problem?.let { Panel { Say(it, color = ink) } }
    }
}

@Composable
fun EndedScreen(model: LudusModel) = Page("Table closed", "Home", model::leave) {
    Say(when (model.refusal) {
        Refusal.FULL -> "That table’s full. Eight is the most that can play."
        Refusal.DIFFERENT_VERSION -> if (model.hungUp && model.updater.state == Updater.State.NONE) "This phone has a different Ludus from the one at that table, and that one’s too old to be updated from here. It needs the new one installed by hand." else if (model.updater.state == Updater.State.NONE) "This phone has a different Ludus from the one at that table. If this is the newer one, stay on this screen and tell whoever’s hosting to press “Get it”." else "This phone needs a newer Ludus before it can play at that table."
        Refusal.REMOVED -> "You’ve been taken off that table."
        Refusal.CLOSED -> "The host has closed the table."
        null -> "The connection to the host was lost, and it didn’t come back."
    }, size = 20.sp)
    UpdatePanel(model)
    val friend = model.towards
    if (friend == null) Push("Find another table", Modifier.fillMaxWidth()) { model.look() }
    else if (model.refusal != Refusal.REMOVED && model.refusal != Refusal.DIFFERENT_VERSION) Push("Try ${friend.name}’s table again", Modifier.fillMaxWidth()) { model.visit(friend) }
}

@Composable
fun SettingsScreen(model: LudusModel, onCards: () -> Unit, onYou: () -> Unit, onEmotes: () -> Unit, onBack: () -> Unit) {
    val c = model.choices
    val ink = LocalStyle.current.onPanel.c()
    val context = LocalContext.current
    Page("Settings", "Done", onBack) {
        Panel {
            Row(Modifier.fillMaxWidth().clickable(remember { MutableInteractionSource() }, null, onClickLabel = "Change how you look", role = Role.Button) { Feel.tap(); onYou() }, Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                Avatar(c.guise, 62.dp)
                Say(c.name.ifBlank { "Add your name" }, Modifier.weight(1f), 20.sp, ink, bold = true)
                Say("Change", size = 16.sp, color = ink, bold = true)
            }
        }
        Panel { Title("Theme", 19.sp, color = ink); Themes(model, ink) }
        Panel {
            Title("Feel", 19.sp, color = ink)
            Say("Vibration", color = ink)
            Picks(listOf(0 to "Off", 1 to "Light", 2 to "Full"), c.vibration) { model.choose(c.copy(vibration = it)); Feel.land(true) }
            Flip("Sounds", "Silent whenever your phone is", c.sounds) { model.choose(c.copy(sounds = it)) }
            Flip("Shaking and flashing", "Turn this off for a calmer table that also uses less battery", c.lively) { model.choose(c.copy(lively = it)) }
        }
        Panel {
            Title("Emotes", 19.sp, color = ink)
            Say("You’ve got ${count(c.tray.size, "emote")} to hand. Choose from hundreds, or make your own.", color = ink)
            Say(c.tray.filter { !it.word }.take(9).joinToString(" ") { it.what }, size = 24.sp, color = ink)
            Push("Choose your emotes", Modifier.fillMaxWidth(), Kind.QUIET, 17.sp, onClick = onEmotes)
            Flip("Other people’s emotes", "Turn this off if they’re being unbearable", c.cheers) { model.choose(c.copy(cheers = it)) }
        }
        Panel {
            Title("Poor Taste", 19.sp, color = ink)
            val own = remember { Words.read(model.ownCards.lineSequence()) }
            Say(if (own.prompts.isEmpty() && own.answers.isEmpty()) "Add cards of your own: in-jokes, family scandals, anything." else "You’ve written ${count(own.prompts.size, "prompt")} and ${count(own.answers.size, "answer")}.", color = ink)
            Push("Your own cards", Modifier.fillMaxWidth(), Kind.QUIET, 17.sp, onClick = onCards)
            Flip("Mix in my cards", "At every table you play at, whoever’s hosting", c.own) { model.choose(c.copy(own = it)) }
        }
        Panel {
            Title("Private by design", 19.sp, color = ink)
            Say("Ludus stays off the internet unless you go online in Friends. Then it goes straight to your friends’ phones through Tor, which runs inside Ludus, with no server in between. Everything between phones is encrypted, nearby or far away, and nothing is collected.", color = ink)
            var licences by rememberSaveable { mutableStateOf(false) }
            Say("The court cards were drawn by Byron Knoll, who gave them to the public domain.", color = ink)
            Word(if (licences) "Hide the font licences" else "Show the font licences", color = ink) { licences = !licences }
            if (licences) Say(remember { context.assets.open("font-licences.txt").bufferedReader().readText() }, size = 12.sp, color = ink)
        }
        val version = remember { runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() }
        Say("Version $version. Phones have to be on table version $VERSION to play together.", size = 13.sp)
    }
}

fun count(n: Int, what: String) = if (n == 1) "1 $what" else "$n ${what}s"

@Composable
fun CardsScreen(model: LudusModel, onBack: () -> Unit) {
    val ink = LocalStyle.current.onPanel.c()
    var text by rememberSaveable { mutableStateOf(model.ownCards) }
    val words = remember(text) { Words.read(text.lineSequence()) }
    Page("Your own cards", "Done", onBack) {
        Say("One card on each line. A line with a gap, typed as ___, is a prompt. Anything else is an answer.", size = 17.sp)
        Panel {
            Field(text, "Dad’s chilli\nNothing scares me like ___.", lines = 9) { text = it; model.ownCards = it }
            Say("${count(words.prompts.size, "prompt")}, ${count(words.answers.size, "answer")}", color = ink, bold = true)
        }
        Say(if (model.choices.own) "They’re mixed in at every table you play at. If someone else is hosting, their phone gets a copy for as long as the table’s open." else "“Mix in my cards” is off in Settings, so nobody will see these.", size = 15.sp)
    }
}

/** What's changed since they last opened Ludus. It only goes away when they say so, so nobody loses it to a stray tap. */
@Composable
fun NewsSheet(news: List<News>, onDone: () -> Unit) {
    val ink = LocalStyle.current.onPanel.c()
    androidx.activity.compose.BackHandler(onBack = onDone)
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f)).clickable(remember { MutableInteractionSource() }, null) {}.safeDrawingPadding().padding(16.dp), Alignment.Center) {
        Panel(Modifier.widthIn(max = 520.dp).fillMaxWidth()) {
            Title("What’s new", 28.sp, Modifier.semantics { heading() }, ink)
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), Arrangement.spacedBy(10.dp)) {
                for (one in news) {
                    Say("Version 0.2.${one.build}", Modifier.semantics { heading() }, color = ink, bold = true)
                    for (line in one.lines) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { Say("•", color = ink); Say(line, Modifier.weight(1f), color = ink) }
                }
            }
            Push("Dismiss", Modifier.fillMaxWidth(), onClick = onDone)
        }
    }
}

/** How to play, laid over whatever else is going on. */
@Composable
fun RulesSheet(game: Game, house: Set<House>, done: String, onDone: (Boolean) -> Unit) {
    val ink = LocalStyle.current.onPanel.c()
    androidx.activity.compose.BackHandler { onDone(false) }
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f)).clickable(remember { MutableInteractionSource() }, null) { onDone(false) }.safeDrawingPadding().padding(16.dp), Alignment.Center) {
        Panel(Modifier.widthIn(max = 520.dp).fillMaxWidth().clickable(remember { MutableInteractionSource() }, null) {}) {
            Title(game.title, 28.sp, Modifier.semantics { heading() }, ink)
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), Arrangement.spacedBy(10.dp)) {
                for (line in game.how) Say(line, color = ink)
                val on = game.house.filter { it in house && it != House.RUDE }
                if (on.isNotEmpty()) Say("House rules in play", color = ink, bold = true)
                for (rule in on) Say("${rule.title}: ${rule.says.replaceFirstChar { it.lowercase() }}.", color = ink)
            }
            Push(done, Modifier.fillMaxWidth()) { onDone(true) }
        }
    }
}
