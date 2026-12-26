package app.ludus.core

import kotlin.random.Random

/** A way of reaching one other phone. It could be Bluetooth, or anything else that keeps messages in order. */
interface Wire {
    /** Whether they're somewhere else entirely, so that answers take longer to come back. */
    val far: Boolean get() = false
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
    guise: Guise = Guise(),
    /** Someone else is making a scene: who, which one, and how many times. */
    private val onCheer: (String, Emote, Int) -> Unit = { _, _, _ -> },
    /** This phone's own copy of Ludus, to give to anyone whose copy is older. */
    private val copy: Copy = Copy(),
    /** Someone has sat down with a newer copy than this phone's. */
    private val onNewer: (Wire, Message.Other) -> Unit = { _, _ -> },
    /** Part of that copy has arrived. */
    private val onPiece: (Wire, Message.Piece) -> Unit = { _, _ -> },
    private val onView: (View) -> Unit,
) {
    private class Guest(val key: String, var name: String, var guise: Guise, val bot: Boolean = false) {
        /** How many more times they can cheer before they have to draw breath. */
        var breath = 30.0
        var breathAt = 0L
        var wire: Wire? = null
        var heardAt = 0L
        var wins = 0
        var place = -1
        var lostAt = 0L
        /** Whether they were far away when they were lost. It takes longer to get back from there. */
        var wasFar = false
        val trips = ArrayDeque<Long>()
        /** The cards they brought with them. */
        var words = Words()

        /** The longest that a message has recently taken to get there and back. */
        val trip: Long get() = (trips.maxOrNull() ?: if (wire?.far == true) 1_500 else 300).coerceAtMost(if (wire?.far == true) FAR_TRIP else MAX_TRIP)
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
    /** How many seconds everybody gets for each go, or 0 if there's no hurry. */
    var limit = 0
        private set
    /** Whether the cards that can be played are pointed out. */
    var hints = true
        private set
    /** Makes the computers think faster, for the tests. */
    var haste = 1.0

    init {
        seats[me] = Guest(me, tidy(name), guise)
        keys[me] = me
        tell()
    }

    private fun here(seat: Guest) = seat.key == me || seat.bot || seat.wire != null
    private val playing: Boolean get() = rules?.over == false
    private val present: Int get() = seats.values.count(::here)
    val canStart: Boolean get() = !playing && present in game.least..game.most

    // --- Phones coming and going ---

    fun hear(wire: Wire, message: Message) {
        when (message) {
            is Message.Hello -> return welcome(wire, message)
            // These work even for a phone that can't play, because its version is too different.
            is Message.Want -> return copy.answer(message)?.let(wire::send) ?: Unit
            is Message.Other -> return if (message.build > copy.build) onNewer(wire, message) else Unit
            is Message.Piece -> return onPiece(wire, message)
            else -> {}
        }
        val seat = seats.values.firstOrNull { it.wire === wire } ?: return
        seat.heardAt = now()
        when (message) {
            is Message.Play -> act(seat, message.act)
            is Message.Cheer -> cheer(seat, message.what, message.n)
            is Message.Dress -> dress(seat, message.guise)
            is Message.Cards -> seat.words = Words.read(message.lines.asSequence().take(Words.MOST_OWN)).written().copy(seen = Words.seen(message.seen.take(Words.MOST_SEEN)))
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
        if (hello.version != VERSION) {
            wire.send(Message.No(Refusal.DIFFERENT_VERSION))
            // It stays open, so that whichever of them is older can get the newer one.
            if (hello.version > 1) wire.send(Message.Other(copy.build, copy.size)) else wire.close()
            return
        }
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
        val seat = old ?: Guest(hello.id, unique(name), hello.guise).also { seats[it.key] = it }
        keys[hello.id] = seat.key
        if (hello.guise.valid) seat.guise = hello.guise
        val before = seat.wire
        seat.wire = wire
        seat.heardAt = now()
        seat.trips.clear()
        plans.remove(seat.key)
        if (before !== wire) before?.close()
        if (hello.build != copy.build) wire.send(Message.Other(copy.build, copy.size))
        tell()
    }

    fun lost(wire: Wire) {
        val seat = seats.values.firstOrNull { it.wire === wire } ?: return
        seat.wire = null
        seat.wasFar = wire.far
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
        val worn = seats.values.map { it.guise.colour }.toSet()
        val colour = Guise.COLOURS.indices.filterNot { it in worn }.randomOrNull(random) ?: random.nextInt(Guise.COLOURS.size)
        seats[key] = Guest(key, name, Guise(Guise.ROBOT, colour), bot = true)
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

    fun choose(game: Game, house: Set<House>, limit: Int = this.limit, hints: Boolean = this.hints) {
        if (playing) return
        this.limit = limit.coerceIn(0, MAX_LIMIT)
        this.hints = hints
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
        val all = if (game == Game.TASTE) order.fold(words) { sum, seat -> sum + seat.words } else words
        rules = Rules.of(game, order.map { it.name }, house, random, all).also { it.limit = limit * 1_000L; it.hints = hints; it.begin(now()) }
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

    fun dress(guise: Guise) = dress(seats.getValue(me), guise)

    private fun dress(seat: Guest, guise: Guise) {
        if (!guise.valid || seat.guise == guise) return
        seat.guise = guise
        tell()
    }

    /** This phone's own player has made a scene. */
    fun cheer(what: Emote, n: Int) = cheer(seats.getValue(me), what, n)

    private fun cheer(seat: Guest, any: Emote, n: Int) {
        val what = any.tidy() ?: return
        val time = now()
        seat.breath = minOf(30.0, seat.breath + (time - seat.breathAt) * 0.014)
        seat.breathAt = time
        val some = n.coerceIn(0, seat.breath.toInt())
        if (some == 0) return
        seat.breath -= some
        for (other in seats.values) if (other !== seat) other.wire?.send(Message.Cheer(seat.key, what, some))
        if (seat.key != me) onCheer(seat.key, what, some)
    }

    /** The computers have feelings too. Each is when, who, which and how many. */
    private val moods = ArrayList<Pair<Long, () -> Unit>>()

    private fun gossip(beats: List<Beat>) {
        val bots = seats.values.filter { it.bot && it.place >= 0 }
        if (bots.isEmpty() || moods.size > 3) return
        for (b in beats) {
            val (them, everyone) = REACTIONS[b.fx] ?: continue
            for (bot in bots) {
                val hurt = bot.place == (if (b.fx == Fx.LIAR || b.fx == Fx.CAUGHT || b.fx == Fx.HIT) b.whom else b.who)
                val set = if (hurt) them else everyone
                if (set.isEmpty() || random.nextDouble() > if (hurt) 0.4 else 0.12) continue
                val what = set.random(random); val n = if (random.nextInt(4) == 0) random.nextInt(3, 9) else 1
                repeat(n) { k -> moods += now() + 500 + random.nextInt(700) + k * 150L to { cheer(bot, what, 1) } }
            }
        }
    }

    private fun slack() = seats.values.filter { it.wire != null }.maxOfOrNull { it.trip } ?: 0

    /** Call about twenty-five times a second. */
    fun tick() {
        val time = now()
        if (time - pingedAt >= PING_EVERY) {
            pingedAt = time
            for (seat in seats.values.toList()) seat.wire?.let { wire ->
                if (time - seat.heardAt > if (wire.far) FAR_QUIET else QUIET) {
                    wire.close()
                    lost(wire)
                } else {
                    wire.send(Message.Ping(time))
                }
            }
        }
        if (moods.isNotEmpty()) moods.filter { it.first <= time }.let { due -> moods.removeAll(due.toSet()); due.forEach { it.second() } }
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
                    val wait = if (seat.bot) 0 else (seat.lostAt + (if (seat.wasFar) FAR_GRACE else GRACE) - time).coerceAtLeast(0)
                    // Computers never run out of time.
                    val soon = if (limit > 0) minOf(delay, limit * 600L) else delay
                    plans[seat.key] = time + wait + (soon * haste).toLong() to act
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
        val list = seats.values.map { Seat(it.key, it.name, here(it), it.bot, it.wins, it.place, it.guise) }
        val view = View(number, me, me, list, game, house, limit, hints, beats = r?.beats?.toList().orEmpty(), tosses = tosses.toList())
        gossip(view.beats)
        r?.beats?.clear()
        tosses.clear()
        for (seat in seats.values.toList()) seat.wire?.send(Message.Table(view.copy(you = seat.key, show = r?.view(seat.place))))
        onView(view.copy(show = r?.view(seats.getValue(me).place)))
    }

    private fun unique(name: String): String {
        val taken = seats.values.map { it.name.lowercase() }.toSet()
        if (name.lowercase() !in taken) return name
        return generateSequence(2) { it + 1 }.map { "$name $it" }.first { it.lowercase() !in taken }
    }

    companion object {
        const val MAX_PLAYERS = 8
        const val MAX_NAME = 12
        const val MAX_LIMIT = 300
        private const val PING_EVERY = 1_000L

        /** A phone that hasn't answered for this long has gone, even if Bluetooth hasn't noticed. */
        private const val QUIET = 6_000L
        private const val MAX_TRIP = 1_500L
        private const val GRACE = 6_000L
        /** The same, for somebody who's playing over the internet. */
        private const val FAR_QUIET = 25_000L
        private const val FAR_TRIP = 4_000L
        private const val FAR_GRACE = 15_000L

        /** What the computers feel like doing when something happens to them, and when it happens to somebody else. */
        private val REACTIONS: Map<Fx, Pair<List<Emote>, List<Emote>>> = mapOf(
            Fx.BURN to (listOf(Cheers.FIRE, Cheers.COOL) to listOf(Cheers.FIRE)), Fx.LIAR to (listOf(Cheers.CLOWN, Cheers.CRY) to listOf(Cheers.LAUGH, Cheers.CLOWN)),
            Fx.BOOM to (listOf(Cheers.SKULL, Cheers.CRY) to listOf(Cheers.LAUGH, Cheers.SKULL)), Fx.CAUGHT to (listOf(Cheers.CRY, Cheers.FINGER) to listOf(Cheers.LAUGH)),
            Fx.HIT to (listOf(Cheers.CRY, Cheers.FINGER) to emptyList()), Fx.SNAP to (listOf(Cheers.COOL, Cheers.CHICKEN) to emptyList()), Fx.OUT to (listOf(Cheers.HORN, Cheers.COOL) to listOf(Cheers.CLAP)),
            Fx.SLOWEST to (listOf(Cheers.CRY, Cheers.SKULL) to listOf(Cheers.LAUGH, Cheers.TROMBONE)), Fx.WIN to (listOf(Cheers.HORN) to listOf(Cheers.CLAP, Cheers.TROMBONE)), Fx.LATE to (listOf(Cheers.SNORE) to listOf(Cheers.SNORE, Cheers.CHICKEN)), Fx.PICKED to (emptyList<Emote>() to listOf(Cheers.LAUGH, Cheers.CLAP)),
        )

        private val BOTS = listOf("Biscuit", "Mabel", "Dodger", "Gravy", "Nettle", "Otis", "Crumpet", "Pickle", "Bramble", "Wellie", "Marmite", "Doris")

        fun tidy(name: String): String =
            name.filterNot { it.isISOControl() }.trim().replace(Regex("\\s+"), " ").take(MAX_NAME).trim().ifEmpty { "Player" }
    }
}

/** This phone's own copy of Ludus. */
class Copy(val build: Int = 0, val size: Int = 0, private val read: (Int, Int) -> ByteArray = { _, n -> ByteArray(n) }) {
    fun answer(want: Message.Want) = Update.answer(want, size, read)
}

/** A phone at someone else's table. It shows what the host says, and tells the host what its player does. */
class Guest(
    private val id: String,
    private val name: String,
    private val guise: Guise = Guise(),
    /** Poor Taste cards to be mixed in, one on each line. */
    private val cards: List<String> = emptyList(),
    /** The ones that have come up on this phone before, with the latest first. */
    private val known: List<Int> = emptyList(),
    private val onCheer: (String, Emote, Int) -> Unit = { _, _, _ -> },
    private val copy: Copy = Copy(),
    /** The host has a newer copy of Ludus than this phone. */
    private val onNewer: (Wire, Message.Other) -> Unit = { _, _ -> },
    private val onPiece: (Wire, Message.Piece) -> Unit = { _, _ -> },
    private val onView: (View) -> Unit,
    private val onRefused: (Refusal) -> Unit,
) {
    private var wire: Wire? = null

    /** Whether this host has been given the cards. */
    private var shared = false

    fun open(wire: Wire) {
        this.wire = wire
        shared = cards.isEmpty() && known.isEmpty()
        wire.send(Message.Hello(VERSION, id, name, guise, copy.build))
    }

    fun hear(from: Wire, message: Message) {
        if (from !== wire) return
        when (message) {
            is Message.Table -> {
                // Once it's sure that they understand each other.
                if (!shared) { shared = true; from.send(Message.Cards(cards.take(Words.MOST_OWN).map { it.take(200) }, known.take(Words.MOST_SEEN))) }
                onView(message.view)
            }
            is Message.Cheer -> onCheer(message.from, message.what, message.n)
            is Message.Ping -> from.send(Message.Pong(message.stamp))
            // If it's only that one of them is out of date, there's an update to pass across first.
            is Message.No -> { if (message.why != Refusal.DIFFERENT_VERSION) leave(); onRefused(message.why) }
            is Message.Other -> if (message.build > copy.build) onNewer(from, message) else if (message.build < copy.build) from.send(Message.Other(copy.build, copy.size))
            is Message.Want -> copy.answer(message)?.let(from::send)
            is Message.Piece -> onPiece(from, message)
            else -> {}
        }
    }

    /** Whether it was this game's connection that closed, and not an older one. */
    fun lost(from: Wire): Boolean = (from === wire).also { if (it) wire = null }

    fun act(act: Act) = send(Message.Play(act))
    fun toss(to: String, what: Int) = send(Message.Throw(to, what))
    fun cheer(what: Emote, n: Int) = send(Message.Cheer("", what, n))
    fun dress(guise: Guise) = send(Message.Dress(guise))

    fun leave() {
        wire?.close()
        wire = null
    }

    private fun send(message: Message) {
        wire?.send(message)
    }
}
