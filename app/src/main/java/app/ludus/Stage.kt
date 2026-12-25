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
import app.ludus.core.Do
import app.ludus.core.Face
import app.ludus.core.Fx
import app.ludus.core.Game
import app.ludus.core.House
import app.ludus.core.Mark
import app.ludus.core.Pack
import app.ludus.core.Show
import app.ludus.core.Together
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
        val seed = (id * 7919 % 1000) / 1000f
    }

    private class Guy(val place: Int) {
        var x = 0f; var y = 0f; var r = 1f
        val jump = Spring(0f); val squash = Spring(0f)
        var mood = Mood.CALM; var moodFor = 0f
        var blink = Random.nextFloat() * 4
    }

    private class Flyer(val what: Int, val x0: Float, val y0: Float, val x1: Float, val y1: Float, val at: Int, val spin: Float) { var t = 0f }
    private class Splat(val what: String, val x: Float, val y: Float, val turn: Float) { var age = 0f }
    private class Ghost(val sprite: Bitmap, var x: Float, var y: Float, var vx: Float, var vy: Float)

    // --- What the app sets ---

    var style: Style = Style.of(Look.CLASSIC, shelf)
        private set
    private lateinit var art: CardArt
    private lateinit var backdrop: Backdrop
    lateinit var fx: Effects
        private set
    private val burning = Burning()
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
        backdrop = Backdrop(style)
        if (cw > 0) art = CardArt(shelf, style, (cw * 1.25f).toInt().coerceAtLeast(40))
        Feel.look = style.look
    }

    /** Paints a game's cards before they're needed, off the main thread. */
    fun warm(faces: Collection<Face>) { if (this::art.isInitialized) { val a = art; Thread({ runCatching { a.warm(faces) } }, "ludus-paint").apply { priority = Thread.MIN_PRIORITY }.start() } }

    private fun after(seconds: Float, what: () -> Unit) { if (still) what() else later += (time + seconds) to what }

    // --- Where people sit ---

    private val others: List<Int> get() {
        val s = show ?: return emptyList()
        val n = s.places.size
        return if (s.me < 0) s.places.indices.toList() else (1 until n).map { (s.me + it) % n }
    }

    private fun guy(place: Int) = guys.getOrPut(place) { Guy(place) }

    /** Where things to do with a player happen. */
    private fun at(place: Int): Pair<Float, Float> = if (place == show?.me || place < 0) w / 2 to h - bottom - ch * 1.3f else guy(place).let { it.x to it.y }

    private val pileX: Float get() = if (hasDeck) w / 2 + cw * 0.68f else w / 2
    private val pileY: Float get() = when (show?.game) {
        Game.TASTE -> top + 134 * d + ch * 0.95f
        Game.SNAP -> h * 0.43f
        Game.FUSE -> h * 0.4f
        Game.SHITHEAD -> h * 0.435f
        else -> h * 0.45f
    }
    private val deckX: Float get() = w / 2 - cw * 0.78f
    private val hasDeck: Boolean get() = when (show?.game) { Game.SHITHEAD, Game.RIOT, Game.FUSE -> true; else -> false }
    private val wordsY: Float get() = if (show?.game == Game.TASTE) h * 0.5f else pileY + ch * 0.62f

    // --- What's true now ---

    fun show(next: View) {
        val before = show
        val after = next.show
        val fresh = before == null || after == null || before.game != after.game || before.places.size != after.places.size
        view = next
        show = after
        house = next.house
        if (after == null) {
            sprites.clear(); order.clear(); picked = emptyList(); spots = emptyList(); hint = null
            fx.clear(); later.clear(); endCascade(); guys.clear()
            return
        }
        if (fresh) { sprites.clear(); picked = emptyList(); fx.clear(); later.clear(); endCascade(); guys.clear(); bombSize.snap(0f) }
        if (after.over && before?.over == false) later.clear()
        aim(beats = next.beats, before = before.takeUnless { fresh })
        for (beat in next.beats) happen(beat, before)
        for (toss in next.tosses) fly(toss.from, toss.to, toss.what)
        if (after.turn == after.me && after.me >= 0 && !after.over && before?.turn != after.turn && after.game != Game.SNAP) Feel.yourGo()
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
            if (s.game != Game.TASTE) one.hand.forEachIndexed { i, c ->
                val n = one.hand.size
                val gap = if (n > 1) min(cw * mini * 0.5f, (room - cw * mini) / (n - 1)) else 0f
                val k = i - (n - 1) / 2f
                val open = s.over && canSee(c)
                put(c, Zone.HAND, place, g.x + k * gap, handY + abs(k) * abs(k) * 0.16f * d * min(1f, 6f / n), (k * 5f * min(1f, 7f / n)), if (open) mini * 1.1f else mini, 10f + i)
            }
            // With a full table there's less room for each of them.
            val fit = min(1f, (w / others.size - 5 * d) / (cw * 1.05f))
            one.up.forEachIndexed { i, c -> put(c, Zone.UP, place, g.x + (i - (one.up.size - 1) / 2f) * cw * 0.35f * fit, handY + ch * 0.39f, 0f, 0.33f * fit, 9f + i * 0.1f) }
            one.down.forEachIndexed { i, c -> put(c, Zone.DOWN, place, g.x + (i - (one.down.size - 1) / 2f) * cw * 0.35f * fit, handY + ch * 0.39f + 4 * d, 0f, 0.33f * fit, 8f + i * 0.1f) }
        }
        val list = ArrayList<Spot>()
        s.mine?.let { mine(s, it, ::put, list) }
        answers(s, ::put, list)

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
                        s.game == Game.TASTE -> if (sp.zone == Zone.HAND) w / 2 to h + ch * 2 else -cw * 2 to h * 0.3f
                        beats.any { it.fx == Fx.CLEAR } -> w + cw * 1.4f to pileY - ch * 0.4f
                        hasDeck -> deckX to pileY
                        else -> w / 2 to -ch * 2
                    }
                    sp.x.to = tx + (Random.nextFloat() - 0.5f) * cw * 0.3f; sp.y.to = ty; sp.turn.to = (Random.nextFloat() - 0.5f) * 90; sp.flip.to = 0f
                    if (s.game == Game.SNAP || hasDeck) sp.size.to = 0.35f
                }
            }
        }
        picked = picked.filter { id -> s.playable.contains(id) }
        spots = list
        aimBomb(s, jump)
        hint = if (picked.size == 1 && s.game == Game.FUSE) s.mine?.hand?.firstOrNull { it.id == picked[0] }?.face?.takeIf { it.pack == Pack.FUSE }?.trick?.says else null
    }

    private fun seats(s: Show) {
        val n = others.size.coerceAtLeast(1)
        others.forEachIndexed { i, place ->
            val g = guy(place)
            g.x = w * (i + 0.5f) / n
            val off = (g.x - w / 2) / (w / 2)
            g.r = min(23 * d, w / n * 0.3f)
            g.y = top + 74 * d + off * off * 12 * d * if (n > 2) 1 else 0
        }
    }

    private fun jitter(id: Int, k: Int) = ((id * 7331 + k * 977) % 1000) / 1000f - 0.5f

    private fun pile(s: Show, put: (Card, Float, Float, Float, Float, Float) -> Unit) {
        val x = pileX; val y = pileY
        val n = s.pile.size
        s.pile.forEachIndexed { i, c ->
            val back = n - 1 - i
            when (s.game) {
                Game.TASTE -> put(c, x, y, -2f, 1.75f, 100f)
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
            val on = c.id in picked
            val over = c.id == hover
            // The ones on either side make room for the one under your finger.
            val hi = me.hand.indexOfFirst { it.id == hover }
            val push = if (hover != 0 && hi / per == row && hi >= 0 && !over) (if (i > hi) 1 else -1) * cw * 0.42f * (1f - gap / cw).coerceIn(0f, 1f) / (1 + abs(i - hi) * 0.55f) else 0f
            // One row fans out. Several lie flatter, or the corners would hide each other.
            val bend = min(1f, 8f / inRow) * if (rows > 1) 0.45f else 1f
            val x = w / 2 + k * gap
            val y = base - (rows - 1 - row) * rise + k * k * 0.9f * d * bend * bend - if (on) (if (rows > 1) 15 else 24) * d else 0f
            val turn = k * 2.1f * bend
            put(c, Zone.HAND, s.me, x + push, y - if (over) 34 * d else 0f, turn * if (over) 0.3f else 1f, big * if (over) 1.14f else 1f, 400f + i + if (over) 100f else 0f, null)
            val can = c.id in s.playable
            sprites[c.id]?.let { it.dim = !can && s.turn == s.me; it.glow = can && s.turn == s.me && !on }
            rest(c.id, x, y, turn, big, 400f + i)
            list += Spot(c.id, c.face.spoken, RectF(x - cw * big / 2, y - ch * big / 2, x + cw * big / 2, y + ch * big / 2), can, on)
        }
        val high = if (n == 0) 0f else ch * big + (rows - 1) * rise
        val front = me.up.size + me.down.size
        val row = maxOf(me.up.size, me.down.size)
        val live = n == 0 && front > 0
        // A hand that big needs the space more.
        val rowSize = if (live) 1.15f else if (rows > 2) 0.5f else 0.8f
        buttonsY = (h - floor) + high + if (live) ch * rowSize + 46 * d else 40 * d
        val frontY = if (live) floor - ch * rowSize / 2 - 6 * d else h - buttonsY - 30 * d - ch * rowSize / 2
        fun line(cards: List<Card>, zone: Zone, dy: Float, z: Float) = cards.forEachIndexed { i, c ->
            val x = w / 2 + (i - (row - 1) / 2f) * cw * (rowSize + 0.1f)
            val on = c.id in picked
            val y = frontY + dy - if (on || c.id == hover) 18 * d else 0f
            put(c, zone, s.me, x, y, jitter(c.id, 5) * 3, rowSize, z + i * 0.1f + if (c.id == hover) 5 else 0, null)
            val can = c.id in s.playable
            sprites[c.id]?.let { it.dim = live && s.turn == s.me && !can && (zone == Zone.UP || me.up.isEmpty()); it.glow = can && s.turn == s.me && !on }
            rest(c.id, x, frontY + dy - if (on) 18 * d else 0f, 0f, rowSize, z + i * 0.1f)
            if (can || zone == Zone.UP) list += Spot(c.id, (if (zone == Zone.UP) c.face.spoken else "face-down card ${i + 1}"), RectF(x - cw * rowSize / 2, y - ch * rowSize / 2, x + cw * rowSize / 2, y + ch * rowSize / 2), can, on)
        }
        line(me.down, Zone.DOWN, 5 * d, 300f)
        line(me.up, Zone.UP, 0f, 310f)
        lineY = when {
            front > 0 && !live -> frontY - ch * rowSize / 2 - 17 * d
            else -> h - buttonsY - 42 * d
        }
    }

    /** Cards with writing on lie flat, so that you can read them all at once. */
    private fun grid(s: Show, me: app.ludus.core.Place, put: (Card, Zone, Int, Float, Float, Float, Float, Float, String?) -> Unit, list: MutableList<Spot>) {
        val judging = s.answers.any { a -> a.cards.any(::canSee) } || s.buttons.any { it.act == Do.READY } || s.answers.size == s.places.size - 1 && s.answers.isNotEmpty() && s.playable.isEmpty()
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
        lineY = if (judging) pileY + ch * 0.95f + 16 * d else h - buttonsY - 42 * d
    }

    private fun answers(s: Show, put: (Card, Zone, Int, Float, Float, Float, Float, Float, String?) -> Unit, list: MutableList<Spot>) {
        if (s.game != Game.TASTE || s.answers.isEmpty()) return
        val need = s.need.coerceAtLeast(1)
        val opened = s.answers.indexOfLast { a -> a.cards.any(::canSee) }
        val judging = opened >= 0 || s.buttons.any { it.act == Do.READY } || s.answers.size == s.places.size - 1 && s.playable.isEmpty()
        val n = s.answers.size
        if (!judging) {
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
            a.cards.forEachIndexed { j, c ->
                val x = cx + (j - (a.cards.size - 1) / 2f) * cw * size * 1.03f
                put(c, Zone.ANSWER, 1, x, cy, jitter(c.id, 4) * 4, size * if (win) 1.14f else 1f, 200f + i * 2 + j + if (win) 60 else 0, s.texts[c.id])
                sprites[c.id]?.let { it.dim = s.answers.any { o -> o.won } && !win; it.glow = win }
                if (canSee(c)) list += Spot(-(i + 1), "Answer ${i + 1}: ${s.texts[c.id].orEmpty()}", RectF(x - cw * size / 2, cy - ch * size / 2, x + cw * size / 2, cy + ch * size / 2), s.me == s.turn && opened == n - 1 && s.answers.none { o -> o.won }, win)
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
        if (place == show?.me) return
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
            Fx.DEAL -> { Feel.shuffle(); warm(s.places.flatMap { it.hand + it.up }.map { it.face }.filter { it.pack != Pack.TEXT && it != Face.Back }) }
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
            Fx.CLEAR -> { Feel.clear(); fx.wave(pileX, pileY, style.chalk, 200f) }
            Fx.REVOLT -> after(0.25f) { Feel.boom(); fx.shake(16f); fx.flash(bad, 0.4f); wash = bad; washed = 1f; fx.banner("Revolution!", bad, pileY, under = if (s.revolt) "3s are high now" else "Back to normal", hold = 1.4f) }
            Fx.ROUND -> if (s.game == Game.PRESIDENT) {
                Feel.innocent()
                fx.banner(if (mine) "President!" else if (b.whom == me) "Scum!" else "Round ${b.n} over", if (b.whom == me) bad else good, pileY, under = "${name(b.who)} ${if (mine) "are" else "is"} President. ${name(b.whom)} ${if (b.whom == me) "are" else "is"} Scum", hold = 1.9f)
                if (mine) fx.confetti(w / 2, h * 0.55f)
            } else { Feel.shuffle(); art.forgetWords() }
            Fx.TRIBUTE -> { val (tx, ty) = at(b.whom); Feel.deal(); fx.pop(tx, ty, "+${b.n}", style.chalk, 24f) }
            Fx.FLIP -> Feel.deal()
            Fx.SNAP -> {
                Feel.slam(); fx.shake(if (mine) 14f else 8f); fx.flash(Color.WHITE, 0.3f)
                fx.wave(pileX, pileY, if (mine) good else guyColor(b.who), 320f, 0.6f, 16f)
                fx.banner("Snap!", if (mine) good else guyColor(b.who), pileY - ch * 0.2f, under = "${name(b.who)}, in ${"%.2f".format(b.whom / 1000f)} seconds", hold = 1.1f)
                if (mine) fx.confetti(w / 2, pileY, 60)
                mood(b.who, Mood.SMUG, 2.6f, 340f)
            }
            Fx.OOPS -> { if (mine) { Feel.nope(); fx.shake(6f) }; fx.pop(x, y, if (b.n > 0) "Nope! −${b.n}" else "Nope!", bad, 28f); mood(b.who, Mood.SILLY) }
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
            Fx.OUT -> if (s.game != Game.FUSE) {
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

    private fun stepCascade(dt: Float) {
        val b = cascade ?: return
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

    fun step(dt0: Float) {
        val dt = dt0.coerceIn(0f, 0.04f)
        time += dt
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
        for (o in sprites.values) if (o !== sp && o.zone == Zone.PILE) { o.turn.v += (Random.nextFloat() - 0.5f) * 70; o.y.v += 16 * d }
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
            if (sp.owner != s.me || sp.burning >= 0 || sp.leaving) continue
            if (sp.zone != Zone.HAND && (sp.id !in s.playable || sp.zone != Zone.UP && sp.zone != Zone.DOWN)) continue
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

    /** Says whether the finger landed on something of yours. */
    fun down(x: Float, y: Float): Boolean {
        val id = under(x, y)
        if (id == 0) return false
        downX = x; downY = y
        lastX = x; lastY = y
        hover = id
        Feel.lift()
        aim()
        return true
    }

    fun move(x: Float, y: Float) {
        if (held != 0) {
            drag(x, y)
            return
        }
        if (hover == 0) return
        val s = show ?: return
        val up = downY - y
        if (up > 44 * d && up > abs(x - downX) && s.together != Together.SWAP) {
            if (hover in s.playable) {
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
        if (next != 0 && next != hover) { hover = next; Feel.riffle(); lastX = x; lastY = y; if (y > downY) downY = y; downX = x; aim() }
    }

    private fun drag(x: Float, y: Float) {
        val all = picked.mapNotNull { sprites[it] }
        val lead = sprites[held] ?: return
        lead.x.to = x; lead.y.to = y - ch * 0.35f; lead.z = 900f
        lead.turn.to = (lead.x.v / (90 * d)).coerceIn(-16f, 16f)
        all.filter { it !== lead }.forEachIndexed { i, sp -> sp.x.to = x + (i + 1) * cw * 0.26f; sp.y.to = y - ch * 0.33f; sp.turn.to = 7f * (i + 1); sp.z = 899f - i }
    }

    fun up(x: Float, y: Float) {
        val was = held; val on = hover
        held = 0; hover = 0
        if (was != 0) {
            // Not far enough to mean it, so everything goes back the way it was.
            if (y < downY - 80 * d) play() else { picked = pickedBefore; aim() }
            return
        }
        if (on != 0) { tap(on); return }
    }

    fun cancel() { held = 0; hover = 0; aim() }

    /** A tap that wasn't on your own cards. */
    fun poke(x: Float, y: Float) {
        val s = show ?: return
        val seat = others.map(::guy).firstOrNull { hypot(x - it.x, y - it.y) < it.r + 16 * d }
        val button = s.buttons.firstOrNull { it.act == Do.DRAW }
        when {
            s.game == Game.TASTE && s.me == s.turn && s.answers.isNotEmpty() -> spots.firstOrNull { it.id < 0 && it.playable && it.box.contains(x, y) }?.let { Feel.shout(); onAct(Act(Do.PICK, choice = -it.id - 1)) }
            seat != null -> { Feel.tap(); onSeat(seat.place) }
            button != null && abs(x - deckX) < cw * 0.7f && abs(y - pileY) < ch * 0.7f -> { Feel.tap(); onAct(Act(Do.DRAW)) }
            picked.isNotEmpty() && abs(x - pileX) < cw && abs(y - pileY) < ch -> play()
        }
    }

    /** Picks a card, or puts it back. This is also what a screen reader does. */
    fun tap(id: Int) {
        val s = show ?: return
        if (id < 0) { onAct(Act(Do.PICK, choice = -id - 1)); return }
        if (id !in s.playable) {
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

    fun play() {
        val s = show ?: return
        if (!ready) { Feel.nope(); aim(); return }
        val cards = picked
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
        if (view?.hosting == false && s.game != Game.TASTE) act.cards.forEachIndexed { i, id -> sprites[id]?.let { it.x.to = pileX + i * cw * 0.2f; it.y.to = pileY; it.turn.to = 0f; it.z = 800f + i } }
        after(1.2f) { aim() }
    }

    fun drop() { if (picked.isNotEmpty()) { picked = emptyList(); aim() } }

    // --- Drawing ---

    fun draw(c: Canvas) {
        if (w == 0f) return
        backdrop.draw(c, w, h, d, time, tiltX, tiltY, wash, washed)
        val s = show ?: return
        c.save()
        c.translate(fx.shakeX, fx.shakeY)
        if (abs(zoom.at - 1) > 0.001f) c.scale(zoom.at, zoom.at, pileX, pileY)
        underPile(c, s)
        decks(c, s)
        order.clear(); order.addAll(sprites.values)
        order.sortBy { it.z + if (it.flying && it.zone != Zone.HAND) 500f else if (it.flying) 250f else 0f }
        var seatsDone = false
        for (sp in order) {
            if (!seatsDone && sp.z >= 100f) { people(c, s); seatsDone = true }
            card(c, sp, s)
        }
        if (!seatsDone) people(c, s)
        if (s.game == Game.FUSE) bomb(c, s)
        cascade?.let { box.set(0f, 0f, w, h); p.reset(); p.isFilterBitmap = true; c.drawBitmap(it, null, box, p) }
        fx.drawWaves(c); fx.drawSpecks(c)
        for (f in flyers) thrown(c, f)
        for ((place, bubble) in fx.bubbles) {
            if (place == s.me || place < 0) fx.drawBubble(c, bubble, w / 2, lineY - 26 * d, false, w)
            else guy(place).let { fx.drawBubble(c, bubble, it.x, it.y + it.r + 4 * d, true, w) }
        }
        fx.drawWords(c, w, h)
        c.restore()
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

    private fun guyColor(place: Int): Int = view?.seats?.indexOfFirst { it.place == place }?.takeIf { it >= 0 }?.let { style.seats[it % 8] } ?: style.seats[0]

    /** What's under the pile: the colour to match, and which way play is going. */
    private fun underPile(c: Canvas, s: Show) {
        if (s.over) return
        val going = s.game == Game.SHITHEAD || s.game == Game.RIOT || s.game == Game.FUSE
        if (s.colour in 0..3) {
            pen.reset(); pen.isAntiAlias = true
            val r = cw * 1.9f
            pen.shader = RadialGradient(pileX, pileY, r, intArrayOf(fade(style.riot[s.colour], 0.85f), fade(style.riot[s.colour], 0.35f), 0), floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
            c.drawCircle(pileX, pileY, r, pen); pen.shader = null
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
        if (s.pile.isEmpty() && s.game != Game.TASTE) {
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
        val picture = if (open) art.front(sp.face, sp.text) else art.back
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
        if (open && size > 0.6f) art.eyes(sp.face)?.let { eyes(c, it, sp, s) }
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
        face(c, (e.x - 0.5f) * cw, (e.y - CardArt.TALL / 2) * cw, e.gap * cw, e.size * cw, mood, blink, dx / far, dy / far, e.ink)
    }

    private fun face(c: Canvas, x: Float, y: Float, gap: Float, r: Float, mood: Mood, blink: Boolean, gx: Float, gy: Float, ink: Int) {
        pen.reset(); pen.isAntiAlias = true; pen.strokeCap = Paint.Cap.ROUND
        val wide = if (mood == Mood.SCARED) 1.22f else 1f
        for (side in listOf(-1f, 1f)) {
            val ex = x + side * gap
            if (blink || mood == Mood.SLEEPY && !blink) {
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
        pen.style = Paint.Style.STROKE; pen.strokeWidth = r * 0.3f; pen.color = ink
        val my = y + r * 1.75f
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

    private fun people(c: Canvas, s: Show) {
        for (place in others) {
            val g = guy(place)
            val seat = view?.seat(place)
            val one = s.places[place]
            val turn = place == s.turn && s.game != Game.SNAP
            val color = guyColor(place)
            val out = one.mark == Mark.OUT && !s.over
            val x = g.x; val y = g.y + g.jump.at + if (turn && full) sin(time * 5) * 1.6f * d else 0f
            if (turn) {
                pen.reset(); pen.isAntiAlias = true
                val r = g.r * (1.75f + 0.12f * sin(time * 4))
                pen.shader = RadialGradient(x, y, r, intArrayOf(fade(if (style.look == Look.NEON) color else style.good, 0.8f), 0), floatArrayOf(0.5f, 1f), Shader.TileMode.CLAMP)
                c.drawCircle(x, y, r, pen); pen.shader = null
            }
            c.save()
            val q = (g.squash.at * 0.09f).coerceIn(-0.3f, 0.3f)
            c.translate(x, y); c.scale(1 + q, 1 - q)
            pen.reset(); pen.isAntiAlias = true
            val alpha = if (seat?.here == false || out) 0.45f else 1f
            if (seat?.bot == true) { pen.style = Paint.Style.STROKE; pen.strokeWidth = 2.4f * d; pen.color = fade(color, alpha); c.drawLine(0f, -g.r, 0f, -g.r - 7 * d, pen); pen.style = Paint.Style.FILL; pen.color = fade(if (turn && time % 0.6f < 0.3f) Color.WHITE else color, alpha); c.drawCircle(0f, -g.r - 9 * d, 3.6f * d, pen) }
            pen.style = Paint.Style.FILL; pen.color = fade(if (style.look == Look.NEON) blend(color, Color.BLACK, 0.72f) else color, alpha)
            c.drawCircle(0f, 0f, g.r, pen)
            pen.style = Paint.Style.STROKE; pen.strokeWidth = 2.2f * d
            pen.color = fade(when (style.look) { Look.NEON -> color; Look.LIVELY -> CardArt.INK; Look.CLASSIC -> Color.WHITE; Look.PUB -> style.accent }, alpha)
            c.drawCircle(0f, 0f, g.r, pen)
            val gaze = if (s.turn == s.me || s.turn < 0 || turn) 0f to 1f else guy(s.turn).let { val dx = it.x - g.x; val dy = it.y - g.y; val f = hypot(dx, dy).coerceAtLeast(1f); dx / f to dy / f }
            val asleep = seat?.here == false
            face(c, 0f, -g.r * 0.16f, g.r * 0.36f, g.r * 0.25f, if (asleep) Mood.SLEEPY else if (turn && g.mood == Mood.CALM) Mood.CALM else g.mood, g.blink < 0, gaze.first, gaze.second, if (style.look == Look.NEON) color else CardArt.INK)
            c.restore()
            label(c, seat?.name ?: "", x, g.y + g.r + 11 * d, 13f, style.chalk, if (out) 0.5f else 1f, most = w / others.size - 6 * d)
            badge(c, s, one, place, x, y, g.r)
        }
    }

    private fun badge(c: Canvas, s: Show, one: app.ludus.core.Place, place: Int, x: Float, y: Float, r: Float) {
        val count = one.hand.size
        val left = when (s.game) {
            Game.TASTE, Game.PRESIDENT -> "${one.score}"
            Game.FUSE -> null
            Game.SNAP -> null
            else -> if (count > 0) "$count" else null
        }
        if (left != null && !s.over) {
            pen.reset(); pen.isAntiAlias = true; pen.color = if (count == 1 && s.game == Game.RIOT) style.bad else if (style.look == Look.CLASSIC) Color.WHITE else style.panel
            c.drawCircle(x + r * 0.86f, y - r * 0.72f, 10 * d, pen)
            label(c, left, x + r * 0.86f, y - r * 0.72f, 12f, if (count == 1 && s.game == Game.RIOT) Color.WHITE else if (style.look == Look.CLASSIC) style.ink else style.onPanel)
        }
        if (s.game == Game.FUSE) for (i in 0 until one.score) { pen.reset(); pen.isAntiAlias = true; pen.color = style.bad; c.save(); c.translate(x + (i - (one.score - 1) / 2f) * 13 * d, y - r - (if (view?.seat(place)?.bot == true) 19 else 9) * d); c.scale(11 * d, 11 * d); c.drawPath(Shapes.heart, pen); c.restore() }
        val tag = when (one.mark) {
            Mark.READY -> "Ready"; Mark.PASSED -> "Passed"; Mark.OUT -> if (s.game == Game.FUSE) "Out" else "Done"; Mark.LAST -> if (s.game == Game.RIOT) "Last one" else null
            Mark.PRESIDENT -> "President"; Mark.SCUM -> "Scum"; Mark.DOUBLE -> "Plays two"; Mark.JUDGE -> "Judge"; Mark.THINKING -> "Thinking"; else -> null
        } ?: return
        if (s.over) return
        val low = if (s.game == Game.TASTE || one.hand.isEmpty()) y + r + 27 * d else y + r * 0.68f
        pen.reset(); pen.isAntiAlias = true; style.body.on(pen); pen.textSize = 11 * d
        val half = pen.measureText(tag) / 2 + 6 * d
        val hot = one.mark == Mark.PRESIDENT || one.mark == Mark.JUDGE || one.mark == Mark.LAST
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
        else face(c, 0f, -4 * d, 10 * d, 7.5f * d, if (mine) Mood.CROSS else Mood.SMUG, time % 3.4f < 0.1f, 0f, 1f, Color.parseColor("#0B0B0E"))
        c.restore()
    }

    private fun emoji(c: Canvas, text: String, x: Float, y: Float, size: Float, turn: Float, alpha: Float = 1f) {
        pen.reset(); pen.isAntiAlias = true; pen.textSize = size * d; pen.textAlign = Paint.Align.CENTER; pen.alpha = (255 * alpha).toInt()
        c.save(); c.translate(x, y); c.rotate(turn); c.drawText(text, 0f, -(pen.ascent() + pen.descent()) / 2, pen); c.restore()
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

    /** Whether anything is moving that you'd miss if the drawing stopped. */
    val restless: Boolean get() = full || !fx.quiet || later.isNotEmpty() || flyers.isNotEmpty() || cascade != null || sprites.values.any { it.wait > 0 || it.burning >= 0 || !it.x.still || !it.y.still || !it.flip.still }

    companion object {
        /** Things to throw at each other. */
        val TOSSES = listOf("🍅", "❤️", "❄️", "💩", "🎉")
        private val FIRE = intArrayOf(Color.parseColor("#FFD35C"), Color.parseColor("#FF8A1F"), Color.parseColor("#FF4A1C"))
        /** How far cards that can't be played sink. */
        private const val LOW = 7
        /** Seconds between the ticks of the bomb, from plenty of time to none at all. */
        private val BEATS = floatArrayOf(1.25f, 0.85f, 0.52f, 0.3f, 0.15f)
    }
}
