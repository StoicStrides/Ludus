package app.ludus

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.BlendMode
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.ludus.core.Act
import app.ludus.core.Ask
import app.ludus.core.Beat
import app.ludus.core.Card
import app.ludus.core.Clock
import app.ludus.core.Do
import app.ludus.core.Face
import app.ludus.core.Fx
import app.ludus.core.Emote
import app.ludus.core.Game
import app.ludus.core.Guise
import app.ludus.core.House
import app.ludus.core.Mark
import app.ludus.core.Pack
import app.ludus.core.Riot
import app.ludus.core.Show
import app.ludus.core.Together
import app.ludus.core.Trick
import app.ludus.core.View
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/** One number on a spring. */
class Spring(var at: Float) {
    var to = at
    var v = 0f
    fun step(dt: Float, k: Float, damp: Float) {
        v += ((to - at) * k - v * 2 * sqrt(k) * damp) * dt
        at += v * dt
    }
    fun snap(x: Float) { at = x; to = x; v = 0f }
    val still: Boolean get() = abs(to - at) < 0.4f && abs(v) < 4f
    /** Whether it's further than [least] from where it's going, or on its way past. */
    fun moves(least: Float) = abs(to - at) > least || abs(v) > least * 10
}

/** Something to be read out, or pressed by someone who can't see the table. */
data class Spot(val id: Int, val says: String, val box: RectF, val playable: Boolean, val picked: Boolean)

/**
 * The table, and everything on it. It's told what the host says is true, and works out how to get there: every card
 * has a place it belongs, and a spring that pulls it there. Nothing jumps, so you can follow a card from someone's
 * hand to the pile. Everything here happens on the main thread.
 */
class Stage(private val shelf: Shelf, val d: Float) {
    enum class Zone { DECK, PILE, HAND, UP, DOWN, ANSWER, SEAT }

    private class Sprite(val id: Int, x: Float, y: Float, scale: Float) {
        var face = Face.Back
        var text: String? = null
        val x = Spring(x); val y = Spring(y); val turn = Spring(0f); val size = Spring(scale); val flip = Spring(0f); val lift = Spring(0f)
        var z = 0f
        /** Where it comes in the drawing order, for one frame. */
        var rank = 0f
        var zone = Zone.DECK
        var owner = -1
        var flying = false
        /** How long it waits before it sets off. */
        var wait = 0f
        var dim = false
        var glow = false
        /** Where one of your own cards lies when nobody's touching it, which is what a finger is aiming at. */
        var restX = 0f; var restY = 0f; var restTurn = 0f; var restSize = 1f; var restZ = 0f
        var burning = -1f
        /** Going somewhere to disappear. */
        var leaving = false
        var age = 0f
        /** When this side of it was first wanted, if it hadn't been painted yet. */
        var blankAt = -1f
        val seed = (id * 7919 % 1000) / 1000f
    }

    private class Guy(val place: Int) {
        var x = 0f; var y = 0f; var r = 1f
        val jump = Spring(0f); val squash = Spring(0f)
        val kept = Kept()
        var mood = Mood.CALM; var moodFor = 0f
        var blink = Random.nextFloat() * 4
    }

    private class Flyer(val what: Int, val x0: Float, val y0: Float, val x1: Float, val y1: Float, val at: Int, val spin: Float) { var t = 0f }
    private class Splat(val what: String, val x: Float, val y: Float, val turn: Float) { var age = 0f }
    private class Spoon(x: Float, y: Float) {
        val x = Spring(x); val y = Spring(y); val turn = Spring(Random.nextFloat() * 200 - 100); val size = Spring(1f)
        /** Who has it, or -1. */
        var owner = -1
    }

    /** Somebody making a scene. */
    private class Fuss { var n = 0; var at = 0f; var what = "" }

    private class Ghost(val sprite: Bitmap, var x: Float, var y: Float, var vx: Float, var vy: Float)

    // --- What the app sets ---

    var style: Style = Style.of(Look.CLASSIC, shelf)
        private set
    private lateinit var art: CardArt
    private lateinit var backdrop: Backdrop
    private lateinit var scene: Scene
    lateinit var fx: Effects
    private lateinit var cries: Cries
        private set
    private lateinit var stamps: Stamps
    private val burning = Burning()
    private val halos = Halos()
    var full = true
        set(value) { field = value; if (this::fx.isInitialized) fx.full = value }
    /** Android's "Remove animations" is on. Then everything simply appears where it belongs. */
    var still = false
    var tiltX = 0f
    var tiltY = 0f

    var onAct: (Act) -> Unit = {}
    /** These cards need something else to be chosen before they can be played. */
    var onAsk: (List<Int>, Ask) -> Unit = { _, _ -> }
    var onSeat: (Int) -> Unit = {}
    /** Whether you want to see what everybody else is shouting. */
    var hearOthers = true

    // --- What the app reads ---

    /** The cards that are picked, for the Play button. */
    var picked by mutableStateOf(emptyList<Int>())
        private set
    var spots by mutableStateOf(emptyList<Spot>())
        private set
    /** Where the buttons go: how far up from the bottom their middle is, and where the words above them are. */
    var buttonsY by mutableStateOf(0f)
        private set
    var lineY by mutableStateOf(0f)
        private set
    var hint by mutableStateOf<String?>(null)
        private set
    /** When you're the judge, the answer that you've got your eye on, or -1. */
    var favourite by mutableStateOf(-1)
        private set
    /** You've grabbed a spoon, but the host hasn't heard yet. */
    var grabbed by mutableStateOf(false)
        private set

    // --- The table ---

    var w = 0f; private set
    var h = 0f; private set
    private var top = 0f
    private var bottom = 0f
    private var cw = 0f
    private var ch = 0f
    private var time = 0f
    private var view: View? = null
    private var show: Show? = null
    private var house: Set<House> = emptySet()
    private val sprites = LinkedHashMap<Int, Sprite>()
    private val order = ArrayList<Sprite>()
    private val guys = HashMap<Int, Guy>()
    private val later = ArrayList<Pair<Float, () -> Unit>>()
    private val zoom = Spring(1f)
    private val ring = Spring(0f)
    private var wash = Color.WHITE
    private var washed = 0f
    private val flyers = ArrayList<Flyer>()
    private val splats = ArrayList<Splat>()
    private var cascade: Bitmap? = null
    private val ghosts = ArrayList<Ghost>()
    private var ghostWait = 0f
    private var ghostLeft = 0

    private val bombX = Spring(0f); private val bombY = Spring(0f); private val bombSize = Spring(0f)
    private var tickAt = 0f
    private var throb = 0f
    private val spoons = ArrayList<Spoon>()
    private var spoonAt = 0L
    /** Someone grabbed at nothing, so what comes next is their own fault. */
    private var falseAlarm = false
    private val fusses = HashMap<String, Fuss>()
    private var gavel = -1f
    private var gold = 0f
    /** The answer that was turned over last. */
    private var lastOpened = -1

    private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val pen = Paint(Paint.ANTI_ALIAS_FLAG)
    private val box = RectF()
    private val dimmer = ColorMatrixColorFilter(ColorMatrix(floatArrayOf(0.62f, 0f, 0f, 0f, 0f, 0f, 0.62f, 0f, 0f, 0f, 0f, 0f, 0.66f, 0f, 0f, 0f, 0f, 0f, 1f, 0f)))

    fun size(w: Float, h: Float, top: Float, bottom: Float) {
        if (w == this.w && h == this.h && top == this.top && bottom == this.bottom) return
        this.w = w; this.h = h; this.top = top; this.bottom = bottom
        cw = min(w * 0.2f, h * 0.094f); ch = cw * CardArt.TALL
        dress(style, force = true)
        aim(jump = true)
    }

    fun dress(style: Style, force: Boolean = false) {
        if (!force && this::art.isInitialized && style.look == this.style.look) return
        this.style = style
        fx = Effects(style, d).also { it.full = full }
        stamps = Stamps(fx, style, d)
        cries = Cries(fx, style, d, stamps).also { it.size(w, h) }
        backdrop = Backdrop(style)
        scene = Scene(style); set(jump = true)
        if (cw > 0) {
            if (this::art.isInitialized) art.rest()
            art = CardArt(shelf, style, (cw * 1.25f).toInt().coerceAtLeast(40))
            show?.let(::warm)
        }
        Feel.look = style.look
    }

    /** Tells the background how the game's going. */
    private fun set(jump: Boolean = false) { if (this::scene.isInitialized) scene.aim(show, show?.turn?.takeIf { it >= 0 }?.let(::guyColor) ?: scene.hue, jump || still) }

    /** Paints a game's cards before they're needed, off the main thread. */
    private fun warm(s: Show) {
        if (!this::art.isInitialized || still) return
        val pack = s.places.firstNotNullOfOrNull { p -> (p.hand + p.up).firstOrNull { canSee(it) } }?.face?.pack ?: s.pile.lastOrNull(::canSee)?.face?.pack ?: if (s.game == Game.SNAP) Pack.PLAIN else return
        art.warm(when (pack) {
            Pack.PLAIN -> (8..59).map(::Face)
            Pack.RIOT -> (0..3).flatMap { c -> (0..Riot.TWO).map { Face.riot(c, it) } } + listOf(Riot.WILD, Riot.FOUR).map { Face.riot(Face.WILD_COLOUR, it) }
            Pack.FUSE -> Trick.entries.map(Face::of)
            else -> return
        }.iterator())
    }

    /** What to draw for a card. Its front might still be being painted when it starts to turn over, and then the back has to do for a moment. */
    private fun picture(sp: Sprite): Bitmap {
        art.ready(sp.face, sp.text)?.let { sp.blankAt = -1f; return it }
        if (still) return art.front(sp.face, sp.text)
        if (sp.blankAt < 0) { sp.blankAt = time; art.ask(sp.face, sp.text) }
        return if (time - sp.blankAt < 0.35f) art.back else art.front(sp.face, sp.text)
    }

    private fun after(seconds: Float, what: () -> Unit) { if (still) what() else later += (time + seconds) to what }

    // --- Where people sit ---

    private var others: List<Int> = emptyList()
    private fun others(s: Show): List<Int> { val n = s.places.size; return if (s.me < 0) s.places.indices.toList() else (1 until n).map { (s.me + it) % n } }

    private fun guy(place: Int) = guys.getOrPut(place) { Guy(place) }

    /** Where things to do with a player happen. */
    private fun at(place: Int): Pair<Float, Float> = if (place == show?.me || place < 0) w / 2 to h - bottom - ch * 1.3f else guy(place).let { it.x to it.y }

    /** Where you are yourself: by the words above your cards. */
    private val myX: Float get() = 29 * d
    private val pileX: Float get() = if (hasDeck && !pond) w / 2 + cw * 0.68f else w / 2
    private val pileY: Float get() = when (show?.game) {
        Game.TASTE -> top + 134 * d + ch * 0.95f
        Game.SNAP -> h * 0.43f
        Game.FUSE -> h * 0.4f
        Game.SHITHEAD -> h * 0.435f
        Game.MAID -> top + 226 * d + ch * 0.36f
        Game.FISH -> h * 0.42f
        Game.SPOONS -> h * 0.4f
        else -> h * 0.45f
    }
    private val pond: Boolean get() = show?.game == Game.FISH
    private val deckX: Float get() = if (pond) w / 2 else w / 2 - cw * 0.78f
    private val hasDeck: Boolean get() = when (show?.game) { Game.SHITHEAD, Game.RIOT, Game.FUSE, Game.FISH -> true; else -> false }
    /** Whether your finger is choosing from someone else's hand. */
    private fun picking(s: Show) = s.game == Game.MAID && s.turn == s.me && s.me >= 0 && s.target >= 0
    private val wordsY: Float get() = if (show?.game == Game.TASTE) h * 0.5f else pileY + ch * 0.62f

    // --- What's true now ---

    fun show(next: View) {
        val before = show
        val after = next.show
        // The next game starts from nothing, even if it's the same one again. That also clears up after a win.
        val fresh = before == null || after == null || before.game != after.game || before.places.size != after.places.size || before.over && !after.over
        view = next
        show = after
        others = after?.let(::others).orEmpty()
        clockAt = time
        if (scold != null && before?.turn != after?.turn) scold = null
        house = next.house
        next.beats.forEach(scene::happen); set(jump = before == null && after != null && !fresh)
        if (after == null) {
            sprites.clear(); order.clear(); picked = emptyList(); spots = emptyList(); hint = null
            fx.clear(); later.clear(); endCascade(); guys.clear(); clearProps()
            return
        }
        if (fresh) { sprites.clear(); picked = emptyList(); fx.clear(); later.clear(); endCascade(); guys.clear(); bombSize.snap(0f); clearProps(); warm(after) }
        // Nobody's been looking, because the app's been in the background. It'd be no good showing it all at once when they come back.
        if (steppedAt > 0 && SystemClock.uptimeMillis() - steppedAt > 2_000) { later.clear(); fx.clear(); cries.clear(); flyers.clear(); return aim(jump = true) }
        if (after.round != before?.round || !after.judging) { favourite = -1; if (!after.judging) lastOpened = -1 }
        if (after.game == Game.SPOONS && after.buttons.isNotEmpty() && after.round != before?.round) grabbed = false
        next.beats.lastOrNull { it.fx == Fx.REVEAL }?.let { b -> lastOpened = b.n; after(2.4f) { if (lastOpened == b.n) { lastOpened = -1; aim() } } }
        if (after.over && before?.over == false) later.clear()
        aim(beats = next.beats, before = before.takeUnless { fresh })
        for (beat in next.beats) happen(beat, before)
        for (toss in next.tosses) fly(toss.from, toss.to, toss.what)
        val judge = after.game == Game.TASTE && after.turn == after.me && after.me >= 0 && !after.over
        if (judge && (fresh || before?.turn != after.turn)) appoint()
        if (after.game == Game.MAID && after.me >= 0) {
            if (after.target == after.me && after.pointing != 0 && after.pointing != before?.pointing) { Feel.touched(); sprites[after.pointing]?.let { it.turn.v += (Random.nextFloat() - 0.5f) * 260 } }
            val had = before?.mine?.hand.orEmpty().any { it.face == Face.Joker }; val has = after.mine?.hand.orEmpty().any { it.face == Face.Joker }
            // Only this phone knows, so it only whispers.
            if (!fresh && has && !had) { Feel.secret(); fx.pop(w / 2, h - bottom - ch * 1.5f, "Oh no. Act natural", style.bad, 24f) }
            if (!fresh && had && !has && !after.over) { Feel.relief(); fx.pop(w / 2, h - bottom - ch * 1.5f, "It’s gone!", style.good, 28f) }
        }
        if (after.turn == after.me && after.me >= 0 && !after.over && before?.turn != after.turn && after.game != Game.SNAP && !judge) Feel.yourGo()
    }

    private fun clearProps() { spoons.clear(); cries.clear(); fusses.clear(); gavel = -1f; gold = 0f; favourite = -1; grabbed = false; lastOpened = -1 }

