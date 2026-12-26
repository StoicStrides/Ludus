package app.ludus.core

import kotlin.random.Random

class Sevens(names: List<String>, house: Set<House>, random: Random) : Rules(names, house, random) {
    private val hands = List(size) { ArrayList<Card>() }
    private val down = ArrayList<Card>()
    /** The lowest and highest that have been reached in each suit, or nothing until its 7 is down. */
    private val runs = arrayOfNulls<IntRange>(4)

    override fun deal() {
        dealer.shuffle(Decks.plain).forEachIndexed { i, card -> hands[i % size] += card }
        turn = all.first { p -> hands[p].any { it.face == FIRST } }
    }

    private fun low(face: Face) = if (face.rank == 14) 1 else face.rank

    private fun fits(face: Face): Boolean {
        if (down.isEmpty()) return face == FIRST
        val run = runs[face.suit.ordinal] ?: return face.rank == 7
        return low(face) == run.first - 1 || low(face) == run.last + 1
    }

    override fun does(who: Int, act: Act): Boolean {
        if (busy || who != turn) return false
        when (act.what) {
            Do.PLAY -> {
                val card = hands[who].firstOrNull { listOf(it.id) == act.cards && fits(it.face) } ?: return false
                hands[who] -= card
                down += card
                val rank = low(card.face)
                val run = runs[card.face.suit.ordinal]
                runs[card.face.suit.ordinal] = if (run == null) 7..7 else minOf(run.first, rank)..maxOf(run.last, rank)
                beat(Fx.PLAY, who, n = 1)
                if (rank == 1 || rank == 13) beat(Fx.CLEAR, who, n = 0)
                if (hands[who].isEmpty()) {
                    after(500) {
                        beat(Fx.OUT, who, n = 1)
                        finish(listOf(who) + (all - who).sortedBy { hands[it].size })
                    }
                    return true
                }
            }
            Do.PASS -> {
                if (hands[who].any { fits(it.face) }) return false
                beat(Fx.PASS, who)
            }
            else -> return false
        }
        after(250) { turn = next(who) }
        return true
    }

    override fun show(me: Int): Show {
        val going = me == turn && !busy && !over
        val can = if (going) hands[me].filter { fits(it.face) }.map { it.id }.toSet() else emptySet()
        return Show(
            Game.SEVENS, me,
            all.map { p -> Place(hands[p].seenBy(p == me || over).sortedBy { it.face.code % 4 * 20 + if (it.face.rank == 14) 1 else it.face.rank }) },
            if (over) -1 else turn, pile = down.toList(), playable = can,
            buttons = if (going && (can.isEmpty() || !hints)) listOf(Button(Do.PASS, "Pass", hints)) else emptyList(),
            line = when {
                over -> ""
                turn != me -> "${name(turn)}’s go"
                down.isEmpty() -> "You start, with the 7 of diamonds"
                hints && can.isEmpty() -> "You can’t go"
                else -> "Your go"
            },
            ranking = ranking,
        )
    }

    override fun awaited(): Set<Int> = setOf(turn)

    override fun think(who: Int): Plan? {
        if (busy || who != turn) return null
        val wait = pause(850, 1_800)
        val hand = hands[who]
        val best = hand.filter { fits(it.face) }.maxByOrNull { c ->
            val rank = low(c.face)
            // Good if it opens the way for its own cards further along, and bad if it only helps other people.
            val beyond = hand.filter { it.face.suit == c.face.suit }.map { low(it.face) }.count { if (rank < 7) it < rank else if (rank > 7) it > rank else it != 7 }
            beyond * 2.0 + kotlin.math.abs(rank - 7) * 0.6 + random.nextDouble() - if (beyond == 0 && rank in 3..11) 3.0 else 0.0
        } ?: return Plan(wait, Act(Do.PASS))
        return Plan(wait, Act(Do.PLAY, listOf(best.id)))
    }

    private companion object { val FIRST = Face.plain(7, Suit.DIAMONDS) }
}
