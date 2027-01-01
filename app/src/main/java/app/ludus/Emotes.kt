package app.ludus

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.ludus.core.Cheers
import app.ludus.core.Emote
import app.ludus.core.Move
import app.ludus.core.Sound
import kotlinx.coroutines.delay

/** The most that anybody can have to hand, and the most that they can make. */
private const val MOST = 150
private const val MOST_MADE = 60

/** What each sound is called, and which others it goes with. */
private val SOUNDS = mapOf(
    "Rude" to mapOf(
        Sound.FART to "Fart", Sound.BURP to "Burp", Sound.RASPBERRY to "Raspberry", Sound.PHWOAR to "Wolf whistle", Sound.SPLAT to "Splat", Sound.SLURP to "Slurp", Sound.SNORE to "Snore",
        Sound.GLUG to "Glug",
    ),
    "People" to mapOf(
        Sound.HAHA to "Laugh", Sound.GIGGLE to "Giggle", Sound.MWAHAHA to "Evil laugh", Sound.OOH to "Ooh", Sound.GASP to "Gasp", Sound.SCREAM to "Scream", Sound.SOB to "Sob",
        Sound.SHOUT to "Shout", Sound.KISS to "Kiss", Sound.CLAP to "Clap", Sound.BOO to "Boo", Sound.CROWD to "Crowd cheering", Sound.SNEEZE to "Achoo", Sound.COUGH to "Cough",
    ),
    "Jokes" to mapOf(
        Sound.BADUM to "Ba-dum tss", Sound.WOMP to "Womp womp", Sound.CRICKETS to "Crickets", Sound.DOOM to "Dun dun dun", Sound.DRUMS to "Drum roll", Sound.SCRATCH to "Record scratch",
        Sound.HONK to "Honk", Sound.BOING to "Boing", Sound.SLIDE to "Slide whistle", Sound.NOPE to "Nope",
    ),
    "Music" to mapOf(
        Sound.TADA to "Ta-da", Sound.HORN to "Air horn", Sound.KAZOO to "Kazoo", Sound.VUVUZELA to "Vuvuzela", Sound.GUITAR to "Power chord", Sound.GONG to "Gong",
        Sound.BELL to "Church bell", Sound.JINGLE to "Sleigh bells", Sound.MAGIC to "Sparkle",
    ),
    "Animals" to mapOf(
        Sound.CLUCK to "Cluck", Sound.QUACK to "Quack", Sound.BARK to "Woof", Sound.MEOW to "Meow", Sound.MOO to "Moo", Sound.OINK to "Oink", Sound.BAA to "Baa", Sound.NEIGH to "Neigh",
        Sound.RIBBIT to "Ribbit", Sound.CHIRP to "Tweet", Sound.SQUEAK to "Squeak", Sound.BUZZ to "Bzzz", Sound.HISS to "Hiss", Sound.ROAR to "Roar", Sound.HOWL to "Howl",
    ),
    "Bangs and crashes" to mapOf(
        Sound.BOOM to "Bang", Sound.THUNDER to "Thunder", Sound.SMASH to "Smash", Sound.SLAP to "Slap", Sound.PUNCH to "Punch", Sound.CRUNCH to "Crunch", Sound.SPLASH to "Splash",
        Sound.WHOOSH to "Whoosh", Sound.POP to "Pop", Sound.BONE to "Bones", Sound.SPOON to "Clang",
    ),
    "Arcade" to mapOf(
        Sound.COIN to "Coin", Sound.LEVEL to "Level up", Sound.GAMEOVER to "Game over", Sound.LASER to "Pew pew", Sound.ROBOT to "Beep boop", Sound.UFO to "Flying saucer",
        Sound.BUZZER to "Buzzer", Sound.GHOST to "Woooo",
    ),
    "Out and about" to mapOf(
        Sound.SIREN to "Siren", Sound.VROOM to "Vroom", Sound.TRAIN to "Choo choo", Sound.WHISTLE to "Ref’s whistle", Sound.PHONE to "Phone", Sound.DOORBELL to "Ding dong",
        Sound.KNOCK to "Knock knock", Sound.GAVEL to "Gavel", Sound.TILL to "Ker-ching", Sound.DING to "Ding", Sound.CAMERA to "Camera", Sound.TICK to "Tick", Sound.HEART to "Heartbeat",
    ),
)
private val MOVES = mapOf(Move.FLOAT to "Float", Move.SPIN to "Spin", Move.BOUNCE to "Bounce", Move.BURST to "Burst", Move.RAIN to "Rain", Move.SLAM to "Slam")

