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
import app.ludus.core.Emote
import app.ludus.core.Friend
import app.ludus.core.Game
import app.ludus.core.Guest
import app.ludus.core.Guise
import app.ludus.core.Handshake
import app.ludus.core.Host
import app.ludus.core.House
import app.ludus.core.Knock
import app.ludus.core.Line
import app.ludus.core.Message
import app.ludus.core.Node
import app.ludus.core.Refusal
import app.ludus.core.Rope
import app.ludus.core.Streams
import app.ludus.core.View
import app.ludus.core.Wire
import app.ludus.core.Words
import kotlin.concurrent.thread
import kotlin.random.Random

/** Where this phone has got to. */
enum class Step { HOME, LOOKING, JOINING, IN, LOST, ENDED }

/** A table, whether this phone set it up or joined it. Playing alone is a table that nobody else has been let in to. */
class LudusModel(app: Application, radio: ((String?) -> Unit) -> Radio, node: Node) : AndroidViewModel(app) {
    constructor(app: Application) : this(app, { BleRadio(app, it) }, Tor(app))

    private val main = Handler(Looper.getMainLooper())
    private val radio = radio { problem = it }
    private val store = Store(app)
    val updater = Updater(app, ::post)
    val friends = Friends(app, store, node, ::post, ::farGuest, ::moved)

    // New every time Ludus starts, and only ever sent to the host. It's how a phone that drops out gets its place back.
    private val id = Handshake.random(8).joinToString("") { "%02x".format(it) }

    /** What's new since the last version that was opened here, until they've read it. */
    var news by mutableStateOf(store.news(updater.copy.build))
        private set
    fun read() { store.read(updater.copy.build); news = emptyList() }

    var choices by mutableStateOf(store.choices)
        private set
    var step by mutableStateOf(Step.HOME)
        private set
    var view by mutableStateOf<View?>(null)
        private set
    /** Hears about every change in turn, because Compose only shows the latest. */
    var onView: ((View) -> Unit)? = null
    /** Somebody else is making a scene: who, which one, and how many times. */
    var onCheer: ((String, Emote, Int) -> Unit)? = null
    var games by mutableStateOf(emptyList<Found>())
        private set
    var problem by mutableStateOf<String?>(null)
        private set
    /** Why it ended, or null if the connection was lost for good. */
    var refusal by mutableStateOf<Refusal?>(null)
        private set
    /** The other phone hung up after saying that its version was different, so neither can update the other. */
    var hungUp by mutableStateOf(false)
        private set
    var joining by mutableStateOf<Found?>(null)
        private set
    /** Whether other phones can find this table. */
    var open by mutableStateOf(false)
        private set
    val hosting: Boolean get() = host != null
    /** Whether friends who are far away can sit down at this table. */
    var openFar by mutableStateOf(false)
        private set
    /** The friend whose table this phone is at, or on its way to. */
    var towards by mutableStateOf<Friend?>(null)
        private set
    /** Why a friend's table couldn't be reached. */
    var farProblem by mutableStateOf<String?>(null)
        private set
    fun clearProblem() { farProblem = null }

    private var host: Host? = null
    private var guest: Guest? = null
    private var line: Wire? = null
    /** Every phone that has connected to this table, including any that are only here for a new version. */
    private val lines = ArrayList<Wire>()
    /** The Poor Taste cards that have come up since they were last written down, with the latest last. */
    private val fresh = LinkedHashSet<Int>()
    private val noted = HashSet<Int>()
    val emotes: Map<String, List<Emote>> get() = store.emotes
    private var lostAt = 0L
    private var tries = 0

    init { feel(); say(); friends.far.busy = { (line as? Rope)?.let { it.strands > 0 } == true }; if (choices.stay) friends.go(true) }

    fun choose(new: Choices) {
        choices = new
        store.choices = new
        feel()
        say()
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
        if (!yes) friends.back()
        if (yes == stoppedAt > 0) return
        if (yes) { if (host != null && !openFar && view?.seats.orEmpty().none { !it.bot && it.key != id }) stoppedAt = SystemClock.elapsedRealtime() }
        else { skipped += SystemClock.elapsedRealtime() - stoppedAt; stoppedAt = 0 }
    }