    /** Nobody should have to be told twice that they're the judge. */
    private fun appoint() {
        gavel = 0f
        after(0.34f) { Feel.gavel(); fx.shake(9f); fx.wave(w / 2, h * 0.53f, GOLD[0], 260f, 0.5f, 12f) }
        after(0.62f) { fx.shake(13f); fx.wave(w / 2, h * 0.53f, GOLD[1], 380f, 0.6f, 16f); fx.burst(Bit.SPARK, 40, w / 2, h * 0.53f, GOLD, 520f, 0.8f, 3f, 60f, 500f) }
        fx.banner("You’re the judge!", if (style.pale) style.good else GOLD[0], h * 0.31f, under = "Order! Order!", hold = 1.9f)
    }

    private fun canSee(c: Card) = c.face != Face.Back

    /** Gives every card its place. */
    private fun aim(beats: List<Beat> = emptyList(), before: Show? = null, jump: Boolean = false) {
        val s = show ?: return
        if (w == 0f) return
        val seen = HashSet<Int>()
        val dealt = beats.any { it.fx == Fx.DEAL || it.fx == Fx.ROUND }
        var moved = 0

        fun put(c: Card, zone: Zone, owner: Int, x: Float, y: Float, turn: Float, size: Float, z: Float, text: String? = null) {
            seen += c.id
            val new = c.id !in sprites
            val sp = sprites.getOrPut(c.id) {
                val (sx, sy) = when {
                    beats.any { it.fx == Fx.FLIP } -> beats.first { it.fx == Fx.FLIP }.who.let { if (it == s.me) w / 2 to h - bottom - 190 * d else guy(it).run { this.x to this.y + 60 * d } }
                    before != null && zone != Zone.PILE && before.pile.any { it.id == c.id } -> pileX to pileY
                    s.game == Game.TASTE -> if (zone == Zone.PILE) w / 2 to -ch else if (zone == Zone.ANSWER) w / 2 to top + 60 * d else w / 2 to h + ch
                    hasDeck -> deckX to pileY
                    else -> w / 2 to pileY
                }
                Sprite(c.id, sx, sy, if (hasDeck) 1f else 0.8f)
            }
            if (canSee(c)) { sp.face = c.face; sp.text = text }
            val goes = new || sp.zone != zone || sp.owner != owner
            if (goes) {
                sp.flying = true
                sp.age = 0f
                if (before != null || dealt) {
                    sp.wait = if (dealt && !still) (moved % (s.places.size * 3 + 1)) * 0.028f + (moved / (s.places.size * 3 + 1)) * 0.1f else moved * 0.022f
                    moved++
                }
            }
            sp.zone = zone; sp.owner = owner
            sp.x.to = x; sp.y.to = y; sp.turn.to = turn; sp.size.to = size
            sp.flip.to = if (canSee(c)) 1f else 0f
            sp.z = z
            if (jump || still) { sp.x.snap(x); sp.y.snap(y); sp.turn.snap(turn); sp.size.snap(size); sp.flip.snap(sp.flip.to); sp.wait = 0f; sp.flying = false }
        }

        seats(s)
        pile(s) { c, x, y, turn, size, z -> put(c, Zone.PILE, -1, x, y, turn, size, z, s.texts[c.id]) }
        for (place in others) {
            val g = guy(place)
            val one = s.places[place]
            val mini = 0.3f
            val room = min(w / others.size - 14 * d, 78 * d)
            val handY = g.y + g.r + 21 * d + ch * mini / 2
            if (place == s.target && picking(s)) fan(s, one.hand, place, ::put)
            else if (s.game != Game.TASTE) one.hand.forEachIndexed { i, c ->
                val n = one.hand.size
                val up = s.game == Game.MAID && c.id == s.pointing && place == s.target
                val gap = if (n > 1) min(cw * mini * 0.5f, (room - cw * mini) / (n - 1)) else 0f
                val k = i - (n - 1) / 2f
                val open = s.over && canSee(c)
                put(c, Zone.HAND, place, g.x + k * gap, handY + abs(k) * abs(k) * 0.16f * d * min(1f, 6f / n) - if (up) 9 * d else 0f, (k * 5f * min(1f, 7f / n)), if (up) mini * 1.3f else if (open) mini * 1.1f else mini, 10f + i + if (up) 50 else 0)
            }
            // With a full table there's less room for each of them.
            val fit = min(1f, (w / others.size - 5 * d) / (cw * 1.05f))
            val step = min(cw * 0.35f * fit, if (one.up.size > 1) (w / others.size - 8 * d - cw * 0.33f * fit) / (one.up.size - 1) else 0f)
            one.up.forEachIndexed { i, c -> put(c, Zone.UP, place, g.x + (i - (one.up.size - 1) / 2f) * step, handY + ch * 0.39f, 0f, 0.33f * fit, 9f + i * 0.1f) }
            one.down.forEachIndexed { i, c -> put(c, Zone.DOWN, place, g.x + (i - (one.down.size - 1) / 2f) * cw * 0.35f * fit, handY + ch * 0.39f + 4 * d, 0f, 0.33f * fit, 8f + i * 0.1f) }
        }
        val list = ArrayList<Spot>()
        if (s.mine == null) { buttonsY = bottom + TRAY * d; lineY = h - bottom - (TRAY + 24) * d }
        s.mine?.let { mine(s, it, ::put, list) }
        answers(s, ::put, list)
        if (picking(s)) s.places[s.target].hand.forEachIndexed { i, c -> sprites[c.id]?.let { sp -> list += Spot(c.id, "card ${i + 1} of ${name(s.target)}’s ${s.places[s.target].hand.size}", RectF(sp.restX - cw / 2, sp.restY - ch / 2, sp.restX + cw / 2, sp.restY + ch / 2), true, c.id in picked) } }
        aimSpoons(s, beats, jump)

        // Whatever isn't on the table any more has to go somewhere.
        val burned = beats.any { it.fx == Fx.BURN }
        val snapped = beats.none { it.fx == Fx.SNAP } && s.game == Game.SNAP
        val winner = s.places.indices.maxByOrNull { s.places[it].stack - (before?.places?.getOrNull(it)?.stack ?: 0) } ?: 0
        var gone = 0
        for (sp in sprites.values.toList()) {
            if (sp.id in seen || sp.leaving || sp.burning >= 0) continue
            when {
                still || jump -> sprites.remove(sp.id)
                burned && sp.zone == Zone.PILE -> { sp.burning = 0f; sp.wait = gone++ * 0.03f }
                // Further down a pile than anyone can see.
                sp.zone == Zone.PILE && s.pile.isNotEmpty() && !snapped -> sprites.remove(sp.id)
                else -> {
                    sp.leaving = true; sp.age = 0f; sp.wait = min(gone++ * 0.012f, 0.3f)
                    val (tx, ty) = when {
                        s.game == Game.SNAP -> if (winner == s.me) w / 2 to h - bottom - 190 * d else guy(winner).run { x to y + 60 * d }
                        s.game == Game.FISH && sp.owner >= 0 -> { sp.size.to = 0.33f; if (sp.owner == s.me) w / 2 to lineY + 30 * d else guy(sp.owner).run { x to y + r + 21 * d + ch * 0.54f } }
                        s.game == Game.TASTE -> if (sp.zone == Zone.HAND) w / 2 to h + ch * 2 else -cw * 2 to h * 0.3f
                        beats.any { it.fx == Fx.CLEAR } -> w + cw * 1.4f to pileY - ch * 0.4f
                        hasDeck -> deckX to pileY
                        else -> w / 2 to -ch * 2
                    }
                    sp.x.to = tx + (Random.nextFloat() - 0.5f) * cw * 0.3f; sp.y.to = ty; sp.turn.to = (Random.nextFloat() - 0.5f) * 90; sp.flip.to = 0f
                    if (s.game == Game.SNAP || hasDeck) sp.size.to = 0.35f
                    // They go down on the table, where everybody can see what they were.
                    if (s.game == Game.MAID || s.game == Game.FISH) sp.flip.to = sp.flip.at
                }
            }
        }
        picked = picked.filter { goes(s, it) }
        spots = list
        aimBomb(s, jump)
        val one = picked.singleOrNull()?.let { id -> s.mine?.hand?.firstOrNull { it.id == id } }?.face
        hint = when {
            scold != null -> scold
            one == null -> null
            s.game == Game.FUSE -> one.takeIf { it.pack == Pack.FUSE }?.trick?.says
            s.game == Game.FISH && s.asks.isNotEmpty() -> "Tap who to ask for ${Face.many(one.rank)}"
            else -> null
        }
    }

    private fun seats(s: Show) {
        val n = others.size.coerceAtLeast(1)
        others.forEachIndexed { i, place ->
            val g = guy(place)
            g.x = w * (i + 0.5f) / n
            val off = (g.x - w / 2) / (w / 2)
            g.r = min(22 * d, w / n * 0.28f)
            g.y = top + 84 * d + off * off * 12 * d * if (n > 2) 1 else 0
        }
    }

    private fun jitter(id: Int, k: Int) = ((id * 7331 + k * 977) % 1000) / 1000f - 0.5f

    private fun pile(s: Show, put: (Card, Float, Float, Float, Float, Float) -> Unit) {
        val x = pileX; val y = pileY
        val n = s.pile.size
        if (s.game == Game.SEVENS) { for (c in s.pile) slot(s, c.face).let { (sx, sy) -> put(c, sx, sy, jitter(c.id, 3) * 2.4f, sevenSize(s), 100f + low(c.face)) }; return }
        // Nobody can see any further down than this.
        for (i in (n - if (s.game == Game.CHEAT || s.game == Game.PRESIDENT) 18 else 12).coerceAtLeast(0) until n) {
            val c = s.pile[i]
            val back = n - 1 - i
            when (s.game) {
                Game.TASTE -> put(c, x, y, -2f, 1.75f, 100f)
                Game.MAID -> put(c, x + (i - (n - 1) / 2f) * cw * 0.36f + if (i % 2 == 0) cw * 0.07f else 0f, y + jitter(c.id, 2) * 8 * d, jitter(c.id, 3) * 12, 0.72f, 100f + i)
                Game.SNAP -> put(c, x + jitter(c.id, 1) * 26 * d, y + jitter(c.id, 2) * 22 * d, jitter(c.id, 3) * 34, 1.75f, 100f + i)
                Game.CHEAT, Game.PRESIDENT -> {
                    // The ones that were just played lie side by side.
                    val group = if (s.game == Game.CHEAT) s.owed else s.need
                    val open = s.game == Game.CHEAT && s.pile.lastOrNull()?.let(::canSee) == true
                    if (back < group) {
                        val k = (group - 1) / 2f - back
                        put(c, x + k * cw * if (open) 1.02f else 0.44f, y + if (open) -ch * 0.1f else 0f, k * if (open) 3f else 7f, if (open) 1.12f else 1f, 100f + i)
                    } else put(c, x + jitter(c.id, 1) * 38 * d, y + jitter(c.id, 2) * 26 * d, jitter(c.id, 3) * 70, 0.94f, 100f + i)
                }
                else -> {
                    // Several of the same rank stay fanned out, so that you can count them.
                    var run = 0
                    if (s.game == Game.SHITHEAD) while (run < 4 && s.pile.getOrNull(n - 1 - run)?.face?.rank == s.pile.last().face.rank) run++
                    val k = if (back < run) (run - 1) / 2f - back else 0f
                    val ghost = s.game == Game.SHITHEAD && c.face.rank == 8 && House.GHOSTS in house
                    put(c, x + jitter(c.id, 1) * 12 * d + k * cw * 0.3f, y + jitter(c.id, 2) * 10 * d + if (ghost) ch * 0.16f else 0f, jitter(c.id, 3) * 18 + k * 5, 1.1f, 100f + i)
                }
            }
        }
    }

    // --- Sevens is laid out in four columns, with the aces at the top and the kings at the bottom ---

    private fun low(face: Face) = if (face.rank == 14) 1 else face.rank
    private fun sevenTop(s: Show) = guy(others.firstOrNull() ?: 0).let { g -> top + 96 * d + g.r + 21 * d + ch * 0.36f }
    private fun sevenRoom(s: Show): Float {
        val n = s.mine?.hand?.size ?: 0
        val under = if (n == 0) 90 * d else ch * (if (n <= 5) 1.12f else 1f) + (rows(n) - 1) * ch * 0.4f + 112 * d
        return h - bottom - under - sevenTop(s)
    }
    private fun sevenSize(s: Show) = min(0.8f, min((w / 4 - 14 * d) / cw, sevenRoom(s) * 0.3f / ch))
    private fun slot(s: Show, face: Face): Pair<Float, Float> {
        val high = ch * sevenSize(s)
        val step = min((sevenRoom(s) - high) / 12, high * 0.5f)
        val spare = sevenRoom(s) - high - step * 12
        return w * (face.suit.ordinal + 0.5f) / 4 * 0.94f + w * 0.03f to sevenTop(s) + spare / 2 + high / 2 + (low(face) - 1) * step
    }

    /** Someone else's cards, held out for you to take one. */
    private fun fan(s: Show, cards: List<Card>, owner: Int, put: (Card, Zone, Int, Float, Float, Float, Float, Float, String?) -> Unit) {
        val n = cards.size
        val size = 1.12f
        val y = pileY + ch * 1.24f
        val gap = if (n > 1) min(cw * size * 0.8f, (w - cw * size - 18 * d) / (n - 1)) else 0f
        val bend = min(1f, 7f / n)
        cards.forEachIndexed { i, c ->
            val k = i - (n - 1) / 2f
            val over = c.id == hover || hover == 0 && c.id in picked
            val x = w / 2 + k * gap; val cy = y - k * k * 1.1f * d * bend * bend
            put(c, Zone.HAND, owner, x, cy + if (over) 26 * d else 0f, -k * 3f * bend, size * if (over) 1.1f else 1f, 390f + i * 0.1f + if (over) 60 else 0, null)
            sprites[c.id]?.let { it.dim = false; it.glow = true }
            rest(c.id, x, cy, -k * 3f * bend, size, 390f + i * 0.1f)
        }
    }

    private fun aimSpoons(s: Show, beats: List<Beat>, jump: Boolean) {
        if (s.spoons < 0) { spoons.clear(); return }
        val held = s.places.indices.filter { s.places[it].mark == Mark.GRABBED }
        for (b in beats) if (b.fx == Fx.SPOON || b.fx == Fx.GRABBED) spoons.firstOrNull { it.owner < 0 }?.let { it.owner = b.who; it.size.v += 6f }
        if (held.isEmpty()) spoons.forEach { it.owner = -1 }
        while (spoons.count { it.owner < 0 } > s.spoons) spoons.remove(spoons.last { it.owner < 0 })
        while (spoons.count { it.owner < 0 } < s.spoons) spoons += Spoon(w / 2 + (Random.nextFloat() - 0.5f) * w, -90 * d)
        val free = spoons.filter { it.owner < 0 }
        free.forEachIndexed { i, sp ->
            val a = (360f * i / free.size + 18).let { Math.toRadians(it.toDouble()) }
            val far = if (free.size == 1) 0f else (28 + free.size * 7) * d
            sp.x.to = w / 2 + far * sin(a).toFloat(); sp.y.to = pileY - far * cos(a).toFloat()
            sp.turn.to = if (free.size == 1) 24f else 360f * i / free.size + 18; sp.size.to = 1f
        }
        for (sp in spoons) if (sp.owner >= 0) { val (x, y) = if (sp.owner == s.me) myX + 34 * d to lineY - 26 * d else guy(sp.owner).let { it.x + it.r * 0.9f to it.y - 4 * d }; sp.x.to = x; sp.y.to = y; sp.turn.to = 28f; sp.size.to = if (sp.owner == s.me) 0.7f else 0.55f }
        if (jump || still) for (sp in spoons) { sp.x.snap(sp.x.to); sp.y.snap(sp.y.to); sp.turn.snap(sp.turn.to); sp.size.snap(sp.size.to) }
    }

