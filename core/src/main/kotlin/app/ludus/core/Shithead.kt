package app.ludus.core

import kotlin.random.Random

class Shithead(names: List<String>, house: Set<House>, random: Random) : Rules(names, house, random) {
    private val hands = List(size) { ArrayList<Card>() }
    private val ups = List(size) { ArrayList<Card>() }
    private val downs = List(size) { ArrayList<Card>() }
    private var deck = ArrayList<Card>()
    private val pile = ArrayList<Card>()
    private var gone = 0
    private var swapping = true
    private val ready = BooleanArray(size)
    private val finished = ArrayList<Int>()

    private val ghosts = House.GHOSTS in house
    private val low = House.SEVENS in house

    override fun deal() {
        deck = dealer.shuffle(if (size > 5) Decks.plain + Decks.plain else Decks.plain)
        for (rows in listOf(downs, ups, hands)) for (row in rows) repeat(3) { row += deck.removeLast() }
    }

    private fun source(who: Int) = hands[who].ifEmpty { ups[who].ifEmpty { downs[who] } } as ArrayList<Card>
    private fun left(who: Int) = hands[who].size + ups[who].size + downs[who].size
    private fun blind(who: Int) = hands[who].isEmpty() && ups[who].isEmpty()

    /** The card that has to be matched, looking through any eights. */
    private val top: Int? get() = pile.lastOrNull { !ghosts || it.face.rank != 8 }?.face?.rank

    private fun fits(rank: Int): Boolean {
        val on = top ?: return true
        return rank == 2 || rank == 10 || ghosts && rank == 8 || on == 2 || if (on == 7 && low) rank <= 7 else rank >= on
    }

    override fun does(who: Int, act: Act): Boolean {
        if (swapping) return when (act.what) {
            Do.SWAP -> {
                val (a, b) = act.cards.takeIf { it.size == 2 && !ready[who] } ?: return false
                val (mine, front) = if (hands[who].has(listOf(a))) a to b else b to a
                val i = hands[who].indexOfFirst { it.id == mine }
                val j = ups[who].indexOfFirst { it.id == front }
                if (i < 0 || j < 0) return false
                val card = hands[who][i]
                hands[who][i] = ups[who][j]
                ups[who][j] = card
                beat(Fx.SWAP, who, who)
                true
            }
            Do.READY -> {
                if (ready[who]) return false
                ready[who] = true
                beat(Fx.READY, who)
                if (ready.all { it }) after(500) {
                    swapping = false
                    // Whoever has the lowest card goes first, not counting the ones with powers.
                    turn = all.minBy { p -> hands[p].minOf { worth(it.face.rank) } }
                }
                true
            }
            else -> false
        }
        if (busy || who != turn) return false
        return when (act.what) {
            Do.PLAY -> play(who, act.cards)
            Do.TAKE -> {
                if (pile.isEmpty()) return false
                take(who)
                pass(who)
                true
            }
            else -> false
        }
    }

    private fun play(who: Int, ids: List<Int>): Boolean {
        val from = source(who)
        if (!from.has(ids)) return false
        val wasBlind = blind(who)
        val rank = from.first { it.id == ids[0] }.face.rank
        if (wasBlind) { if (ids.size != 1) return false } else if (!fits(rank) || from.any { it.id in ids && it.face.rank != rank }) return false
        val ok = fits(rank)
        pile += from.pull(ids)!!
        if (!ok) {
            beat(Fx.FLOP, who, n = rank)
            after(1_100) { take(who) }
            after(300) { pass(who) }
            return true
        }
        beat(Fx.PLAY, who, n = ids.size)
        while (hands[who].size < 3 && deck.isNotEmpty()) hands[who] += deck.removeLast()
        when {
            rank == 10 || four() -> {
                after(650) {
                    gone += pile.size
                    beat(Fx.BURN, who, n = pile.size)
                    pile.clear()
                }
                after(700) { if (!out(who)) turn = who }
                return true
            }
            rank == 2 -> beat(Fx.RESET, who)
            rank == 7 && low -> beat(Fx.LOW, who)
            rank == 8 && ghosts -> beat(Fx.GHOST, who)
            rank == 11 && House.JACKS in house -> { step = -step; beat(Fx.TURN, who) }
        }
        after(250) { if (!out(who)) pass(who) }
        return true
    }

    private fun four() = pile.size >= 4 && pile.takeLast(4).all { it.face.rank == pile.last().face.rank }

