package app.ludus

import android.app.Application
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import app.ludus.core.Act
import app.ludus.core.Game
import app.ludus.core.Guest
import app.ludus.core.Handshake
import app.ludus.core.Host
import app.ludus.core.House
import app.ludus.core.Line
import app.ludus.core.Refusal
import app.ludus.core.Streams
import app.ludus.core.View
import app.ludus.core.Words
import kotlin.random.Random

/** Where this phone has got to. */
enum class Step { HOME, LOOKING, JOINING, IN, LOST, ENDED }

/** A table, whether this phone set it up or joined it. Playing alone is a table that nobody else has been let in to. */
class LudusModel(app: Application, radio: ((String?) -> Unit) -> Radio) : AndroidViewModel(app) {
    constructor(app: Application) : this(app, { BleRadio(app, it) })

    private val main = Handler(Looper.getMainLooper())
    private val radio = radio { problem = it }
    private val store = Store(app)

    // New every time Ludus starts, and only ever sent to the host. It's how a phone that drops out gets its place back.
    private val id = Handshake.random(8).joinToString("") { "%02x".format(it) }

    var choices by mutableStateOf(store.choices)
        private set
    var step by mutableStateOf(Step.HOME)
        private set
    var view by mutableStateOf<View?>(null)
        private set
    /** Hears about every change in turn, because Compose only shows the latest. */
    var onView: ((View) -> Unit)? = null
    var games by mutableStateOf(emptyList<Found>())
        private set
    var problem by mutableStateOf<String?>(null)
        private set
    /** Why it ended, or null if the connection was lost for good. */
    var refusal by mutableStateOf<Refusal?>(null)
        private set
    var joining by mutableStateOf<Found?>(null)
        private set
    /** Whether other phones can find this table. */
    var open by mutableStateOf(false)
        private set
    val hosting: Boolean get() = host != null

    private var host: Host? = null
    private var guest: Guest? = null
    private var line: Line? = null
    private var lostAt = 0L
    private var tries = 0

    init { feel() }

    fun choose(new: Choices) {
        choices = new
        store.choices = new
        feel()
    }

    private fun feel() {
        Feel.start(getApplication())
        Feel.vibration = choices.vibration
        Feel.sounds = choices.sounds
        Feel.look = choices.look
    }

    var ownCards: String
        get() = store.ownCards
        set(value) { store.ownCards = value }

    fun words(house: Set<House>): Words = store.words(house)

    // --- Time, which stops when you put the phone down in the middle of a game against computers ---

    private var stoppedAt = 0L
    private var skipped = 0L
    private fun now() = (if (stoppedAt > 0) stoppedAt else SystemClock.elapsedRealtime()) - skipped

    fun pause(yes: Boolean) {
        if (yes == stoppedAt > 0) return
        if (yes) { if (host != null && view?.seats.orEmpty().none { !it.bot && it.key != id }) stoppedAt = SystemClock.elapsedRealtime() }
        else { skipped += SystemClock.elapsedRealtime() - stoppedAt; stoppedAt = 0 }
    }

    // --- Hosting ---

    private fun seen(new: View) {
        view = new
        onView?.invoke(new)
    }

    /** Sets a table for [game], with some computers round it. */
    fun set(game: Game) {
        leave()
        choose(choices.copy(game = game))
        step = Step.IN
        val h = Host(Random.nextInt(10, 100), id, choices.name, ::now) { seen(it) }
        host = h
        h.choose(game, choices.house)
        repeat(choices.bots.coerceIn(game.least - 1, 7)) { h.addBot() }
        tick(h)
    }

    private fun tick(h: Host) {
        if (host !== h) return
        if (stoppedAt == 0L) h.tick()
        main.postDelayed({ tick(h) }, 33)
    }

    /** Lets other phones find this table, or stops them. Whoever is already here stays. */
    fun open(yes: Boolean) {
        val h = host ?: return
        open = yes
        problem = null
        if (!yes) return radio.rest()
        // The computers were only keeping the seats warm. They can always be added again.
        if (view?.show == null) view?.seats.orEmpty().filter { it.bot }.forEach { h.remove(it.key) }
        radio.host(h.number) { streams ->
            Line(streams, first = false, ::post, {}, { l, m -> if (host === h) h.hear(l, m) }, { h.lost(it) }).start()
        }
    }