    /** How many rows a hand needs, so that enough of every card shows for a thumb to land on. */
    private fun rows(n: Int) = ceil(n / 7f).toInt().coerceIn(1, 4)

    private fun rest(id: Int, x: Float, y: Float, turn: Float, size: Float, z: Float) = sprites[id]?.let { it.restX = x; it.restY = y + if (it.dim) LOW * d else 0f; it.restTurn = turn; it.restSize = size; it.restZ = z }

    private fun mine(s: Show, me: app.ludus.core.Place, put: (Card, Zone, Int, Float, Float, Float, Float, Float, String?) -> Unit, list: MutableList<Spot>) {
        val floor = h - bottom - 12 * d
        if (s.game == Game.TASTE) return grid(s, me, put, list)
        if (s.game == Game.SNAP) { buttonsY = bottom + 92 * d; lineY = pileY + ch * 1.35f; return }
        val n = me.hand.size
        val rows = rows(n)
        val per = ceil(n / rows.toFloat()).toInt().coerceAtLeast(1)
        val big = if (n in 1..5) 1.12f else 1f
        val rise = ch * 0.4f
        val base = floor - ch * big / 2
        me.hand.forEachIndexed { i, c ->
            val row = i / per
            val inRow = min(per, n - row * per)
            val k = i % per - (inRow - 1) / 2f
            val gap = if (inRow > 1) min(cw * big * 0.86f, (w - cw * big - 14 * d) / (inRow - 1)) else 0f
            val on = c.id in picked || s.game == Game.SPOONS && c.id == s.pointing
            val poked = s.game == Game.MAID && s.target == s.me && c.id == s.pointing
            val over = c.id == hover
            // The ones on either side make room for the one under your finger.
            val hi = me.hand.indexOfFirst { it.id == hover }
            val push = if (hover != 0 && hi / per == row && hi >= 0 && !over) (if (i > hi) 1 else -1) * cw * 0.42f * (1f - gap / cw).coerceIn(0f, 1f) / (1 + abs(i - hi) * 0.55f) else 0f
            // One row fans out. Several lie flatter, or the corners would hide each other.
            val bend = min(1f, 8f / inRow) * if (rows > 1) 0.45f else 1f
            val x = w / 2 + k * gap
            val y = base - (rows - 1 - row) * rise + k * k * 0.9f * d * bend * bend - if (on || poked) (if (rows > 1) 15 else 24) * d else 0f
            val turn = k * 2.1f * bend
            put(c, Zone.HAND, s.me, x + push, y - if (over) 34 * d else 0f, turn * if (over) 0.3f else 1f, big * if (over) 1.14f else 1f, 400f + i + if (over) 100f else 0f, null)
            val can = goes(s, c.id)
            sprites[c.id]?.let { it.dim = hints && !can && s.turn == s.me && s.game != Game.MAID; it.glow = hints && can && s.turn == s.me && !on }
            rest(c.id, x, y, turn, big, 400f + i)
            list += Spot(c.id, c.face.spoken, RectF(x - cw * big / 2, y - ch * big / 2, x + cw * big / 2, y + ch * big / 2), can, on)
        }
        val high = if (n == 0) 0f else ch * big + (rows - 1) * rise
        val front = me.up.size + me.down.size
        val row = maxOf(me.up.size, me.down.size)
        val sets = s.game == Game.FISH
        val live = n == 0 && front > 0 && !sets
        // A hand that big needs the space more.
        val rowSize = if (live) 1.15f else if (rows > 2 || sets) 0.5f else 0.8f
        // There's a much bigger button in Spoons.
        val wide = s.game == Game.SPOONS
        buttonsY = (h - floor) + high + if (live) ch * rowSize + 46 * d else if (wide) 78 * d else 40 * d
        val frontY = if (live) floor - ch * rowSize / 2 - 6 * d else h - buttonsY - 30 * d - ch * rowSize / 2
        fun line(cards: List<Card>, zone: Zone, dy: Float, z: Float) = cards.forEachIndexed { i, c ->
            val x = w / 2 + (i - (row - 1) / 2f) * min(cw * (rowSize + 0.1f), (w - 20 * d - cw * rowSize) / (row - 1).coerceAtLeast(1))
            val on = c.id in picked
            val y = frontY + dy - if (on || c.id == hover) 18 * d else 0f
            put(c, zone, s.me, x, y, jitter(c.id, 5) * 3, rowSize, z + i * 0.1f + if (c.id == hover) 5 else 0, null)
            val can = goes(s, c.id)
            sprites[c.id]?.let { it.dim = hints && live && s.turn == s.me && !can && (zone == Zone.UP || me.up.isEmpty()); it.glow = hints && can && s.turn == s.me && !on }
            rest(c.id, x, frontY + dy - if (on) 18 * d else 0f, 0f, rowSize, z + i * 0.1f)
            if (can || zone == Zone.UP) list += Spot(c.id, (if (zone == Zone.UP) c.face.spoken else "face-down card ${i + 1}"), RectF(x - cw * rowSize / 2, y - ch * rowSize / 2, x + cw * rowSize / 2, y + ch * rowSize / 2), can, on)
        }
        line(me.down, Zone.DOWN, 5 * d, 300f)
        line(me.up, Zone.UP, 0f, 310f)
        lineY = when {
            front > 0 && !live -> frontY - ch * rowSize / 2 - 17 * d
            // Leaves room for everything they'll want to shout.
            me.mark == Mark.OUT && n == 0 && !s.over -> h - bottom - (TRAY + 24) * d
            wide -> h - buttonsY - 66 * d
            else -> h - buttonsY - 42 * d
        }
    }

    /** Cards with writing on lie flat, so that you can read them all at once. */
    private fun grid(s: Show, me: app.ludus.core.Place, put: (Card, Zone, Int, Float, Float, Float, Float, Float, String?) -> Unit, list: MutableList<Spot>) {
        // The judge has no use for a hand, and seeing one only confuses them.
        val judging = s.judging || s.turn == s.me && !s.over
        val gap = 7 * d
        val size = (w - gap * 5) / 4 / cw
        val floor = h - bottom - 12 * d
        val high = ch * size
        me.hand.forEachIndexed { i, c ->
            val row = i / 4
            val inRow = min(4, me.hand.size - row * 4)
            val k = i % 4 - (inRow - 1) / 2f
            val over = c.id == hover
            val on = c.id in picked
            val x = w / 2 + k * (cw * size + gap)
            val y = (if (judging) h + ch * (1 + row) else floor - high / 2 - (((me.hand.size - 1) / 4) - row) * (high + gap)) - if (on) 12 * d else 0f
            val grow = if (over) 1.75f else 1f
            put(c, Zone.HAND, s.me, x.coerceIn(cw * size * grow / 2 + gap, w - cw * size * grow / 2 - gap), y - if (over) high * 0.8f else 0f, if (over) 0f else jitter(c.id, 4) * 2.5f, size * grow, 400f + i + if (over) 50 else 0, s.texts[c.id])
            sprites[c.id]?.let { it.dim = false; it.glow = false }
            rest(c.id, x, y, 0f, size, 400f + i)
            if (!judging) list += Spot(c.id, s.texts[c.id].orEmpty(), RectF(x - cw * size / 2, y - high / 2, x + cw * size / 2, y + high / 2), c.id in s.playable, on)
        }
        val rows = (me.hand.size + 3) / 4
        buttonsY = if (judging) bottom + 40 * d else (h - floor) + rows * (high + gap) + 30 * d
        lineY = if (judging) pileY + ch * 0.95f + 18 * d else h - buttonsY - 42 * d
    }

    private fun answers(s: Show, put: (Card, Zone, Int, Float, Float, Float, Float, Float, String?) -> Unit, list: MutableList<Spot>) {
        if (s.game != Game.TASTE || s.answers.isEmpty()) return
        val need = s.need.coerceAtLeast(1)
        val n = s.answers.size
        if (!s.judging) {
            // In a heap by the prompt until everybody's done.
            s.answers.forEachIndexed { i, a -> a.cards.forEachIndexed { j, c -> put(c, Zone.ANSWER, 0, w / 2 + cw * 1.72f + jitter(c.id, 1) * 16 * d, pileY + (jitter(c.id, 2) * 110) * d + j * 6 * d, jitter(c.id, 3) * 50, 0.55f, 200f + i, null) } }
            return
        }
        val top0 = pileY + ch * 0.95f + 36 * d
        val area = h - bottom - 74 * d - top0
        val across = if (need > 1) (if (n <= 3) 1 else 2) else if (n <= 2) 2 else if (n <= 4 && area / ch > 2.6f) 2 else 3
        val down = (n + across - 1) / across
        val wide = (w - 10 * d) / across
        val tall = area / down
        val size = min((wide - 10 * d) / need / cw, (tall - 10 * d) / ch).coerceAtMost(1.7f)
        s.answers.forEachIndexed { i, a ->
            val row = i / across
            val inRow = min(across, n - row * across)
            val cx = w / 2 + (i % across - (inRow - 1) / 2f) * wide
            val cy = top0 + (row + 0.5f) * tall
            val win = a.won
            val fresh = i == lastOpened && s.answers.none { it.won }
            val liked = i == favourite
            val grow = if (win) 1.14f else if (liked) 1.1f else if (fresh) 1.12f else 1f
            val open = a.cards.all(::canSee)
            a.cards.forEachIndexed { j, c ->
                val x = (cx + (j - (a.cards.size - 1) / 2f) * cw * size * 1.03f).coerceIn(cw * size * grow / 2 + 4 * d, w - cw * size * grow / 2 - 4 * d)
                put(c, Zone.ANSWER, 1, x, cy, jitter(c.id, 4) * if (liked) 0f else 4f, size * grow, 200f + i * 2 + j + if (win) 60 else if (liked || fresh) 40 else 0, s.texts[c.id])
                sprites[c.id]?.let { it.dim = s.answers.any { o -> o.won } && !win; it.glow = win || liked || !open && s.turn == s.me }
                list += Spot(-(i + 1), if (open) "Answer ${i + 1}: ${s.texts[c.id].orEmpty()}" else "Answer ${i + 1}, face down", RectF(x - cw * size / 2, cy - ch * size / 2, x + cw * size / 2, cy + ch * size / 2), s.me == s.turn && s.answers.none { o -> o.won } && (!open || s.answers.all { o -> o.cards.all(::canSee) }), win || liked)
            }
        }
    }

    private fun aimBomb(s: Show, jump: Boolean) {
        if (s.game != Game.FUSE) return
        val gone = s.turn < 0 || s.line.isEmpty()
        if (s.turn == s.me && s.me >= 0) { bombX.to = w / 2; bombY.to = (lineY - 52 * d).coerceAtLeast(pileY + ch * 0.6f + 50 * d); bombSize.to = 1f }
        else if (s.turn >= 0) { val g = guy(s.turn); bombX.to = g.x; bombY.to = g.y + g.r + 78 * d; bombSize.to = 0.62f }
        if (gone) bombSize.to = 0f
        if (bombSize.at < 0.05f || jump || still) { bombX.snap(bombX.to); if (jump || still) { bombY.snap(bombY.to); bombSize.snap(bombSize.to) } else bombY.at = -60 * d }
    }

    // --- Making a fuss ---

    private fun mood(place: Int, mood: Mood, seconds: Float = 2.4f, jump: Float = 0f) {
        if (place < 0) return
        guy(place).let { it.mood = mood; it.moodFor = seconds; it.jump.v -= jump * d }
    }

    private fun name(place: Int) = if (place == show?.me) "You" else view?.seat(place)?.name ?: "Someone"

