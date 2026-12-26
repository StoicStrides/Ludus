package app.ludus.core

import kotlin.random.Random

class President(names: List<String>, house: Set<House>, random: Random) : Rules(names, house, random) {
    private val hands = List(size) { ArrayList<Card>() }
    private val pile = ArrayList<Card>()
    private var gone = 0
    private var round = 1
    private var need = 0
    private var last = -1
    private val passed = HashSet<Int>()
    private val finished = ArrayList<Int>()
    private val points = IntArray(size)
    private var order: List<Int> = emptyList()
    private var revolt = false
    /** Who still has to give cards back, to whom, and how many. */
    private val gifts = LinkedHashMap<Int, Pair<Int, Int>>()

    override fun deal() {
        val deck = dealer.shuffle(Decks.plain)
        hands.forEach { it.clear() }
        pile.clear(); passed.clear(); finished.clear(); gifts.clear()
        gone = 0; need = 0; last = -1; revolt = false
        // Shared out evenly, and never so many that they won't fit in your hand.
        repeat((deck.size / size).coerceAtMost(13)) { for (hand in hands) hand += deck.removeLast() }
        if (order.isEmpty()) {
            turn = all.minBy { p -> hands[p].minOf { value(it.face.rank) * 4 + it.face.code % 4 } }
            return
        }
        turn = order.first()
        tribute(order.last(), order.first(), if (size > 3) 2 else 1)
        if (size > 3) tribute(order[size - 2], order[1], 1)
    }

    private fun tribute(from: Int, to: Int, n: Int) {
        val best = hands[from].sortedByDescending { value(it.face.rank) }.take(n)
        hands[from] -= best.toSet()
        hands[to] += best
        gifts[to] = from to n
        beat(Fx.TRIBUTE, from, to, n)
    }

    /** From 3 up to 2, or the other way round in a revolution. */
    private fun value(rank: Int) = (if (rank == 2) 15 else rank).let { if (revolt) -it else it }

    private fun fits(rank: Int) = pile.isEmpty() || value(rank) > value(pile.last().face.rank)
    private fun sets(who: Int) = hands[who].groupBy { it.face.rank }.filter { (r, those) -> those.size >= maxOf(need, 1) && fits(r) }

    override fun does(who: Int, act: Act): Boolean {
        if (busy) return false
        if (gifts.isNotEmpty()) {
            val (to, n) = gifts[who] ?: return false
            if (act.what != Do.GIVE || act.cards.size != n) return false
            hands[to] += hands[who].pull(act.cards) ?: return false
            gifts.remove(who)
            beat(Fx.TRIBUTE, who, to, n)
            return true
        }
        if (who != turn) return false
        return when (act.what) {
            Do.PLAY -> play(who, act.cards)
            Do.PASS -> {
                if (pile.isEmpty()) return false
                passed += who
                beat(Fx.PASS, who)
                on(who)
                true
            }
            else -> false
        }
    }

    private fun play(who: Int, ids: List<Int>): Boolean {
        val rank = hands[who].firstOrNull { it.id == ids.firstOrNull() }?.face?.rank ?: return false
        if (!hands[who].has(ids) || hands[who].any { it.id in ids && it.face.rank != rank }) return false
        if (need > 0 && ids.size != need || !fits(rank)) return false
        pile += hands[who].pull(ids)!!
        need = ids.size
        last = who
        beat(Fx.PLAY, who, n = ids.size)
        if (ids.size == 4 && House.REVOLT in house) { revolt = !revolt; beat(Fx.REVOLT, who) }
        if (hands[who].isEmpty()) {
            finished += who
            after(300) { beat(Fx.OUT, who, n = finished.size) }
            if (finished.size == size - 1) { after(900, ::ended); return true }
        }
        val top = if (revolt) 3 else 2
        if (rank == 8 && House.EIGHTS in house || rank == top) after(800, ::clear) else on(who)
        return true
    }