// --- During a game ---

/** One line of the tray: six pictures, or as many shouts as there's room for. */
private fun lines(tray: List<Emote>): List<List<Emote>> {
    val (words, faces) = tray.partition { it.word }
    val rows = ArrayList<List<Emote>>(faces.chunked(6))
    var row = ArrayList<Emote>()
    for (word in words) {
        if (row.size == 4 || row.isNotEmpty() && row.sumOf { it.what.length + 4 } + word.what.length + 4 > 56) { rows += row; row = ArrayList() }
        row += word
    }
    if (row.isNotEmpty()) rows += row
    return rows
}

/** For making a scene with. Everything goes off the moment it's touched, and keeps going for as long as it's held. */
@Composable
fun Tray(model: LudusModel, modifier: Modifier, onClose: (() -> Unit)?, onChoose: () -> Unit, onShout: (Emote) -> Unit) {
    val bottom = with(LocalDensity.current) { WindowInsets.safeDrawing.getBottom(this).toDp() }
    val ink = LocalStyle.current.onPanel.c()
    val pages = remember(model.choices.tray) { lines(model.choices.tray).chunked(4) }
    var page by rememberSaveable { mutableIntStateOf(0) }
    val at = page.coerceIn(0, maxOf(0, pages.size - 1))
    if (onClose != null) {
        BackHandler(onBack = onClose)
        Box(Modifier.fillMaxSize().clickable(remember { MutableInteractionSource() }, null, onClick = onClose))
    }
    Panel(modifier.padding(8.dp, 0.dp, 8.dp, bottom + 8.dp).widthIn(max = 480.dp).fillMaxWidth().pointerInput(Unit) { awaitEachGesture { awaitFirstDown() } }, gap = 2.dp) {
        val rows = pages.getOrNull(at).orEmpty()
        for (row in rows) Row(Modifier.fillMaxWidth().height(50.dp), Arrangement.spacedBy(if (row[0].word) 6.dp else 0.dp), Alignment.CenterVertically) {
            for (e in row) if (e.word) Hammer(e, Modifier.weight(e.what.length + 6f).height(44.dp).background(ink.copy(alpha = 0.14f), RoundedCornerShape(10.dp)), onShout) { Title(e.what, 13.sp, color = ink, align = TextAlign.Center) }
            else Hammer(e, Modifier.weight(1f).height(50.dp), onShout) { Say(e.what, size = 32.sp) }
            if (!row[0].word) repeat(6 - row.size) { Spacer(Modifier.weight(1f)) }
        }
        // Every page is as tall as the first, so the arrows stay under your thumb.
        if (pages.size > 1) repeat(4 - rows.size) { Spacer(Modifier.height(50.dp)) }
        if (rows.isEmpty()) Say("You haven’t chosen any emotes.", Modifier.padding(vertical = 14.dp), color = ink)
        Row(Modifier.fillMaxWidth().height(42.dp), Arrangement.SpaceBetween, Alignment.CenterVertically) {
            if (pages.size > 1) Row(verticalAlignment = Alignment.CenterVertically) {
                Word("‹", Modifier.semantics { contentDescription = "Previous page" }, color = ink) { page = (at + pages.size - 1) % pages.size }
                Say("${at + 1} of ${pages.size}", size = 15.sp, color = ink)
                Word("›", Modifier.semantics { contentDescription = "Next page" }, color = ink) { page = (at + 1) % pages.size }
            } else Spacer(Modifier)
            Word("Choose more", color = ink, onClick = onChoose)
        }
    }
}

@Composable
private fun Hammer(what: Emote, modifier: Modifier, onShout: (Emote) -> Unit, content: @Composable () -> Unit) {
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
        }.semantics { role = Role.Button; onClick { shout(what); true } }.graphicsLayer { scaleX = sunk; scaleY = sunk },
        Alignment.Center,
    ) { content() }
}