    private fun happen(b: Beat, before: Show?) {
        val s = show ?: return
        val me = s.me
        val mine = b.who == me && me >= 0
        val (x, y) = at(b.who)
        val bad = style.bad; val good = style.good
        when (b.fx) {
            Fx.DEAL -> { Feel.shuffle(); if (!still) for (p in s.places) for (c in p.hand + p.up) if (canSee(c)) art.ask(c.face, s.texts[c.id]) }
            Fx.PLAY -> if (!mine) { Feel.fling(); guy(b.who).squash.v += 5f }
            Fx.DRAW -> Feel.deal()
            Fx.TAKE -> {
                Feel.pileOn(if (mine) b.n else 2)
                if (b.n > 0) { fx.pop(x, y - 30 * d, "+${b.n}", if (mine) bad else style.chalk, if (b.n > 5) 38f else 28f) }
                if (mine && b.n > 7) fx.shake(8f)
                mood(b.who, Mood.SCARED, 2.6f)
            }
            Fx.FLOP -> { Feel.nope(); fx.say(b.who, "Oh no…"); mood(b.who, Mood.SCARED) }
            Fx.RESET -> after(0.24f) { Feel.power(true); fx.wave(pileX, pileY, good, 170f); fx.pop(pileX, pileY, "Anything goes", good, 24f) }
            Fx.LOW -> after(0.24f) { Feel.power(false); fx.wave(pileX, pileY, style.chalk, 150f); fx.pop(pileX, pileY, "Go low", style.chalk, 26f) }
            Fx.GHOST -> after(0.24f) { fx.burst(Bit.SMOKE, 9, pileX, pileY, intArrayOf(fade(Color.WHITE, 0.4f)), 110f, 0.9f, 15f, 30f, -60f, 60f); fx.pop(pileX, pileY, "See-through", style.chalk, 22f) }
            Fx.BURN -> {
                Feel.burn(); fx.shake(11f); fx.flash(FIRE[1], 0.28f)
                fx.wave(pileX, pileY, FIRE[1], 240f, 0.6f)
                repeat(4) { k -> after(k * 0.17f) {
                    fx.burst(Bit.EMBER, 26, pileX, pileY + 20 * d, if (style.look == Look.NEON) intArrayOf(style.accent, style.suits[3], FIRE[0]) else FIRE, 150f, 1.25f, 3.4f, 330f, -210f, 90f)
                    if (style.look != Look.NEON) fx.burst(Bit.SMOKE, 5, pileX, pileY - 20 * d, intArrayOf(fade(Color.parseColor("#3A3029"), 0.42f)), 60f, 1.5f, 22f, 130f, -90f, 70f)
                } }
                fx.banner("Burned!", FIRE[0], pileY - ch * 0.1f, under = if (mine) "Go again" else null)
                mood(b.who, Mood.SMUG, 3f, 260f)
            }
            Fx.SKIP -> { after(0.25f) { Feel.spin(); val (sx, sy) = at(b.whom); fx.pop(sx, sy, "Skipped", style.chalk, 24f) }; mood(b.whom, Mood.CROSS) }
            Fx.TURN -> { ring.v += if (s.clockwise) 900f else -900f; after(0.2f) { Feel.spin(); fx.pop(w / 2, pileY - ch * 0.75f, if (s.game == Game.FUSE) "Back you go" else "Other way", style.chalk, 24f) } }
            Fx.WILD -> after(0.24f) { val c = style.riot[b.n.coerceIn(0, 3)]; wash = c; washed = 1f; fx.wave(pileX, pileY, c, 420f, 0.8f, 16f); Feel.power(true); if (s.owed == 0) fx.pop(pileX, pileY, Face.COLOURS[b.n.coerceIn(0, 3)].replaceFirstChar { it.uppercase() }, c, 34f) }
            Fx.HIT -> after(0.26f) {
                val (tx, ty) = at(b.whom)
                Feel.hit(if (b.whom == me) b.n else 2)
                fx.pop(tx, ty, "+${b.n}", bad, 26f + b.n * 2f)
                if (b.n >= 4) { fx.shake(4f + b.n); fx.banner("+${b.n}", bad, pileY, under = name(b.whom)) }
                mood(b.whom, Mood.SCARED)
            }
            Fx.SWAP -> if (b.whom != b.who) { Feel.shuffle(); fx.banner("Swap!", good, pileY, under = if (mine) "You and ${name(b.whom)}" else "${name(b.who)} and ${name(b.whom).lowercaseIfYou()}"); mood(b.whom, Mood.SILLY) } else Feel.tap()
            Fx.ROTATE -> { Feel.shuffle(); fx.banner("All change!", good, pileY) }
            Fx.LAST -> { Feel.shout(); fx.say(b.who, "Last one!", 2.2f); mood(b.who, Mood.SMUG, 3f, 300f); fx.wave(x, y, good, 120f) }
            Fx.CAUGHT -> { Feel.hit(2); fx.banner("Caught!", bad, pileY, under = "${name(b.whom)} forgot to say it"); mood(b.whom, Mood.CROSS); mood(b.who, Mood.SMUG, 3f, 260f) }
            Fx.CLAIM -> { Feel.fling(); fx.say(b.who, Face.plural(b.whom, b.n).replaceFirstChar { it.uppercase() }, 2.6f); mood(b.who, if (b.n > 2) Mood.SMUG else Mood.CALM, 2f) }
            Fx.CALL -> { Feel.shout(); Feel.suspense(); fx.say(b.who, "Cheat!", 2.6f); zoom.to = 1.16f; mood(b.who, Mood.CROSS, 3f, 280f); mood(b.whom, Mood.SCARED, 3f) }
            Fx.LIAR -> { zoom.to = 1f; if (b.whom == me) Feel.guilty() else Feel.innocent(); fx.shake(10f); fx.flash(bad, 0.3f); fx.banner("Liar!", bad, pileY + ch * 0.2f, under = "${name(b.whom)} ${if (b.whom == me) "take" else "takes"} ${b.n}", hold = 1.1f); mood(b.whom, Mood.CROSS, 3f); mood(b.who, Mood.SMUG, 3f, 300f) }
            Fx.HONEST -> { zoom.to = 1f; if (mine) Feel.guilty() else Feel.innocent(); fx.banner("Honest!", good, pileY + ch * 0.2f, under = "${name(b.who)} ${if (mine) "take" else "takes"} ${b.n}", hold = 1.1f); mood(b.whom, Mood.SMUG, 3f, 300f); mood(b.who, Mood.SCARED, 3f) }
            Fx.PASS -> { Feel.tap(); if (s.game != Game.CHEAT) fx.say(b.who, if (s.game == Game.RIOT) "Keeping it" else "Pass", 1.1f) }
            Fx.CLEAR -> if (s.game == Game.SEVENS) { Feel.power(true); fx.pop(x, y + 40 * d, "All the way!", good, 24f) } else { Feel.clear(); fx.wave(pileX, pileY, style.chalk, 200f) }
            Fx.REVOLT -> after(0.25f) { Feel.boom(); fx.shake(16f); fx.flash(bad, 0.4f); wash = bad; washed = 1f; fx.banner("Revolution!", bad, pileY, under = if (s.revolt) "3s are high now" else "Back to normal", hold = 1.4f) }
            Fx.LATE -> {
                if (mine) { Feel.guilty(); fx.shake(8f); fx.flash(bad, 0.25f) } else Feel.nope()
                fx.pop(x, if (mine) h * 0.5f else y + 44 * d, "Time’s up!", bad, if (mine) 44f else 22f)
                mood(b.who, Mood.SLEEPY, 2f)
            }
            Fx.ASK -> {
                fx.say(b.who, if (b.whom == me) "Got any ${Face.many(b.n)}?" else "${name(b.whom)}, got any ${Face.many(b.n)}?", 2.1f)
                if (b.whom == me) { Feel.arrive(); fx.shake(3f) } else Feel.tap()
                mood(b.whom, Mood.SCARED, 1.8f); mood(b.who, Mood.SMUG, 1.8f, 160f)
            }
            Fx.HAND -> {
                val (tx, ty) = at(b.whom)
                Feel.pileOn(if (b.whom == me || mine) b.n * 3 else 2)
                fx.say(b.who, listOf("Ugh. Here", "Take them", "How did you know?", "Fine").random(), 1.6f)
                after(0.35f) { fx.pop(tx, ty - 20 * d, "+${b.n}", if (b.whom == me) good else style.chalk, 32f) }
                mood(b.who, Mood.CROSS); mood(b.whom, Mood.HAPPY, 2.4f, 300f)
            }
            Fx.FISH -> {
                fx.say(b.who, "Go fish!", 1.9f); if (b.whom == me) Feel.nope() else Feel.tap()
                after(0.5f) { Feel.splash(); fx.burst(Bit.DOT, 26, deckX, pileY - 10 * d, WATER, 230f, 0.8f, 4f, 230f, 1_000f); fx.wave(deckX, pileY, WATER[0], 170f, 0.7f, 5f) }
                mood(b.who, Mood.SMUG, 2f, 220f); mood(b.whom, Mood.SCARED, 1.6f)
            }
            Fx.WISH -> { Feel.innocent(); fx.banner("Fished it!", good, pileY, under = "${name(b.who)} drew ${Face.plural(b.n, 1)}, and ${if (mine) "go" else "goes"} again", hold = 1.1f); mood(b.who, Mood.HAPPY, 3f, 380f) }
            Fx.BOOK -> {
                Feel.innocent(); fx.confetti(x, y, if (mine) 60 else 30)
                fx.pop(x, y - 40 * d, "All the ${Face.many(b.n)}!", good, 28f); mood(b.who, Mood.HAPPY, 3f, 340f)
            }
            Fx.PAIR -> if (b.n == 0) { Feel.shuffle(); fx.banner("Pairs out!", good, pileY) } else { Feel.power(true); fx.pop(pileX, pileY - ch * 0.35f, "Pair of ${Face.many(b.n)}", if (mine) good else style.chalk, 24f); mood(b.who, Mood.HAPPY, 1.8f, 180f) }
            Fx.DREW -> { Feel.fling(); if (b.whom == me) fx.pop(w / 2, h - bottom - ch * 1.3f, "Taken", style.chalk, 22f); mood(b.whom, Mood.SMUG, 1.2f); mood(b.who, Mood.CALM, 1.4f, 120f) }
            Fx.MOVE -> { Feel.clear(); for (o in others) guy(o).squash.v += 4f }
            Fx.SPOON -> {
                spoonAt = SystemClock.uptimeMillis()
                Feel.slam(); Feel.spoon(); fx.flash(Color.WHITE, 0.45f); fx.shake(16f); fx.wave(w / 2, pileY, good, 420f, 0.6f, 18f)
                fx.banner("Spoons!", if (mine) good else bad, pileY + ch * 0.95f, under = if (mine) "You started it" else "${name(b.who)} started it. GRAB ONE", hold = 1f)
                for (o in others) mood(o, if (o == b.who) Mood.SMUG else Mood.SCARED, 2.4f, 340f)
            }
            Fx.GRABBED -> {
                Feel.spoon(); fx.pop(x, if (mine) lineY - 40 * d else y + 46 * d, "%.2f s".format(b.n / 1000f), if (mine) good else style.chalk, 22f)
                if (mine) fx.confetti(w / 2, pileY, 40)
                mood(b.who, Mood.HAPPY, 2.4f, 260f)
            }
            Fx.SLOWEST -> {
                Feel.hit(if (mine) 5 else 2); if (mine) { Feel.guilty(); fx.shake(14f) }
                fx.banner(if (falseAlarm) "False alarm!" else if (mine) "Too slow!" else "${name(b.who)}!", bad, pileY + ch * 0.95f,
                    under = (if (mine) "You " else if (falseAlarm) "${name(b.who)} " else "Too slow, and ") + (if (b.n == 0) (if (mine) "are out" else if (falseAlarm) "is out" else "out") else (if (mine) "lose" else if (falseAlarm) "loses" else "loses") + " a life"), hold = 1.6f)
                falseAlarm = false
                mood(b.who, Mood.CROSS, 3f)
            }
            Fx.ROUND -> if (s.game == Game.PRESIDENT) {
                Feel.innocent()
                fx.banner(if (mine) "President!" else if (b.whom == me) "Scum!" else "Round ${b.n} over", if (b.whom == me) bad else good, pileY, under = "${name(b.who)} ${if (mine) "are" else "is"} President. ${name(b.whom)} ${if (b.whom == me) "are" else "is"} Scum", hold = 1.9f)
                if (mine) fx.confetti(w / 2, h * 0.55f)
            } else { Feel.shuffle(); art.forgetWords(s.texts.values); if (s.game == Game.TASTE && !mine) after(0.5f) { fx.say(b.who, "Order! Order!", 1.8f); mood(b.who, Mood.SMUG, 3f, 300f) } }
            Fx.TRIBUTE -> { val (tx, ty) = at(b.whom); Feel.deal(); fx.pop(tx, ty, "+${b.n}", style.chalk, 24f) }
            Fx.FLIP -> Feel.deal()
            Fx.SNAP -> {
                Feel.slam(); fx.shake(if (mine) 14f else 8f); fx.flash(Color.WHITE, 0.3f)
                fx.wave(pileX, pileY, if (mine) good else guyColor(b.who), 320f, 0.6f, 16f)
                fx.banner("Snap!", if (mine) good else guyColor(b.who), pileY - ch * 0.2f, under = "${name(b.who)}, in ${"%.2f".format(b.whom / 1000f)} seconds", hold = 1.1f)
                if (mine) fx.confetti(w / 2, pileY, 60)
                mood(b.who, Mood.SMUG, 2.6f, 340f)
            }
            Fx.OOPS -> { if (s.game == Game.SPOONS) falseAlarm = true; if (mine) { Feel.nope(); fx.shake(6f) }; fx.pop(x, y, if (b.n > 0) "Nope! −${b.n}" else "Nope!", bad, 28f); mood(b.who, Mood.SILLY) }
            Fx.SHUFFLE -> { Feel.shuffle(); if (s.game == Game.RIOT || s.game == Game.FUSE) fx.pop(deckX, pileY, "Shuffled", style.chalk, 18f) }
            Fx.SINGE -> {
                fx.burst(Bit.SPARK, 14 + b.n * 7, bombX.at, bombY.at - 34 * d, FIRE, 330f, 0.6f, 2.6f, 60f, 500f)
                fx.pop(bombX.at, bombY.at - 40 * d, if (b.whom >= 0) "Too slow!" else "−${b.n}", FIRE[1], 24f + b.n * 3f)
                if (b.n >= 4) mood(b.who, Mood.SMUG, 1.6f, 160f)
                Feel.power(false)
            }
            Fx.DOUSE -> { Feel.splash(); fx.burst(Bit.DOT, 34, bombX.at, bombY.at - 20 * d, intArrayOf(Color.parseColor("#5CC8FF"), Color.parseColor("#BDEBFF"), Color.WHITE), 260f, 0.8f, 4f, 200f, 1_100f); fx.pop(bombX.at, bombY.at - 40 * d, "+5", Color.parseColor("#8ADBFF"), 32f) }
            Fx.SHOVE -> { Feel.fling(); fx.say(b.who, if (b.whom == me) "Have this" else "Yours, ${name(b.whom)}"); mood(b.whom, Mood.SCARED); mood(b.who, Mood.SMUG, 2f, 220f) }
            Fx.PEEK -> { Feel.tap(); if (!mine) fx.say(b.who, listOf("Hmm…", "Oh…", "Interesting", "Right then").random(), 1.8f) }
            Fx.DOUBLE -> { Feel.hit(2); val (tx, ty) = at(b.whom); fx.pop(tx, ty, "Play two", bad, 26f); mood(b.whom, Mood.CROSS) }
            Fx.CHAOS -> { Feel.spin(); Feel.shuffle(); wash = style.riot[Random.nextInt(4)]; washed = 0.8f; fx.shake(7f); fx.banner("Chaos!", good, pileY); for (o in others) mood(o, Mood.SILLY) }
            Fx.BOOM -> {
                val bx = bombX.at; val by = bombY.at
                Feel.boom(); fx.shake(if (mine) 34f else 20f); fx.flash(Color.WHITE, 0.95f)
                bombSize.snap(0f); bombSize.to = 0f
                fx.wave(bx, by, FIRE[0], 420f, 0.7f, 26f); after(0.09f) { fx.wave(bx, by, Color.WHITE, 520f, 0.6f, 10f) }
                fx.burst(Bit.EMBER, 90, bx, by, FIRE, 760f, 1.4f, 5f, 160f, 520f, 30f)
                fx.burst(Bit.SHARD, 26, bx, by, intArrayOf(Color.parseColor("#1A1A1A"), Color.parseColor("#3A3A3A")), 620f, 1.5f, 7f, 260f, 1_300f)
                fx.burst(Bit.SMOKE, 20, bx, by, intArrayOf(fade(Color.parseColor("#2B2522"), 0.5f)), 240f, 2.2f, 34f, 70f, -60f, 60f, 2.2f)
                fx.banner("Boom!", FIRE[1], h * 0.45f, under = if (mine) (if (b.n > 0) "One life left" else "You’re out") else "${name(b.who)} ${if (b.n > 0) "has one life left" else "is out"}", hold = 1.5f)
                for (sp in sprites.values) { val dx = sp.x.at - bx; val dy = sp.y.at - by; val far = hypot(dx, dy).coerceAtLeast(40 * d); val kick = 90_000 * d / far; sp.x.v += dx / far * kick; sp.y.v += dy / far * kick; sp.turn.v += (Random.nextFloat() - 0.5f) * 900 }
                for (o in others) mood(o, if (o == b.who) Mood.CROSS else Mood.SCARED, 2.5f, 420f)
                if (mine) splats += Splat("soot", w / 2, h * 0.6f, 0f)
            }
            Fx.KEG -> { Feel.arrive(); bombX.snap(bombX.to); bombY.at = -70 * d; bombSize.at = bombSize.to }
            Fx.REVEAL -> Feel.deal()
            Fx.PICKED -> {
                Feel.innocent()
                val won = s.answers.firstOrNull { it.won }?.cards?.firstOrNull()?.let { sprites[it.id] }
                val wx = won?.x?.to ?: (w / 2); val wy = won?.y?.to ?: (h / 2)
                fx.confetti(wx, wy, if (b.whom == me) 110 else 50); fx.wave(wx, wy, good, 220f)
                fx.pop(wx, wy + ch * 0.8f, if (b.whom == me) "Yours!" else name(b.whom), good, 34f)
                if (b.whom == me) Feel.win()
                mood(b.whom, Mood.SMUG, 4f, 360f)
            }
            Fx.READY -> { Feel.tap(); mood(b.who, Mood.HAPPY, 1.4f, 140f) }
            Fx.OUT -> if (s.game == Game.SPOONS) { if (!mine) { fx.say(b.who, "I’m out", 2f); mood(b.who, Mood.CROSS, 4f) } } else if (s.game != Game.FUSE) {
                if (!mine) { fx.say(b.who, if (b.n == 1) "I’m out!" else "Phew", 2f); fx.confetti(x, y, 24) } else { fx.confetti(w / 2, h * 0.7f, 70); if (!s.over) { Feel.win(); fx.banner("You’re out!", good, pileY, under = if (b.n == 1) "First!" else null, hold = 1.3f) } }
                mood(b.who, Mood.HAPPY, 4f, 380f)
            }
            Fx.WIN -> win(s, b)
            else -> {}
        }
    }

