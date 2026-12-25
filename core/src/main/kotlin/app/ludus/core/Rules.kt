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
        if (changed) version++
        return changed
    }

    /** Says whether [act] was allowed, and does it if so. */
    fun act(who: Int, act: Act, time: Long): Boolean {
        now = time
        if (over || who !in all || act.cards.size > 60 || act.cards.toSet().size != act.cards.size) return false
        return does(who, act).also { if (it) version++ }
    }

    fun begin(time: Long) {
        now = time
        version++
        deal()
        beat(Fx.DEAL)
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

    /** What a computer in this place would do next. It's only asked once for each change. */
    fun plan(who: Int): Plan? = if (over) null else think(who)
    protected abstract fun think(who: Int): Plan?

    protected fun pause(from: Long, to: Long) = random.nextLong(from, to)
    protected fun chance(p: Double) = random.nextDouble() < p

    companion object {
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