    // --- Hosting ---

    private fun seen(new: View) {
        val before = view?.show?.round
        view = new
        val show = new.show
        updater.playing = show != null && !show.over
        if (show != null && show.game == Game.TASTE) for (text in show.texts.values) Words.mark(text).let { if (noted.add(it)) fresh += it }
        if (show?.round != before || show?.over == true) note()
        onView?.invoke(new)
        say()
    }

    /** Lets friends know how this phone's getting on, if it's online. */
    private fun say() {
        val v = view
        val playing = v?.show?.over == false
        friends.far.say(Message.Here(Host.tidy(choices.name), choices.guise, updater.copy.build, v?.game?.name.orEmpty(), v?.seats?.count { it.here } ?: 0, playing, openFar))
        // Looking for people takes some doing, so it can wait until the cards are down.
        friends.far.resting = playing && !inviting
    }

    /** The host is choosing somebody to invite in the middle of a game, so it matters who's about. */
    var inviting by mutableStateOf(false)
        private set
    fun inviting(yes: Boolean) { inviting = yes; say() }

    /** Writes down what has come up, so that it's kept for last next time. */
    private fun note() {
        if (fresh.isNotEmpty()) { store.saw(fresh); fresh.clear() }
        if (view?.show == null) noted.clear()
    }

    /** Sets a table for [game], with some computers round it. */
    fun set(game: Game) {
        leave()
        choose(choices.copy(game = game))
        step = Step.IN
        val h = Host(Random.nextInt(10, 100), id, choices.name, ::now, guise = choices.guise, onCheer = { who, what, n -> onCheer?.invoke(who, what, n) }, copy = updater.copy, onNewer = updater::offered, onPiece = updater::piece) { seen(it) }
        host = h
        h.choose(game, choices.house, choices.limits[game] ?: 0, choices.hints)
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
        radio.host(h.number) { streams -> seat(h, streams, null) }
    }

    /** The same for friends who are far away. That needs the internet, so this phone goes online if it isn't yet. */
    fun openFar(yes: Boolean) {
        val h = host ?: return
        openFar = yes
        friends.far.table = yes
        if (yes) {
            friends.go(true)
            if (!open && view?.show == null) view?.seats.orEmpty().filter { it.bot }.forEach { h.remove(it.key) }
            Away.keep(getApplication(), true)
        } else friends.far.uninvite()
        say()
    }

    /** Asks a friend to come and play, and sets up a table first if there isn't one. */
    fun invite(pal: Pal) {
        if (host == null) { if (step == Step.IN) return; set(choices.game) }
        if (!openFar) openFar(true)
        say()
        friends.far.invite(pal.key, view?.game?.name ?: choices.game.name)
    }

    private fun farGuest(from: Friend, streams: Streams, rope: String?) {
        val h = host?.takeIf { openFar } ?: return Unit.also { thread(isDaemon = true) { runCatching { streams.close() } } }
        friends.far.uninvite(from.key)
        // An older Ludus only has the one way here.
        if (rope == null) return seat(h, streams, from.key)
        val id = from.key + rope
        ropes.getOrPut(id) {
            Rope(::post, {}, { r, m -> if (host === h) h.hear(r, m) }, { ropes.remove(id); gone(h, it) }).also { sat(it, from.key); it.start() }
        }.add(streams)
    }

    /** [friend] is who it is, if they're far away. Nearby, there's no telling. */
    private fun seat(h: Host, streams: Streams, friend: String?) =
        Line(streams, first = false, ::post, {}, { l, m -> if (host === h) h.hear(l, m) }, { gone(h, it) }, far = friend != null).also { sat(it, friend) }.start().let { }

    private fun sat(wire: Wire, friend: String?) { lines += wire; if (friend != null) { far[wire] = friend; seated = far.values.toSet() } }
    private fun gone(h: Host, wire: Wire) { h.lost(wire); updater.lost(wire); lines.remove(wire); if (far.remove(wire) != null) seated = far.values.toSet() }