    private fun String.lowercaseIfYou() = if (this == "You") "you" else this

    private fun win(s: Show, b: Beat) {
        val lost = b.whom == s.me && s.me >= 0
        if (b.who == s.me && s.me >= 0) {
            Feel.win()
            after(0.2f) { fx.confetti(w * 0.25f, h * 0.5f); fx.confetti(w * 0.75f, h * 0.5f) }
            after(0.7f) { fx.confetti(w * 0.5f, h * 0.35f, 120) }
            if (style.look == Look.CLASSIC && full && !still) startCascade()
        } else if (lost) Feel.lose() else Feel.innocent()
        if (s.game == Game.MAID) fx.banner(if (lost) "Old maid!" else "Old maid:", if (lost) style.bad else style.chalk, h * 0.42f, under = if (lost) null else name(b.whom), hold = 1.8f)
        if (s.game == Game.SHITHEAD) fx.banner(if (lost) "Shithead!" else "Shithead:", if (lost) style.bad else style.chalk, h * 0.42f, under = if (lost) null else name(b.whom), hold = 1.8f)
        for (o in others) mood(o, if (o == b.who) Mood.HAPPY else if (o == b.whom) Mood.CROSS else Mood.CALM, 9f, if (o == b.who) 420f else 0f)
    }

    /** The one that everybody waited for at the end of solitaire. */
    private fun startCascade() {
        cascade = Bitmap.createBitmap((w / 2).toInt(), (h / 2).toInt(), Bitmap.Config.ARGB_8888)
        ghostLeft = 34
        ghostWait = 0.5f
    }

    private fun endCascade() { cascade = null; ghosts.clear(); ghostLeft = 0 }

    private var ghostDue = 0f

    private fun stepCascade(dt0: Float) {
        val b = cascade ?: return
        // They've all gone, so what they left behind stays as it is.
        if (ghostLeft == 0 && ghosts.isEmpty()) return
        // The whole picture has to be sent to the graphics chip again whenever it changes, so sixty times a second is plenty.
        ghostDue += dt0
        if (ghostDue < 0.015f) return
        val dt = ghostDue
        ghostDue = 0f
        ghostWait -= dt
        if (ghostLeft > 0 && ghostWait <= 0 && ghosts.size < 4) {
            ghostWait = 0.42f
            ghostLeft--
            val face = Face((8 + Random.nextInt(52)))
            ghosts += Ghost(art.front(face, null), w * (0.15f + 0.7f * Random.nextFloat()), top + 60 * d, (if (Random.nextBoolean()) 1 else -1) * (70 + 190 * Random.nextFloat()) * d, -60 * d * Random.nextFloat())
        }
        val c = Canvas(b)
        c.scale(0.5f, 0.5f)
        val high = ch * 0.9f; val wide = cw * 0.9f
        for (g in ghosts) repeat(2) {
            g.vy += 1_500 * d * dt / 2
            g.x += g.vx * dt / 2; g.y += g.vy * dt / 2
            if (g.y > h - high / 2) { g.y = h - high / 2; g.vy = -g.vy * 0.78f; Feel.bounce() }
            box.set(g.x - wide / 2, g.y - high / 2, g.x + wide / 2, g.y + high / 2)
            p.reset(); p.isFilterBitmap = true
            c.drawBitmap(g.sprite, null, box, p)
        }
        ghosts.removeAll { it.x < -wide || it.x > w + wide }
    }

    /** Something thrown at somebody. Being hit by it is the point. */
    private fun fly(from: String, to: String, what: Int) {
        val seats = view?.seats ?: return
        val (a, b) = listOf(from, to).map { k -> seats.firstOrNull { it.key == k }?.place ?: -1 }
        val (x0, y0) = at(a); val (x1, y1) = at(b)
        flyers += Flyer(what.mod(TOSSES.size), x0, y0, x1, if (b == show?.me) h * 0.5f else y1, b, 300f + Random.nextFloat() * 500)
        Feel.fling()
    }

    private fun hit(f: Flyer) {
        val soft = f.what == 1
        if (soft) Feel.arrive() else Feel.splat()
        if (f.at == show?.me && f.at >= 0) { splats += Splat(TOSSES[f.what], f.x1, f.y1, Random.nextFloat() * 50 - 25); if (!soft) fx.shake(12f) }
        else { guy(f.at).squash.v += 9f; mood(f.at, if (soft) Mood.HAPPY else Mood.CROSS, 2.5f, 200f) }
        val colors = when (f.what) { 0 -> intArrayOf(Color.parseColor("#E0301E"), Color.parseColor("#FF6B4A")); 1 -> intArrayOf(Color.parseColor("#FF3B6B"), Color.parseColor("#FF9DB5")); 2 -> intArrayOf(Color.WHITE, Color.parseColor("#D5ECFF")); 3 -> intArrayOf(Color.parseColor("#7A4A22"), Color.parseColor("#5A3416")); else -> style.seats }
        fx.burst(if (soft) Bit.SHAPE else Bit.DOT, 26, f.x1, f.y1, colors, 300f, 0.8f, if (soft) 10f else 4.5f, 120f, 900f, paths = listOf(Shapes.heart))
    }

    // --- Time ---

    private var steppedAt = 0L

    fun step(dt0: Float) {
        val dt = dt0.coerceIn(0f, 0.04f)
        time += dt
        steppedAt = SystemClock.uptimeMillis()
        if (later.isNotEmpty()) { val due = later.filter { it.first <= time }; later.removeAll(due.toSet()); due.forEach { it.second() } }
        val s = show
        val k = style.pull; val damp = style.damp
        val dead = ArrayList<Int>(0)
        for (sp in sprites.values) {
            if (sp.wait > 0) {
                sp.wait -= dt
                if (sp.wait > 0) continue
                if (sp.zone != Zone.PILE && !sp.leaving && sp.burning < 0) Feel.deal()
            }
            sp.age += dt
            if (sp.burning >= 0) {
                sp.burning += dt / 0.95f
                sp.y.at -= 14 * d * dt; sp.turn.at += (sp.seed - 0.5f) * 16 * dt
                if (sp.burning >= 1) dead += sp.id
                continue
            }
            val held = sp.id == held
            repeat(2) {
                val kk = if (held) 900f else if (s?.game == Game.SNAP) k * 2.4f else k
                sp.x.step(dt / 2, kk, damp); sp.y.step(dt / 2, kk, damp)
                sp.turn.step(dt / 2, k * 0.8f, damp); sp.size.step(dt / 2, k * 1.1f, damp); sp.flip.step(dt / 2, k * 1.3f, 0.95f)
                sp.lift.step(dt / 2, k, 0.8f)
            }
            val far = hypot(sp.x.to - sp.x.at, sp.y.to - sp.y.at)
            sp.lift.to = if (held) 1f else if (sp.flying) (far / (cw * 2.4f)).coerceIn(0f, 1f) else 0f
            if (sp.flying && far < cw * 0.22f) {
                sp.flying = false
                if (sp.zone == Zone.PILE && s != null) landed(sp, s)
            }
            if (sp.leaving && (far < cw * 0.4f || sp.age > 1.2f)) dead += sp.id
        }
        dead.forEach(sprites::remove)
        zoom.step(dt, 60f, 0.9f)
        scene.step(dt)
        if (s != null) ring.at += (if (s.clockwise) 16 else -16) * dt
        ring.v *= 1 - 2.4f * dt; ring.at += ring.v * dt
        washed = (washed - dt * 0.8f).coerceAtLeast(0f)
        for (g in guys.values) {
            g.jump.step(dt, 260f, 0.45f); g.squash.step(dt, 300f, 0.3f)
            g.blink -= dt; if (g.blink < -0.13f) g.blink = 1.5f + Random.nextFloat() * 4
            if (g.moodFor > 0) { g.moodFor -= dt; if (g.moodFor <= 0) g.mood = Mood.CALM }
        }
        for (f in flyers) f.t += dt / 0.62f
        flyers.filter { it.t >= 1 }.forEach(::hit)
        flyers.removeAll { it.t >= 1 }
        splats.removeAll { sp -> sp.age += dt; sp.age > 3.2f }
        bombX.step(dt, 150f, 0.62f); bombY.step(dt, 150f, 0.62f); bombSize.step(dt, 200f, 0.6f)
        throb = (throb - dt * 5).coerceAtLeast(0f)
        if (s?.game == Game.FUSE && s.turn >= 0 && bombSize.to > 0 && !s.over) {
            if (full && Random.nextFloat() < dt * 26) fx.burst(Bit.SPARK, 1, bombX.at + 13 * d * bombSize.at, bombY.at - 47 * d * bombSize.at, FIRE, 150f, 0.4f, 2f, 40f, 300f)
            if (s.heat >= 0) {
                tickAt -= dt
                if (tickAt <= 0) { tickAt = BEATS[s.heat.coerceIn(0, 4)]; throb = 1f; Feel.fuse(s.heat) }
            }
        }
        for (sp in spoons) { sp.x.step(dt, 170f, 0.6f); sp.y.step(dt, 170f, 0.6f); sp.turn.step(dt, 120f, 0.5f); sp.size.step(dt, 200f, 0.5f) }
        if (gavel >= 0) { gavel += dt; if (gavel > 2.1f) gavel = -1f }
        val court = s != null && s.game == Game.TASTE && s.turn == s.me && s.me >= 0 && !s.over && s.answers.none { it.won }
        gold += ((if (court) 1f else 0f) - gold) * min(1f, dt * 7)
        cries.step(dt)
        tickClock()
        // The host ignores a finger that's moving too fast to follow, so this says where it stopped.
        if (s != null && picking(s) && time - pointedAt > 0.16f) picked.singleOrNull()?.takeIf { it in s.playable && it != s.pointing }?.let { pointedAt = time; onAct(Act(Do.POINT, listOf(it))) }
        stepCascade(dt)
        fx.step(dt)
    }

    private val landedAt = HashMap<Int, Long>()

    private fun landed(sp: Sprite, s: Show) {
        val from = s.game != Game.SNAP
        landedAt[sp.id] = SystemClock.uptimeMillis()
        if (landedAt.size > 40) landedAt.keys.retainAll(sprites.keys)
        val hard = lastPlayed == sp.id
        Feel.land(hard)
        val color = when (sp.face.pack) { Pack.PLAIN -> style.suits[sp.face.suit.ordinal]; Pack.RIOT -> style.riot[sp.face.colour]; else -> style.accent }
        fx.land(sp.x.to, sp.y.to + ch * 0.4f, hard, color)
        if (hard && from) fx.shake(3f)
        // Everything underneath gets a jolt.
        for (o in sprites.values) if (o !== sp && o.zone == Zone.PILE && (s.game != Game.SEVENS || o.face.suit == sp.face.suit)) { o.turn.v += (Random.nextFloat() - 0.5f) * 70; o.y.v += 16 * d }
    }

    /** How long it's been since the top card could be seen, for Snap. */
    fun reaction(): Pair<Int, Int>? {
        val top = show?.pile?.lastOrNull() ?: return null
        val at = landedAt[top.id] ?: return top.id to 150
        return top.id to (SystemClock.uptimeMillis() - at).toInt().coerceAtLeast(1)
    }

    fun slap() { fx.wave(w / 2, h - bottom - 110 * d, style.accent, 260f, 0.4f); Feel.fling() }

    // --- Your fingers ---

    private var hover = 0
    private var held = 0
    private var downX = 0f
    private var downY = 0f
    /** Where the finger was when it last changed card. */
    private var lastX = 0f
    private var lastY = 0f
    private var lastPlayed = 0

    private var pickedBefore = emptyList<Int>()

    /** Which of your cards you can see at that point, or the nearest one if you've only just missed. */
    fun under(x: Float, y: Float): Int {
        val s = show ?: return 0
        if (s.me < 0) return 0
        var best = 0; var bestZ = -1f; var bestMiss = 26 * d
        for (sp in sprites.values) {
            val theirs = picking(s) && sp.owner == s.target && sp.zone == Zone.HAND
            if (sp.owner != s.me && !theirs || sp.burning >= 0 || sp.leaving) continue
            if (sp.zone != Zone.HAND && (!goes(s, sp.id) || sp.zone != Zone.UP && sp.zone != Zone.DOWN)) continue
            // Turned to line up with the card, however it's lying.
            val a = Math.toRadians(-sp.restTurn.toDouble())
            val dx = x - sp.restX; val dy = y - sp.restY
            val outX = abs(dx * cos(a) - dy * sin(a)).toFloat() - cw * sp.restSize / 2
            val outY = abs(dx * sin(a) + dy * cos(a)).toFloat() - ch * sp.restSize / 2
            val miss = hypot(outX.coerceAtLeast(0f), outY.coerceAtLeast(0f))
            if (miss == 0f && sp.restZ > bestZ || bestZ < 0 && miss < bestMiss && miss > 0f) { best = sp.id; if (miss == 0f) bestZ = sp.restZ else bestMiss = miss }
        }
        return best
    }

    private var took = false
    private var tookFrom = 0

    /** Where everybody else is sitting, for the tests. */
    fun seatsAt() = others.map { guy(it).x to guy(it).y }

    private fun seatAt(x: Float, y: Float): Int? = others.firstOrNull { val g = guy(it); hypot(x - g.x, y - g.y) < g.r + 16 * d || abs(x - g.x) < g.r * 1.5f && y > g.y && y < g.y + g.r + 52 * d }
    /** Whether the card that's picked needs somebody to be chosen. */
    private fun wants(s: Show) = picked.isNotEmpty() && picked.any { s.asks[it] == Ask.PLAYER }
    private fun can(s: Show, place: Int) = s.places[place].let { it.mark != Mark.OUT && (s.game != Game.FISH || it.hand.isNotEmpty()) }
    private fun give(place: Int) {
        val s = show ?: return
        if (can(s, place)) send(Act(s.play, picked, place)) else { Feel.nope(); aim() }
    }