    private fun take(who: Int) {
        beat(Fx.TAKE, who, n = pile.size)
        hands[who] += pile
        pile.clear()
    }

    private fun pass(who: Int) {
        turn = next(who) { it !in finished }
    }

    /** Whether that was their last card. If so, it also moves the game on. */
    private fun out(who: Int): Boolean {
        if (left(who) > 0) return false
        finished += who
        beat(Fx.OUT, who, n = finished.size)
        val rest = all - finished.toSet()
        if (rest.size == 1) finish(finished + rest) else pass(who)
        return true
    }

    override fun show(me: Int): Show {
        val going = me == turn && !busy && !swapping && !over && me in all && left(me) > 0
        val mine = if (me in all) source(me) else emptyList()
        val can = when {
            me !in all || over -> emptySet()
            swapping -> if (ready[me]) emptySet() else (hands[me] + ups[me]).map { it.id }.toSet()
            !going -> emptySet()
            blind(me) -> mine.map { it.id }.toSet()
            else -> mine.filter { fits(it.face.rank) }.map { it.id }.toSet()
        }
        return Show(
            Game.SHITHEAD, me,
            all.map { p ->
                Place(
                    hands[p].seenBy(p == me).sortedBy { it.face.rank * 4 + it.face.code % 4 }, ups[p].toList(), downs[p].map { it.hidden },
                    mark = when { p in finished -> Mark.OUT; swapping && ready[p] -> Mark.READY; else -> Mark.NONE },
                )
            },
            if (swapping || over) -1 else turn, step > 0, deck.size, pile.toList(), gone, can,
            together = if (swapping) Together.SWAP else Together.SAME,
            buttons = buildList {
                if (swapping && me in all && !ready[me]) add(Button(Do.READY, "Ready"))
                if (going && pile.isNotEmpty()) add(Button(Do.TAKE, if (pile.size == 1) "Pick it up" else "Pick up ${pile.size}", hints && can.isEmpty()))
            },
            line = when {
                over -> ""
                swapping -> if (me in all && !ready[me]) "Swap your best cards to the front" else "Waiting for ${waiting()}"
                turn != me -> "${name(turn)}’s go"
                blind(me) -> "Pick one and hope"
                top == null || top == 2 -> "Your go. Play anything"
                hints && can.isEmpty() -> "Nothing goes. Pick them up"
                top == 7 && low -> "Your go. 7 or lower"
                else -> "Your go. Beat ${Face.plural(top!!, 1)}"
            },
            ranking = ranking,
        )
    }

    private fun waiting() = all.filterNot { ready[it] }.let { if (it.size == 1) name(it[0]) else "${it.size} players" }

    /** How much a card is worth keeping. */
    private fun worth(rank: Int) = when {
        rank == 10 -> 30
        rank == 2 -> 28
        rank == 8 && ghosts -> 20
        else -> rank
    }

    override fun awaited(): Set<Int> = if (swapping) all.filterNot { ready[it] }.toSet() else setOf(turn)
    // There's a lot to look at before the first card.
    override fun allowed(who: Int) = if (swapping) limit * 2 else limit
    override fun force(who: Int): Act? = if (swapping) Act(Do.READY) else super.force(who)

    override fun think(who: Int): Plan? {
        if (swapping) {
            if (ready[who]) return null
            val best = hands[who].maxBy { worth(it.face.rank) }
            val worst = ups[who].minBy { worth(it.face.rank) }
            return if (worth(best.face.rank) > worth(worst.face.rank)) Plan(pause(450, 1_100), Act(Do.SWAP, listOf(best.id, worst.id))) else Plan(pause(300, 900), Act(Do.READY))
        }
        if (who != turn || busy) return null
        val wait = pause(850, 1_800)
        if (blind(who)) return Plan(wait + 500, Act(Do.PLAY, listOf(source(who).random(random).id)))
        val groups = source(who).filter { fits(it.face.rank) }.groupBy { it.face.rank }
        // Four of a kind, or finishing off someone else's set, burns the pile and gives another go.
        val burn = groups.entries.firstOrNull { (r, those) -> those.size + pile.takeLastWhile { it.face.rank == r }.size >= 4 }
        val (rank, cards) = burn ?: groups.entries.minByOrNull { worth(it.key) } ?: return Plan(wait, Act(Do.TAKE))
        val all = burn != null || worth(rank) < 20
        return Plan(wait, Act(Do.PLAY, (if (all) cards else cards.take(1)).map { it.id }))
    }
}