    private val ropes = HashMap<String, Rope>()
    private val far = HashMap<Wire, String>()
    /** The friends who are at this phone's table from far away, by their keys. */
    var seated by mutableStateOf(emptySet<String>())
        private set

    /** The phone has changed networks. What was connected over the old one is dead, even if nobody's noticed yet. */
    private fun moved() {
        for (wire in lines + listOfNotNull(line)) if (wire is Rope) wire.cut() else if (wire.far) wire.close()
    }

    fun change(game: Game, house: Set<House>) {
        // The switches for every game are kept, not only this one's.
        choose(choices.copy(game = game, house = choices.house - game.house.toSet() + house))
        host?.choose(game, choices.house, choices.limits[game] ?: 0, choices.hints)
    }

    /** How long everyone gets for each go in the game that's been chosen, and whether they're told what they can play. */
    fun pace(limit: Int, hints: Boolean) {
        val game = view?.game ?: return
        choose(choices.copy(limits = choices.limits + (game to limit), hints = hints))
        host?.choose(game, choices.house, limit, hints)
    }

    fun addBot() { host?.addBot(); countBots() }
    fun remove(key: String) { host?.remove(key); countBots() }
    private fun countBots() { view?.let { v -> choose(choices.copy(bots = v.seats.count { it.bot })) } }

    fun rename(name: String) {
        choose(choices.copy(name = name.take(Host.MAX_NAME)))
        host?.rename(choices.name)
        again()
    }

    fun dress(guise: Guise) {
        choose(choices.copy(guise = guise))
        host?.dress(guise) ?: guest?.dress(guise)
        again()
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
        guest = guest()
        radio.look { games = it }
    }

    private fun guest() = Guest(
        id, Host.tidy(choices.name), choices.guise, store.ownLines, store.known, { who, what, n -> onCheer?.invoke(who, what, n) }, updater.copy, updater::offered, updater::piece,
        onView = { seen(it); step = Step.IN }, onRefused = ::refused,
    )

    /** Starts afresh with a new name or face, while still looking. */
    private fun again() {
        if (step == Step.LOOKING) guest = guest()
    }

    /** Goes to a friend's table, wherever they are. */
    fun visit(friend: Friend) {
        leave()
        farProblem = null
        friends.decline()
        friends.go(true)
        guest = guest()
        towards = friend
        tries = 1
        step = Step.JOINING
        call()
    }

    private fun call() {
        val g = guest ?: return
        val f = towards ?: return
        // It may only just have gone online.
        if (friends.percent < 100) return Unit.also { if (step == Step.JOINING || step == Step.LOST) main.postDelayed({ if (guest === g && line == null) { if (step == Step.LOST && over()) end(null) else call() } }, 1_000) }
        if (friends.far.build(f.key) >= Rope.SINCE) return climb(g, f)
        friends.visit(f.key) { streams, reply ->
            when {
                guest !== g -> streams?.let { s -> thread(isDaemon = true) { runCatching { s.close() } } }
                streams != null -> { Away.keep(getApplication(), true); greet(g, streams, far = true) }
                else -> turnedAway(f, reply)
            }
        }
    }

    /** Several ways there at once, so that the quickest ones can be used and none of them matters too much. */
    private fun climb(g: Guest, f: Friend) {
        val id = Handshake.random(16)
        val rope = Rope(
            ::post,
            onOpen = { if (line === it && guest === g) { Away.keep(getApplication(), true); g.open(it) } else it.close() },
            onMessage = { r, m -> g.hear(r, m) },
            onClosed = { r -> g.lost(r); updater.lost(r); if (guest === g && step == Step.ENDED) hungUp = true; if (line === r && guest === g) { line = null; faint = false; turnedAway(f, r.refused) } },
            dial = { done -> friends.visit(f.key, id, done) },
            onWeak = { if (guest === g) faint = it },
        )
        line = rope
        rope.start()
        main.postDelayed({ if (line === rope && step != Step.IN && step != Step.ENDED) rope.close() }, 75_000)
    }

    /** All the ways to the host have gone, and new ones are being looked for. The game's still there. */
    var faint by mutableStateOf(false)
        private set