// --- Choosing them ---

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EmotesScreen(model: LudusModel, onBack: () -> Unit) {
    val ink = LocalStyle.current.onPanel.c()
    val c = model.choices
    val pages = model.emotes
    var page by rememberSaveable { mutableStateOf(pages.keys.first()) }
    /** The one being made or changed. An empty one is new. */
    var making by remember { mutableStateOf<Emote?>(null) }
    val chosen = remember(c.tray) { c.tray.map { it.what }.toSet() }
    val full = c.tray.size >= MOST
    fun flip(e: Emote) {
        val on = e.what !in chosen
        if (on && full) return Feel.nope()
        if (on) { Feel.toggle(true); Feel.sample(e.sound) } else Feel.toggle(false)
        model.choose(c.copy(tray = if (on) c.tray + e else c.tray.filter { it.what != e.what }))
    }
    BackHandler(onBack = onBack)
    Page("Emotes", "Done", onBack) {
        Panel {
            Title("To hand", 19.sp, color = ink)
            Say(if (c.tray.isEmpty()) "Nothing yet. Tap anything below to add it." else if (full) "That’s all $MOST that will fit. Tap one to take it off." else "${count(c.tray.size, "emote")}. Tap one to take it off, or add more from below.", size = 15.sp, color = ink)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) { for (e in c.tray) Cell(e, true) { flip(e) } }
            if (c.tray != Cheers.USUAL) Word("Go back to the usual ones", color = ink) { model.choose(c.copy(tray = Cheers.USUAL)) }
        }
        Panel {
            Title("Your own", 19.sp, color = ink)
            if (c.made.isEmpty()) Say("Any words or emoji, with whatever sound and movement you like. Everyone at the table will see it.", size = 15.sp, color = ink)
            for (e in c.made) Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(8.dp), Alignment.CenterVertically) {
                Box(Modifier.weight(1f)) { Cell(e, e.what in chosen) { flip(e) } }
                Word("Change", color = ink) { making = e }
            }
            if (c.made.size < MOST_MADE) Push("Make one", Modifier.fillMaxWidth(), size = 18.sp) { making = Emote("", Sound.HAHA) }
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), Arrangement.spacedBy(8.dp)) {
            for (name in pages.keys) Push(name, kind = if (name == page) Kind.MAIN else Kind.QUIET, size = 16.sp, tall = 44.dp) { page = name }
        }
        Panel {
            val all = pages[page].orEmpty()
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Title(page, 19.sp, Modifier.weight(1f), ink)
                val every = all.all { it.what in chosen }
                Word(if (every) "Take all off" else "Add all", color = ink) { Feel.toggle(!every); model.choose(c.copy(tray = if (every) c.tray.filter { e -> all.none { it.what == e.what } } else (c.tray + all.filter { it.what !in chosen }).take(MOST))) }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) { for (e in all) Cell(e, e.what in chosen) { flip(e) } }
        }
    }
    making?.let { was -> Maker(was, onDone = { making = null }) { new ->
        making = null
        fun List<Emote>.swap() = if (new == null) filter { it.what != was.what } else map { if (it.what == was.what) new else it }.distinctBy { it.what }
        // A new one goes straight on the tray, because that's why you made it.
        val fresh = was.what.isEmpty() && new != null
        model.choose(c.copy(made = if (fresh) (c.made.filter { it.what != new!!.what } + new!!) else c.made.swap(), tray = if (fresh) (c.tray.filter { it.what != new!!.what } + new!!).takeLast(MOST) else c.tray.swap()))
    } }
}

@Composable
private fun Cell(e: Emote, on: Boolean, onFlip: () -> Unit) {
    val ink = LocalStyle.current.onPanel.c()
    val size by animateFloatAsState(if (on) 1f else 0.86f, spring(0.35f, 700f), label = "cell")
    Box(
        Modifier.defaultMinSize(48.dp, 48.dp).toggleable(on, remember { MutableInteractionSource() }, null, role = Role.Checkbox) { onFlip() }
            .background(ink.copy(alpha = if (on) 0.24f else if (e.word) 0.07f else 0f), RoundedCornerShape(12.dp)).padding(horizontal = if (e.word) 12.dp else 4.dp),
        Alignment.Center,
    ) { if (e.word) Say(e.what, size = 16.sp, color = ink, bold = on) else Say(e.what, Modifier.graphicsLayer { scaleX = size; scaleY = size; alpha = if (on) 1f else 0.72f }, size = 31.sp) }
}