    fun change(game: Game, house: Set<House>) {
        // The switches for every game are kept, not only this one's.
        choose(choices.copy(game = game, house = choices.house - game.house.toSet() + house))
        host?.choose(game, choices.house)
    }

    fun addBot() { host?.addBot(); countBots() }
    fun remove(key: String) { host?.remove(key); countBots() }
    private fun countBots() { view?.let { v -> choose(choices.copy(bots = v.seats.count { it.bot })) } }

    fun rename(name: String) {
        choose(choices.copy(name = name.take(Host.MAX_NAME)))
        host?.rename(choices.name)
    }

    fun start(): Boolean {
        val v = view ?: return false
        choose(choices.copy(learned = choices.learned + v.game))
        return host?.start(if (v.game == Game.TASTE) words(v.house) else Words()) == true
    }

    fun lobby() = host?.lobby()

    // --- Joining ---

    fun look() {
        leave()
        step = Step.LOOKING
        guest = Guest(id, Host.tidy(choices.name), { seen(it); step = Step.IN }, ::refused)
        radio.look { games = it }
    }

    /** Starts afresh with a new name, while still looking. */
    fun again() {
        if (step == Step.LOOKING) guest = Guest(id, Host.tidy(choices.name), { seen(it); step = Step.IN }, ::refused)
    }

    fun join(game: Found) {
        if (guest == null || step != Step.LOOKING) return
        joining = game
        problem = null
        tries = 1
        step = Step.JOINING
        connect(game)
    }

    private fun connect(game: Found) {
        val g = guest ?: return
        radio.join(game) { streams -> if (guest === g) { if (streams == null) dropped() else greet(g, streams) } }
    }

    private fun greet(g: Guest, streams: Streams) {
        line = Line(
            streams, first = true, ::post,
            onOpen = { if (line === it && guest === g) g.open(it) else it.close() },
            onMessage = { l, m -> g.hear(l, m) },
            onClosed = { g.lost(it); if (line === it && guest === g) dropped() },
        ).also { mine ->
            mine.start()
            // It should be over in a second or two. If it isn't, start again.
            main.postDelayed({ if (line === mine && step != Step.IN) mine.close() }, 12_000)
        }
    }

    /** The connection failed or went away. Someone who was at the table keeps trying to get back for a while. */
    private fun dropped() {
        line = null
        val game = joining ?: return
        val time = SystemClock.elapsedRealtime()
        if (step == Step.JOINING) {
            // Bluetooth often needs a second go.
            if (tries++ < 3) return find(game, 10_000) { cantJoin(game) }
            return cantJoin(game)
        }
        if (step != Step.IN && step != Step.LOST) return
        if (step == Step.IN) lostAt = time
        step = Step.LOST
        if (time - lostAt > GIVE_UP) return end(null)
        find(game, lostAt + GIVE_UP - time) { end(null) }
    }

    /** Waits for a table to turn up again and connects to it, or gives up after [ms]. */
    private fun find(game: Found, ms: Long, giveUp: () -> Unit) {
        val g = guest
        var done = false
        radio.look { found ->
            val it = found.firstOrNull { it.token == game.token }
            if (!done && guest === g && it != null) {
                done = true
                main.post { if (guest === g) connect(it) }
            }
        }
        main.postDelayed({ if (!done && guest === g) { done = true; giveUp() } }, ms)
    }

    private fun cantJoin(game: Found) {
        step = Step.LOOKING
        joining = null
        problem = "Couldn’t connect to table ${game.number}. Move closer and try again."
        radio.look { games = it }
    }

    private fun refused(why: Refusal) = end(why)

    private fun end(why: Refusal?) {
        line = null
        guest?.leave()
        guest = null
        radio.rest()
        refusal = why
        step = Step.ENDED
    }

    // --- Both ---

    fun act(act: Act) { host?.act(act) ?: guest?.act(act) }
    fun toss(to: String, what: Int) { host?.toss(to, what) ?: guest?.toss(to, what) }

    fun leave() {
        host?.close()
        host = null
        guest?.leave()
        guest = null
        line = null
        radio.rest()
        open = false
        view = null
        games = emptyList()
        joining = null
        problem = null
        refusal = null
        step = Step.HOME
    }

    override fun onCleared() = leave()

    private fun post(what: () -> Unit) {
        main.post(what)
    }

    private companion object {
        const val GIVE_UP = 90_000L
    }
}