    /** Says whether the finger landed on something of yours. */
    fun down(x: Float, y: Float): Boolean {
        val id = under(x, y)
        if (id == 0) return false
        took = id in picked; tookFrom = id
        downX = x; downY = y
        lastX = x; lastY = y
        hover = id
        Feel.lift()
        point()
        aim()
        return true
    }

    /** Lets everybody see which card you're thinking about. */
    private fun point() { val s = show ?: return; if (picking(s) && hover in s.playable) {
        picked = listOf(hover)
        // Everybody's phone hears about every one of these, so a finger that's rushing along only says where it stopped.
        if (time - pointedAt > 0.12f) { pointedAt = time; onAct(Act(Do.POINT, picked)) }
    } }
    private var pointedAt = -1f

    fun move(x: Float, y: Float) {
        if (held != 0) {
            drag(x, y)
            return
        }
        if (hover == 0) return
        val s = show ?: return
        // Someone else's card is pulled towards you, and your own are pushed away.
        val theirs = picking(s) && hover in s.playable
        val up = if (theirs) y - downY else downY - y
        if (up > 44 * d && up > abs(x - downX) && s.together != Together.SWAP && s.game != Game.SPOONS) {
            if (goes(s, hover)) {
                pickedBefore = picked
                held = hover
                if (hover !in picked) pick(hover)
                Feel.lift()
                drag(x, y)
            }
            return
        }
        // Running a finger along your hand, card by card. No thumb is ever quite still, so a wobble doesn't count.
        if (hypot(x - lastX, y - lastY) < 9 * d) return
        val next = under(x, y)
        if (next != 0 && next != hover) { hover = next; Feel.riffle(); lastX = x; lastY = y; if (theirs) { if (y < downY) downY = y } else if (y > downY) downY = y; downX = x; point(); aim() }
    }

    private fun drag(x: Float, y: Float) {
        val all = picked.mapNotNull { sprites[it] }
        val lead = sprites[held] ?: return
        lead.x.to = x; lead.y.to = y - ch * if (show?.let(::picking) == true) 0.1f else 0.35f; lead.z = 900f
        lead.turn.to = (lead.x.v / (90 * d)).coerceIn(-16f, 16f)
        all.filter { it !== lead }.forEachIndexed { i, sp -> sp.x.to = x + (i + 1) * cw * 0.26f; sp.y.to = y - ch * 0.33f; sp.turn.to = 7f * (i + 1); sp.z = 899f - i }
    }

    fun up(x: Float, y: Float) {
        val was = held; val on = hover
        held = 0; hover = 0
        if (was != 0) {
            // Not far enough to mean it, so everything goes back the way it was.
            val s = show
            val meant = if (s != null && picking(s)) y > downY + 80 * d else y < downY - 80 * d
            // Dropping it right on someone says who it's for as well.
            val whom = if (s != null && ready && wants(s)) seatAt(x, y) else null
            if (whom != null) give(whom) else if (meant) play() else { picked = pickedBefore; aim() }
            return
        }
        if (on != 0) {
            val s = show
            // A quick tap on a card that was already up takes it, and anything else only points.
            if (s != null && picking(s) && on in s.playable) { if (took && on == tookFrom && hypot(x - downX, y - downY) < 14 * d) play() else aim() } else tap(on)
        }
    }

    fun cancel() { held = 0; hover = 0; aim() }

    /** A tap that wasn't on your own cards. */
    fun poke(x: Float, y: Float) {
        val s = show ?: return
        val seat = seatAt(x, y)
        val button = s.buttons.firstOrNull { it.act == Do.DRAW }
        when {
s.judging && s.me == s.turn && y > pileY + ch * 0.95f -> spots.filter { it.id < 0 }.minByOrNull { sp -> hypot((abs(x - sp.box.centerX()) - sp.box.width() / 2).coerceAtLeast(0f), (abs(y - sp.box.centerY()) - sp.box.height() / 2).coerceAtLeast(0f)) }
                ?.takeIf { x > it.box.left - 22 * d && x < it.box.right + 22 * d && y > it.box.top - 22 * d && y < it.box.bottom + 22 * d }?.let { tap(it.id) }
            seat != null && ready && wants(s) -> give(seat)
            seat != null -> { Feel.tap(); onSeat(seat) }
            button != null && abs(x - deckX) < cw * 0.7f && abs(y - pileY) < ch * 0.7f -> { Feel.tap(); onAct(Act(Do.DRAW)) }
            picked.isNotEmpty() && abs(x - pileX) < cw && abs(y - pileY) < ch -> play()
        }
    }

    /** Picks a card, or puts it back. This is also what a screen reader does. */
    fun tap(id: Int) {
        val s = show ?: return
        if (id < 0) return judge(s, -id - 1)
        if (picking(s) && id in s.playable) { if (id in picked) play() else { hover = id; point(); hover = 0; aim() }; return }
        if (s.game == Game.SPOONS && id in s.playable) { Feel.lift(); onAct(Act(Do.PLAY, listOf(id))); aim(); return }
        if (!goes(s, id)) {
            if (s.turn == s.me || s.together == Together.SWAP) sprites[id]?.let { it.x.v += 900 * d; Feel.nope() } else Feel.tap()
            aim()
            return
        }
        if (id in picked) { picked = if (s.need > 1 && s.together == Together.SAME) emptyList() else picked - id; Feel.tap() } else { pick(id); Feel.lift() }
        if (s.together == Together.SWAP && picked.size == 2) {
            val hand = s.mine!!.hand.map { it.id }.toSet()
            // One from your hand and one from the front.
            if (picked.count { it in hand } == 1) { onAct(Act(Do.SWAP, picked)); picked = emptyList(); Feel.toggle(true) } else picked = listOf(id)
        }
        aim()
    }

    /** Turns an answer over, or says that it's the one you like, or that it's the winner. */
    private fun judge(s: Show, i: Int) {
        val answer = s.answers.getOrNull(i) ?: return
        if (s.me != s.turn || s.answers.any { it.won }) return
        when {
            answer.cards.any { !canSee(it) } -> { Feel.fling(); onAct(Act(Do.READY, choice = i)) }
            s.answers.any { a -> a.cards.any { !canSee(it) } } -> { Feel.tap(); lastOpened = i; aim() }
            i == favourite -> crown()
            else -> { Feel.lift(); lastOpened = -1; favourite = i; aim() }
        }
    }

    /** Your favourite wins. */
    fun crown() { if (favourite >= 0) { Feel.gavel(); fx.shake(8f); onAct(Act(Do.PICK, choice = favourite)); favourite = -1 } }

    /** Takes a spoon, or tries to. What counts is how long it took from when this phone said so. */
    fun grab() {
        val s = show ?: return
        val open = s.round % 2 == 1
        if (grabbed && open) return
        grabbed = open
        Feel.slam(); fx.wave(w / 2, pileY, style.accent, 260f, 0.4f)
        onAct(Act(Do.GRAB, choice = if (open) (SystemClock.uptimeMillis() - spoonAt).toInt().coerceIn(100, 9_000) else -1))
    }

    private fun pick(id: Int) {
        val s = show ?: return
        val mine = s.mine ?: return
        val cards = (mine.hand + mine.up + mine.down).associateBy { it.id }
        val rank = cards[id]?.face?.takeIf { it.pack == Pack.PLAIN }?.rank
        picked = when (s.together) {
            Together.ONE -> listOf(id)
            Together.SAME -> {
                val same = picked.filter { cards[it]?.face?.rank == rank && rank != null && cards[it]?.face != Face.Back }
                if (s.need > 0) (listOf(id) + mine.hand.map { it.id }.filter { it != id && cards[it]?.face?.rank == rank }).take(s.need) else same + id
            }
            Together.ANY -> { val most = if (s.need > 0) s.need else 4; (picked + id).takeLast(most) }
            Together.SWAP -> picked + id
        }
    }

    /** Whether what's picked is enough to play. */
    val ready: Boolean get() = show?.let { s -> picked.isNotEmpty() && (s.need == 0 || picked.size == s.need) && s.together != Together.SWAP } ?: false

    // --- When nobody's pointing out what can be played ---

    private val hints: Boolean get() = view?.hints != false
    private var scold: String? = null

    /** Whether a card can be picked up. Without any hints that's all of them, right or wrong. */
    private fun goes(s: Show, id: Int): Boolean {
        if (id in s.playable) return true
        val me = s.mine ?: return false
        if (hints || s.game !in GUESSING || s.turn != s.me || s.together == Together.SWAP || s.play != Do.PLAY) return false
        // While something's still happening, nothing can go.
        if (s.playable.isEmpty() && s.buttons.none { it.act == Do.TAKE || it.act == Do.PASS || it.act == Do.DRAW }) return false
        return me.hand.ifEmpty { me.up }.any { it.id == id }
    }

    /** Lets somebody down gently, and gives them their cards back. */
    private fun refuse(why: String) {
        Feel.nope()
        for (id in picked) sprites[id]?.let { it.x.v += 900 * d }
        picked = emptyList(); scold = why; aim()
        after(1.8f) { scold = null; aim() }
    }

    /** One of the buttons that isn't about a card. */
    fun press(what: Do) {
        val s = show ?: return
        if (what == Do.PASS && s.game == Game.SEVENS && s.playable.isNotEmpty()) refuse("You’ve got one that goes, so you can’t pass") else onAct(Act(what))
    }

    fun play() {
        val s = show ?: return
        if (!ready) { Feel.nope(); aim(); return }
        val cards = picked
        if (cards.any { it !in s.playable }) return refuse("That doesn’t go")
        val ask = cards.firstNotNullOfOrNull { s.asks[it] }
        if (ask != null) { aim(); onAsk(cards, ask); return }
        send(Act(s.play, cards))
    }

    /** Plays it, and sends the cards on their way without waiting to hear back. */
    fun send(act: Act) {
        lastPlayed = act.cards.lastOrNull() ?: 0
        picked = emptyList()
        Feel.fling()
        onAct(act)
        val s = show ?: return
        // If the host is another phone, its answer is still on the way.
        val away = view?.hosting == false && s.game != Game.TASTE && s.game != Game.FISH && s.game != Game.MAID
        if (away && s.game == Game.SEVENS) act.cards.firstOrNull()?.let { sprites[it] }?.let { sp -> val (sx, sy) = slot(s, sp.face); sp.x.to = sx; sp.y.to = sy; sp.turn.to = 0f; sp.z = 800f }
        else if (away) act.cards.forEachIndexed { i, id -> sprites[id]?.let { it.x.to = pileX + i * cw * 0.2f; it.y.to = pileY; it.turn.to = 0f; it.z = 800f + i } }
        after(1.2f) { aim() }
    }

    fun drop() { if (picked.isNotEmpty()) { picked = emptyList(); aim() } }

    // --- Drawing ---

    fun draw(c: Canvas) {
        if (w == 0f) return
        backdrop.draw(c, w, h, d, time, tiltX, tiltY, wash, washed, scene, pileX, pileY)
        val s = show ?: return
        c.save()
        c.translate(fx.shakeX, fx.shakeY)
        if (abs(zoom.at - 1) > 0.001f) c.scale(zoom.at, zoom.at, pileX, pileY)
        underPile(c, s)
        decks(c, s)
        for (sp in spoons) if (sp.owner < 0) Props.spoon(c, style, sp.x.at, sp.y.at, 92 * d * sp.size.at, sp.turn.at)
        order.clear()
        for (sp in sprites.values) {
            sp.rank = sp.z + if (sp.flying && sp.zone != Zone.HAND) 500f else if (sp.flying) 250f else 0f
            var i = order.size
            while (i > 0 && order[i - 1].rank > sp.rank) i--
            order.add(i, sp)
        }
        var seatsDone = false
        for (sp in order) {
            if (!seatsDone && sp.z >= 100f) { people(c, s); seatsDone = true }
            card(c, sp, s)
        }
        if (!seatsDone) people(c, s)
        if (s.game == Game.FUSE) bomb(c, s)
        for (sp in spoons) if (sp.owner >= 0) Props.spoon(c, style, sp.x.at, sp.y.at, 92 * d * sp.size.at, sp.turn.at)
        me(c, s)
        s.mine?.clock?.let { bar(c, it) }
        cascade?.let { box.set(0f, 0f, w, h); p.reset(); p.isFilterBitmap = true; c.drawBitmap(it, null, box, p) }
        fx.drawWaves(c); fx.drawSpecks(c)
        for (f in flyers) thrown(c, f)
        for ((place, bubble) in fx.bubbles) {
            if (place == s.me || place < 0) fx.drawBubble(c, bubble, myX, lineY - 26 * d, false, w)
            else guy(place).let { fx.drawBubble(c, bubble, it.x, it.y + it.r + 4 * d, true, w) }
        }
        fx.drawWords(c, w, h)
        if (gavel >= 0) bang(c)
        cries.draw(c)
        c.restore()
        if (gold > 0.02f) court(c)
        for (sp in splats) splat(c, sp)
    }

    /** Draws every card as a block of colour that is its number, so that a test can tell which one is really on top. */
    fun drawNumbers(c: Canvas) {
        for (sp in sprites.values.sortedBy { it.z }) {
            if (sp.owner != show?.me || sp.zone == Zone.PILE) continue
            c.save(); c.translate(sp.x.at, sp.y.at + if (sp.dim) LOW * d else 0f); c.rotate(sp.turn.at); c.scale(sp.size.at, sp.size.at)
            pen.reset(); pen.isAntiAlias = false; pen.color = Color.BLACK or sp.id
            c.drawRect(-cw / 2, -ch / 2, cw / 2, ch / 2, pen); c.restore()
        }
    }

    private fun guise(place: Int): Guise = view?.seat(place)?.guise ?: Guise()
    private fun guyColor(place: Int): Int = style.seats[guise(place).colour.mod(style.seats.size)]

    // --- Making a scene ---

    /** [key] is whoever's doing it, and [n] is how many times. */
    fun cheer(key: String, what: Emote, n: Int) {
        val mine = key == view?.you
        if (show == null || !mine && !hearOthers) return
        val place = view?.seats?.firstOrNull { it.key == key }?.place ?: -1
        val (x, y) = when { mine -> myX to lineY - 18 * d; place >= 0 && place != show?.me -> guy(place).run { this.x to this.y }; else -> w - 24 * d to h * 0.6f }
        val fuss = fusses.getOrPut(key) { Fuss() }
        if (fuss.what != what.what || time - fuss.at > 1.3f) fuss.n = 0
        fuss.what = what.what; fuss.at = time
        var big = false
        repeat(n.coerceIn(1, 12)) {
            fuss.n++
            if (fuss.n % 10 == 0) { big = true; cries.mega(what, fuss.n, x, y) } else cries.add(what, x, y, mine || place < 0, fuss.n, full)
        }
        Feel.cheer(what.sound, mine, big)
        if (place >= 0) guy(place).let { it.squash.v += 3f; it.mood = Mood.SILLY; it.moodFor = 1.2f }
    }

    // --- The judge ---