    private fun turnedAway(f: Friend, reply: Knock.Reply?) {
        when {
            step == Step.ENDED -> {}
            reply == Knock.Reply.NO_TABLE && step != Step.JOINING -> end(Refusal.CLOSED)
            reply == Knock.Reply.NO_TABLE -> cantVisit("${f.name} hasn’t got a table open for friends any more.")
            reply == Knock.Reply.STRANGER -> cantVisit("${f.name}’s phone doesn’t know this one any more. Add each other again.")
            else -> dropped()
        }
    }

    private fun over() = SystemClock.elapsedRealtime() - lostAt > FAR_GIVE_UP

    private fun cantVisit(why: String) {
        leave()
        farProblem = why
    }

    /** The same as for a table nearby, with more patience. */
    private fun farDropped(f: Friend) {
        val g = guest
        fun again(ms: Long) { main.postDelayed({ if (guest === g && line == null && towards != null) call() }, ms) }
        if (step == Step.JOINING) return if (tries++ < 4) again(1_500) else cantVisit("Couldn’t get through to ${f.name}. Check that they’ve still got Ludus open, and try again.")
        if (step != Step.IN && step != Step.LOST) return
        if (step == Step.IN) lostAt = SystemClock.elapsedRealtime()
        step = Step.LOST
        if (over()) end(null) else again(1_500)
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

    private fun greet(g: Guest, streams: Streams, far: Boolean = false) {
        line = Line(
            streams, first = true, ::post,
            onOpen = { if (line === it && guest === g) g.open(it) else it.close() },
            onMessage = { l, m -> g.hear(l, m) },
            onClosed = { g.lost(it); updater.lost(it); if (guest === g && step == Step.ENDED) hungUp = true; if (line === it && guest === g) dropped() },
            far = far,
        ).also { mine ->
            mine.start()
            // It should be over in a second or two. If it isn't, start again.
            main.postDelayed({ if (line === mine && step != Step.IN && step != Step.ENDED) mine.close() }, if (far) 50_000 else 12_000)
        }
    }

    /** The connection failed or went away. Someone who was at the table keeps trying to get back for a while. */
    private fun dropped() {
        line = null
        towards?.let { return farDropped(it) }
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

    private fun refused(why: Refusal) {
        if (why != Refusal.DIFFERENT_VERSION) return end(why)
        // One of the two phones can give the other a new version, so they stay connected.
        radio.rest()
        refusal = why
        step = Step.ENDED
    }

    private fun end(why: Refusal?) {
        line = null
        guest?.leave()
        guest = null
        radio.rest()
        Away.keep(getApplication(), false)
        refusal = why
        step = Step.ENDED
    }

    // --- Both ---

    fun act(act: Act) { host?.act(act) ?: guest?.act(act) }
    fun toss(to: String, what: Int) { host?.toss(to, what) ?: guest?.toss(to, what) }

    // --- Making a scene ---

    private val shouting = HashMap<Emote, Int>()

    /** People will hammer this, so it's saved up and sent a few times a second. */
    fun cheer(what: Emote) {
        if (shouting.isEmpty()) main.postDelayed({
            for ((which, n) in shouting) host?.cheer(which, n) ?: guest?.cheer(which, n)
            shouting.clear()
        }, 150)
        shouting[what] = (shouting[what] ?: 0) + 1
    }

    fun leave() {
        note()
        host?.close()
        host = null
        lines.toList().forEach { it.close() }
        lines.clear()
        updater.rest()
        guest?.leave()
        guest = null
        line = null
        radio.rest()
        open = false
        openFar = false
        inviting = false
        faint = false
        towards = null
        friends.far.table = false
        friends.far.uninvite()
        Away.keep(getApplication(), false)
        view = null
        games = emptyList()
        joining = null
        problem = null
        refusal = null
        hungUp = false
        step = Step.HOME
        say()
    }

    override fun onCleared() { leave(); friends.go(false) }

    private fun post(what: () -> Unit) {
        main.post(what)
    }

    private companion object {
        const val GIVE_UP = 90_000L
        const val FAR_GIVE_UP = 300_000L
    }
}
