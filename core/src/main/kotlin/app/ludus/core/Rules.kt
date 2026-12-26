package app.ludus.core

import kotlin.random.Random

/** What a computer player is about to do, and how long it pretends to think first. */
data class Plan(val delay: Long, val act: Act)

/**
 * One game being played. It decides everything, and it's only ever touched from one thread. Things that take
 * a moment, like a pile burning, wait in a queue so that everyone gets to see them happen.
 */
abstract class Rules(val names: List<String>, protected val house: Set<House>, protected val random: Random) {
    val size = names.size
    protected val all = names.indices
    protected val dealer = Dealer(random)

    /** What has happened since this was last emptied. */
    val beats = ArrayList<Beat>()
    var version = 0
        private set
    var ranking: List<Int> = emptyList()
        protected set
    val over: Boolean get() = ranking.isNotEmpty()

    /** How long a message could still be on its way from the slowest phone. */
    var slack = 0L

    /** How long everyone gets for each thing they have to do, or 0 if they can take all day. */
    var limit = 0L
    /** Whether players are told what they can play, rather than having to work it out. */
    var hints = true
    /** How long is left for each of the people that the game's waiting for. */
    private val clocks = HashMap<Int, Long>()
    private var woundAt = 0L

    protected var now = 0L
    protected var turn = 0
    protected var step = 1
    private val queue = ArrayDeque<Pair<Long, () -> Unit>>()
    protected val busy: Boolean get() = queue.isNotEmpty()

    /** Does [what] some time after everything that's already waiting. */
    protected fun after(ms: Long, what: () -> Unit) {
        queue.addLast((maxOf(now, queue.lastOrNull()?.first ?: 0) + ms) to what)
    }

    /** Lets time pass. Says whether anything changed. */
    fun tick(time: Long): Boolean {
        now = time
        var changed = false
        while (queue.isNotEmpty() && queue.first().first <= now) {
            queue.removeFirst().second()
            changed = true
        }
        if (!over && !busy && idle()) changed = true
        wind()
        // A move that's still on its way counts, so nobody loses out by having a slow connection.
        val late = clocks.entries.filter { it.value < -slack - 250 }.map { it.key }
        for (who in late) if (!busy && who in clocks) force(who)?.let { act ->
            val before = beats.size
            if (does(who, act)) { beats.add(before, Beat(Fx.LATE, who)); clocks.remove(who); changed = true }
        }
        if (late.isNotEmpty()) wind()
        if (changed) version++
        return changed
    }

    /** Works out who's being waited for, and takes the time that has passed off their clocks. */
    private fun wind() {
        val passed = (now - woundAt).coerceIn(0, 1_000)
        woundAt = now
        if (limit <= 0 || over) return clocks.clear()
        // Nobody's clock runs while everyone's watching something happen.
        if (busy) return
        val wanted = awaited()
        clocks.keys.retainAll(wanted)
        for (who in wanted) clocks[who] = clocks[who]?.minus(passed) ?: allowed(who)
    }

    /** Everyone who has to do something before the game can go on. */
    protected open fun awaited(): Set<Int> = emptySet()
    protected open fun allowed(who: Int): Long = limit
    /** What happens for somebody who has run out of time. */
    protected open fun force(who: Int): Act? = generateSequence { think(who)?.act }.take(40).firstOrNull { it.what in MOVES }

    protected fun clock(who: Int): Clock? = if (busy || over) null else clocks[who]?.let { Clock(it.coerceAtLeast(0).toInt(), allowed(who).toInt()) }

    /** Says whether [act] was allowed, and does it if so. */
    fun act(who: Int, act: Act, time: Long): Boolean {
        now = time
        if (over || who !in all || act.cards.size > 60 || act.cards.toSet().size != act.cards.size) return false
        return does(who, act).also {
            if (!it) return@also
            version++
            if (act.what in MOVES) clocks.remove(who)
            wind()
        }
    }

    fun begin(time: Long) {
        now = time
        woundAt = time
        version++
        deal()
        beat(Fx.DEAL)
        wind()
    }

    protected fun beat(fx: Fx, who: Int = -1, whom: Int = -1, n: Int = 0) {
        beats += Beat(fx, who, whom, n)
    }

    protected fun finish(best: List<Int>) {
        ranking = best
        beat(Fx.WIN, best.first(), best.last())
    }

    /** Whoever is next from [from], in the direction of play. */
    protected fun next(from: Int, still: (Int) -> Boolean = { true }): Int {
        var at = from
        repeat(size) {
            at = (at + step).mod(size)
            if (still(at)) return at
        }
        return from
    }

    protected fun ArrayList<Card>.pull(ids: List<Int>): List<Card>? {
        val found = ids.map { id -> firstOrNull { it.id == id } ?: return null }
        removeAll(found.toSet())
        return found
    }

    protected fun List<Card>.has(ids: List<Int>) = ids.isNotEmpty() && ids.all { id -> any { it.id == id } }
    protected fun List<Card>.seenBy(them: Boolean) = if (them) this else map { it.hidden }
    protected fun name(who: Int) = names[who]

    protected abstract fun deal()
    protected abstract fun does(who: Int, act: Act): Boolean

    /** Anything that happens just because time passes. */
    protected open fun idle(): Boolean = false
    abstract fun show(me: Int): Show
    /** The same, with everybody's clocks. */
    fun view(me: Int): Show = show(me).let { s -> if (clocks.isEmpty()) s else s.copy(places = s.places.mapIndexed { p, place -> place.copy(clock = clock(p)) }) }

    /** What a computer in this place would do next. It's only asked once for each change. */
    fun plan(who: Int): Plan? = if (over) null else think(who)
    protected abstract fun think(who: Int): Plan?

    protected fun pause(from: Long, to: Long) = random.nextLong(from, to)
    protected fun chance(p: Double) = random.nextDouble() < p

    companion object {
        /** The things that get on with the game, and start the clock again if there's more to do. */
        private val MOVES = setOf(Do.PLAY, Do.READY, Do.TAKE, Do.DRAW, Do.PASS, Do.GIVE, Do.PICK)

        fun of(game: Game, names: List<String>, house: Set<House>, random: Random, words: Words = Words()): Rules = when (game) {
            Game.SHITHEAD -> Shithead(names, house, random)
            Game.RIOT -> Riot(names, house, random)
            Game.CHEAT -> Cheat(names, house, random)
            Game.SNAP -> Snap(names, house, random)
            Game.PRESIDENT -> President(names, house, random)
            Game.FUSE -> Fuse(names, house, random)
            Game.TASTE -> Taste(names, house, random, words)
            Game.FISH -> Fish(names, house, random)
            Game.MAID -> Maid(names, house, random)
            Game.SPOONS -> Spoons(names, house, random)
            Game.SEVENS -> Sevens(names, house, random)
        }
    }
}
