package app.ludus.core

import kotlin.random.Random

/** Old Maid, with the joker as the card that nobody wants. */
class Maid(names: List<String>, house: Set<House>, random: Random) : Rules(names, house, random) {
    private val hands = List(size) { ArrayList<Card>() }
    private val pile = ArrayList<Card>()
    private val safe = ArrayList<Int>()
    private var pointing = 0
    private var pointedAt = 0L

    override fun deal() {
        dealer.shuffle(Decks.plain + Face.Joker).forEachIndexed { i, card -> hands[i % size] += card }
        turn = random.nextInt(size)
        after(1_700) {
            for (p in all) while (pair(p, false)) Unit
            beat(Fx.PAIR, n = 0)
        }
        after(1_000) { for (p in all) out(p); if (!over) ready() }
    }

    /** Puts down one pair, if there is one. */
    private fun pair(who: Int, tell: Boolean = true): Boolean {
        val two = hands[who].groupBy { it.face.rank }.values.firstOrNull { it.size > 1 }?.take(2) ?: return false
        hands[who] -= two.toSet()
        pile += two
        if (tell) beat(Fx.PAIR, who, n = two[0].face.rank)
        return true
    }

    private fun out(who: Int) {
        if (over || hands[who].isNotEmpty() || who in safe) return
        safe += who
        beat(Fx.OUT, who, n = safe.size)
        val left = all - safe.toSet()
        if (left.size == 1) finish(safe + left)
    }

    private val target get() = next(turn) { it !in safe }

    /** Before anyone picks, the cards are mixed up, so nobody can follow the joker round the table. */
    private fun ready() {
        while (turn in safe) turn = next(turn)
        pointing = 0
        val whom = target
        val mixed = dealer.mix(hands[whom]).shuffled(random)
        hands[whom].clear()
        hands[whom] += mixed
    }

    override fun does(who: Int, act: Act): Boolean {
        if (busy || who != turn) return false
        val whom = target
        val card = hands[whom].firstOrNull { listOf(it.id) == act.cards } ?: return false
        return when (act.what) {
            Do.POINT -> {
                if (pointing == card.id || now - pointedAt < 110) return false
                pointing = card.id
                pointedAt = now
                true
            }
            Do.PLAY -> {
                pointing = 0
                hands[whom] -= card
                hands[who] += card
                beat(Fx.DREW, who, whom)
                after(900) { pair(who) }
                after(600) {
                    // Whoever has just given their last card away gets out first.
                    out(whom)
                    out(who)
                    if (!over) { turn = next(who) { it !in safe }; ready() }
                }
                true
            }
            else -> false
        }
    }

    override fun show(me: Int): Show {
        val going = me == turn && !busy && !over
        val whom = if (busy && pointing == 0 || over) -1 else target
        return Show(
            Game.MAID, me,
            all.map { p -> Place(hands[p].seenBy(p == me || over).let { if (p == me) it.sortedBy { c -> c.face.rank * 4 + c.face.code % 4 } else it }, mark = if (p in safe) Mark.OUT else Mark.NONE) },
            if (over) -1 else turn, pile = pile.takeLast(8),
            playable = if (going) hands[whom].map { it.id }.toSet() else emptySet(),
            target = whom, pointing = if (me != whom || House.PEEKING in house) pointing else 0,
            line = when {
                over -> ""
                me in safe -> "You’re safe"
                busy -> ""
                going -> "Take one of ${name(whom)}’s"
                whom == me -> "${name(turn)} is picking from you. Keep a straight face"
                else -> "${name(turn)} is picking from ${name(whom)}"
            },
            ranking = ranking,
        )
    }

    override fun awaited(): Set<Int> = setOf(turn)

    override fun think(who: Int): Plan? {
        if (busy || who != turn) return null
        val hand = hands[target]
        // It hovers about a bit first, to make people sweat.
        if (hand.size > 1 && chance(if (pointing == 0) 0.9 else 0.45)) return Plan(pause(450, 1_100), Act(Do.POINT, listOf(hand.filter { it.id != pointing }.random(random).id)))
        return Plan(pause(500, 1_300), Act(Do.PLAY, listOf((hand.firstOrNull { it.id == pointing } ?: hand.random(random)).id)))
    }
}