    private fun bang(c: Canvas) {
        // Up, down, up, down, and then out of the way.
        val swing = when { gavel < 0.34f -> 62f * sin(gavel / 0.34f * PI.toFloat() / 1.35f).coerceAtLeast(0f) * (1 - (gavel / 0.34f).let { it * it * it * it }); gavel < 0.62f -> 46f * sin((gavel - 0.34f) / 0.28f * PI.toFloat()); else -> 0f }
        val a = min(1f, gavel * 7) * ((2.1f - gavel) * 2.4f).coerceIn(0f, 1f)
        Props.gavel(c, w * 0.4f, h * 0.53f, 118 * d, swing - 8, a)
    }

    private var shine: android.graphics.SweepGradient? = null
    private val shining = Matrix()

    /** A gold frame round everything, for as long as the decision's yours. */
    private fun court(c: Canvas) {
        pen.reset(); pen.isAntiAlias = true; pen.style = Paint.Style.STROKE
        val r = 30 * d
        val shine = shine ?: android.graphics.SweepGradient(0f, 0f, intArrayOf(GOLD[1], GOLD[0], Color.parseColor("#FFF6CF"), GOLD[0], GOLD[1], GOLD[0], GOLD[1]), floatArrayOf(0f, 0.1f, 0.16f, 0.24f, 0.5f, 0.72f, 1f)).also { shine = it }
        shining.setRotate(if (full) time * 70 % 360 else 40f); shining.postTranslate(w / 2, h / 2)
        shine.setLocalMatrix(shining)
        pen.strokeWidth = 26 * d; pen.color = fade(GOLD[0], 0.16f * gold * (0.8f + 0.2f * sin(time * 3))); c.drawRoundRect(0f, 0f, w, h, r, r, pen)
        pen.shader = shine; pen.alpha = (255 * gold).toInt(); pen.strokeWidth = 7 * d
        c.drawRoundRect(3 * d, 3 * d, w - 3 * d, h - 3 * d, r, r, pen); pen.shader = null
    }

    /** Your own face, when you haven't got a seat. */
    private val mine = Kept()
    private val room = RectF()

    /** Everything about somebody that would mean drawing them again. */
    private data class Pose(val look: Look, val guise: Guise, val r: Float, val mood: Mood, val blink: Boolean, val gx: Float, val gy: Float, val wig: Boolean)

    private fun folk(c: Canvas, kept: Kept, guise: Guise, r: Float, mood: Mood, blink: Boolean, gx: Float, gy: Float, alpha: Float = 1f, wig: Boolean = false) {
        room.set(-r * 2.4f, -r * 2.6f, r * 2.4f, r * 2f)
        kept.draw(c, room, time, if (full && Folk.fidgets(guise)) 1 / 32f else Kept.NEVER, Pose(style.look, guise, r, mood, blink, gx, gy, wig), alpha) { Folk.draw(it, style, guise, r, mood, blink, gx, gy, time, wig = wig) }
    }

    /** You, next to the words above your cards. While you're waiting to judge, you get to be enormous. */
    private fun me(c: Canvas, s: Show) {
        if (s.over) return
        val guise = view?.seats?.firstOrNull { it.key == view?.you }?.guise ?: return
        val g = if (s.me >= 0) guy(s.me) else null
        val mood = g?.mood ?: Mood.HAPPY
        val judge = s.game == Game.TASTE && s.turn == s.me && s.me >= 0
        val q = ((g?.squash?.at ?: 0f) * 0.09f).coerceIn(-0.3f, 0.3f)
        if (judge && !s.judging) {
            val y = (lineY + h - bottom) / 2 + 26 * d; val r = min(62 * d, w * 0.17f)
            halos.draw(c, Halo.JUDGE, w / 2, y, r * 2.3f, GOLD[0], 0.5f)
            c.save(); c.translate(w / 2, y + sin(time * 2) * 3 * d); c.scale(1 + q, 1 - q)
            folk(c, g?.kept ?: mine, guise, r, if (mood == Mood.CALM) Mood.SMUG else mood, (g?.blink ?: 1f) < 0, if (full) (sin(time * 0.9f) * 12).toInt() / 12f else 0.6f, -0.4f, wig = true); c.restore()
            return
        }
        c.save(); c.translate(myX, lineY + (g?.jump?.at ?: 0f) * 0.4f); c.scale(1 + q, 1 - q)
        folk(c, g?.kept ?: mine, guise, 14 * d, mood, (g?.blink ?: 1f) < 0, 0.6f, -0.6f, wig = judge); c.restore()
        if (s.game == Game.FUSE || s.game == Game.SPOONS) hearts(c, s.mine?.score ?: 0, myX, lineY + 24 * d)
    }

    private fun hearts(c: Canvas, n: Int, x: Float, y: Float) {
        for (i in 0 until n) { pen.reset(); pen.isAntiAlias = true; pen.color = style.bad; c.save(); c.translate(x + (i - (n - 1) / 2f) * 13 * d, y); c.scale(11 * d, 11 * d); c.drawPath(Shapes.heart, pen); c.restore() }
    }

    /** What's under the pile: the colour to match, and which way play is going. */
    private fun underPile(c: Canvas, s: Show) {
        if (s.over) return
        val going = s.game == Game.SHITHEAD || s.game == Game.RIOT || s.game == Game.FUSE
        if (pond) for (k in 0..2) {
            // Ripples.
            val a = (time * 0.22f + k / 3f) % 1f
            pen.reset(); pen.isAntiAlias = true; pen.style = Paint.Style.STROKE; pen.strokeWidth = 2.4f * d; pen.color = fade(if (style.pale) style.suits[3] else WATER[1], 0.55f * (1 - a) * min(1f, a * 5))
            c.drawOval(w / 2 - cw * (0.7f + 1.5f * a), pileY + ch * 0.1f - ch * (0.45f + 0.75f * a), w / 2 + cw * (0.7f + 1.5f * a), pileY + ch * 0.1f + ch * (0.45f + 0.75f * a), pen)
        }
        if (s.game == Game.SEVENS) {
            val z = sevenSize(s)
            for (suit in app.ludus.core.Suit.entries) if (s.pile.none { it.face.suit == suit }) {
                val (x, y) = slot(s, Face.plain(7, suit))
                pen.reset(); pen.isAntiAlias = true; pen.style = Paint.Style.STROKE; pen.strokeWidth = 2 * d; pen.color = fade(style.chalk, 0.4f)
                box.set(x - cw * z / 2, y - ch * z / 2, x + cw * z / 2, y + ch * z / 2); c.drawRoundRect(box, cw * 0.08f, cw * 0.08f, pen)
                pen.style = Paint.Style.FILL; c.save(); c.translate(x, y); c.scale(cw * z * 0.4f, cw * z * 0.4f); c.drawPath(Shapes.suit(suit), pen); c.restore()
            }
        }
        if (s.colour in 0..3) {
            halos.draw(c, Halo.PILE, pileX, pileY, cw * 1.9f, style.riot[s.colour])
        }
        if (going) {
            pen.reset(); pen.isAntiAlias = true; pen.style = Paint.Style.STROKE; pen.strokeCap = Paint.Cap.ROUND; pen.strokeWidth = 3 * d
            pen.color = fade(style.chalk, 0.26f)
            if (style.look == Look.NEON) pen.blendMode = BlendMode.PLUS
            val r = cw * 1.86f
            box.set(w / 2 - r, pileY - r * 0.86f, w / 2 + r, pileY + r * 0.86f)
            for (k in 0..2) {
                val a = ring.at + k * 120
                c.drawArc(box, a, 62f, false, pen)
                val tip = Math.toRadians((if (s.clockwise) a + 62 else a).toDouble())
                val tx = box.centerX() + r * cos(tip).toFloat(); val ty = pileY + r * 0.86f * sin(tip).toFloat()
                val way = Math.toDegrees(tip).toFloat() + if (s.clockwise) 90 else -90
                c.save(); c.translate(tx, ty); c.rotate(way); c.drawLine(-8 * d, -7 * d, 0f, 0f, pen); c.drawLine(-8 * d, 7 * d, 0f, 0f, pen); c.restore()
            }
        }
        if (s.pile.isEmpty() && s.game != Game.TASTE && s.game != Game.FISH && s.game != Game.SEVENS && s.game != Game.SPOONS && s.game != Game.MAID) {
            pen.reset(); pen.isAntiAlias = true; pen.style = Paint.Style.STROKE; pen.strokeWidth = 2 * d; pen.color = fade(style.chalk, 0.3f)
            val k = if (s.game == Game.SNAP) 1.75f else 1.1f
            box.set(pileX - cw * k / 2, pileY - ch * k / 2, pileX + cw * k / 2, pileY + ch * k / 2)
            c.drawRoundRect(box, cw * 0.1f, cw * 0.1f, pen)
        }
    }

    private fun still(c: Canvas, x: Float, y: Float, turn: Float, size: Float, shadow: Boolean = true, alpha: Float = 1f) {
        c.save(); c.translate(x, y); c.rotate(turn); c.scale(size, size)
        p.reset(); p.isFilterBitmap = true; p.isAntiAlias = true
        if (shadow) { val e = cw * CardArt.PAD; box.set(-cw / 2 - e, -ch / 2 - e + 3 * d, cw / 2 + e, ch / 2 + e + 3 * d); p.alpha = (110 * alpha).toInt(); c.drawBitmap(art.shadow, null, box, p) }
        p.alpha = (255 * alpha).toInt()
        box.set(-cw / 2, -ch / 2, cw / 2, ch / 2); c.drawBitmap(art.back, null, box, p)
        c.restore()
    }

    private fun label(c: Canvas, text: String, x: Float, y: Float, size: Float, color: Int, alpha: Float = 1f, bold: Boolean = false, most: Float = Float.MAX_VALUE) {
        pen.reset(); pen.isAntiAlias = true
        (if (bold) style.display else style.body).on(pen)
        pen.textSize = size * d * if (bold) style.swell else 1f; pen.textAlign = Paint.Align.CENTER; pen.color = fade(color, alpha)
        val wide = pen.measureText(text)
        if (wide > most) pen.textScaleX = (most / wide).coerceAtLeast(0.6f)
        c.drawText(text, x, y - (pen.ascent() + pen.descent()) / 2, pen)
    }

    private fun decks(c: Canvas, s: Show) {
        if (hasDeck && s.deck > 0) {
            val n = (s.deck / 9 + 1).coerceAtMost(7)
            for (i in 0 until n) still(c, deckX - i * 0.7f * d, pileY - i * 1.8f * d, 0f, 1.1f, i == 0)
            label(c, "${s.deck}", deckX, pileY + ch * 0.55f + 15 * d, 14f, style.chalk, 0.8f)
        }
        if (s.gone > 0) for (i in 0 until min(5, s.gone / 6 + 1)) still(c, w - cw * 0.02f, pileY + ch * 0.75f + i * 2 * d, 60f + i * 37, 0.42f, i == 0, 0.8f)
        if (s.game == Game.SNAP) {
            for (o in others) { val g = guy(o); heap(c, g.x, g.y + g.r + 44 * d, s.places[o].stack, 0.36f) }
            s.mine?.let { heap(c, w / 2, h - bottom - 236 * d, it.stack, 0.62f) }
        }
    }

    private fun heap(c: Canvas, x: Float, y: Float, n: Int, size: Float) {
        for (i in 0 until ((n + 3) / 4).coerceAtMost(9)) still(c, x, y - i * 1.6f * d, jitter(i + 3, 2) * 8, size, i == 0)
        label(c, "$n", x, y + ch * size / 2 + 13 * d, if (size > 0.5f) 18f else 14f, if (n == 0) style.bad else style.chalk, 1f, true)
    }

