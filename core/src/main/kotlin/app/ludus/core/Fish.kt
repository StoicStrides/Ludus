package app.ludus.core

import kotlin.random.Random

/** Go Fish. */
class Fish(names: List<String>, house: Set<House>, random: Random) : Rules(names, house, random) {
    private val hands = List(size) { ArrayList<Card>() }
    private var deck = ArrayList<Card>()
    /** One card stands for each finished set. */
    private val sets = List(size) { ArrayList<Card>() }
    /** What everyone at the table has heard each person ask for, and not yet seen them lose. */
    private val heard = List(size) { HashSet<Int>() }

    override fun deal() {
        deck = dealer.shuffle(Decks.plain)
        repeat(if (size <= 3) 7 else 5) { for (hand in hands) hand += deck.removeLast() }
        turn = random.nextInt(size)
        after(900) { for (p in all) lay(p); ready() }
    }

    private fun lay(who: Int) {
        for ((rank, those) in hands[who].groupBy { it.face.rank }) if (those.size == 4) {
            hands[who].removeAll(those.toSet())
            sets[who] += those.last()
            heard.forEach { it -= rank }
            beat(Fx.BOOK, who, n = rank)
        }
    }

    /** Someone with nothing to ask with draws a card first, and if there are none left, they're finished. */
    private fun ready() {
        if (sets.sumOf { it.size } == 13) return finish(all.sortedByDescending { sets[it].size })
        repeat(size) {
            if (hands[turn].isEmpty() && deck.isNotEmpty()) {
                hands[turn] += deck.removeLast()
                beat(Fx.DRAW, turn, n = 1)
            }
            if (hands[turn].isNotEmpty() && all.any { it != turn && hands[it].isNotEmpty() }) return
            // With nobody left to ask, there's still the pond.
            if (hands[turn].isNotEmpty() && deck.isNotEmpty()) {
                hands[turn] += deck.removeLast()
                beat(Fx.DRAW, turn, n = 1)
                lay(turn)
                after(500) { turn = next(turn); ready() }
                return
            }
            turn = next(turn)
        }
        finish(all.sortedByDescending { sets[it].size })
    }

    override fun does(who: Int, act: Act): Boolean {
        if (busy || who != turn || act.what != Do.PLAY) return false
        val rank = hands[who].firstOrNull { listOf(it.id) == act.cards }?.face?.rank ?: return false
        val whom = if (size == 2) 1 - who else act.choice
        if (whom !in all || whom == who || hands[whom].isEmpty()) return false
        heard[who] += rank
        beat(Fx.ASK, who, whom, rank)
        after(1_300) {
            val got = hands[whom].filter { it.face.rank == rank }
            heard[whom] -= rank
            if (got.isNotEmpty()) {
                hands[whom] -= got.toSet()
                hands[who] += got
                beat(Fx.HAND, whom, who, got.size)
                after(700) { lay(who); ready() }
            } else {
                beat(Fx.FISH, whom, who, rank)
                after(800) {
                    val card = if (deck.isEmpty()) null else deck.removeLast()
                    if (card != null) hands[who] += card
                    val lucky = card?.face?.rank == rank && House.WISH in house
                    beat(if (lucky) Fx.WISH else Fx.DRAW, who, n = if (lucky) rank else 1)
                    after(if (lucky) 900 else 500) { lay(who); if (!lucky) turn = next(who); ready() }
                }
            }
        }
        return true
    }

    override fun show(me: Int): Show {
        val going = me == turn && !busy && !over
        return Show(
            Game.FISH, me,
            all.map { p -> Place(hands[p].seenBy(p == me).sortedBy { it.face.rank * 4 + it.face.code % 4 }, up = sets[p].toList(), score = sets[p].size) },
            if (over) -1 else turn, deck = deck.size,
            playable = if (going) hands[me].map { it.id }.toSet() else emptySet(),
            asks = if (going && size > 2) hands[me].associate { it.id to Ask.PLAYER } else emptyMap(),
            line = when {
                over -> ""
                turn != me -> "${name(turn)}’s go"
                busy -> ""
                size == 2 -> "Your go. What do you want?"
                else -> "Your go. Pick a card, then who to ask"
            },
            ranking = ranking,
        )
    }

    override fun awaited(): Set<Int> = if (hands[turn].isEmpty()) emptySet() else setOf(turn)

    override fun think(who: Int): Plan? {
        if (busy || who != turn || hands[who].isEmpty()) return null
        val ranks = hands[who].groupBy { it.face.rank }
        val others = all.filter { it != who && hands[it].isNotEmpty() }
        // It listens, but not always.
        val sure = ranks.keys.flatMap { r -> others.filter { r in heard[it] }.map { r to it } }.takeIf { chance(0.75) }?.randomOrNull(random)
        val (rank, whom) = sure ?: ((ranks.entries.maxBy { it.value.size + random.nextDouble() * 2.5 }.key) to others.random(random))
        return Plan(pause(1_000, 2_200), Act(Do.PLAY, listOf(ranks.getValue(rank)[0].id), whom))
    }
}