    /** The next player who could still beat what's there, or a fresh start if nobody can. */
    private fun on(from: Int) {
        val to = next(from) { it !in finished && it !in passed && it != last }
        if (to == from || to == last || to in finished || to in passed) after(700, ::clear) else after(200) { turn = to }
    }

    private fun clear() {
        gone += pile.size
        beat(Fx.CLEAR, last, n = pile.size)
        pile.clear(); passed.clear(); need = 0
        turn = if (last in finished) next(last) { it !in finished } else last
    }

    private fun ended() {
        order = finished + (all - finished.toSet())
        order.forEachIndexed { i, p -> points[p] += size - 1 - i }
        if (round == ROUNDS) return finish(all.sortedWith(compareByDescending<Int> { points[it] }.thenBy { order.indexOf(it) }))
        beat(Fx.ROUND, order.first(), order.last(), round)
        after(2_600) {
            round++
            deal()
            beat(Fx.DEAL)
        }
    }

    override fun show(me: Int): Show {
        val giving = gifts[me]?.takeIf { !busy && !over }
        val going = me == turn && !busy && !over && gifts.isEmpty()
        val can = when {
            giving != null -> hands[me].map { it.id }.toSet()
            going -> sets(me).values.flatten().map { it.id }.toSet()
            else -> emptySet()
        }
        return Show(
            Game.PRESIDENT, me,
            all.map { p ->
                Place(
                    hands[p].seenBy(p == me).sortedBy { (if (it.face.rank == 2) 15 else it.face.rank) * 4 + it.face.code % 4 }, score = points[p],
                    mark = when {
                        p in finished -> Mark.OUT
                        p in passed -> Mark.PASSED
                        p == order.firstOrNull() -> Mark.PRESIDENT
                        p == order.lastOrNull() -> Mark.SCUM
                        else -> Mark.NONE
                    },
                )
            },
            if (over || gifts.isNotEmpty() || finished.size >= size - 1) -1 else turn, pile = pile.toList(), gone = gone, playable = can,
            need = giving?.second ?: need, together = if (giving != null) Together.ANY else Together.SAME, play = if (giving != null) Do.GIVE else Do.PLAY,
            buttons = if (going && pile.isNotEmpty()) listOf(Button(Do.PASS, "Pass", hints && can.isEmpty())) else emptyList(),
            revolt = revolt, round = round,
            line = when {
                over || finished.size >= size - 1 -> ""
                giving != null -> "Give ${name(giving.first)} ${if (giving.second == 1) "a card" else "${giving.second} cards"} you don’t want"
                gifts.isNotEmpty() -> "${name(gifts.keys.first())} is picking cards to give away"
                turn != me -> "${name(turn)}’s go"
                pile.isEmpty() -> "You lead. Play anything"
                hints && can.isEmpty() -> "Nothing beats that. Pass"
                else -> "Your go. Beat ${Face.plural(pile.last().face.rank, need)}" + if (revolt) ", going down" else ""
            },
            ranking = ranking,
        )
    }

    override fun awaited(): Set<Int> = if (gifts.isNotEmpty()) gifts.keys.toSet() else setOf(turn)

    override fun think(who: Int): Plan? {
        if (busy) return null
        if (gifts.isNotEmpty()) return gifts[who]?.let { (_, n) -> Plan(pause(700, 1_600), Act(Do.GIVE, hands[who].sortedBy { value(it.face.rank) }.take(n).map { it.id })) }
        if (who != turn) return null
        val wait = pause(850, 1_800)
        val sets = sets(who)
        val best = sets.entries.minByOrNull { (r, those) -> value(r) + if (need > 0) (those.size - need) * 3 else 0 } ?: return Plan(wait, Act(Do.PASS))
        // The best cards are worth holding back for a while.
        val strong = value(best.key) >= (if (revolt) -4 else 14)
        if (pile.isNotEmpty() && strong && hands[who].size > 5 && chance(0.55)) return Plan(wait, Act(Do.PASS))
        return Plan(wait, Act(Do.PLAY, best.value.take(if (need > 0) need else 4).map { it.id }))
    }

    companion object { const val ROUNDS = 3 }
}