/** Where you make your own. [onSave] gets null if it's to be thrown away. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Maker(was: Emote, onDone: () -> Unit, onSave: (Emote?) -> Unit) {
    val style = LocalStyle.current
    val ink = style.onPanel.c()
    val d = LocalDensity.current.density
    var what by rememberSaveable { mutableStateOf(was.what) }
    var sound by rememberSaveable { mutableStateOf(was.sound) }
    var move by rememberSaveable { mutableStateOf(was.move) }
    val made = remember(what, sound, move) { Emote(what, sound, move).tidy() }
    val fx = remember(style) { Effects(style, d) }
    val cries = remember(style) { Cries(fx, style, d) }
    var n by remember { mutableIntStateOf(0) }
    var tried by remember { mutableLongStateOf(0L) }
    var frame by remember { mutableLongStateOf(0L) }
    fun go() {
        val e = made ?: return
        val now = System.currentTimeMillis()
        n = if (now - tried > 1_300) 1 else n + 1
        tried = now
        cries.add(e, 40 * d, 120 * d, true, n, !stillness)
        Feel.cheer(e.sound, true, false)
    }
    BackHandler(onBack = onDone)
    LaunchedEffect(style) {
        var last = 0L
        while (true) withInfiniteAnimationFrameNanos { now -> if (last > 0) { val dt = ((now - last) / 1e9f).coerceAtMost(0.05f); if (!cries.quiet || !fx.quiet) { cries.step(dt); fx.step(dt); frame = now } }; last = now }
    }
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f)).clickable(remember { MutableInteractionSource() }, null, onClick = onDone).safeDrawingPadding().imePadding().padding(14.dp), Alignment.Center) {
        Panel(Modifier.widthIn(max = 460.dp).fillMaxWidth().clickable(remember { MutableInteractionSource() }, null) {}) {
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()), Arrangement.spacedBy(12.dp)) {
                Title(if (was.what.isEmpty()) "Make an emote" else "Change this one", 24.sp, color = ink)
                Box(
                    Modifier.fillMaxWidth().height(150.dp).clipToBounds().background(style.table.c(), RoundedCornerShape(14.dp)).pointerInput(made) { awaitEachGesture { awaitFirstDown(); go() } }.semantics { role = Role.Button; contentDescription = "Try it"; onClick { go(); true } },
                    Alignment.Center,
                ) {
                    Say(if (made == null) "Type something first" else "Tap here to try it", Modifier.graphicsLayer { alpha = 0.7f }, color = style.chalk.c())
                    Canvas(Modifier.fillMaxSize()) { frame; cries.size(size.width, size.height); drawIntoCanvas { fx.drawWaves(it.nativeCanvas); fx.drawSpecks(it.nativeCanvas); cries.draw(it.nativeCanvas) } }
                }
                Field(what, "Words, or emoji from your keyboard") { what = it.take(100) }
                if (made != null && made.what != what.trim()) Say("Only the first part fits: “${made.what}”", size = 14.sp, color = ink)
                Title("How it moves", 17.sp, color = ink)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { for ((value, name) in MOVES) Chip(name, move == value) { move = value; go() } }
                Title("What it sounds like", 17.sp, color = ink)
                Chip("Silent", sound == Sound.NONE) { sound = Sound.NONE }
                for ((group, sounds) in SOUNDS) {
                    Say(group, size = 15.sp, color = ink)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) { for ((value, name) in sounds) Chip(name, sound == value) { sound = value; Feel.sample(value) } }
                }
            }
            Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
                if (was.what.isNotEmpty()) Push("Delete", Modifier.weight(1f), Kind.QUIET, 18.sp) { onSave(null) } else Push("Cancel", Modifier.weight(1f), Kind.QUIET, 18.sp, onClick = onDone)
                Push("Save", Modifier.weight(1f), size = 18.sp, enabled = made != null) { onSave(made) }
            }
        }
    }
}

@Composable
private fun Chip(name: String, on: Boolean, onPick: () -> Unit) {
    val s = LocalStyle.current
    val ink = s.onPanel.c()
    Box(
        Modifier.defaultMinSize(minHeight = 46.dp).toggleable(on, remember { MutableInteractionSource() }, null, role = Role.RadioButton) { onPick() }.background(ink.copy(alpha = if (on) 1f else 0.13f), RoundedCornerShape(10.dp)).padding(horizontal = 14.dp),
        Alignment.Center,
    ) { Say(name, size = 16.sp, bold = on, color = if (on) s.panel.c() else ink) }
}
