package app.ludus.core

import kotlin.random.Random

/** A way of reaching one other phone. It could be Bluetooth, or anything else that keeps messages in order. */
interface Wire {
    fun send(message: Message)
    fun close()
}

/**
 * Runs the table for every phone, including its own, and plays for the computers. It works the way Quid's does: it
 * decides everything, and sends each phone a fresh [View] after every change, so a phone that dropped out only needs
 * the next one to be back in the game. While someone is away, a computer looks after their cards.
 *
 * Everything here has to be called from one thread.
 */
class Host(
    val number: Int,
    private val me: String,
    name: String,
    private val now: () -> Long,
    private val random: Random = Random.Default,
    private val onView: (View) -> Unit,
) {
    private class Guest(val key: String, var name: String, val bot: Boolean = false) {
        var wire: Wire? = null
        var heardAt = 0L
        var wins = 0
        var place = -1
        var lostAt = 0L
        val trips = ArrayDeque<Long>()

        /** The longest that a message has recently taken to get there and back. */
        val trip: Long get() = (trips.maxOrNull() ?: 300).coerceAtMost(MAX_TRIP)
    }

    private val seats = LinkedHashMap<String, Guest>()
    private val keys = HashMap<String, String>()
    private val removed = HashSet<String>()
    private var rules: Rules? = null
    private var crowned = false
    private var pingedAt = 0L
    private val tosses = ArrayList<Toss>()

    /** What each computer is about to do, and which version of the table it was thinking about. */
    private val plans = HashMap<String, Pair<Long, Act>>()
    private var thought = -1

    var game = Game.SHITHEAD
        private set
    var house: Set<House> = game.house.filter { it.usual }.toSet()
        private set
    /** Makes the computers think faster, for the tests. */
    var haste = 1.0

    init {
        seats[me] = Guest(me, tidy(name))
        keys[me] = me
        tell()
    }

    private fun here(seat: Guest) = seat.key == me || seat.bot || seat.wire != null
    private val playing: Boolean get() = rules?.over == false
    private val present: Int get() = seats.values.count(::here)
    val canStart: Boolean get() = !playing && present in game.least..game.most

    // --- Phones coming and going ---

    fun hear(wire: Wire, message: Message) {
        if (message is Message.Hello) return welcome(wire, message)
        val seat = seats.values.firstOrNull { it.wire === wire } ?: return
        seat.heardAt = now()
        when (message) {
            is Message.Play -> act(seat, message.act)
            is Message.Throw -> toss(seat.key, message.to, message.what)
            is Message.Pong -> {
                seat.trips.addLast((now() - message.stamp).coerceAtLeast(0))
                if (seat.trips.size > 6) seat.trips.removeFirst()
            }
            else -> {}
        }
    }

    private fun welcome(wire: Wire, hello: Message.Hello) {
        fun refuse(why: Refusal) {
            wire.send(Message.No(why))
            wire.close()
        }
        if (hello.version != VERSION) return refuse(Refusal.DIFFERENT_VERSION)
        if (hello.id in removed || hello.id == me || hello.id.isEmpty()) return refuse(Refusal.REMOVED)
        val name = tidy(hello.name)
        // Someone who's coming back gets their old place. If their phone restarted, it's known by its name.
        val old = keys[hello.id]?.let(seats::get)
            ?: seats.values.firstOrNull { !here(it) && it.name.equals(name, ignoreCase = true) }
        if (old == null && present >= MAX_PLAYERS) {
            // People come before computers.
            val spare = seats.values.lastOrNull { it.bot && !playing } ?: return refuse(Refusal.FULL)
            seats.remove(spare.key)
        }
        val seat = old ?: Guest(hello.id, unique(name)).also { seats[it.key] = it }
        keys[hello.id] = seat.key
        val before = seat.wire
        seat.wire = wire
        seat.heardAt = now()
        seat.trips.clear()
        plans.remove(seat.key)
        if (before !== wire) before?.close()
        tell()
    }

    fun lost(wire: Wire) {
        val seat = seats.values.firstOrNull { it.wire === wire } ?: return
        seat.wire = null
        seat.lostAt = now()
        // Until the table is cleared, they can come back to see how it ended.
        if (rules == null || seat.place < 0) seats.remove(seat.key)
        thought = -1
        tell()
    }

    fun remove(key: String) {
        val seat = seats[key]?.takeIf { key != me } ?: return
        if (seat.bot) {
            if (!playing) { seats.remove(key); tell() }
            return
        }
        removed += keys.filterValues { it == key }.keys
        val wire = seat.wire ?: return
        wire.send(Message.No(Refusal.REMOVED))
        lost(wire)
        wire.close()
    }

    /** Changes what this phone's own player is called. */
    fun rename(name: String) {
        if (playing) return
        val seat = seats.getValue(me)
        seat.name = ""
        seat.name = unique(tidy(name))
        tell()
    }

    fun addBot() {
        if (playing || present >= MAX_PLAYERS) return
        val taken = seats.values.map { it.name }.toSet()
        val name = BOTS.filterNot { it in taken }.random(random)
        val key = "bot" + generateSequence(1) { it + 1 }.first { "bot$it" !in seats }
        seats[key] = Guest(key, name, bot = true)
        tell()
    }

    fun close() {
        for (seat in seats.values) seat.wire?.let {
            it.send(Message.No(Refusal.CLOSED))
            it.close()
        }
        seats.values.forEach { it.wire = null }
        rules = null
    }

    // --- Playing ---

    fun choose(game: Game, house: Set<House>) {
        if (playing) return
        this.game = game
        this.house = house.filter { it in game.house }.toSet()
        tell()
    }

    fun start(words: Words = Words()): Boolean {
        if (!canStart) return false
        seats.values.filterNot(::here).forEach { seats.remove(it.key) }
        // A different order each time, so the same person isn't always next.
        val order = seats.values.shuffled(random)
        order.forEachIndexed { i, seat -> seat.place = i }
        plans.clear()
        crowned = false
        thought = -1
        rules = Rules.of(game, order.map { it.name }, house, random, words).also { it.begin(now()) }
        tell()
        return true
    }

    /** Back to the lobby, to choose another game or let others in. */
    fun lobby() {
        rules = null
        plans.clear()
        seats.values.filterNot(::here).forEach { seats.remove(it.key) }
        seats.values.forEach { it.place = -1 }
        tell()
    }

    fun act(act: Act) = seats[me]?.let { act(it, act) }
    fun toss(to: String, what: Int) = toss(me, to, what)

    private fun act(seat: Guest, act: Act) {
        val r = rules ?: return
        r.slack = slack()
        if (r.act(seat.place, act, now())) tell()
    }

    private fun toss(from: String, to: String, what: Int) {
        if (from == to || to !in seats || tosses.size > 20) return
        tosses += Toss(from, to, what)
        tell()
    }

    private fun slack() = seats.values.filter { it.wire != null }.maxOfOrNull { it.trip } ?: 0

    /** Call about twenty-five times a second. */
    fun tick() {
        val time = now()
        if (time - pingedAt >= PING_EVERY) {
            pingedAt = time
            for (seat in seats.values.toList()) seat.wire?.let { wire ->
                if (time - seat.heardAt > QUIET) {
                    wire.close()
                    lost(wire)
                } else {
                    wire.send(Message.Ping(time))
                }
            }
        }
        val r = rules ?: return
        r.slack = slack()
        var changed = r.tick(time)
        if (!r.over) {
            val auto = seats.values.filter { it.place >= 0 && (it.bot || !here(it)) }
            if (thought != r.version) {
                thought = r.version
                plans.clear()
                for (seat in auto) r.plan(seat.place)?.let { (delay, act) ->
                    // Someone who has only just dropped out gets a chance to come straight back.
                    val wait = if (seat.bot) 0 else (seat.lostAt + GRACE - time).coerceAtLeast(0)
                    plans[seat.key] = time + wait + (delay * haste).toLong() to act
                }
            }
            for (seat in auto) {
                val (at, act) = plans[seat.key] ?: continue
                if (time < at) continue
                plans.remove(seat.key)
                if (r.act(seat.place, act, time)) { changed = true; break }
            }
        }
        if (changed) tell()
    }

    // --- Telling everyone ---

    private fun tell() {
        val r = rules
        if (r != null && r.over && !crowned) {
            crowned = true
            seats.values.firstOrNull { it.place == r.ranking.first() }?.let { it.wins++ }
        }
        val list = seats.values.map { Seat(it.key, it.name, here(it), it.bot, it.wins, it.place) }
        val view = View(number, me, me, list, game, house, beats = r?.beats?.toList().orEmpty(), tosses = tosses.toList())
        r?.beats?.clear()
        tosses.clear()
        for (seat in seats.values.toList()) seat.wire?.send(Message.Table(view.copy(you = seat.key, show = r?.show(seat.place))))
        onView(view.copy(show = r?.show(seats.getValue(me).place)))
    }

    private fun unique(name: String): String {
        val taken = seats.values.map { it.name.lowercase() }.toSet()
        if (name.lowercase() !in taken) return name
        return generateSequence(2) { it + 1 }.map { "$name $it" }.first { it.lowercase() !in taken }
    }

    companion object {
        const val MAX_PLAYERS = 8
        const val MAX_NAME = 12
        private const val PING_EVERY = 1_000L

        /** A phone that hasn't answered for this long has gone, even if Bluetooth hasn't noticed. */
        private const val QUIET = 6_000L
        private const val MAX_TRIP = 1_500L
        private const val GRACE = 6_000L

        private val BOTS = listOf("Biscuit", "Mabel", "Dodger", "Gravy", "Nettle", "Otis", "Crumpet", "Pickle", "Bramble", "Wellie", "Marmite", "Doris")

        fun tidy(name: String): String =
            name.filterNot { it.isISOControl() }.trim().replace(Regex("\\s+"), " ").take(MAX_NAME).trim().ifEmpty { "Player" }
    }
}

/** A phone at someone else's table. It shows what the host says, and tells the host what its player does. */
class Guest(
    private val id: String,
    private val name: String,
    private val onView: (View) -> Unit,
    private val onRefused: (Refusal) -> Unit,
) {
    private var wire: Wire? = null

    fun open(wire: Wire) {
        this.wire = wire
        wire.send(Message.Hello(VERSION, id, name))
    }

    fun hear(from: Wire, message: Message) {
        if (from !== wire) return
        when (message) {
            is Message.Table -> onView(message.view)
            is Message.Ping -> from.send(Message.Pong(message.stamp))
            is Message.No -> { leave(); onRefused(message.why) }
            else -> {}
        }
    }

    /** Whether it was this game's connection that closed, and not an older one. */
    fun lost(from: Wire): Boolean = (from === wire).also { if (it) wire = null }

    fun act(act: Act) = send(Message.Play(act))
    fun toss(to: String, what: Int) = send(Message.Throw(to, what))

    fun leave() {
        wire?.close()
        wire = null
    }

    private fun send(message: Message) {
        wire?.send(message)
    }
}
