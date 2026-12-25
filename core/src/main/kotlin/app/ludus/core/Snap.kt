package app.ludus.core

import kotlin.random.Random

/**
 * Cards turn over by themselves, and the fastest to spot a match takes the pile. Every phone times its own player from
 * when the card landed on its own screen, so the first message to arrive doesn't win until a quicker one could have too.
 */
class Snap(names: List<String>, house: Set<House>, random: Random) : Rules(names, house, random) {
    private val stacks = List(size) { ArrayDeque<Card>() }
    private val pile = ArrayList<Card>()
    private var flips = 0
    private var flipAt = 0L
    private var endsAt = 0L

    /** The card that made a match, until it's too late to claim. */
    private var match = 0
    private var matchUntil = 0L
    private val hits = LinkedHashMap<Int, Int>()
    private var compareAt = 0L
    /** Someone who was only just beaten shouldn't be punished for it. */
    private var kindUntil = 0L

    override fun deal() {
        dealer.shuffle(if (size > 3) Decks.short + Decks.short else Decks.short).forEachIndexed { i, card -> stacks[i % size] += card }
        turn = random.nextInt(size)
        flipAt = now + 3_600
        endsAt = now + 3_600 + LENGTH
    }

    private val tempo: Long get() = (1_400L - flips * 7).coerceAtLeast(720)

    private fun matches(): Boolean {
        val r = pile.last().face.rank
        return pile.getOrNull(pile.size - 2)?.face?.rank == r || House.SANDWICH in house && pile.getOrNull(pile.size - 3)?.face?.rank == r
    }

    override fun does(who: Int, act: Act): Boolean {
        if (act.what != Do.SNAP) return false
        val saw = act.cards.firstOrNull() ?: return false
        if (match != 0 && saw == match) {
            if (who in hits) return false
            // A computer's thumb is as quick as its message, but a card takes a moment to land on a real screen.
            if (hits.isEmpty()) compareAt = now + slack + 240
            hits[who] = act.choice.coerceAtLeast(120)
            return true
        }
        if (busy || now < kindUntil || pile.isEmpty()) return false
        val lost = minOf(2, stacks[who].size)
        repeat(lost) { pile.add(0, stacks[who].removeFirst()) }
        beat(Fx.OOPS, who, n = lost)
        kindUntil = now + 250
        return true
    }

    override fun idle(): Boolean {
        if (hits.isNotEmpty()) {
            if (now < compareAt && hits.size < size) return false
            won(hits.minBy { it.value }.key)
            return true
        }
        if (now >= endsAt || stacks.count { it.isNotEmpty() } <= 1 && pile.isEmpty()) {
            finish(all.sortedByDescending { stacks[it].size })
            return true
        }
        if (match != 0 && now > matchUntil) match = 0
        if (now < flipAt) return false
        if (stacks.all { it.isEmpty() }) {
            dealer.shuffle(pile.map { it.face }).forEachIndexed { i, card -> stacks[i % size] += card }
            pile.clear()
            beat(Fx.SHUFFLE)
            flipAt = now + 1_200
            return true
        }
        if (stacks[turn].isEmpty()) turn = next(turn) { stacks[it].isNotEmpty() }
        pile += stacks[turn].removeFirst()
        beat(Fx.FLIP, turn)
        flips++
        turn = next(turn) { stacks[it].isNotEmpty() }
        flipAt = now + tempo
        if (matches()) {
            match = pile.last().id
            matchUntil = flipAt + 450
        }
        return true
    }

    private fun won(who: Int) {
        beat(Fx.SNAP, who, n = pile.size, whom = hits[who]!!)
        hits.clear()
        match = 0
        kindUntil = now + 1_300
        flipAt = now + 2_300
        after(900) {
            stacks[who] += dealer.shuffle(pile.map { it.face })
            pile.clear()
            turn = who
        }
    }

    override fun show(me: Int) = Show(
        Game.SNAP, me, all.map { Place(stack = stacks[it].size, mark = if (stacks[it].isEmpty()) Mark.EXPOSED else Mark.NONE) },
        if (over) -1 else turn, pile = pile.takeLast(9), round = flips,
        buttons = if (me in all && !over) listOf(Button(Do.SNAP, "Snap!", true)) else emptyList(),
        line = when {
            over -> ""
            flips == 0 -> "Thumbs ready…"
            me in all && stacks[me].isEmpty() -> "Out of cards. Snap to get back in"
            else -> ""
        },
        endsIn = if (over) -1 else (endsAt - now).coerceIn(0, LENGTH), ranking = ranking,
    )

    override fun think(who: Int): Plan? {
        if (pile.isEmpty() || busy || who in hits) return null
        val top = pile.last().id
        if (match == top) {
            if (chance(0.15)) return null
            val ms = (560 + random.nextInt(520) + random.nextInt(300)).toLong()
            return Plan(ms, Act(Do.SNAP, listOf(top), ms.toInt()))
        }
        return if (chance(0.006)) Plan(pause(400, 700), Act(Do.SNAP, listOf(top), 500)) else null
    }

    companion object { const val LENGTH = 120_000L }
}
