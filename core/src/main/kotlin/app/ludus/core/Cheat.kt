package app.ludus.core

import kotlin.random.Random

class Cheat(names: List<String>, house: Set<House>, random: Random) : Rules(names, house, random) {
    private class Last(val who: Int, val cards: List<Card>, val at: Long)

    private val packs = if (size > 5) 2 else 1
    private val hands = List(size) { ArrayList<Card>() }
    private val pile = ArrayList<Card>()
    private var last: Last? = null
    private var claim = 0
    private var shown = false
    private var caller = -1
    /** Their last cards are down, and everyone has until this to call it. */
    private var closing = 0L
    private val fine = HashSet<Int>()

    private val either = House.EITHER in house

    override fun deal() {
        val deck = dealer.shuffle(List(packs) { Decks.plain }.flatten())
        deck.forEachIndexed { i, card -> hands[i % size] += card }
        turn = random.nextInt(size)
    }

    private fun up(rank: Int) = if (rank == 14) 2 else rank + 1
    private fun claims(): List<Int> = when {
        !either -> listOf(if (claim == 0) 14 else up(claim))
        pile.isEmpty() -> listOf(14) + (2..13)
        else -> listOf(if (claim == 2) 14 else claim - 1, claim, up(claim))
    }

    override fun does(who: Int, act: Act): Boolean {
        if (busy) return false
        val before = last
        return when (act.what) {
            Do.PLAY -> {
                val rank = if (either) act.choice else claims()[0]
                if (who != turn || closing > 0 || act.cards.size !in 1..4 || rank !in claims() || !hands[who].has(act.cards)) return false
                // Everyone gets at least a moment to call the one before.
                if (tooSoon) return false
                val cards = hands[who].pull(act.cards)!!
                pile += cards
                last = Last(who, cards, now)
                claim = rank
                beat(Fx.CLAIM, who, rank, cards.size)
                turn = next(who)
                if (hands[who].isEmpty()) { closing = now + 8_000; fine.clear(); fine += who }
                true
            }
            Do.CALL -> {
                if (before == null || who == before.who) return false
                shown = true
                caller = who
                beat(Fx.CALL, who, before.who)
                after(1_500) {
                    val lied = before.cards.any { it.face.rank != claim }
                    beat(if (lied) Fx.LIAR else Fx.HONEST, who, before.who, pile.size)
                    after(1_300) {
                        val loser = if (lied) before.who else who
                        beat(Fx.TAKE, loser, n = pile.size)
                        shown = false
                        hands[loser] += dealer.mix(pile)
                        pile.clear()
                        last = null
                        closing = 0
                        if (hands[before.who].isEmpty()) win(before.who)
                    }
                }
                true
            }
            Do.PASS -> {
                if (closing == 0L || !fine.add(who)) return false
                beat(Fx.PASS, who)
                if (fine.size == size) win(before!!.who)
                true
            }
            else -> false
        }
    }

    private val tooSoon get() = last?.let { now - it.at < 900 } ?: false
    private var waiting = false

    override fun idle(): Boolean {
        // The next player's cards light up once everyone has had that moment.
        if (tooSoon) waiting = true else if (waiting) { waiting = false; return true }
        if (closing == 0L || now < closing) return false
        win(last!!.who)
        return true
    }

    private fun win(who: Int) {
        closing = 0
        beat(Fx.OUT, who, n = 1)
        finish(listOf(who) + (all - who).sortedBy { hands[it].size })
    }

    override fun show(me: Int): Show {
        val l = last
        val going = me == turn && closing == 0L && !busy && !over && !tooSoon
        val can = l != null && me in all && me != l.who && !busy && !over && me !in fine.takeIf { closing > 0 }.orEmpty()
        val latest = l?.cards?.map { it.id }?.toSet().orEmpty()
        return Show(
            Game.CHEAT, me,
            all.map { p -> Place(hands[p].seenBy(p == me || over).sortedBy { it.face.rank % 14 * 4 + it.face.code % 4 }, mark = if (hands[p].isEmpty()) Mark.LAST else Mark.NONE) },
            if (over || closing > 0) -1 else turn, pile = pile.map { if (shown && it.id in latest) it else it.hidden },
            playable = if (going) hands[me].map { it.id }.toSet() else emptySet(),
            asks = if (going && either) hands[me].associate { it.id to Ask.RANK } else emptyMap(),
            together = Together.ANY, claim = if (l != null) claim else 0, claims = claims(), owed = l?.cards?.size ?: 0,
            buttons = buildList {
                if (can) add(Button(Do.CALL, "Cheat!", true))
                if (can && closing > 0) add(Button(Do.PASS, "I believe it"))
            },
            line = when {
                over -> ""
                shown && l != null -> "${name(caller)} calls ${name(l.who)}’s bluff…"
                closing > 0 && l != null -> if (l.who == me) "Keep a straight face…" else "${name(l.who)} is out, if you believe it"
                turn != me -> "${name(turn)} has to play ${rank(claims())}"
                else -> "Your go. Play ${rank(claims())}, or say you did"
            },
            ranking = ranking,
        )
    }

    private fun rank(those: List<Int>) = when (those.size) {
        1 -> Face.many(those[0])
        3 -> those.joinToString(", ") { Face.rankShort(it) }
        else -> "anything"
    }

    // There's already a time limit on believing somebody's last card.
    override fun awaited(): Set<Int> = if (closing > 0) emptySet() else setOf(turn)

    override fun think(who: Int): Plan? {
        if (busy) return null
        val l = last
        if (l != null && l.who != who && (closing == 0L || who !in fine)) {
            val held = hands[who].count { it.face.rank == claim }
            val left = hands[l.who].size
            val p = when {
                held + l.cards.size > packs * 4 -> 0.95
                left == 0 -> 0.35
                else -> (0.02 + 0.03 * (l.cards.size - 1) + 0.035 * held / packs + (if (left <= 3) 0.1 else 0.0)) * 3 / (size - 1)
            }
            if (chance(p)) return Plan(pause(700, 1_700), Act(Do.CALL))
            if (closing > 0) return Plan(pause(1_200, 3_000), Act(Do.PASS))
        }
        if (who != turn || closing > 0) return null
        val wait = pause(2_000, 3_400)
        val hand = hands[who]
        val rank = claims().maxBy { r -> hand.count { it.face.rank == r } + random.nextDouble() * 0.5 }
        val real = hand.filter { it.face.rank == rank }.take(4)
        val others = hand.filter { it.face.rank != rank }.shuffled(random)
        val cards = when {
            real.isEmpty() -> others.take(if (chance(0.75)) 1 else 2)
            // Slipping an extra one in.
            real.size < 3 && chance(0.18) -> real + others.take(1)
            else -> real
        }
        return Plan(wait, Act(Do.PLAY, cards.map { it.id }, rank))
    }
}