    private fun card(c: Canvas, sp: Sprite, s: Show) {
        val open = sp.flip.at > 0.5f && sp.face != Face.Back
        val picture = if (open) picture(sp) else art.back
        val bob = if (sp.glow && full && !still && held == 0) sin(time * 2.6f + sp.x.to / w * 7) * 2.2f * d - 2 * d else 0f
        val lift = sp.lift.at.coerceIn(0f, 1.4f)
        val turn = sp.turn.at + (sp.x.v / (140 * d)).coerceIn(-13f, 13f)
        val size = sp.size.at * (1 + lift * 0.1f)
        val squeeze = abs(cos(PI.toFloat() * sp.flip.at)).coerceAtLeast(0.03f)
        val low = if (sp.dim) LOW * d else 0f
        c.save()
        c.translate(sp.x.at, sp.y.at + bob + low)
        c.rotate(turn)
        c.scale(size * squeeze, size)
        p.reset(); p.isFilterBitmap = true; p.isAntiAlias = true
        val e = cw * CardArt.PAD
        if (sp.burning < 0) {
            val sx = (tiltX * 5 + lift * 8) * d / size; val sy = (3 + lift * 20) * d / size
            box.set(-cw / 2 - e + sx, -ch / 2 - e + sy, cw / 2 + e + sx, ch / 2 + e + sy)
            p.alpha = (125 - 45 * lift).toInt().coerceIn(0, 255)
            c.drawBitmap(art.shadow, null, box, p)
            p.alpha = 255
        }
        if (sp.glow && style.look == Look.NEON) { p.alpha = 150; p.colorFilter = tint(style.accent); box.set(-cw / 2 - e, -ch / 2 - e, cw / 2 + e, ch / 2 + e); c.drawBitmap(art.shadow, null, box, p); p.colorFilter = null; p.alpha = 255 }
        box.set(-cw / 2, -ch / 2, cw / 2, ch / 2)
        if (sp.burning >= 0) {
            val sh = BitmapShader(picture, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply { setLocalMatrix(Matrix().apply { setScale(cw / picture.width, ch / picture.height); }) }
            c.translate(-cw / 2, -ch / 2); box.set(0f, 0f, cw, ch)
            if (!burning.on(p, sh, cw, ch, sp.burning, sp.seed * 40, if (style.look == Look.NEON) style.accent else FIRE[1])) { p.shader = sh; p.alpha = (255 * (1 - sp.burning)).toInt() }
            c.drawRect(box, p)
            c.restore()
            return
        }
        if (sp.dim) p.colorFilter = dimmer
        if (sp.zone == Zone.PILE && s.game == Game.SHITHEAD && sp.face.pack == Pack.PLAIN && sp.face.rank == 8 && House.GHOSTS in house && !sp.flying) p.alpha = 175
        c.drawBitmap(picture, null, box, p)
        p.colorFilter = null
        if (sp.id in picked || sp.glow && sp.zone == Zone.ANSWER) {
            pen.reset(); pen.isAntiAlias = true; pen.style = Paint.Style.STROKE; pen.strokeWidth = 3.4f * d / size; pen.color = if (style.look == Look.CLASSIC) style.good else style.accent
            c.drawRoundRect(box, cw * style.corner, cw * style.corner, pen)
        }
        if (open && size > 0.6f && picture !== art.back) art.eyes(sp.face)?.let { eyes(c, it, sp, s) }
        c.restore()
    }

    private fun tint(color: Int) = android.graphics.BlendModeColorFilter(color, BlendMode.SRC_IN)

    /** The faces of the cards with personality: they watch, blink, and know what's about to happen to them. */
    private fun eyes(c: Canvas, e: Eyes, sp: Sprite, s: Show) {
        val mine = sp.owner == s.me && sp.zone != Zone.PILE
        val mood = when {
            sp.id == held || sp.id in picked -> if (sp.face.pack == Pack.PLAIN && sp.face.rank == 10) Mood.SMUG else Mood.HAPPY
            sp.lift.at > 0.35f -> Mood.SILLY
            sp.dim -> Mood.SLEEPY
            sp.zone == Zone.PILE && s.pile.lastOrNull()?.id != sp.id -> Mood.SCARED
            else -> e.mood
        }
        // Your own cards look up at the pile. The ones on the pile look at whoever's turn it is.
        val (lx, ly) = if (mine) pileX to pileY else at(s.turn)
        val dx = lx - sp.x.at; val dy = ly - sp.y.at
        val far = hypot(dx, dy).coerceAtLeast(1f)
        val blink = (time * 0.7f + sp.seed * 9) % 3.1f < 0.09f
        Folk.face(c, (e.x - 0.5f) * cw, (e.y - CardArt.TALL / 2) * cw, e.gap * cw, e.size * cw, mood, blink, dx / far, dy / far, e.ink)
    }

    private fun people(c: Canvas, s: Show) {
        for (place in others) {
            val g = guy(place)
            val seat = view?.seat(place)
            val one = s.places[place]
            val turn = place == s.turn && s.game != Game.SNAP
            val color = guyColor(place)
            val out = one.mark == Mark.OUT && !s.over
            val x = g.x; val y = g.y + g.jump.at + if (turn && full) sin(time * 5) * 1.6f * d else 0f
            if (turn) halos.draw(c, Halo.TURN, x, y, g.r * (1.75f + 0.12f * sin(time * 4)), if (style.look == Look.NEON) color else style.good, 0.8f)
            one.clock?.let { ring(c, it, x, y, g.r * 1.17f) }
            // Whoever could be chosen for the card that's picked.
            if (held == 0 && wants(s) && can(s, place) || s.game == Game.MAID && place == s.target) {
                pen.reset(); pen.isAntiAlias = true; pen.style = Paint.Style.STROKE; pen.strokeWidth = 3 * d; pen.color = fade(style.good, 0.65f + 0.35f * sin(time * 7))
                c.drawCircle(x, y, g.r * 1.32f + 2 * d * sin(time * 7), pen)
            }
            c.save()
            val q = (g.squash.at * 0.09f).coerceIn(-0.3f, 0.3f)
            c.translate(x, y); c.scale(1 + q, 1 - q)
            val alpha = if (seat?.here == false || out) 0.45f else 1f
            val gaze = if (s.turn == s.me || s.turn < 0 || turn) 0f to 1f else guy(s.turn).let { val dx = it.x - g.x; val dy = it.y - g.y; val f = hypot(dx, dy).coerceAtLeast(1f); dx / f to dy / f }
            folk(c, g.kept, guise(place), g.r, if (seat?.here == false) Mood.SLEEPY else g.mood, g.blink < 0, gaze.first, gaze.second, alpha, wig = s.game == Game.TASTE && place == s.turn && !s.over)
            c.restore()
            label(c, seat?.name ?: "", x, g.y + g.r + 11 * d, 13f, style.chalk, if (out) 0.5f else 1f, most = w / others.size - 6 * d)
            badge(c, s, one, place, x, y, g.r)
        }
    }

    // --- Time running out ---

    /** When the last table arrived, which is when its clocks were right. */
    private var clockAt = 0f
    private var ticked = 0
    private val clocks: Boolean get() = show?.places?.any { it.clock != null } == true
    private fun left(clock: Clock) = (clock.left - (time - clockAt) * 1_000).coerceAtLeast(0f)
    private fun hue(clock: Clock): Int { val k = left(clock) / clock.of; return if (left(clock) < 5_000 || k < 0.25f) style.bad else if (k < 0.5f) blend(style.good, style.bad, (0.5f - k) * 4) else style.good }

    /** Your last five seconds are loud. */
    private fun tickClock() {
        val clock = show?.mine?.clock ?: run { ticked = 0; return }
        val n = kotlin.math.ceil(left(clock) / 1_000).toInt()
        if (n in 1..5 && n != ticked && clock.of > 3_000) { Feel.hurry(n); fx.pop(w / 2, lineY - 44 * d, "$n", style.bad, 34f + (5 - n) * 5) }
        ticked = n
    }

    private fun ring(c: Canvas, clock: Clock, x: Float, y: Float, r: Float) {
        pen.reset(); pen.isAntiAlias = true; pen.style = Paint.Style.STROKE; pen.strokeCap = Paint.Cap.ROUND; pen.strokeWidth = 3.5f * d
        pen.color = fade(style.chalk, 0.18f); c.drawCircle(x, y, r, pen)
        pen.color = hue(clock); c.drawArc(x - r, y - r, x + r, y + r, -90f, 360 * left(clock) / clock.of, false, pen)
    }

    /** Your own, under the words above your cards. */
    private fun bar(c: Canvas, clock: Clock) {
        val half = min(120 * d, w * 0.3f); val y = lineY + 14 * d; val k = left(clock) / clock.of
        val fat = if (left(clock) < 5_000) (3 + 1.5f * abs(sin(time * 6))) * d else 2.5f * d
        pen.reset(); pen.isAntiAlias = true
        pen.color = fade(style.chalk, 0.2f); c.drawRoundRect(w / 2 - half, y - 2.5f * d, w / 2 + half, y + 2.5f * d, 3 * d, 3 * d, pen)
        pen.color = hue(clock); c.drawRoundRect(w / 2 - half * k, y - fat, w / 2 + half * k, y + fat, fat, fat, pen)
    }

    private fun badge(c: Canvas, s: Show, one: app.ludus.core.Place, place: Int, x: Float, y: Float, r: Float) {
        val count = one.hand.size
        val left = when (s.game) {
            Game.TASTE, Game.PRESIDENT -> "${one.score}"
            Game.FUSE, Game.SPOONS -> null
            Game.SNAP -> null
            else -> if (count > 0) "$count" else null
        }
        if (left != null && !s.over) {
            pen.reset(); pen.isAntiAlias = true; pen.color = if (count == 1 && s.game == Game.RIOT) style.bad else if (style.look == Look.CLASSIC) Color.WHITE else style.panel
            c.drawCircle(x + r * 0.86f, y - r * 0.72f, 10 * d, pen)
            label(c, left, x + r * 0.86f, y - r * 0.72f, 12f, if (count == 1 && s.game == Game.RIOT) Color.WHITE else if (style.look == Look.CLASSIC) style.ink else style.onPanel)
        }
        if (s.game == Game.FUSE) hearts(c, one.score, x, y + r + 27 * d)
        if (s.game == Game.SPOONS) hearts(c, one.score, x, y + r + 24 * d + ch * 0.36f)
        val tag = when (one.mark) {
            Mark.READY -> "Ready"; Mark.PASSED -> "Passed"; Mark.OUT -> if (s.game == Game.FUSE || s.game == Game.SPOONS) "Out" else if (s.game == Game.MAID) "Safe" else "Done"; Mark.GRABBED -> "Got one"; Mark.LAST -> if (s.game == Game.RIOT) "Last one" else null
            Mark.PRESIDENT -> "President"; Mark.SCUM -> "Scum"; Mark.DOUBLE -> "Plays two"; Mark.JUDGE -> "Judge"; Mark.THINKING -> "Thinking"; else -> null
        } ?: return
        if (s.over) return
        val low = if (s.game == Game.TASTE || one.hand.isEmpty()) y + r + 27 * d else y + r * 0.68f
        pen.reset(); pen.isAntiAlias = true; style.body.on(pen); pen.textSize = 11 * d
        val half = pen.measureText(tag) / 2 + 6 * d
        val hot = one.mark == Mark.PRESIDENT || one.mark == Mark.JUDGE || one.mark == Mark.LAST || one.mark == Mark.GRABBED
        pen.color = if (hot) style.good else style.panel
        c.drawRoundRect(x - half, low - 8 * d, x + half, low + 8 * d, 8 * d, 8 * d, pen)
        label(c, tag, x, low, 11f, if (hot) Color.parseColor("#1A1208") else style.onPanel)
    }

    private fun bomb(c: Canvas, s: Show) {
        val z = bombSize.at
        if (z < 0.03f) return
        val r = 34 * d
        val mine = s.turn == s.me
        val beat = 1 + throb * throb * 0.09f
        c.save()
        c.translate(bombX.at, bombY.at + if (full && !mine) sin(time * 3) * 2 * d else 0f)
        c.rotate((bombX.v / (40 * d)).coerceIn(-28f, 28f)); c.scale(z * beat, z * beat)
        pen.reset(); pen.isAntiAlias = true
        // The rope, which gets no shorter to look at. That would give it away.
        pen.style = Paint.Style.STROKE; pen.strokeCap = Paint.Cap.ROUND; pen.strokeWidth = 4 * d; pen.color = Color.parseColor("#C9A36A")
        c.drawPath(Path().apply { moveTo(0f, -r); cubicTo(0f, -r - 14 * d, 13 * d, -r - 2 * d, 13 * d, -r - 13 * d) }, pen)
        pen.style = Paint.Style.FILL; pen.color = Color.parseColor("#33343A"); c.drawRoundRect(-9 * d, -r - 5 * d, 9 * d, -r + 7 * d, 3 * d, 3 * d, pen)
        pen.shader = RadialGradient(-r * 0.35f, -r * 0.4f, r * 1.7f, intArrayOf(Color.parseColor(if (style.look == Look.NEON) "#3A2A66" else "#5A5D68"), Color.parseColor("#16171C")), null, Shader.TileMode.CLAMP)
        c.drawCircle(0f, 0f, r, pen); pen.shader = null
        if (style.look == Look.NEON) { pen.style = Paint.Style.STROKE; pen.strokeWidth = 2.4f * d; pen.color = style.accent; pen.setShadowLayer(9 * d, 0f, 0f, style.accent); c.drawCircle(0f, 0f, r, pen); pen.clearShadowLayer(); pen.style = Paint.Style.FILL }
        pen.color = fade(Color.WHITE, 0.55f); c.save(); c.rotate(-38f); c.drawOval(-r * 0.2f, -r * 0.82f, r * 0.26f, -r * 0.6f, pen); c.restore()
        pen.blendMode = BlendMode.PLUS
        pen.shader = RadialGradient(13 * d, -r - 14 * d, 13 * d, intArrayOf(Color.WHITE, FIRE[0], 0), floatArrayOf(0f, 0.35f, 1f), Shader.TileMode.CLAMP)
        c.drawCircle(13 * d, -r - 14 * d, (10 + 3 * sin(time * 40)) * d, pen); pen.shader = null; pen.blendMode = null
        if (mine && s.fuse >= 0) label(c, "${s.fuse}", 0f, 2 * d, 30f, Color.WHITE, 1f, true)
        else Folk.face(c, 0f, -4 * d, 10 * d, 7.5f * d, if (mine) Mood.CROSS else Mood.SMUG, time % 3.4f < 0.1f, 0f, 1f, Color.parseColor("#0B0B0E"))
        c.restore()
    }

    private fun emoji(c: Canvas, text: String, x: Float, y: Float, size: Float, turn: Float, alpha: Float = 1f) {
        c.save(); c.translate(x, y); c.rotate(turn); stamps.draw(c, text, false, size * d, alpha); c.restore()
    }

    private fun thrown(c: Canvas, f: Flyer) {
        val t = f.t.coerceIn(0f, 1f)
        emoji(c, TOSSES[f.what], f.x0 + (f.x1 - f.x0) * t, f.y0 + (f.y1 - f.y0) * t - sin(t * PI.toFloat()) * 120 * d, 34f + (if (f.at == show?.me) 60 * t * t else 0f), f.t * f.spin)
    }

    /** What's left on the inside of your screen after somebody hits you. */
    private fun splat(c: Canvas, sp: Splat) {
        val a = ((3.2f - sp.age) / 1.6f).coerceIn(0f, 1f)
        if (sp.what == "soot") {
            pen.reset(); pen.shader = RadialGradient(w / 2, h / 2, h * 0.62f, intArrayOf(0, fade(Color.BLACK, 0.85f * a)), floatArrayOf(0.45f, 1f), Shader.TileMode.CLAMP); c.drawRect(0f, 0f, w, h, pen); pen.shader = null
        } else emoji(c, sp.what, sp.x, sp.y + sp.age * sp.age * 26 * d, 150f * (1 + 0.25f * kotlin.math.exp(-sp.age * 9)), sp.turn, a)
    }

    /** Whether anything's moving fast enough to be worth every frame that the screen can show. */
    val busy: Boolean get() = held != 0 || hover != 0 || !fx.quiet || !cries.quiet || flyers.isNotEmpty() || splats.isNotEmpty() || washed > 0 || scene.moving || gavel >= 0 || abs(gold - 0.5f) in 0f..0.49f || throb > 0 ||
        zoom.moves(0.002f) || abs(ring.v) > 20 || bombSize.moves(0.01f) || bombX.moves(1f) || bombY.moves(1f) || cascade != null && (ghostLeft > 0 || ghosts.isNotEmpty()) ||
        sprites.values.any { it.wait > 0 || it.burning >= 0 || it.x.moves(0.5f) || it.y.moves(0.5f) || it.turn.moves(0.2f) || it.flip.moves(0.01f) || it.size.moves(0.005f) || it.lift.moves(0.02f) } ||
        guys.values.any { it.jump.moves(0.5f) || it.squash.moves(0.05f) } || spoons.any { it.x.moves(0.5f) || it.y.moves(0.5f) || it.turn.moves(0.5f) || it.size.moves(0.01f) }

    /** Whether anything is moving that you'd miss if the drawing stopped. */
    val restless: Boolean get() = full || !fx.quiet || later.isNotEmpty() || flyers.isNotEmpty() || !cries.quiet || clocks || cascade != null || sprites.values.any { it.wait > 0 || it.burning >= 0 || !it.x.still || !it.y.still || !it.flip.still }

    companion object {
        /** Things to throw at each other. */
        val TOSSES = listOf("🍅", "❤️", "❄️", "💩", "🎉")
        private val GOLD = intArrayOf(Color.parseColor("#FFD55E"), Color.parseColor("#C8871A"), Color.parseColor("#FFF1B8"))
        private val WATER = intArrayOf(Color.parseColor("#5CC8FF"), Color.parseColor("#BDEBFF"), Color.WHITE)
        private val FIRE = intArrayOf(Color.parseColor("#FFD35C"), Color.parseColor("#FF8A1F"), Color.parseColor("#FF4A1C"))
        /** How tall the tray of emotes is, more or less. */
        private const val TRAY = 292
        /** The games where not every card will do. */
        private val GUESSING = setOf(Game.SHITHEAD, Game.RIOT, Game.PRESIDENT, Game.SEVENS)
        /** How far cards that can't be played sink. */
        private const val LOW = 7
        /** Seconds between the ticks of the bomb, from plenty of time to none at all. */
        private val BEATS = floatArrayOf(1.25f, 0.85f, 0.52f, 0.3f, 0.15f)
    }
}
