package app.ludus.core

import kotlin.random.Random

/** Spoons. Like Snap, the grabbing is timed by each phone for its own player. */
class Spoons(names: List<String>, house: Set<House>, random: Random) : Rules(names, house, random) {
    private val hands = List(size) { ArrayList<Card>() }
    /** Fewer with a crowd, so that nobody's out for long. */
    private val lives = IntArray(size) { if (size <= 4) 3 else if (size <= 6) 2 else 1 }
    private val lost = ArrayList<Int>()
    /** The card that each player is getting rid of. */
    private val going = HashMap<Int, Card>()
    private var round = 0
    private var passAt = 0L

    /** Who has a spoon, and how long they took, once somebody has started it. */
    private val grabs = LinkedHashMap<Int, Int>()
    private var closeAt = 0L
    private var lastSpoon = 0L
    private val living get() = all.filter { lives[it] > 0 }

    override fun deal() = open()

    private fun open() {
        round++
        grabs.clear(); going.clear()
        closeAt = 0
        val at = living
        // Exactly enough ranks for everybody to be collecting something.
        val ranks = (2..14).shuffled(random).take(at.size)
        val deck = dealer.shuffle(Decks.plain.filter { it.rank in ranks })
        hands.forEach { it.clear() }
        repeat(4) { for (p in at) hands[p] += deck.removeLast() }
        passAt = now + 11_500
    }

    private fun four(who: Int) = hands[who].size == 4 && hands[who].all { it.face.rank == hands[who][0].face.rank }

    override fun does(who: Int, act: Act): Boolean {
        if (lives[who] <= 0) return false
        return when (act.what) {
            Do.PLAY -> {
                if (busy || closeAt > 0) return false
                val card = hands[who].firstOrNull { listOf(it.id) == act.cards } ?: return false
                // It can be changed until the last person has chosen.
                going[who] = card
                if (going.size == living.size) pass()
                true
            }
            Do.GRAB -> {
                if (closeAt > 0) {
                    if (who in grabs) return false
                    grabs[who] = act.choice.coerceAtLeast(100)
                    beat(Fx.GRABBED, who, n = grabs[who]!!)
                    if (grabs.size == living.size - 1) lastSpoon = now + slack + 220
                    return true
                }
                if (busy) return false
                if (four(who)) {
                    grabs[who] = 0
                    closeAt = now + 5_000 + slack
                    lastSpoon = 0
                    beat(Fx.SPOON, who)
                    if (living.size == 2) lastSpoon = now + 1_500 + slack
                } else {
                    beat(Fx.OOPS, who, n = 0)
                    hurt(who)
                }
                true
            }
            else -> false
        }
    }

    private fun pass() {
        val at = living
        after(350) {
            for ((i, p) in at.withIndex()) hands[p] -= going.getValue(p)
            for ((i, p) in at.withIndex()) hands[at[(i + 1) % at.size]] += going.getValue(p)
            going.clear()
            beat(Fx.MOVE)
            passAt = now + 10_000
        }
        after(500) {}
    }

    private fun hurt(who: Int) {
        lives[who]--
        beat(Fx.SLOWEST, who, n = lives[who])
        if (lives[who] <= 0) {
            lost.add(0, who)
            beat(Fx.OUT, who, n = 0)
        }
        after(2_600) {
            if (living.size == 1) finish(living + lost) else {
                if (lives[who] <= 0) hands[who].clear()
                open()
                beat(Fx.DEAL)
            }
        }
    }

    override fun idle(): Boolean {
        if (closeAt > 0) {
            val done = grabs.size == living.size || lastSpoon in 1..now || now >= closeAt
            if (!done) return false
            closeAt = 0
            // Whoever hasn't moved at all is slower than anyone who has.
            hurt(living.maxBy { grabs[it] ?: Int.MAX_VALUE })
            return true
        }
        if (limit > 0 || House.HURRY !in house || now < passAt) return false
        for (p in living) if (p !in going) going[p] = spare(p)
        pass()
        return true
    }

    /** The card that's least use to them. */
    private fun spare(who: Int): Card = hands[who].groupBy { it.face.rank }.values.minBy { it.size * 10 + random.nextInt(9) }.random(random)

    override fun show(me: Int): Show {
        val playing = me in all && lives[me] > 0 && !over
        val open = closeAt > 0
        val can = playing && !busy && !open
        return Show(
            Game.SPOONS, me,
            all.map { p ->
                Place(hands[p].seenBy(p == me).sortedBy { it.face.rank * 4 + it.face.code % 4 }, score = lives[p], mark = when {
                    lives[p] <= 0 -> Mark.OUT
                    p in grabs -> Mark.GRABBED
                    !open && p in going -> Mark.READY
                    else -> Mark.NONE
                })
            },
            playable = if (can) hands[me].map { it.id }.toSet() else emptySet(),
            pointing = going[me]?.id ?: 0, play = Do.PLAY,
            spoons = (living.size - 1 - grabs.size).coerceAtLeast(0), round = round * 2 + if (open) 1 else 0,
            buttons = if (playing && (can || open && me !in grabs)) listOf(Button(Do.GRAB, "Grab!", open || four(me))) else emptyList(),
            line = when {
                over || !playing -> ""
                open && me in grabs -> "Got one!"
                open -> "GRAB A SPOON!"
                busy -> ""
                four(me) -> "You’ve got four. Grab a spoon!"
                me in going -> "Waiting for ${(living - going.keys).size.let { if (it == 1) name((living - going.keys)[0]) else "$it players" }}"
                else -> "Pick a card to pass on"
            },
            ranking = ranking,
        )
    }

    override fun awaited(): Set<Int> = if (closeAt > 0) emptySet() else (living - going.keys).toSet()
    // It passes a card on, even for somebody who hasn't noticed that they've got four.
    override fun force(who: Int): Act? = Act(Do.PLAY, listOf(spare(who).id))

    override fun think(who: Int): Plan? {
        if (lives[who] <= 0) return null
        if (closeAt > 0) {
            if (who in grabs) return null
            val ms = 420 + random.nextInt(650) + random.nextInt(350)
            return Plan(ms.toLong(), Act(Do.GRAB, choice = ms))
        }
        if (busy) return null
        if (four(who)) return Plan(pause(500, 1_300), Act(Do.GRAB))
        if (who in going) return null
        return Plan(pause(700, 2_300), Act(Do.PLAY, listOf(spare(who).id)))
    }
}
